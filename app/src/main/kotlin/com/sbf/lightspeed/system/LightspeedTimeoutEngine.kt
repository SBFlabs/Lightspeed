package com.sbf.lightspeed.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.sbf.lightspeed.LightspeedStatusBarOverlay

object LightspeedTimeoutEngine {
    private const val TAG = "LightspeedTimeout"
    private var lastPermissionPromptTime = 0L
    private var alwaysOnWakeLock: android.os.PowerManager.WakeLock? = null
    private var stayOnChargingWakeLock: android.os.PowerManager.WakeLock? = null
    var isAlwaysOnActive: Boolean = false
        private set

    private const val STAY_ON_ALL_PLUGGED =
        android.os.BatteryManager.BATTERY_PLUGGED_AC or
            android.os.BatteryManager.BATTERY_PLUGGED_USB or
            android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS

    fun isStayOnWhileChargingEnabled(context: Context): Boolean {
        val prefEnabled = context.defaultPrefs()
            .getBoolean(LightspeedPreferences.KEY_STAY_ON_WHILE_CHARGING, false)
        if (prefEnabled) return true
        return try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0
        } catch (_: Exception) {
            false
        }
    }

    fun toggleStayOnWhileCharging(context: Context): Boolean {
        val next = !isStayOnWhileChargingEnabled(context)
        setStayOnWhileCharging(context, next)
        return next
    }

    fun setStayOnWhileCharging(context: Context, enabled: Boolean) {
        context.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_STAY_ON_WHILE_CHARGING, enabled)
            .apply()
        val targetMask = if (enabled) STAY_ON_ALL_PLUGGED else 0
        var appliedNative = false
        try {
            Settings.Global.putInt(context.contentResolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, targetMask)
            appliedNative = true
        } catch (_: SecurityException) {
            // Fall back to Shizuku or WakeLock driver
        } catch (e: Exception) {
            logSwallowed(TAG, "setStayOnWhileCharging.global", e)
        }
        if (!appliedNative && ElevatedTaskCloser.isShizukuActive) {
            ElevatedTaskCloser.execShizuku("settings put global stay_on_while_plugged_in $targetMask")
        }
        syncStayOnWhileChargingState(context)
    }

    private fun isDevicePluggedIn(context: Context): Boolean {
        return try {
            val batteryIntent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            plugged != 0
        } catch (_: Exception) {
            false
        }
    }

    fun syncStayOnWhileChargingState(context: Context, forceScreenInteractive: Boolean? = null) {
        val enabled = context.defaultPrefs()
            .getBoolean(LightspeedPreferences.KEY_STAY_ON_WHILE_CHARGING, false)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val interactive = forceScreenInteractive ?: (pm?.isInteractive != false)
        if (enabled && interactive && isDevicePluggedIn(context)) {
            if (stayOnChargingWakeLock?.isHeld != true && pm != null) {
                try {
                    @Suppress("DEPRECATION")
                    val lock = pm.newWakeLock(
                        android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ON_AFTER_RELEASE,
                        "Lightspeed:StayOnWhileCharging"
                    )
                    lock.setReferenceCounted(false)
                    lock.acquire(6 * 60 * 60 * 1000L) // 6h safety ceiling
                    stayOnChargingWakeLock = lock
                } catch (e: Exception) {
                    logSwallowed(TAG, "syncStayOnWhileChargingState.acquire", e)
                }
            }
        } else {
            releaseStayOnChargingWakeLock()
        }
    }

    fun releaseStayOnChargingWakeLock() {
        try {
            if (stayOnChargingWakeLock?.isHeld == true) {
                stayOnChargingWakeLock?.release()
            }
        } catch (e: Exception) {
            logSwallowed(TAG, "releaseStayOnChargingWakeLock", e)
        } finally {
            stayOnChargingWakeLock = null
        }
    }

    fun toggleAlwaysOn(context: Context): Boolean {
        return if (isAlwaysOnActive) {
            releaseAlwaysOn()
            false
        } else {
            acquireAlwaysOn(context)
            true
        }
    }

    fun acquireAlwaysOn(context: Context) {
        if (alwaysOnWakeLock?.isHeld == true) return
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            if (pm != null) {
                @Suppress("DEPRECATION")
                val lock = pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "Lightspeed:AlwaysOnUntilScreenOff")
                lock.acquire(60 * 60 * 1000L) // 1 hour max safety timeout
                alwaysOnWakeLock = lock
                isAlwaysOnActive = true
            }
        } catch (e: Exception) {
            logSwallowed(TAG, "acquireAlwaysOn", e)
        }
    }

    fun releaseAlwaysOn() {
        try {
            if (alwaysOnWakeLock?.isHeld == true) {
                alwaysOnWakeLock?.release()
            }
        } catch (e: Exception) {
            logSwallowed(TAG, "releaseAlwaysOn", e)
        } finally {
            alwaysOnWakeLock = null
            isAlwaysOnActive = false
        }
    }

    fun onScreenOff() {
        releaseAlwaysOn()
        releaseStayOnChargingWakeLock()
    }

    val TIMEOUT_STEPS = listOf(
        15_000 to "15s",
        30_000 to "30s",
        60_000 to "1m",
        120_000 to "2m",
        300_000 to "5m",
        600_000 to "10m",
        1_800_000 to "30m"
    )

    fun hasWriteSettingsPermission(context: Context): Boolean {
        return Settings.System.canWrite(context)
    }

    fun requestWriteSettingsPermission(context: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - lastPermissionPromptTime < 3000L) return
        lastPermissionPromptTime = now
        if (LightspeedPermissionIntents.openWriteSettings(context)) {
            Toast.makeText(
                context,
                "Lightspeed requires 'Modify system settings' permission to change screen timeout",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Log.e(TAG, "Failed to launch ACTION_MANAGE_WRITE_SETTINGS")
        }
    }

    fun getCurrentTimeoutMs(context: Context): Int {
        return try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000)
        } catch (_: Exception) {
            60_000
        }
    }

    fun getCurrentTimeoutIndex(context: Context): Int {
        val current = getCurrentTimeoutMs(context)
        val idx = TIMEOUT_STEPS.indexOfFirst { it.first >= current }
        return if (idx >= 0) idx else TIMEOUT_STEPS.lastIndex
    }

    fun formatTimeout(timeoutMs: Int): String {
        val match = TIMEOUT_STEPS.find { it.first == timeoutMs }
        if (match != null) return match.second
        return when {
            timeoutMs < 60_000 -> "${timeoutMs / 1000}s"
            else -> "${timeoutMs / 60_000}m"
        }
    }

    fun setStepIndex(context: Context, index: Int): Pair<Int, String> {
        val safeIndex = index.coerceIn(0, TIMEOUT_STEPS.lastIndex)
        val (timeoutMs, label) = TIMEOUT_STEPS[safeIndex]
        return try {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, timeoutMs)
                Log.i(TAG, "Screen timeout set to $label ($timeoutMs ms)")
            } else {
                Log.w(TAG, "WRITE_SETTINGS permission not granted")
                requestWriteSettingsPermission(context)
            }
            Pair(safeIndex, label)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set screen timeout", e)
            Pair(safeIndex, label)
        }
    }

    fun getCurrentFormatted(context: Context): String {
        return formatTimeout(getCurrentTimeoutMs(context))
    }

    fun showTimeoutHud(context: Context, stepIndex: Int, label: String) {
        val colorMode = LightspeedPreferences.resolveHudColorMode(context.defaultPrefs(), actionToken = "system:screen_timeout")
        val shown = LightspeedStatusBarOverlay.showActionHud(
            title = "SHIP GOES DARK IN",
            value = label,
            stepIndex = stepIndex,
            totalSteps = TIMEOUT_STEPS.size,
            colorMode = colorMode
        )
        if (!shown) {
            Toast.makeText(context, "Ship goes dark in: $label", Toast.LENGTH_SHORT).show()
        }
    }

    fun cycleNext(context: Context): String {
        if (!hasWriteSettingsPermission(context)) {
            requestWriteSettingsPermission(context)
            return getCurrentFormatted(context)
        }
        val currentIdx = getCurrentTimeoutIndex(context)
        val nextIdx = (currentIdx + 1) % TIMEOUT_STEPS.size
        val (_, label) = setStepIndex(context, nextIdx)
        showTimeoutHud(context, nextIdx, label)
        return label
    }
}
