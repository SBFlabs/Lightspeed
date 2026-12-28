package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens
import com.sbf.lightspeed.ui.theme.LocalDeckTheme

/**
 * Reusable signature Lightspeed dotted slider row for callback-driven panels (Refueling Bay,
 * Widget Tune overlays) featuring DragOnlySlider vertical fine-gearing, tappable value pill
 * opening [SliderCalibrationFlyoutDialog], and long-press reset to default.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckSignatureSliderRow(
    title: String,
    sliderKey: String,
    value: Float,
    valueDisplayText: String,
    currentValueForDialog: String = valueDisplayText,
    defaultValueDisplay: String,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    precisionStep: Float? = 1f,
    accent: Color = MaterialTheme.colorScheme.primary,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    onParseTypedValue: (String) -> Float? = { raw ->
        raw.filter { it.isDigit() || it == '.' || it == '-' }.toFloatOrNull()
    },
    onResetToDefault: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.defaultPrefs() }
    var isFlyoutOpen by remember { mutableStateOf(false) }
    var isTapToJumpEnabled by remember(sliderKey) {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.keySliderTapToJump(sliderKey), false))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isArabic = com.sbf.lightspeed.system.LightspeedLocaleEngine.state.primary == com.sbf.lightspeed.system.LightspeedLocaleEngine.AppLanguage.AR
            Text(
                text = title,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (isArabic) 0.sp else 0.7.sp,
                color = LightspeedStyle.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.15f),
                border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        onClick = {
                            LightspeedHapticEngine.tick(context)
                            isFlyoutOpen = true
                        },
                        onLongClick = {
                            LightspeedHapticEngine.heavyClick(context)
                            onResetToDefault()
                            onValueChangeFinished?.invoke()
                        }
                    )
            ) {
                Text(
                    text = valueDisplayText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        DragOnlySlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            precisionStep = precisionStep,
            tapToJump = isTapToJumpEnabled,
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (isFlyoutOpen) {
        SliderCalibrationFlyoutDialog(
            title = title,
            sliderKey = sliderKey,
            currentValueStr = currentValueForDialog,
            defaultValueStr = defaultValueDisplay,
            onValueTyped = { typedStr ->
                onParseTypedValue(typedStr)?.let { parsed ->
                    onValueChange(parsed.coerceIn(valueRange.start, valueRange.endInclusive))
                    onValueChangeFinished?.invoke()
                }
            },
            onResetToDefault = {
                onResetToDefault()
                onValueChangeFinished?.invoke()
            },
            onSelectProfile = { profileStr ->
                onParseTypedValue(profileStr)?.let { parsed ->
                    onValueChange(parsed.coerceIn(valueRange.start, valueRange.endInclusive))
                    onValueChangeFinished?.invoke()
                }
            },
            onDismiss = { isFlyoutOpen = false },
            prefs = prefs,
            context = context,
            isTapToJumpEnabled = isTapToJumpEnabled,
            onTapToJumpChanged = { enabled ->
                isTapToJumpEnabled = enabled
                prefs.edit().putBoolean(LightspeedPreferences.keySliderTapToJump(sliderKey), enabled).apply()
            }
        )
    }
}

@Composable
fun SliderCalibrationFlyoutDialog(
    title: String,
    sliderKey: String,
    currentValueStr: String,
    defaultValueStr: String,
    onValueTyped: (String) -> Unit,
    onResetToDefault: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDismiss: () -> Unit,
    prefs: SharedPreferences,
    context: Context,
    isTapToJumpEnabled: Boolean,
    onTapToJumpChanged: (Boolean) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var presets by remember { mutableStateOf(SliderPresetManager.getPresets(prefs, sliderKey)) }
    var isProfilesExpanded by remember { mutableStateOf(true) }
    var itemToRename by remember { mutableStateOf<SliderPresetManager.PresetItem?>(null) }
    var isAddingNewProfile by remember { mutableStateOf(false) }
    val isCurrentValueAlreadySaved = remember(presets, currentValueStr) {
        presets.any { it.valueStr.trim() == currentValueStr.trim() }
    }

    if (isAddingNewProfile) {
        ProfileNamingDialog(
            initialName = "",
            valueStr = currentValueStr,
            dialogTitle = lsString(R.string.lg_save_new),
            onConfirm = { customName ->
                SliderPresetManager.addPreset(prefs, sliderKey, customName, currentValueStr)
                presets = SliderPresetManager.getPresets(prefs, sliderKey)
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                isAddingNewProfile = false
            },
            onDismiss = { isAddingNewProfile = false }
        )
    }

    itemToRename?.let { targetItem ->
        ProfileNamingDialog(
            initialName = targetItem.label ?: "",
            valueStr = targetItem.valueStr,
            dialogTitle = lsString(R.string.lg_rename),
            onConfirm = { newName ->
                SliderPresetManager.updatePresetLabel(prefs, sliderKey, targetItem, newName)
                presets = SliderPresetManager.getPresets(prefs, sliderKey)
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                itemToRename = null
            },
            onDismiss = { itemToRename = null }
        )
    }

    val scrimContext = LocalContext.current
    val activeDensity = LocalDensity.current
    val activeSnapshotForDialog = LocalDeckTheme.current
    val blurModeForDialog by BackdropBlurModeManager.modeFlow.collectAsState()
    val wm = remember(scrimContext) {
        scrimContext.getSystemService(android.view.WindowManager::class.java)
    }
    val useBoundedNativeDialog = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
        BackdropBlurModeManager.shouldUseNativeBlur(wm, blurModeForDialog) &&
        activeSnapshotForDialog.windowBlurRadiusPx > 0
    val cardWPx = remember(scrimContext, scrimContext.resources.configuration.orientation) {
        val (availW, _) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, scrimContext.resources)
        val maxW = (350f * activeDensity.density).toInt().coerceAtLeast(1)
        (availW * 0.80f).toInt().coerceIn(1, maxW)
    }
    val cornerPx = with(activeDensity) { activeSnapshotForDialog.cornerRadiusDp.dp.toPx() }
    val (stackedBlurPx, stackedDimAmount) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
        snapshot = activeSnapshotForDialog,
        isStackedOverDeck = true
    )
    DeckWindowDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onConfigureWindow = { win ->
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                blurRadiusPx = stackedBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = stackedDimAmount
            )
        }
    ) {
        CompositionLocalProvider(LocalDensity provides activeDensity) {
        val activeSnapshot = LocalDeckTheme.current
        val (liveStackedBlurPx, liveStackedDim) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
            snapshot = activeSnapshot,
            isStackedOverDeck = true
        )
        val dialogWindow = LocalDeckDialogWindow.current
            ?: (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        LaunchedEffect(
            dialogWindow,
            useBoundedNativeDialog,
            cardWPx,
            liveStackedBlurPx,
            cornerPx,
            liveStackedDim
        ) {
            val win = dialogWindow ?: return@LaunchedEffect
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                blurRadiusPx = liveStackedBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = liveStackedDim
            )
        }
        val calibrationCard: @Composable () -> Unit = {
        DeckGlassCardSurface(
            modifier = (if (useBoundedNativeDialog) {
                Modifier.fillMaxWidth().wrapContentHeight()
            } else {
                Modifier
                    .fillMaxWidth(0.80f)
                    .widthIn(max = 350.dp)
                    .wrapContentHeight()
            }).blockScrimPassthrough(),
            snapshotOverride = activeSnapshot,
            isFlyout = true,
            isStackedModal = true
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .fillMaxWidth()
            ) {
                // 1. Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            modifier = Modifier.size(32.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = title.ifEmpty { lsString(R.string.scal_title) },
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                color = lsColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = lsString(R.string.scal_sub),
                                fontSize = 11.sp,
                                color = lsColors.textDisabled
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = lsColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = lsColors.textPrimary.copy(alpha = 0.1f)
                )

                // 2. Current & Default Value Chips (with direct numeric editing)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var directValueText by remember(currentValueStr) { mutableStateOf(currentValueStr.filter { it.isDigit() || it == '.' || it == '-' }) }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(lsString(R.string.scal_type_val), fontSize = 10.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Type value",
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(
                                    value = directValueText,
                                    onValueChange = { newTxt -> directValueText = newTxt },
                                    textStyle = TextStyle(color = lsColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                                    keyboardActions = KeyboardActions(onDone = { 
                                        onValueTyped(directValueText)
                                        onDismiss()
                                    }),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    onValueTyped(directValueText)
                                    onDismiss()
                                }, modifier = Modifier.size(24.dp)) {
                                    Icon(imageVector = Icons.Default.Check, contentDescription = "Apply", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, lsColors.textPrimary.copy(alpha = 0.1f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(lsString(R.string.scal_factory), fontSize = 10.sp, color = lsColors.textDisabled)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(defaultValueStr, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = lsColors.textSecondary)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(lsString(R.string.scal_fine_gear), fontSize = 10.sp, color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(lsString(R.string.scal_step1), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = lsColors.textPrimary)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 3. Toggles Section (Tap to Jump)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, lsColors.textPrimary.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTapToJumpChanged(!isTapToJumpEnabled) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = lsString(R.string.scal_tap_jump),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = lsColors.textPrimary
                            )
                            Text(
                                text = lsString(R.string.scal_tap_jump_sub),
                                fontSize = 10.5.sp,
                                color = lsColors.textDisabled
                            )
                        }
                        Switch(
                            checked = isTapToJumpEnabled,
                            onCheckedChange = onTapToJumpChanged,
                            colors = deckSwitchColors(),
                            modifier = Modifier.scale(0.8f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 4. Reset to Default Button
                Button(
                    onClick = {
                        LightspeedHapticEngine.heavyClick(context)
                        onResetToDefault()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Reset to Default ($defaultValueStr)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 5. User Saved Profiles Dropdown Menu Section
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isProfilesExpanded = !isProfilesExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bookmarks,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Saved Profiles (${presets.size})",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = lsColors.textPrimary
                                )
                            }
                            Icon(
                                imageVector = if (isProfilesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = lsColors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (isProfilesExpanded) {
                            Spacer(modifier = Modifier.height(8.dp))

                            // Add Current Profile Row ("Add +")
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isCurrentValueAlreadySaved) lsColors.textPrimary.copy(alpha = 0.06f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isCurrentValueAlreadySaved) lsColors.textPrimary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!isCurrentValueAlreadySaved) {
                                            LightspeedHapticEngine.click(context)
                                            isAddingNewProfile = true
                                        } else {
                                            LightspeedHapticEngine.tick(context)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCurrentValueAlreadySaved) Icons.Default.Check else Icons.Default.Add,
                                        contentDescription = "Add",
                                        tint = if (isCurrentValueAlreadySaved) lsColors.textSecondary else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isCurrentValueAlreadySaved) "Current Value '$currentValueStr' Already Saved" else "Add + (Save '$currentValueStr' as Profile)",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrentValueAlreadySaved) lsColors.textSecondary else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            // Profiles List
                            if (presets.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lsString(R.string.scal_no_profiles),
                                        fontSize = 11.sp,
                                        color = lsColors.textDisabled
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.height(6.dp))
                                presets.forEach { profileItem ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = LightspeedTokens.TacticalSubtleWhite,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp)
                                            .clickable {
                                                LightspeedHapticEngine.click(context)
                                                onSelectProfile(profileItem.valueStr)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Bookmark,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    // Value first in bold primary color
                                                    Text(
                                                        text = profileItem.valueStr,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    // Followed by Name in distinct tertiary color on the same line
                                                    if (!profileItem.label.isNullOrBlank()) {
                                                        Text(
                                                            text = "• ${profileItem.label}",
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.95f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }

                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                // Pencil Edit Icon for Renaming
                                                IconButton(
                                                    onClick = {
                                                        LightspeedHapticEngine.tick(context)
                                                        itemToRename = profileItem
                                                    },
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Edit,
                                                        contentDescription = "Rename Profile",
                                                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }

                                                // Delete Icon at most right edge
                                                IconButton(
                                                    onClick = {
                                                        LightspeedHapticEngine.tick(context)
                                                        SliderPresetManager.removePreset(prefs, sliderKey, profileItem)
                                                        presets = SliderPresetManager.getPresets(prefs, sliderKey)
                                                        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                                                    },
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = "Delete Profile",
                                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
        if (useBoundedNativeDialog) {
            calibrationCard()
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .overlayScrimDismiss(
                            context = scrimContext,
                            onTapOutside = onDismiss
                        )
                )
                calibrationCard()
            }
        }
        }
    }
}
