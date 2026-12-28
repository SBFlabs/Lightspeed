package com.sbf.lightspeed.settings

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import com.sbf.lightspeed.resolveSystemActionIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toBitmap
import com.sbf.lightspeed.system.CockpitGearRepository
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedIconManager
import com.sbf.lightspeed.system.LightspeedPreferencesDefaults
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class DefaultPreviewItem(
    val token: String,
    val label: String,
    val drawable: Drawable?,
    val fallbackVector: ImageVector? = null,
    val isSystemAction: Boolean = false
)

/**
 * Read-only Nightly inspector over Central Command showing fresh-install defaults across:
 * 1. Cockpit Gear Sets (Set 1: Core Avionics & Set 2: Media, Games & Tinkering)
 * 2. Left & Right Deflectors (Day-1 state, geometry, and unified/split gesture mappings)
 * 3. Top & Bottom Sensor Areas (Day-1 state, span, and gesture mappings)
 *
 * Strictly non-destructive: reads directly from [CockpitGearRepository] & [LightspeedPreferencesDefaults]
 * without mutating any saved user preferences.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FreshInstallDefaultsPreviewDialog(
    context: Context,
    onDismiss: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val activeSnapshot = LocalDeckTheme.current
    val blurMode by BackdropBlurModeManager.modeFlow.collectAsState()
    val wm = remember(context) { context.getSystemService(WindowManager::class.java) }
    val useBoundedNative = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) &&
        activeSnapshot.windowBlurRadiusPx > 0
    val (availW, availH) = remember(context, context.resources.configuration.orientation) {
        BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, context.resources)
    }
    val cardWPx = ((availW - with(density) { 16.dp.toPx() }).coerceAtLeast(1f) * 0.98f).roundToInt().coerceAtLeast(1)
    val cardHPx = ((availH - with(density) { 36.dp.toPx() }).coerceAtLeast(1f) * 0.88f).roundToInt().coerceAtLeast(1)
    val cornerPx = with(density) { activeSnapshot.cornerRadiusDp.dp.toPx() }

    var activeSectionTab by remember { mutableIntStateOf(0) } // 0 = Gear Sets, 1 = Deflectors, 2 = Sensor Areas
    var selectedGearSet by remember { mutableIntStateOf(0) }  // 0 = Set 1 (Core), 1 = Set 2 (Media & Tinkering)

    var outerItems by remember { mutableStateOf<List<DefaultPreviewItem>>(emptyList()) }
    var innerItems by remember { mutableStateOf<List<DefaultPreviewItem>>(emptyList()) }

    LaunchedEffect(selectedGearSet) {
        val (resolvedOuter, resolvedInner) = withContext(Dispatchers.IO) {
            val rawOuter = if (selectedGearSet == 0) {
                CockpitGearRepository.resolveDefaultRingPackages(context, ringIndex = 0)
            } else {
                CockpitGearRepository.resolveDefaultDevDeckPackages(context, ringIndex = 0)
            }
            val rawInner = if (selectedGearSet == 0) {
                CockpitGearRepository.resolveDefaultRingPackages(context, ringIndex = 1)
            } else {
                CockpitGearRepository.resolveDefaultDevDeckPackages(context, ringIndex = 1)
            }
            fun mapTokens(tokens: List<String>): List<DefaultPreviewItem> = tokens.map { tok ->
                val isSys = tok.startsWith("system:") || tok.startsWith("bot:")
                val lbl = when {
                    isSys -> ActionTokenResolver.resolveDynamicTokenLabel(context, tok)
                        .ifBlank { tok.substringAfter(':').replace('_', ' ') }
                    else -> try {
                        val resolved = LightspeedShortcutManager.resolveLabel(context, tok)
                        if (resolved.isNotBlank() && resolved != tok) {
                            resolved
                        } else {
                            val cleanPkg = tok.removePrefix("app:")
                            val pm = context.packageManager
                            pm.getApplicationLabel(pm.getApplicationInfo(cleanPkg, 0)).toString()
                        }
                    } catch (_: Exception) {
                        tok.removePrefix("app:").substringAfterLast('.')
                    }
                }
                val icon = try {
                    LightspeedIconManager.getIconDrawable(context, tok)
                        ?: if (!isSys) {
                            val cleanPkg = tok.removePrefix("app:")
                            context.packageManager.getApplicationIcon(cleanPkg)
                        } else null
                } catch (_: Exception) { null }
                val vectorFallback = if (icon == null && isSys) resolveSystemActionIcon(tok) else null
                DefaultPreviewItem(
                    token = tok,
                    label = lbl,
                    drawable = icon,
                    fallbackVector = vectorFallback,
                    isSystemAction = isSys
                )
            }
            mapTokens(rawOuter) to mapTokens(rawInner)
        }
        outerItems = resolvedOuter
        innerItems = resolvedInner
    }

    val (stackedBlurPx, stackedDimAmount) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
        snapshot = activeSnapshot,
        isStackedOverDeck = true
    )

    DeckWindowDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true
        ),
        onConfigureWindow = { win ->
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNative,
                widthPx = cardWPx,
                heightPx = cardHPx,
                blurRadiusPx = stackedBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = stackedDimAmount,
                resetVerticalOffsetWhenUnbounded = true
            )
        }
    ) {
        val dialogWindow = LocalDeckDialogWindow.current ?: (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(dialogWindow, useBoundedNative, cardWPx, cardHPx, stackedBlurPx, cornerPx, stackedDimAmount) {
            val win = dialogWindow ?: return@LaunchedEffect
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNative,
                widthPx = cardWPx,
                heightPx = cardHPx,
                blurRadiusPx = stackedBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = stackedDimAmount,
                resetVerticalOffsetWhenUnbounded = true
            )
        }

        val cardBody: @Composable () -> Unit = {
            DeckGlassCardSurface(
                modifier = (if (useBoundedNative) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .padding(horizontal = 8.dp, vertical = 18.dp)
                        .fillMaxWidth(0.98f)
                        .fillMaxHeight(0.88f)
                        .blockScrimPassthrough()
                }),
                isStackedModal = true
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.primary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Explore,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Fresh-Install Defaults${NightlyFeatures.BADGE_SUFFIX}",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = lsColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Read-only Day-1 preview (your live setup is untouched)",
                                    fontSize = 11.sp,
                                    color = lsColors.textSecondary
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = lsColors.textPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // 3-Way Top Domain Switcher
                    DefaultsSegmentedBar(
                        options = listOf("Gear Sets", "Deflectors", "Sensor Areas"),
                        selectedIndex = activeSectionTab,
                        onSelect = {
                            LightspeedHapticEngine.tick(context)
                            activeSectionTab = it
                        }
                    )

                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scrollState),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (activeSectionTab) {
                            0 -> GearSetsDefaultsPane(
                                context = context,
                                selectedSet = selectedGearSet,
                                onSelectSet = {
                                    LightspeedHapticEngine.tick(context)
                                    selectedGearSet = it
                                },
                                outerItems = outerItems,
                                innerItems = innerItems
                            )
                            1 -> DeflectorsDefaultsPane(context = context)
                            else -> SensorAreasDefaultsPane(context = context)
                        }
                    }
                }
            }
        }

        if (useBoundedNative) {
            cardBody()
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .overlayScrimDismiss(context = context, onTapOutside = onDismiss)
                )
                cardBody()
            }
        }
    }
}

@Composable
private fun DefaultsSegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 7.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colorScheme.onPrimary else lsColors.textPrimary.copy(alpha = 0.78f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GearSetsDefaultsPane(
    context: Context,
    selectedSet: Int,
    onSelectSet: (Int) -> Unit,
    outerItems: List<DefaultPreviewItem>,
    innerItems: List<DefaultPreviewItem>
) {
    DefaultsSegmentedBar(
        options = listOf("Set 1 · Core (Right)", "Set 2 · Media & Tinker (Left)"),
        selectedIndex = selectedSet,
        onSelect = onSelectSet
    )

    DefaultsCockpitRadialPreview(
        context = context,
        selectedSet = selectedSet,
        outerItems = outerItems,
        innerItems = innerItems
    )
}

@Composable
private fun DeflectorsDefaultsPane(context: Context) {
    DefaultGestureSummaryCard(
        context = context,
        title = "Right Deflector (Day-1: ON)",
        geometryNote = "Unified Gestures = ON · Split Scrub Regions = ON (Upper = Brightness, Lower = Volume) · Touch 10dp · Razor Edge · 35% Alpha · Glow ON · Core = Set 1 & Category Cruise",
        rows = listOf(
            "Swipe Left" to "pref_macro_action_UNIFIED_SWIPE_LEFT",
            "Swipe Left & Hold" to "pref_macro_action_UNIFIED_SWIPE_LEFT_HOLD",
            "Swipe Down" to "pref_macro_action_UNIFIED_SWIPE_DOWN",
            "Swipe Up" to "pref_macro_action_UNIFIED_SWIPE_UP",
            "Swipe Up-Down" to "pref_macro_action_UNIFIED_SWIPE_UP_DOWN",
            "Swipe Left-Down" to "pref_macro_action_UNIFIED_SWIPE_LEFT_DOWN",
            "Swipe Left-Down & Hold" to "pref_macro_action_UNIFIED_SWIPE_LEFT_DOWN_HOLD",
            "Swipe Left-Up" to "pref_macro_action_UNIFIED_SWIPE_LEFT_UP",
            "Day-1 Split Upper / Lower Scrub" to "system:brightness / system:volume"
        )
    )
    DefaultGestureSummaryCard(
        context = context,
        title = "Left Deflector (Day-1: OFF · Stealth)",
        geometryNote = "Unified Gestures = ON · Split Scrub Regions = ON (Upper = Volume, Lower = Brightness) · Touch 10dp · Stealth 0% Alpha · Glow OFF · Core = Set 2 & Category Cruise",
        rows = listOf(
            "Swipe Right" to "pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT",
            "Swipe Right & Hold" to "pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_HOLD",
            "Swipe Up" to "pref_macro_action_LEFT_UNIFIED_SWIPE_UP",
            "Swipe Up-Down" to "pref_macro_action_LEFT_UNIFIED_SWIPE_UP_DOWN",
            "Swipe Down-Up" to "pref_macro_action_LEFT_UNIFIED_SWIPE_DOWN_UP",
            "Swipe Right-Up" to "pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_UP",
            "Swipe Right-Down" to "pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_DOWN",
            "Swipe Right-Down & Hold" to "pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_DOWN_HOLD",
            "Day-1 Split Upper / Lower Scrub" to "system:volume / system:brightness"
        )
    )
}

@Composable
private fun SensorAreasDefaultsPane(context: Context) {
    DefaultGestureSummaryCard(
        context = context,
        title = "Top Sensor Area (Day-1: OFF)",
        geometryNote = "Span 160dp (320dp Landscape) · Centered (Offset 0) · Thickness 35dp · 0% Alpha",
        rows = listOf(
            "Single Tap" to "pref_macro_action_STATUSBAR_TAP",
            "Tap & Hold" to "pref_macro_action_STATUSBAR_TAP_HOLD",
            "Double Tap" to "pref_macro_action_STATUSBAR_DOUBLE_TAP",
            "Double Tap & Hold" to "pref_macro_action_STATUSBAR_DOUBLE_TAP_HOLD",
            "Swipe Down" to "pref_macro_action_STATUSBAR_SWIPE_DOWN",
            "Swipe Right" to "pref_macro_action_STATUSBAR_SWIPE_RIGHT",
            "Swipe Left" to "pref_macro_action_STATUSBAR_SWIPE_LEFT",
            "Swipe Right & Hold" to "pref_macro_action_STATUSBAR_SWIPE_RIGHT_HOLD",
            "Swipe Left & Hold" to "pref_macro_action_STATUSBAR_SWIPE_LEFT_HOLD"
        )
    )
    DefaultGestureSummaryCard(
        context = context,
        title = "Bottom Sensor Area (Day-1: OFF)",
        geometryNote = "Span 200dp (320dp Landscape) · Centered (Offset 0) · Thickness 35dp · 0% Alpha · Single Tap = Off (Auto Pass-Through)",
        rows = listOf(
            "Single Tap" to "pref_macro_action_BOTTOM_STATUSBAR_TAP",
            "Tap & Hold" to "pref_macro_action_BOTTOM_STATUSBAR_TAP_HOLD",
            "Double Tap" to "pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP",
            "Double Tap & Hold" to "pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP_HOLD",
            "Swipe Up" to "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_UP",
            "Swipe Right" to "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT",
            "Swipe Left" to "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT",
            "Swipe Right & Hold" to "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT_HOLD",
            "Swipe Left & Hold" to "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT_HOLD"
        )
    )
}

@Composable
private fun DefaultGestureSummaryCard(
    context: Context,
    title: String,
    geometryNote: String,
    rows: List<Pair<String, String>>
) {
    val lsColors = LightspeedStyle.colors
    DeckCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(text = title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = lsColors.textPrimary)
            Text(text = geometryNote, fontSize = 11.sp, lineHeight = 14.5.sp, color = lsColors.textSecondary)
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.6.dp)
            rows.forEach { (gestureLabel, keyOrPair) ->
                val resolvedAction = remember(keyOrPair) {
                    if (keyOrPair.contains(" / ")) {
                        keyOrPair.split(" / ").joinToString(" / ") { tok ->
                            ActionTokenResolver.resolveDynamicTokenLabel(context, tok)
                        }
                    } else {
                        val tok = LightspeedPreferencesDefaults.getDefaultActionForGestureKey(keyOrPair)
                        if (tok == "none") "Unassigned (None)"
                        else ActionTokenResolver.resolveDynamicTokenLabel(context, tok)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = gestureLabel,
                        fontSize = 11.5.sp,
                        color = lsColors.textSecondary,
                        modifier = Modifier.weight(0.46f)
                    )
                    Text(
                        text = resolvedAction,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (resolvedAction.startsWith("Unassigned")) lsColors.textSecondary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(0.54f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
