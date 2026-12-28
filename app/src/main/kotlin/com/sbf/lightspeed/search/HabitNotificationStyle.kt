package com.sbf.lightspeed.search

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color as AndroidColor
import androidx.annotation.DrawableRes
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Per-habit/ritual customizable notification small icons, accent colors, Android 8+ channel
 * alert behaviors, and circadian wake-anchor date key computation for Rituals mode.
 */
enum class HabitNotifIcon(
    val wire: String,
    @DrawableRes val drawableRes: Int,
    val labelRes: Int
) {
    BELL("bell", R.drawable.ic_notif_bell, R.string.notif_icon_bell),
    SPARKLE("sparkle", R.drawable.ic_beacon_sparkle, R.string.notif_icon_sparkle),
    SUN("sun", R.drawable.ic_notif_sun, R.string.notif_icon_sun),
    MOON("moon", R.drawable.ic_notif_moon, R.string.notif_icon_moon),
    WATER("water", R.drawable.ic_notif_water, R.string.notif_icon_water),
    HEART("heart", R.drawable.ic_notif_heart, R.string.notif_icon_heart),
    BOLT("bolt", R.drawable.ic_notif_bolt, R.string.notif_icon_bolt),
    BOOK("book", R.drawable.ic_notif_book, R.string.notif_icon_book),
    CHECK("check", R.drawable.ic_notif_check, R.string.notif_icon_check);

    companion object {
        fun fromWire(raw: String?): HabitNotifIcon =
            entries.firstOrNull { it.wire == raw } ?: BELL
    }
}

enum class HabitNotifAccent(
    val wire: String,
    val r: Int,
    val g: Int,
    val b: Int
) {
    DEFAULT("default", 0, 0, 0),
    CYAN("cyan", 34, 211, 238),
    EMERALD("emerald", 52, 211, 153),
    AMBER("amber", 251, 191, 36),
    CORAL("coral", 251, 113, 133),
    VIOLET("violet", 167, 139, 250),
    SKY("sky", 96, 165, 250);

    fun toArgbOrNull(): Int? = if (this == DEFAULT) null else AndroidColor.rgb(r, g, b)

    companion object {
        fun fromWire(raw: String?): HabitNotifAccent =
            entries.firstOrNull { it.wire == raw } ?: DEFAULT
    }
}

enum class HabitNotifBehavior(
    val wire: String,
    val channelId: String,
    val labelRes: Int
) {
    DEFAULT("default", "search_hub_reminders", R.string.notif_behavior_default),
    HEADS_UP("heads_up", "search_hub_reminders_urgent", R.string.notif_behavior_heads_up),
    VIBRATE_ONLY("vibrate", "search_hub_reminders_vibrate", R.string.notif_behavior_vibrate),
    SILENT("silent", "search_hub_reminders_silent", R.string.notif_behavior_silent);

    companion object {
        fun fromWire(raw: String?): HabitNotifBehavior =
            entries.firstOrNull { it.wire == raw } ?: DEFAULT
    }
}

object HabitNotificationChannels {
    fun ensureChannel(nm: NotificationManager, behavior: HabitNotifBehavior): String {
        val channel = when (behavior) {
            HabitNotifBehavior.DEFAULT -> NotificationChannel(
                behavior.channelId,
                lsString(R.string.search_task_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            HabitNotifBehavior.HEADS_UP -> NotificationChannel(
                behavior.channelId,
                lsString(R.string.notif_channel_heads_up),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableVibration(true)
            }
            HabitNotifBehavior.VIBRATE_ONLY -> NotificationChannel(
                behavior.channelId,
                lsString(R.string.notif_channel_vibrate),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                setSound(null, null)
                enableVibration(true)
            }
            HabitNotifBehavior.SILENT -> NotificationChannel(
                behavior.channelId,
                lsString(R.string.notif_channel_silent),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
        }
        nm.createNotificationChannel(channel)
        return behavior.channelId
    }
}

/**
 * Pure-JVM circadian/wake-up day boundary resolver for Rituals mode.
 *
 * When [ritualsMode] is enabled with a [wakeMinutesFromMidnight] > 0 (e.g. 360 = 06:00),
 * times before the wake anchor belong to the previous ritual day so late-night completions
 * and delayed notifications always stamp the intended ritual date via `EXTRA_TARGET_DATE`.
 */
object RitualCircadianClock {
    const val DEFAULT_WAKE_MINUTES = 360 // 06:00
    const val MAX_WAKE_MINUTES = 1439 // 23:59

    fun isRitualsMode(context: Context): Boolean =
        context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_SEARCH_HABITS_RITUALS_MODE, false)

    fun getWakeMinutes(context: Context): Int =
        context.defaultPrefs().getInt(LightspeedPreferences.KEY_SEARCH_RITUAL_WAKE_MINUTES, DEFAULT_WAKE_MINUTES)
            .coerceIn(0, MAX_WAKE_MINUTES)

    fun resolveDateKey(
        instantMs: Long,
        ritualsMode: Boolean,
        wakeMinutesFromMidnight: Int,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        if (instantMs <= 0L) return LocalDate.now(zoneId).toString()
        val zdt = Instant.ofEpochMilli(instantMs).atZone(zoneId)
        val clampedWake = wakeMinutesFromMidnight.coerceIn(0, MAX_WAKE_MINUTES)
        val adjusted = if (ritualsMode && clampedWake > 0) {
            zdt.minusMinutes(clampedWake.toLong())
        } else {
            zdt
        }
        return adjusted.toLocalDate().toString()
    }

    fun formatWakeTime(minutesFromMidnight: Int): String {
        val clamped = minutesFromMidnight.coerceIn(0, MAX_WAKE_MINUTES)
        val h = clamped / 60
        val m = clamped % 60
        return String.format(java.util.Locale.US, "%02d:%02d", h, m)
    }

    fun stepWakeMinutes(currentMinutes: Int, deltaMinutes: Int): Int {
        val total = 1440
        val normalized = ((currentMinutes + deltaMinutes) % total + total) % total
        return normalized.coerceIn(0, MAX_WAKE_MINUTES)
    }
}
