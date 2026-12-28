package com.sbf.lightspeed.system

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * Material 3 Expressive Prism HUD Engine for Lightspeed Cockpit & Overlays.
 * Upgraded with the 12-theme optical glass engine for tactile scrubbing telemetry.
 */
object LightspeedHudRenderer {

    private val glassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glassRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val gaugeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gaugeEmptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gaugeEmptyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val chamferedPath = Path()
    private val circleClipPath = Path()
    private val backdropDstRect = RectF()
    private val backdropBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val canopyCardRect = RectF()

    fun isFramelessShadeStyle(style: String?): Boolean =
        LightspeedPreferences.isFramelessShadeStyle(style)

    @Volatile
    private var overlayScreenX: Int = 0
    @Volatile
    private var overlayScreenY: Int = 0
    @Volatile
    private var overlayDisplayWidthPx: Int = 0
    @Volatile
    private var overlayDisplayHeightPx: Int = 0

    fun updateOverlayScreenCoordinates(
        screenX: Int,
        screenY: Int,
        displayWidthPx: Int,
        displayHeightPx: Int
    ) {
        overlayScreenX = screenX
        overlayScreenY = screenY
        overlayDisplayWidthPx = displayWidthPx
        overlayDisplayHeightPx = displayHeightPx
    }
    private val segRect = RectF()
    private val gaugeTrackRect = RectF()
    private val gaugeFillRect = RectF()

    private var cardGlassKey: Long = Long.MIN_VALUE
    private var cardGlassShader: LinearGradient? = null
    private var cardSheenKey: Long = Long.MIN_VALUE
    private var cardSheenShader: LinearGradient? = null
    private var cardRimKey: Long = Long.MIN_VALUE
    private var cardRimShader: LinearGradient? = null
    private var cardSpecKey: Long = Long.MIN_VALUE
    private var cardSpecShader: LinearGradient? = null

    private inline fun Paint.withShader(tempShader: Shader?, block: (Paint) -> Unit) {
        val prev = this.shader
        this.shader = tempShader
        try { block(this) } finally { this.shader = prev }
    }

    private fun gradKey4f(x0: Float, y0: Float, x1: Float, y1: Float, color: Int): Long =
        (x0.toBits().toLong() xor (x1.toBits().toLong() shl 16)) xor
        (y0.toBits().toLong() xor (y1.toBits().toLong() shl 16)) xor color.toLong()

    private fun createChamferedPath(rect: RectF, chamfer: Float): Path {
        chamferedPath.rewind()
        chamferedPath.moveTo(rect.left + chamfer, rect.top)
        chamferedPath.lineTo(rect.right - chamfer, rect.top)
        chamferedPath.lineTo(rect.right, rect.top + chamfer)
        chamferedPath.lineTo(rect.right, rect.bottom - chamfer)
        chamferedPath.lineTo(rect.right - chamfer, rect.bottom)
        chamferedPath.lineTo(rect.left + chamfer, rect.bottom)
        chamferedPath.lineTo(rect.left, rect.bottom - chamfer)
        chamferedPath.lineTo(rect.left, rect.top + chamfer)
        chamferedPath.close()
        return chamferedPath
    }

    private fun resetSharedPaints() {
        glassFillPaint.shader = null
        glassRimPaint.shader = null
        glowPaint.shader = null
        specularPaint.shader = null
        gaugeFillPaint.shader = null
        gaugeEmptyPaint.shader = null
        gaugeEmptyStrokePaint.shader = null
    }

    /**
     * Draws the active 12-theme Backdrop Blur Engine layer (100% opaque blurred screenshot slice)
     * mapped to real screen coordinates and clipped strictly inside the HUD card path or circle,
     * before translucent 12-Theme glass tint fills.
     */
    internal fun drawHudBackdropLayer(
        canvas: Canvas,
        clipPath: Path?,
        circleCx: Float,
        circleCy: Float,
        circleR: Float,
        spec: HudThemeSpec
    ) {
        if (!spec.isCentralTheme) return
        val mode = com.sbf.lightspeed.settings.BackdropBlurModeManager.modeFlow.value
        if (mode == com.sbf.lightspeed.settings.BackdropBlurMode.NATIVE) return
        if (com.sbf.lightspeed.settings.CentralCommandActivity.isCrossWindowBlurActive &&
            mode != com.sbf.lightspeed.settings.BackdropBlurMode.SCREENSHOT
        ) return
        val effectiveBlurPx = spec.blurRadiusPx
        if (effectiveBlurPx <= 0f) return

        val bmp = com.sbf.lightspeed.settings.CentralCommandBackdropBlur.getBlurredCanvasBitmap(effectiveBlurPx) ?: return
        val targetPath = clipPath ?: circleClipPath.apply {
            rewind()
            addCircle(circleCx, circleCy, circleR, Path.Direction.CW)
        }
        val fullW = com.sbf.lightspeed.settings.CentralCommandBackdropBlur.capturedDisplayWidthPx
            .takeIf { it > 0 }?.toFloat()
            ?: overlayDisplayWidthPx.takeIf { it > 0 }?.toFloat()
            ?: canvas.width.toFloat().coerceAtLeast(1f)
        val fullH = com.sbf.lightspeed.settings.CentralCommandBackdropBlur.capturedDisplayHeightPx
            .takeIf { it > 0 }?.toFloat()
            ?: overlayDisplayHeightPx.takeIf { it > 0 }?.toFloat()
            ?: (fullW * (bmp.height.toFloat() / bmp.width.coerceAtLeast(1).toFloat()))

        val offX = -overlayScreenX.toFloat()
        val offY = -overlayScreenY.toFloat()
        backdropDstRect.set(offX, offY, offX + fullW, offY + fullH)
        backdropBitmapPaint.alpha = 255

        canvas.save()
        canvas.clipPath(targetPath)
        canvas.drawBitmap(bmp, null, backdropDstRect, backdropBitmapPaint)
        canvas.restore()
    }

    fun drawGlassCard(
        canvas: Canvas,
        rect: RectF,
        chamfer: Float,
        primaryColor: Int,
        d: Float,
        withSpecularShimmer: Boolean = true,
        rimWidth: Float = 1.4f,
        useCentralTheme: Boolean = true,
        colorMode: String = if (useCentralTheme) LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12 else LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
    ): Path {
        val spec = LightspeedHudThemeHelper.resolveSpec(useCentralTheme, primaryColor, d, colorMode)
        val finalChamfer = if (spec.isCentralTheme) spec.cornerRadiusPx else chamfer
        val path = createChamferedPath(rect, finalChamfer)

        // Outer Glow (Central Command Engine)
        if (spec.glowStrength > 0.05f) {
            val glowColor = spec.glowColor
            glowPaint.color = Color.argb(
                (spec.glowStrength * 120).toInt().coerceIn(0, 255),
                Color.red(glowColor),
                Color.green(glowColor),
                Color.blue(glowColor)
            )
            glowPaint.strokeWidth = spec.borderWidthPx * (1.5f + spec.glowStrength * 1.5f)
            canvas.drawPath(path, glowPaint)
        }

        val pR = Color.red(spec.panelColor)
        val pG = Color.green(spec.panelColor)
        val pB = Color.blue(spec.panelColor)
        val tR = Color.red(spec.tintColor)
        val tG = Color.green(spec.tintColor)
        val tB = Color.blue(spec.tintColor)
        val pA = if (spec.isCentralTheme) {
            (spec.panelAlpha * 255).toInt().coerceIn(38, 250)
        } else {
            (spec.panelAlpha * 255).toInt().coerceIn(210, 245)
        }

        // 0. Clipped Screenshot / Shader Backdrop Blur Layer
        drawHudBackdropLayer(canvas, path, 0f, 0f, 0f, spec)

        // 1. Frosted Glass Backplane (single optical gradient pass so alpha never double-compounds)
        val glassKey = gradKey4f(rect.left, rect.top, rect.left, rect.bottom, spec.panelColor) xor spec.tintColor.toLong() xor pA.toLong()
        if (glassKey != cardGlassKey) {
            cardGlassShader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                intArrayOf(
                    Color.argb(pA, (pR + tR * 0.12f).toInt().coerceIn(0, 255), (pG + tG * 0.12f).toInt().coerceIn(0, 255), (pB + tB * 0.12f).toInt().coerceIn(0, 255)),
                    Color.argb((pA * 1.05f).toInt().coerceIn(0, 255), pR, pG, pB)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            cardGlassKey = glassKey
        }
        glassFillPaint.withShader(cardGlassShader) { p ->
            canvas.drawPath(path, p)
        }

        // 1b. Subtle frosted luminance veil when backdrop blur is active so glass separates cleanly over OLED dark-mode apps
        if (spec.isCentralTheme && spec.blurRadiusPx > 0f) {
            val sheenKey = gradKey4f(rect.left, rect.top, rect.left, rect.bottom, 0x00FFFFFF)
            if (sheenKey != cardSheenKey) {
                cardSheenShader = LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    intArrayOf(
                        Color.argb(26, 255, 255, 255),
                        Color.argb(8, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                cardSheenKey = sheenKey
            }
            glassFillPaint.withShader(cardSheenShader) { p ->
                canvas.drawPath(path, p)
            }
        }

        // 2. Refractive Rim
        val bColor = spec.borderColor
        val rimKey = gradKey4f(rect.left, rect.top, rect.right, rect.bottom, bColor) xor spec.tintColor.toLong()
        if (rimKey != cardRimKey) {
            val bA = Color.alpha(bColor).coerceAtLeast(135)
            cardRimShader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    Color.argb(165, 255, 255, 255),
                    Color.argb(bA, Color.red(bColor), Color.green(bColor), Color.blue(bColor)),
                    Color.argb(55, 255, 255, 255),
                    Color.argb(bA, tR, tG, tB)
                ),
                floatArrayOf(0f, 0.35f, 0.7f, 1f),
                Shader.TileMode.CLAMP
            )
            cardRimKey = rimKey
        }
        glassRimPaint.strokeWidth = (if (useCentralTheme) spec.borderWidthPx else (rimWidth * d)).coerceAtLeast(1.0f * d)
        glassRimPaint.withShader(cardRimShader) { p ->
            canvas.drawPath(path, p)
        }

        // 3. Specular Shimmer across top chamfer
        if (withSpecularShimmer) {
            val specKey = gradKey4f(rect.left + finalChamfer, rect.top, rect.right - finalChamfer, rect.top, 0xFFFFFF)
            if (specKey != cardSpecKey) {
                cardSpecShader = LinearGradient(
                    rect.left + finalChamfer, rect.top, rect.right - finalChamfer, rect.top,
                    intArrayOf(
                        Color.argb(10, 255, 255, 255),
                        Color.argb((spec.highlightStrength * 220).toInt().coerceIn(0, 255), 255, 255, 255),
                        Color.argb(10, 255, 255, 255)
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                cardSpecKey = specKey
            }
            specularPaint.strokeWidth = 1.6f * d
            specularPaint.withShader(cardSpecShader) { p ->
                canvas.drawLine(rect.left + finalChamfer, rect.top + 0.8f * d, rect.right - finalChamfer, rect.top + 0.8f * d, p)
            }
        }
        return path
    }

    fun renderHud(
        canvas: Canvas,
        style: String,
        title: String,
        value: String,
        stepIndex: Int,
        totalSteps: Int,
        centerX: Float,
        centerY: Float,
        topY: Float,
        primaryColor: Int,
        density: Float,
        isLeftFlank: Boolean = false,
        useCentralTheme: Boolean = true,
        colorMode: String = if (useCentralTheme) LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12 else LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
    ) {
        headerTextPaint.textAlign = Paint.Align.CENTER
        valueTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.textAlign = Paint.Align.CENTER

        val effectiveStyle = if (style == "signature_auto") {
            val lower = title.lowercase()
            when {
                lower.contains("volume") || lower.contains("sonic") || lower.contains("audio") -> "signature_sonic_shade"
                lower.contains("bright") || lower.contains("lux") || lower.contains("dim") || lower.contains("tint") -> "signature_solar_shade"
                lower.contains("timeout") || lower.contains("sleep") || lower.contains("chrono") -> "signature_chrono_shade"
                lower.contains("gravity") || lower.contains("rotat") || lower.contains("orient") -> "signature_gravity_shade"
                lower.contains("media") || lower.contains("track") -> "signature_media_shade"
                else -> "signature_thruster_shade"
            }
        } else style

        when (effectiveStyle) {
            "modern_symbol_pill" -> LightspeedHudModernRenderer.drawModernSymbolPill(
                canvas, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
            "modern_floating_orb" -> LightspeedHudModernRenderer.drawModernFloatingOrb(
                canvas, title, value, stepIndex, totalSteps, centerX, centerY, primaryColor, density, useCentralTheme, colorMode
            )
            "modern_slim_slider" -> LightspeedHudModernRenderer.drawModernSlimSlider(
                canvas, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
            "signature_sonic_eq",
            "signature_solar_lux",
            "signature_chrono_dial",
            "signature_kinetic_thruster",
            "signature_gravity_gyro" -> LightspeedHudSignatureRenderer.drawActionSignatureHud(
                canvas, effectiveStyle, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
            "signature_sonic_shade",
            "signature_solar_shade",
            "signature_chrono_shade",
            "signature_thruster_shade",
            "signature_media_shade",
            "signature_gravity_shade" -> LightspeedHudShadeRenderer.drawActionShadeSignatureHud(
                canvas, effectiveStyle, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
            "cockpit_reticle" -> LightspeedHudReticleRenderer.drawCockpitReticle(
                canvas, title, value, stepIndex, totalSteps, centerX, centerY, primaryColor, density, useCentralTheme, colorMode
            )
            "edge_blade" -> LightspeedHudBladeRenderer.drawEdgeBlade(
                canvas, title, value, stepIndex, totalSteps, centerX, centerY, primaryColor, density, isLeftFlank, useCentralTheme, colorMode
            )
            "quantum_horizon" -> LightspeedHudHorizonRenderer.drawQuantumHorizon(
                canvas, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
            "tachyon_dial" -> LightspeedHudDialRenderer.drawTachyonDial(
                canvas, title, value, stepIndex, totalSteps, centerX, centerY, primaryColor, density, useCentralTheme, colorMode
            )
            else -> drawCanopyDropPod(
                canvas, title, value, stepIndex, totalSteps, centerX, topY, primaryColor, density, useCentralTheme, colorMode
            )
        }
    }

    fun drawCanopyDropPod(
        canvas: Canvas,
        title: String,
        value: String,
        stepIndex: Int,
        totalSteps: Int,
        cx: Float,
        topY: Float,
        primaryColor: Int,
        d: Float,
        useCentralTheme: Boolean = true,
        colorMode: String = if (useCentralTheme) LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12 else LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
    ) {
        val spec = LightspeedHudThemeHelper.resolveSpec(useCentralTheme, primaryColor, d, colorMode)
        val hasGauge = totalSteps > 0 && stepIndex >= 0
        val cardW = 316f * d
        val cardH = if (hasGauge) 86f * d else 64f * d
        val chamfer = 10f * d
        canopyCardRect.set(cx - cardW / 2f, topY, cx + cardW / 2f, topY + cardH)
        val rect = canopyCardRect
        resetSharedPaints()
        drawGlassCard(canvas, rect, chamfer, primaryColor, d, withSpecularShimmer = true, useCentralTheme = useCentralTheme, colorMode = colorMode)

        val tR = Color.red(spec.tintColor)
        val tG = Color.green(spec.tintColor)
        val tB = Color.blue(spec.tintColor)

        // 4. Header Telemetry
        headerTextPaint.color = spec.tintColor
        headerTextPaint.textSize = 10.5f * d
        headerTextPaint.textAlign = Paint.Align.CENTER
        val maxTitleW = cardW - (36f * d)
        val safeTitle = if (headerTextPaint.measureText("✦ $title") > maxTitleW) {
            var t = title
            while (t.isNotEmpty() && headerTextPaint.measureText("✦ $t…") > maxTitleW) {
                t = t.dropLast(1)
            }
            "✦ $t…"
        } else {
            "✦ $title"
        }
        canvas.drawText(safeTitle, cx, topY + (18f * d), headerTextPaint)

        // 5. Value Readout (auto-scale down cleanly for long portrait labels like Synthetic Gravity)
        val displayVal = "[ $value ]"
        val maxValW = cardW - (28f * d)
        LightspeedHudModernRenderer.fitTextSizeToWidth(displayVal, valueTextPaint, 19f * d, 11f * d, maxValW)
        valueTextPaint.textAlign = Paint.Align.CENTER
        val safeVal = LightspeedHudModernRenderer.ellipsizeText(displayVal, valueTextPaint, maxValW)
        canvas.drawText(safeVal, cx, topY + (41f * d), valueTextPaint)

        // 6. Gauge
        if (hasGauge) {
            val maxGaugeW = cardW - (36f * d)
            val gaugeY = topY + (52f * d)

            if (totalSteps <= 16) {
                val segGap = (4.5f * d).coerceAtMost(maxGaugeW / (totalSteps * 3f))
                val segW = ((maxGaugeW - ((totalSteps - 1) * segGap)) / totalSteps).coerceIn(4f * d, 26f * d)
                val totalGaugeW = (totalSteps * segW) + ((totalSteps - 1) * segGap)
                val startX = cx - (totalGaugeW / 2f)
                val segH = 5.5f * d

                gaugeEmptyPaint.color = Color.argb(35, 255, 255, 255)
                gaugeEmptyStrokePaint.strokeWidth = 1f * d
                gaugeEmptyStrokePaint.color = Color.argb(45, 255, 255, 255)

                for (i in 0 until totalSteps) {
                    val segLeft = startX + (i * (segW + segGap))
                    segRect.set(segLeft, gaugeY, segLeft + segW, gaugeY + segH)
                    if (i <= stepIndex) {
                        val isPeak = (i == stepIndex)
                        gaugeFillPaint.color = if (isPeak) spec.tintColor else Color.argb(195, tR, tG, tB)
                        canvas.drawRoundRect(segRect, 2.5f * d, 2.5f * d, gaugeFillPaint)
                    } else {
                        canvas.drawRoundRect(segRect, 2.5f * d, 2.5f * d, gaugeEmptyPaint)
                        canvas.drawRoundRect(segRect, 2.5f * d, 2.5f * d, gaugeEmptyStrokePaint)
                    }
                }
            } else {
                val trackH = 6f * d
                gaugeTrackRect.set(cx - maxGaugeW / 2f, gaugeY, cx + maxGaugeW / 2f, gaugeY + trackH)
                gaugeEmptyPaint.color = Color.argb(35, 255, 255, 255)
                canvas.drawRoundRect(gaugeTrackRect, 3f * d, 3f * d, gaugeEmptyPaint)

                val fraction = (stepIndex.toFloat() / (totalSteps - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                val fillW = maxGaugeW * fraction
                if (fillW > 0f) {
                    gaugeFillRect.set(cx - maxGaugeW / 2f, gaugeY, (cx - maxGaugeW / 2f) + fillW, gaugeY + trackH)
                    gaugeFillPaint.color = spec.tintColor
                    canvas.drawRoundRect(gaugeFillRect, 3f * d, 3f * d, gaugeFillPaint)
                }
            }
        }
    }

    fun formatTime(ms: Long): String = LightspeedMediaScrubberOverlay.formatTime(ms)
    fun getMediaScrubberBarBounds(cx: Float, topY: Float, d: Float): RectF =
        LightspeedMediaScrubberOverlay.getMediaScrubberBarBounds(cx, topY, d)
    fun drawMediaScrubberHud(
        canvas: Canvas, title: String, artist: String, positionMs: Long, durationMs: Long,
        cx: Float, topY: Float, primaryColor: Int, d: Float, isSeeking: Boolean = false, seekFraction: Float = -1f
    ) {
        LightspeedMediaScrubberOverlay.drawMediaScrubberHud(
            canvas, title, artist, positionMs, durationMs, cx, topY, primaryColor, d, isSeeking, seekFraction
        )
    }
}
