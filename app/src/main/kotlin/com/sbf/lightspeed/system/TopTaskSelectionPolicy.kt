package com.sbf.lightspeed.system

/**
 * Pure-Kotlin top-window / floating-freeform task selection policy for [TaskInspector] and [TopAppCloser].
 *
 * Ensures graceful close-app / remove-from-recents always targets visible floating/freeform windows
 * (Android 12-16 AOSP `WINDOWING_MODE_FREEFORM` and OEM floating modes such as TCL Android 16)
 * instead of closing the underlying fullscreen app or aborting when opened over the Home screen.
 */
internal object TopTaskSelectionPolicy {
    const val WINDOWING_MODE_UNDEFINED = 0
    const val WINDOWING_MODE_FULLSCREEN = 1
    const val WINDOWING_MODE_PINNED = 2
    const val WINDOWING_MODE_SPLIT_SCREEN_PRIMARY = 3
    const val WINDOWING_MODE_SPLIT_SCREEN_SECONDARY = 4
    const val WINDOWING_MODE_FREEFORM = 5
    const val WINDOWING_MODE_MULTI_WINDOW = 6

    data class TaskSnapshot(
        val taskId: Int,
        val packageName: String,
        val componentName: String? = null,
        val windowingMode: Int = WINDOWING_MODE_UNDEFINED,
        val isVisible: Boolean = true,
        val isFocused: Boolean = false,
        val isLauncherOrSystem: Boolean = false,
        val zOrderIndex: Int = 0
    )

    data class A11yWindowSnapshot(
        val packageName: String,
        val layer: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val isFocused: Boolean = false,
        val isActive: Boolean = false,
        val isPip: Boolean = false,
        val isOwnOrSystem: Boolean = false,
        val isLauncher: Boolean = false
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)

        fun intersects(other: A11yWindowSnapshot): Boolean {
            return left < other.right && right > other.left && top < other.bottom && bottom > other.top
        }
    }

    data class A11yWindowSelection(
        val packageName: String? = null,
        val isFloatingOverAnotherWindow: Boolean = false,
        val isOnHomeScreen: Boolean = false
    )

    /**
     * Standard AOSP freeform is mode 5; OEMs (TCL, Transsion, MIUI, ColorOS) may also allocate
     * custom floating/freeform mode IDs >= 10 while keeping fullscreen=1, pinned=2, split=3/4/6.
     */
    fun isFloatingWindowingMode(windowingMode: Int): Boolean =
        windowingMode == WINDOWING_MODE_FREEFORM || windowingMode >= 10

    /**
     * Selects the single top closeable task from a top-to-bottom Z-ordered list of live tasks.
     *
     * Rules:
     * 1. Invisible tasks and PiP (`WINDOWING_MODE_PINNED`) are ignored.
     * 2. If any visible non-system floating/freeform task exists, prefer the focused one (or topmost
     *    by Z-order) — even if a fullscreen app underneath or the Home launcher currently holds focus.
     * 3. Otherwise, if a visible non-system task is explicitly focused (e.g. active split-screen pane),
     *    select it.
     * 4. Otherwise, if the topmost visible task is the Home launcher / system, return null.
     * 5. Otherwise, return the topmost visible non-system task.
     */
    fun selectTopCloseableTask(tasksTopToBottom: List<TaskSnapshot>): TaskSnapshot? {
        val visibleNonPip = tasksTopToBottom
            .filter { it.isVisible && it.windowingMode != WINDOWING_MODE_PINNED && it.packageName.isNotBlank() }
            .sortedBy { it.zOrderIndex }

        if (visibleNonPip.isEmpty()) return null

        val visibleFloatingApps = visibleNonPip.filter {
            !it.isLauncherOrSystem && isFloatingWindowingMode(it.windowingMode)
        }
        if (visibleFloatingApps.isNotEmpty()) {
            return visibleFloatingApps.firstOrNull { it.isFocused } ?: visibleFloatingApps.first()
        }

        val focusedApp = visibleNonPip.firstOrNull { !it.isLauncherOrSystem && it.isFocused }
        if (focusedApp != null) return focusedApp

        val topmost = visibleNonPip.first()
        if (topmost.isLauncherOrSystem) return null
        return topmost
    }

    /**
     * Selects the top closeable application window from `AccessibilityService.windows` snapshots.
     * Detects floating/freeform windows sitting at a higher Z-layer over a fullscreen app or Home
     * screen, without confusing side-by-side non-overlapping split-screen panes for floating overlays.
     */
    fun selectTopAccessibleAppWindow(
        windows: List<A11yWindowSnapshot>,
        screenWidth: Int,
        screenHeight: Int
    ): A11yWindowSelection {
        val minW = (screenWidth * 0.12f).toInt().coerceAtLeast(1)
        val minH = (screenHeight * 0.12f).toInt().coerceAtLeast(1)
        val valid = windows
            .filter { !it.isPip && !it.isOwnOrSystem && it.packageName.isNotBlank() && it.width >= minW && it.height >= minH }
            .sortedByDescending { it.layer }

        if (valid.isEmpty()) return A11yWindowSelection()

        val maxFullscreenW = (screenWidth * 0.92f).toInt()
        val maxFullscreenH = (screenHeight * 0.88f).toInt()

        // 1. Check for floating/freeform app windows sitting above & overlapping a lower app/Home window
        val floatingApps = valid.filter { candidate ->
            if (candidate.isLauncher) return@filter false
            val isSmallerThanFullscreen = candidate.width < maxFullscreenW || candidate.height < maxFullscreenH
            val overlapsLowerWindow = valid.any { lower ->
                lower !== candidate && lower.layer < candidate.layer && candidate.intersects(lower)
            }
            isSmallerThanFullscreen && overlapsLowerWindow
        }
        if (floatingApps.isNotEmpty()) {
            val chosen = floatingApps.firstOrNull { it.isFocused || it.isActive } ?: floatingApps.first()
            return A11yWindowSelection(
                packageName = chosen.packageName,
                isFloatingOverAnotherWindow = true,
                isOnHomeScreen = false
            )
        }

        // 2. No floating app window detected: check if a non-launcher app is focused (e.g. split-screen)
        val topmost = valid.first()
        if (topmost.isLauncher) {
            return A11yWindowSelection(packageName = null, isFloatingOverAnotherWindow = false, isOnHomeScreen = true)
        }

        val focusedApp = valid.firstOrNull { !it.isLauncher && (it.isFocused || it.isActive) }
        val chosen = focusedApp ?: topmost
        return A11yWindowSelection(
            packageName = chosen.packageName,
            isFloatingOverAnotherWindow = false,
            isOnHomeScreen = false
        )
    }

    private val TASK_ID_REGEX = Regex("""#(\d+)""")
    private val AFFINITY_PKG_REGEX = Regex("""\bA=(?:\d+:)?([a-zA-Z0-9_.]+)""")
    private val COMPONENT_ATTR_REGEX = Regex("""\b(?:realActivity|origActivity|topActivity|I)=([a-zA-Z0-9_.]+)/([^\s,}]+)""")
    private val MODE_REGEX = Regex("""\b(?:mode|mWindowingMode)=([a-zA-Z0-9_-]+)""")

    /**
     * Parses `dumpsys activity activities` output into top-to-bottom Z-ordered [TaskSnapshot] entries
     * preserving visibility (`visible=true/false`), windowing mode (`mode=freeform/floating/pinned/multi-window`),
     * home/recents task types, and `topResumedActivity` focus.
     */
    fun parseVisibleTasksFromActivitiesDump(
        dumpText: String,
        isProtectedPkg: (String) -> Boolean
    ): List<TaskSnapshot> {
        if (dumpText.isBlank()) return emptyList()

        var topResumedTaskId: Int? = null
        var topResumedPkg: String? = null
        for (rawLine in dumpText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("topResumedActivity=") || line.contains("topResumedActivity=ActivityRecord{")) {
                val parsed = TaskInspector.parseResumedActivityRecord(line)
                if (parsed != null) {
                    topResumedPkg = parsed.first
                    topResumedTaskId = parsed.third
                    break
                }
            }
        }

        data class MutableTask(
            val taskId: Int,
            var pkg: String?,
            var comp: String?,
            var windowingMode: Int,
            var isVisible: Boolean,
            var isHomeOrRecents: Boolean,
            val zOrder: Int
        )

        val tasks = mutableListOf<MutableTask>()
        var current: MutableTask? = null
        var zIndex = 0

        for (rawLine in dumpText.lineSequence()) {
            val line = rawLine.trim()
            if (line.contains("Task{")) {
                val id = TASK_ID_REGEX.find(line)?.groupValues?.get(1)?.toIntOrNull()
                if (id != null && id > 0) {
                    val isHomeOrRecents = line.contains("type=home") || line.contains("type=recents")
                    val visible = when {
                        line.contains("visible=false") -> false
                        line.contains("visible=true") -> true
                        line.contains("visibleRequested=true") -> true
                        else -> true
                    }
                    val modeStr = MODE_REGEX.find(line)?.groupValues?.get(1)?.lowercase()
                    val mode = parseWindowingModeString(modeStr)
                    val compMatch = COMPONENT_ATTR_REGEX.find(line)
                    val pkgFromComp = compMatch?.groupValues?.get(1)
                    val compStr = compMatch?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
                    val pkg = pkgFromComp ?: AFFINITY_PKG_REGEX.find(line)?.groupValues?.get(1)

                    val mt = MutableTask(
                        taskId = id,
                        pkg = pkg,
                        comp = compStr,
                        windowingMode = mode,
                        isVisible = visible,
                        isHomeOrRecents = isHomeOrRecents,
                        zOrder = zIndex++
                    )
                    tasks.add(mt)
                    current = mt
                }
                continue
            }

            val cur = current ?: continue
            if (cur.windowingMode == WINDOWING_MODE_UNDEFINED && line.contains("mWindowingMode=")) {
                val modeStr = MODE_REGEX.find(line)?.groupValues?.get(1)?.lowercase()
                cur.windowingMode = parseWindowingModeString(modeStr)
            }
            if (line.contains("mResumedActivity:") || line.contains("mResumedActivity=") || line.contains("ActivityRecord{")) {
                val parsed = TaskInspector.parseResumedActivityRecord(line)
                if (parsed != null && (parsed.third == null || parsed.third == cur.taskId)) {
                    if (cur.pkg.isNullOrBlank()) cur.pkg = parsed.first
                    if (cur.comp.isNullOrBlank()) cur.comp = "${parsed.first}/${parsed.second}"
                }
            } else if (cur.comp.isNullOrBlank()) {
                val compMatch = COMPONENT_ATTR_REGEX.find(line)
                if (compMatch != null) {
                    if (cur.pkg.isNullOrBlank()) cur.pkg = compMatch.groupValues[1]
                    cur.comp = "${compMatch.groupValues[1]}/${compMatch.groupValues[2]}"
                }
            }
        }

        // Convert leaf/concrete tasks (those with a resolved package or home/recents type)
        val result = ArrayList<TaskSnapshot>(tasks.size)
        for (t in tasks) {
            val pkg = t.pkg ?: if (t.isHomeOrRecents) "home" else continue
            val isProtected = t.isHomeOrRecents || isProtectedPkg(pkg)
            val isFocused = (topResumedTaskId != null && t.taskId == topResumedTaskId) ||
                (topResumedTaskId == null && topResumedPkg != null && pkg == topResumedPkg)
            result.add(
                TaskSnapshot(
                    taskId = t.taskId,
                    packageName = pkg,
                    componentName = t.comp,
                    windowingMode = t.windowingMode,
                    isVisible = t.isVisible,
                    isFocused = isFocused,
                    isLauncherOrSystem = isProtected,
                    zOrderIndex = t.zOrder
                )
            )
        }
        return result
    }

    internal fun parseWindowingModeString(modeStr: String?): Int = when {
        modeStr == null -> WINDOWING_MODE_UNDEFINED
        modeStr == "freeform" || modeStr.contains("freeform") || modeStr.contains("floating") || modeStr.contains("mini") ->
            WINDOWING_MODE_FREEFORM
        modeStr == "pinned" || modeStr.contains("pip") ->
            WINDOWING_MODE_PINNED
        modeStr == "multi-window" || modeStr.contains("split") ->
            WINDOWING_MODE_MULTI_WINDOW
        modeStr == "fullscreen" ->
            WINDOWING_MODE_FULLSCREEN
        else -> modeStr.toIntOrNull() ?: WINDOWING_MODE_UNDEFINED
    }
}
