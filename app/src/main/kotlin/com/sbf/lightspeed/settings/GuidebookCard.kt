package com.sbf.lightspeed.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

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
 * Full-page editorial Chapter Book card inside HorizontalPager:
 * - Adapts automatically between a monumental top-stage phone layout and a spacious 2-pane
 *   split layout on wide screens / tablets (`maxWidth >= 520.dp`).
 * - Clean inline metadata line (chapter + tier accent dot + tabular page number) with zero
 *   stamped corner pills over artwork.
 * - High-contrast Glass Lava & Light/Dark theme readability with crisp top-lit hairline framing.
 * - Zero text truncation + bottom-pinned catapult action dock.
 */
@Composable
internal fun GuidebookCard(
    context: Context,
    entry: GuidebookEntry,
    viewMode: LightspeedLanguageEngine.LanguageMode,
    pageNumber: Int = 1,
    totalPages: Int = 1,
    @Suppress("UNUSED_PARAMETER") isActivePage: Boolean = true,
    onDismissSheet: () -> Unit,
    onNavigateToSection: (tabIndex: Int, sectionKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val isDark = lsColors.textPrimary.luminance() > 0.5f
    val shape = RoundedCornerShape(20.dp)

    val vesselTitle = lsString(entry.vesselTitleRes)
    val androidTitle = lsString(entry.androidTitleRes)
    val primaryTitle = when (viewMode) {
        LightspeedLanguageEngine.LanguageMode.CLEAR_COMMS -> androidTitle
        LightspeedLanguageEngine.LanguageMode.VESSEL_LORE,
        LightspeedLanguageEngine.LanguageMode.CO_PILOT -> vesselTitle
    }
    val secondaryTitle = if (
        viewMode == LightspeedLanguageEngine.LanguageMode.CO_PILOT &&
        !vesselTitle.equals(androidTitle, ignoreCase = true)
    ) {
        androidTitle
    } else {
        null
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

    val cardFill = if (isDark) {
        lsColors.dialogSurface.copy(alpha = 0.58f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
    }
    val cardBorder = Brush.verticalGradient(
        colors = listOf(
            lsColors.textPrimary.copy(alpha = if (isDark) 0.22f else 0.16f),
            lsColors.borderSubtle.copy(alpha = if (isDark) 0.45f else 0.35f)
        )
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clip(shape)
            .background(cardFill)
            .border(0.95.dp, cardBorder, shape)
    ) {
        val isSplitPane = maxWidth >= 520.dp
        val isShortStage = maxHeight < 340.dp

        if (isSplitPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                GuidebookDiagramStage(
                    entryId = entry.id,
                    tierAccent = diffAccent,
                    isSplitPane = true,
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight()
                )
                GuidebookCardEditorialPane(
                    context = context,
                    entry = entry,
                    primaryTitle = primaryTitle,
                    secondaryTitle = secondaryTitle,
                    bodyText = resolvedBody,
                    dynamicOverscrollNote = dynamicOverscrollNote,
                    diffAccent = diffAccent,
                    pageNumber = pageNumber,
                    totalPages = totalPages,
                    isWide = true,
                    onDismissSheet = onDismissSheet,
                    onNavigateToSection = onNavigateToSection,
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight()
                )
            }
        } else {
            val stageHeight = if (isShortStage) 104.dp else 148.dp
            Column(modifier = Modifier.fillMaxSize()) {
                GuidebookDiagramStage(
                    entryId = entry.id,
                    tierAccent = diffAccent,
                    isSplitPane = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageHeight)
                )
                GuidebookCardEditorialPane(
                    context = context,
                    entry = entry,
                    primaryTitle = primaryTitle,
                    secondaryTitle = secondaryTitle,
                    bodyText = resolvedBody,
                    dynamicOverscrollNote = dynamicOverscrollNote,
                    diffAccent = diffAccent,
                    pageNumber = pageNumber,
                    totalPages = totalPages,
                    isWide = false,
                    onDismissSheet = onDismissSheet,
                    onNavigateToSection = onNavigateToSection,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

@Composable
private fun GuidebookCardEditorialPane(
    context: Context,
    entry: GuidebookEntry,
    primaryTitle: String,
    secondaryTitle: String?,
    bodyText: String,
    dynamicOverscrollNote: String?,
    diffAccent: Color,
    pageNumber: Int,
    totalPages: Int,
    isWide: Boolean,
    onDismissSheet: () -> Unit,
    onNavigateToSection: (tabIndex: Int, sectionKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val hPad = if (isWide) 20.dp else 16.dp
    val vPad = if (isWide) 18.dp else 14.dp

    Column(
        modifier = modifier.padding(horizontal = hPad, vertical = vPad),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Scrollable reading body (zero ellipsis truncation)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Clean editorial metadata line (no stamped corner pills over artwork)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(diffAccent)
                    )
                    Text(
                        text = lsString(entry.category.labelRes),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = lsColors.textSecondary,
                        maxLines = 1
                    )
                    Text(
                        text = "·",
                        fontSize = 11.5.sp,
                        color = lsColors.textSecondary.copy(alpha = 0.5f)
                    )
                    Text(
                        text = lsString(entry.difficulty.labelRes),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = diffAccent,
                        maxLines = 1
                    )
                }

                Text(
                    text = "%02d / %02d".format(pageNumber, totalPages),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = lsColors.textSecondary.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                )
            }

            // Title block (strict hierarchy: bold headline + optional Clear Comms secondary line)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = primaryTitle,
                    fontSize = if (isWide) 20.sp else 18.sp,
                    lineHeight = if (isWide) 25.sp else 23.sp,
                    letterSpacing = (-0.3).sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = lsColors.textPrimary
                )
                if (secondaryTitle != null) {
                    Text(
                        text = secondaryTitle,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primary
                    )
                }
            }

            // Breathable body prose
            Text(
                text = bodyText,
                fontSize = if (isWide) 14.sp else 13.5.sp,
                lineHeight = if (isWide) 21.sp else 20.sp,
                color = lsColors.textPrimary.copy(alpha = 0.90f)
            )

            // Editorial left-bar callouts (RTL-safe Row start bar)
            if (!dynamicOverscrollNote.isNullOrBlank()) {
                GuidebookEditorialCallout(
                    text = dynamicOverscrollNote,
                    accent = primary
                )
            }

            val noteRes = entry.noteRes
            if (noteRes != null) {
                val noteTint = when (entry.noteTone) {
                    GuidebookNoteTone.AMBER -> lsColors.accentWarn
                    GuidebookNoteTone.DANGER -> lsColors.accentDanger
                }
                GuidebookEditorialCallout(
                    text = lsString(noteRes),
                    accent = noteTint
                )
            }

            val badgeRes = entry.badgeRes
            if (badgeRes != null) {
                GuidebookEditorialCallout(
                    text = lsString(badgeRes),
                    accent = primary,
                    monospace = true
                )
            }
        }

        // Bottom-pinned catapult action dock
        if (entry.actions.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider(
                    color = lsColors.textPrimary.copy(alpha = 0.10f),
                    thickness = 0.6.dp
                )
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
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            val contentColor = LocalContentColor.current
                            Text(
                                text = lsString(act.labelRes),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidebookEditorialCallout(
    text: String,
    accent: Color,
    monospace: Boolean = false
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(accent.copy(alpha = 0.11f)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent)
        )
        Text(
            text = text,
            fontSize = if (monospace) 11.5.sp else 12.sp,
            lineHeight = 17.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
        )
    }
}
