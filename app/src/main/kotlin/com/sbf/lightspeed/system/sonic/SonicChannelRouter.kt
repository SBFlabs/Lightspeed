package com.sbf.lightspeed.system.sonic

import android.content.Context
import android.content.pm.PackageManager
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedAppSovereigntyEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed

/**
 * Multi-Channel Audio Routing & Audio Focus Sovereignty Engine.
 *
 * Routes per-package audio to Speaker, Bluetooth, or Wired Headphones using
 * privileged Shizuku UserService (UID 2000 / shell with MODIFY_AUDIO_ROUTING).
 * Integrates with LightspeedAppSovereigntyEngine for non-ducking multi-audio playback.
 */
object SonicChannelRouter {

    const val ROUTE_DEFAULT = "default"
    const val ROUTE_SPEAKER = "speaker"
    const val ROUTE_BLUETOOTH = "bt"
    const val ROUTE_WIRED = "wired"

    private var appContext: Context? = null

    fun getAppRoute(context: Context, packageName: String): String {
        return context.defaultPrefs().getString(
            LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX + packageName,
            ROUTE_DEFAULT
        ) ?: ROUTE_DEFAULT
    }

    fun setAppRoute(context: Context, packageName: String, route: String) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        val prefs = appCtx.defaultPrefs()
        val key = LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX + packageName
        if (route == ROUTE_DEFAULT) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit()
                .putBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, true)
                .putString(key, route)
                .apply()
        }
        applyRouteForPackage(appCtx, packageName, route)
        if ((route.isBlank() || route == ROUTE_DEFAULT) && !com.sbf.lightspeed.system.UnifiedSystemDeckHost.isShowing()) {
            SonicVoiceIsolationEngine.teardownIfIdle(appCtx)
        }
    }

    fun isAlwaysOnAudioFocus(context: Context, packageName: String): Boolean {
        return context.defaultPrefs().getBoolean(
            LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX + packageName,
            false
        )
    }

    fun setAlwaysOnAudioFocus(context: Context, packageName: String, enabled: Boolean) {
        val appCtx = context.applicationContext ?: context
        val key = LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX + packageName
        if (enabled) {
            appCtx.defaultPrefs().edit().putBoolean(key, true).apply()
        } else {
            appCtx.defaultPrefs().edit().remove(key).apply()
        }

        // Sync with unified LightspeedAppSovereigntyEngine (appop stays "allow"; never "ignore")
        LightspeedAppSovereigntyEngine.setAppStealthLocked(packageName, enabled, appCtx)
        LightspeedAppSovereigntyEngine.syncMicLockMonitor(appCtx)
        syncMultiAudioFocus(appCtx)
        if (!enabled && !com.sbf.lightspeed.system.UnifiedSystemDeckHost.isShowing()) {
            SonicVoiceIsolationEngine.teardownIfIdle(appCtx)
        }
    }

    fun isKeepPlayingOnMic(context: Context, packageName: String): Boolean {
        if (!com.sbf.lightspeed.system.NightlyFeatures.isSonicMicLockEnabled) return false
        return context.defaultPrefs().getBoolean(
            LightspeedPreferences.KEY_SONIC_LOCK_KEEP_PLAYING_ON_MIC_PREFIX + packageName,
            false
        )
    }

    fun setKeepPlayingOnMic(context: Context, packageName: String, enabled: Boolean) {
        val appCtx = context.applicationContext ?: context
        val key = LightspeedPreferences.KEY_SONIC_LOCK_KEEP_PLAYING_ON_MIC_PREFIX + packageName
        val editor = appCtx.defaultPrefs().edit()
        if (enabled) {
            editor.putBoolean(key, true)
        } else {
            editor.remove(key)
        }
        editor.apply()
        if (enabled && !isAlwaysOnAudioFocus(appCtx, packageName)) {
            setAlwaysOnAudioFocus(appCtx, packageName, true)
        } else {
            LightspeedAppSovereigntyEngine.syncMicLockMonitor(appCtx)
        }
    }

    fun isMicHeadphonesOnly(context: Context, packageName: String): Boolean {
        return context.defaultPrefs().getBoolean(
            LightspeedPreferences.KEY_SONIC_LOCK_MIC_HEADPHONES_ONLY_PREFIX + packageName,
            true
        )
    }

    fun setMicHeadphonesOnly(context: Context, packageName: String, enabled: Boolean) {
        val appCtx = context.applicationContext ?: context
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SONIC_LOCK_MIC_HEADPHONES_ONLY_PREFIX + packageName, enabled)
            .apply()
    }

    /**
     * Multi-audio-focus must be on only while at least one app is locked or a per-app route is active,
     * and off otherwise so normal apps keep standard focus behavior.
     */
    fun syncMultiAudioFocus(context: Context) {
        val prefs = context.defaultPrefs()
        val anyLocked = LightspeedAppSovereigntyEngine.getStealthLockedApps(context).isNotEmpty()
        val anyRoute = prefs.all.keys.any { it.startsWith(LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX) }
        LightspeedAppSovereigntyEngine.setMultiAudioFocus(anyLocked || anyRoute)
    }

    /** Repairs stale focus appops and the multi-focus flag; call on boot and whenever Shizuku or Sonic connects. */
    fun reconcileAudioFocusState(context: Context) {
        val appCtx = context.applicationContext ?: context
        LightspeedAppSovereigntyEngine.reconcileFocusAppOps(appCtx)
        syncMultiAudioFocus(appCtx)
    }

    fun getPinnedApps(context: Context): Set<String> {
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SONIC_PINNED_APPS, "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun togglePinApp(context: Context, packageName: String): Boolean {
        val appCtx = context.applicationContext ?: context
        val current = getPinnedApps(appCtx).toMutableSet()
        val nowPinned = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            // Un-ignore if pinning
            val ignored = getIgnoredApps(appCtx).toMutableSet()
            if (ignored.remove(packageName)) {
                appCtx.defaultPrefs().edit()
                    .putString(LightspeedPreferences.KEY_SONIC_IGNORED_APPS, ignored.joinToString(","))
                    .apply()
            }
            true
        }
        appCtx.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_SONIC_PINNED_APPS, current.joinToString(","))
            .apply()
        return nowPinned
    }

    fun getIgnoredApps(context: Context): Set<String> {
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SONIC_IGNORED_APPS, "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun toggleIgnoreApp(context: Context, packageName: String): Boolean {
        val appCtx = context.applicationContext ?: context
        val current = getIgnoredApps(appCtx).toMutableSet()
        val nowIgnored = if (current.contains(packageName)) {
            current.remove(packageName)
            false
        } else {
            current.add(packageName)
            // Un-pin and reset overrides when ignoring
            val pinned = getPinnedApps(appCtx).toMutableSet()
            if (pinned.remove(packageName)) {
                appCtx.defaultPrefs().edit()
                    .putString(LightspeedPreferences.KEY_SONIC_PINNED_APPS, pinned.joinToString(","))
                    .apply()
            }
            SonicAppVolumeEngine.setAppVolume(appCtx, packageName, 1.0f)
            setAppRoute(appCtx, packageName, ROUTE_DEFAULT)
            setAlwaysOnAudioFocus(appCtx, packageName, false)
            true
        }
        appCtx.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_SONIC_IGNORED_APPS, current.joinToString(","))
            .apply()
        return nowIgnored
    }

    fun applyRoutingRules(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        SonicVoiceIsolationEngine.initialize(appCtx)
        reapplyPrivilegedRoutes(appCtx)
        reconcileAudioFocusState(appCtx)
    }

    fun reapplyPrivilegedRoutes(context: Context? = null) {
        val ctx = context?.applicationContext ?: appContext ?: return
        appContext = ctx
        val userSvc = SonicVoiceIsolationEngine.userService ?: return
        val pm = ctx.packageManager
        val allRoutes = ctx.defaultPrefs().all.filterKeys {
            it.startsWith(LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX)
        }

        if (allRoutes.isEmpty()) {
            try {
                userSvc.clearAllAppRoutes()
            } catch (_: Exception) {}
            return
        }

        for ((prefKey, routeVal) in allRoutes) {
            val pkg = prefKey.removePrefix(LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX)
            val route = routeVal.toString()
            try {
                val uid = pm.getApplicationInfo(pkg, 0).uid
                userSvc.setAppRoute(uid, route)
            } catch (e: Exception) {
                logSwallowed("SonicChannelRouter", "reapply:$pkg", e)
            }
        }
    }

    private fun applyRouteForPackage(context: Context, packageName: String, route: String) {
        val userSvc = SonicVoiceIsolationEngine.userService
        if (userSvc == null) {
            if (route != ROUTE_DEFAULT) {
                SonicVoiceIsolationEngine.ensureBound(context)
            }
            return
        }
        try {
            val uid = context.packageManager.getApplicationInfo(packageName, 0).uid
            if (route == ROUTE_DEFAULT) {
                userSvc.clearAppRoute(uid)
            } else {
                userSvc.setAppRoute(uid, route)
            }
        } catch (e: Exception) {
            logSwallowed("SonicChannelRouter", "applyRoute:$packageName", e)
        }
    }

    fun resetAllRouting(context: Context) {
        val appCtx = context.applicationContext ?: context
        val editor = appCtx.defaultPrefs().edit()
        val all = appCtx.defaultPrefs().all
        for (k in all.keys) {
            if (k.startsWith(LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX)) {
                editor.remove(k)
            }
        }
        editor.apply()
        try {
            SonicVoiceIsolationEngine.userService?.clearAllAppRoutes()
        } catch (_: Exception) {}
        if (!com.sbf.lightspeed.system.UnifiedSystemDeckHost.isShowing()) {
            SonicVoiceIsolationEngine.teardownIfIdle(appCtx)
        }
    }

    fun unregisterPolicy(audioManager: android.media.AudioManager? = null) {
        teardown()
    }

    fun teardown(context: Context? = null) {
        try {
            SonicVoiceIsolationEngine.userService?.clearAllAppRoutes()
        } catch (_: Exception) {}
        val resolved = context?.applicationContext ?: context ?: appContext
        if (resolved != null && !com.sbf.lightspeed.system.UnifiedSystemDeckHost.isShowing()) {
            SonicVoiceIsolationEngine.teardownIfIdle(resolved)
        }
    }
}
