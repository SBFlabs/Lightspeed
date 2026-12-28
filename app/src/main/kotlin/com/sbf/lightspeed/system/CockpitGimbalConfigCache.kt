package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences
import com.sbf.lightspeed.DeepSpaceGearGeometry
import com.sbf.lightspeed.settings.CanvasThemePalette
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.resolveCanvasPalette

/**
 * High-performance in-memory cache for Cockpit Gimbal & Reticle configuration.
 * Prevents defaultPrefs() string lookups on every 120Hz frame of Cockpit Hangar rendering.
 */
object CockpitGimbalConfigCache {

    @Volatile private var isRegistered = false
    @Volatile private var cachedReticleStyle: String? = null
    @Volatile private var cachedReticleOrientation: String? = null
    @Volatile private var cachedGearShape: String? = null
    @Volatile private var cachedDpiIndependent: Boolean? = null
    @Volatile private var cachedCustomDiameterScale: Float? = null
    @Volatile private var cachedIconSizeScale: Float? = null
    @Volatile private var cachedUnitScale: Float? = null
    @Volatile private var cachedColorMode: String? = null
    @Volatile var lastResolvedPalette: CanvasThemePalette? = null
        private set

    // In-memory "Try-Before-You-Buy" Hangar previews (never written to SharedPreferences until unlocked)
    @Volatile var previewGearShape: String? = null
        private set
    @Volatile var previewReticleStyle: String? = null
        private set
    @Volatile var previewFeatureLabel: String? = null
        private set

    fun setShapePreview(shape: String, featureLabel: String) {
        previewGearShape = shape
        previewFeatureLabel = featureLabel
    }

    fun setReticlePreview(reticle: String, featureLabel: String) {
        previewReticleStyle = reticle
        previewFeatureLabel = featureLabel
    }

    fun clearPreview() {
        previewGearShape = null
        previewReticleStyle = null
        previewFeatureLabel = null
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null ||
            key == LightspeedPreferences.KEY_GEAR_RETICLE_STYLE ||
            key == LightspeedPreferences.KEY_COCKPIT_RETICLE_ORIENTATION ||
            key == LightspeedPreferences.KEY_GEAR_SHAPE ||
            key == LightspeedPreferences.KEY_GEAR_DPI_INDEPENDENT ||
            key == LightspeedPreferences.KEY_GEAR_CUSTOM_DIAMETER_SCALE ||
            key == LightspeedPreferences.KEY_GEAR_ICON_SIZE_SCALE ||
            key == LightspeedPreferences.KEY_COCKPIT_COLOR_MODE ||
            key == LightspeedPreferences.KEY_DECK_STYLE
        ) {
            flush()
        }
    }

    private fun ensureListener(context: Context) {
        if (!isRegistered) {
            synchronized(this) {
                if (!isRegistered) {
                    val appContext = context.applicationContext ?: context
                    appContext.defaultPrefs().registerOnSharedPreferenceChangeListener(prefListener)
                    isRegistered = true
                }
            }
        }
    }

    fun flush() {
        cachedReticleStyle = null
        cachedReticleOrientation = null
        cachedGearShape = null
        cachedDpiIndependent = null
        cachedCustomDiameterScale = null
        cachedIconSizeScale = null
        cachedUnitScale = null
        cachedColorMode = null
        lastResolvedPalette = null
    }

    fun getColorMode(context: Context): String {
        cachedColorMode?.let { return it }
        ensureListener(context)
        val v = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_COCKPIT_COLOR_MODE,
            LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION
        ) ?: LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION
        cachedColorMode = v
        return v
    }

    fun resolveCockpitPalette(context: Context): CanvasThemePalette {
        val snapshot = DeckThemeManager.getSnapshot(context)
        val mode = getColorMode(context)
        val p = snapshot.resolveCanvasPalette(context, mode)
        lastResolvedPalette = p
        return p
    }

    fun getReticleStyle(context: Context): String {
        cachedReticleStyle?.let { return it }
        ensureListener(context)
        val v = context.defaultPrefs().getString(LightspeedPreferences.KEY_GEAR_RETICLE_STYLE, "tactical") ?: "tactical"
        cachedReticleStyle = v
        return v
    }

    fun getReticleOrientation(context: Context): String {
        cachedReticleOrientation?.let { return it }
        ensureListener(context)
        val v = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_COCKPIT_RETICLE_ORIENTATION,
            LightspeedPreferences.RETICLE_ORIENTATION_CLASSIC_180
        ) ?: LightspeedPreferences.RETICLE_ORIENTATION_CLASSIC_180
        cachedReticleOrientation = v
        return v
    }

    fun getGearShape(context: Context): String {
        cachedGearShape?.let { return it }
        ensureListener(context)
        val v = CockpitGearRepository.getGearShape(context)
        cachedGearShape = v
        return v
    }

    fun isDpiIndependent(context: Context): Boolean {
        cachedDpiIndependent?.let { return it }
        ensureListener(context)
        val v = CockpitGearRepository.isGearDpiIndependent(context)
        cachedDpiIndependent = v
        return v
    }

    fun getCustomDiameterScale(context: Context): Float {
        cachedCustomDiameterScale?.let { return it }
        ensureListener(context)
        val v = CockpitGearRepository.getGearCustomDiameterScale(context)
        cachedCustomDiameterScale = v
        return v
    }

    fun getIconSizeScale(context: Context): Float {
        cachedIconSizeScale?.let { return it }
        ensureListener(context)
        val v = CockpitGearRepository.getGearIconSizeScale(context)
        cachedIconSizeScale = v
        return v
    }

    fun getUnitScale(context: Context): Float {
        cachedUnitScale?.let { return it }
        val v = DeepSpaceGearGeometry.computeGearUnitScale(context)
        cachedUnitScale = v
        return v
    }
}
