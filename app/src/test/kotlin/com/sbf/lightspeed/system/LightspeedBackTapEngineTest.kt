package com.sbf.lightspeed.system

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LightspeedBackTapEngineTest {

    @Test
    fun shouldMonitorForScope_enforcesScreenAndBatteryFailsafeGuards() {
        assertTrue(BackTapPolicy.shouldMonitorForScope("screen_on", isScreenOn = true, isBatteryLowOrPowerSave = true))
        assertFalse(BackTapPolicy.shouldMonitorForScope("screen_on", isScreenOn = false, isBatteryLowOrPowerSave = false))

        assertTrue(BackTapPolicy.shouldMonitorForScope("screen_off", isScreenOn = false, isBatteryLowOrPowerSave = false))
        assertFalse(BackTapPolicy.shouldMonitorForScope("screen_off", isScreenOn = true, isBatteryLowOrPowerSave = false))
        assertFalse(BackTapPolicy.shouldMonitorForScope("screen_off", isScreenOn = false, isBatteryLowOrPowerSave = true))

        assertTrue(BackTapPolicy.shouldMonitorForScope("always", isScreenOn = true, isBatteryLowOrPowerSave = true))
        assertTrue(BackTapPolicy.shouldMonitorForScope("always", isScreenOn = false, isBatteryLowOrPowerSave = false))
        assertFalse(BackTapPolicy.shouldMonitorForScope("always", isScreenOn = false, isBatteryLowOrPowerSave = true))
    }
}
