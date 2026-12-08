package com.sbf.lightspeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverscrollEdgeLatchTest {

    @Test
    fun armBounceOffDisarmsForEntireTouchSessionAndResetsOnNewSession() {
        val latch = OverscrollEdgeLatch()
        val threshold = 100f
        val hysteresis = 15f
        val backOffStep = 60f

        // Approach threshold without crossing -> not armed yet
        assertEquals(
            OverscrollEdgeLatch.Outcome.NONE,
            latch.update(
                inEdgeZone = true,
                pullPx = 70f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertFalse(latch.armed)
        assertFalse(latch.disarmedForSession)

        // Overshoot past threshold -> arms hidden slot and requests reveal haptic
        assertEquals(
            OverscrollEdgeLatch.Outcome.ARMED_WITH_HAPTIC,
            latch.update(
                inEdgeZone = true,
                pullPx = 110f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertTrue(latch.armed)
        assertEquals(1f, latch.glideFraction(threshold), 0.001f)

        // Small thumb tremble (< backOffStep) after overshooting to 160f keeps slot armed
        assertEquals(
            OverscrollEdgeLatch.Outcome.NONE,
            latch.update(
                inEdgeZone = true,
                pullPx = 160f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertEquals(
            OverscrollEdgeLatch.Outcome.NONE,
            latch.update(
                inEdgeZone = true,
                pullPx = 135f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertTrue(latch.armed)

        // Back off 1 step (>= backOffStep from peak 160f) -> disarms slot & locks out session
        assertEquals(
            OverscrollEdgeLatch.Outcome.BOUNCED_OFF_LOCKED,
            latch.update(
                inEdgeZone = true,
                pullPx = 95f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertFalse(latch.armed)
        assertTrue(latch.disarmedForSession)
        assertEquals(0f, latch.glideFraction(threshold), 0.001f)

        // Subsequent pull past threshold in same touch session stays disarmed
        assertEquals(
            OverscrollEdgeLatch.Outcome.NONE,
            latch.update(
                inEdgeZone = true,
                pullPx = 180f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertFalse(latch.armed)
        assertTrue(latch.disarmedForSession)

        // New touch session resets latch cleanly
        latch.reset()
        assertFalse(latch.disarmedForSession)
        assertEquals(
            OverscrollEdgeLatch.Outcome.ARMED_WITH_HAPTIC,
            latch.update(
                inEdgeZone = true,
                pullPx = 120f,
                passedAnchorDetentBack = false,
                thresholdPx = threshold,
                hysteresisPx = hysteresis,
                backOffStepPx = backOffStep,
                vectorLocked = false
            )
        )
        assertTrue(latch.armed)
    }

    @Test
    fun pullingBackBeforeArmingDoesNotLockOutSession() {
        val latch = OverscrollEdgeLatch()

        latch.update(true, 60f, false, 100f, 15f, 60f, false)
        assertFalse(latch.armed)

        // Return inside rail without ever arming -> clears accumulator, stays unlocked
        latch.update(false, 0f, true, 100f, 15f, 60f, false)
        assertFalse(latch.disarmedForSession)

        val outcome = latch.update(true, 110f, false, 100f, 15f, 60f, false)
        assertEquals(OverscrollEdgeLatch.Outcome.ARMED_WITH_HAPTIC, outcome)
        assertTrue(latch.armed)
    }
}
