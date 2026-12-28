package com.sbf.lightspeed

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.provider.Settings
import com.sbf.lightspeed.settings.resolveCanvasPalette
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.defaultPrefs

private val editModeArrowPath = Path()

/**
 * Ensures optical readability on dark / low-luminance themes (like Dark Blur).
 * If the luminance of the color is below 0.5f, returns bright cyan/accent (0xFF38BDF8).
 */
internal fun ensureHighContrastColor(colorArgb: Int): Int {
    val r = Color.red(colorArgb) / 255f
    val g = Color.green(colorArgb) / 255f
    val b = Color.blue(colorArgb) / 255f
    val luminance = 0.299f * r + 0.587f * g + 0.114f * b
    return if (luminance < 0.5f) {
        0xFF38BDF8.toInt()
    } else {
        colorArgb
    }
}

/** Category Cruise name-spacing presets (percent of the default row height). */
internal fun categorySpacingOptions(): List<Pair<Int, String>> = listOf(
    70 to com.sbf.lightspeed.system.lsString(R.string.ed_sp_tight),
    100 to com.sbf.lightspeed.system.lsString(R.string.ed_sp_normal),
    130 to com.sbf.lightspeed.system.lsString(R.string.ed_sp_wide),
    160 to com.sbf.lightspeed.system.lsString(R.string.ed_sp_wider)
)

/**
 * Category Cruise color engine modes. Independent from every HUD / Cybernetic / gear-set color engine.
 * Drives: focused-app spotlight + ring, focused-category nebula, the ✦ star beacon and the edit panel accent.
 * The central pill (Core Astrogation) is intentionally excluded.
 */
internal fun categoryColorEngineOptions(): List<Pair<String, String>> = listOf(
    LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12 to com.sbf.lightspeed.system.lsString(R.string.ed_col_theme12),
    LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC to com.sbf.lightspeed.system.lsString(R.string.ed_col_m3),
    LightspeedPreferences.COCKPIT_COLOR_MODE_HYBRID_FUSION to com.sbf.lightspeed.system.lsString(R.string.ed_col_hybrid)
)

internal fun LightspeedCruiseOverlay.categoryColorMode(): String =
    context.defaultPrefs().getString(
        LightspeedPreferences.KEY_CATEGORY_CRUISE_COLOR_MODE,
        LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
    ) ?: LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC

/** Accent ARGB for Category Cruise highlights, or null in 12-Theme mode (keep legacy per-element theme colors). */
internal fun LightspeedCruiseOverlay.categoryAccentOverride(): Int? {
    val mode = categoryColorMode()
    if (mode == LightspeedPreferences.COCKPIT_COLOR_MODE_THEME_12) return null
    return com.sbf.lightspeed.settings.DeckThemeManager.getSnapshot(context)
        .resolveCanvasPalette(context, mode).primaryAccentArgb
}

/**
 * Ensures the focused Category Cruise icon + label always share one unmistakable non-white chromatic accent
 * across 12-Theme, Hybrid, and Material 3 modes (so focused categories stand out sharply from white neighbors).
 */
internal fun LightspeedCruiseOverlay.categoryFocusAccentColor(fallbackAccent: Int): Int {
    val rawAccent = categoryAccentOverride() ?: fallbackAccent
    return com.sbf.lightspeed.settings.ensureChromaticAccentColor(rawAccent)
}

/** Border ARGB for Category Cruise panels & dividers, or null if using 12-theme borders. */
internal fun LightspeedCruiseOverlay.categoryBorderOverride(): Int? {
    val mode = categoryColorMode()
    if (mode != LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC) return null
    return com.sbf.lightspeed.settings.DeckThemeManager.getSnapshot(context)
        .resolveCanvasPalette(context, mode).borderArgb
}

/** Live multiplier applied to the Category Cruise row height (1.0 = default spacing). */
internal fun LightspeedCruiseOverlay.categorySpacingScale(): Float =
    context.defaultPrefs().getInt(
        LightspeedPreferences.KEY_CATEGORY_CRUISE_SPACING_PERCENT,
        LightspeedPreferences.DEFAULT_CATEGORY_CRUISE_SPACING_PERCENT
    ).coerceIn(40, 250) / 100f

/** Category Cruise slider feel presets (stored values match the gear-ring physics tokens). */
internal fun categoryPhysicsOptions(): List<Pair<String, String>> = listOf(
    "magnetic" to com.sbf.lightspeed.system.lsString(R.string.ed_feel_snappy),
    "fluid" to com.sbf.lightspeed.system.lsString(R.string.ed_feel_fluid),
    "heavy" to com.sbf.lightspeed.system.lsString(R.string.ed_feel_heavy)
)

/** Category Cruise HUD widget corner roundness presets (in dp). */
internal fun categoryHudRadiusOptions(): List<Pair<Int, String>> = listOf(
    0 to com.sbf.lightspeed.system.lsString(R.string.ed_rad_sharp),
    8 to com.sbf.lightspeed.system.lsString(R.string.ed_rad_subtle),
    16 to com.sbf.lightspeed.system.lsString(R.string.ed_rad_rounded),
    26 to com.sbf.lightspeed.system.lsString(R.string.ed_rad_pill)
)

internal fun categoryLaunchSparkOptions(): List<Pair<String, String>> = listOf(
    "photon_burst" to com.sbf.lightspeed.system.lsString(R.string.ed_spark_photon),
    "nova_bloom" to com.sbf.lightspeed.system.lsString(R.string.ed_spark_halo),
    "quantum_cross" to com.sbf.lightspeed.system.lsString(R.string.ed_spark_flare),
    "ion_embers" to com.sbf.lightspeed.system.lsString(R.string.ed_spark_embers),
    "clean_fade" to com.sbf.lightspeed.system.lsString(R.string.ed_spark_minimal)
)

internal fun LightspeedCruiseOverlay.categoryOverscrollSlotOptions(
    current: com.sbf.lightspeed.search.OverscrollSlot
): List<Pair<com.sbf.lightspeed.search.OverscrollSlot, String>> = buildList {
    if (com.sbf.lightspeed.system.NightlyFeatures.isSearchHubEnabled) {
        add(com.sbf.lightspeed.search.OverscrollSlot.SearchHub to com.sbf.lightspeed.system.lsString(R.string.search_slot_hub))
    }
    add(com.sbf.lightspeed.search.OverscrollSlot.CentralCommand to com.sbf.lightspeed.system.lsString(R.string.search_slot_cc))
    if (current is com.sbf.lightspeed.search.OverscrollSlot.ExternalApp) {
        add(current to overscrollSlotLabel(current))
    }
}

internal fun LightspeedCruiseOverlay.categoryLaunchSparkStyle(): String =
    context.defaultPrefs().getString(
        LightspeedPreferences.KEY_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE,
        LightspeedPreferences.DEFAULT_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE
    ) ?: LightspeedPreferences.DEFAULT_CATEGORY_CRUISE_LAUNCH_SPARK_STYLE

internal fun LightspeedCruiseOverlay.categoryHudCornerRadiusPx(): Float {
    val dp = resources.displayMetrics.density
    val radiusDp = context.defaultPrefs().getInt(
        LightspeedPreferences.KEY_CATEGORY_HUD_CORNER_RADIUS_DP,
        LightspeedPreferences.DEFAULT_CATEGORY_HUD_CORNER_RADIUS_DP
    )
    return radiusDp * dp
}

/**
 * Reshapes the finger-driven 0..1 Category Cruise progress by physics profile.
 * Slope near the centre is 1.0 (snappy), 1.45 (fluid) or 0.72 (heavy); both ends stay reachable.
 */
internal fun LightspeedCruiseOverlay.shapeCategoryProgress(progress: Float): Float {
    val profile = context.defaultPrefs().getString(LightspeedPreferences.KEY_CATEGORY_CRUISE_PHYSICS_PROFILE, "magnetic")
    val t = (progress * 2f - 1f).coerceIn(-1f, 1f)
    val shaped = when (profile) {
        "fluid" -> t * (1.45f - 0.45f * t * t)
        "heavy" -> t * (0.72f + 0.28f * t * t)
        else -> t
    }
    return ((shaped + 1f) / 2f).coerceIn(0f, 1f)
}

enum class EditModeTab {
    LIST,
    GRID,
    CRUISE
}

internal fun LightspeedCruiseOverlay.closeEditMode() {
    sparkPreviewCancelRunnable?.let { uiHandler.removeCallbacks(it) }
    sparkPreviewCancelRunnable = null
    deepSpaceRenderer.reactorRenderer.cancelWarp()
    isEditModeOpen = false
    editModeTab = EditModeTab.LIST
    isEditModePromptOpen = false
    isCategoryIconPickerOpen = false
    categoryIconPickerTarget = null
    editModeSavedCategories = emptyList()
    stickyPinLongPressFired = false
    editModeHoldFired = false
    cancelEditModeDrag()
}

internal fun LightspeedCruiseOverlay.openEditMode(tab: EditModeTab = EditModeTab.LIST) {
    closePinnedAppMenu()
    editModeTab = tab
    editModeCategories.clear()
    val saved = dataBridge.getOrderedCategories()
    editModeCategories.addAll(saved)
    editModeSavedCategories = saved.toList()
    isEditModePromptOpen = false
    isEditModeOpen = true
    cancelEditModeDrag()
}

internal fun LightspeedCruiseOverlay.getUnsavedPromptBounds(): RectF {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()
    val promptW = (280f * dp).coerceAtMost(screenW - 24f * dp)
    val promptH = 100f * dp
    val left = (screenW - promptW) / 2f
    val top = (screenH - promptH) / 2f
    return RectF(left, top, left + promptW, top + promptH)
}

internal fun LightspeedCruiseOverlay.getEditModeRowCount(): Int = when (editModeTab) {
    EditModeTab.GRID -> 6
    EditModeTab.CRUISE -> 9
    EditModeTab.LIST -> editModeCategories.size + 2
}

internal fun LightspeedCruiseOverlay.getEditModePanelBounds(): RectF {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()
    val margin = 12f * dp
    val totalRows = getEditModeRowCount()
    val baseRowH = 34f * dp
    val nominalH = totalRows * baseRowH
    val maxAvailableH = screenH - (margin * 2f)
    val actualRowH = if (nominalH > maxAvailableH) maxAvailableH / totalRows else baseRowH
    val panelH = actualRowH * totalRows
    val desiredW = if (screenW > screenH || (minOf(screenW, screenH) / dp) >= 600f) 276f * dp else 248f * dp
    val panelW = desiredW.coerceAtMost(screenW - (margin * 2f))
    val left = margin
    val right = left + panelW
    val top = ((screenH - panelH) / 2f).coerceAtLeast(margin)
    val bottom = top + panelH
    return RectF(left, top, right, bottom)
}

internal data class GridTabLayout(
    val colorPills: List<Pair<String, RectF>>,
    val colorLabelY: Float,
    val sparkPills: List<Pair<String, RectF>>,
    val sparkLabelY: Float
)

internal data class CruiseTabLayout(
    val spacingPills: List<Pair<Int, RectF>>,
    val spacingLabelY: Float,
    val feelPills: List<Pair<String, RectF>>,
    val feelLabelY: Float,
    val topOverscrollPills: List<Pair<com.sbf.lightspeed.search.OverscrollSlot, RectF>>,
    val topOverscrollLabelY: Float,
    val bottomOverscrollPills: List<Pair<com.sbf.lightspeed.search.OverscrollSlot, RectF>>,
    val bottomOverscrollLabelY: Float
)

private fun <T> buildEditOptionRow(
    bounds: RectF,
    margin: Float,
    contentW: Float,
    gap: Float,
    y: Float,
    labelHeight: Float,
    pillH: Float,
    options: List<Pair<T, String>>
): Triple<Float, List<Pair<T, RectF>>, Float> {
    val labelY = y + labelHeight * 0.72f
    val pillTop = y + labelHeight
    val count = options.size.coerceAtLeast(1)
    val pillW = (contentW - gap * (count - 1)) / count
    val rects = options.mapIndexed { i, opt ->
        val pLeft = bounds.left + margin + i * (pillW + gap)
        opt.first to RectF(pLeft, pillTop, pLeft + pillW, pillTop + pillH)
    }
    return Triple(labelY, rects, pillTop + pillH)
}

internal fun LightspeedCruiseOverlay.computeGridTabLayout(
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float,
    dp: Float
): GridTabLayout {
    val margin = 10f * dp
    val contentW = (bounds.width() - margin * 2f).coerceAtLeast(1f)
    val contentTop = tabRowBottom + 12f * dp
    val contentH = (btnRowTop - contentTop - 10f * dp).coerceAtLeast(100f * dp)
    val scaleY = (contentH / 128f / dp).coerceIn(0.75f, 1.15f)
    val pillH = 28f * dp * scaleY
    val gap = 4.5f * dp
    val sectionGap = 14f * dp * scaleY
    val labelHeight = 16f * dp * scaleY

    val (colorLabelY, colorPills, yAfterColor) = buildEditOptionRow(
        bounds, margin, contentW, gap, contentTop, labelHeight, pillH, categoryColorEngineOptions()
    )
    val (sparkLabelY, sparkPills, _) = buildEditOptionRow(
        bounds, margin, contentW, gap, yAfterColor + sectionGap, labelHeight, pillH, categoryLaunchSparkOptions()
    )

    return GridTabLayout(
        colorPills = colorPills,
        colorLabelY = colorLabelY,
        sparkPills = sparkPills,
        sparkLabelY = sparkLabelY
    )
}

internal fun LightspeedCruiseOverlay.computeCruiseTabLayout(
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float,
    dp: Float
): CruiseTabLayout {
    val margin = 10f * dp
    val contentW = (bounds.width() - margin * 2f).coerceAtLeast(1f)
    val contentTop = tabRowBottom + 12f * dp
    val contentH = (btnRowTop - contentTop - 10f * dp).coerceAtLeast(150f * dp)
    val scaleY = (contentH / 236f / dp).coerceIn(0.72f, 1.15f)
    val pillH = 26f * dp * scaleY
    val gap = 4.5f * dp
    val sectionGap = 12f * dp * scaleY
    val labelHeight = 15f * dp * scaleY

    val (spacingLabelY, spacingPills, y1) = buildEditOptionRow(
        bounds, margin, contentW, gap, contentTop, labelHeight, pillH, categorySpacingOptions()
    )
    val (feelLabelY, feelPills, y2) = buildEditOptionRow(
        bounds, margin, contentW, gap, y1 + sectionGap, labelHeight, pillH, categoryPhysicsOptions()
    )
    val topSlot = com.sbf.lightspeed.search.SearchSlotConfig.top(context)
    val bottomSlot = com.sbf.lightspeed.search.SearchSlotConfig.bottom(context)
    val (topOverscrollLabelY, topOverscrollPills, y3) = buildEditOptionRow(
        bounds, margin, contentW, gap, y2 + sectionGap, labelHeight, pillH, categoryOverscrollSlotOptions(topSlot)
    )
    val (bottomOverscrollLabelY, bottomOverscrollPills, _) = buildEditOptionRow(
        bounds, margin, contentW, gap, y3 + sectionGap, labelHeight, pillH, categoryOverscrollSlotOptions(bottomSlot)
    )

    return CruiseTabLayout(
        spacingPills = spacingPills,
        spacingLabelY = spacingLabelY,
        feelPills = feelPills,
        feelLabelY = feelLabelY,
        topOverscrollPills = topOverscrollPills,
        topOverscrollLabelY = topOverscrollLabelY,
        bottomOverscrollPills = bottomOverscrollPills,
        bottomOverscrollLabelY = bottomOverscrollLabelY
    )
}

internal fun LightspeedCruiseOverlay.saveAndApplyEditModeOrder() {
    val keys = editModeCategories.map { it.id }
    LightspeedPreferences.setCategoryOrder(context, keys)
    editModeSavedCategories = editModeCategories.toList()
    val currentCatId = cachedCategories.getOrNull(activeCatIndex)?.id
    cachedCategories = dataBridge.getLiveCategories()
    if (currentCatId != null) {
        val newIndex = cachedCategories.indexOfFirst { it.id == currentCatId }
        if (newIndex >= 0) {
            activeCatIndex = newIndex
        } else if (activeCatIndex !in cachedCategories.indices && cachedCategories.isNotEmpty()) {
            activeCatIndex = 0
        }
    } else if (activeCatIndex !in cachedCategories.indices && cachedCategories.isNotEmpty()) {
        activeCatIndex = 0
    }
    categoryAppsCache.clear()
    categoryGridCache.clear()
    categoryHeightCache.clear()
    lastLoadedCategoryId = null
    loadActiveCategoryGrid()
    invalidate()
}

internal fun LightspeedCruiseOverlay.getEditModeRowAt(x: Float, y: Float): Int {
    if (!isEditModeOpen || isEditModePromptOpen) return -1
    if (editModeTab != EditModeTab.LIST) return -1
    val numCategories = editModeCategories.size
    if (numCategories <= 1) return -1
    val bounds = getEditModePanelBounds()
    val dp = resources.displayMetrics.density
    val arrowsLeft = bounds.right - 56f * dp
    val totalRows = numCategories + 2
    val actualRowH = bounds.height() / totalRows
    val tabRowBottom = bounds.top + actualRowH
    val btnRowTop = bounds.bottom - actualRowH
    if (x >= bounds.left && x < arrowsLeft && y >= tabRowBottom && y < btnRowTop) {
        val row = ((y - tabRowBottom) / actualRowH).toInt()
        if (row in 0 until numCategories) {
            return row
        }
    }
    return -1
}

internal fun LightspeedCruiseOverlay.startEditModeDrag(row: Int, y: Float) {
    if (!isEditModeOpen || isEditModePromptOpen || isCategoryIconPickerOpen) return
    editModeDragSourceIndex = row
    editModeDragTargetIndex = row
    editModeDragY = y
    editModeHasDragged = false
    triggerHardwareHaptic(35, 180)
    invalidate()
}

internal fun LightspeedCruiseOverlay.cancelEditModeDrag() {
    editModeDragRunnable?.let { removeCallbacks(it) }
    editModeDragRunnable = null
    hudVisibilityLongPressRunnable?.let { removeCallbacks(it) }
    hudVisibilityLongPressRunnable = null
    editModeDragSourceIndex = -1
    editModeDragTargetIndex = -1
    editModeHasDragged = false
}

internal fun LightspeedCruiseOverlay.drawEditModePanel(canvas: Canvas, paint: Paint) {
    if (!isEditModeOpen || editModeCategories.isEmpty()) return
    val dp = resources.displayMetrics.density
    val bounds = getEditModePanelBounds()
    val numCategories = editModeCategories.size
    val totalRows = getEditModeRowCount()
    val actualRowH = bounds.height() / totalRows
    // Theme-driven optical styling
    val snapshot = com.sbf.lightspeed.settings.DeckThemeManager.getSnapshot(context)
    val cornerRadius = (snapshot.cornerRadiusDp * 0.65f).coerceIn(10f, 24f) * dp
    val tintColor = categoryAccentOverride() ?: snapshot.tintArgb.toInt()
    val borderOverride = categoryBorderOverride()
    val borderColor = borderOverride ?: snapshot.borderColorArgb.toInt()

    // 1-4. Full optical flyout surface (incorporates dynamic M3 border in Material 3 mode)
    val effectiveSnapshot = if (borderOverride != null) {
        snapshot.copy(borderColorArgb = (borderOverride.toLong() and 0xFFFFFFFFL))
    } else {
        snapshot
    }
    drawDeckThemedFlyoutSurface(canvas, bounds, effectiveSnapshot, cornerRadius, dp, paint)

    // Tab strip at top (3 crisp tabs: List | Grid | Cruise)
    val tabRowBottom = bounds.top + actualRowH
    val tabRowCenterY = bounds.top + (actualRowH / 2f)
    val tabW = bounds.width() / 3f

    // Divider below tab strip
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1f * dp
    paint.color = Color.argb(
        50,
        Color.red(borderColor),
        Color.green(borderColor),
        Color.blue(borderColor)
    )
    canvas.drawLine(bounds.left, tabRowBottom, bounds.right, tabRowBottom, paint)

    // Vertical dividers between 3 tabs
    canvas.drawLine(bounds.left + tabW, bounds.top + 4f * dp, bounds.left + tabW, tabRowBottom - 4f * dp, paint)
    canvas.drawLine(bounds.left + tabW * 2f, bounds.top + 4f * dp, bounds.left + tabW * 2f, tabRowBottom - 4f * dp, paint)

    // Tab labels
    val listLbl = com.sbf.lightspeed.system.lsString(R.string.ed_tab_list).ifBlank { "List" }
    val gridLbl = com.sbf.lightspeed.system.lsString(R.string.ed_tab_grid).ifBlank { "Grid" }
    val cruiseLbl = com.sbf.lightspeed.system.lsString(R.string.ed_tab_cruise).ifBlank { "Cruise" }

    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    var tabTextSize = (actualRowH * 0.35f).coerceIn(9.5f * dp, 12f * dp) * overlayTextScale()
    paint.textSize = tabTextSize
    paint.typeface = overlayTypeface(isBold = true)
    val longestTabLbl = listOf(listLbl, gridLbl, cruiseLbl).maxByOrNull { paint.measureText(it) } ?: cruiseLbl
    while (paint.measureText(longestTabLbl) > tabW - 8f * dp && tabTextSize > 7.5f * dp) {
        tabTextSize -= 0.4f * dp
        paint.textSize = tabTextSize
    }
    val tabFontMetrics = paint.fontMetrics
    val tabTextYOffset = (tabFontMetrics.descent + tabFontMetrics.ascent) / 2f

    val m3Accent = ensureHighContrastColor(tintColor)
    val unselectedTabColor = Color.argb(160, 200, 225, 255)

    // "List" tab
    paint.color = if (editModeTab == EditModeTab.LIST) m3Accent else unselectedTabColor
    canvas.drawText(listLbl, bounds.left + (tabW * 0.5f), tabRowCenterY - tabTextYOffset, paint)

    // "Grid" tab
    paint.color = if (editModeTab == EditModeTab.GRID) m3Accent else unselectedTabColor
    canvas.drawText(gridLbl, bounds.left + (tabW * 1.5f), tabRowCenterY - tabTextYOffset, paint)

    // "Cruise" tab
    paint.color = if (editModeTab == EditModeTab.CRUISE) m3Accent else unselectedTabColor
    canvas.drawText(cruiseLbl, bounds.left + (tabW * 2.5f), tabRowCenterY - tabTextYOffset, paint)

    // Active indicator underline
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f * dp
    paint.color = m3Accent
    val activeTabIndex = when (editModeTab) {
        EditModeTab.LIST -> 0
        EditModeTab.GRID -> 1
        EditModeTab.CRUISE -> 2
    }
    val tabUnderlineLeft = bounds.left + activeTabIndex * tabW + 10f * dp
    val tabUnderlineRight = bounds.left + (activeTabIndex + 1) * tabW - 10f * dp
    canvas.drawLine(tabUnderlineLeft, tabRowBottom - 1.5f * dp, tabUnderlineRight, tabRowBottom - 1.5f * dp, paint)

    val btnRowTop = bounds.bottom - actualRowH

    when (editModeTab) {
        EditModeTab.LIST -> drawEditModeCategoryRows(canvas, paint, bounds, effectiveSnapshot, actualRowH, tabRowBottom, numCategories, dp)
        EditModeTab.GRID -> drawGridTabBody(canvas, paint, bounds, tabRowBottom, btnRowTop, tintColor, dp)
        EditModeTab.CRUISE -> drawCruiseTabBody(canvas, paint, bounds, tabRowBottom, btnRowTop, tintColor, dp)
    }

    // Button row at bottom
    val btnRowCenterY = btnRowTop + (actualRowH / 2f)
    val btnW = bounds.width() / 4f

    // Divider above buttons
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1f * dp
    paint.color = Color.argb(50, Color.red(borderColor), Color.green(borderColor), Color.blue(borderColor))
    canvas.drawLine(bounds.left, btnRowTop, bounds.right, btnRowTop, paint)

    val btnTextSize = (actualRowH * 0.32f).coerceIn(8.5f * dp, 11f * dp) * overlayTextScale()
    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = btnTextSize
    paint.typeface = overlayTypeface(isBold = true)

    if (editModeTab == EditModeTab.LIST) {
        // Vertical dividers between buttons
        paint.color = Color.argb(40, Color.red(borderColor), Color.green(borderColor), Color.blue(borderColor))
        canvas.drawLine(bounds.left + btnW, btnRowTop + 4f * dp, bounds.left + btnW, bounds.bottom - 4f * dp, paint)
        canvas.drawLine(bounds.left + (btnW * 2f), btnRowTop + 4f * dp, bounds.left + (btnW * 2f), bounds.bottom - 4f * dp, paint)
        canvas.drawLine(bounds.left + (btnW * 3f), btnRowTop + 4f * dp, bounds.left + (btnW * 3f), bounds.bottom - 4f * dp, paint)

        val azLbl = com.sbf.lightspeed.system.lsString(R.string.ed_btn_az).ifBlank { "A-Z" }
        val mostUsedLbl = com.sbf.lightspeed.system.lsString(R.string.ed_btn_most_used).ifBlank { "Most used" }
        val defaultLbl = com.sbf.lightspeed.system.lsString(R.string.ed_btn_default).ifBlank { "Default" }
        val saveLbl = com.sbf.lightspeed.system.lsString(R.string.ed_btn_save).ifBlank { "Save" }

        var labelSize = btnTextSize
        val longestLbl = listOf(azLbl, mostUsedLbl, defaultLbl, saveLbl).maxByOrNull { paint.measureText(it) } ?: mostUsedLbl
        while (paint.measureText(longestLbl) > btnW - 6f * dp && labelSize > 7.5f * dp) {
            labelSize -= 0.5f * dp
            paint.textSize = labelSize
        }

        val btnFontMetrics = paint.fontMetrics
        val btnTextYOffset = (btnFontMetrics.descent + btnFontMetrics.ascent) / 2f

        // "A-Z"
        paint.color = Color.argb(225, 235, 240, 255)
        canvas.drawText(azLbl, bounds.left + (btnW * 0.5f), btnRowCenterY - btnTextYOffset, paint)

        // "Most used"
        paint.color = Color.argb(225, 235, 240, 255)
        canvas.drawText(mostUsedLbl, bounds.left + (btnW * 1.5f), btnRowCenterY - btnTextYOffset, paint)

        // "Default"
        paint.color = Color.argb(225, 235, 240, 255)
        canvas.drawText(defaultLbl, bounds.left + (btnW * 2.5f), btnRowCenterY - btnTextYOffset, paint)

        // "Save"
        paint.color = m3Accent
        canvas.drawText(saveLbl, bounds.left + (btnW * 3.5f), btnRowCenterY - btnTextYOffset, paint)
    } else {
        // Full-width centered "Save" on Grid & Cruise tabs (no wasted empty footer space)
        val btnFontMetrics = paint.fontMetrics
        val btnTextYOffset = (btnFontMetrics.descent + btnFontMetrics.ascent) / 2f
        paint.color = m3Accent
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_btn_save).ifBlank { "Save" }, bounds.centerX(), btnRowCenterY - btnTextYOffset, paint)
    }

    if (isCategoryIconPickerOpen) {
        drawCategoryIconPackPicker(canvas, paint)
    } else if (isEditModePromptOpen) {
        drawUnsavedPrompt(canvas, paint)
    } else {
        drawEditModeFooterTip(canvas, paint, bounds, effectiveSnapshot, cornerRadius, dp)
    }
}

private fun LightspeedCruiseOverlay.drawEditModeFooterTip(
    canvas: Canvas,
    paint: Paint,
    panelBounds: RectF,
    snapshot: com.sbf.lightspeed.settings.DeckThemeSnapshot,
    panelCornerRadius: Float,
    dp: Float
) {
    val tipRes = when (editModeTab) {
        EditModeTab.LIST -> R.string.cc_edit_tip_list
        EditModeTab.GRID -> R.string.cc_edit_tip_grid
        EditModeTab.CRUISE -> R.string.cc_edit_tip_cruise
    }
    val tipText = com.sbf.lightspeed.system.lsString(tipRes)
    if (tipText.isBlank()) return

    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 9.4f * dp * overlayTextScale()
    paint.typeface = overlayTypeface(isBold = false)

    val padH = 10f * dp
    val padV = 7f * dp
    val maxTextW = (panelBounds.width() - padH * 2f).coerceAtLeast(80f * dp)

    // Simple 2-line word wrap
    val words = tipText.split(' ')
    val lines = mutableListOf<String>()
    var current = StringBuilder()
    for (w in words) {
        val candidate = if (current.isEmpty()) w else "$current $w"
        if (paint.measureText(candidate) <= maxTextW || current.isEmpty()) {
            if (current.isNotEmpty()) current.append(' ')
            current.append(w)
        } else {
            lines.add(current.toString())
            current = StringBuilder(w)
            if (lines.size >= 2) break
        }
    }
    if (current.isNotEmpty() && lines.size < 3) lines.add(current.toString())
    val visibleLines = lines.take(2)
    val fm = paint.fontMetrics
    val lineH = (fm.descent - fm.ascent) + 2f * dp
    val boxH = padV * 2f + visibleLines.size * lineH
    val gap = 7f * dp

    val bottomLimit = height.toFloat() - 20f * dp
    val topLimit = 20f * dp
    val tipTop = if (panelBounds.bottom + gap + boxH <= bottomLimit) {
        panelBounds.bottom + gap
    } else {
        (panelBounds.top - gap - boxH).coerceAtLeast(topLimit)
    }
    val tipRect = RectF(panelBounds.left, tipTop, panelBounds.right, tipTop + boxH)
    drawDeckThemedFlyoutSurface(
        canvas = canvas,
        bounds = tipRect,
        snapshot = snapshot,
        cornerRadius = (panelCornerRadius * 0.65f).coerceIn(8f * dp, 14f * dp),
        dp = dp,
        paint = paint
    )

    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 9.4f * dp * overlayTextScale()
    paint.typeface = overlayTypeface(isBold = false)
    paint.color = Color.argb(225, 226, 232, 240)
    var baseline = tipRect.top + padV - fm.ascent
    for (line in visibleLines) {
        canvas.drawText(line, tipRect.centerX(), baseline, paint)
        baseline += lineH
    }
}

private fun LightspeedCruiseOverlay.drawGridTabBody(
    canvas: Canvas,
    paint: Paint,
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float,
    tintColor: Int,
    dp: Float
) {
    val layout = computeGridTabLayout(bounds, tabRowBottom, btnRowTop, dp)

    val currentColorMode = categoryColorMode()
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.ed_lbl_color_engine).ifBlank { "COLOR ENGINE" },
        titleX = bounds.left + 12f * dp,
        titleY = layout.colorLabelY,
        options = categoryColorEngineOptions(),
        pills = layout.colorPills,
        selectedValue = currentColorMode,
        tintColor = tintColor,
        textSizePx = 8.6f * dp * overlayTextScale(),
        dp = dp
    )

    val currentSparkStyle = categoryLaunchSparkStyle()
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.ed_lbl_spark_style).ifBlank { "LAUNCH SPARK STYLE" },
        titleX = bounds.left + 12f * dp,
        titleY = layout.sparkLabelY,
        options = categoryLaunchSparkOptions(),
        pills = layout.sparkPills,
        selectedValue = currentSparkStyle,
        tintColor = tintColor,
        textSizePx = 7.6f * dp * overlayTextScale(),
        dp = dp
    )
}

private fun LightspeedCruiseOverlay.drawCruiseTabBody(
    canvas: Canvas,
    paint: Paint,
    bounds: RectF,
    tabRowBottom: Float,
    btnRowTop: Float,
    tintColor: Int,
    dp: Float
) {
    val layout = computeCruiseTabLayout(bounds, tabRowBottom, btnRowTop, dp)

    val currentSpacing = context.defaultPrefs().getInt(
        LightspeedPreferences.KEY_CATEGORY_CRUISE_SPACING_PERCENT,
        LightspeedPreferences.DEFAULT_CATEGORY_CRUISE_SPACING_PERCENT
    )
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.ed_lbl_cat_spacing).ifBlank { "CATEGORY NAME SPACING" },
        titleX = bounds.left + 12f * dp,
        titleY = layout.spacingLabelY,
        options = categorySpacingOptions(),
        pills = layout.spacingPills,
        selectedValue = currentSpacing,
        tintColor = tintColor,
        textSizePx = 8.4f * dp * overlayTextScale(),
        dp = dp
    )

    val currentFeel = context.defaultPrefs().getString(
        LightspeedPreferences.KEY_CATEGORY_CRUISE_PHYSICS_PROFILE,
        "magnetic"
    )
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.ed_lbl_slider_feel).ifBlank { "CATEGORY SLIDER FEEL" },
        titleX = bounds.left + 12f * dp,
        titleY = layout.feelLabelY,
        options = categoryPhysicsOptions(),
        pills = layout.feelPills,
        selectedValue = currentFeel,
        tintColor = tintColor,
        textSizePx = 8.6f * dp * overlayTextScale(),
        dp = dp
    )

    val currentTopSlot = com.sbf.lightspeed.search.SearchSlotConfig.top(context)
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.search_slot_top),
        titleX = bounds.left + 12f * dp,
        titleY = layout.topOverscrollLabelY,
        options = categoryOverscrollSlotOptions(currentTopSlot),
        pills = layout.topOverscrollPills,
        selectedValue = currentTopSlot,
        tintColor = tintColor,
        textSizePx = 8.4f * dp * overlayTextScale(),
        dp = dp
    )

    val currentBottomSlot = com.sbf.lightspeed.search.SearchSlotConfig.bottom(context)
    drawHudStyleOptionGroup(
        canvas = canvas,
        paint = paint,
        title = com.sbf.lightspeed.system.lsString(R.string.search_slot_bottom),
        titleX = bounds.left + 12f * dp,
        titleY = layout.bottomOverscrollLabelY,
        options = categoryOverscrollSlotOptions(currentBottomSlot),
        pills = layout.bottomOverscrollPills,
        selectedValue = currentBottomSlot,
        tintColor = tintColor,
        textSizePx = 8.4f * dp * overlayTextScale(),
        dp = dp
    )
}

private fun <T> LightspeedCruiseOverlay.drawHudStyleOptionGroup(
    canvas: Canvas,
    paint: Paint,
    title: String,
    titleX: Float,
    titleY: Float,
    options: List<Pair<T, String>>,
    pills: List<Pair<T, RectF>>,
    selectedValue: T?,
    tintColor: Int,
    textSizePx: Float,
    dp: Float
) {
    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.LEFT
    paint.textSize = 9.2f * dp * overlayTextScale()
    paint.typeface = overlayTypeface(isBold = true)
    paint.color = Color.argb(220, 200, 220, 255)
    canvas.drawText(title, titleX, titleY, paint)

    for (i in pills.indices) {
        val (value, pRect) = pills[i]
        val label = options.getOrNull(i)?.second ?: continue
        val isSelected = (selectedValue == value)

        paint.style = Paint.Style.FILL
        paint.color = if (isSelected) {
            Color.argb(180, Color.red(tintColor), Color.green(tintColor), Color.blue(tintColor))
        } else {
            Color.argb(35, 255, 255, 255)
        }
        canvas.drawRoundRect(pRect, 6f * dp, 6f * dp, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * dp
        paint.color = if (isSelected) tintColor else Color.argb(60, 255, 255, 255)
        canvas.drawRoundRect(pRect, 6f * dp, 6f * dp, paint)

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = textSizePx
        paint.typeface = overlayTypeface(isBold = isSelected)
        while (paint.measureText(label) > pRect.width() - 4f * dp && paint.textSize > 5.5f * dp) {
            paint.textSize -= 0.4f * dp
        }
        paint.color = if (isSelected) Color.WHITE else Color.argb(235, 226, 232, 240)
        val pfm = paint.fontMetrics
        canvas.drawText(label, pRect.centerX(), pRect.centerY() - ((pfm.descent + pfm.ascent) / 2f), paint)
    }
}
