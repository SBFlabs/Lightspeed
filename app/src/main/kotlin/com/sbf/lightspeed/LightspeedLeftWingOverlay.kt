package com.sbf.lightspeed
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlayGlowDelegate

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.view.animation.DecelerateInterpolator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedTimeoutEngine
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class LightspeedLeftWingOverlay(
    context: Context,
    private val service: AccessibilityService
) : View(context) {

    internal val prefs = service.defaultPrefs()

    internal val topTouchBounds = RectF()
    internal val centerTouchBounds = RectF()
    internal val bottomTouchBounds = RectF()

    private var topHeightPx = 0f
    private var centerHeightPx = 0f
    private var bottomHeightPx = 0f
    private var topTouchWidthPx = 0f
    private var centerTouchWidthPx = 0f
    internal var centerVisualWidthPx = 6f
    private var bottomTouchWidthPx = 0f
    private var centerYOffsetPx = 0f

    private val uiHandler = Handler(Looper.getMainLooper())
    private var pendingTapRunnable: Runnable? = null
    private var lastTapTime = 0L

    private val glowDelegate = OverlayGlowDelegate(this)
    val glowFraction: Float get() = glowDelegate.glowFraction

    fun triggerGlow(durationMs: Long = -1L) {
        glowDelegate.triggerGlow(context, durationMs)
    }

    internal var isLockscreenPillOnly = false

    fun setLockscreenPillOnlyMode(enabled: Boolean) {
        if (isLockscreenPillOnly != enabled) {
            isLockscreenPillOnly = enabled
            post {
                updateMetricsDimensions()
                invalidate()
            }
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && (key.startsWith("pref_sidebar_") || key.startsWith("pref_section_") || key.startsWith("pref_macro_action_") || key.startsWith("pref_symmetry_") || key.startsWith("pref_deflector_") || key.startsWith("pref_cockpit_"))) {
            post {
                updateMetricsDimensions()
                invalidate()
            }
        }
    }

    init {
        isClickable = true
        isFocusable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        updateMetricsDimensions()
        invalidate()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration?) {
        super.onConfigurationChanged(newConfig)
        post {
            if (!isAttachedToWindow && parent == null) return@post
            updateMetricsDimensions()
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        glowDelegate.cancel()
        if (isCurrentlyTouched || isScrubbing || currentGesture != "NONE") {
            isCurrentlyTouched = false
            isScrubbing = false
            currentGesture = "NONE"
            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
        }
        super.onDetachedFromWindow()
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
        uiHandler.removeCallbacks(holdRunnable)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus && (isCurrentlyTouched || isScrubbing || currentGesture != "NONE")) {
            isCurrentlyTouched = false
            uiHandler.removeCallbacks(holdRunnable)
            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
            if (isScrubbing || currentGesture == "SCRUBBING") {
                LightspeedStatusBarOverlay.dismissActionHud(0L)
            }
            isScrubbing = false
            currentGesture = "NONE"
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != View.VISIBLE && (isCurrentlyTouched || isScrubbing || currentGesture != "NONE")) {
            isCurrentlyTouched = false
            uiHandler.removeCallbacks(holdRunnable)
            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
            isScrubbing = false
            currentGesture = "NONE"
        }
    }

    fun updateMetricsDimensions() {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val lp = layoutParams as? WindowManager.LayoutParams ?: return

        val displayMetrics = resources.displayMetrics
        val screenH = displayMetrics.heightPixels.toFloat()
        val density = displayMetrics.density
        val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val landscapeMode = prefs.getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) ?: com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
        val isCustomLandscape = isLandscape && landscapeMode == com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
        val landscapeScale = if (!isLandscape) {
            1.0f
        } else when (landscapeMode) {
            com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_FIXED -> 1.0f
            else -> 0.45f
        }
        val landscapeYScale = if (!isLandscape) {
            1.0f
        } else when (landscapeMode) {
            com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_FIXED -> 1.0f
            else -> 0.5f
        }

        val geomMode = prefs.getString("pref_symmetry_geometry_mode", "independent") ?: "independent"
        val isMirroringRight = geomMode == "right"

        val centerPrefix = if (isMirroringRight) "pref_sidebar_center" else "pref_sidebar_left_center"
        val topPrefix = if (isMirroringRight) "pref_sidebar_top" else "pref_sidebar_left_top"
        val bottomPrefix = if (isMirroringRight) "pref_sidebar_bottom" else "pref_sidebar_left_bottom"

        val defaultCenterH = 70
        val defaultCenterY = 0
        val defaultTopH = 220
        val defaultBottomH = 250

        val linkEdges = prefs.getBoolean(com.sbf.lightspeed.system.LightspeedPreferences.KEY_SIDEBAR_LINK_EDGES, false)
        if (isCustomLandscape) {
            val defCenterH = (prefs.getInt("${centerPrefix}_height", defaultCenterH) * 0.45f).toInt().coerceAtLeast(30)
            val defCenterY = (prefs.getInt("${centerPrefix}_y_offset", defaultCenterY) * 0.5f).toInt()
            val defTopH = (prefs.getInt("${topPrefix}_height", defaultTopH) * 0.45f).toInt().coerceAtLeast(30)
            val defBottomH = (prefs.getInt("${bottomPrefix}_height", defaultBottomH) * 0.45f).toInt().coerceAtLeast(30)

            centerHeightPx = prefs.getInt("${centerPrefix}_height_landscape", defCenterH).toFloat() * density
            centerYOffsetPx = prefs.getInt("${centerPrefix}_y_offset_landscape", defCenterY).toFloat() * density
            topHeightPx = prefs.getInt("${topPrefix}_height_landscape", defTopH).toFloat() * density
            bottomHeightPx = if (linkEdges) topHeightPx else prefs.getInt("${bottomPrefix}_height_landscape", defBottomH).toFloat() * density
        } else {
            centerHeightPx = prefs.getInt("${centerPrefix}_height", defaultCenterH).toFloat() * density * landscapeScale
            centerYOffsetPx = prefs.getInt("${centerPrefix}_y_offset", defaultCenterY).toFloat() * density * landscapeYScale
            topHeightPx = prefs.getInt("${topPrefix}_height", defaultTopH).toFloat() * density * landscapeScale
            bottomHeightPx = if (linkEdges) topHeightPx else prefs.getInt("${bottomPrefix}_height", defaultBottomH).toFloat() * density * landscapeScale
        }

        centerTouchWidthPx = prefs.getInt("${centerPrefix}_touch_width", 10).toFloat() * density
        val edgeOffsetPx = (prefs.getInt("${centerPrefix}_x_offset", 0) * density).toInt()
        centerVisualWidthPx = prefs.getInt("${centerPrefix}_visual_width", 0).toFloat() * density

        topTouchWidthPx = prefs.getInt("${topPrefix}_touch_width", 10).toFloat() * density
        bottomTouchWidthPx = if (linkEdges) topTouchWidthPx else prefs.getInt("${bottomPrefix}_touch_width", 10).toFloat() * density

        val centerY = (screenH / 2f) + centerYOffsetPx
        val centerTop = centerY - (centerHeightPx / 2f)
        val centerBottom = centerY + (centerHeightPx / 2f)

        if (isLockscreenPillOnly) {
            val winHeight = centerHeightPx.toInt().coerceAtLeast(1)
            val winWidth = centerTouchWidthPx.toInt().coerceAtLeast(1)
            val winY = centerTop.toInt()

            topTouchBounds.setEmpty()
            bottomTouchBounds.setEmpty()
            centerTouchBounds.set(0f, 0f, centerTouchWidthPx, centerHeightPx)

            @Suppress("RtlHardcoded")
            if (lp.height != winHeight || lp.width != winWidth || lp.y != winY || lp.x != edgeOffsetPx || lp.gravity != (Gravity.TOP or Gravity.LEFT)) {
                lp.gravity = Gravity.TOP or Gravity.LEFT
                lp.x = edgeOffsetPx
                lp.y = winY
                lp.width = winWidth
                lp.height = winHeight
                if (isAttachedToWindow || parent != null) {
                    try {
                        wm.updateViewLayout(this, lp)
                    } catch (e: Exception) { logSwallowed("LightspeedLeftWingOverlay", "updateMetricsDimensions:188", e) }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                systemGestureExclusionRects = listOf(android.graphics.Rect(0, 0, winWidth, winHeight))
            }
            invalidate()
            return
        }

        val topLimit = (centerTop - topHeightPx).coerceAtLeast(0f)
        val bottomLimit = (centerBottom + bottomHeightPx).coerceAtMost(screenH)

        val maxTouchW = maxOf(centerTouchWidthPx, topTouchWidthPx, bottomTouchWidthPx)
        val (sharedTopF, sharedBottomF, sharedWidthPx) = com.sbf.lightspeed.touch.LightspeedEdgeArbiter.computeSharedEdgeWindowBounds(
            context = context,
            isLeft = true,
            deflectorTop = topLimit,
            deflectorBottom = bottomLimit,
            deflectorMaxWidthPx = maxTouchW
        )
        val winHeight = (sharedBottomF - sharedTopF).toInt().coerceAtLeast(100)
        val winWidth = sharedWidthPx.toInt().coerceAtLeast(1)
        val winY = sharedTopF.toInt()
        val winHf = winHeight.toFloat()
        val topRelTop = (topLimit - sharedTopF).coerceIn(0f, winHf)
        val centerRelTop = (centerTop - sharedTopF).coerceIn(topRelTop, winHf)
        val centerRelBot = (centerBottom - sharedTopF).coerceIn(centerRelTop, winHf)
        val bottomRelBot = (bottomLimit - sharedTopF).coerceIn(centerRelBot, winHf)

        topTouchBounds.set(0f, topRelTop, topTouchWidthPx, centerRelTop)
        centerTouchBounds.set(0f, centerRelTop, centerTouchWidthPx, centerRelBot)
        bottomTouchBounds.set(0f, centerRelBot, bottomTouchWidthPx, bottomRelBot)

        @Suppress("RtlHardcoded")
        if (lp.height != winHeight || lp.width != winWidth || lp.y != winY || lp.x != edgeOffsetPx || lp.gravity != (Gravity.TOP or Gravity.LEFT)) {
            lp.gravity = Gravity.TOP or Gravity.LEFT
            lp.x = edgeOffsetPx
            lp.y = winY
            lp.width = winWidth
            lp.height = winHeight
            if (isAttachedToWindow || parent != null) {
                try {
                    wm.updateViewLayout(this, lp)
                } catch (e: Exception) { logSwallowed("LightspeedLeftWingOverlay", "updateMetricsDimensions:214", e) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = listOf(android.graphics.Rect(0, 0, winWidth, winHeight))
        }
    }

    internal var isCurrentlyTouched = false
    private var startRawX = 0f
    private var startRawY = 0f
    private var lastTouchRawX = 0f
    private var lastTouchRawY = 0f
    private var highestXReached = 0f
    private var lowestXReached = 0f
    private var highestYReached = 0f
    private var lowestYReached = 0f
    private var isScrubbing = false
    private var scrubStartX = 0f
    private var isHoldFired = false
    private var pendingHoldReleaseAction: String? = null
    private var currentGesture = "NONE"
    internal var activeZoneKey = "LEFT_CENTER"
    private var scrubType = "none"

    private var activeScrubBrightness = -1
    private var activeScrubVolumePct = -1
    private var activeScrubGravityStop = -1
    private var activeScrubAccumulator = 0f
    private var scrubVerticalTravelPx = 0f
    private var holdMotionAnchorX = 0f
    private var holdMotionAnchorY = 0f
    private var currentRawY = 0f
    private var activeScrubActionKey: String? = null
    private var hudTitle = ""
    private var hudValue = ""

    private val holdRunnable = Runnable {
        if (!isScrubbing) {
            val gestureKey = if (currentGesture == "NONE") "TAP" else currentGesture
            val (action, resolvedKey) = getEffectiveActionWithKey(activeZoneKey, gestureKey, true)
            if (action != "none") {
                isHoldFired = true
                if (action == "system:volume" || action == "system:brightness" || action == "system:screen_timeout" || action == "system:scrub_gravity" || action == "scrub:volume" || action == "scrub:brightness" || action == "scrub:gravity") {
                    CruiseScrubEngine.resetScrubState()
                    isScrubbing = true
                    activeScrubAccumulator = 0f
                    scrubStartX = lastTouchRawX
                    scrubType = action
                    activeScrubActionKey = resolvedKey
                    LightspeedHapticEngine.deflectorHold(context)
                    initScrubHud()
                    invalidate()
                } else if (action == "system:scroll_to_top" || action == "system:scroll_to_bottom") {
                    LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                    pendingHoldReleaseAction = action
                    LightspeedHapticEngine.deflectorHold(context)
                } else {
                    LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                    LightspeedHapticEngine.deflectorHold(context)
                    performActionByName(action)
                }
            }
        }
    }

    private fun triggerHaptic(durationMs: Long = 25, amplitude: Int = 140) {
        val mode = context.defaultPrefs().getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_DEFLECTOR_HAPTICS, "") ?: ""
        if (mode == "off") return
        if (mode == "jumps_only" && durationMs <= 20L) return
        // Route through domain-specific deflector functions so Infinix/MediaTek bypass applies
        if (durationMs > 25L || amplitude > 160) {
            LightspeedHapticEngine.deflectorClick(context)
        } else {
            LightspeedHapticEngine.deflectorTick(context)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        val rawX = event.rawX
        val rawY = event.rawY
        currentRawY = rawY

        val centerScreenY = (resources.displayMetrics.heightPixels / 2f) + centerYOffsetPx
        if ((event.actionMasked == MotionEvent.ACTION_DOWN || activeZoneKey != "LEFT_CENTER") && !isLockscreenPillOnly) {
            val cTop = centerScreenY - (centerHeightPx / 2f)
            val cBot = centerScreenY + (centerHeightPx / 2f)
            if (com.sbf.lightspeed.touch.LightspeedEdgeArbiter.routeEdgeTouch(context, true, cTop, cBot, event)) {
                return true
            }
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                activeZoneKey = when {
                    centerTouchBounds.contains(x, y) -> "LEFT_CENTER"
                    !isLockscreenPillOnly && topTouchBounds.contains(x, y) -> "LEFT_TOP"
                    !isLockscreenPillOnly && bottomTouchBounds.contains(x, y) -> "LEFT_BOTTOM"
                    else -> {
                        isCurrentlyTouched = false
                        invalidate()
                        return false
                    }
                }
                pendingHoldReleaseAction = null
                startRawX = rawX
                startRawY = rawY
                lastTouchRawX = rawX
                lastTouchRawY = rawY
                holdMotionAnchorX = rawX
                holdMotionAnchorY = rawY
                CruiseScrubEngine.resetScrubState()
                highestXReached = rawX
                lowestXReached = rawX
                highestYReached = rawY
                lowestYReached = rawY
                isCurrentlyTouched = true
                invalidate()
                isScrubbing = false
                isHoldFired = false
                currentGesture = "NONE"
                activeScrubBrightness = -1
                activeScrubVolumePct = -1
                activeScrubGravityStop = -1
                activeScrubAccumulator = 0f

                if (isLockscreenPillOnly && activeZoneKey != "LEFT_CENTER") {
                    isCurrentlyTouched = false
                    invalidate()
                    return false
                }

                if (activeZoneKey == "LEFT_CENTER") {
                    (service as? LightspeedAccessibilityService)?.startCruiseFromLeft(rawX, rawY, event.getPointerId(0))
                    return true
                }

                com.sbf.lightspeed.settings.CentralCommandBackdropBlur.prewarmForGesture(context)
                val effectiveScrubZone = if (com.sbf.lightspeed.system.LightspeedPreferences.isScrubRegionsLinked(context, isLeft = true)) "LEFT_TOP" else activeZoneKey
                val scrubAction = prefs.getString("pref_macro_action_${effectiveScrubZone}_SCRUBBING", "none") ?: "none"
                scrubType = scrubAction

                uiHandler.removeCallbacks(holdRunnable)
                val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                uiHandler.postDelayed(holdRunnable, holdDuration)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (activeZoneKey == "LEFT_CENTER") {
                    (service as? LightspeedAccessibilityService)?.forwardTouchEventToCruise(isLeft = true, event = event)
                    return true
                }

                val density = resources.displayMetrics.density
                val deltaX = rawX - startRawX
                val deltaY = rawY - startRawY

                if (rawX > highestXReached) highestXReached = rawX
                if (rawX < lowestXReached) lowestXReached = rawX
                if (rawY > highestYReached) highestYReached = rawY
                if (rawY < lowestYReached) lowestYReached = rawY

                val screenW = resources.displayMetrics.widthPixels.toFloat()
                val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                val longSwipeThresholdDp = com.sbf.lightspeed.system.LightspeedPreferences.getDeflectorLongSwipeThresholdDp(context, isLandscape)
                val thresholdX_Scrub = (longSwipeThresholdDp.toFloat() * density).coerceAtMost(screenW * 0.45f)

                if (isScrubbing) {
                    uiHandler.removeCallbacks(holdRunnable)

                    val isVolume = scrubType == "scrub:volume" || scrubType == "system:volume"
                    val isBrightness = scrubType == "scrub:brightness" || scrubType == "system:brightness"
                    val isAudioDockEnabled = prefs.getBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, true) &&
                        prefs.getBoolean(LightspeedPreferences.KEY_SONIC_DECK_LEFT_ENABLED, true)
                    val isVistaDockEnabled = prefs.getBoolean(LightspeedPreferences.KEY_VISTA_DECK_ENABLED, true) &&
                        prefs.getBoolean(LightspeedPreferences.KEY_VISTA_DECK_LEFT_ENABLED, true)

                    val inwardPull = (rawX - scrubStartX).coerceAtLeast(0f)
                    val distToHalfScreen = (screenW * 0.5f) - scrubStartX
                    val remainingInwardRoom = screenW - scrubStartX
                    val basePullThreshold = minOf(80f * density, maxOf(56f * density, distToHalfScreen))
                    val pullThreshold = minOf(basePullThreshold, (remainingInwardRoom * 0.75f).coerceAtLeast(32f * density))
                    val deadzone = 12f * density
                    val targetDeck = when {
                        isVolume && isAudioDockEnabled -> "SONIC"
                        isBrightness && isVistaDockEnabled -> "VISTA"
                        else -> null
                    }
                    if (targetDeck != null) {
                        val progress = if (inwardPull <= deadzone) {
                            0f
                        } else {
                            ((inwardPull - deadzone) / (pullThreshold - deadzone).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        }
                        LightspeedStatusBarOverlay.updateScrubContinuum(progress, targetDeck)
                    }
                    if (inwardPull >= pullThreshold && targetDeck != null) {
                        isScrubbing = false
                        isCurrentlyTouched = false
                        currentGesture = "NONE"
                        activeScrubActionKey = null
                        hudTitle = ""
                        hudValue = ""
                        activeScrubBrightness = -1
                        activeScrubVolumePct = -1
                        activeScrubAccumulator = 0f
                        LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                        LightspeedStatusBarOverlay.dismissActionHud(0L)
                        LightspeedHapticEngine.deflectorDeepPull(context)
                        invalidate()
                        val targetMode = if (isVolume) {
                            com.sbf.lightspeed.system.SystemDeckMode.SONIC
                        } else {
                            com.sbf.lightspeed.system.SystemDeckMode.VISTA
                        }
                        (service as? LightspeedAccessibilityService)?.let {
                            com.sbf.lightspeed.system.UnifiedSystemDeckHost.show(it, targetMode, fromContinuum = true)
                        }
                        return true
                    }

                    val returnLeftFromScrub = highestXReached - rawX
                    if (!isHoldFired && scrubVerticalTravelPx < (10f * density) && returnLeftFromScrub > (18f * density)) {
                        isScrubbing = false
                        activeScrubActionKey = null
                        activeScrubGravityStop = -1
                        LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                        LightspeedStatusBarOverlay.dismissActionHud(0L)
                        currentGesture = "SWIPE_RIGHT_BACK"
                        LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "INWARD -> BACK", isLeftFlank = true)
                        LightspeedHapticEngine.deflectorRebound(context)
                        holdMotionAnchorX = rawX
                        holdMotionAnchorY = rawY
                        uiHandler.removeCallbacks(holdRunnable)
                        val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                        uiHandler.postDelayed(holdRunnable, holdDuration)
                        lastTouchRawX = rawX
                        lastTouchRawY = rawY
                        invalidate()
                        return true
                    }

                    val dy = rawY - lastTouchRawY
                    scrubVerticalTravelPx += abs(dy)
                    val pixelDelta = -dy
                    handleIncrementalScrub(pixelDelta)
                    lastTouchRawX = rawX
                    lastTouchRawY = rawY
                    return true
                }

                val previousGesture = currentGesture

                // 1. Snappy Primary Direction Detection with 22dp threshold matching starboard
                if (currentGesture == "NONE") {
                    if (deltaX > (22f * density) && deltaX > abs(deltaY)) {
                        currentGesture = "SWIPE_RIGHT"
                    } else if (deltaY < (-25f * density) && abs(deltaY) > deltaX) {
                        currentGesture = "SWIPE_UP"
                    } else if (deltaY > (25f * density) && abs(deltaY) > deltaX) {
                        currentGesture = "SWIPE_DOWN"
                    }
                }

                // 2. Fluid 2-Step Compound & Rebound State Transitions
                when (currentGesture) {
                    "SWIPE_RIGHT" -> {
                        val swappedToRight = com.sbf.lightspeed.system.DeflectorActionResolver.isDeflectorSwapActive()
                        val effectiveScrubZone = if (swappedToRight) {
                            val isRightScrubLinked = com.sbf.lightspeed.system.LightspeedPreferences.isScrubRegionsLinked(context, isLeft = false)
                            if (isRightScrubLinked) "TOP" else if (activeZoneKey == "LEFT_TOP") "TOP" else "BOTTOM"
                        } else {
                            if (com.sbf.lightspeed.system.LightspeedPreferences.isScrubRegionsLinked(context, isLeft = true)) "LEFT_TOP" else activeZoneKey
                        }
                        val scrubKey = "pref_macro_action_${effectiveScrubZone}_SCRUBBING"
                        val assignedScrub = prefs.getString(scrubKey, null)
                            ?: com.sbf.lightspeed.system.LightspeedPreferencesDefaults.getDefaultActionForGestureKey(scrubKey)

                        val returnLeftDistance = highestXReached - rawX
                        val turnThresholdY = 25f * density
                        val reboundThresholdX = 18f * density
                        if (deltaY < -turnThresholdY) {
                            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                            currentGesture = "SWIPE_RIGHT_UP"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "INWARD -> UP", isLeftFlank = true)
                        } else if (deltaY > turnThresholdY) {
                            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                            currentGesture = "SWIPE_RIGHT_DOWN"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "INWARD -> DOWN", isLeftFlank = true)
                        } else if (returnLeftDistance > reboundThresholdX) {
                            LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                            currentGesture = "SWIPE_RIGHT_BACK"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "INWARD -> BACK", isLeftFlank = true)
                        } else if (assignedScrub != "none" && deltaX > thresholdX_Scrub) {
                            LightspeedStatusBarOverlay.updateInwardSwipeProgress(stage = 2, progress = 0.25f, isLeftFlank = true)
                            CruiseScrubEngine.resetScrubState()
                            currentGesture = "SCRUBBING"
                            isScrubbing = true
                            activeScrubAccumulator = 0f
                            scrubVerticalTravelPx = 0f
                            scrubStartX = rawX
                            scrubType = assignedScrub
                            activeScrubActionKey = scrubKey
                            uiHandler.removeCallbacks(holdRunnable)
                            triggerHaptic(65, 255)
                            initScrubHud()
                            invalidate()
                            return true
                        } else if (returnLeftDistance > (4f * density)) {
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (returnLeftDistance / reboundThresholdX).coerceIn(0f, 1f), "INWARD -> BACK", isLeftFlank = true)
                        } else if (abs(deltaY) > (6f * density)) {
                            val cap = if (deltaY < 0f) "INWARD -> UP" else "INWARD -> DOWN"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (abs(deltaY) / turnThresholdY).coerceIn(0f, 1f), cap, isLeftFlank = true)
                        } else if (assignedScrub != "none") {
                            val stage1Start = 22f * density
                            val stage1Span = (thresholdX_Scrub - stage1Start).coerceAtLeast(1f)
                            val stage1Frac = ((deltaX - stage1Start) / stage1Span).coerceIn(0f, 1f)
                            LightspeedStatusBarOverlay.updateInwardSwipeProgress(stage = 1, progress = stage1Frac, isLeftFlank = true)
                        }
                    }
                    "SWIPE_UP" -> {
                        val downReturn = rawY - lowestYReached
                        val reboundT = 22f * density
                        val turnT = 25f * density
                        if (downReturn > reboundT) {
                            currentGesture = "SWIPE_UP_DOWN"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "UP -> DOWN", isLeftFlank = true)
                        } else if (deltaX > turnT) {
                            currentGesture = "SWIPE_UP_RIGHT"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "UP -> INWARD", isLeftFlank = true)
                        } else if (downReturn > (5f * density)) {
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (downReturn / reboundT).coerceIn(0f, 1f), "UP -> DOWN", isLeftFlank = true)
                        } else if (deltaX > (6f * density)) {
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (deltaX / turnT).coerceIn(0f, 1f), "UP -> INWARD", isLeftFlank = true)
                        }
                    }
                    "SWIPE_DOWN" -> {
                        val upReturn = highestYReached - rawY
                        val reboundT = 22f * density
                        val turnT = 25f * density
                        if (upReturn > reboundT) {
                            currentGesture = "SWIPE_DOWN_UP"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "DOWN -> UP", isLeftFlank = true)
                        } else if (deltaX > turnT) {
                            currentGesture = "SWIPE_DOWN_RIGHT"
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 2, 1f, "DOWN -> INWARD", isLeftFlank = true)
                        } else if (upReturn > (5f * density)) {
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (upReturn / reboundT).coerceIn(0f, 1f), "DOWN -> UP", isLeftFlank = true)
                        } else if (deltaX > (6f * density)) {
                            LightspeedStatusBarOverlay.updateGestureFingerProgress(context, 1, (deltaX / turnT).coerceIn(0f, 1f), "DOWN -> INWARD", isLeftFlank = true)
                        }
                    }
                }

                if (currentGesture != "NONE" && currentGesture != previousGesture) {
                    if (previousGesture == "NONE") {
                        if (com.sbf.lightspeed.system.LightspeedPreferences.isDeflectorGlowOnGestureStep(context)) {
                            triggerGlow(500L)
                        }
                        LightspeedHapticEngine.deflectorTick(context)
                    } else {
                        if (currentGesture.endsWith("_BACK") || currentGesture == "SWIPE_UP_DOWN" || currentGesture == "SWIPE_DOWN_UP") {
                            LightspeedHapticEngine.deflectorRebound(context)
                        } else {
                            LightspeedHapticEngine.deflectorTwoStep(context)
                        }
                    }
                    if (!isHoldFired) {
                        holdMotionAnchorX = rawX
                        holdMotionAnchorY = rawY
                        uiHandler.removeCallbacks(holdRunnable)
                        val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                        uiHandler.postDelayed(holdRunnable, holdDuration)
                    }
                } else if (currentGesture != "NONE" && !isHoldFired) {
                    if (kotlin.math.hypot((rawX - holdMotionAnchorX).toDouble(), (rawY - holdMotionAnchorY).toDouble()) >= (6f * density)) {
                        holdMotionAnchorX = rawX
                        holdMotionAnchorY = rawY
                        uiHandler.removeCallbacks(holdRunnable)
                        val holdDuration = com.sbf.lightspeed.system.LightspeedPreferences.getGestureHoldDurationMs(context)
                        uiHandler.postDelayed(holdRunnable, holdDuration)
                    }
                }

                lastTouchRawX = rawX
                lastTouchRawY = rawY
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                if (activeZoneKey == "LEFT_CENTER") {
                    (service as? LightspeedAccessibilityService)?.forwardTouchEventToCruise(isLeft = true, event = event)
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                return finishLeftWingUp(rawX, rawY, event)
            }

            MotionEvent.ACTION_CANCEL -> {
                pendingHoldReleaseAction = null
                isCurrentlyTouched = false
                invalidate()
                uiHandler.removeCallbacks(holdRunnable)
                if (activeZoneKey == "LEFT_CENTER") {
                    (service as? LightspeedAccessibilityService)?.forwardTouchEventToCruise(isLeft = true, event = event)
                    return true
                }
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                if (isScrubbing || currentGesture == "SCRUBBING") {
                    LightspeedStatusBarOverlay.dismissActionHud(0L)
                }
                isScrubbing = false
                currentGesture = "NONE"
                activeScrubActionKey = null
                hudTitle = ""
                hudValue = ""
                activeScrubBrightness = -1
                activeScrubVolumePct = -1
                activeScrubGravityStop = -1
                activeScrubAccumulator = 0f
                invalidate()
                return true
            }
        }
        return true
    }

    private fun finishLeftWingUp(rawX: Float, rawY: Float, forwardEvent: MotionEvent? = null): Boolean {
        isCurrentlyTouched = false
        invalidate()
        uiHandler.removeCallbacks(holdRunnable)
        if (activeZoneKey == "LEFT_CENTER") {
            if (forwardEvent != null) {
                (service as? LightspeedAccessibilityService)?.forwardTouchEventToCruise(isLeft = true, event = forwardEvent)
            }
            return true
        }

        val density = resources.displayMetrics.density
        val maxExcursionX = highestXReached - startRawX
        val maxExcursionUp = startRawY - lowestYReached
        val maxExcursionDown = highestYReached - startRawY
        val maxExcursion = maxOf(maxExcursionX, maxExcursionUp, maxExcursionDown)

        LightspeedStatusBarOverlay.clearInwardSwipeProgress()
        if (isScrubbing || currentGesture == "SCRUBBING") {
            if (scrubType == "system:scrub_gravity" || scrubType == "scrub:gravity") {
                CruiseScrubEngine.commitGravityScrub(context, activeScrubGravityStop)
            }
            isScrubbing = false
            currentGesture = "NONE"
            activeScrubActionKey = null
            hudTitle = ""
            hudValue = ""
            activeScrubBrightness = -1
            activeScrubVolumePct = -1
            activeScrubGravityStop = -1
            activeScrubAccumulator = 0f
            LightspeedStatusBarOverlay.dismissActionHud(0L)
            invalidate()
            return true
        }

        val deferredHoldAction = pendingHoldReleaseAction
        pendingHoldReleaseAction = null
        if (!isHoldFired) {
            val isReturning = currentGesture == "SWIPE_RIGHT_BACK" ||
                currentGesture == "SWIPE_UP_DOWN" ||
                currentGesture == "SWIPE_DOWN_UP"

            if (isReturning || (currentGesture != "NONE" && maxExcursion >= (18f * density))) {
                val action = getEffectiveAction(activeZoneKey, currentGesture, false)
                if (action != "none") {
                    if (isReturning) {
                        LightspeedHapticEngine.deflectorRebound(context)
                    } else if (currentGesture.contains("_") && !currentGesture.startsWith("SWIPE_LEFT") && !currentGesture.startsWith("SWIPE_RIGHT")) {
                        LightspeedHapticEngine.deflectorTwoStep(context)
                    } else if (currentGesture == "SWIPE_RIGHT_UP" || currentGesture == "SWIPE_RIGHT_DOWN" || currentGesture == "SWIPE_UP_RIGHT" || currentGesture == "SWIPE_DOWN_RIGHT") {
                        LightspeedHapticEngine.deflectorTwoStep(context)
                    } else {
                        LightspeedHapticEngine.deflectorSingleSwipe(context)
                    }
                    performActionByName(action)
                }
            } else if (maxExcursion < (18f * density)) {
                handleTap()
            }
        } else if (deferredHoldAction != null) {
            uiHandler.postDelayed({ performActionByName(deferredHoldAction) }, 35L)
        }
        return true
    }

    private fun handleTap() {
        if (activeZoneKey == "LEFT_CENTER") {
            LightspeedHapticEngine.deflectorTap(context)
            (service as? LightspeedAccessibilityService)?.openCockpitFromLeft()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastTapTime < 320) {
            pendingTapRunnable?.let { uiHandler.removeCallbacks(it) }
            pendingTapRunnable = null
            lastTapTime = 0
            LightspeedHapticEngine.deflectorTap(context)
            val action = getEffectiveAction(activeZoneKey, "DOUBLE_TAP", false)
            if (action != "none") {
                performActionByName(action)
            }
        } else {
            lastTapTime = now
            pendingTapRunnable = Runnable {
                val action = getEffectiveAction(activeZoneKey, "TAP", false)
                if (action != "none") {
                    LightspeedHapticEngine.deflectorTap(context)
                    performActionByName(action)
                } else {
                    LightspeedHapticEngine.deflectorTap(context)
                    (service as? LightspeedAccessibilityService)?.triggerDeflectorsGlow() ?: triggerGlow()
                }
            }
            uiHandler.postDelayed(pendingTapRunnable!!, 320)
        }
    }

    private fun initScrubHud() {
        activeScrubAccumulator = 0f
        when (scrubType) {
            "system:volume", "scrub:volume" -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                val res = CruiseScrubEngine.executeVolumeScrub(context, prefs, am, -1, 0)
                activeScrubVolumePct = res.currentValue
                hudTitle = res.title
                hudValue = res.value
                dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
            }
            "system:brightness", "scrub:brightness" -> {
                val res = CruiseScrubEngine.executeBrightnessScrub(context, prefs, -1, 0)
                if (res != null) {
                    activeScrubBrightness = res.currentValue
                    hudTitle = res.title
                    hudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                }
            }
            "system:screen_timeout" -> {
                val res = CruiseScrubEngine.executeTimeoutScrub(context, 0)
                hudTitle = res.title
                hudValue = res.value
                dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
            }
            "system:scrub_gravity", "scrub:gravity" -> {
                val res = CruiseScrubEngine.executeGravityScrub(context, -1, 0, commit = false)
                activeScrubGravityStop = res.currentValue
                hudTitle = res.title
                hudValue = res.value
                dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
            }
        }
    }

    private fun dispatchScrubHud(title: String, value: String, stepIndex: Int, totalSteps: Int) {
        val effectiveScrubZone = if (com.sbf.lightspeed.system.LightspeedPreferences.isScrubRegionsLinked(context, isLeft = true)) "LEFT_TOP" else activeZoneKey
        val fallbackKey = activeScrubActionKey ?: "pref_macro_action_${effectiveScrubZone}_SCRUBBING"
        CruiseScrubEngine.dispatchScrubHud(
            context = context,
            prefs = prefs,
            scrubType = scrubType,
            actionKey = fallbackKey,
            title = title,
            value = value,
            stepIndex = stepIndex,
            totalSteps = totalSteps
        )
    }

    private fun handleIncrementalScrub(pixelDelta: Float) {
        activeScrubAccumulator += pixelDelta
        val sensitivityThreshold = 28f

        if (abs(activeScrubAccumulator) >= sensitivityThreshold) {
            val steps = (activeScrubAccumulator / sensitivityThreshold).toInt()
            activeScrubAccumulator %= sensitivityThreshold

            when (scrubType) {
                "system:volume", "scrub:volume" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                    val res = CruiseScrubEngine.executeVolumeScrub(context, prefs, am, activeScrubVolumePct, steps) {
                        triggerHaptic(18, 110)
                    }
                    activeScrubVolumePct = res.currentValue
                    hudTitle = res.title
                    hudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
                "system:brightness", "scrub:brightness" -> {
                    val res = CruiseScrubEngine.executeBrightnessScrub(context, prefs, activeScrubBrightness, steps, stepMultiplier = 1f) {
                        triggerHaptic(14, 90)
                    }
                    if (res != null) {
                        activeScrubBrightness = res.currentValue
                        hudTitle = res.title
                        hudValue = res.value
                        dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                        invalidate()
                    }
                }
                "system:screen_timeout" -> {
                    val res = CruiseScrubEngine.executeTimeoutScrub(context, steps) {
                        triggerHaptic(22, 140)
                    }
                    hudTitle = res.title
                    hudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
                "system:scrub_gravity", "scrub:gravity" -> {
                    val res = CruiseScrubEngine.executeGravityScrub(context, activeScrubGravityStop, steps, commit = false) {
                        triggerHaptic(22, 140)
                    }
                    activeScrubGravityStop = res.currentValue
                    hudTitle = res.title
                    hudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        handleDraw(canvas) { super.onDraw(canvas) }
    }

    private fun getEffectiveActionWithKey(zoneKey: String, gesture: String, isHold: Boolean): Pair<String, String> {
        val isFlankUnified = prefs.getBoolean("pref_sidebar_left_link_flank_actions", true)
        val gestMode = prefs.getString("pref_symmetry_gesture_mode", "independent") ?: "independent"
        val baseMirrorRight = gestMode == "right"
        val isMirroringRight = if (com.sbf.lightspeed.system.DeflectorActionResolver.isDeflectorSwapActive()) {
            !baseMirrorRight
        } else {
            baseMirrorRight
        }

        if (isMirroringRight) {
            val isRightUnified = prefs.getBoolean("pref_sidebar_right_link_flank_actions", true)
            val rightZone = when (zoneKey) {
                "LEFT_TOP", "LEFT_BOTTOM" -> if (isRightUnified) "UNIFIED" else if (zoneKey == "LEFT_TOP") "TOP" else "BOTTOM"
                else -> "CENTER"
            }
            val rightGesture = when (gesture) {
                "SWIPE_RIGHT" -> "SWIPE_LEFT"
                "SWIPE_RIGHT_UP" -> "SWIPE_LEFT_UP"
                "SWIPE_RIGHT_DOWN" -> "SWIPE_LEFT_DOWN"
                "SWIPE_RIGHT_BACK" -> "SWIPE_LEFT_BACK"
                "SWIPE_UP_RIGHT" -> "SWIPE_UP_LEFT"
                "SWIPE_DOWN_RIGHT" -> "SWIPE_DOWN_LEFT"
                else -> gesture
            }
            if (rightZone == "CENTER" && rightGesture == "SWIPE_LEFT") {
                return "lightspeed:cockpit_hangar" to "lightspeed:cockpit_hangar"
            }
            val rightGestureKey = if (isHold) "${rightGesture}_HOLD" else rightGesture
            val isRightGestureUnified = com.sbf.lightspeed.system.LightspeedPreferences.isGestureUnified(service, isLeft = false, rightGestureKey)
            val rightEffectiveZone = if (isRightUnified && isRightGestureUnified && (rightZone == "TOP" || rightZone == "BOTTOM")) "UNIFIED" else rightZone
            val key = if (isHold) "pref_macro_action_${rightEffectiveZone}_${rightGesture}_HOLD" else "pref_macro_action_${rightEffectiveZone}_$rightGesture"
            val explicit = prefs.getString(key, null)
            val action = if (!explicit.isNullOrEmpty()) explicit else com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(key)
            return action to key
        } else {
            val gestureKey = if (isHold) "${gesture}_HOLD" else gesture
            val isGestureUnified = com.sbf.lightspeed.system.LightspeedPreferences.isGestureUnified(service, isLeft = true, gestureKey)
            val dynamicZone = if (isFlankUnified && isGestureUnified && (zoneKey == "LEFT_TOP" || zoneKey == "LEFT_BOTTOM")) "LEFT_UNIFIED" else zoneKey
            val key = if (isHold) "pref_macro_action_${dynamicZone}_${gesture}_HOLD" else "pref_macro_action_${dynamicZone}_$gesture"
            val explicit = prefs.getString(key, null)
            val action = if (!explicit.isNullOrEmpty()) explicit else com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(key)
            return action to key
        }
    }

    private fun getEffectiveAction(zoneKey: String, gesture: String, isHold: Boolean): String {
        return getEffectiveActionWithKey(zoneKey, gesture, isHold).first
    }

    private fun performActionByName(actionKey: String) {
        if (actionKey == "lightspeed:cockpit_hangar") {
            LightspeedAccessibilityService.instance?.reopenCockpitHangar()
            return
        }
        ActionDispatcher.execute(service, actionKey)
    }
}
