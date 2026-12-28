package com.sbf.lightspeed.settings

import android.content.Context
import android.content.res.Configuration
import android.hardware.SensorManager
import android.os.Build
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.search.OverscrollSlot
import com.sbf.lightspeed.search.SearchSlotConfig
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class OnboardingDevicePose(val angleDeg: Int) {
    PORTRAIT(0),
    LANDSCAPE_LEFT(90),
    UPSIDE_DOWN(180),
    LANDSCAPE_RIGHT(270);

    val isLandscape: Boolean
        get() = this == LANDSCAPE_LEFT || this == LANDSCAPE_RIGHT
}

internal fun resolveDevicePoseFromAngles(
    sensorDegrees: Int,
    displayRotation: Int,
    configOrientation: Int
): OnboardingDevicePose {
    if (sensorDegrees != OrientationEventListener.ORIENTATION_UNKNOWN && sensorDegrees in 0..359) {
        return when {
            sensorDegrees in 320..359 || sensorDegrees in 0..40 -> OnboardingDevicePose.PORTRAIT
            sensorDegrees in 50..130 -> OnboardingDevicePose.LANDSCAPE_RIGHT
            sensorDegrees in 140..220 -> OnboardingDevicePose.UPSIDE_DOWN
            sensorDegrees in 230..310 -> OnboardingDevicePose.LANDSCAPE_LEFT
            else -> poseFromDisplay(displayRotation, configOrientation)
        }
    }
    return poseFromDisplay(displayRotation, configOrientation)
}

private fun poseFromDisplay(displayRotation: Int, configOrientation: Int): OnboardingDevicePose =
    when (displayRotation) {
        Surface.ROTATION_90 -> OnboardingDevicePose.LANDSCAPE_LEFT
        Surface.ROTATION_180 -> OnboardingDevicePose.UPSIDE_DOWN
        Surface.ROTATION_270 -> OnboardingDevicePose.LANDSCAPE_RIGHT
        else -> if (configOrientation == Configuration.ORIENTATION_LANDSCAPE) {
            OnboardingDevicePose.LANDSCAPE_LEFT
        } else {
            OnboardingDevicePose.PORTRAIT
        }
    }

private fun currentDisplayRotation(context: Context): Int = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        context.display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
            ?: Surface.ROTATION_0
    }
} catch (_: Exception) {
    Surface.ROTATION_0
}

/**
 * Animation-first, device- and orientation-reactive Welcome Aboard hero.
 * Renders a live phone or tablet outline that responds to real rotation (portrait, landscape,
 * upside-down) while animating the Astrogation Core pill across the 3 core motions:
 * 0 = Inward -> Cockpit Gear Sets
 * 1 = Vertical -> Category Cruise
 * 2 = Top -> Central Command
 */
@Composable
internal fun OnboardingDeviceMotionHero(
    cockpitLabel: String,
    cruiseLabel: String,
    searchHubLabel: String,
    commandLabel: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val lsColors = LightspeedStyle.colors
    val primary = lsColors.accent
    val secondary = lsColors.accentInfo
    val outline = lsColors.textPrimary.copy(alpha = 0.62f)
    val isTablet = config.smallestScreenWidthDp >= 600

    var sensorDegrees by remember { mutableIntStateOf(OrientationEventListener.ORIENTATION_UNKNOWN) }
    val displayRot = currentDisplayRotation(context)
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context, SensorManager.SENSOR_DELAY_UI) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation != ORIENTATION_UNKNOWN) {
                    sensorDegrees = orientation
                }
            }
        }
        if (listener.canDetectOrientation()) {
            listener.enable()
        }
        onDispose {
            try { listener.disable() } catch (_: Exception) {}
        }
    }

    val pose = resolveDevicePoseFromAngles(sensorDegrees, displayRot, config.orientation)
    var activeStep by remember { mutableIntStateOf(0) } // 0 = Inward (Gear Sets), 1 = Vertical (Cruise), 2 = Top (Central Command)
    var stepLoopNonce by remember { mutableIntStateOf(0) }
    val motionProgress = remember { Animatable(0f) }

    LaunchedEffect(activeStep, stepLoopNonce) {
        motionProgress.snapTo(0f)
        motionProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing)
        )
        delay(1050L)
        activeStep = (activeStep + 1) % 3
    }

    val targetAspect = when {
        isTablet && pose.isLandscape -> 1.48f
        isTablet -> 0.72f
        pose.isLandscape -> 1.92f
        else -> 0.52f
    }
    val animatedAspect by animateFloatAsState(
        targetValue = targetAspect,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "device_aspect"
    )
    val upsideDownFactor by animateFloatAsState(
        targetValue = if (pose == OnboardingDevicePose.UPSIDE_DOWN) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "upside_down"
    )

    val topSlot = remember(context) { SearchSlotConfig.top(context) }
    val bottomSlot = remember(context) { SearchSlotConfig.bottom(context) }
    val searchIsTop = topSlot == OverscrollSlot.SearchHub && bottomSlot != OverscrollSlot.SearchHub
    val commandIsTop = topSlot == OverscrollSlot.CentralCommand || bottomSlot != OverscrollSlot.CentralCommand
    val searchGlyph = if (searchIsTop) "↑" else "↓"
    val commandGlyph = if (commandIsTop && !searchIsTop) "↑" else if (!commandIsTop) "↓" else "↑"

    val stageShape = RoundedCornerShape(16.dp)
    val formFactorLabel = lsString(if (isTablet) R.string.wel_device_tablet else R.string.wel_device_phone)
    val poseLabel = when (pose) {
        OnboardingDevicePose.PORTRAIT -> lsString(R.string.wel_pose_portrait)
        OnboardingDevicePose.UPSIDE_DOWN -> lsString(R.string.wel_pose_inverted)
        OnboardingDevicePose.LANDSCAPE_LEFT,
        OnboardingDevicePose.LANDSCAPE_RIGHT -> lsString(R.string.wel_pose_landscape)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(stageShape)
            .background(primary.copy(alpha = 0.06f))
            .border(0.8.dp, primary.copy(alpha = 0.28f), stageShape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Subtle live form-factor + rotation telemetry badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = lsString(R.string.wel_anim_live_hint),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$formFactorLabel · $poseLabel",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = primary,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(primary.copy(alpha = 0.14f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }

        // Animated Phone / Tablet Outline Canvas
        val arrowTipPath = remember { Path() }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
        ) {
            val w = size.width
            val h = size.height
            val p = motionProgress.value
            val maxDevH = h * 0.88f
            val maxDevW = w * 0.78f

            var devH = maxDevH
            var devW = devH * animatedAspect
            if (devW > maxDevW) {
                devW = maxDevW
                devH = (devW / animatedAspect).coerceAtMost(maxDevH)
            }
            val devL = (w - devW) * 0.5f
            val devT = (h - devH) * 0.5f
            val corner = (if (isTablet) 11f else 14f) * density
            val strokePx = 1.8f * density

            // Device body
            drawRoundRect(
                color = primary.copy(alpha = 0.07f),
                topLeft = Offset(devL, devT),
                size = Size(devW, devH),
                cornerRadius = CornerRadius(corner, corner)
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(devL, devT),
                size = Size(devW, devH),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = strokePx)
            )

            // Bezel camera / speaker cue (reacts to portrait, landscape, and 180° upside-down)
            if (pose.isLandscape) {
                val camX = if (pose == OnboardingDevicePose.LANDSCAPE_LEFT) devL + 6f * density else devL + devW - 6f * density
                drawCircle(
                    color = outline.copy(alpha = 0.7f),
                    radius = 2.2f * density,
                    center = Offset(camX, devT + devH * 0.5f)
                )
            } else {
                val topY = devT + 6f * density
                val botY = devT + devH - 6f * density
                val camY = topY + (botY - topY) * upsideDownFactor
                if (isTablet) {
                    drawCircle(
                        color = outline.copy(alpha = 0.7f),
                        radius = 2.2f * density,
                        center = Offset(devL + devW * 0.5f, camY)
                    )
                } else {
                    drawLine(
                        color = outline.copy(alpha = 0.7f),
                        start = Offset(devL + devW * 0.37f, camY),
                        end = Offset(devL + devW * 0.63f, camY),
                        strokeWidth = 1.6f * density,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Astrogation Core resting pill on the right flank
            val pillW = 3.8f * density
            val pillH = (devH * 0.26f).coerceIn(20f * density, 38f * density)
            val restX = devL + devW - pillW * 0.75f
            val restCy = devT + devH * 0.52f

            // Resting core rail glow
            drawRoundRect(
                color = primary.copy(alpha = 0.28f),
                topLeft = Offset(restX - pillW * 0.5f, restCy - pillH * 0.5f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillW * 0.5f, pillW * 0.5f)
            )

            // Animated phase visuals inside the device screen
            when (activeStep) {
                0 -> {
                    // INWARD -> Cockpit Gear Sets
                    val targetX = devL + devW * 0.48f
                    val curX = restX + (targetX - restX) * p
                    val curY = restCy

                    // Motion trail
                    drawLine(
                        color = primary.copy(alpha = 0.75f),
                        start = Offset(restX - 3f * density, curY),
                        end = Offset(curX + 5f * density, curY),
                        strokeWidth = 1.8f * density,
                        cap = StrokeCap.Round
                    )
                    // Blooming orbital Cockpit Gear Ring
                    val gearScale = ((p - 0.22f) / 0.78f).coerceIn(0f, 1f)
                    if (gearScale > 0.02f) {
                        val ringR = minOf(devW, devH) * 0.26f * gearScale
                        val ringCx = devL + devW * 0.44f
                        val ringCy = restCy
                        drawCircle(
                            color = primary.copy(alpha = 0.28f * gearScale),
                            radius = ringR,
                            center = Offset(ringCx, ringCy),
                            style = Stroke(width = 1.5f * density)
                        )
                        val dots = 6
                        for (i in 0 until dots) {
                            val a = (2.0 * PI * i / dots) + p * 0.9
                            val dx = ringCx + (ringR * cos(a)).toFloat()
                            val dy = ringCy + (ringR * sin(a)).toFloat()
                            drawCircle(
                                color = if (i == 0) primary else secondary.copy(alpha = 0.85f * gearScale),
                                radius = (if (i == 0) 3.8f else 2.8f) * density * gearScale,
                                center = Offset(dx, dy)
                            )
                        }
                    }

                    // Active moving finger/pill orb
                    drawCircle(color = primary.copy(alpha = 0.22f), radius = 10f * density, center = Offset(curX, curY))
                    drawCircle(color = primary, radius = 4.5f * density, center = Offset(curX, curY))
                }

                1 -> {
                    // VERTICAL -> Category Cruise
                    val travel = devH * 0.25f
                    val wave = sin(p * PI * 2.0).toFloat()
                    val curX = restX - 4f * density
                    val curY = restCy - travel * wave

                    // Vertical rail trajectory
                    drawLine(
                        color = secondary.copy(alpha = 0.65f),
                        start = Offset(curX, restCy - travel),
                        end = Offset(curX, restCy + travel),
                        strokeWidth = 1.6f * density,
                        cap = StrokeCap.Round
                    )
                    // Live Category Cruise pills reacting vertically inside the display
                    val rows = 4
                    val listL = devL + devW * 0.14f
                    val listW = devW * 0.56f
                    val rowH = (devH * 0.10f).coerceIn(7f * density, 12f * density)
                    val gap = rowH * 0.55f
                    val totalH = rows * rowH + (rows - 1) * gap
                    val startY = devT + (devH - totalH) * 0.5f
                    val activeRow = (((1f - wave) * 0.5f) * (rows - 1)).toInt().coerceIn(0, rows - 1)
                    for (r in 0 until rows) {
                        val ry = startY + r * (rowH + gap)
                        val isFocused = r == activeRow
                        drawRoundRect(
                            color = if (isFocused) secondary.copy(alpha = 0.55f) else outline.copy(alpha = 0.22f),
                            topLeft = Offset(listL, ry),
                            size = Size(if (isFocused) listW else listW * 0.78f, rowH),
                            cornerRadius = CornerRadius(rowH * 0.45f, rowH * 0.45f)
                        )
                    }

                    drawCircle(color = secondary.copy(alpha = 0.24f), radius = 10f * density, center = Offset(curX, curY))
                    drawCircle(color = secondary, radius = 4.5f * density, center = Offset(curX, curY))
                }

                else -> {
                    // Step 2 = Search Hub (direction matches real overscroll slot: ↓ by default on fresh install, ↑ if user placed Search Hub on top)
                    // Step 3 = Central Command (direction matches real overscroll slot: ↑ by default on fresh install)
                    val animateUp = if (activeStep == 2) searchIsTop else commandIsTop
                    val targetY = if (animateUp) devT + devH * 0.18f else devT + devH * 0.82f
                    val curX = restX - 4f * density
                    val curY = restCy + (targetY - restCy) * p

                    // Vertical overscroll trajectory arrow
                    drawLine(
                        color = primary.copy(alpha = 0.75f),
                        start = Offset(curX, restCy),
                        end = Offset(curX, curY),
                        strokeWidth = 1.8f * density,
                        cap = StrokeCap.Round
                    )
                    val tipDir = if (animateUp) 5f * density else -5f * density
                    arrowTipPath.reset()
                    arrowTipPath.moveTo(curX - 4f * density, curY + tipDir)
                    arrowTipPath.lineTo(curX, curY)
                    arrowTipPath.lineTo(curX + 4f * density, curY + tipDir)
                    drawPath(
                        arrowTipPath,
                        color = primary,
                        style = Stroke(width = 1.6f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // Panel illuminating from the matching overscroll edge
                    val panelReveal = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    if (panelReveal > 0.02f) {
                        val padX = devW * 0.11f
                        val panelH = devH * 0.54f * panelReveal
                        val panelTop = if (animateUp) devT + devH * 0.14f else (devT + devH * 0.86f) - panelH
                        drawRoundRect(
                            color = primary.copy(alpha = 0.18f * panelReveal),
                            topLeft = Offset(devL + padX, panelTop),
                            size = Size(devW - padX * 2f, panelH),
                            cornerRadius = CornerRadius(8f * density, 8f * density)
                        )
                        drawRoundRect(
                            color = primary.copy(alpha = 0.75f * panelReveal),
                            topLeft = Offset(devL + padX, panelTop),
                            size = Size(devW - padX * 2f, panelH),
                            cornerRadius = CornerRadius(8f * density, 8f * density),
                            style = Stroke(width = 1.3f * density)
                        )
                    }

                    drawCircle(color = primary.copy(alpha = 0.22f), radius = 10f * density, center = Offset(curX, curY))
                    drawCircle(color = primary, radius = 4.5f * density, center = Offset(curX, curY))
                }
            }
        }

        // 3+1 pill layout aligned with the "Daily Workspace" / "Control Plane" cards below:
        // 3 highlighted Daily Workspace pills synced to the animation + 1 muted Central Command pill.
        // Arrows match the live Top/Bottom overscroll slot configuration (default: ↑ Central Command, ↓ Search Hub).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val steps = listOf(
                Triple(0, "←", cockpitLabel),
                Triple(1, "↕", cruiseLabel),
                Triple(2, searchGlyph, searchHubLabel)
            )
            steps.forEach { (idx, glyph, label) ->
                val selected = activeStep == idx
                val tint = if (idx == 1) secondary else primary
                OnboardingHeroPill(
                    glyph = glyph,
                    label = label,
                    selected = selected,
                    tint = tint,
                    muted = false,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            LightspeedHapticEngine.tick(context)
                            activeStep = idx
                            stepLoopNonce++
                        }
                )
            }
        }
        OnboardingHeroPill(
            glyph = commandGlyph,
            label = commandLabel,
            selected = activeStep == 3,
            tint = primary,
            muted = activeStep != 3,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    LightspeedHapticEngine.tick(context)
                    activeStep = 3
                    stepLoopNonce++
                }
        )
    }
}

@Composable
private fun OnboardingHeroPill(
    glyph: String,
    label: String,
    selected: Boolean,
    tint: androidx.compose.ui.graphics.Color,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    var labelFontSizeSp by remember(label) { mutableFloatStateOf(10.5f) }
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier = modifier
            .heightIn(min = if (muted) 34.dp else 44.dp)
            .clip(shape)
            .background(
                when {
                    muted -> lsColors.textPrimary.copy(alpha = 0.035f)
                    selected -> tint.copy(alpha = 0.22f)
                    else -> lsColors.textPrimary.copy(alpha = 0.05f)
                }
            )
            .border(
                width = if (selected) 1.dp else 0.6.dp,
                color = if (selected) tint.copy(alpha = 0.72f) else lsColors.borderSubtle.copy(alpha = if (muted) 0.30f else 0.45f),
                shape = shape
            )
            .padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = glyph,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (selected) tint else lsColors.textSecondary.copy(alpha = if (muted) 0.6f else 1f),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = label,
            fontSize = labelFontSizeSp.sp,
            lineHeight = (labelFontSizeSp * 1.18f).sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                muted -> lsColors.textSecondary.copy(alpha = 0.75f)
                selected -> lsColors.textPrimary
                else -> lsColors.textSecondary
            },
            textAlign = TextAlign.Center,
            maxLines = 2,
            onTextLayout = { result ->
                if ((result.hasVisualOverflow || result.didOverflowWidth || result.didOverflowHeight) &&
                    labelFontSizeSp > 7.5f
                ) {
                    labelFontSizeSp = (labelFontSizeSp - 0.6f).coerceAtLeast(7.5f)
                }
            }
        )
    }
}
