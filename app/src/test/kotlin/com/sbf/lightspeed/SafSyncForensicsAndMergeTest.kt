package com.sbf.lightspeed

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.system.sync.SafSyncIoHelpers
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SafSyncForensicsAndMergeTest {

    @Test
    fun classifyTreeProbe_distinguishesRevokedGrantFromColdStartTransientProviderErrors() {
        val noGrant = SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = false)
        assertTrue(noGrant is SafSyncMergeLogic.TreeAccessResult.PermissionRevoked)

        val securityEx = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            thrown = SecurityException("UID lacks read/write access")
        )
        assertTrue(securityEx is SafSyncMergeLogic.TreeAccessResult.PermissionRevoked)

        val koofrColdStartNpe = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            thrown = NullPointerException("Preferences.getBaseUrl() on a null object reference")
        )
        assertTrue(koofrColdStartNpe is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable)

        val emptyWarmupCursor = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            folderDisplayName = null,
            isDirectoryMime = false
        )
        assertTrue(emptyWarmupCursor is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable)

        val fuseTimeout = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            timedOut = true
        )
        assertTrue(fuseTimeout is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable)

        val transientIo = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            thrown = IOException("HTTP 412 Precondition Failed")
        )
        assertTrue(transientIo is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable)

        val ok = SafSyncMergeLogic.classifyTreeProbe(
            hasPersistedRwGrant = true,
            folderDisplayName = "Koofr",
            isDirectoryMime = true
        )
        assertEquals(SafSyncMergeLogic.TreeAccessResult.Accessible("Koofr"), ok)
    }

    @Test
    fun planNotesSync_repushesToEmptyRemoteWhenNoTombstoneExists_andHonorsExplicitRemoteTombstone() {
        val body = "# Field Notes\nSync test body"
        val hash = SafSyncMergeLogic.sha256Hex(body)
        val local = mapOf(
            "note_1796631733054.md" to SafSyncMergeLogic.NoteSnapshot(
                fileName = "note_1796631733054.md",
                content = body,
                lastModifiedMs = 1_000L
            )
        )
        val manifest = mapOf("note_1796631733054.md" to hash)

        // 1. Empty remote notes/ directory WITHOUT remote tombstone must re-push local note instead of deleting local
        val healOps = SafSyncMergeLogic.planNotesSync(
            localNotes = local,
            remoteNotes = emptyMap(),
            lastSyncedManifest = manifest,
            deviceTag = "ls-samsung",
            localTombstones = emptyMap(),
            remoteTombstones = emptyMap()
        )
        assertEquals(
            listOf(SafSyncMergeLogic.NoteSyncOp.WriteRemote("note_1796631733054.md", body)),
            healOps
        )

        // 2. Explicit remote tombstone newer than local modification propagates deletion cleanly
        val deleteOps = SafSyncMergeLogic.planNotesSync(
            localNotes = local,
            remoteNotes = emptyMap(),
            lastSyncedManifest = manifest,
            deviceTag = "ls-samsung",
            localTombstones = emptyMap(),
            remoteTombstones = mapOf("note_1796631733054.md" to 2_500L)
        )
        assertEquals(
            listOf(SafSyncMergeLogic.NoteSyncOp.DeleteLocal("note_1796631733054.md")),
            deleteOps
        )

        // 3. Local edit newer than remote tombstone revives and re-pushes the note
        val editedLater = mapOf(
            "note_1796631733054.md" to SafSyncMergeLogic.NoteSnapshot(
                fileName = "note_1796631733054.md",
                content = "$body\nUpdated after delete",
                lastModifiedMs = 5_000L
            )
        )
        val reviveOps = SafSyncMergeLogic.planNotesSync(
            localNotes = editedLater,
            remoteNotes = emptyMap(),
            lastSyncedManifest = manifest,
            deviceTag = "ls-samsung",
            localTombstones = emptyMap(),
            remoteTombstones = mapOf("note_1796631733054.md" to 2_500L)
        )
        assertTrue(reviveOps.single() is SafSyncMergeLogic.NoteSyncOp.WriteRemote)
    }

    @Test
    fun mergeScratchpadDraft_lwwPreservesNonBlankAgainstUninitializedDeviceAndPropagatesClear() {
        val uninitLocal = SafSyncMergeLogic.ScratchpadSnapshot(content = "", updatedAtMs = 0L, clearedAtMs = 0L)
        val populatedRemote = SafSyncMergeLogic.ScratchpadSnapshot(content = "Quick thought", updatedAtMs = 2_000L, clearedAtMs = 0L)

        val pulled = SafSyncMergeLogic.mergeScratchpadDraft(uninitLocal, populatedRemote)
        assertTrue(pulled.changedLocal)
        assertFalse(pulled.changedRemote)
        assertEquals("Quick thought", pulled.snapshot.effectiveContent)

        val clearedLocal = SafSyncMergeLogic.ScratchpadSnapshot(content = "", updatedAtMs = 2_000L, clearedAtMs = 4_000L)
        val clearedMerge = SafSyncMergeLogic.mergeScratchpadDraft(clearedLocal, populatedRemote)
        assertFalse(clearedMerge.changedLocal)
        assertTrue(clearedMerge.changedRemote)
        assertEquals("", clearedMerge.snapshot.effectiveContent)
        assertEquals(4_000L, clearedMerge.snapshot.clearedAtMs)
    }

    @Test
    fun mergeActions_deduplicatesIdenticalPreExistingHabitsAcrossDevicesAndEmitsLoserTombstone() {
        val infinixDuolingo = ActionItem(
            id = "habit_3407_1796631702873",
            title = "Do my Duolingo 💚",
            done = false,
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.ANYTIME,
            completedDates = listOf("2026-12-06"),
            reminderAtMs = 1796661000000L,
            updatedAt = 1796631702873L,
            pinned = false
        )
        val samsungDuolingo = ActionItem(
            id = "habit_1773_1796593934561",
            title = "  do my   duolingo 💚 ",
            done = false,
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.ANYTIME,
            completedDates = listOf("2026-12-07"),
            reminderAtMs = 1796661000000L,
            updatedAt = 1796593934561L,
            pinned = true
        )

        val firstPass = SafSyncMergeLogic.mergeActions(
            localItems = listOf(samsungDuolingo),
            remoteItems = listOf(infinixDuolingo),
            localTombstones = emptyMap(),
            remoteTombstones = emptyMap()
        )

        assertEquals(1, firstPass.items.size)
        val survivor = firstPass.items.single()
        assertEquals("habit_3407_1796631702873", survivor.id)
        assertEquals("Do my Duolingo 💚", survivor.title)
        assertEquals(listOf("2026-12-06", "2026-12-07"), survivor.completedDates)
        assertTrue(survivor.pinned)
        assertEquals(setOf("habit_1773_1796593934561"), firstPass.deduplicatedLoserIds)
        assertTrue((firstPass.tombstones["habit_1773_1796593934561"] ?: 0L) >= infinixDuolingo.updatedAt)

        // Second pass on the other phone still holding the loser ID converges cleanly without resurrection
        val secondPass = SafSyncMergeLogic.mergeActions(
            localItems = listOf(infinixDuolingo, samsungDuolingo),
            remoteItems = firstPass.items,
            localTombstones = emptyMap(),
            remoteTombstones = firstPass.tombstones
        )
        assertEquals(1, secondPass.items.size)
        assertEquals("habit_3407_1796631702873", secondPass.items.single().id)
        assertFalse(secondPass.changedRemote)
    }

    @Test
    fun mergeActions_neverCollapsesDistinctDatedOneTimeReminders() {
        val mayRent = ActionItem(
            id = "t_may",
            title = "Pay rent",
            recurrence = ActionRecurrenceMode.ONE_TIME,
            reminderAtMs = 1_700_000_000_000L,
            updatedAt = 1_000L
        )
        val juneRent = ActionItem(
            id = "t_june",
            title = "Pay rent",
            recurrence = ActionRecurrenceMode.ONE_TIME,
            reminderAtMs = 1_702_600_000_000L,
            updatedAt = 2_000L
        )
        val merged = SafSyncMergeLogic.mergeActions(
            localItems = listOf(mayRent),
            remoteItems = listOf(juneRent),
            localTombstones = emptyMap(),
            remoteTombstones = emptyMap()
        )
        assertEquals(2, merged.items.size)
        assertTrue(merged.deduplicatedLoserIds.isEmpty())
    }

    @Test
    fun localOnlySyncMetadataFiles_includeNotesTombstonesAndScratchpadMeta() {
        assertTrue(SafSyncIoHelpers.isLocalOnlySyncMetadataFile("saf_notes_tombstones.json"))
        assertTrue(SafSyncIoHelpers.isLocalOnlySyncMetadataFile("saf_scratchpad_meta.json"))
        assertTrue(SafSyncIoHelpers.isLocalOnlySyncMetadataFile("saf_notes_manifest.json"))
        assertTrue(SafSyncIoHelpers.isLocalOnlySyncMetadataFile("saf_actions_tombstones.json"))
        assertFalse(SafSyncIoHelpers.isLocalOnlySyncMetadataFile("search_action_items.json"))
    }

    @Test
    fun mergeSyncTriggerConfig_prefersNewerTimestampAndAvoidsPingPong() {
        val local = SafSyncMergeLogic.SyncTriggerConfig(
            appOpen = true,
            screenUnlock = false,
            onEdit = true,
            folderWatcher = true,
            updatedAtMs = 1_000L
        )
        val remoteNewer = SafSyncMergeLogic.SyncTriggerConfig(
            appOpen = true,
            screenUnlock = true,
            onEdit = false,
            folderWatcher = true,
            updatedAtMs = 2_000L
        )
        val pull = SafSyncMergeLogic.mergeSyncTriggerConfig(local, remoteNewer)
        assertTrue(pull.changedLocal)
        assertFalse(pull.changedRemote)
        assertTrue(pull.config.screenUnlock)
        assertFalse(pull.config.onEdit)

        val converged = SafSyncMergeLogic.mergeSyncTriggerConfig(pull.config, remoteNewer)
        assertFalse(converged.changedLocal)
        assertFalse(converged.changedRemote)
    }

    @Test
    fun shouldDispatchAutoPull_bypassesCooldownWhenNotificationDirtyFlagIsPending() {
        // Respects disabled trigger even when dirty
        assertFalse(
            SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = false,
                hasPendingDirty = true,
                nowMs = 100_000L,
                lastSuccessMs = 95_000L,
                lastDispatchMs = 0L,
                cooldownMs = 60_000L,
                inFlightGuardMs = 4_000L
            )
        )
        // Within cooldown & clean -> skip
        assertFalse(
            SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = true,
                hasPendingDirty = false,
                nowMs = 100_000L,
                lastSuccessMs = 90_000L,
                lastDispatchMs = 90_000L,
                cooldownMs = 60_000L,
                inFlightGuardMs = 4_000L
            )
        )
        // Within cooldown & dirty (e.g. notification Mark Done) -> dispatch once in-flight guard passes
        assertTrue(
            SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = true,
                hasPendingDirty = true,
                nowMs = 100_000L,
                lastSuccessMs = 90_000L,
                lastDispatchMs = 90_000L,
                cooldownMs = 60_000L,
                inFlightGuardMs = 4_000L
            )
        )
        // In-flight burst guard always blocks rapid double-fire
        assertFalse(
            SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = true,
                hasPendingDirty = true,
                nowMs = 100_000L,
                lastSuccessMs = 10_000L,
                lastDispatchMs = 98_000L,
                cooldownMs = 60_000L,
                inFlightGuardMs = 4_000L
            )
        )
    }

    @Test
    fun syncPassMode_coalescingAndFullPullTimestampGuard() {
        assertEquals(
            SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY,
            SafSyncMergeLogic.coalesceSyncPassMode(null, SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY)
        )
        assertEquals(
            SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY,
            SafSyncMergeLogic.coalesceSyncPassMode(
                SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY,
                SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY
            )
        )
        assertEquals(
            SafSyncMergeLogic.SyncPassMode.FULL,
            SafSyncMergeLogic.coalesceSyncPassMode(
                SafSyncMergeLogic.SyncPassMode.SCREEN_TIME_ONLY,
                SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY
            )
        )
        assertEquals(
            SafSyncMergeLogic.SyncPassMode.FULL,
            SafSyncMergeLogic.coalesceSyncPassMode(
                SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY,
                SafSyncMergeLogic.SyncPassMode.FULL
            )
        )
        assertTrue(SafSyncMergeLogic.shouldUpdateFullPullTimestamp(SafSyncMergeLogic.SyncPassMode.FULL))
        assertFalse(SafSyncMergeLogic.shouldUpdateFullPullTimestamp(SafSyncMergeLogic.SyncPassMode.SCREEN_TIME_ONLY))
        assertFalse(SafSyncMergeLogic.shouldUpdateFullPullTimestamp(SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY))
    }

    @Test
    fun shouldDismissActiveNotification_handlesCrossMidnightAndDeletedItems() {
        val dailyPill = com.sbf.lightspeed.search.ActionItem(
            id = "pill_1",
            title = "Take Pill",
            repeatDaily = true,
            recurrence = com.sbf.lightspeed.search.ActionRecurrenceMode.DAILY,
            completedDates = listOf("2026-12-30")
        )
        // Cross-midnight: fired on 2026-12-30, marked done on 2026-12-30, peer syncs on 2026-12-31
        assertTrue(
            SafSyncMergeLogic.shouldDismissActiveNotification(
                item = dailyPill,
                targetDateKey = "2026-12-30",
                postDateKey = "2026-12-30",
                todayKey = "2026-12-31"
            )
        )
        // Legacy notification without targetDateKey falls back to postDateKey
        assertTrue(
            SafSyncMergeLogic.shouldDismissActiveNotification(
                item = dailyPill,
                targetDateKey = null,
                postDateKey = "2026-12-30",
                todayKey = "2026-12-31"
            )
        )
        // Fresh reminder posted today (2026-12-31) must NOT be dismissed because only yesterday was done
        assertFalse(
            SafSyncMergeLogic.shouldDismissActiveNotification(
                item = dailyPill,
                targetDateKey = "2026-12-31",
                postDateKey = "2026-12-31",
                todayKey = "2026-12-31"
            )
        )
        // Remotely deleted item dismisses lingering notification
        assertTrue(
            SafSyncMergeLogic.shouldDismissActiveNotification(
                item = null,
                targetDateKey = "2026-12-31",
                postDateKey = "2026-12-31",
                todayKey = "2026-12-31"
            )
        )
        // Non-daily item respects done flag
        val oneTimeDone = com.sbf.lightspeed.search.ActionItem(
            id = "task_1",
            title = "Pay bill",
            done = true
        )
        assertTrue(
            SafSyncMergeLogic.shouldDismissActiveNotification(
                item = oneTimeDone,
                targetDateKey = "2026-12-31",
                postDateKey = "2026-12-31",
                todayKey = "2026-12-31"
            )
        )
    }
}
