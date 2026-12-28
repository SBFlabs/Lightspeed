package com.sbf.lightspeed.settings

import android.app.Activity
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import kotlin.math.roundToInt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/**
 * Canonical full-width sliding bottom sheet host for Lightspeed.
 *
 * Design & Anti-Regression Invariants (enforced by `scripts/audit_regressions.py`):
 * 1. **Full-Width Bottom Root:** Takes 100% phone screen width (`fillMaxWidth()`), anchored flush
 *    to the bottom screen edge (`0.dp` bottom corners, theme-rounded top corners).
 * 2. **Two-Stop Sliding Physics (`PARTIAL_VISIBLE_FRACTION = 0.70f` -> `0.94f`):**
 *    - Slides smoothly up from off-screen bottom to ~70% screen height ("a little over two-thirds")
 *      when `skipPartiallyExpanded == false` (or to full natural sheet height when `true`).
 *    - Swiping upward manually (via top drag handle, header, or [NestedScrollConnection] handoff
 *      before inner list scrolling) expands smoothly up to the full sheet ceiling (+ subtle upward
 *      rubber-band pull).
 *    - Swiping downward on the handle/header or pulling down past list top (`0`) collapses/dismisses
 *      the sheet smoothly off the bottom edge.
 * 3. **Overlay-Safe Window Token:** Uses native [ModalBottomSheet] inside an [Activity], and
 *    automatically hosts inside a `TYPE_ACCESSIBILITY_OVERLAY` [AdaptiveHostDialog] when opened
 *    from [CentralCommandOverlayHost] — preventing `WindowManager$BadTokenException`.
 */
internal const val PARTIAL_VISIBLE_FRACTION = 0.70f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckAdaptiveBottomSheet(
    onDismissRequest: () -> Unit,
    shape: Shape,
    skipPartiallyExpanded: Boolean = true,
    maxSheetWidth: Dp? = null,
    expandRequest: Int = 0,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    if (context is Activity) {
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = skipPartiallyExpanded
        )
        LaunchedEffect(expandRequest) {
            if (expandRequest > 0 && !skipPartiallyExpanded && sheetState.currentValue != androidx.compose.material3.SheetValue.Expanded) {
                try { sheetState.expand() } catch (_: Exception) {}
            }
        }
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            sheetMaxWidth = maxSheetWidth ?: BottomSheetDefaults.SheetMaxWidth,
            containerColor = Color.Transparent,
            scrimColor = Color.Black.copy(alpha = 0.55f),
            tonalElevation = 0.dp,
            shape = shape,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
            content = {
                val sheetView = androidx.compose.ui.platform.LocalView.current
                SideEffect {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val win = (sheetView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                        if (win != null) {
                            val lp = win.attributes
                            val hasFlag = (lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0
                            if (hasFlag || lp.blurBehindRadius != 0) {
                                lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                                lp.blurBehindRadius = 0
                                win.attributes = lp
                            }
                        }
                    }
                }
                content()
            }
        )
        return
    }

    val activeLayoutDirection = LocalLayoutDirection.current
    val activeDensity = LocalDensity.current
    val activeTextStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyMedium)
    val configuration = LocalConfiguration.current
    val screenHeightPx = remember(configuration.screenHeightDp, activeDensity.density) {
        (configuration.screenHeightDp * activeDensity.density).coerceAtLeast(320f)
    }
    val closeBridge = remember { arrayOf<(() -> Unit)?>(null) }

    AdaptiveHostDialog(
        onDismissRequest = { closeBridge[0]?.invoke() ?: onDismissRequest() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            decorFitsSystemWindows = false
        ),
        onConfigureWindow = { win ->
            win.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            win.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            BackdropBlurModeManager.applyWindowDimAmount(win, 0f)
        }
    ) {
        val scope = rememberCoroutineScope()
        val maxUpwardOverscrollPx = with(activeDensity) { 26.dp.toPx() }
        val defaultSheetHeightPx = screenHeightPx * 0.94f
        var measuredSheetHeightPx by remember { mutableFloatStateOf(0f) }
        var isClosing by remember { mutableStateOf(false) }
        val sheetOffsetY = remember { Animatable(screenHeightPx) }

        fun effectiveHeight(): Float =
            if (measuredSheetHeightPx > 0f) measuredSheetHeightPx else defaultSheetHeightPx

        fun computePartialOffsetPx(sheetH: Float): Float {
            if (skipPartiallyExpanded || sheetH <= 0f) return 0f
            val targetVisiblePx = screenHeightPx * PARTIAL_VISIBLE_FRACTION
            return (sheetH - targetVisiblePx).coerceAtLeast(0f)
        }

        val animateDismiss: () -> Unit = {
            if (!isClosing) {
                isClosing = true
                scope.launch {
                    val targetOff = effectiveHeight() + 56f
                    sheetOffsetY.animateTo(
                        targetValue = targetOff,
                        animationSpec = tween(durationMillis = 175, easing = FastOutLinearInEasing)
                    )
                    onDismissRequest()
                }
            }
        }

        SideEffect {
            closeBridge[0] = animateDismiss
        }

        LaunchedEffect(skipPartiallyExpanded) {
            withFrameNanos { }
            if (!isClosing) {
                val h = effectiveHeight()
                val restOffset = computePartialOffsetPx(h)
                sheetOffsetY.snapTo(h)
                sheetOffsetY.animateTo(
                    targetValue = restOffset,
                    animationSpec = spring(
                        dampingRatio = 0.88f,
                        stiffness = 380f
                    )
                )
            }
        }

        LaunchedEffect(expandRequest) {
            if (expandRequest > 0 && !isClosing && sheetOffsetY.value > 0.5f) {
                sheetOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.88f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }

        fun applyDragDelta(deltaY: Float): Float {
            if (isClosing) return 0f
            val sheetH = effectiveHeight()
            val cur = sheetOffsetY.value
            val next = if (cur + deltaY < 0f) {
                val above = cur + deltaY
                (above * 0.22f).coerceAtLeast(-maxUpwardOverscrollPx)
            } else {
                (cur + deltaY).coerceAtMost(sheetH + 64f)
            }
            val consumed = if (cur + deltaY < 0f) deltaY else (next - cur)
            scope.launch { sheetOffsetY.snapTo(next) }
            return consumed
        }

        fun settleAfterDrag(velocityYPxPerSec: Float) {
            if (isClosing) return
            val sheetH = effectiveHeight()
            val cur = sheetOffsetY.value
            val partialOff = computePartialOffsetPx(sheetH)
            val dismissThreshold = if (partialOff > 0f) {
                partialOff + (sheetH - partialOff) * 0.36f
            } else {
                sheetH * 0.32f
            }

            if (velocityYPxPerSec > 1050f && cur > partialOff * 0.5f) {
                animateDismiss()
                return
            }
            if (cur >= dismissThreshold) {
                animateDismiss()
                return
            }

            val targetStop = when {
                partialOff <= 1f -> 0f
                velocityYPxPerSec < -650f -> 0f
                velocityYPxPerSec > 650f -> partialOff
                cur < partialOff * 0.52f -> 0f
                else -> partialOff
            }
            scope.launch {
                sheetOffsetY.animateTo(
                    targetValue = targetStop,
                    animationSpec = spring(
                        dampingRatio = 0.86f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }

        val nestedScrollConnection = remember(skipPartiallyExpanded, measuredSheetHeightPx, isClosing) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || isClosing) return Offset.Zero
                    if (available.y < 0f && sheetOffsetY.value > 0.5f) {
                        val newOff = (sheetOffsetY.value + available.y).coerceAtLeast(0f)
                        val consumedY = newOff - sheetOffsetY.value
                        scope.launch { sheetOffsetY.snapTo(newOff) }
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source != NestedScrollSource.UserInput || isClosing) return Offset.Zero
                    if (available.y > 0f || (available.y < 0f && sheetOffsetY.value < 0f)) {
                        applyDragDelta(available.y)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (!isClosing) {
                        val cur = sheetOffsetY.value
                        val partialOff = computePartialOffsetPx(effectiveHeight())
                        if (cur < 0f || (cur > 0.5f && cur != partialOff)) {
                            settleAfterDrag(available.y)
                            return available
                        }
                    }
                    return Velocity.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (!isClosing && sheetOffsetY.value != 0f) {
                        settleAfterDrag(available.y)
                    }
                    return Velocity.Zero
                }
            }
        }

        val sheetH = effectiveHeight()
        val visibleFraction = (1f - (sheetOffsetY.value.coerceAtLeast(0f) / sheetH)).coerceIn(0f, 1f)
        val scrimAlpha = (0.55f * visibleFraction).coerceIn(0f, 0.55f)
        val sheetWindow = LocalDeckDialogWindow.current
        SideEffect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sheetWindow != null) {
                val lp = sheetWindow.attributes
                val hasFlag = (lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0
                if (hasFlag || lp.blurBehindRadius != 0) {
                    lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                    lp.blurBehindRadius = 0
                    sheetWindow.attributes = lp
                }
            }
        }

        CompositionLocalProvider(
            LocalLayoutDirection provides activeLayoutDirection,
            LocalDensity provides activeDensity,
            LocalTextStyle provides activeTextStyle,
            LocalDeckCardDragOffsetY provides { sheetOffsetY.value }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = animateDismiss
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                val widthMod = if (maxSheetWidth != null) {
                    Modifier.widthIn(max = maxSheetWidth).fillMaxWidth()
                } else {
                    Modifier.fillMaxWidth()
                }
                Column(
                    modifier = widthMod
                        .onSizeChanged { sz ->
                            val h = sz.height.toFloat()
                            if (h > 0f && measuredSheetHeightPx != h) {
                                measuredSheetHeightPx = h
                            }
                        }
                        .graphicsLayer {
                            translationY = sheetOffsetY.value
                        }
                        .clip(shape)
                        .nestedScroll(nestedScrollConnection)
                        .pointerInput(skipPartiallyExpanded) {
                            var lastDeltaY = 0f
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    settleAfterDrag(lastDeltaY * 42f)
                                    lastDeltaY = 0f
                                },
                                onDragCancel = {
                                    settleAfterDrag(0f)
                                    lastDeltaY = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    lastDeltaY = dragAmount
                                    applyDragDelta(dragAmount)
                                }
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { /* consume sheet body taps */ }
                        ),
                    content = content
                )
            }
        }
    }
}
