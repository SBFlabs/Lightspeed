package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.sbf.lightspeed.system.lsString

/**
 * Dynamic, context-aware `!` info popover for Culprit Hunter.
 * Adapts its title and bullet explanations to the active pillar + sub-tab
 * (`cpu`, `wakelocks`, `ram`, `storage`, `network`, `privacy`, `oldapps`).
 */
internal fun LightspeedCruiseOverlay.drawVitalsContextInfoPopover(
    canvas: Canvas,
    accent: Int,
    dp: Float
) {
    if (!vitalsInfoOpen) {
        vitalsInfoCardRect.setEmpty()
        return
    }

    val privacyFilterLabels = VITALS_PRIVACY_FILTER_OPTIONS.joinToString(" / ") { it.second }
    val oldAppsFilterOptions = vitalsOldAppsFilterOptions()
    val oldAppsFilterLabels = oldAppsFilterOptions.joinToString(" / ") { it.second }
    val oldAppsAllLabel = oldAppsFilterOptions.firstOrNull { it.first == VitalsOldAppsState.FILTER_ALL }?.second ?: "ALL"
    val oldAppsLowSdkLabel = oldAppsFilterOptions.firstOrNull { it.first == VitalsOldAppsState.FILTER_SDK }?.second ?: "LOW SDK"
    val oldAppsStaleLabel = oldAppsFilterOptions.firstOrNull { it.first == VitalsOldAppsState.FILTER_STALE }?.second ?: "STALE"
    val oldAppsDormantLabel = oldAppsFilterOptions.firstOrNull { it.first == VitalsOldAppsState.FILTER_DORMANT }?.second ?: "DORMANT"

    val (heading, bullets) = when (vitalsActiveTabKey) {
        "cpu" -> "DRAIN · CPU ACTIVITY" to listOf(
            "• CPU % = live processor load right now · TIME = total CPU time used · BG HOG = background-heavy apps first (high CPU/time with little foreground time).",
            "• SYS includes Android system apps; when off, only user-installed apps are listed.",
            "• Tap STOP to force-stop a runaway app immediately via Shizuku."
        )
        "wakelocks" -> "DRAIN · WAKELOCKS" to listOf(
            "• A wakelock stops the CPU from entering deep sleep while the screen is off, draining battery in standby.",
            "• LOCKS = active wakelock count right now · AWAKE = time kept awake: held minutes for live locks, or estimated background awake minutes for CPU-only entries.",
            "• Rows show active lock count, held time and lock tag; CPU-only background entries show EST minutes with no live lock.",
            "• SYS includes Android system apps; when off, only user-installed apps are listed."
        )
        "ram" -> "SPACE · RAM & SWAP (ZRAM)" to listOf(
            "• RAM = live physical memory in use · SWAP = compressed ZRAM overflow used when physical RAM fills up.",
            "• High SWAP means Android is compressing/evicting background apps, causing lag and reloads.",
            "• SYS includes Android system apps; when off, only user-installed apps are listed."
        )
        "storage" -> "SPACE · STORAGE & HEALTH COLORS" to listOf(
            "• Volume: ALL = internal + SD · INT = internal storage only · SD = SD-card apps (shown when a mounted external volume exists).",
            "• Sort: TOTAL = app + data + cache · APP = APK size · DATA = user data · CACHE = cached files · UPD = last update · INST = first install.",
            "• Volume bar colors: GREEN (<75% used, healthy), AMBER (75–89% used, getting tight), RED (90%+ used or low free space).",
            "• SD states: HEALTHY (mounted R/W), READ-ONLY (write-locked), CORRUPT (unmountable), CHECKING (scanning).",
            "• SYS includes Android system apps; when off, only user-installed apps are listed.",
            "• Tap DEL on any user app for INSTANT (silent Shizuku) or PROMPT (Android uninstall sheet)."
        )
        "network" -> "SHIELD · NETWORK TRAFFIC" to listOf(
            "• Transport: ALL = Wi-Fi + mobile data · WI-FI = Wi-Fi only · CELL = mobile data only (hidden on Wi-Fi-only devices).",
            "• Span: 1H/3H = last hours · TODAY = since local midnight · 3D/7D/30D = trailing days.",
            "• Reads real per-app Wi-Fi and Cellular byte counters from Android's NetworkStatsManager using Usage Access."
        )
        "privacy" -> "SHIELD · PRIVACY & NETWORK CONTROLS" to listOf(
            "• Score: offline audit of declared & granted permissions (Green = low risk, Amber = moderate, Red = sensitive).",
            "• Filters: ALL = every app · FLAGGED = privacy score below 80 · BLOCKED = apps with any firewall, background-data or background-execution block active.",
            "• SYS includes Android system apps; when off, only user-installed apps are listed.",
            "• NET: full internet kill-switch blocking both Wi-Fi & Mobile Data (Android 12+, requires Shizuku).",
            "• BG: OFF · DATA blocks metered mobile background data only · ALL BG blocks all background execution, Wi-Fi, data & wakeups. Long-press BG for system data settings.",
            "• LAN: blocks local Wi-Fi network access (Android 17+ only)."
        )
        "oldapps" -> "SHIELD · OLD & UNUSED APPS" to listOf(
            "• Filters: $oldAppsFilterLabels.",
            "• $oldAppsAllLabel = every installed app · $oldAppsLowSdkLabel = target SDK below Android 12 (API 31), missing modern runtime permission & sandbox protections.",
            "• $oldAppsStaleLabel = no developer update for 12+ months · $oldAppsDormantLabel = unused for 30+ days (soft) or 60+ days (hard) via Android Usage Stats."
        )
        else -> "CULPRIT HUNTER" to listOf(
            "• Switch between DRAIN, SPACE, and SHIELD to inspect battery, memory, storage, network, and privacy."
        )
    }

    val padX = 12f * dp
    val cardLeft = vitalsModalRect.left + padX
    val cardRight = vitalsModalRect.right - padX
    val cardTop = vitalsModalRect.top + 42f * dp
    val textMaxW = (cardRight - cardLeft - 20f * dp).coerceAtLeast(80f * dp)

    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT
        textSize = 9.0f * dp
        color = Color.argb(235, 228, 238, 252)
    }
    val wrappedLines = ArrayList<String>()
    for (b in bullets) {
        wrappedLines.addAll(wrapHudBubbleLines(b, bodyPaint, textMaxW))
    }

    val lineStep = 12.6f * dp
    val cardH = (26f * dp) + (wrappedLines.size * lineStep) + (22f * dp)
    vitalsInfoCardRect.set(cardLeft, cardTop, cardRight, cardTop + cardH)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    bgPaint.style = Paint.Style.FILL
    bgPaint.color = Color.argb(250, 12, 16, 26)
    canvas.drawRoundRect(vitalsInfoCardRect, 10f * dp, 10f * dp, bgPaint)
    bgPaint.style = Paint.Style.STROKE
    bgPaint.strokeWidth = 1.15f * dp
    bgPaint.color = accent
    canvas.drawRoundRect(vitalsInfoCardRect, 10f * dp, 10f * dp, bgPaint)

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        textSize = 9.6f * dp
        color = accent
    }
    canvas.drawText(heading, vitalsInfoCardRect.left + 10f * dp, vitalsInfoCardRect.top + 17f * dp, titlePaint)

    var curY = vitalsInfoCardRect.top + 33f * dp
    for (ln in wrappedLines) {
        canvas.drawText(ln, vitalsInfoCardRect.left + 10f * dp, curY, bodyPaint)
        curY += lineStep
    }

    bodyPaint.textSize = 7.8f * dp
    bodyPaint.color = Color.argb(165, 195, 215, 245)
    canvas.drawText("Tap this card or ! to close", vitalsInfoCardRect.left + 10f * dp, vitalsInfoCardRect.bottom - 8f * dp, bodyPaint)
}
