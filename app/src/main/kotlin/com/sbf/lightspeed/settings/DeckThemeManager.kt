package com.sbf.lightspeed.settings

import android.content.Context
import android.view.WindowManager
import com.sbf.lightspeed.system.LightspeedDeckStyleManager
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Single source of truth for the selected Flight Control Deck style (pref_deck_style).
 *
 * Not used by any panel yet. When pref_deck_style is missing (fresh install, existing install,
 * or an old backup without the key) it is derived once from the legacy pref_deck_glass_style
 * and written back. Legacy keys are never removed, so rollback stays possible.
 *
 * Legacy backdrop style (pref_deck_backdrop_style) is intentionally NOT part of the snapshot yet.
 * Planned mapping: cosmic/void/frost_veil/clear stay a separate backdrop layer read through
 * LightspeedDeckStyleManager until panels adopt the snapshot.
 */
object DeckThemeManager {

    private const val LEGACY_LIQUID = "liquid"
    private const val LEGACY_FROST = "frost"
    private const val LEGACY_OBSIDIAN = "obsidian"

    private val _styleIdFlow = MutableStateFlow(DeckStylePresets.MATERIAL_3.styleId)
    private val _snapshotFlow = MutableStateFlow(DeckStylePresets.MATERIAL_3)
    private val _liveBackdropOpacityOverride = MutableStateFlow<Float?>(null)
    private var loaded = false
    private var previewStyleId: String? = null

    /** Current style id (a DeckStylePresets id). */
    val styleIdFlow: StateFlow<String> = _styleIdFlow

    /** Current snapshot; for Prism it carries the owner's Prism calibration values. */
    val snapshotFlow: StateFlow<DeckThemeSnapshot> = _snapshotFlow

    /** Live in-memory backdrop opacity override while dragging the slider in Live Lab. */
    val liveBackdropOpacityOverride: StateFlow<Float?> = _liveBackdropOpacityOverride

    fun setLiveBackdropOpacityOverride(opacity: Float?) {
        _liveBackdropOpacityOverride.value = opacity?.coerceIn(0f, 0.95f)
    }

    /** Legacy glass-style value to style id. Fresh installs (null) default to Material 3. */
    fun deriveFromLegacy(legacyGlassStyle: String?): String = when (legacyGlassStyle) {
        LEGACY_FROST -> DeckStylePresets.FROSTED.styleId
        LEGACY_OBSIDIAN -> DeckStylePresets.DARK.styleId
        LEGACY_LIQUID -> DeckStylePresets.PRISM.styleId
        null -> DeckStylePresets.MATERIAL_3.styleId
        else -> DeckStylePresets.PRISM.styleId
    }

    /**
     * Entitlement fallback: a gated (Infinity-only) style persisted by a non-Infinity user
     * (e.g. after upgrading from a build where it was free) resolves to Material 3.
     */
    private fun entitledStyleId(context: Context, id: String): String {
        val preset = DeckStylePresets.ALL.firstOrNull { it.styleId == id } ?: return DeckStylePresets.MATERIAL_3.styleId
        if (preset.freeTier) return id
        val unlocked = try { LightspeedInfinityManager.isUnlocked(context) } catch (_: Exception) { false }
        return if (unlocked) id else DeckStylePresets.MATERIAL_3.styleId
    }

    /** Returns the current style id, deriving and persisting it from the legacy key if missing. */
    @Synchronized
    fun getStyleId(context: Context): String {
        if (!loaded) refresh(context)
        return _styleIdFlow.value
    }

    /** Returns the persistent style id saved in preferences (ignoring any in-memory preview override). */
    @Synchronized
    fun getCommittedStyleId(context: Context): String {
        if (!loaded) refresh(context)
        val prefs = context.defaultPrefs()
        val stored = prefs.getString(LightspeedPreferences.KEY_DECK_STYLE, null)
        val knownIds = DeckStylePresets.ALL.map { it.styleId }
        val raw = if (stored != null && stored in knownIds) {
            stored
        } else {
            deriveFromLegacy(prefs.getString(LightspeedPreferences.KEY_DECK_GLASS_STYLE, null))
        }
        return entitledStyleId(context, raw)
    }

    /** Current snapshot (see [getStyleId] for lazy loading). */
    @Synchronized
    fun getSnapshot(context: Context): DeckThemeSnapshot {
        if (!loaded) refresh(context)
        return _snapshotFlow.value
    }

    /** Re-reads preferences (call after a backup import or reset). Runs the lazy derivation if needed. */
    @Synchronized
    fun refresh(context: Context) {
        previewStyleId = null
        val prefs = context.defaultPrefs()
        val stored = prefs.getString(LightspeedPreferences.KEY_DECK_STYLE, null)
        val knownIds = DeckStylePresets.ALL.map { it.styleId }
        val id = if (stored != null && stored in knownIds) {
            entitledStyleId(context, stored)
        } else {
            val derived = deriveFromLegacy(prefs.getString(LightspeedPreferences.KEY_DECK_GLASS_STYLE, null))
            val entitled = entitledStyleId(context, derived)
            prefs.edit().putString(LightspeedPreferences.KEY_DECK_STYLE, entitled).apply()
            entitled
        }
        publish(context, id)
        loaded = true
    }

    /**
     * Temporarily sets an in-memory preview style without writing to persistent preferences.
     * Updates [styleIdFlow] and [snapshotFlow] so any active surface immediately renders the preview.
     */
    @Synchronized
    fun setPreviewOverride(context: Context, styleId: String) {
        if (DeckStylePresets.ALL.none { it.styleId == styleId }) return
        if (!loaded) refresh(context)
        previewStyleId = styleId
        publish(context, styleId)
        syncLiveBackdropOnThemeTransition(context = context, forceRecapture = false)
    }

    /**
     * Clears the in-memory preview override and reverts [styleIdFlow] and [snapshotFlow]
     * to the committed preference state.
     */
    @Synchronized
    fun clearPreviewOverride(context: Context) {
        if (previewStyleId == null) return
        previewStyleId = null
        val id = getCommittedStyleId(context)
        publish(context, id)
        syncLiveBackdropOnThemeTransition(context = context, forceRecapture = false)
    }

    /**
     * Selects a style. Writes pref_deck_style; for prism, frosted and dark it also writes the
     * matching legacy glass-style value so the old UI stays consistent. Other styles leave
     * the legacy keys unchanged. Unknown ids are ignored.
     */
    @Synchronized
    fun setStyle(context: Context, styleId: String) {
        if (DeckStylePresets.ALL.none { it.styleId == styleId }) return
        previewStyleId = null
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_DECK_STYLE, styleId).apply()
        when (styleId) {
            DeckStylePresets.PRISM.styleId -> LightspeedDeckStyleManager.setDeckGlassStyle(context, LEGACY_LIQUID)
            DeckStylePresets.FROSTED.styleId -> LightspeedDeckStyleManager.setDeckGlassStyle(context, LEGACY_FROST)
            DeckStylePresets.DARK.styleId -> LightspeedDeckStyleManager.setDeckGlassStyle(context, LEGACY_OBSIDIAN)
        }
        publish(context, styleId)
        loaded = true
        syncLiveBackdropOnThemeTransition(context = context, forceRecapture = false)
    }

    /**
     * Pure decision rule for screenshot-backed theme transitions:
     * - Reuses an already-captured clean backdrop when switching between blurred themes (e.g.
     *   Liquid Jelly -> Glass Lava) so Lightspeed never flickers or risks capturing itself.
     * - Triggers a masked capture when no backdrop exists yet (e.g. Material 3 -> Glass Lava
     *   or Native -> Screenshot mode) or when [forceRecapture] is explicitly requested.
     */
    internal fun shouldRecaptureBackdropOnThemeTransition(
        nextBlurRadiusPx: Int,
        nextPanelAlpha: Float,
        useScreenshotBlur: Boolean,
        hasExistingBackdrop: Boolean,
        forceRecapture: Boolean
    ): Boolean {
        if (!useScreenshotBlur) return false
        if (nextBlurRadiusPx <= 0 || nextPanelAlpha >= 0.99f) return false
        return forceRecapture || !hasExistingBackdrop
    }

    /**
     * Routes all screenshot-backed theme transitions through the single masked
     * hide -> wait -> commit -> capture -> restore helper so Lightspeed windows and
     * overlays never capture themselves in the backdrop snapshot.
     */
    fun syncLiveBackdropOnThemeTransition(context: Context, forceRecapture: Boolean = false) {
        val nextSnapshot = _snapshotFlow.value
        val nextBlurRadius = nextSnapshot.windowBlurRadiusPx
        val isOpaquePanel = nextSnapshot.panelAlpha >= 0.99f
        val hasVisibleHosts = CentralCommandBackdropBlur.hasRegisteredHostWindows() ||
            CentralCommandCaptureMaskHelper.hasVisibleHostSurfaces() ||
            CentralCommandActivity.isActive ||
            com.sbf.lightspeed.CockpitGearPickerActivity.isActive ||
            com.sbf.lightspeed.system.UnifiedSystemDeckHost.isShowing()
        if (!hasVisibleHosts) return

        val wm = CentralCommandActivity.activeInstance?.windowManager
            ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        val blurMode = BackdropBlurModeManager.getMode(context)
        val useScreenshot = BackdropBlurModeManager.shouldUseScreenshotBlur(wm, blurMode)

        if (nextBlurRadius <= 0 || isOpaquePanel || !useScreenshot) {
            CentralCommandBackdropBlur.clearBitmap()
            CentralCommandActivity.updateAnyActiveWindowBlur()
        } else if (shouldRecaptureBackdropOnThemeTransition(
                nextBlurRadiusPx = nextBlurRadius,
                nextPanelAlpha = nextSnapshot.panelAlpha,
                useScreenshotBlur = useScreenshot,
                hasExistingBackdrop = CentralCommandBackdropBlur.backdropBitmap != null,
                forceRecapture = forceRecapture
            )
        ) {
            CentralCommandBackdropBlur.prepareForCentralCommand(
                windowManager = wm,
                forceRecapture = true,
                settleDelayMs = 0L,
                hideActiveHosts = true
            ) {
                CentralCommandActivity.updateAnyActiveWindowBlur()
            }
        } else {
            CentralCommandActivity.updateAnyActiveWindowBlur()
        }
    }

    private fun publish(context: Context, id: String) {
        val basePreset = DeckStylePresets.resolve(id)
        _styleIdFlow.value = basePreset.styleId
        val custom = ThemeCustomizationManager.getCustomization(context, basePreset.styleId)
        val snapshotWithCustom = custom.toSnapshot(basePreset)
        _snapshotFlow.value = if (basePreset.styleId == DeckStylePresets.PRISM.styleId) {
            mergePrismCalibration(context, snapshotWithCustom)
        } else {
            snapshotWithCustom
        }
        try {
            val widgetIntent = android.content.Intent("com.sbf.lightspeed.widget.ACTION_REFRESH_THEME").apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(widgetIntent)
        } catch (_: Exception) {}
    }

    /**
     * Overlays the owner's current Prism calibration (legacy Prism settings) on the preset
     * only when no user customization is saved. When a user customization exists, panelAlpha,
     * windowBlurRadiusPx, progressiveEndBlurPx and tintArgb come from the saved customization.
     */
    private fun mergePrismCalibration(context: Context, preset: DeckThemeSnapshot): DeckThemeSnapshot {
        val hasCustomization = ThemeCustomizationManager.hasCustomization(context.defaultPrefs(), preset.styleId)
        if (hasCustomization) {
            return preset.copy(
                progressiveStartBlurPx = minOf(preset.progressiveStartBlurPx, preset.windowBlurRadiusPx),
                progressiveEndBlurPx = preset.windowBlurRadiusPx
            )
        }
        val cfg = LightspeedDeckStyleManager.getLiquidGlassConfig(context)
        return preset.copy(
            panelAlpha = cfg.opacity,
            windowBlurRadiusPx = cfg.blurRadius,
            progressiveStartBlurPx = minOf(preset.progressiveStartBlurPx, cfg.blurRadius),
            progressiveEndBlurPx = cfg.blurRadius,
            tintArgb = if (cfg.useCustomColor) cfg.customColor else preset.tintArgb
        )
    }
}
