package com.sbf.lightspeed

import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.concurrent.thread
import kotlin.math.max

internal data class VitalsPrivacyAppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val profile: LightspeedCruiseHudPods.AppPrivacyProfile
)

internal class VitalsPrivacyTabState {
    @Volatile var loading: Boolean = false
    @Volatile var entries: List<VitalsPrivacyAppEntry> = emptyList()
    var showSystem: Boolean = false
    var expandedPackage: String? = null
    var morphedBgPackage: String? = null
    var lanInfoBannerOpen: Boolean = false
    val sysToggleRect = RectF()
    val restoreAllRect = RectF()
    val lanInfoBannerRect = RectF()
    val morphedOffBgRect = RectF()
    val morphedSimBgRect = RectF()
    val morphedAllBgRect = RectF()
    val morphedBgCancelRect = RectF()
    val rowRects = mutableMapOf<String, RectF>()
    val netToggleRects = mutableMapOf<String, RectF>()
    val bgDataToggleRects = mutableMapOf<String, RectF>()
    val lanToggleRects = mutableMapOf<String, RectF>()
    val checkMuteRects = mutableListOf<Pair<Pair<String, String>, RectF>>()
    val checkSettingsRects = mutableListOf<Pair<Pair<String, PrivacySettingsTarget>, RectF>>()
}

internal val vitalsPrivacyState = VitalsPrivacyTabState()
private val privacyRowRect = RectF()
private val privacyBadgeRect = RectF()

internal fun LightspeedCruiseOverlay.loadVitalsPrivacyTabAsync(forceRefresh: Boolean = false) {
    if (!forceRefresh && vitalsPrivacyState.entries.isNotEmpty()) {
        invalidate()
        return
    }
    vitalsPrivacyState.loading = true
    invalidate()
    val appCtx = context.applicationContext
    val showSys = context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_VITALS_SHOW_SYSTEM, false)
    vitalsPrivacyState.showSystem = showSys
    thread(name = "VitalsPrivacyScan", isDaemon = true) {
        val pm = appCtx.packageManager
        val list = ArrayList<VitalsPrivacyAppEntry>()
        val pkgs = try { pm.getInstalledPackages(0) } catch (_: Throwable) { emptyList() }
        for (pi in pkgs) {
            val ai = pi.applicationInfo ?: continue
            if (!ai.enabled || pi.packageName == appCtx.packageName) continue
            val isSys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val label = try { pm.getApplicationLabel(ai).toString() } catch (_: Throwable) { pi.packageName }
            val profile = LightspeedPrivacyProfiler.getProfile(appCtx, pi.packageName)
            list.add(VitalsPrivacyAppEntry(pi.packageName, label, isSys, profile))
        }
        list.sortWith(compareBy<VitalsPrivacyAppEntry> { it.profile.score }.thenBy { it.label.lowercase() })
        post {
            vitalsPrivacyState.entries = list
            vitalsPrivacyState.loading = false
            invalidate()
        }
    }
}

private fun filteredPrivacyEntries(context: android.content.Context): List<VitalsPrivacyAppEntry> {
    val base = if (vitalsPrivacyState.showSystem) vitalsPrivacyState.entries
    else vitalsPrivacyState.entries.filter { !it.isSystem }
    return when (vitalsPrivacyFilterMode) {
        "flagged" -> base.filter { it.profile.score < 80 }
        "blocked" -> base.filter {
            LightspeedCruiseHudPods.isAppFirewallBlocked(context, it.packageName) ||
                LightspeedCruiseHudPods.isAppAllBgBlocked(context, it.packageName) ||
                LightspeedCruiseHudPods.isAppBgDataBlocked(context, it.packageName)
        }
        else -> base
    }
}

internal fun LightspeedCruiseOverlay.drawVitalsPrivacyTabContent(
    canvas: Canvas,
    startTop: Float,
    padX: Float,
    modalW: Float,
    accent: Int,
    dp: Float
) {
    val left = vitalsModalRect.left + padX
    val right = vitalsModalRect.right - padX
    val bottom = vitalsModalRect.bottom - 12f * dp

    // Single consolidated bar: [N APPS] + [Geared Wheel: ALL | FLAGGED | BLOCKED] + [Restore] + [SYS]
    val barH = 26f * dp
    val visibleEntries = filteredPrivacyEntries(context)
    val gap = 4.0f * dp
    val sysW = 34f * dp
    vitalsPrivacyState.sysToggleRect.set(right - sysW, startTop, right, startTop + barH)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = if (vitalsPrivacyState.showSystem) {
        Color.argb(200, Color.red(accent), Color.green(accent), Color.blue(accent))
    } else {
        Color.argb(36, 255, 255, 255)
    }
    canvas.drawRoundRect(vitalsPrivacyState.sysToggleRect, 5.5f * dp, 5.5f * dp, highlightPaint)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = 8.4f * dp
    val fm = textPaint.fontMetrics
    val barCenterY = startTop + barH * 0.5f - (fm.descent + fm.ascent) * 0.5f
    textPaint.color = if (vitalsPrivacyState.showSystem) Color.BLACK else Color.WHITE
    canvas.drawText(
        "SYS",
        vitalsPrivacyState.sysToggleRect.centerX(),
        barCenterY,
        textPaint
    )

    var rightControlsLeft = vitalsPrivacyState.sysToggleRect.left
    if (LightspeedCruiseHudPods.hasAnyFirewallRestrictions(context)) {
        val restW = 54f * dp
        vitalsPrivacyState.restoreAllRect.set(
            rightControlsLeft - restW - gap,
            startTop,
            rightControlsLeft - gap,
            startTop + barH
        )
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(46, 34, 197, 94)
        canvas.drawRoundRect(vitalsPrivacyState.restoreAllRect, 5.5f * dp, 5.5f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 0.8f * dp
        highlightPaint.color = Color.rgb(34, 197, 94)
        canvas.drawRoundRect(vitalsPrivacyState.restoreAllRect, 5.5f * dp, 5.5f * dp, highlightPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 7.9f * dp
        textPaint.color = Color.rgb(34, 197, 94)
        canvas.drawText("RESTORE", vitalsPrivacyState.restoreAllRect.centerX(), barCenterY, textPaint)
        rightControlsLeft = vitalsPrivacyState.restoreAllRect.left
    } else {
        vitalsPrivacyState.restoreAllRect.setEmpty()
    }

    val countLabel = "${visibleEntries.size} APPS"
    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    textPaint.textSize = 9.0f * dp
    textPaint.color = Color.rgb(34, 211, 238)
    val countW = textPaint.measureText(countLabel)
    canvas.drawText(countLabel, left, barCenterY, textPaint)

    val wheelLeft = (left + countW + gap).coerceAtMost(rightControlsLeft - gap - 56f * dp)
    val wheelRight = (rightControlsLeft - gap).coerceAtLeast(wheelLeft + 52f * dp)
    drawVitalsGearedWheel(
        canvas = canvas,
        state = VitalsControlsTouchCoordinator.privacyFilterWheel,
        left = wheelLeft,
        top = startTop,
        right = wheelRight,
        height = barH,
        options = VITALS_PRIVACY_FILTER_OPTIONS,
        selectedKey = vitalsPrivacyFilterMode,
        accent = accent,
        dp = dp
    )

    val listTop = startTop + barH + 6f * dp
    val listH = (bottom - listTop).coerceAtLeast(40f * dp)

    vitalsPrivacyState.rowRects.clear()
    vitalsPrivacyState.netToggleRects.clear()
    vitalsPrivacyState.bgDataToggleRects.clear()
    vitalsPrivacyState.lanToggleRects.clear()
    vitalsPrivacyState.morphedOffBgRect.setEmpty()
    vitalsPrivacyState.morphedSimBgRect.setEmpty()
    vitalsPrivacyState.morphedAllBgRect.setEmpty()
    vitalsPrivacyState.morphedBgCancelRect.setEmpty()
    vitalsPrivacyState.checkMuteRects.clear()
    vitalsPrivacyState.checkSettingsRects.clear()

    if (vitalsPrivacyState.loading && visibleEntries.isEmpty()) {
        vitalsFastRailRect.setEmpty()
        drawVitalsLoadingRadar(
            canvas = canvas,
            centerX = (left + right) * 0.5f,
            centerY = listTop + listH * 0.42f,
            accent = accent,
            scanMsg = "Checking app privacy...",
            textPaint = textPaint,
            highlightPaint = highlightPaint
        )
        return
    }

    val railW = 34f * dp
    val railGap = 5f * dp
    val listRight = right - railW - railGap

    val baseRowH = 48f * dp
    val checkRowH = 38f * dp
    vitalsStorageRowH = baseRowH
    var totalH = 0f
    for (entry in visibleEntries) {
        totalH += baseRowH
        if (vitalsPrivacyState.expandedPackage == entry.packageName) {
            val checkCount = entry.profile.checks.size
            val capHeaderH = if (entry.profile.criticalCapApplied != null) 20f * dp else 0f
            totalH += capHeaderH + checkCount * checkRowH + 8f * dp
        }
    }
    vitalsModalMaxScroll = max(0f, totalH - listH)
    vitalsModalScrollOffset = vitalsModalScrollOffset.coerceIn(0f, vitalsModalMaxScroll)

    vitalsFastRailRect.set(listRight + railGap, listTop, right, bottom)
    vitalsStorageJumpMarkers.clear()
    vitalsStorageJumpMarkers.addAll(
        drawVitalsNumberedJumpRail(
            canvas = canvas,
            railRect = vitalsFastRailRect,
            rawMarkers = buildPrivacyScoreMarkers(visibleEntries),
            scrollOffset = vitalsModalScrollOffset,
            maxScroll = vitalsModalMaxScroll,
            rowH = baseRowH,
            itemCount = visibleEntries.size,
            accent = accent,
            dp = dp,
            highlightPaint = highlightPaint,
            textPaint = textPaint
        )
    )

    val listLayerCount = canvas.saveLayer(left, listTop, listRight, bottom, null)
    canvas.clipRect(left, listTop, listRight, bottom)
    var curY = listTop - vitalsModalScrollOffset
    val iconSize = 24f * dp
    val iconPx = iconSize.toInt().coerceIn(24, 96)
    val showNetToggle = LightspeedCruiseHudPods.isNetFirewallSupported()
    val showLanToggle = LightspeedCruiseHudPods.isLanFirewallSupported()

    for (entry in visibleEntries) {
        val isExpanded = vitalsPrivacyState.expandedPackage == entry.packageName
        val capHeaderH = if (isExpanded && entry.profile.criticalCapApplied != null) 20f * dp else 0f
        val expandedH = if (isExpanded) capHeaderH + entry.profile.checks.size * checkRowH + 8f * dp else 0f
        val blockH = baseRowH + expandedH

        if (curY + blockH >= listTop && curY <= bottom) {
            privacyRowRect.set(left, curY, listRight, curY + baseRowH - 5f * dp)
            vitalsPrivacyState.rowRects[entry.packageName] = RectF(privacyRowRect)

            highlightPaint.style = Paint.Style.FILL
            highlightPaint.color = if (isExpanded) {
                Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent))
            } else {
                Color.argb(24, 255, 255, 255)
            }
            canvas.drawRoundRect(privacyRowRect, 7f * dp, 7f * dp, highlightPaint)

            val iconTop = privacyRowRect.centerY() - iconSize * 0.5f
            val bmp = getVitalsRowBitmap(entry.packageName, iconPx)
            if (bmp != null) {
                privacyBadgeRect.set(privacyRowRect.left + 7f * dp, iconTop, privacyRowRect.left + 7f * dp + iconSize, iconTop + iconSize)
                canvas.drawBitmap(bmp, null, privacyBadgeRect, null)
            }

            // Right-side controls: [LAN (API 36+)] [NET (API 31+)] [Score]
            val scoreW = 42f * dp
            val toggleW = 36f * dp
            val btnH = 22f * dp
            val btnTop = privacyRowRect.centerY() - btnH * 0.5f
            val scoreLeft = privacyRowRect.right - scoreW - 6f * dp
            var leftmostControl = scoreLeft

            // Score pill
            val scoreCol = LightspeedPrivacyProfiler.scoreColor(entry.profile.score)
            privacyBadgeRect.set(scoreLeft, btnTop, scoreLeft + scoreW, btnTop + btnH)
            val isBgMorphed = vitalsPrivacyState.morphedBgPackage == entry.packageName &&
                LightspeedCruiseHudPods.isBgDataFirewallSupported(context)
            if (isBgMorphed) {
                // 3-level segmented background selector on cellular devices: [OFF] [DATA] [ALL BG] [✕]
                val cancelW = 22f * dp
                val cancelLeft = privacyRowRect.right - cancelW - 6f * dp
                vitalsPrivacyState.morphedBgCancelRect.set(cancelLeft, btnTop, cancelLeft + cancelW, btnTop + btnH)
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(46, 255, 255, 255)
                canvas.drawRoundRect(vitalsPrivacyState.morphedBgCancelRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.DEFAULT_BOLD
                textPaint.textSize = 9.0f * dp
                textPaint.color = Color.WHITE
                val mFm = textPaint.fontMetrics
                canvas.drawText("✕", vitalsPrivacyState.morphedBgCancelRect.centerX(), vitalsPrivacyState.morphedBgCancelRect.centerY() - (mFm.descent + mFm.ascent) * 0.5f, textPaint)

                val simBgBlocked = LightspeedCruiseHudPods.isAppBgDataBlocked(context, entry.packageName)
                val allBgBlocked = LightspeedCruiseHudPods.isAppAllBgBlocked(context, entry.packageName)
                val isOff = !simBgBlocked && !allBgBlocked

                val allBgW = 46f * dp
                val allBgLeft = cancelLeft - allBgW - 4f * dp
                vitalsPrivacyState.morphedAllBgRect.set(allBgLeft, btnTop, allBgLeft + allBgW, btnTop + btnH)
                highlightPaint.color = if (allBgBlocked) Color.argb(195, 239, 68, 68) else Color.argb(38, 255, 255, 255)
                canvas.drawRoundRect(vitalsPrivacyState.morphedAllBgRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.textSize = 7.6f * dp
                textPaint.color = Color.WHITE
                canvas.drawText("ALL BG", vitalsPrivacyState.morphedAllBgRect.centerX(), vitalsPrivacyState.morphedAllBgRect.centerY() - (mFm.descent + mFm.ascent) * 0.5f, textPaint)

                val dataW = 40f * dp
                val dataLeft = allBgLeft - dataW - 3f * dp
                vitalsPrivacyState.morphedSimBgRect.set(dataLeft, btnTop, dataLeft + dataW, btnTop + btnH)
                highlightPaint.color = if (simBgBlocked) Color.argb(195, 245, 158, 11) else Color.argb(38, 255, 255, 255)
                canvas.drawRoundRect(vitalsPrivacyState.morphedSimBgRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.color = if (simBgBlocked) Color.BLACK else Color.WHITE
                canvas.drawText("DATA", vitalsPrivacyState.morphedSimBgRect.centerX(), vitalsPrivacyState.morphedSimBgRect.centerY() - (mFm.descent + mFm.ascent) * 0.5f, textPaint)

                val offW = 34f * dp
                val offLeft = dataLeft - offW - 3f * dp
                vitalsPrivacyState.morphedOffBgRect.set(offLeft, btnTop, offLeft + offW, btnTop + btnH)
                highlightPaint.color = if (isOff) Color.argb(150, 34, 197, 94) else Color.argb(38, 255, 255, 255)
                canvas.drawRoundRect(vitalsPrivacyState.morphedOffBgRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.color = if (isOff) Color.BLACK else Color.argb(210, 225, 232, 245)
                canvas.drawText("OFF", vitalsPrivacyState.morphedOffBgRect.centerX(), vitalsPrivacyState.morphedOffBgRect.centerY() - (mFm.descent + mFm.ascent) * 0.5f, textPaint)

                leftmostControl = offLeft
            } else {
                // Score pill on far right
                privacyBadgeRect.set(scoreLeft, btnTop, scoreLeft + scoreW, btnTop + btnH)
                highlightPaint.style = Paint.Style.FILL
                highlightPaint.color = Color.argb(42, Color.red(scoreCol), Color.green(scoreCol), Color.blue(scoreCol))
                canvas.drawRoundRect(privacyBadgeRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = Typeface.DEFAULT_BOLD
                textPaint.textSize = 9.2f * dp
                textPaint.color = scoreCol
                val sFm = textPaint.fontMetrics
                canvas.drawText(
                    "${entry.profile.score}",
                    privacyBadgeRect.centerX(),
                    privacyBadgeRect.centerY() - (sFm.descent + sFm.ascent) * 0.5f,
                    textPaint
                )

                // NET toggle pill (Android 12+ / API 31+, blocks both Wi-Fi and SIM data)
                if (showNetToggle) {
                    val netLeft = leftmostControl - toggleW - 4f * dp
                    val fwBlocked = LightspeedCruiseHudPods.isAppFirewallBlocked(context, entry.packageName)
                    val netRect = RectF(netLeft, btnTop, netLeft + toggleW, btnTop + btnH)
                    vitalsPrivacyState.netToggleRects[entry.packageName] = netRect
                    highlightPaint.color = if (fwBlocked) Color.argb(175, 239, 68, 68) else Color.argb(38, 255, 255, 255)
                    canvas.drawRoundRect(netRect, 5f * dp, 5f * dp, highlightPaint)
                    textPaint.textSize = 8.0f * dp
                    textPaint.color = if (fwBlocked) Color.WHITE else Color.argb(220, 225, 232, 245)
                    canvas.drawText(if (fwBlocked) "NO NET" else "NET", netRect.centerX(), netRect.centerY() - (sFm.descent + sFm.ascent) * 0.5f, textPaint)
                    leftmostControl = netLeft
                }

                // Compact BG pill: reflects active level (BG / DATA / NO BG); long-press opens Android data settings
                val simBgBlocked = LightspeedCruiseHudPods.isAppBgDataBlocked(context, entry.packageName)
                val allBgBlocked = LightspeedCruiseHudPods.isAppAllBgBlocked(context, entry.packageName)
                val bgLabel = when {
                    allBgBlocked -> "NO BG"
                    simBgBlocked -> "DATA"
                    else -> "BG"
                }
                val bgW = if (allBgBlocked || simBgBlocked) 38f * dp else 32f * dp
                val bgLeft = leftmostControl - bgW - 4f * dp
                val bgRect = RectF(bgLeft, btnTop, bgLeft + bgW, btnTop + btnH)
                vitalsPrivacyState.bgDataToggleRects[entry.packageName] = bgRect
                highlightPaint.color = when {
                    allBgBlocked -> Color.argb(180, 239, 68, 68)
                    simBgBlocked -> Color.argb(180, 245, 158, 11)
                    else -> Color.argb(38, 255, 255, 255)
                }
                canvas.drawRoundRect(bgRect, 5f * dp, 5f * dp, highlightPaint)
                textPaint.textSize = 7.6f * dp
                textPaint.color = when {
                    allBgBlocked -> Color.WHITE
                    simBgBlocked -> Color.BLACK
                    else -> Color.argb(220, 225, 232, 245)
                }
                canvas.drawText(bgLabel, bgRect.centerX(), bgRect.centerY() - (sFm.descent + sFm.ascent) * 0.5f, textPaint)
                leftmostControl = bgLeft

                // LAN toggle pill (shown only on Android 17+ / API 37+ where ACCESS_LOCAL_NETWORK exists)
                if (showLanToggle) {
                    val lanLeft = leftmostControl - toggleW - 4f * dp
                    val lanRect = RectF(lanLeft, btnTop, lanLeft + toggleW, btnTop + btnH)
                    vitalsPrivacyState.lanToggleRects[entry.packageName] = lanRect
                    val lanBlocked = LightspeedCruiseHudPods.isAppLanBlocked(context, entry.packageName)
                    highlightPaint.color = if (lanBlocked) Color.argb(175, 245, 158, 11) else Color.argb(38, 255, 255, 255)
                    canvas.drawRoundRect(lanRect, 5f * dp, 5f * dp, highlightPaint)
                    textPaint.textSize = 8.0f * dp
                    textPaint.color = if (lanBlocked) Color.BLACK else Color.argb(220, 225, 232, 245)
                    canvas.drawText(if (lanBlocked) "NO LAN" else "LAN", lanRect.centerX(), lanRect.centerY() - (sFm.descent + sFm.ascent) * 0.5f, textPaint)
                    leftmostControl = lanLeft
                }
            }

            // App label + summary
            val textLeft = privacyRowRect.left + 7f * dp + iconSize + 7f * dp
            val textMaxW = (leftmostControl - textLeft - 6f * dp).coerceAtLeast(30f * dp)
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = Typeface.DEFAULT_BOLD
            textPaint.textSize = 10.6f * dp
            textPaint.color = Color.WHITE
            canvas.drawText(clipTextToWidth(entry.label, textMaxW), textLeft, privacyRowRect.top + 17f * dp, textPaint)

            textPaint.typeface = Typeface.DEFAULT
            textPaint.textSize = 8.4f * dp
            textPaint.color = Color.argb(175, 200, 212, 230)
            val failCount = entry.profile.checks.count { it.status == PrivacyCheckStatus.FAIL }
            val warnCount = entry.profile.checks.count { it.status == PrivacyCheckStatus.WARN }
            val sub = buildString {
                if (failCount > 0) append("$failCount fail")
                if (warnCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$warnCount warn")
                }
                if (isEmpty()) append("No active risks")
            }
            canvas.drawText(clipTextToWidth(sub, textMaxW), textLeft, privacyRowRect.top + 31f * dp, textPaint)

            // Expanded rubric breakdown
            if (isExpanded) {
                var detailY = curY + baseRowH
                entry.profile.criticalCapApplied?.let { cap ->
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.textSize = 8.6f * dp
                    textPaint.color = Color.rgb(239, 68, 68)
                    canvas.drawText(
                        "Score capped at $cap due to unmuted critical finding(s)",
                        left + 8f * dp,
                        detailY + 12f * dp,
                        textPaint
                    )
                    detailY += capHeaderH
                }

                for (chk in entry.profile.checks) {
                    privacyRowRect.set(left + 6f * dp, detailY, listRight - 2f * dp, detailY + checkRowH - 3f * dp)
                    highlightPaint.style = Paint.Style.FILL
                    highlightPaint.color = Color.argb(18, 255, 255, 255)
                    canvas.drawRoundRect(privacyRowRect, 5f * dp, 5f * dp, highlightPaint)

                    val statusColor = when (chk.status) {
                        PrivacyCheckStatus.PASS -> Color.rgb(34, 197, 94)
                        PrivacyCheckStatus.WARN -> Color.rgb(245, 158, 11)
                        PrivacyCheckStatus.FAIL -> Color.rgb(239, 68, 68)
                        PrivacyCheckStatus.MUTED -> Color.rgb(148, 163, 184)
                        PrivacyCheckStatus.NA -> Color.rgb(148, 163, 184)
                    }
                    val statusTag = when (chk.status) {
                        PrivacyCheckStatus.PASS -> "PASS"
                        PrivacyCheckStatus.WARN -> "WARN"
                        PrivacyCheckStatus.FAIL -> "FAIL"
                        PrivacyCheckStatus.MUTED -> "MUTED"
                        PrivacyCheckStatus.NA -> "N/A"
                    }

                    // Action buttons on right for Warn/Fail/Muted
                    var actionLeft = privacyRowRect.right - 4f * dp
                    val canAct = chk.status == PrivacyCheckStatus.WARN ||
                        chk.status == PrivacyCheckStatus.FAIL ||
                        chk.status == PrivacyCheckStatus.MUTED
                    if (canAct) {
                        val setW = 46f * dp
                        val setRect = RectF(actionLeft - setW, privacyRowRect.top + 6f * dp, actionLeft, privacyRowRect.bottom - 6f * dp)
                        vitalsPrivacyState.checkSettingsRects.add((entry.packageName to chk.settingsTarget) to setRect)
                        highlightPaint.color = Color.argb(55, Color.red(accent), Color.green(accent), Color.blue(accent))
                        canvas.drawRoundRect(setRect, 4f * dp, 4f * dp, highlightPaint)
                        textPaint.textAlign = Paint.Align.CENTER
                        textPaint.typeface = Typeface.DEFAULT_BOLD
                        textPaint.textSize = 7.8f * dp
                        textPaint.color = accent
                        val bFm = textPaint.fontMetrics
                        canvas.drawText("Setting", setRect.centerX(), setRect.centerY() - (bFm.descent + bFm.ascent) * 0.5f, textPaint)

                        val muteW = 42f * dp
                        val muteRect = RectF(setRect.left - muteW - 4f * dp, setRect.top, setRect.left - 4f * dp, setRect.bottom)
                        vitalsPrivacyState.checkMuteRects.add((entry.packageName to chk.id) to muteRect)
                        highlightPaint.color = Color.argb(34, 255, 255, 255)
                        canvas.drawRoundRect(muteRect, 4f * dp, 4f * dp, highlightPaint)
                        textPaint.color = Color.WHITE
                        canvas.drawText(
                            if (chk.status == PrivacyCheckStatus.MUTED) "Unmute" else "Mute",
                            muteRect.centerX(),
                            muteRect.centerY() - (bFm.descent + bFm.ascent) * 0.5f,
                            textPaint
                        )
                        actionLeft = muteRect.left - 6f * dp
                    }

                    val titleX = privacyRowRect.left + 6f * dp
                    val maxTitleW = (actionLeft - titleX).coerceAtLeast(40f * dp)
                    val dedStr = if (chk.deduction > 0) " (-${chk.deduction})" else ""
                    textPaint.textAlign = Paint.Align.LEFT
                    textPaint.typeface = Typeface.DEFAULT_BOLD
                    textPaint.textSize = 8.8f * dp
                    textPaint.color = statusColor
                    canvas.drawText(
                        clipTextToWidth("[$statusTag] ${chk.label}$dedStr", maxTitleW),
                        titleX,
                        privacyRowRect.top + 13f * dp,
                        textPaint
                    )
                    textPaint.typeface = Typeface.DEFAULT
                    textPaint.textSize = 7.8f * dp
                    textPaint.color = Color.argb(185, 200, 212, 230)
                    canvas.drawText(
                        clipTextToWidth(chk.rationale, maxTitleW),
                        titleX,
                        privacyRowRect.top + 26f * dp,
                        textPaint
                    )
                    detailY += checkRowH
                }
            }
        }
        curY += blockH
    }
    LightspeedHudVectorIcons.applyScrollEdgeFeathering(
        canvas = canvas,
        left = left,
        top = listTop,
        right = listRight,
        bottom = bottom,
        scrollOffset = vitalsModalScrollOffset,
        maxScroll = vitalsModalMaxScroll,
        featherTopPx = 18f * dp,
        featherBottomPx = 20f * dp,
        density = dp,
        seed = 8104
    )
    canvas.restoreToCount(listLayerCount)

    if (vitalsPrivacyState.lanInfoBannerOpen && !showLanToggle) {
        val bannerH = 44f * dp
        vitalsPrivacyState.lanInfoBannerRect.set(
            left,
            (bottom - bannerH).coerceAtLeast(listTop),
            listRight,
            bottom
        )
        val bRect = vitalsPrivacyState.lanInfoBannerRect
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = Color.argb(240, 20, 26, 38)
        canvas.drawRoundRect(bRect, 8f * dp, 8f * dp, highlightPaint)
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 1f * dp
        highlightPaint.color = Color.argb(190, 245, 158, 11)
        canvas.drawRoundRect(bRect, 8f * dp, 8f * dp, highlightPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.DEFAULT_BOLD
        textPaint.textSize = 8.6f * dp
        textPaint.color = Color.rgb(252, 211, 77)
        canvas.drawText("LAN blocking requires Android 17+ (API 37)", bRect.left + 9f * dp, bRect.top + 16f * dp, textPaint)

        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = 7.9f * dp
        textPaint.color = Color.argb(215, 226, 232, 240)
        canvas.drawText(
            clipTextToWidth("Net blocking works on Android 12+. Tap to dismiss.", bRect.width() - 18f * dp),
            bRect.left + 9f * dp,
            bRect.top + 31f * dp,
            textPaint
        )
    } else {
        vitalsPrivacyState.lanInfoBannerRect.setEmpty()
    }

    if (vitalsModalDraggingRail && visibleEntries.isNotEmpty()) {
        val idx = (vitalsModalScrollOffset / baseRowH.coerceAtLeast(1f)).toInt().coerceIn(0, visibleEntries.lastIndex)
        val app = visibleEntries[idx]
        drawVitalsScrubLoupeBubble(
            canvas = canvas,
            listRight = listRight,
            railRect = vitalsFastRailRect,
            dragY = vitalsStorageDragY,
            primaryText = "${app.profile.score}/100",
            secondaryLabel = app.label,
            accent = accent,
            dp = dp
        )
    }
}

private fun buildPrivacyScoreMarkers(entries: List<VitalsPrivacyAppEntry>): List<StorageJumpMarker> {
    if (entries.isEmpty()) return emptyList()
    val tiers = listOf(0, 25, 50, 75, 90, 100)
    val markers = mutableListOf<StorageJumpMarker>()
    for (tier in tiers) {
        val idx = entries.indexOfFirst { it.profile.score >= tier }
        if (idx >= 0 && markers.none { it.rowIndex == idx }) {
            markers.add(StorageJumpMarker(rowIndex = idx, label = "${entries[idx].profile.score}"))
        }
    }
    return markers
}

internal fun LightspeedCruiseOverlay.handleVitalsPrivacyTabTouch(x: Float, y: Float, isLongPress: Boolean = false): Boolean {
    if (vitalsPrivacyState.lanInfoBannerOpen && !vitalsPrivacyState.lanInfoBannerRect.isEmpty &&
        vitalsPrivacyState.lanInfoBannerRect.contains(x, y)
    ) {
        triggerHardwareHaptic(12, 60)
        vitalsPrivacyState.lanInfoBannerOpen = false
        invalidate()
        return true
    }
    if (!vitalsPrivacyState.restoreAllRect.isEmpty && vitalsPrivacyState.restoreAllRect.contains(x, y)) {
        triggerHardwareHaptic(22, 110)
        LightspeedCruiseHudPods.restoreAllFirewallRules(context) {
            loadVitalsPrivacyTabAsync(forceRefresh = true)
        }
        return true
    }
    if (vitalsPrivacyState.sysToggleRect.contains(x, y)) {
        triggerHardwareHaptic(16, 80)
        val next = !vitalsPrivacyState.showSystem
        vitalsPrivacyState.showSystem = next
        context.defaultPrefs().edit().putBoolean(LightspeedPreferences.KEY_VITALS_SHOW_SYSTEM, next).apply()
        vitalsModalScrollOffset = 0f
        invalidate()
        return true
    }
    for ((pair, rect) in vitalsPrivacyState.checkSettingsRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(18, 90)
            val (pkg, target) = pair
            closeVitalsTaskManagerModal()
            dismissOverlay()
            LightspeedPrivacyProfiler.openSettingsForCheck(context, pkg, target)
            return true
        }
    }
    for ((pair, rect) in vitalsPrivacyState.checkMuteRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            val (pkg, checkId) = pair
            LightspeedPrivacyProfiler.toggleCheckMuted(context, pkg, checkId)
            refreshSinglePrivacyEntry(pkg)
            return true
        }
    }
    for ((pkg, rect) in vitalsPrivacyState.netToggleRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == pkg }?.label ?: pkg
            LightspeedCruiseHudPods.toggleAppFirewall(context, pkg, label) {
                refreshSinglePrivacyEntry(pkg)
            }
            return true
        }
    }
    val morphedPkg = vitalsPrivacyState.morphedBgPackage
    if (morphedPkg != null) {
        if (!vitalsPrivacyState.morphedBgCancelRect.isEmpty && vitalsPrivacyState.morphedBgCancelRect.contains(x, y)) {
            triggerHardwareHaptic(14, 70)
            vitalsPrivacyState.morphedBgPackage = null
            invalidate()
            return true
        }
        if (!vitalsPrivacyState.morphedOffBgRect.isEmpty && vitalsPrivacyState.morphedOffBgRect.contains(x, y)) {
            triggerHardwareHaptic(18, 90)
            val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == morphedPkg }?.label ?: morphedPkg
            if (LightspeedCruiseHudPods.isAppAllBgBlocked(context, morphedPkg)) {
                LightspeedCruiseHudPods.toggleAppAllBgFirewall(context, morphedPkg, label) { refreshSinglePrivacyEntry(morphedPkg) }
            } else if (LightspeedCruiseHudPods.isAppBgDataBlocked(context, morphedPkg)) {
                LightspeedCruiseHudPods.toggleAppBgDataFirewall(context, morphedPkg, label) { refreshSinglePrivacyEntry(morphedPkg) }
            }
            vitalsPrivacyState.morphedBgPackage = null
            invalidate()
            return true
        }
        if (!vitalsPrivacyState.morphedSimBgRect.isEmpty && vitalsPrivacyState.morphedSimBgRect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == morphedPkg }?.label ?: morphedPkg
            if (!LightspeedCruiseHudPods.isAppBgDataBlocked(context, morphedPkg)) {
                LightspeedCruiseHudPods.toggleAppBgDataFirewall(context, morphedPkg, label) {
                    refreshSinglePrivacyEntry(morphedPkg)
                }
            }
            vitalsPrivacyState.morphedBgPackage = null
            invalidate()
            return true
        }
        if (!vitalsPrivacyState.morphedAllBgRect.isEmpty && vitalsPrivacyState.morphedAllBgRect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == morphedPkg }?.label ?: morphedPkg
            if (!LightspeedCruiseHudPods.isAppAllBgBlocked(context, morphedPkg)) {
                LightspeedCruiseHudPods.toggleAppAllBgFirewall(context, morphedPkg, label) {
                    refreshSinglePrivacyEntry(morphedPkg)
                }
            }
            vitalsPrivacyState.morphedBgPackage = null
            invalidate()
            return true
        }
    }
    for ((pkg, rect) in vitalsPrivacyState.bgDataToggleRects) {
        if (rect.contains(x, y)) {
            if (isLongPress) {
                triggerHardwareHaptic(22, 110)
                closeVitalsTaskManagerModal()
                dismissOverlay()
                val uri = android.net.Uri.fromParts("package", pkg, null)
                val opened = try {
                    val dataIntent = android.content.Intent(
                        android.provider.Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
                        uri
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(dataIntent)
                    true
                } catch (_: Exception) {
                    false
                }
                if (!opened) {
                    try {
                        val infoIntent = android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            uri
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(infoIntent)
                    } catch (_: Exception) {}
                }
            } else if (!LightspeedCruiseHudPods.isBgDataFirewallSupported(context)) {
                // Wi-Fi-only tablet: 1-tap direct ALL BG toggle without unnecessary morph
                triggerHardwareHaptic(20, 100)
                val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == pkg }?.label ?: pkg
                LightspeedCruiseHudPods.toggleAppAllBgFirewall(context, pkg, label) {
                    refreshSinglePrivacyEntry(pkg)
                }
            } else {
                triggerHardwareHaptic(16, 80)
                vitalsPrivacyState.morphedBgPackage = if (vitalsPrivacyState.morphedBgPackage == pkg) null else pkg
                invalidate()
            }
            return true
        }
    }
    for ((pkg, rect) in vitalsPrivacyState.lanToggleRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            if (LightspeedCruiseHudPods.isLanFirewallSupported()) {
                val label = vitalsPrivacyState.entries.firstOrNull { it.packageName == pkg }?.label ?: pkg
                LightspeedCruiseHudPods.toggleAppLanFirewall(context, pkg, label) {
                    refreshSinglePrivacyEntry(pkg)
                }
            } else {
                vitalsPrivacyState.lanInfoBannerOpen = !vitalsPrivacyState.lanInfoBannerOpen
                invalidate()
            }
            return true
        }
    }
    for ((pkg, rect) in vitalsPrivacyState.rowRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(14, 70)
            vitalsPrivacyState.expandedPackage = if (vitalsPrivacyState.expandedPackage == pkg) null else pkg
            invalidate()
            return true
        }
    }
    return false
}

private fun LightspeedCruiseOverlay.refreshSinglePrivacyEntry(pkg: String) {
    val appCtx = context.applicationContext
    thread(name = "VitalsPrivacyOne", isDaemon = true) {
        val updatedProfile = LightspeedPrivacyProfiler.getProfile(appCtx, pkg)
        post {
            vitalsPrivacyState.entries = vitalsPrivacyState.entries.map {
                if (it.packageName == pkg) it.copy(profile = updatedProfile) else it
            }.sortedWith(compareBy<VitalsPrivacyAppEntry> { it.profile.score }.thenBy { it.label.lowercase() })
            invalidate()
        }
    }
}
