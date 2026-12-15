package com.sbf.lightspeed.system

/**
 * Pure, deterministic state machine for the Volume Key Matrix.
 *
 * Handles:
 * - Long-press holds ([VolumeTriggerSlot.VOL_UP_LONG_PRESS], [VolumeTriggerSlot.VOL_DOWN_LONG_PRESS])
 *   with optional auto-repeat and media-scrubber stepping.
 * - Directional chords ([VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP], [VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP])
 *   where the anchor key is silently consumed on release (never firing the opposite chord).
 * - Cross-key tap sequences ([VolumeTriggerSlot.SEQ_UP_THEN_DOWN], [VolumeTriggerSlot.SEQ_DOWN_THEN_UP])
 *   measured from key-1 release to key-2 press-down so key-2 tap duration does not shrink the window.
 * - Tap-then-hold sequences ([VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD], [VolumeTriggerSlot.SEQ_UP_TAP_THEN_DOWN_HOLD])
 *   with reliable fallback promotion if timer delivery is delayed.
 * - Suppression profiles: `instant_reflex`, `balanced_holds`, and `total_clean` (150ms tap buffer).
 * - OEM Accessibility Shortcut bypass (hold both volume keys >= 1500ms).
 * - Clean state teardown on screen-off or explicit reset.
 */
class VolumeKeyMatrixStateMachine(
    private val scheduler: TimerScheduler,
    private val callbacks: Callbacks,
    private val longPressTimeoutMs: Long = LightspeedKeyEngine.LONG_PRESS_TIMEOUT_MS,
    private val sequenceTimeoutMs: Long = LightspeedKeyEngine.SEQUENCE_TIMEOUT_MS,
    private val totalCleanBufferMs: Long = LightspeedKeyEngine.TOTAL_CLEAN_BUFFER_MS,
    private val accessibilityShortcutTimeoutMs: Long = LightspeedKeyEngine.ACCESSIBILITY_SHORTCUT_TIMEOUT_MS,
    private val stalePressTimeoutMs: Long = DEFAULT_STALE_PRESS_TIMEOUT_MS
) {
    companion object {
        const val DEFAULT_STALE_PRESS_TIMEOUT_MS = 6000L
        const val PROFILE_INSTANT_REFLEX = "instant_reflex"
        const val PROFILE_BALANCED_HOLDS = "balanced_holds"
        const val PROFILE_TOTAL_CLEAN = "total_clean"
    }

    enum class VolumeKey {
        UP, DOWN;

        fun opposite(): VolumeKey = if (this == UP) DOWN else UP
        fun longPressSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.VOL_UP_LONG_PRESS else VolumeTriggerSlot.VOL_DOWN_LONG_PRESS
        fun chordWhenOtherHeldSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.CHORD_DOWN_HOLD_UP_TAP else VolumeTriggerSlot.CHORD_UP_HOLD_DOWN_TAP
        fun singleTapSeqFromOppositeSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.SEQ_DOWN_THEN_UP else VolumeTriggerSlot.SEQ_UP_THEN_DOWN
        fun tapThenHoldFromOppositeSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD else VolumeTriggerSlot.SEQ_UP_TAP_THEN_DOWN_HOLD
        fun singleTapSeqStartingWithSelfSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.SEQ_UP_THEN_DOWN else VolumeTriggerSlot.SEQ_DOWN_THEN_UP
        fun tapThenHoldStartingWithSelfSlot(): VolumeTriggerSlot =
            if (this == UP) VolumeTriggerSlot.SEQ_UP_TAP_THEN_DOWN_HOLD else VolumeTriggerSlot.SEQ_DOWN_TAP_THEN_UP_HOLD
    }

    enum class KeyAction {
        DOWN, UP
    }

    interface TimerHandle {
        fun cancel()
    }

    interface TimerScheduler {
        fun scheduleOnce(delayMs: Long, action: () -> Unit): TimerHandle
        fun scheduleRepeating(intervalMs: Long, action: () -> Unit): TimerHandle
    }

    data class Config(
        val gesturesEnabled: Boolean = true,
        val suppressionProfile: String = PROFILE_BALANCED_HOLDS,
        val isCustomVolumeHud: Boolean = false,
        val preserveAccessibility: Boolean = true,
        val autoRepeatEnabled: Boolean = false,
        val autoRepeatIntervalMs: Long = 200L,
        val bindings: Map<VolumeTriggerSlot, String> = emptyMap()
    ) {
        val isCleanSuppression: Boolean
            get() = suppressionProfile == PROFILE_BALANCED_HOLDS || suppressionProfile == PROFILE_TOTAL_CLEAN

        val isTotalClean: Boolean
            get() = suppressionProfile == PROFILE_TOTAL_CLEAN

        fun boundAction(slot: VolumeTriggerSlot): String? {
            val raw = bindings[slot]?.trim()
            return if (raw.isNullOrEmpty() || raw == "none") null else raw
        }
    }

    interface Callbacks {
        fun onDispatchAction(actionToken: String)
        fun onHapticClick()
        fun onHapticHeavyClick()
        fun onHapticScrubTick()
        fun onVolumeStep(key: VolumeKey, isCustomHud: Boolean, cleanSuppression: Boolean): Boolean
        fun onScrubberStep(isForward: Boolean)
    }

    private class KeyState {
        var isPressed: Boolean = false
        var downTimeMs: Long = 0L
        var isLongPressed: Boolean = false
        var consumedByChord: Boolean = false
        var chordTapSlot: VolumeTriggerSlot? = null
        var seqHoldArmedSlot: VolumeTriggerSlot? = null
        var seqSingleTapEligibleSlot: VolumeTriggerSlot? = null
        var seqTapHoldFired: Boolean = false
        var didRepeatVolumeStep: Boolean = false
        var consumedOnDown: Boolean = false
        var holdJob: TimerHandle? = null
        var seqTapHoldJob: TimerHandle? = null

        fun cancelTimers() {
            holdJob?.cancel()
            holdJob = null
            seqTapHoldJob?.cancel()
            seqTapHoldJob = null
        }

        fun reset() {
            cancelTimers()
            isPressed = false
            downTimeMs = 0L
            isLongPressed = false
            consumedByChord = false
            chordTapSlot = null
            seqHoldArmedSlot = null
            seqSingleTapEligibleSlot = null
            seqTapHoldFired = false
            didRepeatVolumeStep = false
            consumedOnDown = false
        }
    }

    private val upState = KeyState()
    private val downState = KeyState()

    private var lastReleaseKey: VolumeKey? = null
    private var lastReleaseTimeMs: Long = 0L

    private var pendingVolumeStepKey: VolumeKey? = null
    private var pendingVolumeStepConfig: Config? = null
    private var pendingVolumeStepJob: TimerHandle? = null

    private var autoRepeatJob: TimerHandle? = null
    private var accessibilityShortcutJob: TimerHandle? = null
    private var isAccessibilityBypassed: Boolean = false

    private fun stateFor(key: VolumeKey): KeyState = if (key == VolumeKey.UP) upState else downState

    fun stopAutoRepeat() {
        autoRepeatJob?.cancel()
        autoRepeatJob = null
    }

    fun onScreenOff() {
        reset()
    }

    fun reset() {
        upState.reset()
        downState.reset()
        clearPendingVolumeStep()
        stopAutoRepeat()
        accessibilityShortcutJob?.cancel()
        accessibilityShortcutJob = null
        isAccessibilityBypassed = false
        clearLastRelease()
    }

    fun handleKeyEvent(
        key: VolumeKey,
        action: KeyAction,
        repeatCount: Int,
        isCanceled: Boolean,
        nowMs: Long,
        config: Config
    ): Boolean {
        if (!config.gesturesEnabled) {
            return handleCustomHudOnlyMode(key, action, repeatCount, isCanceled, config)
        }

        return when (action) {
            KeyAction.DOWN -> handleDown(key, repeatCount, nowMs, config)
            KeyAction.UP -> handleUp(key, isCanceled, nowMs, config)
        }
    }

    private fun handleCustomHudOnlyMode(
        key: VolumeKey,
        action: KeyAction,
        repeatCount: Int,
        isCanceled: Boolean,
        config: Config
    ): Boolean {
        if (!config.isCustomVolumeHud) return false
        val state = stateFor(key)
        return when (action) {
            KeyAction.DOWN -> {
                if (repeatCount == 0) {
                    state.isPressed = true
                    state.didRepeatVolumeStep = false
                    true
                } else {
                    state.didRepeatVolumeStep = true
                    callbacks.onVolumeStep(key, isCustomHud = true, cleanSuppression = true)
                    true
                }
            }
            KeyAction.UP -> {
                val repeated = state.didRepeatVolumeStep
                state.reset()
                if (isCanceled) return false
                if (!repeated) {
                    callbacks.onVolumeStep(key, isCustomHud = true, cleanSuppression = true)
                }
                true
            }
        }
    }

    private fun handleDown(
        key: VolumeKey,
        repeatCount: Int,
        nowMs: Long,
        config: Config
    ): Boolean {
        val state = stateFor(key)
        val otherKey = key.opposite()
        val other = stateFor(otherKey)

        if (repeatCount > 0) {
            return handleDownRepeat(key, state, repeatCount, nowMs, config)
        }

        // Fresh key press cancels any prior auto-repeat.
        stopAutoRepeat()

        // If the same key had a deferred Total Clean volume step pending, flush it immediately
        // so rapid same-key double/triple taps never drop volume steps.
        if (pendingVolumeStepKey == key) {
            flushPendingVolumeStep()
        }

        // Recover from any stale opposite-key press (e.g. dropped ACTION_UP).
        if (other.isPressed && (nowMs - other.downTimeMs) > stalePressTimeoutMs) {
            other.reset()
        }

        state.cancelTimers()
        state.isPressed = true
        state.downTimeMs = nowMs
        state.isLongPressed = false
        state.consumedByChord = false
        state.chordTapSlot = null
        state.seqHoldArmedSlot = null
        state.seqSingleTapEligibleSlot = null
        state.seqTapHoldFired = false
        state.didRepeatVolumeStep = false
        state.consumedOnDown = false

        if (isAccessibilityBypassed) {
            return false
        }

        // Both keys held simultaneously -> Chord (provided the anchor hasn't already fired a hold).
        if (other.isPressed) {
            if (config.preserveAccessibility) {
                armAccessibilityBypass()
            }
            if (other.isLongPressed || other.seqTapHoldFired) {
                // Anchor already executed its hold action; suppress this overlapping press cleanly
                // without double-firing a chord.
                state.consumedByChord = true
                state.consumedOnDown = true
                return true
            }
            // Cancel all pending hold / sequence / deferred-volume timers on both keys.
            other.cancelTimers()
            other.seqHoldArmedSlot = null
            other.seqSingleTapEligibleSlot = null
            clearPendingVolumeStep()
            clearLastRelease()

            other.consumedByChord = true
            state.chordTapSlot = key.chordWhenOtherHeldSlot()
            state.consumedOnDown = true
            return true
        }

        // Check if this fresh press starts within the sequence window of the opposite key's release.
        val isWithinSequenceWindow =
            lastReleaseKey == otherKey && (nowMs - lastReleaseTimeMs) in 0L..sequenceTimeoutMs

        if (isWithinSequenceWindow) {
            val tapThenHoldSlot = key.tapThenHoldFromOppositeSlot()
            val singleTapSeqSlot = key.singleTapSeqFromOppositeSlot()
            val tapThenHoldAction = config.boundAction(tapThenHoldSlot)
            val singleTapSeqAction = config.boundAction(singleTapSeqSlot)

            if (tapThenHoldAction != null || singleTapSeqAction != null) {
                // Opposite key arrived in time -> cancel any buffered volume step from key 1!
                clearPendingVolumeStep()
            }

            if (singleTapSeqAction != null) {
                state.seqSingleTapEligibleSlot = singleTapSeqSlot
            }

            if (tapThenHoldAction != null) {
                state.seqHoldArmedSlot = tapThenHoldSlot
                state.seqTapHoldJob = scheduler.scheduleOnce(longPressTimeoutMs) {
                    fireSequenceTapHold(key, state, tapThenHoldAction, config, armAutoRepeat = true)
                }
            }
        }

        // Arm normal long press only if a Tap-then-Hold sequence isn't already armed on this key.
        if (state.seqHoldArmedSlot == null) {
            val longPressAction = config.boundAction(key.longPressSlot())
            if (longPressAction != null) {
                state.holdJob = scheduler.scheduleOnce(longPressTimeoutMs) {
                    fireHold(key, state, longPressAction, config, armAutoRepeat = true)
                }
            }
        }

        val shouldConsume =
            config.isCleanSuppression ||
                config.isCustomVolumeHud ||
                state.seqHoldArmedSlot != null ||
                state.seqSingleTapEligibleSlot != null
        state.consumedOnDown = shouldConsume
        return shouldConsume
    }

    private fun handleDownRepeat(
        key: VolumeKey,
        state: KeyState,
        repeatCount: Int,
        nowMs: Long,
        config: Config
    ): Boolean {
        if (isAccessibilityBypassed) return false
        if (!state.isPressed) return false

        val heldMs = nowMs - state.downTimeMs

        // Fallback promotion if timer callback was delayed (e.g. Doze / busy main thread).
        if (heldMs >= longPressTimeoutMs && !state.consumedByChord && state.chordTapSlot == null) {
            if (!state.seqTapHoldFired && state.seqHoldArmedSlot != null) {
                val action = config.boundAction(state.seqHoldArmedSlot!!)
                if (action != null) {
                    fireSequenceTapHold(key, state, action, config, armAutoRepeat = true)
                }
            } else if (!state.isLongPressed && state.seqHoldArmedSlot == null) {
                val action = config.boundAction(key.longPressSlot())
                if (action != null) {
                    fireHold(key, state, action, config, armAutoRepeat = true)
                }
            }
        }

        if (state.isLongPressed) {
            handleScrubberRepeat(key, repeatCount, config)
            return true
        }
        if (state.seqTapHoldFired || state.consumedByChord || state.chordTapSlot != null) {
            return true
        }
        // Suppress repeats while a hold or sequence-hold timer is still armed.
        if (state.holdJob != null || state.seqTapHoldJob != null) {
            return true
        }

        // No hold/chord gesture active on this key: allow smooth volume ramp while holding.
        if (config.isCleanSuppression || config.isCustomVolumeHud) {
            state.didRepeatVolumeStep = true
            callbacks.onVolumeStep(key, isCustomHud = config.isCustomVolumeHud, cleanSuppression = config.isCleanSuppression)
            return true
        }
        return false
    }

    private fun handleUp(
        key: VolumeKey,
        isCanceled: Boolean,
        nowMs: Long,
        config: Config
    ): Boolean {
        val state = stateFor(key)
        val other = stateFor(key.opposite())

        val heldMs = if (state.isPressed) nowMs - state.downTimeMs else 0L
        val wasLongPressed = state.isLongPressed
        val wasSeqTapHoldFired = state.seqTapHoldFired
        val wasConsumedByChord = state.consumedByChord
        val chordTapSlot = state.chordTapSlot
        val seqHoldArmedSlot = state.seqHoldArmedSlot
        val seqSingleTapEligibleSlot = state.seqSingleTapEligibleSlot
        val didRepeatVolumeStep = state.didRepeatVolumeStep
        val consumedOnDown = state.consumedOnDown
        val hadHoldPending = state.holdJob != null

        state.reset()
        stopAutoRepeat()
        accessibilityShortcutJob?.cancel()
        accessibilityShortcutJob = null

        if (isCanceled) {
            if (isAccessibilityBypassed && !other.isPressed) {
                isAccessibilityBypassed = false
            }
            return false
        }

        if (isAccessibilityBypassed) {
            if (!other.isPressed) {
                isAccessibilityBypassed = false
            }
            return false
        }

        if (wasSeqTapHoldFired || wasLongPressed) {
            clearLastRelease()
            return true
        }

        // Chord tap key released -> dispatch the chord action (if bound) and consume.
        if (chordTapSlot != null) {
            val chordAction = config.boundAction(chordTapSlot)
            if (chordAction != null) {
                callbacks.onHapticClick()
                callbacks.onDispatchAction(chordAction)
            }
            clearLastRelease()
            return true
        }

        // Chord anchor key released -> consume silently (NEVER fire the opposite chord!).
        if (wasConsumedByChord) {
            clearLastRelease()
            return true
        }

        // Fallback promotion on release if held >= LONG_PRESS_TIMEOUT_MS and timer didn't fire yet.
        if (heldMs >= longPressTimeoutMs) {
            if (seqHoldArmedSlot != null) {
                val tapHoldAction = config.boundAction(seqHoldArmedSlot)
                if (tapHoldAction != null) {
                    clearLastRelease()
                    callbacks.onHapticHeavyClick()
                    callbacks.onDispatchAction(tapHoldAction)
                    return true
                }
            } else if (hadHoldPending) {
                val longPressAction = config.boundAction(key.longPressSlot())
                if (longPressAction != null) {
                    clearLastRelease()
                    callbacks.onHapticHeavyClick()
                    callbacks.onDispatchAction(longPressAction)
                    return true
                }
            }
        }

        // Single-tap cross-key sequence (Vol Up -> Vol Down or Vol Down -> Vol Up).
        if (seqSingleTapEligibleSlot != null && !other.isPressed) {
            val seqAction = config.boundAction(seqSingleTapEligibleSlot)
            if (seqAction != null) {
                clearLastRelease()
                clearPendingVolumeStep()
                callbacks.onHapticClick()
                callbacks.onDispatchAction(seqAction)
                return true
            }
        }

        // If volume already ramped via hardware repeats, don't add a duplicate step on release.
        if (didRepeatVolumeStep) {
            clearLastRelease()
            return consumedOnDown
        }

        // Normal single tap: record release timestamp for potential follow-up sequence.
        lastReleaseKey = key
        lastReleaseTimeMs = nowMs

        // In Instant Reflex mode without Custom HUD, Android already stepped volume on ACTION_DOWN;
        // do NOT double-step on ACTION_UP!
        if (!consumedOnDown) {
            return false
        }

        // In Total Clean mode, if a sequence starting with this key is bound, buffer the volume
        // step for 150ms so a quick follow-up opposite key cancels it with 0 volume leak.
        val hasOutboundSequence =
            config.boundAction(key.singleTapSeqStartingWithSelfSlot()) != null ||
                config.boundAction(key.tapThenHoldStartingWithSelfSlot()) != null
        if (config.isTotalClean && hasOutboundSequence) {
            schedulePendingVolumeStep(key, config)
            return true
        }

        return callbacks.onVolumeStep(
            key = key,
            isCustomHud = config.isCustomVolumeHud,
            cleanSuppression = config.isCleanSuppression
        )
    }

    private fun fireHold(
        key: VolumeKey,
        state: KeyState,
        actionToken: String,
        config: Config,
        armAutoRepeat: Boolean
    ) {
        if (!state.isPressed || state.isLongPressed || state.consumedByChord || state.chordTapSlot != null || isAccessibilityBypassed) {
            return
        }
        state.isLongPressed = true
        state.holdJob?.cancel()
        state.holdJob = null
        clearLastRelease()
        callbacks.onHapticHeavyClick()
        callbacks.onDispatchAction(actionToken)
        if (armAutoRepeat) {
            startAutoRepeat(actionToken, config)
        }
    }

    private fun fireSequenceTapHold(
        key: VolumeKey,
        state: KeyState,
        actionToken: String,
        config: Config,
        armAutoRepeat: Boolean
    ) {
        if (!state.isPressed || state.seqTapHoldFired || state.consumedByChord || state.chordTapSlot != null || isAccessibilityBypassed) {
            return
        }
        state.seqTapHoldFired = true
        state.seqTapHoldJob?.cancel()
        state.seqTapHoldJob = null
        clearLastRelease()
        callbacks.onHapticHeavyClick()
        callbacks.onDispatchAction(actionToken)
        if (armAutoRepeat) {
            startAutoRepeat(actionToken, config)
        }
    }

    private fun startAutoRepeat(actionToken: String, config: Config) {
        if (!config.autoRepeatEnabled) return
        val intervalMs = config.autoRepeatIntervalMs.coerceIn(80L, 1000L)
        stopAutoRepeat()
        autoRepeatJob = scheduler.scheduleRepeating(intervalMs) {
            callbacks.onHapticScrubTick()
            callbacks.onDispatchAction(actionToken)
        }
    }

    private fun handleScrubberRepeat(key: VolumeKey, repeatCount: Int, config: Config) {
        val bound = config.boundAction(key.longPressSlot())
        if (bound == "system:media_scrubber" || bound == "system:media_skip_forward" || bound == "system:media_skip_backward") {
            if (repeatCount % 2 == 0) {
                callbacks.onScrubberStep(isForward = key == VolumeKey.UP)
                callbacks.onHapticScrubTick()
            }
        }
    }

    private fun armAccessibilityBypass() {
        accessibilityShortcutJob?.cancel()
        accessibilityShortcutJob = scheduler.scheduleOnce(accessibilityShortcutTimeoutMs) {
            if (upState.isPressed && downState.isPressed) {
                isAccessibilityBypassed = true
                upState.chordTapSlot = null
                downState.chordTapSlot = null
                upState.consumedByChord = false
                downState.consumedByChord = false
                upState.cancelTimers()
                downState.cancelTimers()
                stopAutoRepeat()
            }
        }
    }

    private fun schedulePendingVolumeStep(key: VolumeKey, config: Config) {
        clearPendingVolumeStep()
        pendingVolumeStepKey = key
        pendingVolumeStepConfig = config
        pendingVolumeStepJob = scheduler.scheduleOnce(totalCleanBufferMs) {
            flushPendingVolumeStep()
        }
    }

    private fun flushPendingVolumeStep() {
        val key = pendingVolumeStepKey ?: return
        val cfg = pendingVolumeStepConfig ?: return
        clearPendingVolumeStep()
        callbacks.onVolumeStep(
            key = key,
            isCustomHud = cfg.isCustomVolumeHud,
            cleanSuppression = cfg.isCleanSuppression
        )
    }

    private fun clearPendingVolumeStep() {
        pendingVolumeStepJob?.cancel()
        pendingVolumeStepJob = null
        pendingVolumeStepKey = null
        pendingVolumeStepConfig = null
    }

    private fun clearLastRelease() {
        lastReleaseKey = null
        lastReleaseTimeMs = 0L
    }
}
