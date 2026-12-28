package com.sbf.lightspeed

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.system.lsString

// Cached bounds for HUD edit controls to guarantee surgical hit testing
private val doneBtnRect = RectF()
private val addBtnRect = RectF()
private val styleBtnRect = RectF()
private val hudEmptyCardRect = RectF()

internal class HudCardControlGeometry(
    val isCompact: Boolean,
    val tagRect: RectF,
    val ejectRect: RectF,
    val tuneRect: RectF,
    val configRect: RectF?,
    val nextRect: RectF?,
    val prevRect: RectF?
)

private fun hasWidgetConfigureActivity(context: Context, item: CategoryHudItem): Boolean {
    if (item.type != LightspeedCruiseHudPods.MODE_ANDROID_WIDGET || item.widgetId <= 0) return false
    return try {
        AppWidgetManager.getInstance(context).getAppWidgetInfo(item.widgetId)?.configure != null
    } catch (_: Exception) {
        false
    }
}

internal fun computeHudCardControls(
    b: RectF,
    dp: Float,
    index: Int,
    totalCount: Int,
    hasConfigure: Boolean
): HudCardControlGeometry {
    val isCompact = b.height() < 64f * dp
    val hasNext = index < totalCount - 1
    val hasPrev = index > 0
    val activeBtnCount = 2 + (if (hasConfigure) 1 else 0) + (if (hasNext) 1 else 0) + (if (hasPrev) 1 else 0)
    val baseBtnSize = if (isCompact) 22f * dp else 24f * dp
    val gap = 4f * dp
    val edgePad = 6f * dp
    val singleRowNeededW = activeBtnCount * baseBtnSize + (activeBtnCount - 1) * gap + edgePad * 2f

    // Narrow 1x1 / 1x2 cards: wrap into 2 clean non-overlapping rows when card has vertical room
    if (b.width() < singleRowNeededW && b.height() >= 52f * dp) {
        val compactGap = 3.5f * dp
        val rowPad = 5f * dp
        val maxCols = if (hasConfigure && (hasPrev || hasNext)) 3 else 2
        val maxPerRowW = ((b.width() - rowPad * 2f - compactGap * (maxCols - 1)) / maxCols)
            .coerceIn(15f * dp, 21f * dp)
        val btnH = maxPerRowW.coerceAtMost((b.height() - rowPad * 2f - compactGap) / 2f)
        val row1Y = b.top + rowPad
        val row2Y = row1Y + btnH + compactGap

        // Row 1 (right-aligned): [pencil?] [tune] [X]
        val ejectLeft = b.right - rowPad - maxPerRowW
        val ejectRect = RectF(ejectLeft, row1Y, ejectLeft + maxPerRowW, row1Y + btnH)
        val tuneLeft = (ejectLeft - maxPerRowW - compactGap).coerceAtLeast(b.left + rowPad)
        val tuneRect = RectF(tuneLeft, row1Y, tuneLeft + maxPerRowW, row1Y + btnH)

        var configRect: RectF? = null
        val configOnRow1 = hasConfigure && (tuneLeft - maxPerRowW - compactGap >= b.left + rowPad)
        if (configOnRow1) {
            val cfgLeft = tuneLeft - maxPerRowW - compactGap
            configRect = RectF(cfgLeft, row1Y, cfgLeft + maxPerRowW, row1Y + btnH)
        }

        // Row 2 (right-aligned): [◀] [▶] [pencil if not on row 1]
        var row2Right = b.right - rowPad
        if (hasConfigure && !configOnRow1) {
            val cfgLeft = (row2Right - maxPerRowW).coerceAtLeast(b.left + rowPad)
            configRect = RectF(cfgLeft, row2Y, cfgLeft + maxPerRowW, row2Y + btnH)
            row2Right = cfgLeft - compactGap
        }
        var nextRect: RectF? = null
        if (hasNext) {
            val nextLeft = (row2Right - maxPerRowW).coerceAtLeast(b.left + rowPad)
            nextRect = RectF(nextLeft, row2Y, nextLeft + maxPerRowW, row2Y + btnH)
            row2Right = nextLeft - compactGap
        }
        var prevRect: RectF? = null
        if (hasPrev) {
            val prevLeft = (row2Right - maxPerRowW).coerceAtLeast(b.left + rowPad)
            prevRect = RectF(prevLeft, row2Y, prevLeft + maxPerRowW, row2Y + btnH)
        }

        return HudCardControlGeometry(
            isCompact = true,
            tagRect = RectF(),
            ejectRect = ejectRect,
            tuneRect = tuneRect,
            configRect = configRect,
            nextRect = nextRect,
            prevRect = prevRect
        )
    }

    // Standard single-row layout (with adaptive shrinking if very short & narrow)
    val rowGap = if (b.width() < singleRowNeededW) 2.5f * dp else gap
    val ctlBtnSize = if (b.width() < singleRowNeededW) {
        ((b.width() - edgePad * 2f - rowGap * (activeBtnCount - 1)) / activeBtnCount)
            .coerceIn(14f * dp, baseBtnSize)
    } else {
        baseBtnSize
    }
    val ctlH = if (isCompact) ctlBtnSize.coerceAtMost(b.height() - 6f * dp) else ctlBtnSize
    val ctlY = if (isCompact) b.centerY() - (ctlH / 2f) else b.top + 6f * dp

    // 1. Far Right: Eject [✕]
    val ejectLeft = b.right - edgePad - ctlBtnSize
    val ejectRect = RectF(ejectLeft, ctlY, ejectLeft + ctlBtnSize, ctlY + ctlH)

    // 2. Tune / Sliders
    val tuneLeft = ejectLeft - ctlBtnSize - rowGap
    val tuneRect = RectF(tuneLeft, ctlY, tuneLeft + ctlBtnSize, ctlY + ctlH)
    var leftBoundary = tuneLeft

    // 3. Native Widget Config (Pencil) when configure != null
    var configRect: RectF? = null
    if (hasConfigure) {
        val cfgLeft = leftBoundary - ctlBtnSize - rowGap
        configRect = RectF(cfgLeft, ctlY, cfgLeft + ctlBtnSize, ctlY + ctlH)
        leftBoundary = cfgLeft
    }

    // 4. Reorder buttons [◀] [▶]
    var nextRect: RectF? = null
    if (hasNext) {
        val nextLeft = leftBoundary - ctlBtnSize - rowGap
        nextRect = RectF(nextLeft, ctlY, nextLeft + ctlBtnSize, ctlY + ctlH)
        leftBoundary = nextLeft
    }

    var prevRect: RectF? = null
    if (hasPrev) {
        val prevLeft = leftBoundary - ctlBtnSize - rowGap
        prevRect = RectF(prevLeft, ctlY, prevLeft + ctlBtnSize, ctlY + ctlH)
        leftBoundary = prevLeft
    }

    val tagRightLimit = (leftBoundary - edgePad).coerceAtLeast(b.left + edgePad)
    val tagRect = RectF(b.left + edgePad, ctlY, tagRightLimit, ctlY + ctlH)

    return HudCardControlGeometry(
        isCompact = isCompact,
        tagRect = tagRect,
        ejectRect = ejectRect,
        tuneRect = tuneRect,
        configRect = configRect,
        nextRect = nextRect,
        prevRect = prevRect
    )
}

internal fun LightspeedCruiseOverlay.drawHudEditModeOverlay(
    canvas: Canvas,
    items: List<CategoryHudItem>,
    density: Float,
    accent: Int
) {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val isLandscape = width > height
    val isTablet = (minOf(screenW, height.toFloat()) / dp) >= 600f
    val marginX = if (isTablet) 28f * dp else if (isLandscape) 20f * dp else 16f * dp
    val toolbarTop = getSafeHudTopOffset()
    val toolbarH = 34f * dp
    val isFarSplit = isFarHalfSplitMode()
    val tStartX = if (isFarSplit) {
        if (isOpenedFromLeftFlank) (screenW * 0.5f) + marginX else marginX
    } else marginX
    val tEndX = if (isFarSplit) {
        if (isOpenedFromLeftFlank) screenW - marginX else (screenW * 0.5f) - marginX
    } else screenW - marginX
    val toolbarRect = RectF(tStartX, toolbarTop, tEndX, toolbarTop + toolbarH)

    val cornerRadius = 8f * dp

    // 1. Top HUD Edit Mode Toolbar (no global Tune button)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(220, 12, 16, 26)
    canvas.drawRoundRect(toolbarRect, cornerRadius, cornerRadius, highlightPaint)

    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1f * dp
    highlightPaint.color = Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(toolbarRect, cornerRadius, cornerRadius, highlightPaint)

    val isCompactPhone = !isTablet && !isLandscape && (screenW / dp < 420f)

    val starCx = toolbarRect.left + 13f * dp
    LightspeedHudVectorIcons.drawVectorDiamondStar(canvas, starCx, toolbarRect.centerY(), 4.5f * dp, accent)
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = overlayTypeface(isBold = true, fallback = Typeface.MONOSPACE)
    textPaint.textSize = (if (isCompactPhone) 8.8f * dp else 10f * dp) * overlayTextScale()
    textPaint.color = Color.WHITE
    textPaint.alpha = 240
    val fm = textPaint.fontMetrics
    val textY = toolbarRect.centerY() - ((fm.descent + fm.ascent) / 2f)
    canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_hud_edit_mode).ifBlank { "HUD EDIT MODE" }, toolbarRect.left + 21f * dp, textY, textPaint)

    // Right Action Buttons: [STYLE], [+ ADD], and [DONE]
    val btnH = 26f * dp
    val btnY = toolbarRect.centerY() - (btnH / 2f)

    val doneW = if (isCompactPhone) 48f * dp else 56f * dp
    val doneLeft = toolbarRect.right - doneW - 4f * dp
    doneBtnRect.set(doneLeft, btnY, doneLeft + doneW, btnY + btnH)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(210, Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(doneBtnRect, 5f * dp, 5f * dp, highlightPaint)

    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = (if (isCompactPhone) 8.6f * dp else 9.5f * dp) * overlayTextScale()
    textPaint.color = Color.BLACK
    textPaint.alpha = 255
    canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_done).ifBlank { "DONE" }, doneBtnRect.centerX(), doneBtnRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

    val addW = if (isCompactPhone) 54f * dp else 74f * dp
    val addLeft = doneLeft - addW - 4f * dp
    addBtnRect.set(addLeft, btnY, addLeft + addW, btnY + btnH)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(60, 255, 255, 255)
    canvas.drawRoundRect(addBtnRect, 5f * dp, 5f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1f * dp
    highlightPaint.color = Color.argb(120, 255, 255, 255)
    canvas.drawRoundRect(addBtnRect, 5f * dp, 5f * dp, highlightPaint)

    textPaint.color = Color.WHITE
    canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_add).ifBlank { "+ ADD" }, addBtnRect.centerX(), addBtnRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

    val styleW = if (isCompactPhone) 48f * dp else 60f * dp
    val styleLeft = addLeft - styleW - 4f * dp
    styleBtnRect.set(styleLeft, btnY, styleLeft + styleW, btnY + btnH)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = if (isHudStyleModalOpen) {
        Color.argb(200, Color.red(accent), Color.green(accent), Color.blue(accent))
    } else {
        Color.argb(48, Color.red(accent), Color.green(accent), Color.blue(accent))
    }
    canvas.drawRoundRect(styleBtnRect, 5f * dp, 5f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1f * dp
    highlightPaint.color = Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(styleBtnRect, 5f * dp, 5f * dp, highlightPaint)

    textPaint.color = if (isHudStyleModalOpen) Color.BLACK else Color.WHITE
    canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_btn_style).ifBlank { "STYLE" }, styleBtnRect.centerX(), styleBtnRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

    // 2. Empty state card if no widgets exist
    if (items.isEmpty()) {
        val emptyRect = RectF(tStartX, toolbarRect.bottom + 12f * dp, tEndX, toolbarRect.bottom + 90f * dp)
        hudEmptyCardRect.set(emptyRect)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(160, 14, 18, 28)
        canvas.drawRoundRect(emptyRect, 10f * dp, 10f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 1f * dp
        highlightPaint.color = Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawRoundRect(emptyRect, 10f * dp, 10f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 11.5f * dp * overlayTextScale()
        textPaint.color = Color.WHITE
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_no_widgets).ifBlank { "[ NO HUD WIDGETS CONFIGURED ]" }, emptyRect.centerX(), emptyRect.centerY() - 6f * dp, textPaint)
        textPaint.typeface = overlayTypeface(isBold = false)
        textPaint.textSize = 9.5f * dp * overlayTextScale()
        textPaint.color = accent
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.ed_tap_add_widgets).ifBlank { "Tap here or '+ ADD' above to mount Widgets" }, emptyRect.centerX(), emptyRect.centerY() + 12f * dp, textPaint)
    } else {
        hudEmptyCardRect.set(0f, 0f, 0f, 0f)

        // 3. In-place header controls over each widget card (no W-/W+/H-/H+ bars)
        val scrollTop = toolbarTop + toolbarH + 2f * dp
        val rawScrollBottom = height.toFloat() * 0.96f
        val scrollBottom = if (shouldShowCategoryCruiseRotatingTip()) {
            minOf(rawScrollBottom, getCategoryCruiseTipReserveTopY() - 4f * dp)
        } else {
            rawScrollBottom
        }
        val editLayerCount = canvas.saveLayer(tStartX, scrollTop, tEndX, scrollBottom, null)
        canvas.clipRect(tStartX, scrollTop, tEndX, scrollBottom)
        canvas.save()
        canvas.translate(0f, -hudScrollOffset)
        for ((index, item) in items.withIndex()) {
            val b = item.bounds
            if (b.width() < 10f || b.height() < 10f) continue

            val hasConfig = hasWidgetConfigureActivity(context, item)
            val geom = computeHudCardControls(b, dp, index, items.size, hasConfig)
            val isBeingTuned = isHudTuneModalOpen && hudTuneTargetItem?.id == item.id

            // Semi-transparent edit shield over card
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(if (isBeingTuned) 35 else 65, 0, 0, 0)
            canvas.drawRoundRect(b, 12f * density, 12f * density, highlightPaint)

            // Highlight edit frame
            highlightPaint.style = Paint.Style.STROKE
            highlightPaint.strokeWidth = if (isBeingTuned) 2.2f * dp else 1.5f * dp
            highlightPaint.color = Color.argb(if (isBeingTuned) 245 else 180, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawRoundRect(b, 12f * density, 12f * density, highlightPaint)

            // Tag badge (omitted for bound 3rd party app widgets to keep widget face clean)
            val isBoundAppWidget = (item.type == LightspeedCruiseHudPods.MODE_ANDROID_WIDGET && item.widgetId > 0)
            if (!isBoundAppWidget && geom.tagRect.width() > 16f * dp && geom.tagRect.height() > 10f * dp) {
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(210, 16, 20, 30)
                canvas.drawRoundRect(geom.tagRect, 4f * dp, 4f * dp, highlightPaint)

                val typeLabel = hudWidgetDisplayName(item.type, short = geom.isCompact && geom.tagRect.width() < 110f * dp)
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = overlayTypeface(isBold = true, fallback = Typeface.MONOSPACE)
                textPaint.textSize = (8.5f * dp * overlayTextScale()).coerceAtMost(geom.tagRect.height() * 0.45f)
                textPaint.color = accent
                textPaint.alpha = 240
                canvas.drawText(typeLabel, geom.tagRect.left + 5f * dp, geom.tagRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
            }

            // Eject / Remove Button (red)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(210, 220, 40, 60)
            canvas.drawRoundRect(geom.ejectRect, 4f * dp, 4f * dp, highlightPaint)
            LightspeedHudVectorIcons.drawVectorClose(
                canvas = canvas,
                cx = geom.ejectRect.centerX(),
                cy = geom.ejectRect.centerY(),
                r = (4.2f * dp).coerceAtMost(geom.ejectRect.height() * 0.24f),
                color = Color.WHITE,
                strokeW = 1.6f * dp
            )

            // Tune / Sliders Button
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = if (isBeingTuned) accent else Color.argb(175, 40, 50, 70)
            canvas.drawRoundRect(geom.tuneRect, 4f * dp, 4f * dp, highlightPaint)
            drawSlidersGlyph(canvas, geom.tuneRect, dp, if (isBeingTuned) Color.BLACK else accent)

            // Native Configure Button (Pencil) for 3rd-party widgets with configure != null
            geom.configRect?.let { cr ->
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(175, 40, 50, 70)
                canvas.drawRoundRect(cr, 4f * dp, 4f * dp, highlightPaint)
                drawPencilGlyph(canvas, cr, dp, accent)
            }

            // Move Next
            geom.nextRect?.let { nr ->
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(160, 40, 50, 70)
                canvas.drawRoundRect(nr, 4f * dp, 4f * dp, highlightPaint)
                LightspeedHudVectorIcons.drawVectorArrow(
                    canvas = canvas,
                    cx = nr.centerX(),
                    cy = nr.centerY(),
                    r = (4.0f * dp).coerceAtMost(nr.height() * 0.24f),
                    direction = 2,
                    color = Color.WHITE,
                    strokeW = 1.4f * dp,
                    filledTriangle = true
                )
            }

            // Move Prev
            geom.prevRect?.let { pr ->
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(160, 40, 50, 70)
                canvas.drawRoundRect(pr, 4f * dp, 4f * dp, highlightPaint)
                LightspeedHudVectorIcons.drawVectorArrow(
                    canvas = canvas,
                    cx = pr.centerX(),
                    cy = pr.centerY(),
                    r = (4.0f * dp).coerceAtMost(pr.height() * 0.24f),
                    direction = 3,
                    color = Color.WHITE,
                    strokeW = 1.4f * dp,
                    filledTriangle = true
                )
            }
        }
        canvas.restore()
        LightspeedHudVectorIcons.applyScrollEdgeFeathering(
            canvas = canvas,
            left = tStartX,
            top = scrollTop,
            right = tEndX,
            bottom = scrollBottom,
            scrollOffset = hudScrollOffset,
            maxScroll = hudMaxScroll,
            featherTopPx = 18f * dp,
            featherBottomPx = 24f * dp,
            density = dp,
            seed = 8606
        )
        canvas.restoreToCount(editLayerCount)
    }

    // 4. Modal dialog if [+ ADD] was tapped
    if (isHudAddWidgetMenuOpen) {
        drawHudAddWidgetModal(canvas, density, accent)
    }

    // 4b. Global HUD Style modal (Widget Corner Roundness)
    if (isHudStyleModalOpen) {
        drawHudStyleModal(canvas)
    }

    // 5. Non-occluding Per-Widget Tune Panel
    if (isHudTuneModalOpen && hudTuneTargetItem != null) {
        drawHudTuneModal(canvas, density, accent)
    }

    // 6. Safety Delete Confirmation Popup
    if (pendingDeleteHudItem != null) {
        drawHudDeleteConfirmModal(canvas, accent)
    }
}

internal fun hudWidgetDisplayName(type: String, short: Boolean = false): String {
    return if (short) {
        when (type) {
            LightspeedCruiseHudPods.MODE_LS_SCREEN_TIME -> com.sbf.lightspeed.system.lsString(R.string.hud_short_time).ifBlank { "TIME" }
            LightspeedCruiseHudPods.MODE_LS_BATTERY_SYSTEM -> com.sbf.lightspeed.system.lsString(R.string.hud_short_battery).ifBlank { "BATTERY" }
            LightspeedCruiseHudPods.MODE_APP_AND_CAT,
            LightspeedCruiseHudPods.MODE_APP_ONLY,
            LightspeedCruiseHudPods.MODE_LS_PRIVACY -> com.sbf.lightspeed.system.lsString(R.string.hud_short_inspect).ifBlank { "INSPECT" }
            LightspeedCruiseHudPods.MODE_ANDROID_WIDGET -> com.sbf.lightspeed.system.lsString(R.string.hud_short_widget).ifBlank { "WIDGET" }
            else -> "HUD"
        }
    } else {
        when (type) {
            LightspeedCruiseHudPods.MODE_LS_SCREEN_TIME -> com.sbf.lightspeed.system.lsString(R.string.hud_screen_time).ifBlank { "SCREEN TIME" }
            LightspeedCruiseHudPods.MODE_LS_BATTERY_SYSTEM -> com.sbf.lightspeed.system.lsString(R.string.hud_battery_sys).ifBlank { "BATTERY & SYS" }
            LightspeedCruiseHudPods.MODE_APP_AND_CAT,
            LightspeedCruiseHudPods.MODE_APP_ONLY,
            LightspeedCruiseHudPods.MODE_LS_PRIVACY -> com.sbf.lightspeed.system.lsString(R.string.hud_focus_inspector).ifBlank { "FOCUS INSPECTOR" }
            LightspeedCruiseHudPods.MODE_ANDROID_WIDGET -> com.sbf.lightspeed.system.lsString(R.string.hud_app_widget).ifBlank { "APP WIDGET" }
            else -> type.uppercase()
        }
    }
}

internal fun LightspeedCruiseOverlay.handleHudEditModeTap(x: Float, y: Float): Boolean {
    val dp = resources.displayMetrics.density
    val cat = cachedCategories.getOrNull(activeCatIndex) ?: return false
    val catId = cat.id
    val isLandscape = width > height

    // 0. Delete Confirmation modal takes highest priority
    val pendingDel = pendingDeleteHudItem
    if (pendingDel != null) {
        if (hudDeleteConfirmBtnRect.contains(x, y)) {
            triggerHardwareHaptic(35, 160)
            activeCategoryHudItems.removeAll { it.id == pendingDel.id }
            CategoryHudManager.saveHudItems(context, catId, activeCategoryHudItems)
            if (hudTuneTargetItem?.id == pendingDel.id) {
                closeHudTuneModal()
            }
            pendingDeleteHudItem = null
            refreshHudAndAppGridLayout()
            return true
        }
        if (hudDeleteCancelBtnRect.contains(x, y) || !hudDeleteModalRect.contains(x, y)) {
            triggerHardwareHaptic(15, 60)
            pendingDeleteHudItem = null
            invalidate()
            return true
        }
        return true
    }

    // 1. If Add Widget modal is open
    if (isHudAddWidgetMenuOpen) {
        if (!hudAddModalRect.contains(x, y)) {
            isHudAddWidgetMenuOpen = false
            triggerHardwareHaptic(15, 60)
            invalidate()
            return true
        }

        for ((type, rect) in hudAddModalOptionRects) {
            val hitRow = RectF(rect).apply { inset(0f, -4f * dp) }
            if (hitRow.contains(x, y)) {
                triggerHardwareHaptic(20, 100)
                isHudAddWidgetMenuOpen = false
                if (type == "cancel") {
                    invalidate()
                    return true
                }
                if (type == LightspeedCruiseHudPods.MODE_ANDROID_WIDGET) {
                    openCategoryWidgetPickerDialog(catId, cat.label, -1)
                } else {
                    CategoryHudManager.addHudItem(context, catId, type, isLandscape = isLandscape)
                    refreshHudAndAppGridLayout()
                }
                return true
            }
        }
        return true
    }

    // 1b. If Global HUD Style modal is open
    if (isHudStyleModalOpen) {
        return handleHudStyleModalTap(x, y)
    }

    // 2. Done button
    val hitDone = RectF(doneBtnRect).apply { inset(-6f * dp, -12f * dp) }
    if (hitDone.contains(x, y)) {
        triggerHardwareHaptic(20, 90)
        isHudEditMode = false
        closeHudStyleModal()
        closeHudTuneModal()
        refreshHudAndAppGridLayout()
        return true
    }

    // 3. Add Widget button
    val hitAdd = RectF(addBtnRect).apply { inset(-4f * dp, -12f * dp) }
    if (hitAdd.contains(x, y)) {
        triggerHardwareHaptic(20, 90)
        closeHudStyleModal()
        closeHudTuneModal()
        isHudAddWidgetMenuOpen = true
        invalidate()
        return true
    }

    // 3a. Global HUD Style button (Widget Corner Roundness)
    val hitStyle = RectF(styleBtnRect).apply { inset(-6f * dp, -12f * dp) }
    if (hitStyle.contains(x, y)) {
        triggerHardwareHaptic(20, 90)
        closeHudTuneModal()
        isHudAddWidgetMenuOpen = false
        isHudStyleModalOpen = !isHudStyleModalOpen
        invalidate()
        return true
    }

    // 3b. Empty state card tap -> opens Add Widget modal
    if (activeCategoryHudItems.isEmpty() && hudEmptyCardRect.contains(x, y)) {
        triggerHardwareHaptic(20, 90)
        isHudAddWidgetMenuOpen = true
        invalidate()
        return true
    }

    // 4. Per-widget in-place header controls
    computeHudSlotBounds()
    val items = activeCategoryHudItems
    val editClipTop = getSafeHudTopOffset() + 34f * dp
    val editClipBottom = height.toFloat() * 0.96f
    val cardY = y + hudScrollOffset
    if (y in editClipTop..editClipBottom) for (i in items.indices) {
        val item = items[i]
        val b = item.bounds
        if (b.width() < 10f || b.height() < 10f) continue

        val hasConfig = hasWidgetConfigureActivity(context, item)
        val geom = computeHudCardControls(b, dp, i, items.size, hasConfig)

        // Eject / Remove [✕] -> show red Delete confirmation popup
        val ejectHit = RectF(geom.ejectRect).apply { inset(-3f * dp, -3f * dp) }
        if (ejectHit.contains(x, cardY)) {
            triggerHardwareHaptic(25, 110)
            pendingDeleteHudItem = item
            invalidate()
            return true
        }

        // Tune / Sliders -> open non-occluding per-widget Tune panel
        val tuneHit = RectF(geom.tuneRect).apply { inset(-5f * dp, -5f * dp) }
        if (tuneHit.contains(x, cardY)) {
            triggerHardwareHaptic(20, 90)
            openHudTuneModal(item)
            return true
        }

        // Native Widget Configure (Pencil)
        geom.configRect?.let { cr ->
            val cfgHit = RectF(cr).apply { inset(-3f * dp, -3f * dp) }
            if (cfgHit.contains(x, cardY)) {
                triggerHardwareHaptic(20, 90)
                openExistingWidgetConfigureActivity(item.widgetId, catId)
                return true
            }
        }

        // Move Next [▶]
        geom.nextRect?.let { nr ->
            val nextHit = RectF(nr).apply { inset(-3f * dp, -3f * dp) }
            if (nextHit.contains(x, cardY)) {
                triggerHardwareHaptic(20, 80)
                moveCategoryHudItemStep(catId, item.id, +1)
                return true
            }
        }

        // Move Prev [◀]
        geom.prevRect?.let { pr ->
            val prevHit = RectF(pr).apply { inset(-3f * dp, -3f * dp) }
            if (prevHit.contains(x, cardY)) {
                triggerHardwareHaptic(20, 80)
                moveCategoryHudItemStep(catId, item.id, -1)
                return true
            }
        }
    }

    // Tapping outside the HUD strip down into the app grid exits HUD edit mode smoothly
    if (y >= getCategoryGridTop(catId)) {
        triggerHardwareHaptic(15, 60)
        isHudEditMode = false
        closeHudStyleModal()
        closeHudTuneModal()
        refreshHudAndAppGridLayout()
        return true
    }

    return true
}
