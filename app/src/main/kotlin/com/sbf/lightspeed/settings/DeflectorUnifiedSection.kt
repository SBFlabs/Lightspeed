package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

@Composable
internal fun DeflectorUnifiedGeoSubSection(
    context: Context,
    prefs: SharedPreferences,
    sidebarPrefix: String,
    isGeoExpanded: Boolean,
    onGeoToggle: () -> Unit
) {
    CollapsibleSubSection(
        title = lsString(R.string.sec_sensor_geometry),
        subtitle = lsString(R.string.secd_independent_height_touch_reach),
        icon = {
            Icon(Icons.Default.Straighten, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        },
        isExpanded = isGeoExpanded,
        onToggle = onGeoToggle
    ) {
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val landscapeMode = prefs.getString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) ?: LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
        val isCustomLandscape = landscapeMode == LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM

        Text(lsString(R.string.def_upper_geo), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.sp)
        val defaultTopHeight = 220
        val defaultBottomHeight = 250

        if (isLandscape && isCustomLandscape) {
            val defaultLandscapeTopH = (prefs.getInt("${sidebarPrefix}top_height", defaultTopHeight) * 0.45f).toInt().coerceAtLeast(30)
            val defaultLandscapeBottomH = (prefs.getInt("${sidebarPrefix}bottom_height", defaultBottomHeight) * 0.45f).toInt().coerceAtLeast(30)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_height_landscape", "", lsString(R.string.def_upper_span_land), 30, 600, 10, defaultLandscapeTopH)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_touch_width", "", lsString(R.string.def_upper_reach), 0, 100, 1, 10)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_transparency", "", lsString(R.string.def_upper_glow), 0, 100, 5, 0)

            Spacer(modifier = Modifier.height(4.dp))
            Text(lsString(R.string.def_lower_geo), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.sp)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_height_landscape", "", lsString(R.string.def_lower_span_land), 30, 600, 10, defaultLandscapeBottomH)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_touch_width", "", lsString(R.string.def_lower_reach), 0, 100, 1, 10)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_transparency", "", lsString(R.string.def_lower_glow), 0, 100, 5, 0)
        } else {
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_height", "", lsString(R.string.def_upper_span), 50, 600, 10, defaultTopHeight)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_touch_width", "", lsString(R.string.def_upper_reach), 0, 100, 1, 10)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}top_transparency", "", lsString(R.string.def_upper_glow), 0, 100, 5, 0)

            Spacer(modifier = Modifier.height(4.dp))
            Text(lsString(R.string.def_lower_geo), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.sp)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_height", "", lsString(R.string.def_lower_span), 50, 600, 10, defaultBottomHeight)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_touch_width", "", lsString(R.string.def_lower_reach), 0, 100, 1, 10)
            PrefDottedSliderRow(context, prefs, "${sidebarPrefix}bottom_transparency", "", lsString(R.string.def_lower_glow), 0, 100, 5, 0)
        }
    }
}

@Composable
internal fun DeflectorUnifiedScrubSubSection(
    isLeft: Boolean,
    context: Context,
    prefs: SharedPreferences,
    macroPrefix: String,
    secUnifiedKey: String,
    uiState: DeflectorUnifiedUiState,
    dynamicActionTokens: List<String>,
    tokenLabelCache: Map<String, String>,
    customVectors: List<Pair<String, Pair<String, ArrowDirection>>>,
    isScrubExpanded: Boolean,
    onScrubToggle: () -> Unit,
    isGesturesExpanded: Boolean,
    onGesturesToggle: () -> Unit,
    onMooringConfirm: (MooringConfirmData) -> Unit,
    onScrollToUnifiedRow: ((String) -> Unit)? = null
) {
    val lsColors = LightspeedStyle.colors
    val sepCount = (if (!uiState.isScrubLinked) 1 else 0) + uiState.gestureTiedState.values.count { !it }
    CollapsibleSubSection(
        title = lsString(R.string.sec_separate_deflector_controls),
        subtitle = if (sepCount == 0) lsString(R.string.def_all_tied_sub) else lsString(R.string.def_unlinked_sub, sepCount),
        icon = {
            Icon(Icons.Default.CallSplit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        },
        isExpanded = isScrubExpanded,
        onToggle = onScrubToggle,
        animateBody = false
    ) {
        if (sepCount == 0) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                Text(
                    text = lsString(R.string.def_all_tied_notice),
                    fontSize = 12.sp,
                    color = lsColors.textSecondary.copy(alpha = 0.8f),
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            if (!uiState.isScrubLinked) {
                val onTieScrubber = {
                    onMooringConfirm(
                        MooringConfirmData(
                            title = lsString(R.string.def_link_inward_title),
                            message = lsString(R.string.def_link_inward_msg),
                            confirmLabel = lsString(R.string.cc_common_link),
                            isSever = false,
                            onConfirm = {
                                uiState.isScrubLinked = true
                                LightspeedPreferences.setScrubRegionsLinked(context, isLeft = isLeft, true)
                                if (!prefs.contains("pref_macro_action_${macroPrefix}TOP_SCRUBBING")) {
                                    val topVal = prefs.getString("pref_macro_action_${macroPrefix}TOP_SCRUBBING", "system:brightness") ?: "system:brightness"
                                    prefs.edit().putString("pref_macro_action_${macroPrefix}BOTTOM_SCRUBBING", topVal).apply()
                                }
                                if (!isGesturesExpanded) {
                                    onGesturesToggle()
                                    prefs.edit().putBoolean("pref_sub_gestures_${secUnifiedKey}", true).apply()
                                }
                                try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedSection.kt", "onTieScrubber", e) }
                                uiState.pendingRevealRowKey = "unified:SCRUBBING"
                                onScrollToUnifiedRow?.invoke("SCRUBBING")
                            }
                        )
                    )
                }
                RopeRevealTarget(
                    rowKey = "split:SCRUBBING",
                    pendingKey = uiState.pendingRevealRowKey,
                    onRevealed = { uiState.pendingRevealRowKey = null }
                ) {
                    SeveredMooringPairCard(
                        context = context,
                        onTie = { onTieScrubber() },
                        onMirror = {
                            mirrorGestureToOppositeFlank(context, prefs, isLeft, "SCRUBBING", isHold = false, isCurrentlyTied = false)
                        }
                    ) {
                        GestureMappingRow(
                            context = context,
                            prefs = prefs,
                            direction = ArrowDirection.SCRUB,
                            isHold = false,
                            keyResName = "pref_macro_action_${macroPrefix}TOP_SCRUBBING",
                            defaultTitle = lsString(R.string.gest_upper_inward),
                            options = listOf("none", "system:brightness", "system:volume", "system:screen_timeout", "system:scroll_scrub", "system:scrub_gravity", "system:media_scrubber"),
                            labelCache = tokenLabelCache
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        GestureMappingRow(
                            context = context,
                            prefs = prefs,
                            direction = ArrowDirection.SCRUB,
                            isHold = false,
                            keyResName = "pref_macro_action_${macroPrefix}BOTTOM_SCRUBBING",
                            defaultTitle = lsString(R.string.gest_lower_inward),
                            options = listOf("none", "system:volume", "system:brightness", "system:screen_timeout", "system:scroll_scrub", "system:scrub_gravity", "system:media_scrubber"),
                            labelCache = tokenLabelCache
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT, "", lsString(R.string.def_long_swipe_port), 40, 240, 5, 90)
                        Spacer(modifier = Modifier.height(4.dp))
                        PrefDottedSliderRow(context, prefs, LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE, "", lsString(R.string.def_long_swipe_land), 40, 320, 10, 130)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            customVectors.forEach { (vectorKey, pairInfo) ->
                val (vectorTitle, arrowEnum) = pairInfo
                val isStandardTied = uiState.gestureTiedState[vectorKey] ?: true
                val isHoldTied = uiState.gestureTiedState["${vectorKey}_HOLD"] ?: true

                if (!isStandardTied) {
                    val onTieVector = {
                        onMooringConfirm(
                            MooringConfirmData(
                                title = "Link Upper & Lower?",
                                message = "Unify \"$vectorTitle\" across the full deflector in lockstep?",
                                confirmLabel = "Link",
                                isSever = false,
                                onConfirm = {
                                    uiState.gestureTiedState = uiState.gestureTiedState + (vectorKey to true)
                                    LightspeedPreferences.setGestureUnified(context, isLeft = isLeft, vectorKey, true)
                                    if (!prefs.contains("pref_macro_action_${macroPrefix}UNIFIED_${vectorKey}")) {
                                        val topVal = prefs.getString("pref_macro_action_${macroPrefix}TOP_${vectorKey}", "none") ?: "none"
                                        prefs.edit().putString("pref_macro_action_${macroPrefix}UNIFIED_${vectorKey}", topVal).apply()
                                    }
                                    if (!isGesturesExpanded) {
                                        onGesturesToggle()
                                        prefs.edit().putBoolean("pref_sub_gestures_${secUnifiedKey}", true).apply()
                                    }
                                    try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedSection.kt", "onTieVector:$vectorKey", e) }
                                    uiState.pendingRevealRowKey = "unified:$vectorKey"
                                    onScrollToUnifiedRow?.invoke(vectorKey)
                                }
                            )
                        )
                    }
                    RopeRevealTarget(
                        rowKey = "split:$vectorKey",
                        pendingKey = uiState.pendingRevealRowKey,
                        onRevealed = { uiState.pendingRevealRowKey = null }
                    ) {
                        SeveredMooringPairCard(
                            context = context,
                            onTie = { onTieVector() },
                            onMirror = {
                                mirrorGestureToOppositeFlank(context, prefs, isLeft, vectorKey, isHold = false, isCurrentlyTied = false)
                            }
                        ) {
                            GestureMappingRow(
                                context = context,
                                prefs = prefs,
                                direction = arrowEnum,
                                isHold = false,
                                keyResName = "pref_macro_action_${macroPrefix}TOP_${vectorKey}",
                                defaultTitle = lsString(R.string.gest_upper_vec, vectorTitle),
                                options = dynamicActionTokens,
                                labelCache = tokenLabelCache
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            GestureMappingRow(
                                context = context,
                                prefs = prefs,
                                direction = arrowEnum,
                                isHold = false,
                                keyResName = "pref_macro_action_${macroPrefix}BOTTOM_${vectorKey}",
                                defaultTitle = lsString(R.string.gest_lower_vec, vectorTitle),
                                options = dynamicActionTokens,
                                labelCache = tokenLabelCache
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (!isHoldTied) {
                    val holdKey = "${vectorKey}_HOLD"
                    val onTieHoldVector = {
                        onMooringConfirm(
                            MooringConfirmData(
                                title = "Link Upper & Lower?",
                                message = "Unify \"$vectorTitle + Hold\" across the full deflector in lockstep?",
                                confirmLabel = "Link",
                                isSever = false,
                                onConfirm = {
                                    uiState.gestureTiedState = uiState.gestureTiedState + (holdKey to true)
                                    LightspeedPreferences.setGestureUnified(context, isLeft = isLeft, holdKey, true)
                                    if (!prefs.contains("pref_macro_action_${macroPrefix}UNIFIED_${holdKey}")) {
                                        val topVal = prefs.getString("pref_macro_action_${macroPrefix}TOP_${vectorKey}_HOLD", "none") ?: "none"
                                        prefs.edit().putString("pref_macro_action_${macroPrefix}UNIFIED_${holdKey}", topVal).apply()
                                    }
                                    if (!isGesturesExpanded) {
                                        onGesturesToggle()
                                        prefs.edit().putBoolean("pref_sub_gestures_${secUnifiedKey}", true).apply()
                                    }
                                    try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("DeflectorUnifiedSection.kt", "onTieHoldVector:$holdKey", e) }
                                    uiState.pendingRevealRowKey = "unified:$holdKey"
                                    onScrollToUnifiedRow?.invoke(holdKey)
                                }
                            )
                        )
                    }
                    RopeRevealTarget(
                        rowKey = "split:$holdKey",
                        pendingKey = uiState.pendingRevealRowKey,
                        onRevealed = { uiState.pendingRevealRowKey = null }
                    ) {
                        SeveredMooringPairCard(
                            context = context,
                            onTie = { onTieHoldVector() },
                            onMirror = {
                                mirrorGestureToOppositeFlank(context, prefs, isLeft, vectorKey, isHold = true, isCurrentlyTied = false)
                            }
                        ) {
                            GestureMappingRow(
                                context = context,
                                prefs = prefs,
                                direction = arrowEnum,
                                isHold = true,
                                keyResName = "pref_macro_action_${macroPrefix}TOP_${vectorKey}_HOLD",
                                defaultTitle = lsString(R.string.gest_upper_vec, lsString(R.string.gest_hold_short, vectorTitle)),
                                options = dynamicActionTokens,
                                labelCache = tokenLabelCache
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            GestureMappingRow(
                                context = context,
                                prefs = prefs,
                                direction = arrowEnum,
                                isHold = true,
                                keyResName = "pref_macro_action_${macroPrefix}BOTTOM_${vectorKey}_HOLD",
                                defaultTitle = lsString(R.string.gest_lower_vec, lsString(R.string.gest_hold_short, vectorTitle)),
                                options = dynamicActionTokens,
                                labelCache = tokenLabelCache
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun mapVectorToOppositeFlank(vectorKey: String, fromLeft: Boolean): String {
    return if (fromLeft) {
        when (vectorKey) {
            "SWIPE_RIGHT" -> "SWIPE_LEFT"
            "SWIPE_RIGHT_BACK" -> "SWIPE_LEFT_BACK"
            "SWIPE_UP_RIGHT" -> "SWIPE_UP_LEFT"
            "SWIPE_DOWN_RIGHT" -> "SWIPE_DOWN_LEFT"
            "SWIPE_RIGHT_UP" -> "SWIPE_LEFT_UP"
            "SWIPE_RIGHT_DOWN" -> "SWIPE_LEFT_DOWN"
            else -> vectorKey
        }
    } else {
        when (vectorKey) {
            "SWIPE_LEFT" -> "SWIPE_RIGHT"
            "SWIPE_LEFT_BACK" -> "SWIPE_RIGHT_BACK"
            "SWIPE_UP_LEFT" -> "SWIPE_UP_RIGHT"
            "SWIPE_DOWN_LEFT" -> "SWIPE_DOWN_RIGHT"
            "SWIPE_LEFT_UP" -> "SWIPE_RIGHT_UP"
            "SWIPE_LEFT_DOWN" -> "SWIPE_RIGHT_DOWN"
            else -> vectorKey
        }
    }
}

internal fun mirrorGestureToOppositeFlank(
    context: Context,
    prefs: SharedPreferences,
    isLeft: Boolean,
    vectorKey: String,
    isHold: Boolean,
    isCurrentlyTied: Boolean
) {
    val sourcePrefix = if (isLeft) "LEFT_" else ""
    val targetPrefix = if (isLeft) "" else "LEFT_"
    val targetIsLeft = !isLeft
    val editor = prefs.edit()

    if (vectorKey == "SCRUBBING") {
        LightspeedPreferences.setScrubRegionsLinked(context, isLeft = targetIsLeft, isCurrentlyTied)
        if (isCurrentlyTied) {
            val act = prefs.getString("pref_macro_action_${sourcePrefix}TOP_SCRUBBING", "system:brightness") ?: "system:brightness"
            editor.putString("pref_macro_action_${targetPrefix}TOP_SCRUBBING", act)
            editor.putString("pref_macro_action_${targetPrefix}BOTTOM_SCRUBBING", act)
        } else {
            val topAct = prefs.getString("pref_macro_action_${sourcePrefix}TOP_SCRUBBING", "system:brightness") ?: "system:brightness"
            val btmAct = prefs.getString("pref_macro_action_${sourcePrefix}BOTTOM_SCRUBBING", "system:volume") ?: "system:volume"
            editor.putString("pref_macro_action_${targetPrefix}TOP_SCRUBBING", topAct)
            editor.putString("pref_macro_action_${targetPrefix}BOTTOM_SCRUBBING", btmAct)
        }
    } else {
        val targetVectorKey = mapVectorToOppositeFlank(vectorKey, isLeft)
        val fullSourceKey = if (isHold) "${vectorKey}_HOLD" else vectorKey
        val fullTargetKey = if (isHold) "${targetVectorKey}_HOLD" else targetVectorKey

        LightspeedPreferences.setGestureUnified(context, isLeft = targetIsLeft, fullTargetKey, isCurrentlyTied)

        if (isCurrentlyTied) {
            val act = prefs.getString("pref_macro_action_${sourcePrefix}UNIFIED_${fullSourceKey}", "none") ?: "none"
            editor.putString("pref_macro_action_${targetPrefix}UNIFIED_${fullTargetKey}", act)
        } else {
            val topAct = prefs.getString("pref_macro_action_${sourcePrefix}TOP_${fullSourceKey}", "none") ?: "none"
            val btmAct = prefs.getString("pref_macro_action_${sourcePrefix}BOTTOM_${fullSourceKey}", "none") ?: "none"
            editor.putString("pref_macro_action_${targetPrefix}TOP_${fullTargetKey}", topAct)
            editor.putString("pref_macro_action_${targetPrefix}BOTTOM_${fullTargetKey}", btmAct)
        }
    }
    editor.apply()
    try {
        LightspeedAccessibilityService.instance?.reloadPreferences()
    } catch (e: Exception) { logSwallowed("DeflectorUnifiedSection.kt", "mirrorGestureToOppositeFlank", e) }

    val targetFlankName = if (targetIsLeft) "Left Deflector" else "Right Deflector"
    val stateText = if (isCurrentlyTied) "Unified" else "Split"
    Toast.makeText(context, "Mirrored $stateText to $targetFlankName", Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RopeRevealTarget(
    rowKey: String,
    pendingKey: String?,
    onRevealed: () -> Unit,
    content: @Composable () -> Unit
) {
    val requester = remember(rowKey) { BringIntoViewRequester() }
    LaunchedEffect(pendingKey, rowKey) {
        if (pendingKey == rowKey) {
            withFrameNanos { }
            try {
                requester.bringIntoView()
            } catch (e: Exception) {
                logSwallowed("DeflectorUnifiedSection.kt", "RopeRevealTarget:$rowKey", e)
            }
            onRevealed()
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(requester)
    ) {
        content()
    }
}
