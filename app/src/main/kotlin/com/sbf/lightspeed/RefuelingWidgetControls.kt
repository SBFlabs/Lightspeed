package com.sbf.lightspeed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.deckGlassSurface
import com.sbf.lightspeed.settings.resolveOpticalColors
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens
import com.sbf.lightspeed.ui.theme.LocalDeckTheme

/**
 * Central-Command-aligned 12-Theme toolbar for switching Refueling Bay Stack/Grid modes,
 * toggling edit controls, mounting widgets, and toggling Smart Stack page memory.
 */
@Composable
fun WidgetEngineToolbar(
    widgetCount: Int,
    widgetLayoutMode: String,
    isEditMode: Boolean,
    onToggleLayoutMode: () -> Unit,
    onToggleEditMode: () -> Unit,
    onAddWidget: () -> Unit,
    isLandscape: Boolean = false,
    isStackMemoryEnabled: Boolean = false,
    onToggleStackMemory: () -> Unit = {},
    isStackLoopEnabled: Boolean = false,
    onToggleStackLoop: () -> Unit = {},
    isCurrentWidgetPinned: Boolean = false,
    hasAnyPinnedWidget: Boolean = false,
    onToggleStackPin: () -> Unit = {}
) {
    val snapshot = LocalDeckTheme.current
    val opticalColors = snapshot.resolveOpticalColors()
    val isStackMode = widgetLayoutMode == "smart_stack"
    val stackStr = lsString(R.string.ref_bay_mode_stack)
    val gridStr = lsString(R.string.ref_bay_mode_grid)
    val pillCornerDp = (snapshot.cornerRadiusDp * 0.34f).coerceIn(8f, 12f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = if (isStackMode && widgetCount > 0) Arrangement.SpaceBetween else Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left compact Smart Stack behavior capsule: [ Memory | Pin Default | Cycle Loop ]
        if (isStackMode && widgetCount > 0) {
            SmartStackBehaviorCapsule(
                isMemoryEnabled = isStackMemoryEnabled,
                isCurrentWidgetPinned = isCurrentWidgetPinned,
                hasAnyPinnedWidget = hasAnyPinnedWidget,
                isLoopEnabled = isStackLoopEnabled,
                opticalColors = opticalColors,
                cornerRadiusDp = pillCornerDp,
                onToggleMemory = onToggleStackMemory,
                onTogglePin = onToggleStackPin,
                onToggleLoop = onToggleStackLoop
            )
        }

        // Right Central-Command DeckButtons + single unambiguous Stack|Grid segmented toggle
        Row(
            modifier = Modifier.wrapContentSize(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolbarDeckPillButton(
                icon = if (isEditMode) Icons.Default.Done else Icons.Default.Tune,
                label = if (isEditMode) lsString(R.string.ref_bay_btn_done) else lsString(R.string.ref_bay_btn_edit),
                isActive = isEditMode,
                onClick = onToggleEditMode
            )

            ToolbarDeckPillButton(
                icon = Icons.Default.Add,
                label = lsString(R.string.ref_bay_btn_add),
                isActive = true,
                onClick = onAddWidget
            )

            LayoutModeSegmentedToggle(
                isStackMode = isStackMode,
                stackContentDesc = stackStr,
                gridContentDesc = gridStr,
                opticalColors = opticalColors,
                cornerRadiusDp = pillCornerDp,
                onToggleLayoutMode = onToggleLayoutMode
            )
        }
    }
}

@Composable
private fun SmartStackBehaviorCapsule(
    isMemoryEnabled: Boolean,
    isCurrentWidgetPinned: Boolean,
    hasAnyPinnedWidget: Boolean,
    isLoopEnabled: Boolean,
    opticalColors: com.sbf.lightspeed.settings.OpticalSurfaceColors,
    cornerRadiusDp: Float,
    onToggleMemory: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleLoop: () -> Unit
) {
    val outerShape = RoundedCornerShape(cornerRadiusDp.dp)
    val innerShape = RoundedCornerShape((cornerRadiusDp - 2f).coerceAtLeast(6f).dp)
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(outerShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, opticalColors.borderColor.copy(alpha = 0.34f), outerShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        StackCapsuleToggleItem(
            icon = Icons.Default.Memory,
            contentDescription = if (isMemoryEnabled) lsString(R.string.ref_bay_mem_on) else lsString(R.string.ref_bay_mem_off),
            isActive = isMemoryEnabled,
            showSubtleDot = false,
            accent = opticalColors.readableTintColor,
            shape = innerShape,
            onClick = onToggleMemory
        )
        StackCapsuleToggleItem(
            icon = Icons.Default.PushPin,
            contentDescription = lsString(R.string.ref_bay_stack_pin_cd),
            isActive = isCurrentWidgetPinned,
            showSubtleDot = !isCurrentWidgetPinned && hasAnyPinnedWidget,
            accent = opticalColors.readableTintColor,
            shape = innerShape,
            onClick = onTogglePin
        )
        StackCapsuleToggleItem(
            icon = Icons.Default.Loop,
            contentDescription = lsString(R.string.ref_bay_stack_loop_cd),
            isActive = isLoopEnabled,
            showSubtleDot = false,
            accent = opticalColors.readableTintColor,
            shape = innerShape,
            onClick = onToggleLoop
        )
    }
}

@Composable
private fun StackCapsuleToggleItem(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    showSubtleDot: Boolean,
    accent: Color,
    shape: RoundedCornerShape,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 28.dp, height = 26.dp)
            .clip(shape)
            .background(if (isActive) accent.copy(alpha = 0.24f) else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isActive) accent else Color.White.copy(alpha = if (showSubtleDot) 0.72f else 0.45f),
            modifier = Modifier.size(14.dp)
        )
        if (showSubtleDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .size(4.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(accent.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
private fun LayoutModeSegmentedToggle(
    isStackMode: Boolean,
    stackContentDesc: String,
    gridContentDesc: String,
    opticalColors: com.sbf.lightspeed.settings.OpticalSurfaceColors,
    cornerRadiusDp: Float,
    onToggleLayoutMode: () -> Unit
) {
    val outerShape = RoundedCornerShape(cornerRadiusDp.dp)
    val innerShape = RoundedCornerShape((cornerRadiusDp - 2f).coerceAtLeast(6f).dp)
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(outerShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, opticalColors.borderColor.copy(alpha = 0.34f), outerShape)
            .clickable { onToggleLayoutMode() }
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 26.dp)
                .clip(innerShape)
                .background(
                    if (isStackMode) opticalColors.readableTintColor.copy(alpha = 0.24f) else Color.Transparent
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ViewCarousel,
                contentDescription = stackContentDesc,
                tint = if (isStackMode) opticalColors.readableTintColor else Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 26.dp)
                .clip(innerShape)
                .background(
                    if (!isStackMode) opticalColors.readableTintColor.copy(alpha = 0.24f) else Color.Transparent
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.GridView,
                contentDescription = gridContentDesc,
                tint = if (!isStackMode) opticalColors.readableTintColor else Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun ToolbarDeckPillButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val snapshot = LocalDeckTheme.current
    val opticalColors = snapshot.resolveOpticalColors()
    val tint = if (isActive) opticalColors.readableTintColor else Color.White.copy(alpha = 0.90f)
    DeckButton(
        onClick = onClick,
        isActive = isActive,
        snapshot = snapshot,
        modifier = Modifier.height(30.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Integrated 12-Theme glass pill for reordering, configuring, and removing widget panels in Edit Mode.
 */
@Composable
internal fun TacticalWidgetEditControls(
    canMoveBack: Boolean,
    canMoveForward: Boolean,
    onMoveBack: () -> Unit,
    onMoveForward: () -> Unit,
    onRemove: () -> Unit,
    onConfigure: (() -> Unit)? = null,
    onTune: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isCompact: Boolean = false
) {
    val snapshot = LocalDeckTheme.current
    val opticalColors = snapshot.resolveOpticalColors()
    val pillCorner = (snapshot.cornerRadiusDp * 0.42f).coerceIn(8f, 14f).dp
    val pillShape = RoundedCornerShape(pillCorner)
    val btnSize = if (isCompact) 22.dp else 26.dp
    val iconSize = if (isCompact) 12.dp else 14.dp

    Row(
        modifier = modifier
            .clip(pillShape)
            .deckGlassSurface(
                snapshot = snapshot,
                isBlurAvailable = false,
                isCard = true,
                withNoise = false,
                shapeOverride = pillShape
            )
            .padding(horizontal = if (isCompact) 4.dp else 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isCompact) 3.dp else 4.dp)
    ) {
        if (canMoveBack) {
            CompactGlassActionIcon(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Move Earlier",
                tint = opticalColors.readableTintColor,
                size = btnSize,
                iconSize = iconSize,
                onClick = onMoveBack
            )
        }
        if (canMoveForward) {
            CompactGlassActionIcon(
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "Move Later",
                tint = opticalColors.readableTintColor,
                size = btnSize,
                iconSize = iconSize,
                onClick = onMoveForward
            )
        }
        if (onConfigure != null) {
            CompactGlassActionIcon(
                icon = Icons.Default.Edit,
                contentDescription = "Configure Widget",
                tint = opticalColors.readableTintColor,
                size = btnSize,
                iconSize = iconSize,
                onClick = onConfigure
            )
        }
        if (onTune != null) {
            CompactGlassActionIcon(
                icon = Icons.Default.Tune,
                contentDescription = "Tune Widget Layout",
                tint = opticalColors.readableTintColor,
                size = btnSize,
                iconSize = iconSize,
                onClick = onTune
            )
        }

        Box(
            modifier = Modifier
                .height(if (isCompact) 12.dp else 14.dp)
                .width(1.dp)
                .background(opticalColors.borderColor.copy(alpha = 0.35f))
        )

        val removeCorner = (snapshot.cornerRadiusDp * 0.28f).coerceIn(5f, 9f).dp
        val removeShape = RoundedCornerShape(removeCorner)
        Surface(
            modifier = Modifier
                .size(btnSize)
                .clip(removeShape)
                .clickable { onRemove() },
            shape = removeShape,
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.26f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.72f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove Widget",
                    tint = LightspeedTokens.StatusDangerFlash,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

@Composable
private fun CompactGlassActionIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val snapshot = LocalDeckTheme.current
    val corner = (snapshot.cornerRadiusDp * 0.28f).coerceIn(5f, 9f).dp
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.08f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun EmptyWidgetSlot(onPickWidget: () -> Unit) {
    val lsColors = LightspeedStyle.colors
    val snapshot = LocalDeckTheme.current
    val opticalColors = snapshot.resolveOpticalColors()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable { onPickWidget() }
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.AddCircleOutline,
            contentDescription = null,
            tint = opticalColors.readableTintColor,
            modifier = Modifier.size(32.dp)
        )
        val isArabic = LightspeedLocaleEngine.state.primary == LightspeedLocaleEngine.AppLanguage.AR
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = lsString(R.string.ref_bay_empty_slot_title),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = if (isArabic) 0.sp else 1.sp,
            color = lsColors.textPrimary
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = lsString(R.string.ref_bay_empty_slot_sub),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = lsColors.textSecondary.copy(alpha = 0.72f)
        )
    }
}
