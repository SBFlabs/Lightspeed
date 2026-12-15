package com.sbf.lightspeed

import com.sbf.lightspeed.system.lsString

import com.sbf.lightspeed.R

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.resolveCanvasPalette
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.defaultPrefs
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val stScratchRect = RectF()
private val stCountdownPillRect = RectF()
private val stCountdownClipPath = android.graphics.Path()

/** Cruise HUD Screen Time & 24h Countdown Timeline widget renderer (split from LightspeedCruiseHudWidgetsDrawVitals.kt). */
internal fun LightspeedCruiseOverlay.drawScreenTimeHudWidget(
    canvas: Canvas,
    bounds: RectF,
    catId: String,
    accent: Int,
    density: Float,
    alpha: Float,
    slotIndex: Int = 1
) {
    val span = LightspeedCruiseHudPods.getTimeSpan(context, catId, slotIndex)
    val scope = LightspeedCruiseHudPods.getTimeScope(context, catId, slotIndex)
    val spanLabel = LightspeedCruiseHudPods.timeSpanChipLabel(span)
    val scopeLabel = LightspeedCruiseHudPods.TIME_SCOPE_OPTIONS.firstOrNull { it.first == scope }?.second ?: "DEVICE"
    val hasAccess = LightspeedUsageStats.hasUsageAccess(context)
    val remoteSnapshots = if (hasAccess) {
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getRemoteScreenTimeSnapshots(context)
    } else {
        emptyList()
    }
    val deviceFilter = if (remoteSnapshots.isNotEmpty()) {
        LightspeedCruiseHudPods.getScreenTimeDeviceFilter(context, catId, slotIndex)
    } else {
        "this"
    }
    val deviceFilterRect = vitalsRectForSlot(screenTimeDeviceFilterRects, slotIndex)
    val headerDeviceFilterChip = if (hasAccess && remoteSnapshots.isNotEmpty()) {
        LightspeedCruiseHudPods.getScreenTimeDeviceFilterLabel(context, deviceFilter)
    } else {
        null
    }

    screenTimeInfoSpanToken = span
    // Top Header with Main Widget Caption, [THIS DEVICE] [SPAN] [SCOPE] pills & Info Badge
    drawWidgetChipHeader(
        canvas = canvas,
        bounds = bounds,
        widgetTitle = com.sbf.lightspeed.system.lsString(R.string.hud_screen_time).ifBlank { "SCREEN TIME" },
        primaryChip = "SCOPE: $scopeLabel",
        secondaryChip = lsString(R.string.hud_span_chip, spanLabel),
        tertiaryChip = headerDeviceFilterChip,
        tertiaryRectOut = deviceFilterRect,
        accent = accent,
        density = density,
        alpha = alpha,
        showInfoBadge = true,
        infoBadgeWarn = isScreenTimeSpanPartial(context, span),
        slotIndex = slotIndex
    )

    val wellbeingBtnRect = vitalsRectForSlot(screenTimeWellbeingBtnRects, slotIndex)
    if (!hasAccess) {
        wellbeingBtnRect.setEmpty()
        deviceFilterRect.setEmpty()
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 12.5f * density
        textPaint.color = Color.WHITE
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.hud_st_telemetry).ifBlank { "SCREEN TIME TELEMETRY" }, bounds.centerX(), bounds.centerY() - 4f * density, textPaint)
        textPaint.typeface = overlayTypeface(isBold = false)
        textPaint.textSize = 10f * density
        textPaint.color = accent
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.hud_st_grant).ifBlank { "TAP CARD TO GRANT USAGE STATS ACCESS" }, bounds.centerX(), bounds.centerY() + 14f * density, textPaint)
        return
    }

    val ignoredPkgs = LightspeedCruiseHudPods.getScreenTimeIgnoredPackages(context)
    val localUsageMap = LightspeedCruiseHudPods.getUsageMap(span)
    val localTotalMs = when (scope) {
        "sec" -> cachedApps.filterNot { it.packageName in ignoredPkgs }.sumOf { localUsageMap[it.packageName] ?: 0L }
        else -> localUsageMap.entries.filterNot { it.key in ignoredPkgs }.sumOf { it.value }
    }
    val prefs = context.defaultPrefs()
    val filteredRemoteSnapshots = remoteSnapshots.map { snap ->
        val devIgnored = com.sbf.lightspeed.system.ScreenTimeExclusions.effectiveIgnoredForDevice(
            context = context,
            prefs = prefs,
            deviceId = snap.deviceId,
            fallbackLocal = snap.localIgnoredPackages
        )
        if (devIgnored.isEmpty()) snap
        else {
            val nextTop = snap.topApps.filterKeys { it !in devIgnored }
            val nextSpans = snap.spans.mapValues { (_, b) ->
                val ft = b.topApps.filterKeys { it !in devIgnored }
                b.copy(totalForegroundMs = ft.values.sum(), topApps = ft)
            }
            snap.copy(
                totalForegroundMs = nextTop.values.sum(),
                topApps = nextTop,
                spans = nextSpans
            )
        }
    }
    val (totalMs, usageMap) = when {
        deviceFilter == "this" -> localTotalMs to localUsageMap
        deviceFilter == "all" -> {
            val localDeviceId = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getOrCreateDeviceId(context)
            val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
            val localSnap = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.buildDailyScreenTimeSnapshot(
                deviceId = localDeviceId,
                dateKey = dateKey,
                usageByPackage = if (scope == "sec") {
                    val secPkgs = cachedApps.map { it.packageName }.toSet()
                    localUsageMap.filterKeys { it in secPkgs }
                } else {
                    localUsageMap
                },
                ignoredPackages = ignoredPkgs,
                updatedAtMs = System.currentTimeMillis(),
                maxApps = 100
            )
            com.sbf.lightspeed.system.sync.SafSyncMergeLogic.aggregateScreenTimeSnapshots(
                snapshots = listOf(localSnap) + filteredRemoteSnapshots,
                ignoredPackages = ignoredPkgs,
                spanKey = span
            )
        }
        else -> {
            val targetId = deviceFilter.removePrefix("dev:")
            val targetSnap = filteredRemoteSnapshots.firstOrNull { it.deviceId == targetId }
            if (targetSnap != null) {
                com.sbf.lightspeed.system.sync.SafSyncMergeLogic.aggregateScreenTimeSnapshots(
                    snapshots = listOf(targetSnap),
                    ignoredPackages = ignoredPkgs,
                    spanKey = span
                )
            } else {
                localTotalMs to localUsageMap
            }
        }
    }

    val totalStr = LightspeedCruiseHudPods.flipDigitsIfActive(
        LightspeedCruiseHudPods.formatDurationSpan(totalMs),
        seedOffset = 1
    )

    // Left Column: Big Total, Live Local Date, & Scope/Span
    val rightColLeft = bounds.left + (bounds.width() * 0.42f)
    val leftColX = bounds.left + 14f * density
    val leftColMaxW = (rightColLeft - leftColX - 8f * density).coerceAtLeast(36f * density)
    val calNow = Calendar.getInstance()
    val localDateStr = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(calNow.time)
    val wkAccent = HudContrastGuard.ensureMinimumContrastArgb(
        foregroundArgb = accent,
        backgroundArgb = HudContrastGuard.DARK_HUD_BACKDROP_ARGB,
        minRatio = HudContrastGuard.DEFAULT_MIN_CONTRAST_RATIO
    )
    val rawSecondaryTone = DeckThemeManager.getSnapshot(context).resolveCanvasPalette(context).secondaryAccentArgb
    val mutedGaugeAccent = HudContrastGuard.ensureMinimumContrastArgb(
        foregroundArgb = rawSecondaryTone,
        backgroundArgb = HudContrastGuard.DARK_HUD_BACKDROP_ARGB,
        minRatio = HudContrastGuard.DEFAULT_MIN_CONTRAST_RATIO
    )

    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = overlayTypeface(isBold = true)
    val baseHeroSize = 18.5f * density
    textPaint.textSize = baseHeroSize
    val heroMeasuredW = textPaint.measureText(totalStr)
    if (heroMeasuredW > leftColMaxW && heroMeasuredW > 0f) {
        textPaint.textSize = (baseHeroSize * (leftColMaxW / heroMeasuredW)).coerceAtLeast(11.5f * density)
    }
    textPaint.color = Color.WHITE
    canvas.drawText(totalStr, leftColX, bounds.top + 50f * density, textPaint)

    textPaint.typeface = overlayTypeface(isBold = false)
    textPaint.textSize = 9.0f * density
    textPaint.color = accent
    val sourceTag = if (deviceFilter != "this") {
        lsString(R.string.hud_src_synced).ifBlank { "SYNCED" }
    } else {
        LightspeedCruiseHudPods.getUsageSourceTag(span)
    }
    val dateLine = if (sourceTag != null) "$localDateStr · $sourceTag" else localDateStr
    canvas.drawText(clipTextToWidth(dateLine, leftColMaxW), leftColX, bounds.top + 63f * density, textPaint)

    textPaint.textSize = 9.2f * density
    textPaint.color = Color.argb(215, 200, 220, 245)
    val scopeDesc = when {
        deviceFilter != "this" -> headerDeviceFilterChip ?: lsString(R.string.hud_total_device)
        scope == "sec" -> lsString(R.string.hud_this_sector)
        else -> lsString(R.string.hud_total_device)
    }
    canvas.drawText(clipTextToWidth("$scopeDesc · $spanLabel", leftColMaxW), leftColX, bounds.top + 74f * density, textPaint)

    val progressStartTop = bounds.top + 80f * density

    // Calendar progression gauges (DAY / WK / MO / YR) + Ignore Apps button in left 1/3 column
    val dayRatio = ((calNow.get(Calendar.HOUR_OF_DAY) * 60f + calNow.get(Calendar.MINUTE)) / (24f * 60f)).coerceIn(0.02f, 1f)
    val wkMode = LightspeedCruiseHudPods.getWeekCycleMode(context)
    val wkRatio = LightspeedCruiseHudPods.computeWeekProgressRatio(calNow, wkMode)
    val daysInMoNow = calNow.getActualMaximum(Calendar.DAY_OF_MONTH).coerceAtLeast(28)
    val moRatio = (((calNow.get(Calendar.DAY_OF_MONTH) - 1) * 24f + calNow.get(Calendar.HOUR_OF_DAY)) / (daysInMoNow * 24f)).coerceIn(0.02f, 1f)
    val daysInYrNow = calNow.getActualMaximum(Calendar.DAY_OF_YEAR).coerceAtLeast(365)
    val yrRatio = (((calNow.get(Calendar.DAY_OF_YEAR) - 1) * 24f + calNow.get(Calendar.HOUR_OF_DAY)) / (daysInYrNow * 24f)).coerceIn(0.02f, 1f)

    val leftBotLimit = bounds.bottom - 33f * density
    val ignoreBtnH = 16.5f * density
    val ignoreBtnRect = vitalsRectForSlot(screenTimeIgnoreBtnRects, slotIndex)
    val wkBarRect = vitalsRectForSlot(screenTimeWkBarRects, slotIndex)
    wkBarRect.setEmpty()
    val availLeftH = leftBotLimit - progressStartTop
    if (availLeftH >= 20f * density) {
        val btnTop = leftBotLimit - ignoreBtnH
        ignoreBtnRect.set(leftColX, btnTop, leftColX + leftColMaxW, leftBotLimit)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb((38 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawRoundRect(ignoreBtnRect, 4.5f * density, 4.5f * density, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.8f * density
        highlightPaint.color = Color.argb((95 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawRoundRect(ignoreBtnRect, 4.5f * density, 4.5f * density, highlightPaint)

        val ignoreLabel = if (ignoredPkgs.isEmpty()) "IGNORE APPS" else "IGNORED (${ignoredPkgs.size})"
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 7.4f * density
        textPaint.color = accent
        val igFm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth(ignoreLabel, leftColMaxW - 6f * density),
            ignoreBtnRect.centerX(),
            ignoreBtnRect.centerY() - ((igFm.descent + igFm.ascent) / 2f),
            textPaint
        )

        val gaugesAvailH = (btnTop - 4f * density) - progressStartTop
        val gauges = if (gaugesAvailH >= 46f * density) {
            listOf("DAY" to dayRatio, "WK" to wkRatio, "MO" to moRatio, "YR" to yrRatio)
        } else if (gaugesAvailH >= 32f * density) {
            listOf("WK" to wkRatio, "MO" to moRatio, "YR" to yrRatio)
        } else if (gaugesAvailH >= 18f * density) {
            listOf("MO" to moRatio, "YR" to yrRatio)
        } else {
            emptyList()
        }
        if (gauges.isNotEmpty()) {
            val rowStep = (gaugesAvailH / gauges.size).coerceAtMost(15f * density)
            val labelW = 22f * density
            val pctW = 22f * density
            val gBarLeft = leftColX + labelW
            val gBarRight = (leftColX + leftColMaxW - pctW).coerceAtLeast(gBarLeft + 14f * density)
            val gBarH = 3.6f * density
            for ((idx, pair) in gauges.withIndex()) {
                val (gLabel, ratio) = pair
                val cy = progressStartTop + idx * rowStep + rowStep * 0.5f
                if (gLabel == "WK") {
                    wkBarRect.set(leftColX, cy - rowStep * 0.5f, leftColX + leftColMaxW, cy + rowStep * 0.5f)
                }
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.typeface = Typeface.MONOSPACE
                textPaint.textSize = 7.2f * density
                textPaint.color = Color.argb(210, 200, 220, 245)
                val gFm = textPaint.fontMetrics
                val baseY = cy - ((gFm.descent + gFm.ascent) / 2f)
                canvas.drawText(gLabel, leftColX, baseY, textPaint)

                val bTop = cy - gBarH * 0.5f
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(42, 255, 255, 255)
                stScratchRect.set(gBarLeft, bTop, gBarRight, bTop + gBarH)
                canvas.drawRoundRect(stScratchRect, 1.8f * density, 1.8f * density, highlightPaint)
                val barAccent = if (gLabel == "WK") wkAccent else mutedGaugeAccent
                highlightPaint.color = barAccent
                val fillW = ((gBarRight - gBarLeft) * ratio).coerceAtLeast(2.5f * density)
                stScratchRect.set(gBarLeft, bTop, gBarLeft + fillW, bTop + gBarH)
                canvas.drawRoundRect(stScratchRect, 1.8f * density, 1.8f * density, highlightPaint)

                textPaint.textAlign = Paint.Align.RIGHT
                textPaint.textSize = 7.0f * density
                textPaint.color = barAccent
                canvas.drawText("${(ratio * 100f).toInt()}%", leftColX + leftColMaxW, baseY, textPaint)
            }
        }
    } else {
        ignoreBtnRect.setEmpty()
    }

    // Right Column: Scrollable apps breakdown with proportional bars
    // Lock right edge of WELLBEING, scrollbar, and header '!' badge on one aligned vertical line.
    val rightMarginRight = bounds.right - 11f * density

    val candidateApps = if (scope == "sec") cachedApps else dataBridge.getAllApps()
    val allScopedApps = if (deviceFilter == "this") {
        candidateApps
            .filterNot { it.packageName in ignoredPkgs }
            .map { it to (usageMap[it.packageName] ?: 0L) }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }
            .map { it.first.label to it.second }
    } else {
        val labelByPkg = candidateApps.associate { it.packageName to it.label }
        usageMap.entries
            .asSequence()
            .filter { (pkg, ms) -> ms > 0L && pkg !in ignoredPkgs }
            .sortedByDescending { it.value }
            .map { (pkg, ms) ->
                val label = labelByPkg[pkg] ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                label to ms
            }
            .toList()
    }

    val listTop = bounds.top + 47f * density
    val listBottom = bounds.bottom - 33f * density
    val listH = listBottom - listTop
    val itemH = 21.5f * density
    val totalAppsH = allScopedApps.size * itemH
    screenTimeAppsMaxScroll = kotlin.math.max(0f, totalAppsH - listH)
    screenTimeAppsScrollOffset = screenTimeAppsScrollOffset.coerceIn(0f, screenTimeAppsMaxScroll)

    val sbW = 2.5f * density
    val rightColRight = if (screenTimeAppsMaxScroll > 0f) {
        rightMarginRight - sbW - 4.5f * density
    } else {
        rightMarginRight
    }
    val barW = rightColRight - rightColLeft

    val wbPillW = 60f * density
    val wbPillH = 12.5f * density
    val wbPillTop = bounds.top + 30.5f * density
    val wbPillLeft = rightMarginRight - wbPillW
    wellbeingBtnRect.set(wbPillLeft, wbPillTop, rightMarginRight, wbPillTop + wbPillH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb((34 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(wellbeingBtnRect, 4f * density, 4f * density, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.7f * density
    highlightPaint.color = Color.argb((95 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(wellbeingBtnRect, 4f * density, 4f * density, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.MONOSPACE
    textPaint.textSize = 7.0f * density
    textPaint.color = accent
    val wbFm = textPaint.fontMetrics
    canvas.drawText("WELLBEING ↗", wellbeingBtnRect.centerX(), wellbeingBtnRect.centerY() - ((wbFm.descent + wbFm.ascent) / 2f), textPaint)

    val listHeader = if (allScopedApps.size > 2) "APPS (${allScopedApps.size}) · SCROLL" else "TOP APPS"
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = overlayTypeface(isBold = true)
    textPaint.textSize = 9.6f * density
    textPaint.color = accent
    val maxListHdrW = (wbPillLeft - rightColLeft - 6f * density).coerceAtLeast(36f * density)
    canvas.drawText(clipTextToWidth(listHeader, maxListHdrW), rightColLeft, bounds.top + 40f * density, textPaint)

    if (allScopedApps.isEmpty()) {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = overlayTypeface(isBold = false)
        textPaint.textSize = 10.4f * density
        textPaint.color = Color.argb(150, 200, 220, 245)
        canvas.drawText(com.sbf.lightspeed.system.lsString(R.string.hud_st_no_usage).ifBlank { "NO USAGE LOGGED" }, rightColLeft, bounds.top + 60f * density, textPaint)
    } else {
        val listLayerCount = canvas.saveLayer(rightColLeft - 4f * density, listTop - 1f * density, rightColRight + 4f * density, listBottom, null)
        canvas.clipRect(rightColLeft - 4f * density, listTop - 1f * density, rightColRight + 4f * density, listBottom)
        canvas.save()
        canvas.translate(0f, -screenTimeAppsScrollOffset)

        var rowY = listTop + 11.5f * density
        var appIdx = 0
        val barMaxMs = allScopedApps.maxOfOrNull { it.second }?.takeIf { it > 0L } ?: totalMs
        for ((appLabel, ms) in allScopedApps) {
            val appDurStr = LightspeedCruiseHudPods.flipDigitsIfActive(
                LightspeedCruiseHudPods.formatDurationSpan(ms),
                seedOffset = 10 + appIdx
            )
            appIdx++
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.typeface = Typeface.MONOSPACE
            textPaint.textSize = 10.6f * density
            textPaint.color = accent
            val durW = textPaint.measureText(appDurStr)
            canvas.drawText(appDurStr, rightColRight, rowY, textPaint)

            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = overlayTypeface(isBold = true)
            textPaint.textSize = 11.0f * density
            textPaint.color = Color.WHITE
            val maxNameW = (rightColRight - durW - rightColLeft - 6f * density).coerceAtLeast(28f * density)
            canvas.drawText(clipTextToWidth(appLabel, maxNameW), rightColLeft, rowY, textPaint)

            // Progress bar scaled relative to the top visible (non-ignored) app
            val barRatio = if (barMaxMs > 0L) (ms.toFloat() / barMaxMs).coerceIn(0.04f, 1f) else 0.04f
            val barTop = rowY + 3.5f * density
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(40, 255, 255, 255)
            stScratchRect.set(rightColLeft, barTop, rightColRight, barTop + 4.2f * density)
            canvas.drawRoundRect(stScratchRect, 2f * density, 2f * density, highlightPaint)
            highlightPaint.color = accent
            stScratchRect.set(rightColLeft, barTop, rightColLeft + (barW * barRatio), barTop + 4.2f * density)
            canvas.drawRoundRect(stScratchRect, 2f * density, 2f * density, highlightPaint)

            rowY += itemH
        }
        canvas.restore()
        LightspeedHudVectorIcons.applyScrollEdgeFeathering(
            canvas = canvas,
            left = rightColLeft - 4f * density,
            top = listTop - 1f * density,
            right = rightColRight + 4f * density,
            bottom = listBottom,
            scrollOffset = screenTimeAppsScrollOffset,
            maxScroll = screenTimeAppsMaxScroll,
            featherTopPx = 14f * density,
            featherBottomPx = 16f * density,
            density = density,
            seed = 7171
        )
        canvas.restoreToCount(listLayerCount)

        // Sleek scrollbar indicator aligned flush with WELLBEING and '!' above it
        if (screenTimeAppsMaxScroll > 0f) {
            val sbX = rightMarginRight - sbW
            val sbRatio = (listH / totalAppsH).coerceIn(0.15f, 0.8f)
            val thumbH = listH * sbRatio
            val thumbY = listTop + ((screenTimeAppsScrollOffset / screenTimeAppsMaxScroll) * (listH - thumbH))
            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = Color.argb(60, 255, 255, 255)
            stScratchRect.set(sbX, listTop, sbX + sbW, listBottom)
            canvas.drawRoundRect(stScratchRect, 1.5f * density, 1.5f * density, highlightPaint)
            highlightPaint.color = accent
            stScratchRect.set(sbX, thumbY, sbX + sbW, thumbY + thumbH)
            canvas.drawRoundRect(stScratchRect, 1.5f * density, 1.5f * density, highlightPaint)
        }
    }

    // Bottom Target Countdown Pill (supports Manual + Next Calendar Event, Unified or Per-Widget)
    val now = System.currentTimeMillis()
    val resolvedCountdown = com.sbf.lightspeed.system.LightspeedCalendarCountdownEngine.resolveDisplayCountdownDetails(
        context = context,
        catId = catId,
        slotIndex = slotIndex
    )
    val cdTitle = resolvedCountdown?.title ?: "TARGET"
    val cdTargetMs = resolvedCountdown?.targetMs ?: 0L
    val cdProgress = resolvedCountdown?.progressFraction ?: 0f
    val hasActiveCountdown = resolvedCountdown != null && cdTargetMs > now

    val pillH = 23f * density
    val pillY = bounds.bottom - pillH - 4f * density
    val pillW = bounds.width() - 18f * density
    val pillRect = stCountdownPillRect.apply {
        set(bounds.centerX() - pillW / 2f, pillY, bounds.centerX() + pillW / 2f, pillY + pillH)
    }
    val pillCorner = 4f * density

    // Base pill track
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb((28 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(pillRect, pillCorner, pillCorner, highlightPaint)

    // Subtle theme-matched horizontal progress fill bar behind the event title & remaining time (manual targets only)
    if (hasActiveCountdown && !resolvedCountdown.isCalendarEvent && cdProgress > 0.005f) {
        val fillRight = pillRect.left + (pillRect.width() * cdProgress.coerceIn(0f, 1f))
        stCountdownClipPath.reset()
        stCountdownClipPath.addRoundRect(pillRect, pillCorner, pillCorner, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(stCountdownClipPath)
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb((74 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawRect(pillRect.left, pillRect.top, fillRight, pillRect.bottom, highlightPaint)
        if (cdProgress < 0.995f) {
            highlightPaint.color = Color.argb((140 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawRect((fillRight - 1.2f * density).coerceAtLeast(pillRect.left), pillRect.top, fillRight, pillRect.bottom, highlightPaint)
        }
        canvas.restore()
    }

    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.8f * density
    highlightPaint.color = Color.argb((85 * alpha).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
    canvas.drawRoundRect(pillRect, pillCorner, pillCorner, highlightPaint)

    val leftPad = 8f * density
    val rightPad = 8f * density
    val clockR = 4.2f * density
    val clockCx = pillRect.left + leftPad + clockR
    val chevR = 3.6f * density
    val chevCx = pillRect.right - rightPad - chevR * 0.6f

    LightspeedHudVectorIcons.drawVectorClock(
        canvas = canvas,
        cx = clockCx,
        cy = pillRect.centerY(),
        r = clockR,
        color = accent,
        strokeW = 1.3f * density
    )
    LightspeedHudVectorIcons.drawVectorArrow(
        canvas = canvas,
        cx = chevCx,
        cy = pillRect.centerY(),
        r = chevR,
        direction = 2,
        color = Color.argb(235, 255, 255, 255),
        strokeW = 1.4f * density,
        chevronOnly = true
    )

    val textLeft = clockCx + clockR + 5f * density
    val textRight = chevCx - chevR - 5f * density
    if (hasActiveCountdown) {
        val diffMs = cdTargetMs - now
        val days = diffMs / (1000L * 60 * 60 * 24)
        val hrs = (diffMs / (1000L * 60 * 60)) % 24
        val mins = (diffMs / (1000L * 60)) % 60
        val countStr = "${days}d ${hrs}h ${mins}m"

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.typeface = Typeface.MONOSPACE
        textPaint.textSize = 10.2f * density
        textPaint.color = Color.WHITE
        val cFm = textPaint.fontMetrics
        val countW = textPaint.measureText(countStr)
        canvas.drawText(countStr, textRight, pillRect.centerY() - ((cFm.descent + cFm.ascent) / 2f), textPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 9.6f * density
        textPaint.color = accent
        val tFm = textPaint.fontMetrics
        val maxTitleW = (textRight - countW - textLeft - 8f * density).coerceAtLeast(36f * density)
        canvas.drawText(
            clipTextToWidth(cdTitle.uppercase(), maxTitleW),
            textLeft,
            pillRect.centerY() - ((tFm.descent + tFm.ascent) / 2f),
            textPaint
        )
    } else {
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = overlayTypeface(isBold = true)
        textPaint.textSize = 9.6f * density
        textPaint.color = accent
        val tFm = textPaint.fontMetrics
        canvas.drawText(
            clipTextToWidth("SET TARGET COUNTDOWN", (textRight - textLeft).coerceAtLeast(48f * density)),
            textLeft,
            pillRect.centerY() - ((tFm.descent + tFm.ascent) / 2f),
            textPaint
        )
    }
}

/** True when Lightspeed's recorded history is shorter than the selected Screen Time window. */
internal fun isScreenTimeSpanPartial(context: android.content.Context, spanToken: String): Boolean {
    val cal = Calendar.getInstance()
    val recorded = com.sbf.lightspeed.system.LightspeedUsageWindows.store(context).dayCount()
    return com.sbf.lightspeed.system.ScreenTimeSpanModel.isPartial(
        spanToken, recorded, cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.DAY_OF_YEAR)
    )
}
