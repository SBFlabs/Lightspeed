package com.sbf.lightspeed.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.openCulpritHunterDirectly
import com.sbf.lightspeed.settings.LightspeedActionRegistry

object ActionDispatcher {
    private val closeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private const val TAG = "ActionDispatcher"

    fun dispatch(token: String?, context: Context) {
        execute(context, token)
    }

    fun executeDirect(context: Context, token: String?) {
        if (token.isNullOrBlank() || token == "none") return
        val isShortcut = token.startsWith("shortcut:") ||
            token.startsWith("custom:") ||
            token.startsWith("caller;") ||
            token.contains(";b64uri=") ||
            token.contains(";label=") ||
            token.contains("type=")
        if (isShortcut) {
            LightspeedShortcutManager.launch(context, token)
        } else {
            execute(context, token)
        }
    }

    fun execute(context: Context, rawToken: String?, onScrollToTop: () -> Unit = {}) {
        if (rawToken.isNullOrBlank() || rawToken == "none") return
        val token = LightspeedActionRegistry.canonicalToken(rawToken)
        Log.i(TAG, "Executing action token: '$token' (raw: '$rawToken')")

        val service = (context as? AccessibilityService) ?: LightspeedAccessibilityService.instance

        if (ActionDispatcherSonicDisplay.handleSonicOrDisplay(context, token, service)) {
            return
        }

        if (token == "system:shields_down" || token == "action:shields_down" || token == "action:cold_shutdown") {
            LightspeedMasterCutoff.setSystemArmed(context, false)
            return
        }

        if (token == "system:temp_action_swap") {
            DeflectorActionResolver.toggleTemporarySwap(context)
            return
        }

        if (token == "system:toggle_trackpad") {
            val prefs = context.defaultPrefs()
            val leftOn = prefs.getBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_LEFT_ENABLED, false)
            val rightOn = prefs.getBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_RIGHT_ENABLED, false)
            val nextOn = !(leftOn || rightOn)
            prefs.edit()
                .putBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_LABS_ENABLED, true)
                .putBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_RIGHT_ENABLED, nextOn)
                .apply()
            com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
            safeReloadPreferences()
            return
        }

        if (token == "system:trackpad_settings") {
            com.sbf.lightspeed.settings.CentralCommandActivity.launch(
                context = context,
                targetTab = 2,
                targetSection = "cybernetic_trackpad"
            )
            return
        }

        if (token == "system:pass_through_touch" || token == "action:pass_through_touch") {
            LightspeedAccessibilityService.instance?.temporarilyPassThrough(5000L)
            return
        }

        if (token.startsWith("bot:macro_")) {
            val botId = token.removePrefix("bot:macro_").toIntOrNull() ?: 1
            com.sbf.lightspeed.system.bot.LightspeedBotEngine.playBot(context, botId)
            return
        }

        when {
            token == "system:gearset_nav" -> {
                LightspeedKeyEngine.startHudNav(context)
            }
            token == "system:previous_app" -> {
                ElevatedTaskCloser.switchToPreviousApp(context)
            }
            token == "system:next_app" -> {
                ElevatedTaskCloser.switchToNextApp(context)
            }
            token == "system:split_screen" -> {
                ElevatedTaskCloser.toggleSplitScreen(context)
            }
            token == "system:freeform" || token == "system:popup_window" -> {
                val style = context.defaultPrefs().getString(
                    LightspeedPreferences.KEY_POPUP_STYLE,
                    LightspeedPreferences.POPUP_STYLE_NATIVE
                ) ?: LightspeedPreferences.POPUP_STYLE_NATIVE
                ElevatedTaskCloser.launchInPopup(context, style)
            }
            token == "system:flashlight" -> {
                ActionDispatcherSystemHelpers.toggleFlashlight(context)
            }
            token == "system:direct_call" -> {
                try {
                    val dialIntent = Intent(Intent.ACTION_DIAL).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(dialIntent, LightspeedShortcutManager.createLaunchBundle(context))
                } catch (e: Exception) { logSwallowed(TAG, "execute:direct_call", e) }
            }
            token == "system:screenshot" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    ElevatedTaskCloser.execShizuku("input keyevent KEYCODE_SYSRQ")
                }
            }
            token == "system:lock_screen" -> {
                com.sbf.lightspeed.RefuelingPowerLogic.noteManualScreenOff()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    ElevatedTaskCloser.execShizuku("input keyevent KEYCODE_POWER")
                }
            }
            token == "system:touch_lock" -> {
                com.sbf.lightspeed.system.display.LightspeedTouchLockOverlay.toggle(context)
            }
            token == "system:power_menu" -> {
                service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            }
            token == "system:perimeter_watchdog" -> {
                if (service != null) {
                    com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost.show(
                        service,
                        com.sbf.lightspeed.settings.CentralCommandStandaloneDeck.PERIMETER_WATCHDOG
                    )
                } else {
                    val intent = Intent(context, LightspeedPerimeterActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    try { context.startActivity(intent, LightspeedShortcutManager.createLaunchBundle(context)) } catch (e: Exception) { logSwallowed(TAG, "execute:73", e) }
                }
            }
            token == "system:core_watchdog" -> {
                if (service != null) {
                    com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost.show(
                        service,
                        com.sbf.lightspeed.settings.CentralCommandStandaloneDeck.CORE_WATCHDOG
                    )
                } else {
                    val intent = Intent(context, LightspeedCoreWatchdogActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    try { context.startActivity(intent, LightspeedShortcutManager.createLaunchBundle(context)) } catch (e: Exception) { logSwallowed(TAG, "execute:79", e) }
                }
            }
            token == "system:central_command" -> {
                com.sbf.lightspeed.settings.CentralCommandActivity.launch(context)
            }
            com.sbf.lightspeed.search.SearchHubTarget.isSearchHubToken(token) -> {
                if (NightlyFeatures.isSearchHubEnabled) {
                    val target = com.sbf.lightspeed.search.SearchHubTarget.fromActionToken(token)
                    val apps = LightspeedAccessibilityService.instance?.overlayView?.dataBridge?.getAllApps()
                        ?: com.sbf.lightspeed.LightspeedDataBridge(context).getAllApps()
                    com.sbf.lightspeed.search.SearchHubSession.open(
                        context = context,
                        apps = apps,
                        mode = target.mode,
                        fromLeftFlank = false,
                        initialTab = target.initialTab,
                        openQuickNote = target.openQuickNote
                    )
                }
            }
            token == "system:battery_exemption" -> {
                if (service != null) {
                    com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost.show(
                        service,
                        com.sbf.lightspeed.settings.CentralCommandStandaloneDeck.BATTERY_EXEMPTION
                    )
                } else {
                    val intent = Intent(context, LightspeedBatteryExemptionActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    try { context.startActivity(intent, LightspeedShortcutManager.createLaunchBundle(context)) } catch (e: Exception) { logSwallowed(TAG, "execute:91", e) }
                }
            }
            token == "system:native_wifi_settings" -> {
                NativeSettingsLauncher.openWifiSettings(context)
            }
            token == "system:native_bluetooth_settings" -> {
                NativeSettingsLauncher.openBluetoothSettings(context)
            }
            token == "system:native_battery_settings" -> {
                NativeSettingsLauncher.openBatteryUsage(context)
            }
            token == "system:native_digital_wellbeing" -> {
                NativeSettingsLauncher.openDigitalWellbeing(context)
            }
            token == "system:close_app" -> {
                if (com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.isActiveOrPending()) {
                    com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.onExternalCloseOrAbort(context)
                }
                closeExecutor.execute {
                    try {
                        ElevatedTaskCloser.closeTopApp(context)
                    } catch (e: Throwable) {
                        logSwallowed(TAG, "close_app", e)
                    }
                }
            }
            token == "system:scroll_to_top" -> {
                LightspeedScrollHelper.scroll(context, toBottom = false)
                onScrollToTop()
            }
            token == "system:scroll_to_bottom" -> {
                LightspeedScrollHelper.scroll(context, toBottom = true)
            }
            token == "system:gravity_reset" -> {
                LightspeedOrientationManager.resetGravity(context)
            }
            token == "system:auto_rotate_toggle" -> {
                LightspeedOrientationManager.toggleNativeAutoRotate(context)
            }
            token == "system:gravity_override_360" -> {
                LightspeedOrientationManager.overrideTransient360(context)
            }
            token == "system:gravity_override_landscape" -> {
                LightspeedOrientationManager.overrideTransientLandscape(context)
            }
            token == "system:gravity_override_portrait" -> {
                LightspeedOrientationManager.overrideTransientPortrait(context)
            }
            token == "system:gravity_override_sensor_portrait" || token == "system:orientation_sensor_portrait" -> {
                LightspeedOrientationManager.overrideTransientSensorPortrait(context)
            }
            token == "system:scrub_gravity" -> {
                LightspeedOrientationManager.cycleGravityScrub(context)
            }
            token == "system:home" -> {
                com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.onSystemHomeOrRecentsPressed(clearSession = true)
                if (service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) != true) {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try { context.startActivity(homeIntent, LightspeedShortcutManager.createLaunchBundle(context)) } catch (e: Exception) { logSwallowed(TAG, "execute:121", e) }
                }
            }
            token == "system:back" -> {
                val selected = ActionMethods.getSelected(context, "system:back")
                if (ActionMethods.SHIZUKU in selected) {
                    closeExecutor.execute {
                        ShizukuExecHelper.injectBack(context)
                    }
                } else if (ActionMethods.A11Y_ACTION in selected) {
                    service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                } else {
                    if (service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) != true) {
                        closeExecutor.execute {
                            ShizukuExecHelper.injectBack(context)
                        }
                    }
                }
            }
            token == "system:recents" -> {
                com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay.onSystemHomeOrRecentsPressed(clearSession = false)
                ActionDispatcherSystemHelpers.openRecents(context, service)
            }
            token == "system:notifications" -> {
                ActionDispatcherSystemHelpers.expandNotifications(context, service)
            }
            token == "system:quick_settings" -> {
                ActionDispatcherSystemHelpers.expandQuickSettings(context, service)
            }
            token == "system:screen_timeout" -> {
                LightspeedTimeoutEngine.cycleNext(context)
            }
            token == "system:media_play_pause" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.playPause(context)
            }
            token == "system:media_next" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.next(context)
            }
            token == "system:media_prev" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.previous(context)
            }
            token == "system:media_skip_forward" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.skipForward(context)
            }
            token == "system:media_skip_backward" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.skipBackward(context)
            }
            token == "system:media_scrubber" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.showScrubber(context)
            }
            token == "system:media_stop" -> {
                ActionDispatcherSystemHelpers.warnIfNoNotificationAccess(context)
                LightspeedMediaManager.stop(context)
            }
            token == "system:refueling_bay" -> {
                val intent = Intent(context, com.sbf.lightspeed.LightspeedRefuelingActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                }
                try { context.startActivity(intent, LightspeedShortcutManager.createLaunchBundle(context)) } catch (e: Exception) { logSwallowed(TAG, "execute:164", e) }
            }
            token == "system:culprit_hunter" -> {
                com.sbf.lightspeed.LightspeedCruiseOverlay.instance?.openCulpritHunterDirectly()
            }
            token == "system:glow_deflectors" -> {
                LightspeedAccessibilityService.instance?.triggerDeflectorsGlow()
            }
            token == "system:tactical_flyout" -> {
                TacticalFlyoutLauncher.launch(context)
            }
            token == "system:lens" -> {
                TacticalFlyoutLauncher.launchLens(context)
            }
            token == "system:qr_scanner" -> {
                TacticalFlyoutLauncher.launchQrScanner(context)
            }
            token == "system:chatgpt" -> {
                TacticalFlyoutLauncher.launchChatGPT(context)
            }
            token == "system:claude" -> {
                TacticalFlyoutLauncher.launchClaude(context)
            }
            token == "system:gemini" -> {
                TacticalFlyoutLauncher.launchGemini(context)
            }
            token == "system:camera_photo" -> {
                try {
                    val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                    val isLocked = keyguardManager?.isKeyguardLocked == true
                    val pm = context.packageManager
                    val secureIntent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    val targetIntent = if (isLocked && secureIntent.resolveActivity(pm) != null) {
                        secureIntent
                    } else {
                        Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                    }
                    context.startActivity(targetIntent)
                } catch (e: Exception) { logSwallowed(TAG, "execute:208", e) }
            }
            token == "system:camera_video" -> {
                try {
                    val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                    val isLocked = keyguardManager?.isKeyguardLocked == true
                    val pm = context.packageManager
                    val secureIntent = Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                    val targetIntent = if (isLocked && secureIntent.resolveActivity(pm) != null) {
                        secureIntent
                    } else {
                        Intent(android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                    }
                    context.startActivity(targetIntent)
                } catch (e: Exception) { logSwallowed(TAG, "execute:226", e) }
            }
            token == "system:core_cooling" -> {
                LightspeedWatchdogEngine.executeCoreCoolingReboot(context)
            }
            token == "system:circle_to_search" || token == "action:circle_to_search" -> {
                ShizukuExecHelper.triggerCircleToSearch(context)
            }
            token == "system:assistant" || token == "action:assistant" -> {
                TacticalFlyoutLauncher.launchAssistant(context)
            }
            token.startsWith("app:") -> {
                val pkg = token.removePrefix("app:")
                LightspeedShortcutManager.launchApp(context, pkg)
            }
            token.startsWith("shortcut:") ||
            token.startsWith("custom:") ||
            token.startsWith("caller;") ||
            token.contains(";b64uri=") ||
            token.contains(";label=") ||
            token.contains("type=") -> {
                val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                if (km?.isKeyguardLocked == true && ElevatedTaskCloser.isShizukuActive) {
                    ElevatedTaskCloser.execShizuku("input keyevent 82")
                }
                LightspeedShortcutManager.launch(context, token)
            }
            else -> {
                if (!LightspeedShortcutManager.launchApp(context, token)) {
                    Log.w(TAG, "Unhandled action token: $token")
                }
            }
        }
    }
}
