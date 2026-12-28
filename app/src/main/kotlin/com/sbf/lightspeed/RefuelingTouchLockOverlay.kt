package com.sbf.lightspeed

import android.content.Context
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.sbf.lightspeed.settings.DeckSlider
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TOUCH_LOCK_AUTO_FADE_MS = 3_600L
private const val TOUCH_LOCK_FULL_VISIBILITY_HOLD_MS = 850L
private const val TOUCH_LOCK_HOLD_MS = 320L
private const val TOUCH_LOCK_HOLD_SLOP_DP = 26f
private const val TOUCH_LOCK_DRAG_DISTANCE_DP = 112f
internal const val REFUELING_OLED_DIM_BRIGHTNESS = 0.01f
internal const val DEFAULT_TOUCH_LOCK_BRIGHTNESS = 0.18f
private const val TOUCH_LOCK_MAX_DIM_WINDOW_BRIGHTNESS = 0.35f
private const val TOUCH_LOCK_BLACKOUT_REVEAL_BRIGHTNESS = 0.06f

/**
 * Pure brightness resolver for Touch Lock windows so neither revealing nor auto-fading
 * triggers an abrupt system-brightness snap/flash.
 */
internal fun resolveTouchLockWindowBrightness(
    oledDimEnabled: Boolean,
    completeBlackoutEnabled: Boolean,
    dimBrightness: Float,
    isOverlayRevealed: Boolean
): Float {
    if (completeBlackoutEnabled) {
        return if (isOverlayRevealed) TOUCH_LOCK_BLACKOUT_REVEAL_BRIGHTNESS else REFUELING_OLED_DIM_BRIGHTNESS
    }
    if (oledDimEnabled) {
        val b = dimBrightness.coerceIn(0f, 1f)
        return REFUELING_OLED_DIM_BRIGHTNESS + (TOUCH_LOCK_MAX_DIM_WINDOW_BRIGHTNESS - REFUELING_OLED_DIM_BRIGHTNESS) * b
    }
    return WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

/**
 * Shared full-screen touch-lock shield used by both Refueling Bay and System-Wide Touch Lock.
 *
 * - Idle locked state: swallows 100% of touches. Supports clear pass-through, adjustable
 *   OLED Dim (with inline brightness slider), or Complete Blackout (pure-black OLED curtain).
 * - First touch: smoothly reveals the borderless, fading interlocking-gears unlock overlay
 *   (auto-hiding after [TOUCH_LOCK_AUTO_FADE_MS] via a single unified alpha driver with zero flash).
 * - Unlock gesture: press and hold ([TOUCH_LOCK_HOLD_MS]) to disengage the mechanical clutch,
 *   then drag horizontally to unmesh and slide the two interlocking gears apart.
 */
@Composable
internal fun RefuelingTouchLockOverlay(
    context: Context,
    onUnlocked: () -> Unit,
    oledDimEnabled: Boolean = false,
    onToggleOledDim: ((Boolean) -> Unit)? = null,
    dimBrightness: Float = DEFAULT_TOUCH_LOCK_BRIGHTNESS,
    onDimBrightnessChange: ((Float) -> Unit)? = null,
    completeBlackoutEnabled: Boolean = false,
    onToggleCompleteBlackout: ((Boolean) -> Unit)? = null,
    onRevealStateChanged: ((Boolean) -> Unit)? = null,
    autohideSubText: String? = null
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val holdSlopPx = with(density) { TOUCH_LOCK_HOLD_SLOP_DP.dp.toPx() }
    val dragThresholdPx = with(density) { TOUCH_LOCK_DRAG_DISTANCE_DP.dp.toPx() }

    var isOverlayRevealed by remember { mutableStateOf(false) }
    var revealPulse by remember { mutableIntStateOf(0) }
    var isHolding by remember { mutableStateOf(false) }
    var isClutchEngaged by remember { mutableStateOf(false) }
    var isUnlocking by remember { mutableStateOf(false) }
    var isAdjustingSlider by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var rawSeparateProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isOverlayRevealed) {
        onRevealStateChanged?.invoke(isOverlayRevealed)
    }
    DisposableEffect(Unit) {
        onDispose { onRevealStateChanged?.invoke(false) }
    }

    // Single unified alpha driver for reveal & auto-fade (eliminates dual-alpha snapback flash)
    val overlayAlpha = remember { Animatable(0f) }

    LaunchedEffect(isOverlayRevealed, isHolding, isClutchEngaged, isUnlocking, isAdjustingSlider, revealPulse) {
        if (!isOverlayRevealed) {
            if (overlayAlpha.value > 0.001f) {
                overlayAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                )
            } else {
                overlayAlpha.snapTo(0f)
            }
            return@LaunchedEffect
        }
        if (overlayAlpha.value < 0.995f) {
            overlayAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)
            )
        }
        if (isHolding || isClutchEngaged || isUnlocking || isAdjustingSlider) {
            return@LaunchedEffect
        }
        delay(TOUCH_LOCK_FULL_VISIBILITY_HOLD_MS)
        val fadeDurationMs = (TOUCH_LOCK_AUTO_FADE_MS - TOUCH_LOCK_FULL_VISIBILITY_HOLD_MS).toInt().coerceAtLeast(600)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = fadeDurationMs, easing = FastOutSlowInEasing)
        )
        if (!isHolding && !isClutchEngaged && !isUnlocking && !isAdjustingSlider) {
            isOverlayRevealed = false
        }
    }

    val effectiveOverlayAlpha = overlayAlpha.value.coerceIn(0f, 1f)

    // Continuous veil alpha smoothly interpolated by effectiveOverlayAlpha (zero jump on fade end)
    val clampedBright = dimBrightness.coerceIn(0f, 1f)
    val targetIdleVeil = when {
        isUnlocking -> 0f
        completeBlackoutEnabled -> 1f
        oledDimEnabled -> lerpFloat(0.92f, 0.20f, clampedBright)
        else -> 0f
    }
    val targetRevealVeil = when {
        isUnlocking -> 0f
        completeBlackoutEnabled -> 0.80f
        oledDimEnabled -> minOf(targetIdleVeil, 0.56f)
        else -> 0.52f
    }
    val animatedIdleVeil by animateFloatAsState(
        targetValue = targetIdleVeil,
        animationSpec = tween(
            durationMillis = if (isAdjustingSlider) 32 else 220,
            easing = FastOutSlowInEasing
        ),
        label = "touch_lock_idle_veil_alpha"
    )
    val animatedRevealVeil by animateFloatAsState(
        targetValue = targetRevealVeil,
        animationSpec = tween(
            durationMillis = if (isAdjustingSlider) 32 else 220,
            easing = FastOutSlowInEasing
        ),
        label = "touch_lock_reveal_veil_alpha"
    )
    val currentVeilAlpha = lerpFloat(animatedIdleVeil, animatedRevealVeil, effectiveOverlayAlpha).coerceIn(0f, 1f)

    val animatedSeparate by animateFloatAsState(
        targetValue = if (isUnlocking) 1.22f else rawSeparateProgress,
        animationSpec = if (isClutchEngaged) {
            tween(durationMillis = 36)
        } else {
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        },
        label = "touch_lock_gears_separate"
    )

    val animatedHold by animateFloatAsState(
        targetValue = holdProgress,
        animationSpec = tween(durationMillis = 40),
        label = "touch_lock_hold_progress"
    )

    val lsColors = LightspeedStyle.colors
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentInfo = lsColors.accentInfo
    val accentOk = lsColors.accentOk

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(9998f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = currentVeilAlpha))
                .pointerInput(isOverlayRevealed) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down.consume()

                        // If idle & hidden: swallow this tap cleanly and reveal the transient overlay.
                        if (!isOverlayRevealed) {
                            LightspeedHapticEngine.tick(context)
                            isOverlayRevealed = true
                            revealPulse++
                            // Consume remaining events of this reveal tap so it cannot leak through
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Initial)
                                ev.changes.forEach { it.consume() }
                                if (ev.changes.all { !it.pressed || it.changedToUp() }) break
                            }
                            return@awaitEachGesture
                        }

                        // Overlay is visible: track press -> hold (320ms) -> horizontal drag to unlock.
                        if (isUnlocking) return@awaitEachGesture

                        val downPos = down.position
                        var dragAnchorX = downPos.x
                        var localEngaged = false
                        var holdAborted = false
                        var notch33Fired = false
                        var notch66Fired = false

                        isHolding = true
                        isClutchEngaged = false
                        holdProgress = 0f
                        rawSeparateProgress = 0f
                        revealPulse++

                        val holdJob: Job = scope.launch {
                            val startMs = android.os.SystemClock.uptimeMillis()
                            while (isActive && !holdAborted && !localEngaged) {
                                val elapsed = android.os.SystemClock.uptimeMillis() - startMs
                                val frac = (elapsed.toFloat() / TOUCH_LOCK_HOLD_MS.toFloat()).coerceIn(0f, 1f)
                                holdProgress = frac
                                if (frac >= 1f) {
                                    localEngaged = true
                                    isClutchEngaged = true
                                    LightspeedHapticEngine.deflectorClick(context)
                                    break
                                }
                                delay(16L)
                            }
                        }

                        var completedUnlock = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                event.changes.forEach { it.consume() }

                                if (change == null || !change.pressed || change.changedToUp()) {
                                    break
                                }

                                if (!localEngaged) {
                                    val drift = hypot(
                                        (change.position.x - downPos.x).toDouble(),
                                        (change.position.y - downPos.y).toDouble()
                                    ).toFloat()
                                    if (drift > holdSlopPx) {
                                        holdAborted = true
                                        holdJob.cancel()
                                        holdProgress = 0f
                                    } else {
                                        dragAnchorX = change.position.x
                                    }
                                } else {
                                    val dx = abs(change.position.x - dragAnchorX)
                                    val frac = (dx / dragThresholdPx).coerceIn(0f, 1f)
                                    rawSeparateProgress = frac
                                    if (!notch33Fired && frac >= 0.33f) {
                                        notch33Fired = true
                                        LightspeedHapticEngine.tick(context)
                                    }
                                    if (!notch66Fired && frac >= 0.66f) {
                                        notch66Fired = true
                                        LightspeedHapticEngine.tick(context)
                                    }
                                    if (frac >= 1f) {
                                        completedUnlock = true
                                        isUnlocking = true
                                        LightspeedHapticEngine.heavyClick(context)
                                        break
                                    }
                                }
                            }
                        } finally {
                            holdJob.cancel()
                            if (!completedUnlock) {
                                isHolding = false
                                isClutchEngaged = false
                                holdProgress = 0f
                                rawSeparateProgress = 0f
                                revealPulse++
                            } else {
                                scope.launch {
                                    delay(160L)
                                    isHolding = false
                                    isClutchEngaged = false
                                    isOverlayRevealed = false
                                    onUnlocked()
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (effectiveOverlayAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(effectiveOverlayAlpha),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    ) {
                        Text(
                            text = lsString(R.string.ref_bay_lock_overlay_title),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.6.sp,
                            color = if (isUnlocking) accentOk else if (isClutchEngaged) accentInfo else primaryColor
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // Interlocking Mechanical Gears Assembly (borderless, floating cleanly over content)
                        Box(
                            modifier = Modifier.size(width = 250.dp, height = 132.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            InterlockingGearsUnlockCanvas(
                                holdProgress = animatedHold,
                                separateProgress = animatedSeparate,
                                isClutchEngaged = isClutchEngaged,
                                isUnlocking = isUnlocking,
                                primaryColor = primaryColor,
                                engagedColor = accentInfo,
                                unlockedColor = accentOk,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Text(
                            text = when {
                                isUnlocking -> lsString(R.string.ref_bay_lock_unlocked)
                                isClutchEngaged -> lsString(R.string.ref_bay_lock_drag_hint)
                                else -> lsString(R.string.ref_bay_lock_hold_hint)
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = lsColors.textPrimary,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(5.dp))

                        Text(
                            text = autohideSubText ?: lsString(R.string.ref_bay_lock_autohide_sub),
                            fontSize = 10.5.sp,
                            color = lsColors.textSecondary.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Bottom Touch Lock Display Controls: inline Dim toggle + compact Brightness slider + Complete Blackout toggle
        val hasDisplayControls = onToggleOledDim != null || onToggleCompleteBlackout != null
        if (hasDisplayControls && effectiveOverlayAlpha > 0.12f && !isHolding && !isClutchEngaged && !isUnlocking) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = lsColors.dialogSurface.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, lsColors.textPrimary.copy(alpha = 0.14f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 28.dp)
                    .widthIn(max = 336.dp)
                    .alpha(effectiveOverlayAlpha)
                    .pointerInput(Unit) {
                        detectTapGestures { revealPulse++ }
                    }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onToggleOledDim != null) {
                            val dimVisuallyActive = oledDimEnabled && !completeBlackoutEnabled
                            Surface(
                                onClick = {
                                    LightspeedHapticEngine.tick(context)
                                    revealPulse++
                                    if (completeBlackoutEnabled) {
                                        onToggleCompleteBlackout?.invoke(false)
                                        onToggleOledDim(true)
                                    } else {
                                        onToggleOledDim(!oledDimEnabled)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (dimVisuallyActive) {
                                    primaryColor.copy(alpha = 0.22f)
                                } else {
                                    lsColors.textPrimary.copy(alpha = 0.06f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (dimVisuallyActive) primaryColor.copy(alpha = 0.65f) else lsColors.textPrimary.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (dimVisuallyActive) Icons.Default.Brightness2 else Icons.Default.BrightnessHigh,
                                        contentDescription = null,
                                        tint = if (dimVisuallyActive) primaryColor else lsColors.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        text = if (dimVisuallyActive) {
                                            lsString(R.string.touch_lock_oled_dim_on)
                                        } else {
                                            lsString(R.string.touch_lock_oled_dim_off)
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (dimVisuallyActive) primaryColor else lsColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (onToggleCompleteBlackout != null) {
                            Surface(
                                onClick = {
                                    LightspeedHapticEngine.tick(context)
                                    revealPulse++
                                    onToggleCompleteBlackout(!completeBlackoutEnabled)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (completeBlackoutEnabled) {
                                    primaryColor.copy(alpha = 0.22f)
                                } else {
                                    lsColors.textPrimary.copy(alpha = 0.06f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (completeBlackoutEnabled) primaryColor.copy(alpha = 0.65f) else lsColors.textPrimary.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VisibilityOff,
                                        contentDescription = null,
                                        tint = if (completeBlackoutEnabled) primaryColor else lsColors.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        text = lsString(R.string.touch_lock_blackout_label),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (completeBlackoutEnabled) primaryColor else lsColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = onDimBrightnessChange != null && oledDimEnabled && !completeBlackoutEnabled,
                        enter = expandVertically(tween(150)) + fadeIn(tween(150)),
                        exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BrightnessLow,
                                contentDescription = lsString(R.string.touch_lock_dim_brightness),
                                tint = lsColors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            DeckSlider(
                                value = clampedBright,
                                onValueChange = { next ->
                                    isAdjustingSlider = true
                                    revealPulse++
                                    onDimBrightnessChange?.invoke(next.coerceIn(0f, 1f))
                                },
                                onValueChangeFinished = {
                                    isAdjustingSlider = false
                                    revealPulse++
                                },
                                valueRange = 0f..1f,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                            )
                            Text(
                                text = "${(clampedBright * 100f).roundToInt()}%",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = lsColors.textSecondary,
                                modifier = Modifier.widthIn(min = 32.dp),
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InterlockingGearsUnlockCanvas(
    holdProgress: Float,
    separateProgress: Float,
    isClutchEngaged: Boolean,
    isUnlocking: Boolean,
    primaryColor: Color,
    engagedColor: Color,
    unlockedColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val minDim = size.minDimension
        val teeth = 8
        val pitchR = minDim * 0.255f
        val toothDepth = pitchR * 0.23f
        val innerR = pitchR - toothDepth * 0.55f
        val outerR = pitchR + toothDepth * 0.62f

        val p = separateProgress.coerceIn(0f, 1.25f)
        val clampedP = p.coerceIn(0f, 1f)
        val maxSlide = size.width * 0.21f
        val baseMeshedHalfDist = pitchR * 0.99f
        val halfDist = baseMeshedHalfDist + (maxSlide * p)

        val activeTint = when {
            isUnlocking -> unlockedColor
            isClutchEngaged -> androidx.compose.ui.graphics.lerp(engagedColor, unlockedColor, clampedP)
            else -> androidx.compose.ui.graphics.lerp(primaryColor, engagedColor, holdProgress * 0.6f)
        }

        // Subtle tension tremor while charging the hold clutch
        val holdTensionDeg = if (!isClutchEngaged && holdProgress > 0.02f) {
            sin(holdProgress * 16f) * 2.2f
        } else {
            0f
        }
        val toothStepDeg = 360f / teeth
        val unmeshDeg = 54f * p
        val leftRotDeg = -unmeshDeg + holdTensionDeg
        val rightRotDeg = (toothStepDeg * 0.5f) + unmeshDeg - holdTensionDeg

        // Glowing central split seam as the gears pull apart
        if (p > 0.02f) {
            val seamH = minDim * (0.42f + 0.26f * clampedP)
            val seamW = (4f + 16f * clampedP) * density
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, activeTint.copy(alpha = 0.28f * (1f - clampedP * 0.35f)), Color.Transparent),
                    startX = cx - seamW,
                    endX = cx + seamW
                ),
                topLeft = Offset(cx - seamW, cy - seamH * 0.5f),
                size = Size(seamW * 2f, seamH)
            )
        }

        // Left Interlocking Gear
        val leftCenter = Offset(cx - halfDist, cy)
        drawMechanicalGear(
            center = leftCenter,
            innerRadius = innerR,
            outerRadius = outerR,
            teeth = teeth,
            rotationDeg = leftRotDeg,
            strokeColor = activeTint,
            fillAlpha = if (isClutchEngaged) 0.20f else 0.12f,
            strokeWidthPx = 2.1f * density
        )

        // Right Interlocking Gear
        val rightCenter = Offset(cx + halfDist, cy)
        drawMechanicalGear(
            center = rightCenter,
            innerRadius = innerR,
            outerRadius = outerR,
            teeth = teeth,
            rotationDeg = rightRotDeg,
            strokeColor = activeTint,
            fillAlpha = if (isClutchEngaged) 0.20f else 0.12f,
            strokeWidthPx = 2.1f * density
        )

        // Central Hold-Clutch Engagement Ring (collapses smoothly as gears slide apart)
        val clutchVisibility = (1f - (clampedP * 1.6f)).coerceIn(0f, 1f)
        if (clutchVisibility > 0.02f) {
            val ringR = pitchR * 0.44f
            drawCircle(
                color = activeTint.copy(alpha = 0.22f * clutchVisibility),
                radius = ringR,
                center = Offset(cx, cy),
                style = Stroke(width = 2.4f * density)
            )
            if (holdProgress > 0.01f) {
                drawArc(
                    color = activeTint.copy(alpha = 0.95f * clutchVisibility),
                    startAngle = -90f,
                    sweepAngle = 360f * holdProgress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 3.2f * density, cap = StrokeCap.Round)
                )
            }
            // Center locking pin dot
            drawCircle(
                color = activeTint.copy(alpha = (0.55f + 0.45f * holdProgress) * clutchVisibility),
                radius = 3.2f * density,
                center = Offset(cx, cy)
            )
        }

        // Directional slide-apart chevrons on outer flanks once clutch is engaged
        val chevronAlpha = if (isClutchEngaged) (0.85f * (1f - clampedP * 0.45f)).coerceIn(0.25f, 0.9f) else 0.28f
        val chevSize = 6.5f * density
        val chevOffset = size.width * 0.435f
        drawChevron(
            tip = Offset(cx - chevOffset, cy),
            pointingRight = false,
            sizePx = chevSize,
            color = activeTint.copy(alpha = chevronAlpha),
            strokePx = 2f * density
        )
        drawChevron(
            tip = Offset(cx + chevOffset, cy),
            pointingRight = true,
            sizePx = chevSize,
            color = activeTint.copy(alpha = chevronAlpha),
            strokePx = 2f * density
        )
    }
}

private fun DrawScope.drawMechanicalGear(
    center: Offset,
    innerRadius: Float,
    outerRadius: Float,
    teeth: Int,
    rotationDeg: Float,
    strokeColor: Color,
    fillAlpha: Float,
    strokeWidthPx: Float
) {
    val gearPath = Path()
    val step = (2.0 * PI) / teeth
    for (i in 0 until teeth) {
        val base = i * step
        val a0 = base
        val a1 = base + step * 0.18
        val a2 = base + step * 0.30
        val a3 = base + step * 0.54
        val a4 = base + step * 0.66
        val p0 = Offset(center.x + (innerRadius * cos(a0)).toFloat(), center.y + (innerRadius * sin(a0)).toFloat())
        val p1 = Offset(center.x + (innerRadius * cos(a1)).toFloat(), center.y + (innerRadius * sin(a1)).toFloat())
        val p2 = Offset(center.x + (outerRadius * cos(a2)).toFloat(), center.y + (outerRadius * sin(a2)).toFloat())
        val p3 = Offset(center.x + (outerRadius * cos(a3)).toFloat(), center.y + (outerRadius * sin(a3)).toFloat())
        val p4 = Offset(center.x + (innerRadius * cos(a4)).toFloat(), center.y + (innerRadius * sin(a4)).toFloat())
        if (i == 0) {
            gearPath.moveTo(p0.x, p0.y)
        } else {
            gearPath.lineTo(p0.x, p0.y)
        }
        gearPath.lineTo(p1.x, p1.y)
        gearPath.lineTo(p2.x, p2.y)
        gearPath.lineTo(p3.x, p3.y)
        gearPath.lineTo(p4.x, p4.y)
    }
    gearPath.close()

    rotate(degrees = rotationDeg, pivot = center) {
        drawPath(path = gearPath, color = strokeColor.copy(alpha = fillAlpha))
        drawPath(
            path = gearPath,
            color = strokeColor.copy(alpha = 0.92f),
            style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Inner mechanical hub ring & spokes
        val hubR = innerRadius * 0.44f
        drawCircle(
            color = strokeColor.copy(alpha = 0.72f),
            radius = hubR,
            center = center,
            style = Stroke(width = strokeWidthPx * 0.8f)
        )
        drawCircle(
            color = strokeColor.copy(alpha = 0.25f),
            radius = hubR * 0.45f,
            center = center
        )
        for (spoke in 0 until 4) {
            val ang = spoke * (PI / 2.0)
            val start = Offset(center.x + (hubR * cos(ang)).toFloat(), center.y + (hubR * sin(ang)).toFloat())
            val end = Offset(center.x + (innerRadius * 0.92f * cos(ang)).toFloat(), center.y + (innerRadius * 0.92f * sin(ang)).toFloat())
            drawLine(
                color = strokeColor.copy(alpha = 0.42f),
                start = start,
                end = end,
                strokeWidth = strokeWidthPx * 0.75f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawChevron(
    tip: Offset,
    pointingRight: Boolean,
    sizePx: Float,
    color: Color,
    strokePx: Float
) {
    val dir = if (pointingRight) -1f else 1f
    val path = Path().apply {
        moveTo(tip.x + dir * sizePx, tip.y - sizePx)
        lineTo(tip.x, tip.y)
        lineTo(tip.x + dir * sizePx, tip.y + sizePx)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
