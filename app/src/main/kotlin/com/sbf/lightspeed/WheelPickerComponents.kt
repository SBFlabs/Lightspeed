package com.sbf.lightspeed

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/**
 * Shared wheel-picker math, formatters, and Compose drum column reused across
 * Category Cruise Countdown Manual mode and Search Hub Actions recurrence composer.
 */
object WheelPickerFormatters {
    /** Wraps [value] circularly within `[minInclusive, maxInclusive]`. */
    fun wrapRange(value: Int, minInclusive: Int, maxInclusive: Int): Int {
        val span = (maxInclusive - minInclusive + 1).coerceAtLeast(1)
        val offset = (((value - minInclusive) % span) + span) % span
        return minInclusive + offset
    }

    /** Formats a 1-based month (`1..12`) as a 3-letter localized short month (`Jan`..`Dec`). */
    fun formatShortMonth(monthOneBased: Int, locale: Locale = Locale.getDefault()): String {
        val m = Month.of(monthOneBased.coerceIn(1, 12))
        return m.getDisplayName(TextStyle.SHORT, locale).trim().trimEnd('.').take(3)
    }

    /** Formats a 1-based day of month (`1..31`) as plain 2-digit numeric (`01`..`31`, no ordinal suffix). */
    fun formatTwoDigitDay(day: Int, locale: Locale = Locale.getDefault()): String =
        String.format(locale, "%02d", day.coerceIn(1, 31))

    /** Formats a numeric wheel value (`0..59`) as 2 digits (`00`..`59`). */
    fun formatTwoDigitNumber(value: Int, locale: Locale = Locale.getDefault()): String =
        String.format(locale, "%02d", value.coerceAtLeast(0))

    /** Formats a 1-based ISO day of week (`1=Mon..7=Sun`) as a short localized label. */
    fun formatShortWeekday(dayOfWeekOneBased: Int, locale: Locale = Locale.getDefault()): String =
        DayOfWeek.of(dayOfWeekOneBased.coerceIn(1, 7))
            .getDisplayName(TextStyle.SHORT, locale)
            .trim()
            .trimEnd('.')

    /** Returns the exact day count for [year] and 1-based [monthOneBased] (leap-year aware). */
    fun daysInMonth(year: Int, monthOneBased: Int): Int =
        YearMonth.of(year, monthOneBased.coerceIn(1, 12)).lengthOfMonth()

    /** Checks Android's system 12-hour vs. 24-hour clock format preference. */
    fun is24Hour(context: Context): Boolean = DateFormat.is24HourFormat(context)

    /** Converts 24-hour (`0..23`) to 12-hour display (`1..12`). */
    fun to12Hour(hour24: Int): Int {
        val h = hour24.coerceIn(0, 23) % 12
        return if (h == 0) 12 else h
    }

    /** Returns `true` for PM (`12..23`), `false` for AM (`0..11`). */
    fun isPm(hour24: Int): Boolean = hour24.coerceIn(0, 23) >= 12

    /** Converts 12-hour (`1..12`) + [isPm] back to 24-hour (`0..23`). */
    fun from12Hour(hour12: Int, isPm: Boolean): Int {
        val h = hour12.coerceIn(1, 12) % 12
        return if (isPm) h + 12 else h
    }

    /** Formats a clock time respecting 12h (`h:mm AM/PM`) vs 24h (`HH:mm`). */
    fun formatTime(hour24: Int, minute: Int, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
        val h = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return if (is24Hour) {
            String.format(locale, "%02d:%02d", h, m)
        } else {
            val h12 = to12Hour(h)
            val suffix = if (isPm(h)) "PM" else "AM"
            String.format(locale, "%d:%02d %s", h12, m, suffix)
        }
    }

    fun formatTime(context: Context, hour24: Int, minute: Int, locale: Locale = Locale.getDefault()): String =
        formatTime(hour24, minute, is24Hour(context), locale)

    /** Compact hour label for 4-wheel drums (`00`..`23` in 24h; `12a`..`11p` in 12h). */
    fun formatCompactHour(hour24: Int, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
        val h = hour24.coerceIn(0, 23)
        return if (is24Hour) {
            String.format(locale, "%02d", h)
        } else {
            val suffix = if (isPm(h)) "p" else "a"
            "${to12Hour(h)}$suffix"
        }
    }

    /** Formats an epoch timestamp with date + time respecting 12h/24h system clock format. */
    fun formatDateTime(
        epochMs: Long,
        is24Hour: Boolean,
        includeYear: Boolean = true,
        locale: Locale = Locale.getDefault()
    ): String {
        val pattern = when {
            includeYear && is24Hour -> "EEE, MMM d, yyyy · HH:mm"
            includeYear && !is24Hour -> "EEE, MMM d, yyyy · h:mm a"
            !includeYear && is24Hour -> "EEE, MMM d · HH:mm"
            else -> "EEE, MMM d · h:mm a"
        }
        return SimpleDateFormat(pattern, locale).format(Date(epochMs))
    }
}

/**
 * In-overlay Compose drum wheel column matching the Countdown modal drum styling.
 * Supports vertical drag stepping and tap-above/tap-below stepping with zero Dialog/Popup windows.
 */
@Composable
fun LightspeedWheelColumn(
    label: String,
    value: Int,
    minValue: Int,
    maxValue: Int,
    onValueChange: (Int) -> Unit,
    formatter: (Int) -> String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val stepPx = with(LocalDensity.current) { 22.dp.toPx() }
    var accumDy by remember { mutableFloatStateOf(0f) }
    var isActive by remember { mutableStateOf(false) }

    val currentVal by rememberUpdatedState(value)
    val currentMin by rememberUpdatedState(minValue)
    val currentMax by rememberUpdatedState(maxValue)
    val currentOnChange by rememberUpdatedState(onValueChange)

    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (isActive) colors.primary.copy(alpha = 0.14f)
                else lsColors.textPrimary.copy(alpha = 0.05f)
            )
            .border(
                width = if (isActive) 1.dp else 0.7.dp,
                color = if (isActive) colors.primary else lsColors.borderSubtle,
                shape = shape
            )
            .pointerInput(minValue, maxValue) {
                detectVerticalDragGestures(
                    onDragStart = {
                        isActive = true
                        accumDy = 0f
                    },
                    onDragEnd = {
                        isActive = false
                        accumDy = 0f
                    },
                    onDragCancel = {
                        isActive = false
                        accumDy = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        accumDy += dragAmount
                        if (kotlin.math.abs(accumDy) >= stepPx) {
                            val steps = (-accumDy / stepPx).toInt()
                            accumDy += steps * stepPx
                            if (steps != 0) {
                                val next = WheelPickerFormatters.wrapRange(
                                    currentVal + steps,
                                    currentMin,
                                    currentMax
                                )
                                LightspeedHapticEngine.tick(context)
                                currentOnChange(next)
                            }
                        }
                    }
                )
            }
            .pointerInput(minValue, maxValue) {
                detectTapGestures { offset ->
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val delta = when {
                        offset.y < h * 0.36f -> -1
                        offset.y > h * 0.64f -> +1
                        else -> 0
                    }
                    if (delta != 0) {
                        val next = WheelPickerFormatters.wrapRange(
                            currentVal + delta,
                            currentMin,
                            currentMax
                        )
                        LightspeedHapticEngine.tick(context)
                        currentOnChange(next)
                    }
                }
            }
            .padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = if (isActive) colors.primary else lsColors.textSecondary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        val prevVal = WheelPickerFormatters.wrapRange(value - 1, minValue, maxValue)
        val nextVal = WheelPickerFormatters.wrapRange(value + 1, minValue, maxValue)

        Text(
            text = formatter(prevVal),
            color = lsColors.textSecondary.copy(alpha = 0.55f),
            fontSize = 11.sp,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        val pillShape = RoundedCornerShape(6.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(pillShape)
                .background(colors.primary.copy(alpha = 0.16f))
                .border(0.7.dp, colors.primary.copy(alpha = 0.38f), pillShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formatter(value),
                color = lsColors.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
        Text(
            text = formatter(nextVal),
            color = lsColors.textSecondary.copy(alpha = 0.55f),
            fontSize = 11.sp,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
