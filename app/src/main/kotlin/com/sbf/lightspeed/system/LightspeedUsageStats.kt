package com.sbf.lightspeed.system

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

object LightspeedUsageStats {

    fun hasUsageAccess(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val uid = Process.myUid()
            @Suppress("DEPRECATION")
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                uid,
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    fun usageMillisByPackage(context: Context, days: Int = 30): Map<String, Long> {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
            val now = System.currentTimeMillis()
            if (days == 1) {
                val calendar = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                val startOfToday = calendar.timeInMillis
                val events = usm.queryEvents(startOfToday, now)
                val resultMap = mutableMapOf<String, Long>()
                val lastResumeTime = mutableMapOf<String, Long>()
                val event = android.app.usage.UsageEvents.Event()
                while (events != null && events.hasNextEvent()) {
                    events.getNextEvent(event)
                    val pkg = event.packageName ?: continue
                    when (event.eventType) {
                        android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                            lastResumeTime[pkg] = event.timeStamp
                        }
                        android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
                        android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> {
                            val startResume = lastResumeTime.remove(pkg)
                            if (startResume != null && event.timeStamp > startResume) {
                                val duration = event.timeStamp - startResume
                                resultMap[pkg] = (resultMap[pkg] ?: 0L) + duration
                            }
                        }
                    }
                }
                for ((pkg, startResume) in lastResumeTime) {
                    if (now > startResume) {
                        resultMap[pkg] = (resultMap[pkg] ?: 0L) + (now - startResume)
                    }
                }
                if (resultMap.isEmpty()) {
                    val statsList = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startOfToday, now) ?: emptyList()
                    for (stat in statsList) {
                        val pkg = stat.packageName ?: continue
                        val time = stat.totalTimeInForeground
                        if (time > 0L) {
                            resultMap[pkg] = (resultMap[pkg] ?: 0L) + time
                        }
                    }
                }
                return resultMap
            }

            val isAllTime = days <= 0 || days >= 3650
            val start = if (isAllTime) 0L else (now - (days.toLong() * 24L * 60L * 60L * 1000L))
            val interval = if (isAllTime) UsageStatsManager.INTERVAL_YEARLY else UsageStatsManager.INTERVAL_BEST
            val statsList = usm.queryUsageStats(interval, start, now) ?: return emptyMap()
            val resultMap = mutableMapOf<String, Long>()
            for (stat in statsList) {
                val pkg = stat.packageName ?: continue
                val time = stat.totalTimeInForeground
                if (time > 0L) {
                    resultMap[pkg] = (resultMap[pkg] ?: 0L) + time
                }
            }
            resultMap
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /**
     * Computes foreground app usage strictly since [startMs] (used for LAST CHG battery spans).
     * Uses high-precision UsageEvents for windows <= 48h with INTERVAL_BEST fallback.
     */
    fun usageMillisSince(context: Context, startMs: Long): Map<String, Long> {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
            val now = System.currentTimeMillis()
            val clampedStart = startMs.coerceIn(0L, now)
            if (now - clampedStart <= 1000L) return emptyMap()

            val resultMap = mutableMapOf<String, Long>()
            if ((now - clampedStart) <= 48L * 3_600_000L) {
                val events = usm.queryEvents(clampedStart, now)
                val lastResumeTime = mutableMapOf<String, Long>()
                val event = android.app.usage.UsageEvents.Event()
                while (events != null && events.hasNextEvent()) {
                    events.getNextEvent(event)
                    val pkg = event.packageName ?: continue
                    when (event.eventType) {
                        android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                            lastResumeTime[pkg] = event.timeStamp
                        }
                        android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
                        android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> {
                            val startResume = lastResumeTime.remove(pkg)
                            if (startResume != null && event.timeStamp > startResume) {
                                val duration = event.timeStamp - startResume
                                resultMap[pkg] = (resultMap[pkg] ?: 0L) + duration
                            }
                        }
                    }
                }
                for ((pkg, startResume) in lastResumeTime) {
                    if (now > startResume) {
                        resultMap[pkg] = (resultMap[pkg] ?: 0L) + (now - startResume)
                    }
                }
                if (resultMap.isNotEmpty()) return resultMap
            }

            val statsList = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, clampedStart, now) ?: return emptyMap()
            for (stat in statsList) {
                val pkg = stat.packageName ?: continue
                val time = stat.totalTimeInForeground
                if (time > 0L) {
                    resultMap[pkg] = (resultMap[pkg] ?: 0L) + time
                }
            }
            resultMap
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /**
     * Returns the actual elapsed history coverage Android UsageStats holds inside the requested
     * [days] window (in ms), so UI can display a `!` badge when only partial history exists
     * (e.g. only 90h available out of 7 days).
     */
    fun getAvailableUsageSpanMs(context: Context, days: Int): Long {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0L
            val now = System.currentTimeMillis()
            val requestedMs = days.coerceAtLeast(1).toLong() * 24L * 3_600_000L
            val start = (now - requestedMs).coerceAtLeast(0L)
            val statsList = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, start, now) ?: return 0L
            var earliest = Long.MAX_VALUE
            for (stat in statsList) {
                if (stat.totalTimeInForeground <= 0L) continue
                val ts = stat.firstTimeStamp
                if (ts > 0L && ts < earliest) {
                    earliest = ts
                }
            }
            if (earliest == Long.MAX_VALUE) 0L else (now - earliest).coerceIn(0L, requestedMs)
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * Returns the package name of the most recently resumed non-SystemUI Activity
     * within [lookbackMs] when Usage Access is granted, or null otherwise.
     */
    fun queryLatestResumedPackage(context: Context, lookbackMs: Long = 3500L): String? {
        if (!hasUsageAccess(context)) return null
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents((now - lookbackMs).coerceAtLeast(0L), now) ?: return null
            val event = android.app.usage.UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) {
                    val p = event.packageName
                    if (!p.isNullOrBlank() && p != context.packageName && p != "com.android.systemui" && !p.contains("systemui")) {
                        if (event.timeStamp >= latestTs) {
                            latestTs = event.timeStamp
                            latestPkg = p
                        }
                    }
                }
            }
            latestPkg
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Checks UsageEvents to determine whether [targetPkg] is still actively resumed
     * (true), has since been paused/stopped or superseded by another real app (false),
     * or cannot be determined (null — e.g. no Usage Access or no recent events).
     */
    fun isPackageActivelyResumed(context: Context, targetPkg: String, lookbackMs: Long = 4500L): Boolean? {
        if (targetPkg.isBlank() || !hasUsageAccess(context)) return null
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents((now - lookbackMs).coerceAtLeast(0L), now) ?: return null
            val event = android.app.usage.UsageEvents.Event()
            var targetLastResumeTs = -1L
            var targetLastPauseOrStopTs = -1L
            var otherRealResumeTs = -1L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val p = event.packageName
                if (p.isNullOrBlank() || p == context.packageName || p == "com.android.systemui" || p.contains("systemui")) {
                    continue
                }
                when (event.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (p == targetPkg) {
                            if (event.timeStamp >= targetLastResumeTs) targetLastResumeTs = event.timeStamp
                        } else {
                            if (event.timeStamp >= otherRealResumeTs) otherRealResumeTs = event.timeStamp
                        }
                    }
                    android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
                    android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> {
                        if (p == targetPkg && event.timeStamp >= targetLastPauseOrStopTs) {
                            targetLastPauseOrStopTs = event.timeStamp
                        }
                    }
                }
            }
            if (targetLastResumeTs < 0L && targetLastPauseOrStopTs < 0L && otherRealResumeTs < 0L) {
                return null
            }
            if (otherRealResumeTs > targetLastResumeTs) return false
            if (targetLastPauseOrStopTs > targetLastResumeTs) return false
            if (targetLastResumeTs >= 0L) return true
            null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns local midnight (00:00:00.000) epoch millis for today.
     */
    fun startOfTodayMillis(): Long {
        return java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /**
     * Computes foreground app usage over either the rolling 24-hour window or fixed today (since midnight).
     */
    fun usageMillisForAirlockWindow(context: Context, rolling24h: Boolean): Map<String, Long> {
        return if (rolling24h) {
            val now = System.currentTimeMillis()
            val start = (now - com.sbf.lightspeed.system.display.AirlockSessionEngine.ROLLING_WINDOW_24H_MS).coerceAtLeast(0L)
            usageMillisSince(context, start)
        } else {
            usageMillisByPackage(context, days = 1)
        }
    }

    /**
     * Counts distinct opens of [targetPkg] over the rolling 24-hour window ending now.
     * Ignores intra-app activity transitions and transient system/carrier/SIM popups.
     */
    fun countAppOpensLast24h(context: Context, targetPkg: String): Int =
        countAppOpensForAirlockWindow(context, targetPkg, rolling24h = true)

    /**
     * Counts distinct opens of [targetPkg] over either the rolling 24-hour window
     * or fixed today (since local midnight).
     */
    fun countAppOpensForAirlockWindow(
        context: Context,
        targetPkg: String,
        rolling24h: Boolean,
        sessionMergeWindowMs: Long = LightspeedPreferences.getAirlockGracePeriodMs(context.defaultPrefs())
    ): Int {
        if (targetPkg.isBlank() || !hasUsageAccess(context)) return 0
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return 0
            val now = System.currentTimeMillis()
            val start = if (rolling24h) {
                (now - com.sbf.lightspeed.system.display.AirlockSessionEngine.ROLLING_WINDOW_24H_MS).coerceAtLeast(0L)
            } else {
                startOfTodayMillis()
            }
            val usageEvents = usm.queryEvents(start, now) ?: return 0
            val event = android.app.usage.UsageEvents.Event()
            val mapped = ArrayList<com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent>(128)
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                when (event.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                        val pkg = event.packageName ?: continue
                        mapped.add(
                            com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent(
                                packageName = pkg,
                                kind = com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent.EventKind.ACTIVITY_RESUMED,
                                timestampMs = event.timeStamp,
                                className = event.className ?: ""
                            )
                        )
                    }
                    16, // SCREEN_NON_INTERACTIVE
                    17, // KEYGUARD_SHOWN
                    26 -> { // DEVICE_SHUTDOWN
                        mapped.add(
                            com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent(
                                packageName = event.packageName ?: "",
                                kind = com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent.EventKind.SESSION_BOUNDARY,
                                timestampMs = event.timeStamp
                            )
                        )
                    }
                }
            }
            com.sbf.lightspeed.system.display.AirlockSessionEngine.countRollingOpens(
                events = mapped,
                targetPkg = targetPkg,
                windowStartMs = start,
                windowEndMs = now,
                ownPackageName = context.packageName,
                sessionMergeWindowMs = sessionMergeWindowMs
            )
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Counts distinct opens for all non-transient apps over either the rolling 24-hour window
     * or fixed today (since local midnight) in a single UsageEvents pass.
     */
    fun countAllAppOpensForAirlockWindow(
        context: Context,
        rolling24h: Boolean,
        sessionMergeWindowMs: Long = LightspeedPreferences.getAirlockGracePeriodMs(context.defaultPrefs())
    ): Map<String, Int> {
        if (!hasUsageAccess(context)) return emptyMap()
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
            val now = System.currentTimeMillis()
            val start = if (rolling24h) {
                (now - com.sbf.lightspeed.system.display.AirlockSessionEngine.ROLLING_WINDOW_24H_MS).coerceAtLeast(0L)
            } else {
                startOfTodayMillis()
            }
            val usageEvents = usm.queryEvents(start, now) ?: return emptyMap()
            val event = android.app.usage.UsageEvents.Event()
            val mapped = ArrayList<com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent>(256)
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                when (event.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                        val pkg = event.packageName ?: continue
                        mapped.add(
                            com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent(
                                packageName = pkg,
                                kind = com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent.EventKind.ACTIVITY_RESUMED,
                                timestampMs = event.timeStamp,
                                className = event.className ?: ""
                            )
                        )
                    }
                    16, // SCREEN_NON_INTERACTIVE
                    17, // KEYGUARD_SHOWN
                    26 -> { // DEVICE_SHUTDOWN
                        mapped.add(
                            com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent(
                                packageName = event.packageName ?: "",
                                kind = com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent.EventKind.SESSION_BOUNDARY,
                                timestampMs = event.timeStamp
                            )
                        )
                    }
                }
            }
            com.sbf.lightspeed.system.display.AirlockSessionEngine.countAllRollingOpens(
                events = mapped,
                windowStartMs = start,
                windowEndMs = now,
                ownPackageName = context.packageName,
                sessionMergeWindowMs = sessionMergeWindowMs
            )
        } catch (_: Throwable) {
            emptyMap()
        }
    }
}

fun hasUsageAccess(context: Context): Boolean = LightspeedUsageStats.hasUsageAccess(context)
fun usageMillisByPackage(context: Context, days: Int = 30): Map<String, Long> = LightspeedUsageStats.usageMillisByPackage(context, days)
