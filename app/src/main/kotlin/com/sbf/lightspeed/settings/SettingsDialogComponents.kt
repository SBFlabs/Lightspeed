package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedPreferences
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.sbf.lightspeed.system.LightspeedHapticEngine
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

@Composable
fun CentralCommandDeckDialog(
    context: Context,
    prefs: SharedPreferences,
    onDismiss: () -> Unit,
    onRefreshNeeded: () -> Unit = {},
    initialScrollToWatchdog: Boolean = false,
    useOwnWindow: Boolean = true,
    fillParentContainer: Boolean = false
) {
    val lsColors = LightspeedStyle.colors
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val thresholdPx = with(density) { 90.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }
    var hasCrossedThreshold by remember { mutableStateOf(false) }

    var previewLockedPreset by remember { mutableStateOf<DeckThemeSnapshot?>(null) }
    var previewInfinityPrompt by remember { mutableStateOf<Pair<String?, Boolean>?>(null) }
    var customizingStyleId by remember { mutableStateOf<String?>(null) }
    var liveLabSnapshot by remember { mutableStateOf<DeckThemeSnapshot?>(null) }
    val unlockEpoch by com.sbf.lightspeed.system.LightspeedInfinityManager.unlockEpoch.collectAsState()
    val isInfinityUnlocked = remember(unlockEpoch) {
        com.sbf.lightspeed.system.LightspeedInfinityManager.isUnlocked(context)
    }

    LaunchedEffect(isInfinityUnlocked) {
        val pendingPreview = previewLockedPreset
        if (isInfinityUnlocked && pendingPreview != null) {
            DeckThemeManager.setStyle(context, pendingPreview.styleId)
            previewLockedPreset = null
            onRefreshNeeded()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (previewLockedPreset != null) {
                DeckThemeManager.clearPreviewOverride(context)
            }
        }
    }

    val handleDismiss = {
        previewLockedPreset = null
        DeckThemeManager.clearPreviewOverride(context)
        onDismiss()
    }

    if (previewInfinityPrompt != null) {
        val (featureName, expandKey) = previewInfinityPrompt!!
        LightspeedInfinityDialog(
            context = context,
            onDismiss = { previewInfinityPrompt = null },
            onUnlocked = {
                val pendingPreview = previewLockedPreset
                if (pendingPreview != null) {
                    DeckThemeManager.setStyle(context, pendingPreview.styleId)
                    previewLockedPreset = null
                }
                onRefreshNeeded()
            },
            featureContext = featureName,
            initialExpandKeyInput = expandKey
        )
    }

    val activeStyleIdForLab = customizingStyleId
    val activeSnapshotForDialog = liveLabSnapshot ?: LocalDeckTheme.current
    val isStackedModal = useOwnWindow
    val (dialogBlurPx, dialogDimAmount) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
        snapshot = activeSnapshotForDialog,
        isStackedOverDeck = isStackedModal
    )
    val blurModeForDialog by BackdropBlurModeManager.modeFlow.collectAsState()
    // Use bounded native Dialog window blur on both Activity and Overlay hosts by routing through
    // AdaptiveHostDialog(useNativeBoundedWindow = true), bypassing Compose DialogWrapper's MATCH_PARENT override.
    val useBoundedNativeDialog = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
        activeSnapshotForDialog.panelAlpha < 0.99f &&
        BackdropBlurModeManager.shouldUseNativeBlur(
            context.getSystemService(android.view.WindowManager::class.java),
            blurModeForDialog
        ) &&
        dialogBlurPx > 0
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val (availW, availH) = remember(context, config.orientation, config.screenWidthDp, config.screenHeightDp) {
        val wm = context.getSystemService(android.view.WindowManager::class.java)
        BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, context.resources)
    }
    val horizontalPadPx = with(density) { 32.dp.toPx() }
    val verticalPadPx = with(density) { 40.dp.toPx() }
    val cardWPx = ((availW - horizontalPadPx).coerceAtLeast(1f) * 0.96f).roundToInt().coerceAtLeast(1)
    val cardHPx = ((availH - verticalPadPx).coerceAtLeast(1f) * 0.88f).roundToInt().coerceAtLeast(1)
    val cornerPx = with(density) { activeSnapshotForDialog.cornerRadiusDp.dp.toPx() }

    val dialogBody: @Composable () -> Unit = {
        val activeSnapshot = liveLabSnapshot ?: LocalDeckTheme.current
        val (effectiveBlurPx, effectiveDimAmount) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
            snapshot = activeSnapshot,
            isStackedOverDeck = isStackedModal
        )
        val isJelly = activeSnapshot.styleId == "jelly"
        val fluidDragOffsetY by animateFloatAsState(
            targetValue = dragOffsetY.value,
            animationSpec = spring(dampingRatio = 0.50f, stiffness = 380f),
            label = "jelly_fluid_drag_dialog"
        )

        val scrimContext = androidx.compose.ui.platform.LocalContext.current
        val activeLayoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
        val dialogView = LocalView.current
        val dialogWindow = LocalDeckDialogWindow.current ?: (dialogView.parent as? DialogWindowProvider)?.window
        val enterProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 135, easing = FastOutSlowInEasing)
            )
        }

        LaunchedEffect(
            useOwnWindow,
            dialogWindow,
            useBoundedNativeDialog,
            cardWPx,
            cardHPx,
            effectiveBlurPx,
            cornerPx,
            effectiveDimAmount
        ) {
            if (!useOwnWindow) return@LaunchedEffect
            val win = dialogWindow ?: return@LaunchedEffect
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = cardHPx,
                blurRadiusPx = effectiveBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = effectiveDimAmount,
                resetVerticalOffsetWhenUnbounded = true
            )
        }

        // Move the bounded native dialog window itself on vertical drag so SurfaceFlinger's
        // background blur moves locked to the card instead of staying fixed in place.
        LaunchedEffect(dialogWindow, useBoundedNativeDialog) {
            val win = dialogWindow ?: return@LaunchedEffect
            if (!useBoundedNativeDialog) return@LaunchedEffect
            snapshotFlow { dragOffsetY.value.roundToInt() }
                .distinctUntilChanged()
                .collect { yPx ->
                    val lp = win.attributes
                    if (lp.y != yPx) {
                        lp.y = yPx
                        win.attributes = lp
                    }
                }
        }

        val cardContent: @Composable () -> Unit = {
            CompositionLocalProvider(
                LocalDensity provides density,
                androidx.compose.ui.platform.LocalLayoutDirection provides activeLayoutDirection,
                LocalDeckCardDragOffsetY provides { if (isJelly) fluidDragOffsetY else dragOffsetY.value },
                LocalHostOwnsWindowBlur provides (LocalHostOwnsWindowBlur.current || !useOwnWindow)
            ) {
                if (!useOwnWindow) {
                    androidx.activity.compose.BackHandler { handleDismiss() }
                }
                val fillHostBounds = useBoundedNativeDialog || fillParentContainer
                DeckGlassCardSurface(
                    modifier = (if (fillHostBounds) {
                        Modifier
                            .fillMaxSize()
                            .blockScrimPassthrough()
                    } else {
                        Modifier
                            .padding(horizontal = 8.dp, vertical = 18.dp)
                            .blockScrimPassthrough()
                            .fillMaxWidth(0.98f)
                            .fillMaxHeight(0.88f)
                            .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                    })
                        .graphicsLayer {
                            val t = enterProgress.value.coerceIn(0f, 1f)
                            alpha = t
                            if (fillParentContainer) {
                                translationY = dragOffsetY.value
                            }
                            val entryScale = if (fillHostBounds) 1f else (0.95f + 0.05f * t)
                            if (isJelly && !fillHostBounds) {
                                val stretch = (dragOffsetY.value / 550f).coerceIn(-0.06f, 0.12f)
                                scaleY = (1.0f + stretch) * entryScale
                                scaleX = (1.0f - stretch * 0.45f) * entryScale
                                transformOrigin = TransformOrigin(0.5f, 0.0f)
                            } else {
                                scaleX = entryScale
                                scaleY = entryScale
                            }
                        },
                    snapshotOverride = liveLabSnapshot,
                    isStackedModal = isStackedModal
                ) {
                if (activeStyleIdForLab != null) {
                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        StyleLabEditorContent(
                            context = context,
                            styleId = activeStyleIdForLab,
                            onLiveSnapshotChanged = { liveLabSnapshot = it },
                            onDismiss = {
                                customizingStyleId = null
                                liveLabSnapshot = null
                                DeckThemeManager.refresh(context)
                                onRefreshNeeded()
                            }
                        )
                    }
                } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                    // Header Drag Region (drag gesture scoped to drag handle & header row)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragStart = { hasCrossedThreshold = false },
                                    onDragEnd = {
                                        if (dragOffsetY.value >= thresholdPx) {
                                            handleDismiss()
                                        } else {
                                            val releaseDamping = if (isJelly) Spring.DampingRatioHighBouncy else Spring.DampingRatioMediumBouncy
                                            val releaseStiffness = if (isJelly) Spring.StiffnessLow else Spring.StiffnessMediumLow
                                            coroutineScope.launch {
                                                if (isJelly) {
                                                    LightspeedHapticEngine.tick(context)
                                                }
                                                dragOffsetY.animateTo(
                                                    0f,
                                                    animationSpec = spring(
                                                        dampingRatio = releaseDamping,
                                                        stiffness = releaseStiffness
                                                    )
                                                )
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        val releaseDamping = if (isJelly) Spring.DampingRatioHighBouncy else Spring.DampingRatioMediumBouncy
                                        val releaseStiffness = if (isJelly) Spring.StiffnessLow else Spring.StiffnessMediumLow
                                        coroutineScope.launch {
                                            dragOffsetY.animateTo(
                                                0f,
                                                animationSpec = spring(
                                                    dampingRatio = releaseDamping,
                                                    stiffness = releaseStiffness
                                                )
                                            )
                                        }
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        val current = dragOffsetY.value + dragAmount
                                        val newOffset = if (current <= 0f) 0f
                                        else if (current <= thresholdPx) current
                                        else thresholdPx + (current - thresholdPx) * 0.35f

                                        if (!hasCrossedThreshold && newOffset >= thresholdPx) {
                                            hasCrossedThreshold = true
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            LightspeedHapticEngine.tick(context)
                                        } else if (hasCrossedThreshold && newOffset < thresholdPx) {
                                            hasCrossedThreshold = false
                                        }

                                        coroutineScope.launch {
                                            dragOffsetY.snapTo(newOffset)
                                        }
                                    }
                                )
                            }
                    ) {
                        if (useOwnWindow) {
                            // Sleek Drag Handle Pill (omitted when morphed inside Central Command)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp, bottom = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(lsColors.textPrimary.copy(alpha = 0.35f))
                                )
                            }
                        }

                        // Header Row: Title + Close Icon
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        lsString(R.string.fc_deck_title),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Black,
                                        color = lsColors.textPrimary,
                                        letterSpacing = 0.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        lsString(R.string.fc_deck_subtitle),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            IconButton(
                                onClick = handleDismiss,
                                modifier = Modifier.size(32.dp),
                                colors = IconButtonDefaults.iconButtonColors(containerColor = lsColors.textPrimary.copy(alpha = 0.08f))
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close", tint = lsColors.textPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                val scrollState = rememberScrollState()
                var watchdogY by remember { mutableIntStateOf(0) }
                var didInitialWatchdogJump by remember { mutableStateOf(false) }

                LaunchedEffect(watchdogY, initialScrollToWatchdog) {
                    if (initialScrollToWatchdog && watchdogY > 0 && !didInitialWatchdogJump) {
                        didInitialWatchdogJump = true
                        scrollState.scrollTo(watchdogY)
                    }
                }

                // Scrollable Flight Core Controls & Shortcut Mapping
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalEdgeFade(scrollState)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Card 0: Communication Protocol (Language Engine) (Removed because redundant)
                    // Card 1: Master Flight Controls
                    FlightControlDeckCard(
                        context = context,
                        prefs = prefs,
                        onStateChanged = onRefreshNeeded,
                        previewStyleId = previewLockedPreset?.styleId,
                        onPreviewLockedStyle = { preset -> previewLockedPreset = preset },
                        onClearPreview = {
                            previewLockedPreset = null
                            DeckThemeManager.clearPreviewOverride(context)
                        },
                        onCustomizeStyle = { styleId ->
                            customizingStyleId = styleId
                        }
                    )

                    // Card 2: System Watchdogs & Perimeter Telemetry
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                watchdogY = (coordinates.positionInParent().y.roundToInt() - with(density) { 8.dp.toPx() }.roundToInt()).coerceAtLeast(0)
                            }
                    ) {
                        WatchdogQuickTelemetryCard(
                            context = context,
                            prefs = prefs,
                            onStateChanged = onRefreshNeeded
                        )
                    }

                }

                val activePreview = previewLockedPreset
                val canStartTrialForPreview = remember(unlockEpoch) {
                    com.sbf.lightspeed.system.LightspeedInfinityManager.canStartTrial(context)
                }
                if (activePreview != null && !isInfinityUnlocked) {
                    Spacer(modifier = Modifier.height(8.dp))
                    InfinityLivePreviewBar(
                        previewName = activePreview.localizedName(),
                        onRevert = {
                            previewLockedPreset = null
                            DeckThemeManager.clearPreviewOverride(context)
                            LightspeedHapticEngine.tick(context)
                        },
                        onGetKey = {
                            openExternalUrl(context, INFINITY_SHOP_URL)
                            previewInfinityPrompt = activePreview.localizedName() to true
                        },
                        onEnterKey = {
                            previewInfinityPrompt = activePreview.localizedName() to true
                        },
                        onStartTrial = if (canStartTrialForPreview) {
                            {
                                if (com.sbf.lightspeed.system.LightspeedInfinityManager.startTrial(context)) {
                                    DeckThemeManager.clearPreviewOverride(context)
                                    DeckThemeManager.setStyle(context, activePreview.styleId)
                                    previewLockedPreset = null
                                    onRefreshNeeded()
                                    android.widget.Toast.makeText(
                                        context,
                                        lsString(com.sbf.lightspeed.R.string.inf_trial_started_toast),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        } else null
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                CentralCommandContextualTipBar(
                    context = context,
                    windowContext = CentralCommandTipWindow.FLIGHT_DECK
                )
                Spacer(modifier = Modifier.height(4.dp))
                }
                }
                }
                }
            }
        }
        if (useBoundedNativeDialog || fillParentContainer) {
            cardContent()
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
                            onTapOutside = handleDismiss
                        )
                )
                cardContent()
            }
        }
    }

    if (useOwnWindow) {
        DeckWindowDialog(
            onDismissRequest = handleDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = true,
                decorFitsSystemWindows = false
            ),
            useNativeBoundedWindow = useBoundedNativeDialog,
            onConfigureWindow = { win ->
                BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                    window = win,
                    useBoundedNative = useBoundedNativeDialog,
                    widthPx = cardWPx,
                    heightPx = cardHPx,
                    blurRadiusPx = dialogBlurPx,
                    cornerRadiusPx = cornerPx,
                    dimAmount = dialogDimAmount,
                    resetVerticalOffsetWhenUnbounded = true
                )
            },
            content = dialogBody
        )
    } else {
        dialogBody()
    }
}

@Composable
fun ProfileNamingDialog(
    initialName: String,
    valueStr: String,
    dialogTitle: String = "Name Slider Profile",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var name by remember { mutableStateOf(initialName) }
    val scrimContext = androidx.compose.ui.platform.LocalContext.current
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
        val maxW = (330f * activeDensity.density).roundToInt().coerceAtLeast(1)
        (availW * 0.78f).roundToInt().coerceIn(1, maxW)
    }
    val cornerPx = with(activeDensity) { activeSnapshotForDialog.cornerRadiusDp.dp.toPx() }

    DeckWindowDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        useNativeBoundedWindow = useBoundedNativeDialog,
        onConfigureWindow = { win ->
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                blurRadiusPx = activeSnapshotForDialog.windowBlurRadiusPx,
                cornerRadiusPx = cornerPx,
                dimAmount = activeSnapshotForDialog.dimAmount
            )
            @Suppress("DEPRECATION")
            win.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    ) {
        CompositionLocalProvider(LocalDensity provides activeDensity) {
        val activeSnapshot = LocalDeckTheme.current
        val dialogWindow = LocalDeckDialogWindow.current ?: (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(
            dialogWindow,
            useBoundedNativeDialog,
            cardWPx,
            activeSnapshot.windowBlurRadiusPx,
            cornerPx,
            activeSnapshot.dimAmount
        ) {
            val win = dialogWindow ?: return@LaunchedEffect
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                blurRadiusPx = activeSnapshot.windowBlurRadiusPx,
                cornerRadiusPx = cornerPx,
                dimAmount = activeSnapshot.dimAmount
            )
            @Suppress("DEPRECATION")
            win.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        val namingCard: @Composable () -> Unit = {
        DeckGlassCardSurface(
            modifier = (if (useBoundedNativeDialog) {
                Modifier.fillMaxWidth().wrapContentHeight()
            } else {
                Modifier
                    .fillMaxWidth(0.78f)
                    .widthIn(max = 330.dp)
                    .wrapContentHeight()
            }).blockScrimPassthrough(),
            snapshotOverride = activeSnapshot,
            isFlyout = true
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bookmark,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = dialogTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = lsColors.textPrimary
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Calibrated Value: $valueStr",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Label / Context", fontSize = 12.sp) },
                    placeholder = { Text("e.g. Rainy days, Gaming, Desk mode...", fontSize = 12.sp, color = lsColors.textDisabled) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = lsColors.textPrimary.copy(alpha = 0.2f),
                        focusedTextColor = lsColors.textPrimary,
                        unfocusedTextColor = lsColors.textPrimary,
                        focusedLabelColor = MaterialTheme.colorScheme.primary,
                        unfocusedLabelColor = lsColors.textSecondary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = lsColors.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(name.trim()) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Save Profile", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
        }
        if (useBoundedNativeDialog) {
            namingCard()
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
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
                namingCard()
            }
        }
        }
    }
}
