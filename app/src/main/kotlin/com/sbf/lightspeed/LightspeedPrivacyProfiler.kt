package com.sbf.lightspeed

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

enum class PrivacyCheckStatus {
    PASS,
    WARN,
    FAIL,
    MUTED,
    NA
}

enum class PrivacySettingsTarget {
    APP_PERMISSIONS,
    APP_DATA_USAGE,
    APP_INFO,
    SPECIAL_ACCESS
}

data class PrivacyCheckResult(
    val id: String,
    val label: String,
    val status: PrivacyCheckStatus,
    val deduction: Int,
    val isCritical: Boolean,
    val rationale: String,
    val settingsTarget: PrivacySettingsTarget
)

/**
 * Explainable offline 100-point privacy rubric backing Culprit Hunter and Category Cruise.
 *
 * Uses a transparent Pass / Warn / Fail / Muted / N/A rubric with explicit point deductions,
 * critical-finding score caps (45 with 1 unmuted critical Fail; 25 with 2+), per-check Mute
 * persistence, and 1-tap jumps to the relevant Android system settings screen.
 */
internal object LightspeedPrivacyProfiler {

    private const val CACHE_TTL_MS = 8_000L
    private const val SCORE_UNKNOWN = -1
    const val CRITICAL_CAP_SINGLE = 45
    const val CRITICAL_CAP_MULTIPLE = 25

    private data class CachedEntry(
        val capturedAtMs: Long,
        val profile: LightspeedCruiseHudPods.AppPrivacyProfile
    )

    internal data class RubricInputs(
        val requestedPermissions: Set<String>,
        val grantedPermissions: Set<String>,
        val isFirewallBlocked: Boolean,
        val isFirewallEnforced: Boolean,
        val isLanBlocked: Boolean = false,
        val isDebuggable: Boolean = false,
        val usesCleartextTraffic: Boolean = false,
        val allowBackup: Boolean = false,
        val targetSdkVersion: Int = 34,
        val trackerComponentCount: Int = 0,
        val mutedCheckIds: Set<String> = emptySet()
    )

    internal data class RubricOutcome(
        val score: Int,
        val hasInternet: Boolean,
        val flags: List<String>,
        val grantedSensitiveCount: Int,
        val requestedSensitiveCount: Int,
        val checks: List<PrivacyCheckResult>,
        val criticalCapApplied: Int?
    )

    private data class PermissionDomain(
        val id: String,
        val label: String,
        val tag: String,
        val weight: Int,
        val isCritical: Boolean,
        val rationale: String,
        val permissions: List<String>
    )

    private val sensitiveDomains = listOf(
        PermissionDomain(
            "mic", "Microphone", "MIC", 18, true,
            "App can record audio from the microphone.",
            listOf(Manifest.permission.RECORD_AUDIO)
        ),
        PermissionDomain(
            "sms", "SMS messages", "SMS", 18, true,
            "App can read or receive SMS verification codes and texts.",
            listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
        ),
        PermissionDomain(
            "call_log", "Call logs", "CALL", 15, true,
            "App can read your call history and phone numbers.",
            listOf(Manifest.permission.READ_CALL_LOG)
        ),
        PermissionDomain(
            "contacts", "Contacts", "CNT", 14, false,
            "App can read your address book contacts.",
            listOf(Manifest.permission.READ_CONTACTS)
        ),
        PermissionDomain(
            "camera", "Camera", "CAM", 12, false,
            "App can capture photos and video.",
            listOf(Manifest.permission.CAMERA)
        ),
        PermissionDomain(
            "calendar", "Calendar", "CAL", 8, false,
            "App can read your calendar events.",
            listOf(Manifest.permission.READ_CALENDAR)
        ),
        PermissionDomain(
            "body_sensors", "Body sensors", "BODY", 8, false,
            "App can access biometric or heart-rate sensors.",
            listOf(Manifest.permission.BODY_SENSORS, "android.permission.health.READ_HEART_RATE")
        ),
        PermissionDomain(
            "query_all_apps", "Installed app list", "APPS", 10, false,
            "App can enumerate every package installed on this device.",
            listOf("android.permission.QUERY_ALL_PACKAGES")
        )
    )

    private val storageFullPermissions = listOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO"
    )
    private const val PERM_MEDIA_LIMITED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
    private const val PERM_BG_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
    private const val PERM_AD_ID = "com.google.android.gms.permission.AD_ID"

    private val knownTrackerPrefixes = listOf(
        "com.facebook.ads.",
        "com.appsflyer.",
        "com.adjust.sdk.",
        "com.google.android.gms.measurement.",
        "com.google.firebase.analytics.",
        "com.unity3d.ads.",
        "com.applovin.",
        "com.ironsource.",
        "com.branch.referral.",
        "com.amplitude.",
        "com.mixpanel."
    )

    private val profileCache = ConcurrentHashMap<String, CachedEntry>()

    fun invalidate(packageName: String) {
        if (packageName.isNotBlank()) {
            profileCache.remove(packageName)
        }
    }

    fun invalidateAll() {
        profileCache.clear()
    }

    fun formatScore(score: Int): String = if (score < 0) "--" else "$score/100"

    fun scoreColor(score: Int, alpha: Int = 255): Int = when {
        score < 0 -> Color.argb(alpha, 165, 180, 200)
        score >= 80 -> Color.argb(alpha, 34, 197, 94)
        score >= 55 -> Color.argb(alpha, 245, 158, 11)
        else -> Color.argb(alpha, 239, 68, 68)
    }

    fun muteKey(packageName: String, checkId: String): String = "$packageName|$checkId"

    fun getMutedChecksForPackage(context: Context, packageName: String): Set<String> {
        val raw = context.defaultPrefs()
            .getStringSet(LightspeedPreferences.KEY_PRIVACY_MUTED_CHECKS, emptySet()) ?: emptySet()
        val prefix = "$packageName|"
        return raw.asSequence()
            .filter { it.startsWith(prefix) }
            .map { it.removePrefix(prefix) }
            .toSet()
    }

    fun toggleCheckMuted(context: Context, packageName: String, checkId: String): Boolean {
        val prefs = context.defaultPrefs()
        val current = prefs.getStringSet(LightspeedPreferences.KEY_PRIVACY_MUTED_CHECKS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val key = muteKey(packageName, checkId)
        val nowMuted = if (current.contains(key)) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        prefs.edit().putStringSet(LightspeedPreferences.KEY_PRIVACY_MUTED_CHECKS, current).apply()
        invalidate(packageName)
        return nowMuted
    }

    fun buildSettingsIntent(packageName: String, target: PrivacySettingsTarget): Intent {
        val pkgUri = Uri.parse("package:$packageName")
        return when (target) {
            PrivacySettingsTarget.APP_PERMISSIONS -> {
                Intent("android.intent.action.MANAGE_APP_PERMISSIONS").apply {
                    putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            PrivacySettingsTarget.APP_DATA_USAGE -> {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            PrivacySettingsTarget.SPECIAL_ACCESS -> {
                com.sbf.lightspeed.system.LightspeedPermissionIntents.buildUsageAccessIntents(packageName).first()
            }
            PrivacySettingsTarget.APP_INFO -> {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }
    }

    fun openSettingsForCheck(context: Context, packageName: String, target: PrivacySettingsTarget) {
        if (target == PrivacySettingsTarget.SPECIAL_ACCESS) {
            if (com.sbf.lightspeed.system.LightspeedPermissionIntents.openUsageAccessSettings(context, packageName)) return
        }
        val primary = buildSettingsIntent(packageName, target)
        try {
            context.startActivity(primary)
        } catch (_: Exception) {
            try {
                context.startActivity(buildSettingsIntent(packageName, PrivacySettingsTarget.APP_INFO))
            } catch (_: Exception) {}
        }
    }

    /**
     * Pure JVM-testable 100-point privacy rubric evaluator.
     */
    internal fun evaluatePrivacyRubric(input: RubricInputs): RubricOutcome {
        val requested = input.requestedPermissions
        val granted = input.grantedPermissions
        val muted = input.mutedCheckIds

        val hasInternet = Manifest.permission.INTERNET in requested
        val onlinePath = hasInternet && !input.isFirewallEnforced
        val localScale = if (onlinePath) 1.0f else 0.5f

        val activeFlags = mutableListOf<String>()
        if (hasInternet) activeFlags.add("NET")

        val checks = ArrayList<PrivacyCheckResult>(14)
        var requestedSensitive = 0
        var grantedSensitive = 0

        fun addCheck(
            id: String,
            label: String,
            rawStatus: PrivacyCheckStatus,
            rawDeduction: Int,
            isCritical: Boolean,
            rationale: String,
            target: PrivacySettingsTarget
        ) {
            val isMuted = id in muted && (rawStatus == PrivacyCheckStatus.WARN || rawStatus == PrivacyCheckStatus.FAIL)
            checks.add(
                PrivacyCheckResult(
                    id = id,
                    label = label,
                    status = if (isMuted) PrivacyCheckStatus.MUTED else rawStatus,
                    deduction = if (isMuted) 0 else rawDeduction,
                    isCritical = isCritical,
                    rationale = rationale,
                    settingsTarget = target
                )
            )
        }

        // 1. Network / Internet access
        when {
            !hasInternet -> addCheck(
                "internet", "Internet access", PrivacyCheckStatus.PASS, 0, false,
                "App declares no Internet permission and stays strictly offline.",
                PrivacySettingsTarget.APP_DATA_USAGE
            )
            input.isFirewallEnforced -> addCheck(
                "internet", "Internet access", PrivacyCheckStatus.PASS, 4, false,
                "Internet permission declared, currently blocked by Lightspeed firewall.",
                PrivacySettingsTarget.APP_DATA_USAGE
            )
            input.isFirewallBlocked -> addCheck(
                "internet", "Internet access", PrivacyCheckStatus.WARN, 10, false,
                "Marked blocked, but Shizuku is inactive so network traffic is not enforced.",
                PrivacySettingsTarget.APP_DATA_USAGE
            )
            else -> addCheck(
                "internet", "Internet access", PrivacyCheckStatus.WARN, 15, false,
                "App can transmit data over Wi-Fi or cellular networks.",
                PrivacySettingsTarget.APP_DATA_USAGE
            )
        }

        // 2. Location domain (evaluated once: Background > Fine > Coarse)
        val locRequested = PERM_BG_LOCATION in requested ||
            Manifest.permission.ACCESS_FINE_LOCATION in requested ||
            Manifest.permission.ACCESS_COARSE_LOCATION in requested
        if (locRequested) {
            requestedSensitive++
            when {
                PERM_BG_LOCATION in granted -> {
                    grantedSensitive++
                    activeFlags.add("LOC+")
                    val ded = (25 * localScale).roundToInt()
                    addCheck(
                        "location", "Background location", PrivacyCheckStatus.FAIL, ded, true,
                        "App can read device location even when closed in the background.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
                Manifest.permission.ACCESS_FINE_LOCATION in granted -> {
                    grantedSensitive++
                    activeFlags.add("LOC")
                    val ded = (15 * localScale).roundToInt()
                    addCheck(
                        "location", "Precise location", PrivacyCheckStatus.WARN, ded, false,
                        "App has access to precise GPS coordinates while in use.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
                Manifest.permission.ACCESS_COARSE_LOCATION in granted -> {
                    grantedSensitive++
                    activeFlags.add("LOC")
                    val ded = (10 * localScale).roundToInt()
                    addCheck(
                        "location", "Approximate location", PrivacyCheckStatus.WARN, ded, false,
                        "App has access to approximate network location.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
                else -> addCheck(
                    "location", "Location", PrivacyCheckStatus.PASS, 0, false,
                    "Location permission is requested but currently denied.",
                    PrivacySettingsTarget.APP_PERMISSIONS
                )
            }
        } else {
            addCheck(
                "location", "Location", PrivacyCheckStatus.NA, 0, false,
                "App does not request location permissions.",
                PrivacySettingsTarget.APP_PERMISSIONS
            )
        }

        // 3. Sensitive capability domains
        for (domain in sensitiveDomains) {
            val isReq = domain.permissions.any { it in requested }
            if (isReq) {
                requestedSensitive++
                if (domain.permissions.any { it in granted }) {
                    grantedSensitive++
                    activeFlags.add(domain.tag)
                    val ded = (domain.weight * localScale).roundToInt()
                    addCheck(
                        domain.id,
                        domain.label,
                        if (domain.isCritical) PrivacyCheckStatus.FAIL else PrivacyCheckStatus.WARN,
                        ded,
                        domain.isCritical,
                        domain.rationale,
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                } else {
                    addCheck(
                        domain.id, domain.label, PrivacyCheckStatus.PASS, 0, false,
                        "${domain.label} permission is requested but currently denied.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
            }
        }

        // 4. Storage / Media domain
        val storageRequested = storageFullPermissions.any { it in requested } || PERM_MEDIA_LIMITED in requested
        if (storageRequested) {
            requestedSensitive++
            when {
                storageFullPermissions.any { it in granted } -> {
                    grantedSensitive++
                    activeFlags.add("STRG")
                    addCheck(
                        "storage", "Shared media & files", PrivacyCheckStatus.WARN,
                        (10 * localScale).roundToInt(), false,
                        "App can read your shared photos, videos, or audio files.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
                PERM_MEDIA_LIMITED in granted -> {
                    grantedSensitive++
                    activeFlags.add("STRG")
                    addCheck(
                        "storage", "Selected media", PrivacyCheckStatus.PASS,
                        (4 * localScale).roundToInt(), false,
                        "Scoped to specific photos or videos you explicitly selected.",
                        PrivacySettingsTarget.APP_PERMISSIONS
                    )
                }
                else -> addCheck(
                    "storage", "Shared media & files", PrivacyCheckStatus.PASS, 0, false,
                    "Media storage permission is currently denied.",
                    PrivacySettingsTarget.APP_PERMISSIONS
                )
            }
        }

        // 5. Advertising ID
        if (onlinePath && PERM_AD_ID in granted) {
            requestedSensitive++
            grantedSensitive++
            activeFlags.add("AD")
            addCheck(
                "ad_id", "Advertising ID", PrivacyCheckStatus.WARN, 6, false,
                "App can read the device Advertising ID for cross-app profiling.",
                PrivacySettingsTarget.APP_INFO
            )
        }

        // 6. Manifest security posture & offline static tracker scan
        if (input.isDebuggable) {
            activeFlags.add("DBG")
            addCheck(
                "debuggable", "Debuggable build", PrivacyCheckStatus.FAIL, 20, true,
                "App has android:debuggable enabled, exposing process memory to inspection.",
                PrivacySettingsTarget.APP_INFO
            )
        }
        if (input.usesCleartextTraffic && hasInternet) {
            addCheck(
                "cleartext", "Unencrypted traffic", PrivacyCheckStatus.WARN, 8, false,
                "App allows plaintext HTTP connections without TLS encryption.",
                PrivacySettingsTarget.APP_INFO
            )
        }
        if (input.targetSdkVersion in 1 until 31) {
            addCheck(
                "legacy_sdk", "Legacy Android target", PrivacyCheckStatus.WARN, 6, false,
                "Targets Android API ${input.targetSdkVersion}, missing modern runtime permission guards.",
                PrivacySettingsTarget.APP_INFO
            )
        }
        if (input.trackerComponentCount > 0 && onlinePath) {
            activeFlags.add("TRK")
            val ded = (input.trackerComponentCount * 4).coerceAtMost(12)
            addCheck(
                "trackers", "Embedded tracker SDKs", PrivacyCheckStatus.WARN, ded, false,
                "Detected ${input.trackerComponentCount} analytics or ad SDK component(s) in manifest.",
                PrivacySettingsTarget.APP_DATA_USAGE
            )
        }

        val totalDeduction = checks.sumOf { it.deduction }
        val unmutedCriticalFails = checks.count { it.isCritical && it.status == PrivacyCheckStatus.FAIL }
        val cap = when {
            unmutedCriticalFails >= 2 -> CRITICAL_CAP_MULTIPLE
            unmutedCriticalFails == 1 -> CRITICAL_CAP_SINGLE
            else -> null
        }
        val uncappedScore = (100 - totalDeduction).coerceIn(5, 100)
        val finalScore = if (cap != null) minOf(uncappedScore, cap) else uncappedScore

        return RubricOutcome(
            score = finalScore,
            hasInternet = hasInternet,
            flags = activeFlags,
            grantedSensitiveCount = grantedSensitive,
            requestedSensitiveCount = requestedSensitive,
            checks = checks,
            criticalCapApplied = if (cap != null && uncappedScore > cap) cap else null
        )
    }

    fun getProfile(context: Context, packageName: String): LightspeedCruiseHudPods.AppPrivacyProfile {
        if (packageName.isBlank()) {
            return LightspeedCruiseHudPods.AppPrivacyProfile(100, false, emptyList())
        }
        val now = SystemClock.elapsedRealtime()
        profileCache[packageName]?.let { cached ->
            if (now - cached.capturedAtMs <= CACHE_TTL_MS) {
                return cached.profile
            }
        }

        val computed = computeProfile(context, packageName)
        profileCache[packageName] = CachedEntry(now, computed)
        return computed
    }

    private fun computeProfile(context: Context, packageName: String): LightspeedCruiseHudPods.AppPrivacyProfile {
        return try {
            @Suppress("DEPRECATION")
            val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS
            @Suppress("DEPRECATION")
            val pkgInfo = context.packageManager.getPackageInfo(packageName, flags)
            val perms = pkgInfo.requestedPermissions ?: emptyArray()
            val grantFlags = pkgInfo.requestedPermissionsFlags ?: IntArray(0)

            val requested = HashSet<String>(perms.size)
            val granted = HashSet<String>(perms.size)
            for (i in perms.indices) {
                val perm = perms[i] ?: continue
                requested.add(perm)
                if (i < grantFlags.size && (grantFlags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                    granted.add(perm)
                }
            }

            val ai = pkgInfo.applicationInfo
            val isDebuggable = ai != null && (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val usesCleartext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && ai != null) {
                (ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0
            } else false
            val allowBackup = ai != null && (ai.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
            val targetSdk = ai?.targetSdkVersion ?: 34

            val trackerMatches = HashSet<String>()
            pkgInfo.services?.forEach { svc ->
                val name = svc.name ?: return@forEach
                knownTrackerPrefixes.firstOrNull { name.startsWith(it) }?.let { trackerMatches.add(it) }
            }
            pkgInfo.receivers?.forEach { rcv ->
                val name = rcv.name ?: return@forEach
                knownTrackerPrefixes.firstOrNull { name.startsWith(it) }?.let { trackerMatches.add(it) }
            }

            val fwBlocked = LightspeedCruiseHudPods.isAppFirewallBlocked(context, packageName)
            val fwEnforced = fwBlocked && ElevatedTaskCloser.isShizukuActive
            val lanBlocked = LightspeedCruiseHudPods.isAppLanBlocked(context, packageName)
            val mutedIds = getMutedChecksForPackage(context, packageName)

            val outcome = evaluatePrivacyRubric(
                RubricInputs(
                    requestedPermissions = requested,
                    grantedPermissions = granted,
                    isFirewallBlocked = fwBlocked,
                    isFirewallEnforced = fwEnforced,
                    isLanBlocked = lanBlocked,
                    isDebuggable = isDebuggable,
                    usesCleartextTraffic = usesCleartext,
                    allowBackup = allowBackup,
                    targetSdkVersion = targetSdk,
                    trackerComponentCount = trackerMatches.size,
                    mutedCheckIds = mutedIds
                )
            )
            LightspeedCruiseHudPods.AppPrivacyProfile(
                score = outcome.score,
                hasInternet = outcome.hasInternet,
                flags = outcome.flags,
                grantedCount = outcome.grantedSensitiveCount,
                requestedSensitiveCount = outcome.requestedSensitiveCount,
                isFirewallEnforced = fwEnforced,
                checks = outcome.checks,
                criticalCapApplied = outcome.criticalCapApplied,
                isLanBlocked = lanBlocked
            )
        } catch (_: Exception) {
            LightspeedCruiseHudPods.AppPrivacyProfile(
                score = SCORE_UNKNOWN,
                hasInternet = false,
                flags = emptyList()
            )
        }
    }
}
