package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Deterministic 399 Hz (2.506 ms) empirical trace replay suite derived from verified
 * Infinix X6870 (SDK 36, icm42607p_acc + icm42607p_gyro) captures, plus optional
 * replay of local CSV captures if `~/Lightspeed/traces` CSV files exist.
 */
class BackTapEmpiricalTraceTest {

    private val stepUs = 2_506L // 399 Hz

    private fun settle399Hz(
        detector: BackTapDetector,
        startUs: Long,
        durationMs: Long,
        userThreshold: Float = 5.5f,
        gyroBase: Float = 0.1f
    ): Long {
        var tUs = startUs
        val endUs = startUs + durationMs * 1_000L
        var flip = 1f
        while (tUs < endUs) {
            val tMs = tUs / 1_000L
            detector.onGyroSample(gyroBase * 0.6f, gyroBase * 0.5f, gyroBase * 0.4f, tMs)
            detector.onAccelSample(0.05f * flip, 0.05f * flip, 0.12f * flip, tMs, userThreshold, 0L)
            flip = -flip
            tUs += stepUs
        }
        return tUs
    }

    /**
     * Emits a crisp ~400 Hz back-tap impulse at [centerMs] with peak [peakZ] and brief
     * impact gyro spike [impactGyroRadS] confined to the impact window.
     */
    private fun emitCrispTap399Hz(
        detector: BackTapDetector,
        startUs: Long,
        peakZ: Float,
        impactGyroRadS: Float,
        userThreshold: Float,
        acceptedTimes: MutableList<Long>
    ): Long {
        // 399Hz crisp tap: ~7.5ms rise, ~10ms decay, minor negative rebound
        val zShape = floatArrayOf(0.18f, 0.52f, 0.85f, 1.00f, 0.72f, 0.35f, 0.05f, -0.22f, -0.10f, 0f)
        val gShape = floatArrayOf(0.20f, 0.60f, 1.00f, 0.85f, 0.45f, 0.20f, 0.10f, 0.05f, 0.05f, 0.05f)
        var tUs = startUs
        for (i in zShape.indices) {
            val tMs = tUs / 1_000L
            val g = impactGyroRadS * gShape[i]
            detector.onGyroSample(g * 0.7f, g * 0.6f, g * 0.38f, tMs)
            val z = peakZ * zShape[i]
            detector.onAccelSample(z * 0.15f, z * 0.15f, z, tMs, userThreshold, 0L)?.let {
                acceptedTimes.add(tMs)
            }
            tUs += stepUs
        }
        return tUs
    }

    @Test
    fun handDouble_399Hz_detectsTwoTapsWithValidIti() {
        val d = BackTapDetector()
        val accepted = mutableListOf<Long>()
        var tUs = settle399Hz(d, 0L, 845L)
        tUs = emitCrispTap399Hz(d, tUs, peakZ = 24.5f, impactGyroRadS = 2.26f, userThreshold = 5.5f, accepted)
        tUs = settle399Hz(d, tUs, 200L)
        emitCrispTap399Hz(d, tUs, peakZ = 17.2f, impactGyroRadS = 2.11f, userThreshold = 5.5f, accepted)

        assertEquals("Expected exactly 2 accepted taps for hand_double", 2, accepted.size)
        val iti = accepted[1] - accepted[0]
        assertTrue("Expected ITI in 90..450ms, was $iti", iti in BackTapPolicy.MIN_TAP_SPACING_MS..BackTapPolicy.DOUBLE_TAP_MAX_WINDOW_MS)
    }

    @Test
    fun handTriple_399Hz_detectsAllThreeDecayingTapsEvenWithHighThreshold() {
        val d = BackTapDetector()
        val accepted = mutableListOf<Long>()
        // Use a high calibrated threshold (14.0 m/s^2) to verify tap-decay tolerance for Tap 2 (13.5) and Tap 3 (11.6)
        val userThr = 14.0f
        var tUs = settle399Hz(d, 0L, 885L, userThreshold = userThr)
        tUs = emitCrispTap399Hz(d, tUs, peakZ = 18.0f, impactGyroRadS = 1.55f, userThreshold = userThr, accepted)
        tUs = settle399Hz(d, tUs, 155L, userThreshold = userThr)
        tUs = emitCrispTap399Hz(d, tUs, peakZ = 13.5f, impactGyroRadS = 1.41f, userThreshold = userThr, accepted)
        tUs = settle399Hz(d, tUs, 160L, userThreshold = userThr)
        emitCrispTap399Hz(d, tUs, peakZ = 11.6f, impactGyroRadS = 1.63f, userThreshold = userThr, accepted)

        assertEquals("Expected 3 accepted taps for hand_triple", 3, accepted.size)
        val iti1 = accepted[1] - accepted[0]
        val iti2 = accepted[2] - accepted[1]
        val span = accepted[2] - accepted[0]
        assertTrue("ITI1 out of range: $iti1", iti1 in BackTapPolicy.MIN_TAP_SPACING_MS..BackTapPolicy.DOUBLE_TAP_MAX_WINDOW_MS)
        assertTrue("ITI2 out of range: $iti2", iti2 in BackTapPolicy.MIN_TAP_SPACING_MS..BackTapPolicy.DOUBLE_TAP_MAX_WINDOW_MS)
        assertTrue("Triple span out of range: $span", span <= BackTapPolicy.TRIPLE_TAP_MAX_WINDOW_MS)
    }

    @Test
    fun tableDouble_399Hz_ignoresSetDownShockAndDetectsBothRealTaps() {
        val d = BackTapDetector()
        val accepted = mutableListOf<Long>()
        var tUs = settle399Hz(d, 0L, 1_090L)

        // Set-down @ ~1101ms: massive -60+ m/s^2 -Z impact and 14.9 rad/s gyro
        val setDownZ = floatArrayOf(-15f, -42f, -62f, -35f, -10f, 3.5f, 1.0f, 0f)
        for (i in setDownZ.indices) {
            val tMs = tUs / 1_000L
            d.onGyroSample(10f, 8f, 7.6f, tMs) // ~14.9 rad/s
            d.onAccelSample(4f, 4f, setDownZ[i], tMs, 5.5f, 0L)?.let { accepted.add(it.toLong()) }
            tUs += stepUs
        }

        // Rest on table until ~2150ms
        tUs = settle399Hz(d, tUs, 1_030L, gyroBase = 0.08f)
        tUs = emitCrispTap399Hz(d, tUs, peakZ = 10.8f, impactGyroRadS = 0.66f, userThreshold = 5.5f, accepted)
        tUs = settle399Hz(d, tUs, 205L, gyroBase = 0.08f)
        emitCrispTap399Hz(d, tUs, peakZ = 16.7f, impactGyroRadS = 1.06f, userThreshold = 5.5f, accepted)

        assertEquals("Expected 0 false triggers on set-down and 2 real taps", 2, accepted.size)
        assertTrue("First accepted tap should be after set-down (>2000ms)", accepted[0] > 2_000L)
        val iti = accepted[1] - accepted[0]
        assertTrue("Expected ITI in 90..450ms, was $iti", iti in BackTapPolicy.MIN_TAP_SPACING_MS..BackTapPolicy.DOUBLE_TAP_MAX_WINDOW_MS)
    }

    @Test
    fun walking_399Hz_producesZeroFalseTriggersIncludingClippedBump() {
        val d = BackTapDetector()
        var acceptedCount = 0
        var tUs = settle399Hz(d, 0L, 500L)

        // 8.5 seconds of broad walking swings (3 Hz stride) with continuous 2.2-6 rad/s gyro
        // plus a clipped +78.5 m/s^2 bump at ~8031ms (gyro 27.1 rad/s).
        val endUs = 9_000_000L
        while (tUs < endUs) {
            val tMs = tUs / 1_000L
            val tSec = tUs / 1_000_000f
            val isBump = tMs in 8_015L..8_055L
            val omega = if (isBump) 27.1f else 2.2f + 2.5f * kotlin.math.abs(sin(2f * PI.toFloat() * 1.8f * tSec))
            d.onGyroSample(omega * 0.6f, omega * 0.6f, omega * 0.53f, tMs)

            val z = if (isBump) {
                val phase = (tMs - 8_015L) / 40f
                78.5f * sin(PI.toFloat() * phase)
            } else {
                14.0f * sin(2f * PI.toFloat() * 3.0f * tSec)
            }
            if (d.onAccelSample(z * 0.25f, z * 0.25f, z, tMs, 5.5f, 0L) != null) {
                acceptedCount++
            }
            tUs += stepUs
        }

        assertEquals("Walking should produce 0 false triggers", 0, acceptedCount)
    }

    @Test
    fun typing_399Hz_producesZeroFalseTriggers() {
        val d = BackTapDetector()
        var acceptedCount = 0
        var tUs = settle399Hz(d, 0L, 400L)

        // 22 touch events, initial negative ΔAz (-1.5 to -3.7 m/s^2), < +2 m/s^2 rebound, gyro < 0.55 rad/s
        val negPeaks = floatArrayOf(
            -1.8f, -2.4f, -3.1f, -3.7f, -2.1f, -1.5f, -2.9f, -3.4f, -2.6f, -1.9f, -3.5f,
            -2.2f, -2.8f, -3.6f, -1.7f, -2.5f, -3.2f, -2.0f, -2.7f, -3.3f, -1.6f, -2.9f
        )
        for (neg in negPeaks) {
            val touchShape = floatArrayOf(0.3f, 0.8f, 1.0f, 0.5f, -0.45f, -0.2f, 0f)
            for (k in touchShape) {
                val tMs = tUs / 1_000L
                d.onGyroSample(0.25f, 0.25f, 0.2f, tMs)
                val z = neg * k
                // Even without touch suppression active (0L), negative onset + <2 m/s^2 rebound must not trigger
                if (d.onAccelSample(0.2f, 0.2f, z, tMs, 5.5f, 0L) != null) {
                    acceptedCount++
                }
                tUs += stepUs
            }
            tUs = settle399Hz(d, tUs, 130L, gyroBase = 0.2f)
        }

        assertEquals("Typing should produce 0 false triggers", 0, acceptedCount)
    }

    @Test
    fun negativePolarityAndBroadSwing_areRejectedWithSpecificVerdicts() {
        val d = BackTapDetector()
        val verdicts = mutableListOf<BackTapVerdict>()
        d.onAttempt = { verdicts.add(it.verdict) }
        var tUs = settle399Hz(d, 0L, 400L)

        // 1. Negative -Z impulse -> POLARITY
        val negShape = floatArrayOf(-0.3f, -0.8f, -1.0f, -0.5f, -0.1f, 0f)
        for (k in negShape) {
            d.onAccelSample(0f, 0f, 12f * k, tUs / 1_000L, 5.5f, 0L)
            tUs += stepUs
        }
        assertTrue("Expected POLARITY verdict", verdicts.contains(BackTapVerdict.POLARITY))

        verdicts.clear()
        tUs = settle399Hz(d, tUs, 300L)

        // 2. Broad 100ms half-sine positive swing (no gyro) -> PULSE_SHAPE
        val steps = 40 // 40 * 2.5ms = 100ms
        for (i in 0..steps) {
            val z = 12f * sin(PI.toFloat() * i / steps)
            d.onAccelSample(0f, 0f, z, tUs / 1_000L, 5.5f, 0L)
            tUs += stepUs
        }
        assertTrue("Expected PULSE_SHAPE verdict for broad 100ms swing", verdicts.contains(BackTapVerdict.PULSE_SHAPE))
    }

    @Test
    fun optionalLocalCsvTraces_replayCleanlyIfPresent() {
        val tracesDir = File(System.getProperty("user.home"), "Lightspeed/traces")
        val csvFiles = tracesDir.listFiles { _, name -> name.endsWith(".csv") } ?: return
        for (file in csvFiles) {
            val d = BackTapDetector()
            val accepted = mutableListOf<Long>()
            var touchUntilMs = 0L
            file.forEachLine { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("type,")) return@forEachLine
                val parts = line.split(',')
                if (parts.size < 5) return@forEachLine
                val tMs = parts[1].toLongOrNull()?.div(1_000L) ?: return@forEachLine
                val x = parts[2].toFloatOrNull() ?: return@forEachLine
                val y = parts[3].toFloatOrNull() ?: return@forEachLine
                val z = parts[4].toFloatOrNull() ?: return@forEachLine
                when (parts[0]) {
                    "G" -> d.onGyroSample(x, y, z, tMs)
                    "T" -> touchUntilMs = maxOf(touchUntilMs, tMs + BackTapPolicy.TOUCH_KEY_SUPPRESS_WINDOW_MS)
                    "A" -> d.onAccelSample(x, y, z, tMs, 5.5f, touchUntilMs)?.let { accepted.add(tMs) }
                }
            }
            val name = file.name.lowercase()
            when {
                "walking" in name || "typing" in name ->
                    assertEquals("${file.name} should have 0 false triggers", 0, accepted.size)
                "triple" in name ->
                    assertTrue("${file.name} should detect >= 3 taps (got ${accepted.size})", accepted.size >= 3)
                "double" in name ->
                    assertTrue("${file.name} should detect >= 2 taps (got ${accepted.size})", accepted.size >= 2)
            }
        }
    }
}
