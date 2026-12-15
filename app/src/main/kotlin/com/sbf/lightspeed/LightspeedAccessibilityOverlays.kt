package com.sbf.lightspeed

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed

@Volatile private var lastRestoredNativeBackState: Boolean? = null

internal fun LightspeedAccessibilityService.setupNotchOverlay() {
    val d = resources.displayMetrics.density
    @Suppress("DEPRECATION")
    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS

    notchWindowParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        (80 * d).toInt(),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    notchOverlayView?.let { old ->
        try { windowManager?.removeView(old) } catch (_: Exception) {}
    }
    notchOverlayView = LightspeedNotchOverlay(this)
    try {
        windowManager?.addView(notchOverlayView, notchWindowParams)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "setupNotchOverlay:47", e) }
}

internal fun LightspeedAccessibilityService.setupStatusBarOverlay(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
    val isStatusBarPreview = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
    val dlRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_DOWNLOADS_ROUTING, "top_line") ?: "top_line"
    val mediaRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_MEDIA_ROUTING, "none") ?: "none"
    val isRailRoutingActive = dlRouting == "top_line" || dlRouting == "both" || mediaRouting == "top_line" || mediaRouting == "both"
    val isRailPreview = prefs.getBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW, false)

    if (!enabled && !isStatusBarPreview && !isRailRoutingActive && !isRailPreview) return

    val screenWidthPx = resources.displayMetrics.widthPixels
    val density = resources.displayMetrics.density
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val sensorThicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorOffsetYDp = prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_Y, 0).coerceAtLeast(0)
    val railThicknessDp = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_THICKNESS, 2).coerceIn(1, 6)
    val maxRails = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_MAX_COUNT, 2).coerceIn(1, 3)
    val isRailText = prefs.getBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_ENABLED, true)
    val railOffsetY = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_OFFSET_Y, 0)
    val textOffsetY = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_OFFSET_Y, 0)
    val textPos = prefs.getString(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_POSITION, "below") ?: "below"

    val baseRailHeightDp = railOffsetY + (railThicknessDp * maxRails) + 8
    val textHeightDp = if (isRailText) {
        if (textPos == "below_statusbar") {
            sensorThicknessDp + textOffsetY + 24
        } else {
            baseRailHeightDp + textOffsetY + 24
        }
    } else baseRailHeightDp

    val effectiveHeightDp = if (enabled || isStatusBarPreview) maxOf(sensorThicknessDp + sensorOffsetYDp, textHeightDp) else textHeightDp
    val heightPx = (effectiveHeightDp * density).toInt()

    @Suppress("DEPRECATION")
    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED

    statusBarWindowParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        heightPx,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        @Suppress("RtlHardcoded")
        gravity = Gravity.TOP or Gravity.LEFT
        x = 0
        y = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    statusBarOverlayView?.let { old ->
        try { windowManager?.removeView(old) } catch (_: Exception) {}
    }
    statusBarOverlayView = LightspeedStatusBarOverlay(this, this)
    try {
        windowManager?.addView(statusBarOverlayView, statusBarWindowParams)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "setupStatusBarOverlay:109", e) }

    if (mediaRouting == "top_line" || mediaRouting == "both") {
        com.sbf.lightspeed.system.LightspeedMediaManager.ensureSessionMonitorRegistered(this)
    }
    setupSensorTouchOverlay(prefs)
    setupBottomSensorTouchOverlay(prefs)
}

internal fun LightspeedAccessibilityService.setupSensorTouchOverlay(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
    if (!enabled) return

    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val density = resources.displayMetrics.density
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val spanPref = if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_SPAN_LANDSCAPE, 150) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_SPAN, 200)
    val spanPx = if (spanPref >= 1000) screenW else (spanPref * density).coerceIn(50f * density, screenW)
    val sensorOffsetX = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_X_LANDSCAPE, 300) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_X, 105)) * density
    val thicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorHeight = thicknessDp * density
    val sensorOffsetY = (prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_Y, 0) * density).coerceAtLeast(0f)

    val sensorLeft = (((screenW - spanPx) / 2f) + sensorOffsetX).coerceIn(0f, screenW - spanPx)
    val sensorTop = sensorOffsetY

    @Suppress("DEPRECATION")
    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED

    sensorTouchWindowParams = WindowManager.LayoutParams(
        spanPx.toInt().coerceAtLeast(1),
        sensorHeight.toInt().coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        @Suppress("RtlHardcoded")
        gravity = Gravity.TOP or Gravity.LEFT
        x = sensorLeft.toInt()
        y = sensorTop.toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    sensorTouchOverlayView?.let { old ->
        try { windowManager?.removeView(old) } catch (_: Exception) {}
    }
    sensorTouchOverlayView = LightspeedSensorDeckTouchOverlay(this, this)
    try {
        windowManager?.addView(sensorTouchOverlayView, sensorTouchWindowParams)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "setupSensorTouchOverlay:156", e) }
}

internal fun LightspeedAccessibilityService.updateSensorTouchOverlayFromPrefs(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
    if (!enabled) {
        sensorTouchOverlayView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateSensorTouchOverlayFromPrefs:163", e) }
            sensorTouchOverlayView = null
        }
        return
    }

    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val density = resources.displayMetrics.density
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val spanPref = if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_SPAN_LANDSCAPE, 150) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_SPAN, 200)
    val spanPx = if (spanPref >= 1000) screenW else (spanPref * density).coerceIn(50f * density, screenW)
    val sensorOffsetX = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_X_LANDSCAPE, 300) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_X, 105)) * density
    val thicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorHeight = thicknessDp * density
    val sensorOffsetY = (prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_Y, 0) * density).coerceAtLeast(0f)

    val sensorLeft = (((screenW - spanPx) / 2f) + sensorOffsetX).coerceIn(0f, screenW - spanPx)
    val sensorTop = sensorOffsetY

    if (sensorTouchOverlayView == null) {
        setupSensorTouchOverlay(prefs)
    } else {
        sensorTouchWindowParams.width = spanPx.toInt().coerceAtLeast(1)
        sensorTouchWindowParams.height = sensorHeight.toInt().coerceAtLeast(1)
        sensorTouchWindowParams.x = sensorLeft.toInt()
        sensorTouchWindowParams.y = sensorTop.toInt()
        try {
            windowManager?.updateViewLayout(sensorTouchOverlayView, sensorTouchWindowParams)
        } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateSensorTouchOverlayFromPrefs:191", e) }
    }
}

internal fun LightspeedAccessibilityService.setupBottomSensorTouchOverlay(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_ENABLED, false)
    val isPreview = prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_PREVIEW, false)
    if (!enabled && !isPreview) return

    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val density = resources.displayMetrics.density
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val spanPref = if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN_LANDSCAPE, 320) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN, 200)
    val spanPx = if (spanPref >= 1000) screenW else (spanPref * density).coerceIn(50f * density, screenW)
    val sensorOffsetX = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X_LANDSCAPE, 0) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X, 0)) * density
    val thicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorHeight = thicknessDp * density
    val sensorOffsetY = (prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_Y, 0) * density).coerceAtLeast(0f)

    val sensorLeft = (((screenW - spanPx) / 2f) + sensorOffsetX).coerceIn(0f, screenW - spanPx)

    @Suppress("DEPRECATION")
    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED

    bottomSensorTouchWindowParams = WindowManager.LayoutParams(
        spanPx.toInt().coerceAtLeast(1),
        sensorHeight.toInt().coerceAtLeast(1),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags,
        PixelFormat.TRANSLUCENT
    ).apply {
        @Suppress("RtlHardcoded")
        gravity = Gravity.BOTTOM or Gravity.LEFT
        x = sensorLeft.toInt()
        y = sensorOffsetY.toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    bottomSensorTouchOverlayView?.let { old ->
        try { windowManager?.removeView(old) } catch (_: Exception) {}
    }
    bottomSensorTouchOverlayView = LightspeedSensorDeckTouchOverlay(this, this, isBottom = true)
    try {
        windowManager?.addView(bottomSensorTouchOverlayView, bottomSensorTouchWindowParams)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "setupBottomSensorTouchOverlay", e) }
}

internal fun LightspeedAccessibilityService.updateBottomSensorTouchOverlayFromPrefs(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_ENABLED, false)
    val isPreview = prefs.getBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_PREVIEW, false)
    if (!enabled && !isPreview) {
        bottomSensorTouchOverlayView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateBottomSensorTouchOverlayFromPrefs", e) }
            bottomSensorTouchOverlayView = null
        }
        return
    }

    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val density = resources.displayMetrics.density
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val spanPref = if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN_LANDSCAPE, 320) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN, 200)
    val spanPx = if (spanPref >= 1000) screenW else (spanPref * density).coerceIn(50f * density, screenW)
    val sensorOffsetX = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X_LANDSCAPE, 0) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X, 0)) * density
    val thicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorHeight = thicknessDp * density
    val sensorOffsetY = (prefs.getInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_Y, 0) * density).coerceAtLeast(0f)

    val sensorLeft = (((screenW - spanPx) / 2f) + sensorOffsetX).coerceIn(0f, screenW - spanPx)

    if (bottomSensorTouchOverlayView == null) {
        setupBottomSensorTouchOverlay(prefs)
    } else {
        bottomSensorTouchWindowParams.width = spanPx.toInt().coerceAtLeast(1)
        bottomSensorTouchWindowParams.height = sensorHeight.toInt().coerceAtLeast(1)
        bottomSensorTouchWindowParams.x = sensorLeft.toInt()
        bottomSensorTouchWindowParams.y = sensorOffsetY.toInt()
        try {
            windowManager?.updateViewLayout(bottomSensorTouchOverlayView, bottomSensorTouchWindowParams)
        } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateBottomSensorTouchOverlayFromPrefs", e) }
    }
}

internal fun LightspeedAccessibilityService.updateStatusBarOverlayFromPrefs(prefs: SharedPreferences) {
    val enabled = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
    val isStatusBarPreview = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
    val dlRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_DOWNLOADS_ROUTING, "top_line") ?: "top_line"
    val mediaRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_MEDIA_ROUTING, "none") ?: "none"
    val isRailRoutingActive = dlRouting == "top_line" || dlRouting == "both" || mediaRouting == "top_line" || mediaRouting == "both"
    val isRailPreview = prefs.getBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW, false)

    if (!enabled && !isStatusBarPreview && !isRailRoutingActive && !isRailPreview) {
        statusBarOverlayView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateStatusBarOverlayFromPrefs:204", e) }
            statusBarOverlayView = null
        }
        return
    }

    val density = resources.displayMetrics.density
    val screenWidthPx = resources.displayMetrics.widthPixels
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val sensorThicknessDp = (if (isLandscape) prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS_LANDSCAPE, 35) else prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS, 35)).coerceIn(10, 52)
    val sensorOffsetYDp = prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_Y, 0).coerceAtLeast(0)
    val railThicknessDp = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_THICKNESS, 2).coerceIn(1, 6)
    val maxRails = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_MAX_COUNT, 2).coerceIn(1, 3)
    val isRailText = prefs.getBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_ENABLED, true)
    val railOffsetY = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_OFFSET_Y, 0)
    val textOffsetY = prefs.getInt(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_OFFSET_Y, 0)
    val textPos = prefs.getString(LightspeedPreferences.KEY_HORIZON_RAIL_TEXT_POSITION, "below") ?: "below"

    val baseRailHeightDp = railOffsetY + (railThicknessDp * maxRails) + 8
    val textHeightDp = if (isRailText) {
        if (textPos == "below_statusbar") {
            sensorThicknessDp + textOffsetY + 24
        } else {
            baseRailHeightDp + textOffsetY + 24
        }
    } else baseRailHeightDp

    val effectiveHeightDp = if (enabled || isStatusBarPreview) maxOf(sensorThicknessDp + sensorOffsetYDp, textHeightDp) else textHeightDp
    val heightPx = (effectiveHeightDp * density).toInt()

    if (statusBarOverlayView == null) {
        setupStatusBarOverlay(prefs)
    } else {
        val isHudActive = statusBarOverlayView?.isHudActive() == true
        statusBarWindowParams.flags = statusBarWindowParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        statusBarWindowParams.width = WindowManager.LayoutParams.MATCH_PARENT
        if (!isHudActive) {
            statusBarWindowParams.height = heightPx
        } else {
            statusBarWindowParams.height = (260 * density).toInt()
        }
        statusBarWindowParams.x = 0
        statusBarWindowParams.y = 0
        statusBarOverlayView?.updateRenderCache()
        statusBarOverlayView?.invalidate()
        if (mediaRouting == "top_line" || mediaRouting == "both") {
            com.sbf.lightspeed.system.LightspeedMediaManager.ensureSessionMonitorRegistered(this)
        }
        try {
            windowManager?.updateViewLayout(statusBarOverlayView, statusBarWindowParams)
        } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateStatusBarOverlayFromPrefs:250", e) }
    }
}

internal fun LightspeedAccessibilityService.updateSidebarOverlayFromPrefs(prefs: SharedPreferences) {
    if (windowManager == null || overlayView == null) return
    overlayView?.updateRenderCache()
    overlayView?.updateMetricsDimensions()
    overlayView?.postInvalidate()
}

internal fun LightspeedAccessibilityService.updateLeftWingOverlayFromPrefs(prefs: SharedPreferences) {
    if (windowManager == null || leftWingOverlayView == null) return
    leftWingOverlayView?.updateMetricsDimensions()
    leftWingOverlayView?.postInvalidate()
}

internal fun LightspeedAccessibilityService.triggerDeflectorsGlowInternal(durationMs: Long = -1L) {
    handler.post {
        overlayView?.triggerGlow(durationMs)
        leftWingOverlayView?.triggerGlow(durationMs)
    }
}

internal fun LightspeedAccessibilityService.triggerDeflectorGlowInternal(isLeft: Boolean, durationMs: Long = -1L) {
    handler.post {
        if (isLeft) {
            leftWingOverlayView?.triggerGlow(durationMs)
        } else {
            overlayView?.triggerGlow(durationMs)
        }
    }
}

internal fun LightspeedAccessibilityService.updateWindowLayoutInternal(expand: Boolean) {
    if (windowManager == null || overlayView == null) return
    com.sbf.lightspeed.system.display.LightspeedRefreshRateEngine.applyOverlayPeakBoost(this, windowParams, expand)
    if (expand) {
        @Suppress("RtlHardcoded")
        windowParams.gravity = Gravity.TOP or Gravity.LEFT
        windowParams.x = 0; windowParams.y = 0
        windowParams.width = WindowManager.LayoutParams.MATCH_PARENT
        windowParams.height = WindowManager.LayoutParams.MATCH_PARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blurMode = com.sbf.lightspeed.settings.BackdropBlurModeManager.getMode(this)
            val isBlurEnabled = com.sbf.lightspeed.settings.BackdropBlurModeManager.shouldUseNativeBlur(windowManager, blurMode)
            val themeBlurRadius = com.sbf.lightspeed.settings.DeckThemeManager.snapshotFlow.value.windowBlurRadiusPx.coerceIn(0, 150)
            if (isBlurEnabled && themeBlurRadius > 0) {
                windowParams.flags = windowParams.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                windowParams.blurBehindRadius = themeBlurRadius
            } else {
                windowParams.flags = windowParams.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                windowParams.blurBehindRadius = 0
            }
        }
        windowManager?.updateViewLayout(overlayView, windowParams)
        leftWingOverlayView?.let { wing ->
            leftWingWindowParams.flags = leftWingWindowParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try { windowManager?.updateViewLayout(wing, leftWingWindowParams) } catch (_: Exception) {}
        }
    } else {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            windowParams.flags = windowParams.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            windowParams.blurBehindRadius = 0
        }
        leftWingOverlayView?.let { wing ->
            leftWingWindowParams.flags = leftWingWindowParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            try { windowManager?.updateViewLayout(wing, leftWingWindowParams) } catch (_: Exception) {}
        }
        overlayView?.updateMetricsDimensions()
    }
}

internal fun LightspeedAccessibilityService.getScreenRotation(): Int {
    val dm = displayManager ?: (getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
    val disp = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
    return disp?.rotation ?: Surface.ROTATION_0
}

internal fun LightspeedAccessibilityService.isSuppressedByOrientation(): Boolean {
    val prefs = defaultPrefs()
    val policy = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERLAY_POLICY, "adaptive") ?: "adaptive"
    val rotation = getScreenRotation()
    val isLandscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    return policy == "portrait_only" && isLandscape
}

internal fun LightspeedAccessibilityService.setOverlaysVisible(visible: Boolean) {
    val v = if (visible) View.VISIBLE else View.GONE
    overlayView?.visibility = v
    leftWingOverlayView?.visibility = v
    statusBarOverlayView?.visibility = v
    sensorTouchOverlayView?.visibility = v
    bottomSensorTouchOverlayView?.visibility = v
    notchOverlayView?.visibility = v
}

private var lastRestoredLeftNativeBackState: Boolean = false
private var lastRestoredRightNativeBackState: Boolean = false

private fun applyNativeBackEdgeInsetScale(context: Context, isLeft: Boolean, restored: Boolean) {
    val settingKey = if (isLeft) "back_gesture_inset_scale_left" else "back_gesture_inset_scale_right"
    val targetFloat = if (restored) 1.0f else 0.0f
    try {
        android.provider.Settings.Secure.putFloat(context.contentResolver, settingKey, targetFloat)
        return
    } catch (_: SecurityException) {
        // Fall back to Shizuku if WRITE_SECURE_SETTINGS is not granted
    } catch (_: Exception) {
    }
    if (com.sbf.lightspeed.system.ElevatedTaskCloser.isShizukuActive) {
        val targetStr = if (restored) "1.0" else "0"
        com.sbf.lightspeed.system.ElevatedTaskCloser.execShizuku("settings put secure $settingKey $targetStr")
    }
}

internal fun LightspeedAccessibilityService.updateOverlaysVisibilityInternal(isLocked: Boolean? = null, currentPkg: String? = null) {
    val prefs = defaultPrefs()

    // 0. Master Flight Deck Standby Guard: If disarmed or in pass-through touch mode, dismantle all overlays instantly
    if (!LightspeedPreferences.isMasterFlightArmed(this) || isPassThroughActive) {
        statusBarOverlayView?.visibility = View.GONE
        notchOverlayView?.visibility = View.GONE
        sensorTouchOverlayView?.visibility = View.GONE
        bottomSensorTouchOverlayView?.visibility = View.GONE
        overlayView?.visibility = View.GONE
        leftWingOverlayView?.visibility = View.GONE
        if (mediaScrubberDialog != null) {
            hideMediaScrubber()
        } else {
            mediaScrubberOverlayView?.visibility = View.GONE
        }
        com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.resyncGeometryAndVisibility(this)
        return
    }

    val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
    val effectiveLocked = isLocked ?: (keyguardManager?.isKeyguardLocked == true)
    val isRefueling = LightspeedRefuelingActivity.isActive
    val isTranssionSysUi = currentPkg != null && (currentPkg == "com.android.systemui" || currentPkg == "com.transsion.systemui" || currentPkg == "com.infinix.systemui")
    val isInfinixStandby = currentPkg != null && (currentPkg.contains("standby") || currentPkg.contains("aod") || currentPkg == "com.transsion.aod" || currentPkg == "com.infinix.aod" || currentPkg == "com.transsion.aod.app")
    val isDoze = isTranssionSysUi && !effectiveLocked && (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == false

    val lockscreenMode = prefs.getString(LightspeedPreferences.KEY_LOCKSCREEN_DEFLECTOR_MODE, "hide_deflectors") ?: "hide_deflectors"
    val lockscreenRailMode = prefs.getString(LightspeedPreferences.KEY_LOCKSCREEN_HORIZON_RAIL_MODE, "hide") ?: "hide"
    val lockscreenSensorMode = prefs.getString(LightspeedPreferences.KEY_LOCKSCREEN_SENSOR_DECK_MODE, "hide") ?: "hide"

    val callSetting = LightspeedPreferences.getCallDeflectorMode(this)
    val callActiveBool = com.sbf.lightspeed.system.CallStateTracker.isCallActive(this)
    val hideDeflectorsOnCall = callSetting == "hide_deflectors" && callActiveBool

    if (com.sbf.lightspeed.system.CallStateTracker.lastHideOnCall != hideDeflectorsOnCall) {
        com.sbf.lightspeed.system.CallStateTracker.lastHideOnCall = hideDeflectorsOnCall
        Log.i("CallDeflectors", "hideOnCall=$hideDeflectorsOnCall callActive=$callActiveBool mode=$callSetting")
    }

    val hideDeflectorsOnLock = effectiveLocked && lockscreenMode != "keep_active"
    val hideTopHudOnLock = effectiveLocked && lockscreenMode == "full_lockdown"

    val hideRailOnLock = effectiveLocked && (lockscreenMode == "full_lockdown" || lockscreenRailMode == "hide")
    val hideSensorOnLock = effectiveLocked && (lockscreenMode == "full_lockdown" || lockscreenSensorMode == "hide")

    // Per-app exclusions for Deflectors and Top/Bottom Sensor Areas
    val activeFgPkg = LightspeedAccessibilityService.lastAppPackage
    val isTopSensorExcludedByApp = activeFgPkg != null &&
        (prefs.getStringSet(LightspeedPreferences.KEY_STATUSBAR_SENSOR_EXCLUDED_APPS, emptySet())?.contains(activeFgPkg) == true)
    val isBottomSensorExcludedByApp = activeFgPkg != null &&
        (prefs.getStringSet(LightspeedPreferences.KEY_BOTTOM_SENSOR_EXCLUDED_APPS, emptySet())?.contains(activeFgPkg) == true)
    val isLeftExcludedByApp = activeFgPkg != null &&
        (prefs.getStringSet(LightspeedPreferences.KEY_LEFT_DEFLECTOR_EXCLUDED_APPS, emptySet())?.contains(activeFgPkg) == true)
    val isRightExcludedByApp = activeFgPkg != null &&
        (prefs.getStringSet(LightspeedPreferences.KEY_RIGHT_DEFLECTOR_EXCLUDED_APPS, emptySet())?.contains(activeFgPkg) == true)

    // Dynamic Native Back Gesture Restoration (per-side: lockscreen, call, or excluded app when enabled)
    val restoreLeftNativeBack = hideDeflectorsOnLock || hideDeflectorsOnCall ||
        (isLeftExcludedByApp && prefs.getBoolean(LightspeedPreferences.KEY_LEFT_DEFLECTOR_RESTORE_NATIVE_BACK, true))
    val restoreRightNativeBack = hideDeflectorsOnLock || hideDeflectorsOnCall ||
        (isRightExcludedByApp && prefs.getBoolean(LightspeedPreferences.KEY_RIGHT_DEFLECTOR_RESTORE_NATIVE_BACK, true))
    val userScale = prefs.getFloat("sys_override_edge_gesture", -1.0f)
    if (userScale == 0.0f) {
        if (lastRestoredLeftNativeBackState != restoreLeftNativeBack) {
            lastRestoredLeftNativeBackState = restoreLeftNativeBack
            applyNativeBackEdgeInsetScale(this, isLeft = true, restored = restoreLeftNativeBack)
        }
        if (lastRestoredRightNativeBackState != restoreRightNativeBack) {
            lastRestoredRightNativeBackState = restoreRightNativeBack
            applyNativeBackEdgeInsetScale(this, isLeft = false, restored = restoreRightNativeBack)
        }
    }

    // Top HUD Overlays (Status Bar Rail, Notch Orbital Capsule, and Sensor Deck Touch Target)
    val isCruiseOverlayIdle = overlayView == null ||
        overlayView?.currentLayer == CruiseLayer.HIDDEN ||
        overlayView?.currentLayer == CruiseLayer.NEUTRAL
    val isComposeOverlaySuppressingSensors = com.sbf.lightspeed.system.OverlaySurfaceRegistry.anySuppressingStatusBarSensors()
    val hideSensorWhileOverlayExpanded = !isCruiseOverlayIdle || overlayView?.isHudEditMode == true || isComposeOverlaySuppressingSensors
    val shouldHideTopHud = hideTopHudOnLock || isRefueling || isInfinixStandby || isDoze || isSuppressedByOrientation()

    statusBarOverlayView?.visibility = if (hideRailOnLock || isRefueling || isInfinixStandby || isDoze || isSuppressedByOrientation()) View.GONE else View.VISIBLE
    notchOverlayView?.visibility = if (shouldHideTopHud) View.GONE else View.VISIBLE
    sensorTouchOverlayView?.visibility = if (shouldHideTopHud || hideSensorOnLock || hideSensorWhileOverlayExpanded || isTopSensorExcludedByApp) View.GONE else View.VISIBLE
    bottomSensorTouchOverlayView?.visibility = if (hideSensorOnLock || isRefueling || isInfinixStandby || isDoze || isSuppressedByOrientation() || hideSensorWhileOverlayExpanded || isBottomSensorExcludedByApp) View.GONE else View.VISIBLE

    val isPillOnlyLock = effectiveLocked && lockscreenMode == "hide_deflectors"
    val isFullLockdown = effectiveLocked && lockscreenMode == "full_lockdown"

    overlayView?.setLockscreenPillOnlyMode(isPillOnlyLock || hideDeflectorsOnCall)
    leftWingOverlayView?.setLockscreenPillOnlyMode(isPillOnlyLock || hideDeflectorsOnCall)

    // Kinetic Deflectors (Left & Right Flank Wings / Edge Gesture Controls)
    val isLeftDeflectorEnabled = LightspeedPreferences.isLeftDeflectorEnabled(this)
    val isRightDeflectorEnabled = LightspeedPreferences.isRightDeflectorEnabled(this)
    val isLeftPreview = prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, false)
    val isRightPreview = prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, false)
    val isOrientationSuppressed = isSuppressedByOrientation()

    // Suppress Edge Deflector pills while modal picker activities sit over screen edges and no overlay panel is open
    val isInModalPicker = CockpitDialogActivity.isActive ||
        CockpitGearPickerActivity.isActive ||
        com.sbf.lightspeed.search.SearchHubActivity.isActive ||
        com.sbf.lightspeed.system.OverlaySurfaceRegistry.anySuppressingEdgeDeflectors() ||
        com.sbf.lightspeed.search.SearchHubSettingsActivity.isActive ||
        LightspeedRefuelingActivity.isActive ||
        com.sbf.lightspeed.widget.LightspeedHomeStackOverlayActivity.isActive
    val suppressDeflectorsForModal = isInModalPicker && isCruiseOverlayIdle

    val leftVisibility = if ((isLeftDeflectorEnabled || isLeftPreview) && !isOrientationSuppressed && !isFullLockdown && !suppressDeflectorsForModal && !isLeftExcludedByApp) View.VISIBLE else View.GONE
    val rightVisibility = if ((isRightDeflectorEnabled || isRightPreview) && !isOrientationSuppressed && !isFullLockdown && !suppressDeflectorsForModal && !(isRightExcludedByApp && isCruiseOverlayIdle)) View.VISIBLE else View.GONE


    overlayView?.visibility = rightVisibility
    leftWingOverlayView?.visibility = leftVisibility

    if (rightVisibility == View.VISIBLE) {
        overlayView?.postInvalidate()
    }
    if (leftVisibility == View.VISIBLE) {
        leftWingOverlayView?.postInvalidate()
    }
    com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.resyncGeometryAndVisibility(this)
}

internal fun LightspeedAccessibilityService.scheduleGeometryResyncInternal() {
    handler.postDelayed({ resyncOverlayMetrics() }, 100L)
    handler.postDelayed({ resyncOverlayMetrics() }, 300L)
}

internal fun LightspeedAccessibilityService.resyncOverlayMetrics() {
    if (windowManager == null) return
    overlayView?.updateMetricsDimensions()
    leftWingOverlayView?.updateMetricsDimensions()
    com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.resyncGeometryAndVisibility(this)
    val prefs = defaultPrefs()
    statusBarOverlayView?.updateRenderCache()
    updateStatusBarOverlayFromPrefs(prefs)
    updateSensorTouchOverlayFromPrefs(prefs)
    updateBottomSensorTouchOverlayFromPrefs(prefs)
    notchOverlayView?.updateNotchMetrics()
    overlayView?.postInvalidate()
    leftWingOverlayView?.postInvalidate()
    statusBarOverlayView?.postInvalidate()
    notchOverlayView?.postInvalidate()
}

internal fun LightspeedAccessibilityService.updateNotchWindowBoundsInternal(isExpanded: Boolean, targetX: Int, targetY: Int, targetWidth: Int, targetHeight: Int, isVisible: Boolean = true) {
    if (windowManager == null || notchOverlayView == null) return
    notchWindowParams.width = targetWidth.coerceAtLeast(1)
    notchWindowParams.height = targetHeight.coerceAtLeast(1)
    notchWindowParams.x = targetX
    notchWindowParams.y = targetY
    @Suppress("RtlHardcoded")
    notchWindowParams.gravity = Gravity.TOP or Gravity.LEFT
    if (!isVisible) {
        notchWindowParams.flags = notchWindowParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        notchOverlayView?.visibility = View.GONE
    } else {
        notchWindowParams.flags = notchWindowParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        notchOverlayView?.visibility = View.VISIBLE
    }
    try {
        windowManager?.updateViewLayout(notchOverlayView, notchWindowParams)
    } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "updateNotchWindowBoundsInternal:453", e) }
}

internal fun LightspeedAccessibilityService.setupOrientationAnchor() {
    if (orientationAnchorView != null) return
    @Suppress("DEPRECATION")
    orientationAnchorParams = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
        PixelFormat.TRANSLUCENT
    ).apply {
        @Suppress("RtlHardcoded")
        gravity = Gravity.TOP or Gravity.LEFT
        alpha = 0.01f
        screenOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    try {
        val view = View(this).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        orientationAnchorView = view
        windowManager?.addView(view, orientationAnchorParams)
        Log.i("LightspeedAccessibility", "Initialized hardware orientation anchor window (TYPE_ACCESSIBILITY_OVERLAY)")
    } catch (e: Exception) {
        Log.w("LightspeedAccessibility", "Failed adding orientation anchor", e)
    }
}

internal fun LightspeedAccessibilityService.updateForcedOrientationInternal(orientation: Int) {
    handler.post {
        val anchor = orientationAnchorView
        val params = orientationAnchorParams
        if (anchor == null || params == null) {
            if (orientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) return@post
            setupOrientationAnchor()
        }
        orientationAnchorParams?.let { p ->
            if (p.screenOrientation != orientation) {
                p.screenOrientation = orientation
                try {
                    windowManager?.updateViewLayout(orientationAnchorView, p)
                    Log.i("LightspeedAccessibility", "Updated hardware orientation anchor: $orientation")
                } catch (e: Exception) {
                    Log.w("LightspeedAccessibility", "Failed updating hardware orientation anchor", e)
                }
            }
        }
    }
}

fun LightspeedAccessibilityService.showBaySleepBlackout() {
    handler.post {
        if (!LightspeedRefuelingActivity.isActive) return@post
        if (!defaultPrefs().getBoolean(LightspeedPreferences.KEY_REFUELING_SLEEP_BLACKOUT, true)) return@post
        lastBaySleepHeartbeat = System.currentTimeMillis()
        if (baySleepBlackoutView != null) return@post

        @Suppress("DEPRECATION")
        val flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val view = View(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }

        baySleepBlackoutParams = params
        baySleepBlackoutView = view

        try {
            windowManager?.addView(view, params)
        } catch (e: Exception) {
            logSwallowed("LightspeedAccessibilityOverlays", "showBaySleepBlackout", e)
        }

        handler.removeCallbacks(baySleepRaiseRunnable)
        handler.postDelayed(baySleepRaiseRunnable, 2000L)
    }
}

fun LightspeedAccessibilityService.hideBaySleepBlackout() {
    handler.post {
        handler.removeCallbacks(baySleepRaiseRunnable)
        baySleepBlackoutView?.let { v ->
            try { windowManager?.removeView(v) } catch (e: Exception) { logSwallowed("LightspeedAccessibilityOverlays", "hideBaySleepBlackout", e) }
        }
        baySleepBlackoutView = null
        baySleepBlackoutParams = null
    }
}

fun LightspeedAccessibilityService.sendBaySleepHeartbeat() {
    handler.post {
        if (!LightspeedRefuelingActivity.isActive) {
            hideBaySleepBlackout()
            return@post
        }
        if (baySleepBlackoutView == null) {
            showBaySleepBlackout()
        } else {
            lastBaySleepHeartbeat = System.currentTimeMillis()
        }
    }
}

internal fun LightspeedAccessibilityService.ensureOverlaysAttached() {
    val wm = windowManager ?: return
    val prefs = defaultPrefs()
    overlayView?.let { v ->
        if (!v.isAttachedToWindow) {
            try {
                wm.addView(v, windowParams)
                v.post { v.updateMetricsDimensions() }
                Log.w("LightspeedAccessibility", "Self-healed detached right overlayView")
            } catch (e: Exception) {
                logSwallowed("LightspeedAccessibilityOverlays", "ensureOverlaysAttached:right", e)
            }
        }
    }
    leftWingOverlayView?.let { v ->
        if (!v.isAttachedToWindow) {
            try {
                wm.addView(v, leftWingWindowParams)
                v.post { v.updateMetricsDimensions() }
                Log.w("LightspeedAccessibility", "Self-healed detached leftWingOverlayView")
            } catch (e: Exception) {
                logSwallowed("LightspeedAccessibilityOverlays", "ensureOverlaysAttached:left", e)
            }
        }
    }
    if (prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)) {
        val sb = statusBarOverlayView
        val st = sensorTouchOverlayView
        if (sb == null || !sb.isAttachedToWindow || st == null || !st.isAttachedToWindow) {
            setupStatusBarOverlay(prefs)
            Log.w("LightspeedAccessibility", "Self-healed detached status bar / sensor overlay")
        }
    }
    notchOverlayView?.let { v ->
        if (!v.isAttachedToWindow) {
            try {
                wm.addView(v, notchWindowParams)
                Log.w("LightspeedAccessibility", "Self-healed detached notchOverlayView")
            } catch (e: Exception) {
                logSwallowed("LightspeedAccessibilityOverlays", "ensureOverlaysAttached:notch", e)
            }
        }
    }
}

