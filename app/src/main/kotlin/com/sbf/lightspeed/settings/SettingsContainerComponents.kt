package com.sbf.lightspeed.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import com.sbf.lightspeed.R
import kotlin.math.roundToInt
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.lsString
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.semantics
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens



@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FloatingOverlayContainer(
    title: String,
    onDismiss: () -> Unit,
    headerControl: @Composable (RowScope.() -> Unit) = {},
    onTitleClick: (() -> Unit)? = null,
    titleBadge: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val isCompactLandscape = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 420

    SyncComposeAccessibilityThrottle()

    val activeSnapshot = LocalDeckTheme.current
    val isJelly = activeSnapshot.styleId == "jelly"

    val thresholdPx = with(density) { 90.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }
    val fluidDragOffsetYState = animateFloatAsState(
        targetValue = dragOffsetY.value,
        animationSpec = spring(dampingRatio = 0.50f, stiffness = 380f),
        label = "jelly_fluid_drag"
    )
    val isJellyState = rememberUpdatedState(isJelly)
    val dragOffsetProvider = remember(dragOffsetY, fluidDragOffsetYState) {
        { if (isJellyState.value) fluidDragOffsetYState.value else dragOffsetY.value }
    }
    var hasCrossedThreshold by remember { mutableStateOf(false) }
    val isBoundedWindowBlur = CentralCommandActivity.isBoundedWindowBlurActive

    LaunchedEffect(isBoundedWindowBlur) {
        if (isBoundedWindowBlur) {
            snapshotFlow { dragOffsetY.value.roundToInt() }
                .distinctUntilChanged()
                .collect { yPx ->
                    CentralCommandActivity.updateAnyActiveWindowOffsetY(yPx)
                }
        } else {
            CentralCommandActivity.updateAnyActiveWindowOffsetY(0)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            CentralCommandActivity.updateAnyActiveWindowOffsetY(0)
        }
    }

    CompositionLocalProvider(LocalDeckCardDragOffsetY provides dragOffsetProvider) {
        DeckGlassCardSurface(
            modifier = (if (isBoundedWindowBlur) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
            })
                .graphicsLayer {
                    if (isJelly && !isBoundedWindowBlur) {
                        val stretch = (dragOffsetY.value / 550f).coerceIn(-0.06f, 0.12f)
                        scaleY = 1.0f + stretch
                        scaleX = 1.0f - stretch * 0.45f
                        transformOrigin = TransformOrigin(0.5f, 0.0f)
                    }
                }
        ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = if (isCompactLandscape) 5.dp else 10.dp)
            ) {
            // Scoped Drag Handle + Header Region (drag detection strictly scoped to header/handle)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                hasCrossedThreshold = false
                            },
                            onDragEnd = {
                                if (dragOffsetY.value >= thresholdPx) {
                                    onDismiss()
                                } else {
                                    val releaseDamping = if (isJelly) Spring.DampingRatioHighBouncy else Spring.DampingRatioMediumBouncy
                                    val releaseStiffness = if (isJelly) Spring.StiffnessLow else Spring.StiffnessMediumLow
                                    coroutineScope.launch {
                                        if (isJelly) {
                                            LightspeedHapticEngine.tick(context)
                                        }
                                        dragOffsetY.animateTo(
                                            0f,
                                            animationSpec = spring(
                                                dampingRatio = releaseDamping,
                                                stiffness = releaseStiffness
                                            )
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                val releaseDamping = if (isJelly) Spring.DampingRatioHighBouncy else Spring.DampingRatioMediumBouncy
                                val releaseStiffness = if (isJelly) Spring.StiffnessLow else Spring.StiffnessMediumLow
                                coroutineScope.launch {
                                    dragOffsetY.animateTo(
                                        0f,
                                        animationSpec = spring(
                                            dampingRatio = releaseDamping,
                                            stiffness = releaseStiffness
                                        )
                                    )
                                }
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val current = dragOffsetY.value + dragAmount
                                val newOffset = if (current <= 0f) {
                                    0f
                                } else if (current <= thresholdPx) {
                                    current
                                } else {
                                    thresholdPx + (current - thresholdPx) * 0.35f
                                }

                                if (!hasCrossedThreshold && newOffset >= thresholdPx) {
                                    hasCrossedThreshold = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    LightspeedHapticEngine.tick(context)
                                } else if (hasCrossedThreshold && newOffset < thresholdPx) {
                                    hasCrossedThreshold = false
                                }

                                coroutineScope.launch {
                                    dragOffsetY.snapTo(newOffset)
                                }
                            }
                        )
                    }
            ) {
                // Sleek Drag Handle Pill (collapsed in small-phone landscape to preserve >= 65% content viewport)
                if (!isCompactLandscape) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 38.dp, height = 4.dp)
                                .clip(CircleShape)
                                .background(lsColors.textPrimary.copy(alpha = 0.35f))
                        )
                    }
                }

                // Header Row (Title + action buttons)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isCompactLandscape) 4.dp else 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = onTitleClick != null) {
                                onTitleClick?.invoke()
                            }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                    ) {
                        BilingualTitleText(
                            title = title,
                            fontSize = if (isCompactLandscape) 16.5.sp else 20.sp,
                            minFontSize = if (isCompactLandscape) 14.sp else 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = lsColors.textPrimary,
                            preferStacked = !isCompactLandscape,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (onTitleClick != null) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = lsColors.textPrimary.copy(alpha = 0.45f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        if (titleBadge != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            titleBadge()
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        headerControl()
                    }
                }
            }

            if (!isCompactLandscape) {
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), modifier = Modifier.padding(bottom = 10.dp))
            }
            Box(modifier = Modifier.weight(1f)) {
                content()
            }
            if (footer != null && !isCompactLandscape) {
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                footer()
            }
        }
    }
}
}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CentralCommandFooter(
    context: Context,
    tipWindow: CentralCommandTipWindow = CentralCommandTipWindow.HUD_STRIP_TAB,
    onVersionClick: (() -> Unit)? = null
) {
    val lsColors = LightspeedStyle.colors
    val haptics = LocalHapticFeedback.current
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        CentralCommandContextualTipBar(
            context = context,
            windowContext = tipWindow,
            modifier = Modifier.padding(bottom = 5.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
        // Lightspeed Version Badge (Tap -> What's New, Long Press -> Copy version info)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(lsColors.textPrimary.copy(alpha = 0.06f))
                .combinedClickable(
                    onClick = { onVersionClick?.invoke() },
                    onLongClick = {
                        LightspeedHapticEngine.tick(context)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val info = "Lightspeed v$versionName (${context.packageName})"
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Lightspeed Version", info))
                        Toast.makeText(context, "Copied: $info", Toast.LENGTH_SHORT).show()
                    }
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(lsColors.accentInfo)
            )
            Text(
                text = "v$versionName",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = lsColors.textPrimary.copy(alpha = 0.85f)
            )
        }

        // Links Row (GitHub + Buy Me a Coffee)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // GitHub Button
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.08f))
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/SBFlabs/Lightspeed")).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(context, "Unable to launch browser", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_github),
                    contentDescription = "GitHub Repository",
                    tint = lsColors.textPrimary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "GitHub",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = lsColors.textPrimary.copy(alpha = 0.9f),
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Lightspeed Infinity (Rocket Fuel Can) Button — routes through LightspeedInfinityDialog
            val unlockEpoch by LightspeedInfinityManager.unlockEpoch.collectAsState()
            val isPermanentlyUnlocked = remember(unlockEpoch) { LightspeedInfinityManager.isPermanentlyUnlocked(context) }
            val trialStatus = remember(unlockEpoch) { LightspeedInfinityManager.getTrialStatus(context) }
            var showInfinityDialog by remember { mutableStateOf(false) }
            if (showInfinityDialog) {
                LightspeedInfinityDialog(
                    context = context,
                    onDismiss = { showInfinityDialog = false }
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LightspeedTokens.StatusGoldAlt.copy(alpha = if (isPermanentlyUnlocked) 0.14f else 0.18f))
                    .border(0.9.dp, LightspeedTokens.StatusGoldAlt.copy(alpha = 0.50f), RoundedCornerShape(10.dp))
                    .clickable {
                        LightspeedHapticEngine.tick(context)
                        showInfinityDialog = true
                    }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = when {
                        isPermanentlyUnlocked -> lsString(R.string.fc_inf_footer_unlocked)
                        trialStatus.isActive -> lsString(R.string.fc_inf_footer_trial, trialStatus.remainingDaysCeil)
                        else -> lsString(R.string.fc_inf_footer_locked)
                    },
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = LightspeedTokens.StatusGoldAlt,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        }
    }
}


@Composable
private fun AccordionAnimatedBody(
    isExpanded: Boolean,
    contentPadding: PaddingValues,
    verticalSpacing: Dp = 0.dp,
    animate: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    if (animate) {
        androidx.compose.animation.AnimatedVisibility(
            visible = isExpanded,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = 135,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                )
            ) + androidx.compose.animation.fadeIn(
                animationSpec = androidx.compose.animation.core.tween(durationMillis = 110)
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = 120,
                    easing = androidx.compose.animation.core.FastOutLinearInEasing
                )
            ) + androidx.compose.animation.fadeOut(
                animationSpec = androidx.compose.animation.core.tween(durationMillis = 90)
            )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(contentPadding),
                verticalArrangement = if (verticalSpacing > 0.dp) Arrangement.spacedBy(verticalSpacing) else Arrangement.Top
            ) {
                content()
            }
        }
    } else if (isExpanded) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            verticalArrangement = if (verticalSpacing > 0.dp) Arrangement.spacedBy(verticalSpacing) else Arrangement.Top
        ) {
            content()
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CompactAccordionSection(
    title: String,
    subtitle: String? = null,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onLongToggle: (() -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    headerTrailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val cardShape = remember { RoundedCornerShape(18.dp) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isExpanded) Modifier.clip(cardShape) else Modifier)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), cardShape)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .combinedClickable(
                        onClick = {
                            LightspeedHapticEngine.centralCommandClick(context)
                            onToggle()
                        },
                        onLongClick = { onLongToggle?.invoke() }
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    icon()
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    BilingualTitleText(title = title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = lsColors.textPrimary)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 11.sp,
                            color = lsColors.textPrimary.copy(alpha = 0.6f)
                        )
                    }
                }
                if (headerTrailing != null) {
                    headerTrailing()
                    Spacer(modifier = Modifier.width(6.dp))
                }
                val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (isExpanded) 180f else 0f,
                    animationSpec = androidx.compose.animation.core.tween(
                        durationMillis = 130,
                        easing = androidx.compose.animation.core.FastOutSlowInEasing
                    ),
                    label = "compact_accordion_chevron"
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(24.dp)
                        .graphicsLayer { rotationZ = chevronRotation }
                )
            }
            AccordionAnimatedBody(
                isExpanded = isExpanded,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 10.dp),
                animate = false,
                content = { content() }
            )
        }
    }
}

@Composable
fun CollapsibleSubSection(
    title: String,
    subtitle: String? = null,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    icon: @Composable (() -> Unit)? = null,
    trailingBadge: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    animateBody: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val subShape = remember { RoundedCornerShape(14.dp) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isExpanded) Modifier.clip(subShape) else Modifier)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f), subShape)
            .border(1.dp, lsColors.textPrimary.copy(alpha = 0.08f), subShape)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .clickable {
                        LightspeedHapticEngine.centralCommandClick(context)
                        onToggle()
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    if (icon != null) {
                        icon()
                    }
                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        BilingualTitleText(title = title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = lsColors.textPrimary)
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (trailingBadge != null) {
                        trailingBadge()
                    }
                    val subChevronRotation by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = 130,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing
                        ),
                        label = "sub_accordion_chevron"
                    )
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { rotationZ = subChevronRotation }
                    )
                }
            }
            AccordionAnimatedBody(
                isExpanded = isExpanded,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 2.dp),
                verticalSpacing = 8.dp,
                animate = animateBody,
                content = content
            )
        }
    }
}

@Composable
fun HazardAccordionSection(
    title: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    subtitle: String? = null,
    headerTrailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val context = LocalContext.current
    val cautionAmber = lsColors.accentWarn
    val deepBlack = LightspeedTokens.TacticalDeepBlack
    val hazardShape = remember { RoundedCornerShape(18.dp) }
    val hazardBorderBrush = remember(cautionAmber, deepBlack) {
        Brush.horizontalGradient(
            listOf(
                cautionAmber.copy(alpha = 0.85f),
                deepBlack,
                cautionAmber.copy(alpha = 0.85f)
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                this.shape = hazardShape
                this.clip = true
            }
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                1.5.dp,
                hazardBorderBrush,
                hazardShape
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 45° Alternating Industrial Caution Amber and Deep Black Diagonal Hazard Hatch Stripe
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val stripeWidth = 10.dp.toPx()
                        val amberPath = androidx.compose.ui.graphics.Path()
                        val blackPath = androidx.compose.ui.graphics.Path()
                        var x = -h
                        var isAmber = true
                        while (x < w + h) {
                            val target = if (isAmber) amberPath else blackPath
                            target.moveTo(x, 0f)
                            target.lineTo(x + stripeWidth, 0f)
                            target.lineTo(x + stripeWidth + h, h)
                            target.lineTo(x + h, h)
                            target.close()
                            x += stripeWidth
                            isAmber = !isAmber
                        }
                        onDrawBehind {
                            drawPath(amberPath, cautionAmber)
                            drawPath(blackPath, deepBlack)
                        }
                    }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        LightspeedHapticEngine.centralCommandClick(context)
                        onToggle()
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = cautionAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        BilingualTitleText(title = title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cautionAmber)
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = subtitle,
                            fontSize = 11.5.sp,
                            color = lsColors.textSecondary.copy(alpha = 0.85f),
                            lineHeight = 15.sp
                        )
                    }
                }
                if (headerTrailing != null) {
                    headerTrailing()
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = cautionAmber,
                    modifier = Modifier.size(24.dp)
                )
            }
            AccordionAnimatedBody(
                isExpanded = isExpanded,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                content = { content() }
            )
        }
    }
}

/**
 * In-place morphing button with triple-lock safety confirmation before executing reboot.
 */
