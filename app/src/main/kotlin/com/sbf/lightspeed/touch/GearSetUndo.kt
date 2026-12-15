package com.sbf.lightspeed

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import com.sbf.lightspeed.system.lsString

/**
 * In-memory Undo slot for the most recently deleted Cockpit Gear Set.
 * Only the set id + position are kept (set contents are stored under the id and are untouched by delete);
 * the slot is cleared on restore, replacement, or after [UNDO_WINDOW_MS].
 */
internal class GearSetUndoState {
    var setId: String? = null
        private set
    var index: Int = 0
        private set
    var isLeftFlank: Boolean = false
        private set
    private var expiresAtMs: Long = 0L

    fun arm(setId: String, index: Int, isLeftFlank: Boolean, nowMs: Long) {
        this.setId = setId
        this.index = index
        this.isLeftFlank = isLeftFlank
        this.expiresAtMs = nowMs + UNDO_WINDOW_MS
    }

    fun isActive(nowMs: Long): Boolean = setId != null && nowMs < expiresAtMs

    fun remainingMs(nowMs: Long): Long = (expiresAtMs - nowMs).coerceAtLeast(0L)

    fun clear() {
        setId = null
    }

    /** Reinserts the deleted id at its original index (clamped). Returns the restored index or null. */
    fun restoreInto(list: MutableList<String>, nowMs: Long): Int? {
        val id = setId ?: return null
        if (!isActive(nowMs) || id in list) { clear(); return null }
        val at = index.coerceIn(0, list.size)
        list.add(at, id)
        clear()
        return at
    }

    companion object {
        const val UNDO_WINDOW_MS = 5_000L
    }
}

/** Arms the Undo bar after a delete and schedules its expiry. */
internal fun LightspeedCruiseOverlay.armGearSetUndo(deletedId: String, deletedIndex: Int) {
    gearSetUndo.arm(deletedId, deletedIndex, isOpenedFromLeftFlank, SystemClock.uptimeMillis())
    removeCallbacks(gearSetUndoExpiry)
    postDelayed(gearSetUndoExpiry, GearSetUndoState.UNDO_WINDOW_MS + 50L)
    invalidate()
}

internal fun LightspeedCruiseOverlay.clearGearSetUndo() {
    removeCallbacks(gearSetUndoExpiry)
    gearSetUndo.clear()
}

/** Consumes touches on the Undo bar. Returns true when the event belongs to the bar. */
internal fun LightspeedCruiseOverlay.handleGearSetUndoTouch(event: MotionEvent): Boolean {
    val now = SystemClock.uptimeMillis()
    if (!gearSetUndo.isActive(now) || !gearSetUndoBarRect.contains(event.x, event.y)) return false
    if (event.action == MotionEvent.ACTION_UP) {
        val list = getGearSetsOrder(gearSetUndo.isLeftFlank).toMutableList()
        val restoredAt = gearSetUndo.restoreInto(list, now)
        removeCallbacks(gearSetUndoExpiry)
        if (restoredAt != null) {
            saveGearSetsOrder(isOpenedFromLeftFlank, list)
            activeGearSetIndex = restoredAt
            persistActiveGearSetIndex()
            triggerHardwareHaptic(30, 160)
        }
        invalidate()
    }
    return true
}

/** Draws the "Gear Set deleted - UNDO" bar near the bottom of the Hangar while the undo window is open. */
internal fun LightspeedCruiseOverlay.drawGearSetUndoBar(canvas: Canvas, accent: Int) {
    val now = SystemClock.uptimeMillis()
    if (!gearSetUndo.isActive(now)) { gearSetUndoBarRect.setEmpty(); return }
    val d = resources.displayMetrics.density
    val barW = (width - 32f * d).coerceAtMost(320f * d)
    val barH = 40f * d
    val left = (width - barW) / 2f
    val bottom = height - getHangarBottomInsetPx() - 16f * d
    val r = gearSetUndoBarRect
    r.set(left, bottom - barH, left + barW, bottom)

    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.style = Paint.Style.FILL
    p.color = android.graphics.Color.argb(240, 14, 18, 28)
    canvas.drawRoundRect(r, 12f * d, 12f * d, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 1.2f * d
    p.color = accent
    canvas.drawRoundRect(r, 12f * d, 12f * d, p)

    // Countdown strip
    val frac = gearSetUndo.remainingMs(now).toFloat() / GearSetUndoState.UNDO_WINDOW_MS
    p.style = Paint.Style.FILL
    p.color = android.graphics.Color.argb(150, android.graphics.Color.red(accent), android.graphics.Color.green(accent), android.graphics.Color.blue(accent))
    canvas.drawRoundRect(RectF(r.left + 10f * d, r.bottom - 5f * d, r.left + 10f * d + (r.width() - 20f * d) * frac, r.bottom - 3f * d), 1f * d, 1f * d, p)

    p.style = Paint.Style.FILL
    p.textSize = 11.5f * d
    p.isFakeBoldText = true
    p.textAlign = Paint.Align.LEFT
    p.color = android.graphics.Color.argb(235, 255, 255, 255)
    val cy = r.centerY() - (p.fontMetrics.ascent + p.fontMetrics.descent) / 2f - 2f * d
    canvas.drawText(lsString(R.string.ck_gear_deleted).ifBlank { "Gear Set deleted" }, r.left + 14f * d, cy, p)
    p.textAlign = Paint.Align.RIGHT
    p.color = accent
    canvas.drawText(lsString(R.string.ck_gear_undo).ifBlank { "UNDO" }, r.right - 14f * d, cy, p)

    postInvalidateDelayed(50L) // animate countdown strip until expiry
}
