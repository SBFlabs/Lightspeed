package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

internal data class VitalsChartBucket(
    val startMs: Long,
    val endMs: Long,
    val avgTempC: Int,
    val avgRamMb: Int,
    val sampleCount: Int,
    val topFgPkg: String
)

internal data class VitalsCachedChartData(
    val spanKey: String,
    val sampleCount: Int,
    val lastSampleTs: Long,
    val gLeft: Float,
    val gRight: Float,
    val gTop: Float,
    val gBot: Float,
    val availableSpanMs: Long,
    val peakTempC: Int,
    val avgRamMb: Int,
    val topFgApps: String,
    val buckets: List<VitalsChartBucket>,
    val maxRamMb: Float
)

internal var vitalsChartCache: VitalsCachedChartData? = null
internal var vitalsLiveMode: Boolean = true
internal var vitalsSelectedBucketIndex: Int = -1
internal val vitalsLivePillRect = RectF()
private val vitalsPkgLabelCache = java.util.concurrent.ConcurrentHashMap<String, String>()

private fun resolveVitalsAppLabel(context: android.content.Context, pkg: String): String {
    if (pkg.isBlank()) return ""
    vitalsPkgLabelCache[pkg]?.let { return it }
    val resolved = try {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    } ?: pkg.substringAfterLast('.')
    vitalsPkgLabelCache[pkg] = resolved
    return resolved
}
internal val vitalsSpanModePillRect = RectF()
private val vitalsChartRect = RectF()
private val vitalsBarTempRect = RectF()
private val vitalsBucketTimeFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
private val vitalsBucketDayFmt = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())

internal val VITALS_SPAN_OPTIONS = listOf(
    "1H" to 1L * 3_600_000L,
    "6H" to 6L * 3_600_000L,
    "24H" to 24L * 3_600_000L,
    "7D" to 7L * 24L * 3_600_000L
)

private fun buildTimeAlignedBuckets(
    samples: List<VitalsSample>,
    nowMs: Long,
    windowMs: Long,
    bucketCount: Int = 16
): List<VitalsChartBucket> {
    val startMs = nowMs - windowMs
    val stepMs = (windowMs / bucketCount).coerceAtLeast(1L)
    return List(bucketCount) { idx ->
        val bStart = startMs + idx * stepMs
        val bEnd = if (idx == bucketCount - 1) nowMs else bStart + stepMs
        var tempSum = 0
        var ramSum = 0
        var count = 0
        val fgCounts = HashMap<String, Int>()
        for (s in samples) {
            if (s.timestampMs in bStart..bEnd) {
                tempSum += s.tempC
                ramSum += s.ramUsedMb
                count++
                if (s.foregroundPkg.isNotBlank()) {
                    fgCounts[s.foregroundPkg] = (fgCounts[s.foregroundPkg] ?: 0) + 1
                }
            }
        }
        val topPkg = fgCounts.maxByOrNull { it.value }?.key.orEmpty()
        VitalsChartBucket(
            startMs = bStart,
            endMs = bEnd,
            avgTempC = if (count > 0) tempSum / count else 0,
            avgRamMb = if (count > 0) ramSum / count else 0,
            sampleCount = count,
            topFgPkg = topPkg
        )
    }
}

internal fun LightspeedCruiseOverlay.drawVitalsTelemetryHistorySection(
    canvas: Canvas,
    left: Float,
    padX: Float,
    modalW: Float,
    tabTop: Float,
    tabH: Float,
    accent: Int,
    dp: Float
): Float {
    val modeTop = tabTop + tabH + 6f * dp
    val modeH = 22f * dp
    val segW = 54f * dp
    vitalsLivePillRect.set(left + padX, modeTop, left + padX + segW, modeTop + modeH)
    vitalsSpanModePillRect.set(vitalsLivePillRect.right + 3f * dp, modeTop, vitalsLivePillRect.right + 3f * dp + segW, modeTop + modeH)

    fun drawSeg(rect: RectF, label: String, selected: Boolean) {
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (selected) {
            Color.argb(200, Color.red(accent), Color.green(accent), Color.blue(accent))
        } else {
            Color.argb(34, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, 5f * dp, 5f * dp, highlightPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 8.8f * dp
        textPaint.color = if (selected) Color.BLACK else Color.WHITE
        val fm = textPaint.fontMetrics
        canvas.drawText(label, rect.centerX(), rect.centerY() - (fm.descent + fm.ascent) * 0.5f, textPaint)
    }
    drawSeg(vitalsLivePillRect, "Live", vitalsLiveMode)
    drawSeg(vitalsSpanModePillRect, "Span", !vitalsLiveMode)

    val snap = LightspeedCruiseHudPods.latestBatterySnapshot
    if (vitalsLiveMode) {
        vitalsSpanPillRects.clear()
        vitalsChartRect.setEmpty()
        val liveStripTop = modeTop + modeH + 6f * dp
        val liveStripH = 36f * dp
        vitalsBarTempRect.set(left + padX, liveStripTop, vitalsModalRect.right - padX, liveStripTop + liveStripH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(24, 255, 255, 255)
        canvas.drawRoundRect(vitalsBarTempRect, 7f * dp, 7f * dp, highlightPaint)

        val ramPct = if (snap.totalRamGb > 0.1) ((snap.usedRamGb / snap.totalRamGb) * 100).toInt().coerceIn(0, 100) else 0
        val tempStr = LightspeedCruiseHudPods.formatTemp(context, snap.tempC)
        val wattStr = snap.wattageStr
        val liveLine = "Temp $tempStr  ·  RAM $ramPct% (${String.format(java.util.Locale.US, "%.1f", snap.usedRamGb)}G)  ·  ${snap.levelPct}% ($wattStr)"
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 9.4f * dp
        textPaint.color = Color.WHITE
        val fm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth(liveLine, vitalsBarTempRect.width() - 16f * dp),
            vitalsBarTempRect.left + 8f * dp,
            vitalsBarTempRect.centerY() - (fm.descent + fm.ascent) * 0.5f,
            textPaint
        )
        return vitalsBarTempRect.bottom
    }

    // Span selector pills right beside Live|Span toggle
    val spanAreaLeft = vitalsSpanModePillRect.right + 8f * dp
    val spanAreaRight = vitalsModalRect.right - padX
    val spanGap = 3f * dp
    val spanW = ((spanAreaRight - spanAreaLeft) - spanGap * (VITALS_SPAN_OPTIONS.size - 1)) / VITALS_SPAN_OPTIONS.size
    val windowMs = VITALS_SPAN_OPTIONS.firstOrNull { it.first == vitalsModalSpanKey }?.second ?: (6L * 3_600_000L)

    val chartTop = modeTop + modeH + 6f * dp
    val chartH = 88f * dp
    vitalsChartRect.set(left + padX, chartTop, vitalsModalRect.right - padX, chartTop + chartH)
    val gLeft = vitalsChartRect.left + 8f * dp
    val gRight = vitalsChartRect.right - 8f * dp
    val gTop = vitalsChartRect.top + 18f * dp
    val gBot = vitalsChartRect.bottom - 18f * dp

    val history = LightspeedVitalsHistoryStore.getSamplesInWindow(context, windowMs)
    val lastTs = history.lastOrNull()?.timestampMs ?: 0L
    val cachedChart = vitalsChartCache?.takeIf {
        it.spanKey == vitalsModalSpanKey &&
            it.sampleCount == history.size &&
            it.lastSampleTs == lastTs &&
            it.gLeft == gLeft &&
            it.gRight == gRight
    } ?: run {
        val nowMs = System.currentTimeMillis()
        val availableSpanMsNow = LightspeedVitalsHistoryStore.getAvailableHistorySpanMs(context)
        val peakTempCNow = history.maxOfOrNull { it.tempC } ?: snap.tempC
        val avgRamMbNow = if (history.isNotEmpty()) history.map { it.ramUsedMb }.average().toInt()
        else (snap.usedRamGb * 1024).toInt()
        val topFgNow = history.map { it.foregroundPkg }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3)
            .joinToString(", ") { resolveVitalsAppLabel(context, it.key) }
            .ifBlank { "Current session" }
        val buckets = buildTimeAlignedBuckets(history, nowMs, windowMs, bucketCount = 16)
        val maxRam = (snap.totalRamGb * 1024.0).toFloat().coerceAtLeast(1024f)
        VitalsCachedChartData(
            spanKey = vitalsModalSpanKey,
            sampleCount = history.size,
            lastSampleTs = lastTs,
            gLeft = gLeft,
            gRight = gRight,
            gTop = gTop,
            gBot = gBot,
            availableSpanMs = availableSpanMsNow,
            peakTempC = peakTempCNow,
            avgRamMb = avgRamMbNow,
            topFgApps = topFgNow,
            buckets = buckets,
            maxRamMb = maxRam
        ).also { vitalsChartCache = it }
    }

    for ((idx, opt) in VITALS_SPAN_OPTIONS.withIndex()) {
        val (key, _) = opt
        val isSel = (vitalsModalSpanKey == key)
        val pLeft = spanAreaLeft + idx * (spanW + spanGap)
        val pRect = vitalsSpanPillRects.getOrPut(key) { RectF() }
        pRect.set(pLeft, modeTop, pLeft + spanW, modeTop + modeH)
        drawSeg(pRect, key, isSel)
    }

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(24, 255, 255, 255)
    canvas.drawRoundRect(vitalsChartRect, 8f * dp, 8f * dp, highlightPaint)

    val selectedBucket = cachedChart.buckets.getOrNull(vitalsSelectedBucketIndex)
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 8.8f * dp
    textPaint.color = Color.WHITE
    val headerLeft = if (selectedBucket != null && selectedBucket.sampleCount > 0) {
        val fmt = if (windowMs >= 24L * 3_600_000L) vitalsBucketDayFmt else vitalsBucketTimeFmt
        val tStr = fmt.format(java.util.Date(selectedBucket.startMs))
        "$tStr · ${LightspeedCruiseHudPods.formatTemp(context, selectedBucket.avgTempC)} · ${selectedBucket.avgRamMb}MB"
    } else {
        "Peak ${LightspeedCruiseHudPods.formatTemp(context, cachedChart.peakTempC)} · Avg ${cachedChart.avgRamMb}MB"
    }
    canvas.drawText(clipTextToWidth(headerLeft, vitalsChartRect.width() - 78f * dp), vitalsChartRect.left + 8f * dp, vitalsChartRect.top + 13f * dp, textPaint)

    textPaint.textAlign = Paint.Align.RIGHT
    textPaint.typeface = Typeface.DEFAULT
    textPaint.textSize = 8.2f * dp
    textPaint.color = Color.argb(185, 200, 212, 230)
    canvas.drawText("Tap bar", vitalsChartRect.right - 8f * dp, vitalsChartRect.top + 13f * dp, textPaint)

    // Interactive Samsung Battery Tracker-style vertical bucket bars
    val buckets = cachedChart.buckets
    if (buckets.isNotEmpty() && cachedChart.sampleCount > 0) {
        val barGap = 2.5f * dp
        val barW = ((gRight - gLeft) - barGap * (buckets.size - 1)) / buckets.size
        val barAreaH = (gBot - gTop).coerceAtLeast(10f * dp)
        for ((i, b) in buckets.withIndex()) {
            val bx = gLeft + i * (barW + barGap)
            val isSelBar = (i == vitalsSelectedBucketIndex)
            val norm = if (b.sampleCount > 0) (b.avgRamMb / cachedChart.maxRamMb).coerceIn(0.12f, 1f) else 0.06f
            val bh = barAreaH * norm
            vitalsBarTempRect.set(bx, gBot - bh, bx + barW, gBot)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = when {
                isSelBar -> accent
                b.sampleCount == 0 -> Color.argb(28, 255, 255, 255)
                else -> Color.argb(135, Color.red(accent), Color.green(accent), Color.blue(accent))
            }
            canvas.drawRoundRect(vitalsBarTempRect, 2.5f * dp, 2.5f * dp, highlightPaint)
        }
    } else {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = 9.2f * dp
        textPaint.color = Color.argb(170, 195, 208, 225)
        canvas.drawText("Collecting history samples...", vitalsChartRect.centerX(), (gTop + gBot) * 0.5f + 3f * dp, textPaint)
    }

    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.DEFAULT
    textPaint.textSize = 8.4f * dp
    textPaint.color = Color.argb(205, 200, 215, 235)
    val footerText = if (selectedBucket != null && selectedBucket.topFgPkg.isNotBlank()) {
        "Active in slot: ${resolveVitalsAppLabel(context, selectedBucket.topFgPkg)}"
    } else {
        "Active: ${cachedChart.topFgApps}"
    }
    canvas.drawText(clipTextToWidth(footerText, vitalsChartRect.width() - 16f * dp), vitalsChartRect.left + 8f * dp, vitalsChartRect.bottom - 5f * dp, textPaint)

    return vitalsChartRect.bottom
}

internal fun LightspeedCruiseOverlay.handleVitalsTaskManagerModalTouch(event: MotionEvent): Boolean {
    val x = event.x
    val y = event.y

    fun scrollFromRailY(touchY: Float) {
        if (vitalsModalMaxScroll <= 0f || vitalsFastRailRect.height() <= 1f) return
        if (vitalsActiveTabKey == "storage") {
            scrollStorageFromRailY(touchY)
            return
        }
        vitalsStorageDragY = touchY.coerceIn(vitalsFastRailRect.top, vitalsFastRailRect.bottom)
        vitalsModalScrollOffset = mapVitalsRailYToScroll(
            touchY = touchY,
            railTop = vitalsFastRailRect.top,
            railBot = vitalsFastRailRect.bottom,
            markers = vitalsStorageJumpMarkers,
            rowH = vitalsStorageRowH,
            maxScroll = vitalsModalMaxScroll
        ).coerceIn(0f, vitalsModalMaxScroll)
        invalidate()
    }

    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            vitalsModalScroller.forceFinished(true)
            vitalsVelocityTracker?.recycle()
            vitalsVelocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
            vitalsModalDraggingList = false
            touchDownX = x; touchDownY = y; lastTouchY = y
            if (vitalsCloseRect.contains(x, y) || !vitalsModalRect.contains(x, y)) {
                triggerHardwareHaptic(18, 80)
                closeVitalsTaskManagerModal()
                return true
            }
            val railSlop = 5f * resources.displayMetrics.density
            if (!vitalsInfoOpen && !vitalsFastRailRect.isEmpty &&
                x >= vitalsFastRailRect.left - railSlop &&
                x <= vitalsFastRailRect.right + railSlop &&
                y >= vitalsFastRailRect.top &&
                y <= vitalsFastRailRect.bottom
            ) {
                vitalsModalDraggingRail = true
                triggerHardwareHaptic(14, 70)
                scrollFromRailY(y)
                return true
            }
            return true
        }
        MotionEvent.ACTION_MOVE -> {
            vitalsVelocityTracker?.addMovement(event)
            if (vitalsModalDraggingRail) {
                scrollFromRailY(y)
                return true
            }
            val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
            if (!vitalsModalDraggingList) {
                if (hypot((x - touchDownX).toDouble(), (y - touchDownY).toDouble()) < touchSlop) {
                    return true
                }
                vitalsModalDraggingList = true
                lastTouchY = y
            }
            val dy = y - lastTouchY
            lastTouchY = y
            if (vitalsModalMaxScroll > 0f) {
                vitalsModalScrollOffset = (vitalsModalScrollOffset - dy).coerceIn(0f, vitalsModalMaxScroll)
                invalidate()
            }
            return true
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            vitalsVelocityTracker?.addMovement(event)
            if (vitalsModalDraggingRail) {
                vitalsModalDraggingRail = false
                vitalsModalDraggingList = false
                vitalsStorageDragY = -1f
                vitalsVelocityTracker?.recycle()
                vitalsVelocityTracker = null
                invalidate()
                return true
            }
            val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toDouble()
            val isTap = !vitalsModalDraggingList &&
                hypot((x - touchDownX).toDouble(), (y - touchDownY).toDouble()) < touchSlop
            vitalsModalDraggingList = false
            if (!isTap && event.actionMasked == MotionEvent.ACTION_UP && vitalsModalMaxScroll > 0f) {
                vitalsVelocityTracker?.let { vt ->
                    vt.computeCurrentVelocity(1000)
                    val vy = vt.yVelocity
                    val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
                    if (abs(vy) > minFling) {
                        vitalsModalScroller.fling(
                            0,
                            vitalsModalScrollOffset.toInt(),
                            0,
                            (-vy).toInt(),
                            0,
                            0,
                            0,
                            vitalsModalMaxScroll.toInt()
                        )
                        postInvalidateOnAnimation()
                    }
                }
            }
            vitalsVelocityTracker?.recycle()
            vitalsVelocityTracker = null
            if (isTap) {
                if (!vitalsInfoButtonRect.isEmpty && vitalsInfoButtonRect.contains(x, y)) {
                    triggerHardwareHaptic(16, 80)
                    vitalsInfoOpen = !vitalsInfoOpen
                    invalidate()
                    return true
                }
                if (vitalsInfoOpen && vitalsInfoCardRect.contains(x, y)) {
                    vitalsInfoOpen = false
                    invalidate()
                    return true
                }
                if (!vitalsLivePillRect.isEmpty && vitalsLivePillRect.contains(x, y)) {
                    triggerHardwareHaptic(16, 80)
                    vitalsLiveMode = true
                    vitalsSelectedBucketIndex = -1
                    invalidate()
                    return true
                }
                if (!vitalsSpanModePillRect.isEmpty && vitalsSpanModePillRect.contains(x, y)) {
                    triggerHardwareHaptic(16, 80)
                    vitalsLiveMode = false
                    invalidate()
                    return true
                }
                if (!vitalsLiveMode && !vitalsChartRect.isEmpty && vitalsChartRect.contains(x, y)) {
                    val cache = vitalsChartCache
                    if (cache != null && cache.buckets.isNotEmpty()) {
                        val frac = ((x - cache.gLeft) / (cache.gRight - cache.gLeft).coerceAtLeast(1f)).coerceIn(0f, 0.999f)
                        val idx = (frac * cache.buckets.size).toInt().coerceIn(0, cache.buckets.lastIndex)
                        triggerHardwareHaptic(14, 75)
                        vitalsSelectedBucketIndex = if (vitalsSelectedBucketIndex == idx) -1 else idx
                        invalidate()
                        return true
                    }
                }
                if (!vitalsSysFilterRect.isEmpty && vitalsSysFilterRect.contains(x, y)) {
                    triggerHardwareHaptic(16, 80)
                    vitalsShowSystemApps = !vitalsShowSystemApps
                    context.defaultPrefs().edit().putBoolean(
                        com.sbf.lightspeed.system.LightspeedPreferences.KEY_VITALS_SHOW_SYSTEM,
                        vitalsShowSystemApps
                    ).apply()
                    invalidate()
                    return true
                }
                if ((vitalsActiveTabKey == "cpu" || vitalsActiveTabKey == "wakelocks" || vitalsActiveTabKey == "ram") &&
                    !vitalsStorageRefreshPillRect.isEmpty && vitalsStorageRefreshPillRect.contains(x, y)
                ) {
                    triggerHardwareHaptic(16, 80)
                    switchVitalsTaskTab(vitalsActiveTabKey, forceRefresh = true)
                    return true
                }
                if (vitalsTempUnitToggleRect.contains(x, y)) {
                    triggerHardwareHaptic(16, 80)
                    LightspeedCruiseHudPods.toggleTempUnit(context)
                    invalidate()
                    return true
                }
                for ((key, rect) in vitalsSpanPillRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        vitalsModalSpanKey = key
                        vitalsSelectedBucketIndex = -1
                        invalidate()
                        return true
                    }
                }
                for ((gId, rect) in vitalsGroupTabRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(18, 90)
                        switchVitalsTaskTab(vitalsTargetTabForGroup(gId))
                        return true
                    }
                }
                for ((tKey, rect) in vitalsTabPillRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(18, 90)
                        switchVitalsTaskTab(tKey)
                        return true
                    }
                }
                if (vitalsActiveTabKey == "storage" && handleVitalsStorageTabTouch(x, y)) {
                    return true
                }
                if (vitalsActiveTabKey == "network" && handleVitalsNetworkTabTouch(x, y)) {
                    return true
                }
                if (vitalsActiveTabKey == "privacy" && handleVitalsPrivacyTabTouch(x, y, isLongPress = (event.eventTime - event.downTime) >= 400L)) {
                    return true
                }
                if (vitalsActiveTabKey == "oldapps" && handleVitalsOldAppsTabTouch(x, y)) {
                    return true
                }
                for ((sKey, rect) in vitalsTaskSortPillRects) {
                    if (rect.contains(x, y)) {
                        triggerHardwareHaptic(16, 80)
                        when (vitalsActiveTabKey) {
                            "cpu" -> vitalsCpuSortMode = sKey
                            "wakelocks" -> vitalsWakeSortMode = sKey
                            else -> vitalsRamSortBySwap = (sKey == "swap")
                        }
                        vitalsCachedMemApps = sortVitalsTaskEntries(
                            entries = vitalsCachedMemApps,
                            tabKey = vitalsActiveTabKey,
                            ramBySwap = vitalsRamSortBySwap,
                            cpuSortMode = vitalsCpuSortMode,
                            wakeSortMode = vitalsWakeSortMode
                        )
                        vitalsModalScroller.forceFinished(true)
                        vitalsModalScrollOffset = 0f
                        invalidate()
                        return true
                    }
                }
                for ((pkg, rect) in vitalsForceStopRects) {
                    if (rect.contains(x, y)) {
                        val label = vitalsCachedMemApps.firstOrNull { it.packageName == pkg }?.label ?: pkg
                        triggerHardwareHaptic(24, 120)
                        thread(name = "VitalsForceStop") {
                            val stopped = LightspeedVitalsHistoryStore.forceStopApp(
                                context = context,
                                packageName = pkg,
                                appLabel = label,
                                onBeforeStartSettings = {
                                    closeVitalsTaskManagerModal()
                                    dismissOverlay()
                                }
                            )
                            val updated = if (stopped) {
                                vitalsCachedMemApps.filterNot { it.packageName == pkg }
                            } else {
                                vitalsCachedMemApps
                            }
                            post {
                                vitalsCachedMemApps = updated
                                invalidate()
                            }
                        }
                        return true
                    }
                }
            }
            return true
        }
    }
    return true
}
