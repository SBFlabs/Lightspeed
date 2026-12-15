package com.sbf.lightspeed.system

import java.util.Locale

/**
 * Pure-Kotlin, zero-allocation ring/bounded recorder for raw accelerometer + gyroscope + touch
 * traces (Phase 1 Back Tap diagnostics). Captures sensor-clock timestamps in nanoseconds so
 * real-device sessions can be replayed and tuned in JVM unit tests.
 */
internal object BackTapTraceRecorder {
    const val MAX_SAMPLES = 10_000
    private const val TYPE_ACCEL: Byte = 1
    private const val TYPE_GYRO: Byte = 2
    private const val TYPE_TOUCH: Byte = 3

    private val lock = Any()
    private val types = ByteArray(MAX_SAMPLES)
    private val timestampsNs = LongArray(MAX_SAMPLES)
    private val xs = FloatArray(MAX_SAMPLES)
    private val ys = FloatArray(MAX_SAMPLES)
    private val zs = FloatArray(MAX_SAMPLES)

    private var count = 0
    private var baseNs = -1L
    private var lastNs = -1L
    private var metadataLines: List<String> = emptyList()

    @Volatile var isRecording = false
        private set
    @Volatile var sampleCount = 0
        private set
    @Volatile var accelCount = 0
        private set
    @Volatile var gyroCount = 0
        private set
    @Volatile var touchCount = 0
        private set
    @Volatile var lastLabel = ""
        private set
    @Volatile var lastDurationMs = 0L
        private set
    @Volatile var version = 0
        private set

    fun start(label: String, metadata: List<String> = emptyList()) {
        synchronized(lock) {
            count = 0
            baseNs = -1L
            lastNs = -1L
            sampleCount = 0
            accelCount = 0
            gyroCount = 0
            touchCount = 0
            lastDurationMs = 0L
            lastLabel = label.ifBlank { "unlabelled" }
            metadataLines = metadata
            isRecording = true
            version++
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!isRecording) return
            isRecording = false
            lastDurationMs = if (baseNs >= 0L && lastNs >= baseNs) (lastNs - baseNs) / 1_000_000L else 0L
            version++
        }
    }

    fun clear() {
        synchronized(lock) {
            isRecording = false
            count = 0
            baseNs = -1L
            lastNs = -1L
            sampleCount = 0
            accelCount = 0
            gyroCount = 0
            touchCount = 0
            lastDurationMs = 0L
            lastLabel = ""
            metadataLines = emptyList()
            version++
        }
    }

    fun recordAccel(timestampNs: Long, x: Float, y: Float, z: Float): Boolean =
        append(TYPE_ACCEL, timestampNs, x, y, z)

    fun recordGyro(timestampNs: Long, x: Float, y: Float, z: Float): Boolean =
        append(TYPE_GYRO, timestampNs, x, y, z)

    fun recordTouch(timestampNs: Long): Boolean =
        append(TYPE_TOUCH, timestampNs, 0f, 0f, 0f)

    private fun append(type: Byte, timestampNs: Long, x: Float, y: Float, z: Float): Boolean {
        synchronized(lock) {
            if (!isRecording) return false
            if (count >= MAX_SAMPLES) {
                isRecording = false
                lastDurationMs = if (baseNs >= 0L && lastNs >= baseNs) (lastNs - baseNs) / 1_000_000L else 0L
                version++
                return false
            }
            if (baseNs < 0L) baseNs = timestampNs
            if (timestampNs > lastNs) lastNs = timestampNs
            val idx = count++
            types[idx] = type
            timestampsNs[idx] = timestampNs
            xs[idx] = x
            ys[idx] = y
            zs[idx] = z
            sampleCount = count
            when (type) {
                TYPE_ACCEL -> accelCount++
                TYPE_GYRO -> gyroCount++
                TYPE_TOUCH -> touchCount++
            }
            return true
        }
    }

    fun currentElapsedMs(): Long {
        synchronized(lock) {
            return if (baseNs >= 0L && lastNs >= baseNs) (lastNs - baseNs) / 1_000_000L else 0L
        }
    }

    fun exportCsv(): String {
        synchronized(lock) {
            val sb = StringBuilder(count * 28 + 256)
            val durMs = if (baseNs >= 0L && lastNs >= baseNs) (lastNs - baseNs) / 1_000_000L else 0L
            val accelHz = if (durMs > 0L) accelCount * 1000f / durMs else 0f
            val gyroHz = if (durMs > 0L) gyroCount * 1000f / durMs else 0f
            sb.append("# Lightspeed BackTap Trace v1\n")
            sb.append("# label=").append(lastLabel).append('\n')
            for (line in metadataLines) {
                sb.append("# ").append(line).append('\n')
            }
            sb.append(
                String.format(
                    Locale.US,
                    "# samples=%d accel=%d gyro=%d touch=%d durationMs=%d accelHz=%.1f gyroHz=%.1f\n",
                    count, accelCount, gyroCount, touchCount, durMs, accelHz, gyroHz
                )
            )
            sb.append("type,t_us,x,y,z\n")
            val origin = if (baseNs >= 0L) baseNs else 0L
            for (i in 0 until count) {
                val tUs = (timestampsNs[i] - origin) / 1_000L
                when (types[i]) {
                    TYPE_ACCEL -> sb.append(String.format(Locale.US, "A,%d,%.4f,%.4f,%.4f\n", tUs, xs[i], ys[i], zs[i]))
                    TYPE_GYRO -> sb.append(String.format(Locale.US, "G,%d,%.4f,%.4f,%.4f\n", tUs, xs[i], ys[i], zs[i]))
                    TYPE_TOUCH -> sb.append("T,").append(tUs).append(",0,0,0\n")
                }
            }
            return sb.toString()
        }
    }
}
