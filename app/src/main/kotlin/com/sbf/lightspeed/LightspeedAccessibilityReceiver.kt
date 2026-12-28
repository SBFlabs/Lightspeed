package com.sbf.lightspeed

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import android.view.Surface
import com.sbf.lightspeed.system.LightspeedKeyEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed

internal fun LightspeedAccessibilityService.handleDisplayOrientationChange() {
    val prefs = defaultPrefs()
    val policy = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERLAY_POLICY, "adaptive") ?: "adaptive"
    val rotation = getScreenRotation()
    val isLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270

    if (policy == "portrait_only" && isLandscape) {
        updateOverlaysVisibility()
    } else {
        updateOverlaysVisibility()
        resyncOverlayMetrics()
    }
    com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.onConfigurationChanged(this)

    // Check if landscape dock charging trigger activates upon rotating to landscape
    val trigger = prefs.getString(LightspeedPreferences.KEY_REFUELING_BAY_TRIGGER, "disabled") ?: "disabled"
    if ((trigger == "charging_dock_landscape" || trigger == "landscape_charging") && isLandscape && isDeviceCharging() && !LightspeedRefuelingActivity.isActive && !LightspeedRefuelingActivity.isChargingSessionDismissed) {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isScreenOff = powerManager?.isInteractive == false
        val isLocked = keyguardManager?.isKeyguardLocked == true
        if (isScreenOff || isLocked) {
            launchRefuelingActivity()
        }
    }
}

internal fun LightspeedAccessibilityService.registerSystemStateReceiver() {
    @Suppress("DEPRECATION")
    val closeSystemDialogsAction = Intent.ACTION_CLOSE_SYSTEM_DIALOGS
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_DREAMING_STARTED)
        addAction(Intent.ACTION_DREAMING_STOPPED)
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_USER_PRESENT)
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_POWER_DISCONNECTED)
        addAction("android.media.VOLUME_CHANGED_ACTION")
        addAction(closeSystemDialogsAction)
    }

    systemStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val action = intent.action ?: return
            val prefs = defaultPrefs()
            val hideOnLockAndDock = prefs.getBoolean(LightspeedPreferences.KEY_HIDE_ON_LOCKSCREEN_AND_DOCK, true)

            when (action) {
                Intent.ACTION_DREAMING_STARTED -> {
                    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.onScreenStateChanged(this@registerSystemStateReceiver, false)
                    if (!LightspeedRefuelingActivity.isActive) {
                        updateOverlaysVisibility(isLocked = true, currentPkg = null)
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.onScreenStateChanged(this@registerSystemStateReceiver, false)
                    com.sbf.lightspeed.system.bot.LightspeedBotEngine.cancelAllAutomationAndRecording(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.display.LightspeedTouchLockOverlay.dismiss()
                    hideBaySleepBlackout()
                    com.sbf.lightspeed.system.LightspeedOrientationManager.onScreenOff(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedPowerKeyEngine.onScreenOff(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedThreeFingerEngine.onScreenOff()
                    com.sbf.lightspeed.system.LightspeedVolumeKeyEngine.onScreenOff()
                    com.sbf.lightspeed.system.LightspeedTimeoutEngine.onScreenOff()
                    com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.setScreenInteractive(this@registerSystemStateReceiver, false)
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.onScreenOff(this@registerSystemStateReceiver)
                    val wasRefuelingActive = LightspeedRefuelingActivity.isActive
                    val wasLocked = (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
                    if (!wasRefuelingActive) {
                        updateOverlaysVisibility(isLocked = true, currentPkg = null)
                    }
                    checkScreenOffRefuelingTrigger(
                        prefs = prefs,
                        wasRefuelingActive = wasRefuelingActive,
                        wasLocked = wasLocked
                    )
                    com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.onScreenStateChanged(this@registerSystemStateReceiver, false)
                    com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.onScreenStateChanged(this@registerSystemStateReceiver, false)
                }
                Intent.ACTION_SCREEN_ON -> {
                    RefuelingPowerLogic.noteScreenOn()
                    if (!LightspeedRefuelingActivity.isActive) {
                        hideBaySleepBlackout()
                    }
                    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.onScreenStateChanged(this@registerSystemStateReceiver, true)
                    com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.onScreenStateChanged(this@registerSystemStateReceiver, true)
                    com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.onScreenStateChanged(this@registerSystemStateReceiver, true)
                    com.sbf.lightspeed.system.LightspeedPowerKeyEngine.onScreenOn(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedThreeFingerEngine.onScreenOn(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedTimeoutEngine.syncStayOnWhileChargingState(this@registerSystemStateReceiver, forceScreenInteractive = true)
                    val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    val isLocked = keyguardManager?.isKeyguardLocked == true
                    if (!isLocked) {
                        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.setScreenInteractive(this@registerSystemStateReceiver, true)
                    }

                    updateOverlaysVisibility(isLocked, null)
                    ensureOverlaysAttached()
                    resyncOverlayMetrics()
                    com.sbf.lightspeed.system.LightspeedMediaManager.ensureSessionMonitorRegistered(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedNotificationListener.requestRebindIfNeeded(this@registerSystemStateReceiver)

                    com.sbf.lightspeed.system.LightspeedOrientationManager.evaluateContextGuardrails(this@registerSystemStateReceiver, isLocked, null)

                    val asLockscreen = prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_AS_LOCKSCREEN, false)
                    if (asLockscreen && isLocked && !LightspeedRefuelingActivity.isActive) {
                        launchRefuelingActivity()
                    }
                }
                Intent.ACTION_DREAMING_STOPPED, Intent.ACTION_USER_PRESENT -> {
                    RefuelingPowerLogic.noteUserActivity()
                    if (!LightspeedRefuelingActivity.isActive) {
                        hideBaySleepBlackout()
                    }
                    com.sbf.lightspeed.system.LightspeedPowerKeyEngine.onScreenOn(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedThreeFingerEngine.onScreenOn(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedTimeoutEngine.syncStayOnWhileChargingState(this@registerSystemStateReceiver, forceScreenInteractive = true)
                    val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    val isLocked = keyguardManager?.isKeyguardLocked == true
                    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.onScreenStateChanged(this@registerSystemStateReceiver, true)

                    updateOverlaysVisibility(isLocked, null)
                    ensureOverlaysAttached()
                    resyncOverlayMetrics()
                    com.sbf.lightspeed.system.LightspeedMediaManager.ensureSessionMonitorRegistered(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedNotificationListener.requestRebindIfNeeded(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.refreshState(this@registerSystemStateReceiver)

                    com.sbf.lightspeed.system.LightspeedOrientationManager.onDeviceUnlocked(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.onScreenUnlocked(this@registerSystemStateReceiver)

                    val activePkg = rootInActiveWindow?.packageName?.toString()
                        ?: com.sbf.lightspeed.system.LightspeedOrientationEngine.getDefaultLauncherPackage(this@registerSystemStateReceiver)
                    com.sbf.lightspeed.system.LightspeedOrientationManager.evaluateContextGuardrails(this@registerSystemStateReceiver, isLocked, activePkg)

                    // Re-evaluate shortly after unlock to ensure keyguard dismiss animation settled and top window is captured
                    handler.postDelayed({
                        val currentKm = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                        val lockedNow = currentKm?.isKeyguardLocked == true
                        val postPkg = rootInActiveWindow?.packageName?.toString()
                            ?: com.sbf.lightspeed.system.LightspeedOrientationEngine.getDefaultLauncherPackage(this@registerSystemStateReceiver)
                        com.sbf.lightspeed.system.LightspeedOrientationManager.evaluateContextGuardrails(this@registerSystemStateReceiver, lockedNow, postPkg)
                    }, 250L)
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    com.sbf.lightspeed.system.LightspeedTimeoutEngine.syncStayOnWhileChargingState(this@registerSystemStateReceiver)
                    RefuelingTelemetryHistoryBuffer.sampleBatteryNow(
                        context = this@registerSystemStateReceiver,
                        forceChargingState = true,
                        forceFlush = true
                    )
                    startChargeTelemetrySampling()
                    checkPowerConnectedRefuelingTrigger(prefs)
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    com.sbf.lightspeed.system.LightspeedTimeoutEngine.syncStayOnWhileChargingState(this@registerSystemStateReceiver)
                    stopChargeTelemetrySampling()
                    RefuelingTelemetryHistoryBuffer.sampleBatteryNow(
                        context = this@registerSystemStateReceiver,
                        forceChargingState = false,
                        forceFlush = true
                    )
                    hideBaySleepBlackout()
                    LightspeedRefuelingActivity.isChargingSessionDismissed = false
                    LightspeedRefuelingActivity.isSessionDismissed = false
                }
                "android.media.VOLUME_CHANGED_ACTION" -> {
                    if (prefs.getBoolean(LightspeedPreferences.KEY_CUSTOM_VOLUME_HUD_ENABLED, false)) {
                        val streamType = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                        if (streamType == android.media.AudioManager.STREAM_MUSIC) {
                            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                            val max = audioManager?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)?.toFloat()?.coerceAtLeast(1f) ?: 1f
                            val currentVol = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
                            val volRatio = if (currentVol != -1) {
                                currentVol / max
                            } else {
                                (audioManager?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)?.toFloat() ?: 0f) / max
                            }
                            val hudStyle = prefs.getString(LightspeedPreferences.KEY_HUD_STYLE_DEFAULT, LightspeedPreferences.DEFAULT_HUD_STYLE) ?: LightspeedPreferences.DEFAULT_HUD_STYLE
                            val pct = (volRatio * 100).toInt()
                            val hudColorMode = LightspeedPreferences.resolveHudColorMode(prefs, actionToken = "system:volume")
                            LightspeedStatusBarOverlay.showActionHud(
                                title = "MEDIA VOLUME",
                                value = "$pct%",
                                stepIndex = (volRatio * max).toInt(),
                                totalSteps = max.toInt(),
                                durationMs = 1800L,
                                style = hudStyle,
                                colorMode = hudColorMode
                            )
                        }
                    }
                }
                closeSystemDialogsAction -> {
                    val reason = intent.getStringExtra("reason")
                    if (reason == "homekey" || reason == "recentapps" || reason == "fs_gesture" || reason == "overview") {
                        com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.onSystemHomeOrRecentsPressed(
                            clearSession = (reason == "homekey")
                        )
                    }
                }
            }
        }
    }
    try {
        ContextCompat.registerReceiver(this, systemStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "registerSystemStateReceiver:136", e) }
    if (isDeviceCharging()) {
        RefuelingTelemetryHistoryBuffer.sampleBatteryNow(this, forceChargingState = true, forceFlush = false)
        startChargeTelemetrySampling()
    }
}

internal fun LightspeedAccessibilityService.startChargeTelemetrySampling() {
    handler.removeCallbacks(chargeTelemetrySampleRunnable)
    handler.postDelayed(chargeTelemetrySampleRunnable, 30_000L)
}

internal fun LightspeedAccessibilityService.stopChargeTelemetrySampling() {
    handler.removeCallbacks(chargeTelemetrySampleRunnable)
}

internal fun LightspeedAccessibilityService.teardown() {
    stopChargeTelemetrySampling()
    LightspeedKeyEngine.reset()
    com.sbf.lightspeed.system.LightspeedThreeFingerEngine.stopMonitor()
    com.sbf.lightspeed.system.LightspeedBackTapEngine.destroy()
    com.sbf.lightspeed.system.LightspeedOrientationManager.stopActiveSensorPortraitDriver()
    com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.detachOverlay()
    try {
        rikka.shizuku.Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
    } catch (_: Exception) {}
    displayManager?.unregisterDisplayListener(displayListener)
    rotationContentObserver?.let {
        try { contentResolver.unregisterContentObserver(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:145", e) }
        rotationContentObserver = null
    }
    notificationAccessObserver?.let {
        try { contentResolver.unregisterContentObserver(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:notifAccess", e) }
        notificationAccessObserver = null
    }
    unregisterOverlayTelemetryLifecycle()
    com.sbf.lightspeed.system.LightspeedMediaManager.onAccessibilityServiceDestroyed()
    systemStateReceiver?.let {
        try { unregisterReceiver(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:149", e) }
        systemStateReceiver = null
    }
    val activeMediaDlg = mediaScrubberDialog
    mediaScrubberDialog = null
    val activeMediaView = mediaScrubberOverlayView
    mediaScrubberOverlayView = null
    if (activeMediaDlg != null) {
        try { activeMediaDlg.dismiss() } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:mediaDialog", e) }
    } else if (activeMediaView != null) {
        try { windowManager?.removeView(activeMediaView) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:153", e) }
    }
    overlayView?.let {
        it.dataBridge.destroy()
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:157", e) }
        overlayView = null
    }
    leftWingOverlayView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:161", e) }
        leftWingOverlayView = null
    }
    statusBarOverlayView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:165", e) }
        statusBarOverlayView = null
    }
    sensorTouchOverlayView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:169", e) }
        sensorTouchOverlayView = null
    }
    bottomSensorTouchOverlayView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:bottomSensor", e) }
        bottomSensorTouchOverlayView = null
    }
    notchOverlayView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:173", e) }
        notchOverlayView = null
    }
    orientationAnchorView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:177", e) }
        orientationAnchorView = null
    }
    orientationAnchorParams = null
    baySleepBlackoutView?.let {
        try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityReceiver", "teardown:181", e) }
        baySleepBlackoutView = null
    }
    baySleepBlackoutParams = null
    handler.removeCallbacksAndMessages(null)
    com.sbf.lightspeed.system.SonicDeckManager.dismiss(this)
    com.sbf.lightspeed.system.VistaDeckManager.dismiss(this)
    com.sbf.lightspeed.system.sonic.SonicAppVolumeEngine.stopMonitoring()
    com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.hide()
    com.sbf.lightspeed.system.bot.LightspeedBotEngine.cancelAllAutomationAndRecording(this)
    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.onServiceDestroyed(this)
    com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.onServiceDestroyed(this)
    com.sbf.lightspeed.system.display.LightspeedEyeRestMonitor.stopEyeRestMonitoring()
    com.sbf.lightspeed.system.display.LightspeedEyeRestOverlay.dismiss()
    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.clearVideoOverride(this)
    com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.dismiss()
    com.sbf.lightspeed.system.display.LightspeedTouchLockOverlay.dismiss()
    com.sbf.lightspeed.system.LightspeedSpacePodOverlay.hide()
    com.sbf.lightspeed.settings.CentralCommandBackdropBlur.clearBitmap()
    com.sbf.lightspeed.settings.CentralCommandBackdropBlur.onHudHidden()
    com.sbf.lightspeed.widget.LightspeedWidgetHostEngine.stop()
    com.sbf.lightspeed.system.LightspeedBatterySentinel.destroy()
}
