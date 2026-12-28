package com.sbf.lightspeed.system

/**
 * Classifies every persistent Config Vault [android.content.SharedPreferences] key into a cohesive
 * [VaultSyncDomain] for Granular Multi-Device Live Sync and domain-scoped hot reloads.
 *
 * Security-blacklisted and transient runtime keys (handled by [LightspeedBackupEngine.isExcludedKey])
 * never enter sync payloads; every remaining persistent user key maps deterministically to one domain.
 */
object ConfigVaultDomainClassifier {

    enum class VaultSyncDomain(val defaultCrossDeviceSync: Boolean) {
        /** Cockpit Gear Sets, ring assignments, active set indices, gear shapes, reticles, physics. */
        COCKPIT_GEARS(defaultCrossDeviceSync = true),

        /** Category Cruise category order, app overrides, icon packs, custom icon lists, HUD cards. */
        CRUISE_CATEGORIES_AND_ICONS(defaultCrossDeviceSync = true),

        /** 13-Theme presets & optical profiles, HUD styles, language/terminology mode, UI layout order. */
        THEMES_AND_APPEARANCE(defaultCrossDeviceSync = true),

        /** Gesture & hardware key action bindings, Cybernetic Trackpad macros, Search Hub, Space Pods. */
        GESTURES_AND_AUTOMATION(defaultCrossDeviceSync = true),

        /** Sonic/Vista Decks, Eye Care, Conscious Airlock targets, Synthetic Gravity, Horizon Rail, Refueling Bay. */
        SYSTEM_DECKS_AND_WELLNESS(defaultCrossDeviceSync = true),

        /** Screen-edge pixel/dp geometry, cutout coordinates, hardware Hz/Shizuku state, local AppWidget IDs. */
        DEVICE_LOCAL_GEOMETRY_AND_HARDWARE(defaultCrossDeviceSync = false)
    }

    val DEFAULT_SYNCABLE_DOMAINS: Set<VaultSyncDomain> =
        VaultSyncDomain.entries.filter { it.defaultCrossDeviceSync }.toSet()

    private val EXACT_DOMAIN_KEYS: Map<String, VaultSyncDomain> = mapOf(
        "gear_sets_order" to VaultSyncDomain.COCKPIT_GEARS,
        "cockpit_launch_behavior" to VaultSyncDomain.COCKPIT_GEARS,
        "manual_icon_overrides" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "split_with_app_target" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "refueling_stack_widget_ids" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_refueling_widget_id" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_capsule_widget_id" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_refueling_split_ratio_portrait" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_refueling_split_ratio_landscape" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_widget_picker_pinned_apps" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_picker_pinned_apps" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_pinned_gear_left" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_symmetry_geometry_mode" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_symmetry_gesture_mode" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_defaults_initialized_v3" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_has_seen_edge_sovereignty_tip" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_service_first_connect_edge_notified" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_accessibility_sentinel_enabled" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_crash_sentinel_enabled" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_active_cloaked_services_backup" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_pinned_battery_exempt_apps" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_wifi_band_lock_mode" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "refueling_stack_memory" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_bay_sleep_blackout" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_clean_volume_suppression" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_custom_volume_hud_enabled" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_hide_on_lockscreen_and_dock" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_keep_haptics_in_battery_saver" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_manual_native_rotation_policy" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_privacy_muted_checks" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_stay_on_while_charging" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_video_override_packages" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_service_intentionally_stopped" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
    )

    private val PREFIX_RULES: List<Pair<String, VaultSyncDomain>> = listOf(
        // 1. Device-local geometry, cutout calibration, local widget IDs & hardware overrides (check specific prefixes first)
        "pref_sidebar_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_deflector_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_left_deflector_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_right_deflector_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_statusbar_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_bottom_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_notch_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_orbital_capsule_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_telemetry_hud_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_telemetry_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "sys_override_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_sys_override_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_refresh_rate_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_overdrive_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_watchdog_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_perimeter_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_pinned_accessibility_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_cloaked_accessibility_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_oem_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_master_flight_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_flight_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_shizuku_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "folder_apps_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_folder_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "widget_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_widget_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "stack_widget_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_welcome_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_supporter_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_infinity_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_saf_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_live_sync_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_backup_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "key_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,

        // 2. Cockpit Gear Sets & Hangar
        "gear_set_" to VaultSyncDomain.COCKPIT_GEARS,
        "cockpit_gear_" to VaultSyncDomain.COCKPIT_GEARS,
        "cockpit_" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_cockpit_" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_gear_" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_picker_" to VaultSyncDomain.COCKPIT_GEARS,
        "last_active_set_index" to VaultSyncDomain.COCKPIT_GEARS,
        "pref_hangar_" to VaultSyncDomain.COCKPIT_GEARS,

        // 3. Category Cruise, Icon Packs & HUD Pods
        "pref_category_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_app_category_override_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_active_icon_pack" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "custom_icon_list_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_custom_icon_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "manual_icon_overrides" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_cruise_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_timeline_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_vitals_" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
        "pref_hud_visibility" to VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,

        // 4. Themes, Optical Profiles, Language & Central Command Layout
        "pref_deck_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_theme_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_liquid_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_backdrop_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_style_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_hud_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_gravity_hud_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_language_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_locale_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_bilingual_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_ui_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_font_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_typography_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_central_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_tab_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_section_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_sub_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_accordion_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_slider_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_tip_" to VaultSyncDomain.THEMES_AND_APPEARANCE,
        "pref_ghost_tip_" to VaultSyncDomain.THEMES_AND_APPEARANCE,

        // 5. Gestures, Hardware Keys, Bots / Trackpad, Search Hub & Space Pods
        "pref_macro_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_action_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_popup_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_split_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_key_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_power_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_back_tap_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_vol_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_chord_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_seq_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_hardware_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_haptic_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_gesture_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_scroll_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_scrub_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_bot_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_trackpad_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_search_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "search_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_overscroll_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_space_pods_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,
        "pref_space_pod_" to VaultSyncDomain.GESTURES_AND_AUTOMATION,

        // 6. System Decks, Display Wellness, Synthetic Gravity, Horizon Rail & Refueling Bay
        "pref_sonic_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_omniscient_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_per_app_volume_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_app_vol_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_volume_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_audio_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_vocal_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_vista_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_brightness_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_eye_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_extra_dim_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_smart_pixels_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_conscious_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_airlock_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_synthetic_gravity_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_gravity_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_orientation_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_attitude_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_saved_" to VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE,
        "pref_app_sovereignty_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_horizon_rail_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_rail_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_media_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_refueling_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_touch_lock_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_sync_trigger" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_unified_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_screen_time_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_firewall_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_cloak_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_lockscreen_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_call_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_core_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_charge_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_battery_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_temp_" to VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
        "pref_weather_" to VaultSyncDomain.GESTURES_AND_AUTOMATION
    )

    /**
     * Strict classifier used by static audits and unit tests: returns `null` if a preference key
     * does not match any registered domain rule, surfacing new unclassified keys immediately.
     */
    fun classifyOrNull(key: String): VaultSyncDomain? {
        EXACT_DOMAIN_KEYS[key]?.let { return it }
        for ((prefix, domain) in PREFIX_RULES) {
            if (key.startsWith(prefix)) return domain
        }
        return null
    }

    /** Runtime classifier with safe fallback so unknown third-party/legacy keys never crash sync. */
    fun classify(key: String): VaultSyncDomain =
        classifyOrNull(key) ?: VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS

    fun isDeviceLocalOnly(key: String): Boolean =
        classify(key) == VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE
}
