package com.sbf.lightspeed

import com.sbf.lightspeed.system.ConfigVaultDomainClassifier
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier.VaultSyncDomain
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.ThreeFingerDirection
import com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.PrefType
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SliceBookkeeping
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SlicePayload
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SliceSyncAction
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.TypedPrefValue
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.VaultSlice
import com.sbf.lightspeed.system.sync.SafSyncIoHelpers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafSyncGranularVaultTest {

    @Test
    fun mergeIdempotency_phoneToTabletAndBackProducesZeroPingPongLoops() {
        val sliceId = VaultSlice.CC_THEMES_PRISM.id
        val phonePrefs = mapOf(
            LightspeedPreferences.KEY_DECK_STYLE to TypedPrefValue(PrefType.STRING, "prism_nebula"),
            LightspeedPreferences.KEY_LIQUID_GLASS_BLUR to TypedPrefValue(PrefType.INT, 24),
            LightspeedPreferences.KEY_THEME_MODE to TypedPrefValue(PrefType.STRING, "dark")
        )
        var tabletPrefs = mapOf(
            LightspeedPreferences.KEY_DECK_STYLE to TypedPrefValue(PrefType.STRING, "obsidian"),
            LightspeedPreferences.KEY_LIQUID_GLASS_BLUR to TypedPrefValue(PrefType.INT, 12)
        )

        var phoneBk = SliceBookkeeping()
        var tabletBk = SliceBookkeeping()
        var remote: SlicePayload? = null

        // Pass 1: Phone pushes initial slice to empty remote
        val phoneEntries1 = SafSyncGranularVaultLogic.extractSliceEntries(phonePrefs, sliceId)
        val p1 = SafSyncGranularVaultLogic.planSliceSync(phoneEntries1, remote, phoneBk, "ls-phone", nowMs = 1_000L)
        assertEquals(SliceSyncAction.PUSH_LOCAL, p1.action)
        remote = SlicePayload(sliceId, p1.pushExportedAt, "ls-phone", phoneEntries1)
        phoneBk = p1.nextBookkeeping

        // Pass 2: Phone re-syncs immediately -> NO_OP
        val p2 = SafSyncGranularVaultLogic.planSliceSync(phoneEntries1, remote, phoneBk, "ls-phone", nowMs = 1_500L)
        assertEquals(SliceSyncAction.NO_OP, p2.action)
        phoneBk = p2.nextBookkeeping

        // Pass 3: Tablet pulls Phone's slice
        val tabletEntries1 = SafSyncGranularVaultLogic.extractSliceEntries(tabletPrefs, sliceId)
        val t1 = SafSyncGranularVaultLogic.planSliceSync(tabletEntries1, remote, tabletBk, "ls-tablet", nowMs = 2_000L)
        assertEquals(SliceSyncAction.PULL_REMOTE, t1.action)
        tabletPrefs = SafSyncGranularVaultLogic.applySliceEntries(tabletPrefs, remote.entries, sliceId)
        tabletBk = t1.nextBookkeeping
        assertEquals("prism_nebula", tabletPrefs[LightspeedPreferences.KEY_DECK_STYLE]?.value)

        // Pass 4 & 5: Both Tablet and Phone re-sync -> strictly NO_OP (zero ping-pong)
        val tabletEntries2 = SafSyncGranularVaultLogic.extractSliceEntries(tabletPrefs, sliceId)
        val t2 = SafSyncGranularVaultLogic.planSliceSync(tabletEntries2, remote, tabletBk, "ls-tablet", nowMs = 2_500L)
        assertEquals(SliceSyncAction.NO_OP, t2.action)

        val p3 = SafSyncGranularVaultLogic.planSliceSync(phoneEntries1, remote, phoneBk, "ls-phone", nowMs = 3_000L)
        assertEquals(SliceSyncAction.NO_OP, p3.action)

        // Pass 6: Tablet makes a legitimate edit -> pushes cleanly -> Phone pulls -> both converge to NO_OP
        tabletPrefs = tabletPrefs + (LightspeedPreferences.KEY_DECK_STYLE to TypedPrefValue(PrefType.STRING, "solar_flare"))
        val tabletEntries3 = SafSyncGranularVaultLogic.extractSliceEntries(tabletPrefs, sliceId)
        val t3 = SafSyncGranularVaultLogic.planSliceSync(tabletEntries3, remote, tabletBk, "ls-tablet", nowMs = 4_000L)
        assertEquals(SliceSyncAction.PUSH_LOCAL, t3.action)
        remote = SlicePayload(sliceId, t3.pushExportedAt, "ls-tablet", tabletEntries3)
        tabletBk = t3.nextBookkeeping

        val p4 = SafSyncGranularVaultLogic.planSliceSync(phoneEntries1, remote, phoneBk, "ls-phone", nowMs = 4_500L)
        assertEquals(SliceSyncAction.PULL_REMOTE, p4.action)
        val phoneUpdated = SafSyncGranularVaultLogic.applySliceEntries(phonePrefs, remote.entries, sliceId)
        phoneBk = p4.nextBookkeeping
        assertEquals("solar_flare", phoneUpdated[LightspeedPreferences.KEY_DECK_STYLE]?.value)

        val p5 = SafSyncGranularVaultLogic.planSliceSync(
            SafSyncGranularVaultLogic.extractSliceEntries(phoneUpdated, sliceId),
            remote,
            phoneBk,
            "ls-phone",
            nowMs = 5_000L
        )
        assertEquals(SliceSyncAction.NO_OP, p5.action)
    }

    @Test
    fun domainIsolation_syncingThemesAndGearsPreservesTabletGeometryAndNotchCalibration() {
        val tabletPrefs = mapOf(
            // Device-local tablet geometry & notch calibration
            LightspeedPreferences.KEY_STATUSBAR_THICKNESS to TypedPrefValue(PrefType.INT, 48),
            LightspeedPreferences.KEY_SIDEBAR_CENTER_TRANSPARENCY to TypedPrefValue(PrefType.INT, 30),
            LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN to TypedPrefValue(PrefType.INT, 75),
            "pref_notch_offset_x" to TypedPrefValue(PrefType.INT, -18),
            "pref_notch_offset_y" to TypedPrefValue(PrefType.INT, 6),
            LightspeedPreferences.KEY_ORBITAL_CAPSULE_ENABLED to TypedPrefValue(PrefType.BOOL, true),
            // Themes & Gear Set 0
            LightspeedPreferences.KEY_DECK_STYLE to TypedPrefValue(PrefType.STRING, "classic"),
            "gear_set_0_ring_0_packages" to TypedPrefValue(PrefType.STRING, "com.android.settings")
        )

        // Incoming themes slice attempting to smuggle geometry & notch keys
        val maliciousThemesIncoming = mapOf(
            LightspeedPreferences.KEY_DECK_STYLE to TypedPrefValue(PrefType.STRING, "prism_aurora"),
            LightspeedPreferences.KEY_STATUSBAR_THICKNESS to TypedPrefValue(PrefType.INT, 12),
            LightspeedPreferences.KEY_SIDEBAR_CENTER_TRANSPARENCY to TypedPrefValue(PrefType.INT, 99),
            "pref_notch_offset_x" to TypedPrefValue(PrefType.INT, 999),
            LightspeedPreferences.KEY_ORBITAL_CAPSULE_ENABLED to TypedPrefValue(PrefType.BOOL, false)
        )
        val afterThemes = SafSyncGranularVaultLogic.applySliceEntries(
            localPrefs = tabletPrefs,
            incomingEntries = maliciousThemesIncoming,
            sliceId = VaultSlice.CC_THEMES_PRISM.id
        )

        // Incoming Gear Set 0 slice with an app NOT installed on the tablet
        val gearSliceId = SafSyncGranularVaultLogic.gearSetSliceId("0")
        val incomingGear0 = mapOf(
            "gear_set_0_name" to TypedPrefValue(PrefType.STRING, "CORE PHONE DECK"),
            "gear_set_0_ring_0_packages" to TypedPrefValue(
                PrefType.STRING,
                "com.whatsapp,com.phone.only.dialer,system:perimeter_watchdog"
            ),
            LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN to TypedPrefValue(PrefType.INT, 10)
        )
        val afterGear = SafSyncGranularVaultLogic.applySliceEntries(
            localPrefs = afterThemes,
            incomingEntries = incomingGear0,
            sliceId = gearSliceId
        )

        // Synced slices applied cleanly
        assertEquals("prism_aurora", afterGear[LightspeedPreferences.KEY_DECK_STYLE]?.value)
        assertEquals("CORE PHONE DECK", afterGear["gear_set_0_name"]?.value)
        assertEquals(
            "com.whatsapp,com.phone.only.dialer,system:perimeter_watchdog",
            afterGear["gear_set_0_ring_0_packages"]?.value
        )

        // Tablet geometry & notch calibration strictly preserved
        assertEquals(48, afterGear[LightspeedPreferences.KEY_STATUSBAR_THICKNESS]?.value)
        assertEquals(30, afterGear[LightspeedPreferences.KEY_SIDEBAR_CENTER_TRANSPARENCY]?.value)
        assertEquals(75, afterGear[LightspeedPreferences.KEY_BOTTOM_STATUSBAR_SPAN]?.value)
        assertEquals(-18, afterGear["pref_notch_offset_x"]?.value)
        assertEquals(6, afterGear["pref_notch_offset_y"]?.value)
        assertEquals(true, afterGear[LightspeedPreferences.KEY_ORBITAL_CAPSULE_ENABLED]?.value)

        // Re-extracting Gear Set 0 on the tablet preserves the uninstalled phone-only app verbatim
        val reExtracted = SafSyncGranularVaultLogic.extractSliceEntries(afterGear, gearSliceId)
        assertEquals(
            "com.whatsapp,com.phone.only.dialer,system:perimeter_watchdog",
            reExtracted["gear_set_0_ring_0_packages"]?.value
        )
        assertEquals(
            VaultSyncDomain.COCKPIT_GEARS,
            SafSyncGranularVaultLogic.hotReloadDomainForSliceId(gearSliceId)
        )
        assertEquals(
            VaultSyncDomain.THEMES_AND_APPEARANCE,
            SafSyncGranularVaultLogic.hotReloadDomainForSliceId(VaultSlice.CC_THEMES_PRISM.id)
        )
    }

    @Test
    fun categoryCruiseHudWidgets_stripsDeviceLocalAppWidgetIdsAndPreservesLocalWidgets() {
        val sliceId = VaultSlice.CRUISE_HUD_WIDGETS.id
        val phonePrefs = mapOf(
            "pref_category_hud_items_comm" to TypedPrefValue(
                PrefType.STRING,
                "app_and_cat:10:2:100,app_widget:42:10:4:100,ls_screen_time:10:3:90"
            ),
            "pref_category_hud_widget_id_comm" to TypedPrefValue(PrefType.INT, 42),
            "pref_category_hud_slot2_widget_id_comm" to TypedPrefValue(PrefType.INT, 43),
            "pref_category_hud_opacity_percent" to TypedPrefValue(PrefType.INT, 85)
        )

        val exported = SafSyncGranularVaultLogic.extractSliceEntries(phonePrefs, sliceId)
        assertEquals("app_and_cat:10:2:100,ls_screen_time:10:3:90", exported["pref_category_hud_items_comm"]?.value)
        assertFalse(exported.containsKey("pref_category_hud_widget_id_comm"))
        assertFalse(exported.containsKey("pref_category_hud_slot2_widget_id_comm"))
        assertEquals(85, exported["pref_category_hud_opacity_percent"]?.value)

        // Tablet has its own local Android widget (id=99)
        val tabletPrefs = mapOf(
            "pref_category_hud_items_comm" to TypedPrefValue(
                PrefType.STRING,
                "app_and_cat:10:2:70,app_widget:99:10:4:100"
            ),
            "pref_category_hud_widget_id_comm" to TypedPrefValue(PrefType.INT, 99)
        )
        val afterImport = SafSyncGranularVaultLogic.applySliceEntries(tabletPrefs, exported, sliceId)
        assertEquals(
            "app_and_cat:10:2:100,ls_screen_time:10:3:90,app_widget:99:10:4:100",
            afterImport["pref_category_hud_items_comm"]?.value
        )
        assertEquals(99, afterImport["pref_category_hud_widget_id_comm"]?.value)

        // Next sync from Tablet strips local app_widget:99 -> matches Phone's canonical hash -> NO_OP!
        val tabletReExport = SafSyncGranularVaultLogic.extractSliceEntries(afterImport, sliceId)
        assertEquals(
            SafSyncGranularVaultLogic.canonicalSliceHash(exported),
            SafSyncGranularVaultLogic.canonicalSliceHash(tabletReExport)
        )
    }

    @Test
    fun strictSecurityLicenseUriPowerButtonAndSonicIsolation() {
        val sensitiveKeys = listOf(
            "pref_is_infinity_unlocked",
            "pref_active_infinity_code",
            "pref_infinity_failed_attempts",
            "pref_infinity_lockout_timestamp",
            "pref_infinity_trial_start_ms",
            "pref_infinity_trial_used",
            LightspeedPreferences.KEY_SAF_SYNC_TREE_URI,
            LightspeedPreferences.KEY_SAF_SYNC_DEVICE_ID,
            LightspeedPreferences.KEY_SAF_SYNC_ENABLED,
            LightspeedPreferences.KEY_SAF_SYNC_SLICE_PREFIX + "cc_themes_prism",
            LightspeedPreferences.KEY_SAF_SYNC_GEAR_SET_PREFIX + "0",
            LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN,
            LightspeedPreferences.KEY_CLOAK_SHIZUKU_TOGGLE_TOKEN,
            LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION,
            "pref_shizuku_gate_denied",
            LightspeedPreferences.KEY_POWER_GESTURES_ENABLED,
            LightspeedPreferences.KEY_POWER_SINGLE_PRESS,
            LightspeedPreferences.KEY_POWER_HOLD,
            "pref_notch_offset_x",
            "pref_category_hud_widget_id_comm",
            "refueling_stack_widget_ids"
        )

        for (key in sensitiveKeys) {
            assertTrue("Key '$key' must be strictly blocked from sync", SafSyncGranularVaultLogic.isStrictlyBlockedFromSync(key))
            for (slice in VaultSlice.entries) {
                assertFalse("Key '$key' must never belong to slice ${slice.id}", SafSyncGranularVaultLogic.belongsToSlice(key, slice.id))
            }
            assertFalse(
                "Key '$key' must never belong to dynamic gear set slice",
                SafSyncGranularVaultLogic.belongsToSlice(key, SafSyncGranularVaultLogic.gearSetSliceId("0"))
            )
        }

        // Volume Key Matrix & Back-Tap are independent slices, and both strictly exclude Power Button
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_VOL_GESTURES_ENABLED, VaultSlice.CC_VOLUME_KEY_MATRIX.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_VOL_UP_LONG_PRESS, VaultSlice.CC_VOLUME_KEY_MATRIX.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_BACK_TAP_DOUBLE, VaultSlice.CC_VOLUME_KEY_MATRIX.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_POWER_DOUBLE_PRESS, VaultSlice.CC_VOLUME_KEY_MATRIX.id))

        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_BACK_TAP_ENABLED, VaultSlice.CC_BACK_TAP.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_BACK_TAP_DOUBLE, VaultSlice.CC_BACK_TAP.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_VOL_GESTURES_ENABLED, VaultSlice.CC_BACK_TAP.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_POWER_DOUBLE_PRESS, VaultSlice.CC_BACK_TAP.id))

        // Airlock grace period toggle + duration sync inside AIRLOCK_RULES slice
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_GRACE_ENABLED, VaultSlice.AIRLOCK_RULES.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_GRACE_MINUTES, VaultSlice.AIRLOCK_RULES.id))

        // Sonic Deck syncs Voice Booster & Background Muffler profiles ONLY (skips other Sonic/Vista Deck settings)
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_SONIC_VOCAL_BOOST, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_SONIC_BACKGROUND_MUFFLE, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(SonicVoiceIsolationEngine.KEY_SONIC_PRESET, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(SonicVoiceIsolationEngine.KEY_SONIC_CUSTOM_PROFILES, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_SONIC_PINNED_APPS, VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice("pref_per_app_volume_com_spotify", VaultSlice.SONIC_VOICE_MUFFLER.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice("pref_vista_deck_enabled", VaultSlice.SONIC_VOICE_MUFFLER.id))

        // Central Command splits Actions-Only vs Geometry/Style cleanly
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice("pref_macro_action_LEFT_TOP_SWIPE_IN", VaultSlice.CC_LEFT_DEFLECTOR_ACTIONS.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice("pref_macro_action_LEFT_TOP_SWIPE_IN", VaultSlice.CC_LEFT_DEFLECTOR_GEOMETRY.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_DEFLECTOR_LEFT_PILL_STYLE, VaultSlice.CC_LEFT_DEFLECTOR_GEOMETRY.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_DEFLECTOR_LEFT_PILL_STYLE, VaultSlice.CC_LEFT_DEFLECTOR_ACTIONS.id))

        assertTrue(SafSyncGranularVaultLogic.belongsToSlice("pref_macro_action_STATUSBAR_SWIPE_DOWN", VaultSlice.CC_STATUSBAR_ACTIONS.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice("pref_macro_action_STATUSBAR_SWIPE_DOWN", VaultSlice.CC_STATUSBAR_GEOMETRY.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_STATUSBAR_SPAN, VaultSlice.CC_STATUSBAR_GEOMETRY.id))
        assertFalse(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_STATUSBAR_SPAN, VaultSlice.CC_STATUSBAR_ACTIONS.id))

        assertTrue(SafSyncGranularVaultLogic.belongsToSlice("pref_macro_action_BOTTOM_STATUSBAR_TAP", VaultSlice.CC_BOTTOM_SENSOR_ACTIONS.id))
        assertTrue(SafSyncGranularVaultLogic.belongsToSlice(LightspeedPreferences.KEY_BOTTOM_STATUSBAR_THICKNESS, VaultSlice.CC_BOTTOM_SENSOR_GEOMETRY.id))

        // Local bookkeeping file is isolated from backups
        assertTrue(SafSyncIoHelpers.isLocalOnlySyncMetadataFile(SafSyncIoHelpers.LOCAL_VAULT_SLICE_STATE_FILE))
        assertNull(SafSyncGranularVaultLogic.parseGearSetIdFromSliceId("cc_themes_prism"))
        assertEquals("2", SafSyncGranularVaultLogic.parseGearSetIdFromFileName("vault_gear_set_2.json"))
    }

    @Test
    fun threeFingerGestures_masterToggleAndAllFourDirectionsSyncCleanlyInDedicatedSlice() {
        val sliceId = VaultSlice.CC_THREE_FINGER_GESTURES.id
        val allThreeFingerKeys = listOf(LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED) +
            ThreeFingerDirection.entries.map { it.prefKey }
        assertEquals(5, allThreeFingerKeys.size)

        for (key in allThreeFingerKeys) {
            assertEquals(
                "Key '$key' must classify into GESTURES_AND_AUTOMATION",
                VaultSyncDomain.GESTURES_AND_AUTOMATION,
                ConfigVaultDomainClassifier.classifyOrNull(key)
            )
            assertTrue(
                "Key '$key' must belong to CC_THREE_FINGER_GESTURES",
                SafSyncGranularVaultLogic.belongsToSlice(key, sliceId)
            )
            assertFalse(
                "Key '$key' must NOT leak into CC_RIGHT_DEFLECTOR_ACTIONS",
                SafSyncGranularVaultLogic.belongsToSlice(key, VaultSlice.CC_RIGHT_DEFLECTOR_ACTIONS.id)
            )
        }
        assertEquals(
            VaultSyncDomain.GESTURES_AND_AUTOMATION,
            SafSyncGranularVaultLogic.hotReloadDomainForSliceId(sliceId)
        )

        val phonePrefs = mapOf(
            LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED to TypedPrefValue(PrefType.BOOL, true),
            LightspeedPreferences.KEY_THREE_FINGER_SWIPE_DOWN to TypedPrefValue(PrefType.STRING, "system:screenshot"),
            LightspeedPreferences.KEY_THREE_FINGER_SWIPE_LEFT to TypedPrefValue(PrefType.STRING, "system:previous_app"),
            LightspeedPreferences.KEY_THREE_FINGER_SWIPE_RIGHT to TypedPrefValue(PrefType.STRING, "system:next_app"),
            LightspeedPreferences.KEY_THREE_FINGER_SWIPE_UP to TypedPrefValue(PrefType.STRING, "system:search_hub"),
            "pref_macro_action_RIGHT_TOP_SWIPE_IN" to TypedPrefValue(PrefType.STRING, "system:back")
        )
        val tabletPrefs = mapOf(
            LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED to TypedPrefValue(PrefType.BOOL, false),
            "pref_macro_action_RIGHT_TOP_SWIPE_IN" to TypedPrefValue(PrefType.STRING, "system:home")
        )

        val exported = SafSyncGranularVaultLogic.extractSliceEntries(phonePrefs, sliceId)
        assertEquals(5, exported.size)
        assertFalse(exported.containsKey("pref_macro_action_RIGHT_TOP_SWIPE_IN"))

        val pushPlan = SafSyncGranularVaultLogic.planSliceSync(
            localEntries = exported,
            remotePayload = null,
            bookkeeping = SliceBookkeeping(),
            localDeviceId = "ls-phone",
            nowMs = 10_000L
        )
        assertEquals(SliceSyncAction.PUSH_LOCAL, pushPlan.action)
        val remote = SlicePayload(sliceId, pushPlan.pushExportedAt, "ls-phone", exported)

        val tabletLocalEntries = SafSyncGranularVaultLogic.extractSliceEntries(tabletPrefs, sliceId)
        val pullPlan = SafSyncGranularVaultLogic.planSliceSync(
            localEntries = tabletLocalEntries,
            remotePayload = remote,
            bookkeeping = SliceBookkeeping(),
            localDeviceId = "ls-tablet",
            nowMs = 11_000L
        )
        assertEquals(SliceSyncAction.PULL_REMOTE, pullPlan.action)

        val mergedTablet = SafSyncGranularVaultLogic.applySliceEntries(tabletPrefs, remote.entries, sliceId)
        assertEquals(true, mergedTablet[LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED]?.value)
        assertEquals("system:screenshot", mergedTablet[LightspeedPreferences.KEY_THREE_FINGER_SWIPE_DOWN]?.value)
        assertEquals("system:previous_app", mergedTablet[LightspeedPreferences.KEY_THREE_FINGER_SWIPE_LEFT]?.value)
        assertEquals("system:next_app", mergedTablet[LightspeedPreferences.KEY_THREE_FINGER_SWIPE_RIGHT]?.value)
        assertEquals("system:search_hub", mergedTablet[LightspeedPreferences.KEY_THREE_FINGER_SWIPE_UP]?.value)
        // Right Deflector action on tablet remains untouched
        assertEquals("system:home", mergedTablet["pref_macro_action_RIGHT_TOP_SWIPE_IN"]?.value)

        val settlePlan = SafSyncGranularVaultLogic.planSliceSync(
            localEntries = SafSyncGranularVaultLogic.extractSliceEntries(mergedTablet, sliceId),
            remotePayload = remote,
            bookkeeping = pullPlan.nextBookkeeping,
            localDeviceId = "ls-tablet",
            nowMs = 12_000L
        )
        assertEquals(SliceSyncAction.NO_OP, settlePlan.action)
    }
}
