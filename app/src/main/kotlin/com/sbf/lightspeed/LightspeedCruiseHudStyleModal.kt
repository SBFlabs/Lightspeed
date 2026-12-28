package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString

internal var isHudStyleModalOpen: Boolean = false
private val hudStyleModalRect = RectF()
private val hudStyleOptionRects = mutableListOf<Pair<Int, RectF>>()
private val hudStyleDoneBtnRect = RectF()

internal fun closeHudStyleModal() {
    isHudStyleModalOpen = false
    hudStyleModalRect.setEmpty()
    hudStyleOptionRects.clear()
    hudStyleDoneBtnRect.setEmpty()
}

internal fun LightspeedCruiseOverlay.drawHudStyleModal(canvas: Canvas) {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()
    val colors = resolveTuneThemeColors(dp)
    val themeAccent = colors.accentColor

    // Scrim
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(145, 0, 0, 0)
    canvas.drawRect(0f, 0f, screenW, screenH, highlightPaint)

    val modalW = (300f * dp).coerceAtMost(screenW - 28f * dp)
    val modalH = 166f * dp
    val isFarSplit = isFarHalfSplitMode()
    val halfCenter = if (isFarSplit) {
        if (isOpenedFromLeftFlank) screenW * 0.75f else screenW * 0.25f
    } else {
        screenW / 2f
    }
    val left = (halfCenter - (modalW / 2f)).coerceIn(8f * dp, screenW - modalW - 8f * dp)
    val top = (screenH - modalH) / 2f
    hudStyleModalRect.set(left, top, left + modalW, top + modalH)

    drawDeckThemedFlyoutSurface(canvas, hudStyleModalRect, colors.snapshot, colors.cornerRadiusPx, dp, highlightPaint)

    val modalTitle = lsString(R.string.ed_tab_hud_style).ifBlank { "HUD Style" }.uppercase()
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = overlayTypeface(isBold = true, fallback = Typeface.MONOSPACE)
    textPaint.textSize = 11.2f * dp * overlayTextScale()
    textPaint.color = colors.textPrimary
    val titleHalfW = textPaint.measureText(modalTitle) * 0.5f
    LightspeedHudVectorIcons.drawVectorDiamondStar(canvas, hudStyleModalRect.centerX() - titleHalfW - 10f * dp, top + 24f * dp, 4f * dp, themeAccent)
    canvas.drawText(modalTitle, hudStyleModalRect.centerX(), top + 28f * dp, textPaint)
    LightspeedHudVectorIcons.drawVectorDiamondStar(canvas, hudStyleModalRect.centerX() + titleHalfW + 10f * dp, top + 24f * dp, 4f * dp, themeAccent)

    // Section title: WIDGET CORNER ROUNDNESS
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = 9.5f * dp * overlayTextScale()
    textPaint.color = colors.textMuted
    canvas.drawText(
        lsString(R.string.ed_lbl_corner_round).ifBlank { "WIDGET CORNER ROUNDNESS" },
        left + 14f * dp,
        top + 54f * dp,
        textPaint
    )

    val options = categoryHudRadiusOptions()
    val currentRadius = context.defaultPrefs().getInt(
        LightspeedPreferences.KEY_CATEGORY_HUD_CORNER_RADIUS_DP,
        LightspeedPreferences.DEFAULT_CATEGORY_HUD_CORNER_RADIUS_DP
    )

    val padX = 14f * dp
    val gap = 6f * dp
    val pillW = (modalW - padX * 2f - gap * (options.size - 1)) / options.size.coerceAtLeast(1)
    val pillTop = top + 64f * dp
    val pillH = 34f * dp

    hudStyleOptionRects.clear()
    for ((index, option) in options.withIndex()) {
        val (radiusDp, label) = option
        val pLeft = left + padX + index * (pillW + gap)
        val rect = RectF(pLeft, pillTop, pLeft + pillW, pillTop + pillH)
        hudStyleOptionRects.add(radiusDp to rect)

        val isSelected = radiusDp == currentRadius
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSelected) themeAccent else colors.pillBg
        canvas.drawRoundRect(rect, 7f * dp, 7f * dp, highlightPaint)

        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 1f * dp
        highlightPaint.color = if (isSelected) themeAccent else colors.pillBorder
        canvas.drawRoundRect(rect, 7f * dp, 7f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = overlayTypeface(isBold = isSelected)
        textPaint.textSize = 9.2f * dp * overlayTextScale()
        while (textPaint.measureText(label) > rect.width() - 6f * dp && textPaint.textSize > 6.5f * dp) {
            textPaint.textSize -= 0.4f * dp
        }
        textPaint.color = if (isSelected) colors.onAccentColor else colors.textPrimary
        val fm = textPaint.fontMetrics
        canvas.drawText(label, rect.centerX(), rect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
    }

    // Done button
    val btnH = 36f * dp
    val btnTop = hudStyleModalRect.bottom - btnH - 14f * dp
    hudStyleDoneBtnRect.set(left + padX, btnTop, left + modalW - padX, btnTop + btnH)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = themeAccent
    canvas.drawRoundRect(hudStyleDoneBtnRect, 7f * dp, 7f * dp, highlightPaint)

    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = 10.5f * dp * overlayTextScale()
    textPaint.color = colors.onAccentColor
    val dfm = textPaint.fontMetrics
    canvas.drawText(
        lsString(R.string.ed_done).ifBlank { "DONE" },
        hudStyleDoneBtnRect.centerX(),
        hudStyleDoneBtnRect.centerY() - ((dfm.descent + dfm.ascent) / 2f),
        textPaint
    )
}

internal fun LightspeedCruiseOverlay.handleHudStyleModalTap(x: Float, y: Float): Boolean {
    if (!isHudStyleModalOpen) return false
    val dp = resources.displayMetrics.density

    if (!hudStyleModalRect.contains(x, y) || hudStyleDoneBtnRect.contains(x, y)) {
        triggerHardwareHaptic(18, 80)
        closeHudStyleModal()
        invalidate()
        return true
    }

    for ((radiusDp, rect) in hudStyleOptionRects) {
        val hit = RectF(rect).apply { inset(-2f * dp, -4f * dp) }
        if (hit.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            context.defaultPrefs().edit()
                .putInt(LightspeedPreferences.KEY_CATEGORY_HUD_CORNER_RADIUS_DP, radiusDp)
                .apply()
            updateCategoryAppWidgetView()
            invalidate()
            return true
        }
    }
    return true
}
