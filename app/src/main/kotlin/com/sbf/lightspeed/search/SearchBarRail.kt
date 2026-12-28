package com.sbf.lightspeed.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.ClippedFallbackBlurLayer
import com.sbf.lightspeed.settings.DeckThemedDropdownMenu
import com.sbf.lightspeed.settings.deckGlassSurface
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LocalDeckTheme

/** Slim single-rail search bar integrated into the unified Search Hub canvas. */
@Composable
fun SearchBarRail(
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    engine: SearchEngine,
    engines: List<SearchEngine>,
    onSelectEngine: (SearchEngine) -> Unit,
    lockedByShortcut: Boolean,
    numeric: Boolean,
    mathResult: String?,
    textFocused: Boolean,
    focusRequester: FocusRequester,
    onSearch: () -> Unit,
    onCopyMath: () -> Unit,
    onClear: () -> Unit,
    onSettings: () -> Unit,
    onPullDownQuickNote: (() -> Unit)? = null,
    externalEngineMenuOpen: Boolean? = null,
    onExternalEngineMenuOpenChange: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(14.dp)
    var localEngineMenuOpen by remember { mutableStateOf(false) }
    val useInlineOverlayFlyout = onExternalEngineMenuOpenChange != null
    val engineMenuOpen = externalEngineMenuOpen ?: localEngineMenuOpen
    val setEngineMenuOpen: (Boolean) -> Unit = { open ->
        if (onExternalEngineMenuOpenChange != null) {
            onExternalEngineMenuOpenChange(open)
        } else {
            localEngineMenuOpen = open
        }
    }
    var pullOffsetPx by remember { mutableFloatStateOf(0f) }
    val pullCallbackRef = rememberUpdatedState(onPullDownQuickNote)
    val glowAlpha by animateFloatAsState(
        targetValue = if (textFocused) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "searchBarGlow"
    )

    val pullDownModifier = if (onPullDownQuickNote != null) {
        Modifier.pointerInput(Unit) {
            val triggerPx = 22.dp.toPx()
            val feedbackStartPx = 6.dp.toPx()
            val maxFeedbackPx = 10.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var totalDx = 0f
                var totalDy = 0f
                var triggered = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        pullOffsetPx = 0f
                        break
                    }
                    val delta = change.positionChange()
                    totalDx += delta.x
                    totalDy += delta.y
                    if (!triggered && totalDy > feedbackStartPx && totalDy > abs(totalDx) * 1.25f) {
                        pullOffsetPx = ((totalDy - feedbackStartPx) * 0.45f).coerceIn(0f, maxFeedbackPx)
                        if (totalDy >= triggerPx) {
                            triggered = true
                            pullOffsetPx = 0f
                            change.consume()
                            LightspeedHapticEngine.searchHubTick(context)
                            pullCallbackRef.value?.invoke()
                        }
                    } else if (triggered) {
                        change.consume()
                    }
                }
            }
        }
    } else {
        Modifier
    }

    Column(Modifier.fillMaxWidth().then(pullDownModifier)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .drawBehind {
                    if (glowAlpha > 0.01f) {
                        val expand = 3.dp.toPx()
                        val radius = 16.dp.toPx()
                        drawRoundRect(
                            color = colors.primary.copy(alpha = 0.16f * glowAlpha),
                            topLeft = Offset(-expand, -expand),
                            size = Size(size.width + expand * 2f, size.height + expand * 2f),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    }
                }
                .clip(shape)
                .background(lsColors.textPrimary.copy(alpha = 0.07f))
                .border(
                    if (textFocused) 1.2.dp else 0.8.dp,
                    if (textFocused) colors.primary.copy(alpha = 0.72f) else lsColors.borderSubtle.copy(alpha = 0.6f),
                    shape
                )
                .pointerInput(Unit) { detectTapGestures { /* consume non-button taps on bar */ } }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                EngineBadge(
                    alias = engine.alias,
                    highlighted = lockedByShortcut || engineMenuOpen,
                    onClick = {
                        LightspeedHapticEngine.searchHubTick(context)
                        setEngineMenuOpen(!engineMenuOpen)
                    }
                )
                if (!useInlineOverlayFlyout) {
                    DeckThemedDropdownMenu(
                        expanded = engineMenuOpen,
                        onDismissRequest = { setEngineMenuOpen(false) }
                    ) {
                        engines.forEach { item ->
                            val selected = item.id == engine.id
                            DropdownMenuItem(
                                modifier = Modifier.heightIn(min = 44.dp),
                                leadingIcon = {
                                    EngineBadge(item.alias, highlighted = selected, size = 26.dp)
                                },
                                text = {
                                    Text(
                                        item.name,
                                        color = if (selected) colors.primary else lsColors.textPrimary,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    LightspeedHapticEngine.searchHubTick(context)
                                    setEngineMenuOpen(false)
                                    onSelectEngine(item)
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.text.isEmpty()) {
                    Text(
                        lsString(R.string.search_hub_hint),
                        color = lsColors.textSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { next ->
                        if (next.text.contains('\n') || next.text.contains('\r')) {
                            val cleaned = next.text.replace("\r", "").replace("\n", "")
                            onQueryChange(next.copy(text = cleaned, selection = androidx.compose.ui.text.TextRange(cleaned.length)))
                            onSearch()
                        } else {
                            onQueryChange(next)
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = lsColors.textPrimary, fontSize = 16.sp),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(
                        onSearch = { onSearch() },
                        onDone = { onSearch() },
                        onGo = { onSearch() },
                        onSend = { onSearch() }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) {
                                if (keyEvent.type == KeyEventType.KeyUp) {
                                    onSearch()
                                }
                                true
                            } else {
                                false
                            }
                        }
                )
            }
            if (mathResult != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primary.copy(alpha = 0.18f))
                        .border(0.8.dp, colors.primary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onCopyMath)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text("= $mathResult", color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (query.text.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.Close, contentDescription = lsString(R.string.search_clear_cd), tint = lsColors.textSecondary, modifier = Modifier.size(19.dp))
                }
            }
            IconButton(onClick = onSettings, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.Settings, contentDescription = lsString(R.string.search_settings_cd), tint = lsColors.textPrimary.copy(alpha = 0.85f), modifier = Modifier.size(19.dp))
            }
        }
        if (onPullDownQuickNote != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .graphicsLayer { translationY = pullOffsetPx * 0.45f }
                        .width(34.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(lsColors.textSecondary.copy(alpha = if (pullOffsetPx > 0f) 0.8f else 0.42f))
                )
            }
        }
    }
}

/** Slim dark search/filter bar matching [SearchBarRail] for Settings and Pickers. */
@Composable
fun SearchFilterBar(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.8.dp, lsColors.borderSubtle, shape)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = lsColors.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(hint, color = lsColors.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = lsColors.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Close, contentDescription = lsString(R.string.search_clear_cd), tint = lsColors.textSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Inline 12-Theme optical glass Engine Flyout rendered directly inside Search Hub's window
 * (`TYPE_ACCESSIBILITY_OVERLAY` safe) over real hardware-blurred dashboard/results content.
 */
@Composable
fun SearchEngineFlyoutPanel(
    engines: List<SearchEngine>,
    selectedEngineId: String,
    onSelectEngine: (SearchEngine) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val snapshot = LocalDeckTheme.current
    val shape = RoundedCornerShape(snapshot.cornerRadiusDp.dp)

    Box(
        modifier = modifier
            .widthIn(min = 210.dp, max = 276.dp)
            .heightIn(max = 330.dp)
            .clip(shape)
            .pointerInput(Unit) { detectTapGestures { /* consume card background taps */ } }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
        ) {
            ClippedFallbackBlurLayer(snapshot = snapshot)
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .deckGlassSurface(
                    snapshot = snapshot,
                    isBlurAvailable = true,
                    isMiniTile = false,
                    isFlyout = true
                )
        )
        Column(
            modifier = Modifier
                .clip(shape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            engines.forEach { item ->
                val selected = item.id == selectedEngineId
                val rowShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .clip(rowShape)
                        .background(
                            if (selected) colors.primary.copy(alpha = 0.16f)
                            else lsColors.textPrimary.copy(alpha = 0.0f)
                        )
                        .clickable {
                            LightspeedHapticEngine.searchHubTick(context)
                            onSelectEngine(item)
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EngineBadge(item.alias, highlighted = selected, size = 26.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = item.name,
                        color = if (selected) colors.primary else lsColors.textPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Monogram badge (engine alias): zero network favicon fetching. */
@Composable
fun EngineBadge(alias: String, highlighted: Boolean, size: Dp = 34.dp, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (highlighted) colors.primary.copy(alpha = 0.24f) else lsColors.textPrimary.copy(alpha = 0.09f))
            .border(0.8.dp, if (highlighted) colors.primary.copy(alpha = 0.65f) else lsColors.borderSubtle, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            alias.take(3),
            color = if (highlighted) colors.primary else lsColors.textPrimary,
            fontSize = if (size <= 28.dp) 10.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
