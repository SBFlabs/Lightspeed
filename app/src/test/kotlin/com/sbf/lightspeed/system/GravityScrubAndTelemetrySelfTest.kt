package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.LightspeedOrientationManager.GravityScrubStop
import com.sbf.lightspeed.system.display.TelemetryPackageMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GravityScrubAndTelemetrySelfTest {

    @Test
    fun fractionToGravityScrubStop_mapsMonotonicallyAcrossFourStops() {
        assertEquals(GravityScrubStop.AUTO_ROTATE_OFF, GravityScrubLogic.fractionToStop(-0.2f))
        assertEquals(GravityScrubStop.AUTO_ROTATE_OFF, GravityScrubLogic.fractionToStop(0.0f))
        assertEquals(GravityScrubStop.AUTO_ROTATE_ON, GravityScrubLogic.fractionToStop(0.33f))
        assertEquals(GravityScrubStop.SENSOR_PORTRAIT, GravityScrubLogic.fractionToStop(0.67f))
        assertEquals(GravityScrubStop.GYRO_360, GravityScrubLogic.fractionToStop(1.0f))
        assertEquals(GravityScrubStop.GYRO_360, GravityScrubLogic.fractionToStop(1.5f))
    }

    @Test
    fun stepGravityScrubIndex_clampsAtBoundsWithoutWrapping() {
        assertEquals(0, GravityScrubLogic.stepIndex(0, -1))
        assertEquals(1, GravityScrubLogic.stepIndex(0, 1))
        assertEquals(2, GravityScrubLogic.stepIndex(1, 1))
        assertEquals(3, GravityScrubLogic.stepIndex(2, 1))
        assertEquals(3, GravityScrubLogic.stepIndex(3, 1))
        assertEquals(2, GravityScrubLogic.stepIndex(3, -1))
    }

    @Test
    fun gravityScrubPreviewAndCommit_defersToLiftAndDiscardsOnCancel() {
        val (next1, haptic1) = GravityScrubLogic.resolvePreviewStep(0, 1)
        assertEquals(1, next1)
        assertTrue(haptic1)

        val (sameAtMax, hapticMax) = GravityScrubLogic.resolvePreviewStep(3, 1)
        assertEquals(3, sameAtMax)
        assertFalse(hapticMax)

        assertTrue(GravityScrubLogic.shouldCommitOnLift(pendingStopIndex = next1, isCancel = false))
        assertFalse(GravityScrubLogic.shouldCommitOnLift(pendingStopIndex = next1, isCancel = true))
        assertFalse(GravityScrubLogic.shouldCommitOnLift(pendingStopIndex = -1, isCancel = false))
    }

    @Test
    fun telemetryPackageMatching_allowsExplicitSelfMonitoringAcrossVariants() {
        val nightlyOnly = setOf("com.sbf.lightspeed.nightly")
        assertTrue(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = "com.sbf.lightspeed.nightly",
                allowedPkgs = nightlyOnly,
                selfPackageName = "com.sbf.lightspeed.nightly"
            )
        )
        assertTrue(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = "com.sbf.lightspeed",
                allowedPkgs = nightlyOnly,
                selfPackageName = "com.sbf.lightspeed"
            )
        )

        val releaseOnly = setOf("com.sbf.lightspeed")
        assertTrue(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = "com.sbf.lightspeed.nightly",
                allowedPkgs = releaseOnly,
                selfPackageName = "com.sbf.lightspeed.nightly"
            )
        )
    }

    @Test
    fun telemetryPackageMatching_rejectsUnselectedAndBlankPackages() {
        val otherApps = setOf("com.example.game")
        assertFalse(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = "com.sbf.lightspeed.nightly",
                allowedPkgs = otherApps,
                selfPackageName = "com.sbf.lightspeed.nightly"
            )
        )
        assertFalse(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = "com.sbf.lightspeed.nightly",
                allowedPkgs = emptySet(),
                selfPackageName = "com.sbf.lightspeed.nightly"
            )
        )
        assertFalse(
            TelemetryPackageMatcher.isPackageAllowed(
                candidatePkg = null,
                allowedPkgs = setOf("com.sbf.lightspeed.nightly"),
                selfPackageName = "com.sbf.lightspeed.nightly"
            )
        )
    }

    @Test
    fun hudFittedTextSize_scalesDownLongGravityLabelsWithoutClipping() {
        // Short label stays at base size
        assertEquals(
            14.5f,
            computeHudFittedTextSize(
                baseSizePx = 14.5f,
                minSizePx = 9.2f,
                measuredWidthPx = 90f,
                maxWidthPx = 160f
            ),
            0.001f
        )
        // Long portrait label ("SENSOR PORTRAIT (0°/180°)") scales proportionally to fit
        val scaled = computeHudFittedTextSize(
            baseSizePx = 14.5f,
            minSizePx = 9.2f,
            measuredWidthPx = 225f,
            maxWidthPx = 158f
        )
        assertTrue(scaled in 9.2f..14.5f)
        assertEquals(14.5f * (158f / 225f), scaled, 0.01f)

        // Extremely long string clamps cleanly at minSizePx
        assertEquals(
            9.2f,
            computeHudFittedTextSize(
                baseSizePx = 14.5f,
                minSizePx = 9.2f,
                measuredWidthPx = 600f,
                maxWidthPx = 120f
            ),
            0.001f
        )
    }
}
