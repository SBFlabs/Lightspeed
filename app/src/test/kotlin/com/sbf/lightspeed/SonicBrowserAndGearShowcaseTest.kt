package com.sbf.lightspeed

import com.sbf.lightspeed.system.BrowserSurfaceClassifier
import com.sbf.lightspeed.system.CockpitGearRepository
import com.sbf.lightspeed.system.UsageWindowEngine
import com.sbf.lightspeed.system.display.AirlockSessionEngine
import com.sbf.lightspeed.system.sonic.IsolationIntensityMixer
import com.sbf.lightspeed.system.sonic.SonicPrivilegedAudioPipeline
import com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SonicBrowserAndGearShowcaseTest {

    @Test
    fun `sonic silence detector skips pure zero and sub-threshold dither`() {
        val silent = ShortArray(64) { if (it % 2 == 0) 0 else 2 }
        assertTrue(SonicPrivilegedAudioPipeline.isPcmSilent(silent, silent.size))

        val active = ShortArray(64)
        active[31] = 18
        assertFalse(SonicPrivilegedAudioPipeline.isPcmSilent(active, active.size))
    }

    @Test
    fun `isolation mixer eliminates 99 to 100 percent background muffle cliff`() {
        val mixer = IsolationIntensityMixer()
        val red99NoSpeech = mixer.computeEffectiveBackgroundReduction(0.99f, speechPresence = 0.0f)
        val red100NoSpeech = mixer.computeEffectiveBackgroundReduction(1.00f, speechPresence = 0.0f)

        assertTrue("99% muffle should suppress >=97% background even in low speech ratio", red99NoSpeech >= 0.97f)
        assertEquals(1.0f, red100NoSpeech, 1e-4f)
        assertTrue("99% -> 100% step must be smooth (< 3% delta)", abs(red100NoSpeech - red99NoSpeech) < 0.03f)

        val dry = FloatArray(16) { 0.40f }
        val speech = FloatArray(16) { 0.12f }
        val out99 = FloatArray(16)
        val out100 = FloatArray(16)

        mixer.reset()
        mixer.vocalBoostLevel = 0.60f
        mixer.backgroundMuffleLevel = 0.99f
        mixer.mixHop(dry, speech, out99, 16)
        val air99 = mixer.highBandAirGain()

        mixer.reset()
        mixer.vocalBoostLevel = 0.60f
        mixer.backgroundMuffleLevel = 1.00f
        mixer.mixHop(dry, speech, out100, 16)
        val air100 = mixer.highBandAirGain()

        assertTrue("Output amplitude between 99% and 100% must not jump", abs(out100[0] - out99[0]) < 0.02f)
        assertTrue("High-band dry bleed at 100% muffle must stay tightly damped", air100 < 0.10f)
        assertTrue(abs(air100 - air99) < 0.03f)
    }

    @Test
    fun `sonic builtin non-MIT presets and Infinity custom profile cap`() {
        assertNotNull(SonicVoiceIsolationEngine.resolveBuiltinPresetLevels(SonicVoiceIsolationEngine.PRESET_CINEMA))
        assertNotNull(SonicVoiceIsolationEngine.resolveBuiltinPresetLevels(SonicVoiceIsolationEngine.PRESET_PODCAST))
        assertNotNull(SonicVoiceIsolationEngine.resolveBuiltinPresetLevels(SonicVoiceIsolationEngine.PRESET_GAMING))
        assertEquals(1.0f to 1.0f, SonicVoiceIsolationEngine.resolveBuiltinPresetLevels(SonicVoiceIsolationEngine.PRESET_MAX))

        // Free tier: 1 saved custom profile allowed; overwriting that 1 profile allowed; 2nd distinct blocked
        assertTrue(SonicVoiceIsolationEngine.canSaveCustomProfile(existingCount = 0, isExistingName = false, isInfinityUnlocked = false))
        assertTrue(SonicVoiceIsolationEngine.canSaveCustomProfile(existingCount = 1, isExistingName = true, isInfinityUnlocked = false))
        assertFalse(SonicVoiceIsolationEngine.canSaveCustomProfile(existingCount = 1, isExistingName = false, isInfinityUnlocked = false))
        assertTrue(SonicVoiceIsolationEngine.canSaveCustomProfile(existingCount = 4, isExistingName = false, isInfinityUnlocked = true))
    }

    @Test
    fun `browser surface classifier separates Custom Tabs, PWAs, and main browsers`() {
        assertEquals(
            BrowserSurfaceClassifier.SurfaceKind.CUSTOM_TAB,
            BrowserSurfaceClassifier.classify("com.brave.browser", "org.chromium.chrome.browser.customtabs.CustomTabActivity")
        )
        assertEquals(
            BrowserSurfaceClassifier.SurfaceKind.CUSTOM_TAB,
            BrowserSurfaceClassifier.classify("org.mozilla.fenix", "org.mozilla.fenix.customtabs.ExternalAppBrowserActivity")
        )
        assertEquals(
            BrowserSurfaceClassifier.SurfaceKind.PWA_WEBAPP,
            BrowserSurfaceClassifier.classify("com.android.chrome", "org.chromium.chrome.browser.webapps.WebappActivity")
        )
        assertEquals(
            BrowserSurfaceClassifier.SurfaceKind.PWA_WEBAPP,
            BrowserSurfaceClassifier.classify("org.chromium.webapk.a98f12c", "org.chromium.webapk.shell_apk.h2o.H2OMainActivity")
        )
        assertEquals(
            BrowserSurfaceClassifier.SurfaceKind.MAIN_APP_OR_BROWSER,
            BrowserSurfaceClassifier.classify("com.brave.browser", "com.google.android.apps.chrome.Main")
        )
    }

    @Test
    fun `airlock custom tab bypass does not allow sneaking into main browser without gating`() {
        val engine = AirlockSessionEngine()
        val customTabRes = engine.evaluateAppEvent(
            packageName = "com.brave.browser",
            className = "org.chromium.chrome.browser.customtabs.CustomTabActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 10_000L,
            bypassCustomTabs = true,
            bypassPwas = true
        )
        assertEquals(AirlockSessionEngine.Decision.SKIP_NOT_GATED, customTabRes.decision)

        // User taps "Open in Brave" from inside the Custom Tab -> main browser activity must still fire Airlock!
        val mainBrowserRes = engine.evaluateAppEvent(
            packageName = "com.brave.browser",
            className = "org.chromium.chrome.browser.ChromeTabbedActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 15_000L,
            bypassCustomTabs = true,
            bypassPwas = true
        )
        assertEquals(AirlockSessionEngine.Decision.SHOW, mainBrowserRes.decision)
    }

    @Test
    fun `screen time aggregateEvents excludes Custom Tabs and PWAs while keeping main browser time`() {
        val events = listOf(
            UsageWindowEngine.UsageEvt("com.brave.browser", UsageWindowEngine.EvtType.FOREGROUND, 1_000L, "org.chromium.chrome.browser.customtabs.CustomTabActivity"),
            UsageWindowEngine.UsageEvt("com.brave.browser", UsageWindowEngine.EvtType.BACKGROUND, 5_000L, "org.chromium.chrome.browser.customtabs.CustomTabActivity"),
            UsageWindowEngine.UsageEvt("com.brave.browser", UsageWindowEngine.EvtType.FOREGROUND, 6_000L, "org.chromium.chrome.browser.ChromeTabbedActivity"),
            UsageWindowEngine.UsageEvt("com.brave.browser", UsageWindowEngine.EvtType.BACKGROUND, 16_000L, "org.chromium.chrome.browser.ChromeTabbedActivity"),
            UsageWindowEngine.UsageEvt("org.chromium.webapk.xyz", UsageWindowEngine.EvtType.FOREGROUND, 17_000L, "org.chromium.webapk.H2OMainActivity"),
            UsageWindowEngine.UsageEvt("org.chromium.webapk.xyz", UsageWindowEngine.EvtType.BACKGROUND, 20_000L, "org.chromium.webapk.H2OMainActivity")
        )
        val usage = UsageWindowEngine.aggregateEvents(
            events = events,
            startMs = 0L,
            endMs = 25_000L,
            excludedEventPredicate = { pkg, cls ->
                BrowserSurfaceClassifier.shouldExcludeFromScreenTime(pkg, cls, excludeCustomTabs = true, excludePwas = true)
            }
        )
        assertEquals(10_000L, usage["com.brave.browser"])
        assertFalse(usage.containsKey("org.chromium.webapk.xyz"))
    }

    @Test
    fun `day 1 default first gear set outer ring showcases flagship Lightspeed tools and watchdogs`() {
        val showcase = CockpitGearRepository.DEFAULT_SHOWCASE_OUTER_SYSTEM_ACTIONS
        assertTrue(showcase.contains("system:flashlight"))
        assertTrue(showcase.contains("system:culprit_hunter"))
        assertTrue(showcase.contains("system:refueling_bay"))
        assertTrue(showcase.contains("system:sonic_deck"))
        assertTrue(showcase.contains("system:vista_deck"))
        assertTrue(showcase.contains("system:touch_lock"))
        assertTrue(showcase.contains("system:perimeter_watchdog"))
        assertTrue(showcase.contains("system:core_watchdog"))
        assertTrue(showcase.contains("system:battery_exemption"))
        assertTrue(showcase.contains("system:native_battery_settings"))
        assertTrue(showcase.contains("system:screenshot"))
        assertEquals("system:core_watchdog", showcase.first())
        assertEquals("system:flashlight", showcase.last())
        assertTrue(CockpitGearRepository.SHIZUKU_AND_FORK_CANDIDATES.contains("com.hamondev.shevery"))
        assertFalse(CockpitGearRepository.SHIZUKU_AND_FORK_CANDIDATES.contains("one.jwr.interstellar"))
        assertTrue(CockpitGearRepository.APP_STORE_AND_OBTAINIUM_FORK_CANDIDATES.contains("dev.bikram.obtainx"))
        assertTrue(CockpitGearRepository.COMMUNITY_APP_STORE_CANDIDATES.contains("app.accrescent.client"))
    }

    @Test
    fun `cockpit gear swipe cancel matches Category Cruise physical edge exit independent of deflector offset`() {
        val d = 3.0f
        // Samsung right deflector offset 15dp inward (touchDown at flankDist=20dp); thumb wobbles to deltaX=6dp (flankDist=26dp):
        // Old logic canceled at deltaX < 10dp; new logic must NOT cancel until physical edge <= 14dp or reverse <= -10dp!
        assertFalse(shouldCancelCockpitGearSwipe(flankDistancePx = 26f * d, deltaXPx = 6f * d, density = d))
        // Returning all the way to the physical bezel (flankDistance <= 14dp) cancels cleanly:
        assertTrue(shouldCancelCockpitGearSwipe(flankDistancePx = 13f * d, deltaXPx = -7f * d, density = d))
        // Wider Outer Ring corridor (up to 62dp with 8dp return hysteresis):
        assertEquals(0, resolveCockpitGearRingFromDepth(deltaXPx = 56f * d, previousRing = 0, density = d))
        assertEquals(1, resolveCockpitGearRingFromDepth(deltaXPx = 64f * d, previousRing = 0, density = d))
        assertEquals(1, resolveCockpitGearRingFromDepth(deltaXPx = 56f * d, previousRing = 1, density = d))
        assertEquals(0, resolveCockpitGearRingFromDepth(deltaXPx = 52f * d, previousRing = 1, density = d))
    }
}
