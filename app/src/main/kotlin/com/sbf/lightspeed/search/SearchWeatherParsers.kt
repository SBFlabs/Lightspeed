package com.sbf.lightspeed.search

import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * Pure stateless Gadgetbridge, Breezy Weather ContentProvider, and active-notification
 * forecast parsers & detail serializers for [SearchWeatherEngine] (zero shared mutable state).
 */
internal object SearchWeatherParsers {

    fun serializeDetails(d: SearchWeatherEngine.WeatherDetails): String {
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

    fun deserializeDetails(raw: String?): SearchWeatherEngine.WeatherDetails? {
    if (raw.isNullOrBlank()) return null
    return try {
        @Suppress("UNCHECKED_CAST")
        val m = MiniJson.parse(raw) as? Map<String, Any?> ?: return null
        val hourly = (m["hourly"] as? List<*>)?.mapNotNull { item ->
            @Suppress("UNCHECKED_CAST")
            val hm = item as? Map<String, Any?> ?: return@mapNotNull null
            val t = hm["t"] as? String ?: return@mapNotNull null
            val v = hm["v"] as? String ?: return@mapNotNull null
            SearchWeatherEngine.HourlyForecastEntry(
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
            SearchWeatherEngine.DailyForecastEntry(
                dayLabel = d,
                hiLabel = hi,
                loLabel = lo,
                precipProbPct = (dm["p"] as? Number)?.toInt(),
                isCloudy = dm["c"] as? Boolean ?: false
            )
        }.orEmpty()
        SearchWeatherEngine.WeatherDetails(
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

    fun parseBroadcastExtras(
        extras: android.os.Bundle,
        preferFahrenheit: Boolean
    ): SearchWeatherEngine.WeatherReading? {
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
    return SearchWeatherEngine.WeatherReading(
        tempLabel = tempLabel,
        condition = cond,
        location = city,
        isCloudy = isCloudyCondition(cond, owmCode = code),
        tier = SearchWeatherEngine.WeatherTier.TIER1_GADGETBRIDGE,
        providerName = "",
        timestampMs = System.currentTimeMillis()
    )
}

    fun parseFlexibleDateMs(raw: Any?): Long? = when (raw) {
    is Number -> {
        val v = raw.toLong()
        if (v <= 0L) null else if (v < 10_000_000_000L) v * 1000L else v
    }
    is String -> {
        val s = raw.trim()
        if (s.isEmpty()) null
        else s.toLongOrNull()?.let { v -> if (v < 10_000_000_000L) v * 1000L else v }
            ?: runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            ?: runCatching {
                LocalDate.parse(s).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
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

    fun gunzipToUtf8(bytes: ByteArray): String? = try {
    GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
} catch (_: Throwable) {
    null
}

    fun formatTemperatureLabel(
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
            val c = rawValue - 273.15
            if (preferFahrenheit) c * 9.0 / 5.0 + 32.0 else c
        } else {
            rawValue
        }
    }
    return "${displayValue.roundToInt()}°"
}

    fun isCloudyCondition(
        condition: String,
        owmCode: Int? = null,
        weatherCode: String? = null
    ): Boolean {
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
        return SearchWeatherEngine.CLOUDY_WORDS.any { condition.contains(it, ignoreCase = true) }
    }

    fun parseGadgetbridgeJson(
    jsonStr: String,
    preferFahrenheit: Boolean,
    nowMs: Long = System.currentTimeMillis()
): SearchWeatherEngine.WeatherReading? {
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
        val zone = ZoneId.systemDefault()
        val hourFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
        val hourly = (obj["hourly"] as? List<*>)?.take(8)?.mapNotNull { item ->
            @Suppress("UNCHECKED_CAST")
            val hm = item as? Map<String, Any?> ?: return@mapNotNull null
            val ht = (hm["temp"] as? Number)?.toDouble() ?: return@mapNotNull null
            val hMs = parseFlexibleDateMs(hm["timestamp"] ?: hm["date"]) ?: return@mapNotNull null
            val hLabel = Instant.ofEpochMilli(hMs).atZone(zone).toLocalTime().format(hourFmt)
            val hCode = (hm["conditionCode"] as? Number)?.toInt()
            SearchWeatherEngine.HourlyForecastEntry(
                timeLabel = hLabel,
                tempLabel = formatTemperatureLabel(ht, null, preferFahrenheit),
                precipProbPct = (hm["precipProbability"] as? Number)?.toInt()?.takeIf { it in 0..100 },
                isCloudy = isCloudyCondition("", owmCode = hCode)
            )
        }.orEmpty()
        val baseDate = Instant.ofEpochMilli(tsMs).atZone(zone).toLocalDate()
        val daily = (obj["forecasts"] as? List<*>)?.take(5)?.mapIndexedNotNull { idx, item ->
            @Suppress("UNCHECKED_CAST")
            val dm = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
            val dHi = (dm["maxTemp"] as? Number)?.toDouble() ?: return@mapIndexedNotNull null
            val dLo = (dm["minTemp"] as? Number)?.toDouble() ?: return@mapIndexedNotNull null
            val dCode = (dm["conditionCode"] as? Number)?.toInt()
            val explicitDateMs = parseFlexibleDateMs(dm["date"] ?: dm["timestamp"])
            val dLabel = if (explicitDateMs != null) {
                Instant.ofEpochMilli(explicitDateMs).atZone(zone).toLocalDate().format(dayFmt)
            } else {
                baseDate.plusDays((idx + 1).toLong()).format(dayFmt)
            }
            SearchWeatherEngine.DailyForecastEntry(
                dayLabel = dLabel,
                hiLabel = formatTemperatureLabel(dHi, null, preferFahrenheit),
                loLabel = formatTemperatureLabel(dLo, null, preferFahrenheit),
                precipProbPct = (dm["precipProbability"] as? Number)?.toInt()?.takeIf { it in 0..100 },
                isCloudy = isCloudyCondition("", owmCode = dCode)
            )
        }.orEmpty()
        val details = SearchWeatherEngine.WeatherDetails(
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
        SearchWeatherEngine.WeatherReading(
            tempLabel = formatTemperatureLabel(rawTemp, unitHint = null, preferFahrenheit = preferFahrenheit),
            condition = cond,
            location = loc,
            isCloudy = isCloudyCondition(cond, owmCode = owmCode),
            tier = SearchWeatherEngine.WeatherTier.TIER1_GADGETBRIDGE,
            providerName = "",
            timestampMs = tsMs,
            details = details
        )
    } catch (_: Throwable) {
        null
    }
}

    fun parseBreezyProviderJson(
    jsonStr: String,
    locationLabel: String,
    preferFahrenheit: Boolean,
    nowMs: Long = System.currentTimeMillis()
): SearchWeatherEngine.WeatherReading? {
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

        val zone = ZoneId.systemDefault()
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
            val dLabel = Instant.ofEpochMilli(dateMs).atZone(zone).toLocalDate().format(dayFmt)
            SearchWeatherEngine.DailyForecastEntry(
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
            val hLabel = Instant.ofEpochMilli(dateMs).atZone(zone).toLocalTime().format(hourFmt)
            SearchWeatherEngine.HourlyForecastEntry(
                timeLabel = hLabel,
                tempLabel = tStr,
                precipProbPct = pPct,
                isCloudy = isCloudyCondition("", weatherCode = hCode)
            )
        }.orEmpty()

        val todayDaily = dailyList.firstOrNull()
        val precip = hourlyList.firstOrNull()?.precipProbPct ?: todayDaily?.precipProbPct
        val details = SearchWeatherEngine.WeatherDetails(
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
        SearchWeatherEngine.WeatherReading(
            tempLabel = tempLabel,
            condition = cond,
            location = locationLabel,
            isCloudy = isCloudyCondition(cond, weatherCode = code),
            tier = SearchWeatherEngine.WeatherTier.TIER1_BREEZY_PROVIDER,
            providerName = "org.breezyweather",
            timestampMs = refreshTime,
            details = details
        )
    } catch (_: Throwable) {
        null
    }
}

    fun extractNotificationWeather(
        pkg: String,
        appLabel: String,
        title: String,
        text: String,
        subText: String,
        bigText: String
    ): SearchWeatherEngine.WeatherReading? {
        val pkgLow = pkg.lowercase()
        val combined = listOf(title, subText, text, bigText).filter { it.isNotBlank() }.joinToString(" ")
        val m = SearchWeatherEngine.TEMP_REGEX.find(combined) ?: return null
        val hasExplicitUnit = m.groupValues.getOrNull(2)?.isNotBlank() == true
        val looksWeather = SearchWeatherEngine.WEATHER_PKG_HINTS.any { pkgLow.contains(it) } ||
            hasExplicitUnit ||
            SearchWeatherEngine.LEAD_TEMP_REGEX.containsMatchIn(title)
        if (!looksWeather) return null
        val unit = m.groupValues.getOrNull(2)?.uppercase().orEmpty()
        val temp = "${m.groupValues[1]}°$unit"
        val cond = listOf(subText, text)
            .firstOrNull { it.isNotBlank() }
            ?.lineSequence()?.firstOrNull()?.take(28)?.trim().orEmpty()
        return SearchWeatherEngine.WeatherReading(
            tempLabel = temp,
            condition = cond,
            location = "",
            isCloudy = isCloudyCondition(cond),
            tier = SearchWeatherEngine.WeatherTier.TIER2_NOTIFICATION,
            providerName = appLabel.ifBlank { pkg },
            timestampMs = System.currentTimeMillis()
        )
    }
}
