package com.sbf.lightspeed.system

import com.sbf.lightspeed.showMediaScrubber
import com.sbf.lightspeed.updateMediaScrubberProgress

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.KeyEvent
import com.sbf.lightspeed.LightspeedAccessibilityService
import java.util.concurrent.ConcurrentHashMap

/**
 * Tactical Media Playback & Interactive Timeline Scrubbing Engine for Lightspeed.
 *
 * Interfaces with active Android MediaSession/MediaController instances to query track
 * metadata (title, artist, position, duration), maintain an event-driven MediaSession
 * observer independent of OEM NotificationListenerService process binding, and execute
 * seek/skip/scrub operations with zero-crash fallbacks when Notification access is ungranted.
 */
object LightspeedMediaManager {

    private const val TAG = "LightspeedMedia"

    data class MediaTrackInfo(
        val title: String,
        val artist: String,
        val album: String,
        val positionMs: Long,
        val durationMs: Long,
        val isPlaying: Boolean,
        val packageName: String?,
        val coverArtColor: Int? = null
    )

    private var cachedEstimatedPositionMs = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val monitorLock = Any()
    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var registeredSessionManager: MediaSessionManager? = null
    @Volatile
    private var isMonitorRegistered = false
    private val activeControllerCallbacks = ConcurrentHashMap<MediaController, MediaController.Callback>()

    @Volatile
    private var cachedArtKey: String? = null
    @Volatile
    private var cachedArtColor: Int? = null
    @Volatile
    private var lastRefreshElapsedMs: Long = 0L
    @Volatile
    private var pendingCallbackRefresh: Boolean = false
    @Volatile
    private var lastSnapshotSignature: String? = null
    @Volatile
    private var lastSnapshotPositionMs: Long = -1L

    private val throttledCallbackRefreshRunnable = Runnable {
        pendingCallbackRefresh = false
        appContext?.let { refreshTelemetry(it) }
    }

    private fun scheduleThrottledTelemetryRefresh() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastRefreshElapsedMs
        if (elapsed >= 250L) {
            pendingCallbackRefresh = false
            mainHandler.removeCallbacks(throttledCallbackRefreshRunnable)
            appContext?.let { refreshTelemetry(it) }
        } else if (!pendingCallbackRefresh) {
            pendingCallbackRefresh = true
            mainHandler.postDelayed(throttledCallbackRefreshRunnable, (250L - elapsed).coerceAtLeast(32L))
        }
    }

    private val sessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindMediaControllers(controllers)
    }

    fun onNotificationListenerConnected() {
        Log.i(TAG, "Notification listener connected — full MediaSession control active")
    }

    fun isNotificationListenerPermissionGranted(context: Context): Boolean {
        if (LightspeedNotificationListener.instance != null) return true
        return try {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val targetPkg = context.packageName
            val targetCls = LightspeedNotificationListener::class.java.name
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(flat)
            while (splitter.hasNext()) {
                val cn = ComponentName.unflattenFromString(splitter.next().trim())
                if (cn != null && cn.packageName == targetPkg && cn.className == targetCls) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Registers event-driven MediaSessionManager & MediaController.Callback observers directly
     * inside the active process so media playback, seek, and track-change callbacks work even on
     * OEM ROMs that block or snooze NotificationListenerService process binding.
     */
    fun ensureSessionMonitorRegistered(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx

        if (!isNotificationListenerPermissionGranted(appCtx)) {
            unregisterSessionMonitor()
            return
        }

        synchronized(monitorLock) {
            if (isMonitorRegistered) {
                if (!LightspeedNotificationListener.hasMediaTelemetrySnapshot) {
                    refreshTelemetry(appCtx)
                }
                return
            }

            try {
                val sessionManager = getMediaSessionManager(appCtx) ?: return
                val component = LightspeedNotificationListener.getComponentName(appCtx)
                sessionManager.addOnActiveSessionsChangedListener(sessionsChangedListener, component, mainHandler)
                registeredSessionManager = sessionManager
                isMonitorRegistered = true
                val controllers = sessionManager.getActiveSessions(component)
                bindMediaControllers(controllers)
            } catch (_: SecurityException) {
                isMonitorRegistered = false
                registeredSessionManager = null
            } catch (e: Exception) {
                isMonitorRegistered = false
                registeredSessionManager = null
                Log.d(TAG, "Failed registering MediaSession monitor: ${e.message}")
            }
        }
    }

    fun onAccessibilityServiceDestroyed() {
        if (LightspeedNotificationListener.instance == null) {
            unregisterSessionMonitor()
            HorizonMediaTelemetryEngine.clearAll()
            LightspeedNotificationListener.updateMediaTelemetrySnapshot(null, hasSnapshot = false)
        }
    }

    fun onNotificationListenerDisconnected() {
        if (LightspeedAccessibilityService.instance == null) {
            unregisterSessionMonitor()
            HorizonMediaTelemetryEngine.clearAll()
            LightspeedNotificationListener.updateMediaTelemetrySnapshot(null, hasSnapshot = false)
        }
    }

    private fun unregisterSessionMonitor() {
        mainHandler.removeCallbacks(throttledCallbackRefreshRunnable)
        pendingCallbackRefresh = false
        synchronized(monitorLock) {
            isMonitorRegistered = false
            try {
                registeredSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            } catch (e: Exception) {
                logSwallowed(TAG, "unregisterSessionMonitor:removeListener", e)
            }
            registeredSessionManager = null
            activeControllerCallbacks.forEach { (controller, callback) ->
                try {
                    controller.unregisterCallback(callback)
                } catch (e: Exception) {
                    logSwallowed(TAG, "unregisterSessionMonitor:unregisterCallback", e)
                }
            }
            activeControllerCallbacks.clear()
        }
    }

    private fun bindMediaControllers(controllers: List<MediaController>?) {
        synchronized(monitorLock) {
            activeControllerCallbacks.forEach { (controller, callback) ->
                try {
                    controller.unregisterCallback(callback)
                } catch (e: Exception) {
                    logSwallowed(TAG, "bindMediaControllers:unregisterCallback", e)
                }
            }
            activeControllerCallbacks.clear()

            controllers?.forEach { controller ->
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        scheduleThrottledTelemetryRefresh()
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        scheduleThrottledTelemetryRefresh()
                    }

                    override fun onSessionDestroyed() {
                        appContext?.let { refreshTelemetry(it) }
                    }
                }
                try {
                    controller.registerCallback(callback, mainHandler)
                    activeControllerCallbacks[controller] = callback
                } catch (e: Exception) {
                    logSwallowed(TAG, "bindMediaControllers:registerCallback", e)
                }
            }
        }

        appContext?.let { refreshTelemetry(it) }
    }

    private fun getMediaSessionManager(context: Context): MediaSessionManager? {
        return context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    }

    fun getActiveControllers(context: Context): List<MediaController> {
        return try {
            val sessionManager = getMediaSessionManager(context) ?: return emptyList()
            val component = LightspeedNotificationListener.getComponentName(context)
            sessionManager.getActiveSessions(component)
        } catch (e: SecurityException) {
            // Notification access not granted
            emptyList()
        } catch (e: Exception) {
            Log.d(TAG, "Failed to retrieve active sessions: ${e.message}")
            emptyList()
        }
    }

    fun getPrimaryController(context: Context): MediaController? {
        // When our active-session listener is registered, use the already-bound in-memory controllers
        // instead of hammering MediaSessionService.getActiveSessions() across Binder on every callback!
        val tracked = if (isMonitorRegistered) {
            synchronized(monitorLock) { activeControllerCallbacks.keys.toList() }
        } else {
            emptyList()
        }
        val controllers = tracked.ifEmpty { getActiveControllers(context) }
        if (controllers.isEmpty()) return null
        val candidates = controllers.map { controller ->
            HorizonMediaTelemetryEngine.ControllerCandidate(
                state = controller.playbackState?.state,
                hasMetadata = controller.metadata != null,
                hasPlaybackState = controller.playbackState != null
            )
        }
        val idx = HorizonMediaTelemetryEngine.selectPrimaryControllerIndex(candidates)
        return if (idx in controllers.indices) controllers[idx] else controllers.firstOrNull()
    }

    private fun buildTrackAnchor(
        context: Context,
        controller: MediaController,
        nowElapsedMs: Long,
        includeIconColor: Boolean
    ): HorizonMediaTelemetryEngine.MediaTrackAnchor {
        val metadata = controller.metadata
        val playbackState = controller.playbackState

        val rawTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val rawArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_AUTHOR)
            ?: ""
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""

        val title = HorizonMediaTelemetryEngine.cleanMetadataLabel(rawTitle)
        val artist = HorizonMediaTelemetryEngine.cleanMetadataLabel(rawArtist)
        val rawDuration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val rawPosition = playbackState?.position ?: 0L
        val playbackStateCode = playbackState?.state
        val isPlaying = playbackStateCode == PlaybackState.STATE_PLAYING
        val playbackSpeed = playbackState?.playbackSpeed ?: 1.0f
        val lastUpdateTime = playbackState?.lastPositionUpdateTime ?: 0L
        val controllerKey = "${controller.packageName}|${controller.sessionToken.hashCode()}"
        val observedAtElapsedMs = HorizonMediaTelemetryEngine.resolveFallbackObservedElapsedMs(
            controllerKey = controllerKey,
            state = playbackStateCode,
            rawPositionMs = rawPosition,
            rawLastUpdateElapsedMs = lastUpdateTime,
            nowElapsedMs = nowElapsedMs
        )

        val artBitmap = try {
            metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.description?.iconBitmap
        } catch (_: Exception) {
            null
        }

        val artKey = if (artBitmap != null) {
            "${controller.packageName}|$title|$artist|$album|$rawDuration|${artBitmap.width}x${artBitmap.height}"
        } else null
        val coverArtColor = if (artBitmap != null && artKey != null) {
            if (artKey == cachedArtKey && cachedArtColor != null) {
                cachedArtColor
            } else {
                AppIconColorExtractor.extractBitmapColor(artBitmap).also { extracted ->
                    cachedArtKey = artKey
                    cachedArtColor = extracted
                }
            }
        } else {
            null
        }

        val iconColor = if (includeIconColor) {
            AppIconColorExtractor.extractColor(context, controller.packageName, 0)
        } else {
            null
        }

        val prev = HorizonMediaTelemetryEngine.currentAnchor
        val stateChanged = prev == null ||
            prev.packageName != controller.packageName ||
            prev.title != title ||
            prev.artist != artist ||
            prev.album != album ||
            prev.isPlaying != isPlaying ||
            prev.basePositionMs != rawPosition
        val stateUpdatedWallMs = if (stateChanged) System.currentTimeMillis() else prev!!.stateUpdatedWallMs

        return HorizonMediaTelemetryEngine.MediaTrackAnchor(
            title = title,
            artist = artist,
            album = album,
            packageName = controller.packageName,
            isPlaying = isPlaying,
            basePositionMs = rawPosition,
            durationMs = rawDuration,
            playbackSpeed = playbackSpeed,
            lastPositionUpdateElapsedMs = lastUpdateTime,
            observedAtElapsedMs = observedAtElapsedMs,
            stateUpdatedWallMs = stateUpdatedWallMs,
            iconColor = iconColor,
            coverArtColor = coverArtColor
        )
    }

    fun refreshTelemetry(context: Context) {
        val appCtx = context.applicationContext ?: context
        try {
            val nowElapsedMs = SystemClock.elapsedRealtime()
            lastRefreshElapsedMs = nowElapsedMs
            val controller = getPrimaryController(appCtx)
            if (controller != null) {
                val anchor = buildTrackAnchor(appCtx, controller, nowElapsedMs, includeIconColor = true)
                HorizonMediaTelemetryEngine.updateAnchor(anchor)
                val livePositionMs = anchor.computeLivePositionMs(nowElapsedMs)
                val normalizedDurationMs = anchor.computeNormalizedDurationMs(nowElapsedMs)
                val sig = "${anchor.packageName}|${anchor.title}|${anchor.artist}|${anchor.isPlaying}|$normalizedDurationMs|${anchor.coverArtColor}"
                val posDelta = kotlin.math.abs(livePositionMs - lastSnapshotPositionMs)
                if (sig != lastSnapshotSignature || posDelta >= 900L) {
                    lastSnapshotSignature = sig
                    lastSnapshotPositionMs = livePositionMs
                    LightspeedNotificationListener.updateMediaTelemetrySnapshot(
                        telemetry = LightspeedNotificationListener.MediaTelemetry(
                            title = anchor.title,
                            artist = anchor.artist,
                            isPlaying = anchor.isPlaying,
                            positionMs = livePositionMs,
                            durationMs = normalizedDurationMs,
                            packageName = anchor.packageName,
                            iconColor = anchor.iconColor,
                            coverArtColor = anchor.coverArtColor,
                            album = anchor.album,
                            basePositionMs = anchor.basePositionMs,
                            rawDurationMs = anchor.durationMs,
                            playbackSpeed = anchor.playbackSpeed,
                            lastPositionUpdateElapsedMs = anchor.lastPositionUpdateElapsedMs,
                            observedAtElapsedMs = anchor.observedAtElapsedMs,
                            stateUpdatedWallMs = anchor.stateUpdatedWallMs
                        ),
                        hasSnapshot = true
                    )
                }
            } else {
                HorizonMediaTelemetryEngine.updateAnchor(null)
                if (lastSnapshotSignature != "__IDLE__") {
                    lastSnapshotSignature = "__IDLE__"
                    lastSnapshotPositionMs = -1L
                    LightspeedNotificationListener.updateMediaTelemetrySnapshot(
                        telemetry = LightspeedNotificationListener.MediaTelemetry(
                            title = "",
                            artist = "",
                            isPlaying = false,
                            positionMs = cachedEstimatedPositionMs,
                            durationMs = 0L,
                            packageName = null
                        ),
                        hasSnapshot = true
                    )
                }
            }
        } catch (e: Exception) {
            logSwallowed(TAG, "refreshTelemetry", e)
        }
    }

    fun getActiveTrackInfo(context: Context): MediaTrackInfo {
        val controller = getPrimaryController(context)
        if (controller != null) {
            val nowElapsedMs = SystemClock.elapsedRealtime()
            val anchor = buildTrackAnchor(context, controller, nowElapsedMs, includeIconColor = false)
            val livePos = anchor.computeLivePositionMs(nowElapsedMs)
            val normDur = anchor.computeNormalizedDurationMs(nowElapsedMs)
            return MediaTrackInfo(
                title = anchor.title,
                artist = anchor.artist,
                album = anchor.album,
                positionMs = livePos,
                durationMs = normDur,
                isPlaying = anchor.isPlaying,
                packageName = anchor.packageName,
                coverArtColor = anchor.coverArtColor
            )
        }

        return MediaTrackInfo(
            title = "",
            artist = "",
            album = "",
            positionMs = cachedEstimatedPositionMs,
            durationMs = 0L,
            isPlaying = false,
            packageName = null,
            coverArtColor = null
        )
    }

    fun playPause(context: Context) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
            if (isPlaying) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
        } else {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
    }

    fun next(context: Context) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            controller.transportControls.skipToNext()
        } else {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    fun previous(context: Context) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            controller.transportControls.skipToPrevious()
        } else {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    fun skipForward(context: Context, seconds: Int? = null) {
        val skipSec = seconds ?: LightspeedPreferences.getMediaSkipSeconds(context.defaultPrefs(), forward = true)
        scrubRelative(context, skipSec * 1000L)
    }

    fun skipBackward(context: Context, seconds: Int? = null) {
        val skipSec = seconds ?: LightspeedPreferences.getMediaSkipSeconds(context.defaultPrefs(), forward = false)
        scrubRelative(context, -(skipSec * 1000L))
    }

    fun seekTo(context: Context, positionMs: Long) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            val duration = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
            try {
                controller.transportControls.seekTo(target)
                cachedEstimatedPositionMs = target
                return
            } catch (e: Exception) {
                Log.w(TAG, "seekTo failed on controller", e)
            }
        }

        cachedEstimatedPositionMs = positionMs.coerceAtLeast(0L)
    }

    fun scrubRelative(context: Context, deltaMs: Long) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            val curPos = controller.playbackState?.position ?: cachedEstimatedPositionMs
            val duration = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val maxPos = if (duration > 0L) duration else Long.MAX_VALUE
            val target = (curPos + deltaMs).coerceIn(0L, maxPos)
            try {
                controller.transportControls.seekTo(target)
                cachedEstimatedPositionMs = target
                return
            } catch (e: Exception) {
                Log.w(TAG, "scrubRelative seekTo failed", e)
            }
        }

        // Fallback: Continuous simulated fast-forward / rewind pulses
        if (deltaMs > 0) {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        } else if (deltaMs < 0) {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_REWIND)
        }
    }

    fun stop(context: Context) {
        val controller = getPrimaryController(context)
        if (controller != null) {
            controller.transportControls.stop()
        } else {
            sendMediaKeyEvent(context, KeyEvent.KEYCODE_MEDIA_STOP)
        }
    }

    fun showScrubber(context: Context) {
        LightspeedAccessibilityService.instance?.showMediaScrubber()
    }

    fun stepHardwareScrubber(context: Context, isForward: Boolean, steps: Int = if (isForward) 1 else -1) {
        val prefs = context.defaultPrefs()
        val stepSec = prefs.getInt(LightspeedPreferences.KEY_MEDIA_SCRUB_STEP_SEC, 5).coerceIn(2, 60)
        val accelEnabled = prefs.getBoolean(LightspeedPreferences.KEY_MEDIA_SCRUB_ACCEL_ENABLED, true)
        val effectiveSteps = if (steps != 0) steps else (if (isForward) 1 else -1)
        val absSteps = kotlin.math.abs(effectiveSteps)
        val accelRate = if (accelEnabled && absSteps > 1) {
            1f + (absSteps - 1) * 0.45f
        } else {
            1f
        }
        val deltaMs = (effectiveSteps * stepSec * 1000f * accelRate).toLong()
        scrubRelative(context, deltaMs)
        val svc = LightspeedAccessibilityService.instance
        if (svc?.mediaScrubberOverlayView != null) {
            svc.updateMediaScrubberProgress()
        }
    }

    fun sendMediaKeyEvent(context: Context, keyCode: Int) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            audioManager?.dispatchMediaKeyEvent(down)
            audioManager?.dispatchMediaKeyEvent(up)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch media key event $keyCode", e)
        }
    }
}
