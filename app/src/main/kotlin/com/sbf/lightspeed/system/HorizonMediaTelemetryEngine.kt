package com.sbf.lightspeed.system

import kotlin.math.roundToLong

/**
 * Pure, framework-independent state and math engine for event-driven media telemetry
 * powering Horizon Rail and Orbital Capsule.
 *
 * Isolating anchor representation, controller priority, timestamp extrapolation, and
 * UI redraw gating here keeps 100% of the regression-prone logic directly testable
 * on the JVM without Android Looper/Handler dependencies or background polling.
 */
object HorizonMediaTelemetryEngine {

    // Mirrors android.media.session.PlaybackState constants so pure JVM code stays Android-free.
    const val STATE_PAUSED = 2
    const val STATE_PLAYING = 3
    const val STATE_FAST_FORWARDING = 4
    const val STATE_REWINDING = 5
    const val STATE_BUFFERING = 6
    const val STATE_CONNECTING = 8

    private const val MAX_EPOCH_TIMESTAMP_MS = 1_000_000_000_000L
    private const val SECONDS_IN_DAY = 86_400L

    data class MediaTrackAnchor(
        val title: String,
        val artist: String,
        val album: String,
        val packageName: String?,
        val isPlaying: Boolean,
        val basePositionMs: Long,
        val durationMs: Long,
        val playbackSpeed: Float = 1.0f,
        val lastPositionUpdateElapsedMs: Long = 0L,
        val observedAtElapsedMs: Long = 0L,
        val stateUpdatedWallMs: Long = 0L,
        val iconColor: Int? = null,
        val coverArtColor: Int? = null
    ) {
        fun computeLivePositionMs(nowElapsedMs: Long): Long = computeLiveMediaPosition(
            basePositionMs = basePositionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            playbackSpeed = playbackSpeed,
            lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
            observedAtElapsedMs = observedAtElapsedMs,
            nowElapsedMs = nowElapsedMs
        )

        fun computeNormalizedDurationMs(nowElapsedMs: Long): Long {
            return computeRawAdvancedPosition(
                basePositionMs = basePositionMs,
                durationMs = durationMs,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
                observedAtElapsedMs = observedAtElapsedMs,
                nowElapsedMs = nowElapsedMs
            ).second
        }

        fun computeProgressFraction(nowElapsedMs: Long): Float {
            val (normPos, normDur) = computeRawAdvancedPosition(
                basePositionMs = basePositionMs,
                durationMs = durationMs,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
                observedAtElapsedMs = observedAtElapsedMs,
                nowElapsedMs = nowElapsedMs
            )
            return if (normDur > 0L) (normPos.toFloat() / normDur.toFloat()).coerceIn(0f, 1f) else 0.5f
        }
    }

    data class ControllerCandidate(
        val state: Int?,
        val hasMetadata: Boolean,
        val hasPlaybackState: Boolean
    )

    data class MediaHorizonStreamProjection(
        val title: String,
        val subtitle: String,
        val album: String,
        val progressFraction: Float,
        val positionMs: Long,
        val durationMs: Long,
        val iconColor: Int?,
        val coverArtColor: Int?,
        val lastUpdatedWallMs: Long,
        val playbackSpeed: Float
    )

    private data class FallbackObservation(
        val state: Int?,
        val rawPositionMs: Long,
        val observedAtElapsedMs: Long
    )

    private val fallbackObservations = HashMap<String, FallbackObservation>()

    @Volatile
    var currentAnchor: MediaTrackAnchor? = null
        private set

    fun updateAnchor(anchor: MediaTrackAnchor?) {
        currentAnchor = anchor
    }

    fun clearAll() {
        currentAnchor = null
        synchronized(fallbackObservations) {
            fallbackObservations.clear()
        }
    }

    fun cleanMetadataLabel(raw: String?): String {
        val t = raw?.trim().orEmpty()
        return if (
            t.equals("Now Playing", ignoreCase = true) ||
            t.equals("Unknown Artist", ignoreCase = true) ||
            t.equals("Unknown", ignoreCase = true) ||
            t.equals("null", ignoreCase = true) ||
            t.equals("Active Media Playback", ignoreCase = true)
        ) {
            ""
        } else {
            t
        }
    }

    /**
     * Selects the highest-priority active MediaController, ensuring idle dummy sessions
     * (such as automation receivers with null state and null metadata) never shadow a real
     * paused or buffering media player.
     */
    fun selectPrimaryControllerIndex(candidates: List<ControllerCandidate>): Int {
        if (candidates.isEmpty()) return -1
        candidates.indexOfFirst { it.state == STATE_PLAYING }.let { if (it >= 0) return it }
        candidates.indexOfFirst {
            it.state == STATE_BUFFERING ||
                it.state == STATE_FAST_FORWARDING ||
                it.state == STATE_REWINDING ||
                it.state == STATE_CONNECTING
        }.let { if (it >= 0) return it }
        candidates.indexOfFirst { it.state == STATE_PAUSED }.let { if (it >= 0) return it }
        candidates.indexOfFirst { it.hasMetadata || it.hasPlaybackState }.let { if (it >= 0) return it }
        return 0
    }

    /**
     * Captures a monotonic fallback observation timestamp when a player reports STATE_PLAYING
     * with a valid position but leaves PlaybackState.lastPositionUpdateTime unset (<= 0L).
     */
    fun resolveFallbackObservedElapsedMs(
        controllerKey: String,
        state: Int?,
        rawPositionMs: Long,
        rawLastUpdateElapsedMs: Long,
        nowElapsedMs: Long
    ): Long {
        if (rawLastUpdateElapsedMs > 0L || state != STATE_PLAYING || rawPositionMs < 0L) {
            synchronized(fallbackObservations) {
                fallbackObservations.remove(controllerKey)
            }
            return 0L
        }
        synchronized(fallbackObservations) {
            val prev = fallbackObservations[controllerKey]
            if (prev != null && prev.state == state && prev.rawPositionMs == rawPositionMs) {
                return prev.observedAtElapsedMs
            }
            fallbackObservations[controllerKey] = FallbackObservation(
                state = state,
                rawPositionMs = rawPositionMs,
                observedAtElapsedMs = nowElapsedMs
            )
            return nowElapsedMs
        }
    }

    private fun normalizeBaseUnits(rawPositionMs: Long, rawDurationMs: Long): Pair<Long, Long> {
        var duration = rawDurationMs.coerceAtLeast(0L)
        var position = rawPositionMs.coerceAtLeast(0L)

        // 1. Detect if duration was supplied in seconds while position is in ms
        if (duration in 1..SECONDS_IN_DAY && position > duration && (duration * 1000L) >= position) {
            duration *= 1000L
        }
        // 2. Detect if position is in microseconds while duration is in ms
        if (duration > 0L && position > duration * 500L && (position / 1000L) <= duration) {
            position /= 1000L
        }
        // 3. Guard wall-clock Unix epoch positions (e.g. live DVR windows)
        if (position > MAX_EPOCH_TIMESTAMP_MS) {
            position = 0L
        }
        return position to duration
    }

    private fun computeRawAdvancedPosition(
        basePositionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        observedAtElapsedMs: Long,
        nowElapsedMs: Long
    ): Pair<Long, Long> {
        if (basePositionMs < 0L) {
            val (_, normDur) = normalizeBaseUnits(0L, durationMs)
            return 0L to normDur
        }
        val (normBase, normDur) = normalizeBaseUnits(basePositionMs, durationMs)
        var position = normBase
        val anchorElapsed = if (lastPositionUpdateElapsedMs > 0L) lastPositionUpdateElapsedMs else observedAtElapsedMs
        if (isPlaying && anchorElapsed > 0L) {
            val delta = nowElapsedMs - anchorElapsed
            if (delta > 0L) {
                val safeSpeed = if (playbackSpeed.isNaN()) 1.0f else playbackSpeed
                position += (delta * safeSpeed).roundToLong()
            }
        }
        val clamped = if (normDur > 0L) position.coerceIn(0L, normDur) else position.coerceAtLeast(0L)
        return clamped to normDur
    }

    fun normalizePositionAndDuration(rawPositionMs: Long, rawDurationMs: Long): Pair<Long, Long> {
        val (position, duration) = normalizeBaseUnits(rawPositionMs, rawDurationMs)
        val clamped = if (duration > 0L) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)
        return clamped to duration
    }

    fun computeLiveMediaPosition(
        basePositionMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        observedAtElapsedMs: Long = 0L,
        nowElapsedMs: Long
    ): Long {
        return computeRawAdvancedPosition(
            basePositionMs = basePositionMs,
            durationMs = durationMs,
            isPlaying = isPlaying,
            playbackSpeed = playbackSpeed,
            lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
            observedAtElapsedMs = observedAtElapsedMs,
            nowElapsedMs = nowElapsedMs
        ).first
    }

    fun buildMediaHorizonStreamSnapshot(
        anchor: MediaTrackAnchor?,
        mediaRouting: String,
        nowElapsedMs: Long
    ): MediaHorizonStreamProjection? {
        if (mediaRouting != "top_line" && mediaRouting != "both") return null
        if (anchor == null || !anchor.isPlaying) return null
        val (livePosMs, normDurationMs) = computeRawAdvancedPosition(
            basePositionMs = anchor.basePositionMs,
            durationMs = anchor.durationMs,
            isPlaying = anchor.isPlaying,
            playbackSpeed = anchor.playbackSpeed,
            lastPositionUpdateElapsedMs = anchor.lastPositionUpdateElapsedMs,
            observedAtElapsedMs = anchor.observedAtElapsedMs,
            nowElapsedMs = nowElapsedMs
        )
        if (normDurationMs <= 0L && anchor.title.isBlank()) return null

        val fraction = if (normDurationMs > 0L) {
            (livePosMs.toFloat() / normDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        return MediaHorizonStreamProjection(
            title = anchor.title,
            subtitle = anchor.artist,
            album = anchor.album,
            progressFraction = fraction,
            positionMs = livePosMs,
            durationMs = normDurationMs,
            iconColor = anchor.iconColor,
            coverArtColor = anchor.coverArtColor,
            lastUpdatedWallMs = anchor.stateUpdatedWallMs,
            playbackSpeed = anchor.playbackSpeed
        )
    }

    /**
     * Determines the next UI redraw delay strictly while the Horizon Rail overlay is attached,
     * visible, the display is interactive, media routing targets the rail, and media is playing.
     * Returns null in all idle/hidden/paused/screen-off states so zero timers or wakeups run.
     */
    fun computeNextMediaFrameDelayMs(
        isAttached: Boolean,
        isVisible: Boolean,
        isInteractive: Boolean,
        mediaRouting: String,
        isPlaying: Boolean,
        livePositionMs: Long,
        playbackSpeed: Float = 1.0f
    ): Long? {
        if (!isAttached || !isVisible || !isInteractive) return null
        if (mediaRouting != "top_line" && mediaRouting != "both") return null
        if (!isPlaying) return null

        val safeSpeed = if (playbackSpeed.isNaN() || playbackSpeed <= 0f) 1.0f else playbackSpeed
        val remainder = (livePositionMs.coerceAtLeast(0L) % 1000L)
        val msUntilNextSecond = if (remainder == 0L) 1000L else (1000L - remainder)
        return (msUntilNextSecond / safeSpeed).roundToLong().coerceIn(250L, 1000L)
    }
}
