package com.sbf.lightspeed.system

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.roundToInt

/**
 * Action-Specific Signature HUD Renderers (`signature_sonic_eq`, `signature_solar_lux`,
 * `signature_chrono_dial`, `signature_kinetic_thruster`).
 */
object LightspeedHudSignatureRenderer {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val titleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        color = Color.WHITE
    }

    private val cardRect = RectF()
    private val fillRect = RectF()

    fun drawActionSignatureHud(
        canvas: Canvas,
        styleKey: String,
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
        val fraction = if (hasGauge) {
            (stepIndex.toFloat() / (totalSteps - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
        } else 0.65f

        val cardW = 292f * d
        val cardH = 68f * d
        val radius = 20f * d
        cardRect.set(cx - cardW / 2f, topY, cx + cardW / 2f, topY + cardH)
        LightspeedHudModernRenderer.drawModernGlassCapsule(canvas, cardRect, radius, spec, d)

        val tR = Color.red(spec.tintColor)
        val tG = Color.green(spec.tintColor)
        val tB = Color.blue(spec.tintColor)

        val badgeR = 20f * d
        val badgeCx = cardRect.left + 14f * d + badgeR
        val badgeCy = cardRect.centerY()
        fillPaint.shader = null
        fillPaint.color = Color.argb(46, tR, tG, tB)
        canvas.drawCircle(badgeCx, badgeCy, badgeR, fillPaint)
        rimPaint.strokeWidth = 1.1f * d
        rimPaint.color = Color.argb(150, tR, tG, tB)
        canvas.drawCircle(badgeCx, badgeCy, badgeR, rimPaint)

        val effectiveTitle = when (styleKey) {
            "signature_sonic_eq" -> if (title.isBlank()) "SONIC EQUALIZER" else title
            "signature_solar_lux" -> if (title.isBlank()) "SOLAR LUX" else title
            "signature_chrono_dial" -> if (title.isBlank()) "CHRONO SLEEP" else title
            "signature_kinetic_thruster" -> if (title.isBlank()) "KINETIC VECTOR" else title
            "signature_gravity_gyro" -> if (title.isBlank()) "SYNTHETIC GRAVITY" else title
            else -> title
        }
        LightspeedHudModernRenderer.drawSculptedSymbolIcon(
            canvas = canvas,
            title = effectiveTitle,
            value = value,
            fraction = fraction,
            cx = badgeCx,
            cy = badgeCy,
            sizePx = 19f * d,
            color = spec.tintColor,
            d = d
        )

        val contentLeft = badgeCx + badgeR + 12f * d
        val contentRight = cardRect.right - 14f * d
        val contentW = (contentRight - contentLeft).coerceAtLeast(40f * d)
        val cleanVal = value.removePrefix("[").removeSuffix("]").trim()

        val subTag = when (styleKey) {
            "signature_sonic_eq" -> {
                val db = if (fraction <= 0.01f) "-INF dB" else String.format(java.util.Locale.US, "%+.1f dB", (fraction - 0.8f) * 35f)
                "EQ SPECTRUM · $db"
            }
            "signature_solar_lux" -> {
                if (title.equals("EXTRA DIM", ignoreCase = true)) {
                    val dimPct = cleanVal.substringBefore('%').filter { it.isDigit() }.toIntOrNull()
                        ?: (stepIndex.coerceAtLeast(0) * 10).coerceIn(0, 100)
                    "EXTRA DIM · -${dimPct}%"
                } else {
                    val nits = (10 + (fraction * fraction * 990f).roundToInt()).coerceIn(5, 1000)
                    "PHOTOMETER · ~${nits} NITS"
                }
            }
            "signature_chrono_dial" -> "SLEEP HORIZON · STEP ${stepIndex.coerceAtLeast(0) + 1}/${totalSteps.coerceAtLeast(1)}"
            "signature_gravity_gyro" -> if (hasGauge) {
                "GYRO · ${stepIndex.coerceAtLeast(0) + 1}/${totalSteps.coerceAtLeast(1)}"
            } else {
                "GYRO · ATTITUDE"
            }
            else -> "THRUSTER · VELOCITY VECTOR"
        }

        // Top row: Sub-telemetry (left) + Primary Value (right) with auto-fit sizing so portrait never truncates
        titleTextPaint.color = Color.argb(215, 225, 236, 252)
        titleTextPaint.textSize = 9.5f * d
        titleTextPaint.textAlign = Paint.Align.LEFT
        val idealSubW = titleTextPaint.measureText(subTag)
        val reservedSubW = if (styleKey == "signature_gravity_gyro") {
            idealSubW.coerceAtMost(contentW * 0.34f)
        } else {
            (contentW * 0.32f).coerceAtMost(idealSubW)
        }
        val maxValW = (contentW - reservedSubW - 8f * d).coerceAtLeast(contentW * 0.56f)
        LightspeedHudModernRenderer.fitTextSizeToWidth(cleanVal, valueTextPaint, 14.5f * d, 9.2f * d, maxValW)
        valueTextPaint.textAlign = Paint.Align.RIGHT
        val safeVal = LightspeedHudModernRenderer.ellipsizeText(cleanVal, valueTextPaint, maxValW)
        val textBaselineY = cardRect.top + 26f * d
        canvas.drawText(safeVal, contentRight, textBaselineY, valueTextPaint)

        val valW = valueTextPaint.measureText(safeVal)
        val safeSub = LightspeedHudModernRenderer.ellipsizeText(
            subTag,
            titleTextPaint,
            (contentRight - valW - contentLeft - 8f * d).coerceAtLeast(36f * d)
        )
        canvas.drawText(safeSub, contentLeft, textBaselineY - 1f * d, titleTextPaint)

        // Bottom row: Action-Specific Custom Visualizer
        val vizTop = cardRect.top + 35f * d
        val vizBottom = cardRect.bottom - 11f * d
        val vizW = (contentRight - contentLeft).coerceAtLeast(40f * d)
        val vizH = (vizBottom - vizTop).coerceAtLeast(10f * d)

        when (styleKey) {
            "signature_sonic_eq" -> {
                val bars = 18
                val gap = 2.8f * d
                val barW = ((vizW - gap * (bars - 1)) / bars).coerceAtLeast(2f * d)
                val activeBars = (fraction * bars).roundToInt()
                for (i in 0 until bars) {
                    val wave = 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((i * 0.55 + fraction * 6.0))).toFloat()
                    val bh = (vizH * wave).coerceIn(3.5f * d, vizH)
                    val bx = contentLeft + i * (barW + gap)
                    val by = vizBottom - bh
                    fillRect.set(bx, by, bx + barW, vizBottom)
                    fillPaint.shader = null
                    fillPaint.color = if (i < activeBars) spec.tintColor else Color.argb(48, 255, 255, 255)
                    canvas.drawRoundRect(fillRect, barW / 2f, barW / 2f, fillPaint)
                }
            }
            "signature_solar_lux" -> {
                val segments = 12
                val gap = 3.0f * d
                val segW = ((vizW - gap * (segments - 1)) / segments).coerceAtLeast(3f * d)
                val activePos = fraction * segments
                val activeSegs = activePos.roundToInt()
                val cy = (vizTop + vizBottom) * 0.5f
                val maxHalfH = (vizH * 0.5f).coerceAtLeast(4f * d)
                for (i in 0 until segments) {
                    val sx = contentLeft + i * (segW + gap)
                    val isActive = i < activeSegs
                    // Live photonic light wave tied to slider movement (mirrors EQ Spectrum kinetic feel)
                    val distFromHead = kotlin.math.abs((i + 0.5f) - activePos)
                    val headFlare = (1f - (distFromHead / 3.2f)).coerceIn(0f, 1f)
                    val wave = 0.52f + 0.34f * kotlin.math.abs(kotlin.math.sin(i * 0.65 + fraction * 7.5)).toFloat() + (0.28f * headFlare)
                    val halfH = if (isActive) {
                        (maxHalfH * wave).coerceIn(3f * d, maxHalfH)
                    } else {
                        (maxHalfH * 0.42f).coerceAtLeast(2.2f * d)
                    }
                    fillRect.set(sx, cy - halfH, sx + segW, cy + halfH)
                    fillPaint.shader = null
                    fillPaint.color = if (isActive) {
                        val glowAlpha = (195 + (60 * headFlare).toInt()).coerceIn(195, 255)
                        Color.argb(glowAlpha, Color.red(spec.tintColor), Color.green(spec.tintColor), Color.blue(spec.tintColor))
                    } else {
                        Color.argb(42, 255, 255, 255)
                    }
                    canvas.drawRoundRect(fillRect, segW * 0.45f, segW * 0.45f, fillPaint)
                }
            }
            "signature_chrono_dial" -> {
                // Segmented Chrono-Scale / Vernier Tick Ruler
                val steps = totalSteps.coerceIn(4, 10)
                val tickCount = 25
                val activeX = contentLeft + vizW * fraction
                val baseLineY = vizBottom - 2.5f * d
                // Baseline progress track
                fillRect.set(contentLeft, baseLineY - 1.5f * d, contentRight, baseLineY + 1.5f * d)
                fillPaint.shader = null
                fillPaint.color = Color.argb(46, 255, 255, 255)
                canvas.drawRoundRect(fillRect, 1.5f * d, 1.5f * d, fillPaint)
                fillRect.set(contentLeft, baseLineY - 1.8f * d, activeX.coerceAtLeast(contentLeft + 3f * d), baseLineY + 1.8f * d)
                fillPaint.color = spec.tintColor
                canvas.drawRoundRect(fillRect, 1.8f * d, 1.8f * d, fillPaint)

                // Graduated vernier ticks rising from baseline
                for (i in 0 until tickCount) {
                    val t = i.toFloat() / (tickCount - 1)
                    val tx = contentLeft + vizW * t
                    val isMajor = i % 4 == 0
                    val isMid = i % 2 == 0 && !isMajor
                    val tickH = when {
                        isMajor -> vizH * 0.72f
                        isMid -> vizH * 0.48f
                        else -> vizH * 0.28f
                    }
                    val reached = tx <= activeX + 0.5f * d
                    rimPaint.strokeWidth = if (isMajor) 1.8f * d else 1.2f * d
                    rimPaint.color = if (reached) spec.tintColor else Color.argb(if (isMajor) 95 else 55, 255, 255, 255)
                    canvas.drawLine(tx, baseLineY - 2f * d, tx, (baseLineY - 2f * d - tickH).coerceAtLeast(vizTop), rimPaint)
                }
                // Crisp active chrono needle + top cap
                rimPaint.strokeWidth = 2.4f * d
                rimPaint.color = Color.WHITE
                canvas.drawLine(activeX, baseLineY + 1f * d, activeX, vizTop, rimPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(activeX, vizTop + 1.5f * d, 2.8f * d, fillPaint)
            }
            "signature_gravity_gyro" -> {
                if (hasGauge) {
                    // 4-Zone Attitude Horizon / Gimbal Strip for 4-step scrubber
                    val zones = totalSteps.coerceIn(2, 6)
                    val gap = 4.5f * d
                    val zoneW = ((vizW - gap * (zones - 1)) / zones).coerceAtLeast(18f * d)
                    val zoneTop = vizTop + 2f * d
                    val zoneBottom = vizBottom - 2f * d
                    val zoneCy = (zoneTop + zoneBottom) * 0.5f
                    val zoneRadius = 6f * d
                    for (i in 0 until zones) {
                        val zx = contentLeft + i * (zoneW + gap)
                        val zCx = zx + zoneW * 0.5f
                        val isCurrent = i == stepIndex
                        fillRect.set(zx, zoneTop, zx + zoneW, zoneBottom)
                        fillPaint.shader = null
                        fillPaint.color = if (isCurrent) {
                            Color.argb(225, Color.red(spec.tintColor), Color.green(spec.tintColor), Color.blue(spec.tintColor))
                        } else {
                            Color.argb(38, 255, 255, 255)
                        }
                        canvas.drawRoundRect(fillRect, zoneRadius, zoneRadius, fillPaint)
                        if (isCurrent) {
                            rimPaint.strokeWidth = 1.2f * d
                            rimPaint.color = Color.WHITE
                            canvas.drawRoundRect(fillRect, zoneRadius, zoneRadius, rimPaint)
                        }
                        // Distinct micro-attitude posture glyph inside each zone
                        val glyphColor = if (isCurrent) Color.WHITE else Color.argb(150, 225, 236, 252)
                        rimPaint.color = glyphColor
                        rimPaint.strokeWidth = 1.7f * d
                        val gR = ((zoneBottom - zoneTop) * 0.27f).coerceAtLeast(3.5f * d)
                        when (i) {
                            0 -> {
                                // Locked Portrait: vertical bar + lock base
                                canvas.drawLine(zCx, zoneCy - gR, zCx, zoneCy + gR, rimPaint)
                                canvas.drawLine(zCx - gR * 0.65f, zoneCy + gR, zCx + gR * 0.65f, zoneCy + gR, rimPaint)
                            }
                            1 -> {
                                // Auto-Rotate: horizontal horizon + vertical axis
                                canvas.drawLine(zCx - gR * 1.1f, zoneCy, zCx + gR * 1.1f, zoneCy, rimPaint)
                                canvas.drawLine(zCx, zoneCy - gR * 0.7f, zCx, zoneCy + gR * 0.7f, rimPaint)
                            }
                            2 -> {
                                // Sensor Portrait (0°/180°): dual vertical bars
                                canvas.drawLine(zCx - gR * 0.55f, zoneCy - gR, zCx - gR * 0.55f, zoneCy + gR, rimPaint)
                                canvas.drawLine(zCx + gR * 0.55f, zoneCy - gR, zCx + gR * 0.55f, zoneCy + gR, rimPaint)
                            }
                            else -> {
                                // 360° Full Gyro: orbital ring + center dot
                                canvas.drawCircle(zCx, zoneCy, gR * 0.9f, rimPaint)
                                fillPaint.color = glyphColor
                                canvas.drawCircle(zCx, zoneCy, 1.8f * d, fillPaint)
                            }
                        }
                    }
                } else {
                    // Distinct One-Way / Toggle Gravity HUD: Sleek Attitude Beacon Bar (no dead 4-dot track)
                    val isDisengaged = value.contains("DISENGAGED", ignoreCase = true) ||
                        value.contains("RESTORED", ignoreCase = true) ||
                        value.contains("OFF", ignoreCase = true) ||
                        value.contains("DISABLED", ignoreCase = true)
                    val barCy = (vizTop + vizBottom) * 0.5f
                    val barH = 5f * d
                    fillRect.set(contentLeft, barCy - barH * 0.5f, contentRight, barCy + barH * 0.5f)
                    fillPaint.shader = null
                    fillPaint.color = Color.argb(42, 255, 255, 255)
                    canvas.drawRoundRect(fillRect, barH * 0.5f, barH * 0.5f, fillPaint)
                    val beaconW = if (isDisengaged) vizW * 0.28f else vizW * 0.72f
                    val beaconLeft = contentLeft + (vizW - beaconW) * 0.5f
                    fillRect.set(beaconLeft, barCy - barH * 0.6f, beaconLeft + beaconW, barCy + barH * 0.6f)
                    fillPaint.color = if (isDisengaged) Color.argb(145, 225, 236, 252) else spec.tintColor
                    canvas.drawRoundRect(fillRect, barH * 0.6f, barH * 0.6f, fillPaint)
                    fillPaint.color = Color.WHITE
                    canvas.drawCircle(contentLeft + vizW * 0.5f, barCy, 3.2f * d, fillPaint)
                }
            }
            else -> {
                // signature_kinetic_thruster
                val midX = contentLeft + vizW * 0.5f
                val barY = (vizTop + vizBottom) * 0.5f
                fillRect.set(contentLeft, barY - 4f * d, contentRight, barY + 4f * d)
                fillPaint.shader = null
                fillPaint.color = Color.argb(50, 255, 255, 255)
                canvas.drawRoundRect(fillRect, 4f * d, 4f * d, fillPaint)
                val isUp = value.contains("UP", ignoreCase = true) || value.contains("▲")
                val wingSpan = vizW * 0.46f
                if (isUp) {
                    fillRect.set(midX, barY - 4f * d, midX + wingSpan, barY + 4f * d)
                } else {
                    fillRect.set(midX - wingSpan, barY - 4f * d, midX, barY + 4f * d)
                }
                fillPaint.shader = null
                fillPaint.color = spec.tintColor
                canvas.drawRoundRect(fillRect, 4f * d, 4f * d, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(midX, barY, 4.5f * d, fillPaint)
            }
        }
    }
}
