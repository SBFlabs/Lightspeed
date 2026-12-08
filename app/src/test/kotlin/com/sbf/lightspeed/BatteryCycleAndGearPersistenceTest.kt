package com.sbf.lightspeed

import com.sbf.lightspeed.system.CockpitGearRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryCycleAndGearPersistenceTest {

    @Test
    fun autoMode_rejectsSuspectOsStubAndFallsBackToLightspeedTracked() {
        val stubZeroLs = LightspeedBatteryCycleStore.resolveForMode(
            mode = LightspeedBatteryCycleStore.SOURCE_AUTO,
            systemCycles = 1,
            lightspeedCycles = 0
        )
        assertEquals(-1, stubZeroLs.displayCycles)
        assertEquals("", stubZeroLs.activeSourceTag)

        val stubWithTracked = LightspeedBatteryCycleStore.resolveForMode(
            mode = LightspeedBatteryCycleStore.SOURCE_AUTO,
            systemCycles = 1,
            lightspeedCycles = 4
        )
        assertEquals(4, stubWithTracked.displayCycles)
        assertEquals("LS", stubWithTracked.activeSourceTag)

        val validOs = LightspeedBatteryCycleStore.resolveForMode(
            mode = LightspeedBatteryCycleStore.SOURCE_AUTO,
            systemCycles = 42,
            lightspeedCycles = 4
        )
        assertEquals(42, validOs.displayCycles)
        assertEquals("OS", validOs.activeSourceTag)
    }

    @Test
    fun explicitSourceModes_respectUserSelection() {
        val sysExplicit = LightspeedBatteryCycleStore.resolveForMode(
            mode = LightspeedBatteryCycleStore.SOURCE_SYSTEM,
            systemCycles = 1,
            lightspeedCycles = 9
        )
        assertEquals(1, sysExplicit.displayCycles)
        assertEquals("OS", sysExplicit.activeSourceTag)

        val lsExplicit = LightspeedBatteryCycleStore.resolveForMode(
            mode = LightspeedBatteryCycleStore.SOURCE_LIGHTSPEED,
            systemCycles = 50,
            lightspeedCycles = 7
        )
        assertEquals(7, lsExplicit.displayCycles)
        assertEquals("LS", lsExplicit.activeSourceTag)
    }

    @Test
    fun accumulateBatteryDelta_tracksFullCyclesAndIgnoresGlitchJumps() {
        var level = -1
        var milli = 0L

        val (l1, m1) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 100, milli)
        level = l1; milli = m1
        assertEquals(0L, milli)

        // Discharge 100 -> 60 -> 20 (80% * 5 = 400 millicycles)
        val (l2, m2) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 60, milli)
        level = l2; milli = m2
        val (l3, m3) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 20, milli)
        level = l3; milli = m3
        assertEquals(400L, milli)

        // Glitch jump >45% (20 -> 95) should update baseline without adding bogus cycles
        val (l4, m4) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 95, milli)
        level = l4; milli = m4
        assertEquals(400L, milli)

        // Real 120% cumulative delta (95->55->20->65) adds 600 millicycles -> 1000 = 1 cycle
        val (l5, m5) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 55, milli)
        level = l5; milli = m5
        val (l6, m6) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 20, milli)
        level = l6; milli = m6
        val (_, m7) = LightspeedBatteryCycleStore.accumulateBatteryDelta(level, 65, milli)
        assertEquals(1000L, m7)
    }

    @Test
    fun cockpitLaunchBehavior_defaultsToLastAndRespectsOverrides() {
        assertEquals("last", CockpitGearRepository.resolveLaunchBehavior(null, null))
        assertEquals("last", CockpitGearRepository.resolveLaunchBehavior("", ""))
        assertEquals("default", CockpitGearRepository.resolveLaunchBehavior("default", "last"))
        assertEquals("default", CockpitGearRepository.resolveLaunchBehavior(null, "default"))
        assertEquals("last", CockpitGearRepository.resolveLaunchBehavior("last", "default"))
    }
}
