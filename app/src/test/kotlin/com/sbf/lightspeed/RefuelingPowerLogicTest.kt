package com.sbf.lightspeed

import android.os.BatteryManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefuelingPowerLogicTest {

    @Test
    fun pluggedInAt80PercentChargeCapRemainsAliveAsPlugged() {
        assertTrue(
            RefuelingPowerLogic.isPluggedOrCharging(
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                status = BatteryManager.BATTERY_STATUS_NOT_CHARGING
            )
        )
        assertTrue(
            RefuelingPowerLogic.isPluggedOrCharging(
                plugged = BatteryManager.BATTERY_PLUGGED_USB,
                status = BatteryManager.BATTERY_STATUS_NOT_CHARGING
            )
        )
        assertFalse(
            RefuelingPowerLogic.isPluggedOrCharging(
                plugged = 0,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING
            )
        )
    }

    @Test
    fun manualScreenOffSuppressesRefuelingAutoRelaunch() {
        val now = 100_000L
        // Explicit lock action (double-tap to sleep / power key) 200ms earlier
        assertFalse(
            RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
                nowUptimeMs = now,
                lastManualLockUptimeMs = now - 200L,
                lastActivityUptimeMs = now - 20_000L,
                lastWakeUptimeMs = now - 20_000L,
                wasLocked = false,
                systemTimeoutMs = 30_000L,
                wasRefuelingActive = false
            )
        )
        // Manual power button while Refueling Bay was actively displayed
        assertFalse(
            RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
                nowUptimeMs = now,
                lastManualLockUptimeMs = 0L,
                lastActivityUptimeMs = now - 30_000L,
                lastWakeUptimeMs = now - 30_000L,
                wasLocked = true,
                systemTimeoutMs = 30_000L,
                wasRefuelingActive = true
            )
        )
        // Quick manual screen-off 1.5s after waking lockscreen
        assertFalse(
            RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
                nowUptimeMs = now,
                lastManualLockUptimeMs = 0L,
                lastActivityUptimeMs = now - 1_500L,
                lastWakeUptimeMs = now - 1_500L,
                wasLocked = true,
                systemTimeoutMs = 30_000L,
                wasRefuelingActive = false
            )
        )
    }

    @Test
    fun naturalLockscreenAndUnlockedTimeoutsTriggerRefuelingBay() {
        val now = 200_000L
        // 5-second lockscreen timeout
        assertTrue(
            RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
                nowUptimeMs = now,
                lastManualLockUptimeMs = 0L,
                lastActivityUptimeMs = now - 5_000L,
                lastWakeUptimeMs = now - 5_000L,
                wasLocked = true,
                systemTimeoutMs = 30_000L,
                wasRefuelingActive = false
            )
        )
        // 30-second unlocked normal screen timeout
        assertTrue(
            RefuelingPowerLogic.isLikelyNaturalScreenTimeout(
                nowUptimeMs = now,
                lastManualLockUptimeMs = 0L,
                lastActivityUptimeMs = now - 30_000L,
                lastWakeUptimeMs = now - 45_000L,
                wasLocked = false,
                systemTimeoutMs = 30_000L,
                wasRefuelingActive = false
            )
        )
    }
}
