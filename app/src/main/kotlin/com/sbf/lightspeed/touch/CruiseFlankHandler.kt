package com.sbf.lightspeed

import android.view.MotionEvent
import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.LightspeedHapticEngine
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

internal fun LightspeedCruiseOverlay.performStartCruiseFromFlank(
    isLeft: Boolean,
    startRawX: Float,
    startRawY: Float,
    pointerId: Int = MotionEvent.INVALID_POINTER_ID
) {
    cruiseMultiTouch.reset()
    cruiseMultiTouch.activeCruisePointerId = pointerId
    isOpenedFromLeftFlank = isLeft
    touchDownRawX = startRawX
    touchDownRawY = startRawY
    lastTouchRawX = startRawX
    lastTouchRawY = startRawY
    touchDownTime = System.currentTimeMillis()
    gestureStartX = startRawX
    gestureStartY = startRawY

    trackingStateLocked = false
    initialLeftSweepDistance = 0f
    lowestXReached = startRawX
    highestYReached = startRawY
    lowestYReached = startRawY
    aggregateScrubAccumulator = 0f
    isScrubEntranceHapticFired = false
    currentDetectedGesture = MacroGesture.NONE
    overScrollBoundaryAccumulator = 0f
    settingsCategoryAppended = false
    isSearchHubTabScrubbing = false
    com.sbf.lightspeed.settings.CentralCommandQuickHopSession.reset()
    activeSearchHubTabIndex = 0
    searchHubScrubStartFlankDist = 0f
    refreshOverscrollSlots()
    settingsRevealHapticFired = false
    categoryTipRotatedForSession = false
    categoryFilteredAnchorY = startRawY
    overScrollAnchorRawY = -1f

    currentActiveZone = TouchZone.CENTER_CRUISE
    isCruising = true
    isCurrentlyTouched = true
    categoryScrubbingEngaged = false
    isCategoryVectorLocked = false
    gridEntryRawX = startRawX
    gridEntryRawY = startRawY
    gridDeadZoneLatched = false
    maxVerticalDisplacement = 0f
    categoryVisualOffset = 0f
    entranceStartTime = android.os.SystemClock.uptimeMillis()
    lastLoadedCategoryId = null
    snapAnimator?.cancel()
    categoryAppsCache.clear(); categoryGridCache.clear()

    val cPrefs = prefs()
    val setsList = getGearSetsOrder(isLeft)
    val launchBehavior = getFlankLaunchBehavior(isLeft)
    val lastActiveKey = if (isLeft) "last_active_set_index_left" else "last_active_set_index_right"
    if (launchBehavior == "last") {
        val lastIndex = cPrefs.getInt(lastActiveKey, cPrefs.getInt("last_active_set_index", 0))
        activeGearSetIndex = if (lastIndex in setsList.indices) lastIndex else 0
    } else {
        activeGearSetIndex = 0
    }

    currentLayer = CruiseLayer.NEUTRAL
    updateMetricsDimensions()
    placedAppsList.clear(); cachedApps = emptyList()
    service?.updateWindowLayout(true)

    cachedCategories = dataBridge.getLiveCategories()
    if (cachedCategories.isNotEmpty()) {
        val hF = resources.displayMetrics.heightPixels.toFloat()
        val startYArea = hF * 0.25f
        val endYArea = hF * 0.75f
        val usableHeight = endYArea - startYArea
        val normY = ((startRawY - startYArea) / usableHeight).coerceIn(0f, 1f)
        initialCatIndex = floor(normY * cachedCategories.size).toInt().coerceIn(0, cachedCategories.size - 1)
        activeCatIndex = initialCatIndex
        val catLineH = (usableHeight / cachedCategories.size) * categorySpacingScale()
        categoryVisualOffset = (hF / 2f) - (startYArea + (activeCatIndex * catLineH) + (catLineH / 2f))
    }
    uiHandler.removeCallbacks(neutralToCategoryRunnable)
    uiHandler.postDelayed(neutralToCategoryRunnable, CruiseOverlayConstants.NEUTRAL_TO_CATEGORY_DELAY_MS)
    invalidate()
}

internal fun LightspeedCruiseOverlay.performFlankTouchEvent(isLeft: Boolean, event: MotionEvent): Boolean {
    if (allTipsOverlaySurface != null) {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            isCurrentlyTouched = false
            isCruising = false
            cruiseMultiTouch.reset()
        }
        return true
    }
    if ((isCruising && event.pointerCount > 1) || cruiseMultiTouch.secondaryPointerId != MotionEvent.INVALID_POINTER_ID) {
        val handled = handleSameWindowMultiTouch(event, fromLeftWing = isLeft)
        if (handled || (event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL)) {
            return true
        }
    }
    val rawX = event.rawX
    val rawY = event.rawY
    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            isOpenedFromLeftFlank = isLeft
            startCruiseFromFlank(isLeft, rawX, rawY, event.getPointerId(0))
            return true
        }
        MotionEvent.ACTION_MOVE -> {
            val density = resources.displayMetrics.density
            if (isCruising) {
                val p1MoveDist = hypot((rawX - lastTouchRawX).toDouble(), (rawY - lastTouchRawY).toDouble()).toFloat()
                if (p1MoveDist < 0.5f &&
                    (currentLayer == CruiseLayer.CATEGORY || currentLayer == CruiseLayer.GRID || currentLayer == CruiseLayer.STICKY_PIN)
                ) {
                    return true
                }
                if (!cruiseMultiTouch.hasSecondaryActive() &&
                    cruiseMultiTouch.secondaryWidgetTappedThisSession &&
                    p1MoveDist >= (6f * density)
                ) {
                    cruiseMultiTouch.secondaryWidgetTappedThisSession = false
                }
                applyPrimaryCruisePointerMove(rawX, rawY)
            }
            return true
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            return finishFlankTouchUp(rawX, rawY)
        }
    }
    return false
}

private fun LightspeedCruiseOverlay.finishFlankTouchUp(rawX: Float, rawY: Float): Boolean {
    isCurrentlyTouched = false
    currentActiveZone = TouchZone.NONE
    isScrubEntranceHapticFired = false
    uiHandler.removeCallbacks(holdTimerRunnable)
    stopGearAutoRepeat()
    if (isCruising) {
        if (currentLayer == CruiseLayer.FAVORITES_GEARS) {
            val packages = getAppsForActiveGear(activeGearSetIndex, activeGearRing)
            if (packages.isNotEmpty() && activeGearRing in 0..1) {
                val itemCount = packages.size
                val currentRotation = gearRingRotations[activeGearRing]
                var targetedPackage: String? = null
                var minAngleDiff = Float.MAX_VALUE
                val isFlankAware = prefs().getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_COCKPIT_RETICLE_ORIENTATION, com.sbf.lightspeed.system.LightspeedPreferences.RETICLE_ORIENTATION_CLASSIC_180) == com.sbf.lightspeed.system.LightspeedPreferences.RETICLE_ORIENTATION_MIRRORED_FLANK
                val targetFocusAngle = if (isFlankAware && isOpenedFromLeftFlank) 0f else 180f

                for (i in packages.indices) {
                    val itemAngle = (currentRotation + i * (360f / itemCount)) % 360f
                    val normalizedAngle = if (itemAngle < 0) itemAngle + 360f else itemAngle
                    val rawDiff = abs(normalizedAngle - targetFocusAngle)
                    val diff = if (rawDiff > 180f) 360f - rawDiff else rawDiff
                    if (diff < minAngleDiff) {
                        minAngleDiff = diff
                        targetedPackage = packages[i]
                    }
                }

                if (targetedPackage != null) {
                    val geom = resolveLiveGearGeometry()
                    val currentTrackRadius = if (activeGearRing == 0) geom.rad0 else geom.rad1
                    val gearShape = com.sbf.lightspeed.system.CockpitGimbalConfigCache.getGearShape(context)
                    val targetAngleRad = Math.toRadians(targetFocusAngle.toDouble())
                    val rotRad = Math.toRadians(gearRingRotations[activeGearRing].toDouble())
                    val (targetedX, targetedY) = DeepSpaceGearGeometry.pointOnGearPerimeter(geom.cx, geom.cy, currentTrackRadius, targetAngleRad - rotRad, rotRad, gearShape)

                    triggerHyperdriveWarpLaunch(targetedX, targetedY) {
                        ActionDispatcher.execute(service ?: context, targetedPackage)
                    }
                    return true
                }
            } else if (activeGearRing == 2) {
                triggerHardwareHaptic(50, 220)
                persistActiveGearSetIndex()
                val setsList = getGearSetsOrder(isOpenedFromLeftFlank)
                val d = resources.displayMetrics.density
                val deckW = width * 0.88f
                val bayCount = setsList.size + 1
                val slotW = (88f * d).coerceAtLeast(deckW / bayCount.coerceAtMost(4))
                val totalBayRailW = bayCount * slotW
                val maxScroll = (totalBayRailW - deckW).coerceAtLeast(0f)
                if (totalBayRailW > deckW) {
                    val targetOffset = (deckW / 2f) - ((activeGearSetIndex + 0.5f) * slotW)
                    hangarBayScrollOffset = targetOffset.coerceIn(-maxScroll, 0f)
                } else {
                    hangarBayScrollOffset = 0f
                }
                currentLayer = CruiseLayer.COCKPIT_HANGAR
                invalidate()
                return true
            }
            persistActiveGearSetIndex()
            currentLayer = CruiseLayer.HIDDEN
            isCruising = false
            service?.updateWindowLayout(false)
            updateMetricsDimensions()
            invalidate()
            return true
        }

        uiHandler.removeCallbacks(neutralToCategoryRunnable)
        if (cruiseMultiTouch.secondaryActionCommitted) {
            isCruising = false
            categoryScrubbingEngaged = false
            maxVerticalDisplacement = 0f
            cruiseMultiTouch.reset()
        } else if (widgetTouchTarget != null) {
            promoteCruiseSessionToPinnedGrid()
        } else if (cruiseMultiTouch.secondaryWidgetTappedThisSession) {
            dismissOverlay()
        } else if (currentLayer == CruiseLayer.STICKY_PIN) {
            isStickyPinned = true; currentLayer = CruiseLayer.GRID
            updateMetricsDimensions(); invalidate(); postInvalidateOnAnimation()
        } else if (currentLayer == CruiseLayer.CATEGORY && com.sbf.lightspeed.settings.CentralCommandQuickHopSession.isScrubbing) {
            val chosen = com.sbf.lightspeed.settings.CentralCommandQuickHopSession.consumeSelected()
            if (chosen != null) {
                com.sbf.lightspeed.settings.CentralCommandActivity.launch(
                    context = service ?: context,
                    targetTab = chosen.targetTab,
                    targetSection = chosen.targetSection
                )
            } else {
                com.sbf.lightspeed.settings.CentralCommandActivity.launch(service ?: context)
            }
            dismissOverlay()
        } else if (currentLayer == CruiseLayer.CATEGORY && isSearchHubTabScrubbing) {
            val chosenTab = activeSearchHubTabIndex
            isSearchHubTabScrubbing = false
    com.sbf.lightspeed.settings.CentralCommandQuickHopSession.reset()
            val targetTab = if (chosenTab >= 3) 2 else chosenTab
            val openQuickNote = chosenTab >= 3
            launchOverscrollSlot(
                overscrollBottomSlot.takeIf { it == com.sbf.lightspeed.search.OverscrollSlot.SearchHub } ?: overscrollTopSlot,
                com.sbf.lightspeed.search.SearchHubMode.DASHBOARD,
                initialTab = targetTab,
                openQuickNote = openQuickNote
            )
        } else if (currentLayer == CruiseLayer.CATEGORY && activeCatIndex in cachedCategories.indices && cachedCategories[activeCatIndex].id == "launcher_settings_virtual_id") {
            launchOverscrollSlot(overscrollBottomSlot, com.sbf.lightspeed.search.SearchHubMode.SEARCH)
        } else if (currentLayer == CruiseLayer.CATEGORY && topSlotArmed) {
            launchOverscrollSlot(overscrollTopSlot, com.sbf.lightspeed.search.SearchHubMode.SEARCH)
        } else if (currentLayer == CruiseLayer.NEUTRAL) {
            val duration = System.currentTimeMillis() - touchDownTime
            val dist = hypot((rawX - touchDownRawX).toDouble(), (rawY - touchDownRawY).toDouble()).toFloat()
            dismissOverlay()
            if (duration < 350 && dist < (20f * resources.displayMetrics.density)) {
                LightspeedHapticEngine.deflectorClick(context)
                service?.triggerDeflectorsGlow() ?: triggerGlow()
            }
        } else {
            val launchTarget = activeItem
            if (launchTarget != null) {
                val placed = placedAppsList.find { it.app == launchTarget }
                val (focalX, focalY) = resolvePlacedItemIconCenter(placed)
                triggerHyperdriveWarpLaunch(focalX, focalY) {
                    executeLaunch(launchTarget)
                }
            } else {
                dismissOverlay()
            }
        }
        isCruising = false
        categoryScrubbingEngaged = false
        maxVerticalDisplacement = 0f
    }
    invalidate()
    return true
}

/**
 * Category-Cruise-aligned physical bezel cancel check for Cockpit Gear Sets:
 * Cancels when the thumb returns to the physical screen edge (`flankDistancePx <= 14dp`),
 * completely independent of Deflector X-offset, OR if the user slides `10dp` outward past
 * a floating touch-down origin (`deltaXPx <= -10dp`).
 */
internal fun shouldCancelCockpitGearSwipe(
    flankDistancePx: Float,
    deltaXPx: Float,
    density: Float
): Boolean {
    val edgeExitPx = 14f * density
    val reversePastOriginPx = -(10f * density)
    return flankDistancePx <= edgeExitPx || deltaXPx <= reversePastOriginPx
}

internal fun resolveCockpitGearRingFromDepth(
    deltaXPx: Float,
    previousRing: Int,
    density: Float
): Int {
    val outerToInnerPx = 62f * density
    val innerToOuterPx = 54f * density
    val innerThresholdPx = 132f * density
    return when {
        previousRing == 0 && deltaXPx < outerToInnerPx -> 0
        previousRing >= 1 && deltaXPx < innerToOuterPx -> 0
        deltaXPx < innerThresholdPx -> 1
        else -> 2
    }
}

internal fun LightspeedCruiseOverlay.processGyroscopeTouchPhysics(rawX: Float, rawY: Float) {
    val density = resources.displayMetrics.density
    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val wF = if (width > screenW * 0.8f) width.toFloat() else screenW
    val flankDistance = if (isOpenedFromLeftFlank) rawX else (wF - rawX)
    val deltaX = if (isOpenedFromLeftFlank) (rawX - touchDownRawX) else (touchDownRawX - rawX)
    val deltaY = rawY - lastTouchRawY

    // Abort Track: Match Category Cruise's screen-edge-anchored cancel logic (independent of deflector X-offset)
    if (shouldCancelCockpitGearSwipe(flankDistancePx = flankDistance, deltaXPx = deltaX, density = density)) {
        currentLayer = CruiseLayer.HIDDEN
        isCruising = false
        service?.updateWindowLayout(false) // CRITICAL DIRECTIVE: Disengage overlay window touch-trap immediately
        updateMetricsDimensions()
        LightspeedHapticEngine.deflectorTick(context)
        invalidate()
        return
    }

    // Depth Axis Calibration (X-Axis Ring Selection with 8dp hysteresis & wider Outer Ring corridor)
    val innerThreshold = 132f * density
    val cubeFlipThreshold = 228f * density

    val previousRing = activeGearRing
    activeGearRing = resolveCockpitGearRingFromDepth(
        deltaXPx = deltaX,
        previousRing = previousRing,
        density = density
    )

    if (previousRing != activeGearRing && activeGearRing != 2) {
        LightspeedHapticEngine.cockpitGearJump(context) // Micro haptic tick on ring crossing
    }

    // Modular 3D Cube Rotation Gate (Over-Swipe Carousel with Auto-Repeat Hold)
    if (deltaX > cubeFlipThreshold) {
        if (!isCubeRotationFired) {
            isCubeRotationFired = true
            activeGearSetIndex = (activeGearSetIndex + 1) % totalGearSetsCount
            triggerHardwareHaptic(55, 255) // Solid mechanical locking thud
            // Start continuous hold cycling with a 450ms initial safety gate
            uiHandler.removeCallbacks(gearAutoRepeatRunnable)
            uiHandler.postDelayed(gearAutoRepeatRunnable, 450L)
        }
    } else if (deltaX < innerThreshold + (25f * density)) {
        if (isCubeRotationFired) {
            isCubeRotationFired = false
            stopGearAutoRepeat()
        }
    } else if (deltaX <= cubeFlipThreshold) {
        stopGearAutoRepeat()
    }

    // Rotational Axis Crank Math: Scale angular velocity by true kinematic arc-length and flight physics profile
    val prefs = prefs()
    val physicsProfile = prefs.getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_GEAR_PHYSICS_PROFILE, "magnetic") ?: "magnetic"
    val physicsMultiplier = when (physicsProfile) {
        "fluid" -> 1.45f
        "heavy" -> 0.72f
        else -> 1.0f
    }

    val baseDegreesPerDp = 1.35f * physicsMultiplier
    val dyInDp = deltaY / density

    if (activeGearRing in 0..1) {
        val angularDeltaDeg = dyInDp * baseDegreesPerDp
        gearRingRotations[activeGearRing] += angularDeltaDeg

        // Physical Mechanical Cog Notch Haptics as icons cross the 180° focus reticle
        val packages = getAppsForActiveGear(activeGearSetIndex, activeGearRing)
        if (packages.isNotEmpty()) {
            val itemCount = packages.size
            val currentRot = gearRingRotations[activeGearRing]
            var closestIdx = 0
            var minDiff = Float.MAX_VALUE
            val isFlankAware = prefs().getString(com.sbf.lightspeed.system.LightspeedPreferences.KEY_COCKPIT_RETICLE_ORIENTATION, com.sbf.lightspeed.system.LightspeedPreferences.RETICLE_ORIENTATION_CLASSIC_180) == com.sbf.lightspeed.system.LightspeedPreferences.RETICLE_ORIENTATION_MIRRORED_FLANK
            val targetFocusAngle = if (isFlankAware && isOpenedFromLeftFlank) 0f else 180f
            val stepDeg = 360f / itemCount
            val prevIdx = lastTargetedIndex[activeGearRing]
            var prevDiff = Float.MAX_VALUE
            for (i in packages.indices) {
                val itemAngle = (currentRot + i * stepDeg) % 360f
                val norm = if (itemAngle < 0) itemAngle + 360f else itemAngle
                val rawDiff = abs(norm - targetFocusAngle)
                val diff = if (rawDiff > 180f) 360f - rawDiff else rawDiff
                if (i == prevIdx) prevDiff = diff
                if (diff < minDiff) {
                    minDiff = diff
                    closestIdx = i
                }
            }
            val hysteresisDeg = (stepDeg * 0.18f).coerceAtMost(8f)
            if (closestIdx != prevIdx && (prevIdx !in packages.indices || (prevDiff - minDiff) > hysteresisDeg)) {
                lastTargetedIndex[activeGearRing] = closestIdx
                triggerGearCogHaptic()
            }
        }
    }

    lastTouchRawX = rawX
    lastTouchRawY = rawY
    invalidate()
}
