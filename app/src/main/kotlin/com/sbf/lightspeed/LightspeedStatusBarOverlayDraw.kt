package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import com.sbf.lightspeed.system.LightspeedHudRenderer

private val tempSensorRect = RectF()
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

    val sensorLeft = ((screenW - spanPx) / 2f) + sensorOffsetX
    val sensorRight = sensorLeft + spanPx
    val sensorTop = sensorOffsetY
    val sensorBottom = sensorTop + sensorHeight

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

        hudTextPaint.textSize = 10f * d
        hudTextPaint.color = Color.WHITE
        canvas.drawText("✦ SENSOR AREA (TOP EDGE)", sensorLeft + (spanPx / 2f), sensorTop + (sensorHeight / 2f) + 3.5f * d, hudTextPaint)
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

    val barW = 160f * d
    val barH = if (inStage2) 5.5f * d else 4.5f * d
    val gapW = 3f * d
    val segW = (barW - gapW) * 0.5f
    val barLeft = (screenW - barW) * 0.5f
    val hasCardHud = currentTransientHudState != null || com.sbf.lightspeed.system.LightspeedKeyEngine.currentNavState?.isActive == true
    val barTop = if (hasCardHud) topY + (108f * d) else topY + (14f * d)
    val radius = barH * 0.5f

    // Track segments (Stage 1 left half + Stage 2 right half separated by clear threshold notch)
    val trackAlpha = if (inStage2) 115 else 85
    hudFillPaint.color = Color.argb(trackAlpha, Color.red(m3LightTone), Color.green(m3LightTone), Color.blue(m3LightTone))
    tempSensorRect.set(barLeft, barTop, barLeft + segW, barTop + barH)
    canvas.drawRoundRect(tempSensorRect, radius, radius, hudFillPaint)

    val seg2Left = barLeft + segW + gapW
    hudFillPaint.color = Color.argb(
        if (inStage2) 130 else 70,
        Color.red(m3Primary),
        Color.green(m3Primary),
        Color.blue(m3Primary)
    )
    tempSensorRect.set(seg2Left, barTop, seg2Left + segW, barTop + barH)
    canvas.drawRoundRect(tempSensorRect, radius, radius, hudFillPaint)

    // Stage 1 Fill (lightest M3 tone; shifts slightly brighter once Stage 2 locks in)
    if (stage1Frac > 0.01f) {
        val fill1W = (segW * stage1Frac).coerceAtLeast(barH)
        val stage1Color = if (inStage2) {
            androidx.core.graphics.ColorUtils.blendARGB(m3LightTone, m3VibrantTone, 0.55f)
        } else {
            m3LightTone
        }
        debugPaint.style = Paint.Style.FILL
        debugPaint.color = Color.argb(if (inStage2) 235 else 210, Color.red(stage1Color), Color.green(stage1Color), Color.blue(stage1Color))
        tempSensorRect.set(barLeft, barTop, barLeft + fill1W, barTop + barH)
        canvas.drawRoundRect(tempSensorRect, radius, radius, debugPaint)
    }

    // Stage 2 Fill (vibrant brightened M3 accent signaling Scrub threshold crossed)
    if (stage2Frac > 0.01f) {
        val fill2W = (segW * stage2Frac).coerceAtLeast(barH)
        debugPaint.style = Paint.Style.FILL
        debugPaint.color = Color.argb(248, Color.red(m3VibrantTone), Color.green(m3VibrantTone), Color.blue(m3VibrantTone))
        tempSensorRect.set(seg2Left, barTop, seg2Left + fill2W, barTop + barH)
        canvas.drawRoundRect(tempSensorRect, radius, radius, debugPaint)
    }

    val customCaption = inwardSwipeCustomCaption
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
        canvas.drawText(caption, screenW * 0.5f, barTop + (16f * d), hudTextPaint)
        hudTextPaint.style = Paint.Style.FILL
    }
    hudTextPaint.color = if (inStage2) {
        Color.argb(captionAlpha, Color.red(m3VibrantTone), Color.green(m3VibrantTone), Color.blue(m3VibrantTone))
    } else {
        Color.argb(captionAlpha, Color.red(m3LightTone), Color.green(m3LightTone), Color.blue(m3LightTone))
    }
    canvas.drawText(caption, screenW * 0.5f, barTop + (16f * d), hudTextPaint)
}
