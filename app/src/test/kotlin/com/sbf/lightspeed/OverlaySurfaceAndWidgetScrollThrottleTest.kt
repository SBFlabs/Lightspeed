package com.sbf.lightspeed

import com.sbf.lightspeed.system.LightspeedNotificationListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlaySurfaceAndWidgetScrollThrottleTest {

    @Test
    fun `widget host sync state markDirty invalidates structural and scroll signatures`() {
        val state = CruiseWidgetHostSyncState().apply {
            isHostListening = true
            lastDrawCatId = "comm"
            lastDrawLayer = CruiseLayer.STICKY_PIN
            lastDrawEditMode = false
            lastDrawStickyPinned = true
            lastDrawWidth = 1080
            lastDrawHeight = 2340
            lastDrawItemSignature = 99123
            lastDrawScrollPx = 140
        }

        state.markDirty()

        assertNull(state.lastDrawCatId)
        assertEquals(Int.MIN_VALUE, state.lastDrawScrollPx)
    }

    @Test
    fun `widget host sync state reset clears provider info cache and draw signature`() {
        val state = CruiseWidgetHostSyncState().apply {
            lastDrawCatId = "media"
            lastDrawScrollPx = 48
        }

        state.reset()

        assertNull(state.lastDrawCatId)
        assertEquals(Int.MIN_VALUE, state.lastDrawScrollPx)
        assertFalse(state.isHostListening)
        assertEquals(0, state.providerInfoCache.size)
    }

    @Test
    fun `isMeaningfulMediaTelemetry ignores empty idle MediaTelemetry placeholder`() {
        assertFalse(isMeaningfulMediaTelemetry(null))
        assertFalse(
            isMeaningfulMediaTelemetry(
                LightspeedNotificationListener.MediaTelemetry(
                    title = "",
                    artist = "",
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    packageName = null
                )
            )
        )
        assertTrue(
            isMeaningfulMediaTelemetry(
                LightspeedNotificationListener.MediaTelemetry(
                    title = "Hyperdrive Mix",
                    artist = "SBF",
                    isPlaying = true,
                    positionMs = 12_000L,
                    durationMs = 180_000L,
                    packageName = "org.videolan.vlc"
                )
            )
        )
    }
}
