package com.sbf.lightspeed.system

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonMediaTelemetryEngineTest {

    @After
    fun tearDown() {
        HorizonMediaTelemetryEngine.clearAll()
    }

    @Test
    fun playingMediaAdvancesPastSixtySecondsWithoutSnapbackOrPolling() {
        val updatedAtMs = 184_348_371L
        val durationMs = 1_320_000L // 22-minute episode
        val anchor = HorizonMediaTelemetryEngine.MediaTrackAnchor(
            title = "Yankee Hankie",
            artist = "King of the Hill",
            album = "Season 5",
            packageName = "org.jellyfin.mobile",
            isPlaying = true,
            basePositionMs = 31_061L,
            durationMs = durationMs,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = updatedAtMs,
            stateUpdatedWallMs = 1_796_548_248_954L
        )

        // 4 minutes after the last PlaybackState event (well beyond the old 60_000ms limit)
        val fourMinutesLaterMs = updatedAtMs + 240_000L
        val projection = HorizonMediaTelemetryEngine.buildMediaHorizonStreamSnapshot(
            anchor = anchor,
            mediaRouting = "top_line",
            nowElapsedMs = fourMinutesLaterMs
        )

        assertNotNull(projection)
        assertEquals(271_061L, projection!!.positionMs)
        assertEquals(durationMs, projection.durationMs)
        assertEquals(271_061f / durationMs.toFloat(), projection.progressFraction, 0.0001f)

        // 10 seconds further with zero new PlaybackState IPC events continues advancing smoothly
        val tenSecondsLater = HorizonMediaTelemetryEngine.buildMediaHorizonStreamSnapshot(
            anchor = anchor,
            mediaRouting = "both",
            nowElapsedMs = fourMinutesLaterMs + 10_000L
        )
        assertNotNull(tenSecondsLater)
        assertEquals(281_061L, tenSecondsLater!!.positionMs)
    }

    @Test
    fun pausedOrHiddenOrScreenOffNeverSchedulesMediaRedrawLoop() {
        // Playing, visible, attached, interactive, routed to Horizon Rail -> schedules next 1s boundary
        val activeDelay = HorizonMediaTelemetryEngine.computeNextMediaFrameDelayMs(
            isAttached = true,
            isVisible = true,
            isInteractive = true,
            mediaRouting = "top_line",
            isPlaying = true,
            livePositionMs = 31_250L,
            playbackSpeed = 1.0f
        )
        assertEquals(750L, activeDelay)

        // Screen off -> null (zero background wakeups)
        assertNull(
            HorizonMediaTelemetryEngine.computeNextMediaFrameDelayMs(
                isAttached = true,
                isVisible = true,
                isInteractive = false,
                mediaRouting = "top_line",
                isPlaying = true,
                livePositionMs = 31_250L
            )
        )

        // View hidden (e.g. lockscreen / Refueling Bay / View.GONE) -> null
        assertNull(
            HorizonMediaTelemetryEngine.computeNextMediaFrameDelayMs(
                isAttached = true,
                isVisible = false,
                isInteractive = true,
                mediaRouting = "top_line",
                isPlaying = true,
                livePositionMs = 31_250L
            )
        )

        // Paused -> null
        assertNull(
            HorizonMediaTelemetryEngine.computeNextMediaFrameDelayMs(
                isAttached = true,
                isVisible = true,
                isInteractive = true,
                mediaRouting = "top_line",
                isPlaying = false,
                livePositionMs = 31_250L
            )
        )

        // Routed to Orbital Capsule only or none -> null on StatusBarOverlay
        assertNull(
            HorizonMediaTelemetryEngine.computeNextMediaFrameDelayMs(
                isAttached = true,
                isVisible = true,
                isInteractive = true,
                mediaRouting = "notch_pill",
                isPlaying = true,
                livePositionMs = 31_250L
            )
        )
    }

    @Test
    fun fallbackObservationTimestampAdvancesWhenPlayerOmitsLastUpdateTime() {
        val t0 = 50_000L
        val obs1 = HorizonMediaTelemetryEngine.resolveFallbackObservedElapsedMs(
            controllerKey = "org.jellyfin.mobile|84",
            state = HorizonMediaTelemetryEngine.STATE_PLAYING,
            rawPositionMs = 10_000L,
            rawLastUpdateElapsedMs = 0L,
            nowElapsedMs = t0
        )
        // Subsequent queries for the unchanged snapshot preserve t0 instead of resetting
        val obs2 = HorizonMediaTelemetryEngine.resolveFallbackObservedElapsedMs(
            controllerKey = "org.jellyfin.mobile|84",
            state = HorizonMediaTelemetryEngine.STATE_PLAYING,
            rawPositionMs = 10_000L,
            rawLastUpdateElapsedMs = 0L,
            nowElapsedMs = t0 + 15_000L
        )
        assertEquals(t0, obs1)
        assertEquals(t0, obs2)

        val livePos = HorizonMediaTelemetryEngine.computeLiveMediaPosition(
            basePositionMs = 10_000L,
            durationMs = 120_000L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 0L,
            observedAtElapsedMs = obs2,
            nowElapsedMs = t0 + 15_000L
        )
        assertEquals(25_000L, livePos)
    }

    @Test
    fun primaryControllerSelectionIgnoresIdleDummySessions() {
        val candidates = listOf(
            // Idle receiver session (e.g. MacroDroid MediaSessionHelper with null state & metadata)
            HorizonMediaTelemetryEngine.ControllerCandidate(state = null, hasMetadata = false, hasPlaybackState = false),
            // Real paused player
            HorizonMediaTelemetryEngine.ControllerCandidate(
                state = HorizonMediaTelemetryEngine.STATE_PAUSED,
                hasMetadata = true,
                hasPlaybackState = true
            )
        )
        assertEquals(1, HorizonMediaTelemetryEngine.selectPrimaryControllerIndex(candidates))
    }

    @Test
    fun unitNormalizationHandlesSecondsMicrosecondsUnknownAndClamping() {
        // Duration in seconds (300s) with ms position (15_000ms) + 5s playback delta
        val secDurPos = HorizonMediaTelemetryEngine.computeLiveMediaPosition(
            basePositionMs = 15_000L,
            durationMs = 300L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedMs = 6_000L
        )
        assertEquals(20_000L, secDurPos)

        // Position in microseconds (200_000_000us = 200s > duration * 500) with ms duration (300_000ms) + 5s delta
        val microPos = HorizonMediaTelemetryEngine.computeLiveMediaPosition(
            basePositionMs = 200_000_000L,
            durationMs = 300_000L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedMs = 6_000L
        )
        assertEquals(205_000L, microPos)

        // Unknown position (-1L) must clamp safely to 0 without fabricating elapsed time
        val unknownPos = HorizonMediaTelemetryEngine.computeLiveMediaPosition(
            basePositionMs = -1L,
            durationMs = 300_000L,
            isPlaying = true,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedMs = 60_000L
        )
        assertEquals(0L, unknownPos)

        // Clamped at duration end
        val clampedEnd = HorizonMediaTelemetryEngine.computeLiveMediaPosition(
            basePositionMs = 290_000L,
            durationMs = 300_000L,
            isPlaying = true,
            playbackSpeed = 2.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedMs = 20_000L
        )
        assertTrue(clampedEnd == 300_000L)
    }
}
