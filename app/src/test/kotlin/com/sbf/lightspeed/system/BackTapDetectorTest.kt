package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackTapDetectorTest {

    private val dt = 5L // 200 Hz

    /** Feeds [ms] of quiet noise so the high-pass settles and noise floor is learned. */
    private fun BackTapDetector.settle(startMs: Long, ms: Long, user: Float = 5.5f, amp: Float = 0.1f): Long {
        var t = startMs
        var flip = 1f
        while (t < startMs + ms) {
            onAccelSample(amp * flip * 0.3f, amp * flip * 0.3f, amp * flip, t, user, 0L)
            flip = -flip
            t += dt
        }
        return t
    }

    /** A short back-tap spike: Z-dominant triangular pulse peaking at [peak]. Returns accepted peaks list. */
    private fun BackTapDetector.tap(startMs: Long, peak: Float, user: Float = 5.5f, lateralShare: Float = 0.2f): List<Float> {
        val shape = floatArrayOf(0.25f, 0.7f, 1f, 0.55f, 0.2f, 0f, 0f, 0f)
        val out = mutableListOf<Float>()
        var t = startMs
        for (k in shape) {
            val z = peak * k
            onAccelSample(z * lateralShare, z * lateralShare, z, t, user, 0L)?.let { out.add(it) }
            t += dt
        }
        return out
    }

    @Test
    fun moderateTap_isAcceptedAtDefaultThreshold() {
        val d = BackTapDetector()
        var t = d.settle(0, 600)
        val accepted = d.tap(t, 8f)
        assertEquals(1, accepted.size)
        assertTrue(accepted[0] > 5.5f)
    }

    @Test
    fun weakTap_belowThreshold_isRejected() {
        val d = BackTapDetector()
        val t = d.settle(0, 600)
        assertTrue(d.tap(t, 2.5f).isEmpty())
    }

    @Test
    fun lateralDominantSpike_isRejectedByZShare() {
        val d = BackTapDetector()
        val attempts = mutableListOf<BackTapAttempt>()
        d.onAttempt = { attempts.add(it) }
        val t = d.settle(0, 600)
        // Z share of vector: 7 / sqrt(7^2 + 12^2 + 12^2) ~ 0.4 < 0.6
        val out = mutableListOf<Float>()
        val shape = floatArrayOf(0.3f, 0.8f, 1f, 0.5f, 0.1f, 0f)
        var tt = t
        for (k in shape) {
            d.onAccelSample(12f * k, 12f * k, 7f * k, tt, 5.5f, 0L)?.let { out.add(it) }
            tt += dt
        }
        assertTrue(out.isEmpty())
        assertTrue(attempts.any { it.verdict == BackTapVerdict.Z_SHARE })
    }

    @Test
    fun refractory_blocksRingingButAllowsSecondTapAfter90ms() {
        val d = BackTapDetector()
        val t = d.settle(0, 600)
        assertEquals(1, d.tap(t, 9f).size)
        // Ringing 20 ms later must be ignored
        assertTrue(d.tap(t + 25, 9f).isEmpty())
        // Clean second tap 150 ms later is accepted
        d.settle(t + 40, 110, amp = 0.1f)
        assertEquals(1, d.tap(t + 150, 9f).size)
    }

    @Test
    fun sustainedGyro_rejectsTap_butShortRotationDoesNot() {
        val d = BackTapDetector()
        var t = d.settle(0, 600)
        // brief 40 ms rotation: tolerated
        d.onGyroSample(4f, 0f, 0f, t)
        d.onGyroSample(4f, 0f, 0f, t + 30)
        assertEquals(1, d.tap(t + 35, 9f).size)

        val d2 = BackTapDetector()
        val t2 = d2.settle(0, 600)
        // 100 ms sustained rotation: rejects
        for (k in 0..20) d2.onGyroSample(4f, 0f, 0f, t2 + k * 5L)
        val attempts = mutableListOf<BackTapAttempt>()
        d2.onAttempt = { attempts.add(it) }
        assertTrue(d2.tap(t2 + 90, 9f).isEmpty())
        assertTrue(attempts.any { it.verdict == BackTapVerdict.GYRO })
    }

    @Test
    fun gyroAbort_onlyWhenViolentAndSustained() {
        val d = BackTapDetector()
        assertFalse(d.onGyroSample(6f, 0f, 0f, 1_000L))
        assertFalse(d.onGyroSample(6f, 0f, 0f, 1_030L))
        assertTrue(d.onGyroSample(6f, 0f, 0f, 1_080L))
    }

    @Test
    fun touchSuppression_blocksTap() {
        val d = BackTapDetector()
        val t = d.settle(0, 600)
        val shape = floatArrayOf(0.3f, 0.8f, 1f, 0.5f, 0.1f, 0f)
        var tt = t
        var accepted = false
        for (k in shape) {
            if (d.onAccelSample(1f * k, 1f * k, 9f * k, tt, 5.5f, tt + 1_000L) != null) accepted = true
            tt += dt
        }
        assertFalse(accepted)
    }

    @Test
    fun adaptiveThreshold_risesInNoisyConditions_andNotBelowUserValue() {
        val quiet = BackTapDetector()
        quiet.settle(0, 2_000, amp = 0.1f)
        assertEquals(5.5f, quiet.effectiveThreshold(5.5f), 0.01f)

        val noisy = BackTapDetector()
        noisy.settle(0, 4_000, amp = 1.2f)
        assertTrue(noisy.effectiveThreshold(5.5f) > 5.5f * 1.3f)
        assertTrue(noisy.effectiveThreshold(5.5f) <= 5.5f * BackTapDetector.MAX_SCALE + 0.01f)
    }

    @Test
    fun sampledAt50Hz_stillCatchesRealTap() {
        // Coarse 20 ms sampling: peak sample still local max and accepted
        val d = BackTapDetector()
        var t = 0L
        var flip = 1f
        while (t < 1_000) { d.onAccelSample(0.03f * flip, 0.03f * flip, 0.1f * flip, t, 5.5f, 0L); flip = -flip; t += 20 }
        val out = mutableListOf<Float>()
        for (z in floatArrayOf(2f, 9f, 3f, 0.2f, 0f)) {
            d.onAccelSample(0.3f, 0.3f, z, t, 5.5f, 0L)?.let { out.add(it) }
            t += 20
        }
        assertEquals(1, out.size)
    }

    @Test
    fun diagnosticsBuffer_keepsOnlyLast20_andFormatsText() {
        BackTapDiagnostics.clear()
        for (i in 1..25) {
            BackTapDiagnostics.record(BackTapAttempt(i.toLong(), 6f, 5.5f, 0.9f, 0f, 0.2f, BackTapVerdict.ACCEPTED))
        }
        val snap = BackTapDiagnostics.snapshot()
        assertEquals(20, snap.size)
        assertEquals(6L, snap.first().timeMs)
        val text = BackTapDiagnostics.asText(5.5f, 200f)
        assertTrue(text.contains("n=20"))
        assertTrue(text.contains("ACCEPTED"))
        BackTapDiagnostics.clear()
        assertEquals(0, BackTapDiagnostics.snapshot().size)
    }

    @Test
    fun calibration_usesSixtyPercentOfMedian_snappedAndClamped() {
        assertEquals(6.0f, BackTapCalibration.thresholdFromPeaks(listOf(9f, 10f, 11f, 10f, 10f)), 0.001f)
        assertEquals(BackTapCalibration.MIN_THRESHOLD, BackTapCalibration.thresholdFromPeaks(List(5) { 2f }), 0.001f)
        assertEquals(BackTapCalibration.MAX_THRESHOLD, BackTapCalibration.thresholdFromPeaks(List(5) { 60f }), 0.001f)
        assertEquals(BackTapCalibration.DEFAULT_THRESHOLD, BackTapCalibration.thresholdFromPeaks(emptyList()), 0.001f)
    }

    @Test
    fun acceptedResult_isNullForQuietStream() {
        val d = BackTapDetector()
        var t = 0L
        var anyAccepted = false
        repeat(400) { if (d.onAccelSample(0.05f, 0.05f, 0.1f, t, 5.5f, 0L) != null) anyAccepted = true; t += dt }
        assertFalse(anyAccepted)
        assertNull(null)
        assertNotNull(d)
    }
}
