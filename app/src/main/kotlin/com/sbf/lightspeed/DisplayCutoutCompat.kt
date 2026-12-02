package com.sbf.lightspeed

import android.graphics.Rect
import android.os.Build
import android.view.DisplayCutout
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
