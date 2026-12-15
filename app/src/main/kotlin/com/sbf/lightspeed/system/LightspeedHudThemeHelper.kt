package com.sbf.lightspeed.system

import android.graphics.Color
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.DeckThemeSnapshot

data class HudThemeSpec(
    val panelColor: Int,
    val panelAlpha: Float,
    val blurRadiusPx: Float,
    val tintColor: Int,
    val borderColor: Int,
    val borderWidthPx: Float,
    val cornerRadiusPx: Float,
    val glowColor: Int,
    val glowStrength: Float,
    val highlightStrength: Float,
    val isCentralTheme: Boolean
)

object LightspeedHudThemeHelper {
    private fun srgbChannelToLinear(channel8Bit: Int): Double {
        val c = channel8Bit.coerceIn(0, 255) / 255.0
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    internal fun relativeLuminance(argb: Int): Double {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * srgbChannelToLinear(r) +
            0.7152 * srgbChannelToLinear(g) +
            0.0722 * srgbChannelToLinear(b)
    }

    internal fun contrastRatio(fgArgb: Int, bgArgb: Int): Float {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return ((lighter + 0.05) / (darker + 0.05)).toFloat()
    }

    /**
     * Ensures HUD accents meet the >= 3.5:1 contrast floor against dark HUD panels
     * by blending gently toward white when monochrome or dark wallpapers produce dim accents.
     */
    internal fun enforceHudAccentContrast(
        accentArgb: Int,
        panelArgb: Int,
        minContrast: Float = 3.5f
    ): Int {
        val opaqueAccent = accentArgb or (0xFF shl 24)
        if (contrastRatio(opaqueAccent, panelArgb) >= minContrast) return opaqueAccent
        val baseR = (opaqueAccent ushr 16) and 0xFF
        val baseG = (opaqueAccent ushr 8) and 0xFF
        val baseB = opaqueAccent and 0xFF
        var lo = 0f
        var hi = 1f
        var best = (0xFF shl 24) or (255 shl 16) or (255 shl 8) or 255
        repeat(8) {
            val mid = (lo + hi) * 0.5f
            val r = (baseR + (255 - baseR) * mid).toInt().coerceIn(0, 255)
            val g = (baseG + (255 - baseG) * mid).toInt().coerceIn(0, 255)
            val b = (baseB + (255 - baseB) * mid).toInt().coerceIn(0, 255)
            val candidate = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            if (contrastRatio(candidate, panelArgb) >= minContrast) {
                best = candidate
                hi = mid
            } else {
                lo = mid
            }
        }
        return best
    }

    fun resolveSpec(
        useCentralTheme: Boolean,
        primaryColor: Int,
        density: Float,
        colorMode: String = if (useCentralTheme) LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12 else LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
    ): HudThemeSpec {
        val r = Color.red(primaryColor)
        val g = Color.green(primaryColor)
        val b = Color.blue(primaryColor)
        if (!useCentralTheme || colorMode == LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC) {
            val m3Panel = Color.rgb((16 + r * 0.12f).toInt().coerceIn(0, 255), (20 + g * 0.12f).toInt().coerceIn(0, 255), (32 + b * 0.12f).toInt().coerceIn(0, 255))
            val safeM3Accent = enforceHudAccentContrast(primaryColor, m3Panel)
            return HudThemeSpec(
                panelColor = m3Panel,
                panelAlpha = 0.92f,
                blurRadiusPx = 0f,
                tintColor = safeM3Accent,
                borderColor = Color.argb(175, Color.red(safeM3Accent), Color.green(safeM3Accent), Color.blue(safeM3Accent)),
                borderWidthPx = 1.5f * density,
                cornerRadiusPx = 12f * density,
                glowColor = safeM3Accent,
                glowStrength = 0.30f,
                highlightStrength = 0.70f,
                isCentralTheme = false
            )
        }
        val snapshot: DeckThemeSnapshot = DeckThemeManager.snapshotFlow.value
        val rawPanel = snapshot.panelColorArgb.toInt()
        val rawTint = snapshot.tintArgb.toInt()
        val rawBorder = snapshot.borderColorArgb.toInt()
        val rawGlow = snapshot.glowColorArgb.toInt()

        val pR = Color.red(rawPanel)
        val pG = Color.green(rawPanel)
        val pB = Color.blue(rawPanel)
        val panelOpaque = Color.rgb(pR, pG, pB)

        // Enforce a crisp minimum frosted screenshot blur floor on Deflector Scrubber HUDs
        // whenever Screenshot or Automatic fallback blur is active, even if a theme slider is 0
        // (e.g. Material 3 on Samsung One UI). Avoid multiplying by screen density because
        // CentralCommandBackdropBlur.getBlurredCanvasBitmap already scales radiusPx to 1/4-res buckets;
        // 30f keeps frosted background structure legible instead of dissolving into flat mud on 3x screens.
        val rawBlurPx = snapshot.windowBlurRadiusPx.toFloat().coerceAtLeast(0f)
        val blurMode = com.sbf.lightspeed.settings.BackdropBlurModeManager.modeFlow.value
        val isScreenshotBlurActive = rawBlurPx > 0f && (
            blurMode == com.sbf.lightspeed.settings.BackdropBlurMode.SCREENSHOT ||
                (blurMode == com.sbf.lightspeed.settings.BackdropBlurMode.AUTOMATIC &&
                    !com.sbf.lightspeed.settings.CentralCommandActivity.isCrossWindowBlurActive)
            )
        val isNativeBlurActive = rawBlurPx > 0f && !isScreenshotBlurActive && (
            blurMode == com.sbf.lightspeed.settings.BackdropBlurMode.NATIVE ||
                (blurMode == com.sbf.lightspeed.settings.BackdropBlurMode.AUTOMATIC &&
                    com.sbf.lightspeed.settings.CentralCommandActivity.isCrossWindowBlurActive)
            )
        val blurPx = rawBlurPx
        val minAlpha = if (blurPx <= 0f) 0.20f else 0.14f
        val isOpaqueMaterial3Fallback = blurPx > 0f && isScreenshotBlurActive &&
            snapshot.styleId == com.sbf.lightspeed.settings.DeckStylePresets.MATERIAL_3.styleId
        // When screenshot blur is active over opaque Material 3 (panelAlpha == 1.0f), cap the overlay
        // substrate alpha to 0.30f so the frosted backdrop stays distinctly translucent over dark apps;
        // for other 12-Theme presets with screenshot blur active, cap at 0.56f so blurred glass
        // remains visibly translucent rather than reading as a solid card.
        val maxAlpha = when {
            isOpaqueMaterial3Fallback -> 0.30f
            blurPx > 0f && isScreenshotBlurActive -> 0.56f
            else -> 1.0f
        }
        val baseNativeAlpha = if (isNativeBlurActive) {
            if (snapshot.styleId == com.sbf.lightspeed.settings.DeckStylePresets.MATERIAL_3.styleId) {
                snapshot.panelAlpha
            } else {
                com.sbf.lightspeed.settings.BackdropBlurModeManager.resolveNativeBlurPanelAlpha(
                    snapshot.styleId,
                    snapshot.panelAlpha
                )
            }
        } else {
            snapshot.panelAlpha
        }
        val safeAlpha = baseNativeAlpha.coerceIn(minAlpha, maxAlpha)

        // Ensure legible, full-opacity tint contrast for icons, progress bars, headers & values
        val tR = Color.red(rawTint)
        val tG = Color.green(rawTint)
        val tB = Color.blue(rawTint)
        val opaqueTint = Color.rgb(tR, tG, tB)
        val lum = (0.299f * tR + 0.587f * tG + 0.114f * tB) / 255f
        val safeTint = if (lum < 0.45f) Color.WHITE else opaqueTint

        val corner = (snapshot.cornerRadiusDp * 0.45f * density).coerceIn(0f, 32f * density)
        val minStroke = if (safeAlpha < 0.34f || blurPx <= 0f) 1.15f * density else 0.75f * density
        val stroke = (snapshot.borderWidthDp * density).coerceIn(minStroke, 6f * density)
        val safeBorder = if (Color.alpha(rawBorder) < 130) Color.argb(175, tR, tG, tB) else rawBorder
        val safeHighlight = if (isOpaqueMaterial3Fallback) {
            snapshot.highlightStrength.coerceAtLeast(0.42f).coerceIn(0f, 1.5f)
        } else {
            snapshot.highlightStrength.coerceIn(0f, 1.5f)
        }

        if (colorMode == LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION) {
            val fusedPanel = Color.rgb(
                (pR * 0.78f + r * 0.22f).toInt().coerceIn(0, 255),
                (pG * 0.78f + g * 0.22f).toInt().coerceIn(0, 255),
                (pB * 0.78f + b * 0.22f).toInt().coerceIn(0, 255)
            )
            val safeHybridAccent = enforceHudAccentContrast(primaryColor, fusedPanel)
            val hR = Color.red(safeHybridAccent)
            val hG = Color.green(safeHybridAccent)
            val hB = Color.blue(safeHybridAccent)
            val bR = Color.red(safeBorder)
            val bG = Color.green(safeBorder)
            val bB = Color.blue(safeBorder)
            val fusedBorder = Color.argb(
                Color.alpha(safeBorder).coerceAtLeast(185),
                (bR * 0.40f + hR * 0.60f).toInt().coerceIn(0, 255),
                (bG * 0.40f + hG * 0.60f).toInt().coerceIn(0, 255),
                (bB * 0.40f + hB * 0.60f).toInt().coerceIn(0, 255)
            )
            return HudThemeSpec(
                panelColor = fusedPanel,
                panelAlpha = safeAlpha,
                blurRadiusPx = blurPx,
                tintColor = safeHybridAccent,
                borderColor = fusedBorder,
                borderWidthPx = stroke,
                cornerRadiusPx = corner,
                glowColor = safeHybridAccent,
                glowStrength = snapshot.glowStrength.coerceAtLeast(0.25f).coerceIn(0f, 1.5f),
                highlightStrength = safeHighlight,
                isCentralTheme = true
            )
        }

        return HudThemeSpec(
            panelColor = panelOpaque,
            panelAlpha = safeAlpha,
            blurRadiusPx = blurPx,
            tintColor = safeTint,
            borderColor = safeBorder,
            borderWidthPx = stroke,
            cornerRadiusPx = corner,
            glowColor = if (Color.alpha(rawGlow) == 0) safeTint else rawGlow,
            glowStrength = snapshot.glowStrength.coerceIn(0f, 1.5f),
            highlightStrength = safeHighlight,
            isCentralTheme = true
        )
    }
}
