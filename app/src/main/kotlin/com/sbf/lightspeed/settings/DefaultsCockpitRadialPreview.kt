package com.sbf.lightspeed.settings

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Classic 180° horizon pointer sits at 9 o'clock (left); Dynamic Flank (opened from the left flank) sits at 3 o'clock. */
private fun resolveLockAngleRad(context: Context, selectedSet: Int): Double {
    val ori = context.defaultPrefs().getString(
        LightspeedPreferences.KEY_COCKPIT_RETICLE_ORIENTATION,
        LightspeedPreferences.RETICLE_ORIENTATION_CLASSIC_180
    )
    // Set 2 opens from the Left flank; Dynamic Flank mirrors its pointer to 3 o'clock there.
    return if (ori == LightspeedPreferences.RETICLE_ORIENTATION_MIRRORED_FLANK && selectedSet == 1) 0.0 else PI
}

private fun normalizeSignedRad(angle: Double): Double {
    var a = (angle + PI) % (2.0 * PI)
    if (a < 0.0) a += 2.0 * PI
    return a - PI
}

private fun resolveLockedSlotIndex(rotationRad: Double, count: Int): Int {
    if (count <= 0) return 0
    val step = (2.0 * PI) / count
    val raw = (-rotationRad / step).roundToInt()
    return ((raw % count) + count) % count
}

private fun computeShortestTargetRotation(currentRot: Double, slotIndex: Int, count: Int): Float {
    if (count <= 0) return currentRot.toFloat()
    val step = (2.0 * PI) / count
    val delta = normalizeSignedRad(slotIndex * step + currentRot)
    return (currentRot - delta).toFloat()
}

@Composable
internal fun DefaultsCockpitRadialPreview(
    context: Context,
    selectedSet: Int,
    outerItems: List<DefaultPreviewItem>,
    innerItems: List<DefaultPreviewItem>
) {
    val sourceOuter = outerItems
    val sourceInner = innerItems
    var outerItems by remember(selectedSet, sourceOuter) { mutableStateOf(sourceOuter) }
    var innerItems by remember(selectedSet, sourceInner) { mutableStateOf(sourceInner) }
    val lockAngleRad = remember(context, selectedSet) { resolveLockAngleRad(context, selectedSet) }
    val lsColors = LightspeedStyle.colors
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var focusedRing by remember(selectedSet) { mutableIntStateOf(0) } // 0 = Outer, 1 = Inner
    val outerRot = remember(selectedSet) { Animatable(0f) }
    val innerRot = remember(selectedSet) { Animatable(0f) }

    val activeItems = if (focusedRing == 0) outerItems else innerItems
    val activeRotVal = if (focusedRing == 0) outerRot.value.toDouble() else innerRot.value.toDouble()
    val lockedIndex = resolveLockedSlotIndex(activeRotVal, activeItems.size)
    val lockedItem = activeItems.getOrNull(lockedIndex)

    val stripListState = rememberLazyListState()
    LaunchedEffect(focusedRing, lockedIndex, selectedSet) {
        if (lockedIndex in activeItems.indices) {
            stripListState.animateScrollToItem(lockedIndex)
        }
    }

    fun spinToSlot(ring: Int, slotIdx: Int) {
        val items = if (ring == 0) outerItems else innerItems
        if (items.isEmpty()) return
        focusedRing = ring
        val anim = if (ring == 0) outerRot else innerRot
        val target = computeShortestTargetRotation(anim.value.toDouble(), slotIdx, items.size)
        LightspeedHapticEngine.tick(context)
        scope.launch {
            anim.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    fun moveFocusedSlot(delta: Int) {
        val ring = focusedRing
        val list = (if (ring == 0) outerItems else innerItems).toMutableList()
        val from = resolveLockedSlotIndex((if (ring == 0) outerRot else innerRot).value.toDouble(), list.size)
        val to = from + delta
        if (from !in list.indices || to !in list.indices) return
        val moved = list.removeAt(from)
        list.add(to, moved)
        if (ring == 0) outerItems = list else innerItems = list
        LightspeedHapticEngine.tick(context)
        val anim = if (ring == 0) outerRot else innerRot
        val target = computeShortestTargetRotation(anim.value.toDouble(), to, list.size)
        scope.launch {
            anim.animateTo(target, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
        }
    }

    fun copyOrder() {
        val title = if (selectedSet == 0) "Default Gear Set 1 · Core Avionics" else "Default Gear Set 2 · Media, Games & Tinkering"
        val text = buildString {
            appendLine(title)
            appendLine("OUTER: " + outerItems.joinToString(", ") { it.token })
            append("INNER: " + innerItems.joinToString(", ") { it.token })
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Gear Set order", text))
        LightspeedHapticEngine.tick(context)
        android.widget.Toast.makeText(context, "Order copied", android.widget.Toast.LENGTH_SHORT).show()
    }

    val stageSizeDp = 300.dp
    val stagePx = with(density) { stageSizeDp.toPx() }
    val halfStagePx = stagePx * 0.5f
    val rOuterPx = halfStagePx * 0.77f
    val rInnerPx = halfStagePx * 0.44f
    val rMidPx = (rOuterPx + rInnerPx) * 0.5f
    val rHubPx = halfStagePx * 0.20f

    DeckCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedSet == 0) "Set 1 · Core Avionics" else "Set 2 · Media, Games & Tinkering",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = lsColors.textPrimary
                    )
                    Text(
                        text = "Drag wheel to spin · ◀ ▶ move the focused slot · Tap hub to switch ring",
                        fontSize = 10.5.sp,
                        color = lsColors.textSecondary
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${outerItems.size} / ${innerItems.size}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.primary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colorScheme.primary.copy(alpha = 0.16f))
                            .border(0.8.dp, colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .clickable { copyOrder() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Copy Order",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Interactive Dual-Ring Cockpit Hangar Gimbal Wheel
            Box(
                modifier = Modifier
                    .size(stageSizeDp)
                    .pointerInput(selectedSet, outerItems.size, innerItems.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            val dx0 = down.position.x - cx
                            val dy0 = down.position.y - cy
                            val dist0 = hypot(dx0, dy0)
                            val targetRing = when {
                                dist0 <= rHubPx -> -1
                                dist0 <= rMidPx -> 1
                                else -> 0
                            }
                            var prevAngle = atan2(dy0.toDouble(), dx0.toDouble())
                            var totalDragRad = 0.0
                            var dragged = false

                            if (targetRing >= 0 && focusedRing != targetRing) {
                                focusedRing = targetRing
                            }
                            val anim = if (targetRing == 1) innerRot else outerRot
                            val ringCount = if (targetRing == 1) innerItems.size else outerItems.size
                            var lastLocked = resolveLockedSlotIndex(anim.value.toDouble(), ringCount)

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (!dragged) {
                                        if (targetRing == -1) {
                                            focusedRing = if (focusedRing == 0) 1 else 0
                                            LightspeedHapticEngine.tick(context)
                                        }
                                    } else if (targetRing >= 0 && ringCount > 0) {
                                        val snapIdx = resolveLockedSlotIndex(anim.value.toDouble(), ringCount)
                                        val snapTarget = computeShortestTargetRotation(anim.value.toDouble(), snapIdx, ringCount)
                                        scope.launch {
                                            anim.animateTo(
                                                snapTarget,
                                                spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)
                                            )
                                        }
                                    }
                                    break
                                }
                                if (targetRing >= 0) {
                                    val dx = change.position.x - cx
                                    val dy = change.position.y - cy
                                    if (hypot(dx, dy) > rHubPx * 0.5f) {
                                        val curAngle = atan2(dy.toDouble(), dx.toDouble())
                                        val delta = normalizeSignedRad(curAngle - prevAngle)
                                        prevAngle = curAngle
                                        totalDragRad += kotlin.math.abs(delta)
                                        if (totalDragRad > 0.035) {
                                            dragged = true
                                            change.consume()
                                            val nextRot = (anim.value + delta).toFloat()
                                            scope.launch { anim.snapTo(nextRot) }
                                            val nowLocked = resolveLockedSlotIndex(nextRot.toDouble(), ringCount)
                                            if (nowLocked != lastLocked) {
                                                lastLocked = nowLocked
                                                LightspeedHapticEngine.tick(context)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val primaryColor = colorScheme.primary
                val accentColor = lsColors.accent
                val trackBase = lsColors.textPrimary
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    val outerActive = focusedRing == 0
                    val innerActive = focusedRing == 1

                    // 12-sector subtle Hangar radial spokes
                    for (s in 0 until 12) {
                        val ang = s * (PI / 6.0)
                        val p0 = Offset(center.x + (rHubPx * cos(ang)).toFloat(), center.y + (rHubPx * sin(ang)).toFloat())
                        val p1 = Offset(center.x + ((rOuterPx + 20.dp.toPx()) * cos(ang)).toFloat(), center.y + ((rOuterPx + 20.dp.toPx()) * sin(ang)).toFloat())
                        drawLine(color = trackBase.copy(alpha = 0.05f), start = p0, end = p1, strokeWidth = 1.dp.toPx())
                    }

                    // Outer Gimbal Track (Ring 01)
                    val outerTrackW = 36.dp.toPx()
                    drawCircle(
                        color = if (outerActive) primaryColor.copy(alpha = 0.13f) else trackBase.copy(alpha = 0.045f),
                        radius = rOuterPx,
                        center = center,
                        style = Stroke(width = outerTrackW)
                    )
                    drawCircle(
                        color = if (outerActive) primaryColor.copy(alpha = 0.55f) else trackBase.copy(alpha = 0.18f),
                        radius = rOuterPx + outerTrackW * 0.5f,
                        center = center,
                        style = Stroke(width = if (outerActive) 1.6.dp.toPx() else 1.dp.toPx())
                    )
                    drawCircle(
                        color = if (outerActive) primaryColor.copy(alpha = 0.38f) else trackBase.copy(alpha = 0.14f),
                        radius = rOuterPx - outerTrackW * 0.5f,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // Outer rotating gear teeth ticks
                    val outTeeth = (outerItems.size * 2).coerceIn(12, 36)
                    for (t in 0 until outTeeth) {
                        val ang = outerRot.value.toDouble() + (2.0 * PI * t / outTeeth)
                        val r0 = rOuterPx + outerTrackW * 0.5f
                        val r1 = r0 + 4.dp.toPx()
                        drawLine(
                            color = if (outerActive) primaryColor.copy(alpha = 0.45f) else trackBase.copy(alpha = 0.16f),
                            start = Offset(center.x + (r0 * cos(ang)).toFloat(), center.y + (r0 * sin(ang)).toFloat()),
                            end = Offset(center.x + (r1 * cos(ang)).toFloat(), center.y + (r1 * sin(ang)).toFloat()),
                            strokeWidth = 1.8.dp.toPx()
                        )
                    }

                    // Inner Gimbal Track (Ring 02)
                    val innerTrackW = 31.dp.toPx()
                    drawCircle(
                        color = if (innerActive) accentColor.copy(alpha = 0.15f) else trackBase.copy(alpha = 0.045f),
                        radius = rInnerPx,
                        center = center,
                        style = Stroke(width = innerTrackW)
                    )
                    drawCircle(
                        color = if (innerActive) accentColor.copy(alpha = 0.60f) else trackBase.copy(alpha = 0.18f),
                        radius = rInnerPx + innerTrackW * 0.5f,
                        center = center,
                        style = Stroke(width = if (innerActive) 1.6.dp.toPx() else 1.dp.toPx())
                    )
                    drawCircle(
                        color = if (innerActive) accentColor.copy(alpha = 0.40f) else trackBase.copy(alpha = 0.14f),
                        radius = rInnerPx - innerTrackW * 0.5f,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )

                    // Focus pointer sits where the real Cockpit Hangar locks (9 o'clock Classic / 3 o'clock Dynamic Flank)
                    val dirX = cos(lockAngleRad).toFloat()
                    val dirY = sin(lockAngleRad).toFloat()
                    val pointerR = if (outerActive) {
                        rOuterPx + outerTrackW * 0.5f + 3.dp.toPx()
                    } else {
                        rInnerPx + innerTrackW * 0.5f + 2.dp.toPx()
                    }
                    val activeLockTint = if (outerActive) primaryColor else accentColor
                    val tip = Offset(center.x + dirX * pointerR, center.y + dirY * pointerR)
                    val baseC = Offset(tip.x + dirX * 8.dp.toPx(), tip.y + dirY * 8.dp.toPx())
                    val perp = Offset(-dirY, dirX)
                    val tri = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(baseC.x + perp.x * 5.5.dp.toPx(), baseC.y + perp.y * 5.5.dp.toPx())
                        lineTo(baseC.x - perp.x * 5.5.dp.toPx(), baseC.y - perp.y * 5.5.dp.toPx())
                        close()
                    }
                    drawPath(path = tri, color = activeLockTint)
                }

                // Orbiting Outer Ring Pods
                val outerPodDp: Dp = when {
                    outerItems.size >= 17 -> 30.dp
                    outerItems.size >= 13 -> 33.dp
                    else -> 37.dp
                }
                val outerLockedIdx = resolveLockedSlotIndex(outerRot.value.toDouble(), outerItems.size)
                outerItems.forEachIndexed { idx, item ->
                    val step = (2.0 * PI) / outerItems.size.coerceAtLeast(1)
                    val ang = lockAngleRad + idx * step + outerRot.value.toDouble()
                    val ox = (rOuterPx * cos(ang)).roundToInt()
                    val oy = (rOuterPx * sin(ang)).roundToInt()
                    val isLocked = focusedRing == 0 && idx == outerLockedIdx
                    OrbitGearIconPod(
                        item = item,
                        podSize = if (isLocked) outerPodDp + 5.dp else outerPodDp,
                        isLocked = isLocked,
                        isRingFocused = focusedRing == 0,
                        accentTint = colorScheme.primary,
                        modifier = Modifier.offset { IntOffset(ox, oy) },
                        onClick = { spinToSlot(ring = 0, slotIdx = idx) }
                    )
                }

                // Orbiting Inner Ring Pods
                val innerPodDp: Dp = when {
                    innerItems.size >= 11 -> 27.dp
                    innerItems.size >= 8 -> 30.dp
                    else -> 33.dp
                }
                val innerLockedIdx = resolveLockedSlotIndex(innerRot.value.toDouble(), innerItems.size)
                innerItems.forEachIndexed { idx, item ->
                    val step = (2.0 * PI) / innerItems.size.coerceAtLeast(1)
                    val ang = lockAngleRad + idx * step + innerRot.value.toDouble()
                    val ix = (rInnerPx * cos(ang)).roundToInt()
                    val iy = (rInnerPx * sin(ang)).roundToInt()
                    val isLocked = focusedRing == 1 && idx == innerLockedIdx
                    OrbitGearIconPod(
                        item = item,
                        podSize = if (isLocked) innerPodDp + 5.dp else innerPodDp,
                        isLocked = isLocked,
                        isRingFocused = focusedRing == 1,
                        accentTint = lsColors.accent,
                        modifier = Modifier.offset { IntOffset(ix, iy) },
                        onClick = { spinToSlot(ring = 1, slotIdx = idx) }
                    )
                }

                // Central Cockpit Hangar Hub (taps switch Outer <-> Inner Gear)
                val hubTint = if (focusedRing == 0) colorScheme.primary else lsColors.accent
                Column(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(hubTint.copy(alpha = 0.16f))
                        .border(1.4.dp, hubTint.copy(alpha = 0.72f), CircleShape)
                        .clickable {
                            focusedRing = if (focusedRing == 0) 1 else 0
                            LightspeedHapticEngine.tick(context)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (focusedRing == 0) "OUTER" else "INNER",
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        color = hubTint
                    )
                    Text(
                        text = "${lockedIndex + 1}/${activeItems.size.coerceAtLeast(1)}",
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = lsColors.textPrimary
                    )
                }
            }

            // Ring Focus Switcher Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "Outer Gear (${outerItems.size})",
                    1 to "Inner Gear (${innerItems.size})"
                ).forEach { (ringIdx, title) ->
                    val active = focusedRing == ringIdx
                    val tint = if (ringIdx == 0) colorScheme.primary else lsColors.accent
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) tint.copy(alpha = 0.18f) else lsColors.textPrimary.copy(alpha = 0.05f))
                            .border(
                                width = if (active) 1.1.dp else 0.6.dp,
                                color = if (active) tint.copy(alpha = 0.75f) else lsColors.borderSubtle.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable {
                                focusedRing = ringIdx
                                LightspeedHapticEngine.tick(context)
                            }
                            .padding(vertical = 6.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) tint else lsColors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Focused Top-Reticle Slot HUD Card + Prev / Next Spin Controls
            if (lockedItem != null) {
                val activeTint = if (focusedRing == 0) colorScheme.primary else lsColors.accent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(activeTint.copy(alpha = 0.10f))
                        .border(0.9.dp, activeTint.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OrbitGearIconPod(
                        item = lockedItem,
                        podSize = 38.dp,
                        isLocked = true,
                        isRingFocused = true,
                        accentTint = activeTint,
                        onClick = {}
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = lockedItem.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = lsColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val kindLabel = if (lockedItem.isSystemAction) "SYSTEM ACTION" else "INSTALLED APP"
                        val ringTag = if (focusedRing == 0) "OUTER" else "INNER"
                        Text(
                            text = "$ringTag #${lockedIndex + 1}/${activeItems.size} · $kindLabel",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = activeTint
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .clickable(enabled = lockedIndex > 0) { moveFocusedSlot(-1) }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "◀", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = lsColors.textPrimary)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .clickable(enabled = lockedIndex < activeItems.lastIndex) { moveFocusedSlot(1) }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "▶", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = lsColors.textPrimary)
                        }
                    }
                }
            }

            // Compact Horizontal Orbit Strip (tap any pill to spin that slot to 12 o'clock)
            LazyRow(
                state = stripListState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                itemsIndexed(activeItems, key = { idx, it -> "${focusedRing}_${idx}_${it.token}" }) { idx, item ->
                    val isLocked = idx == lockedIndex
                    val activeTint = if (focusedRing == 0) colorScheme.primary else lsColors.accent
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isLocked) activeTint.copy(alpha = 0.18f) else lsColors.textPrimary.copy(alpha = 0.05f))
                            .border(
                                width = if (isLocked) 1.dp else 0.6.dp,
                                color = if (isLocked) activeTint.copy(alpha = 0.7f) else lsColors.borderSubtle.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { spinToSlot(focusedRing, idx) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "#${idx + 1}",
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = if (isLocked) activeTint else lsColors.textSecondary
                        )
                        Text(
                            text = item.label,
                            fontSize = 11.sp,
                            fontWeight = if (isLocked) FontWeight.Bold else FontWeight.Medium,
                            color = if (isLocked) lsColors.textPrimary else lsColors.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbitGearIconPod(
    item: DefaultPreviewItem,
    podSize: Dp,
    isLocked: Boolean,
    isRingFocused: Boolean,
    accentTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val bmp = remember(item.token, item.drawable) {
        try {
            item.drawable?.toBitmap(96, 96)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    Box(
        modifier = modifier
            .size(podSize)
            .clip(CircleShape)
            .background(
                when {
                    isLocked -> accentTint.copy(alpha = 0.28f)
                    item.isSystemAction -> accentTint.copy(alpha = if (isRingFocused) 0.16f else 0.09f)
                    else -> lsColors.textPrimary.copy(alpha = if (isRingFocused) 0.11f else 0.06f)
                }
            )
            .border(
                width = if (isLocked) 1.6.dp else 0.75.dp,
                color = when {
                    isLocked -> accentTint
                    isRingFocused -> accentTint.copy(alpha = 0.42f)
                    else -> lsColors.borderSubtle.copy(alpha = 0.45f)
                },
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val innerImgDp = if (item.isSystemAction) podSize * 0.62f else podSize * 0.84f
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = item.label,
                modifier = Modifier
                    .size(innerImgDp)
                    .clip(CircleShape),
                alpha = if (isRingFocused) 1f else 0.68f
            )
        } else if (item.fallbackVector != null) {
            Icon(
                imageVector = item.fallbackVector,
                contentDescription = item.label,
                tint = if (isRingFocused) accentTint else accentTint.copy(alpha = 0.65f),
                modifier = Modifier.size(podSize * 0.56f)
            )
        } else {
            Text(
                text = item.label.take(2).uppercase(),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = accentTint
            )
        }
    }
}
