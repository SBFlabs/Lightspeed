package com.sbf.lightspeed.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchDashboardWrapTest {

    @Test
    fun wrapTabIndexHandlesPositiveAndNegativePages() {
        assertEquals(0, wrapTabIndex(0))
        assertEquals(1, wrapTabIndex(1))
        assertEquals(2, wrapTabIndex(2))
        assertEquals(0, wrapTabIndex(3))
        assertEquals(2, wrapTabIndex(-1))
        assertEquals(1, wrapTabIndex(-2))
        assertEquals(0, wrapTabIndex(15_000))
        assertEquals(2, wrapTabIndex(14_999))
    }

    @Test
    fun shortestTabDeltaLoopsDirectlyBetweenNotesAndAgenda() {
        assertEquals(1, shortestTabDelta(fromTab = 2, toTab = 0))
        assertEquals(-1, shortestTabDelta(fromTab = 0, toTab = 2))
        assertEquals(1, shortestTabDelta(fromTab = 0, toTab = 1))
        assertEquals(-1, shortestTabDelta(fromTab = 2, toTab = 1))
        assertEquals(0, shortestTabDelta(fromTab = 1, toTab = 1))
    }
}
