package com.sbf.lightspeed.system.sonic

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import rikka.shizuku.Shizuku

/**
 * Realtime Neural Voice Isolation & Dialogue Enhancement Client Engine.
 *
 * Connects to the privileged SonicIsolationUserService running under UID 2000 (shell).
 * Exposes 5 acoustic presets (Cinema, Podcast, Gaming, Max, Custom) and two controls:
 * 1. vocalBoostLevel (0.0f..1.0f): Amplifies neural dialogue (+8dB speech boost).
 * 2. backgroundMuffleLevel (0.0f..1.0f): Attenuates movie & video background residual.
 */
object SonicVoiceIsolationEngine {

    const val KEY_SONIC_PRESET = "pref_sonic_isolation_preset"
    const val KEY_SONIC_CUSTOM_PROFILES = "pref_sonic_isolation_custom_profiles"
    const val FREE_CUSTOM_PROFILE_CAP = 1

    const val PRESET_CINEMA = "cinema"
    const val PRESET_PODCAST = "podcast"
    const val PRESET_GAMING = "gaming"
    const val PRESET_MAX = "max"
    const val PRESET_CUSTOM = "custom"

    val BUILTIN_PRESET_IDS = setOf(
        PRESET_CINEMA,
        PRESET_PODCAST,
        PRESET_GAMING,
        PRESET_MAX,
        PRESET_CUSTOM
    )

    internal fun resolveBuiltinPresetLevels(preset: String): Pair<Float, Float>? = when (preset) {
        PRESET_CINEMA -> 0.60f to 0.85f
        PRESET_PODCAST -> 0.75f to 0.92f
        PRESET_GAMING -> 0.50f to 0.55f
        PRESET_MAX -> 1.00f to 1.00f
        else -> null
    }

    @Volatile var isEnabled: Boolean = false
        private set

    @Volatile var activePreset: String = PRESET_MAX
        private set

    @Volatile var vocalBoostLevel: Float = 0.60f
        private set

    @Volatile var backgroundMuffleLevel: Float = 1.0f
        private set

    @Volatile var userService: ISonicIsolationUserService? = null
        private set

    @Volatile var isBound = false
        private set
    @Volatile private var isBinding = false
    @Volatile private var bindingStartTime = 0L
    private val bindLock = Any()
    private val clientToken = Binder()
    private var appContext: Context? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            synchronized(bindLock) {
                isBinding = false
                val binder = ISonicIsolationUserService.Stub.asInterface(service)
                userService = binder
                isBound = true
                try {
                    service?.linkToDeath({
                        synchronized(bindLock) {
                            userService = null
                            isBound = false
                            isBinding = false
                        }
                    }, 0)
                } catch (_: Exception) {}
                try {
                    binder.registerClientToken(clientToken)
                    appContext?.let { ctx ->
                        binder.initialize(ctx.packageName)
                        binder.setVocalBoostLevel(vocalBoostLevel)
                        binder.setBackgroundMuffleLevel(backgroundMuffleLevel)
                        SonicChannelRouter.reapplyPrivilegedRoutes(ctx)
                        SonicChannelRouter.reconcileAudioFocusState(ctx)
                        SonicAppVolumeEngine.reapplyAllVolumesToUserService(ctx)
                        if (isEnabled) {
                            binder.startPipeline()
                        }
                    }
                } catch (e: Exception) {
                    logSwallowed("SonicVoiceIsolationEngine", "onServiceConnected", e)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(bindLock) {
                userService = null
                isBound = false
                isBinding = false
            }
        }
    }

    fun needsPrivilegedServiceInBackground(context: Context): Boolean {
        val prefs = context.defaultPrefs()
        if (!prefs.getBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, false)) return false
        if (prefs.getBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, false)) return true
        for ((key, value) in prefs.all) {
            when {
                key.startsWith(LightspeedPreferences.KEY_PER_APP_VOLUME_PREFIX) &&
                    value is Float && kotlin.math.abs(value - 1.0f) > 0.01f -> return true
                key.startsWith(LightspeedPreferences.KEY_SONIC_CHANNEL_ROUTING_PREFIX) &&
                    value is String && value != SonicChannelRouter.ROUTE_DEFAULT -> return true
                key.startsWith(LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX) &&
                    value == true -> return true
            }
        }
        return false
    }

    fun initialize(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        val prefs = appCtx.defaultPrefs()
        activePreset = prefs.getString(KEY_SONIC_PRESET, PRESET_MAX) ?: PRESET_MAX
        var savedBoost = prefs.getFloat(LightspeedPreferences.KEY_SONIC_VOCAL_BOOST, 0.60f)
        var savedMuffle = prefs.getFloat(LightspeedPreferences.KEY_SONIC_BACKGROUND_MUFFLE, 1.0f)
        if (savedBoost <= 0.001f && savedMuffle <= 0.001f) {
            savedBoost = 0.60f
            savedMuffle = 1.0f
        }
        vocalBoostLevel = savedBoost
        backgroundMuffleLevel = savedMuffle
        val shouldEnable = prefs.getBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, false)

        if (shouldEnable || needsPrivilegedServiceInBackground(appCtx)) {
            ensureBound(appCtx)
        }
        if (shouldEnable) {
            start(appCtx)
        }
    }

    fun ensureBound(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        val now = System.currentTimeMillis()
        if (isBinding && now - bindingStartTime > 5000L) {
            isBinding = false
        }
        if (isBound && userService?.asBinder()?.isBinderAlive == false) {
            userService = null
            isBound = false
        }
        if (isBound && userService != null) return
        if (isBinding) return
        if (!ElevatedTaskCloser.isShizukuActive) return
        // Sonic Deck master switch off -> never spawn the privileged service process (saves ~100-150 MB).
        if (!appCtx.defaultPrefs().getBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, false)) return

        synchronized(bindLock) {
            if (isBound && userService != null) return
            if (isBinding && now - bindingStartTime <= 5000L) return
            isBinding = true
            bindingStartTime = System.currentTimeMillis()

            try {
                val args = Shizuku.UserServiceArgs(
                    ComponentName(appCtx.packageName, SonicIsolationUserService::class.java.name)
                )
                    .daemon(false)
                    .processNameSuffix("sonic_service")
                    .debuggable(false)
                    .version(getServiceVersion(appCtx))

                Shizuku.bindUserService(args, serviceConnection)
            } catch (e: Exception) {
                isBinding = false
                logSwallowed("SonicVoiceIsolationEngine", "bindUserService", e)
            }
        }
    }

    private fun getServiceVersion(context: Context): Int {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        } catch (_: Exception) {
            8
        }
    }

    fun getCustomProfiles(context: Context): Map<String, Pair<Float, Float>> {
        val jsonStr = context.defaultPrefs().getString(KEY_SONIC_CUSTOM_PROFILES, null) ?: return emptyMap()
        return try {
            val json = org.json.JSONObject(jsonStr)
            val result = mutableMapOf<String, Pair<Float, Float>>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = json.getJSONObject(k)
                val boost = obj.optDouble("boost", 0.6).toFloat()
                val muffle = obj.optDouble("muffle", 1.0).toFloat()
                result[k] = boost to muffle
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun canSaveCustomProfile(
        existingCount: Int,
        isExistingName: Boolean,
        isInfinityUnlocked: Boolean
    ): Boolean = isInfinityUnlocked || isExistingName || existingCount < FREE_CUSTOM_PROFILE_CAP

    fun canSaveCustomProfile(context: Context, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank() || BUILTIN_PRESET_IDS.any { it.equals(clean, ignoreCase = true) }) return false
        val current = getCustomProfiles(context)
        val exists = current.keys.any { it.equals(clean, ignoreCase = true) }
        val unlocked = com.sbf.lightspeed.system.LightspeedInfinityManager.isUnlocked(context)
        return canSaveCustomProfile(current.size, exists, unlocked)
    }

    fun saveCustomProfile(context: Context, name: String, boost: Float, muffle: Float): Boolean {
        val clean = name.trim()
        if (!canSaveCustomProfile(context, clean)) return false
        val current = getCustomProfiles(context).toMutableMap()
        val matchingKey = current.keys.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean
        current[matchingKey] = boost to muffle
        val json = org.json.JSONObject()
        for ((k, v) in current) {
            val obj = org.json.JSONObject()
            obj.put("boost", v.first.toDouble())
            obj.put("muffle", v.second.toDouble())
            json.put(k, obj)
        }
        context.defaultPrefs().edit().putString(KEY_SONIC_CUSTOM_PROFILES, json.toString()).apply()
        return true
    }

    fun deleteCustomProfile(context: Context, name: String) {
        val current = getCustomProfiles(context).toMutableMap()
        current.remove(name)
        val json = org.json.JSONObject()
        for ((k, v) in current) {
            val obj = org.json.JSONObject()
            obj.put("boost", v.first.toDouble())
            obj.put("muffle", v.second.toDouble())
            json.put(k, obj)
        }
        context.defaultPrefs().edit().putString(KEY_SONIC_CUSTOM_PROFILES, json.toString()).apply()
        if (activePreset == name) {
            applyPreset(context, PRESET_MAX)
        }
    }

    fun applyPreset(context: Context, preset: String) {
        activePreset = preset
        val (boost, muffle) = resolveBuiltinPresetLevels(preset) ?: when (preset) {
            PRESET_CUSTOM -> vocalBoostLevel to backgroundMuffleLevel
            else -> {
                val customMap = getCustomProfiles(context)
                customMap[preset] ?: (vocalBoostLevel to backgroundMuffleLevel)
            }
        }
        context.defaultPrefs().edit().putString(KEY_SONIC_PRESET, preset).apply()
        if (preset != PRESET_CUSTOM) {
            setVocalBoost(context, boost, updatePresetToCustom = false)
            setBackgroundMuffle(context, muffle, updatePresetToCustom = false)
        }
    }

    @Synchronized
    fun setEnabled(context: Context, enable: Boolean): Boolean = if (enable) {
        start(context)
    } else {
        stop(context)
        if (!needsPrivilegedServiceInBackground(context)) {
            teardown(context)
        }
        true
    }

    @Synchronized
    fun start(context: Context): Boolean {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        isEnabled = true
        if (vocalBoostLevel <= 0.001f && backgroundMuffleLevel <= 0.001f) {
            applyPreset(appCtx, PRESET_MAX)
        }
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, true)
            .putBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, true)
            .apply()

        ensureBound(appCtx)
        return try {
            userService?.let { svc ->
                svc.initialize(appCtx.packageName)
                svc.setVocalBoostLevel(vocalBoostLevel)
                svc.setBackgroundMuffleLevel(backgroundMuffleLevel)
                svc.startPipeline()
            }
            true
        } catch (e: Exception) {
            logSwallowed("SonicVoiceIsolationEngine", "startPipeline", e)
            isEnabled = false
            appCtx.defaultPrefs().edit().putBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, false).apply()
            false
        }
    }

    @Synchronized
    fun stop(context: Context? = null) {
        isEnabled = false
        context?.defaultPrefs()?.edit()?.putBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, false)?.apply()
        try {
            userService?.stopPipeline()
        } catch (e: Exception) {
            logSwallowed("SonicVoiceIsolationEngine", "stopPipeline", e)
        }
    }

    fun setVocalBoost(context: Context, level: Float, updatePresetToCustom: Boolean = true) {
        vocalBoostLevel = level.coerceIn(0.0f, 1.0f)
        val editor = context.defaultPrefs().edit().putFloat(LightspeedPreferences.KEY_SONIC_VOCAL_BOOST, vocalBoostLevel)
        if (updatePresetToCustom) {
            activePreset = PRESET_CUSTOM
            editor.putString(KEY_SONIC_PRESET, PRESET_CUSTOM)
        }
        editor.apply()
        try {
            userService?.setVocalBoostLevel(vocalBoostLevel)
        } catch (e: Exception) {
            logSwallowed("SonicVoiceIsolationEngine", "setVocalBoost", e)
        }
    }

    fun setBackgroundMuffle(context: Context, level: Float, updatePresetToCustom: Boolean = true) {
        backgroundMuffleLevel = level.coerceIn(0.0f, 1.0f)
        val editor = context.defaultPrefs().edit().putFloat(LightspeedPreferences.KEY_SONIC_BACKGROUND_MUFFLE, backgroundMuffleLevel)
        if (updatePresetToCustom) {
            activePreset = PRESET_CUSTOM
            editor.putString(KEY_SONIC_PRESET, PRESET_CUSTOM)
        }
        editor.apply()
        try {
            userService?.setBackgroundMuffleLevel(backgroundMuffleLevel)
        } catch (e: Exception) {
            logSwallowed("SonicVoiceIsolationEngine", "setBackgroundMuffle", e)
        }
    }

    fun teardownIfIdle(context: Context) {
        val appCtx = context.applicationContext ?: context
        if (!isEnabled && !needsPrivilegedServiceInBackground(appCtx)) {
            teardown(appCtx)
        }
    }

    fun teardown(context: Context? = null) {
        stop(context)
        synchronized(bindLock) {
            if (isBound || isBinding) {
                try {
                    userService?.destroy()
                } catch (_: Exception) {}
                try {
                    val appCtx = context?.applicationContext ?: appContext
                    if (appCtx != null) {
                        val args = Shizuku.UserServiceArgs(
                            ComponentName(appCtx.packageName, SonicIsolationUserService::class.java.name)
                        )
                            .daemon(false)
                            .processNameSuffix("sonic_service")
                            .debuggable(false)
                            .version(getServiceVersion(appCtx))
                        Shizuku.unbindUserService(args, serviceConnection, true)
                    }
                } catch (e: Exception) {
                    logSwallowed("SonicVoiceIsolationEngine", "unbindUserService", e)
                }
                isBound = false
                isBinding = false
                userService = null
            }
        }
    }
}
