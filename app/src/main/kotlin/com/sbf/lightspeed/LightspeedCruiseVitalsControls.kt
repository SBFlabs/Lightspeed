package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import kotlin.math.abs

/**
 * Shared Culprit Hunter interactive header controls:
 * 1. [VitalsGearedWheelState] — 1:1 Canvas replica of `GuidebookLanguageSlider`'s horizontal rolling
 *    thumbwheel (`‹ PREV | [ ACTIVE ] | NEXT ›` with `CLOCK_TICK` drag detents and peek taps).
 * 2. [VitalsCycleSquareState] — Compact thumb-side square/pill (`~46dp`) supporting:
 *    - Tap: step `+1` cyclic
 *    - Swipe Left / Right: step `-1` / `+1` in place (`CLOCK_TICK`)
 *    - Swipe Up: jump straight to highest/last option (`lastIndex`, e.g. `7D` / `30D`)
 *    - Swipe Down: jump straight to first/lowest option (`0`, e.g. `1H`)
 * 3. [drawVitalsInlineTriad] — Compact 2-line pure-Kotlin Canvas vector telemetry cluster
 *    (color-reactive Thermometer + 2 stacked micro-lines for RAM chip & Battery/Watt bolt)
 *    that fits inline on the exact same `28dp` row as the `[ LIVE | SPAN ]` geared wheel.
 */
internal class VitalsGearedWheelState(val id: String) {
    val trackRect = RectF()
    val leftPeekRect = RectF()
    val rightPeekRect = RectF()
    val centerRect = RectF()
    var slideOffset: Float = 0f

    fun clear() {
        trackRect.setEmpty()
        leftPeekRect.setEmpty()
        rightPeekRect.setEmpty()
        centerRect.setEmpty()
    }
}

internal class VitalsCycleSquareState(val id: String) {
    val rect = RectF()
    var slideOffset: Float = 0f

    fun clear() {
        rect.setEmpty()
    }
}

internal object VitalsControlsTouchCoordinator {
    val drainModeWheel = VitalsGearedWheelState("drain_mode")
    val drainSortWheel = VitalsGearedWheelState("drain_sort")
    val storageSortWheel = VitalsGearedWheelState("storage_sort")
    val networkTransportWheel = VitalsGearedWheelState("network_transport")
    val privacyFilterWheel = VitalsGearedWheelState("privacy_filter")

    val drainSpanSquare = VitalsCycleSquareState("drain_span")
    val networkSpanSquare = VitalsCycleSquareState("network_span")
    val storageVolumeSquare = VitalsCycleSquareState("storage_volume")

    var spanRevealFraction: Float = 0f

    var activeWheel: VitalsGearedWheelState? = null
    var wheelLastX: Float = 0f
    var wheelAccumX: Float = 0f

    var activeSquare: VitalsCycleSquareState? = null
    var squareDownX: Float = 0f
    var squareDownY: Float = 0f
    var squareLastX: Float = 0f
    var squareAccumX: Float = 0f
    var squareVerticalFired: Boolean = false
    var squareHorizontalStepped: Boolean = false

    fun clearAllHitRects() {
        drainModeWheel.clear()
        drainSortWheel.clear()
        storageSortWheel.clear()
        networkTransportWheel.clear()
        privacyFilterWheel.clear()
        drainSpanSquare.clear()
        networkSpanSquare.clear()
        storageVolumeSquare.clear()
    }

    fun resetActiveDrag() {
        activeWheel = null
        wheelAccumX = 0f
        activeSquare = null
        squareAccumX = 0f
        squareVerticalFired = false
        squareHorizontalStepped = false
    }

    fun findWheelAt(x: Float, y: Float): VitalsGearedWheelState? {
        val all = listOf(
            drainModeWheel,
            drainSortWheel,
            storageSortWheel,
            networkTransportWheel,
            privacyFilterWheel
        )
        return all.firstOrNull { !it.trackRect.isEmpty && it.trackRect.contains(x, y) }
    }

    fun findSquareAt(x: Float, y: Float): VitalsCycleSquareState? {
        val all = listOf(
            drainSpanSquare,
            networkSpanSquare,
            storageVolumeSquare
        )
        return all.firstOrNull { !it.rect.isEmpty && it.rect.contains(x, y) }
    }
}

internal var vitalsPrivacyFilterMode: String = "all" // all | flagged | blocked

internal val VITALS_PRIVACY_FILTER_OPTIONS = listOf(
    "all" to "ALL",
    "flagged" to "FLAGGED",
    "blocked" to "BLOCKED"
)

internal fun isVitalsLeftHandedRtl(): Boolean =
    LightspeedLocaleEngine.state.rtlLayout

internal fun LightspeedCruiseOverlay.drawVitalsGearedWheel(
    canvas: Canvas,
    state: VitalsGearedWheelState,
    left: Float,
    top: Float,
    right: Float,
    height: Float,
    options: List<Pair<String, String>>,
    selectedKey: String,
    accent: Int,
    dp: Float
) {
    if (options.isEmpty() || right - left < 44f * dp) {
        state.clear()
        return
    }
    if (abs(state.slideOffset) > 0.02f) {
        state.slideOffset *= 0.68f
        if (abs(state.slideOffset) <= 0.02f) state.slideOffset = 0f
        else postInvalidateOnAnimation()
    }

    state.trackRect.set(left, top, right, top + height)
    val ar = Color.red(accent)
    val ag = Color.green(accent)
    val ab = Color.blue(accent)
    val trackCorner = 7.5f * dp

    // Outer thumbwheel track (matches Guidebook HorizontalLanguageWheel)
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(20, 255, 255, 255)
    canvas.drawRoundRect(state.trackRect, trackCorner, trackCorner, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.85f * dp
    highlightPaint.color = Color.argb(46, 255, 255, 255)
    canvas.drawRoundRect(state.trackRect, trackCorner, trackCorner, highlightPaint)

    val trackW = state.trackRect.width()
    val peekW = (trackW * 0.25f).coerceIn(24f * dp, 52f * dp)
    state.leftPeekRect.set(left, top, left + peekW, top + height)
    state.rightPeekRect.set(right - peekW, top, right, top + height)
    val centerPad = 2.6f * dp
    state.centerRect.set(
        state.leftPeekRect.right + 1.8f * dp,
        top + centerPad,
        state.rightPeekRect.left - 1.8f * dp,
        top + height - centerPad
    )

    val curIdx = options.indexOfFirst { it.first == selectedKey }.let { if (it < 0) 0 else it }
    val prevIdx = (curIdx - 1 + options.size) % options.size
    val nextIdx = (curIdx + 1) % options.size
    val activeLabel = options[curIdx].second
    val prevLabel = options[prevIdx].second
    val nextLabel = options[nextIdx].second

    // Center active rolling slot
    val centerCorner = 5.5f * dp
    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(48, ar, ag, ab)
    canvas.drawRoundRect(state.centerRect, centerCorner, centerCorner, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.85f * dp
    highlightPaint.color = Color.argb(138, ar, ag, ab)
    canvas.drawRoundRect(state.centerRect, centerCorner, centerCorner, highlightPaint)

    // Left / Right geared detent ticks & peek labels
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    val peekFont = if (trackW < 135f * dp) 7.1f * dp else 7.9f * dp
    textPaint.textSize = peekFont
    val peekFm = textPaint.fontMetrics
    val peekBaseY = top + height * 0.5f - (peekFm.descent + peekFm.ascent) * 0.5f
    textPaint.color = Color.argb(92, 232, 240, 252)
    val maxPeekTextW = (peekW - 4f * dp).coerceAtLeast(16f * dp)
    canvas.drawText(
        clipTextToWidth("‹ $prevLabel", maxPeekTextW),
        state.leftPeekRect.centerX(),
        peekBaseY,
        textPaint
    )
    canvas.drawText(
        clipTextToWidth("$nextLabel ›", maxPeekTextW),
        state.rightPeekRect.centerX(),
        peekBaseY,
        textPaint
    )

    val saveCenter = canvas.save()
    canvas.clipRect(state.centerRect)
    val slidePx = state.slideOffset * (state.centerRect.width() * 0.28f)
    textPaint.textSize = if (trackW < 135f * dp) 8.4f * dp else 9.1f * dp
    val actFm = textPaint.fontMetrics
    val actBaseY = state.centerRect.centerY() - (actFm.descent + actFm.ascent) * 0.5f
    textPaint.color = Color.WHITE
    canvas.drawText(
        clipTextToWidth(activeLabel, (state.centerRect.width() - 6f * dp).coerceAtLeast(20f * dp)),
        state.centerRect.centerX() + slidePx,
        actBaseY,
        textPaint
    )
    canvas.restoreToCount(saveCenter)
}

/**
 * Draws the compact 4-way swipeable & tappable Span / Option Square (`[ 6H ]`, `[ TODAY ]`, `[ INT ]`).
 * Tap or swipe L/R steps in place; swipe Up jumps to highest span; swipe Down jumps to lowest span.
 */
internal fun LightspeedCruiseOverlay.drawVitalsCycleSquare(
    canvas: Canvas,
    state: VitalsCycleSquareState,
    left: Float,
    top: Float,
    right: Float,
    height: Float,
    activeLabel: String,
    accent: Int,
    dp: Float
) {
    if (right - left < 18f * dp) {
        state.clear()
        return
    }
    if (abs(state.slideOffset) > 0.02f) {
        state.slideOffset *= 0.65f
        if (abs(state.slideOffset) <= 0.02f) state.slideOffset = 0f
        else postInvalidateOnAnimation()
    }
    state.rect.set(left, top, right, top + height)
    val ar = Color.red(accent)
    val ag = Color.green(accent)
    val ab = Color.blue(accent)
    val corner = 7.0f * dp

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(62, ar, ag, ab)
    canvas.drawRoundRect(state.rect, corner, corner, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.95f * dp
    highlightPaint.color = Color.argb(190, ar, ag, ab)
    canvas.drawRoundRect(state.rect, corner, corner, highlightPaint)

    // Subtle top & bottom micro-chevrons hinting Up/Down jump capability
    val cx = state.rect.centerX()
    val chevW = 2.4f * dp
    val chevH = 1.6f * dp
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1.0f * dp
    highlightPaint.color = Color.argb(135, ar, ag, ab)
    val topY = state.rect.top + 3.8f * dp
    canvas.drawLine(cx - chevW, topY + chevH, cx, topY, highlightPaint)
    canvas.drawLine(cx, topY, cx + chevW, topY + chevH, highlightPaint)
    val botY = state.rect.bottom - 3.8f * dp
    canvas.drawLine(cx - chevW, botY - chevH, cx, botY, highlightPaint)
    canvas.drawLine(cx, botY, cx + chevW, botY - chevH, highlightPaint)

    val save = canvas.save()
    canvas.clipRect(state.rect)
    textPaint.textAlign = Paint.Align.CENTER
    textPaint.typeface = Typeface.DEFAULT_BOLD
    textPaint.textSize = if (activeLabel.length >= 5) 7.7f * dp else 8.8f * dp
    textPaint.color = Color.WHITE
    val fm = textPaint.fontMetrics
    val slideX = state.slideOffset * (state.rect.width() * 0.22f)
    canvas.drawText(
        clipTextToWidth(activeLabel, state.rect.width() - 5f * dp),
        cx + slideX,
        state.rect.centerY() - (fm.descent + fm.ascent) * 0.5f,
        textPaint
    )
    canvas.restoreToCount(save)
}

/**
 * Draws the compact 2-line pure-Kotlin Canvas vector telemetry cluster (`Temp` + stacked `RAM` / `Batt·W`)
 * inside the exact `height` (`28dp`) row so `[3 Vitals] + [Geared Wheel] + [Span Square]` fit cleanly on 1 row.
 */
internal fun LightspeedCruiseOverlay.drawVitalsInlineTriad(
    canvas: Canvas,
    left: Float,
    top: Float,
    height: Float,
    dp: Float
): Float {
    val snap = LightspeedCruiseHudPods.latestBatterySnapshot
    val hasSnap = LightspeedCruiseHudPods.hasBatterySnapshot
    val triadW = 104f * dp
    val rect = vitalsInlineTriadRect
    rect.set(left, top, left + triadW, top + height)

    highlightPaint.style = Paint.Style.FILL
    highlightPaint.color = Color.argb(24, 255, 255, 255)
    canvas.drawRoundRect(rect, 7f * dp, 7f * dp, highlightPaint)
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.8f * dp
    highlightPaint.color = Color.argb(46, 255, 255, 255)
    canvas.drawRoundRect(rect, 7f * dp, 7f * dp, highlightPaint)

    // 1. Left Block (~37dp): Color-reactive Canvas Thermometer Vector + 2-line Temp & °C/°F
    val tempColor = if (!hasSnap) {
        Color.argb(170, 255, 255, 255)
    } else when {
        snap.tempC >= 42 -> Color.rgb(248, 113, 113) // Hot red
        snap.tempC >= 38 -> Color.rgb(251, 191, 36)  // Warm amber
        snap.tempC <= 32 -> Color.rgb(56, 189, 248)  // Cool ice blue
        else -> Color.rgb(45, 212, 191)              // Optimal teal
    }
    val thermX = left + 7.5f * dp
    val thermTop = top + 5.2f * dp
    val thermBot = top + height - 5.2f * dp
    val bulbR = 2.7f * dp
    val bulbCy = thermBot - bulbR
    val stemTop = thermTop + 1.0f * dp
    val stemBot = bulbCy - bulbR * 0.5f

    // Thermometer glass outline
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1.25f * dp
    highlightPaint.strokeCap = Paint.Cap.ROUND
    highlightPaint.color = Color.argb(150, Color.red(tempColor), Color.green(tempColor), Color.blue(tempColor))
    canvas.drawLine(thermX, stemTop, thermX, stemBot, highlightPaint)
    // Mercury fill level proportional to 20..48°C
    val fillFrac = if (hasSnap) ((snap.tempC - 20f) / 28f).coerceIn(0.18f, 1f) else 0.18f
    val mercTop = stemBot - (stemBot - stemTop) * fillFrac
    highlightPaint.strokeWidth = 1.6f * dp
    highlightPaint.color = tempColor
    canvas.drawLine(thermX, mercTop, thermX, bulbCy, highlightPaint)
    highlightPaint.style = Paint.Style.FILL
    canvas.drawCircle(thermX, bulbCy, bulbR, highlightPaint)

    val formattedTemp = if (hasSnap) LightspeedCruiseHudPods.formatTemp(context, snap.tempC) else "--"
    val unitStr = if (LightspeedCruiseHudPods.isTempFahrenheit(context)) "°F" else "°C"
    val numOnly = if (hasSnap) formattedTemp.filter { it.isDigit() || it == '-' }.ifEmpty { "${snap.tempC}" } else "--"

    textPaint.textAlign = Paint.Align.LEFT
    textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    textPaint.textSize = 8.8f * dp
    textPaint.color = tempColor
    canvas.drawText(numOnly, thermX + 5.2f * dp, top + 12.2f * dp, textPaint)
    textPaint.textSize = 6.9f * dp
    textPaint.color = Color.argb(195, Color.red(tempColor), Color.green(tempColor), Color.blue(tempColor))
    canvas.drawText(unitStr, thermX + 5.4f * dp, top + height - 4.8f * dp, textPaint)

    // Hairline divider between Temp block and stacked RAM/Battery lines
    val divX = left + 35.5f * dp
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 0.75f * dp
    highlightPaint.color = Color.argb(42, 255, 255, 255)
    canvas.drawLine(divX, top + 4.5f * dp, divX, top + height - 4.5f * dp, highlightPaint)

    // 2. Right Block (~66dp): 2 stacked micro-lines (Top = RAM Chip Vector + %, Bottom = Battery Bolt Vector + %/W)
    val ramPct = if (hasSnap && snap.totalRamGb > 0.1) ((snap.usedRamGb / snap.totalRamGb) * 100).toInt().coerceIn(0, 100) else 0
    val ramColor = if (!hasSnap) {
        Color.argb(170, 255, 255, 255)
    } else when {
        ramPct >= 86 -> Color.rgb(248, 113, 113)
        ramPct >= 72 -> Color.rgb(251, 191, 36)
        else -> Color.rgb(56, 189, 248)
    }
    val iconCx = divX + 6.2f * dp
    val row1Cy = top + 8.6f * dp
    val row2Cy = top + height - 8.2f * dp

    // Micro RAM chip vector (rounded die + 2 side pins)
    val chipR = 2.6f * dp
    highlightPaint.style = Paint.Style.STROKE
    highlightPaint.strokeWidth = 1.1f * dp
    highlightPaint.color = ramColor
    canvas.drawRoundRect(
        RectF(iconCx - chipR, row1Cy - chipR * 0.8f, iconCx + chipR, row1Cy + chipR * 0.8f),
        1.1f * dp,
        1.1f * dp,
        highlightPaint
    )
    canvas.drawLine(iconCx - chipR - 1.3f * dp, row1Cy, iconCx - chipR, row1Cy, highlightPaint)
    canvas.drawLine(iconCx + chipR, row1Cy, iconCx + chipR + 1.3f * dp, row1Cy, highlightPaint)

    val ramStr = if (hasSnap) "$ramPct% ${String.format(java.util.Locale.US, "%.1fG", snap.usedRamGb)}" else "--"
    val maxLineW = (rect.right - (iconCx + 5.2f * dp) - 3f * dp).coerceAtLeast(24f * dp)
    textPaint.textSize = 7.4f * dp
    textPaint.color = Color.WHITE
    val fm1 = textPaint.fontMetrics
    canvas.drawText(
        clipTextToWidth(ramStr, maxLineW),
        iconCx + 5.0f * dp,
        row1Cy - (fm1.descent + fm1.ascent) * 0.5f,
        textPaint
    )

    // Micro Battery / Lightning Bolt vector
    val isCharging = hasSnap && (snap.wattageStr.startsWith("+") || snap.isCharging)
    val batColor = if (!hasSnap) {
        Color.argb(170, 255, 255, 255)
    } else when {
        isCharging -> Color.rgb(74, 222, 128)
        snap.levelPct <= 20 -> Color.rgb(248, 113, 113)
        else -> Color.rgb(165, 243, 252)
    }
    if (isCharging) {
        val bolt = Path().apply {
            moveTo(iconCx + 0.7f * dp, row2Cy - 3.3f * dp)
            lineTo(iconCx - 2.1f * dp, row2Cy + 0.3f * dp)
            lineTo(iconCx + 0.3f * dp, row2Cy + 0.3f * dp)
            lineTo(iconCx - 0.7f * dp, row2Cy + 3.3f * dp)
            lineTo(iconCx + 2.1f * dp, row2Cy - 0.3f * dp)
            lineTo(iconCx - 0.3f * dp, row2Cy - 0.3f * dp)
            close()
        }
        highlightPaint.style = Paint.Style.FILL
        highlightPaint.color = batColor
        canvas.drawPath(bolt, highlightPaint)
    } else {
        val bw = 2.8f * dp
        val bh = 2.0f * dp
        highlightPaint.style = Paint.Style.STROKE
        highlightPaint.strokeWidth = 1.05f * dp
        highlightPaint.color = batColor
        canvas.drawRoundRect(
            RectF(iconCx - bw, row2Cy - bh, iconCx + bw * 0.85f, row2Cy + bh),
            1f * dp,
            1f * dp,
            highlightPaint
        )
        highlightPaint.style = Paint.Style.FILL
        canvas.drawRect(iconCx + bw * 0.85f, row2Cy - bh * 0.45f, iconCx + bw * 1.2f, row2Cy + bh * 0.45f, highlightPaint)
    }

    val cleanWatt = snap.wattageStr.replace(" ", "")
    val batStr = if (!hasSnap) "--" else if (cleanWatt.isNotBlank()) "${snap.levelPct}% $cleanWatt" else "${snap.levelPct}%"
    textPaint.color = batColor
    val fm2 = textPaint.fontMetrics
    canvas.drawText(
        clipTextToWidth(batStr, maxLineW),
        iconCx + 5.0f * dp,
        row2Cy - (fm2.descent + fm2.ascent) * 0.5f,
        textPaint
    )

    return rect.right
}

internal fun LightspeedCruiseOverlay.stepVitalsWheelById(wheel: VitalsGearedWheelState, direction: Int) {
    if (direction == 0) return
    wheel.slideOffset = if (direction > 0) 1f else -1f
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

    fun <T> cycleKey(options: List<Pair<T, *>>, current: T): T {
        if (options.isEmpty()) return current
        val idx = options.indexOfFirst { it.first == current }.let { if (it < 0) 0 else it }
        val next = (idx + direction + options.size) % options.size
        return options[next].first
    }

    when (wheel.id) {
        "drain_mode" -> {
            vitalsLiveMode = !vitalsLiveMode
            if (vitalsLiveMode) vitalsSelectedBucketIndex = -1
        }
        "drain_sort" -> {
            when (vitalsActiveTabKey) {
                "cpu" -> {
                    vitalsCpuSortMode = cycleKey(vitalsTaskSortOptions("cpu"), vitalsCpuSortMode)
                }
                "wakelocks" -> {
                    vitalsWakeSortMode = cycleKey(vitalsTaskSortOptions("wakelocks"), vitalsWakeSortMode)
                }
                else -> {
                    vitalsRamSortBySwap = !vitalsRamSortBySwap
                }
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
        }
        "storage_sort" -> {
            vitalsStorageSortKey = cycleKey(LightspeedStorageAnalyzer.SORT_OPTIONS, vitalsStorageSortKey)
            vitalsStorageSortReversed = false
            applyStorageFilterAndSort(persistPrefs = true)
        }
        "oldapps_filter" -> {
            val opts = listOf(
                VitalsOldAppsState.FILTER_ALL to "",
                VitalsOldAppsState.FILTER_SDK to "",
                VitalsOldAppsState.FILTER_STALE to "",
                VitalsOldAppsState.FILTER_DORMANT to ""
            )
            VitalsOldAppsState.filter = cycleKey(opts, VitalsOldAppsState.filter)
            vitalsModalScroller.forceFinished(true)
            vitalsModalScrollOffset = 0f
        }
        "network_transport" -> {
            val hasCell = LightspeedNetworkUsageAnalyzer.hasCellularCapability(context)
            val opts = LightspeedNetworkUsageAnalyzer.transportOptionsFor(hasCell)
            vitalsNetworkState.transportFilter = cycleKey(opts, vitalsNetworkState.transportFilter)
            vitalsNetworkState.applyFilter()
            vitalsModalScroller.forceFinished(true)
            vitalsModalScrollOffset = 0f
        }
        "privacy_filter" -> {
            val opts = listOf("all" to "", "flagged" to "", "blocked" to "")
            vitalsPrivacyFilterMode = cycleKey(opts, vitalsPrivacyFilterMode)
            vitalsModalScroller.forceFinished(true)
            vitalsModalScrollOffset = 0f
        }
    }
    invalidate()
}

/**
 * Steps or jumps a 4-way swipeable [VitalsCycleSquareState]:
 * - [jumpToEnd] == null: step by [stepDir] (`-1` or `+1` cyclic)
 * - [jumpToEnd] == true: Swipe Up -> jump directly to highest/last option (`lastIndex`)
 * - [jumpToEnd] == false: Swipe Down -> jump directly to first/lowest option (`0`)
 */
internal fun LightspeedCruiseOverlay.stepVitalsSquareById(
    square: VitalsCycleSquareState,
    stepDir: Int = 1,
    jumpToEnd: Boolean? = null
) {
    fun resolveNext(options: List<String>, current: String): String {
        if (options.isEmpty()) return current
        if (jumpToEnd == true) return options.last()
        if (jumpToEnd == false) return options.first()
        val idx = options.indexOf(current).let { if (it < 0) 0 else it }
        return options[(idx + stepDir + options.size) % options.size]
    }

    square.slideOffset = when {
        jumpToEnd == true -> 1f
        jumpToEnd == false -> -1f
        stepDir >= 0 -> 1f
        else -> -1f
    }
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

    when (square.id) {
        "drain_span" -> {
            val next = resolveNext(VITALS_SPAN_OPTIONS.map { it.first }, vitalsModalSpanKey)
            if (vitalsModalSpanKey != next) {
                vitalsModalSpanKey = next
                vitalsSelectedBucketIndex = -1
            }
        }
        "network_span" -> {
            val next = resolveNext(LightspeedNetworkUsageAnalyzer.SPAN_OPTIONS.map { it.first }, vitalsNetworkState.spanKey)
            if (vitalsNetworkState.spanKey != next) {
                vitalsNetworkState.spanKey = next
                loadVitalsNetworkTabAsync(forceRefresh = false)
            }
        }
        "storage_volume" -> {
            val next = resolveNext(LightspeedStorageAnalyzer.VOLUME_OPTIONS.map { it.first }, vitalsStorageVolumeFilter)
            if (vitalsStorageVolumeFilter != next) {
                vitalsStorageVolumeFilter = next
                applyStorageFilterAndSort(persistPrefs = true)
            }
        }
    }
    invalidate()
}
