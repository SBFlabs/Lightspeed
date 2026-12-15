package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.UsageWindowEngine.EvtType
import com.sbf.lightspeed.system.UsageWindowEngine.SourceKind
import com.sbf.lightspeed.system.UsageWindowEngine.UsageEvt
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageWindowEngineTest {

    private val zone = TimeZone.getTimeZone("UTC")
    private val H = UsageWindowEngine.HOUR_MS
    private val D = UsageWindowEngine.DAY_MS

    private fun ts(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        Calendar.getInstance(zone).apply { clear(); set(y, m - 1, d, h, min, 0) }.timeInMillis

    // Thursday 2026-12-10 21:00 UTC
    private val now = ts(2026, 12, 10, 21)

    private class FakeSource(
        val events: List<UsageEvt>,
        val buckets: List<UsageWindowEngine.DailyBucket> = emptyList(),
        val horizonAgeMs: Long = UsageWindowEngine.EVENTS_RETENTION_MS
    ) : UsageWindowEngine.UsageSource {
        var eventQueries = 0
        override fun eventsHorizonStartMs(nowMs: Long) = nowMs - horizonAgeMs
        override fun queryEvents(startMs: Long, endMs: Long): List<UsageEvt> {
            eventQueries++
            return events.filter { it.ts in startMs..endMs }
        }
        override fun queryDailyBuckets(startMs: Long, endMs: Long) = buckets
    }

    private class MemHistory : UsageWindowEngine.DayHistory {
        val map = HashMap<String, Map<String, Long>>()
        override fun get(dateKey: String) = map[dateKey]
        override fun put(dateKey: String, usage: Map<String, Long>) {
            val old = map[dateKey]
            if (old == null || old.values.sum() < usage.values.sum()) map[dateKey] = usage
        }
    }

    /** One 1h session of [pkg] per day at 10:00 for the [days] days before today, plus a 2h session today at 09:00. */
    private fun dailyHourEvents(pkg: String, days: Int): List<UsageEvt> {
        val out = ArrayList<UsageEvt>()
        for (i in 0..days) {
            val dayStart = ts(2026, 12, 10) - i * D
            val len = if (i == 0) 2 * H else H
            val start = dayStart + (if (i == 0) 9 else 10) * H
            out += UsageEvt(pkg, EvtType.FOREGROUND, start)
            out += UsageEvt(pkg, EvtType.BACKGROUND, start + len)
        }
        return out
    }

    private fun run(keys: List<String>, source: UsageWindowEngine.UsageSource, history: UsageWindowEngine.DayHistory? = null) =
        UsageWindowEngine.compute(
            keys.mapNotNull { UsageWindowEngine.windowForKey(it) }, now, zone, Calendar.MONDAY, source, history
        )

    @Test
    fun rollingWindowsResolveRelativeToNow() {
        val w24 = UsageWindowEngine.windowForKey("24h")!!
        val (s, e) = UsageWindowEngine.resolve(w24, now, zone)
        assertEquals(now - 24 * H, s)
        assertEquals(now, e)
        val (s7, _) = UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("7d")!!, now, zone)
        assertEquals(now - 7 * D, s7)
    }

    @Test
    fun fixedWindowsAlignToCalendarBoundaries() {
        val day = UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("1d")!!, now, zone).first
        assertEquals(ts(2026, 12, 10), day)
        // Thursday with Monday week start -> Mon 2026-12-07
        val wk = UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("cwk")!!, now, zone, Calendar.MONDAY).first
        assertEquals(ts(2026, 12, 7), wk)
        val wkSat = UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("cwk")!!, now, zone, Calendar.SATURDAY).first
        assertEquals(ts(2026, 12, 5), wkSat)
        assertEquals(ts(2026, 12, 1), UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("cmo")!!, now, zone).first)
        assertEquals(ts(2026, 1, 1), UsageWindowEngine.resolve(UsageWindowEngine.windowForKey("cyr")!!, now, zone).first)
    }

    @Test
    fun midnightClampingCreditsOpenSessionFromWindowStart() {
        // App was already foreground at midnight; first event of the day is its pause at 01:30.
        val events = listOf(UsageEvt("a", EvtType.BACKGROUND, ts(2026, 12, 10, 1, 30)))
        val m = UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now)
        assertEquals(90 * 60_000L, m["a"])
    }

    @Test
    fun sessionStillOpenIsClampedToWindowEnd() {
        val events = listOf(UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 20)))
        val m = UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now)
        assertEquals(H, m["a"])
    }

    @Test
    fun screenOffClosesOpenSessionsAndStopsCounting() {
        val events = listOf(
            UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 8)),
            UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 8, 10)), // second activity, never paused
            UsageEvt("x", EvtType.SCREEN_OFF, ts(2026, 12, 10, 9))
        )
        val m = UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now)
        assertEquals(H, m["a"])
    }

    @Test
    fun multiActivityDepthCountsOnlyOnce() {
        val events = listOf(
            UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 8)),
            UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 8, 20)),
            UsageEvt("a", EvtType.BACKGROUND, ts(2026, 12, 10, 8, 30)),
            UsageEvt("a", EvtType.BACKGROUND, ts(2026, 12, 10, 8, 45))
        )
        assertEquals(45 * 60_000L, UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now)["a"])
    }

    @Test
    fun shutdownClosesSessions() {
        val events = listOf(
            UsageEvt("a", EvtType.FOREGROUND, ts(2026, 12, 10, 8)),
            UsageEvt("", EvtType.SHUTDOWN, ts(2026, 12, 10, 8, 30))
        )
        assertEquals(30 * 60_000L, UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now)["a"])
    }

    @Test
    fun rollingWindowsAreMonotonic() {
        val source = FakeSource(dailyHourEvents("a", 6))
        val r = run(listOf("24h", "1d", "7d", "30d", "365d"), source, MemHistory())
        val day = r.getValue("1d").totalMs
        val h24 = r.getValue("24h").totalMs
        val wk = r.getValue("7d").totalMs
        val mo = r.getValue("30d").totalMs
        val yr = r.getValue("365d").totalMs
        assertTrue("YR>=MO", yr >= mo)
        assertTrue("MO>=WK", mo >= wk)
        assertTrue("WK>=DAY", wk >= day)
        assertTrue("WK>=24h", wk >= h24)
        assertEquals(2 * H, day)
    }

    @Test
    fun monotonicEvenWhenOlderDaysComeOnlyFromMemory() {
        val hist = MemHistory()
        for (i in 8..40) hist.map[UsageWindowEngine.dateKey(ts(2026, 12, 10) - i * D, zone)] = mapOf("a" to H)
        val r = run(listOf("1d", "7d", "30d", "365d"), FakeSource(dailyHourEvents("a", 6)), hist)
        assertTrue(r.getValue("365d").totalMs >= r.getValue("30d").totalMs)
        assertTrue(r.getValue("30d").totalMs >= r.getValue("7d").totalMs)
        assertTrue(r.getValue("7d").totalMs >= r.getValue("1d").totalMs)
        assertTrue(r.getValue("365d").totalMs > r.getValue("7d").totalMs)
    }

    @Test
    fun rollingSevenDayDoesNotOvershootBucketOverlap() {
        // Android daily buckets would return 8 full days for a 7d window; events path must stay within 168h.
        val source = FakeSource(dailyHourEvents("a", 8))
        val wk = run(listOf("7d"), source).getValue("7d")
        // 2h today + 1h on each of the 6 days fully inside + part of day -7 (10:00 session after now-7d = 21:00 -> excluded)
        assertTrue(wk.totalMs <= 2 * H + 7 * H)
        assertTrue(wk.totalMs >= 2 * H + 6 * H)
    }

    @Test
    fun fixedWeekCountsOnlyCurrentCalendarWeek() {
        val r = run(listOf("cwk"), FakeSource(dailyHourEvents("a", 6))).getValue("cwk")
        // Mon 7th .. Thu 10th => 3 x 1h + 2h today
        assertEquals(5 * H, r.totalMs)
    }

    @Test
    fun memoryFillsDaysAndSourceTagReflectsIt() {
        val hist = MemHistory()
        val old = UsageWindowEngine.dateKey(ts(2026, 12, 10) - 20 * D, zone)
        hist.map[old] = mapOf("a" to 3 * H)
        val r = run(listOf("30d"), FakeSource(dailyHourEvents("a", 6)), hist).getValue("30d")
        assertEquals(SourceKind.MIXED, r.source)
        assertTrue(r.totalMs >= 3 * H)
        val memOnlyHist = MemHistory().apply { map[old] = mapOf("a" to 3 * H) }
        val onlyMem = run(listOf("30d"), FakeSource(emptyList()), memOnlyHist).getValue("30d")
        assertEquals(SourceKind.MEMORY, onlyMem.source)
        assertEquals(3 * H, onlyMem.totalMs)
    }

    @Test
    fun systemOnlyIsTaggedSystemAndPersistsFullDays() {
        val hist = MemHistory()
        val r = run(listOf("7d"), FakeSource(dailyHourEvents("a", 6)), hist).getValue("7d")
        assertEquals(SourceKind.SYSTEM, r.source)
        assertTrue(hist.map.isNotEmpty())
        assertEquals(2 * H, hist.map[UsageWindowEngine.dateKey(now, zone)]!!.values.sum())
    }

    @Test
    fun dailyBucketsUsedBeyondEventHorizon() {
        val dayStart = ts(2026, 12, 10) - 10 * D
        val src = FakeSource(emptyList(), listOf(UsageWindowEngine.DailyBucket(dayStart, "b", 4 * H)))
        val r = run(listOf("30d"), src, MemHistory()).getValue("30d")
        assertEquals(4 * H, r.totalMs)
        assertEquals(SourceKind.SYSTEM, r.source)
        assertTrue(r.partial)
    }

    @Test
    fun eventsAreQueriedOnceForAllWindows() {
        val src = FakeSource(dailyHourEvents("a", 6))
        run(listOf("1d", "24h", "7d", "30d", "365d", "cwk", "cmo", "cyr"), src, MemHistory())
        assertEquals(1, src.eventQueries)
    }

    @Test
    fun granularExcludedActivityClassSkipsOnlyThatWindow() {
        val events = listOf(
            UsageEvt("com.sbf.lightspeed.nightly", EvtType.FOREGROUND, ts(2026, 12, 10, 8), "com.sbf.lightspeed.MainActivity"),
            UsageEvt("com.sbf.lightspeed.nightly", EvtType.BACKGROUND, ts(2026, 12, 10, 8, 30), "com.sbf.lightspeed.MainActivity"),
            UsageEvt("com.sbf.lightspeed.nightly", EvtType.FOREGROUND, ts(2026, 12, 10, 9), "com.sbf.lightspeed.LightspeedRefuelingActivity"),
            UsageEvt("com.sbf.lightspeed.nightly", EvtType.BACKGROUND, ts(2026, 12, 10, 10), "com.sbf.lightspeed.LightspeedRefuelingActivity")
        )
        val excluded = setOf("com.sbf.lightspeed.LightspeedRefuelingActivity")
        val m = UsageWindowEngine.aggregateEvents(events, ts(2026, 12, 10), now, excluded)
        assertEquals(30 * 60_000L, m["com.sbf.lightspeed.nightly"])
    }
}
