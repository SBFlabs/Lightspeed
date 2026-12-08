package com.sbf.lightspeed

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.ActionSortMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.search.NoteSortMode
import com.sbf.lightspeed.search.SearchEngineRouter
import com.sbf.lightspeed.search.SearchHubMode
import com.sbf.lightspeed.search.SearchHubSession
import com.sbf.lightspeed.search.SearchNotesRepo
import com.sbf.lightspeed.search.SearchReminderReceiver
import com.sbf.lightspeed.search.SearchWeatherEngine
import com.sbf.lightspeed.search.sortActionItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class Pass3PolishAndSearchTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun hudContrastGuard_preservesHueAndLiftsLuminanceOnly() {
        // Dark One UI teal/blue Material You tone: must lift luminance >= 3.5:1 without shifting hue to purple
        val darkTeal = HudContrastGuard.packArgb(255, 16, 78, 92)
        val lifted = HudContrastGuard.ensureMinimumContrastArgb(
            foregroundArgb = darkTeal,
            backgroundArgb = HudContrastGuard.DARK_HUD_BACKDROP_ARGB,
            minRatio = 3.5
        )
        assertTrue(
            "Lifted accent must pass >= 3.5:1 contrast",
            HudContrastGuard.contrastRatio(lifted, HudContrastGuard.DARK_HUD_BACKDROP_ARGB) >= 3.5
        )
        val r = (lifted ushr 16) and 0xFF
        val g = (lifted ushr 8) and 0xFF
        val b = lifted and 0xFF
        assertTrue("Teal/blue must stay teal/blue (blue >= red, green > red), got ($r,$g,$b)", b >= r && g > r)
    }

    @Test
    fun wheelPickerFormatters_threeLetterMonthAndPlainNumericDay() {
        assertEquals("Jan", WheelPickerFormatters.formatShortMonth(1, java.util.Locale.US))
        assertEquals("Feb", WheelPickerFormatters.formatShortMonth(2, java.util.Locale.US))
        assertEquals("Dec", WheelPickerFormatters.formatShortMonth(12, java.util.Locale.US))
        assertEquals("01", WheelPickerFormatters.formatTwoDigitDay(1, java.util.Locale.US))
        assertEquals("09", WheelPickerFormatters.formatTwoDigitDay(9, java.util.Locale.US))
        assertEquals("31", WheelPickerFormatters.formatTwoDigitDay(31, java.util.Locale.US))
        assertEquals(29, WheelPickerFormatters.daysInMonth(2024, 2))
        assertEquals(28, WheelPickerFormatters.daysInMonth(2025, 2))
    }

    @Test
    fun searchReminderReceiver_nextOccurrenceWeeklyMonthlyYearlyClamping() {
        val utc = ZoneId.of("UTC")
        // Weekly: Mon Jan 6, 2025 09:00 -> next is Mon Jan 13, 2025 09:00
        val jan6 = ZonedDateTime.of(2025, 1, 6, 9, 0, 0, 0, utc).toInstant().toEpochMilli()
        val nextWeek = SearchReminderReceiver.nextOccurrenceMs(
            mode = ActionRecurrenceMode.WEEKLY,
            triggerAtMs = jan6,
            nowMs = jan6 + 1000L,
            zoneId = utc
        )
        assertEquals(
            ZonedDateTime.of(2025, 1, 13, 9, 0, 0, 0, utc).toInstant().toEpochMilli(),
            nextWeek
        )

        // Monthly on 31st: Jan 31 -> Feb 28 (non-leap) -> Mar 31 (restored from anchorDayOfMonth = 31)
        val jan31 = ZonedDateTime.of(2025, 1, 31, 8, 30, 0, 0, utc).toInstant().toEpochMilli()
        val febClamped = SearchReminderReceiver.nextOccurrenceMs(
            mode = ActionRecurrenceMode.MONTHLY,
            triggerAtMs = jan31,
            nowMs = jan31 + 1000L,
            anchorDayOfMonth = 31,
            zoneId = utc
        )!!
        assertEquals(
            ZonedDateTime.of(2025, 2, 28, 8, 30, 0, 0, utc).toInstant().toEpochMilli(),
            febClamped
        )
        val marRestored = SearchReminderReceiver.nextOccurrenceMs(
            mode = ActionRecurrenceMode.MONTHLY,
            triggerAtMs = febClamped,
            nowMs = febClamped + 1000L,
            anchorDayOfMonth = 31,
            zoneId = utc
        )
        assertEquals(
            ZonedDateTime.of(2025, 3, 31, 8, 30, 0, 0, utc).toInstant().toEpochMilli(),
            marRestored
        )

        // Yearly leap-day: Feb 29, 2024 -> Feb 28, 2025 -> Feb 29, 2028
        val feb29_2024 = ZonedDateTime.of(2024, 2, 29, 10, 0, 0, 0, utc).toInstant().toEpochMilli()
        val feb28_2025 = SearchReminderReceiver.nextOccurrenceMs(
            mode = ActionRecurrenceMode.YEARLY,
            triggerAtMs = feb29_2024,
            nowMs = feb29_2024 + 1000L,
            anchorMonth = 2,
            anchorDayOfMonth = 29,
            zoneId = utc
        )!!
        assertEquals(
            ZonedDateTime.of(2025, 2, 28, 10, 0, 0, 0, utc).toInstant().toEpochMilli(),
            feb28_2025
        )
        val after2027 = ZonedDateTime.of(2027, 3, 1, 0, 0, 0, 0, utc).toInstant().toEpochMilli()
        val feb29_2028 = SearchReminderReceiver.nextOccurrenceMs(
            mode = ActionRecurrenceMode.YEARLY,
            triggerAtMs = feb28_2025,
            nowMs = after2027,
            anchorMonth = 2,
            anchorDayOfMonth = 29,
            zoneId = utc
        )
        assertEquals(
            ZonedDateTime.of(2028, 2, 29, 10, 0, 0, 0, utc).toInstant().toEpochMilli(),
            feb29_2028
        )
    }

    @Test
    fun actionsSorting_allFourModesSortDeterministically() {
        val items = listOf(
            ActionItem("1", "Zebra task", repeatDaily = false, reminderAtMs = 3000L, updatedAt = 100L),
            ActionItem("2", "Morning stretch", repeatDaily = true, dayPhase = HabitDayPhase.MORNING, reminderAtMs = null, updatedAt = 300L),
            ActionItem("3", "Alpha call", repeatDaily = false, reminderAtMs = 1000L, updatedAt = 200L),
            ActionItem("4", "Night journal", repeatDaily = true, dayPhase = HabitDayPhase.NIGHT, reminderAtMs = 2000L, updatedAt = 400L)
        )

        val dueSorted = sortActionItems(items, ActionSortMode.DUE_TIME).map { it.id }
        assertEquals(listOf("3", "4", "1", "2"), dueSorted)

        val typeSorted = sortActionItems(items, ActionSortMode.TYPE).map { it.id }
        assertEquals(listOf("2", "4", "3", "1"), typeSorted)

        val newestSorted = sortActionItems(items, ActionSortMode.NEWEST).map { it.id }
        assertEquals(listOf("4", "2", "3", "1"), newestSorted)

        val alphaSorted = sortActionItems(items, ActionSortMode.ALPHA).map { it.id }
        assertEquals(listOf("3", "2", "4", "1"), alphaSorted)
    }

    @Test
    fun notesSorting_keepsPinnedFirstAcrossAllModes() {
        val dir = tempFolder.newFolder("notes_sort")
        val repo = SearchNotesRepo(dir)
        repo.saveNote("note_1000.md", "# Zebra\nBody")
        repo.saveNote("note_2000.md", "# Alpha\nBody")
        repo.saveNote("note_3000.md", "# Middle\nBody")
        File(dir, "note_1000.md").setLastModified(5000L)
        File(dir, "note_2000.md").setLastModified(1000L)
        File(dir, "note_3000.md").setLastModified(3000L)
        repo.togglePin("note_2000.md")

        val byModified = repo.listNotes("Untitled", NoteSortMode.MODIFIED).map { it.fileName }
        assertEquals(listOf("note_2000.md", "note_1000.md", "note_3000.md"), byModified)

        val byCreated = repo.listNotes("Untitled", NoteSortMode.CREATED).map { it.fileName }
        assertEquals(listOf("note_2000.md", "note_3000.md", "note_1000.md"), byCreated)

        val byAlpha = repo.listNotes("Untitled", NoteSortMode.ALPHA).map { it.fileName }
        assertEquals(listOf("note_2000.md", "note_3000.md", "note_1000.md"), byAlpha)
    }

    @Test
    fun customTabsUrlTemplating_handlesQueryAndPlainUrls() {
        assertEquals(
            "https://kagi.com/search?q=lightspeed%20app",
            SearchEngineRouter.buildCustomTabsUrl("https://kagi.com/search?q={query}", "lightspeed app")
        )
        assertEquals(
            "https://duckduckgo.com/?q=mars%20rover",
            SearchEngineRouter.buildCustomTabsUrl("https://duckduckgo.com/?q={q}", "mars rover")
        )
        assertEquals(
            "https://news.ycombinator.com",
            SearchEngineRouter.buildCustomTabsUrl("  https://news.ycombinator.com  ", "anything")
        )
    }

    @Test
    fun dashboardReopenPrecedence_ignoresStaleLastQueryUntilUserTypes() {
        assertFalse(
            SearchHubSession.shouldShowSearchResults(
                mode = SearchHubMode.DASHBOARD,
                queryText = "previous query",
                userEditedQuery = false
            )
        )
        assertTrue(
            SearchHubSession.shouldShowSearchResults(
                mode = SearchHubMode.DASHBOARD,
                queryText = "new typing",
                userEditedQuery = true
            )
        )
        assertTrue(
            SearchHubSession.shouldShowSearchResults(
                mode = SearchHubMode.SEARCH,
                queryText = "previous query",
                userEditedQuery = false
            )
        )
    }

    @Test
    fun habitRearmMath_andFixedPhaseNotificationIds() {
        val zone = ZoneId.of("UTC")
        val initial = ZonedDateTime.of(2026, 12, 5, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 6, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val expectedNext = ZonedDateTime.of(2026, 12, 7, 8, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedNext, SearchReminderReceiver.nextDailyTriggerMs(initial, now, zone))

        val morningId1 = SearchReminderReceiver.notificationIdFor("h1", isDaily = true, HabitDayPhase.MORNING)
        val morningId2 = SearchReminderReceiver.notificationIdFor("h2", isDaily = true, HabitDayPhase.MORNING)
        val nightId = SearchReminderReceiver.notificationIdFor("h3", isDaily = true, HabitDayPhase.NIGHT)
        assertEquals("Same day-phase habits must share fixed non-stacking ID", morningId1, morningId2)
        assertTrue("Different day-phases use distinct fixed IDs", morningId1 != nightId)
    }

    @Test
    fun breezyWeatherJson_parsesIsoAndNumericDatesPlusExtendedTelemetry() {
        val json = """
        {
          "refreshTime": 1765000000000,
          "current": {
            "weatherText": "Clear",
            "weatherCode": "CLEAR",
            "relativeHumidity": 48,
            "uV": { "index": 5.4 },
            "pressure": { "value": 1016.2, "unit": "hPa" },
            "dewPoint": { "value": 11.0, "unit": "c" },
            "visibility": { "value": 10.0, "unit": "km" },
            "airQuality": { "index": 32 },
            "temperature": {
              "temperature": { "value": 23.0, "unit": "c" },
              "feelsLikeTemperature": { "value": 24.0, "unit": "c" }
            },
            "wind": { "speed": { "value": 12.0, "unit": "km/h" } }
          },
          "dailyForecast": [
            {
              "date": "2026-12-06T00:00:00Z",
              "day": {
                "weatherCode": "CLEAR",
                "temperature": { "temperature": { "value": 25.0, "unit": "c" } },
                "precipitationProbability": { "total": 10 }
              },
              "night": {
                "temperature": { "temperature": { "value": 14.0, "unit": "c" } }
              }
            }
          ],
          "hourlyForecast": [
            {
              "date": "2026-12-06T12:00:00Z",
              "weatherCode": "CLEAR",
              "temperature": { "temperature": { "value": 23.0, "unit": "c" } },
              "precipitationProbability": { "total": 5 }
            },
            {
              "date": 1765026000000,
              "weatherCode": "PARTLY_CLOUDY",
              "temperature": { "temperature": { "value": 21.0, "unit": "c" } },
              "precipitationProbability": { "total": 20 }
            }
          ]
        }
        """.trimIndent()

        val reading = SearchWeatherEngine.parseBreezyProviderJson(json, "Cairo", preferFahrenheit = false)
        assertNotNull(reading)
        val details = reading!!.details
        assertNotNull(details)
        assertEquals("5.4", details!!.uvIndexLabel)
        assertEquals("1016 hPa", details.pressureLabel)
        assertEquals("11°", details.dewPointLabel)
        assertEquals("10 km", details.visibilityLabel)
        assertEquals("32", details.aqiLabel)
        assertEquals(1, details.daily.size)
        assertEquals(2, details.hourly.size)
    }
}
