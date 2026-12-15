package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.VolumeKeyMatrixStateMachine.Config
import com.sbf.lightspeed.system.VolumeKeyMatrixStateMachine.KeyAction
import com.sbf.lightspeed.system.VolumeKeyMatrixStateMachine.TimerHandle
import com.sbf.lightspeed.system.VolumeKeyMatrixStateMachine.TimerScheduler
import com.sbf.lightspeed.system.VolumeKeyMatrixStateMachine.VolumeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VolumeKeyMatrixStateMachineTest {

    private class FakeTimerScheduler : TimerScheduler {
        private data class Entry(
            var triggerAtMs: Long,
            val intervalMs: Long?,
            val action: () -> Unit,
            var cancelled: Boolean = false
        )

        var nowMs: Long = 1_000L
            private set

        private val entries = mutableListOf<Entry>()

        override fun scheduleOnce(delayMs: Long, action: () -> Unit): TimerHandle {
            val entry = Entry(triggerAtMs = nowMs + delayMs, intervalMs = null, action = action)
            entries.add(entry)
            return object : TimerHandle {
                override fun cancel() {
                    entry.cancelled = true
                }
            }
        }

        override fun scheduleRepeating(intervalMs: Long, action: () -> Unit): TimerHandle {
            val entry = Entry(triggerAtMs = nowMs + intervalMs, intervalMs = intervalMs, action = action)
            entries.add(entry)
            return object : TimerHandle {
                override fun cancel() {
                    entry.cancelled = true
                }
            }
        }

        fun advanceBy(deltaMs: Long, runTimers: Boolean = true) {
            val targetMs = nowMs + deltaMs
            if (!runTimers) {
                nowMs = targetMs
                return
            }
            while (true) {
                val next = entries
                    .filter { !it.cancelled && it.triggerAtMs <= targetMs }
                    .minByOrNull { it.triggerAtMs }
                    ?: break
                nowMs = next.triggerAtMs
                if (next.intervalMs != null) {
                    next.triggerAtMs += next.intervalMs
                } else {
                    next.cancelled = true
                }
                next.action()
            }
            nowMs = targetMs
            entries.removeAll { it.cancelled }
        }
    }

    private class RecordingCallbacks : VolumeKeyMatrixStateMachine.Callbacks {
        val dispatchedActions = mutableListOf<String>()
        val volumeSteps = mutableListOf<VolumeKey>()
        val scrubberSteps = mutableListOf<Boolean>()
        var hapticClicks = 0
        var hapticHeavyClicks = 0
        var hapticScrubTicks = 0

        override fun onDispatchAction(actionToken: String) {
            dispatchedActions.add(actionToken)
        }

        override fun onHapticClick() {
            hapticClicks++
        }

        override fun onHapticHeavyClick() {
            hapticHeavyClicks++
        }

        override fun onHapticScrubTick() {
            hapticScrubTicks++
        }

        override fun onVolumeStep(key: VolumeKey, isCustomHud: Boolean, cleanSuppression: Boolean): Boolean {
            volumeSteps.add(key)
            return isCustomHud || cleanSuppression
        }

        override fun onScrubberStep(isForward: Boolean) {
            scrubberSteps.add(isForward)
        }
    }

    private lateinit var scheduler: FakeTimerScheduler
    private lateinit var callbacks: RecordingCallbacks
    private lateinit var machine: VolumeKeyMatrixStateMachine

    @Before
    fun setUp() {
        scheduler = FakeTimerScheduler()
        callbacks = RecordingCallbacks()
        machine = VolumeKeyMatrixStateMachine(
            scheduler = scheduler,
            callbacks = callbacks
        )
    }

    private fun down(
        key: VolumeKey,
        config: Config,
        repeatCount: Int = 0
    ): Boolean = machine.handleKeyEvent(
        key = key,
        action = KeyAction.DOWN,
        repeatCount = repeatCount,
        isCanceled = false,
        nowMs = scheduler.nowMs,
        config = config
    )

    private fun up(
        key: VolumeKey,
        config: Config,
        isCanceled: Boolean = false
    ): Boolean = machine.handleKeyEvent(
        key = key,
        action = KeyAction.UP,
        repeatCount = 0,
        isCanceled = isCanceled,
        nowMs = scheduler.nowMs,
        config = config
    )

    private fun tap(key: VolumeKey, config: Config, holdMs: Long = 60L) {
        down(key, config)
        scheduler.advanceBy(holdMs)
        up(key, config)
    }

    // -------------------------------------------------------------------------
    // 1. Simple Hold Volume (Long Press), Auto-Repeat & Scrubber
    // -------------------------------------------------------------------------

    @Test
    fun volUpLongPressFiresAt400msWithoutVolumeLeak() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.VOL_UP_LONG_PRESS to "system:flashlight")
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(300L)
        // Early hardware repeat before 400ms must be consumed (no volume leak!)
        assertTrue(down(VolumeKey.UP, config, repeatCount = 1))
        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertTrue(callbacks.volumeSteps.isEmpty())

        scheduler.advanceBy(100L)
        assertEquals(listOf("system:flashlight"), callbacks.dispatchedActions)
        assertEquals(1, callbacks.hapticHeavyClicks)

        assertTrue(up(VolumeKey.UP, config))
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun volDownLongPressAutoRepeatSurvivesHardwareRepeatsAndStopsOnRelease() {
        val config = Config(
            autoRepeatEnabled = true,
            autoRepeatIntervalMs = 200L,
            bindings = mapOf(VolumeTriggerSlot.VOL_DOWN_LONG_PRESS to "system:media_next")
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(400L)
        assertEquals(1, callbacks.dispatchedActions.size)

        // Simulate hardware repeat events arriving every 50ms while held.
        // Previously, LightspeedKeyEngine called stopAutoRepeat() on repeatCount > 0!
        scheduler.advanceBy(50L)
        assertTrue(down(VolumeKey.DOWN, config, repeatCount = 1))
        scheduler.advanceBy(150L) // +200ms since hold fired -> 1st auto-repeat
        assertEquals(2, callbacks.dispatchedActions.size)
        assertTrue(down(VolumeKey.DOWN, config, repeatCount = 2))
        scheduler.advanceBy(200L) // +400ms since hold fired -> 2nd auto-repeat
        assertEquals(3, callbacks.dispatchedActions.size)

        assertTrue(up(VolumeKey.DOWN, config))
        scheduler.advanceBy(600L)
        assertEquals(3, callbacks.dispatchedActions.size)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun volUpLongPressMediaScrubberStepsOnEvenHardwareRepeats() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.VOL_UP_LONG_PRESS to "system:media_scrubber")
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(400L)
        assertEquals(listOf("system:media_scrubber"), callbacks.dispatchedActions)

        assertTrue(down(VolumeKey.UP, config, repeatCount = 1))
        assertTrue(callbacks.scrubberSteps.isEmpty())
        assertTrue(down(VolumeKey.UP, config, repeatCount = 2))
        assertEquals(listOf(true), callbacks.scrubberSteps)
        assertTrue(down(VolumeKey.UP, config, repeatCount = 4))
        assertEquals(listOf(true, true), callbacks.scrubberSteps)

        assertTrue(up(VolumeKey.UP, config))
    }

    @Test
    fun longPressFallbackPromotesOnReleaseIfTimerWasDelayed() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.VOL_UP_LONG_PRESS to "system:screenshot")
        )

        assertTrue(down(VolumeKey.UP, config))
        // Advance clock without firing timer (simulating delayed main-thread dispatch)
        scheduler.advanceBy(450L, runTimers = false)
        assertTrue(callbacks.dispatchedActions.isEmpty())

        assertTrue(up(VolumeKey.UP, config))
        assertEquals(listOf("system:screenshot"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 2. Directional Chords (Hold Anchor + Tap Opposite)
    // -------------------------------------------------------------------------

    @Test
    fun chordDownHoldUpTapFiresOnlyTargetChordAndAnchorReleaseIsSilent() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.VOL_DOWN_LONG_PRESS to "action:down_hold",
                VolumeTriggerSlot.VOL_UP_LONG_PRESS to "action:up_hold",
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:chord_up_down"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(120L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(80L)
        assertTrue(up(VolumeKey.UP, config))

        assertEquals(listOf("action:chord_down_up"), callbacks.dispatchedActions)

        // Releasing the anchor key (DOWN) must NOT fire CHORD_UP_HOLD_DOWN_TAP or step volume!
        scheduler.advanceBy(100L)
        assertTrue(up(VolumeKey.DOWN, config))

        assertEquals(listOf("action:chord_down_up"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun chordUpHoldDownTapFiresOnlyTargetChordAndAnchorReleaseIsSilent() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:chord_up_down"
            )
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(150L)
        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(70L)
        assertTrue(up(VolumeKey.DOWN, config))
        scheduler.advanceBy(90L)
        assertTrue(up(VolumeKey.UP, config))

        assertEquals(listOf("action:chord_up_down"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun chordSupportsRepeatedTapsWhileHoldingAnchor() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:next_track",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:prev_track"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(100L)
        // First tap of Vol Up
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        assertTrue(up(VolumeKey.UP, config))
        // Second tap of Vol Up while still holding Vol Down
        scheduler.advanceBy(120L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        assertTrue(up(VolumeKey.UP, config))
        // Release anchor Vol Down
        scheduler.advanceBy(100L)
        assertTrue(up(VolumeKey.DOWN, config))

        assertEquals(listOf("action:next_track", "action:next_track"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun chordStillFiresWhenAnchorReleasesSlightlyBeforeTapKey() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:chord_up_down"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(100L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(50L)
        // Anchor releases slightly before tap key
        assertTrue(up(VolumeKey.DOWN, config))
        assertTrue(callbacks.dispatchedActions.isEmpty())

        scheduler.advanceBy(40L)
        assertTrue(up(VolumeKey.UP, config))
        assertEquals(listOf("action:chord_down_up"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun chordDoesNotDoubleFireIfAnchorAlreadyFiredLongPress() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.VOL_DOWN_LONG_PRESS to "action:down_hold",
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(450L)
        assertEquals(listOf("action:down_hold"), callbacks.dispatchedActions)

        // Late press of Vol Up after Vol Down already fired its long press
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        assertTrue(up(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        assertTrue(up(VolumeKey.DOWN, config))

        assertEquals(listOf("action:down_hold"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. Cross-Key Tap Sequences (Vol Up -> Vol Down & Vol Down -> Vol Up)
    // -------------------------------------------------------------------------

    @Test
    fun sequenceUpThenDownMeasuresGapAtKey2DownSoNormalTapDurationSucceeds() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.SEQ_UP_THEN_DOWN to "action:seq_up_down")
        )

        // Tap Vol Up (60ms)
        tap(VolumeKey.UP, config, holdMs = 60L)
        // Wait 220ms (< 300ms sequence window) before pressing Vol Down
        scheduler.advanceBy(220L)
        assertTrue(down(VolumeKey.DOWN, config))
        // Hold Vol Down for 140ms (total from key1 UP to key2 UP = 360ms > 300ms!)
        scheduler.advanceBy(140L)
        assertTrue(up(VolumeKey.DOWN, config))

        assertEquals(listOf("action:seq_up_down"), callbacks.dispatchedActions)
    }

    @Test
    fun sequenceDownThenUpFiresWithinWindowAndDoesNotChainThirdTap() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.SEQ_DOWN_THEN_UP to "action:seq_down_up",
                VolumeTriggerSlot.SEQ_UP_THEN_DOWN to "action:seq_up_down"
            )
        )

        tap(VolumeKey.DOWN, config, holdMs = 50L)
        scheduler.advanceBy(180L)
        tap(VolumeKey.UP, config, holdMs = 130L)
        assertEquals(listOf("action:seq_down_up"), callbacks.dispatchedActions)

        // Immediate 3rd tap (Vol Down) must start fresh, NOT chain into SEQ_UP_THEN_DOWN
        scheduler.advanceBy(100L)
        tap(VolumeKey.DOWN, config, holdMs = 60L)
        assertEquals(listOf("action:seq_down_up"), callbacks.dispatchedActions)
        assertEquals(listOf(VolumeKey.DOWN, VolumeKey.DOWN), callbacks.volumeSteps)
    }

    @Test
    fun sequenceDoesNotFireAfter300msGap() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.SEQ_UP_THEN_DOWN to "action:seq_up_down")
        )

        tap(VolumeKey.UP, config, holdMs = 50L)
        scheduler.advanceBy(350L) // Exceeds 300ms window
        tap(VolumeKey.DOWN, config, holdMs = 60L)

        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertEquals(listOf(VolumeKey.UP, VolumeKey.DOWN), callbacks.volumeSteps)
    }

    // -------------------------------------------------------------------------
    // 4. Tap-Then-Hold Sequences
    // -------------------------------------------------------------------------

    @Test
    fun tapDownThenHoldUpFiresSequenceHoldInsteadOfRegularHold() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.VOL_UP_LONG_PRESS to "action:regular_up_hold",
                VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD to "action:seq_down_up_hold"
            )
        )

        tap(VolumeKey.DOWN, config, holdMs = 50L)
        scheduler.advanceBy(150L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(400L)

        assertEquals(listOf("action:seq_down_up_hold"), callbacks.dispatchedActions)
        assertTrue(up(VolumeKey.UP, config))
    }

    @Test
    fun tapUpThenHoldDownPromotesOnReleaseIfTimerWasDelayed() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.SEQ_UP_TAP_THEN_DOWN_HOLD to "action:seq_up_down_hold"
            )
        )

        tap(VolumeKey.UP, config, holdMs = 50L)
        scheduler.advanceBy(120L)
        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(430L, runTimers = false)
        assertTrue(callbacks.dispatchedActions.isEmpty())

        assertTrue(up(VolumeKey.DOWN, config))
        assertEquals(listOf("action:seq_up_down_hold"), callbacks.dispatchedActions)
    }

    @Test
    fun tapDownThenShortTapUpFallsBackToSingleTapSequenceWhenBothBound() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.SEQ_DOWN_THEN_UP to "action:seq_down_up",
                VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD to "action:seq_down_up_hold"
            )
        )

        tap(VolumeKey.DOWN, config, holdMs = 50L)
        scheduler.advanceBy(140L)
        tap(VolumeKey.UP, config, holdMs = 120L)

        assertEquals(listOf("action:seq_down_up"), callbacks.dispatchedActions)
        // Advancing past 400ms must NOT fire the cancelled seqTapHoldJob
        scheduler.advanceBy(500L)
        assertEquals(listOf("action:seq_down_up"), callbacks.dispatchedActions)
    }

    @Test
    fun enteringChordMidSeqTapHoldCancelsSeqTapHoldJob() {
        val config = Config(
            bindings = mapOf(
                VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD to "action:seq_down_up_hold",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:chord_up_down"
            )
        )

        tap(VolumeKey.DOWN, config, holdMs = 50L)
        scheduler.advanceBy(120L)
        assertTrue(down(VolumeKey.UP, config)) // Arms seqTapHoldJob (400ms)
        scheduler.advanceBy(100L)
        assertTrue(down(VolumeKey.DOWN, config)) // Enters chord -> must cancel seqTapHoldJob!
        scheduler.advanceBy(50L)
        assertTrue(up(VolumeKey.DOWN, config))
        scheduler.advanceBy(400L) // Past original 400ms seqTapHoldJob deadline
        assertTrue(up(VolumeKey.UP, config))

        assertEquals(listOf("action:chord_up_down"), callbacks.dispatchedActions)
    }

    // -------------------------------------------------------------------------
    // 5. Suppression Profiles & Rapid Same-Key Double/Triple Presses
    // -------------------------------------------------------------------------

    @Test
    fun instantReflexDoesNotDoubleStepVolumeOnNormalTap() {
        val config = Config(
            suppressionProfile = VolumeKeyMatrixStateMachine.PROFILE_INSTANT_REFLEX,
            isCustomVolumeHud = false,
            bindings = mapOf(VolumeTriggerSlot.VOL_UP_LONG_PRESS to "action:up_hold")
        )

        // ACTION_DOWN passes through to Android (returns false)
        assertFalse(down(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        // ACTION_UP also passes through and MUST NOT call onVolumeStep (no double-step!)
        assertFalse(up(VolumeKey.UP, config))
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun totalCleanBuffersFirstTapAndCancelsVolumeLeakOnFastSequence() {
        val config = Config(
            suppressionProfile = VolumeKeyMatrixStateMachine.PROFILE_TOTAL_CLEAN,
            bindings = mapOf(VolumeTriggerSlot.SEQ_UP_THEN_DOWN to "action:seq_up_down")
        )

        // Tap Vol Up -> buffered for 150ms, 0 volume steps yet
        tap(VolumeKey.UP, config, holdMs = 50L)
        assertTrue(callbacks.volumeSteps.isEmpty())

        // Press Vol Down at 100ms (< 150ms buffer) -> cancels buffered Vol Up step!
        scheduler.advanceBy(100L)
        tap(VolumeKey.DOWN, config, holdMs = 80L)

        scheduler.advanceBy(300L)
        assertEquals(listOf("action:seq_up_down"), callbacks.dispatchedActions)
        assertTrue(callbacks.volumeSteps.isEmpty())
    }

    @Test
    fun rapidSameKeyDoubleAndTripleTapsNeverDropStepsInTotalClean() {
        val config = Config(
            suppressionProfile = VolumeKeyMatrixStateMachine.PROFILE_TOTAL_CLEAN,
            bindings = mapOf(VolumeTriggerSlot.SEQ_UP_THEN_DOWN to "action:seq_up_down")
        )

        // 3 rapid Vol Up taps spaced 60ms apart (faster than 150ms buffer)
        tap(VolumeKey.UP, config, holdMs = 50L)
        scheduler.advanceBy(60L)
        tap(VolumeKey.UP, config, holdMs = 50L)
        scheduler.advanceBy(60L)
        tap(VolumeKey.UP, config, holdMs = 50L)
        scheduler.advanceBy(200L)

        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertEquals(listOf(VolumeKey.UP, VolumeKey.UP, VolumeKey.UP), callbacks.volumeSteps)
    }

    @Test
    fun unboundKeyHoldRampsVolumeWithoutDuplicateStepOnRelease() {
        val config = Config(
            suppressionProfile = VolumeKeyMatrixStateMachine.PROFILE_BALANCED_HOLDS,
            bindings = emptyMap()
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(400L)
        assertTrue(down(VolumeKey.UP, config, repeatCount = 1))
        scheduler.advanceBy(50L)
        assertTrue(down(VolumeKey.UP, config, repeatCount = 2))
        scheduler.advanceBy(50L)
        assertTrue(up(VolumeKey.UP, config))

        // Exactly 2 steps from repeats, no extra 3rd step on release
        assertEquals(listOf(VolumeKey.UP, VolumeKey.UP), callbacks.volumeSteps)
    }

    // -------------------------------------------------------------------------
    // 6. Custom Volume HUD Only Mode (Volume Key Matrix Disabled)
    // -------------------------------------------------------------------------

    @Test
    fun customHudOnlyModeNeverFiresGesturesWhenMatrixDisabled() {
        val config = Config(
            gesturesEnabled = false,
            isCustomVolumeHud = true,
            bindings = mapOf(
                VolumeTriggerSlot.VOL_UP_LONG_PRESS to "action:should_not_fire",
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:should_not_fire"
            )
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(500L)
        assertTrue(up(VolumeKey.UP, config))

        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertEquals(listOf(VolumeKey.UP), callbacks.volumeSteps)
    }

    // -------------------------------------------------------------------------
    // 7. OEM Accessibility Shortcut Bypass
    // -------------------------------------------------------------------------

    @Test
    fun accessibilityBypassAfter1500msReleasesBothKeysWithoutFiringChord() {
        val config = Config(
            preserveAccessibility = true,
            bindings = mapOf(
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up",
                VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP to "action:chord_up_down"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(50L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(1500L) // Accessibility bypass triggers

        // Both key releases must return false and fire ZERO chords
        assertFalse(up(VolumeKey.UP, config))
        assertFalse(up(VolumeKey.DOWN, config))
        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertTrue(callbacks.volumeSteps.isEmpty())

        // After both keys are released, normal gestures work again
        scheduler.advanceBy(100L)
        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(100L)
        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(60L)
        assertTrue(up(VolumeKey.UP, config))
        assertTrue(up(VolumeKey.DOWN, config))
        assertEquals(listOf("action:chord_down_up"), callbacks.dispatchedActions)
    }

    // -------------------------------------------------------------------------
    // 8. Screen-Off / Screen-On, Stale Press Recovery & FLAG_CANCELED
    // -------------------------------------------------------------------------

    @Test
    fun screenOffCancelsAutoRepeatAndPreventsStuckChordOnScreenOn() {
        val config = Config(
            autoRepeatEnabled = true,
            autoRepeatIntervalMs = 150L,
            bindings = mapOf(
                VolumeTriggerSlot.VOL_DOWN_LONG_PRESS to "action:down_hold",
                VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up"
            )
        )

        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(400L)
        assertEquals(1, callbacks.dispatchedActions.size)

        // Screen turns off while Vol Down is held (ACTION_UP never delivered)
        machine.onScreenOff()
        scheduler.advanceBy(500L)
        // Auto-repeat must have stopped
        assertEquals(1, callbacks.dispatchedActions.size)

        // Screen turns back on and user taps Vol Up -> must step Vol Up, NOT fire phantom chord!
        tap(VolumeKey.UP, config, holdMs = 60L)
        assertEquals(1, callbacks.dispatchedActions.size)
        assertEquals(listOf(VolumeKey.UP), callbacks.volumeSteps)
    }

    @Test
    fun staleOppositeKeyPressIsRecoveredAfter6000ms() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP to "action:chord_down_up")
        )

        // Vol Down pressed and ACTION_UP lost
        assertTrue(down(VolumeKey.DOWN, config))
        scheduler.advanceBy(6500L)

        // User taps Vol Up -> stale Vol Down is cleared, normal Vol Up tap registers
        tap(VolumeKey.UP, config, holdMs = 60L)
        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertEquals(listOf(VolumeKey.UP), callbacks.volumeSteps)
    }

    @Test
    fun canceledKeyUpFiresNothingAndReturnsFalse() {
        val config = Config(
            bindings = mapOf(VolumeTriggerSlot.VOL_UP_LONG_PRESS to "action:up_hold")
        )

        assertTrue(down(VolumeKey.UP, config))
        scheduler.advanceBy(100L)
        assertFalse(up(VolumeKey.UP, config, isCanceled = true))

        scheduler.advanceBy(500L)
        assertTrue(callbacks.dispatchedActions.isEmpty())
        assertTrue(callbacks.volumeSteps.isEmpty())
    }
}
