package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import com.sbf.lightspeed.system.safeReloadPreferences
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Security
import com.sbf.lightspeed.ui.theme.LightspeedStyle

@Composable
fun UnifyFlankActionsCard(
    isUnified: Boolean,
    onToggle: (Boolean) -> Unit,
    onInfoClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    DeckCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Link,
                contentDescription = null,
                tint = if (isUnified) MaterialTheme.colorScheme.primary else lsColors.textPrimary.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Unify Upper & Lower Actions",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    if (isUnified) "Single unified gesture set • Dual scrubbers active" else "Independent upper & lower gesture sets",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
            IconButton(
                onClick = onInfoClick,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    Icons.Default.Info,
                    contentDescription = "Info",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Switch(
                checked = isUnified,
                onCheckedChange = { onToggle(it) },
                colors = deckSwitchColors()
            )
        }
    }
}

@Composable
fun DeflectorMasterCard(
    flankName: String,
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
    excludedAppsPrefKey: String,
    context: Context? = null,
    prefs: SharedPreferences? = null,
    onRefreshNeeded: (() -> Unit)? = null
) {
    val lsColors = LightspeedStyle.colors
    DeckCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        tint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (isEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else lsColors.textPrimary.copy(alpha = 0.08f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isEnabled) Icons.Default.Shield else Icons.Default.Security,
                        contentDescription = null,
                        tint = if (isEnabled) MaterialTheme.colorScheme.primary else lsColors.textPrimary.copy(alpha = 0.5f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            flankName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            color = lsColors.textPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isEnabled) lsColors.accentOk.copy(alpha = 0.18f)
                            else lsColors.textPrimary.copy(alpha = 0.1f),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isEnabled) lsColors.accentOk.copy(alpha = 0.45f)
                                else lsColors.textPrimary.copy(alpha = 0.2f)
                            )
                        ) {
                            Text(
                                text = if (isEnabled) "ACTIVE" else "OFF",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isEnabled) lsColors.accentOk else lsColors.textPrimary.copy(alpha = 0.6f),
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        if (isEnabled) "Armed and responsive" else "Touch capture muted along edge",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
                Switch(
                    checked = isEnabled,
                    onCheckedChange = { onToggle(it) },
                    modifier = Modifier.height(24.dp),
                    colors = deckSwitchColors()
                )
            }

            if (context != null && prefs != null) {
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)
                SensorAppExclusionRow(
                    context = context,
                    prefs = prefs,
                    prefKey = excludedAppsPrefKey,
                    pickerTitle = "Disable $flankName in Apps",
                    subtitleEmpty = "Active in all apps (including Cybernetic Arm)",
                    onChanged = {
                        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
                        onRefreshNeeded?.invoke()
                    }
                )
                val restoreNativeBackKey = if (excludedAppsPrefKey == LightspeedPreferences.KEY_LEFT_DEFLECTOR_EXCLUDED_APPS) {
                    LightspeedPreferences.KEY_LEFT_DEFLECTOR_RESTORE_NATIVE_BACK
                } else {
                    LightspeedPreferences.KEY_RIGHT_DEFLECTOR_RESTORE_NATIVE_BACK
                }
                var restoreNativeBack by remember(restoreNativeBackKey) {
                    mutableStateOf(prefs.getBoolean(restoreNativeBackKey, true))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Restore native back in excluded apps",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = lsColors.textPrimary
                        )
                        Text(
                            text = if (restoreNativeBack) "Android edge back returns while excluded" else "Keep edge completely silent (ideal for games)",
                            fontSize = 9.5.sp,
                            color = lsColors.textSecondary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = restoreNativeBack,
                        onCheckedChange = { checked ->
                            restoreNativeBack = checked
                            prefs.edit().putBoolean(restoreNativeBackKey, checked).apply()
                            LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
                            onRefreshNeeded?.invoke()
                        },
                        modifier = Modifier.height(22.dp),
                        colors = deckSwitchColors()
                    )
                }
            }

            if (context != null && prefs != null) {
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)
                var landscapeMode by remember {
                    mutableStateOf(prefs.getString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) ?: LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM)
                }
                DisposableEffect(prefs) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
                        if (changedKey == null || changedKey == LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE) {
                            landscapeMode = prefs.getString(
                                LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE,
                                LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
                            ) ?: LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
                        }
                    }
                    prefs.registerOnSharedPreferenceChangeListener(listener)
                    onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.ScreenRotation, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                            Text(lsString(R.string.def_land_geo), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = lsColors.textPrimary)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val modes = listOf(
                            Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_AUTO, lsString(R.string.def_auto_scale)),
                            Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM, lsString(R.string.def_custom_scale)),
                            Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_FIXED, lsString(R.string.def_fixed_11))
                        )
                        modes.forEach { (modeKey, label) ->
                            val isSelected = landscapeMode == modeKey
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    landscapeMode = modeKey
                                    prefs.edit().putString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, modeKey).apply()
                                    safeReloadPreferences()
                                    onRefreshNeeded?.invoke()
                                },
                                label = {
                                    Text(
                                        label,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.weight(1f).height(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SensorAppExclusionRow(
    context: Context,
    prefs: SharedPreferences,
    prefKey: String,
    pickerTitle: String,
    subtitleEmpty: String,
    onChanged: () -> Unit = {}
) {
    val lsColors = LightspeedStyle.colors
    var showPicker by remember { mutableStateOf(false) }
    var excludedCount by remember(prefKey) {
        mutableIntStateOf((prefs.getStringSet(prefKey, emptySet()) ?: emptySet()).size)
    }

    if (showPicker) {
        ConsciousAirlockAppPickerDialog(
            context = context,
            prefs = prefs,
            onDismissRequest = { showPicker = false },
            prefKey = prefKey,
            title = pickerTitle,
            subtitleTemplate = { count ->
                if (count == 0) subtitleEmpty else "Disabled in $count ${if (count == 1) "app" else "apps"}"
            },
            loaderStyle = AppPickerLoaderStyle.RADAR_SCAN,
            onSelectionChanged = { next ->
                excludedCount = next.size
                onChanged()
            }
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f))
            .clickable {
                LightspeedHapticEngine.tick(context)
                showPicker = true
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = "Disable in Specific Apps",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textPrimary
            )
            Text(
                text = if (excludedCount == 0) subtitleEmpty else "Disabled in $excludedCount ${if (excludedCount == 1) "app" else "apps"}",
                fontSize = 10.sp,
                color = if (excludedCount > 0) MaterialTheme.colorScheme.primary else lsColors.textSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = if (excludedCount > 0) 0.22f else 0.12f),
            border = androidx.compose.foundation.BorderStroke(
                0.8.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = if (excludedCount > 0) 0.55f else 0.30f)
            )
        ) {
            Text(
                text = if (excludedCount > 0) "Edit ($excludedCount)" else "Select",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}


@Composable
fun DeflectorLandscapeGeometryCard(
    context: Context,
    prefs: SharedPreferences,
    onRefreshNeeded: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var landscapeMode by remember {
        mutableStateOf(prefs.getString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) ?: LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM)
    }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == null || changedKey == LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE) {
                landscapeMode = prefs.getString(
                    LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE,
                    LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
                ) ?: LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    DeckCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ScreenRotation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Landscape Deflector Geometry",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = lsColors.textPrimary
                    )
                    Text(
                        when (landscapeMode) {
                            LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM -> "Custom calibrated scale and offset applied in landscape"
                            LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_FIXED -> "Fixed 1:1 portrait dimensions without scaling"
                            else -> "Proportional aspect scaling (0.45× auto) to fit landscape screens"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
            }

            // Mode Selector Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val modes = listOf(
                    Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_AUTO, lsString(R.string.def_auto_scale)),
                    Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM, lsString(R.string.def_custom_scale)),
                    Pair(LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_FIXED, lsString(R.string.def_fixed_11))
                )
                modes.forEach { (modeKey, label) ->
                    val isSelected = landscapeMode == modeKey
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            landscapeMode = modeKey
                            prefs.edit().putString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, modeKey).apply()
                            safeReloadPreferences()
                            onRefreshNeeded()
                        },
                        label = {
                            Text(
                                label,
                                fontSize = 10.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (landscapeMode == LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM) {
                val isLandscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (isLandscape) lsString(R.string.def_cal_land) else lsString(R.string.def_cal_port),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (isLandscape) {
                                "Core Astrogation, Deflector & Cybernetic Trackpad geometry sliders below are currently calibrating your LANDSCAPE dimensions directly."
                            } else {
                                "Core Astrogation, Deflector & Cybernetic Trackpad geometry sliders below calibrate PORTRAIT dimensions. Rotate your device to Landscape to calibrate landscape dimensions directly."
                            },
                            fontSize = 11.sp,
                            color = lsColors.textPrimary.copy(alpha = 0.85f),
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            // Orientation Overlay Policy (Adaptive 360° vs Portrait Only)
            HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)
            var currentOrientationPolicy by remember {
                mutableStateOf(prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERLAY_POLICY, "adaptive") ?: "adaptive")
            }
            var isOrientationDropdownOpen by remember { mutableStateOf(false) }
            val orientationOptions = listOf(
                "adaptive" to lsString(R.string.def_rot_adapt),
                "portrait_only" to lsString(R.string.def_rot_port)
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "ORIENTATION OVERLAY POLICY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = lsString(R.string.def_rot_desc),
                    fontSize = 11.sp,
                    color = lsColors.textSecondary.copy(alpha = 0.8f),
                    lineHeight = 14.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box {
                    OutlinedButton(
                        onClick = { isOrientationDropdownOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = orientationOptions.firstOrNull { it.first == currentOrientationPolicy }?.second ?: lsString(R.string.def_rot_adapt_short),
                                color = lsColors.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    DeckThemedDropdownMenu(
                        expanded = isOrientationDropdownOpen,
                        onDismissRequest = { isOrientationDropdownOpen = false }
                    ) {
                        orientationOptions.forEach { (key, label) ->
                            DropdownMenuItem(
                                modifier = Modifier.heightIn(min = 48.dp),
                                text = { Text(label) },
                                onClick = {
                                    isOrientationDropdownOpen = false
                                    currentOrientationPolicy = key
                                    prefs.edit().putString(LightspeedPreferences.KEY_ORIENTATION_OVERLAY_POLICY, key).apply()
                                    safeReloadPreferences()
                                    com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.resyncGeometryAndVisibility()
                                    onRefreshNeeded()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}




