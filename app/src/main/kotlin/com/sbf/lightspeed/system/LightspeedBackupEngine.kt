package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.defaultPrefs
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.destroyAppWidgetHost
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.DeckThemeManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object LightspeedBackupEngine {
    private const val TAG = "LightspeedBackup"
    const val BACKUP_VERSION = 2

    private val MANUAL_OVERRIDE_ALIAS_REGEX = Regex("^(space_pod_[0-9]+|custom_list_[A-Za-z0-9_\\-]+|folder_widget_[0-9]+)$")

    private val TRANSIENT_KEYS = setOf(
        LightspeedPreferences.KEY_BATTERY_LAST_LEVEL_PCT,
        LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW,
        LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW,
        LightspeedPreferences.KEY_STATUSBAR_PREVIEW,
        LightspeedPreferences.KEY_BOTTOM_STATUSBAR_PREVIEW,
        LightspeedPreferences.KEY_NOTCH_TEST_BEACON,
        LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW,
        com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_LEFT,
        com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_RIGHT,
        "pref_is_infinity_unlocked",
        "pref_active_infinity_code",
        "pref_infinity_failed_attempts",
        "pref_infinity_lockout_timestamp",
        "pref_infinity_last_version_code",
        "pref_infinity_trial_start_ms",
        "pref_infinity_trial_last_seen_ms",
        "pref_infinity_trial_used",
        LightspeedPreferences.KEY_SAF_SYNC_ENABLED,
        LightspeedPreferences.KEY_SAF_SYNC_TREE_URI,
        LightspeedPreferences.KEY_SAF_SYNC_LAST_TS,
        LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS,
        LightspeedPreferences.KEY_SAF_SYNC_DEVICE_ID,
        LightspeedPreferences.KEY_SAF_SYNC_NOTES_ENABLED,
        LightspeedPreferences.KEY_SAF_SYNC_ACTIONS_ENABLED,
        LightspeedPreferences.KEY_SAF_SYNC_SCREENTIME_ENABLED,
        LightspeedPreferences.KEY_SAF_SYNC_VAULT_ENABLED,
        LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT,
        LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES,
        LightspeedPreferences.KEY_LIVE_SYNC_CARD_COLLAPSED,
        LightspeedPreferences.KEY_LIVE_SYNC_CARD_AT_BOTTOM,
        LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN,
        LightspeedPreferences.KEY_CLOAK_SHIZUKU_TOGGLE_TOKEN,
        LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION,
        ShizukuGate.KEY_SHIZUKU_GATE_DENIED,
    )

    private val RESTRICTED_SYSTEM_STATE_KEYS = setOf(
        LightspeedPreferences.KEY_POWER_TAKEOVER_SAVED_VALUE,
        "pref_power_takeover_saved_value",
        LightspeedPreferences.KEY_POWER_TAKEOVER_ACTIVE,
        LightspeedPreferences.KEY_SAVED_ACCEL_ROTATION,
        LightspeedPreferences.KEY_SAVED_USER_ROTATION,
        "stealth_locked_audio_apps",
    )

    private fun isExcludedKey(key: String): Boolean =
        key.startsWith("pending_") ||
        key in TRANSIENT_KEYS ||
        key in RESTRICTED_SYSTEM_STATE_KEYS ||
        key.startsWith("key_last_crash") ||
        key == "key_has_unreported_crash" ||
        key == "key_flight_log_entries" ||
        key == "key_allow_external_automation" ||
        key.endsWith("_dismissed") ||
        key.endsWith("_demoted") ||
        key.endsWith("_warning_dismissed") ||
        key.startsWith("pref_suppress_") ||
        key.startsWith("pref_dismiss_")

    private fun migrateFromV1(editor: android.content.SharedPreferences.Editor) {
        // Schema migration hooks for v1 -> v2 backups
    }

    fun exportToJson(context: Context): String {
        val prefs = context.defaultPrefs()
        val allEntries = prefs.all

        val root = JSONObject().apply {
            put("app", "Lightspeed")
            put("packageName", context.packageName)
            put("backupVersion", BACKUP_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("exportedAtFormatted", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            put("device", "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")

            val settingsObject = JSONObject()
            val typesObject = JSONObject()
            for ((key, value) in allEntries) {
                if (isExcludedKey(key)) continue // Skip transient state
                when (value) {
                    is Boolean -> {
                        settingsObject.put(key, value)
                        typesObject.put(key, "bool")
                    }
                    is Int -> {
                        settingsObject.put(key, value)
                        typesObject.put(key, "int")
                    }
                    is Long -> {
                        settingsObject.put(key, value)
                        typesObject.put(key, "long")
                    }
                    is Float -> {
                        settingsObject.put(key, value.toDouble())
                        typesObject.put(key, "float")
                    }
                    is String -> {
                        settingsObject.put(key, value)
                        typesObject.put(key, "string")
                    }
                    is Set<*> -> {
                        val arr = JSONArray()
                        value.forEach { item ->
                            if (item != null) arr.put(item.toString())
                        }
                        settingsObject.put(key, arr)
                        typesObject.put(key, "set")
                    }
                }
            }
            put("settings", settingsObject)
            put("types", typesObject)

            // Embed custom shortcut icon bitmaps as Base64 strings
            // Includes: actual shortcuts (shortcut:/custom:) AND manually overridden app icons
            val iconsObject = JSONObject()
            try {
                val dir = java.io.File(context.filesDir, "shortcut_icons")
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.forEach { iconFile ->
                        val key = iconFile.nameWithoutExtension
                        if (iconFile.isFile && iconFile.length() > 0 && iconFile.name.endsWith(".png")) {
                            val bytes = iconFile.readBytes()
                            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
                            iconsObject.put(key, b64)
                        }
                    }
                }
            } catch (e: Exception) { logSwallowed(TAG, "exportToJson:108", e) }
            if (iconsObject.length() > 0) {
                put("shortcut_icons", iconsObject)
            }

            // Record which tokens were manually overridden so import can restore the flag
            val manualOverrides = LightspeedIconManager.getManuallyOverriddenTokens(context)
            if (manualOverrides.isNotEmpty()) {
                val arr = JSONArray()
                manualOverrides.forEach { arr.put(it) }
                put("manual_icon_overrides", arr)
            }

            // Export 3rd-party AppWidget provider/dimension manifest across Hosts 2048/2049/2050
            val hostedWidgets = LightspeedHostedWidgetBackupHelper.exportHostedWidgets(context, context.defaultPrefs())
            if (hostedWidgets.length() > 0) {
                put("hosted_widgets", hostedWidgets)
            }
        }

        return root.toString(2)
    }

    fun exportToFile(context: Context, uri: Uri): Result<Int> {
        return try {
            val jsonString = exportToJson(context)
            val bytes = jsonString.toByteArray(Charsets.UTF_8)

            val written = try {
                context.contentResolver.openFileDescriptor(uri, "wt")?.use { pfd ->
                    java.io.FileOutputStream(pfd.fileDescriptor).use { fos ->
                        fos.write(bytes)
                        fos.flush()
                        try { pfd.fileDescriptor.sync() } catch (e: Exception) { logSwallowed(TAG, "exportToFile:135", e) }
                    }
                }
                true
            } catch (_: Exception) {
                false
            }

            if (!written) {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(bytes)
                    stream.flush()
                } ?: return Result.failure(IllegalStateException("Could not open output stream for $uri"))
            }

            val count = context.defaultPrefs().all.size
            Log.i(TAG, "Exported $count entries (${bytes.size} bytes) successfully to $uri")
            Result.success(count)
        } catch (e: Exception) {
            Log.e(TAG, "Export failed", e)
            Result.failure(e)
        }
    }

    fun importFromJson(context: Context, jsonString: String): Result<Int> {
        return try {
            val cleanJson = jsonString.trim().removePrefix("\uFEFF").trim()
            if (cleanJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Backup payload is empty"))
            }

            val root = JSONObject(cleanJson)
            val settingsObject = if (root.has("settings") && root.optJSONObject("settings") != null) {
                root.getJSONObject("settings")
            } else {
                root
            }
            val typesObject = root.optJSONObject("types")
            val prefs = context.defaultPrefs()
            val editor = prefs.edit()

            val backupVersion = root.optInt("backupVersion", 1)
            if (backupVersion < BACKUP_VERSION) {
                Log.w(TAG, "Importing legacy backup version $backupVersion (current: $BACKUP_VERSION). Running migration.")
                migrateFromV1(editor)
            }

            var importedCount = 0
            val keys = settingsObject.keys()
            while (keys.hasNext()) {
                val rawKey = keys.next()
                val key = if (rawKey == "pref_omniscient_audio_dock_enabled") {
                    LightspeedPreferences.KEY_SONIC_DECK_ENABLED
                } else {
                    rawKey
                }
                if (rawKey == "app" || rawKey == "packageName" || rawKey == "backupVersion" || rawKey == "exportedAt" || rawKey == "exportedAtFormatted" || rawKey == "device" || rawKey == "types" || isExcludedKey(key)) {
                    continue
                }

                if (key in RESTRICTED_SYSTEM_STATE_KEYS) {
                    Log.w(TAG, "Skipping restricted system state key during import: $key")
                    continue
                }

                if (settingsObject.isNull(rawKey)) {
                    continue
                }

                val value = settingsObject.get(rawKey)
                if (key == LightspeedPreferences.KEY_PERIMETER_PROTECTED_SERVICES || key == LightspeedPreferences.KEY_PINNED_ACCESSIBILITY_SERVICES || key == LightspeedPreferences.KEY_CLOAKED_ACCESSIBILITY_SERVICES) {
                    val validSet = mutableSetOf<String>()
                    if (value is JSONArray) {
                        for (i in 0 until value.length()) {
                            val comp = value.optString(i, "").trim()
                            if (comp.isNotEmpty() && ShellArgGuard.isComponent(comp)) {
                                validSet.add(comp)
                            }
                        }
                    }
                    editor.putStringSet(key, validSet)
                    importedCount++
                    continue
                }
                if (key.startsWith(LightspeedPreferences.KEY_ACTION_METHOD_APPS_PREFIX)) {
                    val rawValue = when (value) {
                        is String -> value
                        is JSONArray -> {
                            val list = mutableListOf<String>()
                            for (i in 0 until value.length()) {
                                list.add(value.getString(i))
                            }
                            list.joinToString(",")
                        }
                        else -> value.toString()
                    }
                    val cleaned = rawValue.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(",")
                    editor.putString(key, cleaned)
                    importedCount++
                    continue
                }
                if (key.startsWith(LightspeedPreferences.KEY_ACTION_BEHAVIOR_PREFIX)) {
                    if (value !is String) {
                        Log.w(TAG, "Ignoring non-string value for action behavior key: $key")
                        continue
                    }
                    val token = key.removePrefix(LightspeedPreferences.KEY_ACTION_BEHAVIOR_PREFIX)
                    val finalValue = if (token == "system:split_screen" || token == "system:close_app" || token == "system:popup_window" || token == "system:freeform" || ActionMethods.isMethodAction(token)) {
                        val validIds = setOf(
                            ActionMethods.AUTO,
                            ActionMethods.SHIZUKU,
                            ActionMethods.A11Y_ACTION,
                            ActionMethods.RECENTS_CLICK,
                            ActionMethods.RECENTS_DISMISS,
                            ActionMethods.RECENTS_BUTTON,
                            ActionMethods.SCROLL_POSITION,
                            ActionMethods.SCROLL_PAGE,
                            ActionMethods.SCROLL_STEP,
                            ActionMethods.SCROLL_SWIPE
                        )
                        val filtered = value.split(",")
                            .map { it.trim() }
                            .filter { it in validIds }
                        if (filtered.isEmpty()) ActionMethods.AUTO else filtered.joinToString(",")
                    } else {
                        value
                    }
                    editor.putString(key, finalValue)
                    importedCount++
                    continue
                }
                if (key == LightspeedPreferences.KEY_BATTERY_CYCLE_SOURCE) {
                    val rawSrc = value.toString().trim()
                    if (rawSrc in setOf("auto", "system", "lightspeed")) {
                        editor.putString(key, rawSrc)
                        importedCount++
                    }
                    continue
                }
                if (key == LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE) {
                    val rawMode = value.toString().trim()
                    val validModes = setOf(
                        LightspeedPreferences.WEEK_CYCLE_SATURDAY,
                        LightspeedPreferences.WEEK_CYCLE_SUNDAY,
                        LightspeedPreferences.WEEK_CYCLE_MONDAY,
                        LightspeedPreferences.WEEK_CYCLE_MONTHLY_7DAY
                    )
                    if (rawMode in validModes) {
                        editor.putString(key, rawMode)
                        importedCount++
                    }
                    continue
                }
                if (isActionTokenKey(key)) {
                    if (value is JSONArray) {
                        val validSet = mutableSetOf<String>()
                        for (i in 0 until value.length()) {
                            val item = value.optString(i, "").trim()
                            if (item.isNotEmpty() && isValidSingleActionToken(item)) {
                                validSet.add(item)
                            }
                        }
                        editor.putStringSet(key, validSet)
                        importedCount++
                        continue
                    }
                    val valueStr = value.toString()
                    if (isCsvActionTokenKey(key) && value is String) {
                        if (valueStr.length > 65_536 || valueStr.any { it.code < 32 && it != '\t' } || valueStr.contains('`') || valueStr.contains("\$(")) {
                            Log.w(TAG, "Rejecting invalid CSV action token value for key: $key")
                            continue
                        }
                        val filteredCsv = if (valueStr.isBlank()) {
                            ""
                        } else {
                            valueStr.split(",")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() && isValidSingleActionToken(it) }
                                .joinToString(",")
                        }
                        editor.putString(key, filteredCsv)
                        importedCount++
                        continue
                    }
                    if (!isValidActionTokenValue(key, valueStr)) {
                        Log.w(TAG, "Rejecting invalid action token value for key: $key")
                        continue
                    }
                }
                val declaredType = typesObject?.optString(rawKey)?.takeIf { it.isNotEmpty() }
                    ?: typesObject?.optString(key)

                if (!declaredType.isNullOrEmpty()) {
                    when (declaredType) {
                        "bool" -> editor.putBoolean(key, if (value is Boolean) value else value.toString().toBoolean())
                        "int" -> editor.putInt(key, if (value is Number) value.toInt() else value.toString().toIntOrNull() ?: 0)
                        "long" -> editor.putLong(key, if (value is Number) value.toLong() else value.toString().toLongOrNull() ?: 0L)
                        "float" -> editor.putFloat(key, if (value is Number) value.toFloat() else value.toString().toFloatOrNull() ?: 0f)
                        "string" -> editor.putString(key, value.toString())
                        "set" -> {
                            val set = mutableSetOf<String>()
                            if (value is JSONArray) {
                                for (i in 0 until value.length()) {
                                    set.add(value.getString(i))
                                }
                            }
                            editor.putStringSet(key, set)
                        }
                        else -> editor.putString(key, value.toString())
                    }
                    importedCount++
                    continue
                }

                // Heuristic fallback for legacy backups without declared type
                val existingVal = prefs.all[key]
                when (value) {
                    is Boolean -> {
                        editor.putBoolean(key, value)
                        importedCount++
                    }
                    is Number -> {
                        if (existingVal is Float || value is Double || key.startsWith(LightspeedPreferences.KEY_PER_APP_VOLUME_PREFIX) || key == LightspeedPreferences.KEY_BACK_TAP_THRESHOLD || key.contains("threshold") || key.contains("scale") || key.contains("friction") || key.contains("sensitivity") || key.contains("velocity")) {
                            editor.putFloat(key, value.toFloat())
                        } else if (existingVal is Long || key.endsWith("_time") || key.endsWith("_timestamp") || key == LightspeedPreferences.KEY_BATTERY_TRACKED_MILLICYCLES) {
                            editor.putLong(key, value.toLong())
                        } else {
                            editor.putInt(key, value.toInt())
                        }
                        importedCount++
                    }
                    is String -> {
                        if (existingVal is Boolean) {
                            editor.putBoolean(key, value.toBoolean())
                        } else if (existingVal is Float || key == LightspeedPreferences.KEY_BACK_TAP_THRESHOLD) {
                            val floatVal = value.toFloatOrNull()
                            if (floatVal != null) editor.putFloat(key, floatVal) else editor.putString(key, value)
                        } else if (existingVal is Int || key.startsWith("pref_hardware_") || key.startsWith("pref_sidebar_") || key.startsWith("pref_statusbar_") || key.startsWith("pref_bottom_statusbar_") || key.startsWith("pref_notch_") || key.startsWith("pref_horizon_rail_") || key.startsWith("last_active_set_index") || key == LightspeedPreferences.KEY_REFUELING_WIDGET_ID || key == LightspeedPreferences.KEY_CAPSULE_WIDGET_ID || key == LightspeedPreferences.KEY_REFUELING_STACK_LAST_PAGE || key == LightspeedPreferences.KEY_REFUELING_GRID_GAP_DP || key.startsWith("widget_width_pct_") || key.startsWith("widget_height_") || key == LightspeedPreferences.KEY_MEDIA_SKIP_SECONDS || key == LightspeedPreferences.KEY_MEDIA_SKIP_FORWARD_SECONDS || key == LightspeedPreferences.KEY_MEDIA_SKIP_BACKWARD_SECONDS || key == LightspeedPreferences.KEY_CHARGE_LIMIT_PERCENTAGE) {
                            val intVal = value.toIntOrNull()
                            if (intVal != null) editor.putInt(key, intVal) else editor.putString(key, value)
                        } else if (existingVal is Long || key.endsWith("_time") || key.endsWith("_timestamp") || key == LightspeedPreferences.KEY_BATTERY_TRACKED_MILLICYCLES) {
                            val longVal = value.toLongOrNull()
                            if (longVal != null) editor.putLong(key, longVal) else editor.putString(key, value)
                        } else {
                            if (value == "true" || value == "false") {
                                if (key.startsWith("pref_") && (key.endsWith("_enabled") || key.endsWith("_demoted") || key.endsWith("_armed") || key.endsWith("_guard") || key.endsWith("_unlocked") || key.endsWith("_shadow") || key.endsWith("_glow") || key.endsWith("_caps") || key.endsWith("_preview") || key.endsWith("_dismissed") || key.endsWith("_lockscreen"))) {
                                    editor.putBoolean(key, value.toBoolean())
                                } else {
                                    editor.putString(key, value)
                                }
                            } else {
                                editor.putString(key, value)
                            }
                        }
                        importedCount++
                    }
                    is JSONArray -> {
                        val set = mutableSetOf<String>()
                        for (i in 0 until value.length()) {
                            set.add(value.getString(i))
                        }
                        editor.putStringSet(key, set)
                        importedCount++
                    }
                    else -> {
                        editor.putString(key, value.toString())
                        importedCount++
                    }
                }
            }

            if (settingsObject.isNull(LightspeedPreferences.KEY_DECK_STYLE)) {
                editor.remove(LightspeedPreferences.KEY_DECK_STYLE)
            }
            if (settingsObject.isNull(LightspeedPreferences.KEY_GRAVITY_HUD_STYLE)) {
                editor.remove(LightspeedPreferences.KEY_GRAVITY_HUD_STYLE)
            }

            val success = editor.commit()
            if (!success) {
                editor.apply()
            }

            // Re-allocate & silently rebind 3rd-party AppWidgets (and persist 1-tap fallbacks if needed)
            try {
                LightspeedHostedWidgetBackupHelper.importHostedWidgets(context, prefs, root)
            } catch (e: Exception) { logSwallowed(TAG, "importFromJson:hostedWidgets", e) }

            // Restore custom shortcut icons from Base64
            // Includes shortcuts AND manually overridden app: tokens
            val iconsObject = root.optJSONObject("shortcut_icons")
            if (iconsObject != null) {
                try {
                    val dir = java.io.File(context.filesDir, "shortcut_icons")
                    if (!dir.exists()) dir.mkdirs()
                    val iconKeys = iconsObject.keys()
                    while (iconKeys.hasNext()) {
                        val key = iconKeys.next()
                        if (key.matches(Regex("^-?[0-9a-zA-Z_]+$"))) {
                            val b64 = iconsObject.optString(key, "")
                            if (b64.isNotBlank()) {
                                val bytes = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
                                val file = java.io.File(dir, "$key.png")
                                file.writeBytes(bytes)
                            }
                        }
                    }

                    // Restore the manual override flag set in SharedPreferences
                    val manualOverridesArr = root.optJSONArray("manual_icon_overrides")
                    if (manualOverridesArr != null) {
                        for (i in 0 until manualOverridesArr.length()) {
                            val token = manualOverridesArr.optString(i, "")
                            if (token.isNotBlank() && isValidSingleActionToken(token)) {
                                LightspeedIconManager.markAsManuallyOverridden(context, token)
                            }
                        }
                    }
                } catch (e: Exception) { logSwallowed(TAG, "importFromJson:311", e) }
            }

            // Always flush all in-memory caches and hot reload live overlay
            try {
                CockpitGearRepository.clearCache()
                CockpitGimbalConfigCache.flush()
                LightspeedShortcutManager.clearMemoryCache()
                LightspeedIconManager.clearCache()
                com.sbf.lightspeed.system.sonic.SonicAppVolumeEngine.refreshActiveAudioPlayers(context)
                com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine.initialize(context)
                com.sbf.lightspeed.system.sonic.SonicChannelRouter.applyRoutingRules(context)
                com.sbf.lightspeed.system.bot.LightspeedBotEngine.stopReplay()
                com.sbf.lightspeed.system.bot.LightspeedBotEngine.stopContinuousLoop()
                com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
                com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.refreshMacroButtonsState()
                com.sbf.lightspeed.widget.LightspeedWidgetHostEngine.startIfNeeded(context)
                com.sbf.lightspeed.widget.LightspeedStackWidgetProvider.notifyUpdate(context)
                com.sbf.lightspeed.widget.SpacePodWidgetProvider.notifyUpdate(context)
                com.sbf.lightspeed.widget.LightspeedFolderWidgetProvider.notifyUpdate(context)
                LightspeedPreferences.refreshDeckGlassStyle(context)
                LightspeedPreferences.refreshDeckBackdropStyle(context)
                LightspeedPreferences.refreshLiquidGlassConfig(context)
                LightspeedPreferences.refreshCentralCommandTypography(context)
                LightspeedLanguageEngine.init(context)
                com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.init(context)
                com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.init(context)
                com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.init(context)
                LightspeedBackTapEngine.reloadPreferences()
                BackdropBlurModeManager.init(context)
                DeckThemeManager.refresh(context)
                LightspeedAccessibilityService.instance?.overlayView?.let { overlay ->
                    overlay.dataBridge.refreshCacheAsync {
                        overlay.post {
                            overlay.categoryAppsCache.clear()
                            overlay.categoryGridCache.clear()
                            overlay.categoryHeightCache.clear()
                            overlay.lastLoadedCategoryId = null
                            overlay.destroyAppWidgetHost()
                            overlay.invalidate()
                        }
                    }
                }
                safeReloadPreferences()
            } catch (e: Exception) { logSwallowed(TAG, "importFromJson:323", e) }
            Log.i(TAG, "Imported and committed $importedCount settings entries successfully")
            Result.success(importedCount)
        } catch (e: Exception) {
            Log.e(TAG, "Import failed", e)
            Result.failure(e)
        }
    }

    private fun readStringFromUri(context: Context, uri: Uri): String {
        // Tier 1: Direct File check
        val uriPath = uri.path
        if (uri.scheme == "file" || uriPath?.startsWith("/storage/") == true) {
            try {
                if (uriPath.isNullOrBlank()) {
                    Log.w(TAG, "readStringFromUri: URI path is null or blank for URI $uri")
                    return ""
                }
                val directFile = java.io.File(uriPath)
                if (directFile.exists() && directFile.length() > 0) {
                    val content = directFile.readText(Charsets.UTF_8)
                    if (content.isNotBlank()) return content
                }
            } catch (e: Exception) { logSwallowed(TAG, "readStringFromUri:342", e) }
        }

        // Tier 2: Raw byte read from ContentResolver openInputStream
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.isNotEmpty()) {
                    val content = String(bytes, Charsets.UTF_8)
                    if (content.isNotBlank()) return content
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Tier 2 openInputStream failed: ${e.message}")
        }

        // Tier 3: Direct ParcelFileDescriptor read
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                java.io.FileInputStream(pfd.fileDescriptor).use { fis ->
                    val bytes = fis.readBytes()
                    if (bytes.isNotEmpty()) {
                        val content = String(bytes, Charsets.UTF_8)
                        if (content.isNotBlank()) return content
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Tier 3 openFileDescriptor failed: ${e.message}")
        }

        // Tier 4: Document raw path extraction
        try {
            val path = uri.path ?: ""
            if (path.contains("raw:")) {
                val rawPath = path.substringAfter("raw:")
                val f = java.io.File(rawPath)
                if (f.exists() && f.length() > 0) {
                    val content = f.readText(Charsets.UTF_8)
                    if (content.isNotBlank()) return content
                }
            }
        } catch (e: Exception) { logSwallowed(TAG, "readStringFromUri:384", e) }

        throw IllegalStateException("Selected file returned 0 bytes (payload empty). Please try picking the file directly from Internal Storage or Downloads.")
    }

    fun importFromFile(context: Context, uri: Uri): Result<Int> {
        return try {
            Log.i(TAG, "Importing from uri: $uri (scheme=${uri.scheme})")
            val jsonString = readStringFromUri(context, uri)
            Log.i(TAG, "Read ${jsonString.length} chars from $uri")
            importFromJson(context, jsonString)
        } catch (e: Exception) {
            Log.e(TAG, "File read during import failed for $uri", e)
            Result.failure(e)
        }
    }

    fun resetToDefaults(context: Context) {
        val prefs = context.defaultPrefs()
        prefs.edit().clear().commit()
        try {
            java.io.File(context.filesDir, "shortcut_icons").deleteRecursively()
        } catch (e: Exception) { logSwallowed(TAG, "resetToDefaults:icons", e) }
        LightspeedPreferences.initializeDefaults(context)
        CockpitGearRepository.clearCache()
        CockpitGimbalConfigCache.flush()
        LightspeedShortcutManager.clearMemoryCache()
        LightspeedIconManager.clearCache()
        com.sbf.lightspeed.system.bot.LightspeedBotEngine.stopReplay()
        com.sbf.lightspeed.system.bot.LightspeedBotEngine.stopContinuousLoop()
        com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
        com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.refreshMacroButtonsState()
        LightspeedPreferences.refreshDeckGlassStyle(context)
        LightspeedPreferences.refreshDeckBackdropStyle(context)
        LightspeedPreferences.refreshLiquidGlassConfig(context)
        LightspeedPreferences.refreshCentralCommandTypography(context)
        LightspeedLanguageEngine.init(context)
        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.init(context)
        com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.init(context)
        com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay.init(context)
        LightspeedBackTapEngine.reloadPreferences()
        DeckThemeManager.refresh(context)
        BackdropBlurModeManager.init(context)
        LightspeedAccessibilityService.instance?.overlayView?.let { overlay ->
            overlay.dataBridge.refreshCacheAsync {
                overlay.post {
                    overlay.categoryAppsCache.clear()
                    overlay.categoryGridCache.clear()
                    overlay.categoryHeightCache.clear()
                    overlay.lastLoadedCategoryId = null
                    overlay.invalidate()
                }
            }
        }
        safeReloadPreferences()
        Log.i(TAG, "All preferences reset to default values")
    }

    private fun isActionTokenKey(key: String): Boolean {
        return key.startsWith("pref_macro_action_") ||
                key == "pref_central_command_long_press_action" ||
                key == LightspeedPreferences.KEY_POWER_SINGLE_PRESS ||
                key == LightspeedPreferences.KEY_POWER_DOUBLE_PRESS ||
                key == LightspeedPreferences.KEY_POWER_HOLD ||
                key == LightspeedPreferences.KEY_POWER_PRESS_THEN_HOLD ||
                key == LightspeedPreferences.KEY_POWER_LONG_PRESS_ACTION ||
                key == LightspeedPreferences.KEY_VOL_UP_LONG_PRESS ||
                key == LightspeedPreferences.KEY_VOL_DOWN_LONG_PRESS ||
                key == LightspeedPreferences.KEY_CHORD_DOWN_HOLD_UP_TAP ||
                key == LightspeedPreferences.KEY_CHORD_UP_HOLD_DOWN_TAP ||
                key == LightspeedPreferences.KEY_CHORD_DOWN_HOLD_UP_HOLD ||
                key == LightspeedPreferences.KEY_CHORD_UP_HOLD_DOWN_HOLD ||
                key == LightspeedPreferences.KEY_SEQ_UP_THEN_DOWN ||
                key == LightspeedPreferences.KEY_SEQ_DOWN_THEN_UP ||
                key == LightspeedPreferences.KEY_SEQ_DOWN_TAP_THEN_UP_HOLD ||
                key == LightspeedPreferences.KEY_SEQ_UP_TAP_THEN_DOWN_HOLD ||
                key == LightspeedPreferences.KEY_BACK_TAP_DOUBLE ||
                key == LightspeedPreferences.KEY_BACK_TAP_TRIPLE ||
                key == LightspeedPreferences.KEY_SPLIT_WITH_APP_TARGET ||
                key == LightspeedPreferences.KEY_PICKER_PINNED_APPS ||
                key == LightspeedPreferences.KEY_WIDGET_PICKER_PINNED_APPS ||
                (key.startsWith("gear_set_") && (key.contains("ring") || key.contains("_packages")))
    }

    private fun isCsvActionTokenKey(key: String): Boolean {
        return key == LightspeedPreferences.KEY_PICKER_PINNED_APPS ||
                key == LightspeedPreferences.KEY_WIDGET_PICKER_PINNED_APPS ||
                (key.startsWith("gear_set_") && (key.contains("ring") || key.contains("_packages")))
    }

    private fun isValidSingleActionToken(token: String): Boolean {
        val trimmed = token.trim()
        if (trimmed.isEmpty() || trimmed == "none") return true
        if (trimmed.length > 4096) return false
        if (trimmed.any { it.code < 32 && it != '\t' }) return false
        if (trimmed.contains('`') || trimmed.contains("\$(")) return false

        if (trimmed.startsWith("app:")) {
            val pkg = trimmed.removePrefix("app:")
            if (!ShellArgGuard.isPackage(pkg)) return false
        } else if (
            trimmed.startsWith("shortcut:") ||
            trimmed.startsWith("custom:") ||
            trimmed.startsWith("caller;") ||
            trimmed.contains(";b64uri=") ||
            trimmed.contains("b64uri=") ||
            trimmed.contains(";label=")
        ) {
            val body = trimmed.substringAfter(":")
            val pkg = if (body.contains("pkg=")) {
                body.substringAfter("pkg=").substringBefore(";")
            } else if (body.contains("package=")) {
                body.substringAfter("package=").substringBefore(";")
            } else ""

            if (pkg.isNotEmpty() && !ShellArgGuard.isPackage(pkg)) return false

            val act = if (body.contains("act=")) {
                body.substringAfter("act=").substringBefore(";")
            } else if (body.contains("activity=")) {
                body.substringAfter("activity=").substringBefore(";")
            } else ""

            if (act.isNotEmpty() && !ShellArgGuard.isClassName(act)) return false
        } else if (
            !trimmed.startsWith("system:") &&
            !trimmed.startsWith("action:") &&
            !trimmed.startsWith("bot:") &&
            !trimmed.startsWith("#Intent;") &&
            !trimmed.startsWith("intent:") &&
            !trimmed.startsWith("widget:") &&
            !trimmed.startsWith("app_widget:") &&
            !trimmed.startsWith("folder:") &&
            !MANUAL_OVERRIDE_ALIAS_REGEX.matches(trimmed)
        ) {
            val validPlain = if (trimmed.contains("/")) {
                ShellArgGuard.isComponent(trimmed)
            } else {
                ShellArgGuard.isPackage(trimmed)
            }
            if (!validPlain) return false
        }
        return true
    }

    private fun isValidActionTokenValue(key: String, valueStr: String): Boolean {
        if (valueStr.any { it.code < 32 && it != '\t' }) return false
        val maxLen = if (isCsvActionTokenKey(key)) 65_536 else 4096
        if (valueStr.length > maxLen) return false
        if (valueStr.contains('`') || valueStr.contains("\$(")) return false

        if (isCsvActionTokenKey(key)) {
            val tokens = valueStr.split(",")
            for (token in tokens) {
                if (!isValidSingleActionToken(token)) return false
            }
        } else {
            if (!isValidSingleActionToken(valueStr)) return false
        }

        return true
    }
}
