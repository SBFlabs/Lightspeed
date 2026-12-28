package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedVocabulary

@Composable
fun DeflectorFlankSection(
    isLeft: Boolean,
    isUpper: Boolean,
    context: Context,
    prefs: SharedPreferences,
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
    onRefreshNeeded: () -> Unit,
    externalSubOrder: List<String>? = null,
    externalPinnedSection: String? = null,
    onSubOrderChange: ((List<String>) -> Unit)? = null,
    onPinSubSection: ((String) -> Unit)? = null
) {
    val zone = if (isUpper) "top" else "bottom"
    val zoneUpper = if (isUpper) "TOP" else "BOTTOM"
    val macroPrefix = if (isLeft) "LEFT_" else ""
    val sidebarPrefix = if (isLeft) "pref_sidebar_left_" else "pref_sidebar_"
    val secKey = if (isLeft) "left_$zone" else zone
    val subOrderKey = if (isLeft) "pref_sub_order_left_$zone" else "pref_sub_order_$zone"
    val subPinnedKey = if (isLeft) "pref_sub_pinned_left_$zone" else "pref_sub_pinned_$zone"

    CompactAccordionSection(
        title = LightspeedLanguageEngine.resolve(
            if (isUpper) LightspeedVocabulary.Key.UPPER_FLANK
            else LightspeedVocabulary.Key.LOWER_FLANK
        ),
        icon = {
            Icon(
                imageVector = if (isUpper) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        },
        isExpanded = isExpanded,
        onToggle = onToggle,
        onLongToggle = onSubBlueprintToggle
    ) {
        var subOrderStr by remember(subOrderKey) { mutableStateOf(prefs.getString(subOrderKey, "geo,scrub,gestures")!!) }
        var localPinnedSection by remember(subPinnedKey) { mutableStateOf(prefs.getString(subPinnedKey, "gestures")) }
        val defaultSubOrder = remember { listOf("geo", "scrub", "gestures") }
        val localSubOrder = remember(subOrderStr) {
            subOrderStr.split(",").map { it.trim() }.filter { it in defaultSubOrder }.distinct().let { list ->
                list + (defaultSubOrder - list.toSet())
            }
        }
        val currentSubOrder = externalSubOrder ?: localSubOrder
        val pinnedSection = externalPinnedSection
            ?.takeIf { it.startsWith("${secKey}_") }
            ?.removePrefix("${secKey}_")
            ?: localPinnedSection

        if (subBlueprintTarget == secKey) {
            BlueprintWireframeView(
                tabTitle = if (isUpper) "Upper Deflector Zone" else "Lower Deflector Zone",
                sectionIds = currentSubOrder,
                pinnedSectionId = pinnedSection,
                sectionTitles = mapOf(
                    "geo" to "Sensor Geometry",
                    "scrub" to "Inward Scrubbing Control",
                    "gestures" to "Gesture Actions & Macro Mappings"
                ),
                onMoveUp = { idx ->
                    if (idx > 0) {
                        val mutable = currentSubOrder.toMutableList()
                        val item = mutable.removeAt(idx)
                        mutable.add(idx - 1, item)
                        val newStr = mutable.joinToString(",")
                        subOrderStr = newStr
                        onSubOrderChange?.invoke(mutable)
                        prefs.edit().putString(subOrderKey, newStr).apply()
                    }
                },
                onMoveDown = { idx ->
                    if (idx < currentSubOrder.size - 1) {
                        val mutable = currentSubOrder.toMutableList()
                        val item = mutable.removeAt(idx)
                        mutable.add(idx + 1, item)
                        val newStr = mutable.joinToString(",")
                        subOrderStr = newStr
                        onSubOrderChange?.invoke(mutable)
                        prefs.edit().putString(subOrderKey, newStr).apply()
                    }
                },
                onPinSection = { id ->
                    localPinnedSection = id
                    prefs.edit().putString(subPinnedKey, id).apply()
                    onPinSubSection?.invoke("${secKey}_$id")
                },
                onExitBlueprint = onSubBlueprintToggle
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                currentSubOrder.forEach { subKey ->
                    when (subKey) {
                        "geo" -> {
                            CollapsibleSubSection(
                                title = lsString(R.string.sec_sensor_geometry),
                                subtitle = if (isUpper) "Upper deflector span, touch reach & stealth glow" else "Lower deflector span, touch reach & stealth glow",
                                isExpanded = isGeoExpanded,
                                onToggle = onGeoToggle
                            ) {
                                val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                                val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                                val landscapeMode = prefs.getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) ?: com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
                                val isCustomLandscape = landscapeMode == com.sbf.lightspeed.system.LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
                                val defaultHeight = if (isUpper) 220 else 250

                                if (isLandscape && isCustomLandscape) {
                                    val defaultLandscapeH = (prefs.getInt("${sidebarPrefix}${zone}_height", defaultHeight) * 0.45f).toInt().coerceAtLeast(30)
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_height_landscape", "", "Deflector Span (Height) [Landscape]", 30, 600, 10, defaultLandscapeH)
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_touch_width", "", "Touch Vector Reach", 0, 100, 1, 10)
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_transparency", "", "Stealth Idle Glow", 0, 100, 5, 0)
                                } else {
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_height", "", "Deflector Span (Height)", 50, 600, 10, defaultHeight)
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_touch_width", "", "Touch Vector Reach", 0, 100, 1, 10)
                                    PrefDottedSliderRow(context, prefs, "${sidebarPrefix}${zone}_transparency", "", "Stealth Idle Glow", 0, 100, 5, 0)
                                }
                            }
                        }
                        "scrub" -> {
                            CollapsibleSubSection(
                                title = lsString(R.string.sec_inward_scrubbing_control),
                                subtitle = if (isUpper) "Upper vector inward sweep scrubber" else "Lower vector inward sweep scrubber",
                                isExpanded = isScrubExpanded,
                                onToggle = onScrubToggle
                            ) {
                                GestureMappingRow(
                                    context,
                                    prefs,
                                    ArrowDirection.SCRUB,
                                    false,
                                    "pref_macro_action_${macroPrefix}${zoneUpper}_SCRUBBING",
                                    "Extended Inward Sweep (Scrubbing)",
                                    listOf("none", "system:volume", "system:brightness", "system:screen_timeout", "system:scroll_scrub", "system:scrub_gravity", "system:media_scrubber"),
                                    tokenLabelCache
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT, "", "Long Swipe Distance Cutoff [Portrait]", 40, 240, 5, 90)
                                Spacer(modifier = Modifier.height(4.dp))
                                PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE, "", "Long Swipe Distance Cutoff [Landscape]", 40, 320, 10, 130)
                            }
                        }
                        "gestures" -> {
                            CollapsibleSubSection(
                                title = lsString(R.string.sec_gesture_actions_macro_mappings),
                                subtitle = lsString(R.string.secd_tap_swipe_rebound_two_step_hol),
                                isExpanded = isGesturesExpanded,
                                onToggle = onGesturesToggle
                            ) {
                                GestureFingerProgressToggleRow(context = context, prefs = prefs)
                                Spacer(modifier = Modifier.height(6.dp))
                                DeflectorGestureGroup.entries.forEach { grp ->
                                    val groupPrefKey = "pref_sub_def_grp_${secKey}_${grp.id}"
                                    var grpExpanded by remember(groupPrefKey) {
                                        mutableStateOf(prefs.getBoolean(groupPrefKey, grp.defaultExpanded))
                                    }
                                    val grpVectors = remember(customVectors, grp) {
                                        customVectors.filter { (vk, _) -> groupForDeflectorVector(vk) == grp }
                                    }
                                    val activeInGroup = grpVectors.sumOf { (vk, _) ->
                                        val bKey = "pref_macro_action_${macroPrefix}${zoneUpper}_${vk}"
                                        val hKey = "pref_macro_action_${macroPrefix}${zoneUpper}_${vk}_HOLD"
                                        (if (isDeflectorActionBound(prefs, bKey)) 1 else 0) +
                                            (if (isDeflectorActionBound(prefs, hKey)) 1 else 0)
                                    }
                                    DeflectorGestureGroupHeader(
                                        context = context,
                                        group = grp,
                                        activeCount = activeInGroup,
                                        isExpanded = grpExpanded,
                                        onToggle = {
                                            grpExpanded = !grpExpanded
                                            prefs.edit().putBoolean(groupPrefKey, grpExpanded).apply()
                                        },
                                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                    )
                                    if (grpExpanded) {
                                        grpVectors.forEach { (vectorKey, pairInfo) ->
                                            val (vectorTitle, arrowEnum) = pairInfo
                                            PairedDeflectorGestureCard(
                                                context = context,
                                                prefs = prefs,
                                                cardKey = "${secKey}_${vectorKey}",
                                                vectorTitle = vectorTitle,
                                                arrowDirection = arrowEnum,
                                                basePrefKey = "pref_macro_action_${macroPrefix}${zoneUpper}_${vectorKey}",
                                                holdPrefKey = "pref_macro_action_${macroPrefix}${zoneUpper}_${vectorKey}_HOLD",
                                                dynamicActionTokens = dynamicActionTokens,
                                                tokenLabelCache = tokenLabelCache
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
