package com.sbf.lightspeed

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.DeckDialog
import com.sbf.lightspeed.settings.verticalScrollWithEdgeFade
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens
import kotlinx.coroutines.delay

/**
 * Compact Top Header + Integrated Slim Search & Inline "None" Chip for Action Selection Menu / Cockpit Gear Picker.
 *
 * Eliminates the old 1/3-card vertical bloat (bulky 56dp TextField + giant 2-line None card +
 * permanent yellow Deep Activities banner) and collapses into a single ultra-slim 38dp header row
 * in phone landscape so 85%+ of the window height belongs to the actual action & app list.
 */
@Composable
internal fun CockpitGearPickerCompactTopSection(
    isSingleSelect: Boolean,
    singleSelectTitle: String,
    ringIndex: Int,
    isSplitMode: Boolean,
    profileName: String,
    selectedCount: Int,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    showInlineNoneChip: Boolean,
    isNoneSelected: Boolean,
    onSelectNone: () -> Unit,
    dynamicPrimary: Color,
    dynamicSecondary: Color,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isCompactLandscape = config.screenWidthDp > config.screenHeightDp && config.screenHeightDp < 540
    val lsColors = LightspeedStyle.colors
    val localeState = LightspeedLocaleEngine.state
    val isArabicScript = localeState.primary == LightspeedLocaleEngine.AppLanguage.AR
    val activeLayoutDir = LocalLayoutDirection.current
    val tipLayoutDir = if (isArabicScript) LayoutDirection.Rtl else activeLayoutDir

    val baseSubtitle = remember(isSingleSelect, isSplitMode, profileName, selectedCount, localeState) {
        if (isSingleSelect) {
            if (isSplitMode) lsString(R.string.picker_gear_tap_short) else lsString(R.string.picker_gear_tap_full)
        } else {
            lsString(R.string.picker_gear_profile, profileName, selectedCount)
        }
    }
    val resolvedTips = remember(baseSubtitle, localeState) {
        listOf(
            baseSubtitle,
            lsString(R.string.picker_tip_pin),
            lsString(R.string.picker_tip_activities),
            lsString(R.string.picker_tip_direct_call),
            lsString(R.string.picker_tip_accordion_mode),
            lsString(R.string.picker_tip_fast_scroll)
        )
    }

    var tipIndex by remember { mutableIntStateOf(0) }
    var showAllPickerTipsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(resolvedTips.size) {
        while (true) {
            delay(5200L)
            tipIndex = (tipIndex + 1) % resolvedTips.size
        }
    }

    val safeTipIndex = tipIndex % resolvedTips.size
    val resolvedTitle = if (isSingleSelect) {
        singleSelectTitle
    } else {
        "Assign to Gear ${ringIndex + 1} (${if (ringIndex == 0) "Outer" else "Inner"})"
    }

    if (isCompactLandscape) {
        // Single 38dp row in landscape: [Title] + [Tips ?] + [Expanding Search Pill] + [None Chip] + [Minimal Close]
        // Title uses natural widthIn(max) so Search Pill gets 100% of remaining weight, pinning None & Close flush top-right.
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = resolvedTitle,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp)
            )
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.06f))
                    .clickable {
                        LightspeedHapticEngine.tick(context)
                        showAllPickerTipsDialog = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = dynamicSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
            CockpitSlimSearchPill(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.weight(1f)
            )
            if (showInlineNoneChip) {
                CockpitCompactNoneChip(
                    isSelected = isNoneSelected,
                    dynamicPrimary = dynamicPrimary,
                    onSelectNone = onSelectNone
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onCloseClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close",
                    tint = lsColors.textPrimary.copy(alpha = 0.78f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    } else {
        // Sleek 2-row Portrait / Tablet header:
        // Row 1: Title + 1-line rotating tip + Close X
        // Row 2: Slim 38dp Search Pill + compact inline [None] chip (zero giant 2-line None card, zero sticky yellow banner)
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = resolvedTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = lsColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides tipLayoutDir) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    LightspeedHapticEngine.tick(context)
                                    showAllPickerTipsDialog = true
                                }
                                .padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "✦",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = dynamicSecondary
                            )
                            AnimatedContent(
                                targetState = resolvedTips[safeTipIndex],
                                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                                modifier = Modifier.weight(1f),
                                label = "picker_header_tip"
                            ) { tipText ->
                                Text(
                                    text = tipText,
                                    fontSize = 11.sp,
                                    lineHeight = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = dynamicSecondary
                                )
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCloseClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = lsColors.textPrimary.copy(alpha = 0.78f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                CockpitSlimSearchPill(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    modifier = Modifier.weight(1f)
                )
                if (showInlineNoneChip) {
                    CockpitCompactNoneChip(
                        isSelected = isNoneSelected,
                        dynamicPrimary = dynamicPrimary,
                        onSelectNone = onSelectNone
                    )
                }
            }
        }
    }

    if (showAllPickerTipsDialog) {
        DeckDialog(
            onDismissRequest = { showAllPickerTipsDialog = false },
            scrollable = false,
            title = {
                Text(
                    text = lsString(R.string.picker_tip_all_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                CompositionLocalProvider(LocalLayoutDirection provides tipLayoutDir) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScrollWithEdgeFade(topFeatherDp = 16.dp, bottomFeatherDp = 18.dp)
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        resolvedTips.forEach { tip ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(lsColors.textPrimary.copy(alpha = 0.05f))
                                    .border(0.7.dp, dynamicSecondary.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "✦",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = dynamicSecondary
                                )
                                Text(
                                    text = tip,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    color = lsColors.textPrimary.copy(alpha = 0.90f),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                DeckButton(
                    text = lsString(R.string.ls_close),
                    onClick = { showAllPickerTipsDialog = false },
                    isActive = true
                )
            }
        )
    }
}

@Composable
private fun CockpitSlimSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val pillShape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(pillShape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.8.dp, lsColors.textPrimary.copy(alpha = 0.11f), pillShape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = lsColors.textPrimary.copy(alpha = 0.58f),
            modifier = Modifier.size(16.dp)
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = lsString(R.string.picker_gear_search),
                    color = lsColors.textPrimary.copy(alpha = 0.42f),
                    fontSize = 12.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(lsColors.accent),
                textStyle = TextStyle(
                    color = lsColors.textPrimary,
                    fontSize = 12.5.sp
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = lsColors.textPrimary.copy(alpha = 0.65f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun CockpitCompactNoneChip(
    isSelected: Boolean,
    dynamicPrimary: Color,
    onSelectNone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val chipShape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(chipShape)
            .background(
                if (isSelected) dynamicPrimary.copy(alpha = 0.24f)
                else lsColors.textPrimary.copy(alpha = 0.05f)
            )
            .border(
                width = if (isSelected) 1.1.dp else 0.8.dp,
                color = if (isSelected) dynamicPrimary.copy(alpha = 0.72f)
                else lsColors.textPrimary.copy(alpha = 0.12f),
                shape = chipShape
            )
            .clickable { onSelectNone() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Block,
            contentDescription = null,
            tint = if (isSelected) dynamicPrimary else LightspeedTokens.StatusErrorSoft,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = lsString(R.string.cc_common_none),
            color = if (isSelected) lsColors.textPrimary else lsColors.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/**
 * Bottom Save / Cancel action bar for multi-select gear ring payload configuration.
 */
@Composable
internal fun CockpitGearPickerBottomBar(
    selectedCount: Int,
    dynamicPrimary: Color,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalConfiguration.current
    val isCompactLandscape = config.screenWidthDp > config.screenHeightDp && config.screenHeightDp < 540
    val barHeight = if (isCompactLandscape) 38.dp else 44.dp
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (isCompactLandscape) 8.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier
                .weight(1f)
                .height(barHeight),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, lsColors.textPrimary.copy(alpha = 0.20f))
        ) {
            Text(lsString(R.string.cc_common_cancel), color = lsColors.textPrimary.copy(alpha = 0.8f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }

        Button(
            onClick = onSave,
            colors = ButtonDefaults.buttonColors(containerColor = dynamicPrimary),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .height(barHeight)
        ) {
            Text(lsString(R.string.picker_save_cnt, selectedCount), color = lsColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}
