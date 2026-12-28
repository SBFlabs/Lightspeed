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

    data class MyListsHeader(val listCount: Int, val isExpanded: Boolean) : PickerRowItem() {
        override val key = "header_my_lists"
    }

    data class MyListsEmptyRow(val id: String = "empty") : PickerRowItem() {
        override val key = "my_lists_empty"
    }

    data class MyListSubHeader(
        val list: com.sbf.lightspeed.system.ActionCustomList,
        val index: Int,
        val totalLists: Int,
        val isExpanded: Boolean
    ) : PickerRowItem() {
        override val key = "my_list_sub_${list.id}"
    }

    data class MyListEmptyItemsRow(val listId: String) : PickerRowItem() {
        override val key = "my_list_empty_items_$listId"
    }

    data class MyListItemRow(
        val listId: String,
        val token: String,
        val label: String,
        val index: Int,
        val totalItems: Int
    ) : PickerRowItem() {
        override val key = "my_list_item_${listId}_$token"
    }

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

    // 0. My Lists (User-defined reusable mixed action lists as nested sub-accordions)
    appendMyListsPickerRows(
        out = list,
        prefs = prefs,
        labelCache = labelCache,
        searchQuery = searchQuery,
        expandedSubsections = expandedSubsections,
        isHoldOrScrubGesture = isHoldOrScrubGesture,
        scrubTokens = scrubTokens,
        context = context
    )

    // 1. System Actions & Macros (Organized by Subcategories & Hairline-Separated Semantic Subgroups)
    val systemActions = filtered.filter { it.startsWith("system:") || it.startsWith("bot:") }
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
                                "system:next_app",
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
                                "system:touch_lock",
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
                                "system:temp_action_swap",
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
                    catKey = "sys_trackpad_macros",
                    titlePair = lsString(R.string.picker_cat_trackpad_macros) to null,
                    subgroups = listOf(
                        SystemSubgroupSpec(
                            subgroupKey = "trackpad_controls",
                            title = lsString(R.string.picker_sub_trackpad_controls),
                            tokens = listOf(
                                "system:toggle_trackpad",
                                "system:trackpad_settings"
                            )
                        ),
                        SystemSubgroupSpec(
                            subgroupKey = "bot_macros",
                            title = lsString(R.string.picker_sub_bot_macros),
                            tokens = (1..com.sbf.lightspeed.system.bot.LightspeedBotContract.MAX_BOT_MACROS)
                                .map { "bot:macro_$it" }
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
                                    token == "system:temp_action_swap" ||
                                    token == "system:toggle_trackpad" ||
                                    token == "system:trackpad_settings" ||
                                    token.startsWith("bot:macro_") ||
                                    com.sbf.lightspeed.system.ActionMethods.isMethodAction(token) ||
                                    isOrientationAction ||
                                    gravityBucket != null
                            val customKey = "customization:$token"
                            val isCustomExpanded = expandedSubsections.contains(customKey)
                            list.add(PickerRowItem.SystemAction(token, labelCache[token] ?: token, isCustomizable, isCustomExpanded, catKey))

                            if (isCustomizable && isCustomExpanded) {
                                appendSystemActionCustomizationRows(
                                    list = list,
                                    token = token,
                                    isOrientationAction = isOrientationAction,
                                    gravityBucket = gravityBucket,
                                    prefs = prefs,
                                    singleSelectPrefKey = singleSelectPrefKey,
                                    context = context
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    // 2. Apps and Shortcuts grouped by package
    val nonSystem = filtered.filter { !it.startsWith("system:") && !it.startsWith("bot:") }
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
