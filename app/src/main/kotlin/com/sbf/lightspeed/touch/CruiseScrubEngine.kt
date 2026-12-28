package com.sbf.lightspeed

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedTimeoutEngine
import kotlin.math.abs
import kotlin.math.roundToInt

data class ScrubResult(
    val title: String,
    val value: String,
    val currentValue: Int,
    val stepIndex: Int,
    val totalSteps: Int
)

object CruiseScrubEngine {

    private var wasAboveCeilingZone = false
    private var wasAboveTimeoutCeilingZone = false
    private val scrubIpcExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pendingStreamVol = java.util.concurrent.atomic.AtomicInteger(-1)
    private val lastDispatchedStreamVol = java.util.concurrent.atomic.AtomicInteger(-1)
    private val pendingBrightness = java.util.concurrent.atomic.AtomicInteger(-1)
    private val lastDispatchedBrightness = java.util.concurrent.atomic.AtomicInteger(-1)

    fun resetScrubState() {
        wasAboveCeilingZone = false
        wasAboveTimeoutCeilingZone = false
        lastDispatchedStreamVol.set(-1)
        lastDispatchedBrightness.set(-1)
    }

    fun dispatchScrubHud(
        context: Context,
        prefs: SharedPreferences,
        scrubType: String,
        actionKey: String?,
        title: String,
        value: String,
        stepIndex: Int,
        totalSteps: Int
    ) {
        val isBrightness = scrubType == "scrub:brightness" || scrubType == "system:brightness" || title == "BRIGHTNESS"
        val isVolume = scrubType == "scrub:volume" || scrubType == "system:volume" || title == "MEDIA VOLUME"
        val isTimeout = scrubType == "system:screen_timeout" || title.contains("DARK", ignoreCase = true)
        val isScroll = scrubType == "system:scroll_scrub" || title.contains("SCROLL", ignoreCase = true)
        val isGravity = scrubType == "system:scrub_gravity" || scrubType == "scrub:gravity" || title.contains("GRAVITY", ignoreCase = true)

        val showHud = when {
            isBrightness -> prefs.getBoolean(LightspeedPreferences.KEY_HUD_BRIGHTNESS_ENABLED, true)
            isVolume -> prefs.getBoolean(LightspeedPreferences.KEY_HUD_VOLUME_ENABLED, true)
            else -> true
        }
        if (showHud) {
            val fallbackKey = actionKey ?: "pref_macro_action_SCRUBBING"
            val hudStyle = LightspeedPreferences.resolveHudStyle(prefs, fallbackKey, scrubType)
            if (scrubType == "system:media_scrubber" && hudStyle == "prism_timeline") {
                com.sbf.lightspeed.system.LightspeedMediaManager.showScrubber(context)
                return
            }
            val hudColorMode = LightspeedPreferences.resolveHudColorMode(prefs, fallbackKey, scrubType)

            LightspeedStatusBarOverlay.showActionHud(
                title = title,
                value = value,
                stepIndex = stepIndex,
                totalSteps = totalSteps,
                durationMs = 0L,
                style = hudStyle,
                colorMode = hudColorMode
            )
        }
    }

    fun executeGravityScrub(
        context: Context,
        currentStopIndex: Int,
        steps: Int,
        commit: Boolean = false,
        onHaptic: (() -> Unit)? = null
    ): ScrubResult {
        val stops = com.sbf.lightspeed.system.LightspeedOrientationManager.GravityScrubStop.entries
        val startIdx = if (currentStopIndex < 0) {
            com.sbf.lightspeed.system.LightspeedOrientationManager.getCurrentGravityScrubStop(context).index
        } else {
            currentStopIndex.coerceIn(0, stops.lastIndex)
        }
        val nextIdx = com.sbf.lightspeed.system.LightspeedOrientationManager.stepGravityScrubIndex(startIdx, steps)
        val targetStop = stops[nextIdx]
        if (nextIdx != startIdx) {
            onHaptic?.invoke()
            if (commit) {
                com.sbf.lightspeed.system.LightspeedOrientationManager.applyGravityScrubStop(context, targetStop)
            }
        }
        return ScrubResult(
            title = "SYNTHETIC GRAVITY",
            value = targetStop.hudLabel,
            currentValue = nextIdx,
            stepIndex = nextIdx,
            totalSteps = stops.size
        )
    }

    fun commitGravityScrub(context: Context, pendingStopIndex: Int): Boolean {
        if (pendingStopIndex < 0) return false
        val stops = com.sbf.lightspeed.system.LightspeedOrientationManager.GravityScrubStop.entries
        val targetStop = stops[pendingStopIndex.coerceIn(0, stops.lastIndex)]
        return com.sbf.lightspeed.system.LightspeedOrientationManager.applyGravityScrubStop(context, targetStop)
    }

    fun executeVolumeScrub(
        context: Context,
        prefs: SharedPreferences,
        audioManager: AudioManager,
        currentPct: Int,
        steps: Int,
        onHaptic: (() -> Unit)? = null
    ): ScrubResult {
        val volResolution = prefs.getInt(LightspeedPreferences.KEY_VOLUME_SCRUB_RESOLUTION, 100).coerceIn(5, 100)
        val volStep = prefs.getInt(LightspeedPreferences.KEY_VOLUME_SCRUB_STEP, (100f / volResolution).roundToInt().coerceIn(1, 20))
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curPct = if (currentPct < 0) {
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            kotlin.math.round(curVol * 100f / maxVol.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        } else currentPct
        val targetPct = (curPct + (steps * volStep)).coerceIn(0, 100)
        val targetStreamVol = kotlin.math.round(targetPct * maxVol / 100f).toInt().coerceIn(0, maxVol)
        val prevStreamVol = lastDispatchedStreamVol.get().let {
            if (it >= 0) it else audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        val showNativeUi = prefs.getBoolean(LightspeedPreferences.KEY_VOLUME_SHOW_NATIVE_SLIDER, false)
        val flags = if (showNativeUi) AudioManager.FLAG_SHOW_UI else 0
        if (targetStreamVol != prevStreamVol) {
            lastDispatchedStreamVol.set(targetStreamVol)
            val prevPending = pendingStreamVol.getAndSet(targetStreamVol)
            if (prevPending == -1) {
                val appCtx = context.applicationContext
                scrubIpcExecutor.execute {
                    val v = pendingStreamVol.getAndSet(-1)
                    if (v >= 0) {
                        try {
                            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, v, flags)
                        } catch (_: Exception) {}
                    }
                }
            }
            onHaptic?.invoke()
        }
        return ScrubResult(
            title = "MEDIA VOLUME",
            value = "$targetPct%",
            currentValue = targetPct,
            stepIndex = (targetPct * volResolution / 100).coerceIn(0, volResolution),
            totalSteps = volResolution
        )
    }

    fun executeBrightnessScrub(
        context: Context,
        prefs: SharedPreferences,
        currentBrightness: Int,
        steps: Int,
        stepMultiplier: Float = 1f,
        onHaptic: (() -> Unit)? = null
    ): ScrubResult? {
        if (!Settings.System.canWrite(context)) {
            LightspeedTimeoutEngine.requestWriteSettingsPermission(context)
            return null
        }
        val brightResolution = prefs.getInt(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_RESOLUTION, 32).coerceIn(10, 254)
        val brightStep = prefs.getInt(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_STEP, (255f / brightResolution).roundToInt().coerceIn(1, 32))
        val curBright = if (currentBrightness < 0) {
            val activeVideoOverride = com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.getActiveVideoOverride()
            if (activeVideoOverride != null && activeVideoOverride > 1.0f) {
                (activeVideoOverride * 255f).toInt()
            } else {
                com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.getSystemBrightness(context)
            }
        } else currentBrightness

        // Check bottom extreme mode configured by user ("extra_dim", "smart_pixels", "eye_care", or "none")
        val bottomExtreme = prefs.getString(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_BOTTOM_EXTREME, LightspeedPreferences.SCRUB_EXTREME_NONE) ?: LightspeedPreferences.SCRUB_EXTREME_NONE

        // Seamless Sub-Zero Dimming: route based on user choice
        val isExtraDimEnabled = prefs.getBoolean(LightspeedPreferences.KEY_EXTRA_DIM_ENABLED, false)
        val rawDimLevel = prefs.getInt(LightspeedPreferences.KEY_EXTRA_DIM_LEVEL, 40).let { if (it in 10..90) it else 40 }
        val currentDimLevel = if (isExtraDimEnabled) rawDimLevel else 0
        if (curBright <= 3 && steps < 0) {
            when (bottomExtreme) {
                LightspeedPreferences.SCRUB_EXTREME_SMART_PIXELS -> {
                    val curPat = prefs.getInt(LightspeedPreferences.KEY_SMART_PIXELS_PATTERN, 25)
                    val newPat = (curPat + (-steps * 10)).coerceIn(15, 80)
                    com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.setEnabled(context, true, newPat)
                    onHaptic?.invoke()
                    return ScrubResult(
                        title = "SMART PIXELS",
                        value = "$newPat%",
                        currentValue = 1,
                        stepIndex = (newPat / 10),
                        totalSteps = 8
                    )
                }
                LightspeedPreferences.SCRUB_EXTREME_EYE_CARE -> {
                    val curKelvin = prefs.getInt(
                        LightspeedPreferences.KEY_EYE_CARE_TEMP,
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.DEFAULT_KELVIN
                    ).coerceIn(
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.MIN_KELVIN,
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.MAX_KELVIN
                    )
                    val newKelvin = (curKelvin - (-steps * 200)).coerceIn(
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.MIN_KELVIN,
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.MAX_KELVIN
                    )
                    com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.applyEyeCare(context, true, newKelvin)
                    onHaptic?.invoke()
                    return ScrubResult(
                        title = "EYE CARE",
                        value = "${newKelvin}K",
                        currentValue = 1,
                        stepIndex = ((com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.MAX_KELVIN - newKelvin) / 280),
                        totalSteps = 10
                    )
                }
                LightspeedPreferences.SCRUB_EXTREME_EXTRA_DIM -> {
                    // Extra Dim
                    val newDimLevel = (currentDimLevel + (-steps * 10)).coerceIn(10, 90)
                    if (newDimLevel != currentDimLevel) {
                        com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.applyExtraDim(context, true, newDimLevel)
                        onHaptic?.invoke()
                    }
                    // Auto-sovereignty engaged sub-zero so media players cannot override Extra Dim
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setVideoOverride(context, 0.004f)
                    return ScrubResult(
                        title = "EXTRA DIM",
                        value = if (newDimLevel >= 90) "90% (MAX)" else "$newDimLevel%",
                        currentValue = 1,
                        stepIndex = (newDimLevel / 10),
                        totalSteps = 10
                    )
                }
                else -> {
                    // None / Deselected: Clamp at 1% brightness with haptic feedback
                    onHaptic?.invoke()
                    return ScrubResult(
                        title = "BRIGHTNESS",
                        value = "1% (MIN)",
                        currentValue = 1,
                        stepIndex = 0,
                        totalSteps = brightResolution
                    )
                }
            }
        } else if (isExtraDimEnabled && steps > 0) {
            val newDimLevel = (currentDimLevel - (steps * 10)).coerceIn(0, 90)
            val preservedBright = curBright.coerceIn(1, 255)
            if (newDimLevel == 0) {
                com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.disableExtraDimIfActive(context)
                com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.clearVideoOverride(context)
            } else {
                com.sbf.lightspeed.system.display.LightspeedEyeCareEngine.applyExtraDim(context, true, newDimLevel)
                if (curBright <= 3) {
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setVideoOverride(context, 0.004f)
                }
            }
            onHaptic?.invoke()
            return if (newDimLevel > 0) {
                ScrubResult(
                    title = "EXTRA DIM",
                    value = "$newDimLevel%",
                    currentValue = preservedBright,
                    stepIndex = (newDimLevel / 10),
                    totalSteps = 10
                )
            } else {
                ScrubResult(
                    title = "BRIGHTNESS",
                    value = "${(preservedBright * 100 / 255).coerceAtLeast(1)}%",
                    currentValue = preservedBright,
                    stepIndex = (preservedBright * brightResolution / 255),
                    totalSteps = brightResolution
                )
            }
        }

        val isAccelEnabled = prefs.getBoolean(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_ACCELERATION_ENABLED, true)
        val accelRate = if (isAccelEnabled) {
            val userRate = prefs.getInt(LightspeedPreferences.KEY_BRIGHTNESS_SCRUB_ACCELERATION_RATE, 15).coerceIn(5, 50) / 10f
            // Exponential velocity curve: continuous large step deltas scale progressively
            val absSteps = abs(steps)
            1f + ((absSteps - 1).coerceAtLeast(0) * (userRate * 0.15f))
        } else {
            1f
        }

        val delta = (steps * brightStep * stepMultiplier * accelRate).roundToInt()
        val rawTargetBrightness = curBright + delta

        val isVideoOverrideCurrentlyActive = com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.getActiveVideoOverride() != null

        // Over-ceiling discrete trigger tunnel: scrubbing past 100% (rawTargetBrightness > 255)
        // acts strictly as an entry tunnel that toggles the Brightness Override latch on/off.
        // It does NOT act as a 100%..120% numeric slider range.
        if (rawTargetBrightness > 255) {
            // Edge-triggered toggle: only flip latch state on the transition from <=255 to >255
            if (!wasAboveCeilingZone) {
                wasAboveCeilingZone = true
                val nextOverrideState = !isVideoOverrideCurrentlyActive
                if (nextOverrideState) {
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setSystemBrightness(context, 255)
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setVideoOverride(context, 1.0f)
                } else {
                    com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.clearVideoOverride(context)
                }
                onHaptic?.invoke()
            }
            val activeNow = com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.getActiveVideoOverride() != null
            return ScrubResult(
                title = "⚡ BRIGHTNESS OVERRIDE",
                value = if (activeNow) "LATCHED ON" else "RELEASED",
                currentValue = 255,
                stepIndex = if (activeNow) 1 else 0,
                totalSteps = 1
            )
        }

        // Below or at 100% threshold: reset the crossing flag so crossing above 100% again can toggle
        wasAboveCeilingZone = false

        val targetBrightness = rawTargetBrightness.coerceIn(1, 255)

        val prevBright = lastDispatchedBrightness.get().let {
            if (it >= 0) it else curBright
        }
        if (abs(targetBrightness - prevBright) >= 1) {
            lastDispatchedBrightness.set(targetBrightness)
            val prevPending = pendingBrightness.getAndSet(targetBrightness)
            if (prevPending == -1) {
                val appCtx = context.applicationContext
                scrubIpcExecutor.execute {
                    val b = pendingBrightness.getAndSet(-1)
                    if (b >= 1) {
                        try {
                            com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setSystemBrightness(appCtx, b)
                        } catch (_: Exception) {}
                    }
                }
            }
            if (isVideoOverrideCurrentlyActive) {
                // If Video Override is latched ON, update overlay brightness to maintain sovereignty at the chosen level
                val pct = (targetBrightness / 255f).coerceIn(0.01f, 1.0f)
                com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.setVideoOverride(context, pct)
            }
            onHaptic?.invoke()
        }

        return ScrubResult(
            title = if (isVideoOverrideCurrentlyActive) "⚡ BRIGHTNESS OVERRIDE" else "BRIGHTNESS",
            value = "${(targetBrightness * 100 / 255)}%",
            currentValue = targetBrightness,
            stepIndex = (targetBrightness * brightResolution / 255),
            totalSteps = brightResolution
        )
    }

    fun executeTimeoutScrub(
        context: Context,
        steps: Int,
        onHaptic: (() -> Unit)? = null
    ): ScrubResult {
        val curIdx = LightspeedTimeoutEngine.getCurrentTimeoutIndex(context)
        val rawTarget = curIdx + steps
        // Hidden top-most scrub toggle: scrubbing past the 30m ceiling toggles
        // "Keep screen always on while charging" (for plugged-in tablet use).
        if (rawTarget > LightspeedTimeoutEngine.TIMEOUT_STEPS.lastIndex) {
            if (!wasAboveTimeoutCeilingZone) {
                wasAboveTimeoutCeilingZone = true
                LightspeedTimeoutEngine.toggleStayOnWhileCharging(context)
                onHaptic?.invoke()
            }
            val enabledNow = LightspeedTimeoutEngine.isStayOnWhileChargingEnabled(context)
            return ScrubResult(
                title = "STAY ON WHILE CHARGING",
                value = if (enabledNow) "ON · PLUGGED" else "OFF",
                currentValue = LightspeedTimeoutEngine.TIMEOUT_STEPS.lastIndex,
                stepIndex = if (enabledNow) LightspeedTimeoutEngine.TIMEOUT_STEPS.size else LightspeedTimeoutEngine.TIMEOUT_STEPS.lastIndex,
                totalSteps = LightspeedTimeoutEngine.TIMEOUT_STEPS.size
            )
        }
        wasAboveTimeoutCeilingZone = false
        val targetIndex = rawTarget.coerceIn(0, LightspeedTimeoutEngine.TIMEOUT_STEPS.lastIndex)
        val stepResult = LightspeedTimeoutEngine.setStepIndex(context, targetIndex)
        val label = stepResult.second
        if (targetIndex != curIdx) {
            onHaptic?.invoke()
        }
        return ScrubResult(
            title = "SHIP GOES DARK IN",
            value = label,
            currentValue = targetIndex,
            stepIndex = targetIndex,
            totalSteps = LightspeedTimeoutEngine.TIMEOUT_STEPS.size
        )
    }

    fun executeMediaScrub(
        context: Context,
        prefs: SharedPreferences,
        steps: Int,
        actionKey: String?,
        onHaptic: (() -> Unit)? = null
    ): ScrubResult {
        if (steps != 0) {
            com.sbf.lightspeed.system.LightspeedMediaManager.stepHardwareScrubber(
                context = context,
                isForward = steps > 0,
                steps = steps
            )
            onHaptic?.invoke()
        }
        val hudStyle = LightspeedPreferences.resolveHudStyle(
            prefs,
            actionKey ?: "pref_macro_action_SCRUBBING",
            "system:media_scrubber"
        )
        if (hudStyle == "prism_timeline") {
            com.sbf.lightspeed.system.LightspeedMediaManager.showScrubber(context)
        }
        val track = com.sbf.lightspeed.system.LightspeedMediaManager.getActiveTrackInfo(context)
        val stepSec = prefs.getInt(LightspeedPreferences.KEY_MEDIA_SCRUB_STEP_SEC, 5).coerceIn(2, 60)
        val title = if (track.title.isNotBlank()) {
            "MEDIA · ${track.title.uppercase()}"
        } else {
            "MEDIA TIMELINE"
        }
        val value = when {
            track.durationMs > 0L -> {
                val posStr = com.sbf.lightspeed.system.LightspeedMediaScrubberOverlay.formatTime(track.positionMs)
                val durStr = com.sbf.lightspeed.system.LightspeedMediaScrubberOverlay.formatTime(track.durationMs)
                "$posStr / $durStr"
            }
            steps > 0 -> "+${stepSec * abs(steps)}s SEEK ▸▸"
            steps < 0 -> "◂◂ -${stepSec * abs(steps)}s SEEK"
            track.isPlaying -> "${com.sbf.lightspeed.system.LightspeedMediaScrubberOverlay.formatTime(track.positionMs)} · LIVE"
            else -> "READY (${stepSec}s STEP)"
        }
        val stepIdx = if (track.durationMs > 0L) {
            ((track.positionMs * 100L) / track.durationMs).toInt().coerceIn(0, 100)
        } else {
            50
        }
        return ScrubResult(
            title = title,
            value = value,
            currentValue = stepIdx,
            stepIndex = stepIdx,
            totalSteps = 100
        )
    }
}

internal fun LightspeedCruiseOverlay.dispatchScrubHud(title: String, value: String, stepIndex: Int, totalSteps: Int) {
    val prefs = prefs()
    val isFlankUnified = prefs.getBoolean("pref_sidebar_right_link_flank_actions", true)
    val dynamicZone = if (isFlankUnified) "UNIFIED" else (if (currentActiveZone == TouchZone.TOP_EDGE) "TOP" else "BOTTOM")
    val fallbackKey = activeHoldScrubActionKey ?: "pref_macro_action_${dynamicZone}_SCRUBBING"
    CruiseScrubEngine.dispatchScrubHud(
        context = context,
        prefs = prefs,
        scrubType = activeHoldScrubAction ?: "",
        actionKey = fallbackKey,
        title = title,
        value = value,
        stepIndex = stepIndex,
        totalSteps = totalSteps
    )
}

internal fun LightspeedCruiseOverlay.executeLinearScrubTrack(zone: TouchZone, pixelDelta: Float) {
    val zoneName = if (zone == TouchZone.TOP_EDGE) "TOP" else "BOTTOM"
    val prefs = prefs()
    val isScrubLinked = LightspeedPreferences.isScrubRegionsLinked(context, isOpenedFromLeftFlank)
    val dynamicZone = if (isScrubLinked || prefs.getBoolean("pref_sidebar_link_gestures", false)) "TOP" else zoneName
    val assignedScrub = activeHoldScrubAction ?: (prefs.getString("pref_macro_action_${dynamicZone}_SCRUBBING", "none") ?: "none")

    if (assignedScrub == "none") return

    aggregateScrubAccumulator += pixelDelta
    val sensitivityThreshold = 28f

    if (abs(aggregateScrubAccumulator) >= sensitivityThreshold) {
        val steps = (aggregateScrubAccumulator / sensitivityThreshold).toInt()
        aggregateScrubAccumulator %= sensitivityThreshold
        if (steps != 0) {
            LightspeedHapticEngine.scrubTick(context)
        }

        when (assignedScrub) {
            "scrub:volume", "system:volume" -> {
                val res = CruiseScrubEngine.executeVolumeScrub(context, prefs, audioManager, activeScrubVolumePct, steps)
                activeScrubVolumePct = res.currentValue
                scrubHudTitle = res.title
                scrubHudValue = res.value
                dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                invalidate()
            }
            "scrub:brightness", "system:brightness" -> {
                val res = CruiseScrubEngine.executeBrightnessScrub(context, prefs, activeScrubBrightness, steps)
                if (res != null) {
                    activeScrubBrightness = res.currentValue
                    scrubHudTitle = res.title
                    scrubHudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
            }
            "system:screen_timeout" -> {
                val res = CruiseScrubEngine.executeTimeoutScrub(context, steps) {
                    LightspeedHapticEngine.scrubTick(context)
                }
                if (scrubHudValue != res.value) {
                    scrubHudTitle = res.title
                    scrubHudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
            }
            "system:scroll_scrub", "scrub:scroll" -> {
                com.sbf.lightspeed.system.LightspeedScrollScrubEngine.executeScrollScrub(context, steps)
                scrubHudTitle = "SCROLL SCRUB"
                scrubHudValue = if (steps > 0) "▲ SCROLL UP" else "▼ SCROLL DOWN"
                dispatchScrubHud(scrubHudTitle, scrubHudValue, 1, 1)
                invalidate()
            }
            "system:media_scrubber" -> {
                val fallbackKey = activeHoldScrubActionKey ?: "pref_macro_action_${dynamicZone}_SCRUBBING"
                val res = CruiseScrubEngine.executeMediaScrub(context, prefs, steps, fallbackKey)
                scrubHudTitle = res.title
                scrubHudValue = res.value
                dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                invalidate()
            }
            "system:scrub_gravity", "scrub:gravity" -> {
                val res = CruiseScrubEngine.executeGravityScrub(context, activeScrubGravityStop, steps, commit = false) {
                    LightspeedHapticEngine.scrubTick(context)
                }
                activeScrubGravityStop = res.currentValue
                if (scrubHudValue != res.value) {
                    scrubHudTitle = res.title
                    scrubHudValue = res.value
                    dispatchScrubHud(res.title, res.value, res.stepIndex, res.totalSteps)
                    invalidate()
                }
            }
        }
    }
}
