package com.sbf.lightspeed

import android.content.SharedPreferences
import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import com.sbf.lightspeed.search.ActionSortMode
import com.sbf.lightspeed.search.HabitDayPhase
import com.sbf.lightspeed.search.MdNote
import com.sbf.lightspeed.search.NoteSortMode
import com.sbf.lightspeed.search.applyCustomNoteOrder
import com.sbf.lightspeed.search.reorderCustomNoteOrder
import com.sbf.lightspeed.search.sortActionItems
import com.sbf.lightspeed.search.toggleActionItemPin
import com.sbf.lightspeed.search.upsertActionItem
import com.sbf.lightspeed.system.LightspeedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class Pass4PolishAndUnificationTest {

    @Test
    fun wheelPickerFormatters_12hAnd24hConversionsAreExact() {
        assertEquals(12, WheelPickerFormatters.to12Hour(0))
        assertFalse(WheelPickerFormatters.isPm(0))
        assertEquals(0, WheelPickerFormatters.from12Hour(12, isPm = false))

        assertEquals(12, WheelPickerFormatters.to12Hour(12))
        assertTrue(WheelPickerFormatters.isPm(12))
        assertEquals(12, WheelPickerFormatters.from12Hour(12, isPm = true))

        assertEquals(9, WheelPickerFormatters.to12Hour(21))
        assertTrue(WheelPickerFormatters.isPm(21))
        assertEquals(21, WheelPickerFormatters.from12Hour(9, isPm = true))

        assertEquals("00:05", WheelPickerFormatters.formatTime(0, 5, is24Hour = true, locale = Locale.US))
        assertEquals("12:05 AM", WheelPickerFormatters.formatTime(0, 5, is24Hour = false, locale = Locale.US))
        assertEquals("13:45", WheelPickerFormatters.formatTime(13, 45, is24Hour = true, locale = Locale.US))
        assertEquals("1:45 PM", WheelPickerFormatters.formatTime(13, 45, is24Hour = false, locale = Locale.US))

        assertEquals("00", WheelPickerFormatters.formatCompactHour(0, is24Hour = true, locale = Locale.US))
        assertEquals("12a", WheelPickerFormatters.formatCompactHour(0, is24Hour = false, locale = Locale.US))
        assertEquals("11p", WheelPickerFormatters.formatCompactHour(23, is24Hour = false, locale = Locale.US))

        val sampleMs = 1_765_000_000_000L
        val fmt24 = WheelPickerFormatters.formatDateTime(sampleMs, is24Hour = true, includeYear = true, locale = Locale.US)
        val fmt12 = WheelPickerFormatters.formatDateTime(sampleMs, is24Hour = false, includeYear = true, locale = Locale.US)
        assertTrue("12h format must include AM/PM: $fmt12", fmt12.contains("AM") || fmt12.contains("PM"))
        assertFalse("24h format must omit AM/PM: $fmt24", fmt24.contains("AM") || fmt24.contains("PM"))
    }

    @Test
    fun notesCustomOrder_preservesPinnedGroupAndReordersCleanly() {
        val notes = listOf(
            MdNote("a.md", "Alpha", "", "", modifiedMs = 100L, isPinned = false),
            MdNote("b.md", "Beta", "", "", modifiedMs = 200L, isPinned = false),
            MdNote("c.md", "Gamma", "", "", modifiedMs = 300L, isPinned = true),
            MdNote("d.md", "Delta", "", "", modifiedMs = 150L, isPinned = false)
        )
        val ordered = applyCustomNoteOrder(notes, listOf("b.md", "a.md"))
        assertEquals(listOf("c.md", "b.md", "a.md", "d.md"), ordered.map { it.fileName })

        val moved = reorderCustomNoteOrder(listOf("b.md", "a.md", "d.md"), fromIndex = 0, toIndex = 2)
        assertEquals(listOf("a.md", "d.md", "b.md"), moved)
        assertEquals(NoteSortMode.CUSTOM, NoteSortMode.fromWire("custom"))
    }

    @Test
    fun actions_editPinAndHabitToTaskConversionWorkInPlace() {
        val initial = listOf(
            ActionItem(
                id = "t_1",
                title = "Stretch",
                repeatDaily = true,
                recurrence = ActionRecurrenceMode.DAILY,
                dayPhase = HabitDayPhase.MORNING,
                updatedAt = 100L
            ),
            ActionItem(
                id = "t_2",
                title = "Pay bill",
                repeatDaily = false,
                recurrence = ActionRecurrenceMode.ONE_TIME,
                updatedAt = 200L
            )
        )

        // Pin t_1 and confirm pinned sorts first regardless of sort mode
        val pinned = toggleActionItemPin(initial, "t_1")
        assertTrue(pinned.first { it.id == "t_1" }.pinned)
        assertEquals("t_1", sortActionItems(pinned, ActionSortMode.NEWEST).first().id)

        // Convert Habit t_1 -> One-time Task in-place, preserving id and pinned flag
        val (converted, updatedList) = upsertActionItem(
            items = pinned,
            existingId = "t_1",
            title = "Stretch session",
            recurrence = ActionRecurrenceMode.ONE_TIME,
            dayPhase = HabitDayPhase.ANYTIME,
            dayOfWeek = null,
            month = null,
            dayOfMonth = null,
            reminderMs = 5_000L,
            nowMs = 300L
        )
        assertEquals("t_1", converted.id)
        assertEquals("Stretch session", converted.title)
        assertEquals(ActionRecurrenceMode.ONE_TIME, converted.effectiveRecurrence())
        assertFalse(converted.repeatDaily)
        assertTrue(converted.pinned)
        assertEquals(2, updatedList.size)
    }

    @Test
    fun gravityHudStyleResolution_honorsPerGestureThenLegacyTokenThenGlobal() {
        val prefs = InMemorySharedPrefs()
        // Default fallback -> global KEY_GRAVITY_HUD_STYLE default
        assertEquals(
            LightspeedPreferences.DEFAULT_GRAVITY_HUD_STYLE,
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_R_TOP", "system:scrub_gravity")
        )

        // Global HUD Strip setting applies when no per-gesture override is set
        prefs.edit().putString(LightspeedPreferences.KEY_GRAVITY_HUD_STYLE, LightspeedPreferences.GRAVITY_HUD_STYLE_ALPHA_SHADE).apply()
        assertEquals(
            LightspeedPreferences.GRAVITY_HUD_STYLE_ALPHA_SHADE,
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_R_TOP", "system:scrub_gravity")
        )

        // Tap saves only this gesture; it must not write the shared action-token fallback.
        LightspeedPreferences.saveHudStyle(prefs, "pref_macro_action_R_TOP", "system:scrub_gravity", "canopy_droppod")
        assertEquals(
            "canopy_droppod",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_R_TOP", "system:scrub_gravity")
        )
        assertEquals(
            LightspeedPreferences.GRAVITY_HUD_STYLE_ALPHA_SHADE,
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_L_BOTTOM", "system:scrub_gravity")
        )
        assertEquals(
            LightspeedPreferences.GRAVITY_HUD_STYLE_ALPHA_SHADE,
            LightspeedPreferences.resolveHudStyle(prefs, gestureActionKey = null, actionToken = "system:scrub_gravity")
        )

        // Legacy token fallback remains supported when explicitly present.
        prefs.edit().putString("pref_action_hud_style_system_scrub_gravity", "signature_gravity_gyro").apply()
        assertEquals(
            "signature_gravity_gyro",
            LightspeedPreferences.resolveHudStyle(prefs, gestureActionKey = null, actionToken = "system:scrub_gravity")
        )
        assertEquals(
            "canopy_droppod",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_R_TOP", "system:scrub_gravity")
        )
    }

    @Test
    fun hudStyleTap_onlyUpdatesSelectedGesture() {
        val prefs = InMemorySharedPrefs()
        prefs.edit()
            .putString("pref_macro_action_TOP_SCRUBBING", "system:brightness")
            .putString("pref_macro_action_BOTTOM_SCRUBBING", "system:brightness")
            .putString("pref_macro_action_UNIFIED_SCRUBBING", "system:brightness")
            .putString("pref_macro_hud_style_BOTTOM_SCRUBBING_system_brightness", "quantum_horizon")
            .apply()

        assertEquals(
            "signature_solar_shade",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_UNIFIED_SCRUBBING", "system:brightness")
        )

        LightspeedPreferences.saveHudStyle(prefs, "pref_macro_action_TOP_SCRUBBING", "system:brightness", "signature_solar_lux")

        assertEquals(
            "signature_solar_lux",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_TOP_SCRUBBING", "system:brightness")
        )
        assertEquals(
            "quantum_horizon",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_BOTTOM_SCRUBBING", "system:brightness")
        )
        assertEquals(
            "signature_solar_shade",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_UNIFIED_SCRUBBING", "system:brightness")
        )
        assertFalse(prefs.contains("pref_action_hud_style_system_brightness"))
    }

    @Test
    fun hudStyleLongPress_appliesOnlyToSameActionType() {
        val prefs = InMemorySharedPrefs()
        prefs.edit()
            .putString("pref_macro_action_TOP_SCRUBBING", "system:brightness")
            .putString("pref_macro_action_BOTTOM_TAP_HOLD", "system:brightness")
            .putString("pref_macro_hud_style_BOTTOM_TAP_HOLD_system_brightness", "quantum_horizon")
            .putString("pref_macro_action_LEFT_TOP_SCRUBBING", "system:volume")
            .putString("pref_macro_hud_style_LEFT_TOP_SCRUBBING_system_volume", "signature_sonic_shade")
            .putString("pref_macro_action_MEDIA_SCRUB", "system:media_scrubber")
            .putString("pref_macro_hud_style_MEDIA_SCRUB_system_media_scrubber", "prism_timeline")
            .putString("pref_macro_action_GRAVITY", "system:scrub_gravity")
            .putString("pref_macro_hud_style_GRAVITY_system_scrub_gravity", "canopy_droppod")
            .apply()

        LightspeedPreferences.applyHudStyleToSameActionType(
            prefs,
            "pref_macro_action_TOP_SCRUBBING",
            "system:brightness",
            "signature_solar_shade"
        )

        assertEquals(
            "signature_solar_shade",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_TOP_SCRUBBING", "system:brightness")
        )
        assertEquals(
            "signature_solar_shade",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_BOTTOM_TAP_HOLD", "system:brightness")
        )
        assertEquals(
            "signature_solar_shade",
            LightspeedPreferences.resolveHudStyle(prefs, gestureActionKey = null, actionToken = "system:brightness")
        )
        assertEquals(
            "signature_sonic_shade",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_LEFT_TOP_SCRUBBING", "system:volume")
        )
        assertEquals(
            "prism_timeline",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_MEDIA_SCRUB", "system:media_scrubber")
        )
        assertEquals(
            "canopy_droppod",
            LightspeedPreferences.resolveHudStyle(prefs, "pref_macro_action_GRAVITY", "system:scrub_gravity")
        )
        assertFalse(prefs.contains("pref_action_hud_style_system_volume"))
        assertFalse(prefs.contains("pref_action_hud_style_system_media_scrubber"))
        assertFalse(prefs.contains("pref_action_hud_style_system_scrub_gravity"))
    }

    private class InMemorySharedPrefs : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (map[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?) = apply { if (key != null) map[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) map[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) map[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) map[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) map[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) map[key] = value }
            override fun remove(key: String?) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
    }
}
