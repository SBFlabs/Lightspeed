package com.sbf.lightspeed.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedWheelColumn
import com.sbf.lightspeed.R
import com.sbf.lightspeed.WheelPickerFormatters
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.DeckSwitch
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Shared inline in-overlay Sort flyout (zero DropdownMenu/Popup/Dialog inside TYPE_ACCESSIBILITY_OVERLAY). */
@Composable
internal fun <T> InlineSortFlyout(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
            .clip(shape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.7.dp, lsColors.borderSubtle, shape)
            .padding(4.dp)
    ) {
        options.forEachIndexed { idx, (value, label) ->
            val isSelected = value == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) colors.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    color = if (isSelected) colors.primary else lsColors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            if (idx < options.lastIndex) {
                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.35f), thickness = 0.5.dp)
            }
        }
    }
}

/**
 * Unified inline Actions & Recurrence composer inside Search Hub.
 * Reuses [LightspeedWheelColumn] (3-letter month, plain numeric 01..31 day, 00..23 hour, 00..59 min)
 * with zero Dialog/DatePickerDialog/TimePickerDialog inside TYPE_ACCESSIBILITY_OVERLAY.
 */
@Composable
internal fun ActionItemInlineAddPanel(
    initialItem: ActionItem? = null,
    seedTitle: String = "",
    seedSignal: Int = 0,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        recurrence: ActionRecurrenceMode,
        dayPhase: HabitDayPhase,
        dayOfWeek: Int?,
        month: Int?,
        dayOfMonth: Int?,
        reminderMs: Long?,
        notifIcon: String?,
        notifAccent: String?,
        notifBehavior: String?,
        notifCustomText: String?
    ) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val is24Hour = remember(context) { WheelPickerFormatters.is24Hour(context) }
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val nowZdt = remember(initialItem?.id, seedSignal) {
        initialItem?.reminderAtMs?.let {
            java.time.ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(it), ZoneId.systemDefault())
        } ?: ZonedDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
    }

    var title by remember(initialItem?.id, seedSignal) {
        mutableStateOf(initialItem?.title ?: seedTitle)
    }
    var recurrence by remember(initialItem?.id) { mutableStateOf(initialItem?.effectiveRecurrence() ?: ActionRecurrenceMode.ONE_TIME) }
    var dayPhase by remember(initialItem?.id) { mutableStateOf(initialItem?.dayPhase ?: HabitDayPhase.ANYTIME) }
    var scheduleEnabled by remember(initialItem?.id) { mutableStateOf(initialItem?.reminderAtMs != null) }

    var wheelMonth by remember(initialItem?.id) { mutableIntStateOf(initialItem?.anchorMonth ?: nowZdt.monthValue) }
    var wheelDay by remember(initialItem?.id) { mutableIntStateOf(initialItem?.anchorDayOfMonth ?: nowZdt.dayOfMonth) }
    var wheelHour by remember(initialItem?.id) { mutableIntStateOf(nowZdt.hour) }
    var wheelMin by remember(initialItem?.id) { mutableIntStateOf(nowZdt.minute) }
    var selectedDow by remember(initialItem?.id) { mutableIntStateOf(initialItem?.anchorDayOfWeek ?: nowZdt.dayOfWeek.value) }
    var notifIcon by remember(initialItem?.id) { mutableStateOf(HabitNotifIcon.fromWire(initialItem?.notifIcon)) }
    var notifAccent by remember(initialItem?.id) { mutableStateOf(HabitNotifAccent.fromWire(initialItem?.notifAccent)) }
    var notifBehavior by remember(initialItem?.id) { mutableStateOf(HabitNotifBehavior.fromWire(initialItem?.notifBehavior)) }
    var notifCustomText by remember(initialItem?.id) { mutableStateOf(initialItem?.notifCustomText.orEmpty()) }

    fun computeTargetMs(): Long? {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val time = LocalTime.of(wheelHour.coerceIn(0, 23), wheelMin.coerceIn(0, 59))
        return when (recurrence) {
            ActionRecurrenceMode.ONE_TIME -> {
                if (!scheduleEnabled) return null
                var year = now.year
                val maxDom = WheelPickerFormatters.daysInMonth(year, wheelMonth)
                var candidate = ZonedDateTime.of(LocalDate.of(year, wheelMonth, wheelDay.coerceIn(1, maxDom)), time, zone)
                if (!candidate.isAfter(now)) {
                    year += 1
                    val nextMaxDom = WheelPickerFormatters.daysInMonth(year, wheelMonth)
                    candidate = ZonedDateTime.of(LocalDate.of(year, wheelMonth, wheelDay.coerceIn(1, nextMaxDom)), time, zone)
                }
                candidate.toInstant().toEpochMilli()
            }
            ActionRecurrenceMode.DAILY -> {
                if (!scheduleEnabled) return null
                var candidate = ZonedDateTime.of(now.toLocalDate(), time, zone)
                if (!candidate.isAfter(now)) candidate = candidate.plusDays(1)
                candidate.toInstant().toEpochMilli()
            }
            ActionRecurrenceMode.WEEKLY -> {
                val dow = DayOfWeek.of(selectedDow.coerceIn(1, 7))
                var candidateDate = now.toLocalDate().with(TemporalAdjusters.nextOrSame(dow))
                var candidate = ZonedDateTime.of(candidateDate, time, zone)
                if (!candidate.isAfter(now)) {
                    candidateDate = candidateDate.plusWeeks(1)
                    candidate = ZonedDateTime.of(candidateDate, time, zone)
                }
                candidate.toInstant().toEpochMilli()
            }
            ActionRecurrenceMode.MONTHLY -> {
                var ym = YearMonth.from(now)
                var candidate = ZonedDateTime.of(ym.atDay(wheelDay.coerceIn(1, ym.lengthOfMonth())), time, zone)
                if (!candidate.isAfter(now)) {
                    ym = ym.plusMonths(1)
                    candidate = ZonedDateTime.of(ym.atDay(wheelDay.coerceIn(1, ym.lengthOfMonth())), time, zone)
                }
                candidate.toInstant().toEpochMilli()
            }
            ActionRecurrenceMode.YEARLY -> {
                var year = now.year
                var ym = YearMonth.of(year, wheelMonth.coerceIn(1, 12))
                var candidate = ZonedDateTime.of(ym.atDay(wheelDay.coerceIn(1, ym.lengthOfMonth())), time, zone)
                if (!candidate.isAfter(now)) {
                    year += 1
                    ym = YearMonth.of(year, wheelMonth.coerceIn(1, 12))
                    candidate = ZonedDateTime.of(ym.atDay(wheelDay.coerceIn(1, ym.lengthOfMonth())), time, zone)
                }
                candidate.toInstant().toEpochMilli()
            }
        }
    }

    val panelShape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(panelShape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.7.dp, lsColors.borderSubtle, panelShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val inputShape = RoundedCornerShape(8.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(inputShape)
                .background(lsColors.textPrimary.copy(alpha = 0.05f))
                .border(0.7.dp, lsColors.borderSubtle, inputShape)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (title.isEmpty()) Text(lsString(R.string.search_task_title_hint), color = lsColors.textSecondary, fontSize = 13.sp)
            BasicTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = lsColors.textPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }

        val modeOptions = listOf(
            ActionRecurrenceMode.ONE_TIME to R.string.search_rec_one_time,
            ActionRecurrenceMode.DAILY to R.string.search_rec_daily,
            ActionRecurrenceMode.WEEKLY to R.string.search_rec_weekly,
            ActionRecurrenceMode.MONTHLY to R.string.search_rec_monthly,
            ActionRecurrenceMode.YEARLY to R.string.search_rec_yearly
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            modeOptions.forEach { (mode, res) ->
                val active = recurrence == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) colors.primary.copy(alpha = 0.22f) else lsColors.textPrimary.copy(alpha = 0.05f))
                        .border(0.6.dp, if (active) colors.primary.copy(alpha = 0.7f) else lsColors.borderSubtle, RoundedCornerShape(8.dp))
                        .clickable {
                            recurrence = mode
                            if (mode == ActionRecurrenceMode.WEEKLY || mode == ActionRecurrenceMode.MONTHLY || mode == ActionRecurrenceMode.YEARLY) {
                                scheduleEnabled = true
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = lsString(res),
                        color = if (active) colors.primary else lsColors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        if (recurrence == ActionRecurrenceMode.DAILY) {
            val phases = listOf(
                HabitDayPhase.MORNING to R.string.search_habit_phase_morning,
                HabitDayPhase.AFTERNOON to R.string.search_habit_phase_afternoon,
                HabitDayPhase.NIGHT to R.string.search_habit_phase_night,
                HabitDayPhase.ANYTIME to R.string.search_habit_phase_anytime
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                phases.forEach { (p, res) ->
                    DeckButton(isActive = dayPhase == p, modifier = Modifier.weight(1f), onClick = { dayPhase = p }) {
                        Text(lsString(res), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (recurrence == ActionRecurrenceMode.WEEKLY) {
            val startDow = remember(context) {
                when (com.sbf.lightspeed.system.LightspeedUsageWindows.weekStartDay(context)) {
                    java.util.Calendar.SATURDAY -> 6
                    java.util.Calendar.SUNDAY -> 7
                    else -> 1
                }
            }
            val orderedDows = remember(startDow) { (0..6).map { ((startDow - 1 + it) % 7) + 1 } }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (dow in orderedDows) {
                    val active = selectedDow == dow
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) colors.primary.copy(alpha = 0.22f) else lsColors.textPrimary.copy(alpha = 0.05f))
                            .border(0.6.dp, if (active) colors.primary.copy(alpha = 0.7f) else lsColors.borderSubtle, RoundedCornerShape(7.dp))
                            .clickable { selectedDow = dow }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = WheelPickerFormatters.formatShortWeekday(dow),
                            color = if (active) colors.primary else lsColors.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (recurrence == ActionRecurrenceMode.ONE_TIME || recurrence == ActionRecurrenceMode.DAILY) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = lsString(R.string.search_task_toggle_reminder),
                    color = lsColors.textPrimary,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f)
                )
                DeckSwitch(checked = scheduleEnabled, onCheckedChange = { scheduleEnabled = it })
            }
        }

        if (scheduleEnabled || recurrence == ActionRecurrenceMode.WEEKLY || recurrence == ActionRecurrenceMode.MONTHLY || recurrence == ActionRecurrenceMode.YEARLY) {
            val showMonthWheel = recurrence == ActionRecurrenceMode.ONE_TIME || recurrence == ActionRecurrenceMode.YEARLY
            val showDayWheel = recurrence == ActionRecurrenceMode.ONE_TIME || recurrence == ActionRecurrenceMode.MONTHLY || recurrence == ActionRecurrenceMode.YEARLY
            val maxDayForWheel = when (recurrence) {
                ActionRecurrenceMode.YEARLY -> WheelPickerFormatters.daysInMonth(2024, wheelMonth)
                ActionRecurrenceMode.ONE_TIME -> WheelPickerFormatters.daysInMonth(nowZdt.year, wheelMonth)
                else -> 31
            }
            if (wheelDay > maxDayForWheel) wheelDay = maxDayForWheel

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showMonthWheel) {
                    LightspeedWheelColumn(
                        label = lsString(R.string.search_wheel_month),
                        value = wheelMonth,
                        minValue = 1,
                        maxValue = 12,
                        onValueChange = { wheelMonth = it },
                        formatter = { WheelPickerFormatters.formatShortMonth(it) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showDayWheel) {
                    LightspeedWheelColumn(
                        label = lsString(R.string.search_wheel_day),
                        value = wheelDay.coerceIn(1, maxDayForWheel),
                        minValue = 1,
                        maxValue = maxDayForWheel,
                        onValueChange = { wheelDay = it },
                        formatter = { WheelPickerFormatters.formatTwoDigitDay(it) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (is24Hour) {
                    LightspeedWheelColumn(
                        label = lsString(R.string.search_wheel_hour),
                        value = wheelHour,
                        minValue = 0,
                        maxValue = 23,
                        onValueChange = { wheelHour = it },
                        formatter = { WheelPickerFormatters.formatTwoDigitNumber(it) },
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    val hour12 = WheelPickerFormatters.to12Hour(wheelHour)
                    val pm = WheelPickerFormatters.isPm(wheelHour)
                    LightspeedWheelColumn(
                        label = lsString(R.string.search_wheel_hour),
                        value = hour12,
                        minValue = 1,
                        maxValue = 12,
                        onValueChange = { next12 -> wheelHour = WheelPickerFormatters.from12Hour(next12, pm) },
                        formatter = { it.toString() },
                        modifier = Modifier.weight(1f)
                    )
                }
                LightspeedWheelColumn(
                    label = lsString(R.string.search_wheel_min),
                    value = wheelMin,
                    minValue = 0,
                    maxValue = 59,
                    onValueChange = { wheelMin = it },
                    formatter = { WheelPickerFormatters.formatTwoDigitNumber(it) },
                    modifier = Modifier.weight(1f)
                )
                if (!is24Hour) {
                    val pmIdx = if (WheelPickerFormatters.isPm(wheelHour)) 1 else 0
                    LightspeedWheelColumn(
                        label = lsString(R.string.search_wheel_period),
                        value = pmIdx,
                        minValue = 0,
                        maxValue = 1,
                        onValueChange = { nextPm ->
                            wheelHour = WheelPickerFormatters.from12Hour(WheelPickerFormatters.to12Hour(wheelHour), nextPm == 1)
                        },
                        formatter = { if (it == 1) "PM" else "AM" },
                        modifier = Modifier.weight(0.85f)
                    )
                }
            }

            InlineNotificationStyleEditor(
                notifIcon = notifIcon,
                notifAccent = notifAccent,
                notifBehavior = notifBehavior,
                notifCustomText = notifCustomText,
                onIconChange = { notifIcon = it },
                onAccentChange = { notifAccent = it },
                onBehaviorChange = { notifBehavior = it },
                onCustomTextChange = { notifCustomText = it }
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeckButton(modifier = Modifier.weight(1f), onClick = onDismiss) {
                Text(lsString(R.string.search_cancel), fontSize = 12.sp)
            }
            DeckButton(
                isActive = true,
                isEnabled = title.isNotBlank(),
                modifier = Modifier.weight(1f),
                onClick = {
                    val dow = if (recurrence == ActionRecurrenceMode.WEEKLY) selectedDow else null
                    val month = if (recurrence == ActionRecurrenceMode.YEARLY) wheelMonth else null
                    val dom = if (recurrence == ActionRecurrenceMode.MONTHLY || recurrence == ActionRecurrenceMode.YEARLY) wheelDay else null
                    onSave(
                        title.trim(),
                        recurrence,
                        dayPhase,
                        dow,
                        month,
                        dom,
                        computeTargetMs(),
                        notifIcon.wire,
                        notifAccent.wire,
                        notifBehavior.wire,
                        notifCustomText.trim()
                    )
                }
            ) {
                Text(lsString(R.string.search_save), fontSize = 12.sp)
            }
        }
    }
}
