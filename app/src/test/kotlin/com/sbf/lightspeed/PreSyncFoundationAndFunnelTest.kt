package com.sbf.lightspeed

import com.sbf.lightspeed.system.ConfigVaultDomainClassifier
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier.VaultSyncDomain
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine.LanguageMode
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlaySurfaceRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreSyncFoundationAndFunnelTest {

    @Test
    fun configVaultDomainClassifier_routesSyncableVsDeviceLocalKeysDeterministically() {
        // Cross-device syncable domains
        assertEquals(
            VaultSyncDomain.COCKPIT_GEARS,
            ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_GEAR_SETS_ORDER)
        )
        assertEquals(
            VaultSyncDomain.COCKPIT_GEARS,
            ConfigVaultDomainClassifier.classifyOrNull("gear_set_0_ring1")
        )
        assertEquals(
            VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
            ConfigVaultDomainClassifier.classifyOrNull("pref_category_icon_pack_comm")
        )
        assertEquals(
            VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS,
            ConfigVaultDomainClassifier.classifyOrNull("custom_icon_list_favorites")
        )
        assertEquals(
            VaultSyncDomain.THEMES_AND_APPEARANCE,
            ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_DECK_STYLE)
        )
        assertEquals(
            VaultSyncDomain.GESTURES_AND_AUTOMATION,
            ConfigVaultDomainClassifier.classifyOrNull("pref_macro_action_R_TOP")
        )
        assertEquals(
            VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS,
            ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_SONIC_DECK_ENABLED)
        )

        // Device-local geometry, cutout, hardware, and local AppWidget ID keys stay device-specific by default
        assertTrue(ConfigVaultDomainClassifier.isDeviceLocalOnly(LightspeedPreferences.KEY_STATUSBAR_THICKNESS))
        assertTrue(ConfigVaultDomainClassifier.isDeviceLocalOnly("pref_sidebar_center_transparency"))
        assertTrue(ConfigVaultDomainClassifier.isDeviceLocalOnly("pref_notch_offset_x"))
        assertTrue(ConfigVaultDomainClassifier.isDeviceLocalOnly("folder_apps_1001"))
        assertTrue(ConfigVaultDomainClassifier.isDeviceLocalOnly("refueling_stack_widget_ids"))
        assertFalse(VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE in ConfigVaultDomainClassifier.DEFAULT_SYNCABLE_DOMAINS)
    }

    @Test
    fun overlaySurfaceRegistry_enforcesDismissAndSensorSuppressionContracts() {
        val ids = OverlaySurfaceRegistry.surfaces.map { it.id }.toSet()
        assertTrue(
            ids.containsAll(
                setOf(
                    "CentralCommandOverlayHost",
                    "CentralCommandStandaloneDeckHost",
                    "UnifiedSystemDeckHost",
                    "SearchHubOverlayHost",
                    "ScreenTimeIgnoreOverlayHost",
                    "LightspeedEyeRestOverlay",
                    "LightspeedConsciousAirlockOverlay"
                )
            )
        )

        var ccDismissed = false
        var searchDismissed = false
        var airlockDismissed = false
        val fakeEntries = listOf(
            OverlaySurfaceRegistry.SurfaceEntry(
                id = "cc",
                isShowing = { true },
                dismiss = { ccDismissed = true },
                participatesInGlobalDismiss = true,
                suppressesStatusBarSensors = false,
                suppressesEdgeDeflectors = false
            ),
            OverlaySurfaceRegistry.SurfaceEntry(
                id = "search",
                isShowing = { true },
                dismiss = { searchDismissed = true },
                participatesInGlobalDismiss = true,
                suppressesStatusBarSensors = true,
                suppressesEdgeDeflectors = true
            ),
            OverlaySurfaceRegistry.SurfaceEntry(
                id = "airlock",
                isShowing = { true },
                dismiss = { airlockDismissed = true },
                participatesInGlobalDismiss = false,
                suppressesStatusBarSensors = true,
                suppressesEdgeDeflectors = true
            )
        )

        assertTrue(OverlaySurfaceRegistry.anySuppressingStatusBarSensors(fakeEntries))
        assertTrue(OverlaySurfaceRegistry.anySuppressingEdgeDeflectors(fakeEntries))
        OverlaySurfaceRegistry.dismissAllParticipating(fakeEntries)
        assertTrue(ccDismissed)
        assertTrue(searchDismissed)
        assertFalse("Conscious Airlock must never be bypassed by global scrim dismiss", airlockDismissed)

        // Central Command preserves live Sensor Area & Deflector calibration previews
        val ccEntry = OverlaySurfaceRegistry.surfaces.first { it.id == "CentralCommandOverlayHost" }
        assertNotNull(ccEntry)
        assertFalse(ccEntry.suppressesStatusBarSensors)
        assertFalse(ccEntry.suppressesEdgeDeflectors)
    }

    @Test
    fun languageEngine_defaultsFreshInstallToCoPilotBilingualBridge() {
        assertEquals(LanguageMode.CO_PILOT, LanguageMode.fromPref(null))
        assertEquals(LanguageMode.CO_PILOT, LanguageMode.fromPref(""))
        assertEquals(LanguageMode.CO_PILOT, LanguageMode.fromPref("unknown_legacy"))
        assertEquals(LanguageMode.CLEAR_COMMS, LanguageMode.fromPref("clear_comms"))
        assertEquals(LanguageMode.VESSEL_LORE, LanguageMode.fromPref("vessel_lore"))
        assertEquals(LanguageMode.CO_PILOT, LightspeedLanguageEngine.mode)
    }

    @Test
    fun infinityTrialExpiryNotice_showsOnceOnlyAfterExpirationWhenNotUnlocked() {
        val start = 1_700_000_000_000L
        val dayMs = 86_400_000L

        val notStarted = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start,
            startMs = 0L,
            lastSeenMs = 0L,
            permanentlyUnlocked = false,
            trialUsed = false
        )
        assertFalse(LightspeedInfinityManager.evaluateShouldShowTrialExpiredNotice(notStarted, false, false))

        val active = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start + 2 * dayMs,
            startMs = start,
            lastSeenMs = start + dayMs,
            permanentlyUnlocked = false
        )
        assertFalse(LightspeedInfinityManager.evaluateShouldShowTrialExpiredNotice(active, false, false))

        val expired = LightspeedInfinityManager.evaluateTrialState(
            nowMs = start + 8 * dayMs,
            startMs = start,
            lastSeenMs = start + 6 * dayMs,
            permanentlyUnlocked = false
        )
        assertTrue(LightspeedInfinityManager.evaluateShouldShowTrialExpiredNotice(expired, false, false))
        assertFalse(
            "Once dismissed, trial expiry notice must never nag again",
            LightspeedInfinityManager.evaluateShouldShowTrialExpiredNotice(expired, false, expiryDismissed = true)
        )
        assertFalse(
            "Paid Lifetime Founders never see trial expiry notices",
            LightspeedInfinityManager.evaluateShouldShowTrialExpiredNotice(expired, permanentlyUnlocked = true, expiryDismissed = false)
        )
    }
}
