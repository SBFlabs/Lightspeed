package com.sbf.lightspeed

import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.lsString

enum class SubHeaderKind {
    APP_SHORTCUTS,
    HOME_SHORTCUTS,
    DEEP_ACTIVITIES
}

val ScrewdriverVector: ImageVector = ImageVector.Builder(
    name = "Screwdriver",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).addPath(
    pathData = PathParser().parsePathString(
        "M21.71,3.71L20.29,2.29C19.9,1.9 19.27,1.9 18.88,2.29L13.88,7.29L16.71,10.12L21.71,5.12C22.1,4.73 22.1,4.1 21.71,3.71M15.29,11.54L12.46,8.71L4.88,16.29L3.46,14.88L2.05,16.29L4.88,19.12L2.05,21.95L3.46,23.36L6.29,20.54L9.12,23.36L10.54,21.95L9.12,20.54L16.71,12.95L15.29,11.54Z"
    ).toNodes(),
    fill = SolidColor(Color.White)
).build()

sealed class PickerRowItem {
    abstract val key: String

    data class SystemHeader(val count: Int, val isExpanded: Boolean) : PickerRowItem() {
        override val key = "header_sys"
    }

    data class SystemCategoryHeader(
        val categoryKey: String,
        val title: String,
        val subtitle: String?,
        val count: Int,
        val isExpanded: Boolean
    ) : PickerRowItem() {
        override val key = "sys_cat_$categoryKey"
    }

    data class SystemSubgroupHeader(
        val categoryKey: String,
        val subgroupKey: String,
        val title: String
    ) : PickerRowItem() {
        override val key = "sys_sub_${categoryKey}_$subgroupKey"
    }

    data class SystemAction(
        val token: String,
        val label: String,
        val isCustomizable: Boolean = false,
        val isExpanded: Boolean = false,
        val categoryKey: String = ""
    ) : PickerRowItem() {
        override val key = "action_${categoryKey}_$token"
    }

    data class SystemCustomizationOption(
        val parentToken: String,
        val optionKey: String,
        val title: String,
        val subtitle: String,
        val isSelected: Boolean,
        val actionHint: String? = null
    ) : PickerRowItem() {
        override val key = "sys_opt_${parentToken}_$optionKey"
    }

    data class SystemCustomizationSlider(
        val parentToken: String,
        val prefKey: String,
        val title: String,
        val subtitle: String,
        val value: Float,
        val range: ClosedFloatingPointRange<Float>,
        val steps: Int = 0,
        val formatValue: (Float) -> String
    ) : PickerRowItem() {
        override val key = "sys_slider_${parentToken}_$prefKey"
    }

    data class AppHeader(
        val appName: String,
        val packageName: String,
        val appToken: String,
        val isExpanded: Boolean,
        val totalShortcuts: Int,
        val isPinned: Boolean = false
    ) : PickerRowItem() {
        override val key = "app_header_$packageName"
    }

    data class SubHeader(
        val packageName: String,
        val subKey: String,
        val label: String,
        val isExpanded: Boolean,
        val kind: SubHeaderKind = SubHeaderKind.APP_SHORTCUTS
    ) : PickerRowItem() {
        override val key = "sub_header_$subKey"
    }

    data class ShortcutAction(
        val token: String,
        val label: String,
        val packageName: String,
        val isPlugin: Boolean
    ) : PickerRowItem() {
        override val key = "shortcut_$token"
    }
}

fun buildFlatItemsList(
    allTokens: List<String>,
    labelCache: Map<String, String>,
    searchQuery: String,
    expandedSubsections: Set<String>,
    pinnedApps: Set<String>,
    prefs: SharedPreferences,
    singleSelectPrefKey: String?,
    isHoldOrScrubGesture: Boolean = true,
    context: android.content.Context? = null
): List<PickerRowItem> {
    val list = mutableListOf<PickerRowItem>()
    val scrubTokens = setOf(
        "system:screen_timeout",
        "system:volume",
        "system:brightness",
        "system:media_scrubber",
        "system:scroll_scrub",
        "system:scrub_gravity"
    )
    val validTokens = allTokens.filter { token ->
        token != "none" && (isHoldOrScrubGesture || !scrubTokens.contains(token))
    }
    val filtered = if (searchQuery.isBlank()) {
        validTokens
    } else {
        validTokens.filter { token ->
            val label = labelCache[token] ?: token
            label.contains(searchQuery, ignoreCase = true) || token.contains(searchQuery, ignoreCase = true)
        }
    }

    // 1. System Actions (Organized by Subcategories & Hairline-Separated Semantic Subgroups)
    val systemActions = filtered.filter { it.startsWith("system:") }
    if (systemActions.isNotEmpty()) {
        val sysKey = "category:system"
        val isExpanded = expandedSubsections.contains(sysKey) || searchQuery.isNotBlank()
        list.add(PickerRowItem.SystemHeader(systemActions.size, isExpanded))
        if (isExpanded) {
            data class SystemSubgroupSpec(
                val subgroupKey: String,
                val title: String?,
                val tokens: List<String>
            )
            data class SystemCategorySpec(
                val catKey: String,
                val titlePair: Pair<String, String?>,
                val subgroups: List<SystemSubgroupSpec>
            )

            val categories = listOf(
                SystemCategorySpec(
                    catKey = "sys_nav",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.NAVIGATION),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "nav_core",
                            title = null,
                            tokens = listOf(
                                "system:previous_app",
                                "system:close_app",
                                "system:recents",
                                "system:home",
                                "system:back"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_win_overlays",
                    titlePair = lsString(R.string.picker_nav_group_windows_overlays) to null,
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "windowing",
                            title = lsString(R.string.picker_sub_windowing),
                            tokens = listOf(
                                "system:split_screen",
                                "system:popup_window",
                                "system:pass_through_touch"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "assist_overlays",
                            title = lsString(R.string.picker_sub_assist_overlays),
                            tokens = listOf(
                                "system:circle_to_search",
                                "system:assistant",
                                "system:tactical_flyout"
                            ) + (if (com.sbf.lightspeed.system.NightlyFeatures.isSearchHubEnabled) listOf("system:search_hub") else emptyList())
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_hw",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.HARDWARE_CONTROLS),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "quick_controls",
                            title = lsString(R.string.picker_sub_quick_controls),
                            tokens = listOf(
                                "system:flashlight",
                                "system:screenshot",
                                "system:lock_screen",
                                "system:direct_call"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "shade_scroll",
                            title = lsString(R.string.picker_sub_shade_scroll),
                            tokens = listOf(
                                "system:notifications",
                                "system:quick_settings",
                                "system:scroll_to_top",
                                "system:scroll_to_bottom"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_media",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.MEDIA_CONTROLS),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "media_all",
                            title = null,
                            tokens = listOf(
                                "system:media_play_pause",
                                "system:media_next",
                                "system:media_prev",
                                "system:media_skip_forward",
                                "system:media_skip_backward",
                                "system:media_stop",
                                "system:sonic_deck"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_tactical",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.SHIP_MAINTENANCE),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "decks_power",
                            title = lsString(R.string.picker_sub_decks_power),
                            tokens = listOf(
                                "system:vista_deck",
                                "system:refueling_bay",
                                "system:power_menu",
                                "system:core_cooling"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "shields_watchdogs",
                            title = lsString(R.string.picker_sub_shields_watchdogs),
                            tokens = listOf(
                                "system:shields_down",
                                "system:core_watchdog",
                                "system:perimeter_watchdog",
                                "system:battery_exemption",
                                "system:culprit_hunter"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_orient",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.SCREEN_ORIENTATION),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "orient_toggles",
                            title = lsString(R.string.picker_sub_orient_toggles),
                            tokens = listOf(
                                "system:auto_rotate_toggle",
                                "system:gravity_toggle_master",
                                "system:gravity_reset"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "orient_transient",
                            title = lsString(R.string.picker_sub_orient_transient),
                            tokens = listOf(
                                "system:gravity_override_portrait",
                                "system:gravity_override_sensor_portrait",
                                "system:gravity_override_landscape",
                                "system:gravity_override_360"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "orient_locks",
                            title = lsString(R.string.picker_sub_orient_locks),
                            tokens = listOf(
                                "system:orientation_toggle",
                                "system:orientation_portrait",
                                "system:orientation_sensor_portrait",
                                "system:orientation_sensor_360"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_scrub",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.GESTURE_SCRUBBERS),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "scrub_all",
                            title = null,
                            tokens = listOf(
                                "system:screen_timeout",
                                "system:volume",
                                "system:brightness",
                                "system:media_scrubber",
                                "system:scroll_scrub",
                                "system:scrub_gravity"
                            )
                        )
                    )
                ),
                SystemCategorySpec(
                    catKey = "sys_android_native",
                    titlePair = com.sbf.lightspeed.system.LightspeedLanguageEngine.resolvePair(com.sbf.lightspeed.system.LightspeedVocabulary.Key.ANDROID_NATIVE),
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "android_native_all",
                            title = null,
                            tokens = listOf(
                                "system:native_wifi_settings",
                                "system:native_bluetooth_settings",
                                "system:native_battery_settings",
                                "system:native_digital_wellbeing"
                            )
                        )
                    )
                )
            )

            val systemActionSet = systemActions.toSet()
            categories.forEach { catSpec ->
                val catKey = catSpec.catKey
                val titlePair = catSpec.titlePair
                val populatedSubgroups = catSpec.subgroups.mapNotNull { sub ->
                    val matched = sub.tokens.filter { systemActionSet.contains(it) }
                    if (matched.isNotEmpty()) sub to matched else null
                }
                val totalMatching = populatedSubgroups.sumOf { it.second.size }
                if (totalMatching > 0) {
                    val collapseKey = "collapsed:$catKey"
                    val catExpanded = if (searchQuery.isNotBlank()) true else !expandedSubsections.contains(collapseKey)

                    list.add(PickerRowItem.SystemCategoryHeader(catKey, titlePair.first, titlePair.second, totalMatching, catExpanded))

                    if (catExpanded) {
                        populatedSubgroups.forEach { (subSpec, matchingTokens) ->
                            if (!subSpec.title.isNullOrBlank()) {
                                list.add(PickerRowItem.SystemSubgroupHeader(catKey, subSpec.subgroupKey, subSpec.title))
                            }
                            matchingTokens.forEach { token ->
                            val gravityBucket = when (token) {
                                "system:gravity_override_portrait", "system:orientation_portrait" ->
                                    com.sbf.lightspeed.system.LightspeedOrientationEngine.AttitudeBucket.STRICT_PORTRAIT
                                "system:gravity_override_sensor_portrait", "system:orientation_sensor_portrait" ->
                                    com.sbf.lightspeed.system.LightspeedOrientationEngine.AttitudeBucket.SENSOR_PORTRAIT
                                "system:gravity_override_landscape" ->
                                    com.sbf.lightspeed.system.LightspeedOrientationEngine.AttitudeBucket.SENSOR_LANDSCAPE
                                "system:gravity_override_360", "system:orientation_sensor_360" ->
                                    com.sbf.lightspeed.system.LightspeedOrientationEngine.AttitudeBucket.SENSOR_360
                                else -> null
                            }

                            val isOrientationAction = token == "system:auto_rotate_toggle" ||
                                    token == "system:gravity_override_360" ||
                                    token == "system:gravity_override_portrait" ||
                                    token == "system:gravity_override_sensor_portrait" ||
                                    token == "system:gravity_override_landscape"

                            val isCustomizable = token == "system:screen_timeout" ||
                                    token == "system:volume" ||
                                    token == "system:brightness" ||
                                    token == "system:media_scrubber" ||
                                    token == "system:scroll_scrub" ||
                                    token == "system:scrub_gravity" ||
                                    token == "system:media_skip_forward" ||
                                    token == "system:media_skip_backward" ||
                                    token == "system:popup_window" ||
                                    token == "system:freeform" ||
                                    com.sbf.lightspeed.system.ActionMethods.isMethodAction(token) ||
                                    isOrientationAction ||
                                    gravityBucket != null
                            val customKey = "customization:$token"
                            val isCustomExpanded = expandedSubsections.contains(customKey)
                            list.add(PickerRowItem.SystemAction(token, labelCache[token] ?: token, isCustomizable, isCustomExpanded, catKey))

                            if (isCustomizable && isCustomExpanded) {
                                if (com.sbf.lightspeed.system.ActionMethods.isMethodAction(token) && context != null) {
                                    val selected = com.sbf.lightspeed.system.ActionMethods.getSelected(context, token)
                                    val options = com.sbf.lightspeed.system.ActionMethods.options(token)
                                    options.forEach { opt ->
                                        val isEnabled = com.sbf.lightspeed.system.ActionMethods.isOptionEnabled(opt.id)
                                        val baseSubtitle = if (!isEnabled && opt.id == com.sbf.lightspeed.system.ActionMethods.SHIZUKU) {
                                            lsString(R.string.meth_off_a11y_only)
                                        } else {
                                            opt.subtitle
                                        }
                                        val assignedCount = com.sbf.lightspeed.system.ActionMethods.getMethodApps(context, token, opt.id).size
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
                                            formatValue = { "${it.toInt()} Steps (~${String.format(java.util.Locale.US, "%.1f", 100f / it.coerceAtLeast(1f))}%)" }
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
                                            formatValue = { "${it.toInt()} Steps (~${String.format(java.util.Locale.US, "%.1f", 100f / it.coerceAtLeast(1f))}%)" }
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
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    // 2. Apps and Shortcuts grouped by package
    val nonSystem = filtered.filter { !it.startsWith("system:") }
    val appMap = mutableMapOf<String, MutableList<String>>()
    nonSystem.forEach { token ->
        val pkg = when {
            token.startsWith("app:") -> token.removePrefix("app:").trim().ifBlank { "other" }
            token.startsWith("shortcut:") || token.startsWith("custom:") -> {
                val parsedPkg = LightspeedShortcutManager.parseToken(token).packageName.trim()
                val rawPkg = when {
                    parsedPkg.isNotBlank() -> parsedPkg
                    token.contains(";pkg=") -> token.substringAfter(";pkg=").substringBefore(";").trim()
                    token.contains(":pkg=") -> token.substringAfter(":pkg=").substringBefore(";").trim()
                    token.contains("package=") -> token.substringAfter("package=").substringBefore(";").trim()
                    token.contains(";act=") -> token.substringAfter(";act=").substringBefore(";").substringBeforeLast(".", "").trim()
                    else -> ""
                }
                rawPkg.ifBlank { "other" }
            }
            else -> "other"
        }
        appMap.getOrPut(pkg) { mutableListOf() }.add(token)
    }

    val sortedApps = appMap.keys.map { pkg ->
        val appLabel = if (pkg == "other") {
            lsString(R.string.picker_custom_shortcuts_group)
        } else {
            labelCache["app:$pkg"] ?: pkg
        }
        val isPinned = pinnedApps.contains(pkg)
        Triple(pkg, appLabel, appMap[pkg] ?: emptyList()) to isPinned
    }.sortedWith(compareByDescending<Pair<Triple<String, String, List<String>>, Boolean>> { it.second }.thenBy { it.first.second.lowercase() })

    sortedApps.forEach { (triple, isPinned) ->
        val (pkg, appName, tokens) = triple
        val appToken = tokens.firstOrNull { it.startsWith("app:") } ?: "app:$pkg"
        val appShortcuts = tokens.filter { it.contains("type=app_shortcut") }
        val homeShortcuts = tokens.filter {
            it.contains("type=home_shortcut") ||
            it.contains("type=pinned") ||
            it.contains("type=intent") ||
            it.startsWith("shortcut:type=intent") ||
            it.startsWith("shortcut:type=pinned")
        }
        val deepActivities = tokens.filter { it.contains("type=activity") }

        val appKey = "app:$pkg"
        val isExpanded = expandedSubsections.contains(appKey) || searchQuery.isNotBlank()
        val totalShortcuts = appShortcuts.size + homeShortcuts.size + deepActivities.size

        list.add(PickerRowItem.AppHeader(appName, pkg, appToken, isExpanded, totalShortcuts, isPinned))

        if (isExpanded) {
            if (appShortcuts.isNotEmpty()) {
                val subKey = "$pkg|AppShortcuts"
                val isSubExpanded = expandedSubsections.contains(subKey) || searchQuery.isNotBlank()
                list.add(PickerRowItem.SubHeader(pkg, subKey, lsString(R.string.picker_sub_app_shortcuts, appShortcuts.size), isSubExpanded, SubHeaderKind.APP_SHORTCUTS))
                if (isSubExpanded) {
                    appShortcuts.sortedBy { (labelCache[it] ?: it).lowercase() }.forEach {
                        list.add(PickerRowItem.ShortcutAction(it, labelCache[it] ?: it, pkg, isPlugin = true))
                    }
                }
            }

            if (homeShortcuts.isNotEmpty()) {
                val subKey = "$pkg|HomeShortcuts"
                val isSubExpanded = expandedSubsections.contains(subKey) || searchQuery.isNotBlank()
                list.add(PickerRowItem.SubHeader(pkg, subKey, lsString(R.string.picker_sub_home_shortcuts, homeShortcuts.size), isSubExpanded, SubHeaderKind.HOME_SHORTCUTS))
                if (isSubExpanded) {
                    homeShortcuts.sortedBy { (labelCache[it] ?: it).lowercase() }.forEach {
                        list.add(PickerRowItem.ShortcutAction(it, labelCache[it] ?: it, pkg, isPlugin = false))
                    }
                }
            }

            if (deepActivities.isNotEmpty()) {
                val subKey = "$pkg|DeepActivities"
                val isSubExpanded = expandedSubsections.contains(subKey) || searchQuery.isNotBlank()
                list.add(PickerRowItem.SubHeader(pkg, subKey, lsString(R.string.picker_sub_deep_activities, deepActivities.size), isSubExpanded, SubHeaderKind.DEEP_ACTIVITIES))
                if (isSubExpanded) {
                    deepActivities.sortedBy { (labelCache[it] ?: it).lowercase() }.forEach {
                        list.add(PickerRowItem.ShortcutAction(it, labelCache[it] ?: it, pkg, isPlugin = false))
                    }
                }
            }
        }
    }
    return list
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
