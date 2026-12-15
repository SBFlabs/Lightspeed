package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTimeStoreTest {

    private class MemPersistence : ScreenTimeStore.Persistence {
        var text: String? = null
        var writes = 0
        override fun read() = text
        override fun write(text: String) { this.text = text; writes++ }
    }

    private fun store(p: MemPersistence, today: String = "2026-12-10", max: Int = 400) =
        ScreenTimeStore(p, max) { today }

    @Test
    fun roundTripsThroughPersistence() {
        val p = MemPersistence()
        val a = store(p)
        a.put("2026-12-01", mapOf("pkg.a" to 5_000L, "pkg.b" to 9_000L))
        assertTrue(a.flushIfNeeded(1_000L))
        val b = store(p)
        assertEquals(mapOf("pkg.a" to 5_000L, "pkg.b" to 9_000L), b.get("2026-12-01"))
        assertNull(b.get("2026-11-30"))
    }

    @Test
    fun neverReplacesALargerDayWithASmallerOne() {
        val s = store(MemPersistence())
        s.put("2026-12-01", mapOf("a" to 10_000L))
        s.put("2026-12-01", mapOf("a" to 2_000L))
        assertEquals(10_000L, s.get("2026-12-01")!!["a"])
        s.put("2026-12-01", mapOf("a" to 20_000L))
        assertEquals(20_000L, s.get("2026-12-01")!!["a"])
    }

    @Test
    fun capsHistoryAtFourHundredDays() {
        val s = store(MemPersistence(), today = "2026-12-10", max = 400)
        val oldKey = ScreenTimeStore.shiftDateKey("2026-12-10", -401)
        val keepKey = ScreenTimeStore.shiftDateKey("2026-12-10", -400)
        s.put(oldKey, mapOf("a" to 5_000L))
        s.put(keepKey, mapOf("a" to 5_000L))
        s.prune("2026-12-10")
        assertNull(s.get(oldKey))
        assertEquals(5_000L, s.get(keepKey)!!["a"])
        assertEquals(keepKey, s.earliestDateKey())
    }

    @Test
    fun todayOnlyChangesAreThrottledButHistoryFlushesImmediately() {
        val p = MemPersistence()
        val s = store(p)
        s.put("2026-12-10", mapOf("a" to 5_000L))
        assertFalse(s.flushIfNeeded(1_000L)) // lastFlush=0, now-0 < 5min
        assertTrue(s.flushIfNeeded(ScreenTimeStore.TODAY_FLUSH_INTERVAL_MS + 1))
        s.put("2026-12-09", mapOf("a" to 5_000L))
        assertTrue(s.flushIfNeeded(ScreenTimeStore.TODAY_FLUSH_INTERVAL_MS + 2))
        assertEquals(2, p.writes)
    }

    @Test
    fun ignoresCorruptLinesAndSubSecondNoise() {
        val p = MemPersistence()
        p.text = "# x\n2026-12-01\tpkg\t5000\ngarbage\n2026-12-01\tbad\tNaN\n"
        val s = store(p)
        assertEquals(mapOf("pkg" to 5_000L), s.get("2026-12-01"))
        s.put("2026-12-02", mapOf("tiny" to 10L, "ok" to 2_000L))
        assertEquals(mapOf("ok" to 2_000L), s.get("2026-12-02"))
    }

    @Test
    fun shiftDateKeyHandlesMonthAndYearBoundaries() {
        assertEquals("2026-12-31", ScreenTimeStore.shiftDateKey("2027-01-01", -1))
        assertEquals("2024-02-29", ScreenTimeStore.shiftDateKey("2024-03-01", -1))
    }
}
