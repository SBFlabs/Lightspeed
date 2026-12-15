package com.sbf.lightspeed

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import com.sbf.lightspeed.system.LightspeedAppHygiene
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.lsString
import kotlin.concurrent.thread
import kotlin.math.max

/** State for Culprit Hunter's "Old Apps" tab (hygiene signals: Low SDK, Stale, Dormant). */
internal object VitalsOldAppsState {
    @Volatile var result: LightspeedAppHygiene.Result? = null
    @Volatile var loading: Boolean = false
    var filter: String = FILTER_ALL
    val filterPillRects = mutableMapOf<String, RectF>()
    val infoRects = mutableMapOf<String, RectF>()
    val removeRects = mutableMapOf<String, RectF>()
    val permBannerRect = RectF()

    const val FILTER_ALL = "all"
    const val FILTER_SDK = "sdk"
    const val FILTER_STALE = "stale"
    const val FILTER_DORMANT = "dormant"
}

private val oldAppsRowRect = RectF()
private val oldAppsBtnRect = RectF()
private val oldAppsIconDest = RectF()
private val oldAppsBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
private val oldAppsMono: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }

private fun filteredOldApps(): List<LightspeedAppHygiene.Entry> {
    val all = VitalsOldAppsState.result?.entries ?: return emptyList()
    return when (VitalsOldAppsState.filter) {
        VitalsOldAppsState.FILTER_SDK -> all
            .filter { it.isLowSdk }
            .sortedWith(compareBy<LightspeedAppHygiene.Entry> { it.targetSdk }.thenBy { it.label.lowercase() })
        VitalsOldAppsState.FILTER_STALE -> all
            .filter { it.isStale }
            .sortedWith(compareBy<LightspeedAppHygiene.Entry> { it.lastUpdateTime }.thenBy { it.label.lowercase() })
        VitalsOldAppsState.FILTER_DORMANT -> all
            .filter { it.isDormant }
            .sortedWith(
                compareByDescending<LightspeedAppHygiene.Entry> { it.noUsageRecord }
                    .thenByDescending { it.daysSinceUsed ?: Int.MAX_VALUE }
                    .thenBy { it.label.lowercase() }
            )
        else -> all
    }
}

/** Loads (or reuses a fresh) hygiene scan off the main thread. Never fabricates Dormant data. */
internal fun LightspeedCruiseOverlay.loadVitalsOldAppsAsync(forceRefresh: Boolean = false) {
    val st = VitalsOldAppsState
    val cached = LightspeedAppHygiene.peek()
    val accessChanged = cached != null && cached.hasUsageAccess != LightspeedUsageStats.hasUsageAccess(context)
    st.result = cached ?: st.result
    if (!forceRefresh && !accessChanged && cached != null && LightspeedAppHygiene.isFresh()) {
        st.loading = false
        invalidate()
        return
    }
    st.loading = st.result == null
    invalidate()
    thread(name = "OldAppsScan", isDaemon = true) {
        val scanned = try {
            LightspeedAppHygiene.scan(context)
        } catch (e: Throwable) {
            android.util.Log.w("VitalsOldApps", "scan failed safely", e)
            null
        }
        post {
            if (isVitalsModalOpen && vitalsActiveTabKey == "oldapps") {
                if (scanned != null) st.result = scanned
                st.loading = false
                invalidate()
            }
        }
    }
}

internal fun LightspeedCruiseOverlay.drawVitalsOldAppsTabContent(
    canvas: Canvas,
    startTop: Float,
    padX: Float,
    modalW: Float,
    accent: Int,
    dp: Float
) {
    val st = VitalsOldAppsState
    val left = vitalsModalRect.left
    val right = vitalsModalRect.right
    val result = st.result
    val all = result?.entries.orEmpty()

    st.filterPillRects.clear()
    st.infoRects.clear()
    st.removeRects.clear()
    st.permBannerRect.setEmpty()
    vitalsFastRailRect.setEmpty()

    // Row 1: filter pills [ALL n] [LOW SDK n] [STALE n] [DORMANT n]
    val pillTop = startTop + 4f * dp
    val pillH = 26f * dp
    val gap = 3.5f * dp
    val filters = listOf(
        VitalsOldAppsState.FILTER_ALL to (lsString(R.string.old_apps_filter_all) to all.size),
        VitalsOldAppsState.FILTER_SDK to (lsString(R.string.old_apps_filter_sdk) to all.count { it.isLowSdk }),
        VitalsOldAppsState.FILTER_STALE to (lsString(R.string.old_apps_filter_stale) to all.count { it.isStale }),
        VitalsOldAppsState.FILTER_DORMANT to (lsString(R.string.old_apps_filter_dormant) to all.count { it.isDormant })
    )
    val pillW = (modalW - padX * 2f - gap * (filters.size - 1)) / filters.size
    for ((idx, f) in filters.withIndex()) {
        val (key, labelCount) = f
        val isSel = st.filter == key
        val pLeft = left + padX + idx * (pillW + gap)
        val rect = RectF(pLeft, pillTop, pLeft + pillW, pillTop + pillH)
        st.filterPillRects[key] = rect
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSel) Color.argb(215, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(38, 255, 255, 255)
        canvas.drawRoundRect(rect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.85f * dp
        highlightPaint.color = if (isSel) accent else Color.argb(72, 255, 255, 255)
        canvas.drawRoundRect(rect, 6f * dp, 6f * dp, highlightPaint)
        // Draw label + compact muted count badge pill side-by-side
        val labelStr = labelCount.first
        val countStr = labelCount.second.toString()
        val labelSize = (pillW / 9.2f).coerceIn(7.2f * dp, 8.8f * dp)
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = labelSize
        val labelW = textPaint.measureText(labelStr)

        textPaint.textSize = (labelSize * 0.85f).coerceAtLeast(6.8f * dp)
        val countTextW = textPaint.measureText(countStr)
        val badgeW = (countTextW + 7f * dp).coerceAtLeast(14f * dp)
        val badgeH = 13.5f * dp
        val gapW = 3.5f * dp
        val totalW = labelW + gapW + badgeW
        val startX = rect.centerX() - totalW * 0.5f

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = labelSize
        textPaint.color = if (isSel) Color.BLACK else Color.WHITE
        val fm = textPaint.fontMetrics
        canvas.drawText(labelStr, startX, rect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

        val badgeLeft = startX + labelW + gapW
        val badgeRect = RectF(badgeLeft, rect.centerY() - badgeH * 0.5f, badgeLeft + badgeW, rect.centerY() + badgeH * 0.5f)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSel) Color.argb(46, 0, 0, 0) else Color.argb(36, 255, 255, 255)
        canvas.drawRoundRect(badgeRect, 4f * dp, 4f * dp, highlightPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = (labelSize * 0.85f).coerceAtLeast(6.8f * dp)
        textPaint.color = if (isSel) Color.argb(220, 0, 0, 0) else Color.argb(210, 215, 230, 248)
        val bFm = textPaint.fontMetrics
        canvas.drawText(countStr, badgeRect.centerX(), badgeRect.centerY() - ((bFm.descent + bFm.ascent) / 2f), textPaint)
    }

    var curTop = pillTop + pillH + 6f * dp

    // Honest degradation: no Usage Access (or no data) => no Dormant signal, with a tap-to-grant banner.
    if (result != null && !result.hasUsageAccess) {
        val bannerH = 26f * dp
        st.permBannerRect.set(left + padX, curTop, right - padX, curTop + bannerH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(46, 245, 158, 11)
        canvas.drawRoundRect(st.permBannerRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.85f * dp
        highlightPaint.color = Color.argb(150, 245, 158, 11)
        canvas.drawRoundRect(st.permBannerRect, 6f * dp, 6f * dp, highlightPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 8.4f * dp
        textPaint.color = Color.rgb(245, 158, 11)
        val fm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth(lsString(R.string.old_apps_perm_banner), st.permBannerRect.width() - 10f * dp),
            st.permBannerRect.centerX(), st.permBannerRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint
        )
        curTop += bannerH + 6f * dp
    }

    val listLeft = left + padX
    val listRight = right - padX
    val listTop = curTop
    val listBottom = vitalsModalRect.bottom - 12f * dp
    val listH = (listBottom - listTop).coerceAtLeast(40f * dp)
    val rowH = 50f * dp
    vitalsStorageRowH = rowH
    val rows = filteredOldApps()
    vitalsModalMaxScroll = max(0f, rows.size * rowH - listH)
    vitalsModalScrollOffset = vitalsModalScrollOffset.coerceIn(0f, vitalsModalMaxScroll)

    val layer = canvas.saveLayer(listLeft, listTop, listRight, listBottom, null)
    canvas.clipRect(listLeft, listTop, listRight, listBottom)
    if (st.loading && result == null) {
        drawVitalsLoadingRadar(
            canvas = canvas,
            centerX = (listLeft + listRight) * 0.5f,
            centerY = listTop + (listBottom - listTop) * 0.42f,
            accent = accent,
            scanMsg = lsString(R.string.old_apps_loading),
            textPaint = textPaint,
            highlightPaint = highlightPaint
        )
    } else if (rows.isEmpty()) {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 10f * dp
        textPaint.color = Color.argb(190, 255, 255, 255)
        canvas.drawText(lsString(R.string.old_apps_empty), (listLeft + listRight) * 0.5f, listTop + listH * 0.4f, textPaint)
    } else {
        val nowMs = System.currentTimeMillis()
        val iconPx = (26f * dp).toInt().coerceIn(24, 96)
        var curY = listTop - vitalsModalScrollOffset
        val rRect = oldAppsRowRect
        val btn = oldAppsBtnRect
        for (entry in rows) {
            rRect.set(listLeft, curY, listRight, curY + rowH - 5f * dp)
            if (rRect.bottom >= listTop && rRect.top <= listBottom) {
                val multi = entry.flagCount >= 2
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = if (multi) Color.argb(46, 245, 158, 11) else Color.argb(24, 255, 255, 255)
                canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)
                if (multi) {
                    highlightPaint.style = Paint.Style.STROKE
                    highlightPaint.strokeWidth = 0.85f * dp
                    highlightPaint.color = Color.argb(135, 245, 158, 11)
                    canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)
                }

                val iconSize = 26f * dp
                val iconLeft = rRect.left + 8f * dp
                val iconTop = rRect.centerY() - iconSize * 0.5f
                val bmp = getVitalsRowBitmap(entry.packageName, iconPx)
                if (bmp != null && !bmp.isRecycled) {
                    oldAppsIconDest.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
                    canvas.drawBitmap(bmp, null, oldAppsIconDest, oldAppsBitmapPaint)
                } else {
                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = Color.argb(38, 255, 255, 255)
                    canvas.drawCircle(iconLeft + iconSize * 0.5f, rRect.centerY(), iconSize * 0.42f, highlightPaint)
                }

                // [REMOVE] and [INFO] buttons (trailing edge)
                val btnH = 22f * dp
                val removeW = 52f * dp
                val infoW = 38f * dp
                btn.set(rRect.right - removeW - 7f * dp, rRect.centerY() - btnH * 0.5f, rRect.right - 7f * dp, rRect.centerY() + btnH * 0.5f)
                st.removeRects.getOrPut(entry.packageName) { RectF() }.set(btn)
                drawOldAppsButton(canvas, btn, lsString(R.string.old_apps_btn_remove), Color.rgb(239, 68, 68), dp)
                btn.set(btn.left - 5f * dp - infoW, btn.top, btn.left - 5f * dp, btn.bottom)
                st.infoRects.getOrPut(entry.packageName) { RectF() }.set(btn)
                drawOldAppsButton(canvas, btn, lsString(R.string.old_apps_btn_info), accent, dp)

                val txtLeft = iconLeft + iconSize + 8f * dp
                val textRight = btn.left - 7f * dp
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.DEFAULT_BOLD
                textPaint.textSize = 11.8f * dp
                textPaint.color = Color.WHITE
                canvas.drawText(clipTextToWidth(entry.label, (textRight - txtLeft).coerceAtLeast(36f * dp)), txtLeft, rRect.top + 17.5f * dp, textPaint)

                textPaint.typeface = oldAppsMono
                textPaint.textSize = 8.8f * dp
                textPaint.color = if (multi) Color.rgb(245, 158, 11) else Color.rgb(34, 211, 238)
                canvas.drawText(clipTextToWidth(oldAppSubtitle(entry, nowMs), (textRight - txtLeft).coerceAtLeast(40f * dp)), txtLeft, rRect.top + 34.5f * dp, textPaint)
            }
            curY += rowH
        }
    }
    LightspeedHudVectorIcons.applyScrollEdgeFeathering(
        canvas = canvas,
        left = listLeft, top = listTop, right = listRight, bottom = listBottom,
        scrollOffset = vitalsModalScrollOffset,
        maxScroll = vitalsModalMaxScroll,
        featherTopPx = 18f * dp,
        featherBottomPx = 20f * dp,
        density = dp,
        seed = 8102
    )
    canvas.restoreToCount(layer)
}

private fun oldAppSubtitle(e: LightspeedAppHygiene.Entry, nowMs: Long): String {
    val parts = ArrayList<String>(3)
    if (e.isLowSdk) parts.add(lsString(R.string.old_apps_sub_sdk, e.targetSdk))
    if (e.isStale) parts.add(lsString(R.string.old_apps_sub_updated, e.monthsSinceUpdate(nowMs)))
    if (e.isDormant) {
        parts.add(
            if (e.daysSinceUsed != null) lsString(R.string.old_apps_sub_unused, e.daysSinceUsed)
            else lsString(R.string.old_apps_sub_no_record)
        )
    }
    return parts.joinToString(" · ")
}

private fun LightspeedCruiseOverlay.drawOldAppsButton(canvas: Canvas, rect: RectF, label: String, color: Int, dp: Float) {
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(45, Color.red(color), Color.green(color), Color.blue(color))
    canvas.drawRoundRect(rect, 5.5f * dp, 5.5f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.85f * dp
    highlightPaint.color = color
    canvas.drawRoundRect(rect, 5.5f * dp, 5.5f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 8.2f * dp
    textPaint.color = color
    val fm = textPaint.fontMetrics
    canvas.drawText(label, rect.centerX(), rect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
}

internal fun LightspeedCruiseOverlay.handleVitalsOldAppsTabTouch(x: Float, y: Float): Boolean {
    val st = VitalsOldAppsState
    for ((key, rect) in st.filterPillRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            st.filter = key
            vitalsModalScroller.forceFinished(true)
            vitalsModalScrollOffset = 0f
            invalidate()
            return true
        }
    }
    if (!st.permBannerRect.isEmpty && st.permBannerRect.contains(x, y)) {
        triggerHardwareHaptic(20, 100)
        closeVitalsTaskManagerModal()
        dismissOverlay()
        com.sbf.lightspeed.system.LightspeedPermissionIntents.openUsageAccessSettings(context)
        return true
    }
    for ((pkg, rect) in st.removeRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(24, 120)
            closeVitalsTaskManagerModal()
            dismissOverlay()
            LightspeedAppHygiene.invalidate() // list is stale once the user returns from the system uninstall dialog
            launchOldAppsIntent(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
            return true
        }
    }
    for ((pkg, rect) in st.infoRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            closeVitalsTaskManagerModal()
            dismissOverlay()
            launchOldAppsIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
            return true
        }
    }
    return false
}

private fun LightspeedCruiseOverlay.launchOldAppsIntent(intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        android.util.Log.w("VitalsOldApps", "intent failed safely", e)
    }
}
