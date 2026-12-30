package com.sbf.lightspeed.system

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Sovereign Audio & App Sovereignty Engine
 *
 * Provides:
 * 1. Non-Ducking / MultiSound Playback: allows selected apps to keep playing continuously
 *    without pausing or reducing volume when other applications play audio at the same time
 *    (parity with mpv-android "Ignore audio focus" setting) via Shizuku & setMultiAudioFocusEnabled(true)
 * 2. Smart Phone Call Ducking: gracefully ducks non-ducking media to 20% during voice/phone calls
 * 3. True Hardware Per-App Volume & Muting: controls individual app volume via IPlayer.setVolume(float)
 * 4. Dynamic Audio Track Re-anchoring: monitors playback state to keep custom volumes locked
 */
object LightspeedAppSovereigntyEngine {

    private const val TAG = "AppSovereignty"
    private const val PREF_STEALTH_LOCKED_APPS = "stealth_locked_audio_apps"

    private val appVolumeMap = ConcurrentHashMap<String, Float>()
    private val stealthLockedApps = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var playbackCallbackRegistered = false
    @Volatile
    private var modeListenerRegistered = false
    @Volatile
    private var isCallDuckingActive = false
    @Volatile
    private var micRecordingCallback: AudioManager.AudioRecordingCallback? = null
    @Volatile
    private var lastMicSessionCount = 0
    private val lastPlayingAtMs = ConcurrentHashMap<String, Long>()

    private val mainHandler = Handler(Looper.getMainLooper())

    val isShizukuReady: Boolean
        get() = try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) { false }

    fun ensureShizukuPermission(context: Context? = null): Boolean {
        if (!Shizuku.pingBinder()) {
            Log.w(TAG, "Shizuku server is not running")
            context?.showToast("Shizuku isn't running. Start it, then try again.")
            return false
        }
        if (ShizukuGate.isAccessibilityOnly()) return false
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Shizuku permission not granted")
            try {
                val asked = ShizukuGate.requestIfAllowed()
                if (asked) context?.showToast("Please authorize Lightspeed in Shizuku")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to request Shizuku permission", e)
            }
            return false
        }

        // Initialize audio system once Shizuku is ready
        initAudioEngine(context)
        return true
    }

    /**
     * Obtains the privileged IAudioService interface through ShizukuBinderWrapper.
     */
    private fun getPrivilegedAudioService(): Any? {
        return try {
            val rawBinder = SystemServiceHelper.getSystemService("audio")
                ?: SystemServiceHelper.getSystemService(Context.AUDIO_SERVICE)
                ?: return null
            val wrapped = ShizukuBinderWrapper(rawBinder)
            val stubClass = Class.forName("android.media.IAudioService\$Stub")
            val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
            asInterface.invoke(null, wrapped)
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to get privileged IAudioService", e)
            null
        }
    }

    /**
     * Initializes the sovereignty engine: applies multi-audio focus if apps are locked,
     * registers track monitor, and hooks phone call audio mode listener for smart ducking.
     */
    fun initAudioEngine(context: Context?) {
        try {
            val ctx = context ?: return
            val locked = getStealthLockedApps(ctx)
            stealthLockedApps.clear()
            stealthLockedApps.addAll(locked)

            if (locked.isNotEmpty()) {
                setMultiAudioFocus(true)
                for (pkg in locked) {
                    armAppSovereignty(pkg)
                }
            } else {
                setMultiAudioFocus(false)
            }

            if (!playbackCallbackRegistered) {
                registerPlaybackMonitor(ctx)
            }
            if (!modeListenerRegistered) {
                registerModeListener(ctx)
            }
            syncMicLockMonitor(ctx)
        } catch (e: Throwable) {
            Log.e(TAG, "initAudioEngine error", e)
        }
    }

    fun isHeadphonesConnected(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                    else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun shouldKeepPlayingThroughMic(pkg: String, context: Context): Boolean {
        if (!NightlyFeatures.isSonicMicLockEnabled) return false
        if (!isAppStealthLocked(pkg, context)) return false
        if (!com.sbf.lightspeed.system.sonic.SonicChannelRouter.isKeepPlayingOnMic(context, pkg)) return false
        if (com.sbf.lightspeed.system.sonic.SonicChannelRouter.isMicHeadphonesOnly(context, pkg)) {
            return isHeadphonesConnected(context)
        }
        return true
    }

    /**
     * Lazily registers an [AudioManager.AudioRecordingCallback] only while at least one locked app
     * has Degree-2 Mic-Through enabled ([NightlyFeatures.isSonicMicLockEnabled]). Unregisters
     * immediately when none remain so idle battery impact is zero.
     */
    fun syncMicLockMonitor(context: Context) {
        val appCtx = context.applicationContext ?: context
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val hasAnyMicLock = NightlyFeatures.isSonicMicLockEnabled &&
            getStealthLockedApps(appCtx).any { pkg ->
                com.sbf.lightspeed.system.sonic.SonicChannelRouter.isKeepPlayingOnMic(appCtx, pkg)
            }

        if (!hasAnyMicLock) {
            micRecordingCallback?.let { cb ->
                try { am.unregisterAudioRecordingCallback(cb) } catch (_: Exception) {}
                micRecordingCallback = null
                lastMicSessionCount = 0
            }
            return
        }

        if (micRecordingCallback != null) return
        val cb = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                val activeCount = configs?.size ?: 0
                val prevCount = lastMicSessionCount
                lastMicSessionCount = activeCount
                if (activeCount > prevCount && activeCount > 0) {
                    handleMicSessionStarted(appCtx)
                }
            }
        }
        try {
            am.registerAudioRecordingCallback(cb, mainHandler)
            micRecordingCallback = cb
            lastMicSessionCount = am.activeRecordingConfigurations.size
            Log.i(TAG, "Registered Degree-2 AudioRecordingCallback monitor")
        } catch (e: Throwable) {
            Log.w(TAG, "Failed registering AudioRecordingCallback", e)
        }
    }

    private fun handleMicSessionStarted(context: Context) {
        val now = SystemClock.uptimeMillis()
        val eligiblePkgs = getStealthLockedApps(context)
            .filter { shouldKeepPlayingThroughMic(it, context) }
            .toSet()
        if (eligiblePkgs.isEmpty()) return

        val controllers = LightspeedMediaManager.getActiveControllers(context)
        val targetsToProtect = controllers.mapNotNull { ctrl ->
            val pkg = ctrl.packageName
            if (pkg !in eligiblePkgs) return@mapNotNull null
            val state = ctrl.playbackState?.state
            val wasRecentlyPlaying = (now - (lastPlayingAtMs[pkg] ?: 0L)) <= 2500L
            if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING || wasRecentlyPlaying) {
                pkg
            } else {
                null
            }
        }.toSet()

        if (targetsToProtect.isEmpty()) return
        val resumePass = {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if ((am?.activeRecordingConfigurations?.size ?: 0) > 0) {
                val liveControllers = LightspeedMediaManager.getActiveControllers(context)
                for (ctrl in liveControllers) {
                    val pkg = ctrl.packageName
                    if (pkg in targetsToProtect && shouldKeepPlayingThroughMic(pkg, context)) {
                        val st = ctrl.playbackState?.state
                        if (st == PlaybackState.STATE_PAUSED || st == PlaybackState.STATE_STOPPED) {
                            try {
                                ctrl.transportControls.play()
                                Log.i(TAG, "Degree-2 Mic Lock auto-resumed $pkg")
                            } catch (e: Exception) {
                                logSwallowed(TAG, "handleMicSessionStarted:play:$pkg", e)
                            }
                        }
                    }
                }
                am?.let { reapplyVolumes(context, it.activePlaybackConfigurations) }
            }
        }
        mainHandler.postDelayed(resumePass, 180L)
        mainHandler.postDelayed(resumePass, 480L)
    }

    /**
     * Enables or disables Android's multi-audio-focus mode so locked apps can play alongside others.
     * Uses the bound Sonic privileged service when available and always persists the system setting
     * through Shizuku, because direct IAudioService reflection is blocked by hidden-API enforcement.
     */
    fun setMultiAudioFocus(enabled: Boolean): Boolean {
        var applied = false
        try {
            val svc = com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine.userService
            if (svc != null) {
                svc.setMultiAudioFocus(enabled)
                applied = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "setMultiAudioFocus via user service error", e)
        }
        if (ElevatedTaskCloser.isShizukuActive) {
            val v = if (enabled) 1 else 0
            ElevatedTaskCloser.execShizuku(
                "settings put system multi_audio_focus_enabled $v; settings put global multi_audio_focus_enabled $v"
            )
            applied = true
        }
        Log.i(TAG, "Multi Audio Focus set to: $enabled (applied=$applied)")
        return applied
    }

    /**
     * Builds the appops command that sets TAKE_AUDIO_FOCUS for both the app uid and package.
     * Never uses "ignore": a denied focus request makes focus-respecting players (ExoPlayer) pause themselves.
     * Unlocked apps are restored to an explicit "allow" (not "default"): on-device testing showed the system
     * focus hardening check denies requests while the appop is merely "default".
     */
    private fun focusAppOpCmd(ctx: Context?, pkg: String, mode: String): String {
        val uid = try { ctx?.packageManager?.getApplicationInfo(pkg, 0)?.uid ?: -1 } catch (_: Exception) { -1 }
        val uidCmd = if (uid > 0) "cmd appops set --uid $uid TAKE_AUDIO_FOCUS $mode; " else ""
        return "${uidCmd}cmd appops set ${shellSingleQuote(pkg)} TAKE_AUDIO_FOCUS $mode"
    }

    /**
     * Repairs stale audio-focus appops. Every package Lightspeed has ever configured gets its
     * TAKE_AUDIO_FOCUS reset to explicit allow unless it is currently locked. Runs on boot and Shizuku connect.
     */
    fun reconcileFocusAppOps(context: Context) {
        if (!ElevatedTaskCloser.isShizukuActive) return
        try {
            val prefs = context.defaultPrefs()
            val locked = getStealthLockedApps(context)
            val touched = prefs.all.keys
                .filter { it.startsWith(LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX) }
                .map { it.removePrefix(LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX) }
                .toSet()
            for (pkg in touched + locked) {
                if (pkg in locked) armAppSovereignty(pkg, context) else disarmAppSovereignty(pkg, context)
            }
            syncMicLockMonitor(context)
        } catch (e: Throwable) {
            Log.w(TAG, "reconcileFocusAppOps error", e)
        }
    }

    fun armAppSovereignty(pkg: String, ctx: Context? = null) {
        try {
            ElevatedTaskCloser.execShizuku(
                "${focusAppOpCmd(ctx, pkg, "allow")}; " +
                "cmd appops set ${shellSingleQuote(pkg)} CONTROL_AUDIO allow; " +
                "cmd appops set ${shellSingleQuote(pkg)} CONTROL_AUDIO_PARTIAL allow; " +
                "dumpsys deviceidle whitelist ${shellSingleQuote("+$pkg")}"
            )
            Log.i(TAG, "armAppSovereignty($pkg) applied")
        } catch (e: Throwable) {
            Log.w(TAG, "armAppSovereignty($pkg) error", e)
        }
    }

    fun disarmAppSovereignty(pkg: String, ctx: Context? = null) {
        try {
            ElevatedTaskCloser.execShizuku(
                "${focusAppOpCmd(ctx, pkg, "allow")}; " +
                "cmd appops set ${shellSingleQuote(pkg)} CONTROL_AUDIO default; " +
                "cmd appops set ${shellSingleQuote(pkg)} CONTROL_AUDIO_PARTIAL default"
            )
            Log.i(TAG, "disarmAppSovereignty($pkg) applied")
        } catch (e: Throwable) {
            Log.w(TAG, "disarmAppSovereignty($pkg) error", e)
        }
    }

    private fun registerModeListener(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
                am.addOnModeChangedListener(context.mainExecutor, AudioManager.OnModeChangedListener { mode ->
                    handleAudioModeChanged(context, mode)
                })
                modeListenerRegistered = true
                Log.i(TAG, "OnModeChangedListener registered for smart call ducking")
            } catch (e: Throwable) {
                Log.w(TAG, "Failed registering OnModeChangedListener", e)
            }
        }
    }

    private fun handleAudioModeChanged(context: Context, mode: Int) {
        val inCall = mode == AudioManager.MODE_IN_CALL ||
                     mode == AudioManager.MODE_IN_COMMUNICATION ||
                     mode == AudioManager.MODE_RINGTONE
        if (inCall == isCallDuckingActive) return
        isCallDuckingActive = inCall
        Log.i(TAG, "Audio mode changed to $mode (inCall=$inCall), adjusting sovereign media")

        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        reapplyVolumes(context, am.activePlaybackConfigurations)
    }

    private fun registerPlaybackMonitor(context: Context) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    reapplyVolumes(context, configs)
                }
            }, mainHandler)
            playbackCallbackRegistered = true
            Log.i(TAG, "AudioPlaybackCallback registered")
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to register AudioPlaybackCallback", e)
        }
    }

    private fun reapplyVolumes(context: Context, configs: List<AudioPlaybackConfiguration>?) {
        if (configs.isNullOrEmpty()) return
        val pm = context.packageManager
        for (config in configs) {
            try {
                val uid = try {
                    val getClientUid = config.javaClass.getMethod("getClientUid")
                    getClientUid.invoke(config) as? Int
                } catch (_: Exception) { null } ?: continue

                val packages = pm.getPackagesForUid(uid) ?: continue
                val nowUptime = SystemClock.uptimeMillis()
                for (pkg in packages) {
                    lastPlayingAtMs[pkg] = nowUptime
                    val baseVol = appVolumeMap[pkg] ?: 1.0f
                    val keepThroughMic = shouldKeepPlayingThroughMic(pkg, context)
                    val effectiveVol = if (isCallDuckingActive && isAppStealthLocked(pkg, context) && !keepThroughMic) {
                        (baseVol * 0.20f).coerceIn(0f, 1f)
                    } else {
                        baseVol
                    }
                    applyVolumeToConfig(config, effectiveVol)
                }
            } catch (e: Exception) { logSwallowed(TAG, "reapplyVolumes:225", e) }
        }
    }

    private fun applyVolumeToConfig(config: Any, volume: Float): Boolean {
        val clamped = volume.coerceIn(0f, 1f)
        // Pipeline 1: Modern Android 13+ PlayerProxy (Volume++ architecture)
        try {
            val getPlayerProxy = config.javaClass.getMethod("getPlayerProxy")
            val proxy = getPlayerProxy.invoke(config)
            if (proxy != null) {
                val setVolume = proxy.javaClass.getMethod("setVolume", Float::class.javaPrimitiveType)
                setVolume.invoke(proxy, clamped)
                return true
            }
        } catch (e: Throwable) { logSwallowed(TAG, "applyVolumeToConfig:240", e) }

        // Pipeline 2: Legacy / Direct IPlayer binder stub fallback
        return try {
            val getIPlayer = config.javaClass.getDeclaredMethod("getIPlayer").apply { isAccessible = true }
            val iPlayer = getIPlayer.invoke(config) ?: return false
            val setVolume = iPlayer.javaClass.getMethod("setVolume", Float::class.javaPrimitiveType)
            setVolume.invoke(iPlayer, clamped)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "applyVolumeToConfig error", e)
            false
        }
    }

    // ────────────────────────────────────────────────
    // PER-APP VOLUME & MUTING
    // ────────────────────────────────────────────────

    fun setAppVolume(pkg: String, volume: Float, context: Context? = null) {
        val clamped = volume.coerceIn(0.0f, 2.0f)
        appVolumeMap[pkg] = clamped
        Log.i(TAG, "setAppVolume($pkg, $clamped)")

        val ctx = context ?: return
        com.sbf.lightspeed.system.sonic.SonicAppVolumeEngine.setAppVolume(ctx, pkg, clamped)
        val pm = ctx.packageManager
        var appliedCount = 0

        try {
            val audioService = getPrivilegedAudioService()
            val configs: List<*>? = if (audioService != null) {
                val getConfigs = audioService.javaClass.getMethod("getActivePlaybackConfigurations")
                getConfigs.invoke(audioService) as? List<*>
            } else {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.activePlaybackConfigurations
            }

            if (configs != null) {
                for (config in configs) {
                    if (config == null) continue
                    val uid = try {
                        val getClientUid = config.javaClass.getMethod("getClientUid")
                        getClientUid.invoke(config) as? Int
                    } catch (_: Exception) { null } ?: continue

                    val packages = pm.getPackagesForUid(uid) ?: continue
                    if (pkg in packages) {
                        if (applyVolumeToConfig(config, clamped)) {
                            appliedCount++
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error applying volume to active tracks", e)
        }

        // Also ensure Transsion zerosound setting is synced for full hardware silence when muted
        if (clamped <= 0.05f) {
            runTranssionZeroSound(pkg, true)
        } else {
            runTranssionZeroSound(pkg, false)
        }

        Log.i(TAG, "Volume $clamped applied to $appliedCount active track(s) for $pkg")
    }

    fun setAppMuted(pkg: String, isMuted: Boolean, context: Context? = null) {
        if (isMuted) {
            val current = appVolumeMap[pkg] ?: 1.0f
            if (current > 0.05f) {
                appVolumeMap["${pkg}_prev"] = current
            }
            setAppVolume(pkg, 0.0f, context)
            context?.showToast("${pkg.label()}: 🔇 Muted")
        } else {
            val prev = appVolumeMap["${pkg}_prev"] ?: 0.8f
            setAppVolume(pkg, prev, context)
            context?.showToast("${pkg.label()}: 🔊 Unmuted")
        }
    }

    fun isAppMuted(pkg: String): Boolean {
        val vol = appVolumeMap[pkg] ?: return false
        return vol <= 0.05f
    }

    fun getAppVolume(pkg: String): Float = appVolumeMap[pkg] ?: 1.0f

    // ────────────────────────────────────────────────
    // NON-DUCKING / CONTINUOUS AUDIO PLAYBACK
    // Allows selected app to keep playing continuously alongside any other app
    // (Parity with mpv-android "Ignore audio focus" setting)
    // ────────────────────────────────────────────────

    fun getStealthLockedApps(context: Context?): Set<String> {
        if (context == null) return stealthLockedApps
        val set = context.defaultPrefs().getStringSet(PREF_STEALTH_LOCKED_APPS, null)
        if (set != null) {
            stealthLockedApps.clear()
            stealthLockedApps.addAll(set)
            return set
        }
        return stealthLockedApps
    }

    fun setAppStealthLocked(pkg: String, isLocked: Boolean, context: Context? = null) {
        val ctx = context
        if (ctx != null) {
            val prefs = ctx.defaultPrefs()
            val current = getStealthLockedApps(ctx).toMutableSet()
            if (isLocked) {
                current.add(pkg)
                prefs.edit().putStringSet(PREF_STEALTH_LOCKED_APPS, current)
                    .putBoolean(LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX + pkg, true)
                    .apply()
                stealthLockedApps.add(pkg)
                armAppSovereignty(pkg, ctx)
                setMultiAudioFocus(true)
                ctx.showToast("${pkg.label()}: 🔒 Plays alongside other apps (won't be paused by them)")
            } else {
                current.remove(pkg)
                prefs.edit().putStringSet(PREF_STEALTH_LOCKED_APPS, current)
                    .putBoolean(LightspeedPreferences.KEY_SONIC_ALWAYS_AUDIO_FOCUS_PREFIX + pkg, false)
                    .apply()
                stealthLockedApps.remove(pkg)
                disarmAppSovereignty(pkg, ctx)
                ctx.showToast("${pkg.label()}: 🔓 Standard audio focus restored. Tip: Restart other media apps if they still don't pause.")
            }
        } else {
            if (isLocked) {
                stealthLockedApps.add(pkg)
                armAppSovereignty(pkg)
                setMultiAudioFocus(true)
            } else {
                stealthLockedApps.remove(pkg)
                disarmAppSovereignty(pkg)
                if (stealthLockedApps.isEmpty()) {
                    setMultiAudioFocus(false)
                }
            }
        }
        Log.i(TAG, "setAppStealthLocked($pkg, $isLocked)")
    }

    fun isAppStealthLocked(pkg: String, context: Context? = null): Boolean {
        return if (context != null) {
            getStealthLockedApps(context).contains(pkg)
        } else {
            stealthLockedApps.contains(pkg)
        }
    }

    // Backward compatibility aliases for UI callsites
    fun isAudioFocusLocked(pkg: String): Boolean = isAppStealthLocked(pkg)

    private fun runTranssionZeroSound(pkg: String, enable: Boolean) {
        try {
            val process = ElevatedTaskCloser.execShizuku("settings get global audio.zerosound.applist")
            val current = process.readTextOrKill()?.trim() ?: return

            val list = current.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            if (enable) {
                list.add(pkg)
            } else {
                list.remove(pkg)
            }
            val updated = list.joinToString(",")
            ElevatedTaskCloser.execShizuku("settings put global audio.zerosound.applist ${shellSingleQuote(updated)}").waitForOrKill()
        } catch (e: Exception) { logSwallowed(TAG, "runTranssionZeroSound:410", e) }
    }

    private fun shellSingleQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun String.label() = substringAfterLast('.')
        .replaceFirstChar { it.uppercaseChar() }

    private fun Context.showToast(msg: String) {
        mainHandler.post {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }
}
