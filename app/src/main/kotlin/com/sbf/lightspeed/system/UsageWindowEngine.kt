package com.sbf.lightspeed.system

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure (Android-free) Screen Time window engine.
 *
 * Resolves a span key (rolling or fixed calendar window) into per-calendar-day slices and fills each slice from
 * the best available source: exact UsageEvents sessions (clamped to the slice), Android daily buckets, or the
 * persistent Lightspeed history ([DayHistory]). Every window is the sum of the same per-day values, so nested
 * windows are monotonic (YR >= MO >= WK >= DAY) by construction.
 */
object UsageWindowEngine {

    enum class WindowUnit { HOUR, DAY, WEEK, MONTH, YEAR }
    enum class WindowMode { ROLLING, FIXED }
    enum class EvtType { FOREGROUND, BACKGROUND, SCREEN_OFF, SHUTDOWN }
    enum class SourceKind { NONE, SYSTEM, SHIZUKU, MEMORY, MIXED }

    data class UsageWindow(val key: String, val unit: WindowUnit, val count: Int, val mode: WindowMode)
    data class UsageEvt(val pkg: String, val type: EvtType, val ts: Long, val className: String? = null)
    data class DailyBucket(val firstTs: Long, val pkg: String, val ms: Long)

    interface UsageSource {
        /** Oldest timestamp for which raw UsageEvents are retained by the system. */
        fun eventsHorizonStartMs(nowMs: Long): Long
        fun queryEvents(startMs: Long, endMs: Long): List<UsageEvt>
        fun queryDailyBuckets(startMs: Long, endMs: Long): List<DailyBucket>
    }

    interface DayHistory {
        fun get(dateKey: String): Map<String, Long>?
        fun put(dateKey: String, usage: Map<String, Long>)
    }

    data class WindowResult(
        val window: UsageWindow,
        val startMs: Long,
        val endMs: Long,
        val byPackage: Map<String, Long>,
        val source: SourceKind,
        /** Start of the earliest day slice that actually contained data (0 when none). */
        val firstDataMs: Long,
        /** True when at least one day slice could not be filled (history gap / purged edge day). */
        val partial: Boolean
    ) {
        val totalMs: Long get() = byPackage.values.sum()
    }

    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 24L * HOUR_MS
    const val EVENTS_RETENTION_MS = 7L * DAY_MS

    private val STANDARD: Map<String, UsageWindow> = listOf(
        UsageWindow("1h", WindowUnit.HOUR, 1, WindowMode.ROLLING),
        UsageWindow("3h", WindowUnit.HOUR, 3, WindowMode.ROLLING),
        UsageWindow("24h", WindowUnit.HOUR, 24, WindowMode.ROLLING),
        UsageWindow("1d", WindowUnit.DAY, 1, WindowMode.FIXED),
        UsageWindow("3d", WindowUnit.DAY, 3, WindowMode.ROLLING),
        UsageWindow("7d", WindowUnit.DAY, 7, WindowMode.ROLLING),
        UsageWindow("30d", WindowUnit.DAY, 30, WindowMode.ROLLING),
        UsageWindow("365d", WindowUnit.DAY, 365, WindowMode.ROLLING),
        UsageWindow("all", WindowUnit.DAY, 400, WindowMode.ROLLING),
        UsageWindow("cwk", WindowUnit.WEEK, 1, WindowMode.FIXED),
        UsageWindow("cmo", WindowUnit.MONTH, 1, WindowMode.FIXED),
        UsageWindow("cyr", WindowUnit.YEAR, 1, WindowMode.FIXED)
    ).associateBy { it.key }

    fun windowForKey(key: String): UsageWindow? = STANDARD[key]

    /** Resolves [window] to `[startMs, endMs]` relative to [nowMs]. */
    fun resolve(window: UsageWindow, nowMs: Long, zone: TimeZone, weekStartDay: Int = Calendar.MONDAY): Pair<Long, Long> {
        if (window.mode == WindowMode.ROLLING) {
            val span = when (window.unit) {
                WindowUnit.HOUR -> window.count * HOUR_MS
                WindowUnit.DAY -> window.count * DAY_MS
                WindowUnit.WEEK -> window.count * 7L * DAY_MS
                WindowUnit.MONTH -> window.count * 30L * DAY_MS
                WindowUnit.YEAR -> window.count * 365L * DAY_MS
            }
            return (nowMs - span).coerceAtLeast(0L) to nowMs
        }
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        when (window.unit) {
            WindowUnit.HOUR -> return (nowMs - window.count * HOUR_MS) to nowMs
            WindowUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, -(window.count - 1))
            WindowUnit.WEEK -> {
                val back = (cal.get(Calendar.DAY_OF_WEEK) - weekStartDay + 7) % 7
                cal.add(Calendar.DAY_OF_YEAR, -back - 7 * (window.count - 1))
            }
            WindowUnit.MONTH -> { cal.set(Calendar.DAY_OF_MONTH, 1); cal.add(Calendar.MONTH, -(window.count - 1)) }
            WindowUnit.YEAR -> { cal.set(Calendar.DAY_OF_YEAR, 1); cal.add(Calendar.YEAR, -(window.count - 1)) }
        }
        return cal.timeInMillis to nowMs
    }

    data class DaySlice(val dateKey: String, val dayStart: Long, val dayEnd: Long, val start: Long, val end: Long) {
        /** Slice begins at local midnight (the day value is a complete-from-midnight figure, safe to persist). */
        val fromMidnight: Boolean get() = start == dayStart
        val isFullDay: Boolean get() = start == dayStart && end == dayEnd
    }

    fun dateKey(ms: Long, zone: TimeZone): String {
        val c = Calendar.getInstance(zone).apply { timeInMillis = ms }
        return String.format(
            java.util.Locale.US, "%04d-%02d-%02d",
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun splitIntoDays(startMs: Long, endMs: Long, zone: TimeZone): List<DaySlice> {
        if (endMs <= startMs) return emptyList()
        val out = ArrayList<DaySlice>()
        val cal = Calendar.getInstance(zone).apply {
            timeInMillis = startMs
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        while (cal.timeInMillis < endMs) {
            val dayStart = cal.timeInMillis
            cal.add(Calendar.DAY_OF_YEAR, 1)
            val dayEnd = cal.timeInMillis
            out.add(DaySlice(dateKey(dayStart, zone), dayStart, dayEnd, maxOf(dayStart, startMs), minOf(dayEnd, endMs)))
        }
        return out
    }

    /**
     * Foreground time per package in `[startMs, endMs]`. Sessions are depth-counted per package (multi-activity safe),
     * closed at screen-off / shutdown, clamped to the window, and a package whose first event is a pause is
     * assumed to have been foreground since [startMs] (midnight / window-start clamping).
     */
    fun aggregateEvents(
        events: List<UsageEvt>,
        startMs: Long,
        endMs: Long,
        excludedClasses: Set<String> = emptySet(),
        excludedEventPredicate: ((String, String?) -> Boolean)? = null
    ): Map<String, Long> {
        val result = HashMap<String, Long>()
        val depth = HashMap<String, Int>()
        val openSince = HashMap<String, Long>()
        val seen = HashSet<String>()

        fun add(pkg: String, from: Long, to: Long) {
            val a = maxOf(from, startMs)
            val b = minOf(to, endMs)
            if (b > a) result[pkg] = (result[pkg] ?: 0L) + (b - a)
        }
        fun close(pkg: String, ts: Long) {
            val since = openSince.remove(pkg)
            depth.remove(pkg)
            if (since != null) add(pkg, since, ts)
        }

        for (ev in events.sortedBy { it.ts }) {
            if (ev.ts < startMs) continue
            if (ev.ts > endMs) break
            if ((ev.className != null && ev.className in excludedClasses) ||
                (excludedEventPredicate?.invoke(ev.pkg, ev.className) == true)
            ) {
                continue
            }
            when (ev.type) {
                EvtType.FOREGROUND -> {
                    seen.add(ev.pkg)
                    val d = (depth[ev.pkg] ?: 0) + 1
                    depth[ev.pkg] = d
                    if (d == 1) openSince[ev.pkg] = ev.ts
                }
                EvtType.BACKGROUND -> {
                    val d = depth[ev.pkg]
                    if (d == null) {
                        if (seen.add(ev.pkg)) add(ev.pkg, startMs, ev.ts)
                    } else if (d <= 1) {
                        close(ev.pkg, ev.ts)
                    } else {
                        depth[ev.pkg] = d - 1
                    }
                }
                EvtType.SCREEN_OFF, EvtType.SHUTDOWN -> {
                    for (pkg in openSince.keys.toList()) close(pkg, ev.ts)
                }
            }
        }
        for (pkg in openSince.keys.toList()) close(pkg, endMs)
        return result
    }

    private fun total(m: Map<String, Long>?): Long = m?.values?.sum() ?: 0L

    /** Computes all [windows] in one pass (events are queried once and day slices are memoized across windows). */
    fun compute(
        windows: List<UsageWindow>,
        nowMs: Long,
        zone: TimeZone,
        weekStartDay: Int,
        source: UsageSource,
        history: DayHistory?,
        excludedClasses: Set<String> = emptySet(),
        excludedEventPredicate: ((String, String?) -> Boolean)? = null
    ): Map<String, WindowResult> {
        if (windows.isEmpty()) return emptyMap()
        val ranges = windows.associate { it.key to resolve(it, nowMs, zone, weekStartDay) }
        val unionStart = ranges.values.minOf { it.first }
        val horizon = source.eventsHorizonStartMs(nowMs)

        val eventsStart = maxOf(unionStart, horizon)
        val allEvents: List<UsageEvt> = if (eventsStart < nowMs) {
            source.queryEvents(eventsStart, nowMs).sortedBy { it.ts }
        } else emptyList()

        var bucketsByDate: Map<String, Map<String, Long>>? = null
        fun buckets(): Map<String, Map<String, Long>> {
            bucketsByDate?.let { return it }
            val built = HashMap<String, HashMap<String, Long>>()
            val bEnd = minOf(nowMs, horizon + DAY_MS)
            if (unionStart < bEnd) {
                for (b in source.queryDailyBuckets(unionStart, bEnd)) {
                    if (b.ms <= 0L) continue
                    if (excludedEventPredicate?.invoke(b.pkg, null) == true) continue
                    val key = dateKey(b.firstTs + 2 * HOUR_MS, zone)
                    val m = built.getOrPut(key) { HashMap() }
                    m[b.pkg] = (m[b.pkg] ?: 0L) + b.ms
                }
            }
            bucketsByDate = built
            return built
        }

        data class SliceValue(val usage: Map<String, Long>, val fromSystem: Boolean, val fromMemory: Boolean, val filled: Boolean)
        val memo = HashMap<Triple<String, Long, Long>, SliceValue>()

        fun valueFor(slice: DaySlice): SliceValue = memo.getOrPut(Triple(slice.dateKey, slice.start, slice.end)) {
            val evStart = maxOf(slice.start, horizon)
            val evUsage = if (evStart < slice.end) {
                aggregateEvents(
                    allEvents.filter { it.ts in evStart..slice.end },
                    evStart,
                    slice.end,
                    excludedClasses,
                    excludedEventPredicate
                )
            } else emptyMap()
            var best: Map<String, Long> = evUsage
            var fromSystem = evUsage.isNotEmpty()
            var fromMemory = false
            val hasActivityFilter = excludedClasses.isNotEmpty() || excludedEventPredicate != null
            if (slice.isFullDay || (slice.fromMidnight && slice.end >= nowMs)) {
                val isTodayLive = slice.end >= nowMs && slice.start >= horizon
                val bucket = if (slice.start < horizon) buckets()[slice.dateKey] else null
                if (bucket != null && total(bucket) > total(best)) { best = bucket; fromSystem = true; fromMemory = false }
                val mem = if ((isTodayLive || hasActivityFilter) && fromSystem) null else history?.get(slice.dateKey)
                if (mem != null && total(mem) > total(best)) { best = mem; fromSystem = false; fromMemory = true }
                if (best.isNotEmpty() && fromSystem && !hasActivityFilter) history?.put(slice.dateKey, best)
            }
            val filled = best.isNotEmpty() || (slice.start >= horizon) || (history?.get(slice.dateKey) != null)
            SliceValue(best, fromSystem, fromMemory, filled)
        }

        val out = LinkedHashMap<String, WindowResult>()
        for (w in windows) {
            val (s, e) = ranges.getValue(w.key)
            val merged = HashMap<String, Long>()
            var sys = false
            var mem = false
            var firstData = 0L
            var partial = false
            for (slice in splitIntoDays(s, e, zone)) {
                val v = valueFor(slice)
                if (!v.filled) partial = true
                if (v.usage.isEmpty()) continue
                if (firstData == 0L) firstData = slice.start
                sys = sys || v.fromSystem
                mem = mem || v.fromMemory
                for ((pkg, ms) in v.usage) merged[pkg] = (merged[pkg] ?: 0L) + ms
            }
            val kind = when {
                sys && mem -> SourceKind.MIXED
                mem -> SourceKind.MEMORY
                sys -> SourceKind.SYSTEM
                else -> SourceKind.NONE
            }
            if (w.mode == WindowMode.ROLLING && w.unit != WindowUnit.HOUR && firstData > s + DAY_MS) partial = true
            out[w.key] = WindowResult(w, s, e, merged, kind, firstData, partial)
        }
        return out
    }
}
