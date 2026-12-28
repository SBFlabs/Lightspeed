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
import androidx.compose.runtime.withFrameNanos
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
import kotlinx.coroutines.launch

@Stable
class DeflectorUnifiedUiState(
    initialScrubLinked: Boolean,
    initialGestureTied: Map<String, Boolean>,
    initialGroupExpanded: Map<String, Boolean>,
    initialSubOrderStr: String,
    initialPinnedSection: String?
) {
    var isScrubLinked by mutableStateOf(initialScrubLinked)
    var gestureTiedState by mutableStateOf(initialGestureTied)
    var groupExpandedState by mutableStateOf(initialGroupExpanded)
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
    val secKey = if (isLeft) "left_unified" else "unified"
    return remember(isLeft, subOrderKey, subPinnedKey) {
        DeflectorUnifiedUiState(
            initialScrubLinked = LightspeedPreferences.isScrubRegionsLinked(context, isLeft = isLeft),
            initialGestureTied = customVectors.flatMap {
                listOf(
                    it.first to LightspeedPreferences.isGestureUnified(context, isLeft = isLeft, it.first),
                    "${it.first}_HOLD" to LightspeedPreferences.isGestureUnified(context, isLeft = isLeft, "${it.first}_HOLD")
                )
            }.toMap(),
            initialGroupExpanded = DeflectorGestureGroup.entries.associate { grp ->
                grp.id to prefs.getBoolean("pref_sub_def_grp_${secKey}_${grp.id}", grp.defaultExpanded)
            },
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
        CentralCommandTabNavigator.deflectorRevealRequest.value?.let { (reqTab, reqKey, _) ->
            val myTab = if (isLeft) 0 else 2
            if (reqTab == myTab) {
                CentralCommandTabNavigator.deflectorRevealRequest.value = null
                if (reqKey == "scrub") {
                    coroutineScope.launch {
                        kotlinx.coroutines.delay(140L)
                        val total = listState.layoutInfo.totalItemsCount
                        val scrubIdx = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == "${unifiedSecId}_scrub" }?.index
                            ?: (if (isExpanded) 1 else 0)
                        if (total > 0) {
                            listState.animateScrollToItem(scrubIdx.coerceIn(0, total - 1))
                        }
                    }
                } else {
                    val rowKey = reqKey.removePrefix("unified:").removePrefix("split:")
                    val isSplit = reqKey.startsWith("split:")
                    if (!isSplit) {
                        val grp = groupForDeflectorVector(rowKey)
                        uiState.groupExpandedState = uiState.groupExpandedState + (grp.id to true)
                    }
                    uiState.pendingRevealRowKey = reqKey
                    coroutineScope.launch {
                        kotlinx.coroutines.delay(160L)
                        val total = listState.layoutInfo.totalItemsCount
                        if (total > 0) {
                            val baseTarget = rowKey.removeSuffix("_HOLD")
                            val targetKey = if (isSplit) {
                                "${unifiedSecId}_scrub"
                            } else {
                                "${unifiedSecId}_gest_card_$baseTarget"
                            }
                            val vis = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == targetKey }?.index
                            if (vis != null) {
                                listState.animateScrollToItem(vis.coerceIn(0, total - 1))
                            } else {
                                val gestHdr = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == "${unifiedSecId}_gest_hdr" }?.index ?: 2
                                val off = computeUnifiedGestureRowOffset(
                                    rowKey = rowKey,
                                    isScrubLinked = uiState.isScrubLinked,
                                    gestureTiedState = uiState.gestureTiedState,
                                    groupExpandedState = uiState.groupExpandedState,
                                    customVectors = customVectors
                                )
                                listState.animateScrollToItem((gestHdr + 1 + off).coerceIn(0, total - 1))
                            }
                        }
                    }
                }
            }
        }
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
                            onMooringConfirm = onMooringConfirm,
                            onScrollToUnifiedRow = { rowKey ->
                                if (rowKey != "SCRUBBING") {
                                    val targetGrp = groupForDeflectorVector(rowKey)
                                    if (uiState.groupExpandedState[targetGrp.id] != true) {
                                        uiState.groupExpandedState = uiState.groupExpandedState + (targetGrp.id to true)
                                        prefs.edit().putBoolean("pref_sub_def_grp_${secUnifiedKey}_${targetGrp.id}", true).apply()
                                    }
                                }
                                coroutineScope.launch {
                                    // Allow the collapsing Separate Controls sub-accordion and expanding
                                    // Unified Gesture Matrix items to finish recomposing before scrolling.
                                    withFrameNanos { }
                                    withFrameNanos { }
                                    kotlinx.coroutines.delay(45L)
                                    val total = listState.layoutInfo.totalItemsCount
                                    if (total <= 0) return@launch
                                    val baseRowKey = rowKey.removeSuffix("_HOLD")
                                    val targetKey = if (rowKey == "SCRUBBING") {
                                        "${unifiedSecId}_gest_SCRUBBING"
                                    } else {
                                        "${unifiedSecId}_gest_card_$baseRowKey"
                                    }
                                    val visible = listState.layoutInfo.visibleItemsInfo
                                    val exactVis = visible.firstOrNull { it.key == targetKey }
                                    val targetIdx = if (exactVis != null) {
                                        exactVis.index
                                    } else {
                                        val hdrIdx = visible.firstOrNull { it.key == "${unifiedSecId}_gest_hdr" }?.index
                                            ?: visible.firstOrNull { it.key == "${unifiedSecId}_scrub" }?.let { scrubItem ->
                                                val delta = currentUnifiedSubOrder.indexOf("gestures") - currentUnifiedSubOrder.indexOf("scrub")
                                                (scrubItem.index + delta).coerceAtLeast(0)
                                            }
                                            ?: visible.firstOrNull { it.key == "${unifiedSecId}_hdr" }?.let { hdrItem ->
                                                hdrItem.index + 1 + currentUnifiedSubOrder.indexOf("gestures").coerceAtLeast(0)
                                            }
                                        if (hdrIdx != null) {
                                            val rowOffset = computeUnifiedGestureRowOffset(
                                                rowKey = rowKey,
                                                isScrubLinked = uiState.isScrubLinked,
                                                gestureTiedState = uiState.gestureTiedState,
                                                groupExpandedState = uiState.groupExpandedState,
                                                customVectors = customVectors
                                            )
                                            (hdrIdx + 1 + rowOffset).coerceIn(0, total - 1)
                                        } else {
                                            (total - 1).coerceAtLeast(0)
                                        }
                                    }
                                    listState.animateScrollToItem(targetIdx.coerceIn(0, total - 1))
                                    withFrameNanos { }
                                    uiState.pendingRevealRowKey = "unified:$rowKey"
                                }
                            }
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
                    item(key = "${unifiedSecId}_gest_guides_toggle", contentType = "deflector_guides_toggle") {
                        UnifiedGestureRowSlice(isLastRow = false, isLastSub = isLastSub) {
                            GestureFingerProgressToggleRow(context = context, prefs = prefs)
                        }
                    }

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
                        val activeGroups = DeflectorGestureGroup.entries.mapNotNull { grp ->
                            val grpVectors = customVectors.filter { (vk, _) ->
                                groupForDeflectorVector(vk) == grp &&
                                    ((uiState.gestureTiedState[vk] ?: true) || (uiState.gestureTiedState["${vk}_HOLD"] ?: true))
                            }
                            if (grpVectors.isNotEmpty()) grp to grpVectors else null
                        }
                        if (uiState.isScrubLinked) {
                            val scrubIsLast = activeGroups.isEmpty()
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
                                                    coroutineScope.launch {
                                                        scrollToSplitScrubRow(
                                                            listState = listState,
                                                            unifiedSecId = unifiedSecId,
                                                            currentUnifiedSubOrder = currentUnifiedSubOrder,
                                                            uiState = uiState,
                                                            splitRowKey = "split:SCRUBBING"
                                                        )
                                                        try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedLazySection.kt", "onSeverScrubber", e) }
                                                    }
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

                        activeGroups.forEachIndexed { grpIdx, (grp, grpVectors) ->
                            val isGrpExpanded = uiState.groupExpandedState[grp.id] ?: grp.defaultExpanded
                            val isLastGroup = grpIdx == activeGroups.lastIndex
                            val hdrIsLastRow = isLastGroup && !isGrpExpanded

                            item(key = "${unifiedSecId}_gest_grp_${grp.id}", contentType = "gesture_group_hdr") {
                                val activeCount = grpVectors.sumOf { (vk, _) ->
                                    val bTied = uiState.gestureTiedState[vk] ?: true
                                    val hTied = uiState.gestureTiedState["${vk}_HOLD"] ?: true
                                    val bKey = "pref_macro_action_${macroPrefix}UNIFIED_${vk}"
                                    val hKey = "pref_macro_action_${macroPrefix}UNIFIED_${vk}_HOLD"
                                    (if (bTied && isDeflectorActionBound(prefs, bKey)) 1 else 0) +
                                        (if (hTied && isDeflectorActionBound(prefs, hKey)) 1 else 0)
                                }
                                UnifiedGestureRowSlice(isLastRow = hdrIsLastRow, isLastSub = isLastSub) {
                                    DeflectorGestureGroupHeader(
                                        context = context,
                                        group = grp,
                                        activeCount = activeCount,
                                        isExpanded = isGrpExpanded,
                                        onToggle = {
                                            val next = !isGrpExpanded
                                            uiState.groupExpandedState = uiState.groupExpandedState + (grp.id to next)
                                            prefs.edit().putBoolean("pref_sub_def_grp_${secUnifiedKey}_${grp.id}", next).apply()
                                        }
                                    )
                                }
                            }

                            if (isGrpExpanded) {
                                grpVectors.forEachIndexed { vIdx, (vectorKey, pairInfo) ->
                                    val (vectorTitle, arrowEnum) = pairInfo
                                    val holdRowKey = "${vectorKey}_HOLD"
                                    val baseTied = uiState.gestureTiedState[vectorKey] ?: true
                                    val holdTied = uiState.gestureTiedState[holdRowKey] ?: true
                                    val isLastRow = isLastGroup && vIdx == grpVectors.lastIndex

                                    item(key = "${unifiedSecId}_gest_card_$vectorKey", contentType = "gesture_row") {
                                        UnifiedGestureRowSlice(isLastRow = isLastRow, isLastSub = isLastSub) {
                                            fun buildSeverCallback(targetRowKey: String, isHoldMode: Boolean): () -> Unit = {
                                                val displayLabel = if (isHoldMode) lsString(R.string.gest_hold_short, vectorTitle) else vectorTitle
                                                onMooringConfirm(
                                                    MooringConfirmData(
                                                        title = lsString(R.string.def_split_vec_title),
                                                        message = lsString(R.string.def_split_vec_msg, displayLabel),
                                                        confirmLabel = lsString(R.string.cc_common_split),
                                                        isSever = true,
                                                        onConfirm = {
                                                            uiState.gestureTiedState = uiState.gestureTiedState + (targetRowKey to false)
                                                            LightspeedPreferences.setGestureUnified(context, isLeft = isLeft, targetRowKey, false)
                                                            val currentVal = prefs.getString("pref_macro_action_${macroPrefix}UNIFIED_${targetRowKey}", "none") ?: "none"
                                                            val editor = prefs.edit()
                                                            val topKey = if (isHoldMode) "pref_macro_action_${macroPrefix}TOP_${vectorKey}_HOLD" else "pref_macro_action_${macroPrefix}TOP_${vectorKey}"
                                                            val btmKey = if (isHoldMode) "pref_macro_action_${macroPrefix}BOTTOM_${vectorKey}_HOLD" else "pref_macro_action_${macroPrefix}BOTTOM_${vectorKey}"
                                                            if (!prefs.contains(topKey)) editor.putString(topKey, currentVal)
                                                            if (!prefs.contains(btmKey)) editor.putString(btmKey, currentVal)
                                                            editor.apply()
                                                            if (!isScrubExpanded) {
                                                                onScrubToggle()
                                                                prefs.edit().putBoolean("pref_sub_scrub_${secUnifiedKey}", true).apply()
                                                            }
                                                            coroutineScope.launch {
                                                                scrollToSplitScrubRow(
                                                                    listState = listState,
                                                                    unifiedSecId = unifiedSecId,
                                                                    currentUnifiedSubOrder = currentUnifiedSubOrder,
                                                                    uiState = uiState,
                                                                    splitRowKey = "split:$targetRowKey"
                                                                )
                                                                try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedLazySection.kt", "onSeverVector:$targetRowKey", e) }
                                                            }
                                                        }
                                                    )
                                                )
                                            }

                                            val pendingIsHold = uiState.pendingRevealRowKey == "unified:$holdRowKey"
                                            val revealKey = if (pendingIsHold) "unified:$holdRowKey" else "unified:$vectorKey"
                                            RopeRevealTarget(
                                                rowKey = revealKey,
                                                pendingKey = uiState.pendingRevealRowKey,
                                                onRevealed = { uiState.pendingRevealRowKey = null }
                                            ) {
                                                PairedDeflectorGestureCard(
                                                    context = context,
                                                    prefs = prefs,
                                                    cardKey = "${secUnifiedKey}_${vectorKey}",
                                                    vectorTitle = vectorTitle,
                                                    arrowDirection = arrowEnum,
                                                    basePrefKey = if (baseTied) "pref_macro_action_${macroPrefix}UNIFIED_${vectorKey}" else null,
                                                    holdPrefKey = if (holdTied) "pref_macro_action_${macroPrefix}UNIFIED_${holdRowKey}" else null,
                                                    dynamicActionTokens = dynamicActionTokens,
                                                    tokenLabelCache = tokenLabelCache,
                                                    forceHoldSignal = pendingIsHold,
                                                    showMooringRope = true,
                                                    onSeverBase = buildSeverCallback(vectorKey, isHoldMode = false),
                                                    onMirrorBase = {
                                                        mirrorGestureToOppositeFlank(context, prefs, isLeft, vectorKey, isHold = false, isCurrentlyTied = true)
                                                    },
                                                    onSeverHold = buildSeverCallback(holdRowKey, isHoldMode = true),
                                                    onMirrorHold = {
                                                        mirrorGestureToOppositeFlank(context, prefs, isLeft, vectorKey, isHold = true, isCurrentlyTied = true)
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

private fun computeUnifiedGestureRowOffset(
    rowKey: String,
    isScrubLinked: Boolean,
    gestureTiedState: Map<String, Boolean>,
    groupExpandedState: Map<String, Boolean>,
    customVectors: List<Pair<String, Pair<String, ArrowDirection>>>
): Int {
    // +1 for GestureFingerProgressToggleRow item right under gest_hdr
    var offset = 1
    if (rowKey == "SCRUBBING") return offset
    if (isScrubLinked) offset++

    val baseTarget = rowKey.removeSuffix("_HOLD")
    for (grp in DeflectorGestureGroup.entries) {
        val grpVectors = customVectors.filter { (vk, _) ->
            groupForDeflectorVector(vk) == grp &&
                ((gestureTiedState[vk] ?: true) || (gestureTiedState["${vk}_HOLD"] ?: true))
        }
        if (grpVectors.isEmpty()) continue
        offset++ // group header item
        val expanded = groupExpandedState[grp.id] ?: grp.defaultExpanded
        if (expanded) {
            for ((vk, _) in grpVectors) {
                if (vk == baseTarget) return offset
                offset++
            }
        }
    }
    return offset
}

private suspend fun scrollToSplitScrubRow(
    listState: LazyListState,
    unifiedSecId: String,
    currentUnifiedSubOrder: List<String>,
    uiState: DeflectorUnifiedUiState,
    splitRowKey: String
) {
    // Wait a single frame for the expanding Separate Controls sub-accordion to land in layoutInfo.
    withFrameNanos { }
    val total = listState.layoutInfo.totalItemsCount
    if (total <= 0) return

    val scrubKey = "${unifiedSecId}_scrub"
    val scrubPos = currentUnifiedSubOrder.indexOf("scrub").coerceAtLeast(0)
    val visible = listState.layoutInfo.visibleItemsInfo
    val targetIdx = visible.firstOrNull { it.key == scrubKey }?.index
        ?: visible.firstOrNull { it.key == "${unifiedSecId}_hdr" }?.let { it.index + 1 + scrubPos }
        ?: visible.firstOrNull { it.key == "${unifiedSecId}_geo" }?.let { geo ->
            val delta = scrubPos - currentUnifiedSubOrder.indexOf("geo").coerceAtLeast(0)
            (geo.index + delta).coerceAtLeast(0)
        }
        ?: visible.firstOrNull { it.key == "${unifiedSecId}_gest_hdr" }?.let { gest ->
            val delta = scrubPos - currentUnifiedSubOrder.indexOf("gestures").coerceAtLeast(0)
            (gest.index + delta).coerceAtLeast(0)
        }

    if (targetIdx != null) {
        listState.scrollToItem(targetIdx.coerceIn(0, total - 1))
        withFrameNanos { }
    }
    uiState.pendingRevealRowKey = splitRowKey
}
