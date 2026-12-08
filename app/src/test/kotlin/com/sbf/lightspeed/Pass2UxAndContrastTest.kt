package com.sbf.lightspeed

import com.sbf.lightspeed.search.SearchHubMode
import com.sbf.lightspeed.search.SearchHubTarget
import com.sbf.lightspeed.search.SearchNotesRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Pass2UxAndContrastTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun contrastFloor_liftsDarkMonochromeAndPreservesBrightAccent() {
        val bg = HudContrastGuard.DARK_HUD_BACKDROP_ARGB

        // Dark gray on dark HUD backdrop (monochrome wallpaper case)
        val darkGray = HudContrastGuard.packArgb(255, 48, 48, 52)
        val liftedGray = HudContrastGuard.ensureMinimumContrastArgb(darkGray, bg, 3.5)
        assertTrue(
            "Expected lifted gray contrast >= 3.5, got ${HudContrastGuard.contrastRatio(liftedGray, bg)}",
            HudContrastGuard.contrastRatio(liftedGray, bg) >= 3.5
        )
        assertEquals(255, (liftedGray ushr 24) and 0xFF)

        // Dark M3 purple keeps purple dominance (B > R > G) while meeting >= 3.5:1
        val darkPurple = HudContrastGuard.packArgb(220, 62, 34, 110)
        val liftedPurple = HudContrastGuard.ensureMinimumContrastArgb(darkPurple, bg, 3.5)
        assertTrue(HudContrastGuard.contrastRatio(liftedPurple, bg) >= 3.5)
        assertEquals(220, (liftedPurple ushr 24) and 0xFF)
        val r = (liftedPurple ushr 16) and 0xFF
        val g = (liftedPurple ushr 8) and 0xFF
        val b = liftedPurple and 0xFF
        assertTrue("Expected purple hue preserved (b=$b > r=$r > g=$g)", b > r && r > g)

        // Bright cyan already >= 3.5:1 must remain untouched
        val brightCyan = HudContrastGuard.packArgb(255, 90, 220, 255)
        assertEquals(brightCyan, HudContrastGuard.ensureMinimumContrastArgb(brightCyan, bg, 3.5))
    }

    @Test
    fun searchHubTarget_parsesAndCanonicalizesAllTargets() {
        assertTrue(SearchHubTarget.isSearchHubToken("system:search_hub"))
        assertTrue(SearchHubTarget.isSearchHubToken("search_hub"))
        assertTrue(SearchHubTarget.isSearchHubToken("system:search_hub:quick_note"))
        assertFalse(SearchHubTarget.isSearchHubToken("system:home"))

        assertEquals(SearchHubTarget.SEARCH, SearchHubTarget.fromActionToken("system:search_hub"))
        assertEquals(SearchHubTarget.SEARCH, SearchHubTarget.fromActionToken("search_hub"))
        assertEquals(SearchHubTarget.AGENDA, SearchHubTarget.fromActionToken("system:search_hub:agenda"))
        assertEquals(SearchHubTarget.TASKS, SearchHubTarget.fromActionToken("system:search_hub:tasks"))
        assertEquals(SearchHubTarget.NOTES, SearchHubTarget.fromActionToken("system:search_hub:notes"))
        assertEquals(SearchHubTarget.QUICK_NOTE, SearchHubTarget.fromActionToken("system:search_hub:quick_note"))
        assertEquals(SearchHubTarget.SEARCH, SearchHubTarget.fromActionToken("system:search_hub:unknown"))

        assertEquals("system:search_hub", SearchHubTarget.SEARCH.toActionToken())
        assertEquals("system:search_hub:agenda", SearchHubTarget.AGENDA.toActionToken())
        assertEquals("system:search_hub:quick_note", SearchHubTarget.QUICK_NOTE.toActionToken())
        assertEquals(SearchHubMode.DASHBOARD, SearchHubTarget.QUICK_NOTE.mode)
        assertEquals(2, SearchHubTarget.QUICK_NOTE.initialTab)
        assertTrue(SearchHubTarget.QUICK_NOTE.openQuickNote)
    }

    @Test
    fun notesRepo_scratchpadDraftNeverCrowdsNotesAndPromotesCleanly() {
        val repo = SearchNotesRepo(tempFolder.newFolder("notes_draft"))
        assertFalse(repo.hasDraftContent())

        repo.saveDraft("# Quick idea\nBuy coffee")
        assertTrue(repo.hasDraftContent())
        assertTrue("Scratchpad draft must not appear in regular notes", repo.listNotes("Untitled").isEmpty())

        val promoted = repo.promoteDraftToNote(nowMs = 12345L)
        assertEquals("note_12345.md", promoted)
        assertFalse(repo.hasDraftContent())
        val notes = repo.listNotes("Untitled")
        assertEquals(1, notes.size)
        assertEquals("Quick idea", notes.first().title)
        assertEquals("Buy coffee", notes.first().preview)

        // Promoting an empty draft returns null
        assertNull(repo.promoteDraftToNote(nowMs = 99999L))
    }

    @Test
    fun notesRepo_pinSoftDeleteUndoLifecycle() {
        val repo = SearchNotesRepo(tempFolder.newFolder("notes_trash"))
        repo.saveNote("note_1.md", "# Alpha\nFirst body")
        repo.saveNote("note_2.md", "# Beta\nSecond body")

        assertTrue(repo.togglePin("note_1.md"))
        val ordered = repo.listNotes("Untitled")
        assertEquals("note_1.md", ordered.first().fileName)
        assertTrue(ordered.first().isPinned)

        // Soft-delete pinned note to Trash and restore via Undo
        val undoItem = repo.softDeleteToTrash("note_1.md")
        assertNotNull(undoItem)
        assertTrue(undoItem!!.wasPinned)
        assertEquals(1, repo.listNotes("Untitled").size)
        assertEquals(1, repo.listTrash("Untitled").size)

        assertTrue(repo.restoreFromTrash(undoItem))
        val restored = repo.listNotes("Untitled")
        assertEquals(2, restored.size)
        assertEquals("note_1.md", restored.first().fileName)
        assertTrue("Undo must restore pinned state", restored.first().isPinned)
        assertTrue(repo.listTrash("Untitled").isEmpty())

        // Permanent trash empty
        repo.softDeleteToTrash("note_1.md")
        assertEquals(1, repo.listTrash("Untitled").size)
        repo.emptyTrash()
        assertTrue(repo.listTrash("Untitled").isEmpty())
    }
}
