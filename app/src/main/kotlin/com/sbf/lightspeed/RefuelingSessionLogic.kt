package com.sbf.lightspeed

import kotlin.math.abs

internal data class RefuelingTelemetrySample(
    val timestampMs: Long,
    val wattage: Float,
    val tempC: Float
)

internal data class RefuelingChargeSessionState(
    val activeChargeStartMs: Long = 0L,
    val lastChargeStartMs: Long = 0L,
    val lastChargeEndMs: Long = 0L,
    val pendingUnplugAtMs: Long = 0L,
    val prevChargeStartMs: Long = 0L,
    val prevChargeEndMs: Long = 0L,
    val burstGaps: List<Pair<Long, Long>> = emptyList()
)

internal data class RefuelingHistorySnapshot(
    val samples: List<RefuelingTelemetrySample> = emptyList(),
    val session: RefuelingChargeSessionState = RefuelingChargeSessionState()
) {
    val activeChargeStartMs: Long get() = session.activeChargeStartMs
    val lastChargeStartMs: Long get() = session.lastChargeStartMs
    val lastChargeEndMs: Long get() = session.lastChargeEndMs
    val prevChargeStartMs: Long get() = session.prevChargeStartMs
    val prevChargeEndMs: Long get() = session.prevChargeEndMs
}

internal data class RefuelingGraphSliceResult(
    val samples: List<RefuelingTelemetrySample>,
    val spanBadge: String,
    val previousSamples: List<RefuelingTelemetrySample> = emptyList(),
    val unplugGapFractions: List<Float> = emptyList()
)

/**
 * Pure-Kotlin charge session state machine, 15-minute power-bank burst coalescer,
 * previous-vs-current session slicer, and `#session|` header serializer.
 */
internal object RefuelingSessionLogic {
    const val SESSION_PREFIX = "#session|"
    const val BURST_COALESCE_WINDOW_MS = 15L * 60_000L
    private const val MIN_VISIBLE_GAP_MS = 4_000L
    private const val MAX_TRACKED_GAPS = 24

    fun advanceSession(
        current: RefuelingChargeSessionState,
        isCharging: Boolean,
        nowMs: Long
    ): Pair<RefuelingChargeSessionState, Boolean> {
        if (isCharging) {
            if (current.activeChargeStartMs > 0L && current.pendingUnplugAtMs == 0L) {
                return current to false
            }
            if (current.activeChargeStartMs > 0L && current.pendingUnplugAtMs > 0L) {
                val gapMs = (nowMs - current.pendingUnplugAtMs).coerceAtLeast(0L)
                return if (gapMs <= BURST_COALESCE_WINDOW_MS) {
                    val updatedGaps = if (gapMs >= MIN_VISIBLE_GAP_MS) {
                        (current.burstGaps + (current.pendingUnplugAtMs to nowMs)).takeLast(MAX_TRACKED_GAPS)
                    } else {
                        current.burstGaps
                    }
                    current.copy(
                        pendingUnplugAtMs = 0L,
                        burstGaps = updatedGaps
                    ) to true
                } else {
                    val finishedStart = current.activeChargeStartMs
                    val finishedEnd = maxOf(finishedStart, current.pendingUnplugAtMs)
                    current.copy(
                        activeChargeStartMs = nowMs,
                        lastChargeStartMs = finishedStart,
                        lastChargeEndMs = finishedEnd,
                        pendingUnplugAtMs = 0L,
                        prevChargeStartMs = finishedStart,
                        prevChargeEndMs = finishedEnd,
                        burstGaps = emptyList()
                    ) to true
                }
            }
            // activeChargeStartMs == 0L
            if (current.lastChargeStartMs > 0L && current.lastChargeEndMs >= current.lastChargeStartMs) {
                val gapSinceLast = (nowMs - current.lastChargeEndMs).coerceAtLeast(0L)
                return if (gapSinceLast <= BURST_COALESCE_WINDOW_MS) {
                    val updatedGaps = if (gapSinceLast >= MIN_VISIBLE_GAP_MS) {
                        (current.burstGaps + (current.lastChargeEndMs to nowMs)).takeLast(MAX_TRACKED_GAPS)
                    } else {
                        current.burstGaps
                    }
                    current.copy(
                        activeChargeStartMs = current.lastChargeStartMs,
                        pendingUnplugAtMs = 0L,
                        burstGaps = updatedGaps
                    ) to true
                } else {
                    current.copy(
                        activeChargeStartMs = nowMs,
                        pendingUnplugAtMs = 0L,
                        prevChargeStartMs = current.lastChargeStartMs,
                        prevChargeEndMs = current.lastChargeEndMs,
                        burstGaps = emptyList()
                    ) to true
                }
            }
            return current.copy(
                activeChargeStartMs = nowMs,
                pendingUnplugAtMs = 0L,
                burstGaps = emptyList()
            ) to true
        } else {
            if (current.activeChargeStartMs > 0L && current.pendingUnplugAtMs == 0L) {
                val endNow = maxOf(current.activeChargeStartMs, nowMs)
                return current.copy(
                    lastChargeStartMs = current.activeChargeStartMs,
                    lastChargeEndMs = endNow,
                    pendingUnplugAtMs = nowMs
                ) to true
            }
            if (current.activeChargeStartMs > 0L && current.pendingUnplugAtMs > 0L) {
                val unplugElapsed = (nowMs - current.pendingUnplugAtMs).coerceAtLeast(0L)
                if (unplugElapsed > BURST_COALESCE_WINDOW_MS) {
                    val finishedEnd = maxOf(current.activeChargeStartMs, current.pendingUnplugAtMs)
                    return current.copy(
                        activeChargeStartMs = 0L,
                        lastChargeStartMs = current.activeChargeStartMs,
                        lastChargeEndMs = finishedEnd,
                        pendingUnplugAtMs = 0L
                    ) to true
                }
            }
            return current to false
        }
    }

    fun formatSessionHeader(session: RefuelingChargeSessionState): String = buildString {
        append(SESSION_PREFIX)
            .append(session.activeChargeStartMs).append('|')
            .append(session.lastChargeStartMs).append('|')
            .append(session.lastChargeEndMs).append('|')
            .append(session.pendingUnplugAtMs).append('|')
            .append(session.prevChargeStartMs).append('|')
            .append(session.prevChargeEndMs).append('|')
        session.burstGaps.forEachIndexed { idx, (gStart, gEnd) ->
            if (idx > 0) append(',')
            append(gStart).append(':').append(gEnd)
        }
    }

    fun parseSessionHeader(line: String, nowMs: Long): RefuelingChargeSessionState? {
        if (!line.startsWith(SESSION_PREFIX)) return null
        val parts = line.removePrefix(SESSION_PREFIX).split('|')
        if (parts.size < 3) return null
        val maxValid = nowMs + 60_000L
        fun parseTs(idx: Int): Long =
            parts.getOrNull(idx)?.toLongOrNull()?.takeIf { it in 1L..maxValid } ?: 0L

        val gaps = parts.getOrNull(6)
            ?.takeIf { it.isNotBlank() }
            ?.split(',')
            ?.mapNotNull { token ->
                val pair = token.split(':')
                if (pair.size == 2) {
                    val s = pair[0].toLongOrNull()
                    val e = pair[1].toLongOrNull()
                    if (s != null && e != null && s in 1L..maxValid && e >= s) s to e else null
                } else null
            }
            ?.takeLast(MAX_TRACKED_GAPS)
            ?: emptyList()

        return RefuelingChargeSessionState(
            activeChargeStartMs = parseTs(0),
            lastChargeStartMs = parseTs(1),
            lastChargeEndMs = parseTs(2),
            pendingUnplugAtMs = parseTs(3),
            prevChargeStartMs = parseTs(4),
            prevChargeEndMs = parseTs(5),
            burstGaps = gaps
        )
    }

    fun recoverLastChargeRun(samples: List<RefuelingTelemetrySample>): Pair<Long, Long>? {
        var idx = samples.lastIndex
        while (idx >= 0 && samples[idx].wattage <= 0.25f) idx--
        if (idx < 0) return null
        val endTs = samples[idx].timestampMs
        var startIdx = idx
        while (startIdx > 0) {
            val prev = samples[startIdx - 1]
            if (prev.wattage > 0.2f) {
                startIdx--
            } else {
                // Coalesce across up to 15m power-bank pauses when recovering from raw sample logs
                var probe = startIdx - 1
                while (probe >= 0 && samples[startIdx].timestampMs - samples[probe].timestampMs <= BURST_COALESCE_WINDOW_MS) {
                    if (samples[probe].wattage > 0.25f) break
                    probe--
                }
                if (probe >= 0 &&
                    samples[probe].wattage > 0.25f &&
                    samples[startIdx].timestampMs - samples[probe].timestampMs <= BURST_COALESCE_WINDOW_MS
                ) {
                    startIdx = probe
                } else {
                    break
                }
            }
        }
        val startTs = samples[startIdx].timestampMs
        return if (endTs >= startTs) startTs to endTs else null
    }

    fun sliceForSpan(
        snapshot: RefuelingHistorySnapshot,
        spanKey: String,
        isCharging: Boolean,
        unpluggedMode: String,
        nowMs: Long = System.currentTimeMillis()
    ): RefuelingGraphSliceResult {
        val allSamples = snapshot.samples
        val session = snapshot.session
        if (allSamples.isEmpty()) {
            return RefuelingGraphSliceResult(emptyList(), fallbackBadge(spanKey, isCharging, unpluggedMode))
        }

        val prevSlice: List<RefuelingTelemetrySample> = if (
            spanKey == "charge" &&
            session.prevChargeStartMs > 0L &&
            session.prevChargeEndMs > session.prevChargeStartMs
        ) {
            allSamples.filter {
                it.timestampMs in (session.prevChargeStartMs - 5_000L)..(session.prevChargeEndMs + 5_000L)
            }.takeIf { list -> list.size >= 2 && list.any { it.wattage > 0.2f } }
                ?.let { resampleTimeProportional(it) }
                ?: emptyList()
        } else {
            emptyList()
        }

        if (spanKey == "charge") {
            if (isCharging) {
                val startMs = when {
                    session.activeChargeStartMs > 0L -> session.activeChargeStartMs
                    else -> recoverLastChargeRun(allSamples)?.first ?: (nowMs - 900_000L)
                }
                val firstIdx = allSamples.indexOfFirst { it.timestampMs >= startMs - 5_000L }
                val rawSlice = if (firstIdx <= 0) allSamples else allSamples.subList(firstIdx, allSamples.size)
                val endMs = rawSlice.lastOrNull()?.timestampMs ?: nowMs
                val nonOverlappingPrev = if (session.prevChargeEndMs < startMs) prevSlice else emptyList()
                return RefuelingGraphSliceResult(
                    samples = resampleTimeProportional(rawSlice),
                    spanBadge = "CHARGE",
                    previousSamples = nonOverlappingPrev,
                    unplugGapFractions = computeGapFractions(session.burstGaps, startMs, endMs)
                )
            }

            val effLastStart = if (session.lastChargeStartMs > 0L) session.lastChargeStartMs else session.activeChargeStartMs
            val effLastEnd = when {
                session.lastChargeEndMs > effLastStart -> session.lastChargeEndMs
                session.pendingUnplugAtMs > effLastStart -> session.pendingUnplugAtMs
                else -> 0L
            }
            if (unpluggedMode == "last_charge" && effLastStart > 0L && effLastEnd > effLastStart) {
                val lastSlice = allSamples.filter {
                    it.timestampMs in (effLastStart - 5_000L)..(effLastEnd + 5_000L)
                }
                if (lastSlice.size >= 2 || lastSlice.any { it.wattage > 0.2f }) {
                    val nonOverlappingPrev = if (session.prevChargeEndMs < effLastStart) prevSlice else emptyList()
                    return RefuelingGraphSliceResult(
                        samples = resampleTimeProportional(lastSlice),
                        spanBadge = "LAST CHG",
                        previousSamples = nonOverlappingPrev,
                        unplugGapFractions = computeGapFractions(session.burstGaps, effLastStart, effLastEnd)
                    )
                }
            }
            val live15mSlice = sliceWindow(allSamples, nowMs - 900_000L)
            return RefuelingGraphSliceResult(resampleTimeProportional(live15mSlice), "15M")
        }

        val windowMs = when (spanKey) {
            "1m" -> 60_000L
            "5m" -> 300_000L
            "15m" -> 900_000L
            "1h" -> 3_600_000L
            "3h" -> 10_800_000L
            else -> 900_000L
        }
        val badge = REFUELING_GRAPH_SPAN_OPTIONS.firstOrNull { it.first == spanKey }?.second ?: "CHARGE"
        val slice = sliceWindow(allSamples, nowMs - windowMs)
        return RefuelingGraphSliceResult(resampleTimeProportional(slice), badge)
    }

    private fun computeGapFractions(
        gaps: List<Pair<Long, Long>>,
        startMs: Long,
        endMs: Long
    ): List<Float> {
        val totalMs = endMs - startMs
        if (totalMs <= 10_000L || gaps.isEmpty()) return emptyList()
        return gaps.mapNotNull { (gStart, gEnd) ->
            if (gStart >= startMs && gEnd <= endMs + 5_000L) {
                val mid = (gStart + gEnd) / 2L
                ((mid - startMs).toFloat() / totalMs.toFloat()).coerceIn(0.03f, 0.97f)
            } else null
        }
    }

    private fun fallbackBadge(spanKey: String, isCharging: Boolean, unpluggedMode: String): String {
        if (spanKey != "charge") {
            return REFUELING_GRAPH_SPAN_OPTIONS.firstOrNull { it.first == spanKey }?.second ?: "CHARGE"
        }
        return when {
            isCharging -> "CHARGE"
            unpluggedMode == "last_charge" -> "LAST CHG"
            else -> "15M"
        }
    }

    private fun sliceWindow(
        allSamples: List<RefuelingTelemetrySample>,
        cutoffMs: Long
    ): List<RefuelingTelemetrySample> {
        val firstIdx = allSamples.indexOfFirst { it.timestampMs >= cutoffMs }
        return if (firstIdx <= 0) allSamples else allSamples.subList(firstIdx, allSamples.size)
    }

    internal fun resampleTimeProportional(slice: List<RefuelingTelemetrySample>): List<RefuelingTelemetrySample> {
        if (slice.size <= 2) return slice
        val startMs = slice.first().timestampMs
        val endMs = slice.last().timestampMs
        val totalMs = endMs - startMs
        if (totalMs <= 0L) return slice.takeLast(64)
        if (slice.size <= 48 && totalMs < 120_000L) return slice

        val targetCount = 60
        var ptr = 0
        return List(targetCount) { idx ->
            val targetTs = startMs + ((totalMs.toDouble() * idx) / (targetCount - 1)).toLong()
            while (ptr + 1 < slice.size &&
                abs(slice[ptr + 1].timestampMs - targetTs) <= abs(slice[ptr].timestampMs - targetTs)
            ) {
                ptr++
            }
            slice[ptr]
        }
    }
}
