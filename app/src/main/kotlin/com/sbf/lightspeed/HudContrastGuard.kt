package com.sbf.lightspeed

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure JVM WCAG 2.1 luminance & contrast-floor utility for HUD Canvas widgets.
 * Preserves Material 3 hue strictly while lifting luminance if contrast drops below [DEFAULT_MIN_CONTRAST_RATIO].
 */
object HudContrastGuard {
    /** Representative dark HUD surface backdrop (RGB 18, 22, 30) used for contrast floor checks. */
    val DARK_HUD_BACKDROP_ARGB: Int = packArgb(255, 18, 22, 30)

    const val DEFAULT_MIN_CONTRAST_RATIO: Double = 3.5

    internal fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    /** Computes WCAG 2.1 relative luminance in `[0.0, 1.0]` for an ARGB integer. */
    fun relativeLuminance(argb: Int): Double {
        fun linearize(channel: Int): Double {
            val s = (channel and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = linearize(argb ushr 16)
        val g = linearize(argb ushr 8)
        val b = linearize(argb)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Computes WCAG 2.1 contrast ratio in `[1.0, 21.0]` between two opaque ARGB colors. */
    fun contrastRatio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * Preserves [foregroundArgb]'s hue and alpha while lifting luminance toward white only as much
     * as needed to meet [minRatio] against [backgroundArgb].
     */
    fun ensureMinimumContrastArgb(
        foregroundArgb: Int,
        backgroundArgb: Int = DARK_HUD_BACKDROP_ARGB,
        minRatio: Double = DEFAULT_MIN_CONTRAST_RATIO
    ): Int {
        if (contrastRatio(foregroundArgb, backgroundArgb) >= minRatio) {
            return foregroundArgb
        }
        val a = (foregroundArgb ushr 24) and 0xFF
        val r0 = (foregroundArgb ushr 16) and 0xFF
        val g0 = (foregroundArgb ushr 8) and 0xFF
        val b0 = foregroundArgb and 0xFF

        var low = 0.0
        var high = 1.0
        var best = packArgb(a, 255, 255, 255)
        repeat(14) {
            val mid = (low + high) * 0.5
            val r = (r0 + (255 - r0) * mid).roundToInt().coerceIn(0, 255)
            val g = (g0 + (255 - g0) * mid).roundToInt().coerceIn(0, 255)
            val b = (b0 + (255 - b0) * mid).roundToInt().coerceIn(0, 255)
            val candidate = packArgb(a, r, g, b)
            if (contrastRatio(candidate, backgroundArgb) >= minRatio) {
                best = candidate
                high = mid
            } else {
                low = mid
            }
        }
        return best
    }
}
