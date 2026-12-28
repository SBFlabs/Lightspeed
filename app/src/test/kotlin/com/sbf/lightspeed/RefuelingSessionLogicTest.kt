package com.sbf.lightspeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefuelingSessionLogicTest {

    @Test
    fun `power bank multi-burst replugs within 15 minutes coalesce into one continuous charge session`() {
        var state = RefuelingChargeSessionState()
        val samples = mutableListOf<RefuelingTelemetrySample>()
        val t0 = 1_000_000L

        // Simulate 5 rapid power-bank bursts separated by 4-minute unplug gaps (<= 15m)
        var cursor = t0
        for (burst in 0 until 5) {
            val (onState, _) = RefuelingSessionLogic.advanceSession(state, isCharging = true, nowMs = cursor)
            state = onState
            samples.add(RefuelingTelemetrySample(cursor, 18f, 33f))
            cursor += 5 * 60_000L
            samples.add(RefuelingTelemetrySample(cursor, 16f, 34f))

            if (burst < 4) {
                val (offState, _) = RefuelingSessionLogic.advanceSession(state, isCharging = false, nowMs = cursor + 1_000L)
                state = offState
                samples.add(RefuelingTelemetrySample(cursor + 1_000L, 0f, 33.5f))
                cursor += 4 * 60_000L // 4m unplug gap
            }
        }

        assertEquals("All 5 bursts keep original activeChargeStartMs", t0, state.activeChargeStartMs)
        assertEquals("4 unplug gaps recorded across 5 bursts", 4, state.burstGaps.size)

        val snapshot = RefuelingHistorySnapshot(samples = samples, session = state)
        val slice = RefuelingSessionLogic.sliceForSpan(
            snapshot = snapshot,
            spanKey = "charge",
            isCharging = true,
            unpluggedMode = "last_charge",
            nowMs = cursor
        )
        assertEquals("CHARGE", slice.spanBadge)
        assertEquals(4, slice.unplugGapFractions.size)
        assertTrue(slice.previousSamples.isEmpty())
    }

    @Test
    fun `unplug longer than 15 minutes promotes previous session and exposes previous charge ghost slice`() {
        var state = RefuelingChargeSessionState()
        val samples = mutableListOf<RefuelingTelemetrySample>()
        val t1Start = 10_000_000L
        val t1End = t1Start + 20 * 60_000L

        // Charge #1 (45W fast charger)
        state = RefuelingSessionLogic.advanceSession(state, isCharging = true, nowMs = t1Start).first
        samples.add(RefuelingTelemetrySample(t1Start, 42f, 34f))
        samples.add(RefuelingTelemetrySample(t1Start + 10 * 60_000L, 38f, 37f))
        samples.add(RefuelingTelemetrySample(t1End, 22f, 36f))

        // Unplug Charge #1
        state = RefuelingSessionLogic.advanceSession(state, isCharging = false, nowMs = t1End + 2_000L).first
        samples.add(RefuelingTelemetrySample(t1End + 2_000L, 0f, 35f))

        // 45 minutes later (> 15m window), start Charge #2 (15W power bank)
        val t2Start = t1End + 45 * 60_000L
        val t2Now = t2Start + 10 * 60_000L
        state = RefuelingSessionLogic.advanceSession(state, isCharging = true, nowMs = t2Start).first
        samples.add(RefuelingTelemetrySample(t2Start, 15f, 31f))
        samples.add(RefuelingTelemetrySample(t2Now, 14.5f, 32f))

        assertEquals(t2Start, state.activeChargeStartMs)
        assertEquals(t1Start, state.prevChargeStartMs)
        assertTrue(state.prevChargeEndMs >= t1End)

        val snapshot = RefuelingHistorySnapshot(samples = samples, session = state)
        val chargingSlice = RefuelingSessionLogic.sliceForSpan(
            snapshot = snapshot,
            spanKey = "charge",
            isCharging = true,
            unpluggedMode = "last_charge",
            nowMs = t2Now
        )
        assertEquals("CHARGE", chargingSlice.spanBadge)
        assertTrue("Current charge samples present", chargingSlice.samples.size >= 2)
        assertTrue("Previous charge ghost samples present", chargingSlice.previousSamples.size >= 2)
        assertEquals(42f, chargingSlice.previousSamples.first().wattage, 0.01f)
        assertEquals(15f, chargingSlice.samples.first().wattage, 0.01f)

        // Unplug Charge #2: LAST CHG shows Charge #2 while STILL preserving Charge #1 as previous ghost!
        val t2End = t2Now + 2_000L
        state = RefuelingSessionLogic.advanceSession(state, isCharging = false, nowMs = t2End).first
        val unpluggedSlice = RefuelingSessionLogic.sliceForSpan(
            snapshot = RefuelingHistorySnapshot(samples = samples, session = state),
            spanKey = "charge",
            isCharging = false,
            unpluggedMode = "last_charge",
            nowMs = t2End + 30 * 60_000L
        )
        assertEquals("LAST CHG", unpluggedSlice.spanBadge)
        assertEquals(15f, unpluggedSlice.samples.first().wattage, 0.01f)
        assertEquals(42f, unpluggedSlice.previousSamples.first().wattage, 0.01f)
    }

    @Test
    fun `samsung 80 percent battery protection cap keeps session open while cable stays plugged in`() {
        // EXTRA_PLUGGED != 0 with BATTERY_STATUS_NOT_CHARGING stays plugged/charging via RefuelingPowerLogic
        assertTrue(
            RefuelingPowerLogic.isPluggedOrCharging(
                plugged = android.os.BatteryManager.BATTERY_PLUGGED_AC,
                status = android.os.BatteryManager.BATTERY_STATUS_NOT_CHARGING
            )
        )
        assertFalse(
            RefuelingPowerLogic.isPluggedOrCharging(
                plugged = 0,
                status = android.os.BatteryManager.BATTERY_STATUS_DISCHARGING
            )
        )
    }

    @Test
    fun `session header round-trips extended fields and parses legacy 3-field headers`() {
        val now = 50_000_000L
        val original = RefuelingChargeSessionState(
            activeChargeStartMs = 40_000_000L,
            lastChargeStartMs = 30_000_000L,
            lastChargeEndMs = 35_000_000L,
            pendingUnplugAtMs = 42_000_000L,
            prevChargeStartMs = 10_000_000L,
            prevChargeEndMs = 20_000_000L,
            burstGaps = listOf(40_500_000L to 40_800_000L)
        )
        val encoded = RefuelingSessionLogic.formatSessionHeader(original)
        val decoded = RefuelingSessionLogic.parseSessionHeader(encoded, now)
        assertNotNull(decoded)
        assertEquals(original, decoded)

        val legacy = RefuelingSessionLogic.parseSessionHeader("#session|0|10000|25000", now)
        assertNotNull(legacy)
        assertEquals(0L, legacy?.activeChargeStartMs)
        assertEquals(10_000L, legacy?.lastChargeStartMs)
        assertEquals(25_000L, legacy?.lastChargeEndMs)
    }
}
