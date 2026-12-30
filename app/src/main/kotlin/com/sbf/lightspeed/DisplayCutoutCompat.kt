package com.sbf.lightspeed

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.DisplayCutout
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.RequiresApi

/**
 * Returns the top display-cutout rect. `getBoundingRectTop` only exists on API 29+, so API 28
 * falls back to scanning `getBoundingRects` for the rect touching the top edge.
 */
@RequiresApi(Build.VERSION_CODES.P)
internal fun DisplayCutout.topCutoutRect(): Rect? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val direct = boundingRectTop
        if (!direct.isEmpty) return direct
    }
    return boundingRects.firstOrNull { !it.isEmpty && it.top <= 2 }
}

/** Returns API 28-safe top cutout inset in pixels using [topCutoutRect] and `safeInsetTop`. */
@RequiresApi(Build.VERSION_CODES.P)
internal fun DisplayCutout.topCutoutInsetPx(): Int =
    maxOf(topCutoutRect()?.bottom ?: 0, safeInsetTop)

/**
 * Resolves the live hardware top-edge display cutout rect for the current display rotation.
 * Returns `null` when no top cutout exists (including `ROTATION_180` where a top teardrop sits
 * physically at the bottom edge).
 */
internal fun resolveActiveTopCutoutRect(context: Context): Rect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val cutout = wm?.currentWindowMetrics?.windowInsets?.displayCutout
        if (cutout != null) {
            return cutout.topCutoutRect()?.takeIf { !it.isEmpty }
        }
    }
    val svc = LightspeedAccessibilityService.instance
    val liveCutout = svc?.statusBarOverlayView?.rootWindowInsets?.displayCutout
        ?: svc?.sensorTouchOverlayView?.rootWindowInsets?.displayCutout
    if (liveCutout != null) {
        return liveCutout.topCutoutRect()?.takeIf { !it.isEmpty }
    }
    val rotation = svc?.getScreenRotation() ?: Surface.ROTATION_0
    return if (rotation == Surface.ROTATION_0) {
        LightspeedNotchOverlay.cachedCutoutRect?.takeIf { !it.isEmpty }
    } else {
        null
    }
}

/**
 * When the Top Sensor Area significantly overlaps a top-bezel camera cutout (such as a teardrop /
 * Infinity-U notch whose glass has no capacitive digitizer plus OEM cutout touch rejection),
 * guarantees a clean live-glass skirt (`>= 26 dp`) below [topCutout.bottom] so gestures and holds
 * remain reliably responsive without inflating height on non-overlapping placements.
 */
internal fun computeEffectiveTopSensorHeightPx(
    sensorLeft: Float,
    spanPx: Float,
    sensorTop: Float,
    requestedHeightPx: Float,
    density: Float,
    topCutout: Rect?
): Float {
    if (topCutout == null || topCutout.isEmpty || spanPx <= 0f) return requestedHeightPx
    val overlapPx = (minOf(sensorLeft + spanPx, topCutout.right.toFloat()) - maxOf(sensorLeft, topCutout.left.toFloat()))
        .coerceAtLeast(0f)
    val significantHorizontalOverlap = overlapPx >= (spanPx * 0.30f) || overlapPx >= (topCutout.width() * 0.55f)
    if (!significantHorizontalOverlap || sensorTop >= topCutout.bottom.toFloat()) {
        return requestedHeightPx
    }
    val minBottomPx = topCutout.bottom.toFloat() + (26f * density)
    val neededHeight = (minBottomPx - sensorTop).coerceAtLeast(requestedHeightPx)
    return neededHeight.coerceAtMost(84f * density)
}
