package com.sbf.lightspeed

import com.sbf.lightspeed.search.OverscrollSlot
import com.sbf.lightspeed.search.SearchSlotConfig
import com.sbf.lightspeed.system.LightspeedPreferencesDefaults
import com.sbf.lightspeed.system.RecentsCardMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3RecentsAndOverscrollTest {

    @Test
    fun xosLauncherHeaderOnlyNodeWithoutDismissActionSynthesizesSwipeUpTarget() {
        // Reproduces Infinix Android 16 XOSLauncher Blackbox dump:
        // "Brawl Stars" TextView header (small height, dismiss=false) with no card-sized ancestor.
        val header = RecentsCardMatcher.NodeCandidate(
            index = 3,
            text = "Brawl Stars",
            contentDescription = null,
            dismissTargetKey = null,
            boundsLeft = 360,
            boundsTop = 410,
            boundsRight = 720,
            boundsBottom = 468,
            isVisibleToUser = true
        )
        val selection = RecentsCardMatcher.selectTarget(
            candidates = listOf(header),
            targetLabel = "Brawl Stars",
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue("Expected SwipeUpCardTarget, got $selection", selection is RecentsCardMatcher.Selection.SwipeUpCardTarget)
        val swipe = selection as RecentsCardMatcher.Selection.SwipeUpCardTarget
        assertEquals(3, swipe.candidateIndex)
        assertTrue("Swipe X should stay near header center", swipe.centerX in 400..680)
        assertTrue("Swipe Y should target thumbnail body below header", swipe.centerY in 720..1728)
    }

    @Test
    fun bottomDockIconWithoutDismissActionIsRejected() {
        val dockIcon = RecentsCardMatcher.NodeCandidate(
            index = 9,
            text = "Brawl Stars",
            contentDescription = null,
            dismissTargetKey = null,
            boundsLeft = 200,
            boundsTop = 2120,
            boundsRight = 360,
            boundsBottom = 2280,
            isVisibleToUser = true
        )
        val selection = RecentsCardMatcher.selectTarget(
            candidates = listOf(dockIcon),
            targetLabel = "Brawl Stars",
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue("Bottom dock icon must not be swiped as a Recents card", selection is RecentsCardMatcher.Selection.NotFound)
    }

    @Test
    fun ancestorCardBoundsArePreferredOverSmallHeaderNode() {
        val headerWithCardAncestor = RecentsCardMatcher.NodeCandidate(
            index = 4,
            text = "Brawl Stars",
            contentDescription = null,
            dismissTargetKey = null,
            boundsLeft = 360,
            boundsTop = 360,
            boundsRight = 700,
            boundsBottom = 412,
            isVisibleToUser = true,
            cardBoundsLeft = 180,
            cardBoundsTop = 350,
            cardBoundsRight = 900,
            cardBoundsBottom = 1750
        )
        val selection = RecentsCardMatcher.selectTarget(
            candidates = listOf(headerWithCardAncestor),
            targetLabel = "Brawl Stars",
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue(selection is RecentsCardMatcher.Selection.SwipeUpCardTarget)
        val swipe = selection as RecentsCardMatcher.Selection.SwipeUpCardTarget
        assertEquals(540, swipe.centerX)
        assertEquals(1050, swipe.centerY)
    }

    @Test
    fun overscrollDefaultsDifferForExistingUsersVsBrandNewInstalls() {
        // Existing users (unset prefs): Top = Search Hub, Bottom = Central Command
        assertEquals(
            OverscrollSlot.SearchHub,
            SearchSlotConfig.decode(null, OverscrollSlot.SearchHub)
        )
        assertEquals(
            OverscrollSlot.CentralCommand,
            SearchSlotConfig.decode(null, OverscrollSlot.CentralCommand)
        )

        // Brand-new installs (written once in initializeDefaults): Top = Central Command, Bottom = Search Hub
        assertEquals(
            OverscrollSlot.CentralCommand,
            SearchSlotConfig.decode(LightspeedPreferencesDefaults.FRESH_INSTALL_OVERSCROLL_TOP_SLOT, OverscrollSlot.SearchHub)
        )
        assertEquals(
            OverscrollSlot.SearchHub,
            SearchSlotConfig.decode(LightspeedPreferencesDefaults.FRESH_INSTALL_OVERSCROLL_BOTTOM_SLOT, OverscrollSlot.CentralCommand)
        )
    }
}
