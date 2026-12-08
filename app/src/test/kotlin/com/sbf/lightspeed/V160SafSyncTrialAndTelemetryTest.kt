package com.sbf.lightspeed

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V160SafSyncTrialAndTelemetryTest {

    @Test
    fun safNotesSync_preservesConflictCopyOnConcurrentEdits() {
        val baseContent = "# Shopping\n- Milk"
        val baseHash = SafSyncMergeLogic.sha256Hex(baseContent)

        val localNotes = mapOf(
            "note_1.md" to SafSyncMergeLogic.NoteSnapshot("note_1.md", "# Shopping\n- Milk\n- Eggs"),
            "local_only.md" to SafSyncMergeLogic.NoteSnapshot("local_only.md", "# New Local")
        )
        val remoteNotes = mapOf(
            "note_1.md" to SafSyncMergeLogic.NoteSnapshot("note_1.md", "# Shopping\n- Milk\n- Bread"),
            "remote_only.md" to SafSyncMergeLogic.NoteSnapshot("remote_only.md", "# New Remote"),
            "deleted_locally.md" to SafSyncMergeLogic.NoteSnapshot("deleted_locally.md", "# Old")
        )
        val manifest = mapOf(
            "note_1.md" to baseHash,
            "deleted_locally.md" to SafSyncMergeLogic.sha256Hex("# Old")
        )

        val ops = SafSyncMergeLogic.planNotesSync(localNotes, remoteNotes, manifest, "ls-tab1")

        assertTrue(ops.any { it is SafSyncMergeLogic.NoteSyncOp.WriteRemote && it.fileName == "local_only.md" })
        assertTrue(ops.any { it is SafSyncMergeLogic.NoteSyncOp.WriteLocal && it.fileName == "remote_only.md" })
        assertTrue(ops.any { it is SafSyncMergeLogic.NoteSyncOp.DeleteRemote && it.fileName == "deleted_locally.md" })

        val conflict = ops.filterIsInstance<SafSyncMergeLogic.NoteSyncOp.ConflictPreserve>().firstOrNull()
        assertTrue(conflict != null)
        assertEquals("note_1.conflict-ls-tab1.md", conflict!!.conflictFileName)
        assertEquals("# Shopping\n- Milk\n- Eggs", conflict.localContent)
        assertEquals("# Shopping\n- Milk\n- Bread", conflict.remoteContent)
    }

    @Test
    fun safActionsMerge_propagatesTombstonesAndUnionsHabitDates() {
        val habitLocal = ActionItem(
            id = "h_1",
            title = "Hydrate",
            done = false,
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            completedDates = listOf("2026-12-05"),
            updatedAt = 1000L
        )
        val habitRemote = ActionItem(
            id = "h_1",
            title = "Hydrate 2L",
            done = false,
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            completedDates = listOf("2026-12-06"),
            updatedAt = 2000L
        )
        val deletedOnRemote = ActionItem(
            id = "t_del",
            title = "Old task",
            done = false,
            updatedAt = 1500L
        )

        val res = SafSyncMergeLogic.mergeActions(
            localItems = listOf(habitLocal, deletedOnRemote),
            remoteItems = listOf(habitRemote),
            localTombstones = emptyMap(),
            remoteTombstones = mapOf("t_del" to 3000L)
        )

        assertEquals(1, res.items.size)
        val mergedHabit = res.items.first()
        assertEquals("Hydrate 2L", mergedHabit.title)
        assertEquals(listOf("2026-12-05", "2026-12-06"), mergedHabit.completedDates)
        assertTrue(res.tombstones.containsKey("t_del"))
    }

    @Test
    fun infinityTrial_enforcesSevenDayWindowAndClockRollbackGuard() {
        val start = 1_700_000_000_000L
        val dayMs = 86_400_000L

        val day1 = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start + 1_000L,
            startMs = start,
            lastSeenMs = start,
            permanentlyUnlocked = false
        )
        assertTrue(day1.isActive)
        assertEquals(7, day1.remainingDaysCeil)
        assertFalse(day1.clockRollbackDetected)

        val day7Expired = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start + 7 * dayMs,
            startMs = start,
            lastSeenMs = start + 6 * dayMs,
            permanentlyUnlocked = false
        )
        assertFalse(day7Expired.isActive)
        assertTrue(day7Expired.isExpired)

        val rolledBack = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start + 1 * dayMs,
            startMs = start,
            lastSeenMs = start + 5 * dayMs,
            permanentlyUnlocked = false
        )
        assertFalse(rolledBack.isActive)
        assertTrue(rolledBack.isExpired)
        assertTrue(rolledBack.clockRollbackDetected)
    }

    @Test
    fun telemetryHud_resolvesSeparatePortraitAndLandscapeKeys() {
        val (px, py) = LightspeedPreferences.telemetryHudPosKeys(isLandscape = false)
        assertEquals(LightspeedPreferences.KEY_TELEMETRY_HUD_POS_X, px)
        assertEquals(LightspeedPreferences.KEY_TELEMETRY_HUD_POS_Y, py)

        val (lx, ly) = LightspeedPreferences.telemetryHudPosKeys(isLandscape = true)
        assertEquals(LightspeedPreferences.KEY_TELEMETRY_HUD_POS_X_LANDSCAPE, lx)
        assertEquals(LightspeedPreferences.KEY_TELEMETRY_HUD_POS_Y_LANDSCAPE, ly)
    }

    @Test
    fun safSyncScope_defaultsAndSelectiveFiltering() {
        val defaults = SafSyncMergeLogic.SyncScope()
        assertTrue(defaults.notes)
        assertTrue(defaults.actions)
        assertTrue(defaults.screenTime)
        assertFalse(defaults.configVault)
        assertEquals(
            listOf(
                SafSyncMergeLogic.SyncCategory.NOTES,
                SafSyncMergeLogic.SyncCategory.ACTIONS,
                SafSyncMergeLogic.SyncCategory.SCREEN_TIME
            ),
            defaults.enabledCategories()
        )
        assertEquals(listOf(SafSyncMergeLogic.SyncCategory.CONFIG_VAULT), defaults.disabledCategories())
        assertTrue(defaults.hasAnyEnabled())

        val vaultOnly = defaults
            .withCategory(SafSyncMergeLogic.SyncCategory.NOTES, false)
            .withCategory(SafSyncMergeLogic.SyncCategory.ACTIONS, false)
            .withCategory(SafSyncMergeLogic.SyncCategory.SCREEN_TIME, false)
            .withCategory(SafSyncMergeLogic.SyncCategory.CONFIG_VAULT, true)
        assertEquals(listOf(SafSyncMergeLogic.SyncCategory.CONFIG_VAULT), vaultOnly.enabledCategories())
        assertFalse(vaultOnly.isEnabled(SafSyncMergeLogic.SyncCategory.NOTES))
        assertTrue(vaultOnly.isEnabled(SafSyncMergeLogic.SyncCategory.CONFIG_VAULT))

        val none = vaultOnly.withCategory(SafSyncMergeLogic.SyncCategory.CONFIG_VAULT, false)
        assertFalse(none.hasAnyEnabled())
    }

    @Test
    fun safRemoteClearPlan_deletesOnlyRemoteTargetsAndNeverTouchesLocalData() {
        val notesOnly = SafSyncMergeLogic.planRemoteClear(
            categories = setOf(SafSyncMergeLogic.SyncCategory.NOTES),
            clearAll = false
        )
        assertTrue(notesOnly.deleteNotesDir)
        assertFalse(notesOnly.deleteActionsFiles)
        assertFalse(notesOnly.deleteScreenTimeFiles)
        assertFalse(notesOnly.deleteConfigVaultFile)
        assertFalse(notesOnly.deleteSyncRootDir)
        assertTrue(notesOnly.resetLocalNotesManifest)
        assertFalse(notesOnly.resetLocalActionTombstones)
        assertFalse(notesOnly.resetLocalVaultTs)
        assertFalse(notesOnly.touchesLocalUserData)

        val fullReset = SafSyncMergeLogic.planRemoteClear(
            categories = emptySet(),
            clearAll = true
        )
        assertTrue(fullReset.deleteNotesDir)
        assertTrue(fullReset.deleteActionsFiles)
        assertTrue(fullReset.deleteScreenTimeFiles)
        assertTrue(fullReset.deleteConfigVaultFile)
        assertTrue(fullReset.deleteSyncRootDir)
        assertTrue(fullReset.resetLocalNotesManifest)
        assertTrue(fullReset.resetLocalActionTombstones)
        assertTrue(fullReset.resetLocalVaultTs)
        assertFalse(fullReset.touchesLocalUserData)
    }

    @Test
    fun safDailyScreenTimeSnapshot_filtersIgnoredAndZeroEntries() {
        val snap = SafSyncMergeLogic.buildDailyScreenTimeSnapshot(
            deviceId = "ls-test1",
            dateKey = "2026-12-07",
            usageByPackage = mapOf(
                "com.example.a" to 60_000L,
                "com.example.ignored" to 500_000L,
                "com.example.zero" to 0L,
                "com.example.b" to 120_000L
            ),
            ignoredPackages = setOf("com.example.ignored"),
            updatedAtMs = 123456L
        )
        assertEquals(180_000L, snap.totalForegroundMs)
        assertEquals(listOf("com.example.b", "com.example.a"), snap.topApps.keys.toList())
        assertFalse(snap.topApps.containsKey("com.example.ignored"))
        assertFalse(snap.topApps.containsKey("com.example.zero"))
    }

    @Test
    fun safAggregateScreenTimeSnapshots_sumsAcrossDevicesAndAppliesLocalPlusGlobalIgnores() {
        val devA = SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "ls-a",
            dateKey = "2026-12-07",
            totalForegroundMs = 180_000L,
            topApps = mapOf("com.app.one" to 120_000L, "com.app.local_ignored" to 60_000L),
            updatedAtMs = 1000L,
            deviceName = "Samsung A24"
        )
        val devB = SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "ls-b",
            dateKey = "2026-12-07",
            totalForegroundMs = 240_000L,
            topApps = mapOf("com.app.one" to 90_000L, "com.app.global_ignored" to 150_000L),
            updatedAtMs = 2000L,
            deviceName = "Infinix Note"
        )
        val unionIgnored = setOf("com.app.local_ignored", "com.app.global_ignored")
        val (totalMs, mergedApps) = SafSyncMergeLogic.aggregateScreenTimeSnapshots(
            snapshots = listOf(devA, devB),
            ignoredPackages = unionIgnored
        )
        assertEquals(210_000L, totalMs)
        assertEquals(mapOf("com.app.one" to 210_000L), mergedApps)
    }

    @Test
    fun safPlanNotesSync_concurrentNewNotesAndConflictPreservation() {
        val local = mapOf(
            "local_only.md" to SafSyncMergeLogic.NoteSnapshot("local_only.md", "hello"),
            "shared.md" to SafSyncMergeLogic.NoteSnapshot("shared.md", "local edit")
        )
        val remote = mapOf(
            "remote_only.md" to SafSyncMergeLogic.NoteSnapshot("remote_only.md", "from samsung"),
            "shared.md" to SafSyncMergeLogic.NoteSnapshot("shared.md", "remote edit")
        )
        val ops = SafSyncMergeLogic.planNotesSync(local, remote, emptyMap(), "ls-infinix")
        assertTrue(ops.any { it is SafSyncMergeLogic.NoteSyncOp.WriteRemote && it.fileName == "local_only.md" })
        assertTrue(ops.any { it is SafSyncMergeLogic.NoteSyncOp.WriteLocal && it.fileName == "remote_only.md" })
        assertTrue(ops.any {
            it is SafSyncMergeLogic.NoteSyncOp.ConflictPreserve &&
                it.fileName == "shared.md" &&
                it.conflictFileName == "shared.conflict-ls-infinix.md"
        })
    }
}
