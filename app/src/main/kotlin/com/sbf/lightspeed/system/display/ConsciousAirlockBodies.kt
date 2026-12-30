package com.sbf.lightspeed.system.display

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPermissionIntents
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Presentation bodies for Astrogation Airlock styles (Standard & Meditative) and shared
 * usage-telemetry summary strip. Split from [ConsciousAirlockContent] for modular readability.
 */
@Composable
internal fun MeditativeAirlockBody(
    service: Context,
    isReady: Boolean,
    isLandscape: Boolean,
    calmProgress: Float,
    calmBreath: Float,
    waitPromptText: String,
    readyPromptText: String,
    appLabel: String,
    hasUsageAccess: Boolean,
    appTimeText: String,
    categoryTitle: String,
    sectorTimeText: String,
    openCount24h: Int,
    airlockAccent: Color,
    airlockBorder: Color,
    onToggleWindowMode: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    // Stable minimum height keeps the overlay card rock-solid with zero resize jump between Stage 1 and Stage 2.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (isLandscape) 112.dp else 178.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isReady,
            transitionSpec = {
                fadeIn(animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(animationSpec = tween(240, easing = FastOutSlowInEasing))
            },
            label = "meditative_stage"
        ) { stage2 ->
            if (!stage2) {
                // Stage 1: ONLY the prominent reflection question + slow calm progress line (no numbers/clutter).
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (isLandscape) 4.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 14.dp else 20.dp)
                ) {
                    Text(
                        text = waitPromptText,
                        color = Color.White,
                        fontSize = if (isLandscape) 17.sp else 19.sp,
                        lineHeight = if (isLandscape) 23.sp else 27.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(calmProgress.coerceIn(0.03f, 1f))
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(airlockAccent.copy(alpha = 0.45f + 0.50f * calmBreath))
                        )
                    }
                }
            } else {
                // Stage 2: Calmly reveal app identity, tally counter, and usage telemetry.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 10.dp)
                ) {
                    Text(
                        text = appLabel.uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (isLandscape) 16.sp else 18.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.07f))
                            .border(0.8.dp, airlockBorder.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = lsString(R.string.airlock_meditative_opens_tally, openCount24h),
                            color = airlockAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }

                    AirlockTelemetrySummaryBlock(
                        service = service,
                        hasUsageAccess = hasUsageAccess,
                        appTimeText = appTimeText,
                        categoryTitle = categoryTitle,
                        sectorTimeText = sectorTimeText,
                        airlockAccent = airlockAccent,
                        centered = true,
                        onToggleWindowMode = onToggleWindowMode
                    )

                    Text(
                        text = readyPromptText,
                        color = lsColors.textSecondary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun StandardAirlockBody(
    service: Context,
    isLandscape: Boolean,
    isArabic: Boolean,
    secondsLeft: Int,
    appLabel: String,
    hasUsageAccess: Boolean,
    appTimeText: String,
    categoryTitle: String,
    sectorTimeText: String,
    waitPromptText: String,
    readyPromptText: String,
    airlockAccent: Color,
    airlockBorder: Color,
    onToggleWindowMode: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val countdownText = formatAirlockCountdownLabel(secondsLeft)
    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 92.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = appLabel.uppercase(),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                AirlockTelemetrySummaryBlock(
                    service = service,
                    hasUsageAccess = hasUsageAccess,
                    appTimeText = appTimeText,
                    categoryTitle = categoryTitle,
                    sectorTimeText = sectorTimeText,
                    airlockAccent = airlockAccent,
                    centered = false,
                    onToggleWindowMode = onToggleWindowMode
                )
                Text(
                    text = if (secondsLeft > 0) waitPromptText else readyPromptText,
                    color = lsColors.textSecondary,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .widthIn(min = 104.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, airlockBorder.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (secondsLeft > 0) countdownText else lsString(R.string.airlock_ready),
                    color = airlockAccent,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    } else {
        Text(
            text = appLabel.uppercase(),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        AirlockTelemetrySummaryBlock(
            service = service,
            hasUsageAccess = hasUsageAccess,
            appTimeText = appTimeText,
            categoryTitle = categoryTitle,
            sectorTimeText = sectorTimeText,
            airlockAccent = airlockAccent,
            centered = true,
            onToggleWindowMode = onToggleWindowMode
        )

        Box(
            modifier = Modifier
                .widthIn(min = 172.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.2.dp, airlockBorder.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                .padding(horizontal = 24.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (secondsLeft > 0) "✦  $countdownText  ✦" else lsString(R.string.airlock_ready_wide),
                color = airlockAccent,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = if (isArabic) 0.sp else 1.2.sp,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (secondsLeft > 0) waitPromptText else readyPromptText,
                color = lsColors.textSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun AirlockTelemetrySummaryBlock(
    service: Context,
    hasUsageAccess: Boolean,
    appTimeText: String,
    categoryTitle: String,
    sectorTimeText: String,
    airlockAccent: Color,
    centered: Boolean,
    onToggleWindowMode: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    if (!hasUsageAccess) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (centered) Arrangement.Center else Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(lsColors.accentDanger.copy(alpha = 0.15f))
                .border(1.dp, lsColors.accentDanger.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                .clickable {
                    LightspeedPermissionIntents.openUsageAccessSettings(service)
                }
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = lsString(R.string.airlock_usage_needed),
                color = lsColors.accentDanger,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = lsColors.accentDanger,
                modifier = Modifier.size(13.dp)
            )
        }
    } else {
        Column(
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleWindowMode)
                .padding(horizontal = if (centered) 8.dp else 0.dp, vertical = 2.dp)
        ) {
            Text(
                text = lsString(R.string.airlock_app_time, appTimeText),
                color = lsColors.accentWarn,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = lsString(R.string.airlock_sector_time, categoryTitle, sectorTimeText),
                color = airlockAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

/**
 * Infinity Theme 1: Event Horizon — Pure OLED black void with a precision 36-tick gravitational
 * ring dial sweeping smoothly around the countdown. Zero translucent frost; crisp on OLED & LCD.
 */
@Composable
internal fun EventHorizonAirlockBody(
    service: Context,
    isReady: Boolean,
    isLandscape: Boolean,
    secondsLeft: Int,
    progress: Float,
    appLabel: String,
    hasUsageAccess: Boolean,
    appTimeText: String,
    categoryTitle: String,
    sectorTimeText: String,
    openCount24h: Int,
    waitPromptText: String,
    readyPromptText: String,
    airlockAccent: Color,
    airlockSecondary: Color,
    onToggleWindowMode: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val dialSize = if (isLandscape) 114.dp else 148.dp
    val countdownText = formatAirlockCountdownLabel(secondsLeft)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp)
    ) {
        Box(
            modifier = Modifier.size(dialSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension / 2f - 4.dp.toPx()
                val ringR = outerR - 8.dp.toPx()

                // 36 calibrated precision horizon tick marks
                val tickCount = 36
                for (i in 0 until tickCount) {
                    val angleRad = Math.toRadians((i * 10.0) - 90.0)
                    val isMajor = i % 9 == 0
                    val innerR = outerR - (if (isMajor) 7.dp.toPx() else 3.5.dp.toPx())
                    val tickAlpha = if ((i / tickCount.toFloat()) <= progress) 0.90f else if (isMajor) 0.35f else 0.16f
                    drawLine(
                        color = if ((i / tickCount.toFloat()) <= progress) airlockAccent.copy(alpha = tickAlpha) else Color.White.copy(alpha = tickAlpha),
                        start = Offset(cx + innerR * cos(angleRad).toFloat(), cy + innerR * sin(angleRad).toFloat()),
                        end = Offset(cx + outerR * cos(angleRad).toFloat(), cy + outerR * sin(angleRad).toFloat()),
                        strokeWidth = if (isMajor) 1.8.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Base orbital track
                val arcTopLeft = Offset(cx - ringR, cy - ringR)
                val arcSize = Size(ringR * 2f, ringR * 2f)
                drawArc(
                    color = Color.White.copy(alpha = 0.10f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )

                // Gravitational sweep arc
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to airlockSecondary,
                        0.5f to airlockAccent,
                        1.0f to airlockAccent
                    ),
                    startAngle = -90f,
                    sweepAngle = (progress.coerceIn(0.02f, 1f) * 360f),
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isReady) "00s" else countdownText,
                    color = if (isReady) airlockAccent else Color.White,
                    fontSize = if (isLandscape) 26.sp else 32.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = lsString(R.string.airlock_meditative_opens_tally, openCount24h),
                    color = lsColors.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        Text(
            text = appLabel.uppercase(),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (isLandscape) 15.sp else 17.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        AirlockTelemetrySummaryBlock(
            service = service,
            hasUsageAccess = hasUsageAccess,
            appTimeText = appTimeText,
            categoryTitle = categoryTitle,
            sectorTimeText = sectorTimeText,
            airlockAccent = airlockAccent,
            centered = true,
            onToggleWindowMode = onToggleWindowMode
        )

        Text(
            text = if (isReady) readyPromptText else waitPromptText,
            color = lsColors.textSecondary,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Infinity Theme 2: Monolith — Architectural high-contrast Swiss-instrument layout on opaque deep
 * obsidian with oversized tabular numerals, hairline dividers, and a razor-sharp progress rail.
 */
@Composable
internal fun MonolithAirlockBody(
    service: Context,
    isReady: Boolean,
    isLandscape: Boolean,
    secondsLeft: Int,
    progress: Float,
    appLabel: String,
    hasUsageAccess: Boolean,
    appTimeText: String,
    categoryTitle: String,
    sectorTimeText: String,
    openCount24h: Int,
    waitPromptText: String,
    readyPromptText: String,
    airlockAccent: Color,
    airlockBorder: Color,
    onToggleWindowMode: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val countdownText = formatAirlockCountdownLabel(secondsLeft)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 8.dp else 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = appLabel.uppercase(),
                    color = Color.White,
                    fontSize = if (isLandscape) 17.sp else 20.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = lsString(R.string.airlock_meditative_opens_tally, openCount24h),
                    color = airlockAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Text(
                text = if (isReady) "00s" else countdownText,
                color = if (isReady) airlockAccent else Color.White,
                fontSize = if (isLandscape) 34.sp else 44.sp,
                lineHeight = if (isLandscape) 36.sp else 46.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        // Razor-sharp hairline progress rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(Color.White.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                    .height(3.dp)
                    .background(airlockAccent)
            )
        }

        HorizontalDivider(color = airlockBorder.copy(alpha = 0.28f), thickness = 0.8.dp)

        AirlockTelemetrySummaryBlock(
            service = service,
            hasUsageAccess = hasUsageAccess,
            appTimeText = appTimeText,
            categoryTitle = categoryTitle,
            sectorTimeText = sectorTimeText,
            airlockAccent = airlockAccent,
            centered = false,
            onToggleWindowMode = onToggleWindowMode
        )

        Text(
            text = if (isReady) readyPromptText else waitPromptText,
            color = lsColors.textSecondary,
            fontSize = 11.sp,
            textAlign = TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
