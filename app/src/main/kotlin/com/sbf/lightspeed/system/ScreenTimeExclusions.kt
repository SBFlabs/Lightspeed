package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences

/**
 * Screen Time exclusions: user-picked ignored apps plus optional "Recommended" groups
 * (granular Lightspeed windows, default launcher, System UI, Settings).
 * All recommended groups are UNCHECKED (not excluded) by default; users can toggle any of them on.
 */
object ScreenTimeExclusions {

    const val GROUP_LS_REFUELING = "ls_refueling"
    const val GROUP_LS_SETTINGS = "ls_settings"
    const val GROUP_LS_SEARCH = "ls_search"
    const val GROUP_LS_COCKPIT = "ls_cockpit"
    const val GROUP_LS_WIDGETS = "ls_widgets"
    const val GROUP_BROWSER_CUSTOM_TABS = "browser_custom_tabs"
    const val GROUP_BROWSER_PWAS = "browser_pwas"
    const val GROUP_CHAT_BUBBLES = "chat_bubbles"
    const val GROUP_LAUNCHER = "launcher"
    const val GROUP_SYSTEMUI = "systemui"
    const val GROUP_SETTINGS = "settings"

    val GROUP_IDS = listOf(
        GROUP_LS_REFUELING,
        GROUP_LS_SETTINGS,
        GROUP_LS_SEARCH,
        GROUP_LS_COCKPIT,
        GROUP_LS_WIDGETS,
        GROUP_BROWSER_CUSTOM_TABS,
        GROUP_BROWSER_PWAS,
        GROUP_CHAT_BUBBLES,
        GROUP_LAUNCHER,
        GROUP_SYSTEMUI,
        GROUP_SETTINGS
    )

    data class RecommendedGroup(
        val id: String,
        val packages: Set<String> = emptySet(),
        val activityClasses: Set<String> = emptySet()
    )

    fun recommendedGroups(context: Context): List<RecommendedGroup> = buildGroups(
        launcherPackage = try {
            LightspeedOrientationEngine.getDefaultLauncherPackage(context)
        } catch (_: Throwable) {
            null
        }
    )

    fun buildGroups(launcherPackage: String?): List<RecommendedGroup> = listOf(
        RecommendedGroup(
            id = GROUP_LS_REFUELING,
            activityClasses = setOf("com.sbf.lightspeed.LightspeedRefuelingActivity")
        ),
        RecommendedGroup(
            id = GROUP_LS_SETTINGS,
            activityClasses = setOf(
                "com.sbf.lightspeed.MainActivity",
                "com.sbf.lightspeed.settings.CentralCommandActivity",
                "com.sbf.lightspeed.settings.LightspeedTileCloakActivity",
                "com.sbf.lightspeed.system.LightspeedPerimeterActivity",
                "com.sbf.lightspeed.system.LightspeedCoreWatchdogActivity",
                "com.sbf.lightspeed.system.LightspeedBatteryExemptionActivity",
                "com.sbf.lightspeed.system.LightspeedPowerGestureActivity",
                "com.sbf.lightspeed.LightspeedToggleActivity"
            )
        ),
        RecommendedGroup(
            id = GROUP_LS_SEARCH,
            activityClasses = setOf(
                "com.sbf.lightspeed.search.SearchHubActivity",
                "com.sbf.lightspeed.search.SearchHubSettingsActivity"
            )
        ),
        RecommendedGroup(
            id = GROUP_LS_COCKPIT,
            activityClasses = setOf(
                "com.sbf.lightspeed.CockpitDialogActivity",
                "com.sbf.lightspeed.CockpitGearPickerActivity",
                "com.sbf.lightspeed.system.TacticalFlyoutActivity",
                "com.sbf.lightspeed.settings.ConsciousAirlockConfigActivity",
                "com.sbf.lightspeed.system.bot.BotMacroEditorDialog"
            )
        ),
        RecommendedGroup(
            id = GROUP_LS_WIDGETS,
            activityClasses = setOf(
                "com.sbf.lightspeed.widget.LightspeedFolderModalActivity",
                "com.sbf.lightspeed.widget.LightspeedHomeStackOverlayActivity",
                "com.sbf.lightspeed.widget.LightspeedWidgetConfigActivity",
                "com.sbf.lightspeed.settings.SpacePodShortcutActivity",
                "com.sbf.lightspeed.settings.SpacePodLongClickActivity"
            )
        ),
        RecommendedGroup(id = GROUP_BROWSER_CUSTOM_TABS),
        RecommendedGroup(id = GROUP_BROWSER_PWAS),
        RecommendedGroup(id = GROUP_CHAT_BUBBLES),
        RecommendedGroup(id = GROUP_LAUNCHER, packages = setOfNotNull(launcherPackage)),
        RecommendedGroup(id = GROUP_SYSTEMUI, packages = setOf("com.android.systemui")),
        RecommendedGroup(id = GROUP_SETTINGS, packages = setOf("com.android.settings"))
    )

    fun excludedGroupIds(prefs: SharedPreferences): Set<String> =
        prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_RECOMMENDED_EXCLUDED, emptySet()) ?: emptySet()

    fun setGroupExcluded(prefs: SharedPreferences, groupId: String, excluded: Boolean) {
        val next = excludedGroupIds(prefs).toMutableSet()
        if (excluded) next.add(groupId) else next.remove(groupId)
        prefs.edit().putStringSet(LightspeedPreferences.KEY_SCREEN_TIME_RECOMMENDED_EXCLUDED, next).apply()
    }

    /** Pure merge: user-ignored apps plus packages from recommended groups that the user opted to exclude. */
    fun computeEffectivePackages(
        userIgnored: Set<String>,
        groups: List<RecommendedGroup>,
        excludedGroupIds: Set<String>
    ): Set<String> {
        val out = HashSet(userIgnored)
        for (g in groups) if (g.id in excludedGroupIds) out.addAll(g.packages)
        return out
    }

    fun computeEffectiveActivityClasses(
        groups: List<RecommendedGroup>,
        excludedGroupIds: Set<String>
    ): Set<String> {
        val out = HashSet<String>()
        for (g in groups) if (g.id in excludedGroupIds) out.addAll(g.activityClasses)
        return out
    }

    data class DeviceIgnoreEntry(
        val packages: Set<String>,
        val updatedAtMs: Long
    )

    fun parseDeviceIgnoresJson(raw: String?): Map<String, DeviceIgnoreEntry> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = org.json.JSONObject(raw)
            val out = LinkedHashMap<String, DeviceIgnoreEntry>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val devId = keys.next()
                if (devId.isBlank()) continue
                val obj = root.optJSONObject(devId) ?: continue
                val pkgs = LinkedHashSet<String>()
                obj.optJSONArray("packages")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val p = arr.optString(i)
                        if (p.isNotBlank()) pkgs.add(p)
                    }
                }
                val ts = obj.optLong("updatedAtMs", 0L)
                out[devId] = DeviceIgnoreEntry(pkgs, ts)
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun serializeDeviceIgnoresJson(map: Map<String, DeviceIgnoreEntry>): String {
        val root = org.json.JSONObject()
        for ((devId, entry) in map) {
            if (devId.isBlank()) continue
            val obj = org.json.JSONObject().apply {
                put("packages", org.json.JSONArray(entry.packages.toList()))
                put("updatedAtMs", entry.updatedAtMs)
            }
            root.put(devId, obj)
        }
        return root.toString()
    }

    fun getDeviceIgnoresMap(prefs: SharedPreferences): Map<String, DeviceIgnoreEntry> =
        parseDeviceIgnoresJson(prefs.getString(LightspeedPreferences.KEY_SCREEN_TIME_DEVICE_IGNORES_JSON, null))

    fun getDeviceIgnoredPackages(prefs: SharedPreferences, deviceId: String, fallback: Set<String> = emptySet()): Set<String> =
        getDeviceIgnoresMap(prefs)[deviceId]?.packages ?: fallback

    fun setDeviceIgnoredPackages(
        prefs: SharedPreferences,
        deviceId: String,
        packages: Set<String>,
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        val next = getDeviceIgnoresMap(prefs).toMutableMap()
        next[deviceId] = DeviceIgnoreEntry(packages.toSet(), updatedAtMs)
        prefs.edit()
            .putString(LightspeedPreferences.KEY_SCREEN_TIME_DEVICE_IGNORES_JSON, serializeDeviceIgnoresJson(next))
            .putLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, updatedAtMs)
            .apply()
    }

    fun mergeDeviceIgnoresMaps(
        local: Map<String, DeviceIgnoreEntry>,
        remote: Map<String, DeviceIgnoreEntry>
    ): Map<String, DeviceIgnoreEntry> {
        val out = LinkedHashMap<String, DeviceIgnoreEntry>()
        val allIds = local.keys + remote.keys
        for (id in allIds) {
            val l = local[id]
            val r = remote[id]
            out[id] = when {
                l == null -> r!!
                r == null -> l
                r.updatedAtMs > l.updatedAtMs -> r
                l.updatedAtMs > r.updatedAtMs -> l
                else -> DeviceIgnoreEntry(l.packages + r.packages, maxOf(l.updatedAtMs, r.updatedAtMs))
            }
        }
        return out
    }

    fun effectiveIgnored(context: Context, prefs: SharedPreferences): Set<String> {
        val global = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()
        val local = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES, emptySet()) ?: emptySet()
        return computeEffectivePackages(global + local, recommendedGroups(context), excludedGroupIds(prefs))
    }

    fun effectiveIgnoredForDevice(context: Context, prefs: SharedPreferences, deviceId: String, fallbackLocal: Set<String> = emptySet()): Set<String> {
        val global = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()
        val perDevice = getDeviceIgnoredPackages(prefs, deviceId, fallbackLocal)
        return computeEffectivePackages(global + perDevice, recommendedGroups(context), excludedGroupIds(prefs))
    }

    fun excludedActivityClasses(context: Context, prefs: SharedPreferences): Set<String> =
        computeEffectiveActivityClasses(recommendedGroups(context), excludedGroupIds(prefs))

    fun excludedEventPredicate(prefs: SharedPreferences): ((String, String?) -> Boolean)? {
        val ids = excludedGroupIds(prefs)
        val excludeCustomTabs = GROUP_BROWSER_CUSTOM_TABS in ids
        val excludePwas = GROUP_BROWSER_PWAS in ids
        val excludeChatBubbles = GROUP_CHAT_BUBBLES in ids
        if (!excludeCustomTabs && !excludePwas && !excludeChatBubbles) return null
        return { pkg, cls ->
            BrowserSurfaceClassifier.shouldExcludeFromScreenTime(
                packageName = pkg,
                className = cls,
                excludeCustomTabs = excludeCustomTabs,
                excludePwas = excludePwas
            ) || ChatBubbleSurfaceClassifier.shouldExcludeFromScreenTime(
                packageName = pkg,
                className = cls,
                excludeChatBubbles = excludeChatBubbles
            )
        }
    }
}
