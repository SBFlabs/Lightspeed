package com.sbf.lightspeed.system.sync

import com.sbf.lightspeed.system.ConfigVaultDomainClassifier.VaultSyncDomain
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-JVM Granular Multi-Device Live Sync slice catalog, key router, sanitizer,
 * canonical hash generator, and idempotent per-slice merge planner.
 *
 * Replaces the all-or-nothing `config_vault.json` sync with modular per-slice JSON files
 * inside `LightspeedSync/` so phones and tablets can sync independent slices without
 * clobbering each other or overwriting device-local geometry/hardware/license/URI state.
 */
object SafSyncGranularVaultLogic {

    const val SLICE_SCHEMA_VERSION = 1
    const val VAULT_SLICE_FILE_PREFIX = "vault_"
    const val GEAR_SET_SLICE_ID_PREFIX = "gear_set_"
    private const val GEAR_SET_FILE_PREFIX = "vault_gear_set_"

    enum class SyncGroupId {
        SYNC_TRIGGERS,
        NOTES_AND_ACTIONS,
        AIRLOCK_AND_SCREENTIME,
        SEARCH_HUB,
        CATEGORY_CRUISE,
        COCKPIT_GEARS,
        CENTRAL_COMMAND,
        SONIC_DECK
    }

    enum class VaultSlice(
        val id: String,
        val group: SyncGroupId,
        val fileName: String,
        val hotReloadDomain: VaultSyncDomain
    ) {
        // Astrogation Airlock & Screen Time
        AIRLOCK_RULES(
            id = "airlock_rules",
            group = SyncGroupId.AIRLOCK_AND_SCREENTIME,
            fileName = "vault_airlock_rules.json",
            hotReloadDomain = VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS
        ),

        // Search Hub
        SEARCH_CUSTOM_ENGINES(
            id = "search_custom_engines",
            group = SyncGroupId.SEARCH_HUB,
            fileName = "vault_search_custom_engines.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        SEARCH_ENABLED_ENGINES(
            id = "search_enabled_engines",
            group = SyncGroupId.SEARCH_HUB,
            fileName = "vault_search_enabled_engines.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        SEARCH_SECONDARY_CALENDAR(
            id = "search_secondary_calendar",
            group = SyncGroupId.SEARCH_HUB,
            fileName = "vault_search_secondary_calendar.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),

        // Category Cruise
        CRUISE_CATEGORY_ARRANGEMENT(
            id = "cruise_arrangement",
            group = SyncGroupId.CATEGORY_CRUISE,
            fileName = "vault_cruise_arrangement.json",
            hotReloadDomain = VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS
        ),
        CRUISE_APP_CATEGORIZATIONS(
            id = "cruise_app_categorizations",
            group = SyncGroupId.CATEGORY_CRUISE,
            fileName = "vault_cruise_app_categorizations.json",
            hotReloadDomain = VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS
        ),
        CRUISE_HUD_WIDGETS(
            id = "cruise_hud_widgets",
            group = SyncGroupId.CATEGORY_CRUISE,
            fileName = "vault_cruise_hud_widgets.json",
            hotReloadDomain = VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS
        ),

        // Cockpit Gear Sets (static settings slice; per-gear-set slices are dynamic `gear_set_<id>`)
        COCKPIT_GEAR_SETTINGS(
            id = "cockpit_gear_settings",
            group = SyncGroupId.COCKPIT_GEARS,
            fileName = "vault_cockpit_settings.json",
            hotReloadDomain = VaultSyncDomain.COCKPIT_GEARS
        ),

        // Central Command
        CC_LEFT_DEFLECTOR_ACTIONS(
            id = "cc_left_deflector_actions",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_left_deflector_actions.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_LEFT_DEFLECTOR_GEOMETRY(
            id = "cc_left_deflector_geometry",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_left_deflector_geometry.json",
            hotReloadDomain = VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
        ),
        CC_RIGHT_DEFLECTOR_ACTIONS(
            id = "cc_right_deflector_actions",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_right_deflector_actions.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_RIGHT_DEFLECTOR_GEOMETRY(
            id = "cc_right_deflector_geometry",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_right_deflector_geometry.json",
            hotReloadDomain = VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
        ),
        CC_STATUSBAR_ACTIONS(
            id = "cc_statusbar_actions",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_statusbar_actions.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_STATUSBAR_GEOMETRY(
            id = "cc_statusbar_geometry",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_statusbar_geometry.json",
            hotReloadDomain = VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
        ),
        CC_BOTTOM_SENSOR_ACTIONS(
            id = "cc_bottom_sensor_actions",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_bottom_sensor_actions.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_BOTTOM_SENSOR_GEOMETRY(
            id = "cc_bottom_sensor_geometry",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_bottom_sensor_geometry.json",
            hotReloadDomain = VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
        ),
        CC_VOLUME_KEY_MATRIX(
            id = "cc_volume_key_matrix",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_volume_key_matrix.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_BACK_TAP(
            id = "cc_back_tap",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_back_tap.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_THREE_FINGER_GESTURES(
            id = "cc_three_finger_gestures",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_three_finger_gestures.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_SYNTHETIC_GRAVITY(
            id = "cc_synthetic_gravity",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_synthetic_gravity.json",
            hotReloadDomain = VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS
        ),
        CC_INFO_BEACONS_HORIZON_RAIL(
            id = "cc_horizon_rail",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_horizon_rail.json",
            hotReloadDomain = VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS
        ),
        CC_TACTILE_HAPTICS(
            id = "cc_tactile_haptics",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_haptics.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_THEMES_PRISM(
            id = "cc_themes_prism",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_themes_prism.json",
            hotReloadDomain = VaultSyncDomain.THEMES_AND_APPEARANCE
        ),
        CC_MY_LISTS(
            id = "cc_my_lists",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_my_lists.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),
        CC_TRACKPAD_MACROS(
            id = "cc_trackpad_macros",
            group = SyncGroupId.CENTRAL_COMMAND,
            fileName = "vault_cc_trackpad_macros.json",
            hotReloadDomain = VaultSyncDomain.GESTURES_AND_AUTOMATION
        ),

        // Sonic Deck (Voice Booster & Background Muffler profiles only)
        SONIC_VOICE_MUFFLER(
            id = "sonic_voice_muffler",
            group = SyncGroupId.SONIC_DECK,
            fileName = "vault_sonic_voice_muffler.json",
            hotReloadDomain = VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS
        );

        companion object {
            private val BY_ID = entries.associateBy { it.id }
            fun fromId(id: String): VaultSlice? = BY_ID[id]
            fun forGroup(group: SyncGroupId): List<VaultSlice> = entries.filter { it.group == group }
        }
    }

    enum class PrefType(val wire: String) {
        BOOL("bool"),
        INT("int"),
        LONG("long"),
        FLOAT("float"),
        STRING("string"),
        SET("set");

        companion object {
            fun fromWire(wire: String?): PrefType? = entries.firstOrNull { it.wire == wire }
        }
    }

    data class TypedPrefValue(
        val type: PrefType,
        val value: Any
    ) {
        fun canonicalString(): String = when (type) {
            PrefType.BOOL -> (value as? Boolean ?: value.toString().toBoolean()).toString()
            PrefType.INT -> (value as? Number)?.toInt()?.toString() ?: value.toString()
            PrefType.LONG -> (value as? Number)?.toLong()?.toString() ?: value.toString()
            PrefType.FLOAT -> {
                val f = (value as? Number)?.toFloat() ?: value.toString().toFloatOrNull() ?: 0f
                val normalized = if (f == -0.0f) 0.0f else f
                java.lang.Float.floatToIntBits(normalized).toString()
            }
            PrefType.STRING -> value.toString()
            PrefType.SET -> {
                val items = when (value) {
                    is Collection<*> -> value.mapNotNull { it?.toString() }.sorted()
                    else -> listOf(value.toString())
                }
                items.joinToString("\u001F")
            }
        }
    }

    data class SlicePayload(
        val sliceId: String,
        val exportedAt: Long,
        val syncDeviceId: String,
        val entries: Map<String, TypedPrefValue>,
        val contentHash: String = canonicalSliceHash(entries)
    )

    data class SliceBookkeeping(
        val lastAppliedRemoteTs: Long = 0L,
        val lastSyncedHash: String = ""
    )

    enum class SliceSyncAction {
        NO_OP,
        PULL_REMOTE,
        PUSH_LOCAL
    }

    data class SliceSyncPlan(
        val action: SliceSyncAction,
        val nextBookkeeping: SliceBookkeeping,
        val pushExportedAt: Long = 0L
    )

    fun gearSetSliceId(setId: String): String = "$GEAR_SET_SLICE_ID_PREFIX$setId"

    fun gearSetFileName(setId: String): String = "$GEAR_SET_FILE_PREFIX$setId.json"

    fun parseGearSetIdFromSliceId(sliceId: String): String? {
        if (!sliceId.startsWith(GEAR_SET_SLICE_ID_PREFIX)) return null
        val id = sliceId.removePrefix(GEAR_SET_SLICE_ID_PREFIX)
        return id.takeIf { it.isNotBlank() && it.all { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' } }
    }

    fun parseGearSetIdFromFileName(fileName: String): String? {
        if (!fileName.startsWith(GEAR_SET_FILE_PREFIX) || !fileName.endsWith(".json")) return null
        val id = fileName.removePrefix(GEAR_SET_FILE_PREFIX).removeSuffix(".json")
        return id.takeIf { it.isNotBlank() && it.all { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' } }
    }

    fun isVaultSliceFileName(fileName: String): Boolean =
        fileName.startsWith(VAULT_SLICE_FILE_PREFIX) && fileName.endsWith(".json")

    fun fileNameForSliceId(sliceId: String): String? {
        VaultSlice.fromId(sliceId)?.let { return it.fileName }
        parseGearSetIdFromSliceId(sliceId)?.let { return gearSetFileName(it) }
        return null
    }

    fun hotReloadDomainForSliceId(sliceId: String): VaultSyncDomain? {
        VaultSlice.fromId(sliceId)?.let { return it.hotReloadDomain }
        if (parseGearSetIdFromSliceId(sliceId) != null) return VaultSyncDomain.COCKPIT_GEARS
        return null
    }

    // -------------------------------------------------------------------------
    // Strict Security, License, URI, Hardware & Transient Isolation
    // -------------------------------------------------------------------------

    private val STRICT_BLOCKED_EXACT_KEYS = setOf(
        "pref_is_infinity_unlocked",
        "pref_active_infinity_code",
        "pref_infinity_failed_attempts",
        "pref_infinity_lockout_timestamp",
        "pref_infinity_last_version_code",
        "pref_infinity_trial_start_ms",
        "pref_infinity_trial_last_seen_ms",
        "pref_infinity_trial_used",
        "pref_stealth_cloak_token",
        "pref_cloak_shizuku_toggle_token",
        "key_allow_external_automation",
        "pref_shizuku_gate_denied",
        "pref_shizuku_explicit_disabled",
        "pref_saf_screentime_updated_at",
        "pref_screen_time_local_ignored_packages",
        "pref_live_sync_card_collapsed",
        "pref_live_sync_card_at_bottom",
        "pref_battery_last_level_pct",
        "pref_power_takeover_saved_value",
        "pref_key_power_takeover_saved",
        "pref_key_power_takeover_active",
        "pref_saved_accel_rotation",
        "pref_saved_user_rotation",
        "stealth_locked_audio_apps",
        "key_has_unreported_crash",
        "key_flight_log_entries",
        "refueling_stack_widget_ids",
        "pref_refueling_widget_id",
        "pref_capsule_widget_id",
        "pref_service_intentionally_stopped"
    )

    private val STRICT_BLOCKED_PREFIXES = listOf(
        "pref_saf_sync_",
        "pref_infinity_",
        "pref_shizuku_",
        "pref_key_power_",
        "pref_power_",
        "pref_notch_",
        "pref_orbital_capsule_",
        "pref_telemetry_",
        "pref_category_hud_widget_id_",
        "pref_category_hud_slot2_widget_id_",
        "pref_category_hud_widget_label_",
        "pref_category_hud_widget_pkg_",
        "pref_category_hud_slot2_widget_label_",
        "pref_category_hud_slot2_widget_pkg_",
        "pref_category_hud_widget_config_",
        "folder_apps_",
        "pref_folder_",
        "widget_",
        "stack_widget_",
        "pending_",
        "key_last_crash",
        "pref_suppress_",
        "pref_dismiss_",
        "pref_saved_"
    )

    /**
     * Returns `true` if [key] must NEVER enter or be applied by any granular sync slice
     * (security tokens, Infinity license/trial keys, SAF URI/device IDs, Power Button,
     * notch/cutout calibration, device-local AppWidget IDs, transient previews/dismissals).
     */
    fun isStrictlyBlockedFromSync(key: String): Boolean {
        if (key in STRICT_BLOCKED_EXACT_KEYS) return true
        if (STRICT_BLOCKED_PREFIXES.any { key.startsWith(it) }) return true
        if (key.endsWith("_preview") ||
            key.endsWith("_dismissed") ||
            key.endsWith("_demoted") ||
            key.endsWith("_warning_dismissed")
        ) return true
        return false
    }

    // -------------------------------------------------------------------------
    // Deterministic Key-to-Slice Routing
    // -------------------------------------------------------------------------

    private val HAPTIC_EXACT_KEYS = setOf(
        "pref_cruise_haptics",
        "pref_gesture_scrub_haptics",
        "pref_deflector_haptics",
        "pref_central_command_haptics",
        "pref_cockpit_haptics",
        "pref_cockpit_gear_jump_haptics",
        "pref_cruise_category_haptics",
        "pref_cruise_layer_jump_haptics",
        "pref_cruise_app_focus_haptics",
        "pref_search_hub_haptics_follow_cc",
        "pref_search_hub_haptics",
        "pref_keep_haptics_in_battery_saver"
    )

    private val SONIC_VOICE_MUFFLER_KEYS = setOf(
        "pref_sonic_vocal_boost",
        "pref_sonic_background_muffle",
        "pref_sonic_voice_isolation_enabled",
        "pref_sonic_isolation_preset",
        "pref_sonic_isolation_custom_profiles"
    )

    private val SEARCH_CUSTOM_ENGINE_KEYS = setOf(
        "pref_search_custom_engines",
        "pref_search_custom_target_url"
    )

    private val SEARCH_ENABLED_ENGINE_KEYS = setOf(
        "pref_search_engines_enabled",
        "pref_search_engine_targets",
        "pref_search_wheel_mode",
        "pref_search_favorite_engine",
        "pref_search_last_engine"
    )

    private val CRUISE_ARRANGEMENT_KEYS = setOf(
        "pref_category_order",
        "pref_category_cruise_spacing_percent",
        "pref_category_cruise_color_mode",
        "pref_category_cruise_physics_profile",
        "pref_category_cruise_font_scale",
        "pref_category_cruise_launch_spark_style",
        "pref_category_cruise_icon_pack",
        "pref_category_cruise_icon_style"
    )

    private val COCKPIT_GEAR_SETTINGS_EXACT = setOf(
        "gear_sets_order",
        "gear_sets_order_left",
        "gear_sets_order_right",
        "cockpit_launch_behavior",
        "cockpit_launch_behavior_left",
        "cockpit_launch_behavior_right",
        "pref_pinned_gear_left",
        "pref_picker_pinned_apps"
    )

    fun isHapticKey(key: String): Boolean =
        key in HAPTIC_EXACT_KEYS || key.startsWith("pref_haptic_") || key.startsWith("pref_gear_haptic_")

    /** Returns `true` if [key] belongs strictly to [sliceId] and is not blocked. */
    fun belongsToSlice(key: String, sliceId: String): Boolean {
        if (isStrictlyBlockedFromSync(key)) return false

        val gearSetId = parseGearSetIdFromSliceId(sliceId)
        if (gearSetId != null) {
            return key.startsWith("gear_set_${gearSetId}_")
        }

        val slice = VaultSlice.fromId(sliceId) ?: return false
        return when (slice) {
            VaultSlice.AIRLOCK_RULES ->
                key.startsWith("pref_conscious_") || key.startsWith("pref_airlock_")

            VaultSlice.SEARCH_CUSTOM_ENGINES ->
                key in SEARCH_CUSTOM_ENGINE_KEYS

            VaultSlice.SEARCH_ENABLED_ENGINES ->
                key in SEARCH_ENABLED_ENGINE_KEYS

            VaultSlice.SEARCH_SECONDARY_CALENDAR ->
                key == "pref_search_secondary_calendar"

            VaultSlice.CRUISE_CATEGORY_ARRANGEMENT ->
                key in CRUISE_ARRANGEMENT_KEYS || key.startsWith("pref_category_icon_pack_")

            VaultSlice.CRUISE_APP_CATEGORIZATIONS ->
                key.startsWith("pref_app_category_override_") ||
                    key.startsWith("custom_icon_list_") ||
                    key.startsWith("pref_custom_icon_") ||
                    key == "manual_icon_overrides" ||
                    key == "pref_active_icon_pack" ||
                    key == "pref_widget_picker_pinned_apps"

            VaultSlice.CRUISE_HUD_WIDGETS ->
                (key.startsWith("pref_category_hud_") || key.startsWith("pref_hud_visibility")) &&
                    !key.startsWith("pref_category_hud_widget_id_") &&
                    !key.startsWith("pref_category_hud_slot2_widget_id_") &&
                    !key.startsWith("pref_category_hud_widget_label_") &&
                    !key.startsWith("pref_category_hud_widget_pkg_") &&
                    !key.startsWith("pref_category_hud_slot2_widget_label_") &&
                    !key.startsWith("pref_category_hud_slot2_widget_pkg_") &&
                    !key.startsWith("pref_category_hud_widget_config_")

            VaultSlice.COCKPIT_GEAR_SETTINGS ->
                !isHapticKey(key) && (
                    key in COCKPIT_GEAR_SETTINGS_EXACT ||
                        key.startsWith("pref_gear_") ||
                        key.startsWith("pref_cockpit_") ||
                        key.startsWith("pref_hangar_") ||
                        key.startsWith("last_active_set_index")
                    )

            VaultSlice.CC_LEFT_DEFLECTOR_ACTIONS ->
                key.startsWith("pref_macro_action_LEFT_") ||
                    key == "pref_sidebar_left_link_flank_actions" ||
                    key == "pref_symmetry_gesture_mode" ||
                    key == "pref_sidebar_link_edges"

            VaultSlice.CC_LEFT_DEFLECTOR_GEOMETRY ->
                !isHapticKey(key) &&
                    key != "pref_sidebar_left_link_flank_actions" &&
                    (key.startsWith("pref_deflector_left_") ||
                        key.startsWith("pref_left_deflector_") ||
                        key.startsWith("pref_sidebar_left_") ||
                        key.startsWith("pref_sub_geo_left_"))

            VaultSlice.CC_RIGHT_DEFLECTOR_ACTIONS ->
                (key.startsWith("pref_macro_action_") &&
                    !key.startsWith("pref_macro_action_LEFT_") &&
                    !key.startsWith("pref_macro_action_STATUSBAR") &&
                    !key.startsWith("pref_macro_action_BOTTOM_STATUSBAR") &&
                    !key.startsWith("pref_macro_action_THREE_FINGER_")) ||
                    key == "pref_sidebar_right_link_flank_actions" ||
                    key.startsWith("pref_action_swap_") ||
                    key == "pref_gesture_guide_global_enabled"

            VaultSlice.CC_RIGHT_DEFLECTOR_GEOMETRY ->
                !isHapticKey(key) &&
                    key != "pref_sidebar_right_link_flank_actions" &&
                    key != "pref_sidebar_link_edges" &&
                    !key.startsWith("pref_deflector_left_") &&
                    !key.startsWith("pref_sidebar_left_") &&
                    (key.startsWith("pref_deflector_") ||
                        key.startsWith("pref_right_deflector_") ||
                        key.startsWith("pref_sidebar_") ||
                        key == "pref_symmetry_geometry_mode" ||
                        key == "pref_sub_geo_center")

            VaultSlice.CC_STATUSBAR_ACTIONS ->
                key.startsWith("pref_macro_action_STATUSBAR") ||
                    key == "pref_statusbar_sensor_excluded_apps"

            VaultSlice.CC_STATUSBAR_GEOMETRY ->
                key.startsWith("pref_statusbar_") &&
                    key != "pref_statusbar_sensor_excluded_apps"

            VaultSlice.CC_BOTTOM_SENSOR_ACTIONS ->
                key.startsWith("pref_macro_action_BOTTOM_STATUSBAR") ||
                    key == "pref_bottom_sensor_excluded_apps"

            VaultSlice.CC_BOTTOM_SENSOR_GEOMETRY ->
                (key.startsWith("pref_bottom_statusbar_") || key.startsWith("pref_bottom_")) &&
                    key != "pref_bottom_sensor_excluded_apps"

            VaultSlice.CC_VOLUME_KEY_MATRIX ->
                key.startsWith("pref_key_vol_") ||
                    key.startsWith("pref_vol_") ||
                    key.startsWith("pref_chord_") ||
                    key.startsWith("pref_seq_") ||
                    key.startsWith("pref_key_chord_") ||
                    key.startsWith("pref_key_seq_")

            VaultSlice.CC_BACK_TAP ->
                key.startsWith("pref_back_tap_")

            VaultSlice.CC_THREE_FINGER_GESTURES ->
                key == "pref_gesture_three_finger_enabled" ||
                    key.startsWith("pref_macro_action_THREE_FINGER_")

            VaultSlice.CC_SYNTHETIC_GRAVITY ->
                key.startsWith("pref_synthetic_gravity_") ||
                    key == "pref_gravity_enforcement_engine" ||
                    key.startsWith("pref_attitude_bucket_") ||
                    key.startsWith("pref_orientation_") ||
                    key.startsWith("pref_app_sovereignty_") ||
                    key == "pref_manual_native_rotation_policy" ||
                    key == "pref_video_override_packages"

            VaultSlice.CC_INFO_BEACONS_HORIZON_RAIL ->
                key.startsWith("pref_horizon_rail_") || key.startsWith("pref_rail_")

            VaultSlice.CC_TACTILE_HAPTICS ->
                isHapticKey(key)

            VaultSlice.CC_THEMES_PRISM ->
                key.startsWith("pref_deck_") ||
                    key.startsWith("pref_theme_") ||
                    key.startsWith("pref_liquid_") ||
                    key.startsWith("pref_backdrop_") ||
                    key.startsWith("pref_style_") ||
                    key.startsWith("pref_slider_") ||
                    key.startsWith("pref_gravity_hud_") ||
                    key.startsWith("pref_font_") ||
                    key.startsWith("pref_typography_") ||
                    key.startsWith("pref_ui_") ||
                    key.startsWith("pref_language_") ||
                    key.startsWith("pref_locale_") ||
                    key.startsWith("pref_bilingual_") ||
                    key.startsWith("pref_central_qhop_")

            VaultSlice.CC_MY_LISTS ->
                key == "pref_action_custom_lists"

            VaultSlice.CC_TRACKPAD_MACROS ->
                key.startsWith("pref_bot_macro_") ||
                    key == "pref_bot_cursor_shape" ||
                    key == "pref_bot_trackpad_sensitivity" ||
                    key == "pref_bot_trackpad_linger_ms" ||
                    key.startsWith("pref_bot_use_rec_delay_") ||
                    key.startsWith("pref_bot_step_delay_ms_")

            VaultSlice.SONIC_VOICE_MUFFLER ->
                key in SONIC_VOICE_MUFFLER_KEYS
        }
    }

    // -------------------------------------------------------------------------
    // Category Cruise HUD Widget Sanitizer (Strips Device-Local appWidgetIds)
    // -------------------------------------------------------------------------

    private fun isAndroidWidgetHudToken(token: String): Boolean {
        val type = token.trim().substringBefore(":").lowercase()
        return type == "app_widget" || type == "android_widget"
    }

    /** Strips device-local `app_widget:*` / `android_widget:*` tokens from `pref_category_hud_items_*`. */
    fun stripAndroidWidgetHudTokens(rawItems: String): String {
        if (rawItems.isBlank()) return ""
        return rawItems.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isAndroidWidgetHudToken(it) }
            .joinToString(",")
    }

    /**
     * Merges incoming synced Lightspeed HUD widget tokens with any device-local `app_widget:*`
     * entries already configured on the receiving device so local Android widgets are never clobbered.
     */
    fun mergeCategoryHudItemsPreservingLocalWidgets(localRaw: String?, incomingSyncedRaw: String): String {
        val syncedLightspeedTokens = incomingSyncedRaw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isAndroidWidgetHudToken(it) }
        val localAndroidWidgets = localRaw.orEmpty().split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && isAndroidWidgetHudToken(it) }
        return (syncedLightspeedTokens + localAndroidWidgets).joinToString(",")
    }

    // -------------------------------------------------------------------------
    // Slice Extraction, Application & Canonical Hashing
    // -------------------------------------------------------------------------

    /**
     * Extracts all preferences belonging strictly to [sliceId] from [allPrefs].
     * - Sanitizes `pref_category_hud_items_*` to strip device-local `appWidgetId`s.
     * - Preserves Cockpit Gear Set packages verbatim (including apps not installed locally).
     * - Never exports security, license, URI, or device-local hardware/notch keys.
     */
    fun extractSliceEntries(
        allPrefs: Map<String, TypedPrefValue>,
        sliceId: String
    ): Map<String, TypedPrefValue> {
        val result = sortedMapOf<String, TypedPrefValue>()
        for ((key, typedVal) in allPrefs) {
            if (!belongsToSlice(key, sliceId)) continue
            if (sliceId == VaultSlice.CRUISE_HUD_WIDGETS.id &&
                key.startsWith("pref_category_hud_items_") &&
                typedVal.type == PrefType.STRING
            ) {
                val cleaned = stripAndroidWidgetHudTokens(typedVal.value.toString())
                result[key] = TypedPrefValue(PrefType.STRING, cleaned)
            } else if (sliceId == VaultSlice.CRUISE_HUD_WIDGETS.id &&
                (key.startsWith("pref_category_hud_mode_") || key.startsWith("pref_category_hud_slot2_mode_")) &&
                typedVal.type == PrefType.STRING
            ) {
                val mode = typedVal.value.toString().trim().lowercase()
                if (mode != "app_widget" && mode != "android_widget") {
                    result[key] = typedVal
                }
            } else {
                result[key] = typedVal
            }
        }
        return result
    }

    /**
     * Applies [incomingEntries] for [sliceId] onto [localPrefs] purely and safely:
     * - Only keys belonging to [sliceId] (and passing security filters) are written.
     * - Unrelated domains (e.g. tablet geometry, notch calibration, license keys) are untouched.
     * - Category Cruise HUD items preserve device-local `app_widget:*` tokens.
     * - Cockpit Gear Set packages are preserved verbatim even if packages are not installed locally.
     */
    fun applySliceEntries(
        localPrefs: Map<String, TypedPrefValue>,
        incomingEntries: Map<String, TypedPrefValue>,
        sliceId: String
    ): Map<String, TypedPrefValue> {
        val merged = LinkedHashMap<String, TypedPrefValue>(localPrefs)
        for ((key, incomingVal) in incomingEntries) {
            if (!belongsToSlice(key, sliceId)) continue
            if (sliceId == VaultSlice.CRUISE_HUD_WIDGETS.id &&
                key.startsWith("pref_category_hud_items_") &&
                incomingVal.type == PrefType.STRING
            ) {
                val existingLocal = localPrefs[key]?.value?.toString()
                val combined = mergeCategoryHudItemsPreservingLocalWidgets(existingLocal, incomingVal.value.toString())
                merged[key] = TypedPrefValue(PrefType.STRING, combined)
            } else if (sliceId == VaultSlice.CRUISE_HUD_WIDGETS.id &&
                (key.startsWith("pref_category_hud_mode_") || key.startsWith("pref_category_hud_slot2_mode_")) &&
                incomingVal.type == PrefType.STRING
            ) {
                val mode = incomingVal.value.toString().trim().lowercase()
                if (mode != "app_widget" && mode != "android_widget") {
                    merged[key] = incomingVal
                }
            } else {
                merged[key] = incomingVal
            }
        }
        return merged
    }

    /** Deterministic SHA-256 hash over sorted entries so identical states never ping-pong. */
    fun canonicalSliceHash(entries: Map<String, TypedPrefValue>): String {
        val sb = StringBuilder()
        for (key in entries.keys.sorted()) {
            val v = entries[key] ?: continue
            sb.append(key).append('=').append(v.type.wire).append(':').append(v.canonicalString()).append('\n')
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(StandardCharsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            hex.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return hex.toString()
    }

    /**
     * Pure-JVM idempotent per-slice sync planner.
     * Guarantees zero ping-pong loops: once Device A pushes and Device B pulls,
     * both converge to the same [canonicalSliceHash] and subsequent passes return [SliceSyncAction.NO_OP].
     */
    fun planSliceSync(
        localEntries: Map<String, TypedPrefValue>,
        remotePayload: SlicePayload?,
        bookkeeping: SliceBookkeeping,
        localDeviceId: String,
        nowMs: Long
    ): SliceSyncPlan {
        val localHash = canonicalSliceHash(localEntries)

        if (remotePayload == null) {
            return if (localEntries.isNotEmpty()) {
                SliceSyncPlan(
                    action = SliceSyncAction.PUSH_LOCAL,
                    nextBookkeeping = bookkeeping.copy(lastSyncedHash = localHash),
                    pushExportedAt = maxOf(nowMs, bookkeeping.lastAppliedRemoteTs + 1L)
                )
            } else {
                SliceSyncPlan(
                    action = SliceSyncAction.NO_OP,
                    nextBookkeeping = bookkeeping
                )
            }
        }

        val remoteHash = canonicalSliceHash(remotePayload.entries)
        if (remoteHash == localHash) {
            return SliceSyncPlan(
                action = SliceSyncAction.NO_OP,
                nextBookkeeping = SliceBookkeeping(
                    lastAppliedRemoteTs = maxOf(bookkeeping.lastAppliedRemoteTs, remotePayload.exportedAt),
                    lastSyncedHash = localHash
                )
            )
        }

        val localChangedSinceLastSync = bookkeeping.lastSyncedHash.isNotEmpty() && localHash != bookkeeping.lastSyncedHash
        val remoteIsNewFromOtherDevice = remotePayload.syncDeviceId.isNotBlank() &&
            remotePayload.syncDeviceId != localDeviceId &&
            remotePayload.exportedAt > bookkeeping.lastAppliedRemoteTs

        return when {
            remoteIsNewFromOtherDevice && !localChangedSinceLastSync -> {
                SliceSyncPlan(
                    action = SliceSyncAction.PULL_REMOTE,
                    nextBookkeeping = SliceBookkeeping(
                        lastAppliedRemoteTs = remotePayload.exportedAt,
                        lastSyncedHash = remoteHash
                    )
                )
            }
            localChangedSinceLastSync && !remoteIsNewFromOtherDevice -> {
                SliceSyncPlan(
                    action = SliceSyncAction.PUSH_LOCAL,
                    nextBookkeeping = bookkeeping.copy(lastSyncedHash = localHash),
                    pushExportedAt = maxOf(nowMs, remotePayload.exportedAt + 1L)
                )
            }
            remoteIsNewFromOtherDevice && bookkeeping.lastSyncedHash.isEmpty() -> {
                // First sync on a fresh device with existing remote slice: pull rather than clobber remote
                SliceSyncPlan(
                    action = SliceSyncAction.PULL_REMOTE,
                    nextBookkeeping = SliceBookkeeping(
                        lastAppliedRemoteTs = remotePayload.exportedAt,
                        lastSyncedHash = remoteHash
                    )
                )
            }
            remotePayload.syncDeviceId == localDeviceId -> {
                // We wrote the remote file ourselves, and local has since diverged -> push update
                SliceSyncPlan(
                    action = SliceSyncAction.PUSH_LOCAL,
                    nextBookkeeping = bookkeeping.copy(lastSyncedHash = localHash),
                    pushExportedAt = maxOf(nowMs, remotePayload.exportedAt + 1L)
                )
            }
            remoteIsNewFromOtherDevice -> {
                // Both sides changed concurrently: newest timestamp wins cleanly (remote wins on tie)
                if (nowMs > remotePayload.exportedAt) {
                    SliceSyncPlan(
                        action = SliceSyncAction.PUSH_LOCAL,
                        nextBookkeeping = bookkeeping.copy(lastSyncedHash = localHash),
                        pushExportedAt = nowMs
                    )
                } else {
                    SliceSyncPlan(
                        action = SliceSyncAction.PULL_REMOTE,
                        nextBookkeeping = SliceBookkeeping(
                            lastAppliedRemoteTs = remotePayload.exportedAt,
                            lastSyncedHash = remoteHash
                        )
                    )
                }
            }
            else -> {
                // Remote was already applied earlier (exportedAt <= lastAppliedRemoteTs) and local diverged -> push
                SliceSyncPlan(
                    action = SliceSyncAction.PUSH_LOCAL,
                    nextBookkeeping = bookkeeping.copy(lastSyncedHash = localHash),
                    pushExportedAt = maxOf(nowMs, remotePayload.exportedAt + 1L)
                )
            }
        }
    }
}
