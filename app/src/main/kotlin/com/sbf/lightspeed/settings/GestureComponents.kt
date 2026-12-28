package com.sbf.lightspeed.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.CockpitGearPickerActivity
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.ActionMethods
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedOrientationEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.TacticalToolItem
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LocalDeckTheme

/**
 * Tactical gesture mapping row integrating optical glass badges, gesture tracers,
 * and contextual micro-controls for gestures across the avionics deck.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
val LocalGesturePickerLauncher = staticCompositionLocalOf<((Intent, () -> Unit) -> Unit)?> { null }

@Composable
fun GestureMappingRow(
    context: Context,
    prefs: SharedPreferences,
    direction: ArrowDirection,
    isHold: Boolean,
    keyResName: String,
    defaultTitle: String,
    options: List<String>,
    labelCache: Map<String, String>,
    showMediaQuickAccess: Boolean = false,
    showToolsQuickAccess: Boolean = false,
    showBottomSensorQuickAccess: Boolean = false,
    installedTools: List<TacticalToolItem> = emptyList(),
    badgeText: String? = null,
    customLeading: (@Composable () -> Unit)? = null,
    showMooringRope: Boolean = false,
    isMooringTied: Boolean = true,
    onToggleMooring: ((Boolean) -> Unit)? = null,
    onMirrorMooring: (() -> Unit)? = null
) {
    val lsColors = LightspeedStyle.colors
    val activeSnapshot = LocalDeckTheme.current
    val opticalColors = activeSnapshot.resolveOpticalColors()
    val readableTint = opticalColors.readableTintColor
    val key = remember(keyResName) { resKey(context, keyResName) }
    val defaultAction = remember(key) { LightspeedActionRegistry.getDefaultActionForGestureKey(key) }
    var currentRawValue by remember { mutableStateOf(prefs.getString(key, defaultAction) ?: defaultAction) }
    var showScrubMenu by remember { mutableStateOf(false) }

    val sharedPickerLauncher = LocalGesturePickerLauncher.current
    val fallbackPickerLauncher = if (sharedPickerLauncher == null) {
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                currentRawValue = prefs.getString(key, defaultAction) ?: defaultAction
            }
        }
    } else null

    val localeState = LightspeedLocaleEngine.state
    val cachedLabel by remember(currentRawValue, labelCache) {
        derivedStateOf { labelCache[currentRawValue] }
    }
    val activeLabel = remember(currentRawValue, cachedLabel, localeState) {
        if (currentRawValue.isBlank() || currentRawValue == "none") {
            lsString(R.string.cc_common_none)
        } else if (currentRawValue.startsWith("shortcut:") || currentRawValue.startsWith("caller;")) {
            val resolved = LightspeedShortcutManager.resolveLabel(context, currentRawValue)
            if (resolved.isNotBlank()) resolved else (cachedLabel ?: currentRawValue)
        } else {
            cachedLabel ?: currentRawValue
        }
    }

    val gravityBucket = when (currentRawValue) {
        "system:gravity_override_portrait", "system:orientation_portrait" ->
            LightspeedOrientationEngine.AttitudeBucket.STRICT_PORTRAIT
        "system:gravity_override_sensor_portrait", "system:orientation_sensor_portrait" ->
            LightspeedOrientationEngine.AttitudeBucket.SENSOR_PORTRAIT
        "system:gravity_override_landscape" ->
            LightspeedOrientationEngine.AttitudeBucket.SENSOR_LANDSCAPE
        "system:gravity_override_360", "system:orientation_sensor_360" ->
            LightspeedOrientationEngine.AttitudeBucket.SENSOR_360
        else -> null
    }

    val isOrientationAction = currentRawValue == "system:auto_rotate_toggle" ||
            currentRawValue == "system:gravity_override_360" ||
            currentRawValue == "system:gravity_override_portrait" ||
            currentRawValue == "system:gravity_override_sensor_portrait" ||
            currentRawValue == "system:gravity_override_landscape"

    val isScrubAction = direction == ArrowDirection.SCRUB ||
            direction == ArrowDirection.SCRUB_LEFT ||
            direction == ArrowDirection.SCRUB_RIGHT

    val isMethodAction = ActionMethods.isMethodAction(currentRawValue)
    val isSearchHubAction = com.sbf.lightspeed.search.SearchHubTarget.isSearchHubToken(currentRawValue)
    val isActionSwapAction = currentRawValue == "system:temp_action_swap"
    val isBotMacroAction = currentRawValue.startsWith("bot:macro_")
    val isTrackpadAction = currentRawValue == "system:toggle_trackpad" || currentRawValue == "system:trackpad_settings"
    var swapChipTick by remember { mutableIntStateOf(0) }

    val hasControls = showMediaQuickAccess ||
            showToolsQuickAccess ||
            showBottomSensorQuickAccess ||
            isHold ||
            isOrientationAction ||
            isMethodAction ||
            isSearchHubAction ||
            isActionSwapAction ||
            isBotMacroAction ||
            isTrackpadAction ||
            (gravityBucket != null) ||
            (currentRawValue == "system:screen_timeout") ||
            (currentRawValue == "system:brightness") ||
            (currentRawValue == "system:volume") ||
            (currentRawValue == "system:scroll_scrub") ||
            (currentRawValue == "system:scrub_gravity") ||
            (currentRawValue == "system:media_scrubber") ||
            (currentRawValue == "system:media_skip_forward" || currentRawValue == "system:media_skip_backward")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.3f))
    ) {
        if (showMooringRope && onToggleMooring != null) {
            Spacer(modifier = Modifier.height(5.dp))
            M3RowMooringRope(
                context = context,
                isTied = isMooringTied,
                onToggle = onToggleMooring,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                onMirror = onMirrorMooring
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (isScrubAction) {
                        showScrubMenu = true
                    } else {
                        val intent = Intent(context, CockpitGearPickerActivity::class.java).apply {
                            putExtra("SINGLE_SELECT_PREF_KEY", key)
                            putExtra("SINGLE_SELECT_TITLE", lsString(R.string.gest_action_picker_title, defaultTitle))
                            putExtra("IS_HOLD_GESTURE", isHold || isScrubAction)
                        }
                        val onPicked = {
                            currentRawValue = prefs.getString(key, defaultAction) ?: defaultAction
                        }
                        if (sharedPickerLauncher != null) {
                            sharedPickerLauncher(intent, onPicked)
                        } else {
                            fallbackPickerLauncher?.launch(intent)
                        }
                    }
                }
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = if (showMooringRope) 3.dp else 12.dp,
                    bottom = 12.dp
                )
        ) {
            // Line 1 & Line 2: Gesture Tracer Icon / Monospace Badge + Full-Width Title & Subtitle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (customLeading != null) {
                    Box(modifier = Modifier.wrapContentWidth()) {
                        customLeading()
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                } else if (!badgeText.isNullOrBlank()) {
                    val badgeShape = RoundedCornerShape((activeSnapshot.cornerRadiusDp * 0.28f).coerceIn(6f, 8f).dp)
                    Box(
                        modifier = Modifier
                            .wrapContentWidth()
                            .clip(badgeShape)
                            .border(
                                BorderStroke(
                                    (activeSnapshot.borderWidthDp * 0.75f).coerceIn(0.8f, 1.2f).dp,
                                    opticalColors.borderColor.copy(alpha = 0.5f)
                                ),
                                badgeShape
                            )
                            .background(readableTint.copy(alpha = 0.16f))
                    ) {
                        Text(
                            text = badgeText,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = readableTint,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                } else {
                    val resolvedDirection = if (direction == ArrowDirection.SCRUB) {
                        if (keyResName.contains("LEFT", ignoreCase = true)) ArrowDirection.SCRUB_RIGHT else ArrowDirection.SCRUB_LEFT
                    } else {
                        direction
                    }
                    GestureTrailTracer(resolvedDirection, isHold, readableTint, Modifier.size(32.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 2.dp)
                ) {
                    Text(
                        text = defaultTitle,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = lsColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = activeLabel,
                        fontSize = 11.sp,
                        color = readableTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Line 3: Single-row horizontally scrollable action chips & dropdowns with smooth edge fade
            if (hasControls) {
                val contextualGestureChips: @Composable RowScope.() -> Unit = {
                    if (showMediaQuickAccess) {
                        GestureMediaQuickAccessControl(
                            context = context,
                            prefs = prefs,
                            key = key,
                            currentRawValue = currentRawValue,
                            onActionSelected = { currentRawValue = it },
                            activeSnapshot = activeSnapshot,
                            allowScrub = isHold || isScrubAction
                        )
                    }
                    if (showToolsQuickAccess && installedTools.isNotEmpty()) {
                        GestureToolsQuickAccessControl(context, prefs, key, currentRawValue, installedTools, { currentRawValue = it }, activeSnapshot)
                    }
                    if (showBottomSensorQuickAccess) {
                        GestureBottomSensorSubChips(context, prefs, key, currentRawValue, { currentRawValue = it }, activeSnapshot)
                    }
                    if (isOrientationAction) {
                        GestureOrientationModeControl(context, currentRawValue, activeSnapshot)
                        if (currentRawValue != "system:scrub_gravity") {
                            GestureHudStyleDropdown(context, prefs, key, currentRawValue, activeSnapshot)
                            GestureHudThemeToggleChip(
                                context = context,
                                prefs = prefs,
                                key = key,
                                currentRawValue = currentRawValue,
                                activeSnapshot = activeSnapshot
                            )
                        }
                    }
                    if (gravityBucket != null) {
                        GestureGravityAppControl(context, prefs, gravityBucket, activeSnapshot)
                    }
                    if (isMethodAction) {
                        GestureActionMethodControl(context, currentRawValue, activeSnapshot, opticalColors, readableTint)
                    }
                    if (isSearchHubAction) {
                        GestureSearchHubTargetControl(
                            context = context,
                            prefs = prefs,
                            key = key,
                            currentRawValue = currentRawValue,
                            onActionSelected = { currentRawValue = it },
                            activeSnapshot = activeSnapshot
                        )
                    }
                    if (isActionSwapAction) {
                        @Suppress("UNUSED_EXPRESSION") swapChipTick
                        val dur = prefs.getInt(LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC, 5).coerceIn(3, 60)
                        val scope = prefs.getString(
                            LightspeedPreferences.KEY_ACTION_SWAP_SCOPE,
                            LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
                        ) ?: LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
                        val scopeLabel = when (scope) {
                            LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS -> lsString(R.string.action_swap_scope_sensors)
                            LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH -> lsString(R.string.action_swap_scope_both)
                            else -> lsString(R.string.action_swap_scope_deflectors)
                        }
                        DeckSubChip(
                            text = "${dur}s",
                            icon = Icons.Default.Tune,
                            isActive = true,
                            snapshot = activeSnapshot,
                            onClick = {
                                val presets = listOf(5, 10, 15, 30)
                                val next = presets.firstOrNull { it > dur } ?: presets.first()
                                prefs.edit().putInt(LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC, next).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                                swapChipTick++
                            }
                        )
                        DeckSubChip(
                            text = scopeLabel,
                            icon = Icons.Default.Tune,
                            isActive = true,
                            snapshot = activeSnapshot,
                            onClick = {
                                val nextScope = when (scope) {
                                    LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS -> LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS
                                    LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS -> LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH
                                    else -> LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
                                }
                                prefs.edit().putString(LightspeedPreferences.KEY_ACTION_SWAP_SCOPE, nextScope).apply()
                                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                                swapChipTick++
                            }
                        )
                    }
                    if (isBotMacroAction) {
                        val botId = currentRawValue.removePrefix("bot:macro_").toIntOrNull() ?: 1
                        DeckSubChip(
                            text = lsString(R.string.picker_macro_live_edit_chip),
                            icon = Icons.Default.Edit,
                            isActive = true,
                            snapshot = activeSnapshot,
                            onClick = {
                                val editIntent = Intent(context, com.sbf.lightspeed.system.bot.BotMacroEditorDialog::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    putExtra(com.sbf.lightspeed.system.bot.BotMacroEditorDialog.EXTRA_BOT_ID, botId)
                                }
                                context.startActivity(editIntent)
                            }
                        )
                    }
                    if (isTrackpadAction) {
                        DeckSubChip(
                            text = lsString(R.string.picker_trackpad_live_edit_chip),
                            icon = Icons.Default.Tune,
                            isActive = true,
                            snapshot = activeSnapshot,
                            onClick = {
                                CentralCommandActivity.launch(
                                    context = context,
                                    targetTab = 2,
                                    targetSection = "cybernetic_trackpad"
                                )
                            }
                        )
                    }
                    if (isHold) {
                        GestureHoldDurationControl(context, prefs, key, activeSnapshot, opticalColors, readableTint)
                    }
                }

                if (currentRawValue == "system:brightness") {
                    Box(modifier = Modifier.padding(top = 6.dp)) {
                        GestureBrightnessDualRowControls(
                            context, prefs, key, currentRawValue, activeSnapshot, opticalColors, readableTint,
                            extraRow1Content = contextualGestureChips
                        )
                    }
                } else if (currentRawValue == "system:volume") {
                    Box(modifier = Modifier.padding(top = 6.dp)) {
                        GestureVolumeDualRowControls(
                            context, prefs, key, currentRawValue, activeSnapshot, opticalColors, readableTint,
                            extraRow1Content = contextualGestureChips
                        )
                    }
                } else if (currentRawValue == "system:screen_timeout" || currentRawValue == "system:scroll_scrub" || currentRawValue == "system:scrub_gravity" || currentRawValue == "system:media_scrubber") {
                    Box(modifier = Modifier.padding(top = 6.dp)) {
                        GestureGenericScrubDualRowControls(
                            context, prefs, key, currentRawValue, activeSnapshot, readableTint,
                            extraRow1Content = contextualGestureChips
                        )
                    }
                } else {
                    GestureSingleRowChipRail(modifier = Modifier.padding(top = 6.dp)) {
                        // Skip Duration Selector for Media Skip Actions
                        if (currentRawValue == "system:media_skip_forward" || currentRawValue == "system:media_skip_backward") {
                            GestureMediaSkipDropdown(context, prefs, currentRawValue, activeSnapshot)
                        }
                        contextualGestureChips()
                    }
                }
            }

            if (isScrubAction) {
                GestureScrubActionMenu(
                    context = context,
                    prefs = prefs,
                    key = key,
                    showMenu = showScrubMenu,
                    options = options,
                    labelCache = labelCache,
                    onDismiss = { showScrubMenu = false },
                    onOptionSelected = { currentRawValue = it }
                )
            }
        }
    }
}
