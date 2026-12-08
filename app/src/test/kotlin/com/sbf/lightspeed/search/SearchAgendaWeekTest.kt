package com.sbf.lightspeed.search

import com.sbf.lightspeed.system.LightspeedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class SearchAgendaWeekTest {

    private fun eventOn(
        date: LocalDate,
        id: Long,
        calendarId: Long = 1L,
        isRecurring: Boolean = false
    ): AgendaEvent =
        AgendaEvent(
            id = id,
            title = "Ev $id",
            beginMs = id * 1000L,
            allDay = false,
            day = date,
            calendarId = calendarId,
            isRecurring = isRecurring
        )

    @Test
    fun mondayStartGroupsTodayTomorrowThisWeekNextWeekAndLater() {
        // 2026-12-07 is a Monday
        val today = LocalDate.of(2026, 12, 7)
        val mode = LightspeedPreferences.WEEK_CYCLE_MONDAY

        assertEquals(AgendaSection.TODAY, classifyAgendaDate(today, today, mode))
        assertEquals(AgendaSection.TOMORROW, classifyAgendaDate(today.plusDays(1), today, mode))
        assertEquals(AgendaSection.THIS_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 13), today, mode)) // Sunday
        assertEquals(AgendaSection.NEXT_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 14), today, mode)) // Next Mon
        assertEquals(AgendaSection.NEXT_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 20), today, mode)) // Next Sun
        assertEquals(AgendaSection.LATER, classifyAgendaDate(LocalDate.of(2026, 12, 21), today, mode))
    }

    @Test
    fun saturdayStartHonorsSaturdayToFridayBoundaryAndKeepsTomorrowFirst() {
        // 2026-12-11 is a Friday (end of Sat..Fri week); 2026-12-12 is Saturday
        val friday = LocalDate.of(2026, 12, 11)
        val mode = LightspeedPreferences.WEEK_CYCLE_SATURDAY

        assertEquals(AgendaSection.TODAY, classifyAgendaDate(friday, friday, mode))
        assertEquals(AgendaSection.TOMORROW, classifyAgendaDate(friday.plusDays(1), friday, mode))
        assertEquals(AgendaSection.NEXT_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 13), friday, mode)) // Sun
        assertEquals(AgendaSection.NEXT_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 18), friday, mode)) // Next Fri
        assertEquals(AgendaSection.LATER, classifyAgendaDate(LocalDate.of(2026, 12, 19), friday, mode)) // Next Sat
    }

    @Test
    fun sundayStartShiftsMonthGridOffsetAndWeekRange() {
        // December 2026 starts on Tuesday (2026-12-01)
        val dec2026 = YearMonth.of(2026, 12)
        assertEquals(2, firstDayGridOffset(dec2026, LightspeedPreferences.WEEK_CYCLE_SUNDAY)) // Sun=0, Mon=1, Tue=2
        assertEquals(1, firstDayGridOffset(dec2026, LightspeedPreferences.WEEK_CYCLE_MONDAY)) // Mon=0, Tue=1
        assertEquals(3, firstDayGridOffset(dec2026, LightspeedPreferences.WEEK_CYCLE_SATURDAY)) // Sat=0, Sun=1, Mon=2, Tue=3

        // 2026-12-09 is Wednesday; Sunday-start week ends Sat Dec 12; next week ends Sat Dec 19
        val wed = LocalDate.of(2026, 12, 9)
        assertEquals(AgendaSection.THIS_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 12), wed, LightspeedPreferences.WEEK_CYCLE_SUNDAY))
        assertEquals(AgendaSection.NEXT_WEEK, classifyAgendaDate(LocalDate.of(2026, 12, 13), wed, LightspeedPreferences.WEEK_CYCLE_SUNDAY))
        assertEquals(AgendaSection.LATER, classifyAgendaDate(LocalDate.of(2026, 12, 20), wed, LightspeedPreferences.WEEK_CYCLE_SUNDAY))
    }

    @Test
    fun monthlySevenDayCycleHandlesMonthEndRolloverCleanly() {
        // 2026-12-23 is inside 22..31 cycle; next cycle is Jan 1..7 of 2027
        val dec23 = LocalDate.of(2026, 12, 23)
        val mode = LightspeedPreferences.WEEK_CYCLE_MONTHLY_7DAY

        val events = listOf(
            eventOn(dec23.minusDays(1), 0L), // past -> filtered out
            eventOn(dec23, 1L),
            eventOn(dec23.plusDays(1), 2L),
            eventOn(LocalDate.of(2026, 12, 31), 3L),
            eventOn(LocalDate.of(2027, 1, 7), 4L),
            eventOn(LocalDate.of(2027, 1, 8), 5L)
        )
        val grouped = groupUpcomingAgenda(events, dec23, mode)
        // Bottom Upcoming excludes TODAY and LATER: starts at TOMORROW -> THIS_WEEK -> NEXT_WEEK
        assertEquals(
            listOf(
                AgendaSection.TOMORROW,
                AgendaSection.THIS_WEEK,
                AgendaSection.NEXT_WEEK
            ),
            grouped.map { it.section }
        )
        assertEquals(listOf(2L), grouped[0].events.map { it.id })
        assertEquals(listOf(3L), grouped[1].events.map { it.id })
        assertEquals(listOf(4L), grouped[2].events.map { it.id })
    }

    @Test
    fun calendarFilterHonorsEmptyAsAllAndSelectedSubset() {
        val day = LocalDate.of(2026, 12, 8)
        val events = listOf(
            eventOn(day, id = 10L, calendarId = 1L),
            eventOn(day, id = 11L, calendarId = 2L),
            eventOn(day, id = 12L, calendarId = 3L)
        )
        assertEquals(listOf(10L, 11L, 12L), filterAgendaEvents(events, emptySet(), emptySet()).map { it.id })
        assertEquals(listOf(10L, 12L), filterAgendaEvents(events, setOf("1", "3"), emptySet()).map { it.id })
    }

    @Test
    fun hiddenRecurringSeriesSuppressesAllInstancesOfMovedEventId() {
        val d1 = LocalDate.of(2026, 12, 8)
        val d2 = LocalDate.of(2026, 12, 9)
        val events = listOf(
            eventOn(d1, id = 500L, calendarId = 1L, isRecurring = true),
            eventOn(d2, id = 500L, calendarId = 1L, isRecurring = true),
            eventOn(d2, id = 501L, calendarId = 1L, isRecurring = false)
        )
        val visible = filterAgendaEvents(events, emptySet(), hiddenEventIds = setOf("500"))
        assertEquals(listOf(501L), visible.map { it.id })
    }

    @Test
    fun moveToHabitLiveHideRemovesMovedSeriesFromDayAndUpcomingImmediately() {
        val today = LocalDate.of(2026, 12, 8)
        val tomorrow = today.plusDays(1)
        val rawEvents = listOf(
            eventOn(today, id = 700L, calendarId = 1L, isRecurring = true),
            eventOn(tomorrow, id = 700L, calendarId = 1L, isRecurring = true),
            eventOn(tomorrow, id = 701L, calendarId = 1L, isRecurring = false)
        )
        val beforeMove = filterAgendaEvents(rawEvents, emptySet(), emptySet())
        assertEquals(3, beforeMove.size)

        // Simulates live reactive hiddenEventIds update right after Move to Habit confirms
        val afterMove = filterAgendaEvents(rawEvents, emptySet(), hiddenEventIds = setOf("700"))
        assertEquals(listOf(701L), afterMove.map { it.id })
        val upcomingAfterMove = groupUpcomingAgenda(afterMove, today, LightspeedPreferences.WEEK_CYCLE_MONDAY)
        assertEquals(1, upcomingAfterMove.size)
        assertEquals(listOf(701L), upcomingAfterMove[0].events.map { it.id })
    }
}
