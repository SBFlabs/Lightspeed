package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackTapTraceRecorderTest {

    @Before
    fun setUp() {
        BackTapTraceRecorder.clear()
    }

    @Test
    fun recordsAccelGyroTouch_andExportsRelativeMicrosecondsCsv() {
        BackTapTraceRecorder.start("hand_double", listOf("device=TestPhone"))
        assertTrue(BackTapTraceRecorder.isRecording)

        assertTrue(BackTapTraceRecorder.recordAccel(1_000_000_000L, 0.1f, -0.2f, 9.81f))
        assertTrue(BackTapTraceRecorder.recordGyro(1_002_500_000L, 0.01f, 0.02f, -0.03f))
        assertTrue(BackTapTraceRecorder.recordTouch(1_005_000_000L))
        BackTapTraceRecorder.stop()

        assertFalse(BackTapTraceRecorder.isRecording)
        assertEquals(3, BackTapTraceRecorder.sampleCount)
        assertEquals(1, BackTapTraceRecorder.accelCount)
        assertEquals(1, BackTapTraceRecorder.gyroCount)
        assertEquals(1, BackTapTraceRecorder.touchCount)
        assertEquals(5L, BackTapTraceRecorder.lastDurationMs)

        val csv = BackTapTraceRecorder.exportCsv()
        assertTrue(csv.contains("# label=hand_double"))
        assertTrue(csv.contains("# device=TestPhone"))
        assertTrue(csv.contains("type,t_us,x,y,z"))
        assertTrue(csv.contains("A,0,0.1000,-0.2000,9.8100"))
        assertTrue(csv.contains("G,2500,0.0100,0.0200,-0.0300"))
        assertTrue(csv.contains("T,5000,0,0,0"))
    }

    @Test
    fun stopsAutomatically_whenMaxSamplesReached() {
        BackTapTraceRecorder.start("walking")
        var accepted = 0
        for (i in 0 until BackTapTraceRecorder.MAX_SAMPLES + 10) {
            if (BackTapTraceRecorder.recordAccel(i * 2_500_000L, 0f, 0f, 9.8f)) {
                accepted++
            }
        }
        assertEquals(BackTapTraceRecorder.MAX_SAMPLES, accepted)
        assertFalse(BackTapTraceRecorder.isRecording)
        assertEquals(BackTapTraceRecorder.MAX_SAMPLES, BackTapTraceRecorder.sampleCount)
    }

    @Test
    fun clear_resetsCountsAndMetadata() {
        BackTapTraceRecorder.start("typing")
        BackTapTraceRecorder.recordAccel(1_000_000L, 1f, 2f, 3f)
        BackTapTraceRecorder.clear()

        assertFalse(BackTapTraceRecorder.isRecording)
        assertEquals(0, BackTapTraceRecorder.sampleCount)
        assertEquals("", BackTapTraceRecorder.lastLabel)
    }
}
