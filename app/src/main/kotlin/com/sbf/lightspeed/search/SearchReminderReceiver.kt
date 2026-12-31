package com.sbf.lightspeed.search

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Local AlarmManager reminder receiver for Search Hub Actions.
 * Uses fixed notification IDs per day-phase window so habit reminders replace rather than stack,
 * auto-reschedules Daily/Weekly/Monthly/Yearly items after firing (with month-end & leap-day clamping),
 * and re-arms active reminders on boot.
 */
class SearchReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext ?: context
        val pending = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                dispatchReceiveAsync(appCtx, intent)
            } catch (e: Exception) {
                logSwallowed("SearchReminderReceiver", "onReceive", e)
            } finally {
                try { pending.finish() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun dispatchReceiveAsync(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            rearmAll(context)
            return
        }
        if (action == ACTION_MARK_DONE) {
            handleMarkDoneAction(context, intent)
            return
        }

        val title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: return
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val isDaily = intent.getBooleanExtra(EXTRA_IS_DAILY, false)
        val recurrence = intent.getStringExtra(EXTRA_RECURRENCE)
            ?.let { ActionRecurrenceMode.fromWire(it) }
            ?: if (isDaily) ActionRecurrenceMode.DAILY else ActionRecurrenceMode.ONE_TIME
        val dayPhase = HabitDayPhase.fromWire(intent.getStringExtra(EXTRA_DAY_PHASE))
        val triggerAtMs = intent.getLongExtra(EXTRA_TRIGGER_MS, System.currentTimeMillis())
        val id = intent.getIntExtra(
            EXTRA_NOTIF_ID,
            notificationIdFor(itemId, recurrence == ActionRecurrenceMode.DAILY, dayPhase)
        )

        val targetDateKey = resolveTargetDateKey(
            triggerAtMs = triggerAtMs,
            ritualsMode = false,
            wakeMinutesFromMidnight = 0
        )
        val storedItem = if (itemId.isNotBlank()) {
            ActionItemStore.load(context).firstOrNull { it.id == itemId }
        } else null
        val shouldSkipPost = !shouldPostReminderNotification(storedItem, itemId, targetDateKey)

        if (!shouldSkipPost && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        ) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm != null) {
                val behavior = HabitNotifBehavior.fromWire(storedItem?.notifBehavior)
                val channelId = HabitNotificationChannels.ensureChannel(nm, behavior)
                val smallIconRes = HabitNotifIcon.fromWire(storedItem?.notifIcon).drawableRes
                val accentArgb = HabitNotifAccent.fromWire(storedItem?.notifAccent).toArgbOrNull()
                val customBody = storedItem?.notifCustomText?.trim().orEmpty()
                val contentTitle = if (customBody.isNotBlank()) title else lsString(R.string.search_task_reminder_notif_title)
                val contentText = if (customBody.isNotBlank()) customBody else title

                val builder = NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(smallIconRes)
                    .setContentTitle(contentTitle)
                    .setContentText(contentText)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .addExtras(
                        android.os.Bundle().apply {
                            putString(EXTRA_TARGET_DATE, targetDateKey)
                        }
                    )
                if (accentArgb != null) {
                    builder.setColor(accentArgb)
                }
                if (behavior == HabitNotifBehavior.HEADS_UP) {
                    builder.setPriority(NotificationCompat.PRIORITY_HIGH)
                } else if (behavior == HabitNotifBehavior.SILENT) {
                    builder.setPriority(NotificationCompat.PRIORITY_LOW)
                }
                if (itemId.isNotBlank()) {
                    val donePi = markDonePendingIntent(
                        context = context,
                        itemId = itemId,
                        isDaily = (recurrence == ActionRecurrenceMode.DAILY),
                        dayPhase = dayPhase,
                        recurrence = recurrence,
                        notifId = id,
                        targetDateKey = targetDateKey
                    )
                    builder.addAction(
                        android.R.drawable.checkbox_on_background,
                        lsString(R.string.search_task_notif_mark_done).ifBlank { "Mark Done" },
                        donePi
                    )
                }
                val tag = itemId.ifBlank { null }
                nm.notify(tag, id, builder.build())
            }
        }

        if (recurrence != ActionRecurrenceMode.ONE_TIME && itemId.isNotBlank()) {
            rescheduleRecurringAfterFire(context, itemId, triggerAtMs)
        }
    }

    private suspend fun handleMarkDoneAction(context: Context, intent: Intent) {
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val isDaily = intent.getBooleanExtra(EXTRA_IS_DAILY, false)
        val dayPhase = HabitDayPhase.fromWire(intent.getStringExtra(EXTRA_DAY_PHASE))
        if (itemId.isBlank()) return
        val appCtx = context.applicationContext ?: context
        val nowMs = System.currentTimeMillis()
        val targetDateKey = resolveMarkDoneDateKey(
            intentDateKey = intent.getStringExtra(EXTRA_TARGET_DATE),
            fallbackDate = java.time.LocalDate.now()
        )
        val hadPriorDirty = appCtx.defaultPrefs().getBoolean(
            com.sbf.lightspeed.system.LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY,
            false
        )
        val items = ActionItemStore.load(appCtx)
        val (updated, changed) = markActionItemDone(items, itemId, targetDateKey, nowMs)
        if (changed) {
            // Save directly without spawning a competing 1500ms full-sync debounce; we await a fast
            // Actions-only push inside goAsync() below before the BroadcastReceiver exits.
            ActionItemStore.saveWithoutTombstoneDiff(appCtx, updated)
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.markPendingDirtySync(appCtx)
        }
        dismissNotification(appCtx, itemId, isDaily, dayPhase)
        if (changed) {
            val pushed = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.pushActionsNow(
                context = appCtx,
                timeoutMs = 7_500L
            )
            if (pushed && !hadPriorDirty) {
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.clearPendingDirtySync(appCtx)
            } else if (!pushed) {
                // Keep pending-dirty set so Screen Unlock / next open flushes it, plus schedule a retry
                // in case the process remains alive after Doze or transient SAF provider contention.
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(
                    context = appCtx,
                    delayMs = 2_000L,
                    bypassOnEditGate = true
                )
            }
        }
    }

    private fun rescheduleRecurringAfterFire(context: Context, itemId: String, previousTriggerMs: Long) {
        val nowMs = System.currentTimeMillis()
        val items = ActionItemStore.load(context)
        val target = items.firstOrNull {
            it.id == itemId && it.effectiveRecurrence() != ActionRecurrenceMode.ONE_TIME
        } ?: return
        val mode = target.effectiveRecurrence()
        val nextMs = nextOccurrenceMs(
            mode = mode,
            triggerAtMs = previousTriggerMs,
            nowMs = nowMs,
            anchorMonth = target.anchorMonth,
            anchorDayOfMonth = target.anchorDayOfMonth
        ) ?: return
        // Advance local reminder timestamp without bumping updatedAt or triggering remote sync
        // so peer devices' automatic alarm firing never overwrites a user's cross-device Mark Done.
        val updated = items.map {
            if (it.id == itemId) it.copy(reminderAtMs = nextMs) else it
        }
        ActionItemStore.saveWithoutTombstoneDiff(context, updated)
        schedule(
            context = context,
            itemId = target.id,
            title = target.title,
            triggerAtMs = nextMs,
            isDaily = (mode == ActionRecurrenceMode.DAILY),
            dayPhase = target.dayPhase,
            recurrence = mode,
            anchorMonth = target.anchorMonth,
            anchorDayOfMonth = target.anchorDayOfMonth
        )
    }

    companion object {
        private const val CHANNEL_ID = "search_hub_reminders"
        const val ACTION_MARK_DONE = "com.sbf.lightspeed.search.ACTION_MARK_REMINDER_DONE"
        private const val EXTRA_TITLE = "task_title"
        private const val EXTRA_NOTIF_ID = "notif_id"
        private const val EXTRA_ITEM_ID = "item_id"
        private const val EXTRA_IS_DAILY = "is_daily"
        private const val EXTRA_RECURRENCE = "recurrence"
        private const val EXTRA_ANCHOR_MONTH = "anchor_month"
        private const val EXTRA_ANCHOR_DOM = "anchor_dom"
        private const val EXTRA_DAY_PHASE = "day_phase"
        private const val EXTRA_TRIGGER_MS = "trigger_ms"
        const val EXTRA_TARGET_DATE = "target_date"

        private const val NOTIF_ID_MORNING = 4101
        private const val NOTIF_ID_AFTERNOON = 4102
        private const val NOTIF_ID_NIGHT = 4103
        private const val NOTIF_ID_ANYTIME = 4104

        /** Fixed notification ID per day-phase window for daily habits; item hash for other items. */
        fun notificationIdFor(itemId: String, isDaily: Boolean, dayPhase: HabitDayPhase): Int {
            if (!isDaily) return itemId.hashCode()
            return when (dayPhase) {
                HabitDayPhase.MORNING -> NOTIF_ID_MORNING
                HabitDayPhase.AFTERNOON -> NOTIF_ID_AFTERNOON
                HabitDayPhase.NIGHT -> NOTIF_ID_NIGHT
                HabitDayPhase.ANYTIME -> NOTIF_ID_ANYTIME
            }
        }

        /** Advances [triggerAtMs] in whole local calendar days until strictly after [nowMs]. */
        fun nextDailyTriggerMs(
            triggerAtMs: Long,
            nowMs: Long,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): Long = nextOccurrenceMs(ActionRecurrenceMode.DAILY, triggerAtMs, nowMs, zoneId = zoneId) ?: triggerAtMs

        /**
         * Pure JVM next-occurrence calculator for Daily, Weekly, Monthly, and Yearly reminders.
         * Handles month-end clamping (e.g. Jan 31 -> Feb 28/29 -> Mar 31) and leap-day clamping
         * (e.g. Feb 29 -> Feb 28 in non-leap years -> Feb 29 in leap years) cleanly.
         */
        fun nextOccurrenceMs(
            mode: ActionRecurrenceMode,
            triggerAtMs: Long,
            nowMs: Long,
            anchorMonth: Int? = null,
            anchorDayOfMonth: Int? = null,
            zoneId: ZoneId = ZoneId.systemDefault()
        ): Long? {
            if (mode == ActionRecurrenceMode.ONE_TIME) return null
            val baseZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(triggerAtMs), zoneId)
            val nowZdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zoneId)
            val resultZdt = when (mode) {
                ActionRecurrenceMode.ONE_TIME -> return null
                ActionRecurrenceMode.DAILY -> {
                    var zdt = baseZdt
                    if (!zdt.isAfter(nowZdt)) {
                        val daysDiff = java.time.temporal.ChronoUnit.DAYS
                            .between(zdt.toLocalDate(), nowZdt.toLocalDate())
                            .coerceAtLeast(0L)
                        zdt = zdt.plusDays(daysDiff)
                        while (!zdt.isAfter(nowZdt)) {
                            zdt = zdt.plusDays(1)
                        }
                    }
                    zdt
                }
                ActionRecurrenceMode.WEEKLY -> {
                    var zdt = baseZdt
                    if (!zdt.isAfter(nowZdt)) {
                        val weeksDiff = java.time.temporal.ChronoUnit.WEEKS
                            .between(zdt.toLocalDate(), nowZdt.toLocalDate())
                            .coerceAtLeast(0L)
                        zdt = zdt.plusWeeks(weeksDiff)
                        while (!zdt.isAfter(nowZdt)) {
                            zdt = zdt.plusWeeks(1)
                        }
                    }
                    zdt
                }
                ActionRecurrenceMode.MONTHLY -> {
                    val targetDom = (anchorDayOfMonth ?: baseZdt.dayOfMonth).coerceIn(1, 31)
                    var ym = YearMonth.from(baseZdt)
                    var candidate = baseZdt.withDayOfMonth(targetDom.coerceAtMost(ym.lengthOfMonth()))
                    while (!candidate.isAfter(nowZdt)) {
                        ym = ym.plusMonths(1)
                        val clampedDom = targetDom.coerceAtMost(ym.lengthOfMonth())
                        candidate = ZonedDateTime.of(
                            ym.atDay(clampedDom),
                            baseZdt.toLocalTime(),
                            zoneId
                        )
                    }
                    candidate
                }
                ActionRecurrenceMode.YEARLY -> {
                    val targetMonth = (anchorMonth ?: baseZdt.monthValue).coerceIn(1, 12)
                    val targetDom = (anchorDayOfMonth ?: baseZdt.dayOfMonth).coerceIn(1, 31)
                    var year = baseZdt.year
                    var ym = YearMonth.of(year, targetMonth)
                    var candidate = ZonedDateTime.of(
                        ym.atDay(targetDom.coerceAtMost(ym.lengthOfMonth())),
                        baseZdt.toLocalTime(),
                        zoneId
                    )
                    while (!candidate.isAfter(nowZdt)) {
                        year += 1
                        ym = YearMonth.of(year, targetMonth)
                        candidate = ZonedDateTime.of(
                            ym.atDay(targetDom.coerceAtMost(ym.lengthOfMonth())),
                            baseZdt.toLocalTime(),
                            zoneId
                        )
                    }
                    candidate
                }
            }
            return resultZdt.toInstant().toEpochMilli()
        }

        fun schedule(
            context: Context,
            itemId: String,
            title: String,
            triggerAtMs: Long,
            isDaily: Boolean = false,
            dayPhase: HabitDayPhase = HabitDayPhase.ANYTIME,
            recurrence: ActionRecurrenceMode = if (isDaily) ActionRecurrenceMode.DAILY else ActionRecurrenceMode.ONE_TIME,
            anchorMonth: Int? = null,
            anchorDayOfMonth: Int? = null
        ) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = pendingIntent(
                context = context,
                itemId = itemId,
                title = title,
                triggerAtMs = triggerAtMs,
                isDaily = (recurrence == ActionRecurrenceMode.DAILY),
                dayPhase = dayPhase,
                recurrence = recurrence,
                anchorMonth = anchorMonth,
                anchorDayOfMonth = anchorDayOfMonth
            )
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                }
            } catch (e: Exception) {
                logSwallowed("SearchReminderReceiver", "schedule", e)
            }
        }

        fun cancel(context: Context, itemId: String) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.cancel(pendingIntent(context, itemId, "", 0L, isDaily = false, dayPhase = HabitDayPhase.ANYTIME))
            dismissNotification(context, itemId)
        }

        /**
         * Cancels any active reminder notification for [itemId] (keyed by tag [itemId]) across
         * all day-phase and per-item notification IDs without affecting other habits.
         */
        fun dismissNotification(
            context: Context,
            itemId: String,
            isDaily: Boolean = false,
            dayPhase: HabitDayPhase = HabitDayPhase.ANYTIME
        ) {
            if (itemId.isBlank()) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            for (nid in notificationIdsToCancel(itemId, isDaily, dayPhase)) {
                nm.cancel(itemId, nid)
            }
        }

        /** Pure JVM helper returning all candidate notification IDs to cancel for [itemId]. */
        fun notificationIdsToCancel(
            itemId: String,
            isDaily: Boolean = false,
            dayPhase: HabitDayPhase = HabitDayPhase.ANYTIME
        ): List<Int> = linkedSetOf(
            notificationIdFor(itemId, isDaily, dayPhase),
            itemId.hashCode(),
            NOTIF_ID_MORNING,
            NOTIF_ID_AFTERNOON,
            NOTIF_ID_NIGHT,
            NOTIF_ID_ANYTIME
        ).toList()

        /** Pure JVM helper deciding whether a fired reminder should post a notification. */
        fun shouldPostReminderNotification(
            item: ActionItem?,
            itemId: String,
            todayKey: String
        ): Boolean {
            if (itemId.isNotBlank() && item == null) return false
            if (item != null && item.isDoneToday(todayKey)) return false
            return true
        }

        /** Pure JVM helper marking [itemId] completed (todayKey for daily habits, done=true otherwise). */
        fun markActionItemDone(
            items: List<ActionItem>,
            itemId: String,
            todayKey: String,
            nowMs: Long
        ): Pair<List<ActionItem>, Boolean> {
            var changed = false
            val updated = items.map { item ->
                if (item.id != itemId) item
                else {
                    changed = true
                    if (item.effectiveRecurrence() == ActionRecurrenceMode.DAILY) {
                        val nextDates = (item.completedDates + todayKey).distinct()
                        item.copy(completedDates = nextDates, updatedAt = nowMs)
                    } else {
                        item.copy(done = true, updatedAt = nowMs)
                    }
                }
            }
            return updated to changed
        }

        /**
         * Resolves the ISO-8601 local date (`yyyy-MM-dd`) a fired reminder belongs to based on its
         * scheduled [triggerAtMs] (falling back to [fallbackDate] if unset), so notifications delayed
         * or tapped after midnight always remain bound to their intended habit date.
         */
        fun resolveTargetDateKey(
            triggerAtMs: Long,
            zoneId: ZoneId = ZoneId.systemDefault(),
            fallbackDate: java.time.LocalDate = java.time.LocalDate.now(zoneId),
            ritualsMode: Boolean = false,
            wakeMinutesFromMidnight: Int = 0
        ): String {
            if (triggerAtMs <= 0L) return fallbackDate.toString()
            return RitualCircadianClock.resolveDateKey(
                instantMs = triggerAtMs,
                ritualsMode = ritualsMode,
                wakeMinutesFromMidnight = wakeMinutesFromMidnight,
                zoneId = zoneId
            )
        }

        /**
         * Resolves the target date key from a notification action's [EXTRA_TARGET_DATE] extra,
         * preserving the date stamped when the notification was posted even if tapped after midnight.
         */
        fun resolveMarkDoneDateKey(
            intentDateKey: String?,
            fallbackDate: java.time.LocalDate = java.time.LocalDate.now()
        ): String {
            val trimmed = intentDateKey?.trim().orEmpty()
            if (trimmed.isNotEmpty()) {
                try {
                    return java.time.LocalDate.parse(trimmed).toString()
                } catch (_: Exception) {
                }
            }
            return fallbackDate.toString()
        }

        private fun markDonePendingIntent(
            context: Context,
            itemId: String,
            isDaily: Boolean,
            dayPhase: HabitDayPhase,
            recurrence: ActionRecurrenceMode,
            notifId: Int,
            targetDateKey: String
        ): PendingIntent {
            val intent = Intent(context, SearchReminderReceiver::class.java)
                .setAction(ACTION_MARK_DONE)
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_IS_DAILY, isDaily)
                .putExtra(EXTRA_RECURRENCE, recurrence.wire)
                .putExtra(EXTRA_DAY_PHASE, dayPhase.wire)
                .putExtra(EXTRA_NOTIF_ID, notifId)
                .putExtra(EXTRA_TARGET_DATE, targetDateKey)
            return PendingIntent.getBroadcast(
                context,
                "done:$itemId:$targetDateKey".hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun rearmAll(context: Context, nowMs: Long = System.currentTimeMillis()) {
            val items = ActionItemStore.load(context)
            if (items.isEmpty()) return
            var changed = false
            val updated = items.map { item ->
                val rem = item.reminderAtMs ?: return@map item
                val mode = item.effectiveRecurrence()
                if (mode != ActionRecurrenceMode.ONE_TIME) {
                    val nextMs = if (rem > nowMs) {
                        rem
                    } else {
                        nextOccurrenceMs(
                            mode = mode,
                            triggerAtMs = rem,
                            nowMs = nowMs,
                            anchorMonth = item.anchorMonth,
                            anchorDayOfMonth = item.anchorDayOfMonth
                        ) ?: rem
                    }
                    schedule(
                        context = context,
                        itemId = item.id,
                        title = item.title,
                        triggerAtMs = nextMs,
                        isDaily = (mode == ActionRecurrenceMode.DAILY),
                        dayPhase = item.dayPhase,
                        recurrence = mode,
                        anchorMonth = item.anchorMonth,
                        anchorDayOfMonth = item.anchorDayOfMonth
                    )
                    if (nextMs != rem) {
                        changed = true
                        item.copy(reminderAtMs = nextMs)
                    } else {
                        item
                    }
                } else if (rem > nowMs) {
                    schedule(
                        context = context,
                        itemId = item.id,
                        title = item.title,
                        triggerAtMs = rem,
                        isDaily = false,
                        dayPhase = item.dayPhase,
                        recurrence = ActionRecurrenceMode.ONE_TIME
                    )
                    item
                } else {
                    item
                }
            }
            if (changed) {
                ActionItemStore.save(context, updated)
            }
        }

        private fun pendingIntent(
            context: Context,
            itemId: String,
            title: String,
            triggerAtMs: Long,
            isDaily: Boolean,
            dayPhase: HabitDayPhase,
            recurrence: ActionRecurrenceMode = if (isDaily) ActionRecurrenceMode.DAILY else ActionRecurrenceMode.ONE_TIME,
            anchorMonth: Int? = null,
            anchorDayOfMonth: Int? = null
        ): PendingIntent {
            val code = itemId.hashCode()
            val notifId = notificationIdFor(itemId, recurrence == ActionRecurrenceMode.DAILY, dayPhase)
            val intent = Intent(context, SearchReminderReceiver::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_IS_DAILY, recurrence == ActionRecurrenceMode.DAILY)
                .putExtra(EXTRA_RECURRENCE, recurrence.wire)
                .putExtra(EXTRA_DAY_PHASE, dayPhase.wire)
                .putExtra(EXTRA_TRIGGER_MS, triggerAtMs)
                .putExtra(EXTRA_NOTIF_ID, notifId)
                .apply {
                    if (anchorMonth != null) putExtra(EXTRA_ANCHOR_MONTH, anchorMonth)
                    if (anchorDayOfMonth != null) putExtra(EXTRA_ANCHOR_DOM, anchorDayOfMonth)
                }
            return PendingIntent.getBroadcast(
                context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
