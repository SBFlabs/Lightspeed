package com.sbf.lightspeed

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.system.lsString
import java.util.Collections

// Cached hit rects for Add Widget & Delete Confirmation Modals
internal val hudAddModalRect = RectF()
internal val hudAddModalOptionRects = mutableListOf<Pair<String, RectF>>()
internal val hudDeleteModalRect = RectF()
internal val hudDeleteCancelBtnRect = RectF()
internal val hudDeleteConfirmBtnRect = RectF()

internal fun LightspeedCruiseOverlay.drawHudAddWidgetModal(
    canvas: Canvas,
    density: Float,
    accent: Int
) {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()

    // Scrim behind Add Widget modal
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(160, 0, 0, 0)
    canvas.drawRect(0f, 0f, screenW, screenH, highlightPaint)

    val modalW = (320f * dp).coerceAtMost(screenW - 32f * dp)
    val options = if (NightlyFeatures.isCategoryCruiseHudWidgetsEnabled) {
        listOf(
            LightspeedCruiseHudPods.MODE_LS_SCREEN_TIME to lsString(R.string.hud_opt_st_tel),
            LightspeedCruiseHudPods.MODE_LS_BATTERY_SYSTEM to lsString(R.string.hud_opt_bat_vit),
            LightspeedCruiseHudPods.MODE_APP_AND_CAT to lsString(R.string.hud_opt_app_insp),
            LightspeedCruiseHudPods.MODE_ANDROID_WIDGET to lsString(R.string.hud_opt_wid_browse)
        )
    } else {
        listOf(
            LightspeedCruiseHudPods.MODE_APP_AND_CAT to lsString(R.string.hud_opt_sec_strip)
        )
    }

    val rowH = 44f * dp
    val headerH = 48f * dp
    val cancelH = 40f * dp
    val modalH = headerH + (rowH * options.size) + cancelH + 16f * dp

    val isFarSplit = isFarHalfSplitMode()
    val halfCenter = if (isFarSplit) {
        if (isOpenedFromLeftFlank) screenW * 0.75f else screenW * 0.25f
    } else {
        screenW / 2f
    }
    val left = (halfCenter - (modalW / 2f)).coerceIn(8f * dp, screenW - modalW - 8f * dp)
    val top = (screenH - modalH) / 2f
    hudAddModalRect.set(left, top, left + modalW, top + modalH)
    val colors = resolveTuneThemeColors(dp)
    val themeAccent = colors.accentColor

    drawDeckThemedFlyoutSurface(canvas, hudAddModalRect, colors.snapshot, colors.cornerRadiusPx, dp, highlightPaint)

    val modalTitle = lsString(R.string.hud_add_module)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = overlayTypeface(isBold = true, fallback = Typeface.MONOSPACE)
    textPaint.textSize = 11.5f * dp * overlayTextScale()
    textPaint.color = colors.textPrimary
    val titleHalfW = textPaint.measureText(modalTitle) * 0.5f
    LightspeedHudVectorIcons.drawVectorDiamondStar(canvas, hudAddModalRect.centerX() - titleHalfW - 10f * dp, top + 24f * dp, 4.2f * dp, themeAccent)
    canvas.drawText(modalTitle, hudAddModalRect.centerX(), top + 28f * dp, textPaint)
    LightspeedHudVectorIcons.drawVectorDiamondStar(canvas, hudAddModalRect.centerX() + titleHalfW + 10f * dp, top + 24f * dp, 4.2f * dp, themeAccent)

    hudAddModalOptionRects.clear()
    var currentY = top + headerH

    for ((type, label) in options) {
        val rowRect = RectF(left + 12f * dp, currentY, left + modalW - 12f * dp, currentY + rowH - 6f * dp)
        hudAddModalOptionRects.add(type to rowRect)

        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = colors.pillBg
        canvas.drawRoundRect(rowRect, 7f * dp, 7f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.9f * dp
        highlightPaint.color = if (type == LightspeedCruiseHudPods.MODE_ANDROID_WIDGET) themeAccent else colors.pillBorder
        canvas.drawRoundRect(rowRect, 7f * dp, 7f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 10f * dp * overlayTextScale()
        textPaint.color = if (type == LightspeedCruiseHudPods.MODE_ANDROID_WIDGET) themeAccent else colors.textPrimary
        val fm = textPaint.fontMetrics
        canvas.drawText(label, rowRect.left + 12f * dp, rowRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

        currentY += rowH
    }

    val cancelRect = RectF(left + 12f * dp, currentY + 4f * dp, left + modalW - 12f * dp, currentY + 4f * dp + cancelH)
    hudAddModalOptionRects.add("cancel" to cancelRect)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(65, 175, 55, 65)
    canvas.drawRoundRect(cancelRect, 7f * dp, 7f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.9f * dp
    highlightPaint.color = Color.argb(115, 255, 115, 125)
    canvas.drawRoundRect(cancelRect, 7f * dp, 7f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.textSize = 10.5f * dp * overlayTextScale()
    textPaint.color = Color.argb(235, 255, 180, 185)
    val fm = textPaint.fontMetrics
    canvas.drawText(lsString(R.string.ed_cancel).ifBlank { "CANCEL" }, cancelRect.centerX(), cancelRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
}

internal fun LightspeedCruiseOverlay.drawHudDeleteConfirmModal(canvas: Canvas, accent: Int) {
    val item = pendingDeleteHudItem ?: return
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()
    val colors = resolveTuneThemeColors(dp)

    // Subtle scrim for delete confirmation safety dialog
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(140, 0, 0, 0)
    canvas.drawRect(0f, 0f, screenW, screenH, highlightPaint)

    val modalW = (280f * dp).coerceAtMost(screenW - 32f * dp)
    val modalH = 128f * dp
    val isFarSplit = isFarHalfSplitMode()
    val halfCenter = if (isFarSplit) {
        if (isOpenedFromLeftFlank) screenW * 0.75f else screenW * 0.25f
    } else {
        screenW / 2f
    }
    val left = (halfCenter - (modalW / 2f)).coerceIn(8f * dp, screenW - modalW - 8f * dp)
    val top = (screenH - modalH) / 2f
    hudDeleteModalRect.set(left, top, left + modalW, top + modalH)

    drawDeckThemedFlyoutSurface(canvas, hudDeleteModalRect, colors.snapshot, colors.cornerRadiusPx, dp, highlightPaint)

    val fm = textPaint.fontMetrics
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = 12.5f * dp * overlayTextScale()
    textPaint.color = colors.textPrimary
    canvas.drawText(lsString(R.string.ed_remove_widget).ifBlank { "REMOVE WIDGET?" }, hudDeleteModalRect.centerX(), top + 30f * dp, textPaint)

    textPaint.typeface = overlayTypeface(isBold = true, fallback = Typeface.MONOSPACE)
    textPaint.textSize = 9.5f * dp * overlayTextScale()
    textPaint.color = colors.accentColor
    canvas.drawText(hudWidgetDisplayName(item.type, short = false), hudDeleteModalRect.centerX(), top + 52f * dp, textPaint)

    val btnH = 36f * dp
    val btnY = hudDeleteModalRect.bottom - btnH - 14f * dp
    val btnW = (modalW - 36f * dp) / 2f

    hudDeleteCancelBtnRect.set(left + 14f * dp, btnY, left + 14f * dp + btnW, btnY + btnH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = colors.pillBg
    canvas.drawRoundRect(hudDeleteCancelBtnRect, 7f * dp, 7f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.9f * dp
    highlightPaint.color = colors.pillBorder
    canvas.drawRoundRect(hudDeleteCancelBtnRect, 7f * dp, 7f * dp, highlightPaint)
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = 10.5f * dp * overlayTextScale()
    textPaint.color = colors.textPrimary
    canvas.drawText(lsString(R.string.ed_cancel).ifBlank { "CANCEL" }, hudDeleteCancelBtnRect.centerX(), hudDeleteCancelBtnRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

    hudDeleteConfirmBtnRect.set(hudDeleteCancelBtnRect.right + 8f * dp, btnY, left + modalW - 14f * dp, btnY + btnH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(235, 220, 38, 38)
    canvas.drawRoundRect(hudDeleteConfirmBtnRect, 7f * dp, 7f * dp, highlightPaint)
    textPaint.color = Color.WHITE
    canvas.drawText(lsString(R.string.ed_delete).ifBlank { "DELETE" }, hudDeleteConfirmBtnRect.centerX(), hudDeleteConfirmBtnRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
}

/**
 * Finds the swap target index in the saved category HUD list when moving [itemId] by [stepDelta] (-1 or +1).
 * In Edit Mode all slots are rendered so it steps to the direct neighbor; outside Edit Mode it steps
 * to the nearest neighbor visible in the current layer so movement stays immediately visible.
 */
private fun LightspeedCruiseOverlay.findHudMoveSwapTargetIndex(
    catId: String,
    itemId: String,
    stepDelta: Int
): Triple<MutableList<CategoryHudItem>, Int, Int>? {
    val allItems = CategoryHudManager.getHudItems(context, catId, width > height)
    val idx = allItems.indexOfFirst { it.id == itemId }
    if (idx < 0 || stepDelta == 0) return null
    val targetIdx = if (isHudEditMode) {
        (idx + stepDelta).takeIf { it in allItems.indices }
    } else {
        val isCruiseLayer = (currentLayer == CruiseLayer.CATEGORY)
        var k = idx + stepDelta
        var found: Int? = null
        while (k in allItems.indices) {
            if (CategoryHudManager.isVisibleInLayer(allItems[k], isCruiseLayer)) {
                found = k
                break
            }
            k += stepDelta
        }
        found
    } ?: return null
    return Triple(allItems, idx, targetIdx)
}

/**
 * Finds the best vertical neighbor row target in spatial grid layout for [verticalDir] (-1 = up, +1 = down).
 */
private fun LightspeedCruiseOverlay.findHudVerticalMoveTargetIndex(
    catId: String,
    itemId: String,
    verticalDir: Int
): Triple<MutableList<CategoryHudItem>, Int, Int>? {
    if (verticalDir == 0) return null
    val allItems = CategoryHudManager.getHudItems(context, catId, width > height)
    val idx = allItems.indexOfFirst { it.id == itemId }
    if (idx < 0) return null

    val selfBounds = activeCategoryHudItems.firstOrNull { it.id == itemId }?.bounds
        ?: return findHudMoveSwapTargetIndex(catId, itemId, if (verticalDir < 0) -1 else 1)
    if (selfBounds.isEmpty) {
        return findHudMoveSwapTargetIndex(catId, itemId, if (verticalDir < 0) -1 else 1)
    }

    val minRowSep = 6f * resources.displayMetrics.density
    val selfCenterY = selfBounds.centerY()
    val selfCenterX = selfBounds.centerX()
    val isCruiseLayer = (currentLayer == CruiseLayer.CATEGORY)

    var bestTargetIdx: Int? = null
    var bestDy = Float.MAX_VALUE
    var bestDx = Float.MAX_VALUE

    for (candidateIdx in allItems.indices) {
        if (candidateIdx == idx) continue
        val candidate = allItems[candidateIdx]
        if (!isHudEditMode && !CategoryHudManager.isVisibleInLayer(candidate, isCruiseLayer)) continue
        val cBounds = activeCategoryHudItems.firstOrNull { it.id == candidate.id }?.bounds ?: continue
        if (cBounds.isEmpty) continue

        val isInDirection = if (verticalDir < 0) {
            cBounds.centerY() < selfCenterY - minRowSep
        } else {
            cBounds.centerY() > selfCenterY + minRowSep
        }
        if (!isInDirection) continue

        val dy = kotlin.math.abs(cBounds.centerY() - selfCenterY)
        val dx = kotlin.math.abs(cBounds.centerX() - selfCenterX)
        if (dy < bestDy - 4f || (kotlin.math.abs(dy - bestDy) <= 4f && dx < bestDx)) {
            bestDy = dy
            bestDx = dx
            bestTargetIdx = candidateIdx
        }
    }

    return bestTargetIdx?.let { Triple(allItems, idx, it) }
}

internal fun LightspeedCruiseOverlay.canMoveCategoryHudItem(
    catId: String,
    itemId: String,
    stepDelta: Int
): Boolean = findHudMoveSwapTargetIndex(catId, itemId, stepDelta) != null

internal fun LightspeedCruiseOverlay.canMoveCategoryHudItemVertical(
    catId: String,
    itemId: String,
    verticalDir: Int
): Boolean = findHudVerticalMoveTargetIndex(catId, itemId, verticalDir) != null

private fun LightspeedCruiseOverlay.executeHudItemSwap(
    catId: String,
    itemId: String,
    swapInfo: Triple<MutableList<CategoryHudItem>, Int, Int>?
): CategoryHudItem? {
    val (allItems, idx, targetIdx) = swapInfo ?: return null
    Collections.swap(allItems, idx, targetIdx)
    CategoryHudManager.saveHudItems(context, catId, allItems)
    refreshHudAndAppGridLayout()
    val updated = activeCategoryHudItems.firstOrNull { it.id == itemId }
        ?: allItems.firstOrNull { it.id == itemId }
    if (hudTuneTargetItem?.id == itemId && updated != null) {
        hudTuneTargetItem = updated
    }
    invalidate()
    return updated
}

/**
 * Swaps [itemId] horizontally/sequentially by [stepDelta] (-1 or +1) and updates live HUD state.
 */
internal fun LightspeedCruiseOverlay.moveCategoryHudItemStep(
    catId: String,
    itemId: String,
    stepDelta: Int
): CategoryHudItem? = executeHudItemSwap(catId, itemId, findHudMoveSwapTargetIndex(catId, itemId, stepDelta))

/**
 * Swaps [itemId] vertically across rows ([verticalDir] = -1 up or +1 down) and updates live HUD state.
 */
internal fun LightspeedCruiseOverlay.moveCategoryHudItemVertical(
    catId: String,
    itemId: String,
    verticalDir: Int
): CategoryHudItem? = executeHudItemSwap(catId, itemId, findHudVerticalMoveTargetIndex(catId, itemId, verticalDir))

internal fun LightspeedCruiseOverlay.openExistingWidgetConfigureActivity(widgetId: Int, catId: String) {
    if (widgetId <= 0) return
    dismissOverlay()
    uiHandler.postDelayed({
        try {
            val intent = Intent(context, CockpitDialogActivity::class.java).apply {
                action = CockpitDialogActivity.ACTION_CONFIGURE_CATEGORY_HUD_WIDGET
                putExtra(CockpitDialogActivity.EXTRA_WIDGET_ID, widgetId)
                putExtra(CockpitDialogActivity.EXTRA_RETURN_CATEGORY_ID, catId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }, 50L)
}

private val editGlyphStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}
private val editGlyphFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
}
private val editGlyphPath = Path()

internal fun drawSlidersGlyph(canvas: Canvas, rect: RectF, dp: Float, accent: Int) {
    editGlyphStrokePaint.strokeWidth = 1.2f * dp
    editGlyphStrokePaint.color = Color.WHITE
    editGlyphFillPaint.color = accent

    val padX = rect.width() * 0.22f
    val startX = rect.left + padX
    val endX = rect.right - padX
    val trackLen = endX - startX

    val line1Y = rect.top + rect.height() * 0.32f
    val line2Y = rect.top + rect.height() * 0.68f

    canvas.drawLine(startX, line1Y, endX, line1Y, editGlyphStrokePaint)
    canvas.drawCircle(startX + trackLen * 0.35f, line1Y, 2.2f * dp, editGlyphFillPaint)

    canvas.drawLine(startX, line2Y, endX, line2Y, editGlyphStrokePaint)
    canvas.drawCircle(startX + trackLen * 0.70f, line2Y, 2.2f * dp, editGlyphFillPaint)
}

internal fun drawPencilGlyph(canvas: Canvas, rect: RectF, dp: Float, accent: Int) {
    editGlyphStrokePaint.strokeWidth = 1.5f * dp
    editGlyphStrokePaint.color = accent
    val cx = rect.centerX()
    val cy = rect.centerY()
    val r = rect.width() * 0.24f
    editGlyphPath.reset()
    editGlyphPath.moveTo(cx - r, cy + r)
    editGlyphPath.lineTo(cx - r * 0.3f, cy + r * 0.9f)
    editGlyphPath.lineTo(cx + r, cy - r * 0.4f)
    editGlyphPath.lineTo(cx + r * 0.4f, cy - r)
    editGlyphPath.lineTo(cx - r * 0.9f, cy + r * 0.3f)
    editGlyphPath.close()
    canvas.drawPath(editGlyphPath, editGlyphStrokePaint)
}
