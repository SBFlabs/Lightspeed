package com.sbf.lightspeed

import android.Manifest
import com.sbf.lightspeed.search.SearchWeatherEngine
import com.sbf.lightspeed.search.extractWeatherDetailMetrics
import com.sbf.lightspeed.system.LightspeedAppHygiene
import com.sbf.lightspeed.system.LightspeedHudThemeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Pass5HybridDeflectorSearchCulpritTest {

    @Test
    fun hybridHudAccentContrastFloorLiftsDimAccent() {
        val darkPanel = 0xFF141824.toInt()
        val dimGrayAccent = 0xFF3A3F4B.toInt()
        assertTrue(LightspeedHudThemeHelper.contrastRatio(dimGrayAccent, darkPanel) < 3.5f)

        val lifted = LightspeedHudThemeHelper.enforceHudAccentContrast(dimGrayAccent, darkPanel)
        assertTrue(
            "Expected lifted accent to meet >= 3.5:1 contrast floor",
            LightspeedHudThemeHelper.contrastRatio(lifted, darkPanel) >= 3.5f
        )

        val brightCyan = 0xFF38BDF8.toInt()
        assertEquals(brightCyan, LightspeedHudThemeHelper.enforceHudAccentContrast(brightCyan, darkPanel))
    }

    @Test
    fun oldAppsExcludesNonLaunchableOemPluginsGoodLockAndFontPacks() {
        // Non-launchable OEM plugin
        assertTrue(
            LightspeedAppHygiene.shouldExcludeFromOldAppsWarning(
                packageName = "com.example.oem.plugin",
                selfPackageName = "com.sbf.lightspeed.nightly",
                isSystemApp = false,
                isUpdatedSystemApp = false,
                isEnabled = true,
                hasLauncherActivity = false
            )
        )
        // Good Lock module (even if launchable)
        assertTrue(
            LightspeedAppHygiene.shouldExcludeFromOldAppsWarning(
                packageName = "com.samsung.android.homeup",
                selfPackageName = "com.sbf.lightspeed.nightly",
                isSystemApp = false,
                isUpdatedSystemApp = false,
                isEnabled = true,
                hasLauncherActivity = true
            )
        )
        // Font pack
        assertTrue(
            LightspeedAppHygiene.shouldExcludeFromOldAppsWarning(
                packageName = "com.monotype.android.font.samsungone",
                selfPackageName = "com.sbf.lightspeed.nightly",
                isSystemApp = false,
                isUpdatedSystemApp = false,
                isEnabled = true,
                hasLauncherActivity = true
            )
        )
        // Resource overlay (RRO)
        assertTrue(
            LightspeedAppHygiene.shouldExcludeFromOldAppsWarning(
                packageName = "com.custom.theme.pack",
                selfPackageName = "com.sbf.lightspeed.nightly",
                isSystemApp = false,
                isUpdatedSystemApp = false,
                isEnabled = true,
                hasLauncherActivity = true,
                isResourceOverlay = true
            )
        )
        // Normal stale launchable user app MUST remain eligible
        assertFalse(
            LightspeedAppHygiene.shouldExcludeFromOldAppsWarning(
                packageName = "org.example.oldgame",
                selfPackageName = "com.sbf.lightspeed.nightly",
                isSystemApp = false,
                isUpdatedSystemApp = false,
                isEnabled = true,
                hasLauncherActivity = true
            )
        )
    }

    @Test
    fun privacyRubricAppliesDeductionsCriticalCapAndMute() {
        val singleCritical = LightspeedPrivacyProfiler.evaluatePrivacyRubric(
            LightspeedPrivacyProfiler.RubricInputs(
                requestedPermissions = setOf(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO),
                grantedPermissions = setOf(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO),
                isFirewallBlocked = false,
                isFirewallEnforced = false
            )
        )
        // 100 - 15 (internet) - 18 (mic) = 67, capped at 45 due to 1 critical FAIL
        assertEquals(LightspeedPrivacyProfiler.CRITICAL_CAP_SINGLE, singleCritical.score)
        assertEquals(LightspeedPrivacyProfiler.CRITICAL_CAP_SINGLE, singleCritical.criticalCapApplied)

        // Muting the critical mic finding removes both its deduction and the critical cap
        val mutedCritical = LightspeedPrivacyProfiler.evaluatePrivacyRubric(
            LightspeedPrivacyProfiler.RubricInputs(
                requestedPermissions = setOf(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO),
                grantedPermissions = setOf(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO),
                isFirewallBlocked = false,
                isFirewallEnforced = false,
                mutedCheckIds = setOf("mic")
            )
        )
        assertEquals(85, mutedCritical.score)
        assertNull(mutedCritical.criticalCapApplied)
        assertEquals(
            PrivacyCheckStatus.MUTED,
            mutedCritical.checks.first { it.id == "mic" }.status
        )

        // Two unmuted critical FAILs trigger multi-critical cap (25)
        val multiCritical = LightspeedPrivacyProfiler.evaluatePrivacyRubric(
            LightspeedPrivacyProfiler.RubricInputs(
                requestedPermissions = setOf(
                    Manifest.permission.INTERNET,
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_SMS
                ),
                grantedPermissions = setOf(
                    Manifest.permission.INTERNET,
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_SMS
                ),
                isFirewallBlocked = false,
                isFirewallEnforced = false
            )
        )
        assertEquals(LightspeedPrivacyProfiler.CRITICAL_CAP_MULTIPLE, multiCritical.score)
        assertEquals(LightspeedPrivacyProfiler.CRITICAL_CAP_MULTIPLE, multiCritical.criticalCapApplied)
    }

    @Test
    fun weatherDetailMetricsMapsAllParsedFieldsAndHandlesOfflineTier() {
        val richSnap = SearchWeatherEngine.WeatherSnapshot(
            tempLabel = "24°",
            subtitle = "Clear · Cairo",
            isNight = false,
            isTwilight = false,
            isCloudy = false,
            date = LocalDate.of(2026, 12, 6),
            hijriLabel = "26 Jumada II",
            tier = SearchWeatherEngine.WeatherTier.TIER1_BREEZY_PROVIDER,
            providerLabel = "Breezy Weather",
            details = SearchWeatherEngine.WeatherDetails(
                feelsLikeLabel = "25°",
                hiLabel = "27°",
                loLabel = "16°",
                humidityPct = 42,
                windLabel = "12 km/h",
                precipProbPct = 10,
                uvIndexLabel = "5",
                pressureLabel = "1015 hPa",
                dewPointLabel = "11°",
                visibilityLabel = "10 km",
                aqiLabel = "32"
            )
        )
        val metrics = extractWeatherDetailMetrics(richSnap)
        assertEquals(10, metrics.size)
        assertEquals("27° / 16°", metrics.first { it.labelResId == R.string.search_weather_hi_lo }.value)
        assertEquals("42%", metrics.first { it.labelResId == R.string.search_weather_humidity }.value)

        val offlineSnap = SearchWeatherEngine.WeatherSnapshot(
            tempLabel = null,
            subtitle = "Clear evening",
            isNight = true,
            isTwilight = false,
            isCloudy = false,
            date = LocalDate.of(2026, 12, 6),
            hijriLabel = "26 Jumada II",
            tier = SearchWeatherEngine.WeatherTier.TIER3_OFFLINE
        )
        assertTrue(extractWeatherDetailMetrics(offlineSnap).isEmpty())
    }
}
