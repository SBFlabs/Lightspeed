package com.sbf.lightspeed.system.display

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Carved bulkhead claw-mark tally layer rendered directly onto the Airlock card's
 * dark background surface along its left & right flanks (Placement B).
 *
 * Visual design:
 * - Only earned marks are carved (0 opens = unscarred hull).
 * - Opens 1..4 carve four parallel, slightly curved tapered bear/tiger claw gouges.
 * - Open 5 carves a diagonal 5th cross-slash across all four to seal the cluster.
 * - Clusters alternate left flank (top-left beside the title) -> right flank (top-right)
 *   and step cleanly down the card margins behind the content.
 * - Older marks stay dim & recessed; the newest mark animates a brief fresh-rake carve-in
 *   before settling down into a subtle recessed scar.
 */
@Composable
internal fun AirlockClawScarsLayer(
    openCount: Int,
    lowColor: Color,
    mediumColor: Color,
    highColor: Color,
    modifier: Modifier = Modifier
) {
    if (openCount <= 0) return

    val clusters = remember(openCount) { AirlockSessionEngine.buildClawClusters(openCount) }
    val baseTint = when {
        openCount >= 10 -> highColor
        openCount >= 5 -> mediumColor
        else -> lowColor
    }

    // Fresh-rake carve-in animation for the newest mark (0f -> 1f carve, then glow fades out)
    val carveProgress = remember(openCount) { Animatable(0f) }
    val freshGlow = remember(openCount) { Animatable(1f) }

    LaunchedEffect(openCount) {
        carveProgress.snapTo(0f)
        freshGlow.snapTo(1f)
        carveProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
        )
        freshGlow.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing)
        )
    }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas

        val padX = 11.dp.toPx()
        val topOffsetLeft = 14.dp.toPx()
        // Slightly lower on top-right so cluster 1 sits cleanly below the corner `!` info badge
        val topOffsetRight = 32.dp.toPx()
        val clawSpacing = 6.2.dp.toPx()
        val clawLen = 28.dp.toPx()
        val rowStep = 40.dp.toPx()
        val maxRowsPerFlank = (((size.height - 28.dp.toPx()) / rowStep).toInt()).coerceAtLeast(1)

        val recessedGrooveColor = Color.Black.copy(alpha = 0.50f)
        val dimAlpha = 0.28f
        val freshPeakAlpha = 0.78f

        for (cluster in clusters) {
            if (cluster.rowOnFlank >= maxRowsPerFlank) continue

            val dir = if (cluster.isLeftFlank) 1f else -1f
            val baseY = (if (cluster.isLeftFlank) topOffsetLeft else topOffsetRight) + cluster.rowOnFlank * rowStep
            if (baseY + clawLen > size.height - 10.dp.toPx()) continue

            val verticalBars = cluster.marksInCluster.coerceAtMost(4)
            val hasCrossSlash = cluster.marksInCluster >= 5
            val clusterAnchorX = if (cluster.isLeftFlank) {
                padX
            } else {
                size.width - padX - (3 * clawSpacing)
            }

            // 1. Draw the 1..4 parallel curved claw gouges
            for (i in 0 until verticalBars) {
                val isNewest = cluster.containsNewestMark && !hasCrossSlash && (i == verticalBars - 1)
                val progress = if (isNewest) carveProgress.value else 1f
                val alpha = if (isNewest) {
                    dimAlpha + (freshPeakAlpha - dimAlpha) * freshGlow.value
                } else {
                    dimAlpha
                }
                val jitter = sin((cluster.clusterIndex * 7 + i * 3).toFloat()) * 1.6.dp.toPx()
                val startX = clusterAnchorX + i * clawSpacing + jitter * 0.35f
                val startY = baseY + (i * 1.3.dp.toPx()) + jitter * 0.4f
                val slantX = dir * (4.8.dp.toPx() + i * 0.45.dp.toPx())
                val endX = startX + slantX
                val endY = startY + clawLen - (i % 2) * 2.2.dp.toPx()
                val curveBend = dir * (3.2.dp.toPx())

                drawTaperedClawGouge(
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    bendPx = curveBend,
                    maxHalfWidthPx = 1.45.dp.toPx(),
                    progress = progress,
                    grooveColor = recessedGrooveColor,
                    rimColor = baseTint.copy(alpha = alpha)
                )
            }

            // 2. Draw the 5th diagonal cross-slash raking across all 4 gouges
            if (hasCrossSlash) {
                val isNewest = cluster.containsNewestMark
                val progress = if (isNewest) carveProgress.value else 1f
                val alpha = if (isNewest) {
                    dimAlpha + (freshPeakAlpha - dimAlpha) * freshGlow.value
                } else {
                    dimAlpha + 0.06f
                }

                val leftEdgeX = clusterAnchorX - 3.dp.toPx()
                val rightEdgeX = clusterAnchorX + 3 * clawSpacing + 6.dp.toPx()
                val slashStart = if (cluster.isLeftFlank) {
                    Offset(leftEdgeX, baseY + clawLen * 0.80f)
                } else {
                    Offset(rightEdgeX, baseY + clawLen * 0.80f)
                }
                val slashEnd = if (cluster.isLeftFlank) {
                    Offset(rightEdgeX, baseY + clawLen * 0.14f)
                } else {
                    Offset(leftEdgeX, baseY + clawLen * 0.14f)
                }

                drawTaperedClawGouge(
                    start = slashStart,
                    end = slashEnd,
                    bendPx = -dir * 2.6.dp.toPx(),
                    maxHalfWidthPx = 1.7.dp.toPx(),
                    progress = progress,
                    grooveColor = recessedGrooveColor,
                    rimColor = baseTint.copy(alpha = alpha)
                )
            }
        }
    }
}

/**
 * Draws a single organic tapered bear/tiger claw gouge along a gently curved quadratic arc:
 * razor-thin entry tip -> swelled mid-gouge -> razor-thin exit tip, with a recessed dark
 * groove shadow underneath for carved-hull depth.
 */
private fun DrawScope.drawTaperedClawGouge(
    start: Offset,
    end: Offset,
    bendPx: Float,
    maxHalfWidthPx: Float,
    progress: Float,
    grooveColor: Color,
    rimColor: Color
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    if (clampedProgress <= 0.02f) return

    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy)
    if (len < 1f) return

    // Unit perpendicular normal
    val nx = -dy / len
    val ny = dx / len

    // Control point for natural claw arc
    val ctrl = Offset(
        x = (start.x + end.x) * 0.5f + nx * bendPx,
        y = (start.y + end.y) * 0.5f + ny * bendPx
    )

    val steps = 10
    val leftPts = ArrayList<Offset>(steps + 1)
    val rightPts = ArrayList<Offset>(steps + 1)

    for (s in 0..steps) {
        val t = (s.toFloat() / steps.toFloat()) * clampedProgress
        val omt = 1f - t
        // Quadratic Bézier point
        val px = omt * omt * start.x + 2f * omt * t * ctrl.x + t * t * end.x
        val py = omt * omt * start.y + 2f * omt * t * ctrl.y + t * t * end.y

        // Asymmetric claw taper profile: sharp entry, thickest around t = 0.38, long razor tail
        val localT = s.toFloat() / steps.toFloat()
        val widthFactor = sin(localT * Math.PI).toFloat().coerceAtLeast(0f) * (1.15f - 0.35f * localT)
        val halfW = maxHalfWidthPx * widthFactor

        leftPts.add(Offset(px + nx * halfW, py + ny * halfW))
        rightPts.add(Offset(px - nx * halfW, py - ny * halfW))
    }

    val grooveOffset = 1.1.dp.toPx()
    val groovePath = buildRibbonPath(leftPts, rightPts, dx = grooveOffset, dy = grooveOffset)
    val rimPath = buildRibbonPath(leftPts, rightPts, dx = 0f, dy = 0f)

    drawPath(path = groovePath, color = grooveColor)
    drawPath(path = rimPath, color = rimColor)
}

private fun buildRibbonPath(
    leftPts: List<Offset>,
    rightPts: List<Offset>,
    dx: Float,
    dy: Float
): Path {
    val path = Path()
    if (leftPts.isEmpty()) return path
    path.moveTo(leftPts[0].x + dx, leftPts[0].y + dy)
    for (i in 1 until leftPts.size) {
        path.lineTo(leftPts[i].x + dx, leftPts[i].y + dy)
    }
    for (i in rightPts.size - 1 downTo 0) {
        path.lineTo(rightPts[i].x + dx, rightPts[i].y + dy)
    }
    path.close()
    return path
}
