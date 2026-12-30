package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.defaultPrefs
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object CockpitGearRepository {

    internal val DEFAULT_SHOWCASE_OUTER_SYSTEM_ACTIONS: List<String>
        get() = buildList {
            add("system:core_watchdog")
            add("system:perimeter_watchdog")
            add("system:culprit_hunter")
            add("system:native_battery_settings")
            add("system:battery_exemption")
            add("system:refueling_bay")
            add("system:touch_lock")
            add("system:sonic_deck")
            add("system:vista_deck")
            add("system:screenshot")
            if (NightlyFeatures.isSearchHubEnabled) {
                add("system:search_hub")
            }
            add("system:flashlight")
        }

    internal val OBTAINIUM_AND_FORK_CANDIDATES = listOf(
        "dev.imranr.obtainium",
        "dev.imranr.obtainium.fdroid",
        "dev.bikram.obtainx",
        "app.obtainium",
        "org.obtainium.app"
    )

    internal val SHIZUKU_AND_FORK_CANDIDATES = listOf(
        "moe.shizuku.privileged.api",
        "com.hamondev.shevery",
        "io.github.shevery",
        "com.shevery",
        "com.chevery.shizuku",
        "com.stellar.shizuku",
        "com.stellar",
        "moe.nightzuku.privileged.api",
        "com.nightzuku.app",
        "rikka.sui",
        "io.github.shizuku"
    )

    internal val COMMUNITY_APP_STORE_CANDIDATES = listOf(
        "com.orion.store",
        "com.aurora.store",
        "com.aurora.store.nightly",
        "me.timschneeberger.shizustore",
        "me.timschneeberger.shizustore.nightly",
        "com.looker.droidify",
        "com.looker.droidify.nightly",
        "com.machiav3lli.fdroid",
        "org.fdroid.fdroid",
        "org.fdroid.fdroid.privileged",
        "org.fdroid.basic",
        "app.accrescent.client",
        "com.jksalcedo.librefind",
        "com.apkupdater",
        "dev.zapstore.app",
        "app.zapstore.app"
    )

    internal val APP_STORE_AND_OBTAINIUM_FORK_CANDIDATES =
        listOf("com.android.vending") + OBTAINIUM_AND_FORK_CANDIDATES + COMMUNITY_APP_STORE_CANDIDATES

    private val DEFAULT_GEAR_PACKAGES_RING_0 = listOf(
        "system:flashlight",
        "system:culprit_hunter",
        "system:refueling_bay",
        "system:sonic_deck",
        "system:vista_deck",
        "system:touch_lock",
        "system:perimeter_watchdog",
        "system:core_watchdog",
        "system:battery_exemption",
        "system:native_battery_settings",
        "com.android.settings"
    )
    private val DEFAULT_GEAR_PACKAGES_RING_1 = listOf("com.android.vending", "org.fdroid.fdroid")

    private val gearAppsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val gearSetsOrderCache = java.util.concurrent.ConcurrentHashMap<Boolean, MutableList<String>>()
    private val gearSetNamesCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var prefListenerRegistered = false
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && (key.startsWith("gear_set_") || key.startsWith("gear_sets_order"))) {
            clearCache()
        }
    }

    private fun ensureListener(context: Context) {
        if (!prefListenerRegistered) {
            prefListenerRegistered = true
            val appContext = context.applicationContext ?: context
            appContext.defaultPrefs().registerOnSharedPreferenceChangeListener(prefListener)
        }
    }

    fun clearCache() {
        gearAppsCache.clear()
        gearSetsOrderCache.clear()
        gearSetNamesCache.clear()
    }

    fun persistActiveGearSetIndex(context: Context, setIndex: Int, isLeft: Boolean) {
        val prefs = context.defaultPrefs()
        val editor = prefs.edit().putInt(LightspeedPreferences.KEY_LAST_ACTIVE_SET_INDEX, setIndex)
        if (isLeft) {
            editor.putInt(LightspeedPreferences.KEY_LAST_ACTIVE_SET_INDEX_LEFT, setIndex)
        } else {
            editor.putInt(LightspeedPreferences.KEY_LAST_ACTIVE_SET_INDEX_RIGHT, setIndex)
        }
        editor.apply()
    }

    fun getGearSetsOrder(context: Context, isLeft: Boolean): MutableList<String> {
        ensureListener(context)
        gearSetsOrderCache[isLeft]?.let { return it.toMutableList() }
        val prefs = context.defaultPrefs()
        val key = if (isLeft) "gear_sets_order_left" else "gear_sets_order_right"
        val saved = prefs.getString(key, null)
        val result = if (!saved.isNullOrEmpty()) {
            saved.split(",").filter { it.isNotEmpty() }.toMutableList()
        } else {
            val legacy = prefs.getString("gear_sets_order", null)
            if (!legacy.isNullOrEmpty() && legacy != "0,1,2,3" && legacy != "0") {
                legacy.split(",").filter { it.isNotEmpty() }.toMutableList()
            } else {
                // Default first-time experience:
                // Left flank opens Dev & Power Deck (Set 1) by default!
                // Right flank opens Core Avionics (Set 0) by default!
                if (isLeft) mutableListOf("1", "0") else mutableListOf("0", "1")
            }
        }
        gearSetsOrderCache[isLeft] = result.toMutableList()
        return result
    }

    fun saveGearSetsOrder(context: Context, isLeft: Boolean, list: List<String>) {
        val prefs = context.defaultPrefs()
        val key = if (isLeft) "gear_sets_order_left" else "gear_sets_order_right"
        prefs.edit().putString(key, list.joinToString(",")).apply()
        clearCache()
    }

    fun getFlankLaunchBehavior(context: Context, isLeft: Boolean): String {
        val prefs = context.defaultPrefs()
        val key = if (isLeft) "cockpit_launch_behavior_left" else "cockpit_launch_behavior_right"
        return resolveLaunchBehavior(
            flankSaved = prefs.getString(key, null),
            globalSaved = prefs.getString("cockpit_launch_behavior", null)
        )
    }

    internal fun resolveLaunchBehavior(flankSaved: String?, globalSaved: String?): String {
        if (!flankSaved.isNullOrEmpty()) return flankSaved
        return globalSaved?.takeIf { it.isNotEmpty() } ?: "last"
    }

    fun setFlankLaunchBehavior(context: Context, isLeft: Boolean, behavior: String) {
        val prefs = context.defaultPrefs()
        val key = if (isLeft) "cockpit_launch_behavior_left" else "cockpit_launch_behavior_right"
        prefs.edit().putString(key, behavior).apply()
    }

    fun getGearShape(context: Context): String {
        return context.defaultPrefs().getString(LightspeedPreferences.KEY_GEAR_SHAPE, LightspeedPreferences.GEAR_SHAPE_CIRCLE) ?: LightspeedPreferences.GEAR_SHAPE_CIRCLE
    }

    fun setGearShape(context: Context, shape: String) {
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_GEAR_SHAPE, shape).apply()
        CockpitGimbalConfigCache.flush()
    }

    fun isGearDpiIndependent(context: Context): Boolean {
        return context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_GEAR_DPI_INDEPENDENT, true)
    }

    fun setGearDpiIndependent(context: Context, independent: Boolean) {
        context.defaultPrefs().edit().putBoolean(LightspeedPreferences.KEY_GEAR_DPI_INDEPENDENT, independent).apply()
        CockpitGimbalConfigCache.flush()
    }

    fun getGearCustomDiameterScale(context: Context): Float {
        return context.defaultPrefs().getFloat(LightspeedPreferences.KEY_GEAR_CUSTOM_DIAMETER_SCALE, 1.0f).coerceIn(0.5f, 2.0f)
    }

    fun setGearCustomDiameterScale(context: Context, scale: Float) {
        context.defaultPrefs().edit().putFloat(LightspeedPreferences.KEY_GEAR_CUSTOM_DIAMETER_SCALE, scale.coerceIn(0.5f, 2.0f)).apply()
        CockpitGimbalConfigCache.flush()
    }

    fun getGearIconSizeScale(context: Context): Float {
        return context.defaultPrefs().getFloat(LightspeedPreferences.KEY_GEAR_ICON_SIZE_SCALE, 1.0f).coerceIn(0.65f, 1.50f)
    }

    fun setGearIconSizeScale(context: Context, scale: Float) {
        context.defaultPrefs().edit().putFloat(LightspeedPreferences.KEY_GEAR_ICON_SIZE_SCALE, scale.coerceIn(0.65f, 1.50f)).apply()
        CockpitGimbalConfigCache.flush()
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }

    fun resolveDefaultRingPackages(context: Context, ringIndex: Int): List<String> {
        val pm = context.packageManager
        if (ringIndex == 1) {
            // INNER RING (Ring 02): Daily Essentials (Phone, SMS, Primary Chat, Browser, Files, Camera, Email) - Keep lean (~5-6 apps)!
            val innerList = mutableListOf<String>()

            // 1. Phone / Dialer
            try {
                val dialerIntent = Intent(Intent.ACTION_DIAL)
                val resolve = pm.resolveActivity(dialerIntent, PackageManager.MATCH_DEFAULT_ONLY)
                val pkg = resolve?.activityInfo?.packageName
                if (!pkg.isNullOrBlank() && pkg != "android") {
                    innerList.add(pkg)
                }
            } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:107", e) }

            // 2. Messages / SMS
            try {
                val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
                val resolve = pm.resolveActivity(smsIntent, PackageManager.MATCH_DEFAULT_ONLY)
                val pkg = resolve?.activityInfo?.packageName
                if (!pkg.isNullOrBlank() && pkg != "android") {
                    innerList.add(pkg)
                }
            } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:117", e) }

            // 3. Primary Chat Apps (WhatsApp, Telegram, Signal, etc.)
            val chatCandidates = listOf(
                "com.whatsapp",
                "org.telegram.messenger",
                "org.thunderdog.challegram",
                "org.telegram.plus",
                "org.thoughtcrime.securesms"
            )
            for (pkg in chatCandidates) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        innerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:132", e) }
            }

            // 4. Default Browser
            try {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                val resolve = pm.resolveActivity(browserIntent, PackageManager.MATCH_DEFAULT_ONLY)
                val pkg = resolve?.activityInfo?.packageName
                if (!pkg.isNullOrBlank() && pkg != "android") {
                    innerList.add(pkg)
                }
            } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:143", e) }

            // 5. File Managers (MiXplorer, Material Files, Total Commander, etc.)
            val fileCandidates = listOf(
                "com.mixplorer.beta",
                "com.mixplorer",
                "com.google.android.documentsui",
                "com.android.documentsui",
                "com.sec.android.app.myfiles",
                "com.google.android.apps.nbu.files",
                "com.transsion.filemanager",
                "com.mi.android.globalFileexplorer",
                "me.zhanghai.android.files",
                "com.alphainventor.filemanager",
                "com.ghisler.android.TotalCommander"
            )
            for (pkg in fileCandidates) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        innerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:164", e) }
            }

            // 6. Camera
            try {
                val camIntent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                val resolve = pm.resolveActivity(camIntent, PackageManager.MATCH_DEFAULT_ONLY)
                val pkg = resolve?.activityInfo?.packageName
                if (!pkg.isNullOrBlank() && pkg != "android") {
                    innerList.add(pkg)
                }
            } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:175", e) }

            // 7. Email Apps (Gmail, K-9, FairEmail, Outlook)
            val emailCandidates = listOf(
                "com.google.android.gm",
                "com.fsck.k9",
                "eu.faircode.email",
                "com.microsoft.office.outlook"
            )
            for (pkg in emailCandidates) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        innerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:189", e) }
            }

            val distinct = innerList.distinct()
            return if (distinct.isNotEmpty()) distinct else DEFAULT_GEAR_PACKAGES_RING_1
        } else {
            // OUTER RING (Ring 01): Lightspeed Flagship Features -> Play My Apps -> Obtainium -> Shizuku -> Reputable FOSS Stores -> Lightspeed & Settings
            val outerList = mutableListOf<String>()

            // 1. Lightspeed Flagship Watchdogs, Decks & Hardware Quick Actions
            outerList.addAll(DEFAULT_SHOWCASE_OUTER_SYSTEM_ACTIONS)

            // 2. Google Play Store "My Apps" direct shortcut (falls back to Play Store app if intent unavailable)
            try {
                if (pm.getLaunchIntentForPackage("com.android.vending") != null) {
                    val myAppsIntent = Intent("com.google.android.finsky.VIEW_MY_DOWNLOADS").apply {
                        setPackage("com.android.vending")
                    }
                    val resolvesMyApps = pm.resolveActivity(myAppsIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
                    if (resolvesMyApps) {
                        outerList.add(
                            LightspeedShortcutManager.createCustomShortcutToken(
                                context = context,
                                pkg = "com.android.vending",
                                label = "My Apps",
                                intent = myAppsIntent,
                                bitmap = null
                            )
                        )
                    } else {
                        outerList.add("com.android.vending")
                    }
                }
            } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:play_my_apps", e) }

            // 3. Core Updaters (Obtainium, ObtainX & forks)
            for (pkg in OBTAINIUM_AND_FORK_CANDIDATES) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        outerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:obtainium", e) }
            }

            // 4. Installed Shizuku & Privileged Forks (Shizuku, Shevery, Stellar, Nightzuku, Sui)
            for (pkg in SHIZUKU_AND_FORK_CANDIDATES) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        outerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:shizuku", e) }
            }

            // 5. Reputable Open-Source / Community App Stores (Orion, Aurora, ShizuStore, Droid-ify, Neo Store, F-Droid, Accrescent, LibreFind, APKUpdater, Zapstore)
            for (pkg in COMMUNITY_APP_STORE_CANDIDATES) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        outerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultRingPackages:stores", e) }
            }

            // 6. Central Command & Android System Settings
            outerList.add(context.packageName)
            outerList.add("com.android.settings")

            val distinct = outerList.distinct()
            return if (distinct.isNotEmpty()) distinct else DEFAULT_GEAR_PACKAGES_RING_0
        }
    }

    fun resolveDefaultDevDeckPackages(context: Context, ringIndex: Int): List<String> {
        val pm = context.packageManager
        if (ringIndex == 1) {
            // INNER RING (Thumb-Close Compact Ring): Tinkering, Themes, Customization, Dev & Study Tools
            val innerList = mutableListOf<String>()
            val tinkeringAndThemeCandidates = listOf(
                // Terminals & Git
                "com.termux",
                "com.termux.nix",
                "com.github.android",
                "org.forkhub",
                // System Tinkering, Debloat, Battery & Automation
                "com.arlosoft.macrodroid",
                "io.github.sds100.keymapper",
                "net.dinglisch.android.taskerm",
                "rk.android.app.shortcutmaker",
                "io.github.samolego.canta",
                "io.github.muntashirakon.AppManager",
                "io.github.muntashirakon.appmanager",
                "com.zacharee1.systemuituner",
                "s1m.savertuner",
                "com.kieronquinn.app.darq",
                "eu.darken.sdmse",
                "eu.darken.sdm",
                // Themes, Wallpapers & Material You Tinkering
                "com.drdisagree.colorblendr",
                "com.drdisagree.iconify",
                "dev.kdrag0n.dyntheme",
                "com.lumina.wallpapers",
                "com.github.cvzi.wallpaperexport",
                "com.transsion.theme",
                // Study & Knowledge Vaults
                "com.ichi2.anki",
                "md.obsidian"
            )
            for (pkg in tinkeringAndThemeCandidates) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        innerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultDevDeckPackages:inner", e) }
            }

            val distinct = innerList.distinct()
            return if (distinct.isNotEmpty()) distinct else DEFAULT_GEAR_PACKAGES_RING_1
        } else {
            // OUTER RING (Spacious Wide Ring): Media, Video Players, Streaming (YouTube/VLC/mpv/CloudStream/SkyStream/Nuvio), Music & Installed Games
            val outerList = mutableListOf<String>()

            val mediaAndStreamingCandidates = listOf(
                // YouTube & Open-Source / Patched Clients
                "app.morphe.android.youtube",
                "app.revanced.android.youtube",
                "app.rvx.android.youtube",
                "com.google.android.youtube",
                "org.polymorphicshade.tubular",
                "org.schabi.newpipe",
                "InfinityLoop1309.NewPipeEnhanced",
                "com.github.libretube",
                "com.deniscerri.ytdl",
                // Native Video Players (VLC, mpv, Next/Just/MX)
                "org.videolan.vlc",
                "is.xyz.mpv",
                "live.mehiz.mpvkt",
                "dev.anilbeesetti.nextplayer",
                "com.brouken.player",
                "com.mxtech.videoplayer.pro",
                "com.mxtech.videoplayer.ad",
                // Streaming Hubs (CloudStream, SkyStream, Nuvio, Jellyfin, Stremio, Miru)
                "com.lagradost.cloudstream3",
                "com.lagradost.cloudstream3.prerelease",
                "recloudstream.cloudstream3",
                "com.skystream.app",
                "app.skystream",
                "com.nuvio.app",
                "app.nuvio",
                "org.jellyfin.mobile",
                "com.stremio.one",
                "miru.miaomint",
                "com.amazon.avod.thirdpartyclient",
                // Music, Podcasts & Audio
                "com.spotify.music",
                "app.revanced.android.apps.youtube.music",
                "com.google.android.apps.youtube.music",
                "in.krosbits.musicolet",
                "io.github.muntashirakon.Music",
                "com.zionhuang.music",
                "com.maxrave.simpmusic",
                "app.podiumpodcasts.podium",
                "com.adeeteya.classipod",
                "io.gitlab.libre_librivox_listener"
            )
            for (pkg in mediaAndStreamingCandidates) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        outerList.add(pkg)
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultDevDeckPackages:media", e) }
            }

            // Known & Dynamically Detected Installed Games (capped to keep outer wheel crisp)
            val priorityGames = listOf(
                "com.supercell.brawlstars",
                "app.gamenative",
                "com.epicgames.portal"
            )
            var addedGames = 0
            for (pkg in priorityGames) {
                try {
                    if (pm.getLaunchIntentForPackage(pkg) != null) {
                        outerList.add(pkg)
                        addedGames++
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultDevDeckPackages:pgames", e) }
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && addedGames < 6) {
                try {
                    val installed = pm.getInstalledApplications(0)
                    for (ai in installed) {
                        if (addedGames >= 6) break
                        if (ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME &&
                            ai.packageName !in outerList &&
                            pm.getLaunchIntentForPackage(ai.packageName) != null
                        ) {
                            outerList.add(ai.packageName)
                            addedGames++
                        }
                    }
                } catch (e: Exception) { logSwallowed("CockpitGearRepository", "resolveDefaultDevDeckPackages:games", e) }
            }

            val distinct = outerList.distinct()
            return if (distinct.isNotEmpty()) distinct else DEFAULT_GEAR_PACKAGES_RING_0
        }
    }

    fun getAppsForActiveGear(context: Context, isLeft: Boolean, setIndex: Int, ringIndex: Int): List<String> {
        ensureListener(context)
        val cacheKey = "${isLeft}_${setIndex}_${ringIndex}"
        gearAppsCache[cacheKey]?.let { return it }

        val prefs = context.defaultPrefs()
        val setsList = getGearSetsOrder(context, isLeft)
        val setId = if (setIndex in setsList.indices) setsList[setIndex] else setIndex.toString()
        val csvString = prefs.getString("gear_set_${setId}_ring_${ringIndex}_packages", null)
            ?: prefs.getString("gear_set_${setId}_ring${ringIndex}", null)
        val result = if (!csvString.isNullOrEmpty()) {
            csvString.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            when (setId) {
                "0" -> resolveDefaultRingPackages(context, ringIndex)
                "1" -> resolveDefaultDevDeckPackages(context, ringIndex)
                else -> emptyList()
            }
        }
        gearAppsCache[cacheKey] = result
        return result
    }

    fun getGearSetNameById(context: Context, setId: String): String {
        gearSetNamesCache[setId]?.let { return it }
        val prefs = context.defaultPrefs()
        val defaultName = when (setId) {
            "0" -> lsString(com.sbf.lightspeed.R.string.ck_set_core).ifBlank { "CORE AVIONICS" }
            "1" -> lsString(com.sbf.lightspeed.R.string.ck_set_dev).ifBlank { "POWER & DEV DECK" }
            "2" -> lsString(com.sbf.lightspeed.R.string.ck_set_util).ifBlank { "UTILITIES SECTOR" }
            "3" -> lsString(com.sbf.lightspeed.R.string.ck_set_ent).ifBlank { "ENTERTAINMENT DECK" }
            else -> lsString(com.sbf.lightspeed.R.string.ck_set_custom).ifBlank { "CUSTOM SET" }
        }
        val saved = prefs.getString("gear_set_${setId}_name", null)
        val isLegacyDefault = saved.isNullOrEmpty() || saved in setOf(
            "SET A", "SET B", "SET C", "SET D", "SET",
            "CORE AVIONICS", "POWER & DEV DECK", "UTILITIES SECTOR", "ENTERTAINMENT DECK", "CUSTOM SET"
        )
        val effective = if (isLegacyDefault) defaultName else saved!!
        gearSetNamesCache[setId] = effective
        return effective
    }

    fun getGearSetNameByIndex(context: Context, isLeft: Boolean, index: Int): String {
        val setsList = getGearSetsOrder(context, isLeft)
        if (index in setsList.indices) {
            return getGearSetNameById(context, setsList[index])
        }
        val alphabetLabel = if (index in 0..25) "${'A' + index}" else index.toString()
        return "SET " + alphabetLabel
    }

    fun prewarmGearCache(context: Context) {
        val appContext = context.applicationContext ?: context
        bgScope.launch {
            try {
                for (isLeft in listOf(false, true)) {
                    val setsList = getGearSetsOrder(appContext, isLeft)
                    for (setIndex in setsList.indices) {
                        val setId = setsList[setIndex]
                        getGearSetNameById(appContext, setId)
                        for (ring in 0..1) {
                            val apps = getAppsForActiveGear(appContext, isLeft, setIndex, ring)
                            for (itemToken in apps) {
                                LightspeedShortcutManager.resolveLabel(appContext, itemToken)
                                LightspeedIconManager.loadIconAsync(appContext, itemToken) {}
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                logSwallowed("CockpitGearRepository", "prewarmGearCache", e)
            }
        }
    }
}
