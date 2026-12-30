package com.sbf.lightspeed

import android.media.AudioManager
import android.provider.Settings
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedTimeoutEngine
import com.sbf.lightspeed.system.SonicDeckManager
import com.sbf.lightspeed.system.logSwallowed
import kotlin.math.abs
import kotlin.math.hypot

private var holdMotionAnchorX = 0f
private var holdMotionAnchorY = 0f
private var scrubVerticalTravelPx = 0f

internal fun resetHoldMotionAnchor(x: Float, y: Float) {
    holdMotionAnchorX = x
    holdMotionAnchorY = y
    scrubVerticalTravelPx = 0f
}

private fun LightspeedCruiseOverlay.updateCompoundFingerBar(
    stage: Int,
    progress: Float,
    caption: String
) {
    LightspeedStatusBarOverlay.updateGestureFingerProgress(
        context = context,
        stage = stage,
        progress = progress,
        caption = caption,
        isLeftFlank = false
    )
}

internal fun LightspeedCruiseOverlay.processMacroGestureMove(rawX: Float, rawY: Float, density: Float): Boolean {
    if (isHoldFired && currentDetectedGesture != MacroGesture.SCRUBBING) {
        return true
    }
    val previousGesture = currentDetectedGesture
    val deltaX = rawX - gestureStartX
    val deltaY = rawY - gestureStartY

    if (rawX < lowestXReached) lowestXReached = rawX
    if (rawY > highestYReached) highestYReached = rawY
    if (rawY < lowestYReached) lowestYReached = rawY

    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val longSwipeThresholdDp = LightspeedPreferences.getDeflectorLongSwipeThresholdDp(context, isLandscape)
    val thresholdX_Scrub = (longSwipeThresholdDp.toFloat() * density).coerceAtMost(screenW * 0.45f)

    if (currentDetectedGesture == MacroGesture.NONE) {
        if (deltaX < -(22f * density) && abs(deltaX) > abs(deltaY)) {
            currentDetectedGesture = MacroGesture.SWIPE_LEFT
            initialLeftSweepDistance = -deltaX
        } else if (deltaY < (-25f * density) && abs(deltaY) > abs(deltaX)) {
            currentDetectedGesture = MacroGesture.SWIPE_UP
        } else if (deltaY > (25f * density) && abs(deltaY) > abs(deltaX)) {
            currentDetectedGesture = MacroGesture.SWIPE_DOWN
        }
    }

    when (currentDetectedGesture) {
        MacroGesture.SWIPE_LEFT -> {
            val zoneName = if (currentActiveZone == TouchZone.TOP_EDGE) "TOP" else "BOTTOM"
            val effectiveIsLeft = if (com.sbf.lightspeed.system.DeflectorActionResolver.isDeflectorSwapActive()) {
                !isOpenedFromLeftFlank
            } else {
                isOpenedFromLeftFlank
            }
            val isScrubLinked = LightspeedPreferences.isScrubRegionsLinked(context, effectiveIsLeft)
            val dynamicZone = if (isScrubLinked || prefs().getBoolean("pref_sidebar_link_gestures", false)) "TOP" else zoneName
            val sidePrefix = if (effectiveIsLeft) "LEFT_" else ""
            val scrubKey = "pref_macro_action_${sidePrefix}${dynamicZone}_SCRUBBING"
            val assignedScrub = prefs().getString(scrubKey, null)
                ?: com.sbf.lightspeed.system.LightspeedPreferencesDefaults.getDefaultActionForGestureKey(scrubKey)

            val currentReturnRightDistance = rawX - lowestXReached
            val turnThresholdY = 25f * density
            val reboundThresholdX = 18f * density
            if (deltaY < -turnThresholdY) {
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                currentDetectedGesture = MacroGesture.SWIPE_LEFT_UP
                updateCompoundFingerBar(2, 1f, "INWARD -> UP")
            } else if (deltaY > turnThresholdY) {
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                currentDetectedGesture = MacroGesture.SWIPE_LEFT_DOWN
                updateCompoundFingerBar(2, 1f, "INWARD -> DOWN")
            } else if (currentReturnRightDistance > reboundThresholdX) {
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                currentDetectedGesture = MacroGesture.SWIPE_LEFT_BACK
                updateCompoundFingerBar(2, 1f, "INWARD -> BACK")
            } else if (assignedScrub != "none" && (-deltaX) > thresholdX_Scrub) {
                LightspeedStatusBarOverlay.updateInwardSwipeProgress(stage = 2, progress = 0.25f, isLeftFlank = false)
                CruiseScrubEngine.resetScrubState()
                currentDetectedGesture = MacroGesture.SCRUBBING
                scrubStartX = rawX
                scrubVerticalTravelPx = 0f
                activeHoldScrubAction = assignedScrub
                activeHoldScrubActionKey = scrubKey
                uiHandler.removeCallbacks(holdTimerRunnable)
                aggregateScrubAccumulator = 0f
                if (!isScrubEntranceHapticFired) {
                    triggerDeflectorHaptic(isClick = true)
                    isScrubEntranceHapticFired = true
                }
                when (assignedScrub) {
                    "system:volume", "scrub:volume" -> {
                        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val volResolution = prefs().getInt(LightspeedPreferences.KEY_VOLUME_SCRUB_RESOLUTION, 100).coerceIn(5, 100)
                        val pct = kotlin.math.round(currentVol * 100f / maxVol.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                        activeScrubVolumePct = pct
                        scrubHudTitle = "MEDIA VOLUME"
                        scrubHudValue = "$pct%"
                        dispatchScrubHud(scrubHudTitle, scrubHudValue, (pct * volResolution / 100).coerceIn(0, volResolution), volResolution)
                    }
                    "system:brightness", "scrub:brightness" -> {
                        val currentBrightness = com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.getSystemBrightness(context)
                        activeScrubBrightness = currentBrightness
                        val brightResolution = prefs().getInt(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_RESOLUTION, 32).coerceIn(10, 254)
                        scrubHudTitle = "BRIGHTNESS"
                        scrubHudValue = "${(currentBrightness * 100 / 255)}%"
                        dispatchScrubHud(scrubHudTitle, scrubHudValue, (currentBrightness * brightResolution / 255), brightResolution)
                    }
                    "system:screen_timeout" -> {
                        scrubHudTitle = "SHIP GOES DARK IN"
                        val idx = LightspeedTimeoutEngine.getCurrentTimeoutIndex(context)
                            .coerceIn(0, LightspeedTimeoutEngine.TIMEOUT_STEPS.lastIndex)
                        scrubHudValue = LightspeedTimeoutEngine.TIMEOUT_STEPS[idx].second
                        dispatchScrubHud(scrubHudTitle, scrubHudValue, idx, LightspeedTimeoutEngine.TIMEOUT_STEPS.size)
                    }
                    "system:scroll_scrub", "scrub:scroll" -> {
                        scrubHudTitle = "SCROLL SCRUB"
                        scrubHudValue = "ACTIVE"
                        dispatchScrubHud(scrubHudTitle, scrubHudValue, 1, 1)
                    }
                    "system:media_scrubber" -> {
                        val res = CruiseScrubEngine.executeMediaScrub(context, prefs(), 0, activeHoldScrubActionKey)
                        scrubHudTitle = res.title
                        scrubHudValue = res.value
                        dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    }
                    "system:scrub_gravity", "scrub:gravity" -> {
                        val res = CruiseScrubEngine.executeGravityScrub(context, -1, 0, commit = false)
                        activeScrubGravityStop = res.currentValue
                        scrubHudTitle = res.title
                        scrubHudValue = res.value
                        dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    }
                }
                invalidate()
            } else if (currentReturnRightDistance > (4f * density)) {
                updateCompoundFingerBar(1, (currentReturnRightDistance / reboundThresholdX).coerceIn(0f, 1f), "INWARD -> BACK")
            } else if (abs(deltaY) > (6f * density)) {
                val cap = if (deltaY < 0f) "INWARD -> UP" else "INWARD -> DOWN"
                updateCompoundFingerBar(1, (abs(deltaY) / turnThresholdY).coerceIn(0f, 1f), cap)
            } else if (assignedScrub != "none") {
                val stage1Start = 22f * density
                val stage1Span = (thresholdX_Scrub - stage1Start).coerceAtLeast(1f)
                val stage1Frac = (((-deltaX) - stage1Start) / stage1Span).coerceIn(0f, 1f)
                LightspeedStatusBarOverlay.updateInwardSwipeProgress(stage = 1, progress = stage1Frac, isLeftFlank = false)
            }
        }
        MacroGesture.SWIPE_UP -> {
            val downReturn = rawY - lowestYReached
            val reboundT = 22f * density
            val turnT = 25f * density
            if (downReturn > reboundT) {
                currentDetectedGesture = MacroGesture.SWIPE_UP_DOWN
                updateCompoundFingerBar(2, 1f, "UP -> DOWN")
            } else if (deltaX < -turnT) {
                currentDetectedGesture = MacroGesture.SWIPE_UP_LEFT
                updateCompoundFingerBar(2, 1f, "UP -> INWARD")
            } else if (downReturn > (5f * density)) {
                updateCompoundFingerBar(1, (downReturn / reboundT).coerceIn(0f, 1f), "UP -> DOWN")
            } else if (-deltaX > (6f * density)) {
                updateCompoundFingerBar(1, ((-deltaX) / turnT).coerceIn(0f, 1f), "UP -> INWARD")
            }
        }
        MacroGesture.SWIPE_DOWN -> {
            val upReturn = highestYReached - rawY
            val reboundT = 22f * density
            val turnT = 25f * density
            if (upReturn > reboundT) {
                currentDetectedGesture = MacroGesture.SWIPE_DOWN_UP
                updateCompoundFingerBar(2, 1f, "DOWN -> UP")
            } else if (deltaX < -turnT) {
                currentDetectedGesture = MacroGesture.SWIPE_DOWN_LEFT
                updateCompoundFingerBar(2, 1f, "DOWN -> INWARD")
            } else if (upReturn > (5f * density)) {
                updateCompoundFingerBar(1, (upReturn / reboundT).coerceIn(0f, 1f), "DOWN -> UP")
            } else if (-deltaX > (6f * density)) {
                updateCompoundFingerBar(1, ((-deltaX) / turnT).coerceIn(0f, 1f), "DOWN -> INWARD")
            }
        }
        MacroGesture.SCRUBBING -> {
            // Rebound-escape fix for the SCRUBBING threshold quirk:
            // If the user hasn't actively scrubbed vertically yet (< 10dp) and pulls back toward
            // the origin edge (> 18dp), exit SCRUBBING cleanly into Swipe-Inward -> Back.
            val returnTowardRight = rawX - lowestXReached
            if (!isHoldFired && scrubVerticalTravelPx < (10f * density) && returnTowardRight > (18f * density)) {
                LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                LightspeedStatusBarOverlay.dismissActionHud(0L)
                activeHoldScrubAction = null
                activeHoldScrubActionKey = null
                activeScrubGravityStop = -1
                currentDetectedGesture = MacroGesture.SWIPE_LEFT_BACK
                updateCompoundFingerBar(2, 1f, "INWARD -> BACK")
                invalidate()
            } else {
                uiHandler.removeCallbacks(holdTimerRunnable)
                if (!isScrubEntranceHapticFired) {
                    triggerDeflectorHaptic(isClick = true)
                    isScrubEntranceHapticFired = true
                }

                val isVolume = activeHoldScrubAction == "scrub:volume" || activeHoldScrubAction == "system:volume"
                val isBrightness = activeHoldScrubAction == "scrub:brightness" || activeHoldScrubAction == "system:brightness"
                val isAudioDockEnabled = prefs().getBoolean(LightspeedPreferences.KEY_SONIC_DECK_ENABLED, true) &&
                    prefs().getBoolean(LightspeedPreferences.KEY_SONIC_DECK_RIGHT_ENABLED, true)
                val isVistaDockEnabled = prefs().getBoolean(LightspeedPreferences.KEY_VISTA_DECK_ENABLED, true) &&
                    prefs().getBoolean(LightspeedPreferences.KEY_VISTA_DECK_RIGHT_ENABLED, true)

                val inwardPull = (if (isOpenedFromLeftFlank) (rawX - scrubStartX) else (scrubStartX - rawX)).coerceAtLeast(0f)
                val distToHalfScreen = if (isOpenedFromLeftFlank) ((screenW * 0.5f) - scrubStartX) else (scrubStartX - (screenW * 0.5f))
                val remainingInwardRoom = if (isOpenedFromLeftFlank) (screenW - scrubStartX) else scrubStartX
                val basePullThreshold = minOf(80f * density, maxOf(56f * density, distToHalfScreen))
                val pullThreshold = minOf(basePullThreshold, (remainingInwardRoom * 0.75f).coerceAtLeast(32f * density))
                val deadzone = 12f * density
                val targetDeck = when {
                    isVolume && isAudioDockEnabled -> "SONIC"
                    isBrightness && isVistaDockEnabled -> "VISTA"
                    else -> null
                }
                if (targetDeck != null) {
                    val progress = if (inwardPull <= deadzone) {
                        0f
                    } else {
                        ((inwardPull - deadzone) / (pullThreshold - deadzone).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                    LightspeedStatusBarOverlay.updateScrubContinuum(progress, targetDeck)
                }
                if (inwardPull >= pullThreshold && targetDeck != null) {
                    currentDetectedGesture = MacroGesture.NONE
                    macroTrackingActive = false
                    isCruising = false
                    isCurrentlyTouched = false
                    dismissOverlay()
                    com.sbf.lightspeed.system.LightspeedHapticEngine.deflectorDeepPull(context)
                    LightspeedStatusBarOverlay.clearInwardSwipeProgress()
                    LightspeedStatusBarOverlay.dismissActionHud(0L)
                    val targetMode = if (isVolume) {
                        com.sbf.lightspeed.system.SystemDeckMode.SONIC
                    } else {
                        com.sbf.lightspeed.system.SystemDeckMode.VISTA
                    }
                    service?.let { com.sbf.lightspeed.system.UnifiedSystemDeckHost.show(it, targetMode, fromContinuum = true) }
                    return true
                }

                val dy = rawY - lastTouchRawY
                scrubVerticalTravelPx += abs(dy)
                val pixelDelta = -dy
                executeLinearScrubTrack(currentActiveZone, pixelDelta)
            }
        }
        else -> {}
    }

    if (currentDetectedGesture != MacroGesture.SCRUBBING && !currentDetectedGesture.name.endsWith("_HOLD")) {
        if (currentDetectedGesture != previousGesture) {
            if (previousGesture == MacroGesture.NONE) {
                if (LightspeedPreferences.isDeflectorGlowOnGestureStep(context)) {
                    triggerGlow(500L)
                }
                com.sbf.lightspeed.system.LightspeedHapticEngine.deflectorTick(context)
            } else {
                val name = currentDetectedGesture.name
                if (name.endsWith("_BACK") || name == "SWIPE_UP_DOWN" || name == "SWIPE_DOWN_UP") {
                    com.sbf.lightspeed.system.LightspeedHapticEngine.deflectorRebound(context)
                } else {
                    com.sbf.lightspeed.system.LightspeedHapticEngine.deflectorTwoStep(context)
                }
            }
            holdMotionAnchorX = rawX
            holdMotionAnchorY = rawY
            resetHoldTimer()
        } else if (currentDetectedGesture != MacroGesture.NONE) {
            // Defer hold-action firing while the pointer is still actively moving toward Scrub / long-pull
            if (hypot((rawX - holdMotionAnchorX).toDouble(), (rawY - holdMotionAnchorY).toDouble()) >= (6f * density)) {
                holdMotionAnchorX = rawX
                holdMotionAnchorY = rawY
                resetHoldTimer()
            }
        }
    }

    lastTouchRawX = rawX
    lastTouchRawY = rawY
    return false
}
