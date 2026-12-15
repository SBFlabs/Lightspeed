package com.sbf.lightspeed.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedNotificationListener
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun rememberWeatherSnapshot(refreshSignal: Int = 0): SearchWeatherEngine.WeatherSnapshot {
    val context = LocalContext.current
    val tick by SearchWeatherEngine.liveTickState
    var snapshot by remember(context) { mutableStateOf(SearchWeatherEngine.resolve(context)) }
    LaunchedEffect(context, tick, refreshSignal) {
        snapshot = SearchWeatherEngine.resolve(context)
        withContext(Dispatchers.IO) {
            SearchWeatherEngine.refreshFromBreezyProviderSync(context)
        }
        snapshot = SearchWeatherEngine.resolve(context)
        while (true) {
            delay(30_000L)
            withContext(Dispatchers.IO) {
                SearchWeatherEngine.refreshFromBreezyProviderSync(context)
            }
            snapshot = SearchWeatherEngine.resolve(context)
        }
    }
    DisposableEffect(context) {
        val listener: () -> Unit = { SearchWeatherEngine.liveTickState.intValue++ }
        LightspeedNotificationListener.registerTelemetryListener(listener)
        onDispose { LightspeedNotificationListener.unregisterTelemetryListener(listener) }
    }
    return snapshot
}

/**
 * Continuous geometry-morphing Weather + Date block (`curtain`: 0 -> 1).
 * - At rest (`curtain = 0`) it holds a single stable 54dp height regardless of IME state (zero double-jump).
 * - Tapping consumes the gesture and opens the inline Weather Dashboard or Breezy setup sheet.
 * - As [curtain] rises it continuously narrows and glides into the opposite `<= 40dp` edge rail.
 */
@Composable
fun WeatherDateMorph(
    curtain: Float,
    invokedFromLeft: Boolean,
    fullWidth: Dp,
    railWidth: Dp = 38.dp,
    onHeaderClick: (SearchWeatherEngine.WeatherSnapshot) -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val snap = rememberWeatherSnapshot()
    val fullBodyAlpha = (1f - curtain * 1.6f).coerceIn(0f, 1f)
    val compactRailAlpha = ((curtain - 0.2f) / 0.8f).coerceIn(0f, 1f)

    Box(Modifier.fillMaxWidth()) {
        if (fullBodyAlpha > 0.01f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = fullBodyAlpha }
                    .clickable(enabled = curtain < 0.5f) { onHeaderClick(snap) }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        SearchWeatherEngine.iconFor(snap),
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            snap.tempLabel ?: snap.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                            color = lsColors.textPrimary,
                            fontSize = if (snap.tempLabel != null) 21.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            snap.subtitle,
                            color = lsColors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            snap.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                            color = lsColors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text(
                            "${snap.date.dayOfMonth} ${snap.date.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}",
                            color = lsColors.textSecondary,
                            fontSize = 12.sp
                        )
                        snap.hijriLabel.takeIf { it.isNotBlank() }?.let { secDate ->
                            Text(
                                secDate,
                                color = lsColors.textSecondary.copy(alpha = 0.8f),
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        if (compactRailAlpha > 0.01f) {
            Column(
                Modifier
                    .align(if (invokedFromLeft) Alignment.TopEnd else Alignment.TopStart)
                    .width(railWidth)
                    .graphicsLayer { alpha = compactRailAlpha }
                    .clickable(enabled = curtain >= 0.5f) { onHeaderClick(snap) }
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(SearchWeatherEngine.iconFor(snap), contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                if (snap.tempLabel != null) {
                    Text(
                        snap.tempLabel,
                        color = lsColors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("${snap.date.dayOfMonth}", color = lsColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(snap.date.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = lsColors.textSecondary, fontSize = 9.sp, maxLines = 1)
                Text(snap.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = lsColors.textSecondary, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}
