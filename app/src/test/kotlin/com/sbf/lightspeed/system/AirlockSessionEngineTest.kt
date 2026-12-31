package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.display.AirlockSessionEngine
import com.sbf.lightspeed.system.display.AirlockSessionEngine.Decision
import com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent
import com.sbf.lightspeed.system.display.AirlockSessionEngine.UsageOpenEvent.EventKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AirlockSessionEngineTest {

    private lateinit var engine: AirlockSessionEngine

    private val yt = "com.google.android.youtube"
    private val brawl = "com.supercell.brawlstars"
    private val chrome = "com.android.chrome"
    private val min = 60_000L

    @Before
    fun setUp() {
        engine = AirlockSessionEngine()
    }

    // -------------------------------------------------------------------------
    // 1(a). Notification shade false-trigger scenarios
    // -------------------------------------------------------------------------

    @Test
    fun notificationShadePullAndDismissAfter15MinNeverRetriggersAirlock() {
        // User opens YouTube and proceeds at t = 1m
        val first = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 1 * min
        )
        assertEquals(Decision.SHOW, first.decision)
        engine.onOverlayShown(yt, 1 * min)
        engine.onProceed(yt, 1 * min + 5_000L)

        // 15 minutes later (past 10-min grace), user pulls down notification shade
        val t16 = 16 * min
        engine.onNotificationShadeEvent(nowMs = t16, isRecents = false)

        // Some OEMs emit a spurious launcher window event during shade pull/collapse
        engine.onLauncherWindowEvent(
            isFullScreen = true,
            fromNonFullscreenResolve = false,
            originalEventPkg = "com.sec.android.app.launcher",
            nowMs = t16 + 120L
        )

        // User closes shade and YouTube regains focus
        val afterShade = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.WatchWhileActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = t16 + 400L
        )
        assertEquals(Decision.SKIP_CONTINUOUS_SESSION, afterShade.decision)
    }

    @Test
    fun notificationShadeThenSwitchingToAnotherRealAppEndsSessionProperly() {
        engine.onProceed(yt, 1 * min)
        engine.onNotificationShadeEvent(nowMs = 2 * min, isRecents = false)

        // User taps a Chrome notification from the shade
        val chromeEvt = engine.evaluateAppEvent(
            packageName = chrome,
            className = "org.chromium.chrome.browser.ChromeTabbedActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min + 500L
        )
        assertEquals(Decision.SKIP_NOT_GATED, chromeEvt.decision)
        assertEquals(chrome, engine.activeForegroundApp)

        // 12 minutes later (past 10-min grace), user returns to YouTube -> MUST show Airlock
        val returnYt = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 15 * min
        )
        assertEquals(Decision.SHOW, returnYt.decision)
    }

    // -------------------------------------------------------------------------
    // 1(b). YouTube 10+ minute fullscreen exit & orientation change scenarios
    // -------------------------------------------------------------------------

    @Test
    fun exitingYouTubeFullscreenAfter15MinutesWithMidRotationLauncherGlimpseNeverTriggers() {
        // User opens YouTube and taps Proceed at t = 1m
        engine.onProceed(yt, 1 * min)

        // 15 minutes pass while watching fullscreen landscape video (no window events)
        val t16 = 16 * min

        // User taps exit fullscreen -> YouTube rotates landscape -> portrait.
        // Mid-rotation, a non-fullscreen resolve momentarily sees the occluded Home launcher.
        engine.onLauncherWindowEvent(
            isFullScreen = false,
            fromNonFullscreenResolve = true,
            originalEventPkg = yt,
            nowMs = t16
        )

        // YouTube settles in portrait and emits TYPE_WINDOW_STATE_CHANGED
        val portraitEvent = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.apps.youtube.app.watchwhile.MainActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = t16 + 180L
        )
        assertEquals(Decision.SKIP_CONTINUOUS_SESSION, portraitEvent.decision)
        assertTrue(portraitEvent.shouldPersistGrace)
    }

    @Test
    fun sameForegroundAppOrientationOrActivityChangeNeverRetriggersEvenWithoutPriorProceed() {
        // Simulate service reconnect while user is already inside YouTube
        engine.noteRealForegroundApp(yt, className = "com.google.android.youtube.WatchWhileActivity", nowMs = 1 * min)

        val afterRotate = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.WatchWhileActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 20 * min
        )
        assertEquals(Decision.SKIP_SAME_FOREGROUND_APP, afterRotate.decision)
    }

    // -------------------------------------------------------------------------
    // 1(c). Carrier SIM popup / Class 0 flash SMS / SIM Toolkit over Brawl Stars
    // -------------------------------------------------------------------------

    @Test
    fun simToolkitAndClassZeroFlashSmsOverBrawlStarsNeverTriggersAirlockOnReturn() {
        // User launches Brawl Stars and taps Proceed at t = 1m
        engine.onProceed(brawl, 1 * min)

        // 20 minutes into gameplay, carrier SIM Toolkit popup appears (even reporting isFullScreen = true)
        val t21 = 21 * min
        val stkResult = engine.evaluateAppEvent(
            packageName = "com.android.stk",
            className = "com.android.stk.StkDialogActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = t21
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, stkResult.decision)

        // MediaTek / Samsung SIM Toolkit variants
        assertEquals(
            Decision.SKIP_TRANSIENT_OVERLAY,
            engine.evaluateAppEvent(
                packageName = "com.mediatek.stk",
                className = "com.mediatek.stk.StkDialogActivity",
                isFullScreen = true,
                isOverlayEvent = false,
                isGated = false,
                isInteractiveAndUnlocked = true,
                nowMs = t21 + 500L
            ).decision
        )

        // Class 0 Flash SMS hosted inside OEM messaging app
        val flashSmsResult = engine.evaluateAppEvent(
            packageName = "com.samsung.android.messaging",
            className = "com.android.mms.ui.ClassZeroActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = t21 + 1_000L
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, flashSmsResult.decision)

        // Carrier USSD / telephony popup
        val ussdResult = engine.evaluateAppEvent(
            packageName = "com.android.phone",
            className = "com.android.phone.UssdAlertActivity",
            isFullScreen = false,
            isOverlayEvent = false,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = t21 + 1_500L
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, ussdResult.decision)

        // User dismisses popup -> Brawl Stars regains focus after 20+ minutes -> MUST NOT trigger Airlock
        val returnToGame = engine.evaluateAppEvent(
            packageName = brawl,
            className = "com.supercell.titan.GameApp",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = t21 + 2_500L
        )
        assertEquals(Decision.SKIP_CONTINUOUS_SESSION, returnToGame.decision)
    }

    @Test
    fun transientClassifierIdentifiesSimCarrierAndDialogPopupsWithoutBlockingRealApps() {
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.android.stk", "StkDialogActivity", true))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.qualcomm.qti.stk", "", true))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.android.cellbroadcastreceiver", "", true))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.android.mms", "ClassZeroActivity", true))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.google.android.gms", "SignInDialog", false))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.samsung.android.game.gametools", "", false))
        assertTrue(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.transsion.smartpanel", "", false))

        // Real user apps in fullscreen must NOT be classified as transient
        assertFalse(AirlockSessionEngine.isTransientSystemOverlayOrDialog(yt, "WatchWhileActivity", true))
        assertFalse(AirlockSessionEngine.isTransientSystemOverlayOrDialog(brawl, "GameApp", true))
        assertFalse(AirlockSessionEngine.isTransientSystemOverlayOrDialog("com.samsung.android.messaging", "ConversationListActivity", true))
    }

    // -------------------------------------------------------------------------
    // Legitimate triggers, grace, lock/unlock, abort cooldown
    // -------------------------------------------------------------------------

    @Test
    fun screenLockAndUnlockAfterGraceTriggersAirlockCleanly() {
        engine.onProceed(yt, 1 * min)
        engine.onScreenLocked(nowMs = 2 * min)

        // Unlocking 15 minutes later directly into YouTube -> MUST trigger Airlock
        val afterUnlock = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 17 * min
        )
        assertEquals(Decision.SHOW, afterUnlock.decision)
    }

    @Test
    fun longGameSessionThenBriefScreenLockStaysWithinGraceOnUnlock() {
        // User opens Brawl Stars and proceeds at t = 1m
        engine.onProceed(brawl, 1 * min)

        // Plays continuously for 12 minutes (> 10m grace) with zero intermediate window events,
        // then locks the screen at t = 13m. Grace must be stamped at lock time (13m).
        val stampedPkg = engine.onScreenLocked(nowMs = 13 * min)
        assertEquals(brawl, stampedPkg)
        assertEquals(13 * min, engine.getGraceTimestamp(brawl))

        // Unlocks 2 minutes later (t = 15m, well within 10m grace from lock) -> must NOT fire Airlock
        val briefUnlock = engine.evaluateAppEvent(
            packageName = brawl,
            className = "com.supercell.titan.GameApp",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 15 * min,
            gracePeriodMs = 10 * min
        )
        assertEquals(Decision.SKIP_WITHIN_GRACE, briefUnlock.decision)

        // Locking again at t = 16m and unlocking 11 minutes later (t = 27m) -> MUST fire Airlock
        engine.onScreenLocked(nowMs = 16 * min)
        val afterGraceUnlock = engine.evaluateAppEvent(
            packageName = brawl,
            className = "com.supercell.titan.GameApp",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 27 * min,
            gracePeriodMs = 10 * min
        )
        assertEquals(Decision.SHOW, afterGraceUnlock.decision)
    }

    @Test
    fun genuineHomeExitAndReopenAfterGraceTriggersAirlock() {
        engine.onProceed(yt, 1 * min)
        engine.onSystemHomeOrRecentsPressed(clearSession = true, nowMs = 2 * min)

        // Reopening within 10-min grace -> skipped
        val quickReopen = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 5 * min
        )
        assertEquals(Decision.SKIP_WITHIN_GRACE, quickReopen.decision)

        // Go home again at t = 6m, then reopen at t = 17m (> 10-min grace) -> SHOW
        engine.onSystemHomeOrRecentsPressed(clearSession = true, nowMs = 6 * min)
        val lateReopen = engine.evaluateAppEvent(
            packageName = yt,
            className = "com.google.android.youtube.HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 17 * min
        )
        assertEquals(Decision.SHOW, lateReopen.decision)
    }

    @Test
    fun abortClearsGraceAndEnforcesShortCooldown() {
        engine.onProceed(yt, 1 * min)
        engine.onAbort(yt, 2 * min)

        // Trailing event while the aborted app is still closing (<1.2s) is absorbed
        val duringCooldown = engine.evaluateAppEvent(
            packageName = yt,
            className = "HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min + 500L
        )
        assertEquals(Decision.SKIP_ABORT_COOLDOWN, duringCooldown.decision)

        // Once close cooldown elapses, reopening triggers Airlock immediately
        val afterCooldown = engine.evaluateAppEvent(
            packageName = yt,
            className = "HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min + 1_600L
        )
        assertEquals(Decision.SHOW, afterCooldown.decision)
    }

    @Test
    fun rapidReopenAfterAbortAndHomeReturnNeverBypassesAirlock() {
        val plusMessenger = "org.telegram.plus"
        engine.onOverlayShown(plusMessenger, 10_000L)
        engine.onAbort(plusMessenger, 10_200L)

        // App closes and user lands on Home launcher 250ms later
        engine.onLauncherWindowEvent(
            isFullScreen = true,
            fromNonFullscreenResolve = false,
            originalEventPkg = "com.sec.android.app.launcher",
            nowMs = 10_450L
        )

        // User immediately reopens Plus Messenger 200ms after landing on Home
        val rapidReopen = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.LaunchActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 10_650L
        )
        assertEquals(Decision.SHOW, rapidReopen.decision)
    }

    @Test
    fun nativeCopyToastAndClipboardOverlayNeverTriggerOrBreakAirlock() {
        val plusMessenger = "org.telegram.plus"
        engine.onProceed(plusMessenger, 1 * min)

        val samsungClipboard = engine.evaluateAppEvent(
            packageName = "com.samsung.android.content.clipboard",
            className = "android.widget.LinearLayout",
            isFullScreen = false,
            isOverlayEvent = true,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, samsungClipboard.decision)

        val nativeToast = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "android.widget.Toast\$TN",
            isFullScreen = false,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min + 500L
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, nativeToast.decision)

        val inAppWidgetPopup = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "android.widget.LinearLayout",
            isFullScreen = false,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min + 800L
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, inAppWidgetPopup.decision)
        assertEquals(plusMessenger, engine.activeAuthorizedSessionPkg)
    }

    @Test
    fun chatBubbleBypassSkipsFloatingBubbleWhileGatingMainApp() {
        val plusMessenger = "org.telegram.plus"
        val bubbleRes = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.BubbleActivity",
            isFullScreen = false,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 1 * min,
            bypassChatBubbles = true
        )
        assertEquals(Decision.SKIP_NOT_GATED, bubbleRes.decision)

        val mainAppRes = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.LaunchActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 1 * min + 2_000L,
            bypassChatBubbles = true
        )
        assertEquals(Decision.SHOW, mainAppRes.decision)
    }

    @Test
    fun gatedAppPreLaunchNonActivityWindowAndCancelledShowDebounceNeverBypassAirlock() {
        val plusMessenger = "org.telegram.plus"

        // Case 1: User taps Plus Messenger (or a notification) and a non-fullscreen container
        // event (e.g. FrameLayout) hits noteRealForegroundApp(..., isGated = true) before
        // LaunchActivity settles. Must NOT pre-mark activeForegroundApp or bypass Airlock.
        engine.noteRealForegroundApp(
            packageName = plusMessenger,
            className = "android.widget.FrameLayout",
            isFullScreen = false,
            nowMs = 1 * min,
            isGated = true
        )
        val firstLaunch = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.LaunchActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 1 * min + 80L
        )
        assertEquals(Decision.SHOW, firstLaunch.decision)

        // Case 2: Suppose the 85ms debounced show() was cancelled/aborted during a notification
        // shade collapse race before onProceed() ever happened. The follow-up LaunchActivity
        // event must STILL return Decision.SHOW instead of SKIP_SAME_FOREGROUND_APP.
        val retryAfterCancelledShow = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.LaunchActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 1 * min + 250L
        )
        assertEquals(Decision.SHOW, retryAfterCancelledShow.decision)

        // Once the user actually Proceeds, subsequent intra-app events stay authorized.
        engine.onOverlayShown(plusMessenger, 1 * min + 300L)
        engine.onProceed(plusMessenger, 1 * min + 5_300L)
        val intraAppAfterProceed = engine.evaluateAppEvent(
            packageName = plusMessenger,
            className = "org.telegram.ui.LaunchActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 2 * min
        )
        assertEquals(Decision.SKIP_CONTINUOUS_SESSION, intraAppAfterProceed.decision)
    }

    // -------------------------------------------------------------------------
    // 3. Rolling 24-hour open count & classic 5-bar tally math
    // -------------------------------------------------------------------------

    @Test
    fun rolling24hOpenCountDeduplicatesIntraAppAndTransientEvents() {
        val now = 48L * 3_600_000L
        val start = now - AirlockSessionEngine.ROLLING_WINDOW_24H_MS
        val events = listOf(
            // Outside 24h window -> must be ignored
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start - 60_000L),
            // Open #1 (with intra-app activity transition + SIM popup + return -> still 1 open)
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 1 * min, "HomeActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 2 * min, "WatchWhileActivity"),
            UsageOpenEvent("com.android.stk", EventKind.ACTIVITY_RESUMED, start + 3 * min, "StkDialogActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 4 * min, "WatchWhileActivity"),
            // Switch to Chrome, then back to YouTube -> Open #2
            UsageOpenEvent(chrome, EventKind.ACTIVITY_RESUMED, start + 10 * min),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 15 * min),
            // Screen off, then unlock directly into YouTube -> Open #3
            UsageOpenEvent("", EventKind.SESSION_BOUNDARY, start + 20 * min),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 30 * min)
        )

        val count = AirlockSessionEngine.countRollingOpens(
            events = events,
            targetPkg = yt,
            windowStartMs = start,
            windowEndMs = now
        )
        assertEquals(3, count)
    }

    @Test
    fun tallySpecComputesClassicFiveBarGroupsAndOverflow() {
        assertEquals(AirlockSessionEngine.TallySpec(0, 0, 0, 0), AirlockSessionEngine.computeTallySpec(0))
        assertEquals(AirlockSessionEngine.TallySpec(4, 0, 4, 0), AirlockSessionEngine.computeTallySpec(4))
        assertEquals(AirlockSessionEngine.TallySpec(5, 1, 0, 0), AirlockSessionEngine.computeTallySpec(5))
        assertEquals(AirlockSessionEngine.TallySpec(7, 1, 2, 0), AirlockSessionEngine.computeTallySpec(7))
        assertEquals(AirlockSessionEngine.TallySpec(15, 3, 0, 0), AirlockSessionEngine.computeTallySpec(15))
        assertEquals(AirlockSessionEngine.TallySpec(63, 10, 0, 13), AirlockSessionEngine.computeTallySpec(63, maxVisualMarks = 50))
    }

    @Test
    fun clawClustersAlternateLeftAndRightFlanksWithNewestMarkTracked() {
        assertTrue(AirlockSessionEngine.buildClawClusters(0).isEmpty())

        val c7 = AirlockSessionEngine.buildClawClusters(7)
        assertEquals(2, c7.size)
        // Cluster 0: top-left flank, full 5-claw group (4 gouges + 5th cross-slash), older
        assertTrue(c7[0].isLeftFlank)
        assertEquals(0, c7[0].rowOnFlank)
        assertEquals(5, c7[0].marksInCluster)
        assertFalse(c7[0].containsNewestMark)
        // Cluster 1: top-right flank, 2 gouges, contains newest mark
        assertFalse(c7[1].isLeftFlank)
        assertEquals(0, c7[1].rowOnFlank)
        assertEquals(2, c7[1].marksInCluster)
        assertTrue(c7[1].containsNewestMark)

        // Cluster 2 steps down to row 1 on the left flank
        val c11 = AirlockSessionEngine.buildClawClusters(11)
        assertEquals(3, c11.size)
        assertTrue(c11[2].isLeftFlank)
        assertEquals(1, c11[2].rowOnFlank)
        assertEquals(1, c11[2].marksInCluster)
        assertTrue(c11[2].containsNewestMark)
    }

    @Test
    fun multiDeviceSafSyncAggregatesOpensAndMergesAirlockWindowMode() {
        val devA = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "phone-a",
            dateKey = "2026-12-13",
            totalForegroundMs = 3_600_000L,
            topApps = mapOf(yt to 1_800_000L),
            updatedAtMs = 1000L,
            opens1d = mapOf(yt to 3, brawl to 2),
            opens24h = mapOf(yt to 5, brawl to 4)
        )
        val devB = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "tablet-b",
            dateKey = "2026-12-13",
            totalForegroundMs = 1_800_000L,
            topApps = mapOf(yt to 900_000L),
            updatedAtMs = 1200L,
            opens1d = mapOf(yt to 2),
            opens24h = mapOf(yt to 4)
        )

        assertEquals(5, com.sbf.lightspeed.system.sync.SafSyncMergeLogic.aggregateAppOpens(listOf(devA, devB), yt, rolling24h = false))
        assertEquals(9, com.sbf.lightspeed.system.sync.SafSyncMergeLogic.aggregateAppOpens(listOf(devA, devB), yt, rolling24h = true))

        val mergedConfig = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.mergeScreenTimeConfig(
            localIgnored = setOf("a"),
            remoteIgnored = setOf("b"),
            localCycle = "saturday",
            remoteCycle = "monday",
            localUpdatedAt = 100L,
            remoteUpdatedAt = 200L,
            localAirlockWindowMode = LightspeedPreferences.AIRLOCK_WINDOW_MODE_FIXED_TODAY,
            remoteAirlockWindowMode = LightspeedPreferences.AIRLOCK_WINDOW_MODE_ROLLING_24H
        )
        assertEquals(LightspeedPreferences.AIRLOCK_WINDOW_MODE_ROLLING_24H, mergedConfig.airlockWindowMode)
    }

    @Test
    fun safSyncCanonicalFilenameAndDeviceIdDeduplicationRejectsConflictCopies() {
        val syncLogic = com.sbf.lightspeed.system.sync.SafSyncMergeLogic
        assertTrue(syncLogic.isCanonicalScreenTimeUsageFileName("screentime_usage_ls-a1b2c3d4.json"))
        assertFalse(syncLogic.isCanonicalScreenTimeUsageFileName("screentime_usage_ls-a1b2c3d4.sync-conflict-20261215-120000-ABCD.json"))
        assertFalse(syncLogic.isCanonicalScreenTimeUsageFileName("screentime_usage_ls-a1b2c3d4 (1).json"))
        assertFalse(syncLogic.isCanonicalScreenTimeUsageFileName("screentime_usage_ls-a1b2c3d4.conflict-phone.json"))

        val olderCopy = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "ls-phone-b",
            dateKey = "2026-12-15",
            totalForegroundMs = 1_000_000L,
            topApps = mapOf(yt to 600_000L),
            updatedAtMs = 10_000L,
            opens1d = mapOf(yt to 4),
            opens24h = mapOf(yt to 7)
        )
        val newerCopy = olderCopy.copy(
            updatedAtMs = 20_000L,
            opens1d = mapOf(yt to 6),
            opens24h = mapOf(yt to 9)
        )
        val ownSnap = olderCopy.copy(deviceId = "ls-phone-a", updatedAtMs = 25_000L)

        val deduped = syncLogic.deduplicateAndFilterRemoteSnapshots(
            snapshots = listOf(olderCopy, newerCopy, ownSnap),
            ownDeviceId = "ls-phone-a",
            requiredDateKey = "2026-12-15"
        )
        assertEquals(1, deduped.size)
        assertEquals(20_000L, deduped.first().updatedAtMs)
        assertEquals(
            6,
            syncLogic.aggregateAppOpens(
                snapshots = listOf(olderCopy, newerCopy),
                targetPkg = yt,
                rolling24h = false,
                todayDateKey = "2026-12-15"
            )
        )
        assertEquals(
            9,
            syncLogic.aggregateAppOpens(
                snapshots = listOf(olderCopy, newerCopy),
                targetPkg = yt,
                rolling24h = true,
                nowMs = 25_000L
            )
        )
    }

    @Test
    fun safSyncStaleSnapshotFilterDropsYesterdayAcrossMidnightAndDrifted24h() {
        val syncLogic = com.sbf.lightspeed.system.sync.SafSyncMergeLogic
        val nowMs = 100L * 3_600_000L
        val yesterdaySnap = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "ls-tablet",
            dateKey = "2026-12-14",
            totalForegroundMs = 2_000_000L,
            topApps = mapOf(yt to 1_200_000L),
            updatedAtMs = nowMs - 14L * 3_600_000L, // 14h old (> 12h max 24h drift)
            opens1d = mapOf(yt to 18),
            opens24h = mapOf(yt to 22)
        )
        val freshTodaySnap = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.DailyScreenTimeSnapshot(
            deviceId = "ls-phone-b",
            dateKey = "2026-12-15",
            totalForegroundMs = 900_000L,
            topApps = mapOf(yt to 500_000L),
            updatedAtMs = nowMs - 1L * 3_600_000L, // 1h old
            opens1d = mapOf(yt to 3),
            opens24h = mapOf(yt to 5)
        )

        // Today mode: yesterday's snapshot is strictly excluded
        assertEquals(
            3,
            syncLogic.aggregateAppOpens(
                snapshots = listOf(yesterdaySnap, freshTodaySnap),
                targetPkg = yt,
                rolling24h = false,
                todayDateKey = "2026-12-15"
            )
        )
        // Rolling 24h mode: 14h-stale snapshot is excluded, 1h-fresh snapshot is included
        assertEquals(
            5,
            syncLogic.aggregateAppOpens(
                snapshots = listOf(yesterdaySnap, freshTodaySnap),
                targetPkg = yt,
                rolling24h = true,
                nowMs = nowMs
            )
        )
    }

    @Test
    fun configurableGracePeriodControlsBothAirlockRePromptAndOpenSessionMerging() {
        // 2-minute custom grace period in evaluateAppEvent
        val twoMinGrace = 2 * min
        engine.onProceed(yt, 1 * min)
        engine.onSystemHomeOrRecentsPressed(clearSession = true, nowMs = 2 * min)

        // Reopen at t = 3m (1 min after exit < 2m grace) -> SKIP_WITHIN_GRACE
        val withinCustomGrace = engine.evaluateAppEvent(
            packageName = yt,
            className = "HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 3 * min,
            gracePeriodMs = twoMinGrace
        )
        assertEquals(Decision.SKIP_WITHIN_GRACE, withinCustomGrace.decision)

        // Exit at t = 4m, reopen at t = 7m (3 min after exit >= 2m grace) -> SHOW
        engine.onSystemHomeOrRecentsPressed(clearSession = true, nowMs = 4 * min)
        val pastCustomGrace = engine.evaluateAppEvent(
            packageName = yt,
            className = "HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 7 * min,
            gracePeriodMs = twoMinGrace
        )
        assertEquals(Decision.SHOW, pastCustomGrace.decision)

        // With grace period disabled (0ms), even a 10-second re-entry immediately triggers SHOW
        engine.onProceed(yt, 8 * min)
        engine.onSystemHomeOrRecentsPressed(clearSession = true, nowMs = 8 * min + 5_000L)
        val disabledGrace = engine.evaluateAppEvent(
            packageName = yt,
            className = "HomeActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 8 * min + 15_000L,
            gracePeriodMs = 0L
        )
        assertEquals(Decision.SHOW, disabledGrace.decision)

        // Same 10-minute grace window applied to open-count session merging:
        // quick switch to Chrome (2 min) + brief screen-off (3 min) merge into 1 open;
        // returning after 15 min counts as Open #2.
        val now = 48L * 3_600_000L
        val start = now - AirlockSessionEngine.ROLLING_WINDOW_24H_MS
        val events = listOf(
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 1 * min, "HomeActivity"),
            // Leave YT at +5m for Chrome, return at +6m (1m gap < 2m & < 10m) -> merged
            UsageOpenEvent(chrome, EventKind.ACTIVITY_RESUMED, start + 5 * min, "ChromeTabbedActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 6 * min, "WatchWhileActivity"),
            // Screen off at +10m, wake at +13m (3m gap < 10m, >= 2m) -> merged at 10m, splits at 2m
            UsageOpenEvent("", EventKind.SESSION_BOUNDARY, start + 10 * min),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 13 * min, "WatchWhileActivity"),
            // Leave YT at +20m, return at +35m (15m gap >= 10m) -> Open #2 (or #3 at 2m)
            UsageOpenEvent(chrome, EventKind.ACTIVITY_RESUMED, start + 20 * min, "ChromeTabbedActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 35 * min, "HomeActivity")
        )
        assertEquals(
            2,
            AirlockSessionEngine.countRollingOpens(
                events = events,
                targetPkg = yt,
                windowStartMs = start,
                windowEndMs = now,
                sessionMergeWindowMs = 10 * min
            )
        )
        assertEquals(
            2,
            AirlockSessionEngine.countAllRollingOpens(
                events = events,
                windowStartMs = start,
                windowEndMs = now,
                sessionMergeWindowMs = 10 * min
            )[yt]
        )
        // With a tighter 2-minute grace window, the 3m screen-off gap also splits -> 3 opens
        assertEquals(
            3,
            AirlockSessionEngine.countRollingOpens(
                events = events,
                targetPkg = yt,
                windowStartMs = start,
                windowEndMs = now,
                sessionMergeWindowMs = 2 * min
            )
        )
    }

    @Test
    fun rollingOpenCountIgnoresSharesheetGmsAndAutofillTransientDialogs() {
        val now = 48L * 3_600_000L
        val start = now - AirlockSessionEngine.ROLLING_WINDOW_24H_MS
        val events = listOf(
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 1 * min, "WatchWhileActivity"),
            // Android Sharesheet
            UsageOpenEvent("com.android.intentresolver", EventKind.ACTIVITY_RESUMED, start + 2 * min, "ChooserActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 3 * min, "WatchWhileActivity"),
            // GMS Sign-In / Credential / Autofill dialogs
            UsageOpenEvent("com.google.android.gms", EventKind.ACTIVITY_RESUMED, start + 4 * min, "com.google.android.gms.auth.SignInDialog"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 5 * min, "WatchWhileActivity"),
            UsageOpenEvent("com.bitwarden.vault", EventKind.ACTIVITY_RESUMED, start + 6 * min, "com.bitwarden.AutofillActivity"),
            UsageOpenEvent(yt, EventKind.ACTIVITY_RESUMED, start + 7 * min, "WatchWhileActivity")
        )

        assertEquals(
            1,
            AirlockSessionEngine.countRollingOpens(
                events = events,
                targetPkg = yt,
                windowStartMs = start,
                windowEndMs = now
            )
        )
        val allCounts = AirlockSessionEngine.countAllRollingOpens(
            events = events,
            windowStartMs = start,
            windowEndMs = now
        )
        assertEquals(1, allCounts[yt])
        assertFalse(allCounts.containsKey("com.android.intentresolver"))
        assertFalse(allCounts.containsKey("com.google.android.gms"))
    }

    // -------------------------------------------------------------------------
    // 2. Samsung & Infinix Recents card matching for Abort button
    // -------------------------------------------------------------------------

    @Test
    fun samsungRecentsMatchesQualifiedLabelAndIgnoresNonDismissableDockIcon() {
        val candidates = listOf(
            // Bottom suggested-app / dock icon with exact label and NO dismiss action
            RecentsCardMatcher.NodeCandidate(
                index = 0,
                text = "YouTube",
                contentDescription = "YouTube",
                dismissTargetKey = null,
                boundsLeft = 100,
                boundsTop = 2000,
                boundsRight = 240,
                boundsBottom = 2140
            ),
            // Actual Samsung One UI Recents task card with qualified contentDescription & ACTION_DISMISS
            RecentsCardMatcher.NodeCandidate(
                index = 1,
                text = null,
                contentDescription = "YouTube, Not locked",
                dismissTargetKey = 42,
                boundsLeft = 140,
                boundsTop = 320,
                boundsRight = 940,
                boundsBottom = 1780
            )
        )

        val result = RecentsCardMatcher.selectTarget(candidates, "YouTube", screenWidth = 1080, screenHeight = 2400)
        assertTrue(result is RecentsCardMatcher.Selection.DismissActionTarget)
        assertEquals(42, (result as RecentsCardMatcher.Selection.DismissActionTarget).dismissTargetKey)
    }

    @Test
    fun infinixRecentsCardWithoutDismissActionFallsBackToSwipeUpGesture() {
        val candidates = listOf(
            // Small dock icon (too small to be swiped)
            RecentsCardMatcher.NodeCandidate(
                index = 0,
                text = "YouTube",
                contentDescription = "YouTube",
                dismissTargetKey = null,
                boundsLeft = 100,
                boundsTop = 2100,
                boundsRight = 220,
                boundsBottom = 2220
            ),
            // Large Recents card without ACTION_DISMISS
            RecentsCardMatcher.NodeCandidate(
                index = 1,
                text = null,
                contentDescription = "YouTube",
                dismissTargetKey = null,
                boundsLeft = 180,
                boundsTop = 360,
                boundsRight = 900,
                boundsBottom = 1760
            )
        )

        val result = RecentsCardMatcher.selectTarget(candidates, "YouTube", screenWidth = 1080, screenHeight = 2400)
        assertTrue(result is RecentsCardMatcher.Selection.SwipeUpCardTarget)
        val swipe = result as RecentsCardMatcher.Selection.SwipeUpCardTarget
        assertEquals(1, swipe.candidateIndex)
        assertEquals(540, swipe.centerX)
        assertEquals(1060, swipe.centerY)
    }

    @Test
    fun quickCloseAirlockedBrowserGrantsNoGraceAndRetriggersOnImmediateReopen() {
        val brave = "com.brave.browser"
        // 1. User opens Brave -> Airlock triggers
        val open1 = engine.evaluateAppEvent(
            packageName = brave,
            className = "org.chromium.chrome.browser.ChromeTabbedActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 10_000L
        )
        assertEquals(Decision.SHOW, open1.decision)
        engine.onOverlayShown(brave, 10_000L)

        // 2. User immediately closes Brave 250ms later without proceeding (external close/abort)
        engine.onAbort(brave, 10_250L)
        assertEquals(null, engine.getGraceTimestamp(brave))
        assertEquals(null, engine.activeAuthorizedSessionPkg)
        assertEquals(null, engine.activeForegroundApp)

        // 3. Home Launcher appears cleanly 150ms later
        engine.onLauncherWindowEvent(
            isFullScreen = true,
            fromNonFullscreenResolve = false,
            originalEventPkg = "com.sec.android.app.launcher",
            nowMs = 10_400L
        )

        // 4. User immediately reopens Brave 200ms later -> Airlock MUST trigger again
        val open2 = engine.evaluateAppEvent(
            packageName = brave,
            className = "org.chromium.chrome.browser.ChromeTabbedActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = 10_600L
        )
        assertEquals(Decision.SHOW, open2.decision)
    }

    @Test
    fun infinixQuickSettingsSwipeToNotificationShadeAndCloseNeverRetriggersAirlock() {
        val brawlStars = "com.supercell.brawlstars"
        // 1. User opens Brawl Stars and proceeds through Airlock
        engine.onProceed(brawlStars, 1 * min)

        // 2. 18 minutes later (well past 10m grace), user pulls down Quick Settings,
        //    swipes right to Notification Shade, Transsion microintelligence emits a
        //    fullscreen window event, and closing shade briefly glimpses XOSLauncher at +1.2s.
        val tShade = 19 * min
        engine.onNotificationShadeEvent(tShade, isRecents = false)

        val microIntel = engine.evaluateAppEvent(
            packageName = "com.transsion.microintelligence",
            className = "com.transsion.microintelligence.OverlayActivity",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = false,
            isInteractiveAndUnlocked = true,
            nowMs = tShade + 400L
        )
        assertEquals(Decision.SKIP_TRANSIENT_OVERLAY, microIntel.decision)

        // User swipes right to Notification Shade, then closes shade 1.1s later with a brief launcher glimpse
        engine.onNotificationShadeEvent(tShade + 700L, isRecents = false)
        engine.onLauncherWindowEvent(
            isFullScreen = true,
            fromNonFullscreenResolve = false,
            originalEventPkg = "com.transsion.XOSLauncher",
            nowMs = tShade + 1_800L
        )

        // Focus returns to Brawl Stars -> MUST preserve continuous session, never re-trigger Airlock
        val returnToGame = engine.evaluateAppEvent(
            packageName = brawlStars,
            className = "com.supercell.titan.GameApp",
            isFullScreen = true,
            isOverlayEvent = false,
            isGated = true,
            isInteractiveAndUnlocked = true,
            nowMs = tShade + 1_950L
        )
        assertEquals(Decision.SKIP_CONTINUOUS_SESSION, returnToGame.decision)
        assertEquals(brawlStars, engine.activeAuthorizedSessionPkg)
    }
}
