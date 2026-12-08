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

    private val WEATHER_PKG_HINTS = listOf(
        "weather", "breezy", "chronus", "overdrop", "geometric",
        "daemonapp", "googlequicksearchbox", "accuweather", "windy", "weawow", "tomorrow", "forecast"
    )
    private val CLOUDY_WORDS = listOf(
        "cloud", "rain", "overcast", "storm", "thunder", "drizzle",
        "shower", "snow", "fog", "mist", "sleet", "hail",
        "nubl", "lluv", "chuva", "غائم", "مطر"
    )
    private val TEMP_REGEX = Regex("""(-?\d{1,3})\s*°\s*([CFcf])?""")
    private val LEAD_TEMP_REGEX = Regex("""^\s*(-?\d{1,3})\s*°""")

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

    internal fun serializeDetails(d: WeatherDetails): String {
        val obj = org.json.JSONObject()
        d.feelsLikeLabel?.let { obj.put("feelsLike", it) }
        d.hiLabel?.let { obj.put("hi", it) }
        d.loLabel?.let { obj.put("lo", it) }
        d.humidityPct?.let { obj.put("humidity", it) }
        d.windLabel?.let { obj.put("wind", it) }
        d.precipProbPct?.let { obj.put("precip", it) }
        d.uvIndexLabel?.let { obj.put("uv", it) }
        d.pressureLabel?.let { obj.put("pressure", it) }
        d.dewPointLabel?.let { obj.put("dewPoint", it) }
        d.visibilityLabel?.let { obj.put("visibility", it) }
        d.aqiLabel?.let { obj.put("aqi", it) }
        if (d.hourly.isNotEmpty()) {
            val arr = org.json.JSONArray()
            d.hourly.forEach { h ->
                arr.put(org.json.JSONObject().apply {
                    put("t", h.timeLabel)
                    put("v", h.tempLabel)
                    h.precipProbPct?.let { put("p", it) }
                    put("c", h.isCloudy)
                })
            }
            obj.put("hourly", arr)
        }
        if (d.daily.isNotEmpty()) {
            val arr = org.json.JSONArray()
            d.daily.forEach { day ->
                arr.put(org.json.JSONObject().apply {
                    put("d", day.dayLabel)
                    put("hi", day.hiLabel)
                    put("lo", day.loLabel)
                    day.precipProbPct?.let { put("p", it) }
                    put("c", day.isCloudy)
                })
            }
            obj.put("daily", arr)
        }
        return obj.toString()
    }

    internal fun deserializeDetails(raw: String?): WeatherDetails? {
        if (raw.isNullOrBlank()) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            val m = MiniJson.parse(raw) as? Map<String, Any?> ?: return null
            val hourly = (m["hourly"] as? List<*>)?.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val hm = item as? Map<String, Any?> ?: return@mapNotNull null
                val t = hm["t"] as? String ?: return@mapNotNull null
                val v = hm["v"] as? String ?: return@mapNotNull null
                HourlyForecastEntry(
                    timeLabel = t,
                    tempLabel = v,
                    precipProbPct = (hm["p"] as? Number)?.toInt(),
                    isCloudy = hm["c"] as? Boolean ?: false
                )
            }.orEmpty()
            val daily = (m["daily"] as? List<*>)?.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val dm = item as? Map<String, Any?> ?: return@mapNotNull null
                val d = dm["d"] as? String ?: return@mapNotNull null
                val hi = dm["hi"] as? String ?: return@mapNotNull null
                val lo = dm["lo"] as? String ?: return@mapNotNull null
                DailyForecastEntry(
                    dayLabel = d,
                    hiLabel = hi,
                    loLabel = lo,
                    precipProbPct = (dm["p"] as? Number)?.toInt(),
                    isCloudy = dm["c"] as? Boolean ?: false
                )
            }.orEmpty()
            WeatherDetails(
                feelsLikeLabel = m["feelsLike"] as? String,
                hiLabel = m["hi"] as? String,
                loLabel = m["lo"] as? String,
                humidityPct = (m["humidity"] as? Number)?.toInt(),
                windLabel = m["wind"] as? String,
                precipProbPct = (m["precip"] as? Number)?.toInt(),
                uvIndexLabel = m["uv"] as? String,
                pressureLabel = m["pressure"] as? String,
                dewPointLabel = m["dewPoint"] as? String,
                visibilityLabel = m["visibility"] as? String,
                aqiLabel = m["aqi"] as? String,
                hourly = hourly,
                daily = daily
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseBroadcastExtras(extras: android.os.Bundle, preferFahrenheit: Boolean): WeatherReading? {
        extras.getString("WeatherJson")?.takeIf { it.isNotBlank() }?.let { raw ->
            parseGadgetbridgeJson(raw, preferFahrenheit)?.let { return it }
        }
        extras.getByteArray("WeatherGz")?.takeIf { it.isNotEmpty() }?.let { bytes ->
            gunzipToUtf8(bytes)?.let { raw ->
                parseGadgetbridgeJson(raw, preferFahrenheit)?.let { return it }
            }
        }
        val rawTemp: Double? = when {
            extras.containsKey("currentTemp") -> (extras.get("currentTemp") as? Number)?.toDouble()
            extras.containsKey("temperature") -> when (val v = extras.get("temperature")) {
                is Number -> v.toDouble()
                is String -> v.trim().removeSuffix("°").removeSuffix("C").removeSuffix("F").trim().toDoubleOrNull()
                else -> null
            }
            extras.containsKey("temp") -> extras.getString("temp")?.trim()
                ?.removeSuffix("°")?.removeSuffix("C")?.removeSuffix("F")?.trim()?.toDoubleOrNull()
            else -> null
        }
        if (rawTemp == null || rawTemp.isNaN()) return null
        val tempLabel = formatTemperatureLabel(rawTemp, unitHint = null, preferFahrenheit = preferFahrenheit)
        val cond = extras.getString("currentCondition")?.trim()
            ?: extras.getString("condition")?.trim()
            ?: extras.getString("weather_condition")?.trim()
            ?: ""
        val city = extras.getString("location")?.trim()
            ?: extras.getString("city")?.trim()
            ?: ""
        val code = if (extras.containsKey("currentConditionCode")) extras.getInt("currentConditionCode", -1).takeIf { it >= 0 } else null
        return WeatherReading(
            tempLabel = tempLabel,
            condition = cond,
            location = city,
            isCloudy = isCloudyCondition(cond, owmCode = code),
            tier = WeatherTier.TIER1_GADGETBRIDGE,
            providerName = "",
            timestampMs = System.currentTimeMillis()
        )
    }

    internal fun parseFlexibleDateMs(raw: Any?): Long? = when (raw) {
        is Number -> {
            val v = raw.toLong()
            if (v <= 0L) null else if (v < 10_000_000_000L) v * 1000L else v
        }
        is String -> {
            val s = raw.trim()
            if (s.isEmpty()) null
            else s.toLongOrNull()?.let { v -> if (v < 10_000_000_000L) v * 1000L else v }
                ?: runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.ZonedDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching {
                    java.time.LocalDateTime.parse(s).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                }.getOrNull()
                ?: runCatching {
                    LocalDate.parse(s).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                }.getOrNull()
        }
        else -> null
    }

    private fun formatUvLabel(uv: Double): String =
        if (uv % 1.0 == 0.0) uv.toInt().toString() else String.format(Locale.US, "%.1f", uv)

    private fun formatVisibilityLabel(vis: Double, unitHint: String?): String {
        val unit = unitHint?.trim()?.lowercase().orEmpty()
        return when {
            unit == "km" -> "${vis.roundToInt()} km"
            unit == "mi" -> "${vis.roundToInt()} mi"
            unit == "m" || vis >= 1000.0 -> "${(vis / 1000.0).roundToInt()} km"
            else -> "${vis.roundToInt()} m"
        }
    }

    internal fun gunzipToUtf8(bytes: ByteArray): String? = try {
        GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Throwable) {
        null
    }

    internal fun formatTemperatureLabel(
        rawValue: Double,
        unitHint: String?,
        preferFahrenheit: Boolean,
        preserveHintUnit: Boolean = false
    ): String {
        val hint = unitHint?.trim()?.lowercase()
        val displayValue = when (hint) {
            "c" -> if (!preserveHintUnit && preferFahrenheit) rawValue * 9.0 / 5.0 + 32.0 else rawValue
            "f" -> if (!preserveHintUnit && !preferFahrenheit) (rawValue - 32.0) * 5.0 / 9.0 else rawValue
            "k" -> {
                val c = rawValue - 273.15
                if (preferFahrenheit) c * 9.0 / 5.0 + 32.0 else c
            }
            else -> if (rawValue >= 170.0) {
                // Gadgetbridge WeatherSpec encodes temperatures in Kelvin (e.g. 295 K = 22°C).
                val c = rawValue - 273.15
                if (preferFahrenheit) c * 9.0 / 5.0 + 32.0 else c
            } else {
                rawValue
            }
        }
        return "${displayValue.roundToInt()}°"
    }

    internal fun isCloudyCondition(condition: String, owmCode: Int? = null, weatherCode: String? = null): Boolean {
        if (owmCode != null) {
            if (owmCode in 200..799 || owmCode in 802..804) return true
            if (owmCode == 800 || owmCode == 801) return false
        }
        val codeUpper = weatherCode?.trim()?.uppercase().orEmpty()
        if (codeUpper.isNotEmpty()) {
            if (codeUpper == "CLEAR") return false
            if (codeUpper in setOf("PARTLY_CLOUDY", "CLOUDY", "RAIN", "SNOW", "FOG", "HAZE", "SLEET", "HAIL", "THUNDER", "THUNDERSTORM", "WIND")) {
                return true
            }
        }
        return CLOUDY_WORDS.any { condition.contains(it, ignoreCase = true) }
    }

    internal fun parseGadgetbridgeJson(
        jsonStr: String,
        preferFahrenheit: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): WeatherReading? {
        return try {
            val parsed = MiniJson.parse(jsonStr)
            val obj: Map<String, Any?> = when (parsed) {
                is List<*> -> {
                    val items = parsed.filterIsInstance<Map<String, Any?>>()
                    if (items.isEmpty()) return null
                    items.firstOrNull { (it["isCurrentLocation"] as? Number)?.toInt() == 1 } ?: items.first()
                }
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    parsed as Map<String, Any?>
                }
                else -> return null
            }
            val rawTemp = (obj["currentTemp"] as? Number)?.toDouble()
                ?: (obj["temperature"] as? Number)?.toDouble()
                ?: (obj["temp"] as? Number)?.toDouble()
                ?: return null
            if (rawTemp.isNaN() || rawTemp < -100.0 || rawTemp > 360.0) return null
            val cond = ((obj["currentCondition"] as? String) ?: (obj["condition"] as? String) ?: "").trim()
            val loc = ((obj["location"] as? String) ?: (obj["city"] as? String) ?: "").trim()
            val owmCode = (obj["currentConditionCode"] as? Number)?.toInt()?.takeIf { it >= 0 }
            val rawTs = (obj["timestamp"] as? Number)?.toLong() ?: 0L
            val tsMs = when {
                rawTs <= 0L -> nowMs
                rawTs < 10_000_000_000L -> rawTs * 1000L
                else -> rawTs
            }
            val feelsLike = (obj["feelsLikeTemp"] as? Number)?.toDouble()
                ?.takeIf { !it.isNaN() && it > -100.0 && it < 360.0 }
                ?.let { formatTemperatureLabel(it, null, preferFahrenheit) }
            val hi = (obj["todayMaxTemp"] as? Number)?.toDouble()
                ?.takeIf { !it.isNaN() && it > -100.0 && it < 360.0 }
                ?.let { formatTemperatureLabel(it, null, preferFahrenheit) }
            val lo = (obj["todayMinTemp"] as? Number)?.toDouble()
                ?.takeIf { !it.isNaN() && it > -100.0 && it < 360.0 }
                ?.let { formatTemperatureLabel(it, null, preferFahrenheit) }
            val humidity = (obj["humidity"] as? Number)?.toInt()?.takeIf { it in 0..100 }
            val windSpeed = (obj["windSpeed"] as? Number)?.toDouble()?.takeIf { !it.isNaN() && it >= 0.0 }
            val windLabel = windSpeed?.let { "${it.roundToInt()} km/h" }
            val precip = (obj["precipProbability"] as? Number)?.toInt()?.takeIf { it in 0..100 }
            val uvLabel = ((obj["uvIndex"] as? Number) ?: (obj["uv"] as? Number))?.toDouble()
                ?.takeIf { !it.isNaN() && it >= 0.0 }
                ?.let { formatUvLabel(it) }
            val pressureLabel = (obj["pressure"] as? Number)?.toDouble()
                ?.takeIf { !it.isNaN() && it > 0.0 }
                ?.let { "${it.roundToInt()} hPa" }
            val dewPointLabel = ((obj["dewPoint"] as? Number) ?: (obj["dewPointTemp"] as? Number))?.toDouble()
                ?.takeIf { !it.isNaN() && it > -100.0 && it < 360.0 }
                ?.let { formatTemperatureLabel(it, null, preferFahrenheit) }
            val visibilityLabel = (obj["visibility"] as? Number)?.toDouble()
                ?.takeIf { !it.isNaN() && it >= 0.0 }
                ?.let { formatVisibilityLabel(it, unitHint = null) }
            val aqiLabel = ((obj["aqi"] as? Number) ?: (obj["airQuality"] as? Number))?.toInt()
                ?.takeIf { it >= 0 }
                ?.toString()
            val zone = java.time.ZoneId.systemDefault()
            val hourFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
            val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
            val hourly = (obj["hourly"] as? List<*>)?.take(8)?.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val hm = item as? Map<String, Any?> ?: return@mapNotNull null
                val ht = (hm["temp"] as? Number)?.toDouble() ?: return@mapNotNull null
                val hMs = parseFlexibleDateMs(hm["timestamp"] ?: hm["date"]) ?: return@mapNotNull null
                val hLabel = java.time.Instant.ofEpochMilli(hMs).atZone(zone).toLocalTime().format(hourFmt)
                val hCode = (hm["conditionCode"] as? Number)?.toInt()
                HourlyForecastEntry(
                    timeLabel = hLabel,
                    tempLabel = formatTemperatureLabel(ht, null, preferFahrenheit),
                    precipProbPct = (hm["precipProbability"] as? Number)?.toInt()?.takeIf { it in 0..100 },
                    isCloudy = isCloudyCondition("", owmCode = hCode)
                )
            }.orEmpty()
            val baseDate = java.time.Instant.ofEpochMilli(tsMs).atZone(zone).toLocalDate()
            val daily = (obj["forecasts"] as? List<*>)?.take(5)?.mapIndexedNotNull { idx, item ->
                @Suppress("UNCHECKED_CAST")
                val dm = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
                val dHi = (dm["maxTemp"] as? Number)?.toDouble() ?: return@mapIndexedNotNull null
                val dLo = (dm["minTemp"] as? Number)?.toDouble() ?: return@mapIndexedNotNull null
                val dCode = (dm["conditionCode"] as? Number)?.toInt()
                val explicitDateMs = parseFlexibleDateMs(dm["date"] ?: dm["timestamp"])
                val dLabel = if (explicitDateMs != null) {
                    java.time.Instant.ofEpochMilli(explicitDateMs).atZone(zone).toLocalDate().format(dayFmt)
                } else {
                    baseDate.plusDays((idx + 1).toLong()).format(dayFmt)
                }
                DailyForecastEntry(
                    dayLabel = dLabel,
                    hiLabel = formatTemperatureLabel(dHi, null, preferFahrenheit),
                    loLabel = formatTemperatureLabel(dLo, null, preferFahrenheit),
                    precipProbPct = (dm["precipProbability"] as? Number)?.toInt()?.takeIf { it in 0..100 },
                    isCloudy = isCloudyCondition("", owmCode = dCode)
                )
            }.orEmpty()
            val details = WeatherDetails(
                feelsLikeLabel = feelsLike,
                hiLabel = hi,
                loLabel = lo,
                humidityPct = humidity,
                windLabel = windLabel,
                precipProbPct = precip,
                uvIndexLabel = uvLabel,
                pressureLabel = pressureLabel,
                dewPointLabel = dewPointLabel,
                visibilityLabel = visibilityLabel,
                aqiLabel = aqiLabel,
                hourly = hourly,
                daily = daily
            ).takeIf {
                it.feelsLikeLabel != null || it.hiLabel != null || it.loLabel != null ||
                    it.humidityPct != null || it.windLabel != null || it.precipProbPct != null ||
                    it.uvIndexLabel != null || it.pressureLabel != null || it.dewPointLabel != null ||
                    it.visibilityLabel != null || it.aqiLabel != null ||
                    it.hourly.isNotEmpty() || it.daily.isNotEmpty()
            }
            WeatherReading(
                tempLabel = formatTemperatureLabel(rawTemp, unitHint = null, preferFahrenheit = preferFahrenheit),
                condition = cond,
                location = loc,
                isCloudy = isCloudyCondition(cond, owmCode = owmCode),
                tier = WeatherTier.TIER1_GADGETBRIDGE,
                providerName = "",
                timestampMs = tsMs,
                details = details
            )
        } catch (_: Throwable) {
            null
        }
    }

    internal fun parseBreezyProviderJson(
        jsonStr: String,
        locationLabel: String,
        preferFahrenheit: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): WeatherReading? {
        return try {
            @Suppress("UNCHECKED_CAST")
            val root = MiniJson.parse(jsonStr) as? Map<String, Any?> ?: return null
            @Suppress("UNCHECKED_CAST")
            val current = root["current"] as? Map<String, Any?> ?: return null
            @Suppress("UNCHECKED_CAST")
            val tempOuter = current["temperature"] as? Map<String, Any?> ?: return null
            @Suppress("UNCHECKED_CAST")
            val tempUnitObj = tempOuter["temperature"] as? Map<String, Any?> ?: return null
            val rawVal = (tempUnitObj["value"] as? Number)?.toDouble() ?: return null
            if (rawVal.isNaN()) return null
            val unit = (tempUnitObj["unit"] as? String)?.takeIf { it.isNotBlank() }
            val tempLabel = formatTemperatureLabel(
                rawValue = rawVal,
                unitHint = unit,
                preferFahrenheit = preferFahrenheit,
                preserveHintUnit = (unit == "c" || unit == "f")
            )
            val cond = (current["weatherText"] as? String).orEmpty().trim()
            val code = (current["weatherCode"] as? String).orEmpty().trim()
            val refreshTime = (root["refreshTime"] as? Number)?.toLong()?.takeIf { it > 0L } ?: nowMs

            fun readBreezyTempObj(parent: Map<String, Any?>?, key: String): String? {
                @Suppress("UNCHECKED_CAST")
                val obj = parent?.get(key) as? Map<String, Any?> ?: return null
                val v = (obj["value"] as? Number)?.toDouble()?.takeIf { !it.isNaN() } ?: return null
                val u = (obj["unit"] as? String)?.takeIf { it.isNotBlank() }
                return formatTemperatureLabel(v, u, preferFahrenheit, preserveHintUnit = (u == "c" || u == "f"))
            }

            val feelsLike = readBreezyTempObj(tempOuter, "feelsLikeTemperature")
                ?: readBreezyTempObj(tempOuter, "realFeelTemperature")
                ?: readBreezyTempObj(tempOuter, "apparentTemperature")
            val humidity = (current["relativeHumidity"] as? Number)?.toDouble()?.roundToInt()?.takeIf { it in 0..100 }
            @Suppress("UNCHECKED_CAST")
            val windObj = current["wind"] as? Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            val windSpeedObj = windObj?.get("speed") as? Map<String, Any?>
            val windLabel = (windSpeedObj?.get("value") as? Number)?.toDouble()?.takeIf { !it.isNaN() && it >= 0.0 }?.let { spd ->
                val wu = (windSpeedObj["unit"] as? String)?.takeIf { it.isNotBlank() } ?: "km/h"
                "${spd.roundToInt()} $wu"
            }
            @Suppress("UNCHECKED_CAST")
            val uvObj = current["uV"] as? Map<String, Any?>
            val uvRaw = (uvObj?.get("index") as? Number)?.toDouble()
                ?: (current["uV"] as? Number)?.toDouble()
                ?: (current["uvIndex"] as? Number)?.toDouble()
            val uvLabel = uvRaw?.takeIf { !it.isNaN() && it >= 0.0 }?.let { formatUvLabel(it) }
            @Suppress("UNCHECKED_CAST")
            val pressureObj = current["pressure"] as? Map<String, Any?>
            val pressureRaw = (pressureObj?.get("value") as? Number)?.toDouble()
                ?: (current["pressure"] as? Number)?.toDouble()
            val pressureUnit = (pressureObj?.get("unit") as? String)?.takeIf { it.isNotBlank() } ?: "hPa"
            val pressureLabel = pressureRaw?.takeIf { !it.isNaN() && it > 0.0 }?.let { "${it.roundToInt()} $pressureUnit" }
            val dewPointLabel = readBreezyTempObj(current, "dewPoint")
                ?: (current["dewPoint"] as? Number)?.toDouble()
                    ?.takeIf { !it.isNaN() && it > -100.0 && it < 360.0 }
                    ?.let { formatTemperatureLabel(it, null, preferFahrenheit) }
            @Suppress("UNCHECKED_CAST")
            val visObj = current["visibility"] as? Map<String, Any?>
            val visRaw = (visObj?.get("value") as? Number)?.toDouble()
                ?: (current["visibility"] as? Number)?.toDouble()
            val visUnit = (visObj?.get("unit") as? String)?.takeIf { it.isNotBlank() }
            val visibilityLabel = visRaw?.takeIf { !it.isNaN() && it >= 0.0 }?.let { formatVisibilityLabel(it, visUnit) }
            @Suppress("UNCHECKED_CAST")
            val aqiObj = current["airQuality"] as? Map<String, Any?>
            val aqiVal = (aqiObj?.get("index") as? Number)?.toInt()
                ?: (aqiObj?.get("aqi") as? Number)?.toInt()
                ?: (current["aqi"] as? Number)?.toInt()
                ?: (current["airQuality"] as? Number)?.toInt()
            val aqiLabel = aqiVal?.takeIf { it >= 0 }?.toString()

            val zone = java.time.ZoneId.systemDefault()
            val hourFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
            val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())

            val dailyList = (root["dailyForecast"] as? List<*>)?.take(6)?.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val dm = item as? Map<String, Any?> ?: return@mapNotNull null
                val dateMs = parseFlexibleDateMs(dm["date"] ?: dm["timestamp"]) ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val dayHalf = dm["day"] as? Map<String, Any?>
                @Suppress("UNCHECKED_CAST")
                val nightHalf = dm["night"] as? Map<String, Any?>
                @Suppress("UNCHECKED_CAST")
                val hiStr = readBreezyTempObj(dayHalf?.get("temperature") as? Map<String, Any?>, "temperature") ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val loStr = readBreezyTempObj(nightHalf?.get("temperature") as? Map<String, Any?>, "temperature") ?: hiStr
                @Suppress("UNCHECKED_CAST")
                val precipObj = dayHalf?.get("precipitationProbability") as? Map<String, Any?>
                val pPct = (precipObj?.get("total") as? Number)?.toDouble()?.roundToInt()?.takeIf { it in 0..100 }
                val dCode = (dayHalf?.get("weatherCode") as? String).orEmpty()
                val dLabel = java.time.Instant.ofEpochMilli(dateMs).atZone(zone).toLocalDate().format(dayFmt)
                DailyForecastEntry(
                    dayLabel = dLabel,
                    hiLabel = hiStr,
                    loLabel = loStr,
                    precipProbPct = pPct,
                    isCloudy = isCloudyCondition("", weatherCode = dCode)
                )
            }.orEmpty()

            val hourlyList = (root["hourlyForecast"] as? List<*>)?.take(8)?.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val hm = item as? Map<String, Any?> ?: return@mapNotNull null
                val dateMs = parseFlexibleDateMs(hm["date"] ?: hm["timestamp"]) ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val tStr = readBreezyTempObj(hm["temperature"] as? Map<String, Any?>, "temperature") ?: return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val pObj = hm["precipitationProbability"] as? Map<String, Any?>
                val pPct = (pObj?.get("total") as? Number)?.toDouble()?.roundToInt()?.takeIf { it in 0..100 }
                val hCode = (hm["weatherCode"] as? String).orEmpty()
                val hLabel = java.time.Instant.ofEpochMilli(dateMs).atZone(zone).toLocalTime().format(hourFmt)
                HourlyForecastEntry(
                    timeLabel = hLabel,
                    tempLabel = tStr,
                    precipProbPct = pPct,
                    isCloudy = isCloudyCondition("", weatherCode = hCode)
                )
            }.orEmpty()

            val todayDaily = dailyList.firstOrNull()
            val precip = hourlyList.firstOrNull()?.precipProbPct ?: todayDaily?.precipProbPct
            val details = WeatherDetails(
                feelsLikeLabel = feelsLike,
                hiLabel = todayDaily?.hiLabel,
                loLabel = todayDaily?.loLabel,
                humidityPct = humidity,
                windLabel = windLabel,
                precipProbPct = precip,
                uvIndexLabel = uvLabel,
                pressureLabel = pressureLabel,
                dewPointLabel = dewPointLabel,
                visibilityLabel = visibilityLabel,
                aqiLabel = aqiLabel,
                hourly = hourlyList,
                daily = dailyList
            ).takeIf {
                it.feelsLikeLabel != null || it.hiLabel != null || it.loLabel != null ||
                    it.humidityPct != null || it.windLabel != null || it.precipProbPct != null ||
                    it.uvIndexLabel != null || it.pressureLabel != null || it.dewPointLabel != null ||
                    it.visibilityLabel != null || it.aqiLabel != null ||
                    it.hourly.isNotEmpty() || it.daily.isNotEmpty()
            }
            WeatherReading(
                tempLabel = tempLabel,
                condition = cond,
                location = locationLabel,
                isCloudy = isCloudyCondition(cond, weatherCode = code),
                tier = WeatherTier.TIER1_BREEZY_PROVIDER,
                providerName = "org.breezyweather",
                timestampMs = refreshTime,
                details = details
            )
        } catch (_: Throwable) {
            null
        }
    }

    internal fun extractNotificationWeather(
        pkg: String,
        appLabel: String,
        title: String,
        text: String,
        subText: String,
        bigText: String
    ): WeatherReading? {
        val pkgLow = pkg.lowercase()
        val combined = listOf(title, subText, text, bigText).filter { it.isNotBlank() }.joinToString(" ")
        val m = TEMP_REGEX.find(combined) ?: return null
        val hasExplicitUnit = m.groupValues.getOrNull(2)?.isNotBlank() == true
        val looksWeather = WEATHER_PKG_HINTS.any { pkgLow.contains(it) } ||
            hasExplicitUnit ||
            LEAD_TEMP_REGEX.containsMatchIn(title)
        if (!looksWeather) return null
        val unit = m.groupValues.getOrNull(2)?.uppercase().orEmpty()
        val temp = "${m.groupValues[1]}°$unit"
        val cond = listOf(subText, text)
            .firstOrNull { it.isNotBlank() }
            ?.lineSequence()?.firstOrNull()?.take(28)?.trim().orEmpty()
        return WeatherReading(
            tempLabel = temp,
            condition = cond,
            location = "",
            isCloudy = isCloudyCondition(cond),
            tier = WeatherTier.TIER2_NOTIFICATION,
            providerName = appLabel.ifBlank { pkg },
            timestampMs = System.currentTimeMillis()
        )
    }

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
