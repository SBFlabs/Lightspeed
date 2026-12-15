package com.sbf.lightspeed.settings

import com.sbf.lightspeed.BuildConfig
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.safeReloadPreferences

import android.app.Activity
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedWatchdogEngine
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Top-level floating settings coordinator for Lightspeed.
 * Manages presentation animations, expand/collapse toggles, and matrix config views.
 */
@Composable
fun MainSettingsScreen(
    launchIntent: android.content.Intent? = null,
    onDismissHost: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val prefs = remember { context.defaultPrefs() }
    val colorScheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var isVisible by remember { mutableStateOf(false) }
    val isCapturingBackdrop = CentralCommandBackdropBlur.isCapturing
    val langMode by com.sbf.lightspeed.system.LightspeedLanguageEngine.modeFlow.collectAsState()
    LaunchedEffect(isCapturingBackdrop) {
        if (!isCapturingBackdrop) {
            isVisible = true
        }
    }

    var showGuidebook by remember { mutableStateOf(false) }
    var showTypographyDialog by remember { mutableStateOf(false) }
    var typographyRootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var typographyIconWindowCenter by remember { mutableStateOf(Offset.Zero) }
    var typographyIconSizePx by remember { mutableFloatStateOf(0f) }
    var showCentralCommandDeck by rememberSaveable { mutableStateOf(false) }
    val initialDecision = remember { SupporterReminderController.consumeInitialLaunchGate(context) }
    val initialGate = initialDecision.gate
    var initialGateType by rememberSaveable { mutableStateOf(initialGate.name) }
    var startWelcomeForInitialGate by rememberSaveable { mutableStateOf(initialDecision.showWelcome) }
    val initialPhase = remember {
        when {
            initialGate == CentralCommandLaunchGate.FRESH_INSTALL ||
                initialGate == CentralCommandLaunchGate.VERSION_UPDATE -> "WHATS_NEW"
            !LightspeedWatchdogEngine.isAccessibilityServiceEnabled(context) -> "CORE_SETUP"
            initialGate == CentralCommandLaunchGate.BUILD_REFRESH ||
                !CentralCommandWarmupCoordinator.isUiWarmed -> "WARMING_UP"
            else -> "READY"
        }
    }
    var launchGatePhase by rememberSaveable {
        mutableStateOf(initialPhase)
    }
    var mountMatrixDeck by rememberSaveable {
        mutableStateOf(initialPhase == "READY")
    }
    val hadInitialLaunchGate by rememberSaveable {
        mutableStateOf(
            initialGate == CentralCommandLaunchGate.FRESH_INSTALL ||
                initialGate == CentralCommandLaunchGate.VERSION_UPDATE ||
                initialPhase == "CORE_SETUP"
        )
    }
    LaunchedEffect(launchIntent) {
        val effectiveIntent = launchIntent ?: (context as? Activity)?.intent
        if (effectiveIntent?.getBooleanExtra(EXTRA_OPEN_FLIGHT_DECK, false) == true) {
            showCentralCommandDeck = true
        }
        if (effectiveIntent?.getBooleanExtra(EXTRA_OPEN_TRACKPAD_STYLES, false) == true) {
            CentralCommandTabNavigator.triggerTrackpadShowcase()
        }
    }
    LaunchedEffect(Unit) {
        CentralCommandTabNavigator.flightDeckChannel.receiveAsFlow().collect {
            showCentralCommandDeck = true
        }
    }
    var supporterReminderCheckedThisSession by rememberSaveable {
        mutableStateOf(false)
    }
    var slideSettled by remember { mutableStateOf(false) }
    val entrySlideFraction = remember { Animatable(1f) }
    LaunchedEffect(isVisible) {
        if (isVisible) {
            entrySlideFraction.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
            )
            slideSettled = true
        } else if (slideSettled) {
            entrySlideFraction.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 180, easing = FastOutLinearInEasing)
            )
        }
    }
    // Pre-warm Central Command silently in the background while Welcome or Core Setup is open
    // so first-time and upgrading users never hit a separate post-setup Warm-Up loading wall.
    LaunchedEffect(slideSettled, launchGatePhase) {
        if (slideSettled &&
            (launchGatePhase == "WHATS_NEW" || launchGatePhase == "CORE_SETUP") &&
            !CentralCommandWarmupCoordinator.isUiWarmed
        ) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DeckThemeManager.getSnapshot(context)
                val activeTokens = prefs.all
                    .filterKeys { it.startsWith("pref_macro_action_") || it.startsWith("pref_key_") }
                    .values
                    .mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                LightspeedActionRegistry.initializeAsync(context, activeTokens)
                com.sbf.lightspeed.system.InstalledTacticalToolsScanner.scan(context)
            }
            mountMatrixDeck = true
            repeat(3) { withFrameNanos { } }
            CentralCommandWarmupCoordinator.markUiWarmed()
        }
    }
    var supporterReminderBadge by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    var showWhatsNewMorph by rememberSaveable { mutableStateOf(false) }
    var replayWelcomeFromGuidebook by rememberSaveable { mutableStateOf(false) }
    var coreSetupPreviewMode by rememberSaveable { mutableStateOf(false) }
    var showSupporterInfinityDialog by rememberSaveable { mutableStateOf(false) }
    val infinityUnlockEpoch by com.sbf.lightspeed.system.LightspeedInfinityManager.unlockEpoch.collectAsState()
    val showTrialExpiredDialog = remember(infinityUnlockEpoch, launchGatePhase) {
        launchGatePhase == "READY" &&
            com.sbf.lightspeed.system.LightspeedInfinityManager.shouldShowTrialExpiredNotice(context)
    }
    LaunchedEffect(launchGatePhase, showWhatsNewMorph, showSupporterInfinityDialog) {
        if (launchGatePhase == "READY" &&
            !hadInitialLaunchGate &&
            !supporterReminderCheckedThisSession &&
            supporterReminderBadge == null &&
            !showWhatsNewMorph &&
            !showSupporterInfinityDialog
        ) {
            kotlinx.coroutines.delay(650L)
            if (launchGatePhase == "READY" &&
                !showWhatsNewMorph &&
                !showSupporterInfinityDialog &&
                supporterReminderBadge == null
            ) {
                supporterReminderCheckedThisSession = true
                supporterReminderBadge = SupporterReminderController.checkAndConsumeReminderReason(context)
            }
        }
    }
    val initialTargetSection = remember(launchIntent) {
        (launchIntent ?: (context as? android.app.Activity)?.intent)?.getStringExtra("target_section")
    }
    val initialTargetTab = remember(launchIntent) {
        (launchIntent ?: (context as? android.app.Activity)?.intent)
            ?.getIntExtra("target_tab", if (initialTargetSection != null) 1 else -1) ?: -1
    }
    var targetJumpTab by remember { mutableIntStateOf(initialTargetTab) }
    var targetJumpSection by remember { mutableStateOf<String?>(initialTargetSection) }
    var isAllExpanded by remember { mutableStateOf(false) }
    var activeTabIndex by remember { mutableIntStateOf(if (initialTargetTab in 0..2) initialTargetTab else 1) }
    var isBlueprintOpen by remember { mutableStateOf(false) }

    val dismissAction = {
        isVisible = false
        prefs.edit()
            .putBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_NOTCH_TEST_BEACON, false)
            .putBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SECTION_SENSOR_DECK_EXPANDED, false)
            .putBoolean(LightspeedPreferences.KEY_SECTION_TELEMETRY_EXPANDED, false)
            .putBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_GEOM, false)
            .putBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_COLOR, false)
            .putBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_TEXT, false)
            .putBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_CUSTOM, false)
            .apply()
        safeReloadPreferences()
        scope.launch {
            delay(200)
            if (onDismissHost != null) {
                onDismissHost()
            } else {
                (context as? Activity)?.finishAndRemoveTask()
            }
        }
    }

    BackHandler {
        dismissAction()
    }

    val snapshot = LocalDeckTheme.current
    val liveBackdropOverride by DeckThemeManager.liveBackdropOpacityOverride.collectAsState()
    val effectiveBackdropOpacity = (liveBackdropOverride ?: snapshot.dimAmount).coerceIn(0f, 0.95f)
    val isCapturing = CentralCommandBackdropBlur.isCapturing
    val hasActiveBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        (CentralCommandActivity.isCrossWindowBlurActive || CentralCommandBackdropBlur.backdropBitmap != null)

    val animatedScrimAlpha by animateFloatAsState(
        targetValue = when {
            !isVisible -> 0f
            hasActiveBlur -> (effectiveBackdropOpacity * 0.85f).coerceIn(0f, 0.92f)
            else -> effectiveBackdropOpacity
        },
        animationSpec = tween(durationMillis = if (liveBackdropOverride != null) 45 else 300),
        label = "scrim_alpha"
    )

    val isBoundedWindowBlur = CentralCommandActivity.isBoundedWindowBlurActive

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        if (!isBoundedWindowBlur) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = animatedScrimAlpha))
                    .overlayScrimDismiss(
                        context = context,
                        onTapOutside = { dismissAction() }
                    )
            )
        }
        Box(
            modifier = if (isBoundedWindowBlur) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 20.dp)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = (if (isBoundedWindowBlur) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth(0.96f)
                        .fillMaxHeight(0.94f)
                })
                    .graphicsLayer {
                        if (isBoundedWindowBlur) {
                            // Keep bounded-blur window stationary so Compose never clips/slides inside a pre-blurred box
                            translationY = 0f
                            alpha = if (!isVisible && isCapturingBackdrop) 0f else (1f - entrySlideFraction.value).coerceIn(0f, 1f)
                        } else {
                            translationY = size.height * entrySlideFraction.value
                            alpha = if (!isVisible && isCapturingBackdrop) 0f else 1f
                        }
                    }
                    .onGloballyPositioned { coords ->
                        typographyRootTopLeft = coords.positionInWindow()
                    }
                    .blockScrimPassthrough()
            ) {
                    var refreshKey by remember { mutableStateOf(0) }
                    var toggleAllTrigger by remember { mutableStateOf(0) }
                    val hideMatrixDeck = showWhatsNewMorph || launchGatePhase != "READY"
                    val deckAlpha by animateFloatAsState(
                        targetValue = if (hideMatrixDeck) 0.005f else 1f,
                        animationSpec = tween(durationMillis = 180),
                        label = "cc_morph_alpha"
                    )

                    val openFlightControlDeckCallback = remember {
                        { _: String? -> showCentralCommandDeck = true }
                    }
                    val navigateToTrackpadStylesCallback = remember {
                        { CentralCommandTabNavigator.triggerTrackpadShowcase() }
                    }
                    val navigateToConfigVaultCallback = remember {
                        {
                            targetJumpTab = 1
                            targetJumpSection = "config_vault"
                        }
                    }
                    val openWhatsNewCallback = remember {
                        {
                            replayWelcomeFromGuidebook = false
                            showWhatsNewMorph = true
                        }
                    }
                    val testCoreSetupGateCallback = remember {
                        if (com.sbf.lightspeed.system.NightlyFeatures.isCoreSetupGateTesterEnabled) {
                            {
                                replayWelcomeFromGuidebook = false
                                showWhatsNewMorph = false
                                mountMatrixDeck = false
                                coreSetupPreviewMode = true
                                launchGatePhase = "CORE_SETUP"
                            }
                        } else {
                            null
                        }
                    }
                    val testWarmupGateCallback = remember {
                        if (com.sbf.lightspeed.system.NightlyFeatures.isWarmupGateTesterEnabled) {
                            {
                                initialGateType = CentralCommandLaunchGate.FRESH_INSTALL.name
                                startWelcomeForInitialGate = true
                                replayWelcomeFromGuidebook = false
                                showWhatsNewMorph = false
                                mountMatrixDeck = false
                                launchGatePhase = "WHATS_NEW"
                            }
                        } else {
                            null
                        }
                    }

                    CompositionLocalProvider(
                        LocalOpenFlightControlDeck provides openFlightControlDeckCallback,
                        LocalNavigateToTrackpadStyles provides navigateToTrackpadStylesCallback,
                        LocalNavigateToConfigVault provides navigateToConfigVaultCallback,
                        LocalOpenWhatsNew provides openWhatsNewCallback,
                        LocalTestCoreSetupGate provides testCoreSetupGateCallback,
                        LocalTestWarmupGate provides testWarmupGateCallback
                    ) {
                        if (mountMatrixDeck) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = deckAlpha
                                    }
                            ) {
                                FloatingOverlayContainer(
                        title = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolve(com.sbf.lightspeed.system.LightspeedVocabulary.Key.CENTRAL_COMMAND, langMode),
                        onDismiss = { dismissAction() },
                        onTitleClick = {
                            showCentralCommandDeck = true
                        },
                        headerControl = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .onGloballyPositioned { coords ->
                                            if (coords.size.width > 0 && coords.size.height > 0) {
                                                val pos = coords.positionInWindow()
                                                typographyIconWindowCenter = Offset(
                                                    pos.x + coords.size.width / 2f,
                                                    pos.y + coords.size.height / 2f
                                                )
                                                typographyIconSizePx = coords.size.width.toFloat()
                                            }
                                        }
                                        .clickable { showTypographyDialog = !showTypographyDialog },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.FormatSize,
                                        contentDescription = lsString(R.string.ls_cd_typography),
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                GuidebookLanguageButton(onOpenGuidebook = { showGuidebook = true })

                                Box(
                                    modifier = Modifier
                                        .width(28.dp)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .clickable {
                                            isAllExpanded = !isAllExpanded
                                            toggleAllTrigger++
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isAllExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                                        contentDescription = lsString(R.string.ls_cd_expand_collapse),
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        },
                        footer = {
                            val activeTipWindow = when {
                                showTypographyDialog -> CentralCommandTipWindow.TYPOGRAPHY
                                isBlueprintOpen -> CentralCommandTipWindow.BLUEPRINT
                                activeTabIndex == 0 -> CentralCommandTipWindow.LEFT_TAB
                                activeTabIndex == 2 -> CentralCommandTipWindow.RIGHT_TAB
                                else -> CentralCommandTipWindow.HUD_STRIP_TAB
                            }
                            CentralCommandFooter(
                                context = context,
                                tipWindow = activeTipWindow,
                                onVersionClick = {
                                    showWhatsNewMorph = true
                                }
                            )
                        }
                    ) {
                        CentralCommandMatrixFields(
                            context = context,
                            prefs = prefs,
                            toggleAllTrigger = toggleAllTrigger,
                            jumpTargetTab = targetJumpTab,
                            jumpTargetSection = targetJumpSection,
                            onRefreshNeeded = { /* Local state reacts immediately */ },
                            onWindowStateChanged = { tabIdx, blueprintActive ->
                                activeTabIndex = tabIdx
                                isBlueprintOpen = blueprintActive
                            }
                        )
                    }
                            }
                        }

                    val iconCenterInContainer = if (typographyIconWindowCenter != Offset.Zero) {
                        typographyIconWindowCenter - typographyRootTopLeft
                    } else Offset.Zero

                    CentralCommandTypographyMenu(
                        context = context,
                        expanded = showTypographyDialog,
                        iconCenterInContainer = iconCenterInContainer,
                        iconSizePx = typographyIconSizePx,
                        onDismiss = { showTypographyDialog = false }
                    )

                    if (showCentralCommandDeck) {
                        CentralCommandDeckDialog(
                            context = context,
                            prefs = prefs,
                            onDismiss = { showCentralCommandDeck = false },
                            onRefreshNeeded = { /* Local state reacts immediately */ }
                        )
                    }

                    if (showGuidebook) {
                        GuidebookBottomSheet(
                            onDismiss = { showGuidebook = false },
                            onNavigateToSection = { tabIdx, secKey ->
                                targetJumpTab = tabIdx
                                targetJumpSection = secKey
                                showGuidebook = false
                            },
                            onReplayWelcome = {
                                showGuidebook = false
                                replayWelcomeFromGuidebook = true
                                showWhatsNewMorph = true
                            }
                        )
                    }

                    val activeReminderBadge = supporterReminderBadge
                    if (activeReminderBadge != null) {
                        LightspeedSupporterReminderDialog(
                            context = context,
                            milestoneBadge = activeReminderBadge,
                            onDismiss = { supporterReminderBadge = null },
                            onOpenInfinityUnlock = {
                                supporterReminderBadge = null
                                showSupporterInfinityDialog = true
                            }
                        )
                    }

                    val showingWhatsNew = showWhatsNewMorph || launchGatePhase == "WHATS_NEW"
                    AnimatedVisibility(
                        visible = showingWhatsNew,
                        enter = fadeIn(animationSpec = tween(durationMillis = 240)) +
                            scaleIn(
                                initialScale = 0.92f,
                                animationSpec = spring(
                                    dampingRatio = 0.84f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        exit = fadeOut(animationSpec = tween(durationMillis = 170)) +
                            scaleOut(
                                targetScale = 0.93f,
                                animationSpec = tween(durationMillis = 170)
                            )
                    ) {
                        CentralCommandWhatsNewMorphPanel(
                            context = context,
                            startOnWelcome = replayWelcomeFromGuidebook ||
                                (!showWhatsNewMorph && startWelcomeForInitialGate),
                            isFreshInstallGate = initialGateType == CentralCommandLaunchGate.FRESH_INSTALL.name && !showWhatsNewMorph,
                            onDismiss = {
                                if (launchGatePhase == "WHATS_NEW") {
                                    launchGatePhase = when {
                                        !LightspeedWatchdogEngine.isAccessibilityServiceEnabled(context) -> "CORE_SETUP"
                                        CentralCommandWarmupCoordinator.isUiWarmed -> {
                                            mountMatrixDeck = true
                                            "READY"
                                        }
                                        else -> "WARMING_UP"
                                    }
                                }
                                startWelcomeForInitialGate = false
                                replayWelcomeFromGuidebook = false
                                showWhatsNewMorph = false
                            },
                            onOpenInfinityUnlock = {
                                if (launchGatePhase == "WHATS_NEW") {
                                    launchGatePhase = when {
                                        !LightspeedWatchdogEngine.isAccessibilityServiceEnabled(context) -> "CORE_SETUP"
                                        CentralCommandWarmupCoordinator.isUiWarmed -> {
                                            mountMatrixDeck = true
                                            "READY"
                                        }
                                        else -> "WARMING_UP"
                                    }
                                }
                                startWelcomeForInitialGate = false
                                replayWelcomeFromGuidebook = false
                                showWhatsNewMorph = false
                                showSupporterInfinityDialog = true
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = launchGatePhase == "CORE_SETUP" && !showWhatsNewMorph,
                        enter = fadeIn(animationSpec = tween(durationMillis = 220)) +
                            scaleIn(
                                initialScale = 0.94f,
                                animationSpec = spring(
                                    dampingRatio = 0.85f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        exit = fadeOut(animationSpec = tween(durationMillis = 170)) +
                            scaleOut(
                                targetScale = 0.96f,
                                animationSpec = tween(durationMillis = 170)
                            )
                    ) {
                        CentralCommandCoreSetupPanel(
                            context = context,
                            previewMode = coreSetupPreviewMode,
                            onClosePreview = {
                                coreSetupPreviewMode = false
                                mountMatrixDeck = true
                                launchGatePhase = "READY"
                            },
                            onCoreArmed = {
                                launchGatePhase = if (CentralCommandWarmupCoordinator.isUiWarmed) {
                                    mountMatrixDeck = true
                                    "READY"
                                } else {
                                    "WARMING_UP"
                                }
                            },
                            onOpenGuidebook = { showGuidebook = true }
                        )
                    }

                    AnimatedVisibility(
                        visible = launchGatePhase == "WARMING_UP" && !showWhatsNewMorph,
                        enter = fadeIn(animationSpec = tween(durationMillis = 220)) +
                            scaleIn(
                                initialScale = 0.95f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        exit = fadeOut(animationSpec = tween(durationMillis = 180)) +
                            scaleOut(
                                targetScale = 1.03f,
                                animationSpec = tween(durationMillis = 180)
                            )
                    ) {
                        CentralCommandWarmupPanel(
                            context = context,
                            canStageDeck = slideSettled,
                            onStageDeck = { mountMatrixDeck = true },
                            onWarmupComplete = {
                                mountMatrixDeck = true
                                launchGatePhase = "READY"
                            },
                            onProceedAnyway = {
                                mountMatrixDeck = true
                                launchGatePhase = "READY"
                            }
                        )
                    }

                    if (showTrialExpiredDialog && !showSupporterInfinityDialog) {
                        InfinityTrialExpiredDialog(
                            onContinueFree = {
                                com.sbf.lightspeed.system.LightspeedInfinityManager.dismissTrialExpiredNotice(context)
                            },
                            onOpenUnlock = {
                                com.sbf.lightspeed.system.LightspeedInfinityManager.dismissTrialExpiredNotice(context)
                                showSupporterInfinityDialog = true
                            }
                        )
                    }

                    if (showSupporterInfinityDialog) {
                        LightspeedInfinityDialog(
                            context = context,
                            onDismiss = { showSupporterInfinityDialog = false }
                        )
                    }
                    } // end CompositionLocalProvider

                }
        }
    }
}
