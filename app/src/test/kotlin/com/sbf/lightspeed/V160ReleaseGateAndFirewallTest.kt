package com.sbf.lightspeed

import com.sbf.lightspeed.system.NightlyFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V160ReleaseGateAndFirewallTest {

    @Test
    fun searchHubGraduatedFromNightlyGate() {
        assertFalse(NightlyFeatures.IS_SEARCH_HUB_TAGGED_NIGHTLY)
        assertTrue(NightlyFeatures.isSearchHubEnabled)

        val inventory = NightlyFeatures.getNightlyFeatureInventory()
        val searchHub = inventory.firstOrNull { it.name == "Search Hub" }
        assertNotNull(searchHub)
        assertFalse(searchHub!!.isNightlyOnly)
        assertEquals("STABLE", searchHub.badge)

        val widgetStack = inventory.firstOrNull { it.name == "Home Screen Widget Stack" }
        val folderWidget = inventory.firstOrNull { it.name == "Home Screen Folder Widget" }
        assertTrue(widgetStack?.isNightlyOnly == true)
        assertTrue(folderWidget?.isNightlyOnly == true)
    }

    @Test
    fun devDebugQuickTogglesGraduatedToStable() {
        assertFalse(NightlyFeatures.IS_DEV_DEBUG_TOGGLES_TAGGED_NIGHTLY)
        assertTrue(NightlyFeatures.isDevDebugTogglesEnabled)
        assertTrue(NightlyFeatures.IS_WIFI_BAND_LOCK_TAGGED_NIGHTLY)

        val inventory = NightlyFeatures.getNightlyFeatureInventory()
        val devDebug = inventory.firstOrNull { it.name == "Shizuku Dev & Debug Quick Toggles" }
        assertNotNull(devDebug)
        assertFalse(devDebug!!.isNightlyOnly)
        assertEquals("STABLE", devDebug.badge)

        val wifiBand = inventory.firstOrNull { it.name == "Shizuku Wi-Fi Band Lock" }
        assertTrue(wifiBand?.isNightlyOnly == true)
    }

    @Test
    fun netAndLanFirewallApiGatingMatchesOsSupport() {
        assertFalse(LightspeedCruiseHudPods.isNetFirewallSupported(30))
        assertTrue(LightspeedCruiseHudPods.isNetFirewallSupported(31))
        assertTrue(LightspeedCruiseHudPods.isNetFirewallSupported(36))

        assertFalse(LightspeedCruiseHudPods.isLanFirewallSupported(31))
        assertFalse(LightspeedCruiseHudPods.isLanFirewallSupported(35))
        assertFalse(LightspeedCruiseHudPods.isLanFirewallSupported(36))
        assertTrue(LightspeedCruiseHudPods.isLanFirewallSupported(37))
    }

    @Test
    fun restoreAllPlanFiltersInvalidPackagesAndRespectsApiSupport() {
        val pkgRegex = Regex("^[a-zA-Z0-9_.]+$")
        val planA16 = LightspeedFirewallEngine.buildFirewallRestorePlan(
            netBlocked = setOf("com.example.one", "bad;pkg"),
            lanBlocked = setOf("com.example.two"),
            netSupported = true,
            lanSupported = true,
            isPackageValid = { pkgRegex.matches(it) }
        )
        assertEquals(listOf("com.example.one"), planA16.netPackagesToGrant)
        assertEquals(listOf("com.example.two"), planA16.lanPackagesToGrant)
        assertEquals(setOf("bad;pkg"), planA16.invalidPackagesToDrop)

        val planA15 = LightspeedFirewallEngine.buildFirewallRestorePlan(
            netBlocked = setOf("com.example.one"),
            lanBlocked = setOf("com.example.two"),
            netSupported = true,
            lanSupported = false,
            isPackageValid = { pkgRegex.matches(it) }
        )
        assertEquals(listOf("com.example.one"), planA15.netPackagesToGrant)
        assertTrue(planA15.lanPackagesToGrant.isEmpty())
    }
}
