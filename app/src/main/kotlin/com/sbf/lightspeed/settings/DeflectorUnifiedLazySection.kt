package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.CoroutineScope

@Stable
class DeflectorUnifiedUiState(
    initialScrubLinked: Boolean,
    initialGestureTied: Map<String, Boolean>,
    initialSubOrderStr: String,
    initialPinnedSection: String?
) {
    var isScrubLinked by mutableStateOf(initialScrubLinked)
    var gestureTiedState by mutableStateOf(initialGestureTied)
    var pendingRevealRowKey by mutableStateOf<String?>(null)
    var unifiedSubOrderStr by mutableStateOf(initialSubOrderStr)
    var localPinnedSection by mutableStateOf(initialPinnedSection)
}

@Composable
fun rememberDeflectorUnifiedUiState(
    isLeft: Boolean,
    context: Context,
    prefs: SharedPreferences,
    customVectors: List<Pair<String, Pair<String, ArrowDirection>>>
): DeflectorUnifiedUiState {
    val subOrderKey = if (isLeft) LightspeedPreferences.KEY_SUB_ORDER_LEFT_UNIFIED else LightspeedPreferences.KEY_SUB_ORDER_UNIFIED
    val subPinnedKey = if (isLeft) LightspeedPreferences.KEY_SUB_PINNED_LEFT_UNIFIED else LightspeedPreferences.KEY_SUB_PINNED_UNIFIED
    return remember(isLeft, subOrderKey, subPinnedKey) {
        DeflectorUnifiedUiState(
            initialScrubLinked = LightspeedPreferences.isScrubRegionsLinked(context, isLeft = isLeft),
            initialGestureTied = customVectors.flatMap {
                listOf(
                    it.first to LightspeedPreferences.isGestureUnified(context, isLeft = isLeft, it.first),
                    "${it.first}_HOLD" to LightspeedPreferences.isGestureUnified(context, isLeft = isLeft, "${it.first}_HOLD")
                )
            }.toMap(),
            initialSubOrderStr = prefs.getString(subOrderKey, "geo,scrub,gestures") ?: "geo,scrub,gestures",
            initialPinnedSection = prefs.getString(subPinnedKey, "gestures")
        )
    }
}

/**
 * Virtualized LazyListScope emitter for the Unified Deflector section.
 * Emits each gesture mapping row as its own keyed LazyColumn item while preserving
 * the exact visual container framing and RopeRevealTarget scrolling of CompactAccordionSection.
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.renderDeflectorUnifiedSection(
    unifiedSecId: String,
    isLeft: Boolean,
    context: Context,
    prefs: SharedPreferences,
    uiState: DeflectorUnifiedUiState,
    dynamicActionTokens: List<String>,
    tokenLabelCache: Map<String, String>,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    subBlueprintTarget: String?,
    onSubBlueprintToggle: () -> Unit,
    isGeoExpanded: Boolean,
    onGeoToggle: () -> Unit,
    isScrubExpanded: Boolean,
    onScrubToggle: () -> Unit,
    isGesturesExpanded: Boolean,
    onGesturesToggle: () -> Unit,
    customVectors: List<Pair<String, Pair<String, ArrowDirection>>>,
    listState: LazyListState,
    coroutineScope: CoroutineScope,
    onMooringConfirm: (MooringConfirmData) -> Unit,
    externalSubOrder: List<String>? = null,
    externalPinnedSection: String? = null,
    onSubOrderChange: ((List<String>) -> Unit)? = null,
    onPinSubSection: ((String) -> Unit)? = null
) {
    val macroPrefix = if (isLeft) "LEFT_" else ""
    val sidebarPrefix = if (isLeft) "pref_sidebar_left_" else "pref_sidebar_"
    val secUnifiedKey = if (isLeft) "left_unified" else "unified"
    val subOrderKey = if (isLeft) LightspeedPreferences.KEY_SUB_ORDER_LEFT_UNIFIED else LightspeedPreferences.KEY_SUB_ORDER_UNIFIED
    val subPinnedKey = if (isLeft) LightspeedPreferences.KEY_SUB_PINNED_LEFT_UNIFIED else LightspeedPreferences.KEY_SUB_PINNED_UNIFIED
    val defaultUnifiedSubOrder = listOf("geo", "scrub", "gestures")
    val localUnifiedSubOrder = uiState.unifiedSubOrderStr
        .split(",")
        .map { it.trim() }
        .filter { it in defaultUnifiedSubOrder }
        .distinct()
        .let { list -> list + (defaultUnifiedSubOrder - list.toSet()) }
    val currentUnifiedSubOrder = externalSubOrder ?: localUnifiedSubOrder
    val unifiedPinnedSection = externalPinnedSection
        ?.takeIf { it.startsWith("${secUnifiedKey}_") }
        ?.removePrefix("${secUnifiedKey}_")
        ?: uiState.localPinnedSection

    // 1. Top-level accordion header slice
    item(key = "${unifiedSecId}_hdr", contentType = "deflector_unified_hdr") {
        val lsColors = LightspeedStyle.colors
        val headerShape = if (isExpanded) {
            RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        } else {
            RoundedCornerShape(18.dp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (isExpanded) 0.dp else 10.dp)
                .clip(headerShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = {
                            LightspeedHapticEngine.centralCommandClick(context)
                            onToggle()
                        },
                        onLongClick = onSubBlueprintToggle
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.SwapVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    BilingualTitleText(
                        title = LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.UNIFIED_DEFLECTORS),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = lsColors.textPrimary
                    )
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }

    if (!isExpanded) return

    if (subBlueprintTarget == secUnifiedKey) {
        item(key = "${unifiedSecId}_blueprint", contentType = "deflector_unified_blueprint") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(start = 8.dp, end = 8.dp, bottom = 10.dp)
            ) {
                BlueprintWireframeView(
                    tabTitle = if (isLeft) "Left Flank Vector Zones" else "Right Flank Vector Zones",
                    sectionIds = currentUnifiedSubOrder,
                    pinnedSectionId = unifiedPinnedSection,
                    sectionTitles = mapOf(
                        "geo" to "Sensor Geometry",
                        "scrub" to "Separate Deflector Controls",
                        "gestures" to "Unified Gesture Matrix"
                    ),
                    onMoveUp = { idx ->
                        if (idx > 0) {
                            val mutable = currentUnifiedSubOrder.toMutableList()
                            val item = mutable.removeAt(idx)
                            mutable.add(idx - 1, item)
                            val newStr = mutable.joinToString(",")
                            uiState.unifiedSubOrderStr = newStr
                            onSubOrderChange?.invoke(mutable)
                            prefs.edit().putString(subOrderKey, newStr).apply()
                        }
                    },
                    onMoveDown = { idx ->
                        if (idx < currentUnifiedSubOrder.size - 1) {
                            val mutable = currentUnifiedSubOrder.toMutableList()
                            val item = mutable.removeAt(idx)
                            mutable.add(idx + 1, item)
                            val newStr = mutable.joinToString(",")
                            uiState.unifiedSubOrderStr = newStr
                            onSubOrderChange?.invoke(mutable)
                            prefs.edit().putString(subOrderKey, newStr).apply()
                        }
                    },
                    onPinSection = { id ->
                        uiState.localPinnedSection = id
                        prefs.edit().putString(subPinnedKey, id).apply()
                        onPinSubSection?.invoke("${secUnifiedKey}_$id")
                    },
                    onExitBlueprint = onSubBlueprintToggle
                )
            }
        }
        return
    }

    // 2. Sub-sections in user order
    currentUnifiedSubOrder.forEachIndexed { subIdx, subKey ->
        val isLastSub = subIdx == currentUnifiedSubOrder.lastIndex
        when (subKey) {
            "geo" -> {
                item(key = "${unifiedSecId}_geo", contentType = "deflector_unified_geo") {
                    UnifiedOuterSlice(isLast = isLastSub) {
                        DeflectorUnifiedGeoSubSection(
                            context = context,
                            prefs = prefs,
                            sidebarPrefix = sidebarPrefix,
                            isGeoExpanded = isGeoExpanded,
                            onGeoToggle = onGeoToggle
                        )
                    }
                }
            }
            "scrub" -> {
                item(key = "${unifiedSecId}_scrub", contentType = "deflector_unified_scrub") {
                    UnifiedOuterSlice(isLast = isLastSub) {
                        DeflectorUnifiedScrubSubSection(
                            isLeft = isLeft,
                            context = context,
                            prefs = prefs,
                            macroPrefix = macroPrefix,
                            secUnifiedKey = secUnifiedKey,
                            uiState = uiState,
                            dynamicActionTokens = dynamicActionTokens,
                            tokenLabelCache = tokenLabelCache,
                            customVectors = customVectors,
                            isScrubExpanded = isScrubExpanded,
                            onScrubToggle = onScrubToggle,
                            isGesturesExpanded = isGesturesExpanded,
                            onGesturesToggle = onGesturesToggle,
                            onMooringConfirm = onMooringConfirm
                        )
                    }
                }
            }
            "gestures" -> {
                val unifiedCount = (if (uiState.isScrubLinked) 1 else 0) + uiState.gestureTiedState.values.count { it }
                item(key = "${unifiedSecId}_gest_hdr", contentType = "deflector_unified_gest_hdr") {
                    val lsColors = LightspeedStyle.colors
                    val subHeaderShape = if (isGesturesExpanded) {
                        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
                    } else {
                        RoundedCornerShape(14.dp)
                    }
                    UnifiedOuterSlice(isLast = isLastSub && !isGesturesExpanded, addInterSubGap = !isGesturesExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(subHeaderShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        LightspeedHapticEngine.centralCommandClick(context)
                                        onGesturesToggle()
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
                                    Icon(Icons.Default.GridView, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f, fill = false)) {
                                        BilingualTitleText(
                                            title = lsString(R.string.sec_unified_gesture_matrix),
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = lsColors.textPrimary
                                        )
                                        Text(
                                            text = if (unifiedCount == 0) "All gestures unlinked into Separate Controls" else "$unifiedCount unified full-flank vector(s)",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (isGesturesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (isGesturesExpanded) {
                    if (unifiedCount == 0) {
                        item(key = "${unifiedSecId}_gest_empty", contentType = "deflector_unified_gest_empty") {
                            val lsColors = LightspeedStyle.colors
                            UnifiedGestureRowSlice(isLastRow = true, isLastSub = isLastSub) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "All deflector gestures have been split into Separate Controls. Tap the rope on any gesture to link Upper & Lower back together.",
                                        fontSize = 12.sp,
                                        color = lsColors.textSecondary.copy(alpha = 0.8f),
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        val tiedRows = buildList<Pair<String, Pair<Pair<String, ArrowDirection>, Boolean>>> {
                            customVectors.forEach { (vectorKey, pairInfo) ->
                                if (uiState.gestureTiedState[vectorKey] ?: true) {
                                    add(vectorKey to (pairInfo to false))
                                }
                                if (uiState.gestureTiedState["${vectorKey}_HOLD"] ?: true) {
                                    add("${vectorKey}_HOLD" to (pairInfo to true))
                                }
                            }
                        }
                        if (uiState.isScrubLinked) {
                            val scrubIsLast = tiedRows.isEmpty()
                            item(key = "${unifiedSecId}_gest_SCRUBBING", contentType = "gesture_scrub_row") {
                                UnifiedGestureRowSlice(isLastRow = scrubIsLast, isLastSub = isLastSub) {
                                    val onSeverScrubber = {
                                        onMooringConfirm(
                                            MooringConfirmData(
                                                title = lsString(R.string.def_split_inward_title),
                                                message = lsString(R.string.def_split_inward_msg),
                                                confirmLabel = lsString(R.string.cc_common_split),
                                                isSever = true,
                                                onConfirm = {
                                                    uiState.isScrubLinked = false
                                                    LightspeedPreferences.setScrubRegionsLinked(context, isLeft = isLeft, false)
                                                    val topVal = prefs.getString("pref_macro_action_${macroPrefix}TOP_SCRUBBING", "system:brightness") ?: "system:brightness"
                                                    if (!prefs.contains("pref_macro_action_${macroPrefix}BOTTOM_SCRUBBING")) {
                                                        prefs.edit().putString("pref_macro_action_${macroPrefix}BOTTOM_SCRUBBING", topVal).apply()
                                                    }
                                                    if (!isScrubExpanded) {
                                                        onScrubToggle()
                                                        prefs.edit().putBoolean("pref_sub_scrub_${secUnifiedKey}", true).apply()
                                                    }
                                                    try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedLazySection.kt", "onSeverScrubber", e) }
                                                    uiState.pendingRevealRowKey = "split:SCRUBBING"
                                                }
                                            )
                                        )
                                    }
                                    RopeRevealTarget(
                                        rowKey = "unified:SCRUBBING",
                                        pendingKey = uiState.pendingRevealRowKey,
                                        onRevealed = { uiState.pendingRevealRowKey = null }
                                    ) {
                                        GestureMappingRow(
                                            context = context,
                                            prefs = prefs,
                                            direction = ArrowDirection.SCRUB,
                                            isHold = false,
                                            keyResName = "pref_macro_action_${macroPrefix}TOP_SCRUBBING",
                                            defaultTitle = lsString(R.string.gest_linked_inward),
                                            options = listOf("none", "system:brightness", "system:volume", "system:screen_timeout", "system:scroll_scrub", "system:scrub_gravity", "system:media_scrubber"),
                                            labelCache = tokenLabelCache,
                                            showMooringRope = true,
                                            isMooringTied = true,
                                            onToggleMooring = { onSeverScrubber() },
                                            onMirrorMooring = {
                                                mirrorGestureToOppositeFlank(context, prefs, isLeft, "SCRUBBING", isHold = false, isCurrentlyTied = true)
                                            }
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT, "", lsString(R.string.def_long_swipe_port), 40, 240, 5, 90)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE, "", lsString(R.string.def_long_swipe_land), 40, 320, 10, 130)
                                }
                            }
                        }

                        tiedRows.forEachIndexed { rowIdx, (rowKey, infoPair) ->
                            val (pairInfo, isHold) = infoPair
                            val (vectorTitle, arrowEnum) = pairInfo
                            val baseVectorKey = if (isHold) rowKey.removeSuffix("_HOLD") else rowKey
                            val isLastRow = rowIdx == tiedRows.lastIndex
                            item(key = "${unifiedSecId}_gest_$rowKey", contentType = "gesture_row") {
                                UnifiedGestureRowSlice(isLastRow = isLastRow, isLastSub = isLastSub) {
                                    val onSeverVector = {
                                        val displayLabel = if (isHold) lsString(R.string.gest_hold_short, vectorTitle) else vectorTitle
                                        onMooringConfirm(
                                            MooringConfirmData(
                                                title = lsString(R.string.def_split_vec_title),
                                                message = lsString(R.string.def_split_vec_msg, displayLabel),
                                                confirmLabel = lsString(R.string.cc_common_split),
                                                isSever = true,
                                                onConfirm = {
                                                    uiState.gestureTiedState = uiState.gestureTiedState + (rowKey to false)
                                                    LightspeedPreferences.setGestureUnified(context, isLeft = isLeft, rowKey, false)
                                                    val currentVal = prefs.getString("pref_macro_action_${macroPrefix}UNIFIED_${rowKey}", "none") ?: "none"
                                                    val editor = prefs.edit()
                                                    val topKey = if (isHold) "pref_macro_action_${macroPrefix}TOP_${baseVectorKey}_HOLD" else "pref_macro_action_${macroPrefix}TOP_${baseVectorKey}"
                                                    val btmKey = if (isHold) "pref_macro_action_${macroPrefix}BOTTOM_${baseVectorKey}_HOLD" else "pref_macro_action_${macroPrefix}BOTTOM_${baseVectorKey}"
                                                    if (!prefs.contains(topKey)) editor.putString(topKey, currentVal)
                                                    if (!prefs.contains(btmKey)) editor.putString(btmKey, currentVal)
                                                    editor.apply()
                                                    if (!isScrubExpanded) {
                                                        onScrubToggle()
                                                        prefs.edit().putBoolean("pref_sub_scrub_${secUnifiedKey}", true).apply()
                                                    }
                                                    try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedLazySection.kt", "onSeverVector:$rowKey", e) }
                                                    uiState.pendingRevealRowKey = "split:$rowKey"
                                                }
                                            )
                                        )
                                    }
                                    RopeRevealTarget(
                                        rowKey = "unified:$rowKey",
                                        pendingKey = uiState.pendingRevealRowKey,
                                        onRevealed = { uiState.pendingRevealRowKey = null }
                                    ) {
                                        GestureMappingRow(
                                            context = context,
                                            prefs = prefs,
                                            direction = arrowEnum,
                                            isHold = isHold,
                                            keyResName = "pref_macro_action_${macroPrefix}UNIFIED_${rowKey}",
                                            defaultTitle = if (isHold) lsString(R.string.gest_hold_modifier, vectorTitle) else vectorTitle,
                                            options = dynamicActionTokens,
                                            labelCache = tokenLabelCache,
                                            showMooringRope = true,
                                            isMooringTied = true,
                                            onToggleMooring = { onSeverVector() },
                                            onMirrorMooring = {
                                                mirrorGestureToOppositeFlank(context, prefs, isLeft, baseVectorKey, isHold = isHold, isCurrentlyTied = true)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnifiedOuterSlice(
    isLast: Boolean,
    addInterSubGap: Boolean = true,
    content: @Composable () -> Unit
) {
    val shape = if (isLast) {
        RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(0.dp)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (isLast) 10.dp else 0.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(
                start = 8.dp,
                end = 8.dp,
                bottom = if (isLast) 10.dp else if (addInterSubGap) 10.dp else 0.dp
            )
    ) {
        content()
    }
}

@Composable
private fun UnifiedGestureRowSlice(
    isLastRow: Boolean,
    isLastSub: Boolean,
    content: @Composable () -> Unit
) {
    val outerShape = if (isLastRow && isLastSub) {
        RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(0.dp)
    }
    val innerShape = if (isLastRow) {
        RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
    } else {
        RoundedCornerShape(0.dp)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = if (isLastRow && isLastSub) 10.dp else 0.dp)
            .clip(outerShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(
                start = 8.dp,
                end = 8.dp,
                bottom = if (isLastRow) 10.dp else 0.dp
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(innerShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
        ) {
            content()
        }
    }
}
