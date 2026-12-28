package com.sbf.lightspeed

import android.content.Context
import android.widget.Toast
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedNotificationListener
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Tactical Telemetry & State Repository for Category Cruise Top HUD Strip / Widgets:
 * 1. empty             — Clean empty space, app grid expands upward
 * 2. app_and_cat       — Focused App Inspector: focused app telemetry, or "SECTOR 03 / 08" when nothing is focused
 *                        (legacy app_only / ls_privacy tokens are merged into this mode) [NIGHTLY inspector, stable strip]
 * 3. ls_screen_time    — Device/Sector/App Screen Time + Day/Week/Month/Year Timeline & Countdown [NIGHTLY]
 * 4. ls_battery_system — Battery / Top Apps / System Activity / Vitals gauges (real metrics only) [NIGHTLY]
 * 5. app_widget        — Live Interactive Android App Widget Slot (e.g. Duolingo, Calendar) [NIGHTLY]
 */
object LightspeedCruiseHudPods {

    const val MODE_EMPTY = "empty"
    const val MODE_APP_AND_CAT = "app_and_cat"
    const val MODE_APP_ONLY = "app_only"
    const val MODE_LS_SCREEN_TIME = "ls_screen_time"
    const val MODE_LS_BATTERY_SYSTEM = "ls_battery_system"
    const val MODE_LS_PRIVACY = "ls_privacy"
    const val MODE_ANDROID_WIDGET = "app_widget"

    val HUD_MODE_OPTIONS_ROW1: List<Pair<String, String>>
        get() = if (NightlyFeatures.isCategoryCruiseHudWidgetsEnabled) {
            listOf(
                MODE_EMPTY to "EMPTY",
                MODE_APP_AND_CAT to "FOCUS INSPECTOR",
                MODE_ANDROID_WIDGET to "APP WIDGET"
            )
        } else {
            listOf(
                MODE_EMPTY to "EMPTY",
                MODE_APP_AND_CAT to "APP + CAT"
            )
        }

    val HUD_MODE_OPTIONS_ROW2: List<Pair<String, String>>
        get() = if (NightlyFeatures.isCategoryCruiseHudWidgetsEnabled) {
            listOf(
                MODE_LS_SCREEN_TIME to com.sbf.lightspeed.system.lsString(R.string.hud_screen_time).ifBlank { "SCREEN TIME" },
                MODE_LS_BATTERY_SYSTEM to com.sbf.lightspeed.system.lsString(R.string.hud_battery_sys).ifBlank { "BATTERY & SYS" }
            )
        } else {
            emptyList()
        }

    val ALL_HUD_MODE_OPTIONS: List<Pair<String, String>>
        get() = HUD_MODE_OPTIONS_ROW1 + HUD_MODE_OPTIONS_ROW2

    fun isExperimentalMode(mode: String): Boolean =
        mode == MODE_ANDROID_WIDGET ||
        mode == MODE_LS_SCREEN_TIME ||
        mode == MODE_LS_BATTERY_SYSTEM ||
        mode == MODE_LS_PRIVACY

    val TIME_SCOPE_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "sec" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_sector).ifBlank { "SECTOR" },
            "dev" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_device).ifBlank { "DEVICE" }
        )

    /**
     * Screen Time spans. `1d`/`cwk`/`cmo`/`cyr` are fixed calendar windows (today, this week per the week-cycle
     * mode, this month, this year); `24h`/`7d`/`30d`/`365d` are rolling look-backs ending now. Tokens are persisted.
     */
    val TIME_SPAN_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "1d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_day).ifBlank { "DAY" },
            "cwk" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_wk).ifBlank { "WK" },
            "cmo" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_mo).ifBlank { "MO" },
            "cyr" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_yr).ifBlank { "YR" },
            "24h" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_roll_24h).ifBlank { "24H" },
            "7d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_roll_7d).ifBlank { "7D" },
            "30d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_roll_30d).ifBlank { "30D" },
            "365d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_roll_365d).ifBlank { "365D" }
        )

    // Token "chart" is a persisted value and must never be renamed; it now renders the graph-free battery readout.
    val BATTERY_MODE_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "chart" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_battery).ifBlank { "BATTERY" },
            "apps" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_apps).ifBlank { "APPS" },
            "system" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_system).ifBlank { "SYSTEM" },
            "vitals" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_vitals).ifBlank { "VITALS" }
        )

    val BATTERY_SPAN_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "last_charge" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_last_chg).ifBlank { "LAST CHG" },
            "today" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_today).ifBlank { "TODAY" },
            "3d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_3day).ifBlank { "3-DAY" },
            "7d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_7day).ifBlank { "7-DAY" }
        )

    val SYSTEM_SPAN_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "1h" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_1h).ifBlank { "1H" },
            "3h" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_3h).ifBlank { "3H" },
            "today" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_today).ifBlank { "TODAY" },
            "3d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_3day).ifBlank { "3-DAY" },
            "7d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_7day).ifBlank { "7-DAY" },
            "30d" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_30day).ifBlank { "30-DAY" }
        )

    val PRIVACY_VIEW_OPTIONS: List<Pair<String, String>>
        get() = listOf(
            "alerts" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_alerts).ifBlank { "ALERTS" },
            "firewall" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_firewall).ifBlank { "FIREWALL" },
            "score" to com.sbf.lightspeed.system.lsString(R.string.hud_opt_score).ifBlank { "SCORE" }
        )

    internal val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    internal val usageCacheBySpan = ConcurrentHashMap<String, Map<String, Long>>()
    internal val usageAvailableSpanMsBySpan = ConcurrentHashMap<String, Long>()
    /** Where each span's last figure came from (system events/buckets vs Lightspeed persistent memory). */
    internal val usageSourceBySpan = ConcurrentHashMap<String, com.sbf.lightspeed.system.UsageWindowEngine.WindowResult>()

    /** Short source tag for [span] (e.g. SYSTEM, LS MEMORY, SYSTEM + LS MEMORY) or null when unknown. */
    fun getUsageSourceTag(span: String): String? {
        val r = usageSourceBySpan[span] ?: return null
        val base = when (r.source) {
            com.sbf.lightspeed.system.UsageWindowEngine.SourceKind.SYSTEM -> com.sbf.lightspeed.system.lsString(R.string.hud_src_system).ifBlank { "SYSTEM" }
            com.sbf.lightspeed.system.UsageWindowEngine.SourceKind.SHIZUKU -> "SHIZUKU"
            com.sbf.lightspeed.system.UsageWindowEngine.SourceKind.MEMORY -> com.sbf.lightspeed.system.lsString(R.string.hud_src_memory).ifBlank { "LS MEMORY" }
            com.sbf.lightspeed.system.UsageWindowEngine.SourceKind.MIXED -> com.sbf.lightspeed.system.lsString(R.string.hud_src_mixed).ifBlank { "SYSTEM + LS MEMORY" }
            com.sbf.lightspeed.system.UsageWindowEngine.SourceKind.NONE -> return null
        }
        return base
    }
    @Volatile internal var lastUnplugTimestampMs: Long = 0L
    @Volatile internal var hasObservedRealUnplug: Boolean = false
    @Volatile internal var wasLastSnapshotCharging: Boolean? = null
    @Volatile internal var lastRefreshMs = 0L

    fun getAvailableUsageSpanMs(span: String): Long = usageAvailableSpanMsBySpan[span] ?: 0L

    fun isSpanPartial(span: String): Boolean = when (span) {
        "3d" -> {
            val avail = usageAvailableSpanMsBySpan["3d"] ?: 0L
            avail > 0L && avail < (3L * 24L - 4L) * 3_600_000L
        }
        "7d" -> {
            val avail = usageAvailableSpanMsBySpan["7d"] ?: 0L
            avail > 0L && avail < (7L * 24L - 4L) * 3_600_000L
        }
        "30d" -> {
            val avail = usageAvailableSpanMsBySpan["30d"] ?: 0L
            avail > 0L && avail < (30L * 24L - 12L) * 3_600_000L
        }
        "last_charge" -> !hasObservedRealUnplug
        else -> false
    }

    fun getScreenTimeIgnoredPackages(context: Context): Set<String> {
        return com.sbf.lightspeed.system.ScreenTimeExclusions.effectiveIgnored(context, context.defaultPrefs())
    }

    /** Raw persisted per-widget device filter (`this` | `all` | `dev:<id>`); survives restarts and missing devices. */
    private fun readStoredDeviceFilter(context: Context, categoryId: String?, slotIndex: Int): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_DEVICE_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_DEVICE_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_DEVICE_PREFIX + "global",
            defaultValue = "this"
        )

    fun setScreenTimeDeviceFilter(context: Context, categoryId: String?, slotIndex: Int, filter: String) {
        writeSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_DEVICE_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_DEVICE_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_DEVICE_PREFIX + "global",
            value = filter
        )
    }

    /** Effective filter for display: a stored `dev:<id>` that is currently absent resolves to `this` without erasing the choice. */
    fun getScreenTimeDeviceFilter(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val current = readStoredDeviceFilter(context, categoryId, slotIndex)
        if (current == "this" || current == "all") return current
        val remote = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getRemoteScreenTimeSnapshots(context)
        return if (remote.any { "dev:${it.deviceId}" == current }) current else "this"
    }

    fun cycleScreenTimeDeviceFilter(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val remote = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getRemoteScreenTimeSnapshots(context)
        if (remote.isEmpty()) return "this"
        val options = buildList {
            add("this")
            remote.sortedBy { it.deviceName.ifBlank { it.deviceId } }.forEach { add("dev:${it.deviceId}") }
            add("all")
        }
        val cur = getScreenTimeDeviceFilter(context, categoryId, slotIndex)
        val idx = options.indexOf(cur).let { if (it >= 0) it else 0 }
        val next = options[(idx + 1) % options.size]
        setScreenTimeDeviceFilter(context, categoryId, slotIndex, next)
        notifyHudEnteredView()
        return next
    }

    fun getScreenTimeDeviceFilterLabel(context: Context, filter: String): String = when {
        filter == "all" -> "ALL DEVICES"
        filter.startsWith("dev:") -> {
            val id = filter.removePrefix("dev:")
            val snap = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
                .getRemoteScreenTimeSnapshots(context)
                .firstOrNull { it.deviceId == id }
            (snap?.deviceName?.takeIf { it.isNotBlank() } ?: id).uppercase()
        }
        else -> "THIS DEVICE"
    }
    @Volatile var hasBatterySnapshot: Boolean = false
        internal set
    @Volatile internal var lastBatteryRefreshMs: Long = 0L
    @Volatile internal var isRefreshingBattery: Boolean = false
    internal val lastUsageRefreshMsBySpan = ConcurrentHashMap<String, Long>()
    internal val inFlightUsageSpans: MutableSet<String> = ConcurrentHashMap.newKeySet()

    data class ExternalStorageInfo(
        val label: String,          // e.g. "SD CARD", "USB OTG", "EXT DRIVE"
        val totalBytes: Long,
        val usedBytes: Long,
        val freeBytes: Long,
        val totalGb: Int,
        val usedGb: Int,
        val freeGb: Int,
        val healthState: String = "HEALTHY" // "HEALTHY", "READ_ONLY", "CORRUPT", "CHECKING"
    )

    fun formatStorageSize(bytes: Long, fallbackGb: Int = 0): String {
        if (bytes <= 0L) {
            return if (fallbackGb > 0) "${fallbackGb}G" else "0G"
        }
        val tb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0 * 1024.0)
        if (tb >= 0.95) {
            return String.format(Locale.US, "%.1fT", tb)
        }
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 10.0) {
            "${gb.roundToInt()}G"
        } else {
            String.format(Locale.US, "%.1fG", gb)
        }
    }

    fun formatTrafficSize(bytes: Long): String {
        if (bytes <= 0L) return "0B"
        if (bytes < 1024L) return "${bytes}B"
        val kb = bytes.toDouble() / 1024.0
        if (bytes < 1024L * 1024L) return "${kb.roundToInt().coerceAtLeast(1)}K"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        if (bytes < 1024L * 1024L * 1024L) {
            return if (mb >= 10.0) "${mb.roundToInt()}M" else String.format(Locale.US, "%.1fM", mb)
        }
        val tb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0 * 1024.0)
        if (tb >= 0.95) return String.format(Locale.US, "%.1fT", tb)
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 10.0) "${gb.roundToInt()}G" else String.format(Locale.US, "%.1fG", gb)
    }

    data class AppBatteryDrainEntry(
        val packageName: String,
        val label: String,
        val drainPct: Float,
        val drainMah: Float
    )

    @Volatile var shizukuBatteryDrainApps: List<AppBatteryDrainEntry> = emptyList()
        internal set
    @Volatile var hasShizukuBatteryDrainSnapshot: Boolean = false
        internal set
    @Volatile internal var lastShizukuBatteryDrainRefreshMs: Long = 0L
    @Volatile internal var isRefreshingShizukuBatteryDrain: Boolean = false

    data class BatterySnapshot(
        val levelPct: Int = 0,
        val isCharging: Boolean = false,
        val wattageStr: String = "IDLE",
        val tempC: Int = 30,
        val voltageMv: Int = 3850,
        val usedRamGb: Double = 0.0,
        val totalRamGb: Double = 0.0,
        val ramPct: Int = 0,
        val freeIntGb: Int = 0,
        val totalIntGb: Int = 0,
        val usedIntGb: Int = 0,
        val totalIntBytes: Long = 0L,
        val usedIntBytes: Long = 0L,
        val freeIntBytes: Long = 0L,
        val freeSdGb: Int? = null,
        val externalStorage: ExternalStorageInfo? = null,
        val sinceChargeScrn: String = "--",
        val sevenDayDailyAvgHrs: Double = 0.0,
        val swapUsedBytes: Long = 0L,
        val swapTotalBytes: Long = 0L,
        val awakePct: Int = 0,          // share of time since boot the CPU was awake (uptime / elapsed realtime)
        val mobileBytes: Long = -1L,    // mobile data rx+tx since boot, -1 when unsupported
        val wifiBytes: Long = -1L,      // non-mobile rx+tx since boot, -1 when unsupported
        val mobileRxBytes: Long = -1L,
        val mobileTxBytes: Long = -1L,
        val wifiRxBytes: Long = -1L,
        val wifiTxBytes: Long = -1L,
        val screenOneHourMs: Long = 0L, // real foreground time from usage stats (last 1h)
        val screenThreeHourMs: Long = 0L, // real foreground time from usage stats (last 3h)
        val screenTodayMs: Long = 0L,   // real foreground time from usage stats (last day)
        val screenThreeDayMs: Long = 0L, // real foreground time from usage stats (last 3 days)
        val screenSevenDayMs: Long = 0L,// real foreground time from usage stats (last 7 days)
        val screenThirtyDayMs: Long = 0L, // real foreground time from usage stats (last 30 days)
        val chargeMah: Int = -1,        // current battery charge in mAh (-1 if unavailable)
        val designCapacityMah: Int = -1,// full design capacity in mAh (-1 if unavailable)
        val healthLabel: String = "GOOD",
        val cycleCount: Int = -1,
        val systemCycleCount: Int = -1,
        val lightspeedCycleCount: Int = 0,
        val cycleSourceTag: String = "",
        val peakChargeWatts: Float = -1f,
        val minChargeWatts: Float = -1f,
        val chgPeakMinStr: String = "IDLE",
        val estRemainingStr: String = "--"
    )

    /** Real manifest & grant-state privacy profile of an app. */
    data class AppPrivacyProfile(
        val score: Int,
        val hasInternet: Boolean,
        val flags: List<String>,
        val grantedCount: Int = 0,
        val requestedSensitiveCount: Int = 0,
        val isFirewallEnforced: Boolean = false,
        val checks: List<PrivacyCheckResult> = emptyList(),
        val criticalCapApplied: Int? = null,
        val isLanBlocked: Boolean = false
    ) {
        val summary: String get() = if (flags.isEmpty()) "OFFLINE" else flags.take(4).joinToString("+")
    }

    /** Everything the Focused App Inspector shows about one app. */
    data class FocusedAppTelemetry(
        val packageName: String,
        val label: String,
        val profile: AppPrivacyProfile,
        val screenTimeTodayMs: Long?,   // null when usage access is not granted
        val alertCount: Int,
        val firewallBlocked: Boolean
    )

    @Volatile var latestBatterySnapshot: BatterySnapshot = BatterySnapshot()
        internal set

    @Volatile internal var wasChargingSession: Boolean = false
    @Volatile internal var sessionPeakChargeWatts: Float = -1f
    @Volatile internal var sessionMinChargeWatts: Float = -1f
    @Volatile internal var sessionPeakDischargeWatts: Float = -1f
    @Volatile internal var cachedDesignCapacityMah: Int = -1

    @Volatile var onSnapshotUpdated: (() -> Unit)? = null

    // Telemetry Refresh & Entrance State (immediate truthful readout without fake digit-scrambling)
    @Volatile var isRefreshingTelemetry: Boolean = false
        internal set
    @Volatile private var lastHudCategoryId: String = ""

    fun notifyHudEnteredView() {
        // Intentional no-op: telemetry snaps directly to real values on arrival.
    }

    fun resetHudEntranceState() {
        lastHudCategoryId = ""
        onSnapshotUpdated = null
    }

    fun onHudFrameDrawn(categoryId: String, context: Context? = null, hasScreenTime: Boolean = false) {
        if (categoryId != lastHudCategoryId) {
            lastHudCategoryId = categoryId
            // Enter-view: one throttled, Screen-Time-only SAF pass (no timers, no idle cost).
            if (hasScreenTime && context != null) {
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.requestScreenTimePull(context)
            }
        }
    }

    fun isDigitFlipActive(): Boolean = false

    fun flipDigitsIfActive(text: String, seedOffset: Int = 0): String = text

    fun scrambleDigits(text: String, seedOffset: Int = 0): String {
        val tick = (android.os.SystemClock.uptimeMillis() / 16L).toInt()
        if (text == "--" || text.startsWith("0m")) {
            val d1 = ((tick + seedOffset * 7) and 0x7FFFFFFF) % 9 + 1
            val d2 = ((tick * 3 + seedOffset * 13) and 0x7FFFFFFF) % 10
            val suffix = if (text.startsWith("0m")) text.removePrefix("0m") else ""
            return "${d1}${d2}m$suffix"
        }
        val sb = StringBuilder(text.length)
        for (i in text.indices) {
            val c = text[i]
            if (c in '0'..'9') {
                val scrambled = ((tick + i * 7 + seedOffset * 13) and 0x7FFFFFFF) % 10
                sb.append(('0'.code + scrambled).toChar())
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Maps legacy item types (app_only, ls_privacy) onto the unified Focused App Inspector type. */
    fun canonicalHudType(raw: String): String = when (raw) {
        MODE_APP_ONLY, MODE_LS_PRIVACY -> MODE_APP_AND_CAT
        else -> raw
    }

    fun normalizeHudMode(raw: String?): String {
        return when (raw) {
            MODE_EMPTY, "empty" -> MODE_EMPTY
            MODE_APP_AND_CAT, "focused_app", "app_and_cat" -> MODE_APP_AND_CAT
            MODE_APP_ONLY, "app_only" -> MODE_APP_AND_CAT
            MODE_LS_SCREEN_TIME, "pod_screen_time" -> MODE_LS_SCREEN_TIME
            MODE_LS_BATTERY_SYSTEM, "pod_system_vitals" -> MODE_LS_BATTERY_SYSTEM
            MODE_LS_PRIVACY, "pod_privacy_shield" -> MODE_APP_AND_CAT
            MODE_ANDROID_WIDGET, "android_widget", "widget" -> MODE_ANDROID_WIDGET
            else -> MODE_APP_AND_CAT
        }
    }

    fun defaultHudModeForCategory(categoryId: String): String {
        // Every category ships with Focused App Inspector enabled by default in both Cruise & Grid modes.
        return MODE_APP_AND_CAT
    }

    fun getCategoryHudMode(context: Context, categoryId: String): String {
        val saved = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_CATEGORY_HUD_MODE_PREFIX + categoryId,
            null
        )
        val mode = if (!saved.isNullOrBlank()) normalizeHudMode(saved) else defaultHudModeForCategory(categoryId)
        return if (!NightlyFeatures.isCategoryCruiseHudWidgetsEnabled && isExperimentalMode(mode)) {
            MODE_APP_AND_CAT
        } else {
            mode
        }
    }

    fun setCategoryHudMode(context: Context, categoryId: String, mode: String) {
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_CATEGORY_HUD_MODE_PREFIX + categoryId, mode)
            .apply()
        refreshTelemetryAsync(context, force = true)
    }

    fun getCategoryHudSlot2Mode(context: Context, categoryId: String): String {
        val saved = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_MODE_PREFIX + categoryId,
            null
        )
        val mode = if (!saved.isNullOrBlank()) normalizeHudMode(saved) else MODE_EMPTY
        return if (!NightlyFeatures.isCategoryCruiseHudWidgetsEnabled && isExperimentalMode(mode)) {
            MODE_EMPTY
        } else {
            mode
        }
    }

    fun setCategoryHudSlot2Mode(context: Context, categoryId: String, mode: String) {
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_MODE_PREFIX + categoryId, mode)
            .apply()
        refreshTelemetryAsync(context, force = true)
    }

    /**
     * Resolves a per-category, per-slot preference key so slots 1, 2, and 3+
     * stay isolated from one another without altering slot 1/2 key formats.
     */
    private fun resolveSlotPrefKey(
        slot1Prefix: String,
        slot2Prefix: String,
        categoryId: String,
        slotIndex: Int
    ): String = when {
        slotIndex <= 1 -> slot1Prefix + categoryId
        slotIndex == 2 -> slot2Prefix + categoryId
        else -> "${slot1Prefix}slot${slotIndex}_$categoryId"
    }

    private fun readSlotStringPref(
        context: Context,
        categoryId: String?,
        slotIndex: Int,
        slot1Prefix: String,
        slot2Prefix: String,
        globalKey: String,
        defaultValue: String
    ): String {
        val prefs = context.defaultPrefs()
        if (!categoryId.isNullOrBlank()) {
            val slotKey = resolveSlotPrefKey(slot1Prefix, slot2Prefix, categoryId, slotIndex)
            if (prefs.contains(slotKey)) {
                return prefs.getString(slotKey, defaultValue) ?: defaultValue
            }
        }
        return prefs.getString(globalKey, defaultValue) ?: defaultValue
    }

    private fun writeSlotStringPref(
        context: Context,
        categoryId: String?,
        slotIndex: Int,
        slot1Prefix: String,
        slot2Prefix: String,
        globalKey: String,
        value: String
    ) {
        val targetKey = if (!categoryId.isNullOrBlank()) {
            resolveSlotPrefKey(slot1Prefix, slot2Prefix, categoryId, slotIndex)
        } else {
            globalKey
        }
        context.defaultPrefs().edit().putString(targetKey, value).apply()
    }

    fun getTimeScope(context: Context, categoryId: String? = null, slotIndex: Int = 1): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SCOPE_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_SCOPE_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SCOPE,
            defaultValue = "dev"
        )

    fun setTimeScope(context: Context, categoryId: String?, scope: String, slotIndex: Int = 1) {
        writeSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SCOPE_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_SCOPE_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SCOPE,
            value = scope
        )
    }

    fun cycleTimeScope(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val current = getTimeScope(context, categoryId, slotIndex)
        val idx = TIME_SCOPE_OPTIONS.indexOfFirst { it.first == current }.let { if (it >= 0) it else 0 }
        val next = TIME_SCOPE_OPTIONS[(idx + 1) % TIME_SCOPE_OPTIONS.size].first
        setTimeScope(context, categoryId, next, slotIndex)
        notifyHudEnteredView()
        return next
    }

    fun getTimeSpan(context: Context, categoryId: String? = null, slotIndex: Int = 1): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SPAN_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_SPAN_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SPAN,
            defaultValue = "1d"
        )

    fun setTimeSpan(context: Context, categoryId: String?, span: String, slotIndex: Int = 1) {
        val editor = context.defaultPrefs().edit()
        if (!categoryId.isNullOrBlank()) {
            editor.putString(
                resolveSlotPrefKey(
                    LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SPAN_PREFIX,
                    LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_SPAN_PREFIX,
                    categoryId,
                    slotIndex
                ),
                span
            )
        } else {
            editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SPAN, span)
        }
        editor.apply()
        refreshTelemetryAsync(
            context = context,
            force = true,
            activeCategoryId = categoryId,
            activeModes = setOf(MODE_LS_SCREEN_TIME)
        )
    }

    /** Cycles Day -> Week -> Month -> Year, keeping the Rolling/Fixed mode of the current token. */
    fun cycleTimeSpan(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val next = com.sbf.lightspeed.system.ScreenTimeSpanModel.cycleSpan(getTimeSpan(context, categoryId, slotIndex))
        setTimeSpan(context, categoryId, next, slotIndex)
        notifyHudEnteredView()
        return next
    }

    /** Flips the current span between its Fixed calendar window and its Rolling look-back. */
    fun toggleTimeSpanMode(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val next = com.sbf.lightspeed.system.ScreenTimeSpanModel.toggleMode(getTimeSpan(context, categoryId, slotIndex))
        setTimeSpan(context, categoryId, next, slotIndex)
        notifyHudEnteredView()
        return next
    }

    /** Header chip text such as `WK · ROLL` / `MO · FIX`. */
    fun timeSpanChipLabel(token: String): String {
        val p = com.sbf.lightspeed.system.ScreenTimeSpanModel.parse(token)
        val span = when (p.span) {
            com.sbf.lightspeed.system.ScreenTimeSpanModel.Span.DAY -> com.sbf.lightspeed.system.lsString(R.string.hud_opt_day).ifBlank { "DAY" }
            com.sbf.lightspeed.system.ScreenTimeSpanModel.Span.WEEK -> com.sbf.lightspeed.system.lsString(R.string.hud_opt_wk).ifBlank { "WK" }
            com.sbf.lightspeed.system.ScreenTimeSpanModel.Span.MONTH -> com.sbf.lightspeed.system.lsString(R.string.hud_opt_mo).ifBlank { "MO" }
            com.sbf.lightspeed.system.ScreenTimeSpanModel.Span.YEAR -> com.sbf.lightspeed.system.lsString(R.string.hud_opt_yr).ifBlank { "YR" }
        }
        val mode = if (p.rolling) com.sbf.lightspeed.system.lsString(R.string.hud_span_mode_roll) else com.sbf.lightspeed.system.lsString(R.string.hud_span_mode_fixed)
        return "$span · $mode"
    }

    fun getBatteryMode(context: Context, categoryId: String? = null, slotIndex: Int = 1): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_MODE_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE,
            defaultValue = "chart"
        )

    fun setBatteryMode(context: Context, categoryId: String?, mode: String, slotIndex: Int = 1) {
        val editor = context.defaultPrefs().edit()
        if (!categoryId.isNullOrBlank()) {
            editor.putString(
                resolveSlotPrefKey(
                    LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX,
                    LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_MODE_PREFIX,
                    categoryId,
                    slotIndex
                ),
                mode
            )
        } else {
            editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE, mode)
        }
        editor.apply()
    }

    fun cycleBatteryMode(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val current = getBatteryMode(context, categoryId, slotIndex)
        val idx = BATTERY_MODE_OPTIONS.indexOfFirst { it.first == current }.let { if (it >= 0) it else 0 }
        val next = BATTERY_MODE_OPTIONS[(idx + 1) % BATTERY_MODE_OPTIONS.size].first
        setBatteryMode(context, categoryId, next, slotIndex)
        notifyHudEnteredView()
        refreshTelemetryAsync(
            context = context,
            force = true,
            activeCategoryId = categoryId,
            activeModes = setOf(MODE_LS_BATTERY_SYSTEM)
        )
        return next
    }

    fun getBatterySpan(context: Context, categoryId: String? = null, slotIndex: Int = 1): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_SPAN_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN,
            defaultValue = "last_charge"
        )

    fun setBatterySpan(context: Context, categoryId: String?, span: String, slotIndex: Int = 1) {
        val editor = context.defaultPrefs().edit()
        if (!categoryId.isNullOrBlank()) {
            editor.putString(
                resolveSlotPrefKey(
                    LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN_PREFIX,
                    LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_SPAN_PREFIX,
                    categoryId,
                    slotIndex
                ),
                span
            )
        } else {
            editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN, span)
        }
        editor.apply()
        refreshTelemetryAsync(
            context = context,
            force = true,
            activeCategoryId = categoryId,
            activeModes = setOf(MODE_LS_BATTERY_SYSTEM)
        )
    }

    fun cycleBatterySpan(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val current = getBatterySpan(context, categoryId, slotIndex)
        val mode = getBatteryMode(context, categoryId, slotIndex)
        val next = if (mode == "system") {
            val normalized = if (SYSTEM_SPAN_OPTIONS.any { it.first == current }) current else "today"
            val idx = SYSTEM_SPAN_OPTIONS.indexOfFirst { it.first == normalized }.let { if (it >= 0) it else 0 }
            SYSTEM_SPAN_OPTIONS[(idx + 1) % SYSTEM_SPAN_OPTIONS.size].first
        } else {
            val idx = BATTERY_SPAN_OPTIONS.indexOfFirst { it.first == current }.let { if (it >= 0) it else 0 }
            BATTERY_SPAN_OPTIONS[(idx + 1) % BATTERY_SPAN_OPTIONS.size].first
        }
        setBatterySpan(context, categoryId, next, slotIndex)
        notifyHudEnteredView()
        return next
    }

    fun getPrivacyView(context: Context, categoryId: String? = null, slotIndex: Int = 1): String =
        readSlotStringPref(
            context = context,
            categoryId = categoryId,
            slotIndex = slotIndex,
            slot1Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_PRIVACY_VIEW_PREFIX,
            slot2Prefix = LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_PRIVACY_VIEW_PREFIX,
            globalKey = LightspeedPreferences.KEY_CATEGORY_HUD_PRIVACY_VIEW,
            defaultValue = "alerts"
        )

    fun setPrivacyView(context: Context, categoryId: String?, view: String, slotIndex: Int = 1) {
        val editor = context.defaultPrefs().edit()
        if (!categoryId.isNullOrBlank()) {
            editor.putString(
                resolveSlotPrefKey(
                    LightspeedPreferences.KEY_CATEGORY_HUD_PRIVACY_VIEW_PREFIX,
                    LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_PRIVACY_VIEW_PREFIX,
                    categoryId,
                    slotIndex
                ),
                view
            )
        } else {
            editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_PRIVACY_VIEW, view)
        }
        editor.apply()
    }

    fun cyclePrivacyView(context: Context, categoryId: String? = null, slotIndex: Int = 1): String {
        val current = getPrivacyView(context, categoryId, slotIndex)
        val idx = PRIVACY_VIEW_OPTIONS.indexOfFirst { it.first == current }.let { if (it >= 0) it else 0 }
        val next = PRIVACY_VIEW_OPTIONS[(idx + 1) % PRIVACY_VIEW_OPTIONS.size].first
        setPrivacyView(context, categoryId, next, slotIndex)
        return next
    }

    /** LEGACY (read-only): old per-category visibility flag, used only to seed per-widget scope when migrating tokens. */
    fun isHudInsideCategoryOnly(context: Context, categoryId: String? = null): Boolean {
        val prefs = context.defaultPrefs()
        if (categoryId != null && prefs.contains(LightspeedPreferences.KEY_CATEGORY_HUD_INSIDE_ONLY_PREFIX + categoryId)) {
            return prefs.getBoolean(LightspeedPreferences.KEY_CATEGORY_HUD_INSIDE_ONLY_PREFIX + categoryId, false)
        }
        return prefs.getBoolean(LightspeedPreferences.KEY_HUD_INSIDE_CATEGORY_ONLY, false)
    }

    fun isNetFirewallSupported(sdkInt: Int = android.os.Build.VERSION.SDK_INT): Boolean =
        LightspeedFirewallEngine.isNetFirewallSupported(sdkInt)

    fun isLanFirewallSupported(sdkInt: Int = android.os.Build.VERSION.SDK_INT): Boolean =
        LightspeedFirewallEngine.isLanFirewallSupported(sdkInt)

    fun isAppFirewallBlocked(context: Context, packageName: String): Boolean =
        LightspeedFirewallEngine.isAppFirewallBlocked(context, packageName)

    fun isAppLanBlocked(context: Context, packageName: String): Boolean =
        LightspeedFirewallEngine.isAppLanBlocked(context, packageName)

    fun hasAnyFirewallRestrictions(context: Context): Boolean =
        LightspeedFirewallEngine.hasAnyFirewallRestrictions(context)

    fun toggleAppLanFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) = LightspeedFirewallEngine.toggleAppLanFirewall(context, packageName, appLabel, onComplete)

    fun toggleAppFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) = LightspeedFirewallEngine.toggleAppFirewall(context, packageName, appLabel, onComplete)

    fun isBgDataFirewallSupported(context: Context): Boolean =
        LightspeedFirewallEngine.isBgDataFirewallSupported(context)

    fun isAppBgDataBlocked(context: Context, packageName: String): Boolean =
        LightspeedFirewallEngine.isAppBgDataBlocked(context, packageName)

    fun toggleAppBgDataFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) = LightspeedFirewallEngine.toggleAppBgDataFirewall(context, packageName, appLabel, onComplete)

    fun isAppAllBgBlocked(context: Context, packageName: String): Boolean =
        LightspeedFirewallEngine.isAppAllBgBlocked(context, packageName)

    fun toggleAppAllBgFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) = LightspeedFirewallEngine.toggleAppAllBgFirewall(context, packageName, appLabel, onComplete)

    internal fun buildFirewallRestorePlan(
        netBlocked: Set<String>,
        lanBlocked: Set<String>,
        netSupported: Boolean = isNetFirewallSupported(),
        lanSupported: Boolean = isLanFirewallSupported()
    ) = LightspeedFirewallEngine.buildFirewallRestorePlan(netBlocked, lanBlocked, netSupported, lanSupported)

    fun restoreAllFirewallRules(
        context: Context,
        onComplete: (() -> Unit)? = null
    ) = LightspeedFirewallEngine.restoreAllFirewallRules(context, onComplete)

    fun refreshTelemetryAsync(
        context: Context,
        force: Boolean = false,
        activeCategoryId: String? = null,
        activeModes: Set<String>? = null,
        includeUsage: Boolean = true
    ) {
        if (activeModes == null || MODE_LS_SCREEN_TIME in activeModes) {
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleAutoPull(context)
        }
        LightspeedCruiseHudTelemetryPoller.refreshTelemetryAsync(
            context = context,
            force = force,
            activeCategoryId = activeCategoryId,
            activeModes = activeModes,
            includeUsage = includeUsage
        )
    }

    /** Granted-state permission & network privacy profile for [packageName] (short TTL cached). */
    fun getAppPrivacyProfile(context: Context, packageName: String): AppPrivacyProfile =
        LightspeedPrivacyProfiler.getProfile(context, packageName)

    fun isTempFahrenheit(context: Context): Boolean =
        context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_VITALS_TEMP_UNIT_FAHRENHEIT, false)

    fun toggleTempUnit(context: Context): Boolean {
        val next = !isTempFahrenheit(context)
        context.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_VITALS_TEMP_UNIT_FAHRENHEIT, next)
            .apply()
        return next
    }

    fun formatTemp(context: Context, tempC: Int): String {
        return if (isTempFahrenheit(context)) {
            val tempF = ((tempC * 9f / 5f) + 32f).roundToInt()
            "${tempF}°F"
        } else {
            "${tempC}°C"
        }
    }

    /** Real telemetry for the Focused App Inspector and the long-press menu header. */
    fun focusedAppTelemetry(context: Context, packageName: String, label: String): FocusedAppTelemetry {
        LightspeedNotificationListener.ensureAlertsLoaded(context)
        val usage = usageCacheBySpan["1d"]
        val hasAccess = LightspeedUsageStats.hasUsageAccess(context)
        return FocusedAppTelemetry(
            packageName = packageName,
            label = label,
            profile = getAppPrivacyProfile(context, packageName),
            screenTimeTodayMs = if (hasAccess && usage != null) (usage[packageName] ?: 0L) else null,
            alertCount = LightspeedNotificationListener.recentAlerts.filter { it.packageName == packageName }.sumOf { it.count },
            firewallBlocked = isAppFirewallBlocked(context, packageName)
        )
    }

    /** Long-span duration (`2d 22h`, `3w 2d`, `2mo 1w`); use for Screen Time hero totals. */
    fun formatDurationSpan(millis: Long): String =
        com.sbf.lightspeed.system.UsageDurationFormatter.format(millis)

    fun formatDurationCompact(millis: Long): String {
        val totalMinutes = (millis / 60_000L).coerceAtLeast(0L)
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
    }

    fun getUsageMap(span: String): Map<String, Long> = usageCacheBySpan[span] ?: emptyMap()

    fun getShizukuBatteryDrainApps(context: Context, span: String): List<AppBatteryDrainEntry> {
        if (!ElevatedTaskCloser.isShizukuActive) return emptyList()
        return LightspeedShizukuBatteryDrainStore.getEntriesForSpan(context, span)
    }

    val WEEK_CYCLE_MODES = listOf(
        LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE,
        LightspeedPreferences.WEEK_CYCLE_SATURDAY,
        LightspeedPreferences.WEEK_CYCLE_SUNDAY,
        LightspeedPreferences.WEEK_CYCLE_MONDAY,
        LightspeedPreferences.WEEK_CYCLE_MONTHLY_7DAY
    )

    fun defaultWeekCycleMode(): String = LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE

    fun resolveConcreteWeekCycleMode(mode: String): String =
        if (mode == LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE) {
            when (Calendar.getInstance().firstDayOfWeek) {
                Calendar.SATURDAY -> LightspeedPreferences.WEEK_CYCLE_SATURDAY
                Calendar.SUNDAY -> LightspeedPreferences.WEEK_CYCLE_SUNDAY
                else -> LightspeedPreferences.WEEK_CYCLE_MONDAY
            }
        } else {
            mode
        }

    fun getWeekCycleMode(context: Context): String {
        val saved = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE,
            null
        )
        return if (saved != null && saved in WEEK_CYCLE_MODES) saved else defaultWeekCycleMode()
    }

    fun setWeekCycleMode(context: Context, mode: String) {
        if (mode !in WEEK_CYCLE_MODES) return
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE, mode)
            .putLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, System.currentTimeMillis())
            .apply()
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }

    fun cycleWeekCycleMode(context: Context): String {
        val current = getWeekCycleMode(context)
        val idx = WEEK_CYCLE_MODES.indexOf(current).let { if (it >= 0) it else 0 }
        val next = WEEK_CYCLE_MODES[(idx + 1) % WEEK_CYCLE_MODES.size]
        setWeekCycleMode(context, next)
        return next
    }

    fun weekCycleShortLabel(mode: String): String = when (mode) {
        LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE -> lsString(R.string.wk_cycle_device_short).ifBlank { "AUTO" }
        LightspeedPreferences.WEEK_CYCLE_SATURDAY -> lsString(R.string.wk_cycle_sat_short).ifBlank { "SAT" }
        LightspeedPreferences.WEEK_CYCLE_SUNDAY -> lsString(R.string.wk_cycle_sun_short).ifBlank { "SUN" }
        LightspeedPreferences.WEEK_CYCLE_MONDAY -> lsString(R.string.wk_cycle_mon_short).ifBlank { "MON" }
        else -> lsString(R.string.wk_cycle_monthly_short).ifBlank { "1-7 MO" }
    }

    fun weekCycleFullLabel(mode: String): String = when (mode) {
        LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE -> lsString(R.string.wk_cycle_device_full).ifBlank { "Follow Device" }
        LightspeedPreferences.WEEK_CYCLE_SATURDAY -> lsString(R.string.wk_cycle_sat_full).ifBlank { "Week starts Saturday" }
        LightspeedPreferences.WEEK_CYCLE_SUNDAY -> lsString(R.string.wk_cycle_sun_full).ifBlank { "Week starts Sunday" }
        LightspeedPreferences.WEEK_CYCLE_MONDAY -> lsString(R.string.wk_cycle_mon_full).ifBlank { "Week starts Monday" }
        else -> lsString(R.string.wk_cycle_monthly_full).ifBlank { "Monthly 7-Day Cycle (1-7, 8-14, 15-21, 22-end)" }
    }

    fun computeWeekProgressRatio(calNow: Calendar, mode: String): Float {
        val resolved = resolveConcreteWeekCycleMode(mode)
        val minsToday = calNow.get(Calendar.HOUR_OF_DAY) * 60f + calNow.get(Calendar.MINUTE)
        if (resolved == LightspeedPreferences.WEEK_CYCLE_MONTHLY_7DAY) {
            val dayOfMonth = calNow.get(Calendar.DAY_OF_MONTH)
            val daysInMonth = calNow.getActualMaximum(Calendar.DAY_OF_MONTH).coerceAtLeast(28)
            val (cycleStart, cycleEnd) = when {
                dayOfMonth <= 7 -> 1 to 7
                dayOfMonth <= 14 -> 8 to 14
                dayOfMonth <= 21 -> 15 to 21
                else -> 22 to daysInMonth
            }
            val cycleDays = (cycleEnd - cycleStart + 1).coerceAtLeast(1)
            val dayInCycle = (dayOfMonth - cycleStart).coerceAtLeast(0)
            return ((dayInCycle * 1440f + minsToday) / (cycleDays * 1440f)).coerceIn(0.02f, 1f)
        }
        val startDow = when (resolved) {
            LightspeedPreferences.WEEK_CYCLE_SATURDAY -> Calendar.SATURDAY
            LightspeedPreferences.WEEK_CYCLE_SUNDAY -> Calendar.SUNDAY
            else -> Calendar.MONDAY
        }
        val dayInWeek = (calNow.get(Calendar.DAY_OF_WEEK) - startDow + 7) % 7
        return ((dayInWeek * 1440f + minsToday) / (7f * 1440f)).coerceIn(0.02f, 1f)
    }
}
