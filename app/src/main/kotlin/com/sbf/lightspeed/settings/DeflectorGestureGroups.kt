package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferencesDefaults
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

internal enum class DeflectorGestureGroup(
    val id: String,
    val defaultExpanded: Boolean
) {
    SIMPLE("simple", defaultExpanded = true),
    REBOUND("rebound", defaultExpanded = false),
    TWO_STEP("two_step", defaultExpanded = false);

    fun title(): String = when (this) {
        SIMPLE -> lsString(R.string.def_grp_simple_title)
        REBOUND -> lsString(R.string.def_grp_rebound_title)
        TWO_STEP -> lsString(R.string.def_grp_twostep_title)
    }

    fun subtitle(): String = when (this) {
        SIMPLE -> lsString(R.string.def_grp_simple_sub)
        REBOUND -> lsString(R.string.def_grp_rebound_sub)
        TWO_STEP -> lsString(R.string.def_grp_twostep_sub)
    }
}

internal fun groupForDeflectorVector(vectorKey: String): DeflectorGestureGroup {
    val base = vectorKey.removeSuffix("_HOLD")
    return when (base) {
        "TAP", "SWIPE_UP", "SWIPE_DOWN", "SWIPE_LEFT", "SWIPE_RIGHT" ->
            DeflectorGestureGroup.SIMPLE
        "SWIPE_UP_DOWN", "SWIPE_DOWN_UP", "SWIPE_LEFT_BACK", "SWIPE_RIGHT_BACK" ->
            DeflectorGestureGroup.REBOUND
        else ->
            DeflectorGestureGroup.TWO_STEP
    }
}

internal fun isDeflectorActionBound(prefs: SharedPreferences, prefKey: String): Boolean {
    val raw = prefs.getString(prefKey, null)
        ?: LightspeedPreferencesDefaults.getDefaultActionForGestureKey(prefKey)
    return raw.isNotBlank() && raw != "none"
}

@Composable
internal fun DeflectorGestureGroupHeader(
    context: Context,
    group: DeflectorGestureGroup,
    activeCount: Int,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isExpanded) primary.copy(alpha = 0.11f)
                else lsColors.textPrimary.copy(alpha = 0.05f)
            )
            .border(
                width = 0.7.dp,
                color = if (isExpanded) primary.copy(alpha = 0.34f) else lsColors.borderSubtle.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable {
                LightspeedHapticEngine.centralCommandClick(context)
                onToggle()
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = group.title(),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (isExpanded) primary else lsColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = group.subtitle(),
                fontSize = 10.5.sp,
                color = lsColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (activeCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(primary.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = lsString(R.string.def_grp_active_count, activeCount),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = primary
                    )
                }
            }
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (isExpanded) primary else lsColors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Compact paired gesture card combining Base gesture and `+ Hold` modifier behind an inline
 * `[Standard | + Hold]` pill toggle, while keeping independent Rope tethering & mirroring intact.
 */
@Composable
internal fun PairedDeflectorGestureCard(
    context: Context,
    prefs: SharedPreferences,
    cardKey: String,
    vectorTitle: String,
    arrowDirection: ArrowDirection,
    basePrefKey: String?,
    holdPrefKey: String?,
    dynamicActionTokens: List<String>,
    tokenLabelCache: Map<String, String>,
    forceHoldSignal: Boolean = false,
    showMooringRope: Boolean = false,
    onSeverBase: (() -> Unit)? = null,
    onMirrorBase: (() -> Unit)? = null,
    onSeverHold: (() -> Unit)? = null,
    onMirrorHold: (() -> Unit)? = null
) {
    val hasBase = basePrefKey != null
    val hasHold = holdPrefKey != null
    if (!hasBase && !hasHold) return

    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    var holdSelected by rememberSaveable(cardKey) { mutableStateOf(!hasBase && hasHold) }

    LaunchedEffect(hasBase, hasHold, forceHoldSignal) {
        if (forceHoldSignal && hasHold) {
            holdSelected = true
        } else if (!hasBase && hasHold) {
            holdSelected = true
        } else if (hasBase && !hasHold) {
            holdSelected = false
        }
    }

    val effectiveHold = if (hasBase && hasHold) holdSelected else !hasBase
    val isBaseBound = if (basePrefKey != null) isDeflectorActionBound(prefs, basePrefKey) else false
    val isHoldBound = if (holdPrefKey != null) isDeflectorActionBound(prefs, holdPrefKey) else false

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.032f))
            .border(0.6.dp, lsColors.borderSubtle.copy(alpha = 0.48f), RoundedCornerShape(11.dp))
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = vectorTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 3.dp, end = 6.dp)
            )

            if (hasBase && hasHold) {
                // Single swap toggle: tapping either half cleanly alternates Standard <-> + Hold
                val toggleMode = {
                    LightspeedHapticEngine.tick(context)
                    holdSelected = !holdSelected
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(lsColors.textPrimary.copy(alpha = 0.06f))
                        .clickable(onClick = toggleMode)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModifierModeChip(
                        label = lsString(R.string.def_mode_standard),
                        hasBoundDot = isBaseBound,
                        selected = !effectiveHold,
                        accent = primary
                    )
                    ModifierModeChip(
                        label = lsString(R.string.def_mode_hold),
                        hasBoundDot = isHoldBound,
                        selected = effectiveHold,
                        accent = primary
                    )
                }
            } else {
                Text(
                    text = if (!hasHold) lsString(R.string.def_hold_split_tag) else lsString(R.string.def_base_split_tag),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = primary.copy(alpha = 0.78f)
                )
            }
        }

        if (!effectiveHold && basePrefKey != null) {
            GestureMappingRow(
                context = context,
                prefs = prefs,
                direction = arrowDirection,
                isHold = false,
                keyResName = basePrefKey,
                defaultTitle = vectorTitle,
                options = dynamicActionTokens,
                labelCache = tokenLabelCache,
                showMooringRope = showMooringRope,
                isMooringTied = true,
                onToggleMooring = onSeverBase?.let { cb -> { _: Boolean -> cb() } },
                onMirrorMooring = onMirrorBase
            )
        } else if (holdPrefKey != null) {
            GestureMappingRow(
                context = context,
                prefs = prefs,
                direction = arrowDirection,
                isHold = true,
                keyResName = holdPrefKey,
                defaultTitle = lsString(R.string.gest_hold_modifier, vectorTitle),
                options = dynamicActionTokens,
                labelCache = tokenLabelCache,
                showMooringRope = showMooringRope,
                isMooringTied = true,
                onToggleMooring = onSeverHold?.let { cb -> { _: Boolean -> cb() } },
                onMirrorMooring = onMirrorHold
            )
        }
    }
}

@Composable
private fun ModifierModeChip(
    label: String,
    hasBoundDot: Boolean,
    selected: Boolean,
    accent: Color
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (selected) accent.copy(alpha = 0.20f) else Color.Transparent)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else lsColors.textSecondary
        )
        if (hasBoundDot) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else accent.copy(alpha = 0.65f))
            )
        }
    }
}
