package com.sbf.lightspeed

import com.sbf.lightspeed.system.logSwallowed
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.res.Configuration
import android.app.AlarmManager
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import com.sbf.lightspeed.settings.resolveOpticalColors
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*
import kotlinx.coroutines.delay

@Composable
fun RefuelingBayScreen(
    activity: Activity,
    widgetIds: List<Int>,
    widgetLayoutMode: String,
    isEditMode: Boolean,
    appWidgetHost: AppWidgetHost?,
    appWidgetManager: AppWidgetManager?,
    onPickWidget: () -> Unit,
    onRemoveWidget: (Int) -> Unit,
    onReorderWidget: (Int, Int) -> Unit,
    onReconfigureWidget: ((Int) -> Unit)? = null,
    onToggleLayoutMode: () -> Unit,
    onToggleEditMode: () -> Unit,
    onDismiss: () -> Unit,
    externalInteractionTimestamp: Long = 0L,
    onDeployWidgetProvider: ((AppWidgetProviderInfo) -> Unit)? = null,
    reorderVersion: Int = 0
) {
    val context = LocalContext.current
    val prefs = remember { context.defaultPrefs() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    LaunchedEffect(isLandscape, widgetLayoutMode) {
        if (widgetLayoutMode == "adaptive_grid") {
            (activity as? LightspeedRefuelingActivity)?.loadWidgetsForCurrentMode("adaptive_grid", isLandscape)
        }
    }

    // Tactical Widget Catalog Picker Modal State
    var showTacticalWidgetPicker by remember { mutableStateOf(false) }

    // Live Telemetry States
    val telemetry = rememberRefuelingBatteryTelemetry(context)
    val batteryPct = telemetry.batteryPct
    val batteryTempC = telemetry.batteryTempC
    val isCharging = telemetry.isCharging
    val isFull = telemetry.isFull
    val wattage = telemetry.wattage
    val timeRemainingMinutes = telemetry.timeRemainingMinutes
    val chargeTypeLabel = telemetry.chargeTypeLabel

    // Keep charging power & thermal history sampling continuously while Refueling Bay is open (including Sleep Shield)
    val latestSampleWattage by rememberUpdatedState(wattage)
    val latestSampleTempC by rememberUpdatedState(batteryTempC)
    val latestIsCharging by rememberUpdatedState(isCharging)
    val latestBatteryPct by rememberUpdatedState(batteryPct)
    LaunchedEffect(Unit) {
        RefuelingTelemetryHistoryBuffer.ensureLoaded(context)
        while (latestBatteryPct <= 0) {
            delay(50L)
        }
        while (true) {
            RefuelingTelemetryHistoryBuffer.record(
                wattage = latestSampleWattage,
                tempC = latestSampleTempC,
                isCharging = latestIsCharging,
                context = context
            )
            delay(2000L)
        }
    }

    // Style, Sleep & Resizable Split Settings (v1.6.2 defaults: Aegis Prism + Backdrop + Last Charge)
    var batteryStyle by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_BATTERY_STYLE, "stealth_diamond") ?: "stealth_diamond") }
    var gaugeScale by remember { mutableFloatStateOf(prefs.getFloat(LightspeedPreferences.KEY_REFUELING_GAUGE_SCALE, 1.0f).coerceIn(0.75f, 1.45f)) }
    var graphMode by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_GRAPH_MODE, "backdrop") ?: "backdrop") }
    var graphSpan by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_GRAPH_SPAN, "charge") ?: "charge") }
    var graphUnpluggedMode by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_GRAPH_UNPLUGGED_MODE, "last_charge") ?: "last_charge") }
    var showGraphLabels by remember { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_GRAPH_LABELS, true)) }
    var showPrevCharge by remember { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_GRAPH_SHOW_PREV, true)) }
    var stayOpenOnUnplug by remember { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_STAY_OPEN_ON_UNPLUG, false)) }
    var sleepTimeoutSetting by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_SLEEP_TIMEOUT, "60s") ?: "60s") }
    var splitRatioPortrait by remember { mutableFloatStateOf(prefs.getFloat(LightspeedPreferences.KEY_REFUELING_SPLIT_RATIO_PORTRAIT, 0.52f).coerceIn(0.3f, 0.7f)) }
    var splitRatioLandscape by remember { mutableFloatStateOf(prefs.getFloat(LightspeedPreferences.KEY_REFUELING_SPLIT_RATIO_LANDSCAPE, 0.44f).coerceIn(0.3f, 0.7f)) }
    var clockFormat by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_CLOCK_FORMAT, "24h_sec") ?: "24h_sec") }
    var dateFormat by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_DATE_FORMAT, "full") ?: "full") }
    var clockFont by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_REFUELING_CLOCK_FONT, "mono") ?: "mono") }
    var showAlarm by remember { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_SHOW_ALARM, true)) }
    var showCustomizationModal by remember { mutableStateOf(false) }
    var dockedWidgetTune by remember { mutableStateOf<DockedWidgetTuneData?>(null) }
    var tuneDismissSignal by remember { mutableIntStateOf(0) }

    val sleepTimeoutMs = when (normalizeRefuelingTimeout(sleepTimeoutSetting)) {
        "5s" -> 5_000L
        "15s" -> 15_000L
        "30s" -> 30_000L
        "60s" -> 60_000L
        "120s" -> 120_000L
        "300s" -> 300_000L
        "never" -> Long.MAX_VALUE
        else -> 60_000L
    }
    val sleepTimeoutMsLatest by rememberUpdatedState(sleepTimeoutMs)

    // OLED Burn-In Sleep Shield & Pocket / Touch Lock States
    var isSleeping by remember { mutableStateOf(false) }
    var isPocketLockOptionEnabled by remember {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_POCKET_LOCK, false))
    }
    var isProximityCovered by remember { mutableStateOf(false) }
    var isManualTouchLocked by remember { mutableStateOf(false) }
    var isTouchLockOledDimOn by remember { mutableStateOf(false) }
    var touchLockDimBrightness by remember {
        mutableFloatStateOf(
            prefs.getFloat(LightspeedPreferences.KEY_TOUCH_LOCK_BRIGHTNESS, DEFAULT_TOUCH_LOCK_BRIGHTNESS)
                .coerceIn(0f, 1f)
        )
    }
    var isTouchLockBlackoutOn by remember { mutableStateOf(false) }
    var isTouchLockOverlayRevealed by remember { mutableStateOf(false) }
    var lastInteractionTimestamp by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(isPocketLockOptionEnabled) {
        if (!isPocketLockOptionEnabled) {
            isProximityCovered = false
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val proxSensor = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY)
        if (sm == null || proxSensor == null || proxSensor.maximumRange <= 0f) {
            isProximityCovered = false
            return@DisposableEffect onDispose {}
        }
        val nearThreshold = minOf(proxSensor.maximumRange, 5.0f)
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent?) {
                val dist = event?.values?.firstOrNull() ?: return
                isProximityCovered = dist < nearThreshold
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, proxSensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
        onDispose {
            try { sm.unregisterListener(listener) } catch (_: Exception) {}
            isProximityCovered = false
        }
    }

    val targetTouchLockWindowBrightness = when {
        isProximityCovered -> REFUELING_OLED_DIM_BRIGHTNESS
        isManualTouchLocked -> resolveTouchLockWindowBrightness(
            oledDimEnabled = isTouchLockOledDimOn,
            completeBlackoutEnabled = isTouchLockBlackoutOn,
            dimBrightness = touchLockDimBrightness,
            isOverlayRevealed = isTouchLockOverlayRevealed
        )
        else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    LaunchedEffect(targetTouchLockWindowBrightness) {
        val lp = activity.window.attributes
        if (lp.screenBrightness != targetTouchLockWindowBrightness) {
            lp.screenBrightness = targetTouchLockWindowBrightness
            activity.window.attributes = lp
        }
    }

    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                LightspeedPreferences.KEY_REFUELING_SLEEP_TIMEOUT -> {
                    sleepTimeoutSetting = prefs.getString(key, "60s") ?: "60s"
                    lastInteractionTimestamp = System.currentTimeMillis()
                }
                LightspeedPreferences.KEY_REFUELING_POCKET_LOCK -> {
                    isPocketLockOptionEnabled = prefs.getBoolean(key, false)
                }
                LightspeedPreferences.KEY_REFUELING_STAY_OPEN_ON_UNPLUG -> {
                    stayOpenOnUnplug = prefs.getBoolean(key, false)
                }
                LightspeedPreferences.KEY_REFUELING_GRAPH_SHOW_PREV -> {
                    showPrevCharge = prefs.getBoolean(key, true)
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    // Smart Stack Memory, Endless Cycle & Pin-Default States
    var isStackMemoryEnabled by remember {
        mutableStateOf(LightspeedPreferences.isRefuelingStackMemoryEnabled(context))
    }
    var isStackLoopEnabled by remember {
        mutableStateOf(LightspeedPreferences.isRefuelingStackLoopEnabled(context))
    }
    var pinnedStackWidgetId by remember {
        mutableIntStateOf(LightspeedPreferences.getRefuelingStackPinnedWidgetId(context))
    }
    var activeStackWidgetId by remember {
        mutableStateOf<Int?>(widgetIds.firstOrNull())
    }
    var hasPendingDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(widgetIds) {
        if (pinnedStackWidgetId > 0 && pinnedStackWidgetId !in widgetIds) {
            pinnedStackWidgetId = -1
            LightspeedPreferences.setRefuelingStackPinnedWidgetId(context, -1)
        }
        if (activeStackWidgetId == null || activeStackWidgetId !in widgetIds) {
            activeStackWidgetId = widgetIds.firstOrNull()
        }
    }

    val isInteractiveEditOrModalOpen = isEditMode ||
        showTacticalWidgetPicker ||
        showCustomizationModal ||
        dockedWidgetTune != null ||
        hasPendingDeleteDialog
    val isInteractiveEditOrModalOpenLatest by rememberUpdatedState(isInteractiveEditOrModalOpen)

    LaunchedEffect(isInteractiveEditOrModalOpen) {
        lastInteractionTimestamp = System.currentTimeMillis()
    }

    LaunchedEffect(externalInteractionTimestamp) {
        if (externalInteractionTimestamp > 0L) {
            lastInteractionTimestamp = externalInteractionTimestamp
        }
    }

    // Cryo Clock States
    var currentTimeStr by remember { mutableStateOf("") }
    var currentDateStr by remember { mutableStateOf("") }
    var nextAlarmStr by remember { mutableStateOf<String?>(null) }

    // AMOLED Burn-In Drift (Micro translation)
    var driftOffsetX by remember { mutableFloatStateOf(0f) }
    var driftOffsetY by remember { mutableFloatStateOf(0f) }

    // Dynamic Arc Colors
    val dynamicArcColor = when {
        batteryPct >= 100 -> LightspeedStyle.colors.accentOk // Emerald Fusion (100%)
        batteryTempC >= 40.0f -> LightspeedTokens.StatusDanger // High Thermal Crimson (>40°C)
        wattage >= 20.0f -> LightspeedStyle.colors.accentInfo // Warp Electric Cyan (>20W)
        wattage >= 10.0f -> LightspeedStyle.colors.accentWarn // Cruising Solar Gold (10W-20W)
        else -> MaterialTheme.colorScheme.primary
    }

    val thermalBadgeColor = when {
        batteryTempC > 42.0f -> LightspeedTokens.StatusDanger // Throttle (>42°C)
        batteryTempC >= 38.0f -> LightspeedStyle.colors.accentWarn // Warm Caution (38°C-42°C)
        else -> LightspeedStyle.colors.accentInfo.copy(alpha = 0.85f) // Normal (<38°C)
    }

    val localeState = LightspeedLocaleEngine.state
    val activeLocale = localeState.primary.locale

    // Ticking Clock, Sleep Shield Timer & Burn-In Drift Loop
    LaunchedEffect(clockFormat, dateFormat, showAlarm, activeLocale, isSleeping) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

        var driftCounter = 0

        while (true) {
            if (!isSleeping) {
                val now = Date()
                currentTimeStr = when (clockFormat) {
                    "24h" -> SimpleDateFormat("HH:mm", activeLocale).format(now)
                    "12h_sec" -> SimpleDateFormat("hh:mm:ss a", activeLocale).format(now)
                    "12h" -> SimpleDateFormat("hh:mm a", activeLocale).format(now)
                    "orbital", "stardate" -> {
                        val cal = java.util.Calendar.getInstance()
                        val year = cal.get(java.util.Calendar.YEAR)
                        val day = cal.get(java.util.Calendar.DAY_OF_YEAR)
                        String.format(Locale.US, "SD %04d.%03d · %02d:%02d", year, day, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
                    }
                    else -> SimpleDateFormat("HH:mm:ss", activeLocale).format(now)
                }

                currentDateStr = when (dateFormat) {
                    "short" -> SimpleDateFormat("EEE, MMM d, yyyy", activeLocale).format(now)
                    "iso" -> SimpleDateFormat("yyyy-MM-dd", activeLocale).format(now)
                    "compact" -> SimpleDateFormat("MMM d", activeLocale).format(now)
                    "hidden" -> ""
                    else -> SimpleDateFormat("EEEE, MMMM d", activeLocale).format(now)
                }

                if (showAlarm) {
                    val nextAlarm = alarmManager?.nextAlarmClock
                    if (nextAlarm != null) {
                        val alarmTime = SimpleDateFormat("hh:mm a", activeLocale).format(Date(nextAlarm.triggerTime))
                        nextAlarmStr = lsString(R.string.ref_bay_next_alarm, alarmTime)
                    } else {
                        nextAlarmStr = null
                    }
                } else {
                    nextAlarmStr = null
                }

                // Drift every 60 iterations (60 seconds)
                driftCounter++
                if (driftCounter >= 60) {
                    driftCounter = 0
                    // Shift between -2px and +2px to avoid OLED phosphor burn-in
                    driftOffsetX = ((-2..2).random()).toFloat()
                    driftOffsetY = ((-2..2).random()).toFloat()
                }
            }

            // Keep FLAG_KEEP_SCREEN_ON held continuously so OLED Shield curtain stays active without OS lock
            (activity as? LightspeedRefuelingActivity)?.enforceKeepScreenOn()

            // Check auto-sleep timeout (paused while Edit Mode, Widget Picker, Tune, or Studio panels are open)
            if (isInteractiveEditOrModalOpenLatest) {
                lastInteractionTimestamp = System.currentTimeMillis()
            } else {
                val idleDuration = System.currentTimeMillis() - lastInteractionTimestamp
                if (sleepTimeoutMsLatest < Long.MAX_VALUE && idleDuration >= sleepTimeoutMsLatest && !isSleeping) {
                    LightspeedAccessibilityService.noteBayDark()
                    isSleeping = true
                    (activity as? LightspeedRefuelingActivity)?.enforceKeepScreenOn()
                    val window = activity.window
                    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                    insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                }
            }

            delay(1000L)
        }
    }

    // Function to wake up from OLED sleep shield
    fun wakeShield() {
        val window = activity.window
        (activity as? LightspeedRefuelingActivity)?.enforceKeepScreenOn()
        isSleeping = false
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        lastInteractionTimestamp = System.currentTimeMillis()
    }

    // Sync System Bars & Accessibility Overlay Sleep Blackout with Sleep / Touch-Lock Complete Blackout State
    val isTouchLockCompleteBlackoutActive = isManualTouchLocked && isTouchLockBlackoutOn && !isTouchLockOverlayRevealed
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(isSleeping, isTouchLockCompleteBlackoutActive) {
        val window = activity.window
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val needBlackoutCurtain = isSleeping || isTouchLockCompleteBlackoutActive
        if (needBlackoutCurtain) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            val isBlackoutEnabled = isTouchLockCompleteBlackoutActive ||
                prefs.getBoolean(LightspeedPreferences.KEY_REFUELING_SLEEP_BLACKOUT, true)
            try {
                if (isBlackoutEnabled && LightspeedRefuelingActivity.isActive) {
                    val useTouchToWake = isSleeping && !isTouchLockCompleteBlackoutActive
                    LightspeedAccessibilityService.instance?.showBaySleepBlackout(
                        touchToWake = useTouchToWake,
                        onWake = if (useTouchToWake) {
                            { activity.runOnUiThread { wakeShield() } }
                        } else null
                    )
                }
                while ((isSleeping || isTouchLockCompleteBlackoutActive) && LightspeedRefuelingActivity.isActive) {
                    if (!lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                        break
                    }
                    LightspeedAccessibilityService.noteBayDark()
                    if (isBlackoutEnabled) {
                        LightspeedAccessibilityService.instance?.sendBaySleepHeartbeat()
                    }
                    delay(1000L)
                }
            } finally {
                LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
            }
        } else {
            LightspeedAccessibilityService.instance?.hideBaySleepBlackout()
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val animatedContentAlpha by animateFloatAsState(
        targetValue = if (isSleeping) 0f else 1f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "sleep_fade"
    )
    val activeDeckTheme = LocalDeckTheme.current
    val shouldBlurFullBay = (showTacticalWidgetPicker || hasPendingDeleteDialog) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        activeDeckTheme.windowBlurRadiusPx > 0
    val targetFullBayBlurDp = if (shouldBlurFullBay) {
        activeDeckTheme.inAppBlurRadiusDp.coerceAtLeast(16f).dp
    } else {
        0.dp
    }
    val animatedFullBayBlurDp by animateDpAsState(
        targetValue = targetFullBayBlurDp,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "refueling_modal_blur"
    )

    // True Black OLED Root Box
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Dashboard Content Layer (active only when awake or animating)
        if (!isSleeping || animatedContentAlpha > 0.01f) {
            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && animatedFullBayBlurDp > 0.5.dp) {
                Modifier.blur(animatedFullBayBlurDp)
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                lastInteractionTimestamp = System.currentTimeMillis()
                            },
                            onDoubleTap = {
                                val window = activity.window
                                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                                insetsController.show(WindowInsetsCompat.Type.systemBars())
                                val lp = window.attributes
                                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                window.attributes = lp
                                onDismiss()
                            }
                        )
                    }
                    .padding(16.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .offset { IntOffset(driftOffsetX.roundToInt(), driftOffsetY.roundToInt()) }
                    .alpha(animatedContentAlpha)
            ) {
                val openClockGaugeStudio = {
                    tuneDismissSignal++
                    dockedWidgetTune = null
                    showCustomizationModal = true
                }

                RefuelingSplitHostLayout(
                    isLandscape = isLandscape,
                    splitRatio = if (isLandscape) splitRatioLandscape else splitRatioPortrait,
                    context = context,
                    activity = activity,
                    onDismiss = onDismiss,
                    onUserInteraction = { lastInteractionTimestamp = System.currentTimeMillis() },
                    primaryPane = { paneModifier ->
                        RefuelingPrimaryPane(
                            context = context,
                            activity = activity,
                            dockedWidgetTune = dockedWidgetTune,
                            isLandscape = isLandscape,
                            wattage = wattage,
                            batteryTempC = batteryTempC,
                            batteryPct = batteryPct,
                            chargeTypeLabel = chargeTypeLabel,
                            timeRemainingMinutes = timeRemainingMinutes,
                            isCharging = isCharging,
                            isFull = isFull,
                            batteryStyle = batteryStyle,
                            gaugeScale = gaugeScale,
                            graphMode = graphMode,
                            graphSpan = graphSpan,
                            graphUnpluggedMode = graphUnpluggedMode,
                            showGraphLabels = showGraphLabels,
                            showPrevCharge = showPrevCharge,
                            dynamicArcColor = dynamicArcColor,
                            thermalBadgeColor = thermalBadgeColor,
                            currentTimeStr = currentTimeStr,
                            currentDateStr = currentDateStr,
                            nextAlarmStr = nextAlarmStr,
                            showAlarm = showAlarm,
                            clockFormat = clockFormat,
                            clockFont = clockFont,
                            onOpenCustomization = openClockGaugeStudio,
                            onCycleGraphSpan = {
                                val nextSpan = nextRefuelingGraphSpan(graphSpan)
                                graphSpan = nextSpan
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_GRAPH_SPAN, nextSpan).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onTogglePrevCharge = {
                                val nextPrev = !showPrevCharge
                                showPrevCharge = nextPrev
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_REFUELING_GRAPH_SHOW_PREV, nextPrev).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onUserInteraction = { lastInteractionTimestamp = System.currentTimeMillis() },
                            onDismiss = onDismiss,
                            modifier = paneModifier
                        )
                    },
                    secondaryPane = { paneModifier ->
                        RefuelingSecondaryPane(
                            activity = activity,
                            showCustomizationPanel = showCustomizationModal,
                            isLandscape = isLandscape,
                            widgetIds = widgetIds,
                            widgetLayoutMode = widgetLayoutMode,
                            isEditMode = isEditMode,
                            appWidgetHost = appWidgetHost,
                            appWidgetManager = appWidgetManager,
                            reorderVersion = reorderVersion,
                            isStackMemoryEnabled = isStackMemoryEnabled,
                            isStackLoopEnabled = isStackLoopEnabled,
                            pinnedStackWidgetId = pinnedStackWidgetId,
                            activeStackWidgetId = activeStackWidgetId,
                            batteryStyle = batteryStyle,
                            gaugeScale = gaugeScale,
                            graphMode = graphMode,
                            graphSpan = graphSpan,
                            graphUnpluggedMode = graphUnpluggedMode,
                            showGraphLabels = showGraphLabels,
                            showPrevCharge = showPrevCharge,
                            stayOpenOnUnplug = stayOpenOnUnplug,
                            sleepTimeout = sleepTimeoutSetting,
                            splitRatio = if (isLandscape) splitRatioLandscape else splitRatioPortrait,
                            clockFormat = clockFormat,
                            dateFormat = dateFormat,
                            clockFont = clockFont,
                            showAlarm = showAlarm,
                            tuneDismissSignal = tuneDismissSignal,
                            onDockedTuneChange = { tune ->
                                dockedWidgetTune = tune
                                if (tune != null) showCustomizationModal = false
                            },
                            onActiveStackWidgetChange = { activeStackWidgetId = it },
                            onDeleteDialogOpenChange = { hasPendingDeleteDialog = it },
                            onToggleLayoutMode = onToggleLayoutMode,
                            onToggleEditMode = onToggleEditMode,
                            onAddWidget = { showTacticalWidgetPicker = true },
                            onRemoveWidget = { removedId ->
                                if (removedId == pinnedStackWidgetId) {
                                    pinnedStackWidgetId = -1
                                    LightspeedPreferences.setRefuelingStackPinnedWidgetId(context, -1)
                                }
                                onRemoveWidget(removedId)
                            },
                            onReorderWidget = onReorderWidget,
                            onReconfigureWidget = onReconfigureWidget,
                            onToggleStackMemory = {
                                val (nextMem, nextPinned) = toggleRefuelingStackMemoryState(
                                    currentMemoryEnabled = isStackMemoryEnabled,
                                    currentPinnedWidgetId = pinnedStackWidgetId
                                )
                                isStackMemoryEnabled = nextMem
                                pinnedStackWidgetId = nextPinned
                                LightspeedPreferences.setRefuelingStackMemoryEnabled(context, nextMem)
                                LightspeedPreferences.setRefuelingStackPinnedWidgetId(context, nextPinned)
                                com.sbf.lightspeed.system.LightspeedHapticEngine.tick(context)
                                Toast.makeText(
                                    context,
                                    lsString(if (nextMem) R.string.ref_bay_stack_mem_toast_on else R.string.ref_bay_stack_mem_toast_off),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onToggleStackPin = {
                                val targetId = activeStackWidgetId ?: widgetIds.firstOrNull() ?: return@RefuelingSecondaryPane
                                val (nextMem, nextPinned) = toggleRefuelingStackPinState(
                                    currentMemoryEnabled = isStackMemoryEnabled,
                                    currentPinnedWidgetId = pinnedStackWidgetId,
                                    activeWidgetId = targetId
                                )
                                isStackMemoryEnabled = nextMem
                                pinnedStackWidgetId = nextPinned
                                LightspeedPreferences.setRefuelingStackMemoryEnabled(context, nextMem)
                                LightspeedPreferences.setRefuelingStackPinnedWidgetId(context, nextPinned)
                                com.sbf.lightspeed.system.LightspeedHapticEngine.tick(context)
                                Toast.makeText(
                                    context,
                                    lsString(if (nextPinned == targetId) R.string.ref_bay_stack_pin_toast_on else R.string.ref_bay_stack_pin_toast_off),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onToggleStackLoop = {
                                val nextLoop = !isStackLoopEnabled
                                isStackLoopEnabled = nextLoop
                                LightspeedPreferences.setRefuelingStackLoopEnabled(context, nextLoop)
                                com.sbf.lightspeed.system.LightspeedHapticEngine.tick(context)
                                Toast.makeText(
                                    context,
                                    lsString(if (nextLoop) R.string.ref_bay_stack_loop_toast_on else R.string.ref_bay_stack_loop_toast_off),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onBatteryStyleChange = {
                                batteryStyle = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_BATTERY_STYLE, it).apply()
                            },
                            onGaugeScaleChange = {
                                gaugeScale = it
                                prefs.edit().putFloat(LightspeedPreferences.KEY_REFUELING_GAUGE_SCALE, it).apply()
                            },
                            onGraphModeChange = {
                                graphMode = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_GRAPH_MODE, it).apply()
                            },
                            onGraphSpanChange = {
                                graphSpan = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_GRAPH_SPAN, it).apply()
                            },
                            onGraphUnpluggedModeChange = {
                                graphUnpluggedMode = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_GRAPH_UNPLUGGED_MODE, it).apply()
                            },
                            onShowGraphLabelsChange = {
                                showGraphLabels = it
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_REFUELING_GRAPH_LABELS, it).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onShowPrevChargeChange = {
                                showPrevCharge = it
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_REFUELING_GRAPH_SHOW_PREV, it).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onStayOpenOnUnplugChange = {
                                stayOpenOnUnplug = it
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_REFUELING_STAY_OPEN_ON_UNPLUG, it).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onSleepTimeoutChange = {
                                sleepTimeoutSetting = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_SLEEP_TIMEOUT, it).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            },
                            onSplitRatioChange = { newRatio ->
                                if (isLandscape) {
                                    splitRatioLandscape = newRatio
                                    prefs.edit().putFloat(LightspeedPreferences.KEY_REFUELING_SPLIT_RATIO_LANDSCAPE, newRatio).apply()
                                } else {
                                    splitRatioPortrait = newRatio
                                    prefs.edit().putFloat(LightspeedPreferences.KEY_REFUELING_SPLIT_RATIO_PORTRAIT, newRatio).apply()
                                }
                            },
                            onClockFormatChange = {
                                clockFormat = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_CLOCK_FORMAT, it).apply()
                            },
                            onDateFormatChange = {
                                dateFormat = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_DATE_FORMAT, it).apply()
                            },
                            onClockFontChange = {
                                clockFont = it
                                prefs.edit().putString(LightspeedPreferences.KEY_REFUELING_CLOCK_FONT, it).apply()
                            },
                            onShowAlarmChange = {
                                showAlarm = it
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_REFUELING_SHOW_ALARM, it).apply()
                            },
                            onDismissCustomization = { showCustomizationModal = false },
                            modifier = paneModifier
                        )
                    }
                )
            }
        }

        // 2. Full-Screen Sleep Shield Layer (TOPMOST)
        if (isSleeping && !isProximityCovered) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .zIndex(9999f)
                    .refuelingBayUnlockSwipe(context, activity, onDismiss)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { wakeShield() },
                            onDoubleTap = {
                                val window = activity.window
                                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                                insetsController.show(WindowInsetsCompat.Type.systemBars())
                                val lp = window.attributes
                                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                window.attributes = lp
                                onDismiss()
                            }
                        )
                    }
            )
        }

        // 2b. Refined Tactical HUD Touch-Lock Button (low-profile, blends cleanly with OLED Refueling Bay)
        if (!isSleeping && !isProximityCovered && !isManualTouchLocked && !showTacticalWidgetPicker && !showCustomizationModal) {
            val hudSnapshot = LocalDeckTheme.current
            val hudOptical = hudSnapshot.resolveOpticalColors()
            val lockCorner = (hudSnapshot.cornerRadiusDp * 0.42f).coerceIn(10f, 14f).dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(top = 6.dp, end = 8.dp)
                    .size(44.dp)
                    .clip(RoundedCornerShape(lockCorner))
                    .clickable {
                        com.sbf.lightspeed.system.LightspeedHapticEngine.centralCommandClick(context)
                        isTouchLockOledDimOn = false
                        isTouchLockBlackoutOn = false
                        isTouchLockOverlayRevealed = false
                        isManualTouchLocked = true
                    }
                    .zIndex(9000f),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(lockCorner))
                        .background(hudOptical.panelColor.copy(alpha = 0.54f))
                        .border(0.8.dp, hudOptical.borderColor.copy(alpha = 0.30f), RoundedCornerShape(lockCorner)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = lsString(R.string.act_touch_lock),
                        tint = LightspeedStyle.colors.textPrimary.copy(alpha = 0.80f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 2c. Manual Touch-Lock Shield (clear bay, adjustable OLED Dim, or Complete Blackout curtain)
        if (isManualTouchLocked && !isProximityCovered) {
            RefuelingTouchLockOverlay(
                context = context,
                onUnlocked = {
                    isManualTouchLocked = false
                    isTouchLockOledDimOn = false
                    isTouchLockBlackoutOn = false
                    isTouchLockOverlayRevealed = false
                    lastInteractionTimestamp = System.currentTimeMillis()
                },
                oledDimEnabled = isTouchLockOledDimOn,
                onToggleOledDim = { isTouchLockOledDimOn = it },
                dimBrightness = touchLockDimBrightness,
                onDimBrightnessChange = { next ->
                    val clamped = next.coerceIn(0f, 1f)
                    touchLockDimBrightness = clamped
                    prefs.edit().putFloat(LightspeedPreferences.KEY_TOUCH_LOCK_BRIGHTNESS, clamped).apply()
                },
                completeBlackoutEnabled = isTouchLockBlackoutOn,
                onToggleCompleteBlackout = { isTouchLockBlackoutOn = it },
                onRevealStateChanged = { isTouchLockOverlayRevealed = it }
            )
        }

        // 2d. Automatic Proximity Pocket-Lock Shield (true black, swallows 100% of touches while occluded)
        if (isPocketLockOptionEnabled && isProximityCovered) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .zIndex(10000f)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = lsString(R.string.ref_bay_pocket_locked),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.35f)
                )
            }
        }

        // 3. Tactical In-App Widget Picker Modal
        if (showTacticalWidgetPicker) {
            DeckTheme {
                TacticalWidgetPickerModal(
                    onDismiss = { showTacticalWidgetPicker = false },
                    onSelectProvider = { provider ->
                        showTacticalWidgetPicker = false
                        onDeployWidgetProvider?.invoke(provider)
                    }
                )
            }
        }
    }
}
