package com.sbf.lightspeed.system

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.sbf.lightspeed.system.UsageWindowEngine.EvtType
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * Android adapter for [UsageWindowEngine]: reads UsageEvents / daily buckets from the system and backs the
 * persistent [ScreenTimeStore] in `filesDir` (survives app updates; never part of Config Vault).
 */
object LightspeedUsageWindows {

    @Volatile private var store: ScreenTimeStore? = null

    private fun todayKey(): String = UsageWindowEngine.dateKey(System.currentTimeMillis(), TimeZone.getDefault())

    fun store(context: Context): ScreenTimeStore {
        store?.let { return it }
        synchronized(this) {
            store?.let { return it }
            val file = File(context.applicationContext.filesDir, "screen_time_history_v1.tsv")
            val s = ScreenTimeStore(
                persistence = object : ScreenTimeStore.Persistence {
                    override fun read(): String? = if (file.exists()) file.readText() else null
                    override fun write(text: String) {
                        val tmp = File(file.parentFile, file.name + ".tmp")
                        tmp.writeText(text)
                        if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
                    }
                },
                todayProvider = ::todayKey
            )
            store = s
            return s
        }
    }

    private class AndroidSource(private val usm: UsageStatsManager) : UsageWindowEngine.UsageSource {
        override fun eventsHorizonStartMs(nowMs: Long): Long = nowMs - UsageWindowEngine.EVENTS_RETENTION_MS

        override fun queryEvents(startMs: Long, endMs: Long): List<UsageWindowEngine.UsageEvt> {
            val out = ArrayList<UsageWindowEngine.UsageEvt>()
            val events = usm.queryEvents(startMs, endMs) ?: return out
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val type = when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> EvtType.FOREGROUND
                    UsageEvents.Event.ACTIVITY_PAUSED -> EvtType.BACKGROUND
                    16 -> EvtType.SCREEN_OFF // SCREEN_NON_INTERACTIVE
                    26 -> EvtType.SHUTDOWN // DEVICE_SHUTDOWN
                    else -> continue
                }
                out.add(UsageWindowEngine.UsageEvt(e.packageName ?: "", type, e.timeStamp, e.className))
            }
            return out
        }

        override fun queryDailyBuckets(startMs: Long, endMs: Long): List<UsageWindowEngine.DailyBucket> {
            val list = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs) ?: return emptyList()
            return list.mapNotNull {
                val p = it.packageName ?: return@mapNotNull null
                UsageWindowEngine.DailyBucket(it.firstTimeStamp, p, it.totalTimeInForeground)
            }
        }
    }

    internal fun weekStartDay(context: Context): Int =
        when (LightspeedCruiseHudPodsWeek.mode(context)) {
            LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE -> Calendar.getInstance().firstDayOfWeek
            LightspeedPreferences.WEEK_CYCLE_SUNDAY -> Calendar.SUNDAY
            LightspeedPreferences.WEEK_CYCLE_MONDAY -> Calendar.MONDAY
            LightspeedPreferences.WEEK_CYCLE_SATURDAY -> Calendar.SATURDAY
            else -> Calendar.getInstance().firstDayOfWeek
        }

    /** Computes the given span keys (see [UsageWindowEngine.windowForKey]) in a single pass. */
    fun computeMany(context: Context, spanKeys: Collection<String>): Map<String, UsageWindowEngine.WindowResult> {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()
            val windows = spanKeys.distinct().mapNotNull { UsageWindowEngine.windowForKey(it) }
            val now = System.currentTimeMillis()
            val s = store(context)
            val prefs = context.defaultPrefs()
            val excludedClasses = ScreenTimeExclusions.excludedActivityClasses(context, prefs)
            val excludedPredicate = ScreenTimeExclusions.excludedEventPredicate(prefs)
            val res = UsageWindowEngine.compute(
                windows = windows,
                nowMs = now,
                zone = TimeZone.getDefault(),
                weekStartDay = weekStartDay(context),
                source = AndroidSource(usm),
                history = s,
                excludedClasses = excludedClasses,
                excludedEventPredicate = excludedPredicate
            )
            s.prune(todayKey())
            s.flushIfNeeded(now)
            res
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun compute(context: Context, spanKey: String): UsageWindowEngine.WindowResult? =
        computeMany(context, listOf(spanKey))[spanKey]
}

/** Reads the persisted week-cycle mode without depending on the HUD pods object. */
internal object LightspeedCruiseHudPodsWeek {
    fun mode(context: Context): String =
        context.defaultPrefs().getString(
            LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE,
            LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE
        ) ?: LightspeedPreferences.WEEK_CYCLE_FOLLOW_DEVICE
}
