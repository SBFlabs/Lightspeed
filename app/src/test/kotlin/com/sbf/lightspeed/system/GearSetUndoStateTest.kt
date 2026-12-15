package com.sbf.lightspeed.system

import com.sbf.lightspeed.GearSetUndoState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GearSetUndoStateTest {
    @Test
    fun restore_reinsertsAtSameIndexAndClears() {
        val s = GearSetUndoState()
        s.arm("b", 1, false, nowMs = 1_000L)
        val list = mutableListOf("a", "c")
        assertEquals(1, s.restoreInto(list, 2_000L))
        assertEquals(listOf("a", "b", "c"), list)
        assertFalse(s.isActive(2_000L))
    }

    @Test
    fun expiresAfterFiveSeconds_andRestoreFails() {
        val s = GearSetUndoState()
        s.arm("b", 0, true, nowMs = 0L)
        assertTrue(s.isActive(4_999L))
        assertFalse(s.isActive(5_000L))
        val list = mutableListOf("a")
        assertNull(s.restoreInto(list, 6_000L))
        assertEquals(listOf("a"), list)
        assertNull(s.setId)
    }

    @Test
    fun indexClampedWhenListShrank_andDuplicateIsRefused() {
        val s = GearSetUndoState()
        s.arm("z", 9, false, 0L)
        val list = mutableListOf("a", "b")
        assertEquals(2, s.restoreInto(list, 10L))
        assertEquals(listOf("a", "b", "z"), list)

        s.arm("a", 0, false, 0L)
        assertNull(s.restoreInto(list, 10L))
    }

    @Test
    fun newDeleteReplacesPreviousUndo() {
        val s = GearSetUndoState()
        s.arm("a", 0, false, 0L)
        s.arm("b", 2, false, 100L)
        assertEquals("b", s.setId)
        assertEquals(2, s.index)
    }
}
