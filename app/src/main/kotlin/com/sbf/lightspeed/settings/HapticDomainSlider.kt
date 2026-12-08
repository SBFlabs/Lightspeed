package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlin.math.roundToInt

/**
 * Signature Lightspeed tactile slider row with predetermined snap stops horizontally
 * and fine percentage stepping when drifting finger vertically (up or down).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HapticDomainSliderRow(
    context: Context,
    prefs: SharedPreferences,
    title: String,
    subtitle: String,
    currentKey: String? = null,
    currentValue: String? = null,
    options: List<Pair<String, String>>,
    defaultVal: String = "tactical",
    onSelect: (String) -> Unit
) {
    fun keyToSliderVal(key: String): Float {
        if (key.startsWith("custom_")) {
            val pct = key.removePrefix("custom_").toFloatOrNull() ?: 50f
            val maxIdx = (options.size - 1).coerceAtLeast(1).toFloat()
            return (pct / 100f) * maxIdx
        }
        val idx = options.indexOfFirst { it.first == key }
        return if (idx >= 0) idx.toFloat() else 0f
    }

    var selectedKey by remember(currentKey, currentValue) {
        val initial = currentValue ?: currentKey?.let { prefs.getString(it, defaultVal) } ?: defaultVal
        mutableStateOf(initial)
    }

    var sliderVal by remember(currentKey, currentValue) {
        mutableFloatStateOf(keyToSliderVal(selectedKey))
    }

    val currentIdx = options.indexOfFirst { it.first == selectedKey }.let { if (it >= 0) it else 0 }

    val activeLabel = if (selectedKey.startsWith("custom_")) {
        val pct = selectedKey.removePrefix("custom_").toIntOrNull() ?: 50
        lsString(R.string.hap_prof_custom, pct)
    } else {
        when (options.getOrNull(currentIdx)?.first) {
            "off" -> lsString(R.string.hap_prof_off)
            "jumps_only" -> lsString(R.string.hap_prof_trans_only)
            "soft", "soft_low_freq" -> lsString(R.string.hap_prof_soft_full)
            "tactical" -> lsString(R.string.hap_prof_crisp_full)
            "heavy" -> lsString(R.string.hap_prof_heavy_full)
            else -> options.getOrNull(currentIdx)?.second ?: lsString(R.string.hap_prof_standard)
        }
    }

    fun applyKey(newKey: String) {
        selectedKey = newKey
        sliderVal = keyToSliderVal(newKey)
        onSelect(newKey)
        if (newKey != "off") {
            // Direct strong preview pulse (28ms..42ms with 220..255 amplitude) bypassing cooldown
            val duration = when (newKey) {
                "soft", "soft_low_freq" -> 28L
                "heavy" -> 42L
                else -> 35L
            }
            val amplitude = when (newKey) {
                "soft", "soft_low_freq" -> 220
                "heavy" -> 255
                else -> 240
            }
            LightspeedHapticEngine.vibrate(context, durationMs = duration, amplitude = amplitude)
            try {
                com.sbf.lightspeed.LightspeedCruiseOverlay.instance?.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                )
            } catch (_: Exception) {}
        }
    }

    val sliderKey = remember(title) { "haptic_domain_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_")}" }
    var isFlyoutOpen by remember { mutableStateOf(false) }
    var isTapToJumpEnabled by remember(sliderKey) {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.keySliderTapToJump(sliderKey), false))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.35f))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = LightspeedStyle.colors.textPrimary,
                    maxLines = 1
                )
                if (subtitle.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        lineHeight = 13.sp
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        onClick = {
                            LightspeedHapticEngine.tick(context)
                            isFlyoutOpen = true
                        },
                        onLongClick = {
                            LightspeedHapticEngine.heavyClick(context)
                            applyKey(defaultVal)
                        }
                    )
            ) {
                Text(
                    text = activeLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        val maxOptionIdx = (options.size - 1).coerceAtLeast(1)

        DragOnlySlider(
            value = sliderVal,
            onValueChange = { newVal ->
                sliderVal = newVal
                val snappedIdx = newVal.roundToInt().coerceIn(0, maxOptionIdx)
                val diffFromInt = kotlin.math.abs(newVal - snappedIdx)
                val newKey = if (diffFromInt < 0.08f) {
                    options[snappedIdx].first
                } else {
                    val pct = (newVal / maxOptionIdx.toFloat() * 100f).roundToInt().coerceIn(0, 100)
                    "custom_$pct"
                }
                if (newKey != selectedKey) {
                    selectedKey = newKey
                    // Strong preview tick pulse bypassing cooldown while dragging slider
                    LightspeedHapticEngine.vibrate(context, durationMs = 28L, amplitude = 220)
                }
            },
            onValueChangeFinished = {
                val snappedIdx = sliderVal.roundToInt().coerceIn(0, maxOptionIdx)
                val diffFromInt = kotlin.math.abs(sliderVal - snappedIdx)
                val finalKey = if (diffFromInt < 0.12f) {
                    sliderVal = snappedIdx.toFloat()
                    options[snappedIdx].first
                } else {
                    val pct = (sliderVal / maxOptionIdx.toFloat() * 100f).roundToInt().coerceIn(0, 100)
                    "custom_$pct"
                }
                selectedKey = finalKey
                applyKey(finalKey)
            },
            valueRange = 0f..maxOptionIdx.toFloat(),
            steps = (options.size - 2).coerceAtLeast(0),
            precisionStep = 0.05f, // Finger UP/DOWN allows 5% finer sub-step values
            tapToJump = isTapToJumpEnabled,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            options.forEachIndexed { idx, (key, _) ->
                val isSelected = (idx == currentIdx && !selectedKey.startsWith("custom_"))
                val shortLabel = when (key) {
                    "off" -> lsString(R.string.hap_prof_off)
                    "jumps_only" -> lsString(R.string.hap_prof_trans_short)
                    "soft", "soft_low_freq" -> lsString(R.string.hap_prof_soft)
                    "heavy" -> lsString(R.string.hap_prof_heavy)
                    else -> lsString(R.string.hap_prof_crisp)
                }
                Text(
                    text = shortLabel,
                    fontSize = 9.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else LightspeedStyle.colors.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.clickable {
                        applyKey(key)
                    }
                )
            }
        }
    }

    if (isFlyoutOpen) {
        val maxIdx = (options.size - 1).coerceAtLeast(1)
        val currentPct = if (selectedKey.startsWith("custom_")) {
            selectedKey.removePrefix("custom_")
        } else {
            val pct = (keyToSliderVal(selectedKey) / maxIdx.toFloat() * 100f).roundToInt().coerceIn(0, 100)
            "$pct"
        }
        val defaultPct = (keyToSliderVal(defaultVal) / maxIdx.toFloat() * 100f).roundToInt().coerceIn(0, 100).toString()
        SliderCalibrationFlyoutDialog(
            title = title,
            sliderKey = sliderKey,
            currentValueStr = currentPct,
            defaultValueStr = defaultPct,
            onValueTyped = { raw ->
                val trimmed = raw.trim().lowercase()
                val matchedOption = options.firstOrNull { it.first.lowercase() == trimmed }
                if (matchedOption != null) {
                    applyKey(matchedOption.first)
                } else {
                    raw.filter { it.isDigit() }.toIntOrNull()?.let { pct ->
                        applyKey("custom_${pct.coerceIn(0, 100)}")
                    }
                }
            },
            onResetToDefault = { applyKey(defaultVal) },
            onSelectProfile = { profileStr ->
                val matchedOption = options.firstOrNull { it.first.equals(profileStr.trim(), ignoreCase = true) }
                if (matchedOption != null) {
                    applyKey(matchedOption.first)
                } else {
                    profileStr.filter { it.isDigit() }.toIntOrNull()?.let { pct ->
                        applyKey("custom_${pct.coerceIn(0, 100)}")
                    }
                }
            },
            onDismiss = { isFlyoutOpen = false },
            prefs = prefs,
            context = context,
            isTapToJumpEnabled = isTapToJumpEnabled,
            onTapToJumpChanged = { enabled ->
                isTapToJumpEnabled = enabled
                prefs.edit().putBoolean(LightspeedPreferences.keySliderTapToJump(sliderKey), enabled).apply()
            }
        )
    }
}
