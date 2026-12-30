package com.sbf.lightspeed.search

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedNotificationListener
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.chrono.HijrahDate
import java.time.chrono.JapaneseDate
import java.time.chrono.ThaiBuddhistDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoField
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * 3-Tier Offline Weather & Date Engine (zero INTERNET permission):
 * - Tier 1: `nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER` broadcasts
 *   (Breezy Weather, Tiny Weather Forecast Germany, QuickWeather, Chronus, Lineage) +
 *   Breezy Weather `ContentProvider` (`org.breezyweather(.debug).provider.weather`) when installed.
 * - Tier 2: Active weather notification parser when [LightspeedNotificationListener] is bound.
 * - Tier 3: Live Local Date + Hijri Date + Solar/Lunar Sky phase.
 */
object SearchWeatherEngine {
    private const val PREF_FILE = "search_hub_weather"
    private const val KEY_TEMP = "temp"
    private const val KEY_COND = "cond"
    private const val KEY_CITY = "city"
    private const val KEY_CLOUDY = "cloudy"
    private const val KEY_TIER = "tier"
    private const val KEY_PROVIDER = "provider"
    private const val KEY_TS = "ts"
    private const val KEY_DETAILS_JSON = "details_json"
    private const val BROADCAST_TTL_MS = 6L * 60L * 60L * 1000L

    private const val ACTION_GADGETBRIDGE_WEATHER = "nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER"
    private const val ACTION_BREEZY_UPDATE = "org.breezyweather.ACTION_UPDATE_NOTIFIER"
    private const val ACTION_BREEZY_DEBUG_UPDATE = "org.breezyweather.debug.ACTION_UPDATE_NOTIFIER"

    private val WEATHER_ACTIONS = listOf(
        ACTION_GADGETBRIDGE_WEATHER,
        ACTION_BREEZY_UPDATE,
        ACTION_BREEZY_DEBUG_UPDATE,
        "org.breezyweather.ACTION_GENERIC_WEATHER",
        "lineageos.weather.ACTION_GENERIC_WEATHER",
        "cyanogenmod.weather.ACTION_GENERIC_WEATHER",
        "com.dvtonder.chronus.ACTION_GENERIC_WEATHER"
    )

    private val BREEZY_PACKAGES = listOf("org.breezyweather", "org.breezyweather.debug")

    internal val WEATHER_PKG_HINTS = listOf(
        "weather", "breezy", "chronus", "overdrop", "geometric",
        "daemonapp", "googlequicksearchbox", "accuweather", "windy", "weawow", "tomorrow", "forecast"
    )
    internal val CLOUDY_WORDS = listOf(
        "cloud", "rain", "overcast", "storm", "thunder", "drizzle",
        "shower", "snow", "fog", "mist", "sleet", "hail",
        "nubl", "lluv", "chuva", "غائم", "مطر"
    )
    internal val TEMP_REGEX = Regex("""(-?\d{1,3})\s*°\s*([CFcf])?""")
    internal val LEAD_TEMP_REGEX = Regex("""^\s*(-?\d{1,3})\s*°""")

    private val registered = AtomicBoolean(false)
    internal val liveTickState = mutableIntStateOf(0)

    enum class WeatherTier {
        TIER1_GADGETBRIDGE,
        TIER1_BREEZY_PROVIDER,
        TIER2_NOTIFICATION,
        TIER3_OFFLINE
    }

    data class HourlyForecastEntry(
        val timeLabel: String,
        val tempLabel: String,
        val precipProbPct: Int? = null,
        val isCloudy: Boolean = false
    )

    data class DailyForecastEntry(
        val dayLabel: String,
        val hiLabel: String,
        val loLabel: String,
        val precipProbPct: Int? = null,
        val isCloudy: Boolean = false
    )

    data class WeatherDetails(
        val feelsLikeLabel: String? = null,
        val hiLabel: String? = null,
        val loLabel: String? = null,
        val humidityPct: Int? = null,
        val windLabel: String? = null,
        val precipProbPct: Int? = null,
        val uvIndexLabel: String? = null,
        val pressureLabel: String? = null,
        val dewPointLabel: String? = null,
        val visibilityLabel: String? = null,
        val aqiLabel: String? = null,
        val hourly: List<HourlyForecastEntry> = emptyList(),
        val daily: List<DailyForecastEntry> = emptyList()
    )

    data class WeatherReading(
        val tempLabel: String,
        val condition: String,
        val location: String,
        val isCloudy: Boolean,
        val tier: WeatherTier,
        val providerName: String,
        val timestampMs: Long,
        val details: WeatherDetails? = null
    )

    data class BreezyDiagnostics(
        val installedPackage: String?,
        val hasReadPermission: Boolean
    )

    data class WeatherSnapshot(
        val tempLabel: String?,
        val subtitle: String,
        val isNight: Boolean,
        val isTwilight: Boolean,
        val isCloudy: Boolean,
        val date: LocalDate,
        val hijriLabel: String,
        val tier: WeatherTier = WeatherTier.TIER3_OFFLINE,
        val providerLabel: String? = null,
        val details: WeatherDetails? = null
    )

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val ctx = context ?: return
            val act = intent?.action
            if (act == ACTION_BREEZY_UPDATE || act == ACTION_BREEZY_DEBUG_UPDATE) {
                if (refreshFromBreezyProviderSync(ctx)) {
                    liveTickState.intValue++
                }
                return
            }
            val extras = intent?.extras ?: return
            val preferF = isPreferFahrenheit(ctx)
            val reading = parseBroadcastExtras(extras, preferF) ?: return
            persistReading(ctx, reading)
            liveTickState.intValue++
        }
    }

    fun register(context: Context) {
        if (!registered.compareAndSet(false, true)) return
        try {
            val filter = IntentFilter().apply { WEATHER_ACTIONS.forEach { addAction(it) } }
            ContextCompat.registerReceiver(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        } catch (e: Exception) {
            registered.set(false)
            logSwallowed("SearchWeatherEngine", "register", e)
        }
    }

    private fun isPreferFahrenheit(context: Context): Boolean = try {
        context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_VITALS_TEMP_UNIT_FAHRENHEIT, false)
    } catch (_: Throwable) {
        false
    }

    private fun persistReading(context: Context, reading: WeatherReading) {
        val editor = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_TEMP, reading.tempLabel)
            .putString(KEY_COND, reading.condition)
            .putString(KEY_CITY, reading.location)
            .putBoolean(KEY_CLOUDY, reading.isCloudy)
            .putString(KEY_TIER, reading.tier.name)
            .putString(KEY_PROVIDER, reading.providerName)
            .putLong(KEY_TS, reading.timestampMs)
        val detailsJson = reading.details?.let { serializeDetails(it) }
        if (detailsJson != null) editor.putString(KEY_DETAILS_JSON, detailsJson) else editor.remove(KEY_DETAILS_JSON)
        editor.apply()
    }

    internal fun serializeDetails(d: WeatherDetails): String = SearchWeatherParsers.serializeDetails(d)
    internal fun deserializeDetails(raw: String?): WeatherDetails? = SearchWeatherParsers.deserializeDetails(raw)
    private fun parseBroadcastExtras(extras: android.os.Bundle, preferFahrenheit: Boolean): WeatherReading? =
        SearchWeatherParsers.parseBroadcastExtras(extras, preferFahrenheit)
    internal fun gunzipToUtf8(bytes: ByteArray): String? = SearchWeatherParsers.gunzipToUtf8(bytes)
    internal fun isCloudyCondition(condition: String, owmCode: Int? = null, weatherCode: String? = null): Boolean =
        SearchWeatherParsers.isCloudyCondition(condition, owmCode, weatherCode)
    internal fun parseGadgetbridgeJson(jsonStr: String, preferFahrenheit: Boolean, nowMs: Long = System.currentTimeMillis()): WeatherReading? =
        SearchWeatherParsers.parseGadgetbridgeJson(jsonStr, preferFahrenheit, nowMs)
    internal fun parseBreezyProviderJson(jsonStr: String, locationLabel: String, preferFahrenheit: Boolean, nowMs: Long = System.currentTimeMillis()): WeatherReading? =
        SearchWeatherParsers.parseBreezyProviderJson(jsonStr, locationLabel, preferFahrenheit, nowMs)
    internal fun extractNotificationWeather(pkg: String, appLabel: String, title: String, text: String, subText: String, bigText: String): WeatherReading? =
        SearchWeatherParsers.extractNotificationWeather(pkg, appLabel, title, text, subText, bigText)

    internal fun skyPhaseResForHour(hour: Int): Int = when {
        hour < 6 -> R.string.search_sky_night
        hour < 12 -> R.string.search_sky_morning
        hour < 17 -> R.string.search_sky_afternoon
        hour < 20 -> R.string.search_sky_evening
        else -> R.string.search_sky_night
    }

    fun getBreezyDiagnostics(context: Context): BreezyDiagnostics {
        val pm = context.packageManager
        for (pkg in BREEZY_PACKAGES) {
            val installed = try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            } catch (_: Throwable) {
                false
            }
            if (installed) {
                val perm = "$pkg.READ_PROVIDER"
                val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                return BreezyDiagnostics(installedPackage = pkg, hasReadPermission = granted)
            }
        }
        return BreezyDiagnostics(installedPackage = null, hasReadPermission = false)
    }

    fun refreshFromBreezyProviderSync(context: Context): Boolean {
        val diag = getBreezyDiagnostics(context)
        val pkg = diag.installedPackage ?: return false
        if (!diag.hasReadPermission) return false
        val resolver = context.contentResolver
        val authority = "$pkg.provider.weather"
        val locUri = Uri.parse("content://$authority/locations?limit=5")
        var pickedId: String? = null
        var pickedCity = ""
        try {
            resolver.query(locUri, null, null, null, null)?.use { cursor ->
                val iId = cursor.getColumnIndex("id")
                val iCur = cursor.getColumnIndex("is_current_position")
                val iCity = cursor.getColumnIndex("city")
                val iCustom = cursor.getColumnIndex("custom_name")
                val iDistrict = cursor.getColumnIndex("district")
                if (iId < 0) return false
                while (cursor.moveToNext()) {
                    val id = cursor.getString(iId) ?: continue
                    val isCur = iCur >= 0 && cursor.getInt(iCur) > 0
                    val custom = if (iCustom >= 0) cursor.getString(iCustom).orEmpty().trim() else ""
                    val city = if (iCity >= 0) cursor.getString(iCity).orEmpty().trim() else ""
                    val district = if (iDistrict >= 0) cursor.getString(iDistrict).orEmpty().trim() else ""
                    val label = custom.ifBlank { city.ifBlank { district } }
                    if (pickedId == null || isCur) {
                        pickedId = id
                        pickedCity = label
                        if (isCur) break
                    }
                }
            }
        } catch (_: SecurityException) {
            return false
        } catch (e: Throwable) {
            logSwallowed("SearchWeatherEngine", "breezy.locations", e)
            return false
        }
        val targetId = pickedId ?: return false
        val weatherUri = Uri.parse("content://$authority/weather")
            .buildUpon()
            .appendQueryParameter("withDaily", "true")
            .appendQueryParameter("withHourly", "true")
            .appendQueryParameter("withMinutely", "false")
            .appendQueryParameter("withAlerts", "false")
            .appendQueryParameter("withNormals", "false")
            .build()
        return try {
            resolver.query(weatherUri, null, "id=$targetId", null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return false
                val iWeather = cursor.getColumnIndex("weather")
                if (iWeather < 0) return false
                val blob = cursor.getBlob(iWeather) ?: return false
                val jsonStr = gunzipToUtf8(blob) ?: return false
                val reading = parseBreezyProviderJson(jsonStr, pickedCity, isPreferFahrenheit(context)) ?: return false
                persistReading(context, reading)
                true
            } ?: false
        } catch (_: SecurityException) {
            false
        } catch (e: Throwable) {
            logSwallowed("SearchWeatherEngine", "breezy.weather", e)
            false
        }
    }

    fun resolve(context: Context): WeatherSnapshot {
        register(context)
        val nowDate = LocalDate.now()
        val hour = LocalTime.now().hour
        val isNight = hour < 6 || hour >= 20
        val isTwilight = hour in 6..7 || hour in 18..19
        val secCalPref = context.defaultPrefs()
            .getString(LightspeedPreferences.KEY_SEARCH_SECONDARY_CALENDAR, "off")
            ?: "off"
        val hijri = formatSecondaryCalendar(nowDate, secCalPref)

        // Tier 1: Cached Gadgetbridge broadcast or Breezy Weather ContentProvider
        val prefs = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_TS, 0L)
        if (System.currentTimeMillis() - ts in 0..BROADCAST_TTL_MS) {
            val t = prefs.getString(KEY_TEMP, null)
            if (!t.isNullOrBlank()) {
                val c = prefs.getString(KEY_COND, "").orEmpty()
                val city = prefs.getString(KEY_CITY, "").orEmpty()
                val sub = listOf(c, city).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { hijri }
                val tier = runCatching { WeatherTier.valueOf(prefs.getString(KEY_TIER, "") ?: "") }
                    .getOrDefault(WeatherTier.TIER1_GADGETBRIDGE)
                val prov = prefs.getString(KEY_PROVIDER, null)?.takeIf { it.isNotBlank() }
                val cloudy = if (prefs.contains(KEY_CLOUDY)) prefs.getBoolean(KEY_CLOUDY, false) else isCloudyCondition(c)
                val details = deserializeDetails(prefs.getString(KEY_DETAILS_JSON, null))
                return WeatherSnapshot(t, sub, isNight, isTwilight, cloudy, nowDate, hijri, tier, prov, details)
            }
        }

        // Tier 2: Optional active weather notification (when listener is already connected)
        readNotificationWeather(context)?.let { reading ->
            return WeatherSnapshot(
                tempLabel = reading.tempLabel,
                subtitle = reading.condition.ifBlank { hijri },
                isNight = isNight,
                isTwilight = isTwilight,
                isCloudy = reading.isCloudy,
                date = nowDate,
                hijriLabel = hijri,
                tier = WeatherTier.TIER2_NOTIFICATION,
                providerLabel = reading.providerName
            )
        }

        // Tier 3: Live Local + optional Secondary Calendar + Solar/Lunar Sky phase
        return WeatherSnapshot(
            tempLabel = null,
            subtitle = listOf(lsString(skyPhaseResForHour(hour)), hijri)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            isNight = isNight,
            isTwilight = isTwilight,
            isCloudy = false,
            date = nowDate,
            hijriLabel = hijri,
            tier = WeatherTier.TIER3_OFFLINE,
            providerLabel = null
        )
    }

    private fun readNotificationWeather(context: Context): WeatherReading? {
        return try {
            val selfPkg = context.packageName
            val list = LightspeedNotificationListener.instance?.activeNotifications ?: return null
            val pm = context.packageManager
            for (sbn in list) {
                val pkg = sbn.packageName?.lowercase().orEmpty()
                if (pkg == selfPkg.lowercase() || pkg == "android" || pkg == "com.android.systemui") continue
                val extras = sbn.notification?.extras ?: continue
                val title = extras.getCharSequence("android.title")?.toString().orEmpty()
                val text = extras.getCharSequence("android.text")?.toString().orEmpty()
                val subText = extras.getCharSequence("android.subText")?.toString().orEmpty()
                val bigText = extras.getCharSequence("android.bigText")?.toString().orEmpty()
                val appLabel = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
                } catch (_: Throwable) {
                    sbn.packageName.orEmpty()
                }
                extractNotificationWeather(pkg, appLabel, title, text, subText, bigText)?.let { return it }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    enum class SecondaryCalendarSystem(val prefValue: String, val icuType: String, val labelRes: Int) {
        OFF("off", "", R.string.search_sec_cal_off),
        ISLAMIC("islamic", "islamic-umalqura", R.string.search_sec_cal_islamic),
        HEBREW("hebrew", "hebrew", R.string.search_sec_cal_hebrew),
        CHINESE("chinese", "chinese", R.string.search_sec_cal_chinese),
        COPTIC("coptic", "coptic", R.string.search_sec_cal_coptic),
        BUDDHIST("buddhist", "buddhist", R.string.search_sec_cal_buddhist),
        PERSIAN("persian", "persian", R.string.search_sec_cal_persian),
        INDIAN("indian", "indian", R.string.search_sec_cal_indian),
        JAPANESE("japanese", "japanese", R.string.search_sec_cal_japanese);

        companion object {
            fun fromPref(value: String?): SecondaryCalendarSystem =
                entries.firstOrNull { it.prefValue == value } ?: OFF
        }
    }

    fun formatSecondaryCalendar(
        date: LocalDate,
        prefValue: String,
        locale: Locale = Locale.getDefault()
    ): String {
        val sys = SecondaryCalendarSystem.fromPref(prefValue)
        if (sys == SecondaryCalendarSystem.OFF) return ""
        return try {
            val baseTag = locale.toLanguageTag().substringBefore("-u-")
            val calLocale = android.icu.util.ULocale.forLanguageTag("$baseTag-u-ca-${sys.icuType}")
            val cal = android.icu.util.Calendar.getInstance(calLocale)
            cal.clear()
            cal.set(date.year, date.monthValue - 1, date.dayOfMonth, 12, 0, 0)
            val fmt = android.icu.text.DateFormat.getDateInstance(
                android.icu.text.DateFormat.MEDIUM,
                calLocale
            )
            fmt.calendar = cal
            fmt.format(cal.time)
        } catch (_: Throwable) {
            // Pure-JVM fallback for unit tests where android.icu.* is unmocked
            try {
                when (sys) {
                    SecondaryCalendarSystem.ISLAMIC -> {
                        val h = HijrahDate.from(date)
                        val day = h.get(ChronoField.DAY_OF_MONTH)
                        val month = DateTimeFormatter.ofPattern("MMM", locale).format(h)
                        "$day $month ${h.get(ChronoField.YEAR)} AH"
                    }
                    SecondaryCalendarSystem.JAPANESE -> {
                        val j = JapaneseDate.from(date)
                        DateTimeFormatter.ofPattern("G y MMM d", locale).format(j)
                    }
                    SecondaryCalendarSystem.BUDDHIST -> {
                        val b = ThaiBuddhistDate.from(date)
                        DateTimeFormatter.ofPattern("d MMM y", locale).format(b)
                    }
                    else -> "${sys.icuType}:${date.atStartOfDay(ZoneId.systemDefault()).toLocalDate()}"
                }
            } catch (_: Throwable) {
                ""
            }
        }
    }

    fun formatTierLabel(snap: WeatherSnapshot): String = when (snap.tier) {
        WeatherTier.TIER1_BREEZY_PROVIDER -> lsString(R.string.search_weather_tier_1_fmt, lsString(R.string.search_weather_provider_breezy))
        WeatherTier.TIER1_GADGETBRIDGE -> {
            val src = snap.providerLabel?.takeIf { it.isNotBlank() } ?: lsString(R.string.search_weather_provider_gadgetbridge)
            lsString(R.string.search_weather_tier_1_fmt, src)
        }
        WeatherTier.TIER2_NOTIFICATION -> {
            val src = snap.providerLabel?.takeIf { it.isNotBlank() } ?: lsString(R.string.search_weather_provider_notif)
            lsString(R.string.search_weather_tier_2_fmt, src)
        }
        WeatherTier.TIER3_OFFLINE -> lsString(R.string.search_weather_tier_3)
    }

    fun iconFor(snap: WeatherSnapshot): ImageVector = when {
        snap.isNight -> Icons.Default.NightsStay
        snap.isCloudy -> Icons.Default.Cloud
        snap.isTwilight -> Icons.Default.WbTwilight
        else -> Icons.Default.WbSunny
    }
}
