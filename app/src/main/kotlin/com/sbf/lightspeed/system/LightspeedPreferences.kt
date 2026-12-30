package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences

/**
 * Standardized SharedPreferences constants and extension accessors for Lightspeed.
 */
object LightspeedPreferences :
    LightspeedPreferencesAccessorsContract by LightspeedPreferencesAccessors,
    LightspeedPerimeterAccessorsContract by LightspeedPreferencesPerimeterAccessors,
    LightspeedPreferencesFlowsContract by LightspeedPreferencesFlows,
    LightspeedPreferencesRefuelingKeysContract,
    LightspeedPreferencesScrubKeysContract,
    LightspeedPreferencesHorizonRailContract,
    LightspeedPreferencesDisplayKeysContract {
    const val PREFS_FILE = "default"

    // Master Flight Deck & Deflector Keys
    const val KEY_ALLOW_EXTERNAL_AUTOMATION = "key_allow_external_automation"
    const val KEY_CLOAK_DISABLE_EXTRA_DIM = "pref_cloak_disable_extra_dim"
    const val KEY_CLOAK_DISABLE_EYE_CARE = "pref_cloak_disable_eye_care"
    const val KEY_CLOAK_DISABLE_SMART_PIXELS = "pref_cloak_disable_smart_pixels"
    const val KEY_CLOAK_SUSPEND_SONIC_DECK = "pref_cloak_suspend_sonic_deck"
    const val KEY_CLOAK_HIDE_DEV_OPTIONS = "pref_cloak_hide_dev_options"
    const val KEY_CLOAK_HIDE_USB_DEBUGGING = "pref_cloak_hide_usb_debugging"
    const val KEY_CLOAK_STOP_SHIZUKU = "pref_cloak_stop_shizuku"
    const val KEY_CLOAK_SHIZUKU_FORK = "pref_cloak_shizuku_fork"
    const val KEY_CLOAK_SHIZUKU_WATCHDOG_TOGGLE = "pref_cloak_shizuku_watchdog_toggle"
    const val KEY_STEALTH_CLOAK_TOKEN = "pref_stealth_cloak_token"
    const val KEY_CLOAK_SHIZUKU_TOGGLE_TOKEN = "pref_cloak_shizuku_toggle_token"
    const val KEY_DISMISS_SYS_OVERRIDE_CONFLICT_CARD = "pref_dismiss_sys_override_conflict_card"
    const val KEY_MASTER_FLIGHT_ARMED = "pref_master_flight_armed"
    const val KEY_FLIGHT_NOTIFICATION_ENABLED = "pref_flight_notification_enabled"
    const val KEY_DEFLECTOR_LEFT_ENABLED = "pref_deflector_left_enabled"
    const val KEY_DEFLECTOR_RIGHT_ENABLED = "pref_deflector_right_enabled"
    const val KEY_DEFLECTOR_DEFAULT_STATE = "pref_deflector_default_state"
    const val KEY_DEFLECTOR_GLOW_ENABLED = "pref_deflector_glow_enabled"
    const val KEY_DEFLECTOR_LEFT_GLOW_ENABLED = "pref_deflector_left_glow_enabled"
    const val KEY_DEFLECTOR_RIGHT_GLOW_ENABLED = "pref_deflector_right_glow_enabled"
    const val KEY_DEFLECTOR_USE_M3_COLOR = "pref_deflector_use_m3_color"
    const val KEY_DEFLECTOR_GLOW_STYLE = "pref_deflector_glow_style"
    const val KEY_DEFLECTOR_LEFT_PILL_STYLE = "pref_deflector_left_pill_style"
    const val KEY_DEFLECTOR_RIGHT_PILL_STYLE = "pref_deflector_right_pill_style"
    const val KEY_DEFLECTOR_PILL_STYLE = "pref_deflector_pill_style"
    const val KEY_DEFLECTOR_GLOW_ON_GESTURE_STEP = "pref_deflector_glow_on_gesture_step"
    const val KEY_DEFLECTOR_GLOW_DURATION = "pref_deflector_glow_duration"

    // Status Bar Keys (Top Sensor Area)
    const val KEY_STATUSBAR_ENABLED = "pref_statusbar_enabled"
    const val KEY_STATUSBAR_SPAN = "pref_statusbar_span"
    const val KEY_STATUSBAR_SPAN_LANDSCAPE = "pref_statusbar_span_landscape"
    const val KEY_STATUSBAR_THICKNESS = "pref_statusbar_thickness"
    const val KEY_STATUSBAR_THICKNESS_LANDSCAPE = "pref_statusbar_thickness_landscape"
    const val KEY_STATUSBAR_OFFSET_X = "pref_statusbar_offset_x"
    const val KEY_STATUSBAR_OFFSET_X_LANDSCAPE = "pref_statusbar_offset_x_landscape"
    const val KEY_STATUSBAR_OFFSET_Y = "pref_statusbar_offset_y"
    const val KEY_STATUSBAR_SENSITIVITY = "pref_statusbar_sensitivity"
    const val KEY_STATUSBAR_TRANSPARENCY = "pref_statusbar_transparency"

    // Bottom Sensor Area Keys
    const val KEY_BOTTOM_STATUSBAR_ENABLED = "pref_bottom_statusbar_enabled"
    const val KEY_BOTTOM_STATUSBAR_SPAN = "pref_bottom_statusbar_span"
    const val KEY_BOTTOM_STATUSBAR_SPAN_LANDSCAPE = "pref_bottom_statusbar_span_landscape"
    const val KEY_BOTTOM_STATUSBAR_THICKNESS = "pref_bottom_statusbar_thickness"
    const val KEY_BOTTOM_STATUSBAR_THICKNESS_LANDSCAPE = "pref_bottom_statusbar_thickness_landscape"
    const val KEY_BOTTOM_STATUSBAR_OFFSET_X = "pref_bottom_statusbar_offset_x"
    const val KEY_BOTTOM_STATUSBAR_OFFSET_X_LANDSCAPE = "pref_bottom_statusbar_offset_x_landscape"
    const val KEY_BOTTOM_STATUSBAR_OFFSET_Y = "pref_bottom_statusbar_offset_y"
    const val KEY_BOTTOM_STATUSBAR_SENSITIVITY = "pref_bottom_statusbar_sensitivity"
    const val KEY_BOTTOM_STATUSBAR_TRANSPARENCY = "pref_bottom_statusbar_transparency"
    const val KEY_BOTTOM_STATUSBAR_PREVIEW = "pref_bottom_statusbar_preview"

    // Cockpit & Gears Keys
    const val KEY_GEAR_SETS_ORDER = "gear_sets_order"
    const val KEY_COCKPIT_LAUNCH_BEHAVIOR = "cockpit_launch_behavior"
    const val KEY_GEAR_PHYSICS_PROFILE = "pref_gear_physics_profile"
    const val KEY_GEAR_HAPTIC_STRENGTH = "pref_gear_haptic_strength"
    const val KEY_LAST_ACTIVE_SET_INDEX = "last_active_set_index"
    const val KEY_LAST_ACTIVE_SET_INDEX_LEFT = "last_active_set_index_left"
    const val KEY_LAST_ACTIVE_SET_INDEX_RIGHT = "last_active_set_index_right"
    const val KEY_GEAR_SHAPE = "pref_gear_shape"
    const val GEAR_SHAPE_CIRCLE = "circle"
    const val GEAR_SHAPE_SQUARE = "square"
    const val GEAR_SHAPE_SQUIRCLE = "squircle"
    const val GEAR_SHAPE_STAR = "star"
    const val GEAR_SHAPE_ORBITAL = "orbital"
    const val GEAR_SHAPE_DIAMOND = "diamond"
    const val GEAR_SHAPE_CRESCENT = "crescent"
    const val GEAR_SHAPE_TECH = "tech"
    const val KEY_GEAR_DPI_INDEPENDENT = "pref_gear_dpi_independent"
    const val KEY_GEAR_CUSTOM_DIAMETER_SCALE = "pref_gear_custom_diameter_scale"
    const val KEY_COCKPIT_COLOR_MODE = "pref_cockpit_color_mode"
    const val COCKPIT_COLOR_MODE_THEME_12 = "theme_12"
    const val COCKPIT_COLOR_MODE_M3_DYNAMIC = "m3_dynamic"
    const val COCKPIT_COLOR_MODE_HYBRID_FUSION = "hybrid_fusion"

    // Pop-up Window & Split Picker Keys
    const val KEY_POPUP_STYLE = "pref_popup_style"
    const val POPUP_STYLE_NATIVE = "native"
    const val POPUP_STYLE_OEM = "oem"
    const val KEY_SPLIT_WITH_APP_TARGET = "split_with_app_target"

    // App Category Override & Icon Pipeline Keys
    const val KEY_APP_CATEGORY_OVERRIDE_PREFIX = "pref_app_category_override_"
    const val KEY_CATEGORY_ICON_PACK_PREFIX = "pref_category_icon_pack_"
    const val KEY_CATEGORY_ORDER = "pref_category_order"
    const val KEY_ACTIVE_ICON_PACK = "pref_active_icon_pack"
    const val KEY_CATEGORY_CRUISE_ICON_PACK = "pref_category_cruise_icon_pack"
    const val KEY_CATEGORY_CRUISE_ICON_STYLE = "pref_category_cruise_icon_style"
    const val KEY_COCKPIT_ICON_PACK = "pref_cockpit_icon_pack"
    const val KEY_COCKPIT_ICON_RENDER_MODE = "pref_cockpit_icon_render_mode"

    // Cockpit Reticle Targeting Orientation & Landscape Geometry Keys
    const val KEY_GEAR_RETICLE_STYLE = "pref_gear_reticle_style"
    const val KEY_COCKPIT_RETICLE_ORIENTATION = "pref_cockpit_reticle_orientation"
    const val RETICLE_ORIENTATION_CLASSIC_180 = "classic_180"
    const val RETICLE_ORIENTATION_MIRRORED_FLANK = "mirrored_flank"
    const val KEY_DEFLECTOR_LANDSCAPE_MODE = "pref_deflector_landscape_mode"
    const val DEFLECTOR_LANDSCAPE_MODE_AUTO = "auto"
    const val DEFLECTOR_LANDSCAPE_MODE_CUSTOM = "custom"
    const val DEFLECTOR_LANDSCAPE_MODE_FIXED = "fixed"
    const val KEY_DEFLECTOR_LANDSCAPE_SCALE = "pref_deflector_landscape_scale"
    const val KEY_DEFLECTOR_LANDSCAPE_Y_SCALE = "pref_deflector_landscape_y_scale"

    // Symmetry & Coupling Keys
    const val KEY_SYMMETRY_GEOMETRY_MODE = "pref_symmetry_geometry_mode"
    const val KEY_SYMMETRY_GESTURE_MODE = "pref_symmetry_gesture_mode"
    const val KEY_SIDEBAR_RIGHT_LINK_FLANK = "pref_sidebar_right_link_flank_actions"
    const val KEY_SIDEBAR_LEFT_LINK_FLANK = "pref_sidebar_left_link_flank_actions"
    const val KEY_SIDEBAR_RIGHT_LINK_FLANK_ACTIONS = KEY_SIDEBAR_RIGHT_LINK_FLANK
    const val KEY_SIDEBAR_LEFT_LINK_FLANK_ACTIONS = KEY_SIDEBAR_LEFT_LINK_FLANK
    const val KEY_SIDEBAR_LINK_EDGES = "pref_sidebar_link_edges"
    const val KEY_SIDEBAR_LEFT_PREVIEW = "pref_sidebar_left_preview"
    const val KEY_SIDEBAR_RIGHT_PREVIEW = "pref_sidebar_preview"
    const val KEY_STATUSBAR_PREVIEW = "pref_statusbar_preview"
    const val KEY_SIDEBAR_CENTER_TRANSPARENCY = "pref_sidebar_center_transparency"
    const val KEY_SIDEBAR_LEFT_CENTER_TRANSPARENCY = "pref_sidebar_left_center_transparency"
    const val KEY_SIDEBAR_TOP_TRANSPARENCY = "pref_sidebar_top_transparency"
    const val KEY_SIDEBAR_LEFT_TOP_TRANSPARENCY = "pref_sidebar_left_top_transparency"
    const val KEY_SIDEBAR_BOTTOM_TRANSPARENCY = "pref_sidebar_bottom_transparency"
    const val KEY_SIDEBAR_LEFT_BOTTOM_TRANSPARENCY = "pref_sidebar_left_bottom_transparency"
    const val KEY_UNIFIED_SCRUB_REGIONS_LINKED = "pref_unified_scrub_regions_linked"
    const val KEY_UNIFIED_SCRUB_REGIONS_LINKED_RIGHT = "pref_unified_scrub_regions_linked_right"
    const val KEY_UNIFIED_SCRUB_REGIONS_LINKED_LEFT = "pref_unified_scrub_regions_linked_left"

    const val KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT = "pref_deflector_long_swipe_threshold_portrait"
    const val KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE = "pref_deflector_long_swipe_threshold_landscape"
    const val DEFAULT_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT = 90
    const val DEFAULT_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE = 130

    // Notch Calibration & Test Beacon Keys
    const val KEY_NOTCH_OFFSET_X = "pref_notch_offset_x"
    const val KEY_NOTCH_OFFSET_Y = "pref_notch_offset_y"
    const val KEY_NOTCH_EXPANSION_WIDTH = "pref_notch_expansion_width"
    const val KEY_NOTCH_CUTOUT_WIDTH = "pref_notch_cutout_width"
    const val KEY_NOTCH_PADDING_SNUGNESS = "pref_notch_padding_snugness"
    const val KEY_NOTCH_CAPSULE_LAYOUT = "pref_notch_capsule_layout"
    const val KEY_NOTCH_TEST_BEACON = "pref_notch_test_beacon"
    const val KEY_SUB_CUTOUT_CALIB = "pref_sub_cutout_calib"
    const val KEY_SUB_NOTCH_CALIB = "pref_sub_notch_calib"

    // Hardware Volume Button Gesture Keys
    const val KEY_VOL_GESTURES_ENABLED = "pref_key_vol_gestures_enabled"
    const val KEY_CLEAN_VOLUME_SUPPRESSION = "pref_clean_volume_suppression"
    const val KEY_VOLUME_SUPPRESSION_PROFILE = "pref_volume_suppression_profile"
    const val DEFAULT_VOLUME_SUPPRESSION_PROFILE = "balanced_holds"
    const val KEY_KEY_HOLD_AUTO_REPEAT = "pref_key_hold_auto_repeat"
    const val KEY_KEY_REPEAT_INTERVAL_MS = "pref_key_repeat_interval_ms"
    const val KEY_OEM_SHIELD_COMPLETED = "pref_oem_shield_completed"
    const val KEY_OEM_PRESERVE_SCREENSHOT = "pref_oem_preserve_screenshot"
    const val KEY_OEM_PRESERVE_ACCESSIBILITY = "pref_oem_preserve_accessibility"

    const val KEY_VOL_UP_LONG_PRESS = "pref_key_vol_up_long_press"
    const val KEY_VOL_DOWN_LONG_PRESS = "pref_key_vol_down_long_press"
    const val KEY_CHORD_DOWN_HOLD_UP_TAP = "pref_key_chord_down_hold_up_tap"
    const val KEY_CHORD_UP_HOLD_DOWN_TAP = "pref_key_chord_up_hold_down_tap"
    const val KEY_CHORD_DOWN_HOLD_UP_HOLD = "pref_key_chord_down_hold_up_hold"
    const val KEY_CHORD_UP_HOLD_DOWN_HOLD = "pref_key_chord_up_hold_down_hold"
    const val KEY_SEQ_UP_THEN_DOWN = "pref_key_seq_up_then_down"
    const val KEY_SEQ_DOWN_THEN_UP = "pref_key_seq_down_then_up"
    const val KEY_SEQ_DOWN_TAP_THEN_UP_HOLD = "pref_key_seq_down_tap_then_up_hold"
    const val KEY_SEQ_UP_TAP_THEN_DOWN_HOLD = "pref_key_seq_up_tap_then_down_hold"

    // Power Button Engine Keys
    const val KEY_POWER_GESTURES_ENABLED = "pref_key_power_gestures_enabled"
    const val KEY_POWER_GRAB_HELPER = "pref_power_grab_helper"
    const val KEY_POWER_HOLD_TAKEOVER = "pref_key_power_hold_takeover"
    const val KEY_POWER_TAKEOVER_ACTIVE = "pref_key_power_takeover_active"
    const val KEY_POWER_TAKEOVER_SAVED_VALUE = "pref_key_power_takeover_saved"
    const val KEY_POWER_SINGLE_PRESS = "pref_key_power_single_press"
    const val KEY_POWER_DOUBLE_PRESS = "pref_key_power_double_press"
    const val KEY_POWER_HOLD = "pref_key_power_hold"
    const val KEY_POWER_PRESS_THEN_HOLD = "pref_key_power_press_then_hold"
    const val KEY_POWER_LONG_PRESS_ACTION = "pref_power_long_press_action"
    const val KEY_SUB_POWER_EXPANDED = "pref_sub_power_expanded"
    const val KEY_POWER_DOUBLE_PRESS_WINDOW = "pref_power_double_press_window"
    const val DEFAULT_POWER_DOUBLE_PRESS_WINDOW_MS = 450L

    // Action Tokens
    const val ACTION_TACTICAL_FLYOUT = "system:tactical_flyout"
    const val ACTION_ASSISTANT = "system:assistant"
    const val ACTION_CIRCLE_TO_SEARCH = "system:circle_to_search"
    const val ACTION_LENS = "system:lens"
    const val ACTION_QR_SCANNER = "system:qr_scanner"
    const val ACTION_CHATGPT = "system:chatgpt"
    const val ACTION_CLAUDE = "system:claude"
    const val ACTION_GEMINI = "system:gemini"
    const val ACTION_CAMERA_PHOTO = "system:camera_photo"
    const val ACTION_CAMERA_VIDEO = "system:camera_video"
    const val ACTION_FOLAX = "system:folax"
    const val ACTION_CORE_COOLING = "system:core_cooling"
    const val ACTION_BATTERY_EXEMPTION = "system:battery_exemption"
    const val ACTION_TORCH = "system:torch"

    // Avionics & HUD Scrubber Controls
    const val KEY_HUD_BRIGHTNESS_ENABLED = "pref_hud_brightness_enabled"
    const val KEY_HUD_VOLUME_ENABLED = "pref_hud_volume_enabled"
    const val KEY_HUD_USE_CENTRAL_THEME = "pref_hud_use_central_theme"
    const val KEY_HUD_COLOR_MODE = "pref_hud_color_mode"

    fun resolveHudColorMode(
        prefs: SharedPreferences,
        gestureActionKey: String? = null,
        actionToken: String? = null
    ): String {
        if (!gestureActionKey.isNullOrBlank() && !actionToken.isNullOrBlank()) {
            val cleanToken = actionToken.replace(":", "_")
            val baseHudKey = gestureActionKey.replace("pref_macro_action_", "pref_macro_hud_color_mode_")
            val specificActionKey = "${baseHudKey}_$cleanToken"
            val modeForAction = prefs.getString(specificActionKey, null)
            if (!modeForAction.isNullOrBlank()) return modeForAction
        }
        if (!actionToken.isNullOrBlank()) {
            val cleanToken = actionToken.replace(":", "_")
            val specificTokenKey = "pref_hud_color_mode_$cleanToken"
            val modeForToken = prefs.getString(specificTokenKey, null)
            if (!modeForToken.isNullOrBlank()) return modeForToken
        }
        if (!gestureActionKey.isNullOrBlank()) {
            val baseHudKey = gestureActionKey.replace("pref_macro_action_", "pref_macro_hud_color_mode_")
            val modeForGesture = prefs.getString(baseHudKey, null)
            if (!modeForGesture.isNullOrBlank()) return modeForGesture
        }
        val saved = prefs.getString(KEY_HUD_COLOR_MODE, null)
        if (!saved.isNullOrBlank()) return saved
        return if (prefs.getBoolean(KEY_HUD_USE_CENTRAL_THEME, true)) {
            COCKPIT_COLOR_MODE_THEME_12
        } else {
            COCKPIT_COLOR_MODE_M3_DYNAMIC
        }
    }

    fun saveHudColorMode(
        prefs: SharedPreferences,
        gestureActionKey: String? = null,
        actionToken: String? = null,
        mode: String
    ) {
        val editor = prefs.edit()
        if (!gestureActionKey.isNullOrBlank()) {
            val baseHudKey = gestureActionKey.replace("pref_macro_action_", "pref_macro_hud_color_mode_")
            editor.putString(baseHudKey, mode)
            if (!actionToken.isNullOrBlank()) {
                val cleanToken = actionToken.replace(":", "_")
                editor.putString("${baseHudKey}_$cleanToken", mode)
            }
        }
        if (!actionToken.isNullOrBlank()) {
            val cleanToken = actionToken.replace(":", "_")
            editor.putString("pref_hud_color_mode_$cleanToken", mode)
        }
        if (gestureActionKey.isNullOrBlank() && actionToken.isNullOrBlank()) {
            editor.putString(KEY_HUD_COLOR_MODE, mode)
            editor.putBoolean(KEY_HUD_USE_CENTRAL_THEME, mode != COCKPIT_COLOR_MODE_M3_DYNAMIC)
        }
        editor.apply()
    }

    fun applyColorModeToAllSurfaces(
        context: Context,
        prefs: SharedPreferences,
        mode: String
    ) {
        val editor = prefs.edit()
        // 1. Global HUD
        editor.putString(KEY_HUD_COLOR_MODE, mode)
        editor.putBoolean(KEY_HUD_USE_CENTRAL_THEME, mode != COCKPIT_COLOR_MODE_M3_DYNAMIC)

        // 2. All HUD color mode keys in prefs
        for (key in prefs.all.keys) {
            if (key.startsWith("pref_macro_hud_color_mode_") || key.startsWith("pref_hud_color_mode_")) {
                editor.putString(key, mode)
            }
        }
        // Explicitly write common scrubber tokens
        val standardTokens = listOf(
            "system_volume", "system_brightness", "system_screen_timeout",
            "system_scroll_scrub", "scrub_volume", "scrub_brightness", "system_media_seek"
        )
        for (token in standardTokens) {
            editor.putString("pref_hud_color_mode_$token", mode)
        }

        // 3. Cockpit
        editor.putString(KEY_COCKPIT_COLOR_MODE, mode)

        // 4. Category Cruise
        editor.putString(KEY_CATEGORY_CRUISE_COLOR_MODE, mode)

        // 5. Trackpad Left & Right
        editor.putString(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_COLOR_MODE_LEFT, mode)
        editor.putString(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_COLOR_MODE_RIGHT, mode)

        // 6. Astrogation Airlock
        editor.putString(KEY_CONSCIOUS_AIRLOCK_COLOR_MODE, mode)

        editor.apply()

        CockpitGimbalConfigCache.flush()
        try {
            com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reloadPreferences()
        } catch (e: Exception) {
            logSwallowed("LightspeedPreferences", "ApplyAllReloadService", e)
        }
        try {
            com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
        } catch (e: Exception) {
            logSwallowed("LightspeedPreferences", "ApplyAllReloadBot", e)
        }
        try {
            com.sbf.lightspeed.LightspeedCruiseOverlay.instance?.invalidate()
        } catch (e: Exception) {
            logSwallowed("LightspeedPreferences", "ApplyAllInvalidateCruise", e)
        }
    }
    const val KEY_VOLUME_SHOW_NATIVE_SLIDER = "pref_volume_show_native_slider"
    const val KEY_BRIGHTNESS_SCRUB_STEP = "pref_brightness_scrub_step"
    const val KEY_BRIGHTNESS_SCRUB_RESOLUTION = "pref_brightness_scrub_resolution"
    const val KEY_BRIGHTNESS_SCRUB_ACCELERATION_ENABLED = "pref_brightness_scrub_acceleration_enabled"
    const val KEY_BRIGHTNESS_SCRUB_ACCELERATION_RATE = "pref_brightness_scrub_acceleration_rate"
    const val KEY_VOLUME_SCRUB_STEP = "pref_volume_scrub_step"
    const val KEY_VOLUME_SCRUB_RESOLUTION = "pref_volume_scrub_resolution"
    const val KEY_HUD_STYLE_DEFAULT = "pref_macro_hud_style_default"
    const val DEFAULT_HUD_STYLE = "signature_auto"

    // Power Button Safety & Experimental Labs Keys
    const val KEY_POWER_SINGLE_PRESS_UNLOCKED = "pref_power_single_press_unlocked"
    const val KEY_SUPPRESS_DEEP_ACTIVITY_WARNING = "pref_suppress_deep_activity_warning"
    const val KEY_PICKER_PINNED_APPS = "pref_picker_pinned_apps"
    const val KEY_WIDGET_PICKER_PINNED_APPS = "pref_widget_picker_pinned_apps"
    const val KEY_SYSTEM_ACCORDION_MODE = "pref_picker_system_accordion_mode"
    const val KEY_EXPANDED_SUBSECTIONS = "pref_picker_expanded_subsections"
    const val KEY_SECTION_EXPERIMENTAL_LABS_EXPANDED = "pref_section_experimental_labs_expanded"
    const val KEY_SECTION_SYNTHETIC_GRAVITY_EXPANDED = "pref_section_synthetic_gravity_expanded"
    const val KEY_SYNTHETIC_GRAVITY_ENABLED = "pref_synthetic_gravity_enabled"
    const val KEY_SECTION_SENSOR_DECK_EXPANDED = "pref_section_statusbar_expanded"
    const val KEY_SECTION_STATUSBAR_EXPANDED = KEY_SECTION_SENSOR_DECK_EXPANDED
    const val KEY_SECTION_LEFT_UNIFIED_EXPANDED = "pref_section_left_unified_expanded"
    const val KEY_SECTION_LEFT_TOP_EXPANDED = "pref_section_left_top_expanded"
    const val KEY_SECTION_LEFT_CENTER_EXPANDED = "pref_section_left_center_expanded"
    const val KEY_SECTION_LEFT_BOTTOM_EXPANDED = "pref_section_left_bottom_expanded"
    const val KEY_SECTION_TELEMETRY_EXPANDED = "pref_section_telemetry_expanded"
    const val KEY_SECTION_TACTICAL_HARDWARE_EXPANDED = "pref_section_tactical_hardware_expanded"
    const val KEY_SECTION_REFUELING_EXPANDED = "pref_section_refueling_expanded"
    const val KEY_SECTION_BACKUP_EXPANDED = "pref_section_backup_expanded"

    // --- Search Hub (Nightly) ---
    /** Top hidden overscroll slot: "search_hub", "central_command" or "app:<package>". */
    const val KEY_OVERSCROLL_TOP_SLOT = "pref_overscroll_top_slot"
    /** Bottom hidden overscroll slot: "search_hub", "central_command" or "app:<package>". */
    const val KEY_OVERSCROLL_BOTTOM_SLOT = "pref_overscroll_bottom_slot"
    /** Vertical history placement: "off", "top" or "bottom". */
    const val KEY_SEARCH_HISTORY_MODE = "pref_search_history_mode"
    /** Comma-separated engine ids the user toggled ON (absent = catalog defaults). */
    const val KEY_SEARCH_ENGINES_ENABLED = "pref_search_engines_enabled"
    /** JSON array of user-defined engines (id, name, alias, url template with {q}). */
    const val KEY_SEARCH_CUSTOM_ENGINES = "pref_search_custom_engines"
    /** JSON object engineId -> target package ("" = default browser, "chooser" = system chooser). */
    const val KEY_SEARCH_ENGINE_TARGETS = "pref_search_engine_targets"
    /** Default target browser package for web engines ("" = system default, "chooser" = chooser). */
    const val KEY_SEARCH_TARGET_BROWSER = "pref_search_target_browser"
    /** Wheel startup mode: "last" (last used engine) or "favorite". */
    const val KEY_SEARCH_WHEEL_MODE = "pref_search_wheel_mode"
    const val KEY_SEARCH_FAVORITE_ENGINE = "pref_search_favorite_engine"
    const val KEY_SEARCH_LAST_ENGINE = "pref_search_last_engine"
    /** Calendar IDs selected for Search Hub Agenda (empty set = all visible device calendars). */
    const val KEY_SEARCH_AGENDA_CALENDAR_IDS = "pref_search_agenda_calendar_ids"
    const val KEY_SEARCH_SECONDARY_CALENDAR = "pref_search_secondary_calendar"
    /** Recurring calendar event IDs locally hidden from Search Hub Agenda after moving to Habits. */
    const val KEY_SEARCH_HIDDEN_AGENDA_EVENT_IDS = "pref_search_hidden_agenda_event_ids"
    /** Actions tab sort mode: "due_time", "type", "newest", or "alpha". */
    const val KEY_SEARCH_ACTIONS_SORT = "pref_search_actions_sort"
    /** Notes tab sort mode: "modified", "created", "alpha", or "custom". */
    const val KEY_SEARCH_NOTES_SORT = "pref_search_notes_sort"
    /** Ordered list of note file names for Notes tab Custom sort mode (JSON array). */
    const val KEY_SEARCH_NOTES_CUSTOM_ORDER = "pref_search_notes_custom_order"
    /** Expanded engine category IDs in Search Hub Settings (empty set = all collapsed by default). */
    const val KEY_SEARCH_EXPANDED_CATEGORIES = "pref_search_expanded_categories"
    /** Optional custom website or `{query}`/`{q}` URL launched via Android Custom Tabs. */
    const val KEY_SEARCH_CUSTOM_TARGET_URL = "pref_search_custom_target_url"
    const val KEY_SECTION_SYSTEM_OVERRIDES_EXPANDED = "pref_section_system_overrides_expanded"
    const val KEY_SECTION_ASTROGATION_AIRLOCK_EXPANDED = "pref_section_astrogation_airlock_expanded"
    const val KEY_SECTION_SONIC_DECK_EXPANDED = "pref_section_sonic_deck_expanded"
    const val KEY_SECTION_VISTA_DECK_EXPANDED = "pref_section_vista_deck_expanded"
    const val KEY_SECTION_CENTER_EXPANDED = "pref_section_center_expanded"
    const val KEY_SECTION_TOP_EXPANDED = "pref_section_top_expanded"
    const val KEY_SECTION_BOTTOM_EXPANDED = "pref_section_bottom_expanded"
    const val KEY_SECTION_RIGHT_UNIFIED_EXPANDED = "pref_section_right_unified_expanded"
    const val KEY_CORE_COOLING_ENABLED = "pref_core_cooling_enabled"
    const val KEY_CORE_COOLING_SCHEDULE = "pref_core_cooling_schedule"
    const val KEY_CORE_COOLING_DAY_OF_WEEK = "pref_core_cooling_day_of_week"
    const val KEY_CORE_COOLING_HOUR = "pref_core_cooling_hour"
    const val KEY_CORE_COOLING_LAST_TRIGGER = "pref_core_cooling_last_trigger"
    const val KEY_SUB_CORE_COOLING_LABS = "pref_sub_core_cooling_labs"
    const val KEY_INFINIX_STANDBY_DISMISSED = "pref_infinix_standby_dismissed"
    const val KEY_INFINIX_STANDBY_WARNING_DEMOTED = "pref_infinix_standby_warning_demoted"
    const val KEY_ORBITAL_CAPSULE_ENABLED = "pref_orbital_capsule_enabled"
    const val KEY_SONIC_DECK_ENABLED = "pref_sonic_deck_enabled"
    const val KEY_SONIC_DECK_LEFT_ENABLED = "pref_sonic_deck_left_enabled"
    const val KEY_SONIC_DECK_RIGHT_ENABLED = "pref_sonic_deck_right_enabled"
    const val KEY_SONIC_POWER_WARNING_DISMISSED = "pref_sonic_power_warning_dismissed"
    const val KEY_VISTA_DECK_ENABLED = "pref_vista_deck_enabled"
    const val KEY_VISTA_DECK_LEFT_ENABLED = "pref_vista_deck_left_enabled"
    const val KEY_VISTA_DECK_RIGHT_ENABLED = "pref_vista_deck_right_enabled"
    const val KEY_CUSTOM_VOLUME_HUD_ENABLED = "pref_custom_volume_hud_enabled"
    const val KEY_PER_APP_VOLUME_PREFIX = "pref_app_vol_"
    const val KEY_SONIC_VOCAL_BOOST = "pref_sonic_vocal_boost"
    const val KEY_SONIC_BACKGROUND_MUFFLE = "pref_sonic_background_muffle"
    const val KEY_SONIC_VOICE_ISOLATION_ENABLED = "pref_sonic_voice_isolation_enabled"
    const val KEY_SONIC_CHANNEL_ROUTING_PREFIX = "pref_sonic_channel_route_"
    const val KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX = "pref_sonic_audio_focus_"
    const val KEY_SONIC_LOCK_KEEP_PLAYING_ON_MIC_PREFIX = "pref_sonic_lock_mic_"
    const val KEY_SONIC_LOCK_MIC_HEADPHONES_ONLY_PREFIX = "pref_sonic_lock_mic_hp_"
    const val KEY_SONIC_PINNED_APPS = "pref_sonic_pinned_apps"
    const val KEY_SONIC_IGNORED_APPS = "pref_sonic_ignored_apps"
    const val KEY_SONIC_ROUTING_BYPASS_WARNING_DISMISSED = "pref_sonic_routing_bypass_warning_dismissed"

    // Display, Eye Care, Smart Pixels & Mindful Airlock
    const val KEY_EXTRA_DIM_ENABLED = "pref_extra_dim_enabled"
    const val KEY_EXTRA_DIM_LEVEL = "pref_extra_dim_level"
    const val KEY_STAY_ON_WHILE_CHARGING = "pref_stay_on_while_charging"
    const val KEY_EYE_CARE_ENABLED = "pref_eye_care_enabled"
    const val KEY_EYE_CARE_TEMP = "pref_eye_care_temp"
    const val KEY_EYE_CARE_MODE = "pref_eye_care_mode"
    const val KEY_BRIGHTNESS_PRESERVE_AUTO_MODE = "pref_brightness_preserve_auto_mode"
    const val KEY_BRIGHTNESS_SENSOR_OFFSET_PCT = "pref_brightness_sensor_offset_pct"
    const val KEY_VIDEO_OVERRIDE_PACKAGES = "pref_video_override_packages"
    const val KEY_EYE_REST_REMINDER_ENABLED = "pref_eye_rest_reminder_enabled"
    const val KEY_EYE_REST_INTERVAL_MIN = "pref_eye_rest_interval_min"
    const val KEY_EYE_REST_STRENGTH = "pref_eye_rest_strength"
    const val KEY_EYE_REST_TITLE = "pref_eye_rest_title"
    const val KEY_EYE_REST_SUBTITLE = "pref_eye_rest_subtitle"
    const val KEY_SMART_PIXELS_ENABLED = "pref_smart_pixels_enabled"
    const val KEY_SMART_PIXELS_PATTERN = "pref_smart_pixels_pattern"
    const val KEY_SMART_PIXELS_DISABLE_ON_CAST = "pref_smart_pixels_disable_on_cast"
    const val KEY_SMART_PIXELS_BLOCK_SIZE = "pref_smart_pixels_block_size"
    const val KEY_CONSCIOUS_AIRLOCK_ENABLED = "pref_conscious_airlock_enabled"
    const val KEY_CONSCIOUS_DELAY_PACKAGES = "pref_conscious_delay_packages"
    const val KEY_CONSCIOUS_AIRLOCK_ABORT_MODE = "pref_conscious_airlock_abort_mode"
    const val KEY_CONSCIOUS_AIRLOCK_COLOR_MODE = "pref_conscious_airlock_color_mode"
    const val KEY_CONSCIOUS_AIRLOCK_WINDOW_MODE = "pref_conscious_airlock_window_mode"
    const val KEY_CONSCIOUS_AIRLOCK_GRACE_ENABLED = "pref_conscious_airlock_grace_enabled"
    const val KEY_CONSCIOUS_AIRLOCK_GRACE_MINUTES = "pref_conscious_airlock_grace_minutes"
    const val KEY_CONSCIOUS_AIRLOCK_BYPASS_CUSTOM_TABS = "pref_conscious_airlock_bypass_custom_tabs"
    const val KEY_CONSCIOUS_AIRLOCK_BYPASS_PWAS = "pref_conscious_airlock_bypass_pwas"
    const val KEY_CONSCIOUS_AIRLOCK_BYPASS_CHAT_BUBBLES = "pref_conscious_airlock_bypass_chat_bubbles"
    const val KEY_CONSCIOUS_AIRLOCK_STYLE = "pref_conscious_airlock_style"
    const val KEY_CONSCIOUS_AIRLOCK_DURATION_SECONDS = "pref_conscious_airlock_duration_seconds"
    const val AIRLOCK_STYLE_STANDARD = "standard"
    const val AIRLOCK_STYLE_MEDITATIVE = "meditative"
    const val AIRLOCK_STYLE_EVENT_HORIZON = "event_horizon"
    const val AIRLOCK_STYLE_MONOLITH = "monolith"
    const val DEFAULT_AIRLOCK_STYLE = AIRLOCK_STYLE_MEDITATIVE
    const val DEFAULT_AIRLOCK_DURATION_SECONDS = 5
    const val MIN_AIRLOCK_DURATION_SECONDS = 3
    const val MAX_AIRLOCK_DURATION_SECONDS = 30
    const val DEFAULT_AIRLOCK_GRACE_MINUTES = 10
    val AIRLOCK_GRACE_PRESET_MINUTES = intArrayOf(2, 5, 10, 15, 30)
    const val AIRLOCK_ABORT_MODE_CLOSE_APP = "close_app"
    const val AIRLOCK_ABORT_MODE_GO_HOME = "go_home"
    const val AIRLOCK_WINDOW_MODE_FIXED_TODAY = "fixed_today"
    const val AIRLOCK_WINDOW_MODE_ROLLING_24H = "rolling_24h"

    data class AirlockStyleSpec(
        val id: String,
        val labelRes: Int,
        val freeTier: Boolean
    )

    val AIRLOCK_STYLE_SPECS: List<AirlockStyleSpec> = listOf(
        AirlockStyleSpec(AIRLOCK_STYLE_MEDITATIVE, com.sbf.lightspeed.R.string.airlock_style_meditative, freeTier = true),
        AirlockStyleSpec(AIRLOCK_STYLE_STANDARD, com.sbf.lightspeed.R.string.airlock_style_standard, freeTier = true),
        AirlockStyleSpec(AIRLOCK_STYLE_EVENT_HORIZON, com.sbf.lightspeed.R.string.airlock_style_event_horizon, freeTier = false),
        AirlockStyleSpec(AIRLOCK_STYLE_MONOLITH, com.sbf.lightspeed.R.string.airlock_style_monolith, freeTier = false)
    )

    fun getAirlockStyle(
        prefs: android.content.SharedPreferences,
        isInfinityUnlocked: Boolean = true
    ): String {
        val raw = prefs.getString(KEY_CONSCIOUS_AIRLOCK_STYLE, DEFAULT_AIRLOCK_STYLE)
            ?: DEFAULT_AIRLOCK_STYLE
        val spec = AIRLOCK_STYLE_SPECS.firstOrNull { it.id == raw } ?: return DEFAULT_AIRLOCK_STYLE
        return if (spec.freeTier || isInfinityUnlocked) spec.id else DEFAULT_AIRLOCK_STYLE
    }

    fun getAirlockDurationSeconds(prefs: android.content.SharedPreferences): Int =
        prefs.getInt(KEY_CONSCIOUS_AIRLOCK_DURATION_SECONDS, DEFAULT_AIRLOCK_DURATION_SECONDS)
            .coerceIn(MIN_AIRLOCK_DURATION_SECONDS, MAX_AIRLOCK_DURATION_SECONDS)

    fun isAirlockGraceEnabled(prefs: android.content.SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CONSCIOUS_AIRLOCK_GRACE_ENABLED, true)

    fun getAirlockGraceMinutes(prefs: android.content.SharedPreferences): Int =
        prefs.getInt(KEY_CONSCIOUS_AIRLOCK_GRACE_MINUTES, DEFAULT_AIRLOCK_GRACE_MINUTES).coerceIn(1, 60)

    fun getAirlockGracePeriodMs(prefs: android.content.SharedPreferences): Long =
        if (isAirlockGraceEnabled(prefs)) getAirlockGraceMinutes(prefs).toLong() * 60_000L else 0L

    fun isAirlockCustomTabsBypassed(prefs: android.content.SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CONSCIOUS_AIRLOCK_BYPASS_CUSTOM_TABS, true)

    fun isAirlockPwasBypassed(prefs: android.content.SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CONSCIOUS_AIRLOCK_BYPASS_PWAS, true)

    fun isAirlockChatBubblesBypassed(prefs: android.content.SharedPreferences): Boolean =
        prefs.getBoolean(KEY_CONSCIOUS_AIRLOCK_BYPASS_CHAT_BUBBLES, true)

    // Haptics Customization & Profiles
    const val KEY_HAPTIC_PROFILE = "pref_haptic_profile"
    const val KEY_CRUISE_HAPTICS = "pref_cruise_haptics"
    const val KEY_GESTURE_SCRUB_HAPTICS = "pref_gesture_scrub_haptics"
    const val KEY_HAPTIC_COOLDOWN_MS = "pref_haptic_cooldown_ms"
    const val DEFAULT_HAPTIC_COOLDOWN_MS = 20
    const val KEY_DEFLECTOR_HAPTICS = "pref_deflector_haptics"
    const val KEY_HAPTIC_DEFLECTOR_TAP = "pref_haptic_deflector_tap"
    const val KEY_HAPTIC_DEFLECTOR_SWIPE = "pref_haptic_deflector_swipe"
    const val KEY_HAPTIC_DEFLECTOR_TWOSTEP = "pref_haptic_deflector_twostep"
    const val KEY_HAPTIC_DEFLECTOR_REBOUND = "pref_haptic_deflector_rebound"
    const val KEY_HAPTIC_DEFLECTOR_HOLD = "pref_haptic_deflector_hold"
    const val KEY_HAPTIC_DEFLECTOR_DEEP_PULL = "pref_haptic_deflector_deep_pull"
    const val KEY_CENTRAL_COMMAND_HAPTICS = "pref_central_command_haptics"
    const val KEY_COCKPIT_HAPTICS = "pref_cockpit_haptics"
    const val KEY_COCKPIT_GEAR_JUMP_HAPTICS = "pref_cockpit_gear_jump_haptics"
    const val KEY_CRUISE_CATEGORY_HAPTICS = "pref_cruise_category_haptics"
    const val KEY_CRUISE_LAYER_JUMP_HAPTICS = "pref_cruise_layer_jump_haptics"
    const val KEY_CRUISE_APP_FOCUS_HAPTICS = "pref_cruise_app_focus_haptics"
    const val KEY_SEARCH_HUB_HAPTICS_FOLLOW_CC = "pref_search_hub_haptics_follow_cc"
    const val KEY_SEARCH_HUB_HAPTICS = "pref_search_hub_haptics"

    // Space Pods Tactical Floating Deck
    const val KEY_SPACE_PODS_ENABLED = "pref_space_pods_enabled"
    const val KEY_SPACE_POD_COUNT = "pref_space_pod_count"
    const val KEY_SPACE_POD_SIZE_DP = "pref_space_pod_size_dp"
    const val KEY_SPACE_POD_ALPHA = "pref_space_pod_alpha"
    const val KEY_SPACE_POD_SHAPE = "pref_space_pod_shape"
    const val KEY_SPACE_POD_AUTOCLICK_INTERVAL_MS = "pref_space_pod_autoclick_interval_ms"

    const val KEY_STATUSBAR_SWIPE_DOWN_NOTIFICATIONS = "pref_statusbar_swipe_down_notifications"

    // Tab Accordion Display Profiles & Blueprint Keys
    const val KEY_TAB_ACCORDION_MODE_0 = "pref_tab_accordion_mode_0"
    const val KEY_TAB_PINNED_ACCORDION_0 = "pref_tab_pinned_accordion_0"
    const val KEY_TAB_SECTION_ORDER_0 = "pref_tab_section_order_0"
    const val KEY_TAB_ACCORDION_MODE_1 = "pref_tab_accordion_mode_1"
    const val KEY_TAB_PINNED_ACCORDION_1 = "pref_tab_pinned_accordion_1"
    const val KEY_TAB_SECTION_ORDER_1 = "pref_tab_section_order_1"
    const val KEY_TAB_ACCORDION_MODE_2 = "pref_tab_accordion_mode_2"
    const val KEY_TAB_PINNED_ACCORDION_2 = "pref_tab_pinned_accordion_2"
    const val KEY_TAB_SECTION_ORDER_2 = "pref_tab_section_order_2"

    const val KEY_SUB_ORDER_UNIFIED = "pref_sub_order_unified"
    const val KEY_SUB_ORDER_LEFT_UNIFIED = "pref_sub_order_left_unified"
    const val KEY_SUB_PINNED_UNIFIED = "pref_sub_pinned_unified"
    const val KEY_SUB_PINNED_LEFT_UNIFIED = "pref_sub_pinned_left_unified"

    // Back Tap Gesture Keys
    const val KEY_BACK_TAP_ENABLED = "pref_back_tap_enabled"
    const val KEY_BACK_TAP_SCOPE = "pref_back_tap_scope"
    const val KEY_BACK_TAP_THRESHOLD = "pref_back_tap_threshold"
    const val KEY_BACK_TAP_DOUBLE = "pref_back_tap_double"
    const val KEY_BACK_TAP_TRIPLE = "pref_back_tap_triple"

    // Shared Hardware Cutout & Punch-Hole Calibration Keys
    const val KEY_HARDWARE_CUTOUT_WIDTH = "pref_hardware_cutout_width"
    const val KEY_HARDWARE_CUTOUT_OFFSET_X = "pref_hardware_cutout_offset_x"
    const val KEY_HARDWARE_CUTOUT_OFFSET_Y = "pref_hardware_cutout_offset_y"

    const val KEY_NOTCH_CAPSULE_ORIENTATION_MODE = "pref_notch_capsule_orientation_mode"
    const val KEY_NOTCH_MARQUEE_ENABLED = "pref_notch_marquee_enabled"
    const val KEY_NOTCH_MARQUEE_SPEED = "pref_notch_marquee_speed"
    const val KEY_NOTCH_MARQUEE_INITIAL_DELAY = "pref_notch_marquee_initial_delay"
    const val KEY_NOTCH_MAX_CAPSULE_WIDTH = "pref_notch_max_capsule_width"
    const val KEY_NOTCH_TEXT_SCROLL_MODE = "pref_notch_text_scroll_mode"
    const val KEY_NOTCH_TEXT_TRUNCATE_ANCHOR = "pref_notch_text_truncate_anchor"

    // Media Actions, Hold Duration & Gravity Engine Keys
    const val KEY_MEDIA_SKIP_SECONDS = "pref_media_skip_seconds"
    const val KEY_MEDIA_SKIP_FORWARD_SECONDS = "pref_media_skip_forward_seconds"
    const val KEY_MEDIA_SKIP_BACKWARD_SECONDS = "pref_media_skip_backward_seconds"
    const val KEY_MEDIA_SCRUB_STEP_SEC = "pref_media_scrub_step_sec"
    const val KEY_MEDIA_SCRUB_ACCEL_ENABLED = "pref_media_scrub_accel_enabled"
    const val KEY_GESTURE_HOLD_DURATION_MS = "pref_gesture_hold_duration_ms"
    const val DEFAULT_GESTURE_HOLD_DURATION_MS = 300
    const val KEY_GRAVITY_ENFORCEMENT_ENGINE = "pref_gravity_enforcement_engine"
    const val GRAVITY_ENGINE_DUAL_HYBRID = "dual_hybrid"
    const val GRAVITY_ENGINE_SYSTEM_SETTINGS = "system_settings"
    const val GRAVITY_ENGINE_WINDOW_ANCHOR = "window_anchor"
    const val KEY_GRAVITY_HUD_STYLE = "pref_gravity_hud_style"
    const val GRAVITY_HUD_STYLE_CANOPY = "canopy_droppod"
    const val GRAVITY_HUD_STYLE_SIGNATURE = "signature_gravity_gyro"
    const val GRAVITY_HUD_STYLE_ALPHA_SHADE = "signature_gravity_shade"
    const val DEFAULT_GRAVITY_HUD_STYLE = GRAVITY_HUD_STYLE_ALPHA_SHADE

    // Vista Deck Overdrive Refresh Rate & Per-App Tactical Telemetry HUD Keys
    const val KEY_VISTA_SUB_TELEMETRY_EXPANDED = "pref_vista_sub_telemetry_expanded"
    const val KEY_OVERDRIVE_TARGET_HZ = "pref_overdrive_target_hz"
    const val KEY_OVERDRIVE_FLOOR_MODE = "pref_overdrive_floor_mode"
    const val OVERDRIVE_FLOOR_ADAPTIVE = "adaptive"
    const val OVERDRIVE_FLOOR_LOCKED = "locked"
    const val KEY_TELEMETRY_HUD_ENABLED = "pref_telemetry_hud_enabled"
    const val KEY_TELEMETRY_HUD_PACKAGES = "pref_telemetry_hud_packages"
    const val KEY_TELEMETRY_HUD_SHOW_FPS = "pref_telemetry_hud_show_fps"
    const val KEY_TELEMETRY_HUD_SHOW_CPU = "pref_telemetry_hud_show_cpu"
    const val KEY_TELEMETRY_HUD_SHOW_TEMP = "pref_telemetry_hud_show_temp"
    const val KEY_TELEMETRY_HUD_SHOW_RAM = "pref_telemetry_hud_show_ram"
    const val KEY_TELEMETRY_HUD_SHOW_BAT = "pref_telemetry_hud_show_bat"
    const val KEY_TELEMETRY_HUD_SHOW_WATT = "pref_telemetry_hud_show_watt"
    const val KEY_TELEMETRY_HUD_POS_X = "pref_telemetry_hud_pos_x"
    const val KEY_TELEMETRY_HUD_POS_Y = "pref_telemetry_hud_pos_y"
    const val KEY_TELEMETRY_HUD_POS_X_LANDSCAPE = "pref_telemetry_hud_pos_x_landscape"
    const val KEY_TELEMETRY_HUD_POS_Y_LANDSCAPE = "pref_telemetry_hud_pos_y_landscape"

    fun telemetryHudPosKeys(isLandscape: Boolean): Pair<String, String> =
        if (isLandscape) KEY_TELEMETRY_HUD_POS_X_LANDSCAPE to KEY_TELEMETRY_HUD_POS_Y_LANDSCAPE
        else KEY_TELEMETRY_HUD_POS_X to KEY_TELEMETRY_HUD_POS_Y
    const val KEY_TELEMETRY_HUD_STYLE = "pref_telemetry_hud_style"
    const val KEY_TELEMETRY_HUD_COMPACT = "pref_telemetry_hud_compact"
    const val KEY_TELEMETRY_HUD_THRUSTERS_ENABLED = "pref_telemetry_hud_thrusters_enabled"
    const val KEY_TELEMETRY_HUD_HIDE_HANDLES = "pref_telemetry_hud_hide_handles"
    const val KEY_TELEMETRY_HUD_FONT = "pref_telemetry_hud_font"
    const val KEY_TELEMETRY_HUD_SCALE = "pref_telemetry_hud_scale"
    const val DEFAULT_TELEMETRY_HUD_STYLE = "alpha_shade"
    const val DEFAULT_TELEMETRY_HUD_FONT = "system_default"
    const val DEFAULT_TELEMETRY_HUD_SCALE = 100
    const val KEY_CLOAK_RESET_REFRESH_RATE = "pref_cloak_reset_refresh_rate"

    // Category Cruise Per-Category Top HUD Strip & Custom Icon Lists Keys
    const val KEY_CATEGORY_HUD_ITEMS_PREFIX = "pref_category_hud_items_"
    const val KEY_CATEGORY_HUD_WIDGET_CONFIG_PREFIX = "pref_category_hud_widget_config_"
    const val KEY_CATEGORY_HUD_MODE_PREFIX = "pref_category_hud_mode_"
    const val KEY_CATEGORY_HUD_WIDGET_ID_PREFIX = "pref_category_hud_widget_id_"
    const val KEY_CATEGORY_HUD_WIDGET_LABEL_PREFIX = "pref_category_hud_widget_label_"
    const val KEY_CATEGORY_HUD_WIDGET_PKG_PREFIX = "pref_category_hud_widget_pkg_"
    const val KEY_CATEGORY_HUD_SLOT2_MODE_PREFIX = "pref_category_hud_slot2_mode_"
    const val KEY_CATEGORY_HUD_SLOT2_WIDGET_ID_PREFIX = "pref_category_hud_slot2_widget_id_"
    const val KEY_CATEGORY_HUD_SLOT2_WIDGET_LABEL_PREFIX = "pref_category_hud_slot2_widget_label_"
    const val KEY_CATEGORY_HUD_SLOT2_WIDGET_PKG_PREFIX = "pref_category_hud_slot2_widget_pkg_"
    const val KEY_CATEGORY_HUD_SLOT2_TIME_SPAN_PREFIX = "pref_category_hud_slot2_time_span_"
    const val KEY_CATEGORY_HUD_SLOT2_TIME_SCOPE_PREFIX = "pref_category_hud_slot2_time_scope_"
    const val KEY_CATEGORY_HUD_SLOT2_BATTERY_MODE_PREFIX = "pref_category_hud_slot2_bat_mode_"
    const val KEY_CATEGORY_HUD_SLOT2_BATTERY_SPAN_PREFIX = "pref_category_hud_slot2_bat_span_"
    const val KEY_CATEGORY_HUD_SLOT2_PRIVACY_VIEW_PREFIX = "pref_category_hud_slot2_privacy_view_"
    const val KEY_CATEGORY_HUD_TIME_SPAN = "pref_category_hud_time_span"
    const val KEY_CATEGORY_HUD_TIME_SPAN_PREFIX = "pref_category_hud_time_span_"
    const val KEY_CATEGORY_HUD_TIME_SCOPE = "pref_category_hud_time_scope"
    const val KEY_CATEGORY_HUD_TIME_SCOPE_PREFIX = "pref_category_hud_time_scope_"
    const val KEY_CATEGORY_HUD_BATTERY_MODE = "pref_category_hud_battery_mode"
    const val KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX = "pref_category_hud_battery_mode_"
    const val KEY_CATEGORY_HUD_BATTERY_SPAN = "pref_category_hud_battery_span"
    const val KEY_CATEGORY_HUD_BATTERY_SPAN_PREFIX = "pref_category_hud_battery_span_"
    const val KEY_CATEGORY_HUD_PRIVACY_VIEW = "pref_category_hud_privacy_view"
    const val KEY_CATEGORY_HUD_PRIVACY_VIEW_PREFIX = "pref_category_hud_privacy_view_"
    const val KEY_HUD_INSIDE_CATEGORY_ONLY = "pref_hud_inside_category_only"
    const val KEY_CATEGORY_HUD_INSIDE_ONLY_PREFIX = "pref_category_hud_inside_only_"
    const val KEY_CATEGORY_HUD_CORNER_RADIUS_DP = "pref_category_hud_corner_radius_dp"
    const val DEFAULT_CATEGORY_HUD_CORNER_RADIUS_DP = 12
    const val KEY_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE = "pref_category_cruise_launch_spark_style"
    const val DEFAULT_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE = "photon_burst"
    const val KEY_CATEGORY_HUD_GAP_DP = "pref_category_hud_gap_dp"
    const val DEFAULT_CATEGORY_HUD_GAP_DP = 8
    const val KEY_CATEGORY_HUD_OPACITY_PERCENT = "pref_category_hud_opacity_percent"
    const val DEFAULT_CATEGORY_HUD_OPACITY_PERCENT = 100
    const val KEY_CATEGORY_HUD_PAD_LEFT_DP = "pref_category_hud_pad_left_dp"
    const val KEY_CATEGORY_HUD_PAD_TOP_DP = "pref_category_hud_pad_top_dp"
    const val KEY_CATEGORY_HUD_PAD_RIGHT_DP = "pref_category_hud_pad_right_dp"
    const val KEY_CATEGORY_HUD_PAD_BOTTOM_DP = "pref_category_hud_pad_bottom_dp"
    const val KEY_FIREWALL_BLOCKED_PACKAGES = "pref_firewall_blocked_packages"
    const val KEY_FIREWALL_LAN_BLOCKED_PACKAGES = "pref_firewall_lan_blocked_packages"
    const val KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES = "pref_firewall_bg_data_blocked_packages"
    const val KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES = "pref_firewall_all_bg_blocked_packages"
    const val KEY_PRIVACY_MUTED_CHECKS = "pref_privacy_muted_checks"
    const val KEY_VITALS_SHOW_SYSTEM = "pref_vitals_show_system"
    const val KEY_CUSTOM_ICON_LISTS_JSON = "pref_custom_icon_lists_json"
    const val KEY_TIMELINE_COUNTDOWN_ENABLED = "pref_timeline_countdown_enabled"
    const val KEY_TIMELINE_COUNTDOWN_TITLE = "pref_timeline_countdown_title"
    const val KEY_TIMELINE_COUNTDOWN_START_MS = "pref_timeline_countdown_start_ms"
    const val KEY_TIMELINE_COUNTDOWN_TARGET_MS = "pref_timeline_countdown_target_ms"
    const val KEY_TIMELINE_COUNTDOWN_SOURCE = "pref_timeline_countdown_source"
    const val KEY_TIMELINE_COUNTDOWN_CALENDAR_IDS = "pref_timeline_countdown_calendar_ids"
    const val KEY_TIMELINE_COUNTDOWN_SLOT_PREFIX = "pref_timeline_countdown_slot_"
    const val KEY_SCREEN_TIME_IGNORED_PACKAGES = "pref_screen_time_ignored_packages"
    const val KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES = "pref_screen_time_local_ignored_packages"
    const val KEY_SCREEN_TIME_DEVICE_IGNORES_JSON = "pref_screen_time_device_ignores_json"
    const val KEY_SCREEN_TIME_RECOMMENDED_EXCLUDED = "pref_screen_time_recommended_excluded"
    const val KEY_LEFT_DEFLECTOR_EXCLUDED_APPS = "pref_left_deflector_excluded_apps"
    const val KEY_RIGHT_DEFLECTOR_EXCLUDED_APPS = "pref_right_deflector_excluded_apps"
    const val KEY_LEFT_DEFLECTOR_RESTORE_NATIVE_BACK = "pref_left_deflector_restore_native_back"
    const val KEY_RIGHT_DEFLECTOR_RESTORE_NATIVE_BACK = "pref_right_deflector_restore_native_back"
    const val KEY_STATUSBAR_SENSOR_EXCLUDED_APPS = "pref_statusbar_sensor_excluded_apps"
    const val KEY_BOTTOM_SENSOR_EXCLUDED_APPS = "pref_bottom_sensor_excluded_apps"
    const val KEY_SAF_SYNC_PENDING_DIRTY = "pref_saf_sync_pending_dirty"
    const val KEY_CATEGORY_HUD_TIME_DEVICE_PREFIX = "pref_category_hud_time_device_"
    const val KEY_CATEGORY_HUD_SLOT2_TIME_DEVICE_PREFIX = "pref_category_hud_slot2_time_device_"
    const val KEY_SCREEN_TIME_WEEK_CYCLE_MODE = "pref_screen_time_week_cycle_mode"
    const val WEEK_CYCLE_FOLLOW_DEVICE = "follow_device"
    const val WEEK_CYCLE_SATURDAY = "saturday"
    const val WEEK_CYCLE_SUNDAY = "sunday"
    const val WEEK_CYCLE_MONDAY = "monday"
    const val WEEK_CYCLE_MONTHLY_7DAY = "monthly_7day"

    // Action Selection Menu: My Lists
    const val KEY_ACTION_CUSTOM_LISTS = "pref_action_custom_lists"

    // Deflector Swipe-Inward Rebound, Finger-Progress Bar & Temporary Action-Swap
    const val KEY_GESTURE_GUIDE_GLOBAL_ENABLED = "pref_gesture_guide_global_enabled"
    const val KEY_ACTION_SWAP_DURATION_SEC = "pref_action_swap_duration_sec"
    const val KEY_ACTION_SWAP_SCOPE = "pref_action_swap_scope"
    const val ACTION_SWAP_SCOPE_DEFLECTORS = "deflectors"
    const val ACTION_SWAP_SCOPE_SENSORS = "sensors"
    const val ACTION_SWAP_SCOPE_BOTH = "both"

    // Habits <-> Rituals & Circadian Wake Anchor
    const val KEY_SEARCH_HABITS_RITUALS_MODE = "pref_search_habits_rituals_mode"
    const val KEY_SEARCH_RITUAL_WAKE_MINUTES = "pref_search_ritual_wake_minutes"
    const val KEY_SEARCH_RITUAL_STATE_UPDATED_AT = "pref_search_ritual_state_updated_at"

    // Central Command 3-Tab Swipe-Inward Quick-Hop & Bot Macro Labels
    const val KEY_CC_QHOP_LEFT_ACCORDION = "pref_central_qhop_left_accordion"
    const val KEY_CC_QHOP_HUD_ACCORDION = "pref_central_qhop_hud_accordion"
    const val KEY_CC_QHOP_RIGHT_ACCORDION = "pref_central_qhop_right_accordion"
    const val KEY_BOT_MACRO_NAME_PREFIX = "pref_bot_macro_name_"

    // Cockpit Gear Sets Icon Size Scale
    const val KEY_GEAR_ICON_SIZE_SCALE = "pref_gear_icon_size_scale"
    const val KEY_VITALS_TEMP_UNIT_FAHRENHEIT = "pref_vitals_temp_unit_fahrenheit"
    const val KEY_VITALS_PEAK_CHARGE_WATTS = "pref_vitals_peak_charge_watts"
    const val KEY_VITALS_MIN_CHARGE_WATTS = "pref_vitals_min_charge_watts"
    const val KEY_VITALS_LAST_UNPLUG_MS = "pref_vitals_last_unplug_ms"
    const val KEY_VITALS_STORAGE_SORT_KEY = "pref_vitals_storage_sort_key"
    const val KEY_VITALS_STORAGE_SORT_REVERSED = "pref_vitals_storage_sort_reversed"
    const val KEY_VITALS_STORAGE_VOLUME_FILTER = "pref_vitals_storage_volume_filter"
    const val KEY_VITALS_STORAGE_SHOW_SYSTEM = "pref_vitals_storage_system_enabled"
    const val KEY_BATTERY_CYCLE_SOURCE = "pref_battery_cycle_source"
    const val KEY_BATTERY_TRACKED_MILLICYCLES = "pref_battery_tracked_millicycles"
    const val KEY_BATTERY_LAST_LEVEL_PCT = "pref_battery_last_level_pct"

    // Supporter Milestone & Post-Update Reminder Keys
    const val KEY_SUPPORTER_REMINDER_OPT_OUT = "pref_supporter_reminder_opt_out"
    const val KEY_SUPPORTER_LAST_SEEN_VERSION = "pref_supporter_last_seen_version"
    const val KEY_SUPPORTER_LAST_SEEN_INSTALL_TIME = "pref_supporter_last_seen_install_time"
    const val KEY_SUPPORTER_FIRST_USE_MS = "pref_supporter_first_use_ms"
    const val KEY_SUPPORTER_SHOWN_7D = "pref_supporter_shown_7d"
    const val KEY_SUPPORTER_SHOWN_30D = "pref_supporter_shown_30d"
    const val KEY_WELCOME_V140_SEEN = "pref_welcome_v140_seen"

    // Widget Engine & Visual Presentation Keys
    const val KEY_WIDGET_THEME_MODE = "pref_widget_theme_mode" // "12_theme", "material_you", "hybrid"
    const val KEY_WIDGET_BACKGROUND_OPACITY = "pref_widget_background_opacity" // float 0.0f .. 1.0f

    // Typed Sub-Section & Interactive Control Preference Keys
    const val KEY_SUB_SWIPE_DOWN_STATUSBAR = "pref_sub_swipe_down_statusbar"
    const val KEY_SUB_GEO_STATUSBAR = "pref_sub_geo_statusbar"
    const val KEY_SUB_SCRUB_STATUSBAR = "pref_sub_scrub_statusbar"
    const val KEY_SUB_GESTURES_STATUSBAR = "pref_sub_gestures_statusbar"
    const val KEY_SUB_BOTTOM_STATUSBAR_EXPANDED = "pref_sub_bottom_statusbar_expanded"
    const val KEY_SUB_BOTTOM_STATUSBAR_GEO = "pref_sub_bottom_statusbar_geo"
    const val KEY_SUB_BOTTOM_STATUSBAR_GESTURES = "pref_sub_bottom_statusbar_gestures"
    const val KEY_SUB_VOLUME_EXPANDED = "pref_sub_volume_expanded"
    const val KEY_SUB_HULLTAP_EXPANDED = "pref_sub_hulltap_expanded"
    const val KEY_SUB_HULLTAP_DIAGNOSTICS_EXPANDED = "pref_sub_hulltap_diagnostics_expanded"
    const val KEY_SUB_NOTCH_MARQUEE = "pref_sub_notch_marquee"
    const val KEY_OEM_NOTCH_NOTICE_DEMOTED = "pref_oem_notch_notice_demoted"
    const val KEY_HAS_SEEN_EDGE_SOVEREIGNTY_TIP = "pref_has_seen_edge_sovereignty_tip"
    const val KEY_DISMISS_EDGE_CONFLICT_CARD = "pref_dismiss_edge_conflict_card"
    const val KEY_SUB_INNER_WATCHDOG_LABS = "pref_sub_inner_watchdog_labs"
    const val KEY_SUB_OUTER_WATCHDOG_LABS = "pref_sub_outer_watchdog_labs"
    const val KEY_SUB_GEO_LEFT_CENTER = "pref_sub_geo_left_center"
    const val KEY_SUB_GEO_LEFT_UNIFIED = "pref_sub_geo_left_unified"
    const val KEY_SUB_SCRUB_LEFT_UNIFIED = "pref_sub_scrub_left_unified"
    const val KEY_SUB_GESTURES_LEFT_UNIFIED = "pref_sub_gestures_left_unified"
    const val KEY_SUB_GEO_LEFT_TOP = "pref_sub_geo_left_top"
    const val KEY_SUB_SCRUB_LEFT_TOP = "pref_sub_scrub_left_top"
    const val KEY_SUB_GESTURES_LEFT_TOP = "pref_sub_gestures_left_top"
    const val KEY_SUB_GEO_LEFT_BOTTOM = "pref_sub_geo_left_bottom"
    const val KEY_SUB_SCRUB_LEFT_BOTTOM = "pref_sub_scrub_left_bottom"
    const val KEY_SUB_GESTURES_LEFT_BOTTOM = "pref_sub_gestures_left_bottom"
    const val KEY_SUB_GEO_CENTER = "pref_sub_geo_center"
    const val KEY_SUB_GEO_RIGHT_UNIFIED = "pref_sub_geo_right_unified"
    const val KEY_SUB_SCRUB_RIGHT_UNIFIED = "pref_sub_scrub_right_unified"
    const val KEY_SUB_GESTURES_RIGHT_UNIFIED = "pref_sub_gestures_right_unified"
    const val KEY_SUB_GEO_TOP = "pref_sub_geo_top"
    const val KEY_SUB_SCRUB_TOP = "pref_sub_scrub_top"
    const val KEY_SUB_GESTURES_TOP = "pref_sub_gestures_top"
    const val KEY_SUB_GEO_BOTTOM = "pref_sub_geo_bottom"
    const val KEY_SUB_SCRUB_BOTTOM = "pref_sub_scrub_bottom"
    const val KEY_SUB_GESTURES_BOTTOM = "pref_sub_gestures_bottom"

    fun keySliderTapToJump(sliderKey: String): String = "pref_slider_tap_to_jump_$sliderKey"

    const val KEY_DEFAULTS_INITIALIZED = "pref_defaults_initialized_v3"

    // Legacy key migrated silently into KEY_SONIC_DECK_ENABLED
    private const val LEGACY_SONIC_DECK_KEY = "pref_omniscient" + "_audio_dock_enabled"

    fun migrateLegacyPreferences(prefs: SharedPreferences) {
        if (prefs.contains(LEGACY_SONIC_DECK_KEY)) {
            val legacyEnabled = prefs.getBoolean(LEGACY_SONIC_DECK_KEY, false)
            prefs.edit().apply {
                if (!prefs.contains(KEY_SONIC_DECK_ENABLED)) {
                    putBoolean(KEY_SONIC_DECK_ENABLED, legacyEnabled)
                }
                remove(LEGACY_SONIC_DECK_KEY)
                apply()
            }
        }
    }

    // Multi-Device SAF Live Sync Keys (Device-local URI, toggles & status; Infinity-gated)
    const val KEY_SAF_SYNC_ENABLED = "pref_saf_sync_enabled"
    const val KEY_SAF_SYNC_TREE_URI = "pref_saf_sync_tree_uri"
    const val KEY_SAF_SYNC_LAST_TS = "pref_saf_sync_last_ts"
    const val KEY_SAF_SYNC_LAST_STATUS = "pref_saf_sync_last_status"
    const val KEY_SAF_SYNC_DEVICE_ID = "pref_saf_sync_device_id"
    const val KEY_SAF_SYNC_NOTES_ENABLED = "pref_saf_sync_notes_enabled"
    const val KEY_SAF_SYNC_ACTIONS_ENABLED = "pref_saf_sync_actions_enabled"
    const val KEY_SAF_SYNC_SCREENTIME_ENABLED = "pref_saf_sync_screentime_enabled"
    const val KEY_SAF_SYNC_VAULT_ENABLED = "pref_saf_sync_vault_enabled"
    const val KEY_SAF_SYNC_SLICE_PREFIX = "pref_saf_sync_slice_"
    const val KEY_SAF_SYNC_GEAR_SET_PREFIX = "pref_saf_sync_gear_set_"
    const val KEY_SAF_SYNC_GROUP_EXPANDED_PREFIX = "pref_saf_sync_group_expanded_"
    const val KEY_SAF_SCREENTIME_UPDATED_AT = "pref_saf_screentime_updated_at"
    const val KEY_LIVE_SYNC_CARD_COLLAPSED = "pref_live_sync_card_collapsed"
    const val KEY_LIVE_SYNC_CARD_AT_BOTTOM = "pref_live_sync_card_at_bottom"

    // Fleet-Synced Live Sync Trigger Toggles (synced via sync_triggers.json & backed up in Config Vault)
    const val KEY_SYNC_TRIGGER_APP_OPEN = "pref_sync_trigger_app_open"
    const val KEY_SYNC_TRIGGER_SCREEN_UNLOCK = "pref_sync_trigger_screen_unlock"
    const val KEY_SYNC_TRIGGER_ON_EDIT = "pref_sync_trigger_on_edit"
    const val KEY_SYNC_TRIGGER_FOLDER_WATCHER = "pref_sync_trigger_folder_watcher"
    const val KEY_SYNC_TRIGGERS_UPDATED_AT = "pref_sync_triggers_updated_at"

    // Shizuku Wi-Fi Band Lock (System Override)
    const val KEY_WIFI_BAND_LOCK_MODE = "pref_wifi_band_lock_mode"
    const val WIFI_BAND_MODE_AUTO = "auto"
    const val WIFI_BAND_MODE_5GHZ = "5ghz"
    const val WIFI_BAND_MODE_24GHZ = "24ghz"

    // Experimental Labs: GMD-Style 3-Finger Gestures (Opt-In, Shizuku multi-touch stream)
    const val KEY_THREE_FINGER_GESTURES_ENABLED = "pref_gesture_three_finger_enabled"
    const val KEY_SUB_THREE_FINGER_LABS = "pref_sub_three_finger_labs"
    const val KEY_THREE_FINGER_SWIPE_DOWN = "pref_macro_action_THREE_FINGER_SWIPE_DOWN"
    const val KEY_THREE_FINGER_SWIPE_LEFT = "pref_macro_action_THREE_FINGER_SWIPE_LEFT"
    const val KEY_THREE_FINGER_SWIPE_RIGHT = "pref_macro_action_THREE_FINGER_SWIPE_RIGHT"
    const val KEY_THREE_FINGER_SWIPE_UP = "pref_macro_action_THREE_FINGER_SWIPE_UP"
    const val DEFAULT_THREE_FINGER_SWIPE_DOWN = "system:notifications"
    const val DEFAULT_THREE_FINGER_SWIPE_LEFT = "system:previous_app"
    const val DEFAULT_THREE_FINGER_SWIPE_RIGHT = "system:next_app"
    const val DEFAULT_THREE_FINGER_SWIPE_UP = "system:recents"

    fun isFramelessShadeStyle(style: String?): Boolean = when (style) {
        "signature_auto",
        "signature_sonic_shade",
        "signature_solar_shade",
        "signature_chrono_shade",
        "signature_thruster_shade",
        "signature_media_shade",
        "signature_gravity_shade" -> true
        else -> false
    }

    // Defaults Initialization Delegate
    fun initializeDefaults(context: Context) = LightspeedPreferencesDefaults.initializeDefaults(context)
}

/**
 * Extension function on Context to get the default Lightspeed SharedPreferences instance.
 */
fun Context.defaultPrefs(): SharedPreferences =
    getSharedPreferences(LightspeedPreferences.PREFS_FILE, Context.MODE_PRIVATE)
