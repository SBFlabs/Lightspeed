package com.sbf.lightspeed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.widget.Toast
import com.sbf.lightspeed.system.AlertsHistoryStore
import com.sbf.lightspeed.system.LightspeedNotificationListener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max

private val WINDOW_OPTIONS = listOf(
    "24H" to 24L * 3_600_000L,
    "2D" to 2L * 24L * 3_600_000L,
    "7D" to 7L * 24L * 3_600_000L,
    "30D" to 30L * 24L * 3_600_000L,
    "1Y" to 365L * 24L * 3_600_000L
)

private val timeFmt = SimpleDateFormat("MM/dd HH:mm", Locale.US)
private val hourFmt = SimpleDateFormat("HH:mm", Locale.US)
private val dayKeyFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

internal fun LightspeedCruiseOverlay.openAlertsHistoryModal(preselectPkg: String? = null) {
    LightspeedNotificationListener.ensureAlertsLoaded(context)
    isAlertsHistoryModalOpen = true
    alertsHistorySelectedPkg = preselectPkg
    alertsHistoryScrollOffset = 0f
    alertsHistoryDraggingRail = false
    alertsHistoryExpandedEntry = null
    alertsHistoryDetailScrollOffset = 0f
    invalidate()
}

internal fun LightspeedCruiseOverlay.closeAlertsHistoryModal() {
    isAlertsHistoryModalOpen = false
    alertsHistoryDraggingRail = false
    alertsHistoryExpandedEntry = null
    alertsHistoryDetailScrollOffset = 0f
    restorePinnedCategoryGridAfterModalClose()
    invalidate()
}

internal fun LightspeedCruiseOverlay.drawAlertsHistoryModal(
    canvas: Canvas,
    density: Float,
    accent: Int
) {
    val dp = resources.displayMetrics.density
    val screenW = width.toFloat()
    val screenH = height.toFloat()

    // Scrim
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(175, 0, 0, 0)
    canvas.drawRect(0f, 0f, screenW, screenH, highlightPaint)

    val modalW = (screenW - 24f * dp).coerceAtMost(420f * dp)
    val modalH = (screenH * 0.78f).coerceAtMost(screenH - 48f * dp)
    val left = (screenW - modalW) * 0.5f
    val top = (screenH - modalH) * 0.5f
    alertsHistoryModalRect.set(left, top, left + modalW, top + modalH)

    // Modal surface
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(246, 11, 15, 24)
    canvas.drawRoundRect(alertsHistoryModalRect, 14f * dp, 14f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1.4f * dp
    highlightPaint.color = Color.argb(180, Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(alertsHistoryModalRect, 14f * dp, 14f * dp, highlightPaint)

    val padX = 12f * dp
    val headerCenterY = top + 20f * dp

    // Header + Bell Vector Icon + Close [X]
    LightspeedHudVectorIcons.drawVectorBell(canvas, left + padX + 7f * dp, headerCenterY, 6.5f * dp, accent, 1.4f * dp)
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 11f * dp
    textPaint.color = Color.WHITE
    val titleFm = textPaint.fontMetrics
    canvas.drawText(
        "ALERTS & TOAST HISTORY",
        left + padX + 19f * dp,
        headerCenterY - ((titleFm.descent + titleFm.ascent) / 2f),
        textPaint
    )

    val closeSize = 22f * dp
    alertsHistoryCloseRect.set(
        alertsHistoryModalRect.right - closeSize - 10f * dp,
        headerCenterY - closeSize * 0.5f,
        alertsHistoryModalRect.right - 10f * dp,
        headerCenterY + closeSize * 0.5f
    )
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(120, 40, 50, 70)
    canvas.drawRoundRect(alertsHistoryCloseRect, 5f * dp, 5f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.textSize = 10.5f * dp
    textPaint.color = Color.WHITE
    val closeFm = textPaint.fontMetrics
    canvas.drawText("X", alertsHistoryCloseRect.centerX(), alertsHistoryCloseRect.centerY() - ((closeFm.descent + closeFm.ascent) / 2f), textPaint)

    // Time-Window Pills: 24H, 2D, 7D, 30D, 1Y
    alertsHistoryWindowPillRects.clear()
    val winTop = top + 38f * dp
    val winH = 21f * dp
    val winGap = 5f * dp
    val winW = (modalW - padX * 2f - winGap * (WINDOW_OPTIONS.size - 1)) / WINDOW_OPTIONS.size
    for ((idx, opt) in WINDOW_OPTIONS.withIndex()) {
        val (key, _) = opt
        val isSel = (alertsHistoryWindowKey == key)
        val pLeft = left + padX + idx * (winW + winGap)
        val pRect = RectF(pLeft, winTop, pLeft + winW, winTop + winH)
        alertsHistoryWindowPillRects[key] = pRect

        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSel) Color.argb(190, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(38, 255, 255, 255)
        canvas.drawRoundRect(pRect, 5f * dp, 5f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.9f * dp
        highlightPaint.color = if (isSel) accent else Color.argb(65, 255, 255, 255)
        canvas.drawRoundRect(pRect, 5f * dp, 5f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 8.4f * dp
        textPaint.color = if (isSel) Color.BLACK else Color.WHITE
        val winFm = textPaint.fontMetrics
        canvas.drawText(key, pRect.centerX(), pRect.centerY() - ((winFm.descent + winFm.ascent) / 2f), textPaint)
    }

    // Query window alerts (already squashed, plus defensive squash)
    val windowMs = WINDOW_OPTIONS.firstOrNull { it.first == alertsHistoryWindowKey }?.second ?: (24L * 3_600_000L)
    val windowAlerts = LightspeedNotificationListener.getAlertsInWindow(context, windowMs)

    val notifColor = Color.rgb(34, 211, 238) // Cyan for Notifications
    val toastColor = Color.rgb(245, 158, 11) // Amber/Gold for Toasts

    // Top row of App Icons with dual top (Cyan Notif) + bottom (Amber Toast) count badges
    alertsHistoryAppPillRects.clear()
    val appRowTop = winTop + winH + 11f * dp
    val appSlotSize = 32f * dp
    val appGap = 8f * dp
    val pkgCounts = windowAlerts.groupingBy { it.packageName }
        .fold(0) { acc, entry -> acc + entry.count }
        .entries.sortedByDescending { it.value }.take(8)
    var appX = left + padX
    for ((pkg, _) in pkgCounts) {
        if (appX + appSlotSize + 4f * dp > alertsHistoryModalRect.right - padX) break
        val aRect = RectF(appX, appRowTop, appX + appSlotSize, appRowTop + appSlotSize)
        alertsHistoryAppPillRects[pkg] = aRect
        val isSelPkg = (alertsHistorySelectedPkg == pkg)

        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSelPkg) Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(28, 255, 255, 255)
        canvas.drawRoundRect(aRect, 8f * dp, 8f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = if (isSelPkg) 1.5f * dp else 0.8f * dp
        highlightPaint.color = if (isSelPkg) accent else Color.argb(55, 255, 255, 255)
        canvas.drawRoundRect(aRect, 8f * dp, 8f * dp, highlightPaint)

        val icon = applicationIconCache[pkg] ?: try {
            context.packageManager.getApplicationIcon(pkg).also { applicationIconCache[pkg] = it }
        } catch (_: Exception) {
            null
        }
        if (icon != null) {
            val ins = (5f * dp).toInt()
            icon.setBounds((aRect.left + ins).toInt(), (aRect.top + ins).toInt(), (aRect.right - ins).toInt(), (aRect.bottom - ins).toInt())
            icon.draw(canvas)
        } else {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 11f * dp
            textPaint.color = Color.WHITE
            val letterFm = textPaint.fontMetrics
            canvas.drawText(pkg.substringAfterLast('.').take(1).uppercase(), aRect.centerX(), aRect.centerY() - ((letterFm.descent + letterFm.ascent) / 2f), textPaint)
        }

        val notifCount = windowAlerts.filter { it.packageName == pkg && it.kind == "NOTIF" }.sumOf { it.count }
        val toastCount = windowAlerts.filter { it.packageName == pkg && it.kind == "TOAST" }.sumOf { it.count }
        val badgeH = 11.5f * dp

        // Top badge (Cyan): Notifications
        if (notifCount > 0) {
            val nStr = if (notifCount > 99) "99+" else notifCount.toString()
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 6.8f * dp
            val nW = max(13f * dp, textPaint.measureText(nStr) + 6f * dp)
            val nRight = (aRect.right + 3f * dp).coerceAtMost(alertsHistoryModalRect.right - 4f * dp)
            val nRect = RectF(nRight - nW, aRect.top - 4f * dp, nRight, aRect.top - 4f * dp + badgeH)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = notifColor
            canvas.drawRoundRect(nRect, 5.5f * dp, 5.5f * dp, highlightPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = Color.BLACK
            val nFm = textPaint.fontMetrics
            canvas.drawText(nStr, nRect.centerX(), nRect.centerY() - ((nFm.descent + nFm.ascent) / 2f), textPaint)
        }

        // Bottom badge (Amber): Toasts
        if (toastCount > 0) {
            val tStr = if (toastCount > 99) "99+" else toastCount.toString()
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 6.8f * dp
            val tW = max(13f * dp, textPaint.measureText(tStr) + 6f * dp)
            val tRight = (aRect.right + 3f * dp).coerceAtMost(alertsHistoryModalRect.right - 4f * dp)
            val tRect = RectF(tRight - tW, aRect.bottom - badgeH + 4f * dp, tRight, aRect.bottom + 4f * dp)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = toastColor
            canvas.drawRoundRect(tRect, 5.5f * dp, 5.5f * dp, highlightPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = Color.BLACK
            val tFm = textPaint.fontMetrics
            canvas.drawText(tStr, tRect.centerX(), tRect.centerY() - ((tFm.descent + tFm.ascent) / 2f), textPaint)
        }

        appX += appSlotSize + appGap
    }

    val filtered = if (alertsHistorySelectedPkg != null) {
        windowAlerts.filter { it.packageName == alertsHistorySelectedPkg }
    } else {
        windowAlerts
    }
    val notifs = filtered.filter { it.kind == "NOTIF" }
    val toasts = filtered.filter { it.kind == "TOAST" }

    // Dual-Column Headers: NOTIFICATIONS (left, Cyan) | TOASTS (right, Amber)
    val railW = 14f * dp
    val listLeft = left + padX
    val listRight = alertsHistoryModalRect.right - padX - railW - 4f * dp
    val colGap = 8f * dp
    val colW = (listRight - listLeft - colGap) * 0.5f
    val col1Left = listLeft
    val col2Left = listLeft + colW + colGap
    val colHdrY = appRowTop + (if (pkgCounts.isNotEmpty()) appSlotSize + 17f * dp else 8f * dp)

    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 8.4f * dp
    textPaint.color = notifColor
    canvas.drawText("NOTIFICATIONS (${notifs.size})", col1Left, colHdrY, textPaint)
    textPaint.color = toastColor
    canvas.drawText("TOASTS (${toasts.size})", col2Left, colHdrY, textPaint)

    val listTop = colHdrY + 6f * dp
    val listBottom = alertsHistoryModalRect.bottom - 12f * dp
    val listH = (listBottom - listTop).coerceAtLeast(40f * dp)

    val rowH = 42f * dp
    val maxRows = max(notifs.size, toasts.size)
    val totalContentH = maxRows * rowH
    alertsHistoryMaxScroll = max(0f, totalContentH - listH)
    alertsHistoryScrollOffset = alertsHistoryScrollOffset.coerceIn(0f, alertsHistoryMaxScroll)

    // Fast-Scroller Rail on right edge
    alertsHistoryFastRailRect.set(listRight + 4f * dp, listTop, alertsHistoryModalRect.right - padX, listBottom)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(35, 255, 255, 255)
    canvas.drawRoundRect(alertsHistoryFastRailRect, 4f * dp, 4f * dp, highlightPaint)
    if (alertsHistoryMaxScroll > 0f) {
        val thumbH = (listH * (listH / totalContentH)).coerceIn(22f * dp, listH * 0.6f)
        val thumbFrac = (alertsHistoryScrollOffset / alertsHistoryMaxScroll).coerceIn(0f, 1f)
        val thumbTop = listTop + thumbFrac * (listH - thumbH)
        val thumbRect = RectF(alertsHistoryFastRailRect.left + 1.5f * dp, thumbTop, alertsHistoryFastRailRect.right - 1.5f * dp, thumbTop + thumbH)
        highlightPaint.color = accent
        canvas.drawRoundRect(thumbRect, 3f * dp, 3f * dp, highlightPaint)
    }

    // Center divider between columns
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.8f * dp
    highlightPaint.color = Color.argb(55, 255, 255, 255)
    val midDivX = col1Left + colW + colGap * 0.5f
    canvas.drawLine(midDivX, listTop, midDivX, listBottom, highlightPaint)

    // Scrollable dual-column list
    alertsHistoryEntryRects.clear()
    alertsHistoryListBounds.set(listLeft, listTop, listRight, listBottom)
    val listLayerCount = canvas.saveLayer(listLeft, listTop, listRight, listBottom, null)
    canvas.clipRect(listLeft, listTop, listRight, listBottom)
    canvas.save()
    canvas.translate(0f, -alertsHistoryScrollOffset)

    fun fitSingleLine(raw: String, maxWidthPx: Float): String {
        if (textPaint.measureText(raw) <= maxWidthPx) return raw
        val ellW = textPaint.measureText("...")
        val count = textPaint.breakText(raw, true, (maxWidthPx - ellW).coerceAtLeast(10f), null)
        return if (count > 0 && count < raw.length) raw.substring(0, count).trimEnd() + "..." else raw
    }

    fun drawColumnEntries(entries: List<LightspeedNotificationListener.RecentAlertEntry>, cLeft: Float, kindColor: Int) {
        if (entries.isEmpty()) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = 8.4f * dp
            textPaint.color = Color.argb(130, 180, 195, 215)
            canvas.drawText("NONE", cLeft + colW * 0.5f, listTop + 26f * dp, textPaint)
            return
        }
        for ((idx, entry) in entries.withIndex()) {
            val rTop = listTop + idx * rowH
            val rBot = rTop + rowH - 4f * dp
            if (rBot < listTop + alertsHistoryScrollOffset - 20f || rTop > listBottom + alertsHistoryScrollOffset + 20f) continue

            val cardRect = RectF(cLeft, rTop, cLeft + colW, rBot)
            val screenRect = RectF(cLeft, rTop - alertsHistoryScrollOffset, cLeft + colW, rBot - alertsHistoryScrollOffset)
            alertsHistoryEntryRects.add(screenRect to entry)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(24, Color.red(kindColor), Color.green(kindColor), Color.blue(kindColor))
            canvas.drawRoundRect(cardRect, 5f * dp, 5f * dp, highlightPaint)
            // Left color accent bar
            highlightPaint.color = kindColor
            canvas.drawRoundRect(RectF(cLeft, rTop + 3f * dp, cLeft + 2.5f * dp, rBot - 3f * dp), 1.5f * dp, 1.5f * dp, highlightPaint)

            val shortPkg = entry.packageName.substringAfterLast('.').uppercase()
            val timeStr = if (entry.count > 1 && entry.firstTimestampMs < entry.timestampMs) {
                val firstDate = Date(entry.firstTimestampMs)
                val lastDate = Date(entry.timestampMs)
                val sameDay = dayKeyFmt.format(firstDate) == dayKeyFmt.format(lastDate)
                val firstStr = timeFmt.format(firstDate)
                val lastStr = if (sameDay) hourFmt.format(lastDate) else timeFmt.format(lastDate)
                "$firstStr->$lastStr"
            } else {
                timeFmt.format(Date(entry.timestampMs))
            }

            // Package name (left) + xN repeat badge (if count > 1) + LINK dot if embedded URL present
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 7.4f * dp
            textPaint.color = kindColor
            val pkgLabel = shortPkg.take(if (entry.count > 1) 8 else 11)
            canvas.drawText(pkgLabel, cLeft + 6f * dp, rTop + 11f * dp, textPaint)

            var badgeRightX = cLeft + 6f * dp + textPaint.measureText(pkgLabel)
            if (entry.count > 1) {
                val countStr = "x${entry.count}"
                textPaint.textSize = 6.6f * dp
                val cW = max(16f * dp, textPaint.measureText(countStr) + 6f * dp)
                val cLeftX = badgeRightX + 2f * dp
                val cRect = RectF(cLeftX, rTop + 3.5f * dp, cLeftX + cW, rTop + 13.5f * dp)
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = kindColor
                canvas.drawRoundRect(cRect, 4f * dp, 4f * dp, highlightPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = Color.BLACK
                val cFm = textPaint.fontMetrics
                canvas.drawText(countStr, cRect.centerX(), cRect.centerY() - ((cFm.descent + cFm.ascent) / 2f), textPaint)
                badgeRightX = cRect.right
            }
            if (entry.links.isNotEmpty() && badgeRightX + 18f * dp < cLeft + colW - 42f * dp) {
                val linkTag = "URL"
                textPaint.textSize = 5.8f * dp
                val lW = textPaint.measureText(linkTag) + 5f * dp
                val lRect = RectF(badgeRightX + 3f * dp, rTop + 4f * dp, badgeRightX + 3f * dp + lW, rTop + 13f * dp)
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(70, Color.red(accent), Color.green(accent), Color.blue(accent))
                canvas.drawRoundRect(lRect, 3f * dp, 3f * dp, highlightPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = accent
                val lFm = textPaint.fontMetrics
                canvas.drawText(linkTag, lRect.centerX(), lRect.centerY() - ((lFm.descent + lFm.ascent) / 2f), textPaint)
            }

            // Time or firstTime -> lastTime + measured single-line preview (tap card to expand full text)
            val maxMsgW = (colW - 11f * dp).coerceAtLeast(36f * dp)
            if (entry.count > 1 && entry.firstTimestampMs < entry.timestampMs) {
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.MONOSPACE
                textPaint.textSize = 6.3f * dp
                textPaint.color = Color.argb(185, 190, 205, 225)
                canvas.drawText(timeStr, cLeft + 6f * dp, rTop + 21f * dp, textPaint)

                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.DEFAULT
                textPaint.textSize = 7.6f * dp
                textPaint.color = Color.argb(235, 235, 242, 255)
                canvas.drawText(fitSingleLine(entry.summary, maxMsgW), cLeft + 6f * dp, rTop + 32f * dp, textPaint)
            } else {
                textPaint.textAlign = Paint.Align.RIGHT
                textPaint.typeface = Typeface.MONOSPACE
                textPaint.textSize = 6.6f * dp
                textPaint.color = Color.argb(170, 190, 205, 225)
                canvas.drawText(timeStr, cLeft + colW - 5f * dp, rTop + 11f * dp, textPaint)

                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.DEFAULT
                textPaint.textSize = 7.8f * dp
                textPaint.color = Color.argb(235, 235, 242, 255)
                canvas.drawText(fitSingleLine(entry.summary, maxMsgW), cLeft + 6f * dp, rTop + 26f * dp, textPaint)
            }
        }
    }

    drawColumnEntries(notifs, col1Left, notifColor)
    drawColumnEntries(toasts, col2Left, toastColor)
    canvas.restore()
    LightspeedHudVectorIcons.applyScrollEdgeFeathering(
        canvas = canvas,
        left = listLeft,
        top = listTop,
        right = listRight,
        bottom = listBottom,
        scrollOffset = alertsHistoryScrollOffset,
        maxScroll = alertsHistoryMaxScroll,
        featherTopPx = 16f * dp,
        featherBottomPx = 18f * dp,
        density = dp,
        seed = 8404
    )
    canvas.restoreToCount(listLayerCount)

    // Tap-to-Expand Detail Card overlay (full text + tappable links + Open Notification/App + Copy)
    alertsHistoryExpandedEntry?.let { entry ->
        drawExpandedAlertDetailCard(canvas, entry, dp, accent, notifColor, toastColor)
    }
}

private fun LightspeedCruiseOverlay.drawExpandedAlertDetailCard(
    canvas: Canvas,
    entry: LightspeedNotificationListener.RecentAlertEntry,
    dp: Float,
    accent: Int,
    notifColor: Int,
    toastColor: Int
) {
    // Dim modal interior behind detail card
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(175, 4, 7, 14)
    canvas.drawRoundRect(alertsHistoryModalRect, 14f * dp, 14f * dp, highlightPaint)

    val kindColor = if (entry.kind == "TOAST") toastColor else notifColor
    val cardPad = 14f * dp
    val cardLeft = alertsHistoryModalRect.left + cardPad
    val cardRight = alertsHistoryModalRect.right - cardPad
    val cardW = (cardRight - cardLeft).coerceAtLeast(180f * dp)
    val maxCardH = (alertsHistoryModalRect.height() - 36f * dp).coerceAtLeast(200f * dp)
    val innerPad = 12f * dp
    val textW = (cardW - innerPad * 2f).toInt().coerceAtLeast(100)

    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(242, 238, 244, 255)
        textSize = 11.5f * dp
        typeface = Typeface.DEFAULT
    }
    val fullBody = entry.fullText.ifBlank { entry.summary }
    val staticLayout = StaticLayout.Builder
        .obtain(fullBody, 0, fullBody.length, bodyPaint, textW)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(2f * dp, 1.12f)
        .build()

    val headerH = 44f * dp
    val links = entry.links.take(3)
    val linkBtnH = 26f * dp
    val linkGap = 6f * dp
    val linksBlockH = if (links.isEmpty()) 0f else (links.size * linkBtnH + (links.size - 1) * linkGap + 10f * dp)
    val actionsRowH = 32f * dp
    val footerH = linksBlockH + actionsRowH + 18f * dp
    val availBodyH = (maxCardH - headerH - footerH - 12f * dp).coerceAtLeast(72f * dp)
    val actualBodyH = staticLayout.height.toFloat()
    val shownBodyH = actualBodyH.coerceAtMost(availBodyH)
    alertsHistoryDetailMaxScroll = max(0f, actualBodyH - shownBodyH)
    alertsHistoryDetailScrollOffset = alertsHistoryDetailScrollOffset.coerceIn(0f, alertsHistoryDetailMaxScroll)

    val cardH = (headerH + shownBodyH + footerH + 12f * dp).coerceAtMost(maxCardH)
    val cardTop = alertsHistoryModalRect.centerY() - cardH * 0.5f
    alertsHistoryDetailCardRect.set(cardLeft, cardTop, cardRight, cardTop + cardH)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(252, 14, 19, 30)
    canvas.drawRoundRect(alertsHistoryDetailCardRect, 12f * dp, 12f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1.4f * dp
    highlightPaint.color = kindColor
    canvas.drawRoundRect(alertsHistoryDetailCardRect, 12f * dp, 12f * dp, highlightPaint)

    // Header: App icon + package + kind + timestamp + close [X]
    val hdrY = cardTop + 22f * dp
    val closeSz = 22f * dp
    alertsHistoryDetailCloseRect.set(
        cardRight - innerPad - closeSz,
        hdrY - closeSz * 0.5f,
        cardRight - innerPad,
        hdrY + closeSz * 0.5f
    )
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(120, 40, 50, 70)
    canvas.drawRoundRect(alertsHistoryDetailCloseRect, 5f * dp, 5f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 10f * dp
    textPaint.color = Color.WHITE
    val cFm = textPaint.fontMetrics
    canvas.drawText("X", alertsHistoryDetailCloseRect.centerX(), alertsHistoryDetailCloseRect.centerY() - ((cFm.descent + cFm.ascent) / 2f), textPaint)

    val appLabel = try {
        val ai = context.packageManager.getApplicationInfo(entry.packageName, 0)
        context.packageManager.getApplicationLabel(ai).toString()
    } catch (_: Exception) {
        entry.packageName.substringAfterLast('.')
    }
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 11f * dp
    textPaint.color = kindColor
    val kindPrefix = if (entry.kind == "TOAST") "TOAST" else "NOTIFICATION"
    val hdrTitle = "$appLabel · $kindPrefix" + if (entry.count > 1) " (x${entry.count})" else ""
    canvas.drawText(hdrTitle.take(36), cardLeft + innerPad, cardTop + 19f * dp, textPaint)

    val tsLabel = if (entry.count > 1 && entry.firstTimestampMs < entry.timestampMs) {
        "${timeFmt.format(Date(entry.firstTimestampMs))} -> ${timeFmt.format(Date(entry.timestampMs))}"
    } else {
        timeFmt.format(Date(entry.timestampMs))
    }
    textPaint.typeface = Typeface.MONOSPACE
    textPaint.textSize = 8f * dp
    textPaint.color = Color.argb(175, 190, 205, 225)
    canvas.drawText(tsLabel, cardLeft + innerPad, cardTop + 34f * dp, textPaint)

    // Scrollable wrapped body text
    val bodyTop = cardTop + headerH
    val bodyBot = bodyTop + shownBodyH
    canvas.save()
    canvas.clipRect(cardLeft + innerPad, bodyTop, cardRight - innerPad, bodyBot)
    canvas.translate(cardLeft + innerPad, bodyTop - alertsHistoryDetailScrollOffset)
    staticLayout.draw(canvas)
    canvas.restore()

    // Embedded tappable link chips
    alertsHistoryDetailLinkRects.clear()
    var cursorY = bodyBot + 10f * dp
    for (url in links) {
        val lRect = RectF(cardLeft + innerPad, cursorY, cardRight - innerPad, cursorY + linkBtnH)
        alertsHistoryDetailLinkRects.add(lRect to url)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawRoundRect(lRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.9f * dp
        highlightPaint.color = accent
        canvas.drawRoundRect(lRect, 6f * dp, 6f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 8.8f * dp
        textPaint.color = Color.WHITE
        val displayUrl = "OPEN LINK: " + url.removePrefix("https://").removePrefix("http://")
        val maxUrlW = (lRect.width() - 16f * dp).coerceAtLeast(40f * dp)
        val count = textPaint.breakText(displayUrl, true, maxUrlW, null)
        val safeUrl = if (count < displayUrl.length) displayUrl.take(count.coerceAtLeast(1) - 1) + "..." else displayUrl
        val uFm = textPaint.fontMetrics
        canvas.drawText(safeUrl, lRect.left + 8f * dp, lRect.centerY() - ((uFm.descent + uFm.ascent) / 2f), textPaint)
        cursorY += linkBtnH + linkGap
    }
    if (links.isNotEmpty()) cursorY += 4f * dp

    // Bottom action row: [OPEN NOTIFICATION / OPEN APP] | [COPY]
    val btnGap = 8f * dp
    val openW = (cardW - innerPad * 2f - btnGap) * 0.62f
    alertsHistoryDetailOpenRect.set(cardLeft + innerPad, cursorY, cardLeft + innerPad + openW, cursorY + actionsRowH)
    alertsHistoryDetailCopyRect.set(alertsHistoryDetailOpenRect.right + btnGap, cursorY, cardRight - innerPad, cursorY + actionsRowH)

    val hasLiveIntent = AlertsHistoryStore.hasLiveContentIntent(entry)
    val openLabel = if (hasLiveIntent) "OPEN NOTIFICATION" else "OPEN APP"
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(205, Color.red(kindColor), Color.green(kindColor), Color.blue(kindColor))
    canvas.drawRoundRect(alertsHistoryDetailOpenRect, 7f * dp, 7f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 9.2f * dp
    textPaint.color = Color.BLACK
    val oFm = textPaint.fontMetrics
    canvas.drawText(openLabel, alertsHistoryDetailOpenRect.centerX(), alertsHistoryDetailOpenRect.centerY() - ((oFm.descent + oFm.ascent) / 2f), textPaint)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(50, 255, 255, 255)
    canvas.drawRoundRect(alertsHistoryDetailCopyRect, 7f * dp, 7f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.9f * dp
    highlightPaint.color = Color.argb(120, 255, 255, 255)
    canvas.drawRoundRect(alertsHistoryDetailCopyRect, 7f * dp, 7f * dp, highlightPaint)
    textPaint.color = Color.WHITE
    canvas.drawText("COPY", alertsHistoryDetailCopyRect.centerX(), alertsHistoryDetailCopyRect.centerY() - ((oFm.descent + oFm.ascent) / 2f), textPaint)
}

internal fun LightspeedCruiseOverlay.handleAlertsHistoryModalTouch(event: MotionEvent): Boolean {
    val x = event.x
    val y = event.y
    val expanded = alertsHistoryExpandedEntry
    if (expanded != null) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = x; touchDownY = y; lastTouchY = y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = y - lastTouchY
                lastTouchY = y
                if (alertsHistoryDetailMaxScroll > 0f) {
                    alertsHistoryDetailScrollOffset = (alertsHistoryDetailScrollOffset - dy)
                        .coerceIn(0f, alertsHistoryDetailMaxScroll)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val isTap = hypot((x - touchDownX).toDouble(), (y - touchDownY).toDouble()) < 18f
                if (isTap) {
                    if (!alertsHistoryDetailCardRect.contains(x, y) || alertsHistoryDetailCloseRect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        alertsHistoryExpandedEntry = null
                        alertsHistoryDetailScrollOffset = 0f
                        invalidate()
                        return true
                    }
                    for ((rect, url) in alertsHistoryDetailLinkRects) {
                        if (rect.contains(x, y)) {
                            triggerHardwareHaptic(18, 90)
                            closeAlertsHistoryModal()
                            dismissOverlay()
                            AlertsHistoryStore.openUrl(context, url)
                            return true
                        }
                    }
                    if (alertsHistoryDetailOpenRect.contains(x, y)) {
                        triggerHardwareHaptic(18, 90)
                        closeAlertsHistoryModal()
                        dismissOverlay()
                        AlertsHistoryStore.openEntryIntentOrApp(context, expanded)
                        return true
                    }
                    if (alertsHistoryDetailCopyRect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Alert", expanded.fullText.ifBlank { expanded.summary }))
                        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        return true
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            touchDownX = x; touchDownY = y; lastTouchY = y
            val expandedRail = RectF(alertsHistoryFastRailRect).apply { inset(-10f * resources.displayMetrics.density, 0f) }
            if (expandedRail.contains(x, y) && alertsHistoryMaxScroll > 0f) {
                alertsHistoryDraggingRail = true
                val frac = ((y - alertsHistoryFastRailRect.top) / alertsHistoryFastRailRect.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
                alertsHistoryScrollOffset = frac * alertsHistoryMaxScroll
                invalidate()
            }
            return true
        }
        MotionEvent.ACTION_MOVE -> {
            if (alertsHistoryDraggingRail && alertsHistoryMaxScroll > 0f) {
                val frac = ((y - alertsHistoryFastRailRect.top) / alertsHistoryFastRailRect.height().coerceAtLeast(1f)).coerceIn(0f, 1f)
                alertsHistoryScrollOffset = frac * alertsHistoryMaxScroll
                invalidate()
                return true
            }
            val dy = y - lastTouchY
            lastTouchY = y
            if (alertsHistoryMaxScroll > 0f) {
                alertsHistoryScrollOffset = (alertsHistoryScrollOffset - dy).coerceIn(0f, alertsHistoryMaxScroll)
                invalidate()
            }
            return true
        }
        MotionEvent.ACTION_UP -> {
            if (alertsHistoryDraggingRail) {
                alertsHistoryDraggingRail = false
                invalidate()
                return true
            }
            val isTap = hypot((x - touchDownX).toDouble(), (y - touchDownY).toDouble()) < 18f
            if (isTap) {
                if (!alertsHistoryModalRect.contains(x, y) || alertsHistoryCloseRect.contains(x, y)) {
                    triggerHardwareHaptic(18, 80)
                    closeAlertsHistoryModal()
                    return true
                }
                for ((key, rect) in alertsHistoryWindowPillRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        alertsHistoryWindowKey = key
                        alertsHistoryScrollOffset = 0f
                        invalidate()
                        return true
                    }
                }
                for ((pkg, rect) in alertsHistoryAppPillRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        alertsHistorySelectedPkg = if (alertsHistorySelectedPkg == pkg) null else pkg
                        alertsHistoryScrollOffset = 0f
                        invalidate()
                        return true
                    }
                }
                if (alertsHistoryListBounds.contains(x, y)) {
                    for ((rect, entry) in alertsHistoryEntryRects) {
                        if (rect.contains(x, y)) {
                            triggerHardwareHaptic(16, 80)
                            alertsHistoryExpandedEntry = entry
                            alertsHistoryDetailScrollOffset = 0f
                            invalidate()
                            return true
                        }
                    }
                }
            }
            return true
        }
        MotionEvent.ACTION_CANCEL -> {
            alertsHistoryDraggingRail = false
            return true
        }
    }
    return true
}
