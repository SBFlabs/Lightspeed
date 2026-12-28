package com.sbf.lightspeed

import android.content.res.Configuration
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Maps horizontal inward pull past the Search Hub scrub origin onto the 4 dashboard stops
 * (`0 = Agenda`, `1 = Tasks`, `2 = Notes`, `3 = Quick Note`), independent of flank side.
 */
internal fun computeSearchHubScrubTabIndex(
    flankDistance: Float,
    scrubStartFlankDist: Float,
    stepPx: Float
): Int {
    if (stepPx <= 0f) return 0
    val inwardDelta = (flankDistance - scrubStartFlankDist).coerceAtLeast(0f)
    return (inwardDelta / stepPx).toInt().coerceIn(0, 3)
}

internal fun LightspeedCruiseOverlay.evaluateSpatialMetrics(rawX: Float, rawY: Float, localX: Float, localY: Float) {
    val screenW = resources.displayMetrics.widthPixels.toFloat()
    val screenH = resources.displayMetrics.heightPixels.toFloat()
    val wF = if (width > screenW * 0.8f) width.toFloat() else screenW
    val hF = if (height > screenH * 0.8f) height.toFloat() else screenH
    if (wF <= 0f || hF <= 0f) return
    val density = resources.displayMetrics.density
    depthPercentage = if (isOpenedFromLeftFlank) (rawX / wF).coerceIn(0f, 1f) else ((wF - rawX) / wF).coerceIn(0f, 1f)

    // Vertical Comfort Reach Anchor & Scope
    val verticalComfortScope = hF * 0.45f
    val verticalStartAnchor = hF * 0.28f
    val normY = ((rawY - verticalStartAnchor) / verticalComfortScope).coerceIn(0f, 1f)

    val flankDistance = if (isOpenedFromLeftFlank) rawX else (wF - rawX)
    val entryThreshold = 28f * density
    val exitThreshold = 14f * density

    if (currentLayer == CruiseLayer.CATEGORY) {
        activeItem = null
        viewportScrollOffset = 0f
        if (isSearchHubTabScrubbing) {
            if (flankDistance <= exitThreshold) {
                isSearchHubTabScrubbing = false
                isCategoryVectorLocked = false
                searchHubScrubStartFlankDist = 0f
                triggerCruiseLayerJumpHaptic()
                invalidate()
                return
            }
            val nextTab = computeSearchHubScrubTabIndex(
                flankDistance = flankDistance,
                scrubStartFlankDist = searchHubScrubStartFlankDist,
                stepPx = 38f * density
            )
            if (nextTab != activeSearchHubTabIndex) {
                activeSearchHubTabIndex = nextTab
                triggerCruiseCategoryHaptic()
            }
            invalidate()
            return
        }
        if (com.sbf.lightspeed.settings.CentralCommandQuickHopSession.isScrubbing) {
            if (flankDistance <= (14f * density)) {
                com.sbf.lightspeed.settings.CentralCommandQuickHopSession.reset()
                invalidate()
                return
            }
            if (com.sbf.lightspeed.settings.CentralCommandQuickHopSession.updateIndex(flankDistance, 38f * density)) {
                triggerCruiseCategoryHaptic()
            }
            invalidate()
            return
        }
        val horizontalPull = flankDistance - (if (isOpenedFromLeftFlank) touchDownRawX else (wF - touchDownRawX)).coerceAtLeast(0f)
        
        // Inward direction lock right before crossing into GRID
        if (horizontalPull > (18f * density)) {
            isCategoryVectorLocked = true
        }
        if (categoryScrubbingEngaged && (horizontalPull > entryThreshold || flankDistance > (36f * density))) {
            if (topSlotArmed) {
                if (overscrollTopSlot == com.sbf.lightspeed.search.OverscrollSlot.SearchHub) {
                    isSearchHubTabScrubbing = true
                    searchHubScrubStartFlankDist = flankDistance
                    activeSearchHubTabIndex = 0
                    triggerCruiseLayerJumpHaptic()
                    invalidate()
                    return
                }
                if (overscrollTopSlot == com.sbf.lightspeed.search.OverscrollSlot.CentralCommand) {
                    com.sbf.lightspeed.settings.CentralCommandQuickHopSession.start(context, flankDistance)
                    triggerCruiseLayerJumpHaptic()
                    invalidate()
                    return
                }
                // Inward swipe on the armed top slot opens its Dashboard Mode instead of entering the grid.
                topSlotArmed = false
                launchOverscrollSlot(overscrollTopSlot, com.sbf.lightspeed.search.SearchHubMode.DASHBOARD)
                invalidate()
                return
            }
            val isBottomVirtual = activeCatIndex in cachedCategories.indices &&
                cachedCategories[activeCatIndex].id == "launcher_settings_virtual_id"
            if (isBottomVirtual && overscrollBottomSlot == com.sbf.lightspeed.search.OverscrollSlot.SearchHub) {
                isSearchHubTabScrubbing = true
                searchHubScrubStartFlankDist = flankDistance
                activeSearchHubTabIndex = 0
                triggerCruiseLayerJumpHaptic()
                invalidate()
                return
            }
            if (isBottomVirtual && overscrollBottomSlot == com.sbf.lightspeed.search.OverscrollSlot.CentralCommand) {
                com.sbf.lightspeed.settings.CentralCommandQuickHopSession.start(context, flankDistance)
                triggerCruiseLayerJumpHaptic()
                invalidate()
                return
            }
            currentLayer = CruiseLayer.GRID
            triggerCruiseLayerJumpHaptic()
            viewportScrollOffset = 0f
            loadActiveCategoryGrid()
            invalidate()
            return
        }
        if (cachedCategories.isNotEmpty()) {
            val startYArea = hF * 0.25f
            val endYArea = hF * 0.75f
            val baseCatCount = cachedCategories.count { it.id != "launcher_settings_virtual_id" }.coerceAtLeast(1)
            val catLineH = ((endYArea - startYArea) / baseCatCount) * categorySpacingScale()

            // Continuous 1:1 rawY drives category scroll for smooth native-refresh motion;
            // apply hysteresisPx only to the bottom overscroll reveal detent.
            val stabilizedNormY = ((rawY - verticalStartAnchor) / verticalComfortScope).coerceIn(0f, 1f)
            val hysteresisPx = 5.5f * density
            val effectiveRawY = if (categoryFilteredAnchorY < 0f) {
                categoryFilteredAnchorY = rawY
                rawY
            } else if (abs(rawY - categoryFilteredAnchorY) >= hysteresisPx) {
                val dir = if (rawY > categoryFilteredAnchorY) 1f else -1f
                categoryFilteredAnchorY = rawY - dir * (hysteresisPx * 0.5f)
                categoryFilteredAnchorY
            } else {
                categoryFilteredAnchorY
            }

            val bottomThresholdY = verticalStartAnchor + verticalComfortScope
            val effectiveBottomAnchorY = maxOf(bottomThresholdY, touchDownRawY)
            // Scale swipe-down reveal threshold to available space below the rail so landscape & low pills stay reachable
            val availableBottomSpace = (hF - effectiveBottomAnchorY).coerceAtLeast(1f)
            val revealThresholdPx = minOf(36f * density, availableBottomSpace * 0.48f).coerceAtLeast(10f * density)

            val (extraSettingsSlotOffset, bouncedBottom) = updateBottomOverscroll(
                rawY = rawY,
                effectiveRawY = effectiveRawY,
                effectiveBottomAnchorY = effectiveBottomAnchorY,
                revealThresholdPx = revealThresholdPx,
                hysteresisPx = hysteresisPx,
                stabilizedNormY = stabilizedNormY,
                baseCatCount = baseCatCount,
                density = density
            )
            val (nextTopGlide, bouncedTop) = updateTopOverscroll(
                rawY = rawY,
                effectiveRawY = effectiveRawY,
                verticalStartAnchor = verticalStartAnchor,
                hysteresisPx = hysteresisPx,
                stabilizedNormY = stabilizedNormY,
                density = density
            )
            topSlotGlide = nextTopGlide
            val shapedProgress = shapeCategoryProgress(stabilizedNormY)
            val baseSlotSpan = (baseCatCount - 1).coerceAtLeast(0).toFloat()

            val continuousSlotIndex = (shapedProgress * baseSlotSpan) + extraSettingsSlotOffset - topSlotGlide
            categoryVisualOffset = (hF / 2f) - (startYArea + (catLineH / 2f) + (continuousSlotIndex * catLineH))

            // Vertical hysteresis detent clamped to catLineH so small landscape rows never trap Central Command
            val isBottomOrSettingsActive = activeCatIndex >= baseCatCount - 1
            val rawDetentPx = (if (isBottomOrSettingsActive) 16f else 14f) * density
            val detentPx = minOf(rawDetentPx, catLineH * 0.42f)
            var closestIndex = activeCatIndex.coerceIn(0, cachedCategories.lastIndex)
            var minDistance = Float.MAX_VALUE
            for (index in cachedCategories.indices) {
                val rawD = abs((startYArea + (index * catLineH) + (catLineH / 2f) + categoryVisualOffset) - (hF / 2f))
                val effectiveDistance = if (index == activeCatIndex) (rawD - detentPx).coerceAtLeast(0f) else rawD
                if (effectiveDistance < minDistance) {
                    minDistance = effectiveDistance
                    closestIndex = index
                }
            }
            if (!bouncedTop && !bouncedBottom && !topSlotArmed && !bottomOverscrollLatch.armed && !isCategoryVectorLocked && closestIndex != activeCatIndex) {
                activeCatIndex = closestIndex
                hudScrollOffset = 0f
                val isLandingOnSettings = cachedCategories.getOrNull(closestIndex)?.id == "launcher_settings_virtual_id"
                if (!(isLandingOnSettings && settingsRevealHapticFired)) {
                    triggerCruiseCategoryHaptic()
                }
                computeHudSlotBounds()
                scheduleDebouncedWidgetAttach()
            }
        }
        invalidate()
    } else {
        val nextLayerState = when {
            flankDistance <= exitThreshold -> CruiseLayer.CATEGORY
            flankDistance <= (wF * 0.42f) -> CruiseLayer.GRID
            else -> CruiseLayer.STICKY_PIN
        }

        if (currentLayer == CruiseLayer.GRID && nextLayerState == CruiseLayer.CATEGORY) {
            currentLayer = CruiseLayer.CATEGORY
            triggerCruiseLayerJumpHaptic()
            touchDownRawX = rawX
            touchDownRawY = rawY
            lastTouchRawY = rawY
            gridDeadZoneLatched = false
            isCategoryVectorLocked = false
            placedAppsList.clear()
            cachedApps = emptyList()
            lastLoadedCategoryId = null
            if (cachedCategories.isNotEmpty()) {
                val startYArea = hF * 0.25f
                val endYArea = hF * 0.75f
                val baseCatCount = cachedCategories.count { it.id != "launcher_settings_virtual_id" }.coerceAtLeast(1)
                val catLineH = ((endYArea - startYArea) / baseCatCount) * categorySpacingScale()
                categoryFilteredAnchorY = rawY

                val shaped = shapeCategoryProgress(normY)
                categoryVisualOffset = (hF / 2f) - (startYArea + (catLineH / 2f) + (shaped * ((baseCatCount - 1).coerceAtLeast(0) * catLineH)))
                var closestIndex = 0
                var minDistance = Float.MAX_VALUE
                for (index in cachedCategories.indices) {
                    val d = abs((startYArea + (index * catLineH) + (catLineH / 2f) + categoryVisualOffset) - (hF / 2f))
                    if (d < minDistance) {
                        minDistance = d
                        closestIndex = index
                    }
                }
                if (activeCatIndex != closestIndex) {
                    activeCatIndex = closestIndex
                    computeHudSlotBounds()
                    scheduleDebouncedWidgetAttach()
                }
            }
            invalidate()
            return
        }

        val layerChanged = (currentLayer != nextLayerState)
        currentLayer = nextLayerState
        if (layerChanged) {
            triggerCruiseLayerJumpHaptic()
        }
        if (currentLayer == CruiseLayer.CATEGORY) {
            touchDownRawX = rawX
            touchDownRawY = rawY
            lastTouchRawY = rawY
            gridDeadZoneLatched = false
            isCategoryVectorLocked = false
            placedAppsList.clear()
            cachedApps = emptyList()
            lastLoadedCategoryId = null
            invalidate()
            return
        }

        val cursorProgress = ((flankDistance - exitThreshold) / (wF * 0.28f)).coerceIn(0f, 1f)

        val isFarSplit = isFarHalfSplitMode()
        val halfW = wF * 0.5f
        val baseMargin = if (isFarSplit) halfW * 0.04f else wF * 0.04f
        val gridStartX = if (isFarSplit) {
            // Nearest half to finger / triggering flank:
            if (isOpenedFromLeftFlank) baseMargin else halfW + baseMargin
        } else {
            baseMargin
        }
        val gridWidth = if (isFarSplit) halfW * 0.92f else wF * 0.92f

        val columns = querySystemColumnPreference(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        val cellW = gridWidth / columns
        val cellH = cellW * 1.1f
        val firstColCenterX = gridStartX + (cellW * 0.5f)
        val lastColCenterX = (gridStartX + gridWidth) - (cellW * 0.5f)

        virtualCursorX = if (isOpenedFromLeftFlank) {
            firstColCenterX + (cursorProgress * (lastColCenterX - firstColCenterX))
        } else {
            lastColCenterX - (cursorProgress * (lastColCenterX - firstColCenterX))
        }

        val catId = cachedCategories.getOrNull(activeCatIndex)?.id ?: "comm"
        val gTop = getCategoryGridTop(catId)
        val gBot = if (shouldShowCategoryCruiseRotatingTip()) {
            getCategoryCruiseTipReserveTopY().coerceAtMost(hF * 0.98f)
        } else {
            hF * 0.98f
        }
        val gScope = gBot - gTop
        val rowCount = if (cellH > 0f) (totalGridContentHeight / cellH).toInt().coerceAtLeast(1) else 1

        if (totalGridContentHeight <= gScope || rowCount <= 1) {
            val actualContentHeight = rowCount * cellH
            val contentTop = gTop
            val contentBottom = contentTop + actualContentHeight
            val cursorProgressY = ((rawY - contentTop) / actualContentHeight).coerceIn(0f, 1f)
            virtualCursorY = contentTop + (cursorProgressY * actualContentHeight)
            viewportScrollOffset = 0f
        } else {
            val maxScroll = totalGridContentHeight - gScope
            viewportScrollOffset = normY * maxScroll
            val cursorSpan = (gScope - cellH).coerceAtLeast(0f)
            virtualCursorY = gTop + (cellH * 0.5f) + (normY * cursorSpan)
        }

        var closestMatchItem: LightspeedDataBridge.LaunchTarget? = null
        var minD = Float.MAX_VALUE
        for (item in placedAppsList) {
            val d = hypot(
                (virtualCursorX - item.bounds.centerX()).toDouble(),
                ((virtualCursorY + viewportScrollOffset) - item.bounds.centerY()).toDouble()
            ).toFloat()
            if (d < minD) {
                minD = d
                closestMatchItem = item.app
            }
        }
        val prevActive = activeItem
        activeItem = if (closestMatchItem != null && placedAppsList.isNotEmpty() && currentLayer != CruiseLayer.STICKY_PIN) closestMatchItem else null
        if (activeItem != null && activeItem != prevActive) {
            triggerCruiseAppFocusHaptic()
        }
    }
    invalidate()
}

internal fun LightspeedCruiseOverlay.buildPackedGridLayout() {
    val displayMetrics = resources.displayMetrics
    val screenW = displayMetrics.widthPixels.toFloat()
    val screenH = displayMetrics.heightPixels.toFloat()
    val wF = if (width > 200) width.toFloat() else screenW
    val hF = if (height > 200) height.toFloat() else screenH
    if (wF <= 0f) return
    val isFarSplit = isFarHalfSplitMode()
    val halfW = wF * 0.5f
    val baseMargin = if (isFarSplit) halfW * 0.04f else wF * 0.04f
    val gridStartX = if (isFarSplit) {
        // Nearest half to finger / triggering flank:
        if (isOpenedFromLeftFlank) baseMargin else halfW + baseMargin
    } else {
        baseMargin
    }
    val gridWidth = if (isFarSplit) halfW * 0.92f else wF * 0.92f

    val columns = querySystemColumnPreference(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
    val cellW = gridWidth / columns
    val cellH = cellW * 1.1f
    val catId = cachedCategories.getOrNull(activeCatIndex)?.id ?: "comm"
    val gTop = getCategoryGridTop(catId)
    placedAppsList.clear()
    val occupied = HashSet<Pair<Int, Int>>()
    for (app in cachedApps.distinctBy { "${it.packageName}_${it.activityName}_${it.instanceId}" }) {
        var sW = 1
        var sH = 1
        if (app.isWidget) {
            sW = if (app.spanX > 0) app.spanX.coerceIn(1, columns) else columns / 2
            sH = if (app.spanY > 0) app.spanY.coerceIn(1, 12) else 2
        }
        var row = 0
        var found = false
        while (!found) {
            for (col in 0..columns - sW) {
                var clear = true
                for (dr in 0 until sH) {
                    for (dc in 0 until sW) {
                        if (occupied.contains(Pair(row + dr, col + dc))) {
                            clear = false
                            break
                        }
                    }
                    if (!clear) break
                }
                if (clear) {
                    placedAppsList.add(
                        PlacedItem(
                            app,
                            RectF(
                                gridStartX + (col * cellW),
                                gTop + (row * cellH),
                                gridStartX + ((col + sW) * cellW),
                                gTop + ((row + sH) * cellH)
                            )
                        )
                    )
                    for (dr in 0 until sH) {
                        for (dc in 0 until sW) {
                            occupied.add(Pair(row + dr, col + dc))
                        }
                    }
                    found = true
                    break
                }
            }
            if (!found) row++
        }
    }
    totalGridContentHeight = if (occupied.isEmpty()) 0f else ((occupied.maxOf { it.first }) + 1) * cellH
}

internal fun LightspeedCruiseOverlay.querySystemColumnPreference(isLandscape: Boolean): Int {
    val prefs = prefs()
    return try {
        val v = prefs.all[if (isLandscape) "pref_numcolsland" else "pref_numcolspor"]
        if (v is Int) v else v?.toString()?.toInt() ?: 4
    } catch (_: Exception) {
        4
    }
}
