package com.sbf.lightspeed.search

import com.sbf.lightspeed.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class SearchWeatherEngineTest {

    @Test
    fun gadgetbridgeKelvinJsonConvertsToCelsiusAndFahrenheitCleanly() {
        val json = """
            {
              "timestamp": 1733500000,
              "location": "Cairo",
              "currentTemp": 295,
              "currentCondition": "Partly cloudy",
              "currentConditionCode": 802
            }
        """.trimIndent()

        val celsius = SearchWeatherEngine.parseGadgetbridgeJson(json, preferFahrenheit = false)
        assertNotNull(celsius)
        assertEquals("22°", celsius!!.tempLabel)
        assertEquals("Partly cloudy", celsius.condition)
        assertEquals("Cairo", celsius.location)
        assertTrue(celsius.isCloudy)
        assertEquals(SearchWeatherEngine.WeatherTier.TIER1_GADGETBRIDGE, celsius.tier)
        assertEquals(1733500000_000L, celsius.timestampMs)

        val fahrenheit = SearchWeatherEngine.parseGadgetbridgeJson(json, preferFahrenheit = true)
        assertNotNull(fahrenheit)
        assertEquals("71°", fahrenheit!!.tempLabel)
    }

    @Test
    fun gadgetbridgeArrayAndGzipPrefersCurrentLocation() {
        val arrayJson = """
            [
              {"location":"Paris","currentTemp":280,"currentCondition":"Clear","currentConditionCode":800,"isCurrentLocation":0},
              {"location":"Alexandria","currentTemp":293,"currentCondition":"Light rain","currentConditionCode":500,"isCurrentLocation":1}
            ]
        """.trimIndent()
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(arrayJson.toByteArray(Charsets.UTF_8)) }

        val inflated = SearchWeatherEngine.gunzipToUtf8(bos.toByteArray())
        assertNotNull(inflated)
        val parsed = SearchWeatherEngine.parseGadgetbridgeJson(inflated!!, preferFahrenheit = false)
        assertNotNull(parsed)
        assertEquals("Alexandria", parsed!!.location)
        assertEquals("20°", parsed.tempLabel)
        assertTrue(parsed.isCloudy)
    }

    @Test
    fun breezyProviderJsonParsesCurrentTemperatureAndCondition() {
        val json = """
            {
              "refreshTime": 1733500123000,
              "current": {
                "weatherText": "Clear sky",
                "weatherCode": "CLEAR",
                "temperature": {
                  "temperature": {
                    "value": 74.6,
                    "unit": "f"
                  }
                }
              }
            }
        """.trimIndent()

        val snap = SearchWeatherEngine.parseBreezyProviderJson(json, "Austin", preferFahrenheit = false)
        assertNotNull(snap)
        assertEquals("75°", snap!!.tempLabel)
        assertEquals("Clear sky", snap.condition)
        assertEquals("Austin", snap.location)
        assertFalse(snap.isCloudy)
        assertEquals(SearchWeatherEngine.WeatherTier.TIER1_BREEZY_PROVIDER, snap.tier)
    }

    @Test
    fun notificationParserExtractsWeatherOnlyFromWeatherLikePayloads() {
        val valid = SearchWeatherEngine.extractNotificationWeather(
            pkg = "org.breezyweather",
            appLabel = "Breezy Weather",
            title = "24°C · Sunny",
            text = "Feels like 25°C",
            subText = "Sunny",
            bigText = ""
        )
        assertNotNull(valid)
        assertEquals("24°C", valid!!.tempLabel)
        assertEquals("Sunny", valid.condition)
        assertEquals("Breezy Weather", valid.providerName)
        assertEquals(SearchWeatherEngine.WeatherTier.TIER2_NOTIFICATION, valid.tier)

        val nonWeather = SearchWeatherEngine.extractNotificationWeather(
            pkg = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Alex",
            text = "Meet at 5",
            subText = "",
            bigText = ""
        )
        assertNull(nonWeather)
    }

    @Test
    fun skyPhaseResMapsHoursToExpectedBuckets() {
        assertEquals(R.string.search_sky_night, SearchWeatherEngine.skyPhaseResForHour(2))
        assertEquals(R.string.search_sky_morning, SearchWeatherEngine.skyPhaseResForHour(9))
        assertEquals(R.string.search_sky_afternoon, SearchWeatherEngine.skyPhaseResForHour(14))
        assertEquals(R.string.search_sky_evening, SearchWeatherEngine.skyPhaseResForHour(18))
        assertEquals(R.string.search_sky_night, SearchWeatherEngine.skyPhaseResForHour(22))
    }

    @Test
    fun gadgetbridgeExtendedPayloadParsesTelemetryAndForecasts() {
        val json = """
            {
              "timestamp": 1733500000,
              "location": "Cairo",
              "currentTemp": 295,
              "feelsLikeTemp": 297,
              "todayMaxTemp": 299,
              "todayMinTemp": 288,
              "humidity": 48,
              "windSpeed": 14.4,
              "precipProbability": 20,
              "currentCondition": "Sunny",
              "currentConditionCode": 800,
              "hourly": [
                {"timestamp": 1733503600, "temp": 296, "precipProbability": 10, "conditionCode": 800},
                {"timestamp": 1733507200, "temp": 294, "precipProbability": 35, "conditionCode": 500}
              ],
              "forecasts": [
                {"minTemp": 287, "maxTemp": 298, "precipProbability": 15, "conditionCode": 801}
              ]
            }
        """.trimIndent()

        val reading = SearchWeatherEngine.parseGadgetbridgeJson(json, preferFahrenheit = false)
        assertNotNull(reading)
        val details = reading!!.details
        assertNotNull(details)
        assertEquals("24°", details!!.feelsLikeLabel)
        assertEquals("26°", details.hiLabel)
        assertEquals("15°", details.loLabel)
        assertEquals(48, details.humidityPct)
        assertEquals("14 km/h", details.windLabel)
        assertEquals(20, details.precipProbPct)
        assertEquals(2, details.hourly.size)
        assertEquals(1, details.daily.size)
        assertTrue(details.hourly[1].isCloudy)
    }

    @Test
    fun breezyExtendedPayloadParsesDetailsAndForecasts() {
        val json = """
            {
              "refreshTime": 1733500123000,
              "current": {
                "weatherText": "Partly cloudy",
                "weatherCode": "PARTLY_CLOUDY",
                "relativeHumidity": 52,
                "wind": {"speed": {"value": 11.7, "unit": "km/h"}},
                "temperature": {
                  "temperature": {"value": 23.2, "unit": "c"},
                  "feelsLikeTemperature": {"value": 24.4, "unit": "c"}
                }
              },
              "hourlyForecast": [
                {"date": 1733503600000, "temperature": {"temperature": {"value": 24.0, "unit": "c"}}, "precipitationProbability": {"total": 25}, "weatherCode": "RAIN"}
              ],
              "dailyForecast": [
                {
                  "date": 1733500000000,
                  "day": {"temperature": {"temperature": {"value": 27.0, "unit": "c"}}, "precipitationProbability": {"total": 30}, "weatherCode": "CLOUDY"},
                  "night": {"temperature": {"temperature": {"value": 16.0, "unit": "c"}}}
                }
              ]
            }
        """.trimIndent()

        val reading = SearchWeatherEngine.parseBreezyProviderJson(json, "Alexandria", preferFahrenheit = false)
        assertNotNull(reading)
        val details = reading!!.details
        assertNotNull(details)
        assertEquals("24°", details!!.feelsLikeLabel)
        assertEquals("27°", details.hiLabel)
        assertEquals("16°", details.loLabel)
        assertEquals(52, details.humidityPct)
        assertEquals("12 km/h", details.windLabel)
        assertEquals(25, details.precipProbPct)
        assertEquals(1, details.hourly.size)
        assertEquals(1, details.daily.size)
    }
}
