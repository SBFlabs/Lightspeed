package com.sbf.lightspeed.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.CockpitGearPickerActivity
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.LightspeedDataBridge
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun dismissCentralCommandHost(context: Context) {
    if (CentralCommandOverlayHost.isShowing()) {
        CentralCommandOverlayHost.dismiss()
    } else {
        (context as? Activity)?.finish()
    }
}

private fun executeGuidebookAction(
    context: Context,
    action: GuidebookAction,
    onDismissSheet: () -> Unit,
    onNavigateToSection: (tabIndex: Int, sectionKey: String) -> Unit
) {
    LightspeedHapticEngine.centralCommandClick(context)
    onDismissSheet()

    when (action.specialLaunch) {
        GuidebookSpecialLaunch.CATEGORY_CRUISE_FIRST_PINNED -> {
            GuidebookSessionMemory.returnToGuidebookOnNextDismiss = true
            dismissCentralCommandHost(context)
            val svc = LightspeedAccessibilityService.instance
            val firstCatId = try {
                LightspeedDataBridge(context).getLiveCategories().firstOrNull()?.id.orEmpty()
            } catch (_: Exception) { "" }
            svc?.reopenCategoryCruise(firstCatId)
            return
        }
        GuidebookSpecialLaunch.COCKPIT_HANGAR -> {
            GuidebookSessionMemory.returnToGuidebookOnNextDismiss = true
            dismissCentralCommandHost(context)
            LightspeedAccessibilityService.instance?.reopenCockpitHangar(0)
            return
        }
        GuidebookSpecialLaunch.APP_PICKER_AZ_RAIL -> {
            GuidebookSessionMemory.returnToGuidebookOnNextDismiss = true
            dismissCentralCommandHost(context)
            try {
                context.startActivity(
                    Intent(context, CockpitGearPickerActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra("SINGLE_SELECT_TITLE", lsString(R.string.gb_index_rail_vt))
                    }
                )
            } catch (_: Exception) {}
            return
        }
        null -> Unit
    }

    val launchTok = action.launchActionToken
    if (launchTok != null) {
        GuidebookSessionMemory.returnToGuidebookOnNextDismiss = true
        if (action.dismissCentralCommandOnLaunch) {
            dismissCentralCommandHost(context)
        }
        ActionDispatcher.execute(context, launchTok)
    } else if (action.tabIndex >= 0 && action.sectionKey.isNotEmpty()) {
        onNavigateToSection(action.tabIndex, action.sectionKey)
    }
}

/**
 * Full-page Chapter Book card inside HorizontalPager:
 * - Prominent 124.dp vector schematic hero stage with Difficulty tier pill (Basics / Intermediate / Pro)
 * - Scrollable, zero-truncation body copy + live Overscroll setting note when applicable
 * - Bottom-pinned 1/2/3-button catapult bar
 */
@Composable
internal fun GuidebookMaglevCard(
    context: Context,
    entry: GuidebookEntry,
    viewMode: LightspeedLanguageEngine.LanguageMode,
    @Suppress("UNUSED_PARAMETER") isActivePage: Boolean = true,
    onDismissSheet: () -> Unit,
    onNavigateToSection: (tabIndex: Int, sectionKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val secondary = lsColors.accentInfo
    val shape = RoundedCornerShape(18.dp)

    val vesselTitle = lsString(entry.vesselTitleRes)
    val androidTitle = lsString(entry.androidTitleRes)
    val resolvedTitle = when (viewMode) {
        LightspeedLanguageEngine.LanguageMode.VESSEL_LORE -> vesselTitle
        LightspeedLanguageEngine.LanguageMode.CLEAR_COMMS -> androidTitle
        LightspeedLanguageEngine.LanguageMode.CO_PILOT -> {
            if (vesselTitle.equals(androidTitle, ignoreCase = true)) {
                vesselTitle
            } else {
                "$vesselTitle  ⇄  $androidTitle"
            }
        }
    }

    val resolvedBody = when (viewMode) {
        LightspeedLanguageEngine.LanguageMode.VESSEL_LORE -> lsString(entry.vesselLoreRes)
        LightspeedLanguageEngine.LanguageMode.CO_PILOT,
        LightspeedLanguageEngine.LanguageMode.CLEAR_COMMS -> lsString(entry.androidUtilityRes)
    }

    val dynamicOverscrollNote = entry.dynamicOverscrollTarget?.let { target ->
        resolveDynamicOverscrollHint(context, target)
    }

    val diffAccent = when (entry.difficulty) {
        GuidebookDifficulty.BASICS -> lsColors.accentOk
        GuidebookDifficulty.INTERMEDIATE -> lsColors.accentWarn
        GuidebookDifficulty.MASTER -> lsColors.accentDanger
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f))
            .border(0.9.dp, lsColors.borderSubtle.copy(alpha = 0.65f), shape)
    ) {
        // Prominent 124.dp Maglev Visual Stage Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.16f),
                            secondary.copy(alpha = 0.08f),
                            primary.copy(alpha = 0.12f)
                        )
                    )
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawMaglevStageBackdrop(lsColors.textPrimary)
                drawMaglevFeatureVector(
                    entryId = entry.id,
                    primary = primary,
                    secondary = secondary,
                    guide = lsColors.textPrimary
                )
            }

            // Chapter tag (top-start)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.74f))
                    .border(0.6.dp, primary.copy(alpha = 0.32f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = lsString(entry.category.labelRes),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = primary
                )
            }

            // Difficulty tier badge (top-end)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(diffAccent.copy(alpha = 0.18f))
                    .border(0.7.dp, diffAccent.copy(alpha = 0.50f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = lsString(entry.difficulty.labelRes),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = diffAccent
                )
            }
        }

        // Scrollable Full-Text Body (zero ellipsis truncation!) + Bottom-Pinned Action Buttons
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = resolvedTitle,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = lsColors.textPrimary
                )

                Text(
                    text = resolvedBody,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = lsColors.textPrimary.copy(alpha = 0.88f)
                )

                if (!dynamicOverscrollNote.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(primary.copy(alpha = 0.11f))
                            .border(0.7.dp, primary.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = dynamicOverscrollNote,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = primary
                        )
                    }
                }

                val noteRes = entry.noteRes
                if (noteRes != null) {
                    val noteTint = when (entry.noteTone) {
                        GuidebookNoteTone.AMBER -> lsColors.accentWarn
                        GuidebookNoteTone.DANGER -> lsColors.accentDanger
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(noteTint.copy(alpha = 0.12f))
                            .border(0.75.dp, noteTint.copy(alpha = 0.44f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = lsString(noteRes),
                            fontSize = 11.2.sp,
                            lineHeight = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = noteTint
                        )
                    }
                }

                val badgeRes = entry.badgeRes
                if (badgeRes != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(primary.copy(alpha = 0.14f))
                            .border(0.7.dp, primary.copy(alpha = 0.42f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = lsString(badgeRes),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                    }
                }
            }

            if (entry.actions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    entry.actions.forEach { act ->
                        DeckButton(
                            onClick = {
                                executeGuidebookAction(context, act, onDismissSheet, onNavigateToSection)
                            },
                            isActive = true,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            val contentColor = LocalContentColor.current
                            Text(
                                text = lsString(act.labelRes),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMaglevStageBackdrop(guideColor: Color) {
    val step = 18.dp.toPx()
    var x = step
    while (x < size.width) {
        drawLine(
            color = guideColor.copy(alpha = 0.045f),
            start = Offset(x, 0f),
            end = Offset(x, size.height),
            strokeWidth = 0.8.dp.toPx()
        )
        x += step
    }
    drawLine(
        color = guideColor.copy(alpha = 0.08f),
        start = Offset(0f, size.height - 0.8.dp.toPx()),
        end = Offset(size.width, size.height - 0.8.dp.toPx()),
        strokeWidth = 0.8.dp.toPx()
    )
}

private fun DrawScope.drawGuidebookDeviceFrame(
    cx: Float,
    cy: Float,
    width: Float,
    height: Float,
    guide: Color,
    cornerRadius: Float = 8.dp.toPx(),
    showPunchHole: Boolean = true
): Pair<Offset, Size> {
    val tl = Offset(cx - width * 0.5f, cy - height * 0.5f)
    val sz = Size(width, height)
    drawRoundRect(
        color = guide.copy(alpha = 0.06f),
        topLeft = tl,
        size = sz,
        cornerRadius = CornerRadius(cornerRadius)
    )
    drawRoundRect(
        color = guide.copy(alpha = 0.42f),
        topLeft = tl,
        size = sz,
        cornerRadius = CornerRadius(cornerRadius),
        style = Stroke(1.4.dp.toPx())
    )
    if (showPunchHole) {
        drawCircle(
            color = guide.copy(alpha = 0.48f),
            radius = 1.8.dp.toPx(),
            center = Offset(cx, tl.y + 5.dp.toPx())
        )
    }
    return tl to sz
}

private fun DrawScope.drawMaglevFeatureVector(
    entryId: String,
    primary: Color,
    secondary: Color,
    guide: Color
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.54f
    val h = size.height
    val sw = 2.4.dp.toPx()

    when (entryId) {
        "category_cruise" -> {
            val railX = cx + 48.dp.toPx()
            for (i in -2..2) {
                val py = cy + i * 11.dp.toPx()
                drawRoundRect(
                    color = if (i == 0) primary else guide.copy(alpha = 0.25f),
                    topLeft = Offset(railX - 20.dp.toPx(), py - 3.5.dp.toPx()),
                    size = Size(40.dp.toPx(), 7.dp.toPx()),
                    cornerRadius = CornerRadius(3.5.dp.toPx())
                )
            }
            drawLine(secondary, Offset(railX - 28.dp.toPx(), cy), Offset(cx - 48.dp.toPx(), cy), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(color = secondary, radius = 4.dp.toPx(), center = Offset(cx - 48.dp.toPx(), cy))
        }
        "cockpit_hangar" -> {
            val rOut = h * 0.36f
            val rIn = h * 0.20f
            drawCircle(primary.copy(alpha = 0.72f), radius = rOut, center = Offset(cx, cy), style = Stroke(sw))
            drawCircle(secondary.copy(alpha = 0.78f), radius = rIn, center = Offset(cx, cy), style = Stroke(sw * 0.9f))
            for (i in 0 until 8) {
                val a = (2.0 * PI * i / 8.0) - PI / 2.0
                val pt = Offset(cx + (rOut * cos(a)).toFloat(), cy + (rOut * sin(a)).toFloat())
                drawCircle(if (i == 0) secondary else primary, radius = if (i == 0) 4.4.dp.toPx() else 2.8.dp.toPx(), center = pt)
            }
        }
        "search_hub" -> {
            val barW = 148.dp.toPx()
            drawRoundRect(primary.copy(alpha = 0.85f), Offset(cx - barW * 0.5f, cy - 20.dp.toPx()), Size(barW, 17.dp.toPx()), CornerRadius(8.5.dp.toPx()), style = Stroke(sw))
            // 3 tabs: Agenda · Tasks · Notes
            val pillW = 42.dp.toPx()
            val gap = 8.dp.toPx()
            val startX = cx - (pillW * 1.5f + gap)
            for (i in 0..2) {
                drawRoundRect(if (i == 0) secondary else primary.copy(alpha = 0.35f), Offset(startX + i * (pillW + gap), cy + 6.dp.toPx()), Size(pillW, 11.dp.toPx()), CornerRadius(5.5.dp.toPx()))
            }
        }
        "cruise_pin_widgets" -> {
            val gridL = cx - 44.dp.toPx()
            val cell = 22.dp.toPx()
            val gGap = 6.dp.toPx()
            for (r in 0..1) {
                for (c in 0..1) {
                    val isWidget = r == 0 && c == 1
                    drawRoundRect(
                        color = if (isWidget) secondary.copy(alpha = 0.25f) else primary.copy(alpha = 0.16f),
                        topLeft = Offset(gridL + c * (cell + gGap), cy - 22.dp.toPx() + r * (cell + gGap)),
                        size = Size(if (isWidget) cell * 1.8f else cell, cell),
                        cornerRadius = CornerRadius(6.dp.toPx())
                    )
                    drawRoundRect(
                        color = if (isWidget) secondary else primary.copy(alpha = 0.72f),
                        topLeft = Offset(gridL + c * (cell + gGap), cy - 22.dp.toPx() + r * (cell + gGap)),
                        size = Size(if (isWidget) cell * 1.8f else cell, cell),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                        style = Stroke(sw * 0.75f)
                    )
                }
            }
        }
        "cruise_edit_panel" -> {
            val panelW = 128.dp.toPx()
            val panelH = 56.dp.toPx()
            val left = cx - panelW * 0.5f
            val top = cy - panelH * 0.5f
            drawRoundRect(primary.copy(alpha = 0.12f), Offset(left, top), Size(panelW, panelH), CornerRadius(10.dp.toPx()))
            drawRoundRect(primary.copy(alpha = 0.78f), Offset(left, top), Size(panelW, panelH), CornerRadius(10.dp.toPx()), style = Stroke(sw * 0.85f))
            val tabW = 34.dp.toPx()
            for (i in 0..2) {
                drawRoundRect(
                    color = if (i == 0) secondary else guide.copy(alpha = 0.28f),
                    topLeft = Offset(left + 9.dp.toPx() + i * (tabW + 5.dp.toPx()), top + 8.dp.toPx()),
                    size = Size(tabW, 9.dp.toPx()),
                    cornerRadius = CornerRadius(4.5.dp.toPx())
                )
            }
            for (r in 0..1) {
                val ry = top + 28.dp.toPx() + r * 14.dp.toPx()
                drawLine(guide.copy(alpha = 0.35f), Offset(left + 12.dp.toPx(), ry), Offset(left + panelW - 12.dp.toPx(), ry), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        "cockpit_hangar_tuning" -> {
            val r = h * 0.31f
            drawArc(primary.copy(alpha = 0.32f), startAngle = 140f, sweepAngle = 260f, useCenter = false, topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(sw * 1.4f, cap = StrokeCap.Round))
            drawArc(secondary, startAngle = 140f, sweepAngle = 170f, useCenter = false, topLeft = Offset(cx - r, cy - r), size = Size(r * 2f, r * 2f), style = Stroke(sw * 1.5f, cap = StrokeCap.Round))
            val a = (310.0 * PI / 180.0)
            drawCircle(secondary, radius = 5.5.dp.toPx(), center = Offset(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat()))
            drawCircle(primary.copy(alpha = 0.72f), radius = r * 0.42f, center = Offset(cx, cy), style = Stroke(sw * 0.85f))
        }
        "deflectors" -> {
            // Virtual phone frame with Left & Right edge pills + inward & vertical swipe arcs
            val fw = 52.dp.toPx()
            val fh = 74.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            val pillW = 4.dp.toPx()
            val pillH = 26.dp.toPx()
            // Left & right edge pills
            drawRoundRect(primary, Offset(tl.x - 1.dp.toPx(), cy - pillH * 0.5f), Size(pillW, pillH), CornerRadius(2.dp.toPx()))
            drawRoundRect(secondary, Offset(tl.x + fw - pillW + 1.dp.toPx(), cy - pillH * 0.5f), Size(pillW, pillH), CornerRadius(2.dp.toPx()))
            // Inward swipe vector from right edge
            drawLine(secondary, Offset(tl.x + fw - 4.dp.toPx(), cy), Offset(cx + 3.dp.toPx(), cy), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
            drawCircle(secondary, radius = 3.2.dp.toPx(), center = Offset(cx + 3.dp.toPx(), cy))
            // Diagonal up/down fan rays from left edge
            drawLine(primary.copy(alpha = 0.75f), Offset(tl.x + 5.dp.toPx(), cy), Offset(cx - 8.dp.toPx(), cy - 12.dp.toPx()), strokeWidth = sw * 0.75f, cap = StrokeCap.Round)
            drawLine(primary.copy(alpha = 0.75f), Offset(tl.x + 5.dp.toPx(), cy), Offset(cx - 8.dp.toPx(), cy + 12.dp.toPx()), strokeWidth = sw * 0.75f, cap = StrokeCap.Round)
        }
        "canopy" -> {
            // Virtual phone frame highlighting Top Status-Bar Sensor & Bottom Nav-Bar Sensor strips
            val fw = 54.dp.toPx()
            val fh = 74.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, showPunchHole = false)
            // Top sensor bar
            drawRoundRect(primary, Offset(tl.x + 6.dp.toPx(), tl.y + 4.dp.toPx()), Size(fw - 12.dp.toPx(), 6.dp.toPx()), CornerRadius(3.dp.toPx()))
            // Bottom sensor bar
            drawRoundRect(secondary, Offset(tl.x + 8.dp.toPx(), tl.y + fh - 10.dp.toPx()), Size(fw - 16.dp.toPx(), 6.dp.toPx()), CornerRadius(3.dp.toPx()))
            // Horizontal swipe arrows inside screen near top & bottom
            drawLine(primary.copy(alpha = 0.75f), Offset(cx - 12.dp.toPx(), tl.y + 18.dp.toPx()), Offset(cx + 12.dp.toPx(), tl.y + 18.dp.toPx()), strokeWidth = sw * 0.75f, cap = StrokeCap.Round)
            drawCircle(primary, radius = 2.6.dp.toPx(), center = Offset(cx + 12.dp.toPx(), tl.y + 18.dp.toPx()))
            drawLine(secondary.copy(alpha = 0.75f), Offset(cx + 12.dp.toPx(), tl.y + fh - 18.dp.toPx()), Offset(cx - 12.dp.toPx(), tl.y + fh - 18.dp.toPx()), strokeWidth = sw * 0.75f, cap = StrokeCap.Round)
            drawCircle(secondary, radius = 2.6.dp.toPx(), center = Offset(cx - 12.dp.toPx(), tl.y + fh - 18.dp.toPx()))
        }
        "hardware_keys" -> {
            // Virtual phone frame with Hold-and-Shift vertical rail + side hardware rocker keys
            val fw = 50.dp.toPx()
            val fh = 74.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Dashed vertical reposition track on right edge
            val railX = tl.x + fw - 2.dp.toPx()
            drawLine(
                color = primary.copy(alpha = 0.45f),
                start = Offset(railX, tl.y + 12.dp.toPx()),
                end = Offset(railX, tl.y + fh - 12.dp.toPx()),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            )
            // Shifted pill + hold ring
            drawRoundRect(secondary, Offset(railX - 2.dp.toPx(), cy - 12.dp.toPx()), Size(4.dp.toPx(), 18.dp.toPx()), CornerRadius(2.dp.toPx()))
            drawCircle(secondary.copy(alpha = 0.35f), radius = 9.dp.toPx(), center = Offset(railX, cy - 3.dp.toPx()), style = Stroke(1.6.dp.toPx()))
            // Side volume & power hardware buttons outside frame
            drawRoundRect(primary, Offset(tl.x - 4.5.dp.toPx(), cy - 16.dp.toPx()), Size(3.dp.toPx(), 14.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            drawRoundRect(primary.copy(alpha = 0.65f), Offset(tl.x - 4.5.dp.toPx(), cy + 2.dp.toPx()), Size(3.dp.toPx(), 10.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        }
        "deflector_unify_split" -> {
            // Two side-by-side mini device frames: Left = unified full-edge bar, Right = split upper/lower bars
            val fw = 42.dp.toPx()
            val fh = 66.dp.toPx()
            val (tlL, _) = drawGuidebookDeviceFrame(cx - 42.dp.toPx(), cy, fw, fh, guide, cornerRadius = 7.dp.toPx())
            val (tlR, _) = drawGuidebookDeviceFrame(cx + 42.dp.toPx(), cy, fw, fh, guide, cornerRadius = 7.dp.toPx())
            val barW = 4.5.dp.toPx()
            val barH = 40.dp.toPx()
            // Left frame: unified bar
            drawRoundRect(primary, Offset(tlL.x + fw - barW + 1.dp.toPx(), cy - barH * 0.5f), Size(barW, barH), CornerRadius(2.2.dp.toPx()))
            // Center arrow
            drawLine(guide.copy(alpha = 0.55f), Offset(cx - 10.dp.toPx(), cy), Offset(cx + 10.dp.toPx(), cy), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
            drawCircle(secondary, radius = 2.8.dp.toPx(), center = Offset(cx + 10.dp.toPx(), cy))
            // Right frame: split upper (secondary) + lower (primary)
            drawRoundRect(secondary, Offset(tlR.x + fw - barW + 1.dp.toPx(), cy - barH * 0.5f), Size(barW, barH * 0.43f), CornerRadius(2.2.dp.toPx()))
            drawRoundRect(primary, Offset(tlR.x + fw - barW + 1.dp.toPx(), cy + barH * 0.07f), Size(barW, barH * 0.43f), CornerRadius(2.2.dp.toPx()))
        }
        "notch_beacon" -> {
            // Virtual phone frame showing Horizon Rail + tiny Info Beacon micro-pills tucked beside punch-hole
            val fw = 68.dp.toPx()
            val fh = 72.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide, showPunchHole = true)
            // Top Horizon Rail progress line
            drawRoundRect(guide.copy(alpha = 0.25f), Offset(tl.x + 8.dp.toPx(), tl.y + 11.dp.toPx()), Size(fw - 16.dp.toPx(), 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            drawRoundRect(primary, Offset(tl.x + 8.dp.toPx(), tl.y + 11.dp.toPx()), Size((fw - 16.dp.toPx()) * 0.65f, 3.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            // Left & right micro info beacons flanking the punch-hole
            drawRoundRect(secondary, Offset(tl.x + 6.dp.toPx(), tl.y + 3.5.dp.toPx()), Size(16.dp.toPx(), 4.5.dp.toPx()), CornerRadius(2.2.dp.toPx()))
            drawRoundRect(primary, Offset(tl.x + fw - 22.dp.toPx(), tl.y + 3.5.dp.toPx()), Size(16.dp.toPx(), 4.5.dp.toPx()), CornerRadius(2.2.dp.toPx()))
            // Subtle telemetry spark dots in center
            drawRoundRect(primary.copy(alpha = 0.20f), Offset(tl.x + 12.dp.toPx(), cy - 4.dp.toPx()), Size(fw - 24.dp.toPx(), 16.dp.toPx()), CornerRadius(5.dp.toPx()))
            drawCircle(secondary, radius = 3.dp.toPx(), center = Offset(tl.x + 20.dp.toPx(), cy + 4.dp.toPx()))
            drawLine(primary.copy(alpha = 0.72f), Offset(tl.x + 27.dp.toPx(), cy + 4.dp.toPx()), Offset(tl.x + fw - 18.dp.toPx(), cy + 4.dp.toPx()), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
        }
        "battery_exemptions" -> {
            drawRoundRect(primary, Offset(cx - 26.dp.toPx(), cy - 16.dp.toPx()), Size(48.dp.toPx(), 32.dp.toPx()), CornerRadius(7.dp.toPx()), style = Stroke(sw))
            drawRoundRect(primary, Offset(cx + 22.dp.toPx(), cy - 7.dp.toPx()), Size(5.dp.toPx(), 14.dp.toPx()), CornerRadius(2.5.dp.toPx()))
            drawRoundRect(secondary, Offset(cx - 20.dp.toPx(), cy - 10.dp.toPx()), Size(28.dp.toPx(), 20.dp.toPx()), CornerRadius(4.dp.toPx()))
        }
        "morphing_index" -> {
            for (col in 0..1) {
                val x = cx + 22.dp.toPx() + col * 16.dp.toPx()
                for (row in -2..2) {
                    drawCircle(if (col == 0 && row == 0) secondary else primary.copy(alpha = 0.65f), radius = 2.9.dp.toPx(), center = Offset(x, cy + row * 10.dp.toPx()))
                }
            }
            drawRoundRect(secondary.copy(alpha = 0.22f), Offset(cx - 52.dp.toPx(), cy - 15.dp.toPx()), Size(52.dp.toPx(), 30.dp.toPx()), CornerRadius(8.dp.toPx()))
            drawRoundRect(secondary, Offset(cx - 52.dp.toPx(), cy - 15.dp.toPx()), Size(52.dp.toPx(), 30.dp.toPx()), CornerRadius(8.dp.toPx()), style = Stroke(sw * 0.85f))
        }
        "the_rope" -> {
            // Authentic Deflector-tab Morphing Rope: vertical glowing tether + grip beads splitting into Upper/Lower pills
            val fw = 56.dp.toPx()
            val fh = 74.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Vertical tether rope down the center-right of the screen
            val ropeX = cx
            val topY = tl.y + 14.dp.toPx()
            val botY = tl.y + fh - 14.dp.toPx()
            // Upper & lower anchor cards
            drawRoundRect(primary.copy(alpha = 0.85f), Offset(ropeX - 14.dp.toPx(), topY - 4.dp.toPx()), Size(28.dp.toPx(), 9.dp.toPx()), CornerRadius(4.5.dp.toPx()))
            drawRoundRect(secondary.copy(alpha = 0.85f), Offset(ropeX - 14.dp.toPx(), botY - 5.dp.toPx()), Size(28.dp.toPx(), 9.dp.toPx()), CornerRadius(4.5.dp.toPx()))
            // Glowing vertical cord
            drawLine(primary.copy(alpha = 0.72f), Offset(ropeX, topY + 5.dp.toPx()), Offset(ropeX, cy - 5.dp.toPx()), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
            drawLine(secondary.copy(alpha = 0.72f), Offset(ropeX, cy + 5.dp.toPx()), Offset(ropeX, botY - 5.dp.toPx()), strokeWidth = sw * 1.1f, cap = StrokeCap.Round)
            // Center split bead with tap ring
            drawCircle(secondary, radius = 5.dp.toPx(), center = Offset(ropeX, cy))
            drawCircle(primary.copy(alpha = 0.45f), radius = 9.dp.toPx(), center = Offset(ropeX, cy), style = Stroke(1.3.dp.toPx()))
        }
        "culprit_hunter" -> {
            val r = h * 0.29f
            drawCircle(primary.copy(alpha = 0.78f), radius = r, center = Offset(cx - 28.dp.toPx(), cy), style = Stroke(sw))
            drawLine(secondary, Offset(cx - 28.dp.toPx() - r, cy), Offset(cx - 28.dp.toPx() + r, cy), strokeWidth = sw * 0.75f)
            drawLine(secondary, Offset(cx - 28.dp.toPx(), cy - r), Offset(cx - 28.dp.toPx(), cy + r), strokeWidth = sw * 0.75f)
            listOf(0.32f, 0.82f, 0.52f, 0.38f).forEachIndexed { idx, frac ->
                val bh = h * frac * 0.72f
                val bx = cx + 12.dp.toPx() + idx * 13.dp.toPx()
                drawRoundRect(if (idx == 1) secondary else primary.copy(alpha = 0.58f), Offset(bx, cy + r - bh), Size(8.dp.toPx(), bh), CornerRadius(3.5.dp.toPx()))
            }
        }
        "watchdogs_battery" -> {
            val shield = Path().apply {
                moveTo(cx - 26.dp.toPx(), cy - 19.dp.toPx())
                lineTo(cx - 9.dp.toPx(), cy - 12.dp.toPx())
                lineTo(cx - 9.dp.toPx(), cy + 5.dp.toPx())
                lineTo(cx - 26.dp.toPx(), cy + 19.dp.toPx())
                lineTo(cx - 43.dp.toPx(), cy + 5.dp.toPx())
                lineTo(cx - 43.dp.toPx(), cy - 12.dp.toPx())
                close()
            }
            drawPath(shield, color = primary, style = Stroke(sw, join = StrokeJoin.Round))
            drawRoundRect(secondary, Offset(cx + 10.dp.toPx(), cy - 13.dp.toPx()), Size(36.dp.toPx(), 26.dp.toPx()), CornerRadius(6.dp.toPx()), style = Stroke(sw))
            drawRoundRect(secondary, Offset(cx + 46.dp.toPx(), cy - 6.dp.toPx()), Size(4.dp.toPx(), 12.dp.toPx()), CornerRadius(2.dp.toPx()))
        }
        "sonic_deck" -> {
            listOf(0.30f, 0.65f, 0.90f, 0.52f, 0.76f, 0.40f).forEachIndexed { i, f ->
                val bh = h * f * 0.60f
                val bx = cx - 35.dp.toPx() + i * 14.dp.toPx()
                drawLine(if (i % 2 == 0) primary else secondary, Offset(bx, cy + bh * 0.5f), Offset(bx, cy - bh * 0.5f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        "vista_deck" -> {
            drawCircle(primary, radius = 10.dp.toPx(), center = Offset(cx, cy), style = Stroke(sw))
            for (i in 0 until 8) {
                val a = i * (PI / 4.0)
                drawLine(secondary, Offset(cx + (15.dp.toPx() * cos(a)).toFloat(), cy + (15.dp.toPx() * sin(a)).toFloat()), Offset(cx + (22.dp.toPx() * cos(a)).toFloat(), cy + (22.dp.toPx() * sin(a)).toFloat()), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        "astrogation_airlock" -> {
            // Device frame with floating Airlock breathe banner + shield timer ring
            val fw = 56.dp.toPx()
            val fh = 74.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Floating Airlock pause card inside screen
            val cardW = fw - 12.dp.toPx()
            drawRoundRect(primary.copy(alpha = 0.16f), Offset(tl.x + 6.dp.toPx(), cy - 16.dp.toPx()), Size(cardW, 34.dp.toPx()), CornerRadius(7.dp.toPx()))
            drawRoundRect(primary.copy(alpha = 0.85f), Offset(tl.x + 6.dp.toPx(), cy - 16.dp.toPx()), Size(cardW, 34.dp.toPx()), CornerRadius(7.dp.toPx()), style = Stroke(1.6.dp.toPx()))
            // Breathe ring + countdown arc
            val r = 10.dp.toPx()
            drawCircle(guide.copy(alpha = 0.28f), radius = r, center = Offset(cx, cy + 1.dp.toPx()), style = Stroke(2.dp.toPx()))
            drawArc(secondary, startAngle = -90f, sweepAngle = 240f, useCenter = false, topLeft = Offset(cx - r, cy + 1.dp.toPx() - r), size = Size(r * 2f, r * 2f), style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(primary, radius = 3.dp.toPx(), center = Offset(cx, cy + 1.dp.toPx()))
        }
        "app_touch_lock" -> {
            // Device frame with touching fingertip ripple + padlock overlay
            val fw = 56.dp.toPx()
            val fh = 74.dp.toPx()
            drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Padlock upper-center
            drawRoundRect(secondary, Offset(cx - 9.dp.toPx(), cy - 12.dp.toPx()), Size(18.dp.toPx(), 14.dp.toPx()), CornerRadius(4.dp.toPx()), style = Stroke(sw * 0.85f))
            drawArc(primary, startAngle = 180f, sweepAngle = 180f, useCenter = false, topLeft = Offset(cx - 5.5.dp.toPx(), cy - 22.dp.toPx()), size = Size(11.dp.toPx(), 15.dp.toPx()), style = Stroke(sw * 0.85f))
            // Fingertip touching screen below lock + blocked touch ripple rings
            val touchCenter = Offset(cx + 6.dp.toPx(), cy + 14.dp.toPx())
            drawCircle(primary.copy(alpha = 0.25f), radius = 11.dp.toPx(), center = touchCenter, style = Stroke(1.3.dp.toPx()))
            drawCircle(secondary.copy(alpha = 0.75f), radius = 5.5.dp.toPx(), center = touchCenter)
            // Finger silhouette stem
            drawLine(guide.copy(alpha = 0.65f), Offset(touchCenter.x + 4.dp.toPx(), touchCenter.y + 4.dp.toPx()), Offset(touchCenter.x + 12.dp.toPx(), touchCenter.y + 16.dp.toPx()), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        "refueling_bay" -> {
            val r = 20.dp.toPx()
            val diamond = Path().apply {
                moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close()
            }
            val wave = Path().apply {
                moveTo(cx - 72.dp.toPx(), cy + 16.dp.toPx())
                cubicTo(cx - 32.dp.toPx(), cy - 15.dp.toPx(), cx + 16.dp.toPx(), cy - 9.dp.toPx(), cx + 72.dp.toPx(), cy + 8.dp.toPx())
            }
            val ghost = Path().apply {
                moveTo(cx - 72.dp.toPx(), cy + 12.dp.toPx())
                cubicTo(cx - 26.dp.toPx(), cy - 22.dp.toPx(), cx + 22.dp.toPx(), cy - 2.dp.toPx(), cx + 72.dp.toPx(), cy + 14.dp.toPx())
            }
            drawPath(ghost, color = guide.copy(alpha = 0.40f), style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))))
            drawPath(wave, color = secondary.copy(alpha = 0.85f), style = Stroke(sw, cap = StrokeCap.Round))
            drawPath(diamond, color = primary, style = Stroke(sw * 1.1f, join = StrokeJoin.Round))
        }
        "gesture_scrubbers" -> {
            // Device frame with edge pill + precision horizontal scrub rail + fine-tune tick marks
            val fw = 54.dp.toPx()
            val fh = 72.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx - 18.dp.toPx(), cy, fw, fh, guide)
            // Edge pill on right edge of device
            val edgeX = tl.x + fw - 2.dp.toPx()
            drawRoundRect(primary, Offset(edgeX - 2.dp.toPx(), cy - 11.dp.toPx()), Size(4.dp.toPx(), 22.dp.toPx()), CornerRadius(2.dp.toPx()))
            // Horizontal scrub progress rail inside device
            val railL = tl.x + 8.dp.toPx()
            val railR = edgeX - 6.dp.toPx()
            drawLine(guide.copy(alpha = 0.30f), Offset(railL, cy), Offset(railR, cy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            drawLine(secondary, Offset(railL, cy), Offset(railL + (railR - railL) * 0.64f, cy), strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(secondary, radius = 4.5.dp.toPx(), center = Offset(railL + (railR - railL) * 0.64f, cy))
            // Magnified calibration precision ruler beside device
            val calX = cx + 32.dp.toPx()
            drawRoundRect(primary.copy(alpha = 0.14f), Offset(calX - 12.dp.toPx(), cy - 18.dp.toPx()), Size(28.dp.toPx(), 36.dp.toPx()), CornerRadius(6.dp.toPx()))
            drawRoundRect(primary.copy(alpha = 0.72f), Offset(calX - 12.dp.toPx(), cy - 18.dp.toPx()), Size(28.dp.toPx(), 36.dp.toPx()), CornerRadius(6.dp.toPx()), style = Stroke(1.3.dp.toPx()))
            for (t in -2..2) {
                val ty = cy + t * 5.5.dp.toPx()
                val tw = if (t == 0) 14.dp.toPx() else 8.dp.toPx()
                drawLine(if (t == 0) secondary else primary.copy(alpha = 0.65f), Offset(calX - tw * 0.5f + 2.dp.toPx(), ty), Offset(calX + tw * 0.5f + 2.dp.toPx(), ty), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        "synthetic_gravity" -> {
            // Portrait frame + landscape ghost frame + rotation snap arc
            drawGuidebookDeviceFrame(cx - 24.dp.toPx(), cy, 38.dp.toPx(), 58.dp.toPx(), guide, cornerRadius = 6.dp.toPx())
            drawGuidebookDeviceFrame(cx + 28.dp.toPx(), cy + 4.dp.toPx(), 58.dp.toPx(), 38.dp.toPx(), primary, cornerRadius = 6.dp.toPx(), showPunchHole = false)
            // Rotation arc bridging portrait -> landscape
            val arcR = 16.dp.toPx()
            drawArc(secondary, startAngle = -140f, sweepAngle = 110f, useCenter = false, topLeft = Offset(cx - arcR, cy - 28.dp.toPx()), size = Size(arcR * 2f, arcR * 2f), style = Stroke(sw * 0.9f, cap = StrokeCap.Round))
            drawCircle(secondary, radius = 3.2.dp.toPx(), center = Offset(cx + 13.dp.toPx(), cy - 20.dp.toPx()))
        }
        "shizuku_jettison" -> {
            // Device frame with an app card cleanly folding away + check badge
            val fw = 56.dp.toPx()
            val fh = 72.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Folding app card
            drawRoundRect(primary.copy(alpha = 0.22f), Offset(tl.x + 10.dp.toPx(), cy - 16.dp.toPx()), Size(fw - 20.dp.toPx(), 24.dp.toPx()), CornerRadius(5.dp.toPx()))
            drawRoundRect(primary, Offset(tl.x + 10.dp.toPx(), cy - 16.dp.toPx()), Size(fw - 20.dp.toPx(), 24.dp.toPx()), CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            // Clean upward dismiss chevron + checkmark
            val check = Path().apply {
                moveTo(cx - 6.dp.toPx(), cy + 16.dp.toPx())
                lineTo(cx - 1.dp.toPx(), cy + 21.dp.toPx())
                lineTo(cx + 8.dp.toPx(), cy + 12.dp.toPx())
            }
            drawPath(check, color = secondary, style = Stroke(sw * 0.95f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        "vault" -> {
            // Phone + Tablet synced via bidirectional Config Vault JSON arrows
            drawGuidebookDeviceFrame(cx - 46.dp.toPx(), cy, 32.dp.toPx(), 54.dp.toPx(), primary, cornerRadius = 6.dp.toPx())
            drawGuidebookDeviceFrame(cx + 44.dp.toPx(), cy, 52.dp.toPx(), 40.dp.toPx(), secondary, cornerRadius = 6.dp.toPx(), showPunchHole = false)
            // Center vault badge + sync lines
            drawLine(primary, Offset(cx - 24.dp.toPx(), cy - 5.dp.toPx()), Offset(cx + 12.dp.toPx(), cy - 5.dp.toPx()), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
            drawCircle(primary, radius = 2.6.dp.toPx(), center = Offset(cx + 12.dp.toPx(), cy - 5.dp.toPx()))
            drawLine(secondary, Offset(cx + 12.dp.toPx(), cy + 6.dp.toPx()), Offset(cx - 24.dp.toPx(), cy + 6.dp.toPx()), strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
            drawCircle(secondary, radius = 2.6.dp.toPx(), center = Offset(cx - 24.dp.toPx(), cy + 6.dp.toPx()))
        }
        "system_overrides" -> {
            // Device frame with Shizuku terminal chevron >_ + 3 quick-override toggle pills
            val fw = 62.dp.toPx()
            val fh = 72.dp.toPx()
            val (tl, _) = drawGuidebookDeviceFrame(cx, cy, fw, fh, guide)
            // Terminal chevron >_
            val chev = Path().apply {
                moveTo(tl.x + 12.dp.toPx(), tl.y + 14.dp.toPx())
                lineTo(tl.x + 18.dp.toPx(), tl.y + 18.dp.toPx())
                lineTo(tl.x + 12.dp.toPx(), tl.y + 22.dp.toPx())
            }
            drawPath(chev, color = secondary, style = Stroke(sw * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(primary, Offset(tl.x + 22.dp.toPx(), tl.y + 22.dp.toPx()), Offset(tl.x + 32.dp.toPx(), tl.y + 22.dp.toPx()), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
            // 3 override switch pills
            for (r in 0..2) {
                val py = tl.y + 32.dp.toPx() + r * 11.dp.toPx()
                val active = r != 1
                drawLine(guide.copy(alpha = 0.45f), Offset(tl.x + 11.dp.toPx(), py), Offset(tl.x + 33.dp.toPx(), py), strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                drawRoundRect(if (active) primary.copy(alpha = 0.35f) else guide.copy(alpha = 0.18f), Offset(tl.x + 38.dp.toPx(), py - 4.dp.toPx()), Size(14.dp.toPx(), 8.dp.toPx()), CornerRadius(4.dp.toPx()))
                drawCircle(if (active) secondary else guide.copy(alpha = 0.55f), radius = 3.dp.toPx(), center = Offset(if (active) tl.x + 48.dp.toPx() else tl.x + 42.dp.toPx(), py))
            }
        }
        else -> {
            drawRoundRect(primary.copy(alpha = 0.78f), Offset(cx - 48.dp.toPx(), cy - 15.dp.toPx()), Size(96.dp.toPx(), 30.dp.toPx()), CornerRadius(9.dp.toPx()), style = Stroke(sw))
            drawLine(secondary, Offset(cx - 28.dp.toPx(), cy), Offset(cx + 28.dp.toPx(), cy), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(secondary, radius = 4.5.dp.toPx(), center = Offset(cx + 28.dp.toPx(), cy))
        }
    }
}
