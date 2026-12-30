package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import com.sbf.lightspeed.system.LightspeedHudRenderer

private val tempSensorRect = RectF()
private val tempGesturePath = Path()
private val gestureStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
private val gestureFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
}
private val overlayScreenLoc = IntArray(2)
private var cachedHudAccentArgb: Int = 0
private var cachedHudAccentTintKey: Long = 0L
private var cachedHudAccentAtMs: Long = 0L

private fun resolveCachedHudDynamicAccent(context: android.content.Context): Int {
    val now = SystemClock.elapsedRealtime()
    val tintKey = com.sbf.lightspeed.settings.DeckThemeManager.snapshotFlow.value.effectiveTintArgb
    if (cachedHudAccentArgb != 0 && cachedHudAccentTintKey == tintKey && (now - cachedHudAccentAtMs) < 5_000L) {
        return cachedHudAccentArgb
    }
    val resolved = com.sbf.lightspeed.settings.resolveVibrantDynamicAccentPair(context, tintKey).first
    cachedHudAccentArgb = resolved
    cachedHudAccentTintKey = tintKey
    cachedHudAccentAtMs = now
    return resolved
}

internal fun LightspeedStatusBarOverlay.handleDraw(canvas: Canvas, superCall: () -> Unit) {
    superCall()
    val d = resources.displayMetrics.density
    val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as? android.view.WindowManager
    val activeBounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
        wm.currentWindowMetrics.bounds
    } else null
    val metricsW = activeBounds?.width()?.toFloat() ?: resources.displayMetrics.widthPixels.toFloat()
    val metricsH = activeBounds?.height()?.toFloat() ?: resources.displayMetrics.heightPixels.toFloat()
    val screenW = if (width > 0) width.toFloat() else metricsW
    val screenH = metricsH
    val h = height.toFloat()

    getLocationOnScreen(overlayScreenLoc)
    LightspeedHudRenderer.updateOverlayScreenCoordinates(
        screenX = overlayScreenLoc[0],
        screenY = overlayScreenLoc[1],
        displayWidthPx = screenW.toInt(),
        displayHeightPx = screenH.toInt()
    )

    val orientation = resources.configuration.orientation
    val isLandscape = (screenW > screenH) || (orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)

    val m3Primary = resolveCachedHudDynamicAccent(context)

    // 1. Sensor Debug Area & Transparency Guard
    drawSensorDebugArea(canvas, d, screenW, m3Primary)

    // 2. Horizon Rail Telemetry Line & Micro-Text Renderer
    val streams = collectHorizonStreams(isLandscape)
    if (streams.isNotEmpty()) {
        val layout = computeRailLayout(streams, d, screenW, isLandscape, m3Primary)
        drawHorizonRail(canvas, layout, d, m3Primary)
        drawTelemetryTicker(canvas, layout, d, screenW, h, isLandscape)
    }

    syncMediaFrameScheduling(SystemClock.elapsedRealtime())

    // 3. Hardware Gear Set HUD Navigation & Transient Action HUD Renderer
    drawScrubHud(canvas, d, screenW, m3Primary)
}

// -------------------------------------------------------------------------------------------------
// 1. Sensor Area Sub-Renderer
// -------------------------------------------------------------------------------------------------
internal fun LightspeedStatusBarOverlay.drawSensorDebugArea(
    canvas: Canvas,
    d: Float,
    screenW: Float,
    m3Primary: Int
) {
    val isSensorEnabled = renderCache.isSensorEnabled
    val isExpanded = renderCache.isExpanded
    val isPreview  = renderCache.isPreview
    val isReview = isPreview
    val transparencyPct = renderCache.transparencyPct

    val spanPref = renderCache.spanPref
    val spanPx = if (spanPref >= 1000) screenW else (spanPref * d).coerceIn(50f * d, screenW)
    val sensorOffsetX = renderCache.sensorOffsetX * d
    val thicknessDp = renderCache.thicknessDp
    val sensorHeight = thicknessDp * d
    val sensorOffsetY = (renderCache.sensorOffsetY * d).coerceAtLeast(0f)

    val sensorLeft = (((screenW - spanPx) / 2f) + sensorOffsetX).coerceIn(0f, screenW - spanPx)
    val sensorRight = sensorLeft + spanPx
    val sensorTop = sensorOffsetY
    val topCutout = resolveActiveTopCutoutRect(context)
    val effectiveSensorHeight = computeEffectiveTopSensorHeightPx(
        sensorLeft = sensorLeft,
        spanPx = spanPx,
        sensorTop = sensorTop,
        requestedHeightPx = sensorHeight,
        density = d,
        topCutout = topCutout
    )
    val sensorBottom = sensorTop + effectiveSensorHeight

    if (isReview) {
        debugPaint.style = Paint.Style.FILL
        debugPaint.color = Color.argb(120, Color.red(m3Primary), Color.green(m3Primary), Color.blue(m3Primary))
        tempSensorRect.set(sensorLeft, sensorTop, sensorRight, sensorBottom)
        canvas.drawRoundRect(tempSensorRect, 8f * d, 8f * d, debugPaint)

        debugPaint.style = Paint.Style.STROKE
        debugPaint.strokeWidth = 2f * d
        debugPaint.color = Color.WHITE
        tempSensorRect.set(sensorLeft + 1f * d, sensorTop + 1f * d, sensorRight - 1f * d, sensorBottom - 1f * d)
        canvas.drawRoundRect(tempSensorRect, 8f * d, 8f * d, debugPaint)

        var overlapsCutout = false
        if (topCutout != null && !topCutout.isEmpty) {
            val cLeft = topCutout.left.toFloat()
            val cTop = topCutout.top.toFloat()
            val cRight = topCutout.right.toFloat()
            val cBottom = topCutout.bottom.toFloat()
            overlapsCutout = sensorLeft < cRight && sensorRight > cLeft && sensorTop < cBottom

            // Draw the physical hardware camera cutout dead-zone inside the top edge preview
            debugPaint.style = Paint.Style.FILL
            debugPaint.color = Color.argb(if (overlapsCutout) 190 else 120, 220, 38, 38)
            tempSensorRect.set(cLeft, cTop, cRight, cBottom)
            canvas.drawRoundRect(tempSensorRect, 10f * d, 10f * d, debugPaint)

            debugPaint.style = Paint.Style.STROKE
            debugPaint.strokeWidth = 1.6f * d
            debugPaint.color = Color.argb(235, 254, 202, 202)
            canvas.drawRoundRect(tempSensorRect, 10f * d, 10f * d, debugPaint)
        }

        val labelY = if (overlapsCutout && topCutout != null && (sensorBottom - topCutout.bottom) >= 16f * d) {
            topCutout.bottom.toFloat() + ((sensorBottom - topCutout.bottom.toFloat()) / 2f) + 3.5f * d
        } else {
            sensorTop + (effectiveSensorHeight / 2f) + 3.5f * d
        }
        hudTextPaint.textSize = 10f * d
        hudTextPaint.color = Color.WHITE
        canvas.drawText("✦ SENSOR AREA (TOP EDGE)", sensorLeft + (spanPx / 2f), labelY, hudTextPaint)
    } else if (isSensorEnabled && transparencyPct > 0) {
        val alpha = (transparencyPct * 2.55f).toInt().coerceIn(10, 255)
        debugPaint.style = Paint.Style.FILL
        debugPaint.color = Color.argb((alpha * 0.4f).toInt(), Color.red(m3Primary), Color.green(m3Primary), Color.blue(m3Primary))
        tempSensorRect.set(sensorLeft, sensorTop, sensorRight, sensorTop + 4f * d)
        canvas.drawRoundRect(tempSensorRect, 2f * d, 2f * d, debugPaint)

        debugPaint.color = Color.argb(alpha, Color.red(m3Primary), Color.green(m3Primary), Color.blue(m3Primary))
        tempSensorRect.set(sensorLeft, sensorTop, sensorRight, sensorTop + 2.5f * d)
        canvas.drawRoundRect(tempSensorRect, 1.5f * d, 1.5f * d, debugPaint)
    }
}

// -------------------------------------------------------------------------------------------------
// 4. Scrub / Navigation HUD Sub-Renderer
// -------------------------------------------------------------------------------------------------
internal fun LightspeedStatusBarOverlay.drawScrubHud(
    canvas: Canvas,
    d: Float,
    screenW: Float,
    m3Primary: Int
) {
    val navState = com.sbf.lightspeed.system.LightspeedKeyEngine.currentNavState
    val transientHud = currentTransientHudState
    val isNavActive = navState != null && navState.isActive
    val hasCardHud = isNavActive || transientHud != null
    val hasInwardBar = inwardSwipeStage > 0
    if (!hasCardHud && !hasInwardBar) {
        com.sbf.lightspeed.system.LightspeedHudWindowHost.hide()
        return
    }
    if (!hasCardHud && hasInwardBar) {
        com.sbf.lightspeed.system.LightspeedHudWindowHost.hide()
        val topY = (renderCache.thicknessDp * d) + (8f * d)
        drawContinuumPullBar(canvas, d, screenW, topY, m3Primary, 0f, isFramelessShade = false)
        return
    }

    val activeStyle = if (isNavActive) {
        prefs.getString(
            com.sbf.lightspeed.system.LightspeedPreferences.KEY_HUD_STYLE_DEFAULT,
            com.sbf.lightspeed.system.LightspeedPreferences.DEFAULT_HUD_STYLE
        )
    } else {
        transientHud?.style
    }
    val resolvedColorMode = if (isNavActive) {
        com.sbf.lightspeed.system.LightspeedPreferences.resolveHudColorMode(prefs, actionToken = "system:gear_nav")
    } else {
        transientHud?.colorMode ?: com.sbf.lightspeed.system.LightspeedPreferences.resolveHudColorMode(prefs)
    }
    val useNativeHudWindow = com.sbf.lightspeed.system.LightspeedHudWindowHost.shouldUseNativeWindow(
        context = context,
        style = activeStyle,
        colorMode = resolvedColorMode
    )
    val isFramelessShade = com.sbf.lightspeed.system.LightspeedHudRenderer.isFramelessShadeStyle(activeStyle)

    // Gate Frame-0 rendering while takeScreenshot() is actively capturing (~15-25ms)
    // for screenshot-blurred card HUDs so they never flash unblurred or capture themselves.
    if (!useNativeHudWindow &&
        !isFramelessShade &&
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.isHudCapturing &&
        !com.sbf.lightspeed.settings.CentralCommandBackdropBlur.hasHudBackdrop()
    ) {
        return
    }

    val baseAlpha = if (isNavActive && hudAlpha <= 0f) 1f else if (!isFramelessShade && hudAlpha <= 0f) 1f else hudAlpha
    val cProgress = scrubContinuumProgress.coerceIn(0f, 1f)
    val morphScale = 1f + 0.055f * cProgress
    val morphFade = 1f - 0.45f * ((cProgress - 0.65f).coerceAtLeast(0f) / 0.35f)
    val effectiveAlpha = (baseAlpha * morphFade).coerceIn(0f, 1f)
    if (effectiveAlpha <= 0.01f) {
        if (useNativeHudWindow) com.sbf.lightspeed.system.LightspeedHudWindowHost.hide()
        return
    }

    val topY = (renderCache.thicknessDp * d) + (8f * d)
    val hudCenterY = topY + (72f * d)
    if (useNativeHudWindow) {
        val hudTitle = if (isNavActive && navState != null) "GEAR SET NAV: ${navState.setName}" else (transientHud?.title ?: "")
        val hudValue = if (isNavActive && navState != null) navState.currentLabel else (transientHud?.value ?: "")
        val hudStep = if (isNavActive && navState != null) navState.currentIndex else (transientHud?.stepIndex ?: -1)
        val hudTotal = if (isNavActive && navState != null) navState.totalCount else (transientHud?.totalSteps ?: 0)
        com.sbf.lightspeed.system.LightspeedHudWindowHost.showOrUpdate(
            context = context,
            style = activeStyle ?: com.sbf.lightspeed.system.LightspeedPreferences.DEFAULT_HUD_STYLE,
            title = hudTitle,
            value = hudValue,
            stepIndex = hudStep,
            totalSteps = hudTotal,
            screenW = screenW,
            topY = topY,
            hudCenterY = hudCenterY,
            primaryColor = m3Primary,
            density = d,
            isLeftFlank = false,
            colorMode = resolvedColorMode,
            alpha = effectiveAlpha
        )
        drawContinuumPullBar(canvas, d, screenW, topY, m3Primary, cProgress, isFramelessShade)
        return
    }
    com.sbf.lightspeed.system.LightspeedHudWindowHost.hide()
    val layerAlphaInt = (effectiveAlpha * 255f).toInt().coerceIn(0, 255)
    val saveCount = if (layerAlphaInt < 254) {
        canvas.saveLayerAlpha(0f, 0f, screenW, height.toFloat().coerceAtLeast(260f * d), layerAlphaInt)
    } else {
        canvas.save()
    }
    if (morphScale > 1.001f) {
        canvas.scale(morphScale, morphScale, screenW / 2f, hudCenterY)
    }

    if (isNavActive && navState != null) {
        val hudColorMode = com.sbf.lightspeed.system.LightspeedPreferences.resolveHudColorMode(prefs, actionToken = "system:gear_nav")
        val useCentralTheme = hudColorMode != com.sbf.lightspeed.system.LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
        val gearHudStyle = prefs.getString(
            com.sbf.lightspeed.system.LightspeedPreferences.KEY_HUD_STYLE_DEFAULT,
            com.sbf.lightspeed.system.LightspeedPreferences.DEFAULT_HUD_STYLE
        ) ?: "canopy_droppod"
        LightspeedHudRenderer.renderHud(
            canvas = canvas,
            style = gearHudStyle,
            title = "GEAR SET NAV: ${navState.setName}",
            value = navState.currentLabel,
            stepIndex = navState.currentIndex,
            totalSteps = navState.totalCount,
            centerX = screenW / 2f,
            centerY = hudCenterY,
            topY = topY,
            primaryColor = m3Primary,
            density = d,
            useCentralTheme = useCentralTheme,
            colorMode = hudColorMode
        )
    } else if (transientHud != null) {
        val hudColorMode = transientHud.colorMode
            ?: com.sbf.lightspeed.system.LightspeedPreferences.resolveHudColorMode(prefs)
        val useCentralTheme = hudColorMode != com.sbf.lightspeed.system.LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
        LightspeedHudRenderer.renderHud(
            canvas = canvas,
            style = transientHud.style,
            title = transientHud.title,
            value = transientHud.value,
            stepIndex = transientHud.stepIndex,
            totalSteps = transientHud.totalSteps,
            centerX = screenW / 2f,
            centerY = hudCenterY,
            topY = topY,
            primaryColor = m3Primary,
            density = d,
            useCentralTheme = useCentralTheme,
            colorMode = hudColorMode
        )
    }

    drawContinuumPullBar(canvas, d, screenW, topY, m3Primary, cProgress, isFramelessShade)
    canvas.restoreToCount(saveCount)
}

private fun LightspeedStatusBarOverlay.drawContinuumPullBar(
    canvas: Canvas,
    d: Float,
    screenW: Float,
    topY: Float,
    m3Primary: Int,
    cProgress: Float,
    isFramelessShade: Boolean
) {
    val targetDeck = scrubContinuumTargetDeck
    val stage = inwardSwipeStage
    val hasContinuum = cProgress > 0.12f && targetDeck != null
    if (stage <= 0 && !hasContinuum) return

    val stage1Frac = when {
        stage >= 2 || hasContinuum -> 1f
        stage == 1 -> inwardSwipeProgress.coerceIn(0f, 1f)
        else -> 0f
    }
    val stage2Frac = when {
        hasContinuum -> cProgress.coerceIn(0f, 1f)
        stage >= 2 -> inwardSwipeProgress.coerceIn(0.18f, 1f)
        else -> 0f
    }
    val inStage2 = stage >= 2 || hasContinuum

    // Material 3 tonal progression:
    // Stage 1 (Short Swipe / Close zone): lightest M3 accent tone (system_accent1_200 or soft tinted M3).
    // Stage 2 (Scrub threshold crossed -> Continuum Deck): shifts & brightens into vivid M3 primary/bright tone.
    val m3LightTone = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        try {
            context.resources.getColor(android.R.color.system_accent1_200, context.theme)
        } catch (_: Exception) {
            androidx.core.graphics.ColorUtils.blendARGB(m3Primary, Color.WHITE, 0.58f)
        }
    } else {
        androidx.core.graphics.ColorUtils.blendARGB(m3Primary, Color.WHITE, 0.58f)
    }
    val m3VibrantTone = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        try {
            val a1 = context.resources.getColor(android.R.color.system_accent1_400, context.theme)
            androidx.core.graphics.ColorUtils.blendARGB(a1, Color.WHITE, (0.18f + 0.25f * stage2Frac).coerceIn(0f, 0.45f))
        } catch (_: Exception) {
            androidx.core.graphics.ColorUtils.blendARGB(m3Primary, Color.WHITE, (0.20f + 0.25f * stage2Frac).coerceIn(0f, 0.45f))
        }
    } else {
        androidx.core.graphics.ColorUtils.blendARGB(m3Primary, Color.WHITE, (0.20f + 0.25f * stage2Frac).coerceIn(0f, 0.45f))
    }

    val hasCardHud = currentTransientHudState != null || com.sbf.lightspeed.system.LightspeedKeyEngine.currentNavState?.isActive == true
    val barTop = if (hasCardHud) topY + (108f * d) else topY + (14f * d)
    val customCaption = inwardSwipeCustomCaption
    val isLeftFlank = inwardSwipeFromLeftFlank
    val motif = resolveGestureMotif(customCaption, hasContinuum)
    val activeFrac = if (inStage2) 1f else stage1Frac.coerceIn(0.05f, 1f)
    val centerX = screenW * 0.5f

    val captionY = when (motif) {
        GestureProgressMotif.REBOUND_UTURN -> {
            drawReboundUTurnMotif(canvas, d, centerX, barTop, isLeftFlank, activeFrac, inStage2, m3LightTone, m3VibrantTone)
            barTop + (26f * d)
        }
        GestureProgressMotif.L_TURN_UP,
        GestureProgressMotif.L_TURN_DOWN,
        GestureProgressMotif.UP_TO_INWARD,
        GestureProgressMotif.DOWN_TO_INWARD -> {
            drawCornerTurnMotif(canvas, d, centerX, barTop, isLeftFlank, motif, activeFrac, inStage2, m3LightTone, m3VibrantTone)
            barTop + (28f * d)
        }
        GestureProgressMotif.VERTICAL_REBOUND_DOWN,
        GestureProgressMotif.VERTICAL_REBOUND_UP -> {
            drawVerticalReboundMotif(canvas, d, centerX, barTop, isLeftFlank, motif == GestureProgressMotif.VERTICAL_REBOUND_DOWN, activeFrac, inStage2, m3LightTone, m3VibrantTone)
            barTop + (28f * d)
        }
        GestureProgressMotif.SENSOR_SWEEP_LEFT,
        GestureProgressMotif.SENSOR_SWEEP_RIGHT -> {
            drawDirectionalSweepMotif(canvas, d, centerX, barTop, motif == GestureProgressMotif.SENSOR_SWEEP_RIGHT, activeFrac, inStage2, m3LightTone, m3VibrantTone)
            barTop + (18f * d)
        }
        GestureProgressMotif.LINEAR_SCRUB -> {
            val barW = 160f * d
            val barH = if (inStage2) 5.5f * d else 4.5f * d
            val gapW = 3f * d
            val segW = (barW - gapW) * 0.5f
            val barLeft = (screenW - barW) * 0.5f
            val radius = barH * 0.5f
            val leftSegX = barLeft
            val rightSegX = barLeft + segW + gapW
            // Mirror Stage 1 -> Stage 2 fill direction to match physical inward swipe:
            // Left Deflector fills Left -> Right; Right Deflector fills Right -> Left.
            val seg1Left = if (isLeftFlank) leftSegX else rightSegX
            val seg2Left = if (isLeftFlank) rightSegX else leftSegX

            val trackAlpha = if (inStage2) 115 else 85
            hudFillPaint.color = Color.argb(trackAlpha, Color.red(m3LightTone), Color.green(m3LightTone), Color.blue(m3LightTone))
            tempSensorRect.set(seg1Left, barTop, seg1Left + segW, barTop + barH)
            canvas.drawRoundRect(tempSensorRect, radius, radius, hudFillPaint)

            hudFillPaint.color = Color.argb(
                if (inStage2) 130 else 70,
                Color.red(m3Primary),
                Color.green(m3Primary),
                Color.blue(m3Primary)
            )
            tempSensorRect.set(seg2Left, barTop, seg2Left + segW, barTop + barH)
            canvas.drawRoundRect(tempSensorRect, radius, radius, hudFillPaint)

            if (stage1Frac > 0.01f) {
                val fill1W = (segW * stage1Frac).coerceAtLeast(barH)
                val stage1Color = if (inStage2) {
                    androidx.core.graphics.ColorUtils.blendARGB(m3LightTone, m3VibrantTone, 0.55f)
                } else {
                    m3LightTone
                }
                debugPaint.style = Paint.Style.FILL
                debugPaint.color = Color.argb(if (inStage2) 235 else 210, Color.red(stage1Color), Color.green(stage1Color), Color.blue(stage1Color))
                if (isLeftFlank) {
                    tempSensorRect.set(seg1Left, barTop, seg1Left + fill1W, barTop + barH)
                } else {
                    tempSensorRect.set(seg1Left + segW - fill1W, barTop, seg1Left + segW, barTop + barH)
                }
                canvas.drawRoundRect(tempSensorRect, radius, radius, debugPaint)
            }

            if (stage2Frac > 0.01f) {
                val fill2W = (segW * stage2Frac).coerceAtLeast(barH)
                debugPaint.style = Paint.Style.FILL
                debugPaint.color = Color.argb(248, Color.red(m3VibrantTone), Color.green(m3VibrantTone), Color.blue(m3VibrantTone))
                if (isLeftFlank) {
                    tempSensorRect.set(seg2Left, barTop, seg2Left + fill2W, barTop + barH)
                } else {
                    tempSensorRect.set(seg2Left + segW - fill2W, barTop, seg2Left + segW, barTop + barH)
                }
                canvas.drawRoundRect(tempSensorRect, radius, radius, debugPaint)
            }
            barTop + (16f * d)
        }
    }

    val caption = when {
        !customCaption.isNullOrBlank() -> customCaption
        hasContinuum && targetDeck != null -> "PULL :: $targetDeck DECK"
        inStage2 -> "SCRUB ACTIVE"
        else -> "SWIPE  ·  SCRUB"
    }
    val captionAlpha = if (inStage2) 235 else (150f + 75f * stage1Frac).toInt().coerceIn(120, 225)
    hudTextPaint.textSize = 9.5f * d
    if (isFramelessShade || !hasCardHud) {
        hudTextPaint.style = Paint.Style.STROKE
        hudTextPaint.strokeWidth = 2.8f * d
        hudTextPaint.color = Color.argb(captionAlpha, 0, 0, 0)
        canvas.drawText(caption, centerX, captionY, hudTextPaint)
        hudTextPaint.style = Paint.Style.FILL
    }
    hudTextPaint.color = if (inStage2) {
        Color.argb(captionAlpha, Color.red(m3VibrantTone), Color.green(m3VibrantTone), Color.blue(m3VibrantTone))
    } else {
        Color.argb(captionAlpha, Color.red(m3LightTone), Color.green(m3LightTone), Color.blue(m3LightTone))
    }
    canvas.drawText(caption, centerX, captionY, hudTextPaint)
}

private enum class GestureProgressMotif {
    LINEAR_SCRUB,
    REBOUND_UTURN,
    L_TURN_UP,
    L_TURN_DOWN,
    UP_TO_INWARD,
    DOWN_TO_INWARD,
    VERTICAL_REBOUND_DOWN,
    VERTICAL_REBOUND_UP,
    SENSOR_SWEEP_LEFT,
    SENSOR_SWEEP_RIGHT
}

private fun resolveGestureMotif(caption: String?, hasContinuum: Boolean): GestureProgressMotif {
    if (hasContinuum || caption.isNullOrBlank()) return GestureProgressMotif.LINEAR_SCRUB
    val upper = caption.uppercase()
    return when {
        upper.contains("REBOUND") || upper.contains("-> BACK") -> GestureProgressMotif.REBOUND_UTURN
        upper.contains("INWARD -> UP") -> GestureProgressMotif.L_TURN_UP
        upper.contains("INWARD -> DOWN") -> GestureProgressMotif.L_TURN_DOWN
        upper.contains("UP -> INWARD") -> GestureProgressMotif.UP_TO_INWARD
        upper.contains("DOWN -> INWARD") -> GestureProgressMotif.DOWN_TO_INWARD
        upper.contains("UP -> DOWN") -> GestureProgressMotif.VERTICAL_REBOUND_DOWN
        upper.contains("DOWN -> UP") -> GestureProgressMotif.VERTICAL_REBOUND_UP
        upper.contains("SENSOR") && upper.contains("LEFT") -> GestureProgressMotif.SENSOR_SWEEP_LEFT
        upper.contains("SENSOR") && upper.contains("RIGHT") -> GestureProgressMotif.SENSOR_SWEEP_RIGHT
        else -> GestureProgressMotif.LINEAR_SCRUB
    }
}

private fun drawChevronHead(canvas: Canvas, tipX: Float, tipY: Float, dirX: Float, dirY: Float, sizePx: Float, color: Int, strokeW: Float) {
    val px = -dirY
    val py = dirX
    gestureStrokePaint.strokeWidth = strokeW
    gestureStrokePaint.color = color
    tempGesturePath.reset()
    tempGesturePath.moveTo(tipX - dirX * sizePx + px * sizePx * 0.72f, tipY - dirY * sizePx + py * sizePx * 0.72f)
    tempGesturePath.lineTo(tipX, tipY)
    tempGesturePath.lineTo(tipX - dirX * sizePx - px * sizePx * 0.72f, tipY - dirY * sizePx - py * sizePx * 0.72f)
    canvas.drawPath(tempGesturePath, gestureStrokePaint)
}

/** U-Turn Boomerang Track: mirrors horizontally for Left Deflector (→ then ←) vs Right Deflector (← then →). */
private fun drawReboundUTurnMotif(
    canvas: Canvas,
    d: Float,
    centerX: Float,
    topY: Float,
    isLeftFlank: Boolean,
    frac: Float,
    locked: Boolean,
    lightTone: Int,
    vibrantTone: Int
) {
    val halfW = 36f * d
    val leftX = centerX - halfW
    val rightX = centerX + halfW
    val upperY = topY + 2f * d
    val lowerY = topY + 13f * d
    val arcR = (lowerY - upperY) * 0.5f

    val activeColor = Color.argb(if (locked) 250 else 225, Color.red(vibrantTone), Color.green(vibrantTone), Color.blue(vibrantTone))
    val doneColor = Color.argb(200, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    val trackColor = Color.argb(90, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))

    if (isLeftFlank) {
        // Left flank: forward top leg left -> right, U-bend on RIGHT, return bottom leg right -> left
        tempSensorRect.set(rightX - arcR * 2f, upperY, rightX, lowerY)

        gestureStrokePaint.strokeWidth = 3.2f * d
        gestureStrokePaint.color = trackColor
        tempGesturePath.reset()
        tempGesturePath.moveTo(leftX, upperY)
        tempGesturePath.lineTo(rightX - arcR, upperY)
        tempGesturePath.arcTo(tempSensorRect, -90f, 180f, false)
        tempGesturePath.lineTo(leftX, lowerY)
        canvas.drawPath(tempGesturePath, gestureStrokePaint)

        gestureStrokePaint.strokeWidth = 3.4f * d
        gestureStrokePaint.color = doneColor
        tempGesturePath.reset()
        tempGesturePath.moveTo(leftX, upperY)
        tempGesturePath.lineTo(rightX - arcR, upperY)
        tempGesturePath.arcTo(tempSensorRect, -90f, 180f, false)
        canvas.drawPath(tempGesturePath, gestureStrokePaint)

        val returnSpan = (rightX - arcR) - leftX
        val tipX = (rightX - arcR) - (returnSpan * frac.coerceIn(0.08f, 1f))
        gestureStrokePaint.strokeWidth = if (locked) 4.4f * d else 3.8f * d
        gestureStrokePaint.color = activeColor
        canvas.drawLine(rightX - arcR, lowerY, tipX, lowerY, gestureStrokePaint)
        drawChevronHead(canvas, tipX, lowerY, -1f, 0f, 4.5f * d, activeColor, if (locked) 3.4f * d else 3.0f * d)
    } else {
        // Right flank: forward top leg right -> left, U-bend on LEFT, return bottom leg left -> right
        tempSensorRect.set(leftX, upperY, leftX + arcR * 2f, lowerY)

        gestureStrokePaint.strokeWidth = 3.2f * d
        gestureStrokePaint.color = trackColor
        tempGesturePath.reset()
        tempGesturePath.moveTo(rightX, upperY)
        tempGesturePath.lineTo(leftX + arcR, upperY)
        tempGesturePath.arcTo(tempSensorRect, -90f, -180f, false)
        tempGesturePath.lineTo(rightX, lowerY)
        canvas.drawPath(tempGesturePath, gestureStrokePaint)

        gestureStrokePaint.strokeWidth = 3.4f * d
        gestureStrokePaint.color = doneColor
        tempGesturePath.reset()
        tempGesturePath.moveTo(rightX, upperY)
        tempGesturePath.lineTo(leftX + arcR, upperY)
        tempGesturePath.arcTo(tempSensorRect, -90f, -180f, false)
        canvas.drawPath(tempGesturePath, gestureStrokePaint)

        val returnSpan = rightX - (leftX + arcR)
        val tipX = (leftX + arcR) + (returnSpan * frac.coerceIn(0.08f, 1f))
        gestureStrokePaint.strokeWidth = if (locked) 4.4f * d else 3.8f * d
        gestureStrokePaint.color = activeColor
        canvas.drawLine(leftX + arcR, lowerY, tipX, lowerY, gestureStrokePaint)
        drawChevronHead(canvas, tipX, lowerY, 1f, 0f, 4.5f * d, activeColor, if (locked) 3.4f * d else 3.0f * d)
    }
}

/** 90° L-Corner Elbow Track mirrored accurately for Left vs Right Deflector inward direction. */
private fun drawCornerTurnMotif(
    canvas: Canvas,
    d: Float,
    centerX: Float,
    topY: Float,
    isLeftFlank: Boolean,
    motif: GestureProgressMotif,
    frac: Float,
    locked: Boolean,
    lightTone: Int,
    vibrantTone: Int
) {
    val segH = 34f * d
    val segV = 15f * d
    val activeColor = Color.argb(if (locked) 250 else 225, Color.red(vibrantTone), Color.green(vibrantTone), Color.blue(vibrantTone))
    val doneColor = Color.argb(195, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    val trackColor = Color.argb(85, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))

    val inwardDir = if (isLeftFlank) 1f else -1f
    val edgeX = centerX - inwardDir * (segH * 0.50f)
    val innerX = centerX + inwardDir * (segH * 0.50f)

    val startX: Float
    val startY: Float
    val cornerX: Float
    val cornerY: Float
    val endX: Float
    val endY: Float
    val dirX: Float
    val dirY: Float

    when (motif) {
        GestureProgressMotif.L_TURN_UP -> {
            startX = edgeX; startY = topY + segV
            cornerX = innerX; cornerY = topY + segV
            endX = innerX; endY = topY
            dirX = 0f; dirY = -1f
        }
        GestureProgressMotif.L_TURN_DOWN -> {
            startX = edgeX; startY = topY
            cornerX = innerX; cornerY = topY
            endX = innerX; endY = topY + segV
            dirX = 0f; dirY = 1f
        }
        GestureProgressMotif.UP_TO_INWARD -> {
            startX = edgeX; startY = topY + segV
            cornerX = edgeX; cornerY = topY
            endX = innerX; endY = topY
            dirX = inwardDir; dirY = 0f
        }
        else -> { // DOWN_TO_INWARD
            startX = edgeX; startY = topY
            cornerX = edgeX; cornerY = topY + segV
            endX = innerX; endY = topY + segV
            dirX = inwardDir; dirY = 0f
        }
    }

    // Track
    gestureStrokePaint.strokeWidth = 3.2f * d
    gestureStrokePaint.color = trackColor
    tempGesturePath.reset()
    tempGesturePath.moveTo(startX, startY)
    tempGesturePath.lineTo(cornerX, cornerY)
    tempGesturePath.lineTo(endX, endY)
    canvas.drawPath(tempGesturePath, gestureStrokePaint)

    // Completed first leg
    gestureStrokePaint.strokeWidth = 3.5f * d
    gestureStrokePaint.color = doneColor
    canvas.drawLine(startX, startY, cornerX, cornerY, gestureStrokePaint)

    // Active second leg filling from corner toward arrow tip
    val f = frac.coerceIn(0.10f, 1f)
    val tipX = cornerX + (endX - cornerX) * f
    val tipY = cornerY + (endY - cornerY) * f
    gestureStrokePaint.strokeWidth = if (locked) 4.4f * d else 3.8f * d
    gestureStrokePaint.color = activeColor
    canvas.drawLine(cornerX, cornerY, tipX, tipY, gestureStrokePaint)
    drawChevronHead(canvas, tipX, tipY, dirX, dirY, 4.5f * d, activeColor, if (locked) 3.4f * d else 3.0f * d)
}

/** Twin Vertical Rebound Rails mirrored for Left vs Right Deflector edge placement. */
private fun drawVerticalReboundMotif(
    canvas: Canvas,
    d: Float,
    centerX: Float,
    topY: Float,
    isLeftFlank: Boolean,
    returnDown: Boolean,
    frac: Float,
    locked: Boolean,
    lightTone: Int,
    vibrantTone: Int
) {
    val railH = 16f * d
    val sep = 9f * d
    val firstX = if (isLeftFlank) centerX - sep * 0.5f else centerX + sep * 0.5f
    val returnX = if (isLeftFlank) centerX + sep * 0.5f else centerX - sep * 0.5f
    val botY = topY + railH

    // Completed first leg
    gestureStrokePaint.strokeWidth = 3.4f * d
    gestureStrokePaint.color = Color.argb(195, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    canvas.drawLine(firstX, topY, firstX, botY, gestureStrokePaint)

    // Return rail track
    gestureStrokePaint.strokeWidth = 3.2f * d
    gestureStrokePaint.color = Color.argb(85, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    canvas.drawLine(returnX, topY, returnX, botY, gestureStrokePaint)

    // Active return sweep + arrowhead
    val activeColor = Color.argb(if (locked) 250 else 225, Color.red(vibrantTone), Color.green(vibrantTone), Color.blue(vibrantTone))
    val f = frac.coerceIn(0.12f, 1f)
    val startY = if (returnDown) topY else botY
    val tipY = if (returnDown) topY + railH * f else botY - railH * f
    gestureStrokePaint.strokeWidth = if (locked) 4.4f * d else 3.8f * d
    gestureStrokePaint.color = activeColor
    canvas.drawLine(returnX, startY, returnX, tipY, gestureStrokePaint)
    drawChevronHead(canvas, returnX, tipY, 0f, if (returnDown) 1f else -1f, 4.2f * d, activeColor, if (locked) 3.3f * d else 2.9f * d)
}

/** Center-Origin Directional Sweep Beam for Top/Bottom Sensor Area Left/Right swipes. */
private fun drawDirectionalSweepMotif(
    canvas: Canvas,
    d: Float,
    centerX: Float,
    topY: Float,
    sweepRight: Boolean,
    frac: Float,
    locked: Boolean,
    lightTone: Int,
    vibrantTone: Int
) {
    val halfW = 64f * d
    val y = topY + 3f * d
    val dir = if (sweepRight) 1f else -1f

    // Subtle full horizontal guide track
    gestureStrokePaint.strokeWidth = 3.2f * d
    gestureStrokePaint.color = Color.argb(80, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    canvas.drawLine(centerX - halfW, y, centerX + halfW, y, gestureStrokePaint)

    // Center origin dot
    gestureFillPaint.color = Color.argb(230, Color.red(lightTone), Color.green(lightTone), Color.blue(lightTone))
    canvas.drawCircle(centerX, y, 3.0f * d, gestureFillPaint)

    // Active directional sweep beam + chevron tip
    val tipX = centerX + dir * (halfW * frac.coerceIn(0.12f, 1f))
    val activeColor = Color.argb(if (locked) 250 else 225, Color.red(vibrantTone), Color.green(vibrantTone), Color.blue(vibrantTone))
    gestureStrokePaint.strokeWidth = if (locked) 4.6f * d else 3.8f * d
    gestureStrokePaint.color = activeColor
    canvas.drawLine(centerX, y, tipX, y, gestureStrokePaint)
    drawChevronHead(canvas, tipX, y, dir, 0f, 4.5f * d, activeColor, if (locked) 3.4f * d else 3.0f * d)
}
