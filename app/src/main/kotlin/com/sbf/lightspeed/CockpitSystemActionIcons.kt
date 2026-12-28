package com.sbf.lightspeed

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ScreenLockLandscape
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.ScreenLockRotation
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Maps every Lightspeed system action token to a crisp Material vector icon so System Action rows
 * in the Action Selection Menu match the visual craft and scannability of installed App rows.
 */
internal fun resolveSystemActionIcon(token: String): ImageVector = when (token) {
    // Navigation
    "system:previous_app", "system:next_app" -> Icons.Default.SwapHoriz
    "system:close_app" -> Icons.Default.Close
    "system:recents" -> Icons.Default.ViewAgenda
    "system:home" -> Icons.Default.Home
    "system:back" -> Icons.AutoMirrored.Filled.ArrowBack

    // Windows & Overlays
    "system:split_screen" -> Icons.Default.Splitscreen
    "system:popup_window", "system:freeform" -> Icons.Default.PictureInPictureAlt
    "system:pass_through_touch" -> Icons.Default.TouchApp
    "system:circle_to_search" -> Icons.Default.TravelExplore
    "system:assistant" -> Icons.Default.Assistant
    "system:tactical_flyout" -> Icons.Default.Apps
    "system:search_hub" -> Icons.Default.Search

    // Hardware & Shade
    "system:flashlight" -> Icons.Default.FlashlightOn
    "system:direct_call" -> Icons.Default.Call
    "system:screenshot" -> Icons.Default.Screenshot
    "system:lock_screen" -> Icons.Default.Lock
    "system:touch_lock" -> Icons.Default.TouchApp
    "system:notifications" -> Icons.Default.Notifications
    "system:quick_settings" -> Icons.Default.Tune
    "system:scroll_to_top" -> Icons.Default.KeyboardDoubleArrowUp
    "system:scroll_to_bottom" -> Icons.Default.KeyboardDoubleArrowDown

    // Media & Audio
    "system:media_play_pause" -> Icons.Default.PlayArrow
    "system:media_next" -> Icons.Default.SkipNext
    "system:media_prev" -> Icons.Default.SkipPrevious
    "system:media_skip_forward" -> Icons.Default.FastForward
    "system:media_skip_backward" -> Icons.Default.FastRewind
    "system:media_stop" -> Icons.Default.Stop
    "system:sonic_deck" -> Icons.Default.GraphicEq

    // Tactical / Ship Maintenance
    "system:vista_deck" -> Icons.Default.DisplaySettings
    "system:shields_down" -> Icons.Default.Shield
    "system:temp_action_swap" -> Icons.Default.SwapHoriz
    "system:toggle_trackpad" -> Icons.Default.TouchApp
    "system:trackpad_settings" -> Icons.Default.Tune
    "system:power_menu" -> Icons.Default.PowerSettingsNew
    "system:refueling_bay" -> Icons.Default.EvStation
    "system:core_cooling" -> Icons.Default.AcUnit
    "system:perimeter_watchdog" -> Icons.Default.Security
    "system:core_watchdog" -> Icons.Default.Shield
    "system:battery_exemption" -> Icons.Default.BatterySaver
    "system:culprit_hunter" -> Icons.Default.BugReport

    // Screen Orientation & Synthetic Gravity
    "system:auto_rotate_toggle",
    "system:orientation_toggle",
    "system:gravity_toggle_master" -> Icons.Default.ScreenRotation
    "system:gravity_reset" -> Icons.Default.RestartAlt
    "system:gravity_override_portrait",
    "system:gravity_override_sensor_portrait",
    "system:orientation_portrait",
    "system:orientation_sensor_portrait" -> Icons.Default.ScreenLockPortrait
    "system:gravity_override_landscape" -> Icons.Default.ScreenLockLandscape
    "system:gravity_override_360",
    "system:orientation_sensor_360" -> Icons.Default.ScreenLockRotation

    // Gesture Scrubbers
    "system:screen_timeout" -> Icons.Default.HourglassBottom
    "system:volume" -> Icons.AutoMirrored.Filled.VolumeUp
    "system:brightness" -> Icons.Default.Brightness6
    "system:media_scrubber" -> Icons.Default.GraphicEq
    "system:scroll_scrub" -> Icons.Default.SwapVert
    "system:scrub_gravity" -> Icons.Default.ScreenRotation

    // Android Native Settings
    "system:native_wifi_settings" -> Icons.Default.Wifi
    "system:native_bluetooth_settings" -> Icons.Default.Bluetooth
    "system:native_battery_settings" -> Icons.Default.BatteryChargingFull
    "system:native_digital_wellbeing" -> Icons.Default.HourglassBottom

    else -> if (token.startsWith("bot:")) Icons.Default.PlayArrow else Icons.Default.Tune
}
