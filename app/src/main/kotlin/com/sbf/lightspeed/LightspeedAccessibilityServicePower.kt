package com.sbf.lightspeed

import com.sbf.lightspeed.system.logSwallowed
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.app.KeyguardManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.sbf.lightspeed.system.LightspeedKeyEngine
import com.sbf.lightspeed.system.LightspeedMediaScrubberOverlay
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs

object RefuelingPowerLogic {
    @Volatile
    var lastManualScreenOffUptimeMs: Long = -60_000L
        private set

    @Volatile
    var lastUserActivityUptimeMs: Long = 0L
        private set

    @Volatile
    var lastScreenOnUptimeMs: Long = 0L
        private set

    fun noteManualScreenOff(uptimeMs: Long = android.os.SystemClock.uptimeMillis()) {
        lastManualScreenOffUptimeMs = uptimeMs
    }

    fun noteUserActivity(uptimeMs: Long = android.os.SystemClock.uptimeMillis()) {
        lastUserActivityUptimeMs = uptimeMs
    }

    fun noteScreenOn(uptimeMs: Long = android.os.SystemClock.uptimeMillis()) {
        lastScreenOnUptimeMs = uptimeMs
        lastUserActivityUptimeMs = uptimeMs
    }

    /**
     * Treats a device as plugged in / charging even when OEM battery-protection pauses charging
     * at an 80% charge cap (`EXTRA_STATUS == BATTERY_STATUS_NOT_CHARGING` while `EXTRA_PLUGGED != 0`).
     */
    fun isPluggedOrCharging(plugged: Int, status: Int): Boolean {
        return plugged != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    /**
     * Distinguishes natural OS screen timeout (e.g. ~5s lockscreen timeout or normal display
     * timeout) from manual screen-off (power button or double-tap to sleep) so Refueling Bay
     * never pops back up right after the user manually puts the device to sleep.
     */
    fun isLikelyNaturalScreenTimeout(
        nowUptimeMs: Long,
        lastManualLockUptimeMs: Long = lastManualScreenOffUptimeMs,
        lastActivityUptimeMs: Long = lastUserActivityUptimeMs,
        lastWakeUptimeMs: Long = lastScreenOnUptimeMs,
        wasLocked: Boolean,
        systemTimeoutMs: Long,
        wasRefuelingActive: Boolean
    ): Boolean {
        if (wasRefuelingActive) return false
        if (lastManualLockUptimeMs > 0L && (nowUptimeMs - lastManualLockUptimeMs) in 0L..3_500L) {
            return false
        }
        val anchorMs = maxOf(lastActivityUptimeMs, lastWakeUptimeMs)
        if (anchorMs <= 0L) return true
        val idleMs = (nowUptimeMs - anchorMs).coerceAtLeast(0L)
        if (wasLocked) {
            // Lockscreen natural timeout is typically 5s-10s; manual power/double-tap happens rapidly
            return idleMs >= 4_200L
        }
        val minNaturalIdleMs = (systemTimeoutMs * 0.65).toLong().coerceIn(4_500L, 25_000L)
        return idleMs >= minNaturalIdleMs
    }
}

    internal fun LightspeedAccessibilityService.isDeviceCharging(): Boolean {
        return try {
            val batteryStatus = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            RefuelingPowerLogic.isPluggedOrCharging(plugged, status)
        } catch (_: Exception) {
            false
        }
    }

    internal fun LightspeedAccessibilityService.checkPowerConnectedRefuelingTrigger(prefs: SharedPreferences) {
        val trigger = prefs.getString(LightspeedPreferences.KEY_REFUELING_BAY_TRIGGER, "disabled") ?: "disabled"
        if (trigger == "disabled" || trigger == "screensaver_only") return
        if (LightspeedRefuelingActivity.isChargingSessionDismissed) return

        val rotation = getScreenRotation()
        val isLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270

        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isScreenOff = powerManager?.isInteractive == false
        val isLocked = keyguardManager?.isKeyguardLocked == true

        when (trigger) {
            "charging_screen_off", "always_charging" -> {
                // If cable plugged in while locked or screen off -> wake & launch Refueling Bay
                if (isScreenOff || isLocked) {
                    launchRefuelingActivity()
                }
            }
            "charging_dock_landscape", "landscape_charging" -> {
                if (isLandscape) {
                    launchRefuelingActivity()
                }
            }
        }
    }

    internal fun LightspeedAccessibilityService.checkScreenOffRefuelingTrigger(
        prefs: SharedPreferences,
        wasRefuelingActive: Boolean = false,
        wasLocked: Boolean = false
    ) {
        if (System.currentTimeMillis() - LightspeedAccessibilityService.lastBayDarkMs < 10_000L) {
            Log.d(LightspeedAccessibilityService.TAG, "Bay dark guard: ignoring screen-off")
            return
        }
        val trigger = prefs.getString(LightspeedPreferences.KEY_REFUELING_BAY_TRIGGER, "disabled") ?: "disabled"
        if (trigger == "disabled" || trigger == "screensaver_only") return

        val sysTimeoutMs = com.sbf.lightspeed.system.LightspeedTimeoutEngine.getCurrentTimeoutMs(this).toLong()
        val isNaturalTimeout = RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
            nowUptimeMs = android.os.SystemClock.uptimeMillis(),
            wasLocked = wasLocked,
            systemTimeoutMs = sysTimeoutMs,
            wasRefuelingActive = wasRefuelingActive
        )
        if (!isNaturalTimeout) {
            Log.d(LightspeedAccessibilityService.TAG, "Refueling Bay: manual screen-off detected; suppressing auto-relaunch")
            return
        }

        if (prefs.getString(LightspeedPreferences.KEY_REFUELING_DISMISS_BEHAVIOR, "session") == "screen_off") {
            LightspeedRefuelingActivity.isChargingSessionDismissed = false
        }
        if (LightspeedRefuelingActivity.isChargingSessionDismissed) return

        val rotation = getScreenRotation()
        val isLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270

        if (trigger == "screen_timeout" || trigger == "screen_off_always") {
            launchRefuelingActivity()
            return
        }

        if (isDeviceCharging()) {
            when (trigger) {
                "charging_screen_off", "always_charging" -> {
                    // Natural screen timeout while plugged in -> launch over lockscreen
                    launchRefuelingActivity()
                }
                "charging_dock_landscape", "landscape_charging" -> {
                    if (isLandscape) {
                        launchRefuelingActivity()
                    }
                }
            }
        }
    }

    internal fun LightspeedAccessibilityService.launchRefuelingActivity() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            @Suppress("DEPRECATION")
            val wl = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "lightspeed:refueling_wake"
            )
            wl?.acquire(3000L)
        } catch (e: Exception) { logSwallowed("LightspeedAccessibilityServicePower", "launchRefuelingActivity:110", e) }

        val intent = Intent(this, LightspeedRefuelingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) { logSwallowed("LightspeedAccessibilityServicePower", "launchRefuelingActivity:117", e) }
    }

