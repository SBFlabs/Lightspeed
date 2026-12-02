package com.sbf.lightspeed

import android.app.Activity
import android.app.KeyguardManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString

/**
 * Refueling Bay: Ambient Charging & Cryo Dashboard for Lightspeed.
 * Features lockscreen wake-over-lock, sensor-adaptive portrait/landscape reflow,
 * real-time battery thermal telemetry (°C), 4 selectable Battery Arc styles (Halo, Reactor Ticks, Dual Wings, Tachometer),
 * dynamic thermal/wattage color shifts, OLED Burn-In Shields (auto-sleep to true black & tap/swipe wake),
 * and Dual Docking Profiles (Smart Stack & Adaptive Grid layout memory).
 */
class LightspeedRefuelingActivity : ComponentActivity(),
    com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper.PendingWidgetRestoreHost {

    companion object {
        const val APPWIDGET_HOST_ID = 2048
        const val REQUEST_CONFIG_WIDGET = 4096
        const val REQUEST_RECONFIG_WIDGET = 4097

        @Volatile
        var isActive: Boolean = false
            private set

        /**
         * True while the panel was blanked via Shizuku `cmd display power-off 0`. In that state
         * PowerManager still believes the device is interactive, so the first power-button press
         * performs a real goToSleep (ACTION_SCREEN_OFF) instead of waking the panel.
         */
        @Volatile
        var shizukuPanelOff: Boolean = false

        @Volatile
        var isChargingSessionDismissed: Boolean = false

        var isSessionDismissed: Boolean
            get() = isChargingSessionDismissed
            set(value) { isChargingSessionDismissed = value }
    }

    override fun finish() {
        isActive = false
        LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONFIG_WIDGET) {
            isWaitingForResult = false
            val widgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            val wasRestore = isRestoringPendingWidget
            isRestoringPendingWidget = false
            if (resultCode == Activity.RESULT_OK && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper.clearPendingRestore(this, widgetId)
                saveNewWidgetId(widgetId)
            } else {
                if (!wasRestore && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    appWidgetHost?.deleteAppWidgetId(widgetId)
                }
                pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            }
        } else if (requestCode == REQUEST_RECONFIG_WIDGET) {
            isWaitingForResult = false
            reorderTriggerState.intValue++
        }
    }

    private var appWidgetHost: AppWidgetHost? = null
    private var appWidgetManager: AppWidgetManager? = null
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    private val widgetIdsState = mutableStateListOf<Int>()
    private var reorderTriggerState = mutableIntStateOf(0)
    private var widgetLayoutModeState = mutableStateOf("smart_stack")
    private var isEditModeState = mutableStateOf(false)
    private val interactionTimestampState = mutableLongStateOf(System.currentTimeMillis())

    override fun onUserInteraction() {
        super.onUserInteraction()
        interactionTimestampState.longValue = System.currentTimeMillis()
    }

    private var isWaitingForResult: Boolean = false
    private var pendingProvider: AppWidgetProviderInfo? = null
    private var isRestoringPendingWidget: Boolean = false
    @Volatile internal var isCustomSleepScreenOffTriggered: Boolean = false
    @Volatile internal var isExplicitlyDismissedByUser: Boolean = false

    fun enforceKeepScreenOn() {
        if (!isCustomSleepScreenOffTriggered) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.decorView.keepScreenOn = true
        }
    }

    fun clearKeepScreenOnForCustomSleep() {
        isCustomSleepScreenOffTriggered = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.keepScreenOn = false
    }

    private fun isDeviceCurrentlyPluggedIn(): Boolean {
        return try {
            val intent = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = intent?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            plugged != 0
        } catch (_: Exception) {
            false
        }
    }

    private val widgetBindLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        isWaitingForResult = false
        val widgetId = pendingWidgetId
        val provider = pendingProvider
        val wasRestore = isRestoringPendingWidget
        if (result.resultCode == Activity.RESULT_OK && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID && provider != null) {
            checkConfigureOrSaveWidget(widgetId, provider)
        } else {
            isRestoringPendingWidget = false
            if (!wasRestore && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                appWidgetHost?.deleteAppWidgetId(widgetId)
            }
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            pendingProvider = null
        }
    }

    private val widgetPickLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        isWaitingForResult = false
        if (result.resultCode == Activity.RESULT_OK) {
            val widgetId = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                configureOrBindWidget(widgetId)
            }
        } else {
            if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                appWidgetHost?.deleteAppWidgetId(pendingWidgetId)
                pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            }
        }
    }

    private val widgetConfigLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        isWaitingForResult = false
        val widgetId = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
        val wasRestore = isRestoringPendingWidget
        isRestoringPendingWidget = false
        if (result.resultCode == Activity.RESULT_OK && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper.clearPendingRestore(this, widgetId)
            saveNewWidgetId(widgetId)
        } else {
            if (!wasRestore && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                appWidgetHost?.deleteAppWidgetId(widgetId)
            }
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        }
    }

    private val widgetReconfigLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { _ ->
        isWaitingForResult = false
        reorderTriggerState.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LightspeedLocaleEngine.init(this)
        isActive = true
        isChargingSessionDismissed = false
        isCustomSleepScreenOffTriggered = false
        isExplicitlyDismissedByUser = false

        WindowCompat.setDecorFitsSystemWindows(window, false)

        enforceKeepScreenOn()
        // Lockscreen Wake & Screen-Off Launch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            window.isStatusBarContrastEnforced = false
        }

        appWidgetHost = AppWidgetHost(applicationContext, APPWIDGET_HOST_ID)
        appWidgetManager = AppWidgetManager.getInstance(applicationContext)
        appWidgetHost?.startListening()

        // Load configured widget layout mode & independent profile memory
        val initialMode = defaultPrefs().getString(LightspeedPreferences.KEY_REFUELING_WIDGET_LAYOUT, "smart_stack") ?: "smart_stack"
        widgetLayoutModeState.value = initialMode
        loadWidgetsForCurrentMode(initialMode)

        setContent {
            com.sbf.lightspeed.ui.theme.DeckTheme {
                com.sbf.lightspeed.ui.theme.LightspeedTheme(forceDark = true) {
                    RefuelingBayScreen(
                    activity = this,
                    widgetIds = widgetIdsState.toList(),
                    reorderVersion = reorderTriggerState.intValue,
                    widgetLayoutMode = widgetLayoutModeState.value,
                    isEditMode = isEditModeState.value,
                    appWidgetHost = appWidgetHost,
                    appWidgetManager = appWidgetManager,
                    onPickWidget = { pickAppWidget() },
                    onRemoveWidget = { widgetId -> removeWidgetId(widgetId) },
                    onReorderWidget = { fromIdx, toIdx -> reorderWidget(fromIdx, toIdx) },
                    onReconfigureWidget = { widgetId -> reconfigureWidget(widgetId) },
                    onToggleLayoutMode = { toggleLayoutMode() },
                    onToggleEditMode = { isEditModeState.value = !isEditModeState.value },
                    onDismiss = {
                        isExplicitlyDismissedByUser = true
                        isChargingSessionDismissed = true
                        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                        insetsController.show(WindowInsetsCompat.Type.systemBars())
                        val lp = window.attributes
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        window.attributes = lp
                        finish()
                    },
                    externalInteractionTimestamp = interactionTimestampState.longValue,
                        onDeployWidgetProvider = { provider -> bindProvider(provider) }
                    )
                }
            }
        }
    }

    private fun bindProvider(provider: AppWidgetProviderInfo) {
        val host = appWidgetHost ?: return
        val manager = appWidgetManager ?: return
        val widgetId = host.allocateAppWidgetId()
        pendingWidgetId = widgetId
        pendingProvider = provider

        val allowed = manager.bindAppWidgetIdIfAllowed(widgetId, provider.provider)
        val needsConfig = provider.configure != null
        val requiresExternalUI = !allowed || needsConfig

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isLocked = km?.isKeyguardLocked == true

        if (requiresExternalUI && isLocked) {
            // Dismiss keyguard first so the configuration / permission activity can render cleanly
            km?.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    proceedWithBindingOrConfig(widgetId, provider, allowed)
                }

                override fun onDismissCancelled() {
                    host.deleteAppWidgetId(widgetId)
                    pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
                    pendingProvider = null
                    isWaitingForResult = false
                }

                override fun onDismissError() {
                    host.deleteAppWidgetId(widgetId)
                    pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
                    pendingProvider = null
                    isWaitingForResult = false
                }
            })
        } else {
            proceedWithBindingOrConfig(widgetId, provider, allowed)
        }
    }

    private fun proceedWithBindingOrConfig(widgetId: Int, provider: AppWidgetProviderInfo, allowed: Boolean) {
        if (allowed) {
            checkConfigureOrSaveWidget(widgetId, provider)
        } else {
            isWaitingForResult = true
            val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            }
            widgetBindLauncher.launch(bindIntent)
        }
    }

    private fun checkConfigureOrSaveWidget(widgetId: Int, provider: AppWidgetProviderInfo) {
        pendingProvider = null
        if (provider.configure != null) {
            isWaitingForResult = true
            try {
                // Use AppWidgetHost's privileged startAppWidgetConfigureActivityForResult
                // to start unexported widget configuration activities without SecurityException
                appWidgetHost?.startAppWidgetConfigureActivityForResult(
                    this,
                    widgetId,
                    0,
                    REQUEST_CONFIG_WIDGET,
                    null
                )
            } catch (e: Exception) {
                try {
                    val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = provider.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    }
                    widgetConfigLauncher.launch(configIntent)
                } catch (ex: Exception) {
                    android.util.Log.e("RefuelingActivity", "Cannot launch configuration activity for ${provider.provider}", ex)
                    isWaitingForResult = false
                    android.widget.Toast.makeText(
                        this,
                        lsString(R.string.ref_bay_toast_config_unavail),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    saveNewWidgetId(widgetId)
                }
            }
        } else {
            isWaitingForResult = false
            saveNewWidgetId(widgetId)
        }
    }

    private fun isCurrentLandscape(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    fun loadWidgetsForCurrentMode(mode: String, isLandscape: Boolean = isCurrentLandscape()) {
        widgetIdsState.clear()
        if (mode == "smart_stack") {
            widgetIdsState.addAll(LightspeedPreferences.getRefuelingStackWidgetIds(this))
        } else {
            widgetIdsState.addAll(LightspeedPreferences.getRefuelingGridWidgetIds(this, isLandscape))
        }
        reorderTriggerState.intValue++
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (widgetLayoutModeState.value == "adaptive_grid") {
            val isLand = newConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            loadWidgetsForCurrentMode("adaptive_grid", isLand)
        }
    }

    private fun pickAppWidget() {
        val host = appWidgetHost ?: return
        val newWidgetId = host.allocateAppWidgetId()
        pendingWidgetId = newWidgetId

        isWaitingForResult = true
        val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newWidgetId)
        }
        widgetPickLauncher.launch(pickIntent)
    }

    private fun configureOrBindWidget(widgetId: Int) {
        val manager = appWidgetManager ?: return
        val appWidgetInfo = manager.getAppWidgetInfo(widgetId)
        if (appWidgetInfo?.configure != null) {
            isWaitingForResult = true
            try {
                appWidgetHost?.startAppWidgetConfigureActivityForResult(
                    this,
                    widgetId,
                    0,
                    REQUEST_CONFIG_WIDGET,
                    null
                )
            } catch (e: Exception) {
                try {
                    val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = appWidgetInfo.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    }
                    widgetConfigLauncher.launch(configIntent)
                } catch (ex: Exception) {
                    android.util.Log.e("RefuelingActivity", "Cannot launch configuration activity", ex)
                    isWaitingForResult = false
                    saveNewWidgetId(widgetId)
                }
            }
        } else {
            isWaitingForResult = false
            saveNewWidgetId(widgetId)
        }
    }

    private fun reconfigureWidget(widgetId: Int) {
        val manager = appWidgetManager ?: return
        val appWidgetInfo = manager.getAppWidgetInfo(widgetId) ?: return
        if (appWidgetInfo.configure != null) {
            isWaitingForResult = true
            try {
                appWidgetHost?.startAppWidgetConfigureActivityForResult(
                    this,
                    widgetId,
                    0,
                    REQUEST_RECONFIG_WIDGET,
                    null
                )
            } catch (e: Exception) {
                try {
                    val configIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                        component = appWidgetInfo.configure
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    }
                    widgetReconfigLauncher.launch(configIntent)
                } catch (ex: Exception) {
                    android.util.Log.e("RefuelingActivity", "Cannot launch reconfigure activity", ex)
                    isWaitingForResult = false
                    android.widget.Toast.makeText(this, lsString(R.string.ref_bay_toast_reconfig_err), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            android.widget.Toast.makeText(this, lsString(R.string.ref_bay_toast_no_config), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun restorePendingWidget(pending: com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper.PendingWidgetRestore) {
        val manager = appWidgetManager ?: return
        val provider = manager.installedProviders.firstOrNull { it.provider == pending.componentName } ?: return
        pendingWidgetId = pending.widgetId
        pendingProvider = provider
        isRestoringPendingWidget = true
        val allowed = manager.getAppWidgetInfo(pending.widgetId) != null ||
            manager.bindAppWidgetIdIfAllowed(pending.widgetId, provider.provider)
        proceedWithBindingOrConfig(pending.widgetId, provider, allowed)
    }

    private fun saveNewWidgetId(widgetId: Int) {
        isWaitingForResult = false
        isRestoringPendingWidget = false
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper.clearPendingRestore(this, widgetId)
        if (!widgetIdsState.contains(widgetId)) {
            widgetIdsState.add(widgetId)
            if (widgetLayoutModeState.value == "adaptive_grid") {
                val port = LightspeedPreferences.getRefuelingGridWidgetIds(this, false).toMutableList()
                if (!port.contains(widgetId)) {
                    port.add(widgetId)
                    LightspeedPreferences.saveRefuelingGridWidgetIds(this, port, false)
                }
                val land = LightspeedPreferences.getRefuelingGridWidgetIds(this, true).toMutableList()
                if (!land.contains(widgetId)) {
                    land.add(widgetId)
                    LightspeedPreferences.saveRefuelingGridWidgetIds(this, land, true)
                }
            } else {
                saveCurrentModeWidgets()
            }
        } else {
            reorderTriggerState.intValue++
            com.sbf.lightspeed.widget.LightspeedStackWidgetProvider.notifyUpdate(this)
        }
    }

    private fun removeWidgetId(widgetId: Int) {
        if (widgetIdsState.contains(widgetId)) {
            appWidgetHost?.deleteAppWidgetId(widgetId)
            widgetIdsState.remove(widgetId)
            if (widgetLayoutModeState.value == "adaptive_grid") {
                val port = LightspeedPreferences.getRefuelingGridWidgetIds(this, false).toMutableList()
                port.remove(widgetId)
                LightspeedPreferences.saveRefuelingGridWidgetIds(this, port, false)

                val land = LightspeedPreferences.getRefuelingGridWidgetIds(this, true).toMutableList()
                land.remove(widgetId)
                LightspeedPreferences.saveRefuelingGridWidgetIds(this, land, true)
            } else {
                saveCurrentModeWidgets()
            }
        }
    }

    private fun reorderWidget(fromIndex: Int, toIndex: Int) {
        if (fromIndex in widgetIdsState.indices && toIndex in widgetIdsState.indices && fromIndex != toIndex) {
            val item = widgetIdsState.removeAt(fromIndex)
            widgetIdsState.add(toIndex, item)
            reorderTriggerState.intValue++
            saveCurrentModeWidgets()
        }
    }

    private fun saveCurrentModeWidgets() {
        val isLand = isCurrentLandscape()
        if (widgetLayoutModeState.value == "smart_stack") {
            LightspeedPreferences.saveRefuelingStackWidgetIds(this, widgetIdsState.toList())
            com.sbf.lightspeed.widget.LightspeedStackWidgetProvider.notifyUpdate(this)
        } else {
            LightspeedPreferences.saveRefuelingGridWidgetIds(this, widgetIdsState.toList(), isLand)
        }
    }

    private fun toggleLayoutMode() {
        val currentMode = widgetLayoutModeState.value
        val newMode = if (currentMode == "smart_stack") "adaptive_grid" else "smart_stack"

        // 1. Save state of current profile before switching
        saveCurrentModeWidgets()

        // 2. Switch layout mode state
        widgetLayoutModeState.value = newMode
        defaultPrefs().edit().putString(LightspeedPreferences.KEY_REFUELING_WIDGET_LAYOUT, newMode).apply()

        // 3. Load target profile without deleting widget allocations
        loadWidgetsForCurrentMode(newMode)
    }

    override fun onStart() {
        super.onStart()
        isActive = true
        isCustomSleepScreenOffTriggered = false
        enforceKeepScreenOn()
        appWidgetHost?.startListening()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        isWaitingForResult = false
        isCustomSleepScreenOffTriggered = false
        enforceKeepScreenOn()
        appWidgetHost?.startListening()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isCustomSleepScreenOffTriggered) {
            enforceKeepScreenOn()
        }
    }

    override fun onStop() {
        super.onStop()
        val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = pm?.isInteractive == true
        val isKeyguardOrPocketOcclusion = !isInteractive || km?.isKeyguardLocked == true ||
            LightspeedAccessibilityService.lastAppPackage == "com.android.systemui"
        val sleepAction = defaultPrefs().getString(LightspeedPreferences.KEY_REFUELING_SLEEP_ACTION, "oled_black") ?: "oled_black"

        // If still plugged in and not explicitly dismissed by the user, do not let system 2-minute
        // screen timeout or Infinix Pocket Mode / Keyguard occlusion kill Refueling Bay unless
        // the user's custom sleep action is explicitly "screen_off" and triggered.
        if (!isChangingConfigurations && !isWaitingForResult && !isExplicitlyDismissedByUser && isDeviceCurrentlyPluggedIn()) {
            if (!isCustomSleepScreenOffTriggered && (sleepAction != "screen_off" || isKeyguardOrPocketOcclusion)) {
                enforceKeepScreenOn()
                return
            }
        }

        isActive = false
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        appWidgetHost?.stopListening()
        LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        if (!isChangingConfigurations && !isWaitingForResult) {
            val dismissBehavior = defaultPrefs().getString(LightspeedPreferences.KEY_REFUELING_DISMISS_BEHAVIOR, "session") ?: "session"
            val isScreenOffStop = (dismissBehavior == "screen_off" || isCustomSleepScreenOffTriggered) && !isInteractive
            if (!isScreenOffStop) {
                isChargingSessionDismissed = true
            }
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
        if (!isChangingConfigurations && !isWaitingForResult) {
            val dismissBehavior = defaultPrefs().getString(LightspeedPreferences.KEY_REFUELING_DISMISS_BEHAVIOR, "session") ?: "session"
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val isScreenOffStop = dismissBehavior == "screen_off" && pm?.isInteractive == false
            if (!isScreenOffStop) {
                isChargingSessionDismissed = true
            }
        }
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        isActive = false
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        if (!isChangingConfigurations) {
            TacticalWidgetPreviewCache.clear()
            com.sbf.lightspeed.system.LightspeedIconManager.temporaryPickerCache.clear()
            com.sbf.lightspeed.system.LightspeedShortcutManager.temporaryPickerCache.clear()
        }
    }
}
