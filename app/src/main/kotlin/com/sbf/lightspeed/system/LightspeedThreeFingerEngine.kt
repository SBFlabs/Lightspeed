package com.sbf.lightspeed.system

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

enum class ThreeFingerDirection(
    val prefKey: String,
    val defaultAction: String
) {
    DOWN(LightspeedPreferences.KEY_THREE_FINGER_SWIPE_DOWN, LightspeedPreferences.DEFAULT_THREE_FINGER_SWIPE_DOWN),
    LEFT(LightspeedPreferences.KEY_THREE_FINGER_SWIPE_LEFT, LightspeedPreferences.DEFAULT_THREE_FINGER_SWIPE_LEFT),
    RIGHT(LightspeedPreferences.KEY_THREE_FINGER_SWIPE_RIGHT, LightspeedPreferences.DEFAULT_THREE_FINGER_SWIPE_RIGHT),
    UP(LightspeedPreferences.KEY_THREE_FINGER_SWIPE_UP, LightspeedPreferences.DEFAULT_THREE_FINGER_SWIPE_UP)
}

internal data class TouchDeviceSpec(
    val devicePath: String,
    val minTravelUnits: Int,
    val initialSlot: Int = 0,
    val rejectedTouchPaths: List<String> = emptyList()
)

/**
 * Pure-JVM Linux multi-touch Type-B (`getevent -l`) parser for GMD-style 3-finger directional swipes.
 * Tracks per-slot pointer lifecycles, self-heals on `BTN_TOUCH UP` and stale slots, snapshots
 * baselines once all 3 fingers land, and emits at most one [ThreeFingerDirection] per chord after
 * coherent multi-finger travel past [minTravelUnits].
 */
internal class ThreeFingerGestureParser(
    private val minTravelUnits: Int = 140,
    private val cooldownMs: Long = 420L,
    private val initialSlot: Int = 0
) {
    private data class SlotTrack(
        var x: Int = 0,
        var y: Int = 0,
        var hasX: Boolean = false,
        var hasY: Boolean = false,
        var chordStartX: Int = 0,
        var chordStartY: Int = 0,
        var chordArmed: Boolean = false,
        var lastEventMs: Long = 0L
    )

    private val activeSlots = LinkedHashMap<Int, SlotTrack>()
    private val releasedInCurrentFrame = HashSet<Int>()
    private var currentSlot: Int = initialSlot
    private var chordConsumed: Boolean = false
    private var lastTriggerMs: Long = 0L

    fun reset() {
        activeSlots.clear()
        releasedInCurrentFrame.clear()
        currentSlot = initialSlot
        chordConsumed = false
    }

    /**
     * Feeds one `getevent -l` output line and returns a detected [ThreeFingerDirection] on
     * `SYN_REPORT` when a coherent 3-finger swipe completes.
     */
    fun feedLine(
        line: String,
        displayRotation: Int = Surface.ROTATION_0,
        nowMs: Long = 0L
    ): ThreeFingerDirection? = feedLine(line, nowMs) { displayRotation }

    fun feedLine(
        line: String,
        nowMs: Long = 0L,
        rotationProvider: () -> Int
    ): ThreeFingerDirection? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val tokens = trimmed.split(WHITESPACE_REGEX)
        if (tokens.size < 3) return null

        // Format from `getevent -l <dev>`: EV_ABS ABS_MT_POSITION_X 000001e0
        // (Or with device prefix: /dev/input/event4: EV_ABS ABS_MT_POSITION_X 000001e0)
        val offset = if (tokens[0].endsWith(":")) 1 else 0
        if (tokens.size < offset + 3) return null
        val type = tokens[offset]
        val code = tokens[offset + 1]
        val rawVal = tokens[offset + 2]

        when (type) {
            "EV_KEY" -> {
                if (code == "BTN_TOUCH") {
                    val isTouchUp = rawVal.equals("UP", ignoreCase = true) || parseHexOrDec(rawVal) == 0
                    if (isTouchUp) {
                        // All fingers left the digitizer: purge any residual or mid-attach zombie slots.
                        activeSlots.clear()
                        releasedInCurrentFrame.clear()
                        chordConsumed = false
                    }
                }
                return null
            }
            "EV_ABS" -> {
                val parsed = parseHexOrDec(rawVal) ?: return null
                when (code) {
                    "ABS_MT_SLOT" -> {
                        currentSlot = parsed
                    }
                    "ABS_MT_TRACKING_ID" -> {
                        if (rawVal.equals("ffffffff", ignoreCase = true) || parsed < 0) {
                            activeSlots.remove(currentSlot)
                            releasedInCurrentFrame.add(currentSlot)
                            if (activeSlots.size < 3) {
                                activeSlots.values.forEach { it.chordArmed = false }
                            }
                            if (activeSlots.size < 2) {
                                chordConsumed = false
                            }
                        } else {
                            if (nowMs > 0L) pruneStaleSlots(nowMs)
                            releasedInCurrentFrame.remove(currentSlot)
                            // Always allocate a fresh SlotTrack (handles Linux Type-B direct ID replacement without -1).
                            activeSlots[currentSlot] = SlotTrack(lastEventMs = nowMs)
                            // Re-snapshot simultaneous chord baseline whenever a new finger joins.
                            activeSlots.values.forEach { it.chordArmed = false }
                        }
                    }
                    "ABS_MT_POSITION_X" -> {
                        if (currentSlot in releasedInCurrentFrame) return null
                        if (nowMs > 0L && currentSlot !in activeSlots) pruneStaleSlots(nowMs)
                        val tr = activeSlots.getOrPut(currentSlot) { SlotTrack(lastEventMs = nowMs) }
                        tr.x = parsed
                        tr.hasX = true
                        if (nowMs > 0L) tr.lastEventMs = nowMs
                    }
                    "ABS_MT_POSITION_Y" -> {
                        if (currentSlot in releasedInCurrentFrame) return null
                        if (nowMs > 0L && currentSlot !in activeSlots) pruneStaleSlots(nowMs)
                        val tr = activeSlots.getOrPut(currentSlot) { SlotTrack(lastEventMs = nowMs) }
                        tr.y = parsed
                        tr.hasY = true
                        if (nowMs > 0L) tr.lastEventMs = nowMs
                    }
                }
                return null
            }
            "EV_SYN" -> {
                if (code == "SYN_REPORT") {
                    releasedInCurrentFrame.clear()
                    return evaluateOnSyn(rotationProvider, nowMs)
                }
                return null
            }
            else -> return null
        }
    }

    private fun pruneStaleSlots(nowMs: Long) {
        val iter = activeSlots.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            val lastMs = entry.value.lastEventMs
            if (lastMs > 0L && (nowMs - lastMs) > STALE_SLOT_TIMEOUT_MS) {
                iter.remove()
            }
        }
    }

    private fun parseHexOrDec(token: String): Int? {
        val clean = token.trim().removePrefix("0x").removePrefix("0X")
        if (clean.equals("ffffffff", ignoreCase = true)) return -1
        return clean.toLongOrNull(16)?.toInt() ?: clean.toIntOrNull()
    }

    private fun evaluateOnSyn(rotationProvider: () -> Int, nowMs: Long): ThreeFingerDirection? {
        if (nowMs > 0L && activeSlots.size > 3) {
            pruneStaleSlots(nowMs)
        }
        if (activeSlots.size != 3) {
            if (activeSlots.size < 2) chordConsumed = false
            return null
        }
        val tracks = activeSlots.values.toList()
        if (tracks.any { !it.hasX || !it.hasY }) return null

        // Arm baseline once all 3 fingers have valid initial coordinates
        if (tracks.any { !it.chordArmed }) {
            tracks.forEach {
                it.chordStartX = it.x
                it.chordStartY = it.y
                it.chordArmed = true
            }
            return null
        }

        if (chordConsumed) return null
        if (nowMs > 0L && lastTriggerMs > 0L && (nowMs - lastTriggerMs) < cooldownMs) return null

        val displayRotation = rotationProvider()

        var sumDx = 0f
        var sumDy = 0f
        val dxs = FloatArray(3)
        val dys = FloatArray(3)
        for (i in 0 until 3) {
            val rawDx = (tracks[i].x - tracks[i].chordStartX).toFloat()
            val rawDy = (tracks[i].y - tracks[i].chordStartY).toFloat()
            val (sdx, sdy) = mapRawDeltaToScreen(rawDx, rawDy, displayRotation)
            dxs[i] = sdx
            dys[i] = sdy
            sumDx += sdx
            sumDy += sdy
        }

        val avgDx = sumDx / 3f
        val avgDy = sumDy / 3f
        val absDx = abs(avgDx)
        val absDy = abs(avgDy)
        // 0.35f individual floor accommodates natural splayed/curved outer-finger arcs while
        // rejecting resting-thumb + 2-finger scrolling.
        val minIndiv = minTravelUnits * 0.35f

        val detected = when {
            absDy >= minTravelUnits && absDy >= absDx * 1.25f -> {
                if (avgDy > 0f && dys.all { it >= minIndiv }) ThreeFingerDirection.DOWN
                else if (avgDy < 0f && dys.all { it <= -minIndiv }) ThreeFingerDirection.UP
                else null
            }
            absDx >= minTravelUnits && absDx >= absDy * 1.25f -> {
                if (avgDx > 0f && dxs.all { it >= minIndiv }) ThreeFingerDirection.RIGHT
                else if (avgDx < 0f && dxs.all { it <= -minIndiv }) ThreeFingerDirection.LEFT
                else null
            }
            else -> null
        }

        if (detected != null) {
            chordConsumed = true
            lastTriggerMs = nowMs
        }
        return detected
    }

    companion object {
        private const val STALE_SLOT_TIMEOUT_MS = 8_000L
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val DEVICE_PATH_REGEX = Regex("^/dev/input/event[0-9]+$")
        private val VALUE_REGEX = Regex("value\\s+(-?\\d+)")
        private val MIN_VALUE_REGEX = Regex("min\\s+(-?\\d+)")
        private val MAX_VALUE_REGEX = Regex("max\\s+(-?\\d+)")

        private data class CandidateDevice(
            val devicePath: String,
            val name: String,
            val hasMtX: Boolean,
            val hasMtY: Boolean,
            val minX: Int,
            val maxX: Int,
            val minY: Int,
            val maxY: Int,
            val hasMtSlot: Boolean,
            val initialSlot: Int,
            val maxSlot: Int,
            val hasTrackingId: Boolean,
            val hasPropDirect: Boolean,
            val hasPropPointer: Boolean,
            val hasPenTool: Boolean
        )

        internal fun mapRawDeltaToScreen(
            rawDx: Float,
            rawDy: Float,
            displayRotation: Int
        ): Pair<Float, Float> = when (displayRotation) {
            Surface.ROTATION_90 -> rawDy to -rawDx
            Surface.ROTATION_180 -> -rawDx to -rawDy
            Surface.ROTATION_270 -> -rawDy to rawDx
            else -> rawDx to rawDy
        }

        internal fun parseTouchscreenInfo(geteventPlOutput: String): Pair<String, Int>? =
            parseTouchscreenSpec(geteventPlOutput)?.let { it.devicePath to it.minTravelUnits }

        /**
         * Parses `getevent -pl` across ALL input devices and scores candidates so direct physical
         * touchscreens (`INPUT_PROP_DIRECT`, e.g. `sec_touchscreen`, `mtk-tpd`, `fts_ts`) always
         * win over virtual/pointer touchpads (`sec_touchpad` `INPUT_PROP_POINTER`), stylus nodes
         * (`fts_ts,pen`), and virtual uinput forwarders (`lsinputd`), while scaling [TouchDeviceSpec.minTravelUnits]
         * proportionally for subpixel digitizers (e.g. 16x `17279x38975`).
         */
        internal fun parseTouchscreenSpec(geteventPlOutput: String): TouchDeviceSpec? {
            val candidates = ArrayList<CandidateDevice>()

            var currentDev: String? = null
            var currentName = ""
            var minX = 0
            var maxX = 0
            var minY = 0
            var maxY = 0
            var hasMtX = false
            var hasMtY = false
            var hasMtSlot = false
            var initialSlot = 0
            var maxSlot = 0
            var hasTrackingId = false
            var hasPropDirect = false
            var hasPropPointer = false
            var hasPenTool = false

            fun flushCurrent() {
                val dev = currentDev ?: return
                if (hasMtX && hasMtY && DEVICE_PATH_REGEX.matches(dev)) {
                    candidates.add(
                        CandidateDevice(
                            devicePath = dev,
                            name = currentName,
                            hasMtX = hasMtX,
                            hasMtY = hasMtY,
                            minX = minX,
                            maxX = maxX,
                            minY = minY,
                            maxY = maxY,
                            hasMtSlot = hasMtSlot,
                            initialSlot = initialSlot,
                            maxSlot = maxSlot,
                            hasTrackingId = hasTrackingId,
                            hasPropDirect = hasPropDirect,
                            hasPropPointer = hasPropPointer,
                            hasPenTool = hasPenTool
                        )
                    )
                }
            }

            for (rawLine in geteventPlOutput.lineSequence()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("add device") -> {
                        flushCurrent()
                        currentDev = line.substringAfter(":", "").trim()
                        currentName = ""
                        minX = 0
                        maxX = 0
                        minY = 0
                        maxY = 0
                        hasMtX = false
                        hasMtY = false
                        hasMtSlot = false
                        initialSlot = 0
                        maxSlot = 0
                        hasTrackingId = false
                        hasPropDirect = false
                        hasPropPointer = false
                        hasPenTool = false
                    }
                    line.startsWith("name:") -> {
                        currentName = line.substringAfter("name:", "").trim().trim('"')
                    }
                    line.contains("ABS_MT_SLOT") -> {
                        hasMtSlot = true
                        initialSlot = VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: initialSlot
                        maxSlot = MAX_VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: maxSlot
                    }
                    line.contains("ABS_MT_TRACKING_ID") -> {
                        hasTrackingId = true
                    }
                    line.contains("ABS_MT_POSITION_X") -> {
                        hasMtX = true
                        minX = MIN_VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: minX
                        maxX = MAX_VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: maxX
                    }
                    line.contains("ABS_MT_POSITION_Y") -> {
                        hasMtY = true
                        minY = MIN_VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: minY
                        maxY = MAX_VALUE_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: maxY
                    }
                    line.contains("INPUT_PROP_DIRECT") -> {
                        hasPropDirect = true
                    }
                    line.contains("INPUT_PROP_POINTER") -> {
                        hasPropPointer = true
                    }
                    line.contains("BTN_TOOL_PEN") || line.contains("BTN_STYLUS") -> {
                        hasPenTool = true
                    }
                }
            }
            flushCurrent()

            if (candidates.isEmpty()) return null

            fun scoreCandidate(c: CandidateDevice): Int? {
                val lower = c.name.lowercase()
                // Never attach to virtual uinput / Lightspeed power-key forwarders or 2-finger-max nodes.
                if (lower.contains("lsinputd") || lower.contains("uinput") || lower.contains("virtual")) {
                    return null
                }
                if (c.hasMtSlot && c.maxSlot in 1..1) {
                    return null
                }
                var score = 0
                if (c.hasPropDirect) score += 1000
                if (c.hasPropPointer && !c.hasPropDirect) score -= 800
                if (c.hasMtSlot && c.maxSlot >= 2) score += 250
                if (c.hasTrackingId) score += 150
                val isPenOrPad = lower.contains("touchpad") ||
                    lower.contains("trackpad") ||
                    lower.contains("mouse") ||
                    lower.contains("stylus") ||
                    lower.endsWith(",pen") ||
                    lower.endsWith("_pen") ||
                    lower.contains("pen")
                if (isPenOrPad) {
                    score -= 600
                } else if (
                    lower.contains("touchscreen") ||
                    lower.contains("touch") ||
                    lower.contains("mtk-tpd") ||
                    lower.contains("fts_ts") ||
                    lower.contains("goodix") ||
                    lower.contains("synaptics") ||
                    lower.contains("focaltech") ||
                    lower.contains("novatek") ||
                    lower.contains("nvtcapacitive") ||
                    lower.contains("himax") ||
                    lower.contains("ilitek")
                ) {
                    score += 200
                }
                if (c.hasPenTool && !c.hasPropDirect) {
                    score -= 400
                }
                return score
            }

            val scored = candidates.mapNotNull { c -> scoreCandidate(c)?.let { c to it } }
            val winner = scored.maxByOrNull { it.second }?.first ?: return null
            val rejectedPaths = candidates.map { it.devicePath }.filter { it != winner.devicePath }

            val spanX = (winner.maxX - winner.minX).let { if (it > 0) it else 1080 }
            val spanY = (winner.maxY - winner.minY).let { if (it > 0) it else 1080 }
            val minSpan = minOf(spanX, spanY)
            // ~8.5% of physical narrowest screen span across both 1x (1080 -> 91) and 16x subpixel (17279 -> 1468) digitizers.
            val threshold = (minSpan * 0.085f).toInt().coerceAtLeast(80)

            return TouchDeviceSpec(
                devicePath = winner.devicePath,
                minTravelUnits = threshold,
                initialSlot = winner.initialSlot,
                rejectedTouchPaths = rejectedPaths
            )
        }
    }
}

/**
 * Experimental Labs GMD-style 3-finger gesture monitor powered by Shizuku `getevent -l`.
 * Never enables Accessibility Touch Exploration (TalkBack), so normal 1-finger and 2-finger
 * touch input remains 100% untouched.
 */
object LightspeedThreeFingerEngine {

    private const val TAG = "Lightspeed3Finger"
    private const val PID_FILE = "/data/local/tmp/ls3f.pid"

    @Volatile
    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var monitorJob: Job? = null
    private var activeProcess: Process? = null

    fun isEnabled(context: Context): Boolean =
        context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED, false)

    fun getActionForDirection(context: Context, dir: ThreeFingerDirection): String =
        context.defaultPrefs().getString(dir.prefKey, dir.defaultAction)?.trim().orEmpty()
            .ifEmpty { "none" }

    fun syncState(context: Context) {
        if (isEnabled(context) && LightspeedPreferences.isMasterFlightArmed(context) && ElevatedTaskCloser.isShizukuActive) {
            startMonitor(context)
        } else {
            stopMonitor()
        }
    }

    fun onScreenOff() {
        stopMonitor()
    }

    fun onScreenOn(context: Context) {
        syncState(context)
    }

    fun startMonitor(context: Context) {
        if (!isEnabled(context) || !LightspeedPreferences.isMasterFlightArmed(context) || !ElevatedTaskCloser.isShizukuActive) {
            stopMonitor()
            return
        }
        if (monitorJob?.isActive == true) return

        val appCtx = context.applicationContext
        monitorJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 1500L
            while (isActive && isEnabled(appCtx) && LightspeedPreferences.isMasterFlightArmed(appCtx) && ElevatedTaskCloser.isShizukuActive) {
                val spec = discoverTouchDevice()
                if (spec == null) {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    continue
                }

                // Pre-clean any stale PID or legacy orphan getevent in a separate short-lived command
                // (using `[g]etevent` regex character class so `pkill -f` never matches its own `sh -c` cmdline).
                cleanupStaleMonitorsBlocking(spec)

                val startCmd = "echo \$\$ > $PID_FILE; exec /system/bin/getevent -l ${spec.devicePath} 2>&1"
                val proc = ElevatedTaskCloser.execShizuku(startCmd)
                if (proc == null) {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
                    continue
                }

                activeProcess = proc
                val parser = ThreeFingerGestureParser(
                    minTravelUnits = spec.minTravelUnits,
                    initialSlot = spec.initialSlot
                )
                val startedAt = SystemClock.elapsedRealtime()
                try {
                    val reader = proc.inputStream.bufferedReader()
                    while (isActive && isEnabled(appCtx) && LightspeedPreferences.isMasterFlightArmed(appCtx) && ElevatedTaskCloser.isShizukuActive) {
                        val line = reader.readLine() ?: break
                        backoffMs = 1500L
                        val detected = parser.feedLine(line, SystemClock.uptimeMillis()) {
                            resolveDisplayRotation(appCtx)
                        }
                        if (detected != null) {
                            withContext(Dispatchers.Main) {
                                dispatchDetectedGesture(appCtx, detected)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "3-finger stream ended: ${e.message}")
                } finally {
                    try { proc.destroy() } catch (_: Exception) {}
                    if (activeProcess === proc) activeProcess = null
                    cleanupRemotePidAsync()
                }

                if (!isActive || !isEnabled(appCtx) || !LightspeedPreferences.isMasterFlightArmed(appCtx) || !ElevatedTaskCloser.isShizukuActive) break
                delay(backoffMs)
                backoffMs = if (SystemClock.elapsedRealtime() - startedAt > 30_000L) 1500L
                else (backoffMs * 2).coerceAtMost(120_000L)
            }
        }
    }

    fun stopMonitor() {
        val hadActiveMonitor = monitorJob != null || activeProcess != null
        monitorJob?.cancel()
        monitorJob = null
        try {
            activeProcess?.destroy()
        } catch (_: Exception) {}
        activeProcess = null
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        if (hadActiveMonitor && ElevatedTaskCloser.isShizukuActive) {
            scope.launch(Dispatchers.IO) {
                cleanupRemotePidBlocking()
            }
        }
    }

    private fun cleanupStaleMonitorsBlocking(spec: TouchDeviceSpec) {
        if (!ElevatedTaskCloser.isShizukuActive) return
        val allTouchPaths = (listOf(spec.devicePath) + spec.rejectedTouchPaths)
            .filter { it.matches(Regex("^/dev/input/event[0-9]+$")) }
            .distinct()
        val cleanupCmd = buildString {
            append("if [ -f $PID_FILE ]; then kill -9 \$(cat $PID_FILE) 2>/dev/null || true; rm -f $PID_FILE; fi")
            for (path in allTouchPaths) {
                append("; pkill -9 -f '[g]etevent -l $path' 2>/dev/null || true")
            }
        }
        val proc = ElevatedTaskCloser.execShizuku(cleanupCmd) ?: return
        try {
            proc.waitFor()
        } catch (_: Exception) {
        } finally {
            try { proc.destroy() } catch (_: Exception) {}
        }
    }

    private fun cleanupRemotePidAsync() {
        if (!ElevatedTaskCloser.isShizukuActive) return
        cleanupRemotePidBlocking()
    }

    private fun cleanupRemotePidBlocking() {
        val proc = ElevatedTaskCloser.execShizuku(
            "if [ -f $PID_FILE ]; then kill -9 \$(cat $PID_FILE) 2>/dev/null || true; rm -f $PID_FILE; fi"
        ) ?: return
        try {
            proc.waitFor()
        } catch (_: Exception) {
        } finally {
            try { proc.destroy() } catch (_: Exception) {}
        }
    }

    private fun discoverTouchDevice(): TouchDeviceSpec? {
        val proc = ElevatedTaskCloser.execShizuku("/system/bin/getevent -pl 2>&1") ?: return null
        return try {
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            ThreeFingerGestureParser.parseTouchscreenSpec(out)
        } catch (e: Exception) {
            logSwallowed(TAG, "discoverTouchDevice", e)
            null
        } finally {
            try { proc.destroy() } catch (_: Exception) {}
        }
    }

    private fun resolveDisplayRotation(context: Context): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
                ?: Surface.ROTATION_0
        }
    } catch (_: Exception) {
        Surface.ROTATION_0
    }

    private fun dispatchDetectedGesture(context: Context, dir: ThreeFingerDirection) {
        if (!LightspeedPreferences.isMasterFlightArmed(context)) return
        val action = getActionForDirection(context, dir)
        if (action.isBlank() || action == "none") return
        LightspeedHapticEngine.click(context)
        ActionDispatcher.execute(context, action)
    }
}
