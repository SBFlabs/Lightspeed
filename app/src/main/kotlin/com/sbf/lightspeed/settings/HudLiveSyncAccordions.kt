package com.sbf.lightspeed.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.CockpitGearRepository
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SyncGroupId
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.VaultSlice
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic.SyncCategory
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic.SyncScope
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic.SyncTriggerConfig
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Clean collapsible sub-accordions for Granular Multi-Device Live Sync.
 * Each sub-accordion displays a compact ON count badge when collapsed so the user can
 * inspect active phone/tablet sync slices at a glance without scrolling a wall of switches.
 */
@Composable
internal fun SafSyncGranularAccordionsBlock(
    scopeState: SyncScope,
    triggerConfig: SyncTriggerConfig,
    enabledSlices: Set<String>,
    gearSetIds: List<String>,
    onToggleCategory: (SyncCategory, Boolean) -> Unit,
    onUpdateTriggers: ((SyncTriggerConfig) -> SyncTriggerConfig) -> Unit,
    onToggleSlice: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val prefs = remember { context.defaultPrefs() }

    val hasAnyEnabled = scopeState.notes || scopeState.actions || scopeState.screenTime || enabledSlices.isNotEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 0. Sync Triggers (Fleet-synced automatic trigger toggles)
        SyncSubAccordion(
            groupId = SyncGroupId.SYNC_TRIGGERS,
            title = lsString(R.string.saf_sync_group_triggers),
            onCount = triggerConfig.enabledCount,
            totalCount = 4,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_trig_app_open),
                subtitle = lsString(R.string.saf_sync_trig_app_open_sub),
                checked = triggerConfig.appOpen,
                onCheckedChange = { enabled -> onUpdateTriggers { it.copy(appOpen = enabled) } }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_trig_screen_unlock),
                subtitle = lsString(R.string.saf_sync_trig_screen_unlock_sub),
                checked = triggerConfig.screenUnlock,
                onCheckedChange = { enabled -> onUpdateTriggers { it.copy(screenUnlock = enabled) } }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_trig_on_edit),
                subtitle = lsString(R.string.saf_sync_trig_on_edit_sub),
                checked = triggerConfig.onEdit,
                onCheckedChange = { enabled -> onUpdateTriggers { it.copy(onEdit = enabled) } }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_trig_folder_watcher),
                subtitle = lsString(R.string.saf_sync_trig_folder_watcher_sub),
                checked = triggerConfig.folderWatcher,
                onCheckedChange = { enabled -> onUpdateTriggers { it.copy(folderWatcher = enabled) } }
            )
            Text(
                text = lsString(R.string.saf_sync_trig_fleet_note),
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        // 1. Notes & Actions
        val notesActionsOn = (if (scopeState.notes) 1 else 0) + (if (scopeState.actions) 1 else 0)
        SyncSubAccordion(
            groupId = SyncGroupId.NOTES_AND_ACTIONS,
            title = lsString(R.string.saf_sync_group_notes_actions),
            onCount = notesActionsOn,
            totalCount = 2,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_cat_notes),
                subtitle = null,
                checked = scopeState.notes,
                onCheckedChange = { onToggleCategory(SyncCategory.NOTES, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_cat_actions),
                subtitle = null,
                checked = scopeState.actions,
                onCheckedChange = { onToggleCategory(SyncCategory.ACTIONS, it) }
            )
        }

        // 2. Astrogation Airlock & Screen Time
        val airlockOn = (if (VaultSlice.AIRLOCK_RULES.id in enabledSlices) 1 else 0) +
            (if (scopeState.screenTime) 1 else 0)
        SyncSubAccordion(
            groupId = SyncGroupId.AIRLOCK_AND_SCREENTIME,
            title = lsString(R.string.saf_sync_group_airlock_screentime),
            onCount = airlockOn,
            totalCount = 2,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_airlock_rules),
                subtitle = lsString(R.string.saf_sync_slice_airlock_rules_sub),
                checked = VaultSlice.AIRLOCK_RULES.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.AIRLOCK_RULES.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_cat_screentime),
                subtitle = lsString(R.string.saf_sync_slice_screentime_sub),
                checked = scopeState.screenTime,
                onCheckedChange = { onToggleCategory(SyncCategory.SCREEN_TIME, it) }
            )
        }

        // 3. Search Hub
        val searchSlices = listOf(
            VaultSlice.SEARCH_CUSTOM_ENGINES,
            VaultSlice.SEARCH_ENABLED_ENGINES,
            VaultSlice.SEARCH_SECONDARY_CALENDAR
        )
        SyncSubAccordion(
            groupId = SyncGroupId.SEARCH_HUB,
            title = lsString(R.string.saf_sync_group_search_hub),
            onCount = searchSlices.count { it.id in enabledSlices },
            totalCount = searchSlices.size,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_search_custom_engines),
                subtitle = null,
                checked = VaultSlice.SEARCH_CUSTOM_ENGINES.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.SEARCH_CUSTOM_ENGINES.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_search_enabled_engines),
                subtitle = null,
                checked = VaultSlice.SEARCH_ENABLED_ENGINES.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.SEARCH_ENABLED_ENGINES.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_search_secondary_calendar),
                subtitle = null,
                checked = VaultSlice.SEARCH_SECONDARY_CALENDAR.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.SEARCH_SECONDARY_CALENDAR.id, it) }
            )
        }

        // 4. Category Cruise
        val cruiseSlices = listOf(
            VaultSlice.CRUISE_CATEGORY_ARRANGEMENT,
            VaultSlice.CRUISE_APP_CATEGORIZATIONS,
            VaultSlice.CRUISE_HUD_WIDGETS
        )
        SyncSubAccordion(
            groupId = SyncGroupId.CATEGORY_CRUISE,
            title = lsString(R.string.saf_sync_group_category_cruise),
            onCount = cruiseSlices.count { it.id in enabledSlices },
            totalCount = cruiseSlices.size,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_cruise_arrangement),
                subtitle = null,
                checked = VaultSlice.CRUISE_CATEGORY_ARRANGEMENT.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CRUISE_CATEGORY_ARRANGEMENT.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_cruise_app_cats),
                subtitle = null,
                checked = VaultSlice.CRUISE_APP_CATEGORIZATIONS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CRUISE_APP_CATEGORIZATIONS.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_cruise_hud_widgets),
                subtitle = lsString(R.string.saf_sync_slice_cruise_hud_widgets_sub),
                checked = VaultSlice.CRUISE_HUD_WIDGETS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CRUISE_HUD_WIDGETS.id, it) }
            )
        }

        // 5. Cockpit Gear Sets (Per-Gear-Set toggles + Gear Set settings)
        val gearSetSliceIds = gearSetIds.map { SafSyncGranularVaultLogic.gearSetSliceId(it) }
        val cockpitOn = gearSetSliceIds.count { it in enabledSlices } +
            (if (VaultSlice.COCKPIT_GEAR_SETTINGS.id in enabledSlices) 1 else 0)
        SyncSubAccordion(
            groupId = SyncGroupId.COCKPIT_GEARS,
            title = lsString(R.string.saf_sync_group_cockpit_gears),
            onCount = cockpitOn,
            totalCount = gearSetSliceIds.size + 1,
            prefs = prefs
        ) {
            for (setId in gearSetIds) {
                val sliceId = SafSyncGranularVaultLogic.gearSetSliceId(setId)
                val setName = remember(setId) { CockpitGearRepository.getGearSetNameById(context, setId) }
                GranularSliceToggleRow(
                    title = setName,
                    subtitle = lsString(R.string.saf_sync_slice_gear_set_preserve_sub),
                    checked = sliceId in enabledSlices,
                    onCheckedChange = { onToggleSlice(sliceId, it) }
                )
            }
            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.08f),
                thickness = 0.5.dp,
                modifier = Modifier.padding(vertical = 2.dp)
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_cockpit_settings),
                subtitle = null,
                checked = VaultSlice.COCKPIT_GEAR_SETTINGS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.COCKPIT_GEAR_SETTINGS.id, it) }
            )
        }

        // 6. Central Command (Edge & sensor surfaces + Controls & systems)
        val ccSlices = VaultSlice.forGroup(SyncGroupId.CENTRAL_COMMAND)
        SyncSubAccordion(
            groupId = SyncGroupId.CENTRAL_COMMAND,
            title = lsString(R.string.saf_sync_group_central_command),
            onCount = ccSlices.count { it.id in enabledSlices },
            totalCount = ccSlices.size,
            prefs = prefs
        ) {
            SyncSubgroupHeader(title = lsString(R.string.saf_sync_cc_section_surfaces))
            SurfaceSplitSyncRow(
                surfaceTitle = lsString(R.string.saf_sync_cc_left_deflector),
                actionsSlice = VaultSlice.CC_LEFT_DEFLECTOR_ACTIONS,
                geometrySlice = VaultSlice.CC_LEFT_DEFLECTOR_GEOMETRY,
                enabledSlices = enabledSlices,
                onToggleSlice = onToggleSlice
            )
            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.06f),
                thickness = 0.5.dp
            )
            SurfaceSplitSyncRow(
                surfaceTitle = lsString(R.string.saf_sync_cc_right_deflector),
                actionsSlice = VaultSlice.CC_RIGHT_DEFLECTOR_ACTIONS,
                geometrySlice = VaultSlice.CC_RIGHT_DEFLECTOR_GEOMETRY,
                enabledSlices = enabledSlices,
                onToggleSlice = onToggleSlice
            )
            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.06f),
                thickness = 0.5.dp
            )
            SurfaceSplitSyncRow(
                surfaceTitle = lsString(R.string.saf_sync_cc_statusbar_sensor),
                actionsSlice = VaultSlice.CC_STATUSBAR_ACTIONS,
                geometrySlice = VaultSlice.CC_STATUSBAR_GEOMETRY,
                enabledSlices = enabledSlices,
                onToggleSlice = onToggleSlice
            )
            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.06f),
                thickness = 0.5.dp
            )
            SurfaceSplitSyncRow(
                surfaceTitle = lsString(R.string.saf_sync_cc_bottom_sensor),
                actionsSlice = VaultSlice.CC_BOTTOM_SENSOR_ACTIONS,
                geometrySlice = VaultSlice.CC_BOTTOM_SENSOR_GEOMETRY,
                enabledSlices = enabledSlices,
                onToggleSlice = onToggleSlice
            )

            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.10f),
                thickness = 0.6.dp,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
            )
            SyncSubgroupHeader(title = lsString(R.string.saf_sync_cc_section_systems))
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_volume_key_matrix),
                subtitle = null,
                checked = VaultSlice.CC_VOLUME_KEY_MATRIX.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_VOLUME_KEY_MATRIX.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_back_tap),
                subtitle = null,
                checked = VaultSlice.CC_BACK_TAP.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_BACK_TAP.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.lab_3f_title),
                subtitle = null,
                checked = VaultSlice.CC_THREE_FINGER_GESTURES.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_THREE_FINGER_GESTURES.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_synthetic_gravity),
                subtitle = null,
                checked = VaultSlice.CC_SYNTHETIC_GRAVITY.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_SYNTHETIC_GRAVITY.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_horizon_rail),
                subtitle = null,
                checked = VaultSlice.CC_INFO_BEACONS_HORIZON_RAIL.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_INFO_BEACONS_HORIZON_RAIL.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_tactile_haptics),
                subtitle = null,
                checked = VaultSlice.CC_TACTILE_HAPTICS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_TACTILE_HAPTICS.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_themes_prism),
                subtitle = null,
                checked = VaultSlice.CC_THEMES_PRISM.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_THEMES_PRISM.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_my_lists),
                subtitle = null,
                checked = VaultSlice.CC_MY_LISTS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_MY_LISTS.id, it) }
            )
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_trackpad_macros),
                subtitle = null,
                checked = VaultSlice.CC_TRACKPAD_MACROS.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.CC_TRACKPAD_MACROS.id, it) }
            )
        }

        // 7. Sonic Deck (Voice Booster & Background Muffler profiles only)
        val sonicOn = if (VaultSlice.SONIC_VOICE_MUFFLER.id in enabledSlices) 1 else 0
        SyncSubAccordion(
            groupId = SyncGroupId.SONIC_DECK,
            title = lsString(R.string.saf_sync_group_sonic_deck),
            onCount = sonicOn,
            totalCount = 1,
            prefs = prefs
        ) {
            GranularSliceToggleRow(
                title = lsString(R.string.saf_sync_slice_sonic_voice_muffler),
                subtitle = lsString(R.string.saf_sync_slice_sonic_voice_muffler_sub),
                checked = VaultSlice.SONIC_VOICE_MUFFLER.id in enabledSlices,
                onCheckedChange = { onToggleSlice(VaultSlice.SONIC_VOICE_MUFFLER.id, it) }
            )
        }

        if (!hasAnyEnabled) {
            Text(
                text = lsString(R.string.saf_sync_none_selected_hint),
                fontSize = 11.sp,
                color = lsColors.accentWarn
            )
        }
    }
}

@Composable
private fun SyncSubAccordion(
    groupId: SyncGroupId,
    title: String,
    onCount: Int,
    totalCount: Int,
    prefs: android.content.SharedPreferences,
    content: @Composable () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val prefKey = LightspeedPreferences.KEY_SAF_SYNC_GROUP_EXPANDED_PREFIX + groupId.name.lowercase()
    var isExpanded by remember(prefKey) {
        mutableStateOf(prefs.getBoolean(prefKey, false))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f))
            .border(
                width = 0.6.dp,
                color = if (onCount > 0) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                } else {
                    lsColors.textPrimary.copy(alpha = 0.09f)
                },
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val next = !isExpanded
                    isExpanded = next
                    prefs.edit().putBoolean(prefKey, next).apply()
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (onCount > 0) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            lsColors.textPrimary.copy(alpha = 0.07f)
                        }
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = lsString(R.string.saf_sync_group_count_badge, onCount, totalCount),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (onCount > 0) MaterialTheme.colorScheme.primary else lsColors.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = lsColors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SyncSubgroupHeader(title: String) {
    val lsColors = LightspeedStyle.colors
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = lsColors.textSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
    )
}

@Composable
private fun SurfaceSplitSyncRow(
    surfaceTitle: String,
    actionsSlice: VaultSlice,
    geometrySlice: VaultSlice,
    enabledSlices: Set<String>,
    onToggleSlice: (String, Boolean) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val actionsOn = actionsSlice.id in enabledSlices
    val geometryOn = geometrySlice.id in enabledSlices
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = surfaceTitle,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = lsColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SurfaceSliceTogglePill(
                label = lsString(R.string.saf_sync_cc_actions_only),
                checked = actionsOn,
                onToggle = { onToggleSlice(actionsSlice.id, !actionsOn) },
                modifier = Modifier.weight(1f)
            )
            SurfaceSliceTogglePill(
                label = lsString(R.string.saf_sync_cc_geometry_style),
                checked = geometryOn,
                onToggle = { onToggleSlice(geometrySlice.id, !geometryOn) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SurfaceSliceTogglePill(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(
                if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                else lsColors.textPrimary.copy(alpha = 0.045f)
            )
            .border(
                width = if (checked) 0.9.dp else 0.6.dp,
                color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else lsColors.textPrimary.copy(alpha = 0.12f),
                shape = shape
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
            color = if (checked) MaterialTheme.colorScheme.primary else lsColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GranularSliceToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = lsColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                    lineHeight = 14.sp
                )
            }
        }
        DeckSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
