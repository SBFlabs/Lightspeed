package com.sbf.lightspeed.system

import kotlin.math.abs
import kotlin.math.sqrt

/** Why a back-tap candidate peak was accepted or rejected (shown in the debug diagnostics buffer). */
internal enum class BackTapVerdict {
    ACCEPTED,
    BELOW_THRESHOLD,
    POLARITY,
    PULSE_SHAPE,
    Z_SHARE,
    GYRO,
    TOUCH,
    REFRACTORY,
    DECAY
}

/** One evaluated local-maximum candidate. */
internal data class BackTapAttempt(
    val timeMs: Long,
    val peak: Float,
    val effectiveThreshold: Float,
    val zShare: Float,
    val gyroRadS: Float,
    val noiseFloor: Float,
    val verdict: BackTapVerdict
)

/**
 * Pure-Kotlin back-tap impulse detector (no Android dependencies, JVM-testable).
 *
 * Pipeline per linear-acceleration sample:
 *  1. One-pole high-pass on every axis (removes drift/posture, leaves the tap "jerk" spike).
 *  2. Adaptive noise floor (EMA of |hp z| while idle) scales the user threshold in noisy conditions.
 *  3. A peak is a local maximum of |hp z| (detected one sample late) that reaches the effective threshold.
 *  4. Accept only if the Z share of the vector is >= [Z_SHARE_MIN], no sustained rotation (>[GYRO_SUSTAIN_MS]),
 *     no recent touch/key, outside the [REFRACTORY_MS] window, and the previous impulse has loosely decayed.
 *
 * Effective threshold = userThreshold * max(1, NOISE_GAIN * noiseFloor). The user slider value is therefore
 * the effective peak (m/s^2) on a quiet phone and automatically rises when the phone is moving.
 */
internal class BackTapDetector {
    companion object {
        const val HP_ALPHA = 0.05f
        const val NOISE_ALPHA = 0.01f
        const val NOISE_GAIN = 1.5f
        const val NOISE_MAX = 3.0f
        const val MAX_SCALE = 2.5f
        const val Z_SHARE_MIN = 0.60f
        const val REFRACTORY_MS = 80L
        const val DECAY_FRACTION = 0.5f
        const val DECAY_TIMEOUT_MS = 250L
        const val GYRO_SUSTAIN_MS = 60L
        const val GYRO_HIGH_RAD_S = 3.5f
        const val GYRO_ABORT_RAD_S = 5.5f
        const val GYRO_SHOCK_COOLDOWN_MS = 250L
        const val GYRO_STALE_MS = 100L
        /** Pre-impact gyro window [tPeak - 150ms, tPeak - 25ms] must stay quiet to reject walking/handling. */
        const val GYRO_PRE_IMPACT_START_MS = 150L
        const val GYRO_PRE_IMPACT_END_MS = 25L
        const val GYRO_PRE_IMPACT_MIN_SPAN_MS = 30L
        const val GYRO_PRE_IMPACT_MEAN_RAD_S = 1.5f
        /** Sharp 400Hz tap pulse shape bounds (also compatible down to 50Hz). */
        const val MAX_RISE_HALF_WIDTH_MS = 20L
        const val MIN_RISE_JERK_M_S3 = 250f
        const val JERK_LOOKBACK_MS = 25L
        /** Tap 2/3 decay tolerance within an active multi-tap sequence. */
        const val FOLLOWUP_WINDOW_MS = 450L
        const val FOLLOWUP_DECAY_FACTOR = 0.70f
        const val MIN_FOLLOWUP_THRESHOLD = 4.5f
        /** Candidates below this fraction of the effective threshold are not logged at all. */
        const val LOG_FRACTION = 0.5f
        private const val ACCEL_HISTORY_SIZE = 64
        private const val GYRO_HISTORY_SIZE = 128
    }

    private var lpX = 0f
    private var lpY = 0f
    private var lpZ = 0f
    private var primed = false

    var noiseFloor = 0.3f
        private set
    var lastHpZ = 0f
        private set

    // History of |hp z| (and signed hp z / lateral) for local-maximum and pulse-shape detection.
    private var prev2Z = 0f
    private var prev1Z = 0f
    private var prev1SignedZ = 0f
    private var prev1T = 0L
    private var prev1Lat = 0f
    private var prev1Share = 0f

    // Fixed-size ring buffers for zero-allocation pulse-shape and pre-impact gyro checks.
    private val accelHistT = LongArray(ACCEL_HISTORY_SIZE)
    private val accelHistZ = FloatArray(ACCEL_HISTORY_SIZE)
    private var accelHistHead = 0
    private var accelHistCount = 0

    private val gyroHistT = LongArray(GYRO_HISTORY_SIZE)
    private val gyroHistOmega = FloatArray(GYRO_HISTORY_SIZE)
    private var gyroHistHead = 0
    private var gyroHistCount = 0

    private var lastAcceptMs = Long.MIN_VALUE
    private var lastPeak = 0f
    private var awaitingDecay = false

    private var gyroHighSinceMs = Long.MIN_VALUE
    private var gyroShockUntilMs = Long.MIN_VALUE
    private var lastGyroMs = Long.MIN_VALUE
    private var lastGyroOmega = 0f

    /** Called for every evaluated candidate (accepted and rejected). */
    var onAttempt: ((BackTapAttempt) -> Unit)? = null

    fun effectiveThreshold(userThreshold: Float): Float =
        userThreshold * (NOISE_GAIN * noiseFloor).coerceIn(1f, MAX_SCALE)

    /** Returns true if the gyro stream requests aborting any partial tap sequence. */
    fun onGyroSample(wx: Float, wy: Float, wz: Float, nowMs: Long): Boolean {
        val omega = sqrt(wx * wx + wy * wy + wz * wz)
        lastGyroMs = nowMs
        lastGyroOmega = omega
        recordGyroHistory(nowMs, omega)
        if (omega > GYRO_HIGH_RAD_S) {
            if (gyroHighSinceMs == Long.MIN_VALUE) gyroHighSinceMs = nowMs
        } else {
            gyroHighSinceMs = Long.MIN_VALUE
        }
        if (omega > GYRO_ABORT_RAD_S) {
            val until = nowMs + GYRO_SHOCK_COOLDOWN_MS
            if (until > gyroShockUntilMs) gyroShockUntilMs = until
        }
        return omega > GYRO_ABORT_RAD_S && sustainedRotation(nowMs)
    }

    private fun recordGyroHistory(nowMs: Long, omega: Float) {
        gyroHistT[gyroHistHead] = nowMs
        gyroHistOmega[gyroHistHead] = omega
        gyroHistHead = (gyroHistHead + 1) % GYRO_HISTORY_SIZE
        if (gyroHistCount < GYRO_HISTORY_SIZE) gyroHistCount++
    }

    private fun recordAccelHistory(nowMs: Long, signedHpZ: Float) {
        accelHistT[accelHistHead] = nowMs
        accelHistZ[accelHistHead] = signedHpZ
        accelHistHead = (accelHistHead + 1) % ACCEL_HISTORY_SIZE
        if (accelHistCount < ACCEL_HISTORY_SIZE) accelHistCount++
    }

    private fun sustainedRotation(nowMs: Long): Boolean =
        gyroHighSinceMs != Long.MIN_VALUE &&
            nowMs - lastGyroMs < GYRO_STALE_MS &&
            nowMs - gyroHighSinceMs > GYRO_SUSTAIN_MS

    /**
     * Rejects candidates preceded by sustained moderate rotation (e.g. walking 2-10 rad/s),
     * while ignoring the 25ms impact window so a real tap's micro-rotation never self-blocks.
     */
    private fun isPreImpactGyroNoisy(tPeak: Long): Boolean {
        if (gyroHistCount < 2) return false
        val winStart = tPeak - GYRO_PRE_IMPACT_START_MS
        val winEnd = tPeak - GYRO_PRE_IMPACT_END_MS
        var sum = 0f
        var count = 0
        var minT = Long.MAX_VALUE
        var maxT = Long.MIN_VALUE
        for (i in 0 until gyroHistCount) {
            val idx = (gyroHistHead - 1 - i + GYRO_HISTORY_SIZE) % GYRO_HISTORY_SIZE
            val t = gyroHistT[idx]
            if (t < winStart) break
            if (t <= winEnd) {
                sum += gyroHistOmega[idx]
                count++
                if (t < minT) minT = t
                if (t > maxT) maxT = t
            }
        }
        if (count < 2 || maxT - minT < GYRO_PRE_IMPACT_MIN_SPAN_MS) return false
        return (sum / count) > GYRO_PRE_IMPACT_MEAN_RAD_S
    }

    /**
     * Verifies a sharp positive impulse (high rising jerk and narrow rising half-width)
     * to reject broad walking swings while remaining compatible with 50-400Hz sensors.
     */
    private fun isSharpPositivePulse(tPeak: Long, peak: Float): Boolean {
        if (accelHistCount < 2) return true
        val halfPeak = peak * 0.5f
        var earliestAboveHalfT = tPeak
        var stillAboveHalf = true
        var maxJerk = 0f
        var nextT = -1L
        var nextZ = 0f
        var foundPeak = false

        for (i in 0 until accelHistCount) {
            val idx = (accelHistHead - 1 - i + ACCEL_HISTORY_SIZE) % ACCEL_HISTORY_SIZE
            val t = accelHistT[idx]
            val z = accelHistZ[idx]
            if (!foundPeak) {
                if (t > tPeak) continue
                if (t == tPeak) {
                    foundPeak = true
                    nextT = t
                    nextZ = z
                }
                continue
            }
            if (tPeak - t > 120L) break
            if (stillAboveHalf && z > halfPeak) {
                earliestAboveHalfT = t
            } else {
                stillAboveHalf = false
            }
            if (tPeak - t <= JERK_LOOKBACK_MS) {
                val dtMs = (nextT - t).coerceAtLeast(1L)
                val jerk = (nextZ - z) * 1000f / dtMs
                if (jerk > maxJerk) maxJerk = jerk
            }
            nextT = t
            nextZ = z
        }

        if (!foundPeak) return true
        val riseHalfWidthMs = tPeak - earliestAboveHalfT
        return riseHalfWidthMs <= MAX_RISE_HALF_WIDTH_MS && maxJerk >= MIN_RISE_JERK_M_S3
    }

    /**
     * Feed one raw linear-acceleration sample. Returns the accepted tap's peak amplitude (m/s^2), or null.
     * When [thresholdOverride] is non-null it replaces the adaptive threshold (calibration capture).
     */
    fun onAccelSample(
        x: Float,
        y: Float,
        z: Float,
        nowMs: Long,
        userThreshold: Float,
        touchSuppressedUntilMs: Long,
        thresholdOverride: Float? = null
    ): Float? {
        if (!primed) {
            lpX = x; lpY = y; lpZ = z; primed = true
        }
        lpX += HP_ALPHA * (x - lpX)
        lpY += HP_ALPHA * (y - lpY)
        lpZ += HP_ALPHA * (z - lpZ)
        val hx = x - lpX
        val hy = y - lpY
        val signedHpZ = z - lpZ
        val hz = abs(signedHpZ)
        lastHpZ = hz
        recordAccelHistory(nowMs, signedHpZ)
        val lateral = maxOf(abs(hx), abs(hy))
        val norm = sqrt(hx * hx + hy * hy + hz * hz)
        val share = if (norm > 1e-3f) hz / norm else 0f

        val eff = thresholdOverride ?: effectiveThreshold(userThreshold)

        if (awaitingDecay && (hz <= lastPeak * DECAY_FRACTION || nowMs - lastAcceptMs > DECAY_TIMEOUT_MS)) {
            awaitingDecay = false
        }

        var result: Float? = null
        // prev1 is a local maximum when it is >= prev2 and > current sample.
        if (prev1Z >= prev2Z && prev1Z > hz && prev1Z >= eff * LOG_FRACTION) {
            result = evaluateCandidate(eff, touchSuppressedUntilMs)
        }

        // Adaptive noise floor learns only from quiet, non-impulse samples.
        val gyroQuiet = nowMs - lastGyroMs >= GYRO_STALE_MS || lastGyroOmega <= GYRO_PRE_IMPACT_MEAN_RAD_S
        if (hz < eff * 0.5f && !awaitingDecay && gyroQuiet) {
            noiseFloor += NOISE_ALPHA * (hz.coerceAtMost(NOISE_MAX) - noiseFloor)
            noiseFloor = noiseFloor.coerceIn(0.05f, NOISE_MAX)
        }

        prev2Z = prev1Z
        prev1Z = hz
        prev1SignedZ = signedHpZ
        prev1T = nowMs
        prev1Lat = lateral
        prev1Share = share
        return result
    }

    private fun evaluateCandidate(eff: Float, touchSuppressedUntilMs: Long): Float? {
        val t = prev1T
        val peak = prev1Z
        val isFollowupTap = lastAcceptMs != Long.MIN_VALUE && t - lastAcceptMs in REFRACTORY_MS..FOLLOWUP_WINDOW_MS
        val tapThreshold = if (isFollowupTap) {
            (eff * FOLLOWUP_DECAY_FACTOR).coerceAtLeast(minOf(eff, MIN_FOLLOWUP_THRESHOLD))
        } else {
            eff
        }
        val verdict = when {
            prev1SignedZ <= 0f -> BackTapVerdict.POLARITY
            peak < tapThreshold -> BackTapVerdict.BELOW_THRESHOLD
            !isSharpPositivePulse(t, peak) -> BackTapVerdict.PULSE_SHAPE
            prev1Share < Z_SHARE_MIN -> BackTapVerdict.Z_SHARE
            t < gyroShockUntilMs || sustainedRotation(t) || isPreImpactGyroNoisy(t) -> BackTapVerdict.GYRO
            t < touchSuppressedUntilMs -> BackTapVerdict.TOUCH
            lastAcceptMs != Long.MIN_VALUE && t - lastAcceptMs < REFRACTORY_MS -> BackTapVerdict.REFRACTORY
            awaitingDecay -> BackTapVerdict.DECAY
            else -> BackTapVerdict.ACCEPTED
        }
        onAttempt?.invoke(
            BackTapAttempt(
                timeMs = t,
                peak = peak,
                effectiveThreshold = tapThreshold,
                zShare = prev1Share,
                gyroRadS = if (t - lastGyroMs < GYRO_STALE_MS) lastGyroOmega else 0f,
                noiseFloor = noiseFloor,
                verdict = verdict
            )
        )
        if (verdict != BackTapVerdict.ACCEPTED) return null
        lastAcceptMs = t
        lastPeak = peak
        awaitingDecay = true
        return peak
    }

    /** Clears transient state; keeps the learned noise floor. */
    fun reset() {
        awaitingDecay = false
        lastAcceptMs = Long.MIN_VALUE
        prev1Z = 0f
        prev1SignedZ = 0f
        prev2Z = 0f
    }
}

/** Debug-only ring buffer of the last [CAPACITY] evaluated tap candidates. */
internal object BackTapDiagnostics {
    const val CAPACITY = 20
    private val buffer = ArrayDeque<BackTapAttempt>()
    @Volatile var version = 0
        private set

    fun record(attempt: BackTapAttempt) {
        synchronized(buffer) {
            if (buffer.size >= CAPACITY) buffer.removeFirst()
            buffer.addLast(attempt)
        }
        version++
    }

    fun clear() {
        synchronized(buffer) { buffer.clear() }
        version++
    }

    fun snapshot(): List<BackTapAttempt> = synchronized(buffer) { buffer.toList() }

    /** Copyable plain-text dump, newest last. */
    fun asText(userThreshold: Float, sampleRateHz: Float): String {
        val rows = snapshot()
        val sb = StringBuilder()
        sb.append(String.format(java.util.Locale.US, "BackTap diag: user=%.1f rate=%.0fHz n=%d\n", userThreshold, sampleRateHz, rows.size))
        for (a in rows) {
            sb.append(
                String.format(
                    java.util.Locale.US,
                    "t=%d %s peak=%.2f thr=%.2f zshare=%.2f gyro=%.1f noise=%.2f\n",
                    a.timeMs, a.verdict.name, a.peak, a.effectiveThreshold, a.zShare, a.gyroRadS, a.noiseFloor
                )
            )
        }
        return sb.toString()
    }
}

/** Pure calibration math: captured tap peaks -> slider threshold. */
internal object BackTapCalibration {
    const val MIN_THRESHOLD = 3.0f
    const val MAX_THRESHOLD = 18.0f
    const val DEFAULT_THRESHOLD = 5.5f

    /** 60% of the median peak, snapped to the slider's 0.5 step and clamped to its range. */
    fun thresholdFromPeaks(peaks: List<Float>): Float {
        if (peaks.isEmpty()) return DEFAULT_THRESHOLD
        val sorted = peaks.sorted()
        val n = sorted.size
        val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2f
        val snapped = Math.round(median * 0.6f * 2f) / 2f
        return snapped.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
    }
}
