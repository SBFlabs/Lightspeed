package com.sbf.lightspeed.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalDistribute
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.ui.graphics.vector.ImageVector
import com.sbf.lightspeed.R
import com.sbf.lightspeed.search.OverscrollSlot
import com.sbf.lightspeed.search.SearchSlotConfig
import com.sbf.lightspeed.system.lsString

enum class GuidebookCategory(
    val id: String,
    @StringRes val labelRes: Int
) {
    LAUNCH("launch", R.string.gb_ch_launch),
    GESTURES("gestures", R.string.gb_ch_gestures),
    DECKS("decks", R.string.gb_ch_decks),
    SYSTEM("system", R.string.gb_ch_system);

    fun nextChapter(): GuidebookCategory? {
        val all = entries
        val idx = all.indexOf(this)
        return all.getOrNull(idx + 1)
    }
}

enum class GuidebookDifficulty(
    @StringRes val labelRes: Int
) {
    BASICS(R.string.gb_diff_basics),
    INTERMEDIATE(R.string.gb_diff_intermediate),
    MASTER(R.string.gb_diff_master)
}

enum class GuidebookNoteTone {
    AMBER,
    DANGER
}

enum class GuidebookSpecialLaunch {
    CATEGORY_CRUISE_FIRST_PINNED,
    COCKPIT_HANGAR,
    APP_PICKER_AZ_RAIL
}

data class GuidebookAction(
    @StringRes val labelRes: Int,
    val tabIndex: Int = -1,
    val sectionKey: String = "",
    val launchActionToken: String? = null,
    val specialLaunch: GuidebookSpecialLaunch? = null,
    val dismissCentralCommandOnLaunch: Boolean = false
)

data class GuidebookEntry(
    val id: String,
    val category: GuidebookCategory,
    val difficulty: GuidebookDifficulty,
    @StringRes val vesselTitleRes: Int,
    @StringRes val androidTitleRes: Int,
    val icon: ImageVector,
    @StringRes val vesselLoreRes: Int,
    @StringRes val androidUtilityRes: Int,
    val actions: List<GuidebookAction> = emptyList(),
    @StringRes val badgeRes: Int? = null,
    val dynamicOverscrollTarget: OverscrollSlot? = null,
    @StringRes val noteRes: Int? = null,
    val noteTone: GuidebookNoteTone = GuidebookNoteTone.AMBER
)

/**
 * In-memory Guidebook session state:
 * - Remembers exact Chapter + Page index across sheet closes and external overlay tests.
 * - Tracks one-shot auto-return back to the Guidebook when testing live overlays/pickers.
 */
object GuidebookSessionMemory {
    @Volatile var lastCategory: GuidebookCategory = GuidebookCategory.LAUNCH
    @Volatile var lastPageIndex: Int = 0
    @Volatile var returnToGuidebookOnNextDismiss: Boolean = false
    @Volatile var openGuidebookOnNextLaunch: Boolean = false

    fun consumeOpenOnLaunch(): Boolean {
        val shouldOpen = openGuidebookOnNextLaunch
        openGuidebookOnNextLaunch = false
        return shouldOpen
    }

    fun consumeExternalReturnAndReopen(context: Context?) {
        if (!returnToGuidebookOnNextDismiss) return
        returnToGuidebookOnNextDismiss = false
        val ctx = context ?: return
        openGuidebookOnNextLaunch = true
        if (CentralCommandOverlayHost.isShowing()) {
            CentralCommandTabNavigator.triggerOpenGuidebook()
        } else {
            CentralCommandActivity.launch(ctx)
        }
    }
}

internal fun resolveDynamicOverscrollHint(context: Context, target: OverscrollSlot): String {
    val top = SearchSlotConfig.top(context)
    val bottom = SearchSlotConfig.bottom(context)
    val edgeText = when {
        top == target && bottom == target -> lsString(R.string.gb_overscroll_both)
        top == target -> lsString(R.string.gb_overscroll_top)
        bottom == target -> lsString(R.string.gb_overscroll_bottom)
        else -> lsString(R.string.gb_overscroll_unassigned)
    }
    return when (target) {
        OverscrollSlot.SearchHub -> lsString(R.string.gb_overscroll_hint_hub, edgeText)
        OverscrollSlot.CentralCommand -> lsString(R.string.gb_overscroll_hint_cc, edgeText)
        is OverscrollSlot.ExternalApp -> edgeText
    }
}

val GUIDEBOOK_ENTRIES: List<GuidebookEntry> = listOf(
    // ================= CHAPTER 1: LAUNCH =================
    GuidebookEntry(
        id = "category_cruise",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_cruise_vt,
        androidTitleRes = R.string.gb_cruise_at,
        icon = Icons.Default.SwapVert,
        vesselLoreRes = R.string.gb_cruise_basic_vl,
        androidUtilityRes = R.string.gb_cruise_basic_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                specialLaunch = GuidebookSpecialLaunch.CATEGORY_CRUISE_FIRST_PINNED,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "search_hub",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_search_hub_vt,
        androidTitleRes = R.string.gb_search_hub_at,
        icon = Icons.Default.Search,
        vesselLoreRes = R.string.gb_search_hub_vl,
        androidUtilityRes = R.string.gb_search_hub_au,
        dynamicOverscrollTarget = OverscrollSlot.SearchHub,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                launchActionToken = "system:search_hub",
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "cockpit_hangar",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_cockpit_vt,
        androidTitleRes = R.string.gb_cockpit_at,
        icon = Icons.Default.Explore,
        vesselLoreRes = R.string.gb_cockpit_vl,
        androidUtilityRes = R.string.gb_cockpit_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                specialLaunch = GuidebookSpecialLaunch.COCKPIT_HANGAR,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "cruise_pin_widgets",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_cruise_pin_vt,
        androidTitleRes = R.string.gb_cruise_pin_at,
        icon = Icons.Default.PushPin,
        vesselLoreRes = R.string.gb_cruise_pin_vl,
        androidUtilityRes = R.string.gb_cruise_pin_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                specialLaunch = GuidebookSpecialLaunch.CATEGORY_CRUISE_FIRST_PINNED,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "morphing_index",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_index_rail_vt,
        androidTitleRes = R.string.gb_index_rail_at,
        icon = Icons.Default.SortByAlpha,
        vesselLoreRes = R.string.gb_index_rail_vl,
        androidUtilityRes = R.string.gb_index_rail_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_act_picker,
                specialLaunch = GuidebookSpecialLaunch.APP_PICKER_AZ_RAIL,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "cruise_edit_panel",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_cruise_edit_vt,
        androidTitleRes = R.string.gb_cruise_edit_at,
        icon = Icons.Default.Edit,
        vesselLoreRes = R.string.gb_cruise_edit_vl,
        androidUtilityRes = R.string.gb_cruise_edit_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_act_cruise,
                specialLaunch = GuidebookSpecialLaunch.CATEGORY_CRUISE_FIRST_PINNED,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "cockpit_hangar_tuning",
        category = GuidebookCategory.LAUNCH,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_hangar_tune_vt,
        androidTitleRes = R.string.gb_hangar_tune_at,
        icon = Icons.Default.Tune,
        vesselLoreRes = R.string.gb_hangar_tune_vl,
        androidUtilityRes = R.string.gb_hangar_tune_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_act_hangar,
                specialLaunch = GuidebookSpecialLaunch.COCKPIT_HANGAR,
                dismissCentralCommandOnLaunch = true
            )
        )
    ),

    // ================= CHAPTER 2: GESTURES =================
    GuidebookEntry(
        id = "deflectors",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_deflectors_vt,
        androidTitleRes = R.string.gb_deflectors_at,
        icon = Icons.Default.SwapHoriz,
        vesselLoreRes = R.string.gb_deflectors_vl,
        androidUtilityRes = R.string.gb_deflectors_au,
        dynamicOverscrollTarget = OverscrollSlot.CentralCommand,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_left, tabIndex = 0, sectionKey = "deflector_unified_gestures"),
            GuidebookAction(labelRes = R.string.gb_act_right, tabIndex = 2, sectionKey = "deflector_unified_gestures")
        )
    ),
    GuidebookEntry(
        id = "canopy",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_canopy_vt,
        androidTitleRes = R.string.gb_canopy_at,
        icon = Icons.Default.TouchApp,
        vesselLoreRes = R.string.gb_canopy_vl,
        androidUtilityRes = R.string.gb_canopy_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_top, tabIndex = 1, sectionKey = "sensor_top"),
            GuidebookAction(labelRes = R.string.gb_act_bottom, tabIndex = 1, sectionKey = "sensor_bottom")
        )
    ),
    GuidebookEntry(
        id = "hardware_keys",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_hwkeys_vt,
        androidTitleRes = R.string.gb_hwkeys_at,
        icon = Icons.Default.Tune,
        vesselLoreRes = R.string.gb_hwkeys_vl,
        androidUtilityRes = R.string.gb_hwkeys_au,
        noteRes = R.string.gb_hwkeys_note,
        noteTone = GuidebookNoteTone.AMBER,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_keys, tabIndex = 1, sectionKey = "volumekeys"),
            GuidebookAction(labelRes = R.string.gb_act_backtap, tabIndex = 1, sectionKey = "backtap")
        )
    ),
    GuidebookEntry(
        id = "the_rope",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_rope_vt,
        androidTitleRes = R.string.gb_rope_at,
        icon = Icons.Default.Link,
        vesselLoreRes = R.string.gb_rope_vl,
        androidUtilityRes = R.string.gb_rope_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_left, tabIndex = 0, sectionKey = "deflector_ropes"),
            GuidebookAction(labelRes = R.string.gb_act_right, tabIndex = 2, sectionKey = "deflector_ropes")
        )
    ),
    GuidebookEntry(
        id = "deflector_unify_split",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_def_split_vt,
        androidTitleRes = R.string.gb_def_split_at,
        icon = Icons.Default.ViewColumn,
        vesselLoreRes = R.string.gb_def_split_vl,
        androidUtilityRes = R.string.gb_def_split_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_left, tabIndex = 0, sectionKey = "deflector_unified_gestures"),
            GuidebookAction(labelRes = R.string.gb_act_right, tabIndex = 2, sectionKey = "deflector_unified_gestures")
        )
    ),
    GuidebookEntry(
        id = "gesture_scrubbers",
        category = GuidebookCategory.GESTURES,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_scrubbers_vt,
        androidTitleRes = R.string.gb_scrubbers_at,
        icon = Icons.Default.Tune,
        vesselLoreRes = R.string.gb_scrubbers_vl,
        androidUtilityRes = R.string.gb_scrubbers_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_left, tabIndex = 0, sectionKey = "deflector_scrubbers"),
            GuidebookAction(labelRes = R.string.gb_act_right, tabIndex = 2, sectionKey = "deflector_scrubbers")
        )
    ),

    // ================= CHAPTER 3: DECKS =================
    GuidebookEntry(
        id = "sonic_deck",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_sonic_vt,
        androidTitleRes = R.string.gb_sonic_at,
        icon = Icons.Default.GraphicEq,
        vesselLoreRes = R.string.gb_sonic_vl,
        androidUtilityRes = R.string.gb_sonic_au,
        noteRes = R.string.gb_sonic_ram_note,
        noteTone = GuidebookNoteTone.DANGER,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                launchActionToken = "system:sonic_deck",
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "vista_deck",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_vista_vt,
        androidTitleRes = R.string.gb_vista_at,
        icon = Icons.Default.DisplaySettings,
        vesselLoreRes = R.string.gb_vista_vl,
        androidUtilityRes = R.string.gb_vista_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                launchActionToken = "system:vista_deck",
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "astrogation_airlock",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_airlock_vt,
        androidTitleRes = R.string.gb_airlock_at,
        icon = Icons.Default.SelfImprovement,
        vesselLoreRes = R.string.gb_airlock_vl,
        androidUtilityRes = R.string.gb_airlock_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "astrogation_airlock")
        )
    ),
    GuidebookEntry(
        id = "app_touch_lock",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_touch_lock_vt,
        androidTitleRes = R.string.gb_touch_lock_at,
        icon = Icons.Default.Lock,
        vesselLoreRes = R.string.gb_touch_lock_vl,
        androidUtilityRes = R.string.gb_touch_lock_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                launchActionToken = "system:touch_lock",
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "refueling_bay",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_refuel_vt,
        androidTitleRes = R.string.gb_refuel_at,
        icon = Icons.Default.BatteryChargingFull,
        vesselLoreRes = R.string.gb_refuel_vl,
        androidUtilityRes = R.string.gb_refuel_au,
        noteRes = R.string.gb_refuel_note,
        noteTone = GuidebookNoteTone.AMBER,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "refueling")
        )
    ),
    GuidebookEntry(
        id = "notch_beacon",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_beacon_vt,
        androidTitleRes = R.string.gb_beacon_at,
        icon = Icons.Default.Sensors,
        vesselLoreRes = R.string.gb_beacon_vl,
        androidUtilityRes = R.string.gb_beacon_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "telemetry")
        )
    ),
    GuidebookEntry(
        id = "synthetic_gravity",
        category = GuidebookCategory.DECKS,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_gravity_vt,
        androidTitleRes = R.string.gb_gravity_at,
        icon = Icons.Default.Rotate90DegreesCw,
        vesselLoreRes = R.string.gb_gravity_vl,
        androidUtilityRes = R.string.gb_gravity_au,
        noteRes = R.string.gb_gravity_note,
        noteTone = GuidebookNoteTone.AMBER,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "gravity")
        )
    ),

    // ================= CHAPTER 4: SYSTEM =================
    GuidebookEntry(
        id = "battery_exemptions",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_bat_exempt_vt,
        androidTitleRes = R.string.gb_bat_exempt_at,
        icon = Icons.Default.BatterySaver,
        vesselLoreRes = R.string.gb_bat_exempt_vl,
        androidUtilityRes = R.string.gb_bat_exempt_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_battery, launchActionToken = "system:battery_exemption")
        )
    ),
    GuidebookEntry(
        id = "watchdogs_battery",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_watchdogs_vt,
        androidTitleRes = R.string.gb_watchdogs_at,
        icon = Icons.Default.Shield,
        vesselLoreRes = R.string.gb_watchdogs_vl,
        androidUtilityRes = R.string.gb_watchdogs_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_act_core, launchActionToken = "system:core_watchdog"),
            GuidebookAction(labelRes = R.string.gb_act_perimeter, launchActionToken = "system:perimeter_watchdog")
        )
    ),
    GuidebookEntry(
        id = "shizuku_jettison",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.BASICS,
        vesselTitleRes = R.string.gb_jettison_vt,
        androidTitleRes = R.string.gb_jettison_at,
        icon = Icons.Default.Close,
        vesselLoreRes = R.string.gb_jettison_vl,
        androidUtilityRes = R.string.gb_jettison_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 2, sectionKey = "close_app_binding")
        ),
        badgeRes = R.string.gb_inward_hold_clear
    ),
    GuidebookEntry(
        id = "vault",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.INTERMEDIATE,
        vesselTitleRes = R.string.gb_vault_vt,
        androidTitleRes = R.string.gb_vault_at,
        icon = Icons.Default.Storage,
        vesselLoreRes = R.string.gb_vault_vl,
        androidUtilityRes = R.string.gb_vault_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "backup")
        )
    ),
    GuidebookEntry(
        id = "culprit_hunter",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_culprit_vt,
        androidTitleRes = R.string.gb_culprit_at,
        icon = Icons.Default.Radar,
        vesselLoreRes = R.string.gb_culprit_vl,
        androidUtilityRes = R.string.gb_culprit_au,
        actions = listOf(
            GuidebookAction(
                labelRes = R.string.gb_btn_launch,
                launchActionToken = "system:culprit_hunter",
                dismissCentralCommandOnLaunch = true
            )
        )
    ),
    GuidebookEntry(
        id = "system_overrides",
        category = GuidebookCategory.SYSTEM,
        difficulty = GuidebookDifficulty.MASTER,
        vesselTitleRes = R.string.gb_overrides_vt,
        androidTitleRes = R.string.gb_overrides_at,
        icon = Icons.Default.VerticalDistribute,
        vesselLoreRes = R.string.gb_overrides_vl,
        androidUtilityRes = R.string.gb_overrides_au,
        actions = listOf(
            GuidebookAction(labelRes = R.string.gb_jump, tabIndex = 1, sectionKey = "system_overrides")
        )
    )
)
