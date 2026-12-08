package com.sbf.lightspeed.search

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private val COMPACT_WIDTH = 72.dp
private val BREATHE_WIDTH = 240.dp
private val LABEL_WIDE_AT = 150.dp

/** Nearest equivalent of ring index [index] around the animated position [current] (shortest spin). */
private fun nearestEquivalent(current: Float, index: Int, ringSize: Int): Float {
    if (ringSize <= 1) return index.toFloat()
    val k = ((current - index) / ringSize).roundToInt()
    return index + k * ringSize.toFloat()
}

/**
 * Always-horizontal bottom thumb bar: Guidebook-style 2-axis haptic wheel + invoking-side `123`/`ABC` pill.
 * Long-tap on `123`/`ABC` dismisses the soft keyboard with a haptic tick.
 */
@Composable
fun SearchThumbBar(
    engines: List<SearchEngine>,
    displayEngine: SearchEngine,
    imeVisible: Boolean,
    numeric: Boolean,
    invokedFromLeft: Boolean,
    flashLabel: String?,
    onStepEngine: (Int) -> Unit,
    onToggleWheelMode: () -> Unit,
    onToggleNumeric: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onVerticalStep: (Int) -> Unit,
    onVerticalLift: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var scrubbing by remember { mutableStateOf(false) }
    var breathe by remember { mutableStateOf(false) }
    LaunchedEffect(scrubbing) {
        if (scrubbing) breathe = true else { delay(900); breathe = false }
    }
    val realDirection = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier
                .height(48.dp)
                .pointerInput(Unit) { detectTapGestures { /* keep thumb bar taps from hitting scrim */ } },
            verticalAlignment = Alignment.CenterVertically
        ) {
            @Composable
            fun pill() = KeypadPill(
                numeric = numeric,
                onToggle = {
                    LightspeedHapticEngine.searchHubTick(context)
                    onToggleNumeric()
                },
                onLongDismiss = {
                    LightspeedHapticEngine.searchHubTick(context)
                    onToggleKeyboard()
                }
            )
            @Composable
            fun wheel(mod: Modifier) = BoxWithConstraints(
                mod.fillMaxSize(),
                contentAlignment = if (invokedFromLeft) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                val target = when {
                    !imeVisible -> maxWidth
                    breathe -> minOf(maxWidth, BREATHE_WIDTH)
                    else -> minOf(maxWidth, COMPACT_WIDTH)
                }
                val width by animateDpAsState(target, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "wheelW")
                CompositionLocalProvider(LocalLayoutDirection provides realDirection) {
                    HapticWheel(
                        engines, displayEngine, width, flashLabel,
                        onScrubbing = { scrubbing = it },
                        onStepEngine = onStepEngine,
                        onToggleWheelMode = onToggleWheelMode,
                        onVerticalStep = onVerticalStep,
                        onVerticalLift = onVerticalLift
                    )
                }
            }
            if (invokedFromLeft) {
                pill(); Spacer(Modifier.width(8.dp)); Box(Modifier.weight(1f).fillMaxSize()) { wheel(Modifier) }
            } else {
                Box(Modifier.weight(1f).fillMaxSize()) { wheel(Modifier) }; Spacer(Modifier.width(8.dp)); pill()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeypadPill(numeric: Boolean, onToggle: () -> Unit, onLongDismiss: () -> Unit) {
    val lsColors = LightspeedStyle.colors
    val colorScheme = MaterialTheme.colorScheme
    val accent = colorScheme.primary
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .width(54.dp)
            .height(44.dp)
            .clip(shape)
            .background(
                if (numeric) accent.copy(alpha = 0.18f)
                else lsColors.textPrimary.copy(alpha = 0.06f)
            )
            .border(
                width = if (numeric) 1.0.dp else 0.9.dp,
                color = if (numeric) accent.copy(alpha = 0.65f)
                else lsColors.textPrimary.copy(alpha = 0.14f),
                shape = shape
            )
            .combinedClickable(onClick = onToggle, onLongClick = onLongDismiss),
        contentAlignment = Alignment.Center
    ) {
        Text(
            lsString(if (numeric) R.string.search_key_text else R.string.search_key_numeric),
            color = if (numeric) accent else lsColors.textPrimary.copy(alpha = 0.88f),
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

/**
 * Guidebook-style 2-axis haptic wheel (`HorizontalLanguageWheel` parity):
 * sleek pill drum, soft active highlight without a heavy boxy inner frame, crisp active contrast,
 * clean unclipped flanking neighbor aliases when expanded, and horizontal drum depth shading.
 */
@Composable
private fun HapticWheel(
    engines: List<SearchEngine>,
    displayEngine: SearchEngine,
    width: Dp,
    flashLabel: String?,
    onScrubbing: (Boolean) -> Unit,
    onStepEngine: (Int) -> Unit,
    onToggleWheelMode: () -> Unit,
    onVerticalStep: (Int) -> Unit,
    onVerticalLift: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val accent = colorScheme.primary
    val density = LocalDensity.current
    val n = engines.size
    val targetIndex = engines.indexOfFirst { it.id == displayEngine.id }.coerceAtLeast(0)
    val pos = remember { Animatable(targetIndex.toFloat()) }
    LaunchedEffect(targetIndex, n) {
        pos.animateTo(
            nearestEquivalent(pos.value, targetIndex, n),
            spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMediumLow)
        )
    }
    val wide = width >= LABEL_WIDE_AT
    val reveal = ((width - COMPACT_WIDTH) / (LABEL_WIDE_AT - COMPACT_WIDTH)).coerceIn(0f, 1f)
    val spacingPx = with(density) { (width * 0.34f).toPx() }
    val shape = RoundedCornerShape(22.dp)
    val slotShape = RoundedCornerShape(16.dp)
    val stepRef = rememberUpdatedState(onStepEngine)
    val vStepRef = rememberUpdatedState(onVerticalStep)
    val liftRef = rememberUpdatedState(onVerticalLift)
    val modeRef = rememberUpdatedState(onToggleWheelMode)
    val scrubRef = rememberUpdatedState(onScrubbing)

    Box(Modifier.width(width).height(44.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(lsColors.textPrimary.copy(alpha = 0.06f))
                .border(0.9.dp, lsColors.textPrimary.copy(alpha = 0.14f), shape)
                .pointerInput(Unit) {
                    val slop = 10.dp.toPx()
                    val hDetent = 36.dp.toPx()
                    val vDetent = 30.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var total = Offset.Zero
                        var axis = 0
                        var tapUp = false
                        val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var done = false
                            while (!done) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.changedToUp()) { tapUp = true; done = true } else {
                                    total += change.positionChange()
                                    if (abs(total.x) > slop || abs(total.y) > slop) {
                                        axis = if (abs(total.x) >= abs(total.y)) 1 else 2
                                        change.consume()
                                        done = true
                                    }
                                }
                            }
                        }
                        if (decided == null) {
                            LightspeedHapticEngine.searchHubHeavyClick(context)
                            modeRef.value()
                            waitForUpOrCancellation()
                            return@awaitEachGesture
                        }
                        if (tapUp) {
                            val x = down.position.x
                            if (x < size.width / 3f) {
                                LightspeedHapticEngine.searchHubTick(context)
                                stepRef.value(-1)
                            } else if (x > size.width * 2f / 3f) {
                                LightspeedHapticEngine.searchHubTick(context)
                                stepRef.value(1)
                            }
                            return@awaitEachGesture
                        }
                        if (axis == 0) return@awaitEachGesture
                        scrubRef.value(true)
                        var acc = 0f
                        var lifted = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUp()) { lifted = true; break }
                            val d = change.positionChange()
                            change.consume()
                            if (axis == 1) {
                                acc -= d.x // drag left = next engine, matching GuidebookLanguageSlider
                                while (abs(acc) >= hDetent) {
                                    val dir = if (acc > 0) 1 else -1
                                    acc -= dir * hDetent
                                    stepRef.value(dir)
                                    LightspeedHapticEngine.searchHubScrubTick(context)
                                }
                            } else {
                                acc += d.y // drag down = focus moves down the results
                                while (abs(acc) >= vDetent) {
                                    val dir = if (acc > 0) 1 else -1
                                    acc -= dir * vDetent
                                    vStepRef.value(dir)
                                    LightspeedHapticEngine.searchHubScrubTick(context)
                                }
                            }
                        }
                        scrubRef.value(false)
                        if (axis == 2 && lifted) liftRef.value()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // Subtle center pill highlight (no heavy boxy inner border)
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(if (wide) (width * 0.50f).coerceAtLeast(104.dp) else width - 8.dp)
                    .padding(vertical = 4.dp)
                    .clip(slotShape)
                    .background(accent.copy(alpha = 0.12f))
            )

            if (n > 0) {
                val base = pos.value.roundToInt()
                for (k in -1..1) {
                    val idx = base + k
                    val engine = engines[((idx % n) + n) % n]
                    val rel = idx - pos.value
                    val isCenter = abs(rel) < 0.5f
                    val itemAlpha = if (isCenter) {
                        (1f - abs(rel) * 0.35f).coerceIn(0f, 1f)
                    } else {
                        (1f - (abs(rel) - 1f).coerceAtLeast(0f) * 0.7f).coerceIn(0f, 1f) * 0.65f * reveal
                    }
                    if (itemAlpha > 0.02f) {
                        Row(
                            modifier = Modifier
                                .then(if (isCenter && wide) Modifier.widthIn(max = width * 0.46f) else Modifier)
                                .graphicsLayer {
                                    translationX = rel * spacingPx
                                    alpha = itemAlpha
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isCenter && wide) {
                                Text(
                                    engine.alias.uppercase(),
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                            Text(
                                if (isCenter && wide) engine.name else engine.alias,
                                color = if (isCenter) lsColors.textPrimary else lsColors.textPrimary.copy(alpha = 0.85f),
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isCenter) 12.sp else 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Left & right horizontal drum shading matching GuidebookLanguageSlider
            Box(
                Modifier
                    .width(18.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent)))
            )
            Box(
                Modifier
                    .width(18.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterEnd)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f))))
            )
        }

        // Mode flash floats cleanly above the drum so it never clips when squashed.
        if (flashLabel != null) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-16).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.88f))
                    .border(0.7.dp, accent.copy(alpha = 0.60f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    flashLabel,
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }
    }
}
