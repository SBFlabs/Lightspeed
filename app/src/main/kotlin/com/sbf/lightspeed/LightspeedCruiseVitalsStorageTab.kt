package com.sbf.lightspeed

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.math.max

private const val STORAGE_FLASH_DURATION_MS = 1400L
private var vitalsStoragePendingUninstallPkg: String? = null
private val vitalsStorageAppUninstallRects = LinkedHashMap<String, RectF>()
private val vitalsStorageConfirmInstantRect = RectF()
private val vitalsStorageConfirmPromptRect = RectF()
private val vitalsStorageCancelRect = RectF()

internal fun LightspeedCruiseOverlay.applyStorageFilterAndSort(
    persistPrefs: Boolean = false,
    preserveScroll: Boolean = false
) {
    if (persistPrefs) {
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_VITALS_STORAGE_SORT_KEY, vitalsStorageSortKey)
            .putBoolean(LightspeedPreferences.KEY_VITALS_STORAGE_SORT_REVERSED, vitalsStorageSortReversed)
            .putString(LightspeedPreferences.KEY_VITALS_STORAGE_VOLUME_FILTER, vitalsStorageVolumeFilter)
            .putBoolean(LightspeedPreferences.KEY_VITALS_STORAGE_SHOW_SYSTEM, vitalsStorageShowSystemApps)
            .apply()
    }
    vitalsFilteredStorageApps = LightspeedStorageAnalyzer.filterAndSort(
        entries = vitalsAllStorageApps,
        volumeFilter = vitalsStorageVolumeFilter,
        sortKey = vitalsStorageSortKey,
        reversed = vitalsStorageSortReversed
    )
    if (!preserveScroll) {
        vitalsModalScrollOffset = 0f
    }
}

internal fun LightspeedCruiseOverlay.scheduleVitalsStorageScanTickerIfNeeded() {
    if (vitalsStorageTickerActive || !isVitalsModalOpen || vitalsActiveTabKey != "storage") return
    val now = SystemClock.uptimeMillis()
    val hasActiveFlash = now < vitalsStorageSumFlashUntilMs ||
        vitalsStorageNewlyResolvedMs.values.any { now - it < STORAGE_FLASH_DURATION_MS }
    if (!vitalsStorageScanning && !hasActiveFlash) return

    vitalsStorageTickerActive = true
    postDelayed({
        vitalsStorageTickerActive = false
        val innerNow = SystemClock.uptimeMillis()
        vitalsStorageNewlyResolvedMs.entries.removeAll { innerNow - it.value >= STORAGE_FLASH_DURATION_MS }
        if (isVitalsModalOpen && vitalsActiveTabKey == "storage") {
            invalidate()
        }
    }, 110L)
}

internal fun LightspeedCruiseOverlay.scrollStorageFromRailY(touchY: Float) {
    if (vitalsModalMaxScroll <= 0f || vitalsFastRailRect.height() <= 1f) return
    vitalsStorageDragY = touchY.coerceIn(vitalsFastRailRect.top, vitalsFastRailRect.bottom)
    val markers = vitalsStorageJumpMarkers
    val rowH = vitalsStorageRowH
    val targetScroll = mapVitalsRailYToScroll(
        touchY = touchY,
        railTop = vitalsFastRailRect.top,
        railBot = vitalsFastRailRect.bottom,
        markers = markers,
        rowH = rowH,
        maxScroll = vitalsModalMaxScroll
    )
    vitalsModalScrollOffset = targetScroll.coerceIn(0f, vitalsModalMaxScroll)
    invalidate()
}

internal fun LightspeedCruiseOverlay.drawVitalsStorageTabContent(
    canvas: Canvas,
    startTop: Float,
    padX: Float,
    modalW: Float,
    accent: Int,
    dp: Float
) {
    val nowMs = SystemClock.uptimeMillis()
    val ar = Color.red(accent)
    val ag = Color.green(accent)
    val ab = Color.blue(accent)

    vitalsStorageVolumePillRects.clear()
    vitalsStorageSystemPillRect.setEmpty()
    vitalsStorageSortPillRects.clear()
    vitalsStorageAppInfoRects.clear()
    vitalsForceStopRects.clear()
    vitalsStorageJumpMarkers.clear()
    vitalsStorageSdHealthInfoRect.setEmpty()

    // Row 1: Summary Total + [ALL | INT | SD] + Refresh [↻]
    val volRowTop = startTop + 4f * dp
    val volRowH = 26f * dp
    val totalSumBytes = vitalsFilteredStorageApps.sumOf { it.totalBytes.coerceAtLeast(0L) }
    if (vitalsStorageScanning && vitalsStoragePrevSummarySum in 0L until totalSumBytes) {
        vitalsStorageSumFlashUntilMs = nowMs + 700L
    }
    vitalsStoragePrevSummarySum = totalSumBytes
    val isSumFlashing = nowMs < vitalsStorageSumFlashUntilMs
    val cacheAge = if (vitalsStorageScanning) null else LightspeedStorageAnalyzer.getCacheAgeLabel()
    val baseSummary = "${vitalsFilteredStorageApps.size} APPS · ${LightspeedStorageAnalyzer.formatBytesCompact(totalSumBytes)}"
    val summaryText = if (cacheAge != null) "$baseSummary · $cacheAge" else baseSummary

    val pkgChanges = LightspeedStorageAnalyzer.getPendingPackageChangesSummary()
    val hasChanges = pkgChanges.count > 0
    val isRedUrgent = pkgChanges.count >= 3 || pkgChanges.removedCount > 0 || pkgChanges.addedCount > 0
    val (sr, sg, sb) = when {
        isRedUrgent -> Triple(239, 68, 68)
        hasChanges -> Triple(245, 158, 11)
        else -> Triple(ar, ag, ab)
    }
    val statusAccent = if (hasChanges) Color.rgb(sr, sg, sb) else accent

    val showVolPills = hasExternalStorageVolume()
    val refreshW = if (hasChanges) 42f * dp else 28f * dp
    val sysW = 34f * dp
    val volPillW = 32f * dp
    val volPillGap = 3f * dp
    val volGroupW = if (showVolPills) {
        LightspeedStorageAnalyzer.VOLUME_OPTIONS.size * volPillW +
            (LightspeedStorageAnalyzer.VOLUME_OPTIONS.size - 1) * volPillGap
    } else {
        0f
    }
    val right = vitalsModalRect.right
    val left = vitalsModalRect.left
    val refreshLeft = right - padX - refreshW
    val sysLeft = refreshLeft - 4f * dp - sysW
    val volGroupLeft = if (showVolPills) sysLeft - 4f * dp - volGroupW else sysLeft

    vitalsStorageRefreshPillRect.set(refreshLeft, volRowTop, refreshLeft + refreshW, volRowTop + volRowH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(if (hasChanges) 72 else 46, sr, sg, sb)
    canvas.drawRoundRect(vitalsStorageRefreshPillRect, 6f * dp, 6f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = if (hasChanges) 1.15f * dp else 0.9f * dp
    highlightPaint.color = Color.argb(if (hasChanges) 235 else 165, sr, sg, sb)
    canvas.drawRoundRect(vitalsStorageRefreshPillRect, 6f * dp, 6f * dp, highlightPaint)
    var fm = textPaint.fontMetrics
    if (hasChanges) {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 10.8f * dp
        textPaint.color = statusAccent
        fm = textPaint.fontMetrics
        val cntLabel = "${pkgChanges.count}"
        val cntW = textPaint.measureText(cntLabel)
        val iconR = 4.6f * dp
        val gap = 4.0f * dp
        val startX = vitalsStorageRefreshPillRect.centerX() - (cntW + gap + iconR * 2f) * 0.5f
        canvas.drawText(cntLabel, startX, vitalsStorageRefreshPillRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
        LightspeedHudVectorIcons.drawVectorRefresh(
            canvas = canvas,
            cx = startX + cntW + gap + iconR,
            cy = vitalsStorageRefreshPillRect.centerY(),
            r = iconR,
            color = statusAccent,
            strokeW = 1.45f * dp
        )
    } else {
        LightspeedHudVectorIcons.drawVectorRefresh(
            canvas = canvas,
            cx = vitalsStorageRefreshPillRect.centerX(),
            cy = vitalsStorageRefreshPillRect.centerY(),
            r = 5.2f * dp,
            color = statusAccent,
            strokeW = 1.55f * dp
        )
    }

    // [SYS] System Apps filter pill (default OFF to keep scans fast and focused on user apps)
    vitalsStorageSystemPillRect.set(sysLeft, volRowTop, sysLeft + sysW, volRowTop + volRowH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = if (vitalsStorageShowSystemApps) Color.argb(215, ar, ag, ab) else Color.argb(38, 255, 255, 255)
    canvas.drawRoundRect(vitalsStorageSystemPillRect, 6f * dp, 6f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.85f * dp
    highlightPaint.color = if (vitalsStorageShowSystemApps) accent else Color.argb(72, 255, 255, 255)
    canvas.drawRoundRect(vitalsStorageSystemPillRect, 6f * dp, 6f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 9.2f * dp
    textPaint.color = if (vitalsStorageShowSystemApps) Color.BLACK else Color.WHITE
    fm = textPaint.fontMetrics
    canvas.drawText("SYS", vitalsStorageSystemPillRect.centerX(), vitalsStorageSystemPillRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

    val maxSummaryW = (volGroupLeft - (left + padX) - 6f * dp).coerceAtLeast(48f * dp)
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    textPaint.textSize = 10.6f * dp
    textPaint.color = if (isSumFlashing) Color.rgb(74, 222, 128) else Color.rgb(34, 211, 238)
    fm = textPaint.fontMetrics
    val clippedSummary = clipTextToWidth(summaryText, maxSummaryW)
    canvas.drawText(clippedSummary, left + padX, volRowTop + volRowH * 0.5f - ((fm.descent + fm.ascent) / 2f), textPaint)

    if (showVolPills) {
        for ((idx, opt) in LightspeedStorageAnalyzer.VOLUME_OPTIONS.withIndex()) {
            val (vKey, vLabel) = opt
            val isSel = (vitalsStorageVolumeFilter == vKey)
            val pLeft = volGroupLeft + idx * (volPillW + volPillGap)
            val pRect = RectF(pLeft, volRowTop, pLeft + volPillW, volRowTop + volRowH)
            vitalsStorageVolumePillRects[vKey] = pRect

            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = if (isSel) Color.argb(215, ar, ag, ab) else Color.argb(38, 255, 255, 255)
            canvas.drawRoundRect(pRect, 6f * dp, 6f * dp, highlightPaint)
            highlightPaint.style = Paint.Style.STROKE
            highlightPaint.strokeWidth = 0.85f * dp
            highlightPaint.color = if (isSel) accent else Color.argb(72, 255, 255, 255)
            canvas.drawRoundRect(pRect, 6f * dp, 6f * dp, highlightPaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 9.4f * dp
            textPaint.color = if (isSel) Color.BLACK else Color.WHITE
            fm = textPaint.fontMetrics
            canvas.drawText(vLabel, pRect.centerX(), pRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
        }
    }

    // Row 2: Sort Selector Pills [TOTAL | APP | DATA | CACHE | UPD | INST] + Reverse Toggle [↓ / ↑]
    val sortRowTop = volRowTop + volRowH + 6f * dp
    val sortRowH = 25f * dp
    val revW = 30f * dp
    val sortGap = 3.5f * dp
    val sortAvailW = (modalW - padX * 2f - revW - sortGap).coerceAtLeast(120f * dp)
    val sortPillW = (sortAvailW - sortGap * (LightspeedStorageAnalyzer.SORT_OPTIONS.size - 1)) / LightspeedStorageAnalyzer.SORT_OPTIONS.size

    for ((idx, opt) in LightspeedStorageAnalyzer.SORT_OPTIONS.withIndex()) {
        val (sKey, sLabel) = opt
        val isSel = (vitalsStorageSortKey == sKey)
        val sLeft = left + padX + idx * (sortPillW + sortGap)
        val sRect = RectF(sLeft, sortRowTop, sLeft + sortPillW, sortRowTop + sortRowH)
        vitalsStorageSortPillRects[sKey] = sRect

        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = if (isSel) Color.argb(215, ar, ag, ab) else Color.argb(36, 255, 255, 255)
        canvas.drawRoundRect(sRect, 5f * dp, 5f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.8f * dp
        highlightPaint.color = if (isSel) accent else Color.argb(65, 255, 255, 255)
        canvas.drawRoundRect(sRect, 5f * dp, 5f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = (sortPillW / 5.4f).coerceIn(8.2f * dp, 9.6f * dp)
        textPaint.color = if (isSel) Color.BLACK else Color.WHITE
        fm = textPaint.fontMetrics
        canvas.drawText(sLabel, sRect.centerX(), sRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
    }

    val revLeft = right - padX - revW
    vitalsStorageReversePillRect.set(revLeft, sortRowTop, revLeft + revW, sortRowTop + sortRowH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(58, ar, ag, ab)
    canvas.drawRoundRect(vitalsStorageReversePillRect, 5f * dp, 5f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.9f * dp
    highlightPaint.color = accent
    canvas.drawRoundRect(vitalsStorageReversePillRect, 5f * dp, 5f * dp, highlightPaint)
    LightspeedHudVectorIcons.drawVectorArrow(
        canvas = canvas,
        cx = vitalsStorageReversePillRect.centerX(),
        cy = vitalsStorageReversePillRect.centerY(),
        r = 5.0f * dp,
        direction = if (vitalsStorageSortReversed) 1 else 0,
        color = Color.WHITE,
        strokeW = 1.6f * dp
    )

    var curListTop = sortRowTop + sortRowH + 7f * dp

    // Volume Capacity & SD Mount-Health Telemetry Strip
    val batSnap = LightspeedCruiseHudPods.latestBatterySnapshot
    if (batSnap.totalIntBytes > 0L || batSnap.totalIntGb > 0 || batSnap.externalStorage != null) {
        val ext = batSnap.externalStorage
        val intUsedPct = if (batSnap.totalIntBytes > 0L) {
            ((batSnap.usedIntBytes * 100L) / batSnap.totalIntBytes).toInt().coerceIn(0, 100)
        } else if (batSnap.totalIntGb > 0) {
            ((batSnap.usedIntGb * 100) / batSnap.totalIntGb).coerceIn(0, 100)
        } else 0
        val intFreeEst = if (batSnap.freeIntBytes > 0L) batSnap.freeIntBytes else batSnap.freeIntGb.toLong() * 1024L * 1024L * 1024L
        val intFreeStr = LightspeedCruiseHudPods.formatStorageSize(batSnap.freeIntBytes, batSnap.freeIntGb)
        val intColor = internalStorageColor(intUsedPct, intFreeEst, 1f)

        val stripH = if (ext != null) 34f * dp else 20f * dp
        val stripRect = RectF(left + padX, curListTop, right - padX, curListTop + stripH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(30, 255, 255, 255)
        canvas.drawRoundRect(stripRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.8f * dp
        highlightPaint.color = Color.argb(80, Color.red(intColor), Color.green(intColor), Color.blue(intColor))
        canvas.drawRoundRect(stripRect, 6f * dp, 6f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textPaint.textSize = 9.0f * dp
        textPaint.color = intColor
        val intText = "INT: $intUsedPct% USED · $intFreeStr FREE"
        canvas.drawText(clipTextToWidth(intText, stripRect.width() - 14f * dp), stripRect.left + 7f * dp, stripRect.top + 13f * dp, textPaint)

        if (ext != null) {
            val extUsedPct = if (ext.totalBytes > 0L) ((ext.usedBytes * 100L) / ext.totalBytes).toInt().coerceIn(0, 100)
            else if (ext.totalGb > 0) ((ext.usedGb * 100) / ext.totalGb).coerceIn(0, 100) else 0
            val extColor = sdStorageColor(extUsedPct, estimateExtFreeBytes(ext), ext.healthState, 1f)
            val sdHealthTag = sdHealthDisplayTag(ext.healthState)
            val sdText = if (ext.totalBytes > 0L || ext.totalGb > 0) {
                val sdFreeStr = LightspeedCruiseHudPods.formatStorageSize(ext.freeBytes, ext.freeGb)
                "${ext.label}: $extUsedPct% USED · $sdFreeStr FREE · $sdHealthTag"
            } else {
                "${ext.label} STATUS: $sdHealthTag"
            }
            val badgeSize = 13f * dp
            val textLeft = stripRect.left + 7f * dp
            val maxSdW = (stripRect.width() - 14f * dp - badgeSize - 6f * dp).coerceAtLeast(40f * dp)
            val clippedSd = clipTextToWidth(sdText, maxSdW)
            val sdBaseline = stripRect.top + 28f * dp
            val sdFm = textPaint.fontMetrics
            textPaint.color = extColor
            canvas.drawText(clippedSd, textLeft, sdBaseline, textPaint)

            val drawnSdW = textPaint.measureText(clippedSd)
            val badgeCx = (textLeft + drawnSdW + 5f * dp + badgeSize * 0.5f)
                .coerceAtMost(stripRect.right - 7f * dp - badgeSize * 0.5f)
            val badgeCy = sdBaseline + ((sdFm.ascent + sdFm.descent) * 0.5f)
            vitalsStorageSdHealthInfoRect.set(
                badgeCx - badgeSize * 0.5f,
                badgeCy - badgeSize * 0.5f,
                badgeCx + badgeSize * 0.5f,
                badgeCy + badgeSize * 0.5f
            )

            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = if (showVitalsSdHealthInfo) Color.argb(95, Color.red(extColor), Color.green(extColor), Color.blue(extColor))
            else Color.argb(38, Color.red(extColor), Color.green(extColor), Color.blue(extColor))
            canvas.drawCircle(badgeCx, badgeCy, badgeSize * 0.5f, highlightPaint)
            highlightPaint.style = Paint.Style.STROKE
            highlightPaint.strokeWidth = 0.8f * dp
            highlightPaint.color = Color.argb(175, Color.red(extColor), Color.green(extColor), Color.blue(extColor))
            canvas.drawCircle(badgeCx, badgeCy, badgeSize * 0.5f, highlightPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 8.5f * dp
            textPaint.color = extColor
            val fmBadge = textPaint.fontMetrics
            canvas.drawText("!", badgeCx, badgeCy - ((fmBadge.descent + fmBadge.ascent) * 0.5f), textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
        curListTop += stripH + 6f * dp

        if (ext != null && showVitalsSdHealthInfo) {
            val boxW = (right - padX) - (left + padX)
            val textMaxW = (boxW - 12f * dp).coerceAtLeast(60f * dp)
            val line1 = "HEALTHY = mounted R/W · READ-ONLY = write-locked · CORRUPT = unmountable · CHECKING = scan"
            val line2 = "Read offline via StorageManager volumes + Environment mount state + StatFs capacity checks."

            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 8.2f * dp
            val wrapped1 = wrapHudBubbleLines(line1, textPaint, textMaxW)
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = 7.8f * dp
            val wrapped2 = wrapHudBubbleLines(line2, textPaint, textMaxW)

            val step1 = 11.2f * dp
            val step2 = 10.6f * dp
            val infoH = (10f * dp) + (wrapped1.size * step1) + (3f * dp) + (wrapped2.size * step2) + (4f * dp)
            val infoBox = RectF(left + padX, curListTop, right - padX, curListTop + infoH)
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(30, ar, ag, ab)
            canvas.drawRoundRect(infoBox, 6f * dp, 6f * dp, highlightPaint)
            highlightPaint.style = Paint.Style.STROKE
            highlightPaint.strokeWidth = 0.75f * dp
            highlightPaint.color = Color.argb(95, ar, ag, ab)
            canvas.drawRoundRect(infoBox, 6f * dp, 6f * dp, highlightPaint)

            var yLine = infoBox.top + 13f * dp
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 8.2f * dp
            textPaint.color = Color.argb(238, 232, 244, 255)
            for (ln in wrapped1) {
                canvas.drawText(ln, infoBox.left + 6f * dp, yLine, textPaint)
                yLine += step1
            }
            yLine += 2f * dp
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = 7.8f * dp
            textPaint.color = Color.argb(195, 200, 215, 235)
            for (ln in wrapped2) {
                canvas.drawText(ln, infoBox.left + 6f * dp, yLine, textPaint)
                yLine += step2
            }
            curListTop += infoH + 6f * dp
        }
    }

    // Unmistakable Live Scanning Progress Telemetry Strip
    val animStep = ((nowMs / 280L) % 4L).toInt()
    val animDots = when (animStep) {
        0 -> ""
        1 -> "."
        2 -> ".."
        else -> "..."
    }
    if (vitalsStorageScanning && vitalsStorageScanTotal > 0) {
        val scanBannerH = 26f * dp
        val scanRect = RectF(left + padX, curListTop, right - padX, curListTop + scanBannerH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(40, 34, 211, 238)
        canvas.drawRoundRect(scanRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.85f * dp
        highlightPaint.color = Color.argb(145, 34, 211, 238)
        canvas.drawRoundRect(scanRect, 6f * dp, 6f * dp, highlightPaint)

        val dotPulseAlpha = if ((nowMs / 320L) % 2L == 0L) 255 else 115
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(dotPulseAlpha, 74, 222, 128)
        canvas.drawCircle(scanRect.left + 11f * dp, scanRect.top + 10f * dp, 3.5f * dp, highlightPaint)

        val scanPct = ((vitalsStorageScanDone * 100f) / vitalsStorageScanTotal.coerceAtLeast(1)).toInt().coerceIn(0, 100)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textPaint.textSize = 9.5f * dp
        textPaint.color = Color.rgb(34, 211, 238)
        canvas.drawText(
            "SCANNING DATA & CACHE · $vitalsStorageScanDone/${vitalsStorageScanTotal} ($scanPct%)$animDots",
            scanRect.left + 19f * dp,
            scanRect.top + 13.5f * dp,
            textPaint
        )

        val barLeft = scanRect.left + 8f * dp
        val barRight = scanRect.right - 8f * dp
        val barTop = scanRect.bottom - 7.5f * dp
        val barBot = scanRect.bottom - 3.5f * dp
        val frac = (vitalsStorageScanDone.toFloat() / vitalsStorageScanTotal.toFloat()).coerceIn(0.03f, 1f)
        highlightPaint.color = Color.argb(48, 255, 255, 255)
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBot), 2f * dp, 2f * dp, highlightPaint)
        highlightPaint.color = Color.rgb(34, 211, 238)
        val fillRight = barLeft + (barRight - barLeft) * frac
        canvas.drawRoundRect(RectF(barLeft, barTop, fillRight, barBot), 2f * dp, 2f * dp, highlightPaint)
        curListTop += scanBannerH + 6f * dp
    }

    // Usage Access Prompt Banner when Usage Stats is denied
    if (!vitalsHasUsageAccessForStorage) {
        val bannerH = 26f * dp
        vitalsStoragePermBannerRect.set(left + padX, curListTop, right - padX, curListTop + bannerH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(46, 245, 158, 11)
        canvas.drawRoundRect(vitalsStoragePermBannerRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.85f * dp
        highlightPaint.color = Color.rgb(245, 158, 11)
        canvas.drawRoundRect(vitalsStoragePermBannerRect, 6f * dp, 6f * dp, highlightPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 9.0f * dp
        textPaint.color = Color.rgb(245, 158, 11)
        fm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth("! TAP FOR USAGE ACCESS (SHOWS DATA & CACHE SIZES)", vitalsStoragePermBannerRect.width() - 10f * dp),
            vitalsStoragePermBannerRect.centerX(),
            vitalsStoragePermBannerRect.centerY() - ((fm.descent + fm.ascent) / 2f),
            textPaint
        )
        curListTop += bannerH + 6f * dp
    } else {
        vitalsStoragePermBannerRect.setEmpty()
    }

    if (!vitalsStorageScanning && hasChanges) {
        val chgH = 23f * dp
        vitalsStorageChangeBannerRect.set(left + padX, curListTop, right - padX, curListTop + chgH)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(44, sr, sg, sb)
        canvas.drawRoundRect(vitalsStorageChangeBannerRect, 6f * dp, 6f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.85f * dp
        highlightPaint.color = statusAccent
        canvas.drawRoundRect(vitalsStorageChangeBannerRect, 6f * dp, 6f * dp, highlightPaint)

        val parts = mutableListOf<String>()
        if (pkgChanges.updatedCount > 0) parts.add("${pkgChanges.updatedCount} UPD")
        if (pkgChanges.addedCount > 0) parts.add("${pkgChanges.addedCount} NEW")
        if (pkgChanges.removedCount > 0) parts.add("${pkgChanges.removedCount} REM")
        val detail = parts.joinToString(" · ").ifEmpty { "${pkgChanges.count} CHANGED" }
        val chgMsg = if (pkgChanges.deltaSyncedCount > 0 && pkgChanges.deltaSyncedCount >= pkgChanges.count) {
            "$detail (LIVE DELTA SYNCED) · TAP HERE FOR FULL RESCAN"
        } else {
            "$detail SINCE LAST SCAN · TAP TO REFRESH"
        }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 9.2f * dp
        textPaint.color = statusAccent
        fm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth(chgMsg, vitalsStorageChangeBannerRect.width() - 12f * dp),
            vitalsStorageChangeBannerRect.centerX(),
            vitalsStorageChangeBannerRect.centerY() - ((fm.descent + fm.ascent) / 2f),
            textPaint
        )
        curListTop += chgH + 6f * dp
    } else {
        vitalsStorageChangeBannerRect.setEmpty()
    }

    // List + Size-Tier Quick-Jump Rail
    val railW = 34f * dp
    val railGap = 5f * dp
    val listLeft = left + padX
    val listRight = right - padX - railW - railGap
    val listBottom = vitalsModalRect.bottom - 10f * dp
    val listH = (listBottom - curListTop).coerceAtLeast(48f * dp)

    val rowH = 58f * dp
    vitalsStorageRowH = rowH
    val totalContentH = vitalsFilteredStorageApps.size * rowH
    vitalsModalMaxScroll = max(0f, totalContentH - listH)
    vitalsModalScrollOffset = vitalsModalScrollOffset.coerceIn(0f, vitalsModalMaxScroll)

    val railLeft = listRight + railGap
    vitalsFastRailRect.set(railLeft, curListTop, right - padX, listBottom)
    val rawMarkers = LightspeedStorageAnalyzer.buildJumpMarkers(
        vitalsFilteredStorageApps,
        vitalsStorageSortKey,
        vitalsStorageSortReversed
    )
    vitalsStorageJumpMarkers.addAll(
        drawVitalsNumberedJumpRail(
            canvas = canvas,
            railRect = vitalsFastRailRect,
            rawMarkers = rawMarkers,
            scrollOffset = vitalsModalScrollOffset,
            maxScroll = vitalsModalMaxScroll,
            rowH = rowH,
            itemCount = vitalsFilteredStorageApps.size,
            accent = accent,
            dp = dp,
            highlightPaint = highlightPaint,
            textPaint = textPaint
        )
    )

    val listLayerCount = canvas.saveLayer(listLeft, curListTop, listRight, listBottom, null)
    canvas.clipRect(listLeft, curListTop, listRight, listBottom)
    if (vitalsModalLoadingApps && vitalsAllStorageApps.isEmpty()) {
        drawVitalsLoadingRadar(
            canvas = canvas,
            centerX = (listLeft + listRight) * 0.5f,
            centerY = curListTop + (listBottom - curListTop) * 0.42f,
            accent = accent,
            scanMsg = "SCANNING INSTALLED APP STORAGE...",
            textPaint = textPaint,
            highlightPaint = highlightPaint
        )
    } else if (vitalsFilteredStorageApps.isEmpty()) {
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 11.2f * dp
        textPaint.color = Color.rgb(245, 158, 11)
        val emptyTitle = if (vitalsStorageVolumeFilter == "SD") {
            "NO ANDROID APPS ON SD VOLUME"
        } else {
            "NO MATCHING APPS IN THIS VOLUME"
        }
        canvas.drawText(emptyTitle, (listLeft + listRight) * 0.5f, curListTop + 36f * dp, textPaint)
        if (vitalsStorageVolumeFilter == "SD") {
            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = 9.8f * dp
            textPaint.color = Color.argb(185, 200, 220, 245)
            canvas.drawText(
                "Tap ALL or INT above for installed apps",
                (listLeft + listRight) * 0.5f,
                curListTop + 56f * dp,
                textPaint
            )
        }
    } else {
        val iconPx = (28f * dp).toInt().coerceAtLeast(1)
        val iconDstRect = RectF()
        val iconBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        vitalsStorageAppUninstallRects.clear()
        vitalsStorageConfirmInstantRect.setEmpty()
        vitalsStorageConfirmPromptRect.setEmpty()
        vitalsStorageCancelRect.setEmpty()
        var curY = curListTop - vitalsModalScrollOffset
        for (entry in vitalsFilteredStorageApps) {
            val rRect = RectF(listLeft, curY, listRight, curY + rowH - 5f * dp)
            if (rRect.bottom >= curListTop && rRect.top <= listBottom) {
                if (vitalsStoragePendingUninstallPkg == entry.packageName) {
                    // Morphed inline Uninstall confirmation row: INSTANT (Shizuku) | PROMPT (Android) | X
                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = Color.argb(46, 239, 68, 68)
                    canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)
                    highlightPaint.style = Paint.Style.STROKE
                    highlightPaint.strokeWidth = 1.0f * dp
                    highlightPaint.color = Color.argb(175, 239, 68, 68)
                    canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)

                    val iconSize = 24f * dp
                    val iconTop = rRect.centerY() - iconSize * 0.5f
                    val iconLeft = rRect.left + 8f * dp
                    getVitalsRowBitmap(entry.packageName, iconPx)?.let { bmp ->
                        iconDstRect.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
                        canvas.drawBitmap(bmp, null, iconDstRect, iconBmpPaint)
                    }

                    val shizukuReady = com.sbf.lightspeed.system.ElevatedTaskCloser.isShizukuActive
                    val btnH = 24f * dp
                    val cancelW = 28f * dp
                    val promptW = if (shizukuReady) 54f * dp else 68f * dp
                    vitalsStorageCancelRect.set(
                        rRect.right - cancelW - 6f * dp,
                        rRect.centerY() - btnH * 0.5f,
                        rRect.right - 6f * dp,
                        rRect.centerY() + btnH * 0.5f
                    )
                    vitalsStorageConfirmPromptRect.set(
                        vitalsStorageCancelRect.left - promptW - 5f * dp,
                        rRect.centerY() - btnH * 0.5f,
                        vitalsStorageCancelRect.left - 5f * dp,
                        rRect.centerY() + btnH * 0.5f
                    )
                    var buttonsLeft = vitalsStorageConfirmPromptRect.left
                    if (shizukuReady) {
                        val instantW = 58f * dp
                        vitalsStorageConfirmInstantRect.set(
                            vitalsStorageConfirmPromptRect.left - instantW - 5f * dp,
                            rRect.centerY() - btnH * 0.5f,
                            vitalsStorageConfirmPromptRect.left - 5f * dp,
                            rRect.centerY() + btnH * 0.5f
                        )
                        buttonsLeft = vitalsStorageConfirmInstantRect.left
                    }

                    textPaint.textAlign = Paint.Align.CENTER
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.textSize = 8.6f * dp
                    fm = textPaint.fontMetrics

                    if (shizukuReady) {
                        highlightPaint.style = Paint.Style.FILL
                        highlightPaint.color = Color.argb(205, 220, 38, 38)
                        canvas.drawRoundRect(vitalsStorageConfirmInstantRect, 5.5f * dp, 5.5f * dp, highlightPaint)
                        textPaint.color = Color.WHITE
                        canvas.drawText(
                            "INSTANT",
                            vitalsStorageConfirmInstantRect.centerX(),
                            vitalsStorageConfirmInstantRect.centerY() - ((fm.descent + fm.ascent) / 2f),
                            textPaint
                        )
                    }

                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = if (shizukuReady) Color.argb(56, ar, ag, ab) else Color.argb(195, 220, 38, 38)
                    canvas.drawRoundRect(vitalsStorageConfirmPromptRect, 5.5f * dp, 5.5f * dp, highlightPaint)
                    if (shizukuReady) {
                        highlightPaint.style = Paint.Style.STROKE
                        highlightPaint.strokeWidth = 0.8f * dp
                        highlightPaint.color = accent
                        canvas.drawRoundRect(vitalsStorageConfirmPromptRect, 5.5f * dp, 5.5f * dp, highlightPaint)
                    }
                    textPaint.color = if (shizukuReady) accent else Color.WHITE
                    canvas.drawText(
                        if (shizukuReady) "PROMPT" else "UNINSTALL",
                        vitalsStorageConfirmPromptRect.centerX(),
                        vitalsStorageConfirmPromptRect.centerY() - ((fm.descent + fm.ascent) / 2f),
                        textPaint
                    )

                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = Color.argb(42, 255, 255, 255)
                    canvas.drawRoundRect(vitalsStorageCancelRect, 5.5f * dp, 5.5f * dp, highlightPaint)
                    highlightPaint.style = Paint.Style.STROKE
                    highlightPaint.strokeWidth = 0.8f * dp
                    highlightPaint.color = Color.argb(130, 220, 230, 245)
                    canvas.drawRoundRect(vitalsStorageCancelRect, 5.5f * dp, 5.5f * dp, highlightPaint)
                    LightspeedHudVectorIcons.drawVectorClose(
                        canvas = canvas,
                        cx = vitalsStorageCancelRect.centerX(),
                        cy = vitalsStorageCancelRect.centerY(),
                        r = 3.8f * dp,
                        color = Color.WHITE,
                        strokeW = 1.4f * dp
                    )

                    val txtLeft = iconLeft + iconSize + 7f * dp
                    val maxPromptW = (buttonsLeft - txtLeft - 6f * dp).coerceAtLeast(32f * dp)
                    textPaint.textAlign = Paint.Align.LEFT
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.textSize = 10.6f * dp
                    textPaint.color = Color.WHITE
                    canvas.drawText(
                        clipTextToWidth(entry.label, maxPromptW),
                        txtLeft,
                        rRect.centerY() - ((fm.descent + fm.ascent) / 2f),
                        textPaint
                    )
                    curY += rowH
                    continue
                }

                val resolvedAt = vitalsStorageNewlyResolvedMs[entry.packageName]
                val flashFraction = if (resolvedAt != null) {
                    (1f - (nowMs - resolvedAt).toFloat() / STORAGE_FLASH_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                } else 0f

                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = if (flashFraction > 0f) {
                    Color.argb((28 + (38 * flashFraction).toInt()), 34, 211, 238)
                } else {
                    Color.argb(26, 255, 255, 255)
                }
                canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)
                if (flashFraction > 0f) {
                    highlightPaint.style = Paint.Style.STROKE
                    highlightPaint.strokeWidth = 1.0f * dp
                    highlightPaint.color = Color.argb((180 * flashFraction).toInt(), 74, 222, 128)
                    canvas.drawRoundRect(rRect, 7f * dp, 7f * dp, highlightPaint)
                }

                val iconSize = 28f * dp
                val iconTop = rRect.centerY() - iconSize * 0.5f
                val iconLeft = rRect.left + 8f * dp
                getVitalsRowBitmap(entry.packageName, iconPx)?.let { bmp ->
                    iconDstRect.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
                    canvas.drawBitmap(bmp, null, iconDstRect, iconBmpPaint)
                }

                // Row 1 Right action pills: [DEL] + [INFO] aligned to top half so Row 2 subtext gets full width
                val infoW = 38f * dp
                val infoH = 19f * dp
                val row1BtnTop = rRect.top + 5f * dp
                val infoRect = RectF(
                    rRect.right - infoW - 7f * dp,
                    row1BtnTop,
                    rRect.right - 7f * dp,
                    row1BtnTop + infoH
                )
                vitalsStorageAppInfoRects[entry.packageName] = RectF(infoRect)
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(40, ar, ag, ab)
                canvas.drawRoundRect(infoRect, 5f * dp, 5f * dp, highlightPaint)
                highlightPaint.style = Paint.Style.STROKE
                highlightPaint.strokeWidth = 0.8f * dp
                highlightPaint.color = accent
                canvas.drawRoundRect(infoRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.DEFAULT_BOLD
                textPaint.textSize = 8.4f * dp
                textPaint.color = accent
                fm = textPaint.fontMetrics
                canvas.drawText("INFO", infoRect.centerX(), infoRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)

                var rightControlsLeft = infoRect.left
                if (!entry.isSystemApp && entry.packageName != context.packageName) {
                    val delW = 34f * dp
                    val delRect = RectF(
                        infoRect.left - delW - 4.5f * dp,
                        row1BtnTop,
                        infoRect.left - 4.5f * dp,
                        row1BtnTop + infoH
                    )
                    vitalsStorageAppUninstallRects[entry.packageName] = RectF(delRect)
                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = Color.argb(38, 239, 68, 68)
                    canvas.drawRoundRect(delRect, 5f * dp, 5f * dp, highlightPaint)
                    highlightPaint.style = Paint.Style.STROKE
                    highlightPaint.strokeWidth = 0.8f * dp
                    highlightPaint.color = Color.argb(185, 248, 113, 113)
                    canvas.drawRoundRect(delRect, 5f * dp, 5f * dp, highlightPaint)
                    textPaint.color = Color.rgb(248, 113, 113)
                    canvas.drawText("DEL", delRect.centerX(), delRect.centerY() - ((fm.descent + fm.ascent) / 2f), textPaint)
                    rightControlsLeft = delRect.left
                }

                // Line 1 Right: Primary Metric
                val primaryMetric = when (vitalsStorageSortKey) {
                    "app" -> "APP ${LightspeedStorageAnalyzer.formatBytesCompact(entry.appBytes)}"
                    "data" -> if (entry.isStatsResolved) "DATA ${LightspeedStorageAnalyzer.formatBytesCompact(entry.userDataBytes)}" else "DATA$animDots"
                    "cache" -> if (entry.isStatsResolved) "CACH ${LightspeedStorageAnalyzer.formatBytesCompact(entry.cacheBytes)}" else "CACH$animDots"
                    "updated" -> LightspeedStorageAnalyzer.formatDateShort(entry.lastUpdateTime)
                    "installed" -> LightspeedStorageAnalyzer.formatDateShort(entry.firstInstallTime)
                    else -> {
                        val sizeStr = LightspeedStorageAnalyzer.formatBytesCompact(entry.totalBytes)
                        if (entry.isStatsResolved) sizeStr else "~$sizeStr$animDots"
                    }
                }
                textPaint.textAlign = Paint.Align.RIGHT
                textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textPaint.textSize = 11.4f * dp
                textPaint.color = when {
                    !entry.isStatsResolved -> Color.rgb(245, 180, 60)
                    flashFraction > 0.2f -> Color.rgb(74, 222, 128)
                    else -> accent
                }
                val metricX = rightControlsLeft - 6f * dp
                val metricW = textPaint.measureText(primaryMetric)
                canvas.drawText(primaryMetric, metricX, rRect.top + 19.5f * dp, textPaint)

                // Line 1 Left: App Name
                val txtLeft = iconLeft + iconSize + 8f * dp
                val maxTitleW = (metricX - metricW - txtLeft - 6f * dp).coerceAtLeast(36f * dp)
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.DEFAULT_BOLD
                textPaint.textSize = 12.4f * dp
                textPaint.color = Color.WHITE
                canvas.drawText(clipTextToWidth(entry.label, maxTitleW), txtLeft, rRect.top + 19.5f * dp, textPaint)

                // Line 2: Storage & Date Breakdown
                val volSuffix = if (entry.isOnExternalStorage) " · SD" else if (showVolPills) " · INT" else ""
                val sysSuffix = if (entry.isSystemApp) " · SYS" else ""
                val detailStr = if (vitalsStorageSortKey == "updated" || vitalsStorageSortKey == "installed") {
                    "UPD ${LightspeedStorageAnalyzer.formatDateShort(entry.lastUpdateTime)} · INST ${LightspeedStorageAnalyzer.formatDateShort(entry.firstInstallTime)} · ${LightspeedStorageAnalyzer.formatBytesCompact(entry.totalBytes)}$volSuffix$sysSuffix"
                } else if (!entry.isStatsResolved) {
                    "APK ${LightspeedStorageAnalyzer.formatBytesCompact(entry.appBytes)} · SIZING DATA/CACHE$animDots$volSuffix$sysSuffix"
                } else {
                    "APK ${LightspeedStorageAnalyzer.formatBytesCompact(entry.appBytes)} · DAT ${LightspeedStorageAnalyzer.formatBytesCompact(entry.userDataBytes)} · CAC ${LightspeedStorageAnalyzer.formatBytesCompact(entry.cacheBytes)}$volSuffix$sysSuffix"
                }
                textPaint.typeface = Typeface.MONOSPACE
                textPaint.textSize = 9.4f * dp
                textPaint.color = if (!entry.isStatsResolved) {
                    Color.rgb(245, 185, 75)
                } else {
                    Color.argb(215, 200, 220, 245)
                }
                val maxDetailW = (rRect.right - txtLeft - 8f * dp).coerceAtLeast(48f * dp)
                canvas.drawText(clipTextToWidth(detailStr, maxDetailW), txtLeft, rRect.top + 38.5f * dp, textPaint)
            }
            curY += rowH
        }
    }
    LightspeedHudVectorIcons.applyScrollEdgeFeathering(
        canvas = canvas,
        left = listLeft,
        top = curListTop,
        right = listRight,
        bottom = listBottom,
        scrollOffset = vitalsModalScrollOffset,
        maxScroll = vitalsModalMaxScroll,
        featherTopPx = 18f * dp,
        featherBottomPx = 20f * dp,
        density = dp,
        seed = 8202
    )
    canvas.restoreToCount(listLayerCount)

    // Floating Size-Tier Scrub Callout Bubble while dragging the rail
    if (vitalsModalDraggingRail && vitalsFilteredStorageApps.isNotEmpty()) {
        val idx = (vitalsModalScrollOffset / rowH.coerceAtLeast(1f)).toInt().coerceIn(0, vitalsFilteredStorageApps.lastIndex)
        val app = vitalsFilteredStorageApps[idx]
        val metricStr = when (vitalsStorageSortKey) {
            "updated" -> LightspeedStorageAnalyzer.formatDateShort(app.lastUpdateTime)
            "installed" -> LightspeedStorageAnalyzer.formatDateShort(app.firstInstallTime)
            else -> LightspeedStorageAnalyzer.formatBytesCompact(LightspeedStorageAnalyzer.metricBytesForSort(app, vitalsStorageSortKey))
        }
        drawVitalsScrubLoupeBubble(
            canvas = canvas,
            listRight = listRight,
            railRect = vitalsFastRailRect,
            dragY = vitalsStorageDragY,
            primaryText = metricStr,
            secondaryLabel = app.label,
            accent = accent,
            dp = dp
        )
    }

    scheduleVitalsStorageScanTickerIfNeeded()
}

internal fun LightspeedCruiseOverlay.clipTextToWidth(text: String, maxWidth: Float): String {
    if (textPaint.measureText(text) <= maxWidth) return text
    var s = text
    while (s.length > 3 && textPaint.measureText("$s..") > maxWidth) {
        s = s.dropLast(1)
    }
    return "$s.."
}

internal fun LightspeedCruiseOverlay.handleVitalsStorageTabTouch(x: Float, y: Float): Boolean {
    if ((!vitalsStorageRefreshPillRect.isEmpty && vitalsStorageRefreshPillRect.contains(x, y)) ||
        (!vitalsStorageChangeBannerRect.isEmpty && vitalsStorageChangeBannerRect.contains(x, y))
    ) {
        triggerHardwareHaptic(18, 90)
        LightspeedStorageAnalyzer.clearCache()
        switchVitalsTaskTab("storage", forceRefresh = true)
        return true
    }
    if (!vitalsStorageSystemPillRect.isEmpty && vitalsStorageSystemPillRect.contains(x, y)) {
        triggerHardwareHaptic(16, 80)
        vitalsStorageShowSystemApps = !vitalsStorageShowSystemApps
        context.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_VITALS_STORAGE_SHOW_SYSTEM, vitalsStorageShowSystemApps)
            .apply()
        switchVitalsTaskTab("storage", forceRefresh = false)
        return true
    }
    for ((vKey, rect) in vitalsStorageVolumePillRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            vitalsStorageVolumeFilter = vKey
            applyStorageFilterAndSort(persistPrefs = true)
            invalidate()
            return true
        }
    }
    for ((sKey, rect) in vitalsStorageSortPillRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            if (vitalsStorageSortKey == sKey) {
                vitalsStorageSortReversed = !vitalsStorageSortReversed
            } else {
                vitalsStorageSortKey = sKey
                vitalsStorageSortReversed = false
            }
            applyStorageFilterAndSort(persistPrefs = true)
            invalidate()
            return true
        }
    }
    if (!vitalsStorageReversePillRect.isEmpty && vitalsStorageReversePillRect.contains(x, y)) {
        triggerHardwareHaptic(16, 80)
        vitalsStorageSortReversed = !vitalsStorageSortReversed
        applyStorageFilterAndSort(persistPrefs = true)
        invalidate()
        return true
    }
    if (!vitalsStorageSdHealthInfoRect.isEmpty) {
        val sdDp = resources.displayMetrics.density
        val hit = RectF(vitalsStorageSdHealthInfoRect).apply { inset(-6f * sdDp, -6f * sdDp) }
        if (hit.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            showVitalsSdHealthInfo = !showVitalsSdHealthInfo
            invalidate()
            return true
        }
    }
    if (!vitalsStoragePermBannerRect.isEmpty && vitalsStoragePermBannerRect.contains(x, y)) {
        triggerHardwareHaptic(20, 100)
        closeVitalsTaskManagerModal()
        dismissOverlay()
        com.sbf.lightspeed.system.LightspeedPermissionIntents.openUsageAccessSettings(context)
        return true
    }
    val pendingPkg = vitalsStoragePendingUninstallPkg
    if (pendingPkg != null) {
        if (!vitalsStorageConfirmInstantRect.isEmpty && vitalsStorageConfirmInstantRect.contains(x, y)) {
            triggerHardwareHaptic(24, 120)
            vitalsStoragePendingUninstallPkg = null
            if (com.sbf.lightspeed.system.ElevatedTaskCloser.isShizukuActive &&
                com.sbf.lightspeed.system.ShellArgGuard.isPackage(pendingPkg)
            ) {
                vitalsAllStorageApps = vitalsAllStorageApps.filterNot { it.packageName == pendingPkg }
                applyStorageFilterAndSort(preserveScroll = true)
                invalidate()
                java.util.concurrent.Executors.newSingleThreadExecutor().execute {
                    try {
                        val proc = com.sbf.lightspeed.system.ElevatedTaskCloser.execShizukuArgv(
                            "pm", "uninstall", "--user", "0", pendingPkg
                        )
                        proc?.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                        proc?.destroy()
                    } catch (_: Exception) {}
                }
            }
            return true
        }
        if (!vitalsStorageConfirmPromptRect.isEmpty && vitalsStorageConfirmPromptRect.contains(x, y)) {
            triggerHardwareHaptic(22, 110)
            vitalsStoragePendingUninstallPkg = null
            closeVitalsTaskManagerModal()
            dismissOverlay()
            try {
                val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pendingPkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
            return true
        }
        vitalsStoragePendingUninstallPkg = null
        triggerHardwareHaptic(14, 70)
        invalidate()
        return true
    }
    for ((pkg, rect) in vitalsStorageAppUninstallRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(18, 90)
            vitalsStoragePendingUninstallPkg = pkg
            invalidate()
            return true
        }
    }
    for ((pkg, rect) in vitalsStorageAppInfoRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            LightspeedStorageAnalyzer.markPackageInspected(pkg)
            closeVitalsTaskManagerModal()
            dismissOverlay()
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
            return true
        }
    }
    return false
}
