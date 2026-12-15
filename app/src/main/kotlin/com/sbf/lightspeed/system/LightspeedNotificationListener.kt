package com.sbf.lightspeed.system

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Lightweight NotificationListenerService for querying active MediaSession, MediaController,
 * and intercepting live download/progress notifications for Status Bar & Notch HUD Telemetry.
 */
class LightspeedNotificationListener : NotificationListenerService() {

    data class DownloadTelemetry(
        val key: String,
        val title: String,
        val progress: Int,
        val max: Int,
        val progressFraction: Float,
        val isIndeterminate: Boolean,
        val packageName: String,
        val iconColor: Int? = null,
        val lastUpdated: Long = System.currentTimeMillis()
    )

    data class MediaTelemetry(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val packageName: String?,
        val iconColor: Int? = null,
        val coverArtColor: Int? = null,
        val album: String = "",
        val basePositionMs: Long = positionMs,
        val rawDurationMs: Long = durationMs,
        val playbackSpeed: Float = 1.0f,
        val lastPositionUpdateElapsedMs: Long = 0L,
        val observedAtElapsedMs: Long = 0L,
        val stateUpdatedWallMs: Long = System.currentTimeMillis()
    ) {
        fun toAnchor(): HorizonMediaTelemetryEngine.MediaTrackAnchor = HorizonMediaTelemetryEngine.MediaTrackAnchor(
            title = title,
            artist = artist,
            album = album,
            packageName = packageName,
            isPlaying = isPlaying,
            basePositionMs = basePositionMs,
            durationMs = rawDurationMs,
            playbackSpeed = playbackSpeed,
            lastPositionUpdateElapsedMs = lastPositionUpdateElapsedMs,
            observedAtElapsedMs = observedAtElapsedMs,
            stateUpdatedWallMs = stateUpdatedWallMs,
            iconColor = iconColor,
            coverArtColor = coverArtColor
        )
    }

    data class RecentAlertEntry(
        val kind: String, // "NOTIF" or "TOAST"
        val packageName: String,
        val summary: String,
        val timestampMs: Long = System.currentTimeMillis(),
        val firstTimestampMs: Long = timestampMs,
        val count: Int = 1,
        val fullText: String = summary,
        val links: List<String> = emptyList(),
        val alertId: String = AlertsHistoryStore.buildAlertId(kind, packageName, summary)
    )

    companion object {
        private const val TAG = "LightspeedNotif"

        var instance: LightspeedNotificationListener? = null
            private set

        val activeDownloads = ConcurrentHashMap<String, DownloadTelemetry>()
        val recentAlerts get() = AlertsHistoryStore.recentAlerts
        @Volatile
        var activeMediaTelemetry: MediaTelemetry? = null
            private set

        @Volatile
        var hasMediaTelemetrySnapshot: Boolean = false
            private set

        @Volatile
        private var lastRebindAttemptElapsedMs: Long = 0L

        fun updateMediaTelemetrySnapshot(telemetry: MediaTelemetry?, hasSnapshot: Boolean = true) {
            activeMediaTelemetry = telemetry
            hasMediaTelemetrySnapshot = hasSnapshot
            notifyTelemetryChanged()
        }

        fun requestRebindIfNeeded(context: Context, force: Boolean = false) {
            if (instance != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            if (!LightspeedMediaManager.isNotificationListenerPermissionGranted(context)) return
            val now = SystemClock.elapsedRealtime()
            if (!force && lastRebindAttemptElapsedMs > 0L && (now - lastRebindAttemptElapsedMs) < 60_000L) {
                return
            }
            lastRebindAttemptElapsedMs = now
            try {
                requestRebind(getComponentName(context))
            } catch (e: Exception) {
                logSwallowed(TAG, "requestRebindIfNeeded", e)
            }
        }

        fun ensureAlertsLoaded(context: Context) {
            AlertsHistoryStore.ensureAlertsLoaded(context)
        }

        fun recordAlert(
            kind: String,
            packageName: String,
            summary: String,
            context: Context? = null,
            fullText: String? = null,
            contentIntent: android.app.PendingIntent? = null
        ) {
            AlertsHistoryStore.recordAlert(kind, packageName, summary, context, fullText, contentIntent)
        }

        fun recordNotificationFromAccessibility(
            pkg: String,
            notification: Notification,
            context: Context
        ) {
            if (pkg.isBlank() || pkg == context.packageName) return
            if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
            val extras = notification.extras
            val isMediaNotification = notification.category == Notification.CATEGORY_TRANSPORT ||
                extras?.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true ||
                extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
            if (isMediaNotification) return
            val extracted = AlertsHistoryStore.extractNotificationContent(notification) ?: return
            AlertsHistoryStore.recordAlert(
                kind = "NOTIF",
                packageName = pkg,
                summary = extracted.summary,
                context = context,
                fullText = extracted.fullText,
                contentIntent = notification.contentIntent
            )
        }

        fun flushAlertsSync(context: Context) {
            AlertsHistoryStore.flushSync(context)
        }

        fun getAlertsInWindow(context: Context, windowMs: Long): List<RecentAlertEntry> =
            AlertsHistoryStore.getAlertsInWindow(context, windowMs)

        private val telemetryListeners = CopyOnWriteArraySet<() -> Unit>()

        fun registerTelemetryListener(listener: () -> Unit) {
            telemetryListeners.add(listener)
        }

        fun unregisterTelemetryListener(listener: () -> Unit) {
            telemetryListeners.remove(listener)
        }

        fun notifyTelemetryChanged() {
            for (listener in telemetryListeners) {
                try {
                    listener.invoke()
                } catch (e: Exception) {
                    Log.e(TAG, "Error invoking telemetry listener", e)
                }
            }
        }

        @Deprecated("Use registerTelemetryListener/unregisterTelemetryListener instead")
        var onTelemetryChanged: (() -> Unit)? = null
            set(value) {
                field = value
                if (value != null) registerTelemetryListener(value)
            }

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context, LightspeedNotificationListener::class.java)
        }

        fun getPrimaryDownload(): DownloadTelemetry? {
            return activeDownloads.values.maxByOrNull { it.lastUpdated }
        }

        fun getActiveDownloadsList(): List<DownloadTelemetry> {
            return activeDownloads.values.sortedByDescending { it.lastUpdated }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        LightspeedMediaManager.onNotificationListenerConnected()
        scanExistingNotifications()
        LightspeedMediaManager.ensureSessionMonitorRegistered(this)
        LightspeedMediaManager.refreshTelemetry(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        AlertsHistoryStore.flushSync(this)
        if (instance === this) {
            instance = null
        }
        activeDownloads.clear()
        LightspeedMediaManager.onNotificationListenerDisconnected()
        notifyTelemetryChanged()
    }

    fun refreshMediaTelemetry() {
        LightspeedMediaManager.refreshTelemetry(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val notif = sbn.notification ?: return
        val extras = notif.extras ?: return

        // Exclude media playback notifications from active downloads
        val isMediaNotification = notif.category == Notification.CATEGORY_TRANSPORT ||
            extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (isMediaNotification) {
            refreshMediaTelemetry()
            return
        }

        if (!sbn.isOngoing && sbn.packageName != packageName) {
            val extracted = AlertsHistoryStore.extractNotificationContent(notif)
            if (extracted != null) {
                recordAlert(
                    kind = "NOTIF",
                    packageName = sbn.packageName,
                    summary = extracted.summary,
                    context = this,
                    fullText = extracted.fullText,
                    contentIntent = notif.contentIntent
                )
            }
        }

        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1)
        val progress = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)

        if (max > 0 || indeterminate) {
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
                ?: sbn.packageName
            val fraction = if (max > 0) (progress.toFloat() / max.toFloat()).coerceIn(0f, 1f) else -1f
            val iconColor = AppIconColorExtractor.extractColor(this, sbn.packageName, notif.color)

            val telemetry = DownloadTelemetry(
                key = sbn.key,
                title = title,
                progress = progress,
                max = max,
                progressFraction = fraction,
                isIndeterminate = indeterminate,
                packageName = sbn.packageName,
                iconColor = iconColor
            )
            activeDownloads[sbn.key] = telemetry
            notifyTelemetryChanged()
        } else if (activeDownloads.containsKey(sbn.key)) {
            // If progress completed/removed
            activeDownloads.remove(sbn.key)
            notifyTelemetryChanged()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (activeDownloads.remove(sbn.key) != null) {
            notifyTelemetryChanged()
        }
    }

    private fun scanExistingNotifications() {
        try {
            val activeNotifs = activeNotifications ?: return
            activeDownloads.clear()
            for (sbn in activeNotifs) {
                onNotificationPosted(sbn)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed scanning active notifications", e)
        }
    }

    override fun onDestroy() {
        AlertsHistoryStore.flushSync(this)
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        LightspeedMediaManager.onNotificationListenerDisconnected()
    }
}

/**
 * High-performance, memory-cached color extraction engine for notification and app icons.
 * Samples vibrant dominant colors for the Horizon Rail and dynamic HUD telemetry.
 */
object AppIconColorExtractor {

    private val colorCache = ConcurrentHashMap<String, Int>()

    fun extractBitmapColor(bitmap: Bitmap): Int {
        val sample = if (maxOf(bitmap.width, bitmap.height) > 96) {
            val scale = 96f / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        val w = sample.width
        val h = sample.height
        var dominantColor = Color.parseColor("#00E5FF")
        var maxVibrancy = -1f
        val hsv = FloatArray(3)

        val stepX = (w / 6).coerceAtLeast(1)
        val stepY = (h / 6).coerceAtLeast(1)

        for (x in stepX until w - stepX step stepX) {
            for (y in stepY until h - stepY step stepY) {
                val pixel = sample.getPixel(x, y)
                if (Color.alpha(pixel) > 180) {
                    Color.colorToHSV(pixel, hsv)
                    val saturation = hsv[1]
                    val value = hsv[2]
                    val vibrancy = saturation * 0.7f + value * 0.3f
                    if (vibrancy > maxVibrancy && value > 0.25f) {
                        maxVibrancy = vibrancy
                        dominantColor = pixel
                    }
                }
            }
        }
        if (sample !== bitmap && !sample.isRecycled) {
            sample.recycle()
        }
        return dominantColor
    }

    fun extractColor(context: Context, packageName: String?, explicitNotifColor: Int = 0): Int {
        if (explicitNotifColor != 0 && explicitNotifColor != Color.TRANSPARENT) {
            val alpha = Color.alpha(explicitNotifColor)
            if (alpha > 50) {
                return explicitNotifColor
            }
        }

        if (packageName.isNullOrBlank()) {
            return Color.parseColor("#00E5FF")
        }

        colorCache[packageName]?.let { return it }

        return try {
            val pm = context.packageManager
            val drawable = pm.getApplicationIcon(packageName)
            val bitmap = when (drawable) {
                is BitmapDrawable -> drawable.bitmap
                else -> {
                    val w = drawable.intrinsicWidth.coerceIn(32, 128)
                    val h = drawable.intrinsicHeight.coerceIn(32, 128)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    bmp
                }
            }

            val dominantColor = extractBitmapColor(bitmap)
            colorCache[packageName] = dominantColor
            dominantColor
        } catch (_: Exception) {
            Color.parseColor("#00E5FF")
        }
    }

    fun clearCache() {
        colorCache.clear()
    }
}

