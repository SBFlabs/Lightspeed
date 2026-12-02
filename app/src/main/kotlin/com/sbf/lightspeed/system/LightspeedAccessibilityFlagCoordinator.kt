package com.sbf.lightspeed.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.bot.LightspeedBotEngine
import com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay
import com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay

/**
 * Dynamically manages AccessibilityServiceInfo flags so Lightspeed runs with minimal
 * framework IPC overhead at rest, enabling deep view-ID/node traversal and hardware
 * key interception only when an active consumer requires them.
 */
object LightspeedAccessibilityFlagCoordinator {

    private const val BASE_FLAGS =
        AccessibilityServiceInfo.DEFAULT or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS

    private const val DEEP_SCAN_FLAGS =
        AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var tempDeepScanUntilUptimeMs: Long = 0L

    private val leaseExpiryRunnable = Runnable {
        syncFlags(LightspeedAccessibilityService.instance)
    }

    /**
     * Grants a temporary lease for deep view-ID / unimportant-view node traversal
     * during on-demand actions (Scroll Helper, Recents fallback, Bot target scan).
     */
    fun acquireTemporaryDeepScanLease(context: Context? = null, durationMs: Long = 3000L) {
        val now = SystemClock.uptimeMillis()
        val targetUntil = now + durationMs.coerceIn(500L, 15_000L)
        if (targetUntil > tempDeepScanUntilUptimeMs) {
            tempDeepScanUntilUptimeMs = targetUntil
        }
        val svc = (context as? LightspeedAccessibilityService) ?: LightspeedAccessibilityService.instance
        syncFlags(svc)
        mainHandler.removeCallbacks(leaseExpiryRunnable)
        mainHandler.postDelayed(leaseExpiryRunnable, durationMs.coerceIn(500L, 15_000L) + 50L)
    }

    /**
     * Recomputes and applies AccessibilityServiceInfo.flags idempotently
     * (skips Binder setServiceInfo IPC when flags are unchanged).
     */
    fun syncFlags(service: LightspeedAccessibilityService? = LightspeedAccessibilityService.instance) {
        val svc = service ?: return
        val info = try { svc.serviceInfo } catch (_: Exception) { null } ?: return
        val desiredFlags = computeDesiredFlags(svc)
        if (info.flags == desiredFlags) return
        info.flags = desiredFlags
        try {
            svc.serviceInfo = info
        } catch (e: Exception) {
            logSwallowed("AccessibilityFlagCoord", "syncFlags", e)
        }
    }

    private fun computeDesiredFlags(service: LightspeedAccessibilityService): Int {
        var flags = BASE_FLAGS
        val prefs = service.defaultPrefs()

        val botActive = LightspeedBotEngine.isRecording ||
            LightspeedBotEngine.isReplaying ||
            LightspeedBotEngine.isLooping ||
            LightspeedBotRecorderOverlay.isShowing

        val deepScanLeaseActive = SystemClock.uptimeMillis() < tempDeepScanUntilUptimeMs
        if (botActive || LightspeedBotTrackpadOverlay.isDeepScanNeeded() || deepScanLeaseActive) {
            flags = flags or DEEP_SCAN_FLAGS
        }

        val masterArmed = LightspeedPreferences.isMasterFlightArmed(service)
        if (masterArmed) {
            val needKeyFilter = LightspeedKeyEngine.isEnabled(service) ||
                prefs.getBoolean(LightspeedPreferences.KEY_CUSTOM_VOLUME_HUD_ENABLED, false) ||
                LightspeedKeyEngine.isPowerEnabled(service) ||
                LightspeedKeyEngine.isHudNavActive ||
                botActive
            if (needKeyFilter) {
                flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            }
        }

        return flags
    }
}
