package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * In-place Style Lab editor body rendered inside the active Flight Control Deck / Central Command
 * [DeckGlassCardSurface]. Streams [liveSnapshot] updates to the host surface without spawning a
 * separate Dialog window.
 */
@Composable
internal fun StyleLabEditorContent(
    context: Context,
    styleId: String,
    onLiveSnapshotChanged: (DeckThemeSnapshot) -> Unit,
    onDismiss: () -> Unit
) {
    val prefs = remember { context.defaultPrefs() }
    val basePreset = remember(styleId) { DeckStylePresets.resolve(styleId) }
    val initialCustomization = remember(styleId) {
        ThemeCustomizationManager.getCustomization(context, styleId)
    }

    // Editable optical tuning states
    var blurRadius by remember(styleId) { mutableIntStateOf(initialCustomization.blurRadius) }
    var opacity by remember(styleId) { mutableFloatStateOf(initialCustomization.opacity) }
    var backdropOpacity by remember(styleId) { mutableFloatStateOf(initialCustomization.backdropOpacity) }

    // Stream live backdropOpacity to Central Command's scrim and window dim while Live Lab is open
    LaunchedEffect(backdropOpacity) {
        DeckThemeManager.setLiveBackdropOpacityOverride(backdropOpacity)
    }
    LaunchedEffect(blurRadius) {
        CentralCommandActivity.previewAnyLiveBlurRadius(blurRadius)
    }
    DisposableEffect(Unit) {
        onDispose {
            DeckThemeManager.setLiveBackdropOpacityOverride(null)
            CentralCommandActivity.previewAnyLiveBlurRadius(null)
        }
    }
    var cornerRadius by remember(styleId) { mutableFloatStateOf(initialCustomization.cornerRadius) }
    val borderWidth = initialCustomization.borderWidth
    var glowStrength by remember(styleId) { mutableFloatStateOf(initialCustomization.glowStrength) }
    val highlightStrength = initialCustomization.highlightStrength
    var customTintArgb by remember(styleId) { mutableStateOf(initialCustomization.customTintArgb) }
    var blurMode by remember { mutableStateOf(BackdropBlurModeManager.getMode(context)) }

    // Multi-profile state
    var profiles by remember(styleId) {
        mutableStateOf(ThemeProfileManager.getProfiles(prefs, styleId))
    }
    var profileToRename by remember { mutableStateOf<ThemeProfileManager.ThemeProfile?>(null) }
    var isAddingNewProfile by remember { mutableStateOf(false) }

    // Discard warning state
    var showDiscardPrompt by remember { mutableStateOf(false) }

    // Real-time dynamic snapshot for the host container surface itself
    val liveSnapshot = remember(
        basePreset,
        blurRadius,
        opacity,
        backdropOpacity,
        cornerRadius,
        borderWidth,
        glowStrength,
        highlightStrength,
        customTintArgb
    ) {
        val tintVal = customTintArgb
        val effectiveTint = if (basePreset.styleId == DeckStylePresets.ADAPTIVE.styleId) basePreset.tintArgb else (tintVal ?: basePreset.tintArgb)
        val effectiveGlow = if (tintVal != null && basePreset.styleId in setOf("jelly", "depth", "neon", "prism")) {
            tintVal
        } else basePreset.glowColorArgb

        val effectiveBorder = if (tintVal != null && basePreset.styleId in setOf("jelly", "depth")) {
            val r = (tintVal shr 16 and 0xFF).toInt()
            val g = (tintVal shr 8 and 0xFF).toInt()
            val b = (tintVal and 0xFF).toInt()
            val brightR = (r * 0.65f + 255 * 0.35f).toInt().coerceIn(0, 255)
            val brightG = (g * 0.65f + 255 * 0.35f).toInt().coerceIn(0, 255)
            val brightB = (b * 0.65f + 255 * 0.35f).toInt().coerceIn(0, 255)
            (0xB3L shl 24) or (brightR.toLong() shl 16) or (brightG.toLong() shl 8) or brightB.toLong()
        } else basePreset.borderColorArgb

        val effectivePanel = if (tintVal != null && basePreset.styleId in setOf("jelly", "depth")) {
            val r = (tintVal shr 16 and 0xFF).toInt()
            val g = (tintVal shr 8 and 0xFF).toInt()
            val b = (tintVal and 0xFF).toInt()
            val baseR = (14 * 0.85f + r * 0.15f).toInt().coerceIn(0, 255)
            val baseG = (16 * 0.85f + g * 0.15f).toInt().coerceIn(0, 255)
            val baseB = (24 * 0.85f + b * 0.15f).toInt().coerceIn(0, 255)
            (0xFFL shl 24) or (baseR.toLong() shl 16) or (baseG.toLong() shl 8) or baseB.toLong()
        } else basePreset.panelColorArgb

        basePreset.copy(
            windowBlurRadiusPx = blurRadius,
            panelAlpha = opacity,
            dimAmount = backdropOpacity,
            cornerRadiusDp = cornerRadius,
            borderWidthDp = borderWidth,
            glowStrength = glowStrength,
            highlightStrength = highlightStrength,
            tintArgb = effectiveTint,
            glowColorArgb = effectiveGlow,
            borderColorArgb = effectiveBorder,
            panelColorArgb = effectivePanel
        )
    }

    LaunchedEffect(liveSnapshot) {
        onLiveSnapshotChanged(liveSnapshot)
    }

    // Track whether any parameters were modified from the saved state
    val hasUnsavedChanges = remember(
        blurRadius,
        opacity,
        backdropOpacity,
        cornerRadius,
        glowStrength,
        customTintArgb,
        initialCustomization
    ) {
        blurRadius != initialCustomization.blurRadius ||
            opacity != initialCustomization.opacity ||
            backdropOpacity != initialCustomization.backdropOpacity ||
            cornerRadius != initialCustomization.cornerRadius ||
            glowStrength != initialCustomization.glowStrength ||
            customTintArgb != initialCustomization.customTintArgb
    }

    fun handleDismissAttempt() {
        if (hasUnsavedChanges) {
            LightspeedHapticEngine.triggerWarning(context)
            showDiscardPrompt = true
        } else {
            LightspeedHapticEngine.tick(context)
            onDismiss()
        }
    }

    BackHandler {
        handleDismissAttempt()
    }

    fun applyProfile(profile: ThemeProfileManager.ThemeProfile) {
        LightspeedHapticEngine.tick(context)
        val p = profile.params
        p["blur"]?.let { blurRadius = it.toInt().coerceIn(0, 120) }
        p["opacity"]?.let { opacity = it.coerceIn(0f, 1f) }
        p["backdrop_opacity"]?.let { backdropOpacity = it.coerceIn(0f, 1f) }
        p["corner"]?.let { cornerRadius = it.coerceIn(0f, 48f) }
        p["glow"]?.let { glowStrength = it.coerceIn(0f, 1f) }
        customTintArgb = profile.customTintArgb
            ?: p["tint"]?.toLong()?.takeIf { it > 0L }
    }

    fun saveCurrentChanges() {
        LightspeedHapticEngine.tick(context)
        val updated = ThemeCustomizationManager.ThemeCustomization(
            styleId = styleId,
            blurRadius = blurRadius,
            opacity = opacity,
            backdropOpacity = backdropOpacity,
            cornerRadius = cornerRadius,
            borderWidth = borderWidth,
            glowStrength = glowStrength,
            highlightStrength = highlightStrength,
            customTintArgb = customTintArgb
        )
        ThemeCustomizationManager.saveCustomization(context, updated)
        onDismiss()
    }

    fun restoreDefaults() {
        LightspeedHapticEngine.tick(context)
        ThemeCustomizationManager.resetToDefaults(context, styleId)
        blurRadius = basePreset.windowBlurRadiusPx
        opacity = basePreset.panelAlpha
        backdropOpacity = basePreset.dimAmount
        cornerRadius = basePreset.cornerRadiusDp
        glowStrength = basePreset.glowStrength
        customTintArgb = null
    }

    // Modal Profile Naming Dialog
    if (isAddingNewProfile) {
        ThemeProfileNamingDialog(
            title = lsString(R.string.lg_save_new),
            initialName = "",
            onConfirm = { name ->
                val currentMap = mapOf(
                    "blur" to blurRadius.toFloat(),
                    "opacity" to opacity,
                    "backdrop_opacity" to backdropOpacity,
                    "corner" to cornerRadius,
                    "border" to borderWidth,
                    "glow" to glowStrength,
                    "highlight" to highlightStrength
                )
                ThemeProfileManager.saveProfile(prefs, styleId, name, currentMap, customTintArgb, context)
                profiles = ThemeProfileManager.getProfiles(prefs, styleId)
                isAddingNewProfile = false
            },
            onDismiss = { isAddingNewProfile = false }
        )
    }

    // Modal Profile Rename Dialog
    profileToRename?.let { profile ->
        ThemeProfileNamingDialog(
            title = lsString(R.string.lg_rename),
            initialName = profile.label,
            onConfirm = { newName ->
                ThemeProfileManager.renameProfile(prefs, styleId, profile, newName, context)
                profiles = ThemeProfileManager.getProfiles(prefs, styleId)
                profileToRename = null
            },
            onDismiss = { profileToRename = null }
        )
    }

    // Discard Unsaved Changes Warning Dialog
    if (showDiscardPrompt) {
        ThemeDiscardChangesDialog(
            presetDisplayName = basePreset.localizedName(),
            onConfirmDiscard = {
                showDiscardPrompt = false
                onDismiss()
            },
            onDismissRequest = { showDiscardPrompt = false }
        )
    }

    val hasGlowSupport = remember(basePreset.glowColorArgb) {
        (basePreset.glowColorArgb ushr 24) != 0L
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        // 1. Header Bar
        ThemeCustomizationHeader(
            displayName = basePreset.localizedName(),
            onCloseClick = { handleDismissAttempt() }
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Scrollable Body: Profiles, Sliders & Color Tint Infusion
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScrollWithEdgeFade(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Multi-Profile Preset Manager Section
            ThemeProfileSection(
                profiles = profiles,
                onSelectProfile = { applyProfile(it) },
                onRenameProfile = { profileToRename = it },
                onDeleteProfile = {
                    LightspeedHapticEngine.tick(context)
                    ThemeProfileManager.deleteProfile(prefs, styleId, it, context)
                    profiles = ThemeProfileManager.getProfiles(prefs, styleId)
                },
                onAddProfile = { isAddingNewProfile = true }
            )

            HorizontalDivider(color = LightspeedStyle.colors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            // Optical Sliders Section
            ThemeOpticalSlidersSection(
                styleId = styleId,
                hasGlowSupport = hasGlowSupport,
                opacity = opacity,
                onOpacityChange = { opacity = it },
                backdropOpacity = backdropOpacity,
                onBackdropOpacityChange = { backdropOpacity = it },
                blurRadius = blurRadius,
                onBlurRadiusChange = { blurRadius = it },
                cornerRadius = cornerRadius,
                onCornerRadiusChange = { cornerRadius = it },
                glowStrength = glowStrength,
                onGlowStrengthChange = { glowStrength = it }
            )

            HorizontalDivider(color = LightspeedStyle.colors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            // Global Backdrop Blur Engine Selector (Shared Across All 12 Themes)
            BackdropBlurModeSelector(
                selectedMode = blurMode,
                onModeSelected = { newMode ->
                    blurMode = newMode
                    BackdropBlurModeManager.setMode(context, newMode)
                    LightspeedHapticEngine.tick(context)
                }
            )

            // Color Tint Override Palette (Adaptive dynamically follows system wallpaper)
            if (basePreset.styleId != DeckStylePresets.ADAPTIVE.styleId) {
                ThemeColorTintSection(
                    context = context,
                    baseTintArgb = basePreset.tintArgb,
                    customTintArgb = customTintArgb,
                    onTintChanged = { customTintArgb = it }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        // 3. Bottom Action Bar: Restore Defaults & Save
        ThemeCustomizationBottomBar(
            hasUnsavedChanges = hasUnsavedChanges,
            onRestoreDefaults = { restoreDefaults() },
            onSaveAndApply = { saveCurrentChanges() }
        )
    }
}

/**
 * Standalone Dialog wrapper for callers outside [CentralCommandDeckDialog].
 */
@Composable
fun DeckThemeCustomizationDialog(
    context: Context,
    styleId: String = DeckStylePresets.PRISM.styleId,
    onDismiss: () -> Unit
) {
    val basePreset = remember(styleId) { DeckStylePresets.resolve(styleId) }
    var liveSnapshot by remember(styleId) { mutableStateOf(basePreset) }
    var blurMode by remember { mutableStateOf(BackdropBlurModeManager.getMode(context)) }
    val scrimContext = androidx.compose.ui.platform.LocalContext.current
    val activeDensity = LocalDensity.current
    val wm = remember(scrimContext) {
        scrimContext.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
    }
    val useBoundedNativeDialog = BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) && liveSnapshot.windowBlurRadiusPx > 0
    val (availWidthPx, availHeightPx) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, scrimContext.resources)
    val horizontalPadPx = with(activeDensity) { 24.dp.toPx() }
    val verticalPadPx = with(activeDensity) { 36.dp.toPx() }
    val cardWPx = ((availWidthPx - horizontalPadPx).coerceAtLeast(1f) * 0.98f).toInt().coerceAtLeast(1)
    val cardHPx = ((availHeightPx - verticalPadPx).coerceAtLeast(1f) * 0.88f).toInt().coerceAtLeast(1)
    val cardWDp = with(activeDensity) { cardWPx.toDp() }
    val cardHDp = with(activeDensity) { cardHPx.toDp() }

    val cornerPx = with(activeDensity) { liveSnapshot.cornerRadiusDp.dp.toPx() }
    val (stackedBlurPx, stackedDimAmount) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
        snapshot = liveSnapshot,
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
                heightPx = cardHPx,
                blurRadiusPx = stackedBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = stackedDimAmount
            )
        }
    ) {
        CompositionLocalProvider(LocalDensity provides activeDensity) {
            val dialogWindow = LocalDeckDialogWindow.current
                ?: (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val dialogComponent = androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider
            androidx.compose.runtime.SideEffect {
                blurMode = BackdropBlurModeManager.getMode(context)
                if (dialogWindow != null) {
                    BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                        window = dialogWindow,
                        useBoundedNative = useBoundedNativeDialog,
                        widthPx = cardWPx,
                        heightPx = cardHPx,
                        blurRadiusPx = stackedBlurPx,
                        cornerRadiusPx = cornerPx,
                        dimAmount = stackedDimAmount
                    )
                }
                if (useBoundedNativeDialog) {
                    (dialogComponent as? android.app.Dialog)?.setCanceledOnTouchOutside(true)
                }
            }
            val labCard: @Composable (Modifier) -> Unit = { cardMod ->
                DeckGlassCardSurface(
                    modifier = cardMod.blockScrimPassthrough(),
                    snapshotOverride = liveSnapshot,
                    isStackedModal = true
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        StyleLabEditorContent(
                            context = context,
                            styleId = styleId,
                            onLiveSnapshotChanged = { liveSnapshot = it },
                            onDismiss = onDismiss
                        )
                    }
                }
            }
            if (useBoundedNativeDialog) {
                labCard(Modifier.size(width = cardWDp, height = cardHDp))
            } else {
                // Unbounded MATCH_PARENT dialog window (e.g. Infinix / native blur off):
                // wrap in a centering Box + outside-tap scrim so Compose's exact root
                // constraints do not stretch the floating Live Lab card to 100% fullscreen.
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
                    labCard(
                        Modifier
                            .padding(horizontal = 12.dp, vertical = 18.dp)
                            .fillMaxWidth(0.98f)
                            .fillMaxHeight(0.88f)
                    )
                }
            }
        }
    }
}

/**
 * Backward compatibility alias for legacy callers expecting [LiquidGlassCustomizationDialog].
 */
@Composable
fun LiquidGlassCustomizationDialog(
    context: Context,
    onDismiss: () -> Unit
) = DeckThemeCustomizationDialog(context, DeckStylePresets.PRISM.styleId, onDismiss)
