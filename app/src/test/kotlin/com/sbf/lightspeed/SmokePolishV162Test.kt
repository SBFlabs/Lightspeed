package com.sbf.lightspeed

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.search.SearchReminderReceiver
import com.sbf.lightspeed.settings.RelativePluralForm
import com.sbf.lightspeed.settings.selectRelativePluralForm
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class SmokePolishV162Test {

    @Test
    fun habitMarkDoneAfterMidnight_usesStampedYesterdayDate_notToday() {
        val zone = ZoneId.of("UTC")
        val yesterdayTriggerMs = ZonedDateTime.of(2026, 12, 26, 22, 30, 0, 0, zone)
            .toInstant().toEpochMilli()
        val stampedDate = SearchReminderReceiver.resolveTargetDateKey(yesterdayTriggerMs, zone)
        assertEquals("2026-12-26", stampedDate)

        // User taps "Done" at 00:45 after midnight on 2026-12-27
        val resolvedOnTap = SearchReminderReceiver.resolveMarkDoneDateKey(
            intentDateKey = stampedDate,
            fallbackDate = LocalDate.of(2026, 12, 27)
        )
        assertEquals("2026-12-26", resolvedOnTap)

        val habit = ActionItem(
            id = "habit_hydrate",
            title = "Evening stretch",
            repeatDaily = true,
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.NIGHT,
            completedDates = emptyList()
        )
        val (updated, changed) = SearchReminderReceiver.markActionItemDone(
            items = listOf(habit),
            itemId = "habit_hydrate",
            todayKey = resolvedOnTap,
            nowMs = 1_000L
        )
        assertTrue(changed)
        assertTrue(updated.first().completedDates.contains("2026-12-26"))
        assertFalse(updated.first().completedDates.contains("2026-12-27"))
    }

    @Test
    fun habitMarkDone_fallsBackToCurrentDateWhenExtraMissingOrMalformed() {
        val today = LocalDate.of(2026, 12, 27)
        assertEquals("2026-12-27", SearchReminderReceiver.resolveMarkDoneDateKey(null, today))
        assertEquals("2026-12-27", SearchReminderReceiver.resolveMarkDoneDateKey("not-a-date", today))
    }

    @Test
    fun touchLockWindowBrightness_staysSteadyAcrossRevealWhenDimmed() {
        val revealed = resolveTouchLockWindowBrightness(
            oledDimEnabled = true,
            completeBlackoutEnabled = false,
            dimBrightness = 0.25f,
            isOverlayRevealed = true
        )
        val idle = resolveTouchLockWindowBrightness(
            oledDimEnabled = true,
            completeBlackoutEnabled = false,
            dimBrightness = 0.25f,
            isOverlayRevealed = false
        )
        assertEquals(idle, revealed, 0.0001f)
        assertTrue(idle in REFUELING_OLED_DIM_BRIGHTNESS..0.35f)

        val blackoutIdle = resolveTouchLockWindowBrightness(
            oledDimEnabled = true,
            completeBlackoutEnabled = true,
            dimBrightness = 0.8f,
            isOverlayRevealed = false
        )
        assertEquals(REFUELING_OLED_DIM_BRIGHTNESS, blackoutIdle, 0.0001f)
    }

    @Test
    fun relativeTimePlurals_handleArabicAndRussianProperly() {
        assertEquals(RelativePluralForm.ONE, selectRelativePluralForm(1, LightspeedLocaleEngine.AppLanguage.AR))
        assertEquals(RelativePluralForm.DUAL, selectRelativePluralForm(2, LightspeedLocaleEngine.AppLanguage.AR))
        assertEquals(RelativePluralForm.FEW, selectRelativePluralForm(5, LightspeedLocaleEngine.AppLanguage.AR))
        assertEquals(RelativePluralForm.MANY, selectRelativePluralForm(15, LightspeedLocaleEngine.AppLanguage.AR))

        assertEquals(RelativePluralForm.ONE, selectRelativePluralForm(1, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.FEW, selectRelativePluralForm(2, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.FEW, selectRelativePluralForm(4, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.MANY, selectRelativePluralForm(5, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.MANY, selectRelativePluralForm(11, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.ONE_PLURAL, selectRelativePluralForm(21, LightspeedLocaleEngine.AppLanguage.RU))
        assertEquals(RelativePluralForm.FEW, selectRelativePluralForm(23, LightspeedLocaleEngine.AppLanguage.RU))
    }

    @Test
    fun languageBadges_haveDistinctRequiredTones() {
        assertEquals(LightspeedLocaleEngine.BadgeTone.BLUE, LightspeedLocaleEngine.AppLanguage.EN.tone)
        assertEquals(LightspeedLocaleEngine.BadgeTone.GREEN, LightspeedLocaleEngine.AppLanguage.AR.tone)
        assertEquals(LightspeedLocaleEngine.BadgeTone.ORANGE, LightspeedLocaleEngine.AppLanguage.ES.tone)
        assertEquals(LightspeedLocaleEngine.BadgeTone.RED, LightspeedLocaleEngine.AppLanguage.RU.tone)
        assertEquals(LightspeedLocaleEngine.BadgeTone.GOLD, LightspeedLocaleEngine.AppLanguage.PT.tone)
    }

    @Test
    fun stackPinAndMemory_areMutuallyExclusive_andResolveInitialPage() {
        // Pinning widget #20 turns off Memory
        val (memAfterPin, pinAfterPin) = toggleRefuelingStackPinState(
            currentMemoryEnabled = true,
            currentPinnedWidgetId = -1,
            activeWidgetId = 20
        )
        assertFalse(memAfterPin)
        assertEquals(20, pinAfterPin)

        // Opening bay resolves to pinned widget index (1), ignoring saved memory page
        assertEquals(
            1,
            resolveInitialStackPageIndex(
                widgetIds = listOf(10, 20, 30),
                isMemoryEnabled = false,
                lastSavedPage = 2,
                pinnedWidgetId = 20
            )
        )

        // Enabling Memory clears Pin
        val (memAfterMemOn, pinAfterMemOn) = toggleRefuelingStackMemoryState(
            currentMemoryEnabled = false,
            currentPinnedWidgetId = 20
        )
        assertTrue(memAfterMemOn)
        assertEquals(-1, pinAfterMemOn)

        // Opening bay with Memory enabled resolves to lastSavedPage
        assertEquals(
            2,
            resolveInitialStackPageIndex(
                widgetIds = listOf(10, 20, 30),
                isMemoryEnabled = true,
                lastSavedPage = 2,
                pinnedWidgetId = -1
            )
        )

        // Unpinning when tapping Pin on the already-pinned widget
        val (_, pinAfterUnpin) = toggleRefuelingStackPinState(
            currentMemoryEnabled = false,
            currentPinnedWidgetId = 20,
            activeWidgetId = 20
        )
        assertEquals(-1, pinAfterUnpin)

        // Endless cycle modular index wraps cleanly forward and backward
        assertEquals(0, resolveLogicalStackIndex(3, 3))
        assertEquals(2, resolveLogicalStackIndex(-1, 3))
        assertEquals(1, resolveLogicalStackIndex(1501, 3))

        // Reorder arrows follow the moved widget in both finite and circular pagers
        assertEquals(1, resolveReorderedStackTargetPage(0, 0, 1, widgetCount = 3, virtualPageCount = 3))
        assertEquals(0, resolveReorderedStackTargetPage(1, 1, 0, widgetCount = 3, virtualPageCount = 3))
        assertEquals(1501, resolveReorderedStackTargetPage(1500, 0, 1, widgetCount = 3, virtualPageCount = 3000))
        assertEquals(1499, resolveReorderedStackTargetPage(1500, 1, 0, widgetCount = 3, virtualPageCount = 3000))
    }
}
