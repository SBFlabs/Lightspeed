package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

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

    val (heading, bullets) = when (vitalsActiveTabKey) {
        "cpu" -> "DRAIN · CPU ACTIVITY" to listOf(
            "• Ranks running apps by live CPU load and recent foreground/background processor cycles.",
            "• Filters: TOTAL (combined CPU time), ACTIVE (foreground usage), BG (background drain).",
            "• Tap STOP to force-stop a runaway app immediately via Shizuku."
        )
        "wakelocks" -> "DRAIN · WAKELOCKS" to listOf(
            "• A Wakelock prevents your CPU from entering deep sleep while the screen is off, silently draining battery overnight.",
            "• Filters: TIME (longest total held duration), COUNT (most frequent wake-ups), BG (screen-off partial locks).",
            "• High-count wakelocks from social/messaging apps are the #1 cause of standby drain."
        )
        "ram" -> "SPACE · RAM & SWAP (ZRAM)" to listOf(
            "• RAM is live working memory. SWAP (ZRAM) is compressed RAM overflow used when physical memory fills up.",
            "• High SWAP means Android is compressing/evicting background apps, which causes lag and reloads.",
            "• Toggle RAM vs. SWAP sort below the chart to hunt down memory-heavy or heavily-swapped apps."
        )
        "storage" -> "SPACE · STORAGE & HEALTH COLORS" to listOf(
            "• Volume bar colors: GREEN (<75% used, healthy), AMBER (75–89% used, getting tight), RED (90%+ used or low free space).",
            "• SD states: HEALTHY (mounted R/W), READ-ONLY (write-locked), CORRUPT (unmountable), CHECKING (scanning).",
            "• Tap DEL on any user app for INSTANT (silent Shizuku) or PROMPT (Android uninstall sheet)."
        )
        "network" -> "SHIELD · NETWORK TRAFFIC" to listOf(
            "• Reads real per-app Wi-Fi and Cellular byte counters from Android's NetworkStatsManager.",
            "• Filter by ALL, WIFI, or CELL and switch time spans (1H, TODAY, 7D, 30D) to spot silent background uploaders."
        )
        "privacy" -> "SHIELD · PRIVACY & NETWORK CONTROLS" to listOf(
            "• Score: offline audit of declared & granted permissions (Green = low risk, Amber = moderate, Red = sensitive).",
            "• NET: full internet kill-switch blocking both Wi-Fi & Mobile Data (Android 12+, requires Shizuku).",
            "• BG: choose OFF, DATA (blocks metered mobile background data only), or ALL BG (blocks all background execution, Wi-Fi, Data & wakeups). Long-press BG for system data settings.",
            "• LAN: blocks local Wi-Fi network access (Android 17+ only)."
        )
        "oldapps" -> "SHIELD · OLD & UNUSED APPS" to listOf(
            "• LOW SDK: targets below Android 12 (API 31) — misses modern runtime permission & sandbox protections.",
            "• STALE: hasn't received an update from its developer in 12+ months.",
            "• DORMANT: installed but unused for 30+ days (soft) or 60+ days (hard) via Android Usage Stats."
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
