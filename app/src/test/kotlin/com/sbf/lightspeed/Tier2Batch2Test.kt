package com.sbf.lightspeed

import android.content.SharedPreferences
import android.content.res.Configuration
import android.view.Surface
import com.sbf.lightspeed.search.RitualCircadianClock
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.CentralCommandCaptureMaskHelper
import com.sbf.lightspeed.settings.DeckStylePresets
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.OnboardingDevicePose
import com.sbf.lightspeed.settings.ThemeProfileManager
import com.sbf.lightspeed.settings.parseOpticalPercentToFraction
import com.sbf.lightspeed.settings.resolveDevicePoseFromAngles
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.ThreeFingerDirection
import com.sbf.lightspeed.system.ThreeFingerGestureParser
import com.sbf.lightspeed.system.display.TelemetryHudOrientationHelper
import com.sbf.lightspeed.system.display.formatAirlockCountdownLabel
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class Tier2Batch2Test {

    @Test
    fun liquidJellyStackedWindowAppliesLegibilityBlurAndDimFloor() {
        val (baseBlur, baseDim) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
            snapshot = DeckStylePresets.JELLY,
            isStackedOverDeck = false
        )
        assertEquals(DeckStylePresets.JELLY.windowBlurRadiusPx, baseBlur)
        assertEquals(DeckStylePresets.JELLY.dimAmount, baseDim, 0.0001f)

        val (stackedBlur, stackedDim) = BackdropBlurModeManager.resolveStackedWindowBlurAndDim(
            snapshot = DeckStylePresets.JELLY,
            isStackedOverDeck = true
        )
        assertTrue("Stacked Jelly blur must be >= 60px, was $stackedBlur", stackedBlur >= 60)
        assertTrue("Stacked Jelly dim must be >= 0.45f, was $stackedDim", stackedDim >= 0.45f)
    }

    @Test
    fun opticalProfilePreservesExactTintLongAndParsesOnePercentCorrectly() {
        val exactTint = 0x3300C3FFL
        val raw = "Night Glass:::=blur=75.0,opacity=0.5,tint_argb=$exactTint"
        val parsed = ThemeProfileManager.parseProfile(raw, DeckStylePresets.PRISM.styleId)
        assertNotNull(parsed)
        assertEquals("Night Glass", parsed!!.label)
        assertEquals(exactTint, parsed.customTintArgb)

        assertEquals(0.01f, parseOpticalPercentToFraction("1")!!, 0.0001f)
        assertEquals(0.50f, parseOpticalPercentToFraction("50")!!, 0.0001f)
        assertEquals(0.50f, parseOpticalPercentToFraction("0.5")!!, 0.0001f)
        assertEquals(1.00f, parseOpticalPercentToFraction("100")!!, 0.0001f)

        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                "pref_slider_presets_lg_surface_opacity",
                SafSyncGranularVaultLogic.VaultSlice.CC_THEMES_PRISM.id
            )
        )
    }

    @Test
    fun ritualsCircadianClockSupportsFull24HourFlexibleAnchor() {
        val zone = ZoneId.of("UTC")
        // Shift worker whose day starts at 14:00 (840 mins)
        assertEquals("14:00", RitualCircadianClock.formatWakeTime(840))
        assertEquals(1410, RitualCircadianClock.stepWakeMinutes(0, -30))
        assertEquals(0, RitualCircadianClock.stepWakeMinutes(1410, 30))

        val beforeAnchor = ZonedDateTime.of(2026, 12, 28, 13, 30, 0, 0, zone).toInstant().toEpochMilli()
        val afterAnchor = ZonedDateTime.of(2026, 12, 28, 14, 15, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(
            "2026-12-27",
            RitualCircadianClock.resolveDateKey(beforeAnchor, ritualsMode = true, wakeMinutesFromMidnight = 840, zoneId = zone)
        )
        assertEquals(
            "2026-12-28",
            RitualCircadianClock.resolveDateKey(afterAnchor, ritualsMode = true, wakeMinutesFromMidnight = 840, zoneId = zone)
        )
    }

    @Test
    fun airlockCountdownAndNewPrefsClassifyCleanly() {
        assertEquals("05s", formatAirlockCountdownLabel(5))
        assertEquals("12s", formatAirlockCountdownLabel(12))
        assertEquals("30s", formatAirlockCountdownLabel(30))

        assertNotNull(ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_STYLE))
        assertNotNull(ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_DURATION_SECONDS))
        assertNotNull(ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED))
        assertNotNull(ConfigVaultDomainClassifier.classifyOrNull(LightspeedPreferences.KEY_THREE_FINGER_SWIPE_DOWN))
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_STYLE,
                SafSyncGranularVaultLogic.VaultSlice.AIRLOCK_RULES.id
            )
        )
        assertTrue(
            SafSyncGranularVaultLogic.belongsToSlice(
                LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED,
                SafSyncGranularVaultLogic.VaultSlice.CC_THREE_FINGER_GESTURES.id
            )
        )
        for (dir in ThreeFingerDirection.entries) {
            assertTrue(
                SafSyncGranularVaultLogic.belongsToSlice(
                    dir.prefKey,
                    SafSyncGranularVaultLogic.VaultSlice.CC_THREE_FINGER_GESTURES.id
                )
            )
        }
    }

    @Test
    fun onboardingDevicePoseReactsToPortraitLandscapeAndUpsideDown() {
        assertEquals(
            OnboardingDevicePose.PORTRAIT,
            resolveDevicePoseFromAngles(5, Surface.ROTATION_0, Configuration.ORIENTATION_PORTRAIT)
        )
        assertEquals(
            OnboardingDevicePose.UPSIDE_DOWN,
            resolveDevicePoseFromAngles(180, Surface.ROTATION_180, Configuration.ORIENTATION_PORTRAIT)
        )
        assertEquals(
            OnboardingDevicePose.LANDSCAPE_LEFT,
            resolveDevicePoseFromAngles(270, Surface.ROTATION_90, Configuration.ORIENTATION_LANDSCAPE)
        )
        assertEquals(
            OnboardingDevicePose.LANDSCAPE_RIGHT,
            resolveDevicePoseFromAngles(90, Surface.ROTATION_270, Configuration.ORIENTATION_LANDSCAPE)
        )
    }

    @Test
    fun framelessAlphaShaderIsDefaultForScrubGravityDimTintAndSignatureHuds() {
        val prefs = InMemorySharedPrefs()
        val tokens = listOf(
            "system:brightness" to "signature_solar_shade",
            "system:extra_dim_toggle" to "signature_solar_shade",
            "system:eye_care_toggle" to "signature_solar_shade",
            "system:volume" to "signature_sonic_shade",
            "system:screen_timeout" to "signature_chrono_shade",
            "system:scroll_scrub" to "signature_thruster_shade",
            "system:media_scrubber" to "signature_media_shade",
            "system:scrub_gravity" to "signature_gravity_shade"
        )
        for ((token, expectedStyle) in tokens) {
            val resolved = LightspeedPreferences.resolveHudStyle(prefs, gestureActionKey = null, actionToken = token)
            assertEquals("Token $token should default to $expectedStyle", expectedStyle, resolved)
            assertTrue("Resolved style $resolved must be frameless shade", LightspeedPreferences.isFramelessShadeStyle(resolved))
        }
    }

    @Test
    fun threeFingerParserDetectsCoherentSwipesAndDiscoversTouchDevice() {
        val samplePl = """
            add device 1: /dev/input/event1
              name: "gpio-keys"
            add device 2: /dev/input/event4
              name: "fts_ts"
              events:
                ABS (0003): ABS_MT_POSITION_X : value 0, min 0, max 1080, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y : value 0, min 0, max 2400, fuzz 0, flat 0, resolution 0
        """.trimIndent()
        val info = ThreeFingerGestureParser.parseTouchscreenInfo(samplePl)
        assertNotNull(info)
        assertEquals("/dev/input/event4", info!!.first)
        assertTrue(info.second in 80..600)

        val parser = ThreeFingerGestureParser(minTravelUnits = 100, cooldownMs = 0L)
        // Land 3 fingers at y = 200
        val landLines = listOf(
            "EV_ABS ABS_MT_SLOT 0",
            "EV_ABS ABS_MT_TRACKING_ID 1",
            "EV_ABS ABS_MT_POSITION_X 00000100",
            "EV_ABS ABS_MT_POSITION_Y 000000c8",
            "EV_ABS ABS_MT_SLOT 1",
            "EV_ABS ABS_MT_TRACKING_ID 2",
            "EV_ABS ABS_MT_POSITION_X 00000200",
            "EV_ABS ABS_MT_POSITION_Y 000000c8",
            "EV_ABS ABS_MT_SLOT 2",
            "EV_ABS ABS_MT_TRACKING_ID 3",
            "EV_ABS ABS_MT_POSITION_X 00000300",
            "EV_ABS ABS_MT_POSITION_Y 000000c8",
            "EV_SYN SYN_REPORT 00000000"
        )
        for (l in landLines) {
            assertNull(parser.feedLine(l, Surface.ROTATION_0, 1000L))
        }

        // Move all 3 fingers down by +200 (0xc8 -> 0x190)
        val moveDownLines = listOf(
            "EV_ABS ABS_MT_SLOT 0",
            "EV_ABS ABS_MT_POSITION_Y 00000190",
            "EV_ABS ABS_MT_SLOT 1",
            "EV_ABS ABS_MT_POSITION_Y 00000190",
            "EV_ABS ABS_MT_SLOT 2",
            "EV_ABS ABS_MT_POSITION_Y 00000190"
        )
        for (l in moveDownLines) {
            assertNull(parser.feedLine(l, Surface.ROTATION_0, 1050L))
        }
        val detected = parser.feedLine("EV_SYN SYN_REPORT 00000000", Surface.ROTATION_0, 1050L)
        assertEquals(ThreeFingerDirection.DOWN, detected)
        // Must latch and not double-fire within the same chord
        assertNull(parser.feedLine("EV_SYN SYN_REPORT 00000000", Surface.ROTATION_0, 1060L))
    }

    @Test
    fun themeSwitchReusesCleanBackdropAndMaskedCaptureWaitsForSurfaceFlingerCommit() {
        // Liquid Jelly -> Glass Lava with an existing clean backdrop must NOT recapture while windows are visible
        assertFalse(
            DeckThemeManager.shouldRecaptureBackdropOnThemeTransition(
                nextBlurRadiusPx = DeckStylePresets.PRISM.windowBlurRadiusPx,
                nextPanelAlpha = DeckStylePresets.PRISM.panelAlpha,
                useScreenshotBlur = true,
                hasExistingBackdrop = true,
                forceRecapture = false
            )
        )
        // Material 3 -> Glass Lava (no existing backdrop) MUST trigger a masked capture
        assertTrue(
            DeckThemeManager.shouldRecaptureBackdropOnThemeTransition(
                nextBlurRadiusPx = DeckStylePresets.PRISM.windowBlurRadiusPx,
                nextPanelAlpha = DeckStylePresets.PRISM.panelAlpha,
                useScreenshotBlur = true,
                hasExistingBackdrop = false,
                forceRecapture = false
            )
        )
        // Switching to opaque Material 3 never recaptures
        assertFalse(
            DeckThemeManager.shouldRecaptureBackdropOnThemeTransition(
                nextBlurRadiusPx = DeckStylePresets.MATERIAL_3.windowBlurRadiusPx,
                nextPanelAlpha = DeckStylePresets.MATERIAL_3.panelAlpha,
                useScreenshotBlur = true,
                hasExistingBackdrop = false,
                forceRecapture = true
            )
        )
        // Masked capture wait plan enforces >= 3 vsync frames + SurfaceFlinger commit settle delay when hiding surfaces
        val maskedPlan = CentralCommandCaptureMaskHelper.resolveMaskedCaptureWaitPlan(
            didHideAnySurface = true,
            requestedFrameWaitCount = 2,
            extraPreDelayMs = 0L
        )
        assertTrue(maskedPlan.vsyncFrames >= CentralCommandCaptureMaskHelper.DEFAULT_MASKED_VSYNC_FRAMES)
        assertTrue(maskedPlan.postTraversalSettleMs >= CentralCommandCaptureMaskHelper.MIN_SURFACE_FLINGER_SETTLE_MS)

        // Pre-show capture (no visible Lightspeed hosts hidden) adds zero extra vsync/settle delay
        val preShowPlan = CentralCommandCaptureMaskHelper.resolveMaskedCaptureWaitPlan(
            didHideAnySurface = false,
            requestedFrameWaitCount = 3,
            extraPreDelayMs = 0L
        )
        assertEquals(0, preShowPlan.vsyncFrames)
        assertEquals(0L, preShowPlan.postTraversalSettleMs)
    }

    @Test
    fun telemetryHudOrientationHelperProjectsPortraitBoundsImmediatelyOnLandscapeExit() {
        // Exiting a landscape game (2400x1080 stale bounds) into portrait configuration
        val isLandscape = TelemetryHudOrientationHelper.resolveIsLandscape(
            boundsWidthPx = 2400,
            boundsHeightPx = 1080,
            configOrientation = Configuration.ORIENTATION_PORTRAIT
        )
        assertFalse(isLandscape)
        assertFalse(TelemetryHudOrientationHelper.boundsMatchLandscape(2400, 1080, targetLandscape = false))
        assertEquals(
            1080 to 2400,
            TelemetryHudOrientationHelper.resolveOrientedBoundsPx(2400, 1080, targetLandscape = false)
        )
        // Settled portrait bounds stay unchanged and report matched
        assertTrue(TelemetryHudOrientationHelper.boundsMatchLandscape(1080, 2400, targetLandscape = false))
        assertEquals(
            1080 to 2400,
            TelemetryHudOrientationHelper.resolveOrientedBoundsPx(1080, 2400, targetLandscape = false)
        )
    }

    @Test
    fun airlockStyleDefaultsToMeditativeAndListsMeditativeFirst() {
        val prefs = InMemorySharedPrefs()
        assertEquals(LightspeedPreferences.AIRLOCK_STYLE_MEDITATIVE, LightspeedPreferences.DEFAULT_AIRLOCK_STYLE)
        assertEquals(LightspeedPreferences.AIRLOCK_STYLE_MEDITATIVE, LightspeedPreferences.getAirlockStyle(prefs))
        assertEquals(LightspeedPreferences.AIRLOCK_STYLE_MEDITATIVE, LightspeedPreferences.AIRLOCK_STYLE_SPECS.first().id)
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
