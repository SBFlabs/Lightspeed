package com.sbf.lightspeed.system

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Exports & restores 3rd-party Android AppWidgets across Lightspeed's three widget hosts
 * (`2048` Refueling Bay, `2049` Home Stack Overlay, `2050` Category Cruise HUD) during
 * Config Vault backup/restore, including silent Shizuku `appwidget grantbind` rebinding and
 * persistent 1-tap fallback metadata when OS bind confirmation or configuration is required.
 */
object LightspeedHostedWidgetBackupHelper {

    interface PendingWidgetRestoreHost {
        fun restorePendingWidget(pending: PendingWidgetRestore)
    }

    private const val TAG = "LightspeedWidgetVault"
    private const val PENDING_FILE_NAME = "pending_hosted_widgets.json"

    const val HOST_REFUELING = 2048
    const val HOST_HOME_STACK = 2049
    const val HOST_CRUISE_HUD = 2050

    data class PendingWidgetRestore(
        val widgetId: Int,
        val hostId: Int,
        val providerPackage: String,
        val providerClass: String,
        val label: String,
        val needsBind: Boolean,
        val needsConfigure: Boolean
    ) {
        val componentName: ComponentName
            get() = ComponentName(providerPackage, providerClass)
    }

    private val pendingLock = Any()
    private val pendingByWidgetId = ConcurrentHashMap<Int, PendingWidgetRestore>()

    @Volatile
    private var pendingLoaded = false

    val pendingVersion = mutableIntStateOf(0)

    fun exportHostedWidgets(context: Context, prefs: SharedPreferences): JSONArray {
        val appCtx = context.applicationContext ?: context
        ensurePendingLoaded(appCtx)
        val awm = AppWidgetManager.getInstance(appCtx)
        val pm = appCtx.packageManager

        val hostOwnedIds = mapOf(
            HOST_REFUELING to safeHostIds(appCtx, HOST_REFUELING),
            HOST_HOME_STACK to safeHostIds(appCtx, HOST_HOME_STACK),
            HOST_CRUISE_HUD to safeHostIds(appCtx, HOST_CRUISE_HUD)
        )

        val entries = LinkedHashMap<Int, JSONObject>()
        val idToDefaultHost = collectAllReferencedWidgetIds(prefs)

        for ((oldWidgetId, defaultHostId) in idToDefaultHost) {
            if (oldWidgetId <= 0 || entries.containsKey(oldWidgetId)) continue
            val hostId = hostOwnedIds.entries.firstOrNull { oldWidgetId in it.value }?.key ?: defaultHostId
            val info = try { awm.getAppWidgetInfo(oldWidgetId) } catch (_: Exception) { null }
            val pending = pendingByWidgetId[oldWidgetId]

            val providerPkg = info?.provider?.packageName ?: pending?.providerPackage ?: continue
            val providerCls = info?.provider?.className ?: pending?.providerClass ?: continue
            val label = try {
                info?.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) { null } ?: pending?.label ?: providerPkg

            val opts = try { awm.getAppWidgetOptions(oldWidgetId) } catch (_: Exception) { Bundle.EMPTY }
            val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val maxW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val maxH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

            entries[oldWidgetId] = JSONObject().apply {
                put("oldWidgetId", oldWidgetId)
                put("hostId", hostId)
                put("providerPackage", providerPkg)
                put("providerClass", providerCls)
                put("label", label)
                if (minW > 0) put("minW", minW)
                if (minH > 0) put("minH", minH)
                if (maxW > 0) put("maxW", maxW)
                if (maxH > 0) put("maxH", maxH)
            }
        }

        return JSONArray().apply {
            entries.values.forEach { put(it) }
        }
    }

    fun importHostedWidgets(context: Context, prefs: SharedPreferences, rootJson: JSONObject) {
        val arr = rootJson.optJSONArray("hosted_widgets") ?: return
        if (arr.length() == 0) {
            replaceAllPending(context, emptyList())
            return
        }

        val appCtx = context.applicationContext ?: context
        val awm = AppWidgetManager.getInstance(appCtx)
        val installedByCn = awm.installedProviders.associateBy { it.provider }
        val hosts = HashMap<Int, AppWidgetHost>()
        var attemptedShizukuGrant = false
        val idRemap = HashMap<Int, Int>()
        val newPending = ArrayList<PendingWidgetRestore>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val oldId = obj.optInt("oldWidgetId", -1)
            val hostId = obj.optInt("hostId", HOST_REFUELING).let {
                if (it == HOST_REFUELING || it == HOST_HOME_STACK || it == HOST_CRUISE_HUD) it else HOST_REFUELING
            }
            val pkg = obj.optString("providerPackage", "").trim()
            val cls = obj.optString("providerClass", "").trim()
            val label = obj.optString("label", pkg).ifBlank { pkg }
            if (oldId <= 0 || pkg.isBlank() || cls.isBlank()) continue

            val providerCn = ComponentName(pkg, cls)
            val providerInfo = installedByCn[providerCn] ?: continue

            val host = hosts.getOrPut(hostId) { AppWidgetHost(appCtx, hostId) }
            val newId = try { host.allocateAppWidgetId() } catch (e: Exception) {
                logSwallowed(TAG, "allocateAppWidgetId", e)
                -1
            }
            if (newId <= 0) continue

            val options = Bundle().apply {
                obj.optInt("minW", 0).takeIf { it > 0 }?.let { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, it) }
                obj.optInt("minH", 0).takeIf { it > 0 }?.let { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, it) }
                obj.optInt("maxW", 0).takeIf { it > 0 }?.let { putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, it) }
                obj.optInt("maxH", 0).takeIf { it > 0 }?.let { putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, it) }
            }

            var bound = tryBind(awm, newId, providerCn, options)
            if (!bound && !attemptedShizukuGrant && ElevatedTaskCloser.isShizukuActive) {
                attemptedShizukuGrant = true
                grantBindViaShizuku(appCtx)
                bound = tryBind(awm, newId, providerCn, options)
            }

            val needsConfig = providerRequiresConfigure(providerInfo)
            idRemap[oldId] = newId
            if (!bound || needsConfig) {
                newPending.add(
                    PendingWidgetRestore(
                        widgetId = newId,
                        hostId = hostId,
                        providerPackage = pkg,
                        providerClass = cls,
                        label = label,
                        needsBind = !bound,
                        needsConfigure = needsConfig
                    )
                )
            }
        }

        replaceAllPending(appCtx, newPending)
        if (idRemap.isNotEmpty()) {
            rewriteWidgetIdsInPrefs(prefs, idRemap)
        }
        Log.i(TAG, "Restored ${idRemap.size} hosted widget mappings (${newPending.size} awaiting 1-tap action)")
    }

    fun getPendingRestore(context: Context, widgetId: Int): PendingWidgetRestore? {
        if (widgetId <= 0) return null
        ensurePendingLoaded(context)
        return pendingByWidgetId[widgetId]
    }

    fun clearPendingRestore(context: Context, widgetId: Int) {
        if (widgetId <= 0) return
        ensurePendingLoaded(context)
        if (pendingByWidgetId.remove(widgetId) != null) {
            persistPending(context)
            pendingVersion.intValue++
        }
    }

    private fun tryBind(
        awm: AppWidgetManager,
        widgetId: Int,
        provider: ComponentName,
        options: Bundle
    ): Boolean = try {
        awm.bindAppWidgetIdIfAllowed(widgetId, provider, if (options.isEmpty) null else options)
    } catch (_: Exception) {
        try {
            awm.bindAppWidgetIdIfAllowed(widgetId, provider)
        } catch (_: Exception) {
            false
        }
    }

    private fun providerRequiresConfigure(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val optional = (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0
            if (optional) return false
        }
        return true
    }

    private fun grantBindViaShizuku(context: Context) {
        val pkg = context.packageName
        if (!ShellArgGuard.isPackage(pkg)) return
        val userId = (Process.myUid() / 100_000).coerceAtLeast(0)
        try {
            val proc = ElevatedTaskCloser.execShizuku("appwidget grantbind --package $pkg --user $userId 2>/dev/null")
            proc?.waitFor()
        } catch (e: Exception) {
            logSwallowed(TAG, "grantBindViaShizuku", e)
        }
    }

    private fun safeHostIds(context: Context, hostId: Int): Set<Int> = try {
        AppWidgetHost(context, hostId).appWidgetIds.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun collectAllReferencedWidgetIds(prefs: SharedPreferences): Map<Int, Int> {
        val map = LinkedHashMap<Int, Int>()
        val all = prefs.all
        for ((key, value) in all) {
            when {
                key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX) && value is String -> {
                    for (token in value.split(",")) {
                        val parts = token.trim().split(":")
                        if (parts.firstOrNull() == "app_widget") {
                            parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }?.let {
                                map.putIfAbsent(it, HOST_CRUISE_HUD)
                            }
                        }
                    }
                }
                (key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_WIDGET_ID_PREFIX) ||
                    key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_WIDGET_ID_PREFIX) ||
                    key == LightspeedPreferences.KEY_CAPSULE_WIDGET_ID) && value is Int -> {
                    if (value > 0) map.putIfAbsent(value, HOST_CRUISE_HUD)
                }
                (key == LightspeedPreferences.KEY_REFUELING_WIDGET_ID ||
                    key == LightspeedPreferences.KEY_REFUELING_STACK_PINNED_WIDGET_ID) && value is Int -> {
                    if (value > 0) map.putIfAbsent(value, HOST_REFUELING)
                }
                (key == LightspeedPreferences.KEY_REFUELING_WIDGET_IDS ||
                    key == LightspeedPreferences.KEY_REFUELING_STACK_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_PORTRAIT_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_LANDSCAPE_PROFILE) && value is String -> {
                    parseIdListString(value).forEach { map.putIfAbsent(it, HOST_REFUELING) }
                }
            }
        }
        return map
    }

    private fun parseIdListString(raw: String): List<Int> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            return try {
                val arr = JSONArray(trimmed)
                (0 until arr.length()).mapNotNull { idx -> arr.optInt(idx, -1).takeIf { it > 0 } }
            } catch (_: Exception) {
                emptyList()
            }
        }
        return trimmed.split(",").mapNotNull { it.trim().toIntOrNull()?.takeIf { id -> id > 0 } }
    }

    private fun rewriteWidgetIdsInPrefs(prefs: SharedPreferences, remap: Map<Int, Int>) {
        val all = prefs.all
        val editor = prefs.edit()
        for ((key, value) in all) {
            when {
                key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_ITEMS_PREFIX) && value is String -> {
                    val rewritten = value.split(",").joinToString(",") { rawTok ->
                        val parts = rawTok.trim().split(":").toMutableList()
                        if (parts.size >= 2 && parts[0] == "app_widget") {
                            val oldId = parts[1].toIntOrNull()
                            val newId = if (oldId != null) remap[oldId] else null
                            if (newId != null) parts[1] = newId.toString()
                        }
                        parts.joinToString(":")
                    }
                    if (rewritten != value) editor.putString(key, rewritten)
                }
                (key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_WIDGET_ID_PREFIX) ||
                    key.startsWith(LightspeedPreferences.KEY_CATEGORY_HUD_SLOT2_WIDGET_ID_PREFIX) ||
                    key == LightspeedPreferences.KEY_CAPSULE_WIDGET_ID ||
                    key == LightspeedPreferences.KEY_REFUELING_WIDGET_ID ||
                    key == LightspeedPreferences.KEY_REFUELING_STACK_PINNED_WIDGET_ID) && value is Int -> {
                    remap[value]?.let { editor.putInt(key, it) }
                }
                (key == LightspeedPreferences.KEY_REFUELING_WIDGET_IDS ||
                    key == LightspeedPreferences.KEY_REFUELING_STACK_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_PORTRAIT_PROFILE ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_LANDSCAPE_PROFILE) && value is String -> {
                    val rewritten = remapIdListString(value, remap)
                    if (rewritten != value) editor.putString(key, rewritten)
                }
                (key == LightspeedPreferences.KEY_REFUELING_GRID_SPECS_PORTRAIT ||
                    key == LightspeedPreferences.KEY_REFUELING_GRID_SPECS_LANDSCAPE) && value is String -> {
                    val rewritten = remapGridSpecsJson(value, remap)
                    if (rewritten != value) editor.putString(key, rewritten)
                }
                (key.startsWith("widget_width_pct_port_") ||
                    key.startsWith("widget_width_pct_land_") ||
                    key.startsWith("widget_height_port_") ||
                    key.startsWith("widget_height_land_")) && value is Int -> {
                    val suffixStart = key.lastIndexOf('_')
                    val oldId = if (suffixStart >= 0) key.substring(suffixStart + 1).toIntOrNull() else null
                    val newId = if (oldId != null) remap[oldId] else null
                    if (newId != null) {
                        val newKey = key.substring(0, suffixStart + 1) + newId
                        editor.putInt(newKey, value)
                        editor.remove(key)
                    }
                }
            }
        }
        editor.commit()
    }

    private fun remapIdListString(raw: String, remap: Map<Int, Int>): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            return try {
                val arr = JSONArray(trimmed)
                val out = JSONArray()
                for (i in 0 until arr.length()) {
                    val id = arr.optInt(i, -1)
                    out.put(remap[id] ?: id)
                }
                out.toString()
            } catch (_: Exception) {
                raw
            }
        }
        return trimmed.split(",").joinToString(",") { part ->
            val oldId = part.trim().toIntOrNull()
            val mapped = if (oldId != null) remap[oldId] else null
            (mapped ?: oldId ?: part.trim()).toString()
        }
    }

    private fun remapGridSpecsJson(raw: String, remap: Map<Int, Int>): String {
        if (raw.isBlank()) return raw
        return try {
            val root = JSONObject(raw)
            val out = JSONObject()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val oldId = k.toIntOrNull()
                val mappedKey = if (oldId != null) (remap[oldId] ?: oldId).toString() else k
                out.put(mappedKey, root.get(k))
            }
            out.toString()
        } catch (_: Exception) {
            raw
        }
    }

    private fun ensurePendingLoaded(context: Context) {
        if (pendingLoaded) return
        synchronized(pendingLock) {
            if (pendingLoaded) return
            val file = File(context.applicationContext.filesDir, PENDING_FILE_NAME)
            if (file.exists()) {
                try {
                    val arr = JSONArray(file.readText())
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optInt("widgetId", -1)
                        val hostId = obj.optInt("hostId", HOST_REFUELING)
                        val pkg = obj.optString("providerPackage", "")
                        val cls = obj.optString("providerClass", "")
                        val label = obj.optString("label", pkg)
                        if (id > 0 && pkg.isNotBlank() && cls.isNotBlank()) {
                            pendingByWidgetId[id] = PendingWidgetRestore(
                                widgetId = id,
                                hostId = hostId,
                                providerPackage = pkg,
                                providerClass = cls,
                                label = label,
                                needsBind = obj.optBoolean("needsBind", true),
                                needsConfigure = obj.optBoolean("needsConfigure", false)
                            )
                        }
                    }
                } catch (_: Exception) {}
            }
            pendingLoaded = true
        }
    }

    private fun replaceAllPending(context: Context, entries: List<PendingWidgetRestore>) {
        synchronized(pendingLock) {
            pendingByWidgetId.clear()
            entries.forEach { pendingByWidgetId[it.widgetId] = it }
            pendingLoaded = true
            persistPendingLocked(context)
        }
        pendingVersion.intValue++
    }

    private fun persistPending(context: Context) {
        synchronized(pendingLock) {
            persistPendingLocked(context)
        }
    }

    private fun persistPendingLocked(context: Context) {
        try {
            val file = File(context.applicationContext.filesDir, PENDING_FILE_NAME)
            if (pendingByWidgetId.isEmpty()) {
                if (file.exists()) file.delete()
                return
            }
            val arr = JSONArray()
            pendingByWidgetId.values.forEach { item ->
                arr.put(JSONObject().apply {
                    put("widgetId", item.widgetId)
                    put("hostId", item.hostId)
                    put("providerPackage", item.providerPackage)
                    put("providerClass", item.providerClass)
                    put("label", item.label)
                    put("needsBind", item.needsBind)
                    put("needsConfigure", item.needsConfigure)
                })
            }
            file.writeText(arr.toString())
        } catch (e: Exception) {
            logSwallowed(TAG, "persistPending", e)
        }
    }
}
