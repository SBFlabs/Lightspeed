package com.sbf.lightspeed.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.WheelPickerFormatters
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

internal data class ActionRowCallbacks(
    val actionBarItemId: String?,
    val multiSelectMode: Boolean,
    val selectedIds: Set<String>,
    val onToggle: (ActionItem) -> Unit,
    val onLongPress: (ActionItem) -> Unit,
    val onDismissBar: () -> Unit,
    val onEdit: (ActionItem) -> Unit,
    val onPin: (ActionItem) -> Unit,
    val onDelete: (ActionItem) -> Unit,
    val onMultiSelect: (ActionItem) -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActionRowMorphBar(item: ActionItem, cb: ActionRowCallbacks, compact: Boolean = false) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 38.dp else 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.primary.copy(alpha = 0.10f))
            .combinedClickable(
                onClick = { cb.onDismissBar() },
                onLongClick = { cb.onDismissBar() }
            )
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { cb.onEdit(item) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = lsString(R.string.search_action_edit), tint = lsColors.textPrimary, modifier = Modifier.size(14.dp))
                    if (!compact) Text(lsString(R.string.search_action_edit), color = lsColors.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { cb.onPin(item) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Default.PushPin, contentDescription = lsString(if (item.pinned) R.string.search_note_unpin else R.string.search_note_pin), tint = if (item.pinned) colors.primary else lsColors.textPrimary, modifier = Modifier.size(14.dp))
                    if (!compact) Text(lsString(if (item.pinned) R.string.search_note_unpin else R.string.search_note_pin), color = if (item.pinned) colors.primary else lsColors.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        // Dead-center red Delete
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.error.copy(alpha = 0.14f))
                .clickable { cb.onDelete(item) }
                .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(Icons.Default.Delete, contentDescription = lsString(R.string.search_note_delete), tint = colors.error, modifier = Modifier.size(14.dp))
            if (!compact) Text(lsString(R.string.search_note_delete), color = colors.error, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { cb.onMultiSelect(item) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(Icons.Default.Checklist, contentDescription = lsString(R.string.search_note_select), tint = lsColors.textPrimary, modifier = Modifier.size(14.dp))
                if (!compact) Text(lsString(R.string.search_note_select), color = lsColors.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun HabitsDayPhaseSection(
    habits: List<ActionItem>,
    todayKey: String,
    cb: ActionRowCallbacks
) {
    val lsColors = LightspeedStyle.colors
    Text(
        lsString(R.string.search_habits_section_title),
        color = lsColors.textSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 4.dp)
    )
    if (habits.isEmpty()) {
        Text(lsString(R.string.search_habits_empty), color = lsColors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "habits_cols") {
                HabitsDayPhaseColumns(habits, todayKey, cb)
            }
        }
    }
}

@Composable
internal fun TasksHairlineSection(
    tasks: List<ActionItem>,
    todayKey: String,
    cb: ActionRowCallbacks
) {
    val lsColors = LightspeedStyle.colors
    Text(
        lsString(R.string.search_tasks_section_title),
        color = lsColors.textSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 4.dp)
    )
    if (tasks.isEmpty()) {
        Text(lsString(R.string.search_tasks_only_empty), color = lsColors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(tasks, key = { it.id }) { item ->
                ActionTaskRow(item = item, checked = item.isDoneToday(todayKey), cb = cb)
            }
        }
    }
}

/**
 * Compact 2-column day-phase layout:
 * - Start column: Morning · Afternoon · Night (in chronological time-of-day order)
 * - End column: non-rigid Anytime
 * Zero streaks, zero guilt counters.
 */
@Composable
internal fun HabitsDayPhaseColumns(
    habits: List<ActionItem>,
    todayKey: String,
    cb: ActionRowCallbacks
) {
    val lsColors = LightspeedStyle.colors
    val scheduledPhases = listOf(
        HabitDayPhase.MORNING to R.string.search_habit_phase_morning,
        HabitDayPhase.AFTERNOON to R.string.search_habit_phase_afternoon,
        HabitDayPhase.NIGHT to R.string.search_habit_phase_night
    )
    val anytimeHabits = habits.filter { it.dayPhase == HabitDayPhase.ANYTIME }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Start column: Morning · Afternoon · Night
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            scheduledPhases.forEach { (phase, labelRes) ->
                val phaseHabits = habits.filter { it.dayPhase == phase }
                if (phaseHabits.isNotEmpty()) {
                    Text(
                        lsString(labelRes),
                        color = lsColors.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    phaseHabits.forEach { h ->
                        CompactHabitRow(item = h, checked = h.isDoneToday(todayKey), cb = cb)
                    }
                }
            }
        }

        // End column: non-rigid Anytime
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                lsString(R.string.search_habit_phase_anytime),
                color = lsColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 2.dp)
            )
            if (anytimeHabits.isEmpty()) {
                Text(
                    "—",
                    color = lsColors.textSecondary.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            } else {
                anytimeHabits.forEach { h ->
                    CompactHabitRow(item = h, checked = h.isDoneToday(todayKey), cb = cb)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompactHabitRow(
    item: ActionItem,
    checked: Boolean,
    cb: ActionRowCallbacks
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    if (!cb.multiSelectMode && cb.actionBarItemId == item.id) {
        ActionRowMorphBar(item = item, cb = cb, compact = true)
        return
    }
    val isSelected = item.id in cb.selectedIds
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) colors.primary.copy(alpha = 0.14f) else lsColors.textPrimary.copy(alpha = 0.04f))
            .combinedClickable(
                onClick = { cb.onToggle(item) },
                onLongClick = { cb.onLongPress(item) }
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (cb.multiSelectMode) {
                if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank
            } else {
                if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank
            },
            contentDescription = null,
            tint = if ((cb.multiSelectMode && isSelected) || (!cb.multiSelectMode && checked)) colors.primary else lsColors.textSecondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        if (item.pinned) {
            Icon(Icons.Default.PushPin, contentDescription = null, tint = colors.primary, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(
            item.title,
            color = if (checked) lsColors.textSecondary else lsColors.textPrimary,
            textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActionTaskRow(
    item: ActionItem,
    checked: Boolean,
    cb: ActionRowCallbacks
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    if (!cb.multiSelectMode && cb.actionBarItemId == item.id) {
        Column(Modifier.fillMaxWidth()) {
            ActionRowMorphBar(item = item, cb = cb, compact = false)
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
        }
        return
    }
    val isSelected = item.id in cb.selectedIds
    val reminderLabel = remember(item.reminderAtMs, item.recurrence, item.anchorDayOfWeek, item.anchorMonth, item.anchorDayOfMonth) {
        val ms = item.reminderAtMs ?: return@remember null
        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        val timeStr = WheelPickerFormatters.formatTime(context, zdt.hour, zdt.minute)
        when (item.effectiveRecurrence()) {
            ActionRecurrenceMode.ONE_TIME -> {
                val m = WheelPickerFormatters.formatShortMonth(zdt.monthValue)
                val d = WheelPickerFormatters.formatTwoDigitDay(zdt.dayOfMonth)
                "$m $d · $timeStr"
            }
            ActionRecurrenceMode.DAILY -> timeStr
            ActionRecurrenceMode.WEEKLY -> {
                val dow = WheelPickerFormatters.formatShortWeekday(item.anchorDayOfWeek ?: zdt.dayOfWeek.value)
                "$dow · $timeStr"
            }
            ActionRecurrenceMode.MONTHLY -> {
                val d = WheelPickerFormatters.formatTwoDigitDay(item.anchorDayOfMonth ?: zdt.dayOfMonth)
                "${lsString(R.string.search_rec_monthly_short)} $d · $timeStr"
            }
            ActionRecurrenceMode.YEARLY -> {
                val m = WheelPickerFormatters.formatShortMonth(item.anchorMonth ?: zdt.monthValue)
                val d = WheelPickerFormatters.formatTwoDigitDay(item.anchorDayOfMonth ?: zdt.dayOfMonth)
                "$m $d · $timeStr"
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isSelected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                .combinedClickable(
                    onClick = { cb.onToggle(item) },
                    onLongClick = { cb.onLongPress(item) }
                )
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (cb.multiSelectMode) {
                    if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank
                } else {
                    if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank
                },
                contentDescription = null,
                tint = if ((cb.multiSelectMode && isSelected) || (!cb.multiSelectMode && checked)) colors.primary else lsColors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            if (item.pinned) {
                Icon(Icons.Default.PushPin, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                item.title,
                color = if (checked) lsColors.textSecondary else lsColors.textPrimary,
                textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (reminderLabel != null) {
                Icon(Icons.Default.NotificationsNone, contentDescription = null, tint = colors.primary, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = reminderLabel,
                    color = colors.primary,
                    fontSize = 10.5.sp,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
        }
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    }
}
