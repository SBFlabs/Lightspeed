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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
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
            val reconfigId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                ?: AppWidgetManager.INVALID_APPWIDGET_ID
            if (reconfigId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                RefuelingWidgetHostViewCache.evictWidget(appWidgetHost, reconfigId)
            }
            reorderTriggerState.intValue++
        }
    }

    private var appWidgetHost: AppWidgetHost? = null
    private var appWidgetManager: AppWidgetManager? = null
    private var isWidgetHostListening: Boolean = false
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    private fun startWidgetHostListening() {
        val host = appWidgetHost ?: return
        if (isWidgetHostListening) return
        try {
            host.startListening()
            isWidgetHostListening = true
        } catch (e: Exception) {
            logSwallowed("LightspeedRefuelingActivity", "startWidgetHostListening", e)
        }
    }

    private fun stopWidgetHostListening() {
        val host = appWidgetHost ?: return
        if (!isWidgetHostListening) return
        isWidgetHostListening = false
        try {
            host.stopListening()
        } catch (e: Exception) {
            logSwallowed("LightspeedRefuelingActivity", "stopWidgetHostListening", e)
        }
    }

    private fun cleanupPendingWidgetId() {
        val id = pendingWidgetId
        val wasRestore = isRestoringPendingWidget
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProvider = null
        isRestoringPendingWidget = false
        if (!wasRestore && id != AppWidgetManager.INVALID_APPWIDGET_ID && !widgetIdsState.contains(id)) {
            try {
                appWidgetHost?.deleteAppWidgetId(id)
            } catch (e: Exception) {
                logSwallowed("LightspeedRefuelingActivity", "cleanupPendingWidgetId", e)
            }
        }
    }

    private val widgetIdsState = mutableStateListOf<Int>()
    private var reorderTriggerState = mutableIntStateOf(0)
    private var widgetLayoutModeState = mutableStateOf("smart_stack")
    private var isEditModeState = mutableStateOf(false)
    private val interactionTimestampState = mutableLongStateOf(System.currentTimeMillis())

    override fun onUserInteraction() {
        super.onUserInteraction()
        interactionTimestampState.longValue = System.currentTimeMillis()
        RefuelingPowerLogic.noteUserActivity()
    }

    private var isWaitingForResult: Boolean = false
    private var pendingProvider: AppWidgetProviderInfo? = null
    private var isRestoringPendingWidget: Boolean = false
    @Volatile internal var isExplicitlyDismissedByUser: Boolean = false
    private var powerDisconnectReceiverRegistered: Boolean = false

    private val powerDisconnectReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_POWER_DISCONNECTED) return
            val bat = try {
                registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            } catch (_: Exception) {
                null
            }
            val plugged = bat?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            // Ignore OEM charge-cap pauses (e.g. Samsung 80% protection) where cable stays plugged != 0
            if (plugged != 0) return
            val stayOpen = defaultPrefs().getBoolean(
                LightspeedPreferences.KEY_REFUELING_STAY_OPEN_ON_UNPLUG,
                false
            )
            if (!stayOpen && !isFinishing) {
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                insetsController.show(WindowInsetsCompat.Type.systemBars())
                val lp = window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
                LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
                finish()
            }
        }
    }

    fun enforceKeepScreenOn() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.keepScreenOn = true
    }

    private fun isDeviceCurrentlyPluggedIn(): Boolean {
        return try {
            val intent = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = intent?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val status = intent?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
            RefuelingPowerLogic.isPluggedOrCharging(plugged, status)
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
                if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID && pendingWidgetId != widgetId) {
                    cleanupPendingWidgetId()
                }
                pendingWidgetId = widgetId
                configureOrBindWidget(widgetId)
            } else {
                cleanupPendingWidgetId()
            }
        } else {
            cleanupPendingWidgetId()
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
            if (!wasRestore && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID && !widgetIdsState.contains(widgetId)) {
                appWidgetHost?.deleteAppWidgetId(widgetId)
            }
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
            pendingProvider = null
        }
    }

    private val widgetReconfigLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        isWaitingForResult = false
        val reconfigId = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (reconfigId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            RefuelingWidgetHostViewCache.evictWidget(appWidgetHost, reconfigId)
        }
        reorderTriggerState.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LightspeedLocaleEngine.init(this)
        isActive = true
        isChargingSessionDismissed = false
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
        startWidgetHostListening()

        if (!powerDisconnectReceiverRegistered) {
            try {
                ContextCompat.registerReceiver(
                    this,
                    powerDisconnectReceiver,
                    android.content.IntentFilter(Intent.ACTION_POWER_DISCONNECTED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                powerDisconnectReceiverRegistered = true
            } catch (e: Exception) {
                logSwallowed("LightspeedRefuelingActivity", "registerPowerDisconnectReceiver", e)
            }
        }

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
        cleanupPendingWidgetId()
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
            try {
                widgetBindLauncher.launch(bindIntent)
            } catch (e: Exception) {
                logSwallowed("LightspeedRefuelingActivity", "proceedWithBindingOrConfig", e)
                isWaitingForResult = false
                cleanupPendingWidgetId()
            }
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
        cleanupPendingWidgetId()
        val newWidgetId = host.allocateAppWidgetId()
        pendingWidgetId = newWidgetId

        isWaitingForResult = true
        val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newWidgetId)
        }
        try {
            widgetPickLauncher.launch(pickIntent)
        } catch (e: Exception) {
            logSwallowed("LightspeedRefuelingActivity", "pickAppWidget", e)
            isWaitingForResult = false
            cleanupPendingWidgetId()
        }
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
            RefuelingWidgetHostViewCache.evictWidget(appWidgetHost, widgetId)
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
        enforceKeepScreenOn()
        startWidgetHostListening()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        isWaitingForResult = false
        enforceKeepScreenOn()
        startWidgetHostListening()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enforceKeepScreenOn()
        }
    }

    override fun onStop() {
        super.onStop()
        val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val isInteractive = pm?.isInteractive == true

        // Always balance AppWidgetHost listening when stopped; onStart/onResume re-enables it if resumed.
        stopWidgetHostListening()

        // If still plugged in and not explicitly dismissed/finishing, do not let system 2-minute
        // screen timeout or OEM Pocket Mode / Keyguard occlusion kill Refueling Bay.
        if (!isFinishing && !isChangingConfigurations && !isWaitingForResult && !isExplicitlyDismissedByUser && isDeviceCurrentlyPluggedIn()) {
            enforceKeepScreenOn()
            return
        }

        isActive = false
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        if (!isChangingConfigurations && !isWaitingForResult) {
            val dismissBehavior = defaultPrefs().getString(LightspeedPreferences.KEY_REFUELING_DISMISS_BEHAVIOR, "session") ?: "session"
            val isScreenOffStop = dismissBehavior == "screen_off" && !isInteractive
            if (!isScreenOffStop) {
                isChargingSessionDismissed = true
            }
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (powerDisconnectReceiverRegistered) {
            powerDisconnectReceiverRegistered = false
            try {
                unregisterReceiver(powerDisconnectReceiver)
            } catch (e: Exception) {
                logSwallowed("LightspeedRefuelingActivity", "unregisterPowerDisconnectReceiver", e)
            }
        }
        stopWidgetHostListening()
        if (!isChangingConfigurations) {
            cleanupPendingWidgetId()
            RefuelingWidgetHostViewCache.clearHost(appWidgetHost)
        }
        appWidgetHost = null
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
