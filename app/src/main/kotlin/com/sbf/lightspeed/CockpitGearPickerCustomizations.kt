package com.sbf.lightspeed

import android.content.Context
import android.content.SharedPreferences
import com.sbf.lightspeed.system.ActionMethods
import com.sbf.lightspeed.system.LightspeedOrientationEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.bot.LightspeedBotContract
import com.sbf.lightspeed.system.lsString
import java.util.Locale

/**
 * Inline customization rows (method selectors, orientation modes, scrub resolution sliders,
 * Action-Swap scope, Trackpad/Macro live-edit hooks, and HUD style pickers) rendered beneath
 * expandable System Action items in the Action Selection Menu.
 */
internal fun appendSystemActionCustomizationRows(
    list: MutableList<PickerRowItem>,
    token: String,
    isOrientationAction: Boolean,
    gravityBucket: LightspeedOrientationEngine.AttitudeBucket?,
    prefs: SharedPreferences,
    singleSelectPrefKey: String?,
    context: Context?
) {
    if (ActionMethods.isMethodAction(token) && context != null) {
        val selected = ActionMethods.getSelected(context, token)
        val options = ActionMethods.options(token)
        options.forEach { opt ->
            val isEnabled = ActionMethods.isOptionEnabled(opt.id)
            val baseSubtitle = if (!isEnabled && opt.id == ActionMethods.SHIZUKU) {
                lsString(R.string.meth_off_a11y_only)
            } else {
                opt.subtitle
            }
            val assignedCount = ActionMethods.getMethodApps(context, token, opt.id).size
            val subtitle = if (assignedCount > 0) {
                val assignedStr = lsString(R.string.meth_apps_assigned, assignedCount)
                if (baseSubtitle.isNotEmpty()) "$baseSubtitle • $assignedStr"
                else assignedStr
            } else {
                baseSubtitle
            }
            list.add(
                PickerRowItem.SystemCustomizationOption(
                    parentToken = token,
                    optionKey = "action_method:${token}:${opt.id}",
                    title = opt.title,
                    subtitle = subtitle,
                    isSelected = selected.contains(opt.id),
                    actionHint = if (isEnabled) lsString(R.string.meth_long_press_assign) else null
                )
            )
        }
    }

    if (isOrientationAction) {
        val currentBehavior = prefs.getString("${LightspeedPreferences.KEY_ACTION_BEHAVIOR_PREFIX}${token}", "toggle") ?: "toggle"

        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "action_behavior:${token}:toggle",
                title = "Mode: Interactive Toggle",
                subtitle = "Tap once to engage; tap again while active to disengage back to default",
                isSelected = currentBehavior == "toggle"
            )
        )

        val buttonSubtitle = if (token == "system:auto_rotate_toggle") {
            "Always turns Auto-Rotate ON; never turns OFF"
        } else {
            "Always forces this orientation; repeated taps reaffirm and never disengage"
        }

        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "action_behavior:${token}:button",
                title = if (token == "system:auto_rotate_toggle") "Mode: One-Way ON" else "Mode: One-Way Button",
                subtitle = buttonSubtitle,
                isSelected = currentBehavior == "button"
            )
        )

        if (token == "system:auto_rotate_toggle") {
            list.add(
                PickerRowItem.SystemCustomizationOption(
                    parentToken = token,
                    optionKey = "action_behavior:${token}:button_off",
                    title = "Mode: One-Way OFF",
                    subtitle = "Always turns Auto-Rotate OFF; never turns ON",
                    isSelected = currentBehavior == "button_off"
                )
            )
        }
    }

    if (gravityBucket != null) {
        val isGravityEnabled = prefs.getBoolean(LightspeedPreferences.KEY_SYNTHETIC_GRAVITY_ENABLED, false)
        val assignedCount = prefs.getStringSet(gravityBucket.prefKey, emptySet())?.size ?: 0
        val subText = if (!isGravityEnabled) {
            "Synthetic Gravity Engine is disabled • Actions still trigger on demand"
        } else if (assignedCount == 0) {
            "No apps assigned • Tap to choose apps for this orientation bucket"
        } else {
            "$assignedCount app(s) assigned • Tap to customize bucket apps"
        }
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "gravity_bucket_assign:${gravityBucket.name}",
                title = if (!isGravityEnabled) "Assigned Apps: Engine Disabled" else "Assigned Apps: $assignedCount app${if (assignedCount == 1) "" else "s"}",
                subtitle = subText,
                isSelected = isGravityEnabled && assignedCount > 0
            )
        )
    } else if (token == "system:media_skip_forward" || token == "system:media_skip_backward") {
        val currentSkip = LightspeedPreferences.getMediaSkipSeconds(prefs, forward = (token == "system:media_skip_forward"))
        val durations = listOf(
            Pair("5", "5 Seconds" to "Ultra-short quick leap"),
            Pair("10", "10 Seconds (Default)" to "Standard music & podcast skip"),
            Pair("15", "15 Seconds" to "Standard audiobook interval"),
            Pair("30", "30 Seconds" to "Fast commercial & sponsor leap"),
            Pair("60", "60 Seconds (1 Min)" to "Extended segment leap")
        )
        durations.forEach { (secStr, desc) ->
            val (title, subtitle) = desc
            list.add(
                PickerRowItem.SystemCustomizationOption(
                    parentToken = token,
                    optionKey = secStr,
                    title = title,
                    subtitle = subtitle,
                    isSelected = currentSkip == secStr.toInt()
                )
            )
        }
    } else if (token == "system:brightness") {
        val currentStyle = LightspeedPreferences.resolveHudStyle(prefs, singleSelectPrefKey, token)
        val isHudOn = prefs.getBoolean(LightspeedPreferences.KEY_HUD_BRIGHTNESS_ENABLED, true)
        val brightRes = prefs.getInt(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_RESOLUTION, 32)

        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "brightness_hud_toggle:on",
                title = "Overlay HUD: Enabled",
                subtitle = "Render real-time brightness telemetry HUD while scrubbing",
                isSelected = isHudOn
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "brightness_hud_toggle:off",
                title = "Overlay HUD: Disabled",
                subtitle = "Silent scrubbing without on-screen visual overlay",
                isSelected = !isHudOn
            )
        )

        list.add(
            PickerRowItem.SystemCustomizationSlider(
                parentToken = token,
                prefKey = LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_RESOLUTION,
                title = "Scrub Resolution",
                subtitle = "Graduation steps across 0–100% brightness range (10 to 254)",
                value = brightRes.toFloat(),
                range = 10f..254f,
                steps = 243,
                formatValue = { "${it.toInt()} Steps (~${String.format(Locale.US, "%.1f", 100f / it.coerceAtLeast(1f))}%)" }
            )
        )

        addHudStylePickerOptions(list, token, currentStyle)
    } else if (token == "system:volume") {
        val currentStyle = LightspeedPreferences.resolveHudStyle(prefs, singleSelectPrefKey, token)
        val isHudOn = prefs.getBoolean(LightspeedPreferences.KEY_HUD_VOLUME_ENABLED, true)
        val showNative = prefs.getBoolean(LightspeedPreferences.KEY_VOLUME_SHOW_NATIVE_SLIDER, false)
        val volRes = prefs.getInt(LightspeedPreferences.KEY_VOLUME_SCRUB_RESOLUTION, 100)

        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "volume_hud_toggle:on",
                title = "Overlay HUD: Enabled",
                subtitle = "Render real-time volume telemetry HUD while scrubbing",
                isSelected = isHudOn
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "volume_hud_toggle:off",
                title = "Overlay HUD: Disabled",
                subtitle = "Silent scrubbing without on-screen visual overlay",
                isSelected = !isHudOn
            )
        )

        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "volume_native_slider:off",
                title = "Native Volume Slider: Hidden (Stealth)",
                subtitle = "Suppress Android's system volume dialog during scrub",
                isSelected = !showNative
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "volume_native_slider:on",
                title = "Native Volume Slider: Visible",
                subtitle = "Show Android's default system volume popup alongside scrub",
                isSelected = showNative
            )
        )

        list.add(
            PickerRowItem.SystemCustomizationSlider(
                parentToken = token,
                prefKey = LightspeedPreferences.KEY_VOLUME_SCRUB_RESOLUTION,
                title = "Scrub Resolution",
                subtitle = "Graduation steps across 0–100% volume range (5 to 100 steps / 100ths)",
                value = volRes.toFloat(),
                range = 5f..100f,
                steps = 94,
                formatValue = { "${it.toInt()} Steps (~${String.format(Locale.US, "%.1f", 100f / it.coerceAtLeast(1f))}%)" }
            )
        )

        addHudStylePickerOptions(list, token, currentStyle)
    } else if (token == "system:screen_timeout" || token == "system:media_scrubber" || token == "system:scroll_scrub" || token == "system:scrub_gravity") {
        val currentStyle = LightspeedPreferences.resolveHudStyle(prefs, singleSelectPrefKey, token)
        addHudStylePickerOptions(list, token, currentStyle)
    } else if (token == "system:popup_window" || token == "system:freeform") {
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "popup_style:native",
                title = "Pop-up: Native Android freeform",
                subtitle = "Standard resizable floating window (long-press for diagnostics)",
                isSelected = true
            )
        )
    } else if (token == "system:temp_action_swap") {
        val durationSec = prefs.getInt(LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC, 5).coerceIn(3, 60)
        val swapScope = prefs.getString(
            LightspeedPreferences.KEY_ACTION_SWAP_SCOPE,
            LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
        ) ?: LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
        list.add(
            PickerRowItem.SystemCustomizationSlider(
                parentToken = token,
                prefKey = LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC,
                title = lsString(R.string.action_swap_duration_title),
                subtitle = lsString(R.string.action_swap_duration_sub),
                value = durationSec.toFloat(),
                range = 3f..60f,
                steps = 56,
                formatValue = { "${it.toInt()}s" }
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "action_swap_scope:${LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS}",
                title = lsString(R.string.action_swap_scope_deflectors),
                subtitle = lsString(R.string.action_swap_scope_deflectors_sub),
                isSelected = swapScope == LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "action_swap_scope:${LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS}",
                title = lsString(R.string.action_swap_scope_sensors),
                subtitle = lsString(R.string.action_swap_scope_sensors_sub),
                isSelected = swapScope == LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS
            )
        )
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "action_swap_scope:${LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH}",
                title = lsString(R.string.action_swap_scope_both),
                subtitle = lsString(R.string.action_swap_scope_both_sub),
                isSelected = swapScope == LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH
            )
        )
    } else if (token == "system:toggle_trackpad" || token == "system:trackpad_settings") {
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "trackpad_live_edit",
                title = lsString(R.string.picker_trackpad_live_edit_title),
                subtitle = lsString(R.string.picker_trackpad_live_edit_sub),
                isSelected = false
            )
        )
    } else if (token.startsWith("bot:macro_")) {
        val botId = token.removePrefix("bot:macro_").toIntOrNull() ?: 1
        val scope = prefs.getString(
            "${LightspeedBotContract.KEY_BOT_MACRO_SCOPE_PREFIX}$botId",
            LightspeedBotContract.DEFAULT_MACRO_SCOPE
        ) ?: LightspeedBotContract.DEFAULT_MACRO_SCOPE
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "bot_macro_edit:$botId",
                title = lsString(R.string.picker_macro_live_edit_title, botId),
                subtitle = lsString(R.string.picker_macro_live_edit_sub, scope),
                isSelected = false
            )
        )
    }
}

private fun addHudStylePickerOptions(
    list: MutableList<PickerRowItem>,
    token: String,
    currentStyle: String
) {
    val signatureOptions = when {
        token.contains("media") -> listOf(
            Triple("prism_timeline", "Style: Timeline Scrubber Card (Signature)", "Interactive media timeline card with live scrubbing seekbar"),
            Triple("signature_media_shade", "Style: Timeline Shade (Signature)", "Frameless open-air media steps, letters & numbers with per-element condensing alpha halo")
        )
        token.contains("brightness") -> listOf(
            Triple("signature_solar_lux", "Style: Solar Lux Photometer (Signature)", "Action-specific brightness HUD with estimated Nits & segmented photonic lux meter"),
            Triple("signature_solar_shade", "Style: Solar Lux Shade (Signature)", "Frameless open-air photonic steps & numbers with per-element condensing alpha halo")
        )
        token.contains("timeout") -> listOf(
            Triple("signature_chrono_dial", "Style: Chrono Countdown Dial (Signature)", "Action-specific sleep-horizon HUD with stepped timeout timeline & chrono badge"),
            Triple("signature_chrono_shade", "Style: Chrono Shade (Signature)", "Frameless open-air timeout nodes & numbers with per-element condensing alpha halo")
        )
        token.contains("scroll") -> listOf(
            Triple("signature_kinetic_thruster", "Style: Kinetic Thruster Gauge (Signature)", "Action-specific bi-directional scroll velocity vector gauge"),
            Triple("signature_thruster_shade", "Style: Thruster Shade (Signature)", "Frameless open-air vector step bars with per-element condensing alpha halo")
        )
        token.contains("gravity") || token.contains("rotate") -> listOf(
            Triple("signature_gravity_gyro", "Style: Gravity Gyro Horizon (Signature)", "Action-specific orientation attitude strip with 4-zone gimbal indicator"),
            Triple("signature_gravity_shade", "Style: Gravity Gyro Shade (Signature)", "Frameless open-air attitude horizon with per-element condensing alpha halo")
        )
        else -> listOf(
            Triple("signature_sonic_eq", "Style: Sonic Equalizer Deck (Signature)", "Action-specific volume HUD with live 18-bar equalizer spectrum & dB readout"),
            Triple("signature_sonic_shade", "Style: Sonic Equalizer Shade (Signature)", "Frameless open-air EQ wave bars & numbers with per-element condensing alpha halo")
        )
    }
    (signatureOptions + listOf(
        Triple("modern_symbol_pill", "Style: Modern Symbol Pill", "Sleek frosted glass pill with sculpted symbol badge & fluid progress bar"),
        Triple("modern_floating_orb", "Style: Modern Symbol Orb", "Compact circular glass button with perimeter progress ring & sculpted symbol"),
        Triple("modern_slim_slider", "Style: Modern Glass Slider", "Full-capsule liquid fill slider bar with sculpted symbol & bold readout"),
        Triple("canopy_droppod", "Style: Tactical Canopy Drop-Pod", "Chamfered visor below status bar with adaptive \"glass\" gauge"),
        Triple("cockpit_reticle", "Style: Holographic Cockpit Reticle", "Upper-third focal circular tachyon arc with orbital lock pips"),
        Triple("edge_blade", "Style: Dynamic Edge Blade", "Lateral energy ladder aligned to active swipe edge"),
        Triple("quantum_horizon", "Style: Quantum Synthetic Horizon", "Synthetic horizon collimator with swept flight wings & digital telemetry"),
        Triple("tachyon_dial", "Style: Tachyon Orbital Radar", "Concentric orbital radar dial with 360° azimuth degree hashes & target crosshair")
    )).forEach { (styleKey, title, subtitle) ->
        list.add(
            PickerRowItem.SystemCustomizationOption(
                parentToken = token,
                optionKey = "hud_style:$styleKey",
                title = title,
                subtitle = subtitle,
                isSelected = currentStyle == styleKey
            )
        )
    }
}
