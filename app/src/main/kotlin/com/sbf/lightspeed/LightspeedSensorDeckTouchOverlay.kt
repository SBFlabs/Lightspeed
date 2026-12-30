package com.sbf.lightspeed

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedTimeoutEngine
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Dedicated, isolated touch target overlay window for Sensor Area (Top-Edge) Gestures.
 *
 * Sized and positioned on WindowManager to match the exact user-configured Sensor Area geometry
 * (sensorLeft, sensorTop, spanPx, sensorHeight).
 *
 * All touches landing outside this exact rectangle physically miss this window, ensuring 100%
 * pass-through for the Android notification shade, status bar icons, Horizon Rails, and underlying apps.
 */
class LightspeedSensorDeckTouchOverlay(
    context: Context,
    private val service: AccessibilityService,
    private val isBottom: Boolean = false
) : View(context) {

    private val prefs = service.defaultPrefs()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val macroPrefix = if (isBottom) "pref_macro_action_BOTTOM_STATUSBAR_" else "pref_macro_action_STATUSBAR_"
    private val defaultMacroBase = if (isBottom) "pref_macro_action_BOTTOM_STATUSBAR" else "pref_macro_action_STATUSBAR"

    private val previewPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val previewTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val previewRect = android.graphics.RectF()

    init {
        syncDrawability()
    }

    internal fun syncDrawability() {
        val shouldDraw = isBottom && (
            prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_PREVIEW, false) ||
                prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_TRANSPARENCY, 0) > 0
            )
        setWillNotDraw(!shouldDraw)
    }

    internal fun isScrubInProgress(): Boolean = isScrubbing || isHoldFired

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (isBottom) {
            val isPreview = prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_PREVIEW, false)
            val transparencyPct = prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_TRANSPARENCY, 0)
            val density = resources.displayMetrics.density
            val wF = width.toFloat()
            val hF = height.toFloat()

            if (isPreview) {
                val m3Primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.resources.getColor(android.R.color.system_accent1_300, context.theme)
                } else {
                    android.graphics.Color.parseColor("#90CAF9")
                }
                previewPaint.style = android.graphics.Paint.Style.FILL
                previewPaint.color = android.graphics.Color.argb(120, android.graphics.Color.red(m3Primary), android.graphics.Color.green(m3Primary), android.graphics.Color.blue(m3Primary))
                previewRect.set(0f, 0f, wF, hF)
                canvas.drawRoundRect(previewRect, 8f * density, 8f * density, previewPaint)

                previewPaint.style = android.graphics.Paint.Style.STROKE
                previewPaint.strokeWidth = 2f * density
                previewPaint.color = android.graphics.Color.WHITE
                previewRect.set(1f * density, 1f * density, wF - 1f * density, hF - 1f * density)
                canvas.drawRoundRect(previewRect, 8f * density, 8f * density, previewPaint)

                previewTextPaint.textSize = 10f * density
                previewTextPaint.color = android.graphics.Color.WHITE
                canvas.drawText("✦ SENSOR AREA (BOTTOM EDGE)", wF / 2f, (hF / 2f) + 3.5f * density, previewTextPaint)
            } else if (transparencyPct > 0) {
                val alpha = (transparencyPct * 2.55f).toInt().coerceIn(10, 255)
                previewPaint.style = android.graphics.Paint.Style.FILL
                previewPaint.color = android.graphics.Color.argb(alpha, 255, 255, 255)
                previewRect.set(0f, 0f, wF, hF)
                canvas.drawRoundRect(previewRect, 4f * density, 4f * density, previewPaint)
            }
        }
    }

    private var startRawX = 0f
    private var startRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var furthestX = 0f
    private var isHoldFired = false
    private var isSecondTapInSequence = false
    private var currentGesture: SensorGesture = SensorGesture.NONE
    private var isHorizontalEngaged = false
    private var isDownwardPullFired = false
    private var lastTapTime = 0L
    private var pendingTapRunnable: Runnable? = null
    private var pendingHoldReleaseAction: String? = null

    private fun isNotificationShadeOrQsActive(): Boolean {
        val lsService = service as? LightspeedAccessibilityService
        if (lsService?.isNotificationShadeActive == true) {
            return true
        }

        val km = service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isLocked = km?.isKeyguardLocked == true

        try {
            val root = service.rootInActiveWindow
            if (root != null) {
                val pkg = root.packageName?.toString()
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
                val isSysUi = pkg == "com.android.systemui"
                if (isSysUi && !isLocked) {
                    return true
                }
            }
        } catch (e: Exception) { logSwallowed("LightspeedSensorDeckTouchOverlay", "isNotificationShadeOrQsActive:79", e) }

        try {
            val windows = service.windows
            if (!windows.isNullOrEmpty()) {
                for (w in windows) {
                    val title = w.title?.toString() ?: ""
                    val isShade = title.contains("Notification", ignoreCase = true) ||
                            title.contains("Shade", ignoreCase = true) ||
                            title.contains("QuickSettings", ignoreCase = true) ||
                            title.contains("Quick Settings", ignoreCase = true)
                    if (isShade && (w.isActive || w.isFocused)) {
                        return true
                    }
                    if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && (w.isActive || w.isFocused)) {
                        val root = w.root
                        val pkg = root?.packageName?.toString()
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            @Suppress("DEPRECATION")
                            root?.recycle()
                        }
                        val isSysUi = pkg == "com.android.systemui"
                        if (isSysUi && !isLocked) {
                            return true
                        }
                    }
                }
            }
        } catch (e: Exception) { logSwallowed("LightspeedSensorDeckTouchOverlay", "isNotificationShadeOrQsActive:107", e) }

        return false
    }

    // Scrubbing State (Hold-to-Scrub & Long-Sweep Scrub)
    private var isScrubbing = false
    private var activeScrubType = "none"
    private var activeScrubActionKey: String? = null
    private var lastScrubRawX = 0f
    private var lastScrubRawY = 0f
    private var latestRawX = 0f
    private var latestRawY = 0f
    private var scrubAccumulator = 0f
    private var scrubCurrentValue = 0
    private var scrubHudTitle = ""
    private var scrubHudValue = ""

    private fun isScrubAction(action: String): Boolean {
        return action in listOf(
            "system:screen_timeout", "ACTION_SCREEN_TIMEOUT", "screen_timeout",
            "system:volume", "ACTION_VOLUME", "volume", "scrub:volume",
            "system:brightness", "ACTION_BRIGHTNESS", "brightness", "scrub:brightness",
            "system:scroll_scrub", "ACTION_SCROLL_SCRUB", "scroll_scrub", "scrub:scroll",
            "system:scrub_gravity", "ACTION_SCRUB_GRAVITY", "scrub_gravity", "scrub:gravity",
            "system:media_scrubber", "ACTION_MEDIA_SCRUBBER", "media_scrubber"
        )
    }

    private fun normalizeScrubAction(action: String): String {
        return when (action) {
            "system:screen_timeout", "ACTION_SCREEN_TIMEOUT", "screen_timeout" -> "system:screen_timeout"
            "system:volume", "ACTION_VOLUME", "volume", "scrub:volume" -> "system:volume"
            "system:brightness", "ACTION_BRIGHTNESS", "brightness", "scrub:brightness" -> "system:brightness"
            "system:scroll_scrub", "ACTION_SCROLL_SCRUB", "scroll_scrub", "scrub:scroll" -> "system:scroll_scrub"
            "system:scrub_gravity", "ACTION_SCRUB_GRAVITY", "scrub_gravity", "scrub:gravity" -> "system:scrub_gravity"
            "system:media_scrubber", "ACTION_MEDIA_SCRUBBER", "media_scrubber" -> "system:media_scrubber"
            else -> action
        }
    }

    private fun initScrubStateAndHud(scrubType: String) {
        val fallbackKey = activeScrubActionKey ?: defaultMacroBase

        when (scrubType) {
            "system:screen_timeout" -> {
                val res = CruiseScrubEngine.executeTimeoutScrub(context, 0)
                scrubCurrentValue = res.currentValue
                scrubHudTitle = res.title
                scrubHudValue = res.value
                CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
            }
            "system:volume" -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    val res = CruiseScrubEngine.executeVolumeScrub(context, prefs, am, -1, 0)
                    scrubCurrentValue = res.currentValue
                    scrubHudTitle = res.title
                    scrubHudValue = res.value
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                }
            }
            "system:brightness" -> {
                val res = CruiseScrubEngine.executeBrightnessScrub(context, prefs, -1, 0)
                if (res != null) {
                    scrubCurrentValue = res.currentValue
                    scrubHudTitle = res.title
                    scrubHudValue = res.value
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                }
            }
            "system:scroll_scrub" -> {
                scrubCurrentValue = 1
                scrubHudTitle = "SCROLL SCRUB"
                scrubHudValue = "ACTIVE"
                CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, scrubHudTitle, scrubHudValue, 1, 1)
            }
            "system:media_scrubber" -> {
                val res = CruiseScrubEngine.executeMediaScrub(context, prefs, 0, fallbackKey)
                scrubCurrentValue = res.currentValue
                scrubHudTitle = res.title
                scrubHudValue = res.value
                CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
            }
            "system:scrub_gravity" -> {
                val res = CruiseScrubEngine.executeGravityScrub(context, -1, 0)
                scrubCurrentValue = res.currentValue
                scrubHudTitle = res.title
                scrubHudValue = res.value
                CruiseScrubEngine.dispatchScrubHud(context, prefs, scrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
            }
        }
    }

    private fun handleScrubMotion(rawDx: Float, rawDy: Float) {
        // Axis Lock: Status Bar Sensor Deck ALWAYS uses X-axis.
        val delta = rawDx
        scrubAccumulator += delta

        val density = resources.displayMetrics.density
        val stepThreshold = 26f * density

        if (abs(scrubAccumulator) >= stepThreshold) {
            val steps = (scrubAccumulator / stepThreshold).toInt()
            scrubAccumulator %= stepThreshold

            val fallbackKey = activeScrubActionKey ?: defaultMacroBase

            when (activeScrubType) {
                "system:screen_timeout" -> {
                    val res = CruiseScrubEngine.executeTimeoutScrub(context, steps) {
                        triggerHaptic(20, 140)
                    }
                    scrubCurrentValue = res.currentValue
                    scrubHudValue = res.value
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                }
                "system:volume" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    if (am != null) {
                        val res = CruiseScrubEngine.executeVolumeScrub(context, prefs, am, scrubCurrentValue, steps) {
                            triggerHaptic(18, 110)
                        }
                        scrubCurrentValue = res.currentValue
                        scrubHudValue = res.value
                        CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                    }
                }
                "system:brightness" -> {
                    val res = CruiseScrubEngine.executeBrightnessScrub(context, prefs, scrubCurrentValue, steps, stepMultiplier = 1.5f) {
                        triggerHaptic(14, 90)
                    }
                    if (res != null) {
                        scrubCurrentValue = res.currentValue
                        scrubHudValue = res.value
                        CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                    }
                }
                "system:scroll_scrub" -> {
                    com.sbf.lightspeed.system.LightspeedScrollScrubEngine.executeScrollScrub(context, steps)
                    scrubCurrentValue = 1
                    scrubHudValue = if (steps > 0) "▲ SCROLL UP" else "▼ SCROLL DOWN"
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, "SCROLL SCRUB", scrubHudValue, 1, 1)
                }
                "system:media_scrubber" -> {
                    val res = CruiseScrubEngine.executeMediaScrub(context, prefs, steps, fallbackKey) {
                        triggerHaptic(14, 90)
                    }
                    scrubCurrentValue = res.currentValue
                    scrubHudValue = res.value
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                }
                "system:scrub_gravity" -> {
                    val res = CruiseScrubEngine.executeGravityScrub(context, scrubCurrentValue, steps, commit = false) {
                        triggerHaptic(22, 140)
                    }
                    scrubCurrentValue = res.currentValue
                    scrubHudValue = res.value
                    CruiseScrubEngine.dispatchScrubHud(context, prefs, activeScrubType, fallbackKey, res.title, res.value, res.stepIndex, res.totalSteps)
                }
            }
        }
    }

    private val holdRunnable = Runnable {
        val gestureKey = if (currentGesture != SensorGesture.NONE) currentGesture.name else if (isSecondTapInSequence) "DOUBLE_TAP" else "TAP"
        val holdActionKey = "${macroPrefix}${gestureKey}_HOLD"
        val defaultHold = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(holdActionKey)
        val configuredHold = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
            service,
            holdActionKey,
            defaultHold
        )
        val (action, resolvedKey) = if (configuredHold != "none") {
            configuredHold to holdActionKey
        } else {
            "none" to null
        }

        if (action != "none") {
            if (isScrubAction(action)) {
                isHoldFired = true
                isScrubbing = true
                activeScrubType = normalizeScrubAction(action)
                activeScrubActionKey = resolvedKey
                lastScrubRawX = latestRawX
                lastScrubRawY = latestRawY
                scrubAccumulator = 0f
                triggerHaptic(35, 180)
                initScrubStateAndHud(activeScrubType)
            } else if (action == "system:scroll_to_top" || action == "system:scroll_to_bottom") {
                // Defer swipe-scroll dispatch until pointer lifts so physical touch does not cancel dispatchGesture()
                isHoldFired = true
                pendingHoldReleaseAction = action
                triggerHaptic(40, 200)
            } else {
                isHoldFired = true
                triggerHaptic(40, 200)
                performActionByName(action)
            }
        }
    }

    init {
        isClickable = true
        isFocusable = false
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
        uiHandler.removeCallbacks(holdRunnable)
        if (isScrubbing) {
            isScrubbing = false
            activeScrubActionKey = null
            LightspeedStatusBarOverlay.dismissActionHud(0L)
        }
    }

    private fun triggerHaptic(durationMs: Long = 25, amplitude: Int = 140) {
        LightspeedHapticEngine.vibrate(context, durationMs, amplitude)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val enabledKey = if (isBottom) LightspeedPreferences.KEY_BOTTOM_STATUSBAR_ENABLED else LightspeedPreferences.KEY_STATUSBAR_ENABLED
        val isSensorEnabled = prefs.getBoolean(enabledKey, false)
        if (!isSensorEnabled) return false
        if (isNotificationShadeOrQsActive()) return false

        val density = resources.displayMetrics.density
        val sensKey = if (isBottom) LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SENSITIVITY else LightspeedPreferences.KEY_STATUSBAR_SENSITIVITY
        val sensPref = prefs.getInt(sensKey, 25)
        val threshold = (sensPref * 0.5f * density).coerceAtLeast(10f * density)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                com.sbf.lightspeed.settings.CentralCommandBackdropBlur.prewarmForGesture(context)
                isDownwardPullFired = false
                pendingHoldReleaseAction = null
                latestRawX = event.rawX
                latestRawY = event.rawY
                val nowDown = SystemClock.uptimeMillis()
                if (nowDown - lastTapTime < DOUBLE_TAP_TIMEOUT_MS) {
                    isSecondTapInSequence = true
                    pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
                    pendingTapRunnable = null
                    lastTapTime = 0L
                } else {
                    isSecondTapInSequence = false
                    pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
                    pendingTapRunnable = null
                }
                startRawX = event.rawX
                startRawY = event.rawY
                startX = event.x
                startY = event.y
                furthestX = event.x
                isHoldFired = false
                isScrubbing = false
                activeScrubType = "none"
                activeScrubActionKey = null
                scrubAccumulator = 0f
                lastScrubRawX = event.rawX
                lastScrubRawY = event.rawY
                isHorizontalEngaged = false
                currentGesture = SensorGesture.NONE

                val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                uiHandler.postDelayed(holdRunnable, holdDuration)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                latestRawX = event.rawX
                latestRawY = event.rawY

                if (isScrubbing) {
                    val rawDx = event.rawX - lastScrubRawX
                    val rawDy = event.rawY - lastScrubRawY
                    
                    val isVolume = activeScrubType == "system:volume"
                    val isBrightness = activeScrubType == "system:brightness"
                    val isAudioDockEnabled = prefs.getBoolean(com.sbf.lightspeed.system.LightspeedPreferences.KEY_SONIC_DECK_ENABLED, false)
                    val isVistaDockEnabled = prefs.getBoolean(com.sbf.lightspeed.system.LightspeedPreferences.KEY_VISTA_DECK_ENABLED, true)
                    val verticalPull = kotlin.math.abs(event.rawY - startY)
                    val pullThreshold = 80f * density
                    val targetDeck = when {
                        isVolume && isAudioDockEnabled -> "SONIC"
                        isBrightness && isVistaDockEnabled -> "VISTA"
                        else -> null
                    }
                    if (targetDeck != null) {
                        com.sbf.lightspeed.LightspeedStatusBarOverlay.updateScrubContinuum(
                            progress = (verticalPull / pullThreshold).coerceIn(0f, 1f),
                            targetDeck = targetDeck
                        )
                    }

                    if (verticalPull > pullThreshold && targetDeck != null) {
                        isScrubbing = false
                        activeScrubType = "none"
                        activeScrubActionKey = null
                        com.sbf.lightspeed.LightspeedStatusBarOverlay.dismissActionHud(0L)
                        com.sbf.lightspeed.system.LightspeedHapticEngine.deflectorDeepPull(context)
                        com.sbf.lightspeed.system.UnifiedSystemDeckHost.show(
                            service = service,
                            mode = if (isVolume) com.sbf.lightspeed.system.SystemDeckMode.SONIC else com.sbf.lightspeed.system.SystemDeckMode.VISTA,
                            fromContinuum = true
                        )
                        return true
                    }

                    handleScrubMotion(rawDx, rawDy)
                    lastScrubRawX = event.rawX
                    lastScrubRawY = event.rawY
                    return true
                }

                val rawDx = event.rawX - startRawX
                val rawDy = event.rawY - startRawY
                val dist = hypot(rawDx, rawDy)

                if (!isBottom) {
                    // Downward Pull: Expand Android notification shade if enabled
                    val isSwipeDownNotificationsEnabled = prefs.getBoolean(
                        com.sbf.lightspeed.system.LightspeedPreferences.KEY_STATUSBAR_SWIPE_DOWN_NOTIFICATIONS,
                        false
                    )
                    if (isSwipeDownNotificationsEnabled && !isDownwardPullFired && rawDy > threshold * 0.5f && rawDy > abs(rawDx) * 0.8f) {
                        if (!isNotificationShadeOrQsActive()) {
                            isDownwardPullFired = true
                            uiHandler.removeCallbacks(holdRunnable)
                            pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
                            pendingTapRunnable = null
                            isHorizontalEngaged = false
                            currentGesture = SensorGesture.SWIPE_DOWN
                            triggerHaptic(25, 140)
                            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                        }
                        return true
                    }
                } else {
                    // Bottom Sensor Area: detect upward swipe
                    if (!isHorizontalEngaged && -rawDy > threshold * 0.8f && -rawDy > abs(rawDx) * 0.8f) {
                        currentGesture = SensorGesture.SWIPE_UP
                        uiHandler.removeCallbacks(holdRunnable)
                        pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
                        pendingTapRunnable = null
                    }
                }

                val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                val cancelDist = maxOf(threshold * 0.8f, touchSlop * 1.5f)
                if (dist > cancelDist && !isHoldFired && !isHorizontalEngaged) {
                    uiHandler.removeCallbacks(holdRunnable)
                }

                if (!isHorizontalEngaged && abs(rawDx) > threshold * 0.7f) {
                    isHorizontalEngaged = true
                    currentGesture = if (rawDx > 0) SensorGesture.SWIPE_RIGHT else SensorGesture.SWIPE_LEFT
                    furthestX = event.x
                    if (!isHoldFired) {
                        uiHandler.removeCallbacks(holdRunnable)
                        val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                        uiHandler.postDelayed(holdRunnable, holdDuration)
                    }
                }

                if (isHorizontalEngaged) {
                    if (currentGesture == SensorGesture.SWIPE_RIGHT && event.x > furthestX) furthestX = event.x
                    if (currentGesture == SensorGesture.SWIPE_LEFT  && event.x < furthestX) furthestX = event.x

                    val reboundThreshold = 18f * density
                    val returnDist = when (currentGesture) {
                        SensorGesture.SWIPE_RIGHT -> (furthestX - event.x).coerceAtLeast(0f)
                        SensorGesture.SWIPE_LEFT -> (event.x - furthestX).coerceAtLeast(0f)
                        else -> 0f
                    }
                    val startedRightward = currentGesture == SensorGesture.SWIPE_RIGHT || currentGesture == SensorGesture.SWIPE_RIGHT_BACK
                    if (currentGesture == SensorGesture.SWIPE_RIGHT && returnDist > reboundThreshold) {
                        currentGesture = SensorGesture.SWIPE_RIGHT_BACK
                        LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "SENSOR · REBOUND", isLeftFlank = true)
                    } else if (currentGesture == SensorGesture.SWIPE_LEFT && returnDist > reboundThreshold) {
                        currentGesture = SensorGesture.SWIPE_LEFT_BACK
                        LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "SENSOR · REBOUND", isLeftFlank = false)
                    } else if (returnDist > (4f * density)) {
                        LightspeedStatusBarOverlay.updateGestureFingerProgress(
                            context,
                            1,
                            (returnDist / reboundThreshold).coerceIn(0f, 1f),
                            "SENSOR · REBOUND",
                            isLeftFlank = startedRightward
                        )
                    } else if (currentGesture == SensorGesture.SWIPE_LEFT || currentGesture == SensorGesture.SWIPE_RIGHT) {
                        val cap = if (currentGesture == SensorGesture.SWIPE_RIGHT) "SENSOR · RIGHT" else "SENSOR · LEFT"
                        val frac = (abs(rawDx) / (threshold * 2.5f).coerceAtLeast(1f)).coerceIn(0.15f, 1f)
                        LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, frac, cap, isLeftFlank = startedRightward)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                uiHandler.removeCallbacks(holdRunnable)
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                isDownwardPullFired = false
                if (isScrubbing) {
                    if (activeScrubType == "system:scrub_gravity") {
                        CruiseScrubEngine.commitGravityScrub(context, scrubCurrentValue)
                    }
                    isScrubbing = false
                    activeScrubType = "none"
                    activeScrubActionKey = null
                    scrubCurrentValue = -1
                    isHoldFired = false
                    isSecondTapInSequence = false
                    lastTapTime = 0L
                    currentGesture = SensorGesture.NONE
                    LightspeedStatusBarOverlay.dismissActionHud(0L)
                    return true
                }

                if (currentGesture == SensorGesture.SWIPE_DOWN) {
                    currentGesture = SensorGesture.NONE
                    isSecondTapInSequence = false
                    lastTapTime = 0L
                    return true
                }

                val dx = event.x - startX
                val dy = event.y - startY
                val dist = hypot(dx, dy)

                if (isHoldFired) {
                    isHoldFired = false
                    isSecondTapInSequence = false
                    lastTapTime = 0L
                    val deferredAction = pendingHoldReleaseAction
                    pendingHoldReleaseAction = null
                    if (deferredAction != null) {
                        uiHandler.postDelayed({ performActionByName(deferredAction) }, 35L)
                    }
                    return true
                }

                if (currentGesture != SensorGesture.NONE) {
                    isSecondTapInSequence = false
                    val actionKey = "${macroPrefix}${currentGesture.name}"
                    val defaultGestureAction = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(actionKey)
                    val action = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
                        service,
                        actionKey,
                        defaultGestureAction
                    )
                    if (action != "none") {
                        triggerHaptic(30, 160)
                        performActionByName(action)
                        return true
                    }
                } else if (dist < threshold) {
                    handleTapSequence()
                    return true
                }
                isSecondTapInSequence = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                uiHandler.removeCallbacks(holdRunnable)
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
                pendingTapRunnable = null
                pendingHoldReleaseAction = null
                isDownwardPullFired = false
                if (isScrubbing) {
                    if (activeScrubType == "system:scrub_gravity") {
                        CruiseScrubEngine.commitGravityScrub(context, scrubCurrentValue)
                    }
                    isScrubbing = false
                    activeScrubType = "none"
                    activeScrubActionKey = null
                    scrubCurrentValue = -1
                    LightspeedStatusBarOverlay.dismissActionHud(0L)
                }
                isHoldFired = false
                isSecondTapInSequence = false
                currentGesture = SensorGesture.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTapSequence() {
        val doubleTapKey = "${macroPrefix}DOUBLE_TAP"
        val doubleTapHoldKey = "${macroPrefix}DOUBLE_TAP_HOLD"
        val singleTapKey = "${macroPrefix}TAP"

        if (isSecondTapInSequence) {
            isSecondTapInSequence = false
            lastTapTime = 0L
            val defaultDoubleTap = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(doubleTapKey)
            val doubleTapAction = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
                service,
                doubleTapKey,
                defaultDoubleTap
            )
            if (doubleTapAction != "none") {
                triggerHaptic(30, 180)
                performActionByName(doubleTapAction)
            }
        } else {
            val defaultDoubleTap = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(doubleTapKey)
            val doubleTapAction = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
                service,
                doubleTapKey,
                defaultDoubleTap
            )
            val defaultDoubleTapHold = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(doubleTapHoldKey)
            val doubleTapHoldAction = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
                service,
                doubleTapHoldKey,
                defaultDoubleTapHold
            )
            val defaultSingleTap = com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(singleTapKey)
            val singleTapAction = com.sbf.lightspeed.system.DeflectorActionResolver.resolveSensorAction(
                service,
                singleTapKey,
                defaultSingleTap
            )

            val hasDoubleTapAction = (doubleTapAction != "none" || doubleTapHoldAction != "none")
            val tapRawX = startRawX
            val tapRawY = startRawY
            if (hasDoubleTapAction) {
                lastTapTime = SystemClock.uptimeMillis()
                val tapTask = Runnable {
                    if (singleTapAction != "none") {
                        triggerHaptic(20, 120)
                        performActionByName(singleTapAction)
                    } else {
                        passSingleTapThrough(tapRawX, tapRawY)
                    }
                    pendingTapRunnable = null
                    lastTapTime = 0L
                }
                pendingTapRunnable = tapTask
                uiHandler.postDelayed(tapTask, DOUBLE_TAP_TIMEOUT_MS)
            } else {
                if (singleTapAction != "none") {
                    triggerHaptic(20, 120)
                    performActionByName(singleTapAction)
                } else {
                    passSingleTapThrough(tapRawX, tapRawY)
                }
            }
        }
    }

    /**
     * When Single Tap is set to Off ("none"), transparently forwards the tap to the underlying
     * window at [rawX], [rawY] instead of swallowing touches inside the Sensor Area strip.
     */
    private fun passSingleTapThrough(rawX: Float, rawY: Float) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager ?: return
        val currentLp = layoutParams as? android.view.WindowManager.LayoutParams ?: return
        if (!isAttachedToWindow) return

        val restoreTouchable = Runnable {
            if (isAttachedToWindow) {
                val lp = layoutParams as? android.view.WindowManager.LayoutParams
                if (lp != null && (lp.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) {
                    lp.flags = lp.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                    try {
                        wm.updateViewLayout(this, lp)
                    } catch (e: Exception) {
                        logSwallowed("LightspeedSensorDeckTouchOverlay", "restoreTouchable", e)
                    }
                }
            }
        }

        try {
            currentLp.flags = currentLp.flags or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            wm.updateViewLayout(this, currentLp)
        } catch (e: Exception) {
            logSwallowed("LightspeedSensorDeckTouchOverlay", "setNotTouchable", e)
            return
        }

        uiHandler.postDelayed(restoreTouchable, 120L)
        uiHandler.postDelayed({
            try {
                val path = android.graphics.Path().apply {
                    moveTo(rawX.coerceAtLeast(1f), rawY.coerceAtLeast(1f))
                }
                val gesture = android.accessibilityservice.GestureDescription.Builder()
                    .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 28L))
                    .build()
                service.dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: android.accessibilityservice.GestureDescription?) {
                            uiHandler.removeCallbacks(restoreTouchable)
                            uiHandler.post(restoreTouchable)
                        }

                        override fun onCancelled(gestureDescription: android.accessibilityservice.GestureDescription?) {
                            uiHandler.removeCallbacks(restoreTouchable)
                            uiHandler.post(restoreTouchable)
                        }
                    },
                    uiHandler
                )
            } catch (e: Exception) {
                logSwallowed("LightspeedSensorDeckTouchOverlay", "dispatchPassThroughTap", e)
                uiHandler.removeCallbacks(restoreTouchable)
                restoreTouchable.run()
            }
        }, 16L)
    }

    fun performActionByName(actionKey: String) {
        ActionDispatcher.execute(service, actionKey)
    }

    fun scrollToTop() {
        com.sbf.lightspeed.system.LightspeedScrollHelper.scroll(service, toBottom = false)
    }

    private fun collectScrollableNodes(node: AccessibilityNodeInfo, list: MutableList<AccessibilityNodeInfo>) {
        com.sbf.lightspeed.system.LightspeedScrollHelper.collectScrollableNodes(node, list, toBottom = false)
    }

    companion object {
        private const val DOUBLE_TAP_TIMEOUT_MS = 340L
    }
}
