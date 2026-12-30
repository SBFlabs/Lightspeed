package com.sbf.lightspeed.system

import android.content.Context

/**
 * Initializes default SharedPreferences configuration for Lightspeed avionics,
 * gestures, deflectors, status bar, and refueling bay on first app launch.
 */
object LightspeedPreferencesDefaults {

    /**
     * Brand-new install overscroll slot defaults (written once in [initializeDefaults]).
     * Existing users without stored overscroll keys preserve the legacy fallback in
     * [com.sbf.lightspeed.search.SearchSlotConfig] (Top = Search Hub, Bottom = Central Command).
     */
    const val FRESH_INSTALL_OVERSCROLL_TOP_SLOT = com.sbf.lightspeed.search.SearchSlotConfig.VALUE_CENTRAL_COMMAND
    const val FRESH_INSTALL_OVERSCROLL_BOTTOM_SLOT = com.sbf.lightspeed.search.SearchSlotConfig.VALUE_SEARCH_HUB

    fun initializeDefaults(context: Context) {
        val prefs = context.defaultPrefs()
        if (prefs.getBoolean(LightspeedPreferences.KEY_DEFAULTS_INITIALIZED, false)) return

        val editor = prefs.edit()
        editor.putBoolean(LightspeedPreferences.KEY_DEFAULTS_INITIALIZED, true)

        // 1. Tab Accordion Display Profiles & Blueprint Keys (Infinix Profile Defaults)
        editor.putString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_0, "custom_pinned")
        editor.putString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_1, "custom_pinned")
        editor.putString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_2, "custom_pinned")
        editor.putString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_0, "left_unified_gestures")
        editor.putString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_1, "config_vault")
        editor.putString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_2, "unified_gestures")
        editor.putString(LightspeedPreferences.KEY_SUB_PINNED_UNIFIED, "gestures")
        editor.putString(LightspeedPreferences.KEY_SUB_PINNED_LEFT_UNIFIED, "gestures")
        editor.putString("pref_sub_pinned_unified_2", "gestures")

        editor.putString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_0, "left_center,left_unified,left_trackpad")
        editor.putString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_1, com.sbf.lightspeed.settings.HudStripTabOrderHelper.DEFAULT_ORDER_CSV)
        editor.putString("pref_tab_order_1", com.sbf.lightspeed.settings.HudStripTabOrderHelper.DEFAULT_ORDER_CSV)
        editor.putString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_2, "center,unified,trackpad")
        editor.putString(LightspeedPreferences.KEY_RAIL_DOWNLOADS_ROUTING, "top_line")
        editor.putString(LightspeedPreferences.KEY_RAIL_MEDIA_ROUTING, "none")

        // Deflectors Unified (Linked) by default
        editor.putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_LINK_FLANK, true)
        editor.putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_LINK_FLANK, true)
        editor.putBoolean("pref_section_unified_expanded", true)
        editor.putBoolean("pref_section_right_unified_expanded", true)
        editor.putBoolean("pref_section_left_unified_expanded", true)
        editor.putBoolean("pref_section_center_expanded", false)
        editor.putBoolean("pref_section_left_center_expanded", false)
        editor.putBoolean("pref_section_watchdogs_expanded", true)

        // Sub-section Expansion Defaults (Infinix Profile)
        editor.putBoolean("pref_sub_gestures_unified", true)
        editor.putBoolean("pref_sub_gestures_left_unified", true)
        editor.putBoolean("pref_sub_geo_unified", false)
        editor.putBoolean("pref_sub_geo_left_unified", false)
        editor.putBoolean("pref_sub_scrub_unified", false)
        editor.putBoolean("pref_sub_scrub_left_unified", false)
        editor.putBoolean("pref_sub_geo_center", true)
        editor.putBoolean("pref_sub_geo_left_center", true)

        editor.putBoolean("pref_section_statusbar_expanded", false)
        editor.putBoolean("pref_sub_gestures_statusbar", true)
        editor.putBoolean("pref_sub_geo_statusbar", false)
        editor.putBoolean("pref_sub_scrub_statusbar", false)

        editor.putBoolean("pref_section_tactical_hardware_expanded", false)
        editor.putBoolean("pref_sub_hulltap_expanded", false)
        editor.putBoolean(LightspeedPreferences.KEY_SUB_HULLTAP_DIAGNOSTICS_EXPANDED, false)
        editor.putBoolean("pref_sub_volume_expanded", false)
        editor.putBoolean(LightspeedPreferences.KEY_SUB_POWER_EXPANDED, false)
        editor.putBoolean(LightspeedPreferences.KEY_VOL_GESTURES_ENABLED, false)
        editor.putString(LightspeedPreferences.KEY_VOLUME_SUPPRESSION_PROFILE, LightspeedPreferences.DEFAULT_VOLUME_SUPPRESSION_PROFILE)
        editor.putBoolean(LightspeedPreferences.KEY_POWER_GESTURES_ENABLED, false)
        editor.putBoolean(LightspeedPreferences.KEY_STATUSBAR_SWIPE_DOWN_NOTIFICATIONS, false)

        editor.putInt(LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT, LightspeedPreferences.DEFAULT_DEFLECTOR_LONG_SWIPE_THRESHOLD_PORTRAIT)
        editor.putInt(LightspeedPreferences.KEY_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE, LightspeedPreferences.DEFAULT_DEFLECTOR_LONG_SWIPE_THRESHOLD_LANDSCAPE)

        editor.putBoolean("pref_section_backup_expanded", false)
        editor.putBoolean("pref_section_experimental_labs_expanded", true)

        // Scrub regions unlinked by default (separate deflector controls: Upper = Brightness, Lower = Volume)
        editor.putBoolean(LightspeedPreferences.KEY_UNIFIED_SCRUB_REGIONS_LINKED, false)
        editor.putBoolean(LightspeedPreferences.KEY_UNIFIED_SCRUB_REGIONS_LINKED_RIGHT, false)
        editor.putBoolean(LightspeedPreferences.KEY_UNIFIED_SCRUB_REGIONS_LINKED_LEFT, false)

        // Scrubbing Presets (Infinix Profile)
        editor.putInt("pref_volume_scrub_resolution", 32)
        editor.putInt("pref_volume_scrub_step", 3)
        editor.putInt("pref_brightness_scrub_resolution", 70)
        editor.putInt("pref_brightness_scrub_step", 3)

        // 2. Left Deflector Geometry Defaults
        editor.putInt("pref_sidebar_left_center_height", 70)
        editor.putInt("pref_sidebar_left_center_y_offset", 0)
        editor.putInt("pref_sidebar_left_center_x_offset", 0)
        editor.putInt("pref_sidebar_left_center_touch_width", 10)
        editor.putInt("pref_sidebar_left_center_visual_width", 0)
        editor.putInt("pref_sidebar_left_center_transparency", 0)
        editor.putInt("pref_sidebar_left_top_height", 220)
        editor.putInt("pref_sidebar_left_top_touch_width", 10)
        editor.putInt("pref_sidebar_left_top_visual_width", 0)
        editor.putInt("pref_sidebar_left_top_transparency", 0)
        editor.putInt("pref_sidebar_left_bottom_height", 250)
        editor.putInt("pref_sidebar_left_bottom_touch_width", 10)
        editor.putInt("pref_sidebar_left_bottom_visual_width", 0)
        editor.putInt("pref_sidebar_left_bottom_transparency", 0)

        // 3. Right Deflector Geometry Defaults
        editor.putInt("pref_sidebar_center_height", 70)
        editor.putInt("pref_sidebar_center_y_offset", 0)
        editor.putInt("pref_sidebar_center_x_offset", 0)
        editor.putInt("pref_sidebar_center_touch_width", 10)
        editor.putInt("pref_sidebar_center_visual_width", 0)
        editor.putInt("pref_sidebar_center_transparency", 35)
        editor.putInt("pref_sidebar_top_height", 220)
        editor.putInt("pref_sidebar_top_touch_width", 10)
        editor.putInt("pref_sidebar_top_visual_width", 0)
        editor.putInt("pref_sidebar_bottom_height", 250)
        editor.putInt("pref_sidebar_bottom_touch_width", 10)
        editor.putInt("pref_sidebar_bottom_visual_width", 0)

        // Pill Geometry Style & Landscape Profile
        editor.putString(LightspeedPreferences.KEY_DEFLECTOR_PILL_STYLE, "razor_edge")
        editor.putString(LightspeedPreferences.KEY_DEFLECTOR_LEFT_PILL_STYLE, "razor_edge")
        editor.putString(LightspeedPreferences.KEY_DEFLECTOR_RIGHT_PILL_STYLE, "razor_edge")
        // Left Flank: OFF on fresh install (keeps its distinct swipe-up/down mapping for when it is enabled).
        // Stealth look stays intact: transparency = 0 (above) and glow OFF (below).
        editor.putBoolean(LightspeedPreferences.KEY_DEFLECTOR_LEFT_ENABLED, false)
        editor.putBoolean(LightspeedPreferences.KEY_DEFLECTOR_LEFT_GLOW_ENABLED, false)
        editor.putBoolean(LightspeedPreferences.KEY_DEFLECTOR_RIGHT_GLOW_ENABLED, true)
        editor.putBoolean(LightspeedPreferences.KEY_DEFLECTOR_USE_M3_COLOR, false)
        editor.putString(LightspeedPreferences.KEY_DEFLECTOR_LANDSCAPE_MODE, LightspeedPreferences.DEFLECTOR_LANDSCAPE_MODE_CUSTOM)
        editor.putString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION)

        // 4. Status Bar (Sensor Area) - Day-1: OFF on fresh install. When the user enables it, it is
        // centered (offset_x = 0, where 0 = screen center) and compact (span = 160).
        editor.putBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
        editor.putInt("pref_statusbar_height", 35)
        editor.putInt("pref_statusbar_span", 160)
        editor.putInt("pref_statusbar_offset_x", 0)
        editor.putInt("pref_statusbar_sensitivity", 25)
        editor.putInt("pref_statusbar_thickness", 35)
        editor.putInt("pref_statusbar_transparency", 0)

        // Landscape / Tablet defaults
        editor.putInt(LightspeedPreferences.KEY_STATUSBAR_SPAN_LANDSCAPE, 320)
        editor.putInt(LightspeedPreferences.KEY_STATUSBAR_THICKNESS_LANDSCAPE, 35)
        editor.putInt(LightspeedPreferences.KEY_STATUSBAR_OFFSET_X_LANDSCAPE, 0)

        // Status Bar Actions (Infinix Profile)
        editor.putString("pref_macro_action_STATUSBAR_TAP", "system:scroll_to_top")
        editor.putString("pref_macro_action_STATUSBAR_TAP_HOLD", "system:scroll_to_bottom")
        editor.putString("pref_macro_action_STATUSBAR_DOUBLE_TAP_HOLD", "system:screen_timeout")
        editor.putString("pref_macro_action_STATUSBAR_SWIPE_DOWN", "system:notifications")
        editor.putString("pref_macro_action_STATUSBAR_SWIPE_RIGHT", "none") // Day-1: Swipe R/L unbound
        editor.putString("pref_macro_action_STATUSBAR_SWIPE_LEFT", "none")
        editor.putString("pref_macro_action_STATUSBAR_SWIPE_RIGHT_HOLD", "system:popup_window")
        editor.putString("pref_macro_action_STATUSBAR_SWIPE_LEFT_HOLD", "system:split_screen")

        // Bottom Sensor Area (Disabled by default)
        editor.putBoolean(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_ENABLED, false)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN, 200)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS, 35)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X, 0)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_Y, 0)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SENSITIVITY, 25)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_TRANSPARENCY, 0)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN_LANDSCAPE, 320)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS_LANDSCAPE, 35)
        editor.putInt(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_OFFSET_X_LANDSCAPE, 0)
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_TAP", "none")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP", "none")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_TAP_HOLD", "system:assistant")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP_HOLD", "system:circle_to_search")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_SWIPE_UP", "system:recents")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT", "system:previous_app")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT", "system:next_app")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT_HOLD", "none")
        editor.putString("pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT_HOLD", "none")

        // HUD, Scrubber, Blur & Color Engine Defaults (Fresh Installs Only)
        editor.putBoolean(LightspeedPreferences.KEY_HUD_BRIGHTNESS_ENABLED, true)
        editor.putBoolean(LightspeedPreferences.KEY_HUD_VOLUME_ENABLED, true)
        editor.putBoolean(LightspeedPreferences.KEY_VOLUME_SHOW_NATIVE_SLIDER, false)
        // Frameless alpha-shader Signature HUDs out of the box for every scrubber (Volume, Brightness, Extra Dim/Tint, Screen Timeout, Media, Scroll, Gravity)
        editor.putString(LightspeedPreferences.KEY_HUD_STYLE_DEFAULT, "signature_auto")
        editor.putString(LightspeedPreferences.KEY_GRAVITY_HUD_STYLE, LightspeedPreferences.DEFAULT_GRAVITY_HUD_STYLE)
        editor.putString("pref_macro_hud_style_UNIFIED_TAP_HOLD", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_UNIFIED_TAP_HOLD_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_UNIFIED_SCRUBBING", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_UNIFIED_SCRUBBING_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_TOP_TAP_HOLD", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_TOP_TAP_HOLD_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_TOP_SCRUBBING", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_TOP_SCRUBBING_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_TAP_HOLD", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_TAP_HOLD_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_SCRUBBING", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_SCRUBBING_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_UNIFIED_TAP_HOLD", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_UNIFIED_TAP_HOLD_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_UNIFIED_SCRUBBING", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_UNIFIED_SCRUBBING_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_TOP_TAP_HOLD", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_TOP_TAP_HOLD_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_TOP_SCRUBBING", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_TOP_SCRUBBING_system_volume", "signature_sonic_shade")
        editor.putString("pref_macro_hud_style_LEFT_BOTTOM_TAP_HOLD", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_LEFT_BOTTOM_TAP_HOLD_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_LEFT_BOTTOM_SCRUBBING", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_LEFT_BOTTOM_SCRUBBING_system_brightness", "signature_solar_shade")
        editor.putString("pref_macro_hud_style_STATUSBAR_DOUBLE_TAP_HOLD", "signature_chrono_shade")
        editor.putString("pref_macro_hud_style_STATUSBAR_DOUBLE_TAP_HOLD_system_screen_timeout", "signature_chrono_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_STATUSBAR_DOUBLE_TAP_HOLD", "signature_chrono_shade")
        editor.putString("pref_macro_hud_style_BOTTOM_STATUSBAR_DOUBLE_TAP_HOLD_system_screen_timeout", "signature_chrono_shade")
        // Hybrid Blur Workaround & Color Engine Defaults (Category Cruise = Material 3 Dynamic; HUDs/Cockpit = Hybrid Fusion)
        editor.putString(LightspeedPreferences.KEY_BACKDROP_BLUR_MODE, LightspeedPreferences.BLUR_MODE_AUTOMATIC)
        editor.putString(LightspeedPreferences.KEY_HUD_COLOR_MODE, LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION)
        editor.putString(LightspeedPreferences.KEY_COCKPIT_COLOR_MODE, LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION)
        editor.putString(LightspeedPreferences.KEY_CATEGORY_CRUISE_COLOR_MODE, LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC)
        editor.putString(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_COLOR_MODE, LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12)
        editor.putString(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_STYLE, LightspeedPreferences.DEFAULT_AIRLOCK_STYLE)
        editor.putInt(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_DURATION_SECONDS, LightspeedPreferences.DEFAULT_AIRLOCK_DURATION_SECONDS)
        editor.putBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_GRACE_ENABLED, true)
        editor.putInt(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_GRACE_MINUTES, LightspeedPreferences.DEFAULT_AIRLOCK_GRACE_MINUTES)
        editor.putBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_BYPASS_CUSTOM_TABS, true)
        editor.putBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_BYPASS_PWAS, true)
        editor.putBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_BYPASS_CHAT_BUBBLES, true)
        editor.putString(LightspeedPreferences.KEY_POPUP_STYLE, LightspeedPreferences.POPUP_STYLE_NATIVE)

        // 5. Pre-assigned Default Actions (Unified Right)
        editor.putString("pref_macro_action_UNIFIED_SWIPE_LEFT", "system:back")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_LEFT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_DOWN", "system:home")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_UP", "system:recents")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_UP_DOWN", "system:refueling_bay")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_LEFT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_LEFT_DOWN_HOLD", "system:quick_settings")
        editor.putString("pref_macro_action_UNIFIED_SWIPE_LEFT_UP", "system:previous_app")
        editor.putString("pref_macro_action_UNIFIED_TAP_HOLD", "system:brightness")
        editor.putString("pref_macro_action_UNIFIED_SCRUBBING", "system:brightness")

        // Right Flank Severed / Dual Control Defaults
        editor.putString("pref_macro_action_TOP_SCRUBBING", "system:brightness")
        editor.putString("pref_macro_action_BOTTOM_SCRUBBING", "system:volume")
        editor.putString("pref_macro_action_TOP_TAP_HOLD", "system:brightness")
        editor.putString("pref_macro_action_BOTTOM_TAP_HOLD", "system:volume")
        editor.putString("pref_macro_action_TOP_SWIPE_LEFT", "system:back")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_LEFT", "system:back")
        editor.putString("pref_macro_action_TOP_SWIPE_LEFT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_LEFT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_TOP_SWIPE_DOWN", "system:home")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_DOWN", "system:home")
        editor.putString("pref_macro_action_TOP_SWIPE_UP", "system:recents")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_UP", "system:recents")
        editor.putString("pref_macro_action_TOP_SWIPE_LEFT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_LEFT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_TOP_SWIPE_LEFT_DOWN_HOLD", "system:quick_settings")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_LEFT_DOWN_HOLD", "system:quick_settings")
        editor.putString("pref_macro_action_TOP_SWIPE_LEFT_UP", "system:previous_app")
        editor.putString("pref_macro_action_BOTTOM_SWIPE_LEFT_UP", "system:previous_app")

        // Pre-assigned Default Actions (Unified Left)
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT", "system:back")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_UP", "system:gravity_override_360")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_UP_DOWN", "system:home")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_DOWN_UP", "system:recents")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_UP", "system:screenshot")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SWIPE_RIGHT_DOWN_HOLD", "system:quick_settings")
        editor.putString("pref_macro_action_LEFT_UNIFIED_TAP_HOLD", "system:volume")
        editor.putString("pref_macro_action_LEFT_UNIFIED_SCRUBBING", "system:volume")

        // Left Flank Severed / Dual Control Defaults
        editor.putString("pref_macro_action_LEFT_TOP_SCRUBBING", "system:volume")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SCRUBBING", "system:brightness")
        editor.putString("pref_macro_action_LEFT_TOP_TAP_HOLD", "system:volume")
        editor.putString("pref_macro_action_LEFT_BOTTOM_TAP_HOLD", "system:brightness")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_RIGHT", "system:back")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_RIGHT", "system:back")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_RIGHT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_RIGHT_HOLD", "system:close_app")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_UP", "system:gravity_override_360")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_UP", "system:gravity_override_360")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_UP_DOWN", "system:home")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_UP_DOWN", "system:home")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_DOWN_UP", "system:recents")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_DOWN_UP", "system:recents")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_RIGHT_UP", "system:screenshot")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_RIGHT_UP", "system:screenshot")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_RIGHT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_RIGHT_DOWN", "system:notifications")
        editor.putString("pref_macro_action_LEFT_TOP_SWIPE_RIGHT_DOWN_HOLD", "system:quick_settings")
        editor.putString("pref_macro_action_LEFT_BOTTOM_SWIPE_RIGHT_DOWN_HOLD", "system:quick_settings")

        // 6. Curated Day-1 Category Cruise HUD Widget Layouts (fresh installs only — never overwrites existing users)
        // Focused App Inspector is enabled by default on all categories in both Cruise & Grid (scope=0) with AUTO font sizing (0:0).
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX + "comm", "app_and_cat:10:2:100:-1:0:0:0:0:0:0:0:0:cursive")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX + "learning", "app_and_cat:10:2:100:-1:0:0:0:0:0:0:0:0:casual")

        // Games: Focused App Inspector + Screen Time (7-Day, Device scope)
        editor.putString(
            LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX + "games",
            "app_and_cat:10:2:100:-1:0:0:0:0:0:0:0:0:,ls_screen_time:10:4:100:-1:0:0:0:0:0:0:0:0:"
        )
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SPAN_PREFIX + "games", "7d")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_TIME_SCOPE_PREFIX + "games", "dev")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_TIME_SPAN_PREFIX + "games", "7d")

        // App Stores: Focused App Inspector + Battery Chart (Last Charge) + Battery Apps (7-Day)
        editor.putString(
            LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX + "stores",
            "app_and_cat:10:2:100:-1:0:0:0:0:0:0:0:0:,ls_battery_system:10:3:100:-1:0:0:0:0:0:0:0:0:,ls_battery_system:10:3:100:-1:0:0:0:0:0:0:0:0:"
        )
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX + "stores", "chart")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_MODE_PREFIX + "stores", "chart")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_SPAN_PREFIX + "stores", "last_charge")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX + "slot3_stores", "apps")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN_PREFIX + "slot3_stores", "7d")

        // Other: Focused App Inspector + Battery Vitals + Battery System (7-Day)
        editor.putString(
            LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX + "other",
            "app_and_cat:10:2:100:-1:0:0:0:0:0:0:0:0:,ls_battery_system:10:3:100:-1:0:0:0:0:0:0:0:0:,ls_battery_system:10:3:100:-1:0:0:0:0:0:0:0:0:"
        )
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX + "other", "vitals")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_BATTERY_MODE_PREFIX + "other", "vitals")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_MODE_PREFIX + "slot3_other", "system")
        editor.putString(LightspeedPreferences.KEY_CATEGORY_HUD_BATTERY_SPAN_PREFIX + "slot3_other", "7d")
        editor.putString(LightspeedPreferences.KEY_TELEMETRY_HUD_STYLE, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_STYLE)
        editor.putBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_COMPACT, false)
        editor.putBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_THRUSTERS_ENABLED, true)
        editor.putBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_HIDE_HANDLES, false)
        editor.putString(LightspeedPreferences.KEY_TELEMETRY_HUD_FONT, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_FONT)
        editor.putInt(LightspeedPreferences.KEY_TELEMETRY_HUD_SCALE, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_SCALE)

        // 7. Brand-new install overscroll slot placement:
        // New users get Search Hub at the bottom and Central Command at the top.
        // Existing users (KEY_DEFAULTS_INITIALIZED == true, keys absent) keep Central Command at the bottom
        // and Search Hub at the top via SearchSlotConfig's fallback defaults.
        editor.putString(LightspeedPreferences.KEY_OVERSCROLL_TOP_SLOT, FRESH_INSTALL_OVERSCROLL_TOP_SLOT)
        editor.putString(LightspeedPreferences.KEY_OVERSCROLL_BOTTOM_SLOT, FRESH_INSTALL_OVERSCROLL_BOTTOM_SLOT)

        editor.apply()
    }

    /**
     * Single-source-of-truth resolver for the default action token of any gesture preference key.
     */
    fun getDefaultActionForGestureKey(key: String): String {
        val cleanKey = key.substringAfterLast(":string/")

        return when {
            // STATUSBAR / SENSOR DECK DEFAULTS
            cleanKey == "pref_macro_action_STATUSBAR_DOUBLE_TAP" -> "system:gravity_reset"
            cleanKey == "pref_macro_action_STATUSBAR_DOUBLE_TAP_HOLD" -> "system:screen_timeout"
            cleanKey == "pref_macro_action_STATUSBAR_TAP" -> "system:scroll_to_top"
            cleanKey == "pref_macro_action_STATUSBAR_TAP_HOLD" -> "system:scroll_to_bottom"
            cleanKey == "pref_macro_action_STATUSBAR_SWIPE_RIGHT" -> "none"
            cleanKey == "pref_macro_action_STATUSBAR_SWIPE_LEFT" -> "none"
            cleanKey == "pref_macro_action_STATUSBAR_SWIPE_RIGHT_HOLD" -> "system:popup_window"
            cleanKey == "pref_macro_action_STATUSBAR_SWIPE_LEFT_HOLD" -> "system:split_screen"
            cleanKey == "pref_macro_action_STATUSBAR_SWIPE_DOWN" -> "system:notifications"

            // BOTTOM SENSOR DECK DEFAULTS
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP" -> "none"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP_HOLD" -> "system:circle_to_search"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_TAP" -> "none"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_TAP_HOLD" -> "system:assistant"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT" -> "system:previous_app"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT" -> "system:next_app"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_RIGHT_HOLD" -> "none"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT_HOLD" -> "none"
            cleanKey == "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_UP" -> "system:recents"

            // LEFT FLANK DEFAULTS (LEFT_UNIFIED, LEFT_TOP, LEFT_BOTTOM)
            cleanKey.contains("LEFT_") -> when {
                cleanKey.endsWith("_SWIPE_RIGHT") -> "system:back"
                cleanKey.endsWith("_SWIPE_RIGHT_HOLD") -> "system:close_app"
                cleanKey.endsWith("_SWIPE_DOWN") -> "system:auto_rotate_toggle"
                cleanKey.endsWith("_SWIPE_DOWN_UP") -> "system:recents"
                cleanKey.endsWith("_SWIPE_UP") -> "system:gravity_override_360"
                cleanKey.endsWith("_SWIPE_UP_DOWN") -> "system:home"
                cleanKey.endsWith("_SWIPE_RIGHT_UP") -> "system:screenshot"
                cleanKey.endsWith("_SWIPE_RIGHT_DOWN") -> "system:notifications"
                cleanKey.endsWith("_SWIPE_RIGHT_DOWN_HOLD") -> "system:quick_settings"
                cleanKey.contains("BOTTOM") && (cleanKey.endsWith("_TAP_HOLD") || cleanKey.endsWith("_SCRUBBING")) -> "system:brightness"
                cleanKey.endsWith("_TAP_HOLD") -> "system:volume"
                cleanKey.endsWith("_SCRUBBING") -> "system:volume"
                else -> "none"
            }

            // RIGHT FLANK DEFAULTS (UNIFIED, TOP, BOTTOM)
            cleanKey.endsWith("_SWIPE_LEFT") -> "system:back"
            cleanKey.endsWith("_SWIPE_LEFT_HOLD") -> "system:close_app"
            cleanKey.endsWith("_SWIPE_DOWN") -> "system:home"
            cleanKey.endsWith("_SWIPE_UP") -> "system:recents"
            cleanKey.endsWith("_SWIPE_LEFT_DOWN") -> "system:notifications"
            cleanKey.endsWith("_SWIPE_LEFT_DOWN_HOLD") -> "system:quick_settings"
            cleanKey.endsWith("_SWIPE_LEFT_UP") -> "system:previous_app"
            cleanKey.endsWith("_SWIPE_UP_DOWN") -> "system:refueling_bay"
            cleanKey.contains("BOTTOM") && (cleanKey.endsWith("_TAP_HOLD") || cleanKey.endsWith("_SCRUBBING")) -> "system:volume"
            cleanKey.endsWith("_TAP_HOLD") -> "system:brightness"
            cleanKey.endsWith("_SCRUBBING") -> "system:brightness"

            else -> "none"
        }
    }
}
