package com.sbf.lightspeed.system

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * App-hygiene scanner for Culprit Hunter's "Old Apps" tab and the Focused App badges.
 *
 * Signals (user-installed apps only):
 *  - LOW SDK: `targetSdkVersion < [LOW_SDK_BELOW]`
 *  - STALE: `lastUpdateTime` older than [STALE_MONTHS] months
 *  - DORMANT 30D+/90D+: via UsageStatsManager, **only when Usage Access is granted and returned real data**.
 *    Without it Dormant is never computed or guessed ([Result.hasUsageAccess] is false).
 *
 * Draw code must only call the cache-only [peek] / [peekEntry]; scanning is IPC-heavy and runs off-thread.
 */
object LightspeedAppHygiene {
    const val LOW_SDK_BELOW = 31
    const val STALE_MONTHS = 18
    const val DORMANT_SOFT_DAYS = 30
    const val DORMANT_HARD_DAYS = 90
    /** 7-day battery drain share (Shizuku drain store) above which an app is flagged HIGH DRAIN. */
    const val HIGH_DRAIN_PCT_7D = 5f

    const val FLAG_LOW_SDK = 1
    const val FLAG_STALE = 2
    const val FLAG_DORMANT_30 = 4
    const val FLAG_DORMANT_90 = 8

    private const val CACHE_TTL_MS = 180_000L
    private const val DAY_MS = 86_400_000L
    private const val USAGE_WINDOW_DAYS = 365L
    private const val AVG_MONTH_MS = 2_629_800_000L

    data class Entry(
        val packageName: String,
        val label: String,
        val targetSdk: Int,
        val lastUpdateTime: Long,
        val firstInstallTime: Long,
        /** Days since last foreground use; null when unknown or when no use was recorded. */
        val daysSinceUsed: Int?,
        val noUsageRecord: Boolean,
        val flags: Int
    ) {
        val isLowSdk: Boolean get() = flags and FLAG_LOW_SDK != 0
        val isStale: Boolean get() = flags and FLAG_STALE != 0
        val isDormant: Boolean get() = flags and (FLAG_DORMANT_30 or FLAG_DORMANT_90) != 0
        val flagCount: Int get() = Integer.bitCount(flags and (FLAG_LOW_SDK or FLAG_STALE)) + if (isDormant) 1 else 0
        fun monthsSinceUpdate(nowMs: Long = System.currentTimeMillis()): Int =
            ((nowMs - lastUpdateTime) / AVG_MONTH_MS).toInt().coerceAtLeast(0)
    }

    /** Only flagged apps are stored. [hasUsageAccess] is true only when usage data was actually available. */
    data class Result(val entries: List<Entry>, val hasUsageAccess: Boolean, val scannedAtMs: Long) {
        internal val byPackage: Map<String, Entry> = entries.associateBy { it.packageName }
    }

    @Volatile private var cached: Result? = null
    private val scanning = AtomicBoolean(false)

    fun peek(): Result? = cached
    fun peekEntry(packageName: String): Entry? = cached?.byPackage?.get(packageName)
    fun isFresh(): Boolean = cached?.let { System.currentTimeMillis() - it.scannedAtMs < CACHE_TTL_MS } == true
    fun invalidate() { cached = null }

    internal data class HygieneEvaluation(
        val flags: Int,
        val daysSinceUsed: Int?,
        val noUsageRecord: Boolean
    )

    private val OEM_PLUGIN_AND_FONT_PREFIXES = listOf(
        "com.monotype.android.font.",
        "com.samsung.android.plugin",
        "com.samsung.android.goodlock",
        "com.samsung.android.qstuner",
        "com.samsung.android.sidegesturepad",
        "com.samsung.android.soundassistant",
        "com.samsung.android.multistar",
        "com.samsung.android.homeup",
        "com.samsung.android.navstar",
        "com.samsung.android.lockstar",
        "com.samsung.android.clockpack",
        "com.samsung.android.edgelightingplus",
        "com.samsung.android.wonderland",
        "com.samsung.android.keyscafe",
        "com.samsung.android.pentastic",
        "com.samsung.android.themepark",
        "com.samsung.android.routinesplus",
        "com.samsung.android.notistar",
        "com.samsung.android.registar",
        "com.samsung.android.app.dressroom",
        "com.samsung.android.themecenter",
        "com.samsung.android.cameraxservice",
        "com.sec.android.app.samsungapps.billing",
        "com.transsion.font.",
        "com.transsion.theme."
    )

    /**
     * Pure JVM-testable exclusion guard preventing Old Apps amber deletion warnings from firing on
     * system apps, non-launchable OEM plugins, Good Lock modules, RRO overlays, IMEs, icon packs,
     * and font packs.
     */
    internal fun shouldExcludeFromOldAppsWarning(
        packageName: String,
        selfPackageName: String,
        isSystemApp: Boolean,
        isUpdatedSystemApp: Boolean,
        isEnabled: Boolean,
        hasLauncherActivity: Boolean,
        isResourceOverlay: Boolean = false,
        isInputMethod: Boolean = false,
        isIconPack: Boolean = false
    ): Boolean {
        if (packageName.isBlank() || packageName == selfPackageName) return true
        if (!isEnabled) return true
        if (isSystemApp || isUpdatedSystemApp) return true
        if (isResourceOverlay || isInputMethod || isIconPack) return true
        if (!hasLauncherActivity) return true
        val lower = packageName.lowercase()
        if (OEM_PLUGIN_AND_FONT_PREFIXES.any { lower.startsWith(it) }) return true
        if (lower.contains(".font.") || lower.endsWith(".font") || lower.contains(".overlay.")) return true
        return false
    }

    internal fun evaluatePackageHygiene(
        targetSdkVersion: Int,
        lastUpdateTime: Long,
        firstInstallTime: Long,
        lastUsedTime: Long?,
        usageReliable: Boolean,
        now: Long = System.currentTimeMillis()
    ): HygieneEvaluation {
        val staleCutoff = now - STALE_MONTHS * AVG_MONTH_MS
        var flags = 0
        if (targetSdkVersion < LOW_SDK_BELOW) flags = flags or FLAG_LOW_SDK
        if (lastUpdateTime in 1 until staleCutoff) flags = flags or FLAG_STALE

        var daysSinceUsed: Int? = null
        var noRecord = false
        if (usageReliable) {
            val lastUsed = lastUsedTime ?: 0L
            if (lastUsed > 0L) {
                daysSinceUsed = ((now - lastUsed) / DAY_MS).toInt().coerceAtLeast(0)
            } else if (firstInstallTime in 1..(now - DORMANT_HARD_DAYS * DAY_MS)) {
                noRecord = true
            }
            val effectiveDays = daysSinceUsed ?: if (noRecord) DORMANT_HARD_DAYS else 0
            flags = when {
                effectiveDays >= DORMANT_HARD_DAYS -> flags or FLAG_DORMANT_90
                effectiveDays >= DORMANT_SOFT_DAYS -> flags or FLAG_DORMANT_30
                else -> flags
            }
        }
        return HygieneEvaluation(flags = flags, daysSinceUsed = daysSinceUsed, noUsageRecord = noRecord)
    }

    /** Blocking scan: call off the main thread. */
    fun scan(context: Context): Result {
        val appCtx = context.applicationContext ?: context
        val pm = appCtx.packageManager
        val now = System.currentTimeMillis()
        val usage = if (LightspeedUsageStats.hasUsageAccess(appCtx)) lastUsedByPackage(appCtx, now) else null
        val usageReliable = !usage.isNullOrEmpty()
        val out = ArrayList<Entry>()
        val packages = try { pm.getInstalledPackages(0) } catch (_: Throwable) { emptyList() }
        val imePackages = try {
            val imm = appCtx.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()
        } catch (_: Throwable) { emptySet() }
        val iconPackPackages = try {
            pm.queryIntentActivities(android.content.Intent("org.adw.launcher.THEMES"), 0)
                .mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Throwable) { emptySet() }
        for (pi in packages) {
            val ai = pi.applicationInfo ?: continue
            val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSys = (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val hasLauncher = try { pm.getLaunchIntentForPackage(pi.packageName) != null } catch (_: Throwable) { false }
            val isOverlay = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                ai.isResourceOverlay
            } else false
            if (shouldExcludeFromOldAppsWarning(
                    packageName = pi.packageName,
                    selfPackageName = appCtx.packageName,
                    isSystemApp = isSys,
                    isUpdatedSystemApp = isUpdatedSys,
                    isEnabled = ai.enabled,
                    hasLauncherActivity = hasLauncher,
                    isResourceOverlay = isOverlay,
                    isInputMethod = pi.packageName in imePackages,
                    isIconPack = pi.packageName in iconPackPackages
                )
            ) continue

            val eval = evaluatePackageHygiene(
                targetSdkVersion = ai.targetSdkVersion,
                lastUpdateTime = pi.lastUpdateTime,
                firstInstallTime = pi.firstInstallTime,
                lastUsedTime = usage?.get(pi.packageName),
                usageReliable = usageReliable,
                now = now
            )
            if (eval.flags == 0) continue
            out.add(
                Entry(
                    packageName = pi.packageName,
                    label = try { pm.getApplicationLabel(ai).toString() } catch (_: Throwable) { pi.packageName },
                    targetSdk = ai.targetSdkVersion,
                    lastUpdateTime = pi.lastUpdateTime,
                    firstInstallTime = pi.firstInstallTime,
                    daysSinceUsed = eval.daysSinceUsed,
                    noUsageRecord = eval.noUsageRecord,
                    flags = eval.flags
                )
            )
        }
        out.sortWith(compareByDescending<Entry> { it.flagCount }.thenBy { it.lastUpdateTime })
        return Result(out, usageReliable, now).also { cached = it }
    }

    /** Kicks a background scan when the cache is stale. [onDone] runs on the worker thread. */
    fun ensureScanAsync(context: Context, force: Boolean = false, onDone: (() -> Unit)? = null) {
        if (!force && isFresh()) return
        if (!scanning.compareAndSet(false, true)) return
        thread(name = "AppHygieneScan", isDaemon = true) {
            try {
                scan(context)
            } catch (e: Throwable) {
                logSwallowed("LightspeedAppHygiene", "scan", e)
            } finally {
                scanning.set(false)
                onDone?.invoke()
            }
        }
    }

    /** Cache-only snapshot for canvas draw threads (no IPC). Triggers async load when stale/missing. */
    data class FocusedSnapshot(
        val sizeLabel: String,
        val badges: List<Pair<String, Int>>
    )

    fun focusedSnapshot(
        context: Context,
        packageName: String,
        onAsyncLoaded: () -> Unit
    ): FocusedSnapshot {
        val bytes = LightspeedAppStorageStats.peek(packageName)
        if (bytes == null && LightspeedUsageStats.hasUsageAccess(context)) {
            LightspeedAppStorageStats.ensureAsync(context, packageName, onAsyncLoaded)
        }
        val sizeLabel = if (bytes != null && bytes > 0L) {
            com.sbf.lightspeed.LightspeedStorageAnalyzer.formatBytesCompact(bytes)
        } else {
            "--"
        }

        if (!isFresh()) {
            ensureScanAsync(context, onDone = onAsyncLoaded)
        }
        val entry = peekEntry(packageName)
        val highDrain = com.sbf.lightspeed.LightspeedShizukuBatteryDrainStore
            .getEntriesForSpan(context, "7d")
            .any { it.packageName == packageName && it.drainPct >= HIGH_DRAIN_PCT_7D }

        val badges = ArrayList<Pair<String, Int>>(4)
        if (highDrain) badges.add("HIGH DRAIN" to android.graphics.Color.rgb(239, 68, 68))
        if (entry != null) {
            if (entry.isDormant) badges.add("DORMANT" to android.graphics.Color.rgb(245, 158, 11))
            if (entry.isLowSdk) badges.add("LOW SDK" to android.graphics.Color.rgb(245, 158, 11))
            if (entry.isStale) badges.add("OLD" to android.graphics.Color.rgb(251, 191, 36))
        }
        return FocusedSnapshot(sizeLabel = sizeLabel, badges = badges)
    }

    private fun lastUsedByPackage(context: Context, now: Long): Map<String, Long>? = try {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        usm?.queryAndAggregateUsageStats(now - USAGE_WINDOW_DAYS * DAY_MS, now)
            ?.mapValues { it.value.lastTimeUsed }
    } catch (e: Throwable) {
        logSwallowed("LightspeedAppHygiene", "usage", e)
        null
    }
}
