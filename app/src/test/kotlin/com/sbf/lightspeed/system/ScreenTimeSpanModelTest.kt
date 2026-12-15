package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.ScreenTimeSpanModel.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTimeSpanModelTest {
    @Test
    fun parse_mapsAllPersistedTokens() {
        assertEquals(ScreenTimeSpanModel.Parsed(Span.DAY, false), ScreenTimeSpanModel.parse("1d"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.DAY, true), ScreenTimeSpanModel.parse("24h"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.WEEK, false), ScreenTimeSpanModel.parse("cwk"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.WEEK, true), ScreenTimeSpanModel.parse("7d"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.MONTH, false), ScreenTimeSpanModel.parse("cmo"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.MONTH, true), ScreenTimeSpanModel.parse("30d"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.YEAR, false), ScreenTimeSpanModel.parse("cyr"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.YEAR, true), ScreenTimeSpanModel.parse("365d"))
        assertEquals(ScreenTimeSpanModel.Parsed(Span.DAY, false), ScreenTimeSpanModel.parse("garbage"))
    }

    @Test
    fun cycleSpan_keepsMode() {
        assertEquals("cwk", ScreenTimeSpanModel.cycleSpan("1d"))
        assertEquals("30d", ScreenTimeSpanModel.cycleSpan("7d"))
        assertEquals("1d", ScreenTimeSpanModel.cycleSpan("cyr"))
        assertEquals("24h", ScreenTimeSpanModel.cycleSpan("365d"))
    }

    @Test
    fun toggleMode_keepsSpan() {
        assertEquals("7d", ScreenTimeSpanModel.toggleMode("cwk"))
        assertEquals("cmo", ScreenTimeSpanModel.toggleMode("30d"))
        assertEquals("cyr", ScreenTimeSpanModel.toggleMode("365d"))
    }

    @Test
    fun partialDetection_usesRollingLengthOrCalendarProgress() {
        assertTrue(ScreenTimeSpanModel.isPartial("365d", 12, 11, 345))
        assertTrue(ScreenTimeSpanModel.isPartial("30d", 12, 11, 345))
        assertFalse(ScreenTimeSpanModel.isPartial("cmo", 12, 11, 345)) // only 11 days into month
        assertTrue(ScreenTimeSpanModel.isPartial("cyr", 12, 11, 345))
        assertFalse(ScreenTimeSpanModel.isPartial("1d", 1, 11, 345))
        assertFalse(ScreenTimeSpanModel.isPartial("7d", 7, 11, 345))
    }
}
