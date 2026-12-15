package com.sbf.lightspeed.system

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.search.SearchReminderReceiver
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuAndReminderSyncTest {

    @Test
    fun shizukuGate_autoUsesGrantedShizukuUnlessExplicitlyDisabled() {
        assertTrue(
            ShizukuGate.resolveShizukuUsable(
                explicitlyDisabled = false,
                binderAlive = true,
                permissionGranted = true
            )
        )
        assertFalse(
            ShizukuGate.resolveShizukuUsable(
                explicitlyDisabled = true,
                binderAlive = true,
                permissionGranted = true
            )
        )
        assertTrue(
            ShizukuGate.shouldAutoPromoteMode(
                currentMode = ShizukuGate.MODE_ACCESSIBILITY_ONLY,
                explicitlyDisabled = false,
                granted = true
            )
        )
        assertFalse(
            ShizukuGate.shouldAutoPromoteMode(
                currentMode = ShizukuGate.MODE_ACCESSIBILITY_ONLY,
                explicitlyDisabled = true,
                granted = true
            )
        )
    }

    @Test
    fun reminderSync_skipsCompletedOrDeletedAndMarksDoneCleanly() {
        val today = "2026-12-12"
        val pendingHabit = ActionItem(
            id = "habit_water",
            title = "Drink water",
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.MORNING,
            completedDates = emptyList(),
            updatedAt = 100L
        )
        assertTrue(SearchReminderReceiver.shouldPostReminderNotification(pendingHabit, pendingHabit.id, today))
        assertFalse(SearchReminderReceiver.shouldPostReminderNotification(null, "deleted_id", today))

        val (updated, changed) = SearchReminderReceiver.markActionItemDone(
            items = listOf(pendingHabit),
            itemId = pendingHabit.id,
            todayKey = today,
            nowMs = 500L
        )
        assertTrue(changed)
        assertTrue(updated.single().isDoneToday(today))
        assertEquals(500L, updated.single().updatedAt)
        assertFalse(SearchReminderReceiver.shouldPostReminderNotification(updated.single(), pendingHabit.id, today))
    }

    @Test
    fun reminderSync_notificationIdsToCancelIncludesPhaseAndItemHash() {
        val ids = SearchReminderReceiver.notificationIdsToCancel(
            itemId = "habit_stretch",
            isDaily = true,
            dayPhase = HabitDayPhase.NIGHT
        )
        assertTrue(ids.contains(SearchReminderReceiver.notificationIdFor("habit_stretch", true, HabitDayPhase.NIGHT)))
        assertTrue(ids.contains("habit_stretch".hashCode()))
    }

    @Test
    fun safSync_actionsNeedingNotificationDismissalDetectsRemoteCompletion() {
        val today = "2026-12-12"
        val localPill = ActionItem(
            id = "habit_pill",
            title = "Take pill",
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.MORNING,
            completedDates = emptyList(),
            updatedAt = 100L
        )
        val localAlreadyDone = ActionItem(
            id = "habit_done",
            title = "Already done",
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            completedDates = listOf(today),
            updatedAt = 100L
        )
        val localTask = ActionItem(
            id = "task_1",
            title = "Pay bill",
            done = false,
            updatedAt = 100L
        )
        val remotePill = localPill.copy(completedDates = listOf(today), updatedAt = 200L)
        val remoteTask = localTask.copy(done = true, updatedAt = 200L)

        val merged = SafSyncMergeLogic.mergeActions(
            localItems = listOf(localPill, localAlreadyDone, localTask),
            remoteItems = listOf(remotePill, localAlreadyDone, remoteTask),
            localTombstones = emptyMap(),
            remoteTombstones = emptyMap()
        )
        assertTrue(merged.changedLocal)

        val toDismiss = SafSyncMergeLogic.actionsNeedingNotificationDismissal(
            previousLocalItems = listOf(localPill, localAlreadyDone, localTask),
            mergedItems = merged.items,
            todayKey = today
        ).map { it.id }.toSet()

        assertEquals(setOf("habit_pill", "task_1"), toDismiss)
    }
}
