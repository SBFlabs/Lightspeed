package com.sbf.lightspeed

import android.content.Intent
import android.graphics.RectF
import android.provider.Settings
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.defaultPrefs

internal fun LightspeedCruiseOverlay.handleEditModeTap(x: Float, y: Float) {
    if (!isEditModeOpen) return

    if (isCategoryIconPickerOpen) {
        handleCategoryIconPickerTap(x, y)
        return
    }

    val dp = resources.displayMetrics.density

    if (isEditModePromptOpen) {
        val promptBounds = getUnsavedPromptBounds()
        if (promptBounds.contains(x, y)) {
            val btnRowTop = promptBounds.bottom - 40f * dp
            if (y >= btnRowTop) {
                val btnW = promptBounds.width() / 3f
                val relX = x - promptBounds.left
                when {
                    relX < btnW -> {
                        // "Save"
                        triggerHardwareHaptic(20, 80)
                        saveAndApplyEditModeOrder()
                        closeEditMode()
                        invalidate()
                    }
                    relX < btnW * 2f -> {
                        // "Discard"
                        triggerHardwareHaptic(20, 80)
                        closeEditMode()
                        invalidate()
                    }
                    else -> {
                        // "Keep editing"
                        triggerHardwareHaptic(20, 80)
                        isEditModePromptOpen = false
                        invalidate()
                    }
                }
            }
        }
        return
    }

    val bounds = getEditModePanelBounds()
    if (!bounds.contains(x, y)) {
        if (editModeCategories != editModeSavedCategories) {
            triggerHardwareHaptic(20, 80)
            isEditModePromptOpen = true
            invalidate()
        } else {
            closeEditMode()
            triggerHardwareHaptic(20, 80)
            invalidate()
        }
        return
    }

    val numCategories = editModeCategories.size
    val totalRows = getEditModeRowCount()
    val actualRowH = bounds.height() / totalRows
    val tabRowBottom = bounds.top + actualRowH
    val btnRowTop = bounds.bottom - actualRowH

    if (y < tabRowBottom) {
        val tabW = bounds.width() / 3f
        val relX = x - bounds.left
        val selectedTab = when {
            relX < tabW -> EditModeTab.LIST
            relX < tabW * 2f -> EditModeTab.GRID
            else -> EditModeTab.CRUISE
        }
        if (editModeTab != selectedTab) {
            triggerHardwareHaptic(20, 80)
            editModeTab = selectedTab
            invalidate()
        }
        return
    }

    if (y >= btnRowTop) {
        val btnW = bounds.width() / 4f
        val relX = x - bounds.left
        if (editModeTab == EditModeTab.LIST) {
            when {
                relX < btnW -> {
                    // "A-Z"
                    triggerHardwareHaptic(25, 120)
                    editModeCategories.sortBy { LightspeedDataBridge.localizedCategoryLabel(it.id, it.label).lowercase() }
                    invalidate()
                }
                relX < btnW * 2f -> {
                    // "Most used"
                    handleMostUsedSort()
                }
                relX < btnW * 3f -> {
                    // "Default"
                    triggerHardwareHaptic(25, 120)
                    val defaultMap = LightspeedDataBridge.DRAWER_CATEGORIES.associateBy { it.id }
                    val defaultList = LightspeedDataBridge.DRAWER_CATEGORIES.mapNotNull {
                        defaultMap[it.id]?.copy(label = LightspeedDataBridge.localizedCategoryLabel(it.id, it.label))
                    }
                    editModeCategories.clear()
                    editModeCategories.addAll(defaultList)
                    invalidate()
                }
                else -> {
                    // "Save"
                    triggerHardwareHaptic(20, 80)
                    saveAndApplyEditModeOrder()
                    closeEditMode()
                    invalidate()
                }
            }
        } else {
            // Full-width "Save" button on Grid & Cruise tabs
            triggerHardwareHaptic(20, 80)
            saveAndApplyEditModeOrder()
            closeEditMode()
            invalidate()
        }
        return
    }

    when (editModeTab) {
        EditModeTab.LIST -> {
            val row = ((y - tabRowBottom) / actualRowH).toInt().coerceIn(0, numCategories - 1)
            val upLeft = bounds.right - 56f * dp
            val upRight = bounds.right - 28f * dp
            val downRight = bounds.right

            if (x in upLeft..upRight) {
                if (row > 0) {
                    triggerHardwareHaptic(20, 100)
                    val item = editModeCategories.removeAt(row)
                    editModeCategories.add(row - 1, item)
                    invalidate()
                }
            } else if (x in upRight..downRight) {
                if (row < numCategories - 1) {
                    triggerHardwareHaptic(20, 100)
                    val item = editModeCategories.removeAt(row)
                    editModeCategories.add(row + 1, item)
                    invalidate()
                }
            }
        }
        EditModeTab.GRID -> handleGridTabTap(x, y, bounds, tabRowBottom, btnRowTop)
        EditModeTab.CRUISE -> handleCruiseTabTap(x, y, bounds, tabRowBottom, btnRowTop)
    }
}

private fun LightspeedCruiseOverlay.handleGridTabTap(
    x: Float,
    y: Float,
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float
) {
    val dp = resources.displayMetrics.density
    val layout = computeGridTabLayout(bounds, tabRowBottom, btnRowTop, dp)

    for ((modeId, rect) in layout.colorPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            context.defaultPrefs().edit()
                .putString(LightspeedPreferences.KEY_CATEGORY_CRUISE_COLOR_MODE, modeId)
                .apply()
            invalidate()
            return
        }
    }

    for ((sparkId, rect) in layout.sparkPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            context.defaultPrefs().edit()
                .putString(LightspeedPreferences.KEY_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE, sparkId)
                .apply()
            sparkPreviewCancelRunnable?.let { uiHandler.removeCallbacks(it) }
            val focalY = (rect.top - 22f * dp).coerceAtLeast(bounds.top + 28f * dp)
            deepSpaceRenderer.reactorRenderer.startWarp(rect.centerX(), focalY, durationMs = 280f)
            val cancelTask = Runnable {
                sparkPreviewCancelRunnable = null
                deepSpaceRenderer.reactorRenderer.cancelWarp()
                invalidate()
            }
            sparkPreviewCancelRunnable = cancelTask
            uiHandler.postDelayed(cancelTask, 300L)
            invalidate()
            postInvalidateOnAnimation()
            return
        }
    }
}

private fun LightspeedCruiseOverlay.handleCruiseTabTap(
    x: Float,
    y: Float,
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float
) {
    val dp = resources.displayMetrics.density
    val layout = computeCruiseTabLayout(bounds, tabRowBottom, btnRowTop, dp)

    for ((spacingPct, rect) in layout.spacingPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            context.defaultPrefs().edit()
                .putInt(LightspeedPreferences.KEY_CATEGORY_CRUISE_SPACING_PERCENT, spacingPct)
                .apply()
            invalidate()
            return
        }
    }

    for ((feelProfile, rect) in layout.feelPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            context.defaultPrefs().edit()
                .putString(LightspeedPreferences.KEY_CATEGORY_CRUISE_PHYSICS_PROFILE, feelProfile)
                .apply()
            invalidate()
            return
        }
    }

    for ((slot, rect) in layout.topOverscrollPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            com.sbf.lightspeed.search.SearchSlotConfig.setTop(context, slot)
            refreshOverscrollSlots()
            invalidate()
            return
        }
    }

    for ((slot, rect) in layout.bottomOverscrollPills) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            com.sbf.lightspeed.search.SearchSlotConfig.setBottom(context, slot)
            refreshOverscrollSlots()
            invalidate()
            return
        }
    }
}

private fun LightspeedCruiseOverlay.handleMostUsedSort() {
    if (!LightspeedUsageStats.hasUsageAccess(context)) {
        triggerHardwareHaptic(20, 80)
        com.sbf.lightspeed.system.LightspeedPermissionIntents.openUsageAccessSettings(context)
        dismissOverlay()
        return
    }

    triggerHardwareHaptic(25, 120)
    Thread {
        val usageMap = LightspeedUsageStats.usageMillisByPackage(context, 30)
        val defaultIndexMap = LightspeedDataBridge.DRAWER_CATEGORIES.withIndex().associate { it.value.id to it.index }

        val currentCategories = synchronized(editModeCategories) { editModeCategories.toList() }
        val categoryUsage = currentCategories.associate { cat ->
            val totalUsage = dataBridge.getAppsForCategory(cat.id).sumOf { app ->
                usageMap[app.packageName] ?: 0L
            }
            cat.id to totalUsage
        }

        val withUsage = currentCategories.filter { (categoryUsage[it.id] ?: 0L) > 0L }
            .sortedWith(compareByDescending<LightspeedDataBridge.CategoryNode> { categoryUsage[it.id] ?: 0L }
                .thenBy { defaultIndexMap[it.id] ?: Int.MAX_VALUE })

        val zeroUsage = currentCategories.filter { (categoryUsage[it.id] ?: 0L) == 0L }
            .sortedBy { defaultIndexMap[it.id] ?: Int.MAX_VALUE }

        val sortedCategories = withUsage + zeroUsage

        uiHandler.post {
            editModeCategories.clear()
            editModeCategories.addAll(sortedCategories)
            invalidate()
        }
    }.start()
}
