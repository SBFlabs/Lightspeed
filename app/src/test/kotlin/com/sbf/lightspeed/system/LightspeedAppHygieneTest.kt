package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightspeedAppHygieneTest {

    private val avgMonthMs = 2_629_800_000L
    private val dayMs = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test
    fun thresholdConstantsAndDistinctBitFlagsStayLocked() {
        assertEquals(31, LightspeedAppHygiene.LOW_SDK_BELOW)
        assertEquals(12, LightspeedAppHygiene.STALE_MONTHS)
        assertEquals(30, LightspeedAppHygiene.DORMANT_SOFT_DAYS)
        assertEquals(60, LightspeedAppHygiene.DORMANT_HARD_DAYS)
        assertEquals(5f, LightspeedAppHygiene.HIGH_DRAIN_PCT_7D, 0.0001f)

        val flags = listOf(
            LightspeedAppHygiene.FLAG_LOW_SDK,
            LightspeedAppHygiene.FLAG_STALE,
            LightspeedAppHygiene.FLAG_DORMANT_30,
            LightspeedAppHygiene.FLAG_DORMANT_90
        )
        assertEquals(15, flags.reduce { acc, f -> acc or f })
        assertEquals(4, flags.sumOf { Integer.bitCount(it) })
    }

    @Test
    fun evaluatePackageHygieneEnforcesSdkStaleAndDormancyBoundaries() {
        val healthy = LightspeedAppHygiene.evaluatePackageHygiene(
            targetSdkVersion = 31,
            lastUpdateTime = now - (LightspeedAppHygiene.STALE_MONTHS * avgMonthMs), // equal to staleCutoff -> not strictly < staleCutoff
            firstInstallTime = now - 200 * dayMs,
            lastUsedTime = now - 29 * dayMs,
            usageReliable = true,
            now = now
        )
        assertEquals(0, healthy.flags)
        assertEquals(29, healthy.daysSinceUsed)
        assertFalse(healthy.noUsageRecord)

        val lowSdkAndStale = LightspeedAppHygiene.evaluatePackageHygiene(
            targetSdkVersion = 30,
            lastUpdateTime = now - (LightspeedAppHygiene.STALE_MONTHS * avgMonthMs) - 1L,
            firstInstallTime = now - 10 * dayMs,
            lastUsedTime = null,
            usageReliable = false,
            now = now
        )
        assertEquals(
            LightspeedAppHygiene.FLAG_LOW_SDK or LightspeedAppHygiene.FLAG_STALE,
            lowSdkAndStale.flags
        )
        assertNull(lowSdkAndStale.daysSinceUsed)
        assertFalse(lowSdkAndStale.noUsageRecord)

        val softDormant = LightspeedAppHygiene.evaluatePackageHygiene(
            targetSdkVersion = 34,
            lastUpdateTime = now - dayMs,
            firstInstallTime = now - 40 * dayMs,
            lastUsedTime = now - 30 * dayMs,
            usageReliable = true,
            now = now
        )
        assertEquals(LightspeedAppHygiene.FLAG_DORMANT_30, softDormant.flags)
        assertEquals(30, softDormant.daysSinceUsed)

        val neverUsedOldInstall = LightspeedAppHygiene.evaluatePackageHygiene(
            targetSdkVersion = 34,
            lastUpdateTime = 0L, // unknown timestamp sentinel does not trigger stale
            firstInstallTime = now - 90 * dayMs,
            lastUsedTime = null,
            usageReliable = true,
            now = now
        )
        assertEquals(LightspeedAppHygiene.FLAG_DORMANT_90, neverUsedOldInstall.flags)
        assertNull(neverUsedOldInstall.daysSinceUsed)
        assertTrue(neverUsedOldInstall.noUsageRecord)
    }

    @Test
    fun entryBitmaskHelpersAndElapsedMonthsComputeDeterministically() {
        val entry = LightspeedAppHygiene.Entry(
            packageName = "com.example.app",
            label = "Example",
            targetSdk = 29,
            lastUpdateTime = now - 18L * avgMonthMs,
            firstInstallTime = now - 365L * dayMs,
            daysSinceUsed = 95,
            noUsageRecord = false,
            flags = LightspeedAppHygiene.FLAG_LOW_SDK or
                LightspeedAppHygiene.FLAG_STALE or
                LightspeedAppHygiene.FLAG_DORMANT_30 or
                LightspeedAppHygiene.FLAG_DORMANT_90
        )
        assertTrue(entry.isLowSdk)
        assertTrue(entry.isStale)
        assertTrue(entry.isDormant)
        assertEquals(3, entry.flagCount) // lowSdk + stale + combined dormancy bucket
        assertEquals(18, entry.monthsSinceUpdate(nowMs = now))
    }
}
