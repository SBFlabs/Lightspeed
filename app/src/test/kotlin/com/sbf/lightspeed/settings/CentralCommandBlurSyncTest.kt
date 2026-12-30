package com.sbf.lightspeed.settings

import android.content.res.Configuration
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CentralCommandBlurSyncTest {

    @Test
    fun transitionBlurRadiusRampsMonotonicallyFromZeroToTargetAndBack() {
        val target = 60
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(target, 0f))
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(target, 0.008f))
        val quarter = BackdropBlurModeManager.scaleTransitionBlurRadius(target, 0.25f)
        val half = BackdropBlurModeManager.scaleTransitionBlurRadius(target, 0.5f)
        val threeQuarter = BackdropBlurModeManager.scaleTransitionBlurRadius(target, 0.75f)
        val full = BackdropBlurModeManager.scaleTransitionBlurRadius(target, 1f)

        assertTrue(quarter in 1 until half)
        assertTrue(half in (quarter + 1) until threeQuarter)
        assertTrue(threeQuarter in (half + 1) until full)
        assertEquals(target, full)
    }

    @Test
    fun opaqueOrZeroBlurTargetAlwaysReturnsZero() {
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(0, 0f))
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(0, 0.5f))
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(0, 1f))
        assertEquals(0, BackdropBlurModeManager.scaleTransitionBlurRadius(-10, 1f))
    }

    @Test
    fun transitionDimScalesCleanlyAndClamps() {
        assertEquals(0f, BackdropBlurModeManager.scaleTransitionDimAmount(0.5f, 0f), 0.0001f)
        assertEquals(0.25f, BackdropBlurModeManager.scaleTransitionDimAmount(0.5f, 0.5f), 0.001f)
        assertEquals(0.5f, BackdropBlurModeManager.scaleTransitionDimAmount(0.5f, 1f), 0.001f)
        assertEquals(0.95f, BackdropBlurModeManager.scaleTransitionDimAmount(1.4f, 1.5f), 0.001f)
    }

    @Test
    fun outsideWindowTouchDetectsOutOfBoundsActionDownAndActionOutside() {
        assertTrue(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_OUTSIDE, 100f, 100f, 800, 1400, 16
            )
        )
        assertTrue(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_DOWN, -25f, 400f, 800, 1400, 16
            )
        )
        // Regression guard: narrow 8px side margin outside the floating card must still dismiss
        // instead of getting swallowed by scaledWindowTouchSlop.
        assertTrue(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_DOWN, -8f, 400f, 800, 1400, 16
            )
        )
        assertTrue(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_DOWN, 808f, 400f, 800, 1400, 16
            )
        )
        assertTrue(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_DOWN, 400f, 1450f, 800, 1400, 16
            )
        )
        assertFalse(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_DOWN, 400f, 400f, 800, 1400, 16
            )
        )
        assertFalse(
            BackdropBlurModeManager.isOutsideWindowTouch(
                MotionEvent.ACTION_UP, -50f, -50f, 800, 1400, 16
            )
        )
    }

    @Test
    fun boundsMatchOrientationDetectsStaleRotationMetrics() {
        assertTrue(BackdropBlurModeManager.boundsMatchOrientation(1920, 1200, Configuration.ORIENTATION_LANDSCAPE))
        assertFalse(BackdropBlurModeManager.boundsMatchOrientation(1200, 1920, Configuration.ORIENTATION_LANDSCAPE))
        assertTrue(BackdropBlurModeManager.boundsMatchOrientation(1200, 1920, Configuration.ORIENTATION_PORTRAIT))
        assertFalse(BackdropBlurModeManager.boundsMatchOrientation(1920, 1200, Configuration.ORIENTATION_PORTRAIT))
    }
}
