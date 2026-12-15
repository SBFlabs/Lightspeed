package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageDurationAndExclusionsTest {

    private val h = 3_600_000L
    private val d = 24 * h

    @Test
    fun formatsAcrossAllMagnitudes() {
        assertEquals("0m", UsageDurationFormatter.format(0))
        assertEquals("45m", UsageDurationFormatter.format(45 * 60_000L))
        assertEquals("5h 12m", UsageDurationFormatter.format(5 * h + 12 * 60_000L))
        assertEquals("2d 22h", UsageDurationFormatter.format(70 * h))
        assertEquals("3d", UsageDurationFormatter.format(3 * d))
        assertEquals("3w 2d", UsageDurationFormatter.format(23 * d))
        assertEquals("2mo 1w", UsageDurationFormatter.format(67 * d))
        assertEquals("1y 2mo", UsageDurationFormatter.format(425 * d))
        assertEquals("0m", UsageDurationFormatter.format(-5))
    }

    @Test
    fun recommendedGroupsAreUncheckedByDefaultAndToggleIndependently() {
        val groups = ScreenTimeExclusions.buildGroups("com.launcher")

        // Default (empty excludedGroupIds): nothing excluded automatically
        val defPkgs = ScreenTimeExclusions.computeEffectivePackages(setOf("user.app"), groups, emptySet())
        val defClasses = ScreenTimeExclusions.computeEffectiveActivityClasses(groups, emptySet())
        assertEquals(setOf("user.app"), defPkgs)
        assertTrue(defClasses.isEmpty())

        // Opt-in to Refueling Bay + Launcher only
        val optedIn = setOf(ScreenTimeExclusions.GROUP_LS_REFUELING, ScreenTimeExclusions.GROUP_LAUNCHER)
        val pkgs = ScreenTimeExclusions.computeEffectivePackages(emptySet(), groups, optedIn)
        val classes = ScreenTimeExclusions.computeEffectiveActivityClasses(groups, optedIn)
        assertTrue("com.launcher" in pkgs)
        assertFalse("com.android.systemui" in pkgs)
        assertFalse("com.android.settings" in pkgs)
        assertTrue("com.sbf.lightspeed.LightspeedRefuelingActivity" in classes)
        assertFalse("com.sbf.lightspeed.MainActivity" in classes)
        assertFalse("com.sbf.lightspeed.search.SearchHubActivity" in classes)
    }
}
