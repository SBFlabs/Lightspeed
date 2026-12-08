package com.sbf.lightspeed.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal data class WeatherDetailMetricSpec(
    val labelResId: Int,
    val value: String
)

internal fun extractWeatherDetailMetrics(
    snapshot: SearchWeatherEngine.WeatherSnapshot
): List<WeatherDetailMetricSpec> {
    val details = snapshot.details ?: return emptyList()
    return buildList {
        details.feelsLikeLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_feels_like, it)) }
        if (details.hiLabel != null || details.loLabel != null) {
            val hiLo = listOfNotNull(details.hiLabel, details.loLabel).joinToString(" / ")
            add(WeatherDetailMetricSpec(R.string.search_weather_hi_lo, hiLo))
        }
        details.humidityPct?.let { add(WeatherDetailMetricSpec(R.string.search_weather_humidity, "$it%")) }
        details.windLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_wind, it)) }
        details.precipProbPct?.let { add(WeatherDetailMetricSpec(R.string.search_weather_precip, "$it%")) }
        details.uvIndexLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_uv, it)) }
        details.pressureLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_pressure, it)) }
        details.dewPointLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_dew_point, it)) }
        details.visibilityLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_visibility, it)) }
        details.aqiLabel?.let { add(WeatherDetailMetricSpec(R.string.search_weather_aqi, it)) }
    }
}

/**
 * Inline overlay sheet host for Search Hub (`TYPE_ACCESSIBILITY_OVERLAY` safe: zero WindowManager Dialogs).
 */
@Composable
fun SearchWeatherInlineSheet(
    snapshot: SearchWeatherEngine.WeatherSnapshot,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val isLive = snapshot.tier != SearchWeatherEngine.WeatherTier.TIER3_OFFLINE
    val shape = RoundedCornerShape(18.dp)

    InlineSheetScrim(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .clip(shape)
                .background(lsColors.dialogSurface)
                .border(0.8.dp, lsColors.borderSubtle, shape)
                .pointerInput(Unit) { detectTapGestures { /* consume sheet taps */ } }
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    SearchWeatherEngine.iconFor(snapshot),
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        snapshot.tempLabel ?: snapshot.subtitle,
                        color = lsColors.textPrimary,
                        fontSize = if (isLive) 22.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        snapshot.subtitle,
                        color = lsColors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = lsString(R.string.search_weather_open_settings),
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = lsString(R.string.search_close),
                        tint = lsColors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.7f), thickness = 0.6.dp)
            Spacer(Modifier.height(10.dp))

            if (isLive) {
                LiveWeatherDashboardBody(snapshot = snapshot)
            } else {
                OfflineSkyDetailBody(snapshot = snapshot)
            }
        }
    }
}

@Composable
private fun LiveWeatherDashboardBody(
    snapshot: SearchWeatherEngine.WeatherSnapshot
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val details = snapshot.details
    val tnumBody = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")

    // Compact telemetry grid separated by hairlines
    val metrics = extractWeatherDetailMetrics(snapshot)

    if (metrics.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            metrics.chunked(2).forEach { pair ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pair.forEach { metric ->
                        Column(Modifier.weight(1f)) {
                            Text(lsString(metric.labelResId), color = lsColors.textSecondary, fontSize = 11.sp, maxLines = 1)
                            Text(
                                metric.value,
                                color = lsColors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = tnumBody,
                                maxLines = 1
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
            }
        }
    } else {
        // Tier 2 Notification weather: show parsed condition, date, and provider summary
        val dateLine = "${snapshot.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}, ${snapshot.date.dayOfMonth} ${snapshot.date.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(snapshot.subtitle, color = lsColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(dateLine, color = lsColors.textSecondary, fontSize = 12.5.sp)
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    }

    if (details != null && details.hourly.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            lsString(R.string.search_weather_hourly),
            color = colors.primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(details.hourly, key = { "${it.timeLabel}_${it.tempLabel}" }) { h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(h.timeLabel, color = lsColors.textSecondary, fontSize = 11.sp, style = tnumBody)
                    Spacer(Modifier.height(4.dp))
                    Icon(
                        if (h.isCloudy) Icons.Default.Cloud else Icons.Default.WbSunny,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(h.tempLabel, color = lsColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = tnumBody)
                    h.precipProbPct?.takeIf { it > 0 }?.let { pct ->
                        Text("$pct%", color = lsColors.accentInfo, fontSize = 10.sp, style = tnumBody)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    }

    if (details != null && details.daily.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(
            lsString(R.string.search_weather_daily),
            color = colors.primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        details.daily.forEach { d ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(d.dayLabel, color = lsColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(54.dp))
                Icon(
                    if (d.isCloudy) Icons.Default.Cloud else Icons.Default.WbSunny,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    d.precipProbPct?.takeIf { it > 0 }?.let { "$it%" }.orEmpty(),
                    color = lsColors.accentInfo,
                    fontSize = 11.sp,
                    style = tnumBody,
                    modifier = Modifier.weight(1f)
                )
                Text(d.loLabel, color = lsColors.textSecondary, fontSize = 12.5.sp, style = tnumBody)
                Spacer(Modifier.width(8.dp))
                Text(d.hiLabel, color = lsColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = tnumBody)
            }
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.4f), thickness = 0.5.dp)
        }
    }

    Spacer(Modifier.height(10.dp))
    Text(
        SearchWeatherEngine.formatTierLabel(snapshot),
        color = lsColors.textSecondary,
        fontSize = 11.5.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun OfflineSkyDetailBody(
    snapshot: SearchWeatherEngine.WeatherSnapshot
) {
    val lsColors = LightspeedStyle.colors
    val dateLine = "${snapshot.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}, ${snapshot.date.dayOfMonth} ${snapshot.date.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${snapshot.date.year}"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(dateLine, color = lsColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        snapshot.hijriLabel.takeIf { it.isNotBlank() }?.let { hijri ->
            Text(hijri, color = lsColors.textSecondary, fontSize = 12.5.sp)
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
        Spacer(Modifier.height(2.dp))
        Text(
            SearchWeatherEngine.formatTierLabel(snapshot),
            color = lsColors.textSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MoveToHabitInlineSheet(
    event: AgendaEvent,
    onConfirmMove: () -> Unit,
    onOpenInCalendar: () -> Unit,
    onDismiss: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    var moved by remember(event.id, event.beginMs) { mutableStateOf(false) }
    val allDayLabel = lsString(R.string.search_agenda_all_day)
    val timeLabel = remember(event.beginMs, event.allDay, allDayLabel) {
        if (event.allDay) allDayLabel
        else Instant.ofEpochMilli(event.beginMs).atZone(ZoneId.systemDefault()).toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))
    }

    InlineSheetScrim(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(lsColors.dialogSurface)
                .border(0.8.dp, lsColors.borderSubtle, shape)
                .pointerInput(Unit) { detectTapGestures { /* consume sheet taps */ } }
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Repeat, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    lsString(if (moved) R.string.search_agenda_moved_title else R.string.search_agenda_move_habit_title),
                    color = lsColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${event.title} · $timeLabel",
                color = colors.primary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                lsString(if (moved) R.string.search_agenda_moved_desc else R.string.search_agenda_move_habit_desc),
                color = lsColors.textSecondary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(14.dp))
            if (!moved) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeckButton(modifier = Modifier.weight(1f), onClick = onDismiss) {
                        Text(lsString(R.string.search_cancel), fontSize = 12.sp)
                    }
                    DeckButton(isActive = true, modifier = Modifier.weight(1f), onClick = {
                        onConfirmMove()
                        moved = true
                    }) {
                        Text(lsString(R.string.search_agenda_move_habit_btn), fontSize = 12.sp, maxLines = 1)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DeckButton(modifier = Modifier.weight(1f), onClick = onOpenInCalendar) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(lsString(R.string.search_agenda_open_calendar), fontSize = 12.sp, maxLines = 1)
                    }
                    DeckButton(isActive = true, modifier = Modifier.weight(1f), onClick = onDismiss) {
                        Text(lsString(R.string.search_close), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineSheetScrim(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
