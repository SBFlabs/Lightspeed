package com.sbf.lightspeed

import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.search.HabitNotifAccent
import com.sbf.lightspeed.search.HabitNotifBehavior
import com.sbf.lightspeed.search.HabitNotifIcon
import com.sbf.lightspeed.search.RitualCircadianClock
import com.sbf.lightspeed.search.upsertActionItem
import com.sbf.lightspeed.settings.CentralCommandQuickHopConfig
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier
import com.sbf.lightspeed.system.DeflectorActionResolver
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class Tier2Batch1Test {

    @Test
    fun myListsAndTrackpadMacrosRouteToExpectedSafSlices() {
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_ACTION_CUSTOM_LISTS,
                SafSyncGranularVaultLogic.VaultSlice.CC_MY_LISTS.id
            )
        )
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                "${LightspeedPreferences.KEY_BOT_MACRO_NAME_PREFIX}1",
                SafSyncGranularVaultLogic.VaultSlice.CC_TRACKPAD_MACROS.id
            )
        )
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC,
                SafSyncGranularVaultLogic.VaultSlice.CC_RIGHT_DEFLECTOR_ACTIONS.id
            )
        )
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_ACTION_SWAP_SCOPE,
                SafSyncGranularVaultLogic.VaultSlice.CC_RIGHT_DEFLECTOR_ACTIONS.id
            )
        )
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_CC_QHOP_LEFT_ACCORDION,
                SafSyncGranularVaultLogic.VaultSlice.CC_THEMES_PRISM.id
            )
        )
    }

    @Test
    fun deflectorActionResolverSwapsOppositeSensorEdgesCleanly() {
        assertEquals(
            "pref_macro_action_BOTTOM_STATUSBAR_SWIPE_LEFT",
            DeflectorActionResolver.swapSensorPrefKey("pref_macro_action_STATUSBAR_SWIPE_LEFT", sensorSwapActive = true)
        )
        assertEquals(
            "pref_macro_action_STATUSBAR_DOUBLE_TAP",
            DeflectorActionResolver.swapSensorPrefKey("pref_macro_action_BOTTOM_STATUSBAR_DOUBLE_TAP", sensorSwapActive = true)
        )
        assertEquals(
            "pref_macro_action_STATUSBAR_TAP",
            DeflectorActionResolver.swapSensorPrefKey("pref_macro_action_STATUSBAR_TAP", sensorSwapActive = false)
        )
    }

    @Test
    fun ritualsCircadianClockHonorsWakeAnchorBeforeAndAfterBoundary() {
        val zone = ZoneId.of("UTC")
        val lateNightMs = ZonedDateTime.of(2026, 12, 28, 2, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            "2026-12-27",
            RitualCircadianClock.resolveDateKey(lateNightMs, ritualsMode = true, wakeMinutesFromMidnight = 360, zoneId = zone)
        )
        assertEquals(
            "2026-12-28",
            RitualCircadianClock.resolveDateKey(lateNightMs, ritualsMode = false, wakeMinutesFromMidnight = 360, zoneId = zone)
        )
        val morningMs = ZonedDateTime.of(2026, 12, 28, 6, 15, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            "2026-12-28",
            RitualCircadianClock.resolveDateKey(morningMs, ritualsMode = true, wakeMinutesFromMidnight = 360, zoneId = zone)
        )
    }

    @Test
    fun upsertActionItemPreservesAndUpdatesNotificationCustomization() {
        val (created, list1) = upsertActionItem(
            items = emptyList(),
            existingId = null,
            title = "Hydrate",
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.MORNING,
            dayOfWeek = null,
            month = null,
            dayOfMonth = null,
            reminderMs = 1_700_000_000_000L,
            nowMs = 1_700_000_000_000L,
            notifIcon = HabitNotifIcon.WATER.wire,
            notifAccent = HabitNotifAccent.CYAN.wire,
            notifBehavior = HabitNotifBehavior.VIBRATE_ONLY.wire,
            notifCustomText = "Drink a full glass of water"
        )
        assertEquals(HabitNotifIcon.WATER, HabitNotifIcon.fromWire(created.notifIcon))
        assertEquals(HabitNotifAccent.CYAN, HabitNotifAccent.fromWire(created.notifAccent))
        assertEquals(HabitNotifBehavior.VIBRATE_ONLY, HabitNotifBehavior.fromWire(created.notifBehavior))
        assertEquals("Drink a full glass of water", created.notifCustomText)

        val (edited, _) = upsertActionItem(
            items = list1,
            existingId = created.id,
            title = "Hydrate Early",
            recurrence = ActionRecurrenceMode.DAILY,
            dayPhase = HabitDayPhase.MORNING,
            dayOfWeek = null,
            month = null,
            dayOfMonth = null,
            reminderMs = 1_700_000_000_000L,
            nowMs = 1_700_000_010_000L
        )
        assertEquals(HabitNotifIcon.WATER.wire, edited.notifIcon)
        assertEquals(HabitNotifAccent.CYAN.wire, edited.notifAccent)
        assertEquals(HabitNotifBehavior.VIBRATE_ONLY.wire, edited.notifBehavior)
        assertEquals("Drink a full glass of water", edited.notifCustomText)
    }

    @Test
    fun centralCommandQuickHopNormalizesAccordionsAndClassifiesPrefs() {
        assertEquals(
            "deflector_unified_gestures",
            CentralCommandQuickHopConfig.normalizeDeflectorSection("unknown_key")
        )
        assertEquals(
            "cybernetic_trackpad",
            CentralCommandQuickHopConfig.normalizeDeflectorSection("cybernetic_trackpad")
        )
        assertEquals(
            "flight_deck",
            CentralCommandQuickHopConfig.normalizeHudSection(null)
        )
        assertEquals(
            "config_vault",
            CentralCommandQuickHopConfig.normalizeHudSection("config_vault")
        )
        val newKeys = listOf(
            LightspeedPreferences.KEY_ACTION_CUSTOM_LISTS,
            LightspeedPreferences.KEY_GESTURE_GUIDE_GLOBAL_ENABLED,
            LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC,
            LightspeedPreferences.KEY_ACTION_SWAP_SCOPE,
            LightspeedPreferences.KEY_SEARCH_HABITS_RITUALS_MODE,
            LightspeedPreferences.KEY_SEARCH_RITUAL_WAKE_MINUTES,
            LightspeedPreferences.KEY_CC_QHOP_LEFT_ACCORDION,
            LightspeedPreferences.KEY_CC_QHOP_HUD_ACCORDION,
            LightspeedPreferences.KEY_CC_QHOP_RIGHT_ACCORDION,
            LightspeedPreferences.KEY_GEAR_ICON_SIZE_SCALE
        )
        for (k in newKeys) {
            assertNotNull("Key $k must be classified in ConfigVaultDomainClassifier", ConfigVaultDomainClassifier.classifyOrNull(k))
        }
    }
}
