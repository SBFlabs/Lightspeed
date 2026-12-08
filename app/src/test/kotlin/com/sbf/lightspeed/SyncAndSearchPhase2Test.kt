package com.sbf.lightspeed

import com.sbf.lightspeed.search.SearchWeatherEngine
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class SyncAndSearchPhase2Test {

    @Test
    fun notesTrash_firstPassPushAndPullAfterDeleteOps() {
        val noteName = "note_101.md"
        val body = "# Draft\nHello"
        val hash = SafSyncMergeLogic.sha256Hex(body)

        // Device A trashed note_101.md locally (absent from localNotes, present in localTombstones)
        val remoteNotesA = mapOf(noteName to SafSyncMergeLogic.NoteSnapshot(noteName, body, lastModifiedMs = 1000L))
        val opsA = SafSyncMergeLogic.planNotesSync(
            localNotes = emptyMap(),
            remoteNotes = remoteNotesA,
            lastSyncedManifest = mapOf(noteName to hash),
            deviceTag = "devA",
            localTombstones = mapOf(noteName to 2000L),
            remoteTombstones = emptyMap()
        )
        assertTrue(opsA.any { it is SafSyncMergeLogic.NoteSyncOp.DeleteRemote && it.fileName == noteName })

        // Post-op activeRemoteNames removes deleted file on the first pass so trash push triggers immediately
        val activeRemoteAfterA = remoteNotesA.keys.toMutableSet().apply {
            opsA.filterIsInstance<SafSyncMergeLogic.NoteSyncOp.DeleteRemote>().forEach { remove(it.fileName) }
        }
        assertTrue(noteName !in activeRemoteAfterA)

        // Device B still has note_101.md locally and sees remote tombstone
        val localNotesB = mapOf(noteName to SafSyncMergeLogic.NoteSnapshot(noteName, body, lastModifiedMs = 1000L))
        val opsB = SafSyncMergeLogic.planNotesSync(
            localNotes = localNotesB,
            remoteNotes = emptyMap(),
            lastSyncedManifest = mapOf(noteName to hash),
            deviceTag = "devB",
            localTombstones = emptyMap(),
            remoteTombstones = mapOf(noteName to 2000L)
        )
        assertTrue(opsB.any { it is SafSyncMergeLogic.NoteSyncOp.DeleteLocal && it.fileName == noteName })

        // Post-op activeLocalNames removes deleted file on the first pass so trash pull triggers immediately
        val activeLocalAfterB = localNotesB.keys.toMutableSet().apply {
            opsB.filterIsInstance<SafSyncMergeLogic.NoteSyncOp.DeleteLocal>().forEach { remove(it.fileName) }
        }
        assertTrue(noteName !in activeLocalAfterB)
    }

    @Test
    fun screenTime_multiSpanAggregationUsesMatchingSpan() {
        val localSnap = SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "local",
            dateKey = "2026-12-07",
            totalForegroundMs = 1_000L,
            topApps = mapOf("com.a" to 1_000L),
            updatedAtMs = 100L,
            spans = mapOf(
                "1d" to SafSyncMergeLogic.ScreenTimeSpanBucket(1_000L, mapOf("com.a" to 1_000L)),
                "7d" to SafSyncMergeLogic.ScreenTimeSpanBucket(7_000L, mapOf("com.a" to 7_000L)),
                "30d" to SafSyncMergeLogic.ScreenTimeSpanBucket(30_000L, mapOf("com.a" to 30_000L)),
                "365d" to SafSyncMergeLogic.ScreenTimeSpanBucket(365_000L, mapOf("com.a" to 365_000L))
            )
        )
        val remoteSnap = SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "remote",
            dateKey = "2026-12-07",
            totalForegroundMs = 500L,
            topApps = mapOf("com.a" to 500L),
            updatedAtMs = 100L,
            spans = mapOf(
                "1d" to SafSyncMergeLogic.ScreenTimeSpanBucket(500L, mapOf("com.a" to 500L)),
                "7d" to SafSyncMergeLogic.ScreenTimeSpanBucket(3_500L, mapOf("com.a" to 3_500L)),
                "30d" to SafSyncMergeLogic.ScreenTimeSpanBucket(15_000L, mapOf("com.a" to 15_000L)),
                "365d" to SafSyncMergeLogic.ScreenTimeSpanBucket(100_000L, mapOf("com.a" to 100_000L))
            )
        )

        val (total7d, apps7d) = SafSyncMergeLogic.aggregateScreenTimeSnapshots(
            snapshots = listOf(localSnap, remoteSnap),
            ignoredPackages = emptySet(),
            spanKey = "7d"
        )
        assertEquals(10_500L, total7d)
        assertEquals(10_500L, apps7d["com.a"])

        val (total30d, _) = SafSyncMergeLogic.aggregateScreenTimeSnapshots(
            snapshots = listOf(localSnap, remoteSnap),
            ignoredPackages = emptySet(),
            spanKey = "30d"
        )
        assertEquals(45_000L, total30d)

        val (total365d, _) = SafSyncMergeLogic.aggregateScreenTimeSnapshots(
            snapshots = listOf(localSnap, remoteSnap),
            ignoredPackages = emptySet(),
            spanKey = "365d"
        )
        assertEquals(465_000L, total365d)
    }

    @Test
    fun secondaryCalendar_offIsEmptyAndIcuSystemsFormat() {
        val date = LocalDate.of(2026, 12, 7)
        assertEquals("", SearchWeatherEngine.formatSecondaryCalendar(date, "off", Locale.US))

        SearchWeatherEngine.SecondaryCalendarSystem.entries
            .filter { it != SearchWeatherEngine.SecondaryCalendarSystem.OFF }
            .forEach { sys ->
                val formatted = SearchWeatherEngine.formatSecondaryCalendar(date, sys.prefValue, Locale.US)
                assertTrue("Expected non-blank label for ${sys.prefValue}", formatted.isNotBlank())
            }
    }
}
