package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

data class IconPackInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean = false
)

object LightspeedIconManager {
    private var managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private const val TAG = "LightspeedIconManager"
    private const val PREF_ICON_PACK = "pref_active_icon_pack"

    private val componentToDrawableMap = ConcurrentHashMap<String, String>()
    private val packageToDrawableMap = ConcurrentHashMap<String, String>()
    private val calendarPrefixMap = ConcurrentHashMap<String, String>()

    private val bitmapCache = android.util.LruCache<String, Bitmap>(30)
    val temporaryPickerCache = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val drawableCache = android.util.LruCache<String, Drawable>(50)

    fun getCachedBitmap(key: String): Bitmap? = bitmapCache.get(key)
    fun putCachedBitmap(key: String, bmp: Bitmap) { bitmapCache.put(key, bmp) }
    fun removeCachedBitmap(key: String): Bitmap? = bitmapCache.remove(key)

    fun prewarmIcons(context: Context) {
        managerScope.launch(Dispatchers.Default) {
            try {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val launchables = pm.queryIntentActivities(intent, 0)
                for (resolveInfo in launchables.take(30)) {
                    val pkg = resolveInfo.activityInfo.packageName
                    if (getCachedBitmap(pkg) == null) {
                        val dr = resolveInfo.loadIcon(pm)
                        if (dr != null) {
                            val bmp = convertDrawableToBitmap(dr, 120)
                            if (bmp != null) {
                                putCachedBitmap(pkg, bmp)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private var currentLoadedPack: String? = null
    private var isPackLoaded = false

    fun getAvailableIconPacks(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        val list = mutableListOf<IconPackInfo>()
        list.add(IconPackInfo("system", "System Default (Adaptive / Dynamic)", isSystem = true))

        val intentFilters = listOf(
            Intent("org.adw.launcher.THEMES"),
            Intent("com.novalauncher.THEME"),
            Intent("com.fede.launcher.THEME_ICONPACK"),
            Intent("com.teslacoilsw.launcher.THEME"),
            Intent("com.anddoes.launcher.THEME"),
            Intent("com.gau.go.launcherex.theme")
        )

        val seen = mutableSetOf<String>()
        intentFilters.forEach { intent ->
            try {
                val resolved = pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
                resolved.forEach { resolveInfo ->
                    val pkg = resolveInfo.activityInfo.packageName
                    if (seen.add(pkg)) {
                        val label = resolveInfo.loadLabel(pm)?.toString() ?: pkg
                        list.add(IconPackInfo(pkg, label))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error querying icon packs", e)
            }
        }
        return list
    }

    fun getActiveIconPack(context: Context): String {
        return getCockpitIconPack(context)
    }

    fun setActiveIconPack(context: Context, iconPackPkg: String) {
        setCockpitIconPack(context, iconPackPkg)
    }

    fun getCockpitIconPack(context: Context): String {
        val prefs = context.defaultPrefs()
        return prefs.getString(LightspeedPreferences.KEY_COCKPIT_ICON_PACK, null)
            ?: prefs.getString(PREF_ICON_PACK, "system") ?: "system"
    }

    fun setCockpitIconPack(context: Context, iconPackPkg: String) {
        val prefs = context.defaultPrefs()
        prefs.edit()
            .putString(LightspeedPreferences.KEY_COCKPIT_ICON_PACK, iconPackPkg)
            .putString(PREF_ICON_PACK, iconPackPkg)
            .apply()
        clearCache()
        loadIconPackAsync(context, iconPackPkg)
    }

    fun clearCache() {
        managerScope.cancel()
        managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        bitmapCache.evictAll()
        drawableCache.evictAll()
        temporaryPickerCache.clear()
        customShortcutBitmaps.clear()
        componentToDrawableMap.clear()
        packageToDrawableMap.clear()
        calendarPrefixMap.clear()
        packCache.clear()
        isPackLoaded = false
        currentLoadedPack = null
    }

    data class ParsedIconPack(
        val componentToDrawable: Map<String, String>,
        val packageToDrawable: Map<String, String>,
        val calendarPrefix: Map<String, String>
    )

    private val packCache = ConcurrentHashMap<String, ParsedIconPack>()

    fun getOrLoadPack(context: Context, packPkg: String): ParsedIconPack? {
        if (packPkg == "system" || packPkg.isBlank()) return null
        packCache[packPkg]?.let { return it }

        synchronized(packCache) {
            packCache[packPkg]?.let { return it }
            val compMap = HashMap<String, String>()
            val pkgMap = HashMap<String, String>()
            val calMap = HashMap<String, String>()

            try {
                val pm = context.packageManager
                val iconPackRes = pm.getResourcesForApplication(packPkg)

                var inputStream: InputStream? = null
                try {
                    val appfilterResId = iconPackRes.getIdentifier("appfilter", "xml", packPkg)
                    if (appfilterResId != 0) {
                        val xmlParser = iconPackRes.getXml(appfilterResId)
                        parseXmlInto(xmlParser, compMap, pkgMap, calMap)
                        val pack = ParsedIconPack(compMap, pkgMap, calMap)
                        packCache[packPkg] = pack
                        return pack
                    }
                } catch (e: Exception) { logSwallowed(TAG, "getOrLoadPack:xml", e) }

                try {
                    inputStream = iconPackRes.assets.open("appfilter.xml")
                } catch (_: Exception) {
                    try {
                        inputStream = iconPackRes.assets.open("appfilter_full.xml")
                    } catch (e: Exception) { logSwallowed(TAG, "getOrLoadPack:assets", e) }
                }

                if (inputStream != null) {
                    val factory = XmlPullParserFactory.newInstance()
                    val parser = factory.newPullParser()
                    parser.setInput(inputStream, "UTF-8")
                    parseXmlInto(parser, compMap, pkgMap, calMap)
                    inputStream.close()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load icon pack: $packPkg", e)
            }
            val pack = ParsedIconPack(compMap, pkgMap, calMap)
            packCache[packPkg] = pack
            return pack
        }
    }

    fun ensureLoaded(context: Context) {
        val activePack = getActiveIconPack(context)
        if (activePack != currentLoadedPack || !isPackLoaded) {
            loadIconPackSync(context, activePack)
        }
    }

    fun loadIconPackAsync(context: Context, iconPackPkg: String, onComplete: (() -> Unit)? = null) {
        managerScope.launch {
            loadIconPackSync(context, iconPackPkg)
            onComplete?.invoke()
        }
    }

    @Synchronized
    private fun loadIconPackSync(context: Context, iconPackPkg: String) {
        currentLoadedPack = iconPackPkg
        componentToDrawableMap.clear()
        packageToDrawableMap.clear()
        calendarPrefixMap.clear()

        if (iconPackPkg == "system" || iconPackPkg.isBlank()) {
            isPackLoaded = true
            return
        }

        val pack = getOrLoadPack(context, iconPackPkg)
        if (pack != null) {
            componentToDrawableMap.putAll(pack.componentToDrawable)
            packageToDrawableMap.putAll(pack.packageToDrawable)
            calendarPrefixMap.putAll(pack.calendarPrefix)
        }
        isPackLoaded = true
    }

    private fun parseXmlInto(
        parser: XmlPullParser,
        compMap: MutableMap<String, String>,
        pkgMap: MutableMap<String, String>,
        calMap: MutableMap<String, String>
    ) {
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                val tagName = parser.name
                if (tagName.equals("item", ignoreCase = true)) {
                    val component = parser.getAttributeValue(null, "component")
                    val drawable = parser.getAttributeValue(null, "drawable")
                    if (!component.isNullOrBlank() && !drawable.isNullOrBlank()) {
                        val cleanComp = component.removePrefix("ComponentInfo{").removeSuffix("}")
                        compMap[cleanComp] = drawable
                        val pkg = cleanComp.substringBefore("/")
                        pkgMap[pkg] = drawable
                    }
                } else if (tagName.equals("calendar", ignoreCase = true)) {
                    val component = parser.getAttributeValue(null, "component")
                    val prefix = parser.getAttributeValue(null, "prefix")
                    if (!component.isNullOrBlank() && !prefix.isNullOrBlank()) {
                        val cleanComp = component.removePrefix("ComponentInfo{").removeSuffix("}")
                        calMap[cleanComp] = prefix
                        val pkg = cleanComp.substringBefore("/")
                        calMap[pkg] = prefix
                    }
                }
            }
            eventType = parser.next()
        }
    }

    private fun parseXmlStream(parser: XmlPullParser) {
        parseXmlInto(parser, componentToDrawableMap, packageToDrawableMap, calendarPrefixMap)
    }

    private val customShortcutBitmaps = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    /** Saves a manually-chosen icon bitmap for any token (shortcut:, custom:, app:packageName, or packageName).
     *  Writes to disk under shortcut_icons/ and records the token in the "manual_icon_overrides"
     *  SharedPreferences set so backups know to include it. */
    fun saveCustomShortcutBitmap(context: Context, token: String, bitmap: Bitmap) {
        if (token.isBlank()) return
        drawableCache.evictAll()
        bitmapCache.evictAll()
        customShortcutBitmaps[token] = bitmap
        bitmapCache.put(token, bitmap)
        drawableCache.put(token, BitmapDrawable(context.resources, bitmap))

        // Mark as manually overridden for backup tracking
        markAsManuallyOverridden(context, token)
        if (!token.startsWith("shortcut:") && !token.startsWith("custom:") && !token.startsWith("system:")) {
            val altToken = if (token.startsWith("app:")) token.removePrefix("app:") else "app:$token"
            customShortcutBitmaps[altToken] = bitmap
            markAsManuallyOverridden(context, altToken)
        }

        managerScope.launch {
            try {
                val dir = File(context.filesDir, "shortcut_icons")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, "${token.hashCode()}.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (!token.startsWith("shortcut:") && !token.startsWith("custom:") && !token.startsWith("system:")) {
                    val altToken = if (token.startsWith("app:")) token.removePrefix("app:") else "app:$token"
                    val altFile = File(dir, "${altToken.hashCode()}.png")
                    FileOutputStream(altFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error saving shortcut bitmap to disk", e)
            }
        }
    }

    /** Records a token as manually icon-overridden in SharedPreferences. */
    fun markAsManuallyOverridden(context: Context, token: String) {
        val prefs = context.defaultPrefs()
        val current = prefs.getStringSet("manual_icon_overrides", emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(token)
        prefs.edit().putStringSet("manual_icon_overrides", current).apply()
    }

    /** Returns all tokens that the user has manually overridden icons for. */
    fun getManuallyOverriddenTokens(context: Context): Set<String> {
        val prefs = context.defaultPrefs()
        return prefs.getStringSet("manual_icon_overrides", emptySet()) ?: emptySet()
    }

    /** Removes a token from the manually overridden set (e.g. when the user resets to default). */
    fun clearManualOverride(context: Context, token: String) {
        val prefs = context.defaultPrefs()
        val current = prefs.getStringSet("manual_icon_overrides", emptySet())?.toMutableSet() ?: return
        current.remove(token)
        val altToken = if (!token.startsWith("shortcut:") && !token.startsWith("custom:") && !token.startsWith("system:")) {
            if (token.startsWith("app:")) token.removePrefix("app:") else "app:$token"
        } else null
        if (altToken != null) current.remove(altToken)
        prefs.edit().putStringSet("manual_icon_overrides", current).apply()
        customShortcutBitmaps.remove(token)
        if (altToken != null) customShortcutBitmaps.remove(altToken)
        drawableCache.evictAll()
        bitmapCache.evictAll()
        try {
            File(context.filesDir, "shortcut_icons/${token.hashCode()}.png").delete()
            if (altToken != null) {
                File(context.filesDir, "shortcut_icons/${altToken.hashCode()}.png").delete()
            }
        } catch (e: Exception) { logSwallowed(TAG, "clearManualOverride:268", e) }
    }

    /** Retrieves the user's customized icon bitmap for this token if available. */
    fun getCustomShortcutBitmap(context: Context, token: String): Bitmap? = loadCustomShortcutBitmap(context, token)

    private fun loadCustomShortcutBitmap(context: Context, token: String): Bitmap? {
        // Load for shortcut:/custom: tokens, AND for any app: token that was manually overridden
        val isShortcut = token.startsWith("shortcut:") || token.startsWith("custom:")
        val isManualOverride = !isShortcut && getManuallyOverriddenTokens(context).contains(token)
        if (!isShortcut && !isManualOverride) return null

        customShortcutBitmaps[token]?.let {
            if (!LightspeedShortcutManager.isCorruptBitmap(it)) return it
            customShortcutBitmaps.remove(token)
        }
        try {
            val file = File(context.filesDir, "shortcut_icons/${token.hashCode()}.png")
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    if (LightspeedShortcutManager.isCorruptBitmap(bmp)) {
                        file.delete()
                        return null
                    }
                    customShortcutBitmaps[token] = bmp
                    return bmp
                }
            }
        } catch (e: Exception) { logSwallowed(TAG, "loadCustomShortcutBitmap:294", e) }
        return null
    }

    private val pendingLoads = ConcurrentHashMap.newKeySet<String>()

    /**
     * Non-blocking fast path: returns the cached Drawable immediately if already in memory,
     * or null if it requires disk/package resolution. Zero main-thread latency.
     */
    fun getCachedIconDrawable(tokenOrPkg: String): Drawable? {
        if (tokenOrPkg.isBlank()) return null
        return drawableCache.get(tokenOrPkg)?.let {
            it.constantState?.newDrawable()?.mutate() ?: it
        }
    }

    /**
     * Asynchronously loads an icon on Dispatchers.IO, populates the memory cache,
     * and invokes onLoaded on the main thread when ready.
     */
    fun loadIconAsync(context: Context, tokenOrPkg: String, onLoaded: (() -> Unit)? = null) {
        if (tokenOrPkg.isBlank()) return
        if (drawableCache.get(tokenOrPkg) != null) return
        if (!pendingLoads.add(tokenOrPkg)) return

        managerScope.launch {
            try {
                getIconDrawable(context, tokenOrPkg, useCache = true)
                if (onLoaded != null) {
                    withContext(Dispatchers.Main) {
                        onLoaded()
                    }
                }
            } catch (e: Exception) { logSwallowed(TAG, "loadIconAsync:328", e) } finally {
                pendingLoads.remove(tokenOrPkg)
            }
        }
    }

    fun getIconDrawable(
        context: Context,
        tokenOrPkg: String,
        useCache: Boolean = true,
        iconPackPkg: String? = null
    ): Drawable? {
        if (tokenOrPkg.isBlank()) return null
        val activePack = iconPackPkg ?: getActiveIconPack(context)
        val cacheKey = if (iconPackPkg != null && iconPackPkg != getActiveIconPack(context)) "$tokenOrPkg@$iconPackPkg" else tokenOrPkg
        if (useCache) drawableCache.get(cacheKey)?.let {
            return it.constantState?.newDrawable()?.mutate() ?: it
        }

        // Custom shortcut bitmaps (shortcut:, custom:) and manually overridden app: icons
        loadCustomShortcutBitmap(context, tokenOrPkg)?.let { bmp ->
            val d = BitmapDrawable(context.resources, bmp)
            if (useCache) drawableCache.put(cacheKey, d)
            return d
        }

        val isShortcutToken = tokenOrPkg.startsWith("shortcut:") ||
            tokenOrPkg.startsWith("custom:") ||
            tokenOrPkg.startsWith("caller;") ||
            tokenOrPkg.contains(";b64uri=") ||
            tokenOrPkg.contains(";label=") ||
            tokenOrPkg.contains("type=")

        if (isShortcutToken) {
            val shortcutDrawable = LightspeedShortcutManager.resolveIconDrawable(context, tokenOrPkg)
            if (shortcutDrawable != null) {
                val mutated = shortcutDrawable.constantState?.newDrawable()?.mutate() ?: shortcutDrawable.mutate()
                mutated.alpha = 255
                if (useCache) drawableCache.put(cacheKey, mutated)
                return mutated.constantState?.newDrawable()?.mutate() ?: mutated
            }
        }

        // Native System Actions Vector Resolution
        if (tokenOrPkg.startsWith("system:")) {
            val normalizedSysToken = if (com.sbf.lightspeed.search.SearchHubTarget.isSearchHubToken(tokenOrPkg)) {
                "system:search_hub"
            } else {
                tokenOrPkg
            }
            val resId = when (normalizedSysToken) {
                "system:perimeter_watchdog" -> com.sbf.lightspeed.R.drawable.ic_perimeter_watchdog
                "system:core_watchdog" -> com.sbf.lightspeed.R.drawable.ic_qs_flight_armed
                "system:central_command" -> com.sbf.lightspeed.R.drawable.ic_qs_flight_armed
                "system:search_hub" -> com.sbf.lightspeed.R.drawable.ic_search_hub
                "system:flashlight" -> com.sbf.lightspeed.R.drawable.ic_flashlight
                "system:direct_call" -> com.sbf.lightspeed.R.drawable.ic_direct_call
                "system:screenshot" -> com.sbf.lightspeed.R.drawable.ic_screenshot
                "system:lock_screen" -> com.sbf.lightspeed.R.drawable.ic_lock
                "system:touch_lock" -> com.sbf.lightspeed.R.drawable.ic_lock
                "system:power_menu" -> com.sbf.lightspeed.R.drawable.ic_lock
                "system:media_play_pause" -> com.sbf.lightspeed.R.drawable.ic_play_arrow
                "system:media_next" -> com.sbf.lightspeed.R.drawable.ic_skip_next
                "system:media_prev" -> com.sbf.lightspeed.R.drawable.ic_skip_previous
                "system:core_cooling" -> com.sbf.lightspeed.R.drawable.ic_power
                "system:refueling_bay" -> com.sbf.lightspeed.R.drawable.ic_refueling_bay
                "system:battery_exemption" -> com.sbf.lightspeed.R.drawable.ic_battery_exemption
                "system:culprit_hunter" -> com.sbf.lightspeed.R.drawable.ic_culprit_hunter
                "system:sonic_deck", "system:audio_dock", "system:omniscient_audio",
                "system:vocal_isolation_toggle", "system:volume_hud_show" -> com.sbf.lightspeed.R.drawable.ic_sonic_deck
                "system:vista_deck", "system:display_dock", "system:smart_pixels_toggle",
                "system:eye_care_toggle", "system:extra_dim_toggle" -> com.sbf.lightspeed.R.drawable.ic_vista_deck
                "system:tactical_flyout" -> com.sbf.lightspeed.R.drawable.ic_widgets
                "system:notifications", "system:quick_settings" -> com.sbf.lightspeed.R.drawable.ic_arrow_downward
                "system:native_wifi_settings" -> com.sbf.lightspeed.R.drawable.ic_native_wifi
                "system:native_bluetooth_settings" -> com.sbf.lightspeed.R.drawable.ic_native_bluetooth
                "system:native_battery_settings" -> com.sbf.lightspeed.R.drawable.ic_native_battery
                "system:native_digital_wellbeing" -> com.sbf.lightspeed.R.drawable.ic_native_wellbeing
                "system:scrub_gravity" -> com.sbf.lightspeed.R.drawable.ic_gravity_scrub
                else -> null
            }
            if (resId != null) {
                val d = androidx.core.content.ContextCompat.getDrawable(context, resId)
                if (d != null) {
                    val mutated = d.constantState?.newDrawable()?.mutate() ?: d.mutate()
                    mutated.alpha = 255
                    if (useCache) drawableCache.put(cacheKey, mutated)
                    return mutated.constantState?.newDrawable()?.mutate() ?: mutated
                }
            }
        }

        if (iconPackPkg == null) {
            ensureLoaded(context)
        }
        val dayOfMonth = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        val dayStr = dayOfMonth.toString().padStart(2, '0')

        val extractedPkg = when {
            tokenOrPkg.startsWith("app:") -> tokenOrPkg.removePrefix("app:")
            else -> tokenOrPkg
        }

        if (extractedPkg.isBlank()) return null

        // 1. Third-Party Icon Pack Resolution (e.g. Arcticons)
        if (activePack != "system" && activePack.isNotBlank()) {
            try {
                val pack = getOrLoadPack(context, activePack)
                if (pack != null) {
                    val pm = context.packageManager
                    val iconPackRes = pm.getResourcesForApplication(activePack)

                    // Check dynamic calendar rule in icon pack
                    val calPrefix = pack.calendarPrefix[extractedPkg]
                    if (calPrefix != null) {
                        val calCandidates = listOf("${calPrefix}${dayOfMonth}", "${calPrefix}${dayStr}")
                        for (cand in calCandidates) {
                            val calResId = iconPackRes.getIdentifier(cand, "drawable", activePack)
                            if (calResId != 0) {
                                val calDrawable = iconPackRes.getDrawable(calResId, null)
                                if (calDrawable != null) {
                                    val mutated = calDrawable.constantState?.newDrawable()?.mutate() ?: calDrawable.mutate()
                                    mutated.alpha = 255
                                    if (useCache) drawableCache.put(cacheKey, mutated)
                                    return mutated.constantState?.newDrawable()?.mutate() ?: mutated
                                }
                            }
                        }
                    }

                    // Check standard app/component mapping in icon pack
                    val drawableName = pack.packageToDrawable[extractedPkg]
                    if (!drawableName.isNullOrBlank()) {
                        val resId = iconPackRes.getIdentifier(drawableName, "drawable", activePack)
                        if (resId != 0) {
                            val packDrawable = iconPackRes.getDrawable(resId, null)
                            if (packDrawable != null) {
                                val mutated = packDrawable.constantState?.newDrawable()?.mutate() ?: packDrawable.mutate()
                                mutated.alpha = 255
                                if (useCache) drawableCache.put(cacheKey, mutated)
                                return mutated.constantState?.newDrawable()?.mutate() ?: mutated
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed resolving icon from pack: $activePack", e)
            }
        }

        // 2. Native System/OEM App Icon Resolution
        // Uses resolveInfo.loadIcon(pm) which correctly handles: active <activity-alias>,
        // density selection, and the app's own package-manager theming — without any forced theme injection.
        return try {
            val pm = context.packageManager
            var rawDrawable: Drawable? = null

            // A. Primary: queryIntentActivities resolves active <activity-alias> (e.g. Plus Messenger NoxIcon)
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    setPackage(extractedPkg)
                }
                val resolveInfo = pm.queryIntentActivities(intent, 0).firstOrNull()
                if (resolveInfo != null) {
                    rawDrawable = resolveInfo.loadIcon(pm)
                }
            } catch (e: Exception) { logSwallowed(TAG, "getIconDrawable:458", e) }

            // B. Secondary: getLaunchIntentForPackage (covers apps with no CATEGORY_LAUNCHER alias)
            if (rawDrawable == null) {
                val launchIntent = pm.getLaunchIntentForPackage(extractedPkg)
                if (launchIntent?.component != null) {
                    try {
                        rawDrawable = pm.getActivityIcon(launchIntent.component!!)
                    } catch (e: Exception) { logSwallowed(TAG, "getIconDrawable:466", e) }
                }
            }

            val finalDrawable = rawDrawable ?: pm.getApplicationIcon(extractedPkg)
            val compactBmp = convertDrawableToBitmap(finalDrawable, 120)
            val compactDrawable = if (compactBmp != null) {
                BitmapDrawable(context.resources, compactBmp)
            } else {
                val mutated = finalDrawable.constantState?.newDrawable()?.mutate() ?: finalDrawable.mutate()
                mutated.alpha = 255
                mutated
            }
            if (useCache) drawableCache.put(cacheKey, compactDrawable)
            compactDrawable.constantState?.newDrawable()?.mutate() ?: compactDrawable
        } catch (_: Exception) {
            null
        }
    }

    fun getIconBitmap(
        context: Context,
        tokenOrPkg: String,
        useCache: Boolean = true,
        iconPackPkg: String? = null
    ): Bitmap? {
        if (tokenOrPkg.isBlank()) return null
        val activePack = iconPackPkg ?: getActiveIconPack(context)
        val cacheKey = if (iconPackPkg != null && iconPackPkg != getActiveIconPack(context)) "$tokenOrPkg@$iconPackPkg" else tokenOrPkg
        if (useCache) bitmapCache.get(cacheKey)?.let { return it }
        if (!useCache) temporaryPickerCache[cacheKey]?.let { return it }

        val drawable = getIconDrawable(context, tokenOrPkg, useCache, iconPackPkg) ?: return null
        val bitmap = convertDrawableToBitmap(drawable, 120)
        if (bitmap != null) {
            if (useCache) bitmapCache.put(cacheKey, bitmap) else temporaryPickerCache[cacheKey] = bitmap
        }
        return bitmap
    }

    fun getIconPackDrawableNames(context: Context, iconPackPkg: String): List<String> {
        if (iconPackPkg == "system" || iconPackPkg.isBlank()) return emptyList()
        val drawables = LinkedHashSet<String>()
        try {
            val pm = context.packageManager
            val iconPackRes = pm.getResourcesForApplication(iconPackPkg)

            // 1. Try reading drawable.xml if present
            try {
                val drawableXmlId = iconPackRes.getIdentifier("drawable", "xml", iconPackPkg)
                if (drawableXmlId != 0) {
                    val parser = iconPackRes.getXml(drawableXmlId)
                    var eventType = parser.eventType
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        if (eventType == XmlPullParser.START_TAG && parser.name.equals("item", ignoreCase = true)) {
                            val dr = parser.getAttributeValue(null, "drawable")
                            if (!dr.isNullOrBlank()) drawables.add(dr)
                        }
                        eventType = parser.next()
                    }
                }
            } catch (e: Exception) { logSwallowed(TAG, "getIconPackDrawableNames:520", e) }

            // 2. Try reading appfilter.xml
            if (drawables.isEmpty()) {
                var inputStream: InputStream? = null
                try {
                    val appfilterResId = iconPackRes.getIdentifier("appfilter", "xml", iconPackPkg)
                    if (appfilterResId != 0) {
                        val parser = iconPackRes.getXml(appfilterResId)
                        var eventType = parser.eventType
                        while (eventType != XmlPullParser.END_DOCUMENT) {
                            if (eventType == XmlPullParser.START_TAG && parser.name.equals("item", ignoreCase = true)) {
                                val dr = parser.getAttributeValue(null, "drawable")
                                if (!dr.isNullOrBlank()) drawables.add(dr)
                            }
                            eventType = parser.next()
                        }
                    }
                } catch (e: Exception) { logSwallowed(TAG, "getIconPackDrawableNames:538", e) }

                if (drawables.isEmpty()) {
                    try {
                        inputStream = iconPackRes.assets.open("appfilter.xml")
                    } catch (_: Exception) {
                        try {
                            inputStream = iconPackRes.assets.open("appfilter_full.xml")
                        } catch (e: Exception) { logSwallowed(TAG, "getIconPackDrawableNames:546", e) }
                    }
                    if (inputStream != null) {
                        val factory = XmlPullParserFactory.newInstance()
                        val parser = factory.newPullParser()
                        parser.setInput(inputStream, "UTF-8")
                        var eventType = parser.eventType
                        while (eventType != XmlPullParser.END_DOCUMENT) {
                            if (eventType == XmlPullParser.START_TAG && parser.name.equals("item", ignoreCase = true)) {
                                val dr = parser.getAttributeValue(null, "drawable")
                                if (!dr.isNullOrBlank()) drawables.add(dr)
                            }
                            eventType = parser.next()
                        }
                        inputStream.close()
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load drawables from pack: $iconPackPkg", e)
        }
        return drawables.toList()
    }

    fun getDrawableFromPack(context: Context, iconPackPkg: String, drawableName: String): Drawable? {
        return try {
            val pm = context.packageManager
            val res = pm.getResourcesForApplication(iconPackPkg)
            val resId = res.getIdentifier(drawableName, "drawable", iconPackPkg)
            if (resId != 0) res.getDrawable(resId, null) else null
        } catch (_: Exception) { null }
    }

    fun convertDrawableToBitmap(drawable: Drawable, maxDimension: Int = 120): Bitmap? {
        val workingDrawable = drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
        workingDrawable.alpha = 255

        if (workingDrawable is BitmapDrawable && workingDrawable.bitmap != null) {
            val bmp = workingDrawable.bitmap
            val w = bmp.width
            val h = bmp.height
            if (w > 0 && h > 0) {
                val nonHardwareBmp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    bmp
                }
                return if (w > maxDimension || h > maxDimension) {
                    val scale = maxDimension.toFloat() / maxOf(w, h).toFloat()
                    val targetW = (w * scale).toInt().coerceAtLeast(1)
                    val targetH = (h * scale).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(nonHardwareBmp, targetW, targetH, true)
                } else {
                    nonHardwareBmp
                }
            }
        }

        val rawW = workingDrawable.intrinsicWidth
        val rawH = workingDrawable.intrinsicHeight
        val targetSize = if (rawW > 0 && rawH > 0) minOf(maxOf(rawW, rawH), maxDimension).coerceAtLeast(72) else maxDimension

        return try {
            val bmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            workingDrawable.setBounds(0, 0, targetSize, targetSize)
            workingDrawable.draw(canvas)
            bmp
        } catch (e: Exception) {
            Log.w(TAG, "Error converting drawable to bitmap", e)
            null
        }
    }
}
