package com.sbf.lightspeed.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Architectural vector schematic stage for the 4-chapter *Stranded in Space* Guidebook.
 * Adapts smoothly across portrait phone headers and wide tablet split panes, honoring all
 * 13 themes + Material 3 + Glass Lava via theme tokens only (zero raw Color literals).
 */
@Composable
internal fun GuidebookDiagramStage(
    entryId: String,
    tierAccent: Color,
    isSplitPane: Boolean,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val secondary = lsColors.accentInfo
    val isDark = lsColors.textPrimary.luminance() > 0.5f

    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(
                            primary.copy(alpha = 0.14f),
                            lsColors.dialogSurface.copy(alpha = 0.36f),
                            secondary.copy(alpha = 0.10f)
                        )
                    } else {
                        listOf(
                            primary.copy(alpha = 0.10f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.50f),
                            secondary.copy(alpha = 0.08f)
                        )
                    }
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawGuidebookStageBackdrop(
                primary = primary,
                secondary = secondary,
                tierAccent = tierAccent,
                guide = lsColors.textPrimary,
                isDark = isDark,
                isSplitPane = isSplitPane
            )
            drawGuidebookFeatureVector(
                entryId = entryId,
                primary = primary,
                secondary = secondary,
                guide = lsColors.textPrimary,
                isDark = isDark
            )
        }
    }
}

private fun DrawScope.drawGuidebookStageBackdrop(
    primary: Color,
    secondary: Color,
    tierAccent: Color,
    guide: Color,
    isDark: Boolean,
    isSplitPane: Boolean
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val glowRadius = min(size.width, size.height) * 0.88f

    // Centered atmospheric radial field (luminous depth without washing out text or strokes)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                primary.copy(alpha = if (isDark) 0.22f else 0.14f),
                secondary.copy(alpha = if (isDark) 0.08f else 0.05f),
                Color.Transparent
            ),
            center = Offset(cx, cy),
            radius = glowRadius.coerceAtLeast(1f)
        ),
        radius = glowRadius,
        center = Offset(cx, cy)
    )

    // Fine precision blueprint dot matrix
    val step = 18.dp.toPx()
    val dotR = 0.85.dp.toPx()
    val dotColor = guide.copy(alpha = if (isDark) 0.085f else 0.10f)
    var x = step
    while (x < size.width - step * 0.5f) {
        var y = step
        while (y < size.height - step * 0.5f) {
            drawCircle(color = dotColor, radius = dotR, center = Offset(x, y))
            y += step
        }
        x += step
    }

    // Precision corner reticle brackets
    val inset = 10.dp.toPx()
    val arm = 8.dp.toPx()
    val bracketStroke = 1.1.dp.toPx()
    val bracketColor = guide.copy(alpha = if (isDark) 0.22f else 0.24f)
    val accentBracket = tierAccent.copy(alpha = 0.58f)

    // Top-left (tier-accented)
    drawLine(accentBracket, Offset(inset, inset + arm), Offset(inset, inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    drawLine(accentBracket, Offset(inset, inset), Offset(inset + arm, inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    // Top-right
    drawLine(bracketColor, Offset(size.width - inset - arm, inset), Offset(size.width - inset, inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    drawLine(bracketColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + arm), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    // Bottom-left
    drawLine(bracketColor, Offset(inset, size.height - inset - arm), Offset(inset, size.height - inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    drawLine(bracketColor, Offset(inset, size.height - inset), Offset(inset + arm, size.height - inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    // Bottom-right
    drawLine(bracketColor, Offset(size.width - inset - arm, size.height - inset), Offset(size.width - inset, size.height - inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)
    drawLine(bracketColor, Offset(size.width - inset, size.height - inset - arm), Offset(size.width - inset, size.height - inset), strokeWidth = bracketStroke, cap = StrokeCap.Round)

    // Edge separator hairline
    if (isSplitPane) {
        drawLine(
            color = guide.copy(alpha = 0.12f),
            start = Offset(size.width - 0.8.dp.toPx(), 0f),
            end = Offset(size.width - 0.8.dp.toPx(), size.height),
            strokeWidth = 0.8.dp.toPx()
        )
    } else {
        drawLine(
            color = guide.copy(alpha = 0.12f),
            start = Offset(0f, size.height - 0.8.dp.toPx()),
            end = Offset(size.width, size.height - 0.8.dp.toPx()),
            strokeWidth = 0.8.dp.toPx()
        )
    }
}

private fun DrawScope.drawGuidebookDeviceFrame(
    cx: Float,
    cy: Float,
    width: Float,
    height: Float,
    guide: Color,
    accent: Color,
    isDark: Boolean,
    cornerRadius: Float = 9.dp.toPx(),
    showPunchHole: Boolean = true
): Pair<Offset, Size> {
    val tl = Offset(cx - width * 0.5f, cy - height * 0.5f)
    val sz = Size(width, height)

    // Soft outer halo
    drawRoundRect(
        color = accent.copy(alpha = if (isDark) 0.11f else 0.08f),
        topLeft = Offset(tl.x - 2.dp.toPx(), tl.y - 2.dp.toPx()),
        size = Size(sz.width + 4.dp.toPx(), sz.height + 4.dp.toPx()),
        cornerRadius = CornerRadius(cornerRadius + 2.dp.toPx())
    )
    // Chassis depth fill
    drawRoundRect(
        color = guide.copy(alpha = if (isDark) 0.085f else 0.06f),
        topLeft = tl,
        size = sz,
        cornerRadius = CornerRadius(cornerRadius)
    )
    // Crisp bezel stroke
    drawRoundRect(
        color = guide.copy(alpha = if (isDark) 0.54f else 0.48f),
        topLeft = tl,
        size = sz,
        cornerRadius = CornerRadius(cornerRadius),
        style = Stroke(1.5.dp.toPx())
    )
    if (showPunchHole) {
        drawCircle(
            color = guide.copy(alpha = 0.55f),
            radius = 1.9.dp.toPx(),
            center = Offset(cx, tl.y + 5.5.dp.toPx())
        )
    }
    // Subtle bottom navigation pill hint
    val navW = (width * 0.28f).coerceAtLeast(8.dp.toPx())
    drawLine(
        color = guide.copy(alpha = 0.24f),
        start = Offset(cx - navW * 0.5f, tl.y + height - 4.dp.toPx()),
        end = Offset(cx + navW * 0.5f, tl.y + height - 4.dp.toPx()),
        strokeWidth = 1.4.dp.toPx(),
        cap = StrokeCap.Round
    )
    return tl to sz
}

private fun DrawScope.drawVectorArrow(
    start: Offset,
    end: Offset,
    color: Color,
    strokeWidth: Float,
    headSize: Float = 5.5.dp.toPx()
) {
    drawLine(color = color, start = start, end = end, strokeWidth = strokeWidth, cap = StrokeCap.Round)
    val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
    val spread = 0.54
    val p1 = Offset(
        end.x - (headSize * cos(angle - spread)).toFloat(),
        end.y - (headSize * sin(angle - spread)).toFloat()
    )
    val p2 = Offset(
        end.x - (headSize * cos(angle + spread)).toFloat(),
        end.y - (headSize * sin(angle + spread)).toFloat()
    )
    val head = Path().apply {
        moveTo(p1.x, p1.y)
        lineTo(end.x, end.y)
        lineTo(p2.x, p2.y)
    }
    drawPath(head, color = color, style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawGuidebookFeatureVector(
    entryId: String,
    primary: Color,
    secondary: Color,
    guide: Color,
    isDark: Boolean
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    // Uniform scale factor relative to a 132dp baseline stage so diagrams breathe nicely on both phones & tablets
    val scale = (min(size.width * 0.62f, size.height) / 132.dp.toPx()).coerceIn(0.84f, 1.38f)
    fun u(v: Float): Float = (v * scale).dp.toPx()
    val sw = u(2.3f)

    when (entryId) {
        "category_cruise" -> {
            val fw = u(62f)
            val fh = u(88f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            // Right edge Astrogation Core rail + category stack
            val railX = tl.x + fw - u(13f)
            for (i in -2..2) {
                val py = cy + i * u(11.5f)
                val active = i == 0
                drawRoundRect(
                    color = if (active) primary else guide.copy(alpha = 0.28f),
                    topLeft = Offset(railX - u(14f), py - u(3.2f)),
                    size = Size(if (active) u(20f) else u(14f), u(6.4f)),
                    cornerRadius = CornerRadius(u(3.2f))
                )
            }
            // Inward jump arrow to app grid card
            drawVectorArrow(
                start = Offset(railX - u(18f), cy),
                end = Offset(tl.x + u(14f), cy),
                color = secondary,
                strokeWidth = sw * 0.9f,
                headSize = u(5f)
            )
            drawRoundRect(
                color = secondary.copy(alpha = 0.20f),
                topLeft = Offset(tl.x + u(6f), cy - u(13f)),
                size = Size(u(18f), u(26f)),
                cornerRadius = CornerRadius(u(4.5f))
            )
            drawRoundRect(
                color = secondary,
                topLeft = Offset(tl.x + u(6f), cy - u(13f)),
                size = Size(u(18f), u(26f)),
                cornerRadius = CornerRadius(u(4.5f)),
                style = Stroke(u(1.3f))
            )
        }
        "cockpit_hangar" -> {
            val rOut = u(39f)
            val rIn = u(22f)
            drawCircle(primary.copy(alpha = 0.14f), radius = rOut, center = Offset(cx, cy))
            drawCircle(primary.copy(alpha = 0.78f), radius = rOut, center = Offset(cx, cy), style = Stroke(sw))
            drawCircle(secondary.copy(alpha = 0.82f), radius = rIn, center = Offset(cx, cy), style = Stroke(sw * 0.9f))
            // Fixed crosshair reticle
            drawLine(guide.copy(alpha = 0.35f), Offset(cx - rOut - u(6f), cy), Offset(cx - rOut + u(4f), cy), strokeWidth = u(1.3f), cap = StrokeCap.Round)
            drawLine(guide.copy(alpha = 0.35f), Offset(cx + rOut - u(4f), cy), Offset(cx + rOut + u(6f), cy), strokeWidth = u(1.3f), cap = StrokeCap.Round)
            for (i in 0 until 8) {
                val a = (2.0 * PI * i / 8.0) - PI / 2.0
                val pt = Offset(cx + (rOut * cos(a)).toFloat(), cy + (rOut * sin(a)).toFloat())
                if (i == 0) {
                    drawCircle(secondary.copy(alpha = 0.28f), radius = u(8.5f), center = pt)
                    drawCircle(secondary, radius = u(4.6f), center = pt)
                } else {
                    drawCircle(primary, radius = u(3f), center = pt)
                }
            }
            drawCircle(primary.copy(alpha = 0.85f), radius = u(4f), center = Offset(cx, cy))
        }
        "search_hub" -> {
            val cardW = u(142f)
            val cardH = u(68f)
            val left = cx - cardW * 0.5f
            val top = cy - cardH * 0.5f
            drawRoundRect(guide.copy(alpha = 0.06f), Offset(left, top), Size(cardW, cardH), CornerRadius(u(12f)))
            drawRoundRect(guide.copy(alpha = 0.34f), Offset(left, top), Size(cardW, cardH), CornerRadius(u(12f)), style = Stroke(u(1.3f)))
            // Top search bar
            drawRoundRect(primary.copy(alpha = 0.16f), Offset(left + u(10f), top + u(10f)), Size(cardW - u(20f), u(18f)), CornerRadius(u(9f)))
            drawRoundRect(primary.copy(alpha = 0.88f), Offset(left + u(10f), top + u(10f)), Size(cardW - u(20f), u(18f)), CornerRadius(u(9f)), style = Stroke(u(1.6f)))
            drawCircle(secondary, radius = u(3.5f), center = Offset(left + u(21f), top + u(19f)), style = Stroke(u(1.5f)))
            drawLine(guide.copy(alpha = 0.55f), Offset(left + u(30f), top + u(19f)), Offset(left + u(78f), top + u(19f)), strokeWidth = u(2.2f), cap = StrokeCap.Round)
            // 3 workspace tabs: Agenda · Tasks · Notes
            val pillW = u(36f)
            val gap = u(7f)
            val startX = cx - (pillW * 1.5f + gap)
            for (i in 0..2) {
                val active = i == 0
                drawRoundRect(
                    color = if (active) secondary else primary.copy(alpha = 0.30f),
                    topLeft = Offset(startX + i * (pillW + gap), top + u(37f)),
                    size = Size(pillW, u(10f)),
                    cornerRadius = CornerRadius(u(5f))
                )
            }
            // Subtle content lines below tabs
            drawLine(guide.copy(alpha = 0.26f), Offset(left + u(14f), top + u(56f)), Offset(left + cardW - u(32f), top + u(56f)), strokeWidth = u(2.2f), cap = StrokeCap.Round)
        }
        "cruise_pin_widgets" -> {
            val gridL = cx - u(46f)
            val cell = u(24f)
            val gGap = u(7f)
            for (r in 0..1) {
                for (c in 0..1) {
                    val isWidget = r == 0 && c == 1
                    val wCell = if (isWidget) cell * 1.95f else cell
                    val tl = Offset(gridL + c * (cell + gGap), cy - u(26f) + r * (cell + gGap))
                    drawRoundRect(
                        color = if (isWidget) secondary.copy(alpha = 0.24f) else primary.copy(alpha = 0.16f),
                        topLeft = tl,
                        size = Size(wCell, cell),
                        cornerRadius = CornerRadius(u(6.5f))
                    )
                    drawRoundRect(
                        color = if (isWidget) secondary else primary.copy(alpha = 0.78f),
                        topLeft = tl,
                        size = Size(wCell, cell),
                        cornerRadius = CornerRadius(u(6.5f)),
                        style = Stroke(sw * 0.75f)
                    )
                    if (isWidget) {
                        drawCircle(secondary, radius = u(3f), center = Offset(tl.x + u(9f), tl.y + cell * 0.5f))
                        drawLine(guide.copy(alpha = 0.65f), Offset(tl.x + u(16f), tl.y + cell * 0.42f), Offset(tl.x + wCell - u(8f), tl.y + cell * 0.42f), strokeWidth = u(2f), cap = StrokeCap.Round)
                        drawLine(guide.copy(alpha = 0.35f), Offset(tl.x + u(16f), tl.y + cell * 0.66f), Offset(tl.x + wCell - u(14f), tl.y + cell * 0.66f), strokeWidth = u(1.8f), cap = StrokeCap.Round)
                    }
                }
            }
        }
        "cruise_edit_panel" -> {
            val panelW = u(134f)
            val panelH = u(64f)
            val left = cx - panelW * 0.5f
            val top = cy - panelH * 0.5f
            drawRoundRect(primary.copy(alpha = 0.12f), Offset(left, top), Size(panelW, panelH), CornerRadius(u(11f)))
            drawRoundRect(primary.copy(alpha = 0.80f), Offset(left, top), Size(panelW, panelH), CornerRadius(u(11f)), style = Stroke(sw * 0.8f))
            val tabW = u(35f)
            for (i in 0..2) {
                drawRoundRect(
                    color = if (i == 0) secondary else guide.copy(alpha = 0.28f),
                    topLeft = Offset(left + u(10f) + i * (tabW + u(5f)), top + u(9f)),
                    size = Size(tabW, u(9.5f)),
                    cornerRadius = CornerRadius(u(4.8f))
                )
            }
            for (r in 0..1) {
                val ry = top + u(32f) + r * u(16f)
                drawLine(guide.copy(alpha = 0.30f), Offset(left + u(14f), ry), Offset(left + panelW - u(14f), ry), strokeWidth = u(3f), cap = StrokeCap.Round)
                val knobX = left + u(14f) + (panelW - u(28f)) * (if (r == 0) 0.68f else 0.36f)
                drawLine(if (r == 0) primary else secondary, Offset(left + u(14f), ry), Offset(knobX, ry), strokeWidth = u(3f), cap = StrokeCap.Round)
                drawCircle(if (r == 0) primary else secondary, radius = u(4.2f), center = Offset(knobX, ry))
            }
        }
        "cockpit_hangar_tuning" -> {
            val r = u(35f)
            drawArc(primary.copy(alpha = 0.28f), startAngle = 140f, sweepAngle = 260f, useCenter = false, topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(sw * 1.45f, cap = StrokeCap.Round))
            drawArc(secondary, startAngle = 140f, sweepAngle = 175f, useCenter = false, topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(sw * 1.55f, cap = StrokeCap.Round))
            val a = 315.0 * PI / 180.0
            val knob = Offset(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat())
            drawCircle(secondary.copy(alpha = 0.28f), radius = u(10f), center = knob)
            drawCircle(secondary, radius = u(5.2f), center = knob)
            drawCircle(primary.copy(alpha = 0.72f), radius = r * 0.42f, center = Offset(cx, cy), style = Stroke(sw * 0.85f))
            drawCircle(primary, radius = u(3.2f), center = Offset(cx, cy))
        }
        "deflectors" -> {
            val fw = u(58f)
            val fh = u(86f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            val pillW = u(4.5f)
            val pillH = u(30f)
            drawRoundRect(primary, Offset(tl.x - u(1.2f), cy - pillH * 0.5f), Size(pillW, pillH), CornerRadius(u(2.2f)))
            drawRoundRect(secondary, Offset(tl.x + fw - pillW + u(1.2f), cy - pillH * 0.5f), Size(pillW, pillH), CornerRadius(u(2.2f)))
            drawVectorArrow(Offset(tl.x + fw - u(5f), cy), Offset(cx + u(3f), cy), secondary, sw * 0.9f, u(5f))
            drawVectorArrow(Offset(tl.x + u(6f), cy), Offset(cx - u(7f), cy - u(15f)), primary.copy(alpha = 0.85f), sw * 0.75f, u(4.2f))
            drawVectorArrow(Offset(tl.x + u(6f), cy), Offset(cx - u(7f), cy + u(15f)), primary.copy(alpha = 0.85f), sw * 0.75f, u(4.2f))
        }
        "canopy" -> {
            val fw = u(60f)
            val fh = u(86f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark, showPunchHole = false)
            drawRoundRect(primary, Offset(tl.x + u(7f), tl.y + u(5f)), Size(fw - u(14f), u(6.5f)), CornerRadius(u(3.2f)))
            drawRoundRect(secondary, Offset(tl.x + u(9f), tl.y + fh - u(12f)), Size(fw - u(18f), u(6.5f)), CornerRadius(u(3.2f)))
            drawVectorArrow(Offset(cx - u(13f), tl.y + u(22f)), Offset(cx + u(13f), tl.y + u(22f)), primary, sw * 0.8f, u(4.5f))
            drawVectorArrow(Offset(cx + u(13f), tl.y + fh - u(22f)), Offset(cx - u(13f), tl.y + fh - u(22f)), secondary, sw * 0.8f, u(4.5f))
        }
        "hardware_keys" -> {
            val fw = u(56f)
            val fh = u(86f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            val railX = tl.x + fw - u(2.5f)
            drawLine(
                color = primary.copy(alpha = 0.50f),
                start = Offset(railX, tl.y + u(14f)),
                end = Offset(railX, tl.y + fh - u(14f)),
                strokeWidth = u(1.6f),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(u(3.2f), u(3.2f)))
            )
            drawRoundRect(secondary, Offset(railX - u(2.2f), cy - u(13f)), Size(u(4.4f), u(20f)), CornerRadius(u(2.2f)))
            drawCircle(secondary.copy(alpha = 0.35f), radius = u(10f), center = Offset(railX, cy - u(3f)), style = Stroke(u(1.6f)))
            // Side volume & power hardware buttons outside frame
            drawRoundRect(primary, Offset(tl.x - u(5.2f), cy - u(18f)), Size(u(3.4f), u(16f)), CornerRadius(u(1.7f)))
            drawRoundRect(primary.copy(alpha = 0.72f), Offset(tl.x - u(5.2f), cy + u(2f)), Size(u(3.4f), u(11f)), CornerRadius(u(1.7f)))
        }
        "deflector_unify_split" -> {
            val fw = u(46f)
            val fh = u(76f)
            val (tlL, _) = drawGuidebookDeviceFrame(cx - u(46f), cy, fw, fh, guide, primary, isDark, cornerRadius = u(7.5f))
            val (tlR, _) = drawGuidebookDeviceFrame(cx + u(46f), cy, fw, fh, guide, secondary, isDark, cornerRadius = u(7.5f))
            val barW = u(4.8f)
            val barH = u(46f)
            drawRoundRect(primary, Offset(tlL.x + fw - barW + u(1.2f), cy - barH * 0.5f), Size(barW, barH), CornerRadius(u(2.4f)))
            drawVectorArrow(Offset(cx - u(12f), cy), Offset(cx + u(12f), cy), secondary, sw * 0.85f, u(5f))
            drawRoundRect(secondary, Offset(tlR.x + fw - barW + u(1.2f), cy - barH * 0.5f), Size(barW, barH * 0.43f), CornerRadius(u(2.4f)))
            drawRoundRect(primary, Offset(tlR.x + fw - barW + u(1.2f), cy + barH * 0.07f), Size(barW, barH * 0.43f), CornerRadius(u(2.4f)))
        }
        "notch_beacon" -> {
            val fw = u(74f)
            val fh = u(82f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark, showPunchHole = true)
            drawRoundRect(guide.copy(alpha = 0.24f), Offset(tl.x + u(9f), tl.y + u(13f)), Size(fw - u(18f), u(3.4f)), CornerRadius(u(1.7f)))
            drawRoundRect(primary, Offset(tl.x + u(9f), tl.y + u(13f)), Size((fw - u(18f)) * 0.68f, u(3.4f)), CornerRadius(u(1.7f)))
            drawRoundRect(secondary, Offset(tl.x + u(7f), tl.y + u(4f)), Size(u(17f), u(5f)), CornerRadius(u(2.5f)))
            drawRoundRect(primary, Offset(tl.x + fw - u(24f), tl.y + u(4f)), Size(u(17f), u(5f)), CornerRadius(u(2.5f)))
            drawRoundRect(primary.copy(alpha = 0.20f), Offset(tl.x + u(12f), cy - u(3f)), Size(fw - u(24f), u(18f)), CornerRadius(u(6f)))
            drawCircle(secondary, radius = u(3.4f), center = Offset(tl.x + u(22f), cy + u(6f)))
            drawLine(primary.copy(alpha = 0.78f), Offset(tl.x + u(30f), cy + u(6f)), Offset(tl.x + fw - u(18f), cy + u(6f)), strokeWidth = u(2.5f), cap = StrokeCap.Round)
        }
        "battery_exemptions" -> {
            drawRoundRect(primary.copy(alpha = 0.14f), Offset(cx - u(32f), cy - u(19f)), Size(u(58f), u(38f)), CornerRadius(u(8f)))
            drawRoundRect(primary, Offset(cx - u(32f), cy - u(19f)), Size(u(58f), u(38f)), CornerRadius(u(8f)), style = Stroke(sw))
            drawRoundRect(primary, Offset(cx + u(26f), cy - u(8f)), Size(u(6f), u(16f)), CornerRadius(u(3f)))
            drawRoundRect(secondary, Offset(cx - u(25f), cy - u(12f)), Size(u(36f), u(24f)), CornerRadius(u(4.5f)))
        }
        "morphing_index" -> {
            for (col in 0..1) {
                val x = cx + u(22f) + col * u(16f)
                for (row in -2..2) {
                    val active = col == 0 && row == 0
                    drawCircle(if (active) secondary else primary.copy(alpha = 0.65f), radius = if (active) u(4f) else u(2.8f), center = Offset(x, cy + row * u(11f)))
                }
            }
            drawRoundRect(secondary.copy(alpha = 0.22f), Offset(cx - u(56f), cy - u(17f)), Size(u(56f), u(34f)), CornerRadius(u(9f)))
            drawRoundRect(secondary, Offset(cx - u(56f), cy - u(17f)), Size(u(56f), u(34f)), CornerRadius(u(9f)), style = Stroke(sw * 0.85f))
            drawLine(primary, Offset(cx - u(44f), cy), Offset(cx - u(14f), cy), strokeWidth = u(2.6f), cap = StrokeCap.Round)
        }
        "the_rope" -> {
            val fw = u(62f)
            val fh = u(86f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, secondary, isDark)
            val topY = tl.y + u(17f)
            val botY = tl.y + fh - u(17f)
            drawRoundRect(primary.copy(alpha = 0.88f), Offset(cx - u(16f), topY - u(4.5f)), Size(u(32f), u(9.5f)), CornerRadius(u(4.8f)))
            drawRoundRect(secondary.copy(alpha = 0.88f), Offset(cx - u(16f), botY - u(5f)), Size(u(32f), u(9.5f)), CornerRadius(u(4.8f)))
            drawLine(primary.copy(alpha = 0.78f), Offset(cx, topY + u(5.5f)), Offset(cx, cy - u(6f)), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
            drawLine(secondary.copy(alpha = 0.78f), Offset(cx, cy + u(6f)), Offset(cx, botY - u(5.5f)), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
            drawCircle(secondary, radius = u(5.5f), center = Offset(cx, cy))
            drawCircle(primary.copy(alpha = 0.48f), radius = u(10.5f), center = Offset(cx, cy), style = Stroke(u(1.4f)))
        }
        "culprit_hunter" -> {
            val r = u(31f)
            val rx = cx - u(32f)
            drawCircle(primary.copy(alpha = 0.14f), radius = r, center = Offset(rx, cy))
            drawCircle(primary.copy(alpha = 0.82f), radius = r, center = Offset(rx, cy), style = Stroke(sw))
            drawCircle(secondary.copy(alpha = 0.45f), radius = r * 0.55f, center = Offset(rx, cy), style = Stroke(u(1.2f)))
            drawLine(secondary, Offset(rx - r, cy), Offset(rx + r, cy), strokeWidth = sw * 0.7f)
            drawLine(secondary, Offset(rx, cy - r), Offset(rx, cy + r), strokeWidth = sw * 0.7f)
            drawCircle(secondary, radius = u(3.5f), center = Offset(rx + r * 0.35f, cy - r * 0.3f))
            listOf(0.36f, 0.88f, 0.56f, 0.42f).forEachIndexed { idx, frac ->
                val bh = u(62f) * frac
                val bx = cx + u(14f) + idx * u(14f)
                drawRoundRect(if (idx == 1) secondary else primary.copy(alpha = 0.62f), Offset(bx, cy + r - bh), Size(u(9f), bh), CornerRadius(u(4f)))
            }
        }
        "watchdogs_battery" -> {
            val shield = Path().apply {
                moveTo(cx - u(30f), cy - u(22f))
                lineTo(cx - u(10f), cy - u(14f))
                lineTo(cx - u(10f), cy + u(6f))
                lineTo(cx - u(30f), cy + u(22f))
                lineTo(cx - u(50f), cy + u(6f))
                lineTo(cx - u(50f), cy - u(14f))
                close()
            }
            drawPath(shield, color = primary.copy(alpha = 0.16f))
            drawPath(shield, color = primary, style = Stroke(sw, join = StrokeJoin.Round))
            drawRoundRect(secondary.copy(alpha = 0.16f), Offset(cx + u(10f), cy - u(15f)), Size(u(42f), u(30f)), CornerRadius(u(7f)))
            drawRoundRect(secondary, Offset(cx + u(10f), cy - u(15f)), Size(u(42f), u(30f)), CornerRadius(u(7f)), style = Stroke(sw))
            drawRoundRect(secondary, Offset(cx + u(52f), cy - u(7f)), Size(u(4.5f), u(14f)), CornerRadius(u(2.2f)))
            drawRoundRect(primary.copy(alpha = 0.80f), Offset(cx + u(16f), cy - u(9f)), Size(u(24f), u(18f)), CornerRadius(u(3.5f)))
        }
        "sonic_deck" -> {
            listOf(0.32f, 0.68f, 0.94f, 0.56f, 0.80f, 0.44f, 0.64f).forEachIndexed { i, f ->
                val bh = u(66f) * f
                val bx = cx - u(45f) + i * u(15f)
                drawLine(if (i % 2 == 0) primary else secondary, Offset(bx, cy + bh * 0.5f), Offset(bx, cy - bh * 0.5f), strokeWidth = u(4.5f), cap = StrokeCap.Round)
            }
        }
        "vista_deck" -> {
            drawCircle(primary.copy(alpha = 0.18f), radius = u(22f), center = Offset(cx, cy))
            drawCircle(primary, radius = u(12f), center = Offset(cx, cy), style = Stroke(sw))
            for (i in 0 until 8) {
                val a = i * (PI / 4.0)
                drawLine(
                    secondary,
                    Offset(cx + (u(18f) * cos(a)).toFloat(), cy + (u(18f) * sin(a)).toFloat()),
                    Offset(cx + (u(27f) * cos(a)).toFloat(), cy + (u(27f) * sin(a)).toFloat()),
                    strokeWidth = u(2.4f),
                    cap = StrokeCap.Round
                )
            }
        }
        "astrogation_airlock" -> {
            val fw = u(62f)
            val fh = u(86f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            val cardW = fw - u(12f)
            drawRoundRect(primary.copy(alpha = 0.18f), Offset(tl.x + u(6f), cy - u(18f)), Size(cardW, u(38f)), CornerRadius(u(8f)))
            drawRoundRect(primary.copy(alpha = 0.88f), Offset(tl.x + u(6f), cy - u(18f)), Size(cardW, u(38f)), CornerRadius(u(8f)), style = Stroke(u(1.6f)))
            val r = u(11.5f)
            drawCircle(guide.copy(alpha = 0.28f), radius = r, center = Offset(cx, cy + u(1f)), style = Stroke(u(2f)))
            drawArc(secondary, startAngle = -90f, sweepAngle = 240f, useCenter = false, topLeft = Offset(cx - r, cy + u(1f) - r), size = Size(r * 2f, r * 2f), style = Stroke(u(2.3f), cap = StrokeCap.Round))
            drawCircle(primary, radius = u(3.2f), center = Offset(cx, cy + u(1f)))
        }
        "app_touch_lock" -> {
            val fw = u(62f)
            val fh = u(86f)
            drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, secondary, isDark)
            drawRoundRect(secondary.copy(alpha = 0.18f), Offset(cx - u(10f), cy - u(13f)), Size(u(20f), u(15f)), CornerRadius(u(4.5f)))
            drawRoundRect(secondary, Offset(cx - u(10f), cy - u(13f)), Size(u(20f), u(15f)), CornerRadius(u(4.5f)), style = Stroke(sw * 0.85f))
            drawArc(primary, startAngle = 180f, sweepAngle = 180f, useCenter = false, topLeft = Offset(cx - u(6f), cy - u(24f)), size = Size(u(12f), u(16f)), style = Stroke(sw * 0.85f))
            val touchCenter = Offset(cx + u(6f), cy + u(16f))
            drawCircle(primary.copy(alpha = 0.28f), radius = u(12f), center = touchCenter, style = Stroke(u(1.4f)))
            drawCircle(secondary.copy(alpha = 0.80f), radius = u(5.8f), center = touchCenter)
            drawLine(guide.copy(alpha = 0.68f), Offset(touchCenter.x + u(4f), touchCenter.y + u(4f)), Offset(touchCenter.x + u(13f), touchCenter.y + u(17f)), strokeWidth = u(5.2f), cap = StrokeCap.Round)
        }
        "refueling_bay" -> {
            val r = u(22f)
            val diamond = Path().apply {
                moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close()
            }
            val wave = Path().apply {
                moveTo(cx - u(76f), cy + u(18f))
                cubicTo(cx - u(34f), cy - u(17f), cx + u(18f), cy - u(10f), cx + u(76f), cy + u(9f))
            }
            val ghost = Path().apply {
                moveTo(cx - u(76f), cy + u(13f))
                cubicTo(cx - u(28f), cy - u(24f), cx + u(24f), cy - u(2f), cx + u(76f), cy + u(16f))
            }
            drawPath(ghost, color = guide.copy(alpha = 0.42f), style = Stroke(u(1.7f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(u(3.2f), u(4.2f)))))
            drawPath(wave, color = secondary.copy(alpha = 0.88f), style = Stroke(sw, cap = StrokeCap.Round))
            drawPath(diamond, color = primary.copy(alpha = 0.18f))
            drawPath(diamond, color = primary, style = Stroke(sw * 1.1f, join = StrokeJoin.Round))
        }
        "gesture_scrubbers" -> {
            val fw = u(58f)
            val fh = u(82f)
            val (tl, _) = drawGuidebookDeviceFrame(cx - u(20f), cy, fw, fh, guide, primary, isDark)
            val edgeX = tl.x + fw - u(2f)
            drawRoundRect(primary, Offset(edgeX - u(2.2f), cy - u(12f)), Size(u(4.4f), u(24f)), CornerRadius(u(2.2f)))
            val railL = tl.x + u(8f)
            val railR = edgeX - u(6f)
            drawLine(guide.copy(alpha = 0.30f), Offset(railL, cy), Offset(railR, cy), strokeWidth = u(3.2f), cap = StrokeCap.Round)
            drawLine(secondary, Offset(railL, cy), Offset(railL + (railR - railL) * 0.65f, cy), strokeWidth = u(3.4f), cap = StrokeCap.Round)
            drawCircle(secondary, radius = u(4.8f), center = Offset(railL + (railR - railL) * 0.65f, cy))
            val calX = cx + u(36f)
            drawRoundRect(primary.copy(alpha = 0.14f), Offset(calX - u(13f), cy - u(20f)), Size(u(30f), u(40f)), CornerRadius(u(7f)))
            drawRoundRect(primary.copy(alpha = 0.76f), Offset(calX - u(13f), cy - u(20f)), Size(u(30f), u(40f)), CornerRadius(u(7f)), style = Stroke(u(1.4f)))
            for (t in -2..2) {
                val ty = cy + t * u(6f)
                val tw = if (t == 0) u(15f) else u(9f)
                drawLine(if (t == 0) secondary else primary.copy(alpha = 0.68f), Offset(calX - tw * 0.5f + u(2f), ty), Offset(calX + tw * 0.5f + u(2f), ty), strokeWidth = u(2f), cap = StrokeCap.Round)
            }
        }
        "synthetic_gravity" -> {
            drawGuidebookDeviceFrame(cx - u(28f), cy, u(40f), u(64f), guide, primary, isDark, cornerRadius = u(6.5f))
            drawGuidebookDeviceFrame(cx + u(30f), cy + u(5f), u(64f), u(40f), primary, secondary, isDark, cornerRadius = u(6.5f), showPunchHole = false)
            val arcR = u(18f)
            drawArc(secondary, startAngle = -140f, sweepAngle = 112f, useCenter = false, topLeft = Offset(cx - arcR, cy - u(32f)), size = Size(arcR * 2f, arcR * 2f), style = Stroke(sw * 0.9f, cap = StrokeCap.Round))
            drawCircle(secondary, radius = u(3.5f), center = Offset(cx + u(15f), cy - u(23f)))
        }
        "shizuku_jettison" -> {
            val fw = u(60f)
            val fh = u(82f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            drawRoundRect(primary.copy(alpha = 0.22f), Offset(tl.x + u(10f), cy - u(18f)), Size(fw - u(20f), u(26f)), CornerRadius(u(5.5f)))
            drawRoundRect(primary, Offset(tl.x + u(10f), cy - u(18f)), Size(fw - u(20f), u(26f)), CornerRadius(u(5.5f)), style = Stroke(u(1.6f)))
            val check = Path().apply {
                moveTo(cx - u(7f), cy + u(18f))
                lineTo(cx - u(1f), cy + u(24f))
                lineTo(cx + u(9f), cy + u(14f))
            }
            drawPath(check, color = secondary, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        "vault" -> {
            drawGuidebookDeviceFrame(cx - u(50f), cy, u(36f), u(60f), primary, primary, isDark, cornerRadius = u(6.5f))
            drawGuidebookDeviceFrame(cx + u(48f), cy, u(58f), u(44f), secondary, secondary, isDark, cornerRadius = u(6.5f), showPunchHole = false)
            drawVectorArrow(Offset(cx - u(24f), cy - u(6f)), Offset(cx + u(12f), cy - u(6f)), primary, sw * 0.85f, u(4.8f))
            drawVectorArrow(Offset(cx + u(12f), cy + u(7f)), Offset(cx - u(24f), cy + u(7f)), secondary, sw * 0.85f, u(4.8f))
        }
        "system_overrides" -> {
            val fw = u(68f)
            val fh = u(82f)
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, primary, isDark)
            val chev = Path().apply {
                moveTo(tl.x + u(13f), tl.y + u(16f))
                lineTo(tl.x + u(20f), tl.y + u(20.5f))
                lineTo(tl.x + u(13f), tl.y + u(25f))
            }
            drawPath(chev, color = secondary, style = Stroke(sw * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(primary, Offset(tl.x + u(24f), tl.y + u(25f)), Offset(tl.x + u(35f), tl.y + u(25f)), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
            for (r in 0..2) {
                val py = tl.y + u(37f) + r * u(12.5f)
                val active = r != 1
                drawLine(guide.copy(alpha = 0.45f), Offset(tl.x + u(12f), py), Offset(tl.x + u(36f), py), strokeWidth = u(2.5f), cap = StrokeCap.Round)
                drawRoundRect(if (active) primary.copy(alpha = 0.36f) else guide.copy(alpha = 0.18f), Offset(tl.x + u(42f), py - u(4.5f)), Size(u(16f), u(9f)), CornerRadius(u(4.5f)))
                drawCircle(if (active) secondary else guide.copy(alpha = 0.58f), radius = u(3.3f), center = Offset(if (active) tl.x + u(53f) else tl.x + u(47f), py))
            }
        }
        else -> {
            drawRoundRect(primary.copy(alpha = 0.80f), Offset(cx - u(52f), cy - u(17f)), Size(u(104f), u(34f)), CornerRadius(u(10f)), style = Stroke(sw))
            drawVectorArrow(Offset(cx - u(30f), cy), Offset(cx + u(30f), cy), secondary, sw, u(5.5f))
        }
    }
}
