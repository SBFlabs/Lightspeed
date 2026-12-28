package com.sbf.lightspeed

import com.sbf.lightspeed.search.OverscrollSlot
import com.sbf.lightspeed.search.SearchHubMode
import com.sbf.lightspeed.search.SearchHubSession
import com.sbf.lightspeed.search.SearchSlotConfig
import com.sbf.lightspeed.system.LightspeedShortcutManager
import kotlin.math.min

/**
 * Per-touch-session Bounce-Off Boundary Lock for a hidden Category Cruise overscroll slot.
 *
 * 1. Pulling past [thresholdPx] arms the hidden slot (`armed = true`).
 * 2. Backing off 1 step ([backOffStepPx] from peak overshoot or returning past anchor detent)
 *    disarms the hidden slot and latches `disarmedForSession = true` for the rest of the touch
 *    session so eyes-free entry into the first/last real category stays rock-solid.
 */
internal class OverscrollEdgeLatch {
    var armed: Boolean = false
        private set
    var revealHapticFired: Boolean = false
        private set
    var disarmedForSession: Boolean = false
        private set
    var accumulatorPx: Float = 0f
        private set
    var peakPullPx: Float = 0f
        private set

    fun reset() {
        armed = false
        revealHapticFired = false
        disarmedForSession = false
        accumulatorPx = 0f
        peakPullPx = 0f
    }

    fun update(
        inEdgeZone: Boolean,
        pullPx: Float,
        passedAnchorDetentBack: Boolean,
        thresholdPx: Float,
        hysteresisPx: Float,
        backOffStepPx: Float,
        vectorLocked: Boolean
    ): Outcome {
        if (disarmedForSession) {
            armed = false
            accumulatorPx = 0f
            peakPullPx = 0f
            return Outcome.NONE
        }

        if (armed) {
            if (pullPx > peakPullPx) {
                peakPullPx = pullPx
            }
            val backedOffFromPeak = (peakPullPx - pullPx) >= backOffStepPx
            if (passedAnchorDetentBack || backedOffFromPeak) {
                armed = false
                revealHapticFired = false
                disarmedForSession = true
                accumulatorPx = 0f
                peakPullPx = 0f
                return Outcome.BOUNCED_OFF_LOCKED
            }
            accumulatorPx = pullPx.coerceAtLeast(thresholdPx)
            return Outcome.NONE
        }

        if (inEdgeZone && !passedAnchorDetentBack) {
            val clampedPull = pullPx.coerceAtLeast(0f)
            if (clampedPull > accumulatorPx) {
                accumulatorPx = clampedPull
            } else if (accumulatorPx - clampedPull > hysteresisPx) {
                accumulatorPx = clampedPull
            }
            if (!vectorLocked && accumulatorPx >= thresholdPx) {
                armed = true
                peakPullPx = maxOf(clampedPull, thresholdPx)
                val fireHaptic = !revealHapticFired
                if (fireHaptic) {
                    revealHapticFired = true
                }
                return if (fireHaptic) Outcome.ARMED_WITH_HAPTIC else Outcome.NONE
            }
        } else {
            accumulatorPx = 0f
            peakPullPx = 0f
            revealHapticFired = false
        }
        return Outcome.NONE
    }

    fun glideFraction(thresholdPx: Float): Float = when {
        disarmedForSession -> 0f
        armed -> 1f
        else -> (accumulatorPx / thresholdPx.coerceAtLeast(1f)).coerceIn(0f, 1f) * 0.24f
    }

    enum class Outcome {
        NONE,
        ARMED_WITH_HAPTIC,
        BOUNCED_OFF_LOCKED
    }
}

/**
 * Configurable hidden overscroll slots for Category Cruise. Bottom slot reuses the appended virtual
 * category; the top slot is a "virtual row -1" that glides in above the first category.
 */
internal fun LightspeedCruiseOverlay.refreshOverscrollSlots() {
    overscrollTopSlot = SearchSlotConfig.top(context)
    overscrollBottomSlot = SearchSlotConfig.bottom(context)
    topOverscrollLatch.reset()
    bottomOverscrollLatch.reset()
    topSlotArmed = false
    topSlotHapticFired = false
    topOverScrollAccumulator = 0f
    topSlotGlide = 0f
    overScrollBoundaryAccumulator = 0f
    settingsCategoryAppended = false
    settingsRevealHapticFired = false
    overScrollAnchorRawY = -1f
    isSearchHubTabScrubbing = false
    com.sbf.lightspeed.settings.CentralCommandQuickHopSession.reset()
    activeSearchHubTabIndex = 0
    searchHubScrubStartFlankDist = 0f
}

internal fun LightspeedCruiseOverlay.resolveCategoryCruiseTip(resId: Int): String {
    if (resId == R.string.cc_tip_2) {
        val topLabel = overscrollSlotLabel(SearchSlotConfig.top(context)).removePrefix("⚙ ").trim()
        val bottomLabel = overscrollSlotLabel(SearchSlotConfig.bottom(context)).removePrefix("⚙ ").trim()
        return com.sbf.lightspeed.system.lsString(R.string.cc_tip_2_fmt, topLabel, bottomLabel)
    }
    return com.sbf.lightspeed.system.lsString(resId)
}

internal fun LightspeedCruiseOverlay.overscrollSlotLabel(slot: OverscrollSlot): String = when (slot) {
    OverscrollSlot.CentralCommand -> "⚙ " + com.sbf.lightspeed.system.LightspeedLanguageEngine.resolve(
        com.sbf.lightspeed.system.LightspeedVocabulary.Key.CENTRAL_COMMAND
    )
    OverscrollSlot.SearchHub -> com.sbf.lightspeed.system.lsString(R.string.search_slot_hub)
    is OverscrollSlot.ExternalApp -> overscrollAppLabelCache.getOrPut(slot.packageName) {
        try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(slot.packageName, 0)).toString()
        } catch (_: Exception) {
            slot.packageName
        }
    }
}

/**
 * Fires a slot. [mode] is SEARCH when the finger lifts on the slot and DASHBOARD when the user swipes
 * inward past the entry threshold. Dismisses the overlay first (z-order rule), then opens the target.
 */
internal fun LightspeedCruiseOverlay.launchOverscrollSlot(
    slot: OverscrollSlot,
    mode: SearchHubMode,
    initialTab: Int = 0,
    openQuickNote: Boolean = false
) {
    when (slot) {
        OverscrollSlot.CentralCommand -> launchLauncherSettings()
        OverscrollSlot.SearchHub -> {
            val apps = dataBridge.getAllApps()
            val fromLeft = isOpenedFromLeftFlank
            // Open immediately without a 45ms gap so the dark backdrop transitions seamlessly without flashing.
            SearchHubSession.open(
                context, apps, mode, fromLeft,
                LightspeedShortcutManager.createLaunchBundle(context),
                initialTab = initialTab,
                openQuickNote = openQuickNote
            )
            dismissOverlay()
        }
        is OverscrollSlot.ExternalApp -> {
            dismissOverlay()
            uiHandler.postDelayed({ LightspeedShortcutManager.launchApp(context, slot.packageName) }, 45L)
        }
    }
}

/**
 * Top overscroll tracking with 1-step Bounce-Off Boundary Lock. Returns the 0..1 glide of the
 * virtual top row so the category rail eases downward and reveals the slot above category 0.
 */
internal fun LightspeedCruiseOverlay.updateTopOverscroll(
    rawY: Float,
    effectiveRawY: Float,
    verticalStartAnchor: Float,
    hysteresisPx: Float,
    stabilizedNormY: Float,
    density: Float
): Pair<Float, Boolean> {
    val topAnchorY = min(verticalStartAnchor, touchDownRawY)
    val thresholdPx = min(36f * density, topAnchorY * 0.48f).coerceAtLeast(10f * density)
    val detentPx = 16f * density
    val backOffStepPx = min(22f * density, thresholdPx * 0.72f).coerceAtLeast(14f * density)
    val inTopZone = (activeCatIndex == 0 && !settingsCategoryAppended && stabilizedNormY <= 0.04f) || topOverscrollLatch.armed
    val pullUpPx = (topAnchorY - effectiveRawY).coerceAtLeast(0f)
    val outcome = topOverscrollLatch.update(
        inEdgeZone = inTopZone,
        pullPx = pullUpPx,
        passedAnchorDetentBack = rawY > topAnchorY + detentPx,
        thresholdPx = thresholdPx,
        hysteresisPx = hysteresisPx,
        backOffStepPx = backOffStepPx,
        vectorLocked = isCategoryVectorLocked
    )
    topSlotArmed = topOverscrollLatch.armed
    topSlotHapticFired = topOverscrollLatch.revealHapticFired
    topOverScrollAccumulator = topOverscrollLatch.accumulatorPx
    when (outcome) {
        OverscrollEdgeLatch.Outcome.ARMED_WITH_HAPTIC -> triggerCruiseSettingsRevealHaptic()
        OverscrollEdgeLatch.Outcome.BOUNCED_OFF_LOCKED -> {
            activeCatIndex = 0
            categoryFilteredAnchorY = rawY
            hudScrollOffset = 0f
            computeHudSlotBounds()
            scheduleDebouncedWidgetAttach()
            triggerCruiseCategoryHaptic()
        }
        OverscrollEdgeLatch.Outcome.NONE -> Unit
    }
    return topOverscrollLatch.glideFraction(thresholdPx) to (outcome == OverscrollEdgeLatch.Outcome.BOUNCED_OFF_LOCKED)
}

/**
 * Symmetric bottom overscroll tracking with 1-step Bounce-Off Boundary Lock. Returns the 0..1 glide
 * offset for the hidden bottom slot and whether a 1-step bounce-off just snapped back to [baseCatCount - 1].
 */
internal fun LightspeedCruiseOverlay.updateBottomOverscroll(
    rawY: Float,
    effectiveRawY: Float,
    effectiveBottomAnchorY: Float,
    revealThresholdPx: Float,
    hysteresisPx: Float,
    stabilizedNormY: Float,
    baseCatCount: Int,
    density: Float
): Pair<Float, Boolean> {
    val detentPx = 16f * density
    val backOffStepPx = min(22f * density, revealThresholdPx * 0.72f).coerceAtLeast(14f * density)
    val inBottomZone = (activeCatIndex >= baseCatCount - 1) ||
        (stabilizedNormY >= 0.96f) ||
        settingsCategoryAppended ||
        bottomOverscrollLatch.armed
    val pullDownPx = (effectiveRawY - effectiveBottomAnchorY).coerceAtLeast(0f)
    val passedBack = rawY < effectiveBottomAnchorY - detentPx
    val outcome = bottomOverscrollLatch.update(
        inEdgeZone = inBottomZone,
        pullPx = pullDownPx,
        passedAnchorDetentBack = passedBack,
        thresholdPx = revealThresholdPx,
        hysteresisPx = hysteresisPx,
        backOffStepPx = backOffStepPx,
        vectorLocked = isCategoryVectorLocked
    )
    overScrollBoundaryAccumulator = bottomOverscrollLatch.accumulatorPx
    settingsRevealHapticFired = bottomOverscrollLatch.revealHapticFired
    overScrollAnchorRawY = if (inBottomZone && !bottomOverscrollLatch.disarmedForSession && pullDownPx > 0f) {
        effectiveBottomAnchorY
    } else {
        -1f
    }

    when (outcome) {
        OverscrollEdgeLatch.Outcome.ARMED_WITH_HAPTIC -> {
            if (!settingsCategoryAppended) {
                settingsCategoryAppended = true
                val mutableCats = cachedCategories.toMutableList()
                if (mutableCats.none { it.id == "launcher_settings_virtual_id" }) {
                    mutableCats.add(
                        LightspeedDataBridge.CategoryNode("launcher_settings_virtual_id", overscrollSlotLabel(overscrollBottomSlot))
                    )
                    cachedCategories = mutableCats
                }
            }
            val settingsIdx = cachedCategories.indexOfLast { it.id == "launcher_settings_virtual_id" }
            if (settingsIdx >= 0 && !isCategoryVectorLocked && activeCatIndex != settingsIdx) {
                activeCatIndex = settingsIdx
                hudScrollOffset = 0f
                computeHudSlotBounds()
                scheduleDebouncedWidgetAttach()
            }
            triggerCruiseSettingsRevealHaptic()
        }
        OverscrollEdgeLatch.Outcome.BOUNCED_OFF_LOCKED -> {
            settingsCategoryAppended = false
            settingsRevealHapticFired = false
            overScrollBoundaryAccumulator = 0f
            overScrollAnchorRawY = -1f
            if (cachedCategories.any { it.id == "launcher_settings_virtual_id" }) {
                cachedCategories = cachedCategories.filterNot { it.id == "launcher_settings_virtual_id" }
            }
            val lastRealIdx = (baseCatCount - 1).coerceAtLeast(0).coerceAtMost((cachedCategories.size - 1).coerceAtLeast(0))
            activeCatIndex = lastRealIdx
            categoryFilteredAnchorY = rawY
            hudScrollOffset = 0f
            computeHudSlotBounds()
            scheduleDebouncedWidgetAttach()
            triggerCruiseCategoryHaptic()
        }
        OverscrollEdgeLatch.Outcome.NONE -> Unit
    }
    return bottomOverscrollLatch.glideFraction(revealThresholdPx) to (outcome == OverscrollEdgeLatch.Outcome.BOUNCED_OFF_LOCKED)
}
