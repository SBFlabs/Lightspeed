package com.sbf.lightspeed.system.display

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedCruiseHudPods
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.resolveCanvasPalette
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPermissionIntents
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin

internal data class AirlockTelemetry(
    val categoryTitle: String,
    val appTimeFormatted: String,
    val sectorTimeFormatted: String,
    val openCount24h: Int
)

private val airlockPromptCycleCounter = AtomicInteger(0)

private val WAIT_PROMPT_RES_IDS = intArrayOf(
    R.string.airlock_prompt_wait,
    R.string.airlock_prompt_wait_2,
    R.string.airlock_prompt_wait_3,
    R.string.airlock_prompt_wait_4,
    R.string.airlock_prompt_wait_5,
    R.string.airlock_prompt_wait_6
)

private val READY_PROMPT_RES_IDS = intArrayOf(
    R.string.airlock_prompt_ready,
    R.string.airlock_prompt_ready_2,
    R.string.airlock_prompt_ready_3
)

@Composable
internal fun ConsciousAirlockContent(
    service: Context,
    packageName: String,
    fallbackLocalOpens24h: Int,
    onToggleWindowModeSync: (Boolean) -> Unit,
    loadTelemetry: (appLabel: String, hasUsageAccess: Boolean, isRolling24h: Boolean) -> AirlockTelemetry,
    onProceed: () -> Unit,
    onAbort: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colorMode = remember {
        service.defaultPrefs().getString(
            LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_COLOR_MODE,
            LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12
        ) ?: LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12
    }
    val deckSnapshot = remember { DeckThemeManager.getSnapshot(service) }
    val resolvedPalette = remember(deckSnapshot, colorMode) {
        deckSnapshot.resolveCanvasPalette(service, colorMode)
    }
    val airlockAccent = Color(resolvedPalette.primaryAccentArgb)
    val airlockSecondary = Color(resolvedPalette.secondaryAccentArgb)
    val airlockBorder = Color(resolvedPalette.borderArgb)
    val airlockVoidBg = androidx.compose.ui.graphics.lerp(
        Color(0xFF04060C),
        Color(resolvedPalette.panelOuterArgb).copy(alpha = 1f),
        0.35f
    ).copy(alpha = 0.96f)
    val airlockCardBg = androidx.compose.ui.graphics.lerp(
        Color(0xFF0C1220),
        Color(resolvedPalette.panelInnerArgb).copy(alpha = 1f),
        0.55f
    ).copy(alpha = 0.92f)
    val proceedTextColor = if (airlockAccent.luminance() > 0.5f) Color.Black else Color.White
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var secondsLeft by remember { mutableIntStateOf(5) }
    val appLabel = remember(packageName) {
        try {
            val pm = service.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            packageName.substringAfterLast('.')
        }
    }

    val localeState = LightspeedLocaleEngine.state
    val isArabic = localeState.primary == LightspeedLocaleEngine.AppLanguage.AR
    val hasUsageAccess = remember { LightspeedUsageStats.hasUsageAccess(service) }
    var isRolling24h by remember {
        val savedMode = service.defaultPrefs().getString(
            LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_WINDOW_MODE,
            LightspeedPreferences.AIRLOCK_WINDOW_MODE_ROLLING_24H
        )
        mutableStateOf(savedMode != LightspeedPreferences.AIRLOCK_WINDOW_MODE_FIXED_TODAY)
    }
    var showInfoHint by remember { mutableStateOf(false) }
    val toggleWindowMode = {
        val next = !isRolling24h
        isRolling24h = next
        onToggleWindowModeSync(next)
    }
    var isTelemetryLoaded by remember(packageName) { mutableStateOf(false) }
    var flipTick by remember { mutableIntStateOf(0) }
    var isFlipPhaseActive by remember(packageName) { mutableStateOf(true) }
    val promptCycleIdx = remember(packageName) { airlockPromptCycleCounter.getAndIncrement() }
    val waitPromptResId = WAIT_PROMPT_RES_IDS[promptCycleIdx % WAIT_PROMPT_RES_IDS.size]
    val readyPromptResId = READY_PROMPT_RES_IDS[promptCycleIdx % READY_PROMPT_RES_IDS.size]

    var telemetry by remember(packageName, hasUsageAccess, localeState, isRolling24h) {
        mutableStateOf(
            AirlockTelemetry(
                categoryTitle = lsString(R.string.airlock_other_sector),
                appTimeFormatted = lsString(if (isRolling24h) R.string.airlock_time_m_24h else R.string.airlock_time_m_today, 0),
                sectorTimeFormatted = lsString(if (isRolling24h) R.string.airlock_time_m_24h else R.string.airlock_time_m_today, 0),
                openCount24h = fallbackLocalOpens24h.coerceAtLeast(1)
            )
        )
    }
    LaunchedEffect(packageName, hasUsageAccess, localeState, isRolling24h) {
        val loaded = withContext(Dispatchers.IO) {
            loadTelemetry(appLabel, hasUsageAccess, isRolling24h)
        }
        telemetry = loaded
        isTelemetryLoaded = true
    }

    LaunchedEffect(packageName) {
        val startUptime = SystemClock.uptimeMillis()
        while (!isTelemetryLoaded || (SystemClock.uptimeMillis() - startUptime) < 380L) {
            delay(16L)
            flipTick++
        }
        isFlipPhaseActive = false
    }

    val categoryTitle = telemetry.categoryTitle
    val appTimeText = if (isFlipPhaseActive && flipTick >= 0) {
        LightspeedCruiseHudPods.scrambleDigits(telemetry.appTimeFormatted, seedOffset = 1)
    } else {
        telemetry.appTimeFormatted
    }
    val sectorTimeText = if (isFlipPhaseActive && flipTick >= 0) {
        LightspeedCruiseHudPods.scrambleDigits(telemetry.sectorTimeFormatted, seedOffset = 2)
    } else {
        telemetry.sectorTimeFormatted
    }
    val openCount24h = telemetry.openCount24h

    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft -= 1
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "starfield")
    val starPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "starPhase"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(airlockVoidBg),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val nebRadius = w.coerceAtLeast(h) * 0.45f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        airlockAccent.copy(alpha = 0.16f),
                        airlockSecondary.copy(alpha = 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = nebRadius
                ),
                radius = nebRadius,
                center = Offset(cx, cy)
            )

            val starCount = 54
            for (i in 0 until starCount) {
                val sx = ((i * 137.5f) % w)
                val sy = ((i * 269.3f) % h)
                val twinkle = (sin(starPhase + i * 0.75f) * 0.35f + 0.65f).coerceIn(0.15f, 1f)
                val r = ((i % 3) + 1.1f) * density * (0.75f + 0.25f * twinkle) / 2f
                val starColor = when (i % 3) {
                    0 -> Color.White.copy(alpha = 0.75f * twinkle)
                    1 -> Color(0xFFC8E4FF).copy(alpha = 0.68f * twinkle)
                    else -> Color(0xFFBAE6FD).copy(alpha = 0.55f * twinkle)
                }
                drawCircle(color = starColor, radius = r, center = Offset(sx, sy))
            }
        }

        Box(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .widthIn(max = if (isLandscape) 520.dp else 380.dp)
                .fillMaxWidth(if (isLandscape) 0.82f else 0.90f)
                .clip(RoundedCornerShape(22.dp))
                .background(airlockCardBg)
                .border(1.2.dp, airlockBorder.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
        ) {
            AirlockClawScarsLayer(
                openCount = openCount24h,
                lowColor = airlockAccent,
                mediumColor = lsColors.accentWarn,
                highColor = lsColors.accentDanger,
                modifier = Modifier.matchParentSize()
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = if (isLandscape) 14.dp else 22.dp)
            ) {
                Text(
                    text = lsString(R.string.airlock_banner),
                    color = airlockAccent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = if (isArabic) 0.sp else 1.8.sp
                )

                if (showInfoHint) {
                    Text(
                        text = lsString(R.string.airlock_info_hint),
                        color = lsColors.textSecondary,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(0.8.dp, airlockBorder.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .clickable { showInfoHint = false }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = appLabel.uppercase(),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                            if (!hasUsageAccess) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(lsColors.accentDanger.copy(alpha = 0.15f))
                                        .border(1.dp, lsColors.accentDanger.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                        .clickable {
                                            LightspeedPermissionIntents.openUsageAccessSettings(service)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = lsString(R.string.airlock_usage_needed),
                                        color = lsColors.accentDanger,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = lsColors.accentDanger,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = toggleWindowMode)
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(
                                        text = lsString(R.string.airlock_app_time, appTimeText),
                                        color = lsColors.accentWarn,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = lsString(R.string.airlock_sector_time, categoryTitle, sectorTimeText),
                                        color = airlockAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Text(
                                text = if (secondsLeft > 0) lsString(waitPromptResId) else lsString(readyPromptResId),
                                color = lsColors.textSecondary,
                                fontSize = 10.5.sp
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, airlockBorder.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (secondsLeft > 0) "0${secondsLeft}s" else lsString(R.string.airlock_ready),
                                color = airlockAccent,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else {
                    Text(
                        text = appLabel.uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center
                    )

                    if (!hasUsageAccess) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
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
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = lsColors.accentDanger,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = toggleWindowMode)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = lsString(R.string.airlock_app_time, appTimeText),
                                color = lsColors.accentWarn,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = lsString(R.string.airlock_sector_time, categoryTitle, sectorTimeText),
                                color = airlockAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.2.dp, airlockBorder.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 28.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (secondsLeft > 0) "✦  0${secondsLeft}s  ✦" else lsString(R.string.airlock_ready_wide),
                            color = airlockAccent,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = if (isArabic) 0.sp else 1.5.sp
                        )
                    }

                    Text(
                        text = if (secondsLeft > 0) lsString(waitPromptResId) else lsString(readyPromptResId),
                        color = lsColors.textSecondary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = onAbort,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x33FF5252)),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text(lsString(R.string.airlock_abort), color = Color(0xFFFF5252), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = onProceed,
                        enabled = secondsLeft == 0,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = airlockAccent,
                            disabledContainerColor = Color.White.copy(alpha = 0.08f)
                        ),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text(
                            text = if (secondsLeft > 0) lsString(R.string.airlock_wait_btn, secondsLeft) else lsString(R.string.airlock_proceed_btn),
                            color = if (secondsLeft > 0) Color.Gray else proceedTextColor,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    .size(20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (showInfoHint) airlockAccent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                    .border(
                        0.8.dp,
                        if (showInfoHint) airlockAccent.copy(alpha = 0.7f) else airlockBorder.copy(alpha = 0.35f),
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { showInfoHint = !showInfoHint }
            ) {
                Text(
                    text = "!",
                    color = if (showInfoHint) airlockAccent else lsColors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}
