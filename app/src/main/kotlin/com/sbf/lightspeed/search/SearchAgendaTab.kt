package com.sbf.lightspeed.search

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sbf.lightspeed.LightspeedCruiseHudPods
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Calendar
import java.util.Locale

data class AgendaEvent(
    val id: Long,
    val title: String,
    val beginMs: Long,
    val allDay: Boolean,
    val day: LocalDate,
    val calendarId: Long = -1L,
    val isRecurring: Boolean = false
)

enum class AgendaSection {
    TODAY,
    TOMORROW,
    THIS_WEEK,
    NEXT_WEEK,
    LATER
}

data class AgendaGroupedSection(
    val section: AgendaSection,
    val events: List<AgendaEvent>
)

private sealed class AgendaFeedItem(val key: String, val contentType: String) {
    data class Header(
        val section: AgendaSection,
        val label: String,
        val highlighted: Boolean
    ) : AgendaFeedItem(key = "hdr_${section.name}", contentType = "header")

    data class Row(
        val event: AgendaEvent,
        val prefix: String,
        val prefixWidthDp: Int,
        val highlighted: Boolean,
        val stableKey: String
    ) : AgendaFeedItem(key = stableKey, contentType = "row")
}

private data class DayEventRowUi(
    val event: AgendaEvent,
    val timeLabel: String,
    val stableKey: String
)

private data class MonthGridCell(
    val dayNum: Int,
    val date: LocalDate?
)

internal fun defaultWeekStartDayOfWeek(): DayOfWeek = when (Calendar.getInstance().firstDayOfWeek) {
    Calendar.SATURDAY -> DayOfWeek.SATURDAY
    Calendar.SUNDAY -> DayOfWeek.SUNDAY
    else -> DayOfWeek.MONDAY
}

internal fun weekStartDayOfWeek(weekCycleMode: String): DayOfWeek = when (weekCycleMode) {
    LightspeedPreferences.WEEK_CYCLE_SATURDAY -> DayOfWeek.SATURDAY
    LightspeedPreferences.WEEK_CYCLE_SUNDAY -> DayOfWeek.SUNDAY
    LightspeedPreferences.WEEK_CYCLE_MONDAY -> DayOfWeek.MONDAY
    else -> defaultWeekStartDayOfWeek()
}

internal fun firstDayGridOffset(month: YearMonth, weekCycleMode: String): Int {
    val startDow = weekStartDayOfWeek(weekCycleMode)
    return (month.atDay(1).dayOfWeek.value - startDow.value + 7) % 7
}

internal fun computeWeekCycleBounds(today: LocalDate, weekCycleMode: String): Pair<LocalDate, LocalDate> {
    if (weekCycleMode == LightspeedPreferences.WEEK_CYCLE_MONTHLY_7DAY) {
        val day = today.dayOfMonth
        val ym = YearMonth.from(today)
        val endOfMonth = ym.lengthOfMonth()
        return when {
            day <= 7 -> today.withDayOfMonth(7) to today.withDayOfMonth(14)
            day <= 14 -> today.withDayOfMonth(14) to today.withDayOfMonth(21)
            day <= 21 -> today.withDayOfMonth(21) to today.withDayOfMonth(endOfMonth)
            else -> today.withDayOfMonth(endOfMonth) to ym.plusMonths(1).atDay(7)
        }
    }
    val startDow = weekStartDayOfWeek(weekCycleMode)
    val thisWeekStart = today.with(TemporalAdjusters.previousOrSame(startDow))
    return thisWeekStart.plusDays(6) to thisWeekStart.plusDays(13)
}

internal fun classifyAgendaDate(
    eventDate: LocalDate,
    today: LocalDate,
    weekCycleMode: String
): AgendaSection {
    if (!eventDate.isAfter(today)) return AgendaSection.TODAY
    if (eventDate == today.plusDays(1)) return AgendaSection.TOMORROW
    val (thisWeekEnd, nextWeekEnd) = computeWeekCycleBounds(today, weekCycleMode)
    return when {
        !eventDate.isAfter(thisWeekEnd) -> AgendaSection.THIS_WEEK
        !eventDate.isAfter(nextWeekEnd) -> AgendaSection.NEXT_WEEK
        else -> AgendaSection.LATER
    }
}

internal fun filterAgendaEvents(
    events: List<AgendaEvent>,
    selectedCalendarIds: Set<String>,
    hiddenEventIds: Set<String>
): List<AgendaEvent> = events.filter { ev ->
    val calOk = selectedCalendarIds.isEmpty() || ev.calendarId.toString() in selectedCalendarIds
    val hiddenOk = ev.id.toString() !in hiddenEventIds
    calOk && hiddenOk
}

/**
 * Groups upcoming events strictly after [today] into:
 * `Tomorrow` -> `Later This Week` -> `Next Week` (excluding `Today` and anything beyond `Next Week`).
 */
internal fun groupUpcomingAgenda(
    events: List<AgendaEvent>,
    today: LocalDate,
    weekCycleMode: String
): List<AgendaGroupedSection> {
    val buckets = LinkedHashMap<AgendaSection, MutableList<AgendaEvent>>()
    for (ev in events) {
        if (!ev.day.isAfter(today)) continue
        val sec = classifyAgendaDate(ev.day, today, weekCycleMode)
        if (sec == AgendaSection.TOMORROW || sec == AgendaSection.THIS_WEEK || sec == AgendaSection.NEXT_WEEK) {
            buckets.getOrPut(sec) { ArrayList() }.add(ev)
        }
    }
    val order = listOf(AgendaSection.TOMORROW, AgendaSection.THIS_WEEK, AgendaSection.NEXT_WEEK)
    return order.mapNotNull { sec ->
        buckets[sec]?.takeIf { it.isNotEmpty() }?.let { AgendaGroupedSection(sec, it) }
    }
}

fun getSelectedAgendaCalendarIds(context: Context): Set<String> =
    context.defaultPrefs().getStringSet(LightspeedPreferences.KEY_SEARCH_AGENDA_CALENDAR_IDS, emptySet())?.toSet() ?: emptySet()

fun setSelectedAgendaCalendarIds(context: Context, ids: Set<String>) {
    context.defaultPrefs().edit()
        .putStringSet(LightspeedPreferences.KEY_SEARCH_AGENDA_CALENDAR_IDS, ids.toSet())
        .apply()
}

fun getHiddenAgendaEventIds(context: Context): Set<String> =
    context.defaultPrefs().getStringSet(LightspeedPreferences.KEY_SEARCH_HIDDEN_AGENDA_EVENT_IDS, emptySet())?.toSet() ?: emptySet()

fun hideAgendaEventSeries(context: Context, eventId: Long) {
    val next = getHiddenAgendaEventIds(context) + eventId.toString()
    context.defaultPrefs().edit()
        .putStringSet(LightspeedPreferences.KEY_SEARCH_HIDDEN_AGENDA_EVENT_IDS, next)
        .apply()
}

fun clearHiddenAgendaEventIds(context: Context) {
    context.defaultPrefs().edit()
        .putStringSet(LightspeedPreferences.KEY_SEARCH_HIDDEN_AGENDA_EVENT_IDS, emptySet())
        .apply()
}

fun openQuickAddCalendarEvent(context: Context, title: String = ""): Boolean {
    return try {
        if (SearchHubOverlayHost.isShowing()) {
            SearchHubOverlayHost.dismiss()
        }
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (title.isNotBlank()) {
            intent.putExtra(CalendarContract.Events.TITLE, title)
        }
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        logSwallowed("SearchAgendaTab", "quickAdd", e)
        false
    }
}

fun openCalendarEventInApp(context: Context, eventId: Long) {
    try {
        if (SearchHubOverlayHost.isShowing()) {
            SearchHubOverlayHost.dismiss()
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        logSwallowed("SearchAgendaTab", "openEvent", e)
    }
}

/**
 * Converts a recurring [AgendaEvent] into a daily Habit [ActionItem], schedules its reminder
 * (when timed), and locally hides that recurring series from Search Hub Agenda.
 */
fun moveAgendaEventToHabit(
    context: Context,
    event: AgendaEvent,
    nowMs: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): ActionItem {
    val reminderMs: Long? = if (event.allDay) {
        null
    } else {
        val eventTime = Instant.ofEpochMilli(event.beginMs).atZone(zone).toLocalTime()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        var candidate = ZonedDateTime.of(today, eventTime, zone).toInstant().toEpochMilli()
        if (candidate <= nowMs) {
            candidate = ZonedDateTime.of(today.plusDays(1), eventTime, zone).toInstant().toEpochMilli()
        }
        candidate
    }
    val id = "habit_${event.id}_$nowMs"
    val newItem = ActionItem(
        id = id,
        title = event.title.trim(),
        repeatDaily = true,
        reminderAtMs = reminderMs,
        updatedAt = nowMs
    )
    val existing = ActionItemStore.load(context)
    ActionItemStore.save(context, listOf(newItem) + existing)
    if (reminderMs != null) {
        SearchReminderReceiver.schedule(
            context = context,
            itemId = id,
            title = newItem.title,
            triggerAtMs = reminderMs,
            isDaily = true,
            dayPhase = newItem.dayPhase,
            recurrence = ActionRecurrenceMode.DAILY
        )
    }
    hideAgendaEventSeries(context, event.id)
    return newItem
}

private fun queryCalendarInstances(
    context: Context,
    month: YearMonth,
    selectedCalendarIds: Set<String>,
    hiddenEventIds: Set<String>
): List<AgendaEvent> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
        return emptyList()
    }
    val zone = ZoneId.systemDefault()
    val startMs = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val endMs = maxOf(
        month.atEndOfMonth().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        LocalDate.now().plusDays(42).atStartOfDay(zone).toInstant().toEpochMilli()
    )
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        .appendPath(startMs.toString())
        .appendPath(endMs.toString())
        .build()
    val proj = arrayOf(
        CalendarContract.Instances.EVENT_ID,
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.CALENDAR_ID,
        CalendarContract.Instances.RRULE,
        CalendarContract.Instances.RDATE
    )
    val raw = ArrayList<AgendaEvent>()
    val idCounts = HashMap<Long, Int>()
    try {
        context.contentResolver.query(uri, proj, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            val iId = c.getColumnIndex(CalendarContract.Instances.EVENT_ID)
            val iTitle = c.getColumnIndex(CalendarContract.Instances.TITLE)
            val iBegin = c.getColumnIndex(CalendarContract.Instances.BEGIN)
            val iAll = c.getColumnIndex(CalendarContract.Instances.ALL_DAY)
            val iCal = c.getColumnIndex(CalendarContract.Instances.CALENDAR_ID)
            val iRrule = c.getColumnIndex(CalendarContract.Instances.RRULE)
            val iRdate = c.getColumnIndex(CalendarContract.Instances.RDATE)
            while (c.moveToNext() && raw.size < 180) {
                val begin = if (iBegin >= 0) c.getLong(iBegin) else 0L
                val title = (if (iTitle >= 0) c.getString(iTitle) else null)?.takeIf { it.isNotBlank() } ?: continue
                val allDay = iAll >= 0 && c.getInt(iAll) != 0
                val eventId = if (iId >= 0) c.getLong(iId) else begin
                val calId = if (iCal >= 0) c.getLong(iCal) else -1L
                val hasRule = (iRrule >= 0 && !c.getString(iRrule).isNullOrBlank()) ||
                    (iRdate >= 0 && !c.getString(iRdate).isNullOrBlank())
                val day = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
                idCounts[eventId] = (idCounts[eventId] ?: 0) + 1
                raw.add(AgendaEvent(eventId, title, begin, allDay, day, calId, hasRule))
            }
        }
    } catch (e: Throwable) {
        logSwallowed("SearchAgendaTab", "query", e)
    }
    val enriched = raw.map { ev ->
        if (!ev.isRecurring && (idCounts[ev.id] ?: 0) > 1) ev.copy(isRecurring = true) else ev
    }
    val filtered = filterAgendaEvents(enriched, selectedCalendarIds, hiddenEventIds)
    return filtered.distinctBy { it.title.trim().lowercase() to it.beginMs }
}

/** One UI-inspired Agenda tab (Portrait dual top + grouped upcoming below; Landscape dual-pane with switcher). */
@Composable
fun SearchAgendaTab(
    invokedFromLeft: Boolean,
    refreshSignal: Int = 0,
    onRequestMoveToHabit: (AgendaEvent) -> Unit = {}
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val today = remember { LocalDate.now() }
    val month = remember(today) { YearMonth.from(today) }
    var selectedDay by remember { mutableStateOf(today) }
    var permGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    var weekCycleMode by remember { mutableStateOf(LightspeedCruiseHudPods.getWeekCycleMode(context)) }
    var selectedCalendarIds by remember { mutableStateOf(getSelectedAgendaCalendarIds(context)) }
    var hiddenEventIds by remember { mutableStateOf(getHiddenAgendaEventIds(context)) }

    DisposableEffect(context) {
        val prefs = context.defaultPrefs()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE -> {
                    weekCycleMode = LightspeedCruiseHudPods.getWeekCycleMode(context)
                }
                LightspeedPreferences.KEY_SEARCH_AGENDA_CALENDAR_IDS -> {
                    selectedCalendarIds = getSelectedAgendaCalendarIds(context)
                }
                LightspeedPreferences.KEY_SEARCH_HIDDEN_AGENDA_EVENT_IDS -> {
                    hiddenEventIds = getHiddenAgendaEventIds(context)
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val activityResultOwner = LocalActivityResultRegistryOwner.current
    val permLauncher = if (activityResultOwner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permGranted = granted
            if (granted) refreshTick++
        }
    } else null

    var events by remember { mutableStateOf(emptyList<AgendaEvent>()) }
    LaunchedEffect(refreshSignal) {
        val latestCals = getSelectedAgendaCalendarIds(context)
        val latestHidden = getHiddenAgendaEventIds(context)
        if (latestCals != selectedCalendarIds) selectedCalendarIds = latestCals
        if (latestHidden != hiddenEventIds) hiddenEventIds = latestHidden
    }
    LaunchedEffect(permGranted, refreshTick, refreshSignal, selectedCalendarIds, hiddenEventIds) {
        val latestCals = getSelectedAgendaCalendarIds(context)
        val latestHidden = getHiddenAgendaEventIds(context)
        if (latestCals != selectedCalendarIds) selectedCalendarIds = latestCals
        if (latestHidden != hiddenEventIds) hiddenEventIds = latestHidden
        events = if (permGranted) {
            withContext(Dispatchers.IO) {
                queryCalendarInstances(context, month, latestCals, latestHidden)
            }
        } else {
            emptyList()
        }
    }

    val allDayLabel = lsString(R.string.search_agenda_all_day)
    val tomorrowLabel = lsString(R.string.search_agenda_tomorrow)
    val thisWeekLabel = lsString(R.string.search_agenda_this_week)
    val nextWeekLabel = lsString(R.string.search_agenda_next_week)
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val weekDayFmt = remember { DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()) }
    val zone = remember { ZoneId.systemDefault() }

    val visibleEvents = remember(events, selectedCalendarIds, hiddenEventIds) {
        filterAgendaEvents(events, selectedCalendarIds, hiddenEventIds)
    }
    val eventDays = remember(visibleEvents) { visibleEvents.mapTo(HashSet()) { it.day } }
    val dayRows = remember(visibleEvents, selectedDay, allDayLabel) {
        visibleEvents.asSequence()
            .filter { it.day == selectedDay }
            .mapIndexed { idx, ev ->
                val timeStr = if (ev.allDay) allDayLabel
                else Instant.ofEpochMilli(ev.beginMs).atZone(zone).toLocalTime().format(timeFmt)
                DayEventRowUi(ev, timeStr, "day_${ev.id}_${ev.beginMs}_$idx")
            }
            .toList()
    }
    val upcomingFeed = remember(visibleEvents, today, weekCycleMode, allDayLabel, tomorrowLabel, thisWeekLabel, nextWeekLabel) {
        val grouped = groupUpcomingAgenda(visibleEvents, today, weekCycleMode)
        val out = ArrayList<AgendaFeedItem>(grouped.size * 5)
        for (group in grouped) {
            val isTomorrow = group.section == AgendaSection.TOMORROW
            val headerTitle = when (group.section) {
                AgendaSection.TOMORROW -> tomorrowLabel
                AgendaSection.THIS_WEEK -> thisWeekLabel
                AgendaSection.NEXT_WEEK -> nextWeekLabel
                else -> continue
            }
            out.add(AgendaFeedItem.Header(group.section, headerTitle, highlighted = isTomorrow))
            group.events.forEachIndexed { idx, ev ->
                val timeStr = if (ev.allDay) allDayLabel
                else Instant.ofEpochMilli(ev.beginMs).atZone(zone).toLocalTime().format(timeFmt)
                val prefix = if (isTomorrow) timeStr else "${ev.day.format(weekDayFmt)} · $timeStr"
                out.add(
                    AgendaFeedItem.Row(
                        event = ev,
                        prefix = prefix,
                        prefixWidthDp = if (isTomorrow) 48 else 94,
                        highlighted = isTomorrow,
                        stableKey = "${group.section.name}_${ev.id}_${ev.beginMs}_$idx"
                    )
                )
            }
        }
        out
    }

    if (!permGranted) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(lsString(R.string.search_agenda_perm_desc), color = lsColors.textSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            DeckButton(isActive = true, onClick = {
                if (permLauncher != null) {
                    permLauncher.launch(Manifest.permission.READ_CALENDAR)
                } else {
                    SearchHubOverlayHost.dismiss()
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    } catch (e: Exception) {
                        logSwallowed("SearchAgendaTab", "openPermSettings", e)
                    }
                }
            }) {
                Text(lsString(R.string.search_agenda_perm_btn))
            }
        }
        return
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var landscapeFocusEvents by remember { mutableStateOf(false) }

    if (isLandscape) {
        Row(Modifier.fillMaxSize().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable
            fun gridPane(mod: Modifier) = Box(mod) {
                CompactMonthGrid(month, today, selectedDay, eventDays, weekCycleMode) { selectedDay = it }
            }
            @Composable
            fun listPane(mod: Modifier) = Column(mod) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (landscapeFocusEvents) lsString(R.string.search_agenda_upcoming) else lsString(R.string.search_agenda_selected_day),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        if (landscapeFocusEvents) Icons.Default.CalendarMonth else Icons.Default.EventNote,
                        contentDescription = null,
                        tint = lsColors.textPrimary,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { landscapeFocusEvents = !landscapeFocusEvents }
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (landscapeFocusEvents) {
                    UpcomingAgendaFeedList(upcomingFeed, onRequestMoveToHabit, modifier = Modifier.weight(1f))
                } else {
                    DayEventsLazyList(dayRows, onRequestMoveToHabit, modifier = Modifier.weight(1f))
                }
            }
            if (invokedFromLeft) {
                listPane(Modifier.weight(1f)); gridPane(Modifier.weight(1f))
            } else {
                gridPane(Modifier.weight(1f)); listPane(Modifier.weight(1f))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(top = 6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1.1f)) {
                    CompactMonthGrid(month, today, selectedDay, eventDays, weekCycleMode) { selectedDay = it }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (selectedDay == today) lsString(R.string.search_agenda_today)
                        else "${selectedDay.dayOfMonth} ${selectedDay.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    DayEventsCompactColumn(dayRows, maxRows = 4, onRequestMoveToHabit = onRequestMoveToHabit)
                }
            }
            HorizontalDivider(color = lsColors.borderSubtle, thickness = 0.7.dp, modifier = Modifier.padding(vertical = 8.dp))
            Text(lsString(R.string.search_agenda_upcoming), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            UpcomingAgendaFeedList(upcomingFeed, onRequestMoveToHabit, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun CompactMonthGrid(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    eventDays: Set<LocalDate>,
    weekCycleMode: String,
    onSelect: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val locale = Locale.getDefault()
    val weekdayLabels = remember(weekCycleMode, locale) {
        val startDow = weekStartDayOfWeek(weekCycleMode)
        List(7) { c -> startDow.plus(c.toLong()).getDisplayName(TextStyle.NARROW, locale) }
    }
    val gridRows = remember(month, weekCycleMode) {
        val firstOffset = firstDayGridOffset(month, weekCycleMode)
        val totalDays = month.lengthOfMonth()
        val rowCount = (firstOffset + totalDays + 6) / 7
        List(rowCount) { r ->
            List(7) { c ->
                val dayNum = r * 7 + c - firstOffset + 1
                if (dayNum in 1..totalDays) MonthGridCell(dayNum, month.atDay(dayNum)) else MonthGridCell(0, null)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        label,
                        color = lsColors.textSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
        gridRows.forEach { rowCells ->
            Row(Modifier.fillMaxWidth()) {
                rowCells.forEach { cell ->
                    val date = cell.date
                    if (date == null) {
                        Spacer(Modifier.weight(1f).height(24.dp))
                    } else {
                        val isSel = date == selected
                        val isToday = date == today
                        val hasEvt = date in eventDays
                        Column(
                            Modifier
                                .weight(1f)
                                .height(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSel) colors.primary.copy(alpha = 0.22f) else Color.Transparent)
                                .clickable { onSelect(date) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                "${cell.dayNum}",
                                fontSize = 10.5.sp,
                                fontWeight = if (isToday || isSel) FontWeight.Bold else FontWeight.Normal,
                                color = when {
                                    isSel -> colors.primary
                                    isToday -> lsColors.accentInfo
                                    else -> lsColors.textPrimary
                                }
                            )
                            if (hasEvt) {
                                Box(Modifier.size(3.dp).clip(CircleShape).background(colors.primary))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayEventsCompactColumn(
    rows: List<DayEventRowUi>,
    maxRows: Int,
    onRequestMoveToHabit: (AgendaEvent) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    if (rows.isEmpty()) {
        Text(lsString(R.string.search_agenda_empty), color = lsColors.textSecondary, fontSize = 12.sp)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        rows.take(maxRows).forEach { row ->
            AgendaEventRow(
                event = row.event,
                prefix = row.timeLabel,
                prefixWidthDp = 46,
                highlighted = false,
                onRequestMoveToHabit = onRequestMoveToHabit
            )
        }
    }
}

@Composable
private fun DayEventsLazyList(
    rows: List<DayEventRowUi>,
    onRequestMoveToHabit: (AgendaEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    if (rows.isEmpty()) {
        Text(lsString(R.string.search_agenda_empty), color = lsColors.textSecondary, fontSize = 12.sp)
        return
    }
    LazyColumn(modifier = modifier) {
        items(rows, key = { it.stableKey }, contentType = { "day_row" }) { row ->
            AgendaEventRow(
                event = row.event,
                prefix = row.timeLabel,
                prefixWidthDp = 46,
                highlighted = false,
                onRequestMoveToHabit = onRequestMoveToHabit
            )
        }
    }
}

@Composable
private fun UpcomingAgendaFeedList(
    feed: List<AgendaFeedItem>,
    onRequestMoveToHabit: (AgendaEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    if (feed.isEmpty()) {
        Text(lsString(R.string.search_agenda_empty), color = lsColors.textSecondary, fontSize = 12.sp)
        return
    }
    LazyColumn(modifier = modifier) {
        items(feed, key = { it.key }, contentType = { it.contentType }) { item ->
            when (item) {
                is AgendaFeedItem.Header -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp, start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.highlighted) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(11.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(colors.primary)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            item.label,
                            color = if (item.highlighted) colors.primary else colors.primary.copy(alpha = 0.78f),
                            fontSize = 11.5.sp,
                            fontWeight = if (item.highlighted) FontWeight.Bold else FontWeight.SemiBold
                        )
                    }
                }
                is AgendaFeedItem.Row -> {
                    AgendaEventRow(
                        event = item.event,
                        prefix = item.prefix,
                        prefixWidthDp = item.prefixWidthDp,
                        highlighted = item.highlighted,
                        onRequestMoveToHabit = onRequestMoveToHabit
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgendaEventRow(
    event: AgendaEvent,
    prefix: String,
    prefixWidthDp: Int,
    highlighted: Boolean,
    onRequestMoveToHabit: (AgendaEvent) -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (highlighted) colors.primary.copy(alpha = 0.06f) else Color.Transparent)
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        if (event.isRecurring) {
                            LightspeedHapticEngine.searchHubTick(context)
                            onRequestMoveToHabit(event)
                        }
                    }
                )
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                prefix,
                color = colors.primary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.width(prefixWidthDp.dp)
            )
            Text(
                event.title,
                color = lsColors.textPrimary,
                fontSize = 12.sp,
                fontWeight = if (highlighted) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (event.isRecurring) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Default.Repeat,
                    contentDescription = null,
                    tint = lsColors.textSecondary.copy(alpha = 0.7f),
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    }
}
