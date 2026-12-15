package com.sbf.lightspeed.search

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.WheelPickerFormatters
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Actions Tab: responsive No-Streak Daily Habits (2-column day-phase layout) + Tasks & Reminders.
 * Stacked Top/Bottom on phones; side-by-side 2 columns on wide/tablet layouts.
 * Uses inline capture panel (zero Dialog/DeckDialog inside TYPE_ACCESSIBILITY_OVERLAY).
 */
@Composable
fun SearchTasksTab(openAddSignal: Int, refreshSignal: Int = 0) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val today = remember { LocalDate.now() }
    val todayKey = today.toString()
    val prefs = remember { context.defaultPrefs() }
    val safSyncEpoch by com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.syncDataEpoch.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    var sortMode by remember {
        mutableStateOf(ActionSortMode.fromWire(prefs.getString(LightspeedPreferences.KEY_SEARCH_ACTIONS_SORT, ActionSortMode.DUE_TIME.wire)))
    }
    @Suppress("UNUSED_EXPRESSION") version
    val items = remember(version, refreshSignal, safSyncEpoch, sortMode) {
        sortActionItems(ActionItemStore.load(context), sortMode)
    }
    var showAddPanel by remember(openAddSignal) { mutableStateOf(openAddSignal > 0) }
    var editingItem by remember { mutableStateOf<ActionItem?>(null) }
    var showSortFlyout by remember { mutableStateOf(false) }
    var actionBarItemId by remember { mutableStateOf<String?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pendingUndoDeleted by remember { mutableStateOf<List<ActionItem>>(emptyList()) }

    LaunchedEffect(pendingUndoDeleted) {
        if (pendingUndoDeleted.isNotEmpty()) {
            delay(4000L)
            pendingUndoDeleted = emptyList()
        }
    }

    val habits = remember(items) { items.filter { it.effectiveRecurrence() == ActionRecurrenceMode.DAILY } }
    val tasks = remember(items) { items.filterNot { it.effectiveRecurrence() == ActionRecurrenceMode.DAILY } }

    fun persist(next: List<ActionItem>) {
        ActionItemStore.save(context, next)
        version++
    }

    fun toggleItem(item: ActionItem) {
        val checked = item.isDoneToday(todayKey)
        val isDaily = item.effectiveRecurrence() == ActionRecurrenceMode.DAILY
        val updated = if (isDaily) {
            val nextDates = if (checked) item.completedDates - todayKey else (item.completedDates + todayKey).distinct()
            item.copy(completedDates = nextDates, updatedAt = System.currentTimeMillis())
        } else {
            item.copy(done = !checked, updatedAt = System.currentTimeMillis())
        }
        if (!checked) {
            SearchReminderReceiver.dismissNotification(context, item.id, isDaily, item.dayPhase)
        }
        persist(items.map { if (it.id == item.id) updated else it })
    }

    fun togglePin(item: ActionItem) {
        LightspeedHapticEngine.searchHubTick(context)
        actionBarItemId = null
        persist(toggleActionItemPin(items, item.id))
    }

    fun startEdit(item: ActionItem) {
        LightspeedHapticEngine.searchHubTick(context)
        actionBarItemId = null
        showSortFlyout = false
        editingItem = item
        showAddPanel = true
    }

    fun softDeleteItems(targets: List<ActionItem>) {
        if (targets.isEmpty()) return
        LightspeedHapticEngine.searchHubTick(context)
        val ids = targets.map { it.id }.toSet()
        targets.forEach { SearchReminderReceiver.cancel(context, it.id) }
        actionBarItemId = null
        multiSelectMode = false
        selectedIds = emptySet()
        pendingUndoDeleted = targets
        persist(items.filterNot { it.id in ids })
    }

    fun undoDelete() {
        if (pendingUndoDeleted.isEmpty()) return
        LightspeedHapticEngine.searchHubTick(context)
        val restored = pendingUndoDeleted
        pendingUndoDeleted = emptyList()
        restored.forEach { item ->
            item.reminderAtMs?.let { ms ->
                if (ms > System.currentTimeMillis()) {
                    SearchReminderReceiver.schedule(
                        context = context,
                        itemId = item.id,
                        title = item.title,
                        triggerAtMs = ms,
                        isDaily = (item.effectiveRecurrence() == ActionRecurrenceMode.DAILY),
                        dayPhase = item.dayPhase,
                        recurrence = item.effectiveRecurrence(),
                        anchorMonth = item.anchorMonth,
                        anchorDayOfMonth = item.anchorDayOfMonth
                    )
                }
            }
        }
        persist(restored + items.filterNot { cur -> restored.any { it.id == cur.id } })
    }

    fun enterMultiSelect(item: ActionItem) {
        LightspeedHapticEngine.searchHubTick(context)
        actionBarItemId = null
        multiSelectMode = true
        selectedIds = setOf(item.id)
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    val sortOptions = remember {
        listOf(
            ActionSortMode.DUE_TIME to R.string.search_sort_due_time,
            ActionSortMode.TYPE to R.string.search_sort_type,
            ActionSortMode.NEWEST to R.string.search_sort_newest,
            ActionSortMode.ALPHA to R.string.search_sort_alpha
        )
    }
    val activeSortLabel = lsString(sortOptions.firstOrNull { it.first == sortMode }?.second ?: R.string.search_sort_due_time)

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(top = 4.dp)) {
        // Header: Multi-Select 3-slot bar OR standard Sort + Add bar
        if (multiSelectMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primary.copy(alpha = 0.10f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    lsString(R.string.search_notes_selected_count, selectedIds.size),
                    color = lsColors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selectedIds.isNotEmpty()) colors.error.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable(enabled = selectedIds.isNotEmpty()) {
                            softDeleteItems(items.filter { it.id in selectedIds })
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = if (selectedIds.isNotEmpty()) colors.error else lsColors.textSecondary, modifier = Modifier.size(14.dp))
                    Text(lsString(R.string.search_note_delete), color = if (selectedIds.isNotEmpty()) colors.error else lsColors.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        lsString(R.string.search_note_done),
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                multiSelectMode = false
                                selectedIds = emptySet()
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Start: compact thumb-reachable Sort button
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (showSortFlyout) colors.primary.copy(alpha = 0.2f)
                        else lsColors.textPrimary.copy(alpha = 0.06f)
                    )
                    .border(
                        0.6.dp,
                        if (showSortFlyout) colors.primary.copy(alpha = 0.65f) else lsColors.borderSubtle,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable {
                        LightspeedHapticEngine.searchHubTick(context)
                        showSortFlyout = !showSortFlyout
                    }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.Sort,
                    contentDescription = lsString(R.string.search_sort_button_cd),
                    tint = colors.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = activeSortLabel,
                    color = lsColors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = lsColors.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        LightspeedHapticEngine.searchHubTick(context)
                        showSortFlyout = false
                        if (showAddPanel) {
                            showAddPanel = false
                            editingItem = null
                        } else {
                            editingItem = null
                            showAddPanel = true
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (showAddPanel) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    lsString(if (showAddPanel) R.string.search_cancel else R.string.search_task_add),
                    color = colors.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        }

        // Inline in-overlay Sort flyout (zero DropdownMenu/Popup/Dialog window tokens)
        if (showSortFlyout) {
            InlineSortFlyout(
                options = sortOptions.map { (mode, res) -> mode to lsString(res) },
                selected = sortMode,
                onSelect = { mode ->
                    sortMode = mode
                    prefs.edit().putString(LightspeedPreferences.KEY_SEARCH_ACTIONS_SORT, mode.wire).apply()
                    showSortFlyout = false
                }
            )
        }

        if (showAddPanel) {
            ActionItemInlineAddPanel(
                initialItem = editingItem,
                onDismiss = {
                    showAddPanel = false
                    editingItem = null
                },
                onSave = { title, recurrence, phase, dayOfWeek, month, dayOfMonth, reminderMs ->
                    val existingId = editingItem?.id
                    if (existingId != null) {
                        SearchReminderReceiver.cancel(context, existingId)
                    }
                    val (savedItem, nextList) = upsertActionItem(
                        items = items,
                        existingId = existingId,
                        title = title,
                        recurrence = recurrence,
                        dayPhase = phase,
                        dayOfWeek = dayOfWeek,
                        month = month,
                        dayOfMonth = dayOfMonth,
                        reminderMs = reminderMs
                    )
                    if (reminderMs != null) {
                        SearchReminderReceiver.schedule(
                            context = context,
                            itemId = savedItem.id,
                            title = savedItem.title,
                            triggerAtMs = reminderMs,
                            isDaily = (recurrence == ActionRecurrenceMode.DAILY),
                            dayPhase = savedItem.dayPhase,
                            recurrence = recurrence,
                            anchorMonth = month,
                            anchorDayOfMonth = dayOfMonth
                        )
                    }
                    persist(nextList)
                    showAddPanel = false
                    editingItem = null
                }
            )
            Spacer(Modifier.height(6.dp))
        }

        val rowCallbacks = ActionRowCallbacks(
            actionBarItemId = actionBarItemId,
            multiSelectMode = multiSelectMode,
            selectedIds = selectedIds,
            onToggle = { item ->
                if (multiSelectMode) toggleSelection(item.id)
                else {
                    actionBarItemId = null
                    toggleItem(item)
                }
            },
            onLongPress = { item ->
                if (!multiSelectMode) {
                    LightspeedHapticEngine.searchHubTick(context)
                    actionBarItemId = if (actionBarItemId == item.id) null else item.id
                }
            },
            onDismissBar = {
                LightspeedHapticEngine.searchHubTick(context)
                actionBarItemId = null
            },
            onEdit = ::startEdit,
            onPin = ::togglePin,
            onDelete = { item -> softDeleteItems(listOf(item)) },
            onMultiSelect = ::enterMultiSelect
        )

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(lsString(R.string.search_task_empty), color = lsColors.textSecondary, fontSize = 13.sp)
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val isWideLayout = maxWidth >= 560.dp
                if (isWideLayout) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            HabitsDayPhaseSection(habits = habits, todayKey = todayKey, cb = rowCallbacks)
                        }
                        Box(
                            Modifier
                                .width(0.6.dp)
                                .fillMaxHeight()
                                .background(lsColors.borderSubtle.copy(alpha = 0.5f))
                        )
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            TasksHairlineSection(tasks = tasks, todayKey = todayKey, cb = rowCallbacks)
                        }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        if (habits.isNotEmpty()) {
                            item(key = "habits_header") {
                                Text(
                                    lsString(R.string.search_habits_section_title),
                                    color = lsColors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                                )
                            }
                            item(key = "habits_grid") {
                                HabitsDayPhaseColumns(habits = habits, todayKey = todayKey, cb = rowCallbacks)
                            }
                            item(key = "habits_divider") {
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                        item(key = "tasks_header") {
                            Text(
                                lsString(R.string.search_tasks_section_title),
                                color = lsColors.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                        if (tasks.isEmpty()) {
                            item(key = "tasks_empty") {
                                Text(
                                    lsString(R.string.search_tasks_only_empty),
                                    color = lsColors.textSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        } else {
                            items(tasks, key = { it.id }) { item ->
                                ActionTaskRow(
                                    item = item,
                                    checked = item.isDoneToday(todayKey),
                                    cb = rowCallbacks
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (pendingUndoDeleted.isNotEmpty()) {
        val toastShape = RoundedCornerShape(12.dp)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .fillMaxWidth()
                .clip(toastShape)
                .background(lsColors.dialogSurface.copy(alpha = 0.94f))
                .border(0.8.dp, colors.primary.copy(alpha = 0.45f), toastShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = lsString(R.string.search_note_deleted_toast, pendingUndoDeleted.size),
                color = lsColors.textPrimary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = lsString(R.string.search_note_undo),
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { undoDelete() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
    }
}

private data class ActionRowCallbacks(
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
private fun ActionRowMorphBar(item: ActionItem, cb: ActionRowCallbacks, compact: Boolean = false) {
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
private fun HabitsDayPhaseSection(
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
private fun TasksHairlineSection(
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
 * - Start column: Morning · Afternoon · Night
 * - End column: non-rigid Anytime
 * Zero streaks, zero guilt counters.
 */
@Composable
private fun HabitsDayPhaseColumns(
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
private fun CompactHabitRow(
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
private fun ActionTaskRow(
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
                .background(if (isSelected) colors.primary.copy(alpha = 0.12f) else androidx.compose.ui.graphics.Color.Transparent)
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

