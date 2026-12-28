package com.sbf.lightspeed.settings

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Crisp, lightweight, theme-tinted Kotlin Canvas vector diagram illustrating how the
 * Astrogation Core edge pill launches Category Cruise, Cockpit, and Central Command.
 */
@Composable
internal fun LaunchPadGestureDiagram(
    cruiseLabel: String,
    cockpitLabel: String,
    commandLabel: String,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = lsColors.accent
    val secondary = lsColors.accentInfo
    val outline = lsColors.textPrimary.copy(alpha = 0.50f)

    val pulseTransition = rememberInfiniteTransition(label = "launchpad_pill_pulse")
    val pillGlow by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "launchpad_glow"
    )

    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(primary.copy(alpha = 0.07f))
            .border(0.8.dp, primary.copy(alpha = 0.28f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Left: Phone bezel + glowing edge pill + 3 radiating vector arcs
        Canvas(
            modifier = Modifier
                .size(width = 112.dp, height = 104.dp)
        ) {
            val w = size.width
            val h = size.height
            val stroke = 1.6f * density

            // Phone chassis silhouette
            val phoneL = w * 0.08f
            val phoneT = h * 0.06f
            val phoneW = w * 0.44f
            val phoneH = h * 0.88f
            drawRoundRect(
                color = primary.copy(alpha = 0.08f),
                topLeft = Offset(phoneL, phoneT),
                size = Size(phoneW, phoneH),
                cornerRadius = CornerRadius(9f * density, 9f * density)
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(phoneL, phoneT),
                size = Size(phoneW, phoneH),
                cornerRadius = CornerRadius(9f * density, 9f * density),
                style = Stroke(width = stroke)
            )
            // Tiny top speaker notch
            drawLine(
                color = outline.copy(alpha = 0.6f),
                start = Offset(phoneL + phoneW * 0.36f, phoneT + 5f * density),
                end = Offset(phoneL + phoneW * 0.64f, phoneT + 5f * density),
                strokeWidth = 1.4f * density,
                cap = StrokeCap.Round
            )

            // Glowing Astrogation Core Edge Pill on phone's right flank
            val pillX = phoneL + phoneW - 2.2f * density
            val pillH = phoneH * 0.30f
            val pillY = phoneT + (phoneH - pillH) * 0.5f
            val pillCy = pillY + pillH * 0.5f

            drawCircle(
                color = primary.copy(alpha = 0.24f * pillGlow),
                radius = 12f * density,
                center = Offset(pillX, pillCy)
            )
            drawRoundRect(
                color = primary,
                topLeft = Offset(pillX - 2.2f * density, pillY),
                size = Size(4.4f * density, pillH),
                cornerRadius = CornerRadius(3f * density, 3f * density)
            )

            // 3 smooth vector trajectory catapults fanning right to the 3 stations
            val targetsY = floatArrayOf(h * 0.20f, h * 0.50f, h * 0.80f)
            val endX = w * 0.94f
            targetsY.forEachIndexed { idx, ty ->
                val arcColor = if (idx == 1) primary else secondary
                val p = Path().apply {
                    moveTo(pillX + 4f * density, pillCy)
                    cubicTo(
                        pillX + (endX - pillX) * 0.42f, pillCy,
                        pillX + (endX - pillX) * 0.46f, ty,
                        endX - 4f * density, ty
                    )
                }
                drawPath(
                    path = p,
                    color = arcColor.copy(alpha = 0.80f),
                    style = Stroke(width = 1.5f * density, cap = StrokeCap.Round)
                )
                // Arrowhead tip
                val arrow = Path().apply {
                    moveTo(endX - 8f * density, ty - 3.2f * density)
                    lineTo(endX - 2.5f * density, ty)
                    lineTo(endX - 8f * density, ty + 3.2f * density)
                }
                drawPath(
                    path = arrow,
                    color = arcColor,
                    style = Stroke(width = 1.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        // Right: 3 compact visual station pills aligned with the 3 trajectory endpoints
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            DiagramStationPill(
                glyph = "↕",
                label = cruiseLabel,
                tint = secondary
            )
            DiagramStationPill(
                glyph = "←",
                label = cockpitLabel,
                tint = primary
            )
            DiagramStationPill(
                glyph = "↑",
                label = commandLabel,
                tint = secondary
            )
        }
    }
}

@Composable
private fun DiagramStationPill(
    glyph: String,
    label: String,
    tint: Color
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.12f))
            .border(0.6.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = glyph,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = tint
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact 3-card vector visual preview strip for the "See It in Action" onboarding block.
 */
@Composable
internal fun WelcomeTourVisualStrip(
    onOpenTour: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = lsColors.accent
    val info = lsColors.accentInfo

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TourVisualMiniCard(
            entryId = "deflectors",
            caption = lsString(R.string.wel_vis_edge),
            tint = primary,
            onClick = onOpenTour,
            modifier = Modifier.weight(1f)
        )
        TourVisualMiniCard(
            entryId = "refueling_bay",
            caption = lsString(R.string.wel_vis_gears),
            tint = info,
            onClick = onOpenTour,
            modifier = Modifier.weight(1f)
        )
        TourVisualMiniCard(
            entryId = "system_overrides",
            caption = lsString(R.string.wel_vis_decks),
            tint = primary,
            onClick = onOpenTour,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TourVisualMiniCard(
    entryId: String,
    caption: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(tint.copy(alpha = 0.08f))
            .border(0.7.dp, tint.copy(alpha = 0.28f), shape)
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        GuidebookEntryIllustration(
            entryId = entryId,
            accentColor = tint,
            modifier = Modifier.size(30.dp)
        )
        Text(
            text = caption,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = lsColors.textPrimary.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Compact offline privacy & local accessibility bridge schematic for Core Setup onboarding.
 */
@Composable
internal fun CoreSetupShieldIllustration(modifier: Modifier = Modifier) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val ok = lsColors.accentOk
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(primary.copy(alpha = 0.07f))
            .border(0.7.dp, primary.copy(alpha = 0.26f), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Canvas(modifier = Modifier.size(width = 74.dp, height = 42.dp)) {
            val w = size.width
            val h = size.height
            val sw = 1.6f * density

            // Left mini phone
            drawRoundRect(
                color = primary.copy(alpha = 0.14f),
                topLeft = Offset(2f * density, 4f * density),
                size = Size(20f * density, h - 8f * density),
                cornerRadius = CornerRadius(4f * density, 4f * density)
            )
            drawRoundRect(
                color = primary,
                topLeft = Offset(2f * density, 4f * density),
                size = Size(20f * density, h - 8f * density),
                cornerRadius = CornerRadius(4f * density, 4f * density),
                style = Stroke(width = sw)
            )
            // Edge pill on phone
            drawLine(
                color = ok,
                start = Offset(22f * density, h * 0.34f),
                end = Offset(22f * density, h * 0.66f),
                strokeWidth = 2.6f * density,
                cap = StrokeCap.Round
            )

            // Center local link dots
            for (i in 0..2) {
                drawCircle(
                    color = primary.copy(alpha = 0.45f + i * 0.22f),
                    radius = 1.8f * density,
                    center = Offset((29f + i * 6.5f) * density, h * 0.5f)
                )
            }

            // Right offline shield emblem
            val sx = w - 16f * density
            val sy = h * 0.5f
            val shield = Path().apply {
                moveTo(sx, sy - 13f * density)
                lineTo(sx + 11f * density, sy - 8.5f * density)
                lineTo(sx + 9.5f * density, sy + 4f * density)
                lineTo(sx, sy + 13f * density)
                lineTo(sx - 9.5f * density, sy + 4f * density)
                lineTo(sx - 11f * density, sy - 8.5f * density)
                close()
            }
            drawPath(path = shield, color = ok.copy(alpha = 0.16f))
            drawPath(
                path = shield,
                color = ok,
                style = Stroke(width = sw, join = StrokeJoin.Round)
            )
            // Checkmark inside shield
            val check = Path().apply {
                moveTo(sx - 4.2f * density, sy + 0.5f * density)
                lineTo(sx - 1.2f * density, sy + 3.8f * density)
                lineTo(sx + 4.8f * density, sy - 3.5f * density)
            }
            drawPath(
                path = check,
                color = ok,
                style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = lsString(R.string.core_vis_banner_title),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.textPrimary
            )
            Text(
                text = lsString(R.string.core_vis_banner_sub),
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = lsColors.textSecondary
            )
        }
    }
}

/**
 * Horizontal row of compact visual quick-jump catapults for the Guidebook bottom sheet.
 */
@Composable
internal fun GuidebookVisualCatapultStrip(
    onJump: (tabIndex: Int, sectionKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val catapults = listOf(
        Triple("deflectors", lsString(R.string.gb_cat_deflectors), 0 to "wings"),
        Triple("canopy", lsString(R.string.gb_cat_sensor), 1 to "statusbar"),
        Triple("refueling_bay", lsString(R.string.gb_cat_refuel), 1 to "refueling"),
        Triple("system_overrides", lsString(R.string.gb_cat_overrides), 1 to "system_overrides"),
        Triple("vault", lsString(R.string.gb_cat_vault), 1 to "backup")
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = lsString(R.string.gb_catapult_header),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = primary.copy(alpha = 0.90f),
            letterSpacing = 0.8.sp
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            catapults.forEach { (entryId, label, dest) ->
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .clip(shape)
                        .background(primary.copy(alpha = 0.10f))
                        .border(0.8.dp, primary.copy(alpha = 0.30f), shape)
                        .clickable { onJump(dest.first, dest.second) }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GuidebookEntryIllustration(
                        entryId = entryId,
                        accentColor = primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = lsColors.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Custom vector mini-schematic tailored to each of the 11 Guidebook entries.
 */
@Composable
internal fun GuidebookEntryIllustration(
    entryId: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier.size(36.dp)
) {
    val secondary = LightspeedStyle.colors.accentInfo
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(accentColor.copy(alpha = 0.12f))
            .border(0.7.dp, accentColor.copy(alpha = 0.30f), shape)
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val sw = (w * 0.085f).coerceAtLeast(1.4f)

            when (entryId) {
                "canopy" -> drawCanopySchematic(w, h, sw, accentColor, secondary)
                "synthetic_gravity" -> drawGravitySchematic(cx, cy, w, sw, accentColor, secondary)
                "deflectors" -> drawDeflectorsSchematic(w, h, sw, accentColor, secondary)
                "notch_beacon" -> drawNotchBeaconSchematic(w, h, sw, accentColor, secondary)
                "hardware_keys" -> drawHardwareKeysSchematic(w, h, sw, accentColor, secondary)
                "back_tap" -> drawBackTapSchematic(cx, cy, w, sw, accentColor, secondary)
                "refueling_bay" -> drawRefuelingSchematic(cx, cy, w, sw, accentColor, secondary)
                "shizuku_jettison" -> drawJettisonSchematic(w, h, sw, accentColor, secondary)
                "system_overrides" -> drawOverridesSchematic(w, h, sw, accentColor, secondary)
                "gesture_scrubbers" -> drawScrubberSchematic(w, h, sw, accentColor, secondary)
                else -> drawVaultSchematic(cx, cy, w, sw, accentColor, secondary)
            }
        }
    }
}

private fun DrawScope.drawCanopySchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    // Top sensor bar + downward swipe vector
    drawRoundRect(
        color = primary,
        topLeft = Offset(w * 0.10f, h * 0.14f),
        size = Size(w * 0.80f, h * 0.18f),
        cornerRadius = CornerRadius(h * 0.09f, h * 0.09f)
    )
    drawLine(
        color = secondary,
        start = Offset(w * 0.50f, h * 0.42f),
        end = Offset(w * 0.50f, h * 0.84f),
        strokeWidth = sw,
        cap = StrokeCap.Round
    )
    val arrow = Path().apply {
        moveTo(w * 0.34f, h * 0.68f)
        lineTo(w * 0.50f, h * 0.86f)
        lineTo(w * 0.66f, h * 0.68f)
    }
    drawPath(arrow, color = secondary, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawGravitySchematic(cx: Float, cy: Float, w: Float, sw: Float, primary: Color, secondary: Color) {
    val r = w * 0.40f
    drawArc(
        color = secondary.copy(alpha = 0.85f),
        startAngle = -55f,
        sweepAngle = 250f,
        useCenter = false,
        topLeft = Offset(cx - r, cy - r),
        size = Size(r * 2f, r * 2f),
        style = Stroke(width = sw, cap = StrokeCap.Round)
    )
    drawRoundRect(
        color = primary,
        topLeft = Offset(cx - w * 0.16f, cy - w * 0.24f),
        size = Size(w * 0.32f, w * 0.48f),
        cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
        style = Stroke(width = sw)
    )
}

private fun DrawScope.drawDeflectorsSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    // Left & right edge wings with inward swipe arrows
    drawRoundRect(
        color = primary,
        topLeft = Offset(w * 0.08f, h * 0.16f),
        size = Size(w * 0.14f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.07f, w * 0.07f)
    )
    drawRoundRect(
        color = primary,
        topLeft = Offset(w * 0.78f, h * 0.16f),
        size = Size(w * 0.14f, h * 0.68f),
        cornerRadius = CornerRadius(w * 0.07f, w * 0.07f)
    )
    drawLine(secondary, Offset(w * 0.30f, h * 0.50f), Offset(w * 0.46f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(secondary, Offset(w * 0.70f, h * 0.50f), Offset(w * 0.54f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
}

private fun DrawScope.drawNotchBeaconSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    drawLine(
        color = primary.copy(alpha = 0.4f),
        start = Offset(w * 0.08f, h * 0.24f),
        end = Offset(w * 0.92f, h * 0.24f),
        strokeWidth = sw,
        cap = StrokeCap.Round
    )
    drawLine(
        color = primary,
        start = Offset(w * 0.08f, h * 0.24f),
        end = Offset(w * 0.62f, h * 0.24f),
        strokeWidth = sw * 1.25f,
        cap = StrokeCap.Round
    )
    // Orbital capsule pill with camera dot
    drawRoundRect(
        color = secondary.copy(alpha = 0.22f),
        topLeft = Offset(w * 0.22f, h * 0.48f),
        size = Size(w * 0.56f, h * 0.28f),
        cornerRadius = CornerRadius(h * 0.14f, h * 0.14f)
    )
    drawRoundRect(
        color = secondary,
        topLeft = Offset(w * 0.22f, h * 0.48f),
        size = Size(w * 0.56f, h * 0.28f),
        cornerRadius = CornerRadius(h * 0.14f, h * 0.14f),
        style = Stroke(width = sw * 0.9f)
    )
    drawCircle(primary, radius = w * 0.07f, center = Offset(w * 0.36f, h * 0.62f))
}

private fun DrawScope.drawHardwareKeysSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    // Phone side with volume rockers pulsing
    drawLine(primary.copy(alpha = 0.55f), Offset(w * 0.36f, h * 0.10f), Offset(w * 0.36f, h * 0.90f), strokeWidth = sw, cap = StrokeCap.Round)
    drawRoundRect(primary, Offset(w * 0.22f, h * 0.22f), Size(w * 0.14f, h * 0.22f), CornerRadius(w * 0.05f, w * 0.05f))
    drawRoundRect(secondary, Offset(w * 0.22f, h * 0.52f), Size(w * 0.14f, h * 0.22f), CornerRadius(w * 0.05f, w * 0.05f))
    drawArc(secondary, -40f, 80f, false, Offset(w * 0.42f, h * 0.26f), Size(w * 0.40f, h * 0.48f), style = Stroke(sw, cap = StrokeCap.Round))
}

private fun DrawScope.drawBackTapSchematic(cx: Float, cy: Float, w: Float, sw: Float, primary: Color, secondary: Color) {
    drawCircle(primary, radius = w * 0.10f, center = Offset(cx, cy))
    drawCircle(primary.copy(alpha = 0.72f), radius = w * 0.24f, center = Offset(cx, cy), style = Stroke(sw))
    drawCircle(secondary.copy(alpha = 0.48f), radius = w * 0.39f, center = Offset(cx, cy), style = Stroke(sw * 0.85f))
}

private fun DrawScope.drawRefuelingSchematic(cx: Float, cy: Float, w: Float, sw: Float, primary: Color, secondary: Color) {
    val r = w * 0.39f
    drawArc(primary.copy(alpha = 0.28f), 0f, 360f, false, Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(sw))
    drawArc(primary, -90f, 245f, false, Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(sw * 1.15f, cap = StrokeCap.Round))
    val bolt = Path().apply {
        moveTo(cx + w * 0.04f, cy - w * 0.19f)
        lineTo(cx - w * 0.10f, cy + w * 0.02f)
        lineTo(cx + w * 0.02f, cy + w * 0.02f)
        lineTo(cx - w * 0.04f, cy + w * 0.20f)
        lineTo(cx + w * 0.12f, cy - w * 0.03f)
        lineTo(cx, cy - w * 0.03f)
        close()
    }
    drawPath(bolt, color = secondary)
}

private fun DrawScope.drawJettisonSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    drawRoundRect(
        color = primary.copy(alpha = 0.75f),
        topLeft = Offset(w * 0.14f, h * 0.30f),
        size = Size(w * 0.44f, h * 0.52f),
        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
        style = Stroke(sw)
    )
    drawLine(secondary, Offset(w * 0.44f, h * 0.54f), Offset(w * 0.84f, h * 0.20f), strokeWidth = sw, cap = StrokeCap.Round)
    val tip = Path().apply {
        moveTo(w * 0.66f, h * 0.18f)
        lineTo(w * 0.86f, h * 0.18f)
        lineTo(w * 0.84f, h * 0.38f)
    }
    drawPath(tip, color = secondary, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawOverridesSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    val ys = floatArrayOf(h * 0.26f, h * 0.50f, h * 0.74f)
    val knobs = floatArrayOf(w * 0.34f, w * 0.68f, w * 0.48f)
    ys.forEachIndexed { i, y ->
        val c = if (i == 1) secondary else primary
        drawLine(c.copy(alpha = 0.45f), Offset(w * 0.12f, y), Offset(w * 0.88f, y), strokeWidth = sw, cap = StrokeCap.Round)
        drawCircle(c, radius = w * 0.10f, center = Offset(knobs[i], y))
    }
}

private fun DrawScope.drawScrubberSchematic(w: Float, h: Float, sw: Float, primary: Color, secondary: Color) {
    drawLine(primary.copy(alpha = 0.35f), Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.86f), strokeWidth = sw * 1.4f, cap = StrokeCap.Round)
    drawLine(primary, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.50f, h * 0.86f), strokeWidth = sw * 1.4f, cap = StrokeCap.Round)
    drawCircle(secondary, radius = w * 0.14f, center = Offset(w * 0.50f, h * 0.40f))
}

private fun DrawScope.drawVaultSchematic(cx: Float, cy: Float, w: Float, sw: Float, primary: Color, secondary: Color) {
    val r = w * 0.38f
    val hex = Path()
    for (i in 0 until 6) {
        val a = (PI / 3.0) * i - PI / 2.0
        val px = cx + (r * cos(a)).toFloat()
        val py = cy + (r * sin(a)).toFloat()
        if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
    }
    hex.close()
    drawPath(hex, color = primary.copy(alpha = 0.18f))
    drawPath(hex, color = primary, style = Stroke(sw, join = StrokeJoin.Round))
    drawCircle(secondary, radius = w * 0.11f, center = Offset(cx, cy))
}
