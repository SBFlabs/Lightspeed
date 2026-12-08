package com.sbf.lightspeed

import android.content.Context
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.math.abs

/**
 * Splits battery cycle telemetry into System Hardware Cycles vs. Lightspeed-Tracked Cycles,
 * persisting cumulative discharge/charge cycles across app updates and deploys while rejecting
 * unverified <=1 kernel/HAL stubs in Auto mode.
 */
object LightspeedBatteryCycleStore {
    const val SOURCE_AUTO = "auto"
    const val SOURCE_SYSTEM = "system"
    const val SOURCE_LIGHTSPEED = "lightspeed"

    val CYCLE_SOURCES = listOf(SOURCE_AUTO, SOURCE_SYSTEM, SOURCE_LIGHTSPEED)

    data class CycleResolution(
        val displayCycles: Int,
        val activeSourceTag: String,
        val systemCycles: Int,
        val lightspeedCycles: Int
    )

    fun sanitizeSystemCycleCount(raw: Int): Int = if (raw in 1..2500) raw else -1

    fun isSuspectStubCycle(systemCycles: Int): Boolean = systemCycles in 0..1

    fun getSourceMode(context: Context): String {
        val raw = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_BATTERY_CYCLE_SOURCE,
            SOURCE_AUTO
        )
        return if (raw != null && raw in CYCLE_SOURCES) raw else SOURCE_AUTO
    }

    fun setSourceMode(context: Context, mode: String) {
        if (mode !in CYCLE_SOURCES) return
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_BATTERY_CYCLE_SOURCE, mode)
            .apply()
    }

    /**
     * Records a battery percentage sample and accumulates fractional cycles:
     * 100% discharge + 100% charge = 200% total delta = 1 full cycle (1000 millicycles).
     */
    fun recordBatteryLevelSample(context: Context, levelPct: Int) {
        if (levelPct !in 0..100) return
        val prefs = context.defaultPrefs()
        val prev = prefs.getInt(LightspeedPreferences.KEY_BATTERY_LAST_LEVEL_PCT, -1)
        val prevMilli = prefs.getLong(LightspeedPreferences.KEY_BATTERY_TRACKED_MILLICYCLES, 0L).coerceAtLeast(0L)
        val (nextLevel, nextMilli) = accumulateBatteryDelta(prev, levelPct, prevMilli)
        if (nextLevel != prev || nextMilli != prevMilli) {
            prefs.edit()
                .putInt(LightspeedPreferences.KEY_BATTERY_LAST_LEVEL_PCT, nextLevel)
                .putLong(LightspeedPreferences.KEY_BATTERY_TRACKED_MILLICYCLES, nextMilli)
                .apply()
        }
    }

    internal fun accumulateBatteryDelta(prevLevel: Int, newLevel: Int, prevMillicycles: Long): Pair<Int, Long> {
        if (newLevel !in 0..100) return prevLevel to prevMillicycles.coerceAtLeast(0L)
        val safePrevMilli = prevMillicycles.coerceAtLeast(0L)
        if (prevLevel !in 0..100) return newLevel to safePrevMilli
        val delta = abs(newLevel - prevLevel)
        if (delta == 0) return prevLevel to safePrevMilli
        // Ignore impossible single-sample jumps (>45%) from calibration glitches
        if (delta > 45) return newLevel to safePrevMilli
        return newLevel to (safePrevMilli + delta * 5L)
    }

    fun readTrackedCycles(context: Context): Int {
        val milli = context.defaultPrefs().getLong(LightspeedPreferences.KEY_BATTERY_TRACKED_MILLICYCLES, 0L)
        return (milli / 1000L).toInt().coerceAtLeast(0)
    }

    fun resolveCycleDisplay(context: Context, systemCycleRaw: Int): CycleResolution {
        val sys = sanitizeSystemCycleCount(systemCycleRaw)
        val ls = readTrackedCycles(context)
        return resolveForMode(getSourceMode(context), sys, ls)
    }

    internal fun resolveForMode(mode: String, systemCycles: Int, lightspeedCycles: Int): CycleResolution {
        val sysClean = sanitizeSystemCycleCount(systemCycles)
        val lsClean = lightspeedCycles.coerceAtLeast(0)
        return when (mode) {
            SOURCE_SYSTEM -> CycleResolution(
                displayCycles = sysClean,
                activeSourceTag = if (sysClean > 0) "OS" else "",
                systemCycles = sysClean,
                lightspeedCycles = lsClean
            )
            SOURCE_LIGHTSPEED -> CycleResolution(
                displayCycles = if (lsClean > 0) lsClean else -1,
                activeSourceTag = if (lsClean > 0) "LS" else "",
                systemCycles = sysClean,
                lightspeedCycles = lsClean
            )
            else -> {
                // Auto: reject <=1 uncalibrated OS/HAL stubs and fall back to Lightspeed-tracked cycles
                when {
                    sysClean > 1 -> CycleResolution(sysClean, "OS", sysClean, lsClean)
                    lsClean > 0 -> CycleResolution(lsClean, "LS", sysClean, lsClean)
                    else -> CycleResolution(-1, "", sysClean, lsClean)
                }
            }
        }
    }
}
