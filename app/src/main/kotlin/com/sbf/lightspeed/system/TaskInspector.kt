package com.sbf.lightspeed.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

object TaskInspector {
    private const val TAG = ElevatedTaskCloser.TAG

    fun isSystem(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p == "com.android.systemui" ||
               p == "com.sec.android.app.launcher" || 
               p.contains("android.app.taskedge") || 
               p.contains("android.app.edgetouch") || 
               p.contains("edgelighting") || 
               p.contains("screensplit") || 
               p.contains("freeform.sidebar")
    }

    fun isLauncherOrSystem(context: Context, pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return true
        if (pkg == context.packageName || pkg.startsWith("com.sbf.lightspeed")) return true
        if (pkg == "com.android.systemui") return true
        if (pkg == "com.android.settings") return false
        val defaultHome = LightspeedOrientationEngine.getDefaultLauncherPackage(context)
        if (!defaultHome.isNullOrBlank() && pkg == defaultHome) return true
        if (isSystem(pkg)) return true
        return false
    }

    fun isLauncherTask(context: Context, item: Any?): Boolean {
        if (item == null) return false
        try {
            val actType = try {
                item.javaClass.getField("activityType").getInt(item)
            } catch (_: Exception) {
                try {
                    item.javaClass.getMethod("getActivityType").invoke(item) as? Int ?: 0
                } catch (_: Exception) { 0 }
            }
            if (actType == 2 || actType == 3) return true

            val baseIntentField = try { item.javaClass.getField("baseIntent") } catch (_: Exception) { null }
            val intent = baseIntentField?.get(item) as? Intent
            if (intent?.categories?.contains(Intent.CATEGORY_HOME) == true) return true
            if (intent?.action == Intent.ACTION_MAIN && intent?.hasCategory(Intent.CATEGORY_HOME) == true) return true

            val topActivityField = try { item.javaClass.getField("topActivity") } catch (_: Exception) { null }
            val topActivity = topActivityField?.get(item) as? ComponentName
            val realActivityField = try { item.javaClass.getField("realActivity") } catch (_: Exception) { null }
            val realActivity = realActivityField?.get(item) as? ComponentName

            val resolvedComp = realActivity ?: topActivity ?: intent?.component
            val pkg = resolvedComp?.packageName ?: intent?.`package`

            if (isLauncherOrSystem(context, pkg)) return true
        } catch (e: Exception) {
            Log.w(TAG, "isLauncherTask error", e)
        }
        return false
    }

    fun parseResumedActivityRecord(line: String): Triple<String, String, Int?>? {
        val match = Regex("""ActivityRecord\{[^\}]*\s+([a-zA-Z0-9_.]+)/([^\s,}]+)\s+t(\d+)""").find(line)
            ?: return null
        val pkg = match.groupValues[1]
        val act = match.groupValues[2]
        val taskId = match.groupValues[3].toIntOrNull()
        return Triple(pkg, act, taskId)
    }

    data class ForegroundTaskInfo(
        val taskId: Int? = null,
        val packageName: String? = null,
        val componentName: String? = null,
        val windowingMode: Int = TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED,
        val isFloating: Boolean = false
    )

    internal fun inspectAccessibilityTopWindow(context: Context): TopTaskSelectionPolicy.A11yWindowSelection {
        val service = com.sbf.lightspeed.LightspeedAccessibilityService.instance
            ?: return TopTaskSelectionPolicy.A11yWindowSelection()
        val windows = try { service.windows } catch (_: Exception) { null }
            ?: return TopTaskSelectionPolicy.A11yWindowSelection()
        if (windows.isEmpty()) return TopTaskSelectionPolicy.A11yWindowSelection()

        val (screenW, screenH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val wm = context.getSystemService(android.view.WindowManager::class.java)
                val b = wm?.currentWindowMetrics?.bounds
                if (b != null && b.width() > 0 && b.height() > 0) b.width() to b.height()
                else context.resources.displayMetrics.let { it.widthPixels.coerceAtLeast(1) to it.heightPixels.coerceAtLeast(1) }
            } catch (_: Exception) {
                context.resources.displayMetrics.let { it.widthPixels.coerceAtLeast(1) to it.heightPixels.coerceAtLeast(1) }
            }
        } else {
            context.resources.displayMetrics.let { it.widthPixels.coerceAtLeast(1) to it.heightPixels.coerceAtLeast(1) }
        }

        val myPkg = context.packageName
        val rect = android.graphics.Rect()
        val snapshots = ArrayList<TopTaskSelectionPolicy.A11yWindowSnapshot>(windows.size)
        for (win in windows) {
            if (win.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = try { win.root } catch (_: Exception) { null } ?: continue
            val pkg = try { root.packageName?.toString() } catch (_: Exception) { null } ?: continue
            try { win.getBoundsInScreen(rect) } catch (_: Exception) { rect.setEmpty() }
            val isOwnOrSys = pkg == myPkg ||
                pkg.startsWith("com.sbf.lightspeed") ||
                pkg == "com.android.systemui" ||
                pkg.contains("systemui") ||
                LightspeedForegroundTracker.isInputMethodPackage(context, pkg) ||
                isSystem(pkg)
            val isLauncher = !isOwnOrSys && LightspeedOrientationEngine.isLauncherPackage(context, pkg)
            val isPip = try { win.isInPictureInPictureMode } catch (_: Exception) { false }
            val isFocused = try { win.isFocused } catch (_: Exception) { false }
            val isActive = try { win.isActive } catch (_: Exception) { false }
            val layer = try { win.layer } catch (_: Exception) { 0 }
            snapshots.add(
                TopTaskSelectionPolicy.A11yWindowSnapshot(
                    packageName = pkg,
                    layer = layer,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                    isFocused = isFocused,
                    isActive = isActive,
                    isPip = isPip,
                    isOwnOrSystem = isOwnOrSys,
                    isLauncher = isLauncher
                )
            )
        }
        return TopTaskSelectionPolicy.selectTopAccessibleAppWindow(snapshots, screenW, screenH)
    }

    private fun extractWindowingMode(taskInfo: Any?): Int {
        if (taskInfo == null) return TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED
        try {
            val direct = taskInfo.javaClass.methods.firstOrNull {
                it.name == "getWindowingMode" && it.parameterTypes.isEmpty()
            }?.invoke(taskInfo) as? Int
            if (direct != null && direct != TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED) return direct
        } catch (_: Exception) {}
        try {
            val config = taskInfo.javaClass.getField("configuration").get(taskInfo)
            val winCfg = config?.javaClass?.getField("windowConfiguration")?.get(config)
            val mode = winCfg?.javaClass?.getMethod("getWindowingMode")?.invoke(winCfg) as? Int
            if (mode != null) return mode
        } catch (_: Exception) {}
        return TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED
    }

    private fun extractBooleanFieldOrMethod(obj: Any?, fieldName: String, methodName: String, defaultVal: Boolean): Boolean {
        if (obj == null) return defaultVal
        try {
            return obj.javaClass.getField(fieldName).getBoolean(obj)
        } catch (_: Exception) {}
        try {
            val m = obj.javaClass.methods.firstOrNull { it.name == methodName && it.parameterTypes.isEmpty() }
            if (m != null) return (m.invoke(obj) as? Boolean) ?: defaultVal
        } catch (_: Exception) {}
        return defaultVal
    }

    private fun extractTaskIdFromInfo(item: Any?): Int {
        if (item == null) return -1
        val tId = try { item.javaClass.getField("taskId").getInt(item) } catch (_: Exception) { -1 }
        if (tId > 0) return tId
        val pId = try { item.javaClass.getField("persistentId").getInt(item) } catch (_: Exception) { -1 }
        return if (pId > 0) pId else -1
    }

    private fun extractTaskPkgAndComponent(item: Any?): Pair<String?, String?> {
        if (item == null) return null to null
        val intent = try { item.javaClass.getField("baseIntent").get(item) as? Intent } catch (_: Exception) { null }
        val topActivity = try { item.javaClass.getField("topActivity").get(item) as? ComponentName } catch (_: Exception) { null }
        val realActivity = try { item.javaClass.getField("realActivity").get(item) as? ComponentName } catch (_: Exception) { null }
        val resolvedComp = realActivity ?: topActivity ?: intent?.component
        val pkg = resolvedComp?.packageName ?: intent?.`package`
        return pkg to resolvedComp?.flattenToShortString()
    }

    private fun queryLiveRunningTaskSnapshotsViaAtm(context: Context, atm: Any): List<TopTaskSelectionPolicy.TaskSnapshot> {
        val focusedTaskId: Int = try {
            val focusedRoot = atm.javaClass.methods.firstOrNull {
                it.name == "getFocusedRootTaskInfo" && it.parameterTypes.isEmpty()
            }?.invoke(atm)
            extractTaskIdFromInfo(focusedRoot)
        } catch (_: Exception) { -1 }

        val rawTasks: List<*> = try {
            val getTasksMethod = atm.javaClass.methods
                .filter { it.name == "getTasks" }
                .sortedByDescending { it.parameterTypes.size }
                .firstOrNull { m ->
                    val p = m.parameterTypes
                    (p.size == 4 && p[0] == Int::class.javaPrimitiveType && p[1] == Boolean::class.javaPrimitiveType && p[2] == Boolean::class.javaPrimitiveType && p[3] == Int::class.javaPrimitiveType) ||
                        (p.size == 3 && p[0] == Int::class.javaPrimitiveType && p[1] == Boolean::class.javaPrimitiveType && p[2] == Boolean::class.javaPrimitiveType) ||
                        (p.size == 2 && p[0] == Int::class.javaPrimitiveType && p[1] == Boolean::class.javaPrimitiveType) ||
                        (p.size == 1 && p[0] == Int::class.javaPrimitiveType)
                }
            val invoked = when (getTasksMethod?.parameterTypes?.size) {
                4 -> getTasksMethod.invoke(atm, 12, false, false, 0)
                3 -> getTasksMethod.invoke(atm, 12, false, false)
                2 -> getTasksMethod.invoke(atm, 12, false)
                1 -> getTasksMethod.invoke(atm, 12)
                else -> null
            }
            (invoked as? List<*>) ?: emptyList<Any>()
        } catch (e: Exception) {
            Log.d(TAG, "IActivityTaskManager.getTasks failed", e)
            emptyList<Any>()
        }

        val myPkg = context.packageName
        val snapshots = ArrayList<TopTaskSelectionPolicy.TaskSnapshot>(rawTasks.size)
        rawTasks.forEachIndexed { idx, item ->
            if (item == null) return@forEachIndexed
            val tId = extractTaskIdFromInfo(item)
            if (tId <= 0) return@forEachIndexed
            val (pkg, comp) = extractTaskPkgAndComponent(item)
            if (pkg.isNullOrBlank()) return@forEachIndexed
            val mode = extractWindowingMode(item)
            val isVisible = extractBooleanFieldOrMethod(item, "isVisible", "isVisible", defaultVal = true)
            val isFocused = extractBooleanFieldOrMethod(item, "isFocused", "isFocused", defaultVal = false) ||
                (focusedTaskId > 0 && tId == focusedTaskId)
            val isProtected = pkg == myPkg || isLauncherTask(context, item)
            snapshots.add(
                TopTaskSelectionPolicy.TaskSnapshot(
                    taskId = tId,
                    packageName = pkg,
                    componentName = comp,
                    windowingMode = mode,
                    isVisible = isVisible,
                    isFocused = isFocused,
                    isLauncherOrSystem = isProtected,
                    zOrderIndex = idx
                )
            )
        }
        return snapshots
    }

    internal fun findTaskIdForPackage(context: Context, packageName: String, atm: Any? = null): Int? {
        if (packageName.isBlank()) return null
        val resolvedAtm = atm ?: ElevatedTaskCloser.getActivityTaskManager()
        if (resolvedAtm != null) {
            val running = queryLiveRunningTaskSnapshotsViaAtm(context, resolvedAtm)
            val runningMatch = running.firstOrNull { it.packageName == packageName && it.isVisible }
                ?: running.firstOrNull { it.packageName == packageName }
            if (runningMatch != null && runningMatch.taskId > 0) return runningMatch.taskId

            try {
                val getRecentTasksMethod = resolvedAtm.javaClass.methods.firstOrNull { it.name == "getRecentTasks" }
                if (getRecentTasksMethod != null) {
                    val rawResult = when (getRecentTasksMethod.parameterTypes.size) {
                        2 -> getRecentTasksMethod.invoke(resolvedAtm, 16, 0x0002)
                        3 -> getRecentTasksMethod.invoke(resolvedAtm, 16, 0x0002, 0)
                        4 -> getRecentTasksMethod.invoke(resolvedAtm, 16, 0x0002, 0, false)
                        else -> null
                    }
                    val recentList = rawResult?.let { it.javaClass.getMethod("getList").invoke(it) as? List<*> }.orEmpty()
                    for (task in recentList) {
                        val (pkg, _) = extractTaskPkgAndComponent(task)
                        if (pkg == packageName) {
                            val tid = extractTaskIdFromInfo(task)
                            if (tid > 0) return tid
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun getTopForegroundTaskInfo(context: Context): ForegroundTaskInfo {
        val myPkg = context.packageName
        var targetTaskId: Int? = null
        var targetPkg: String? = null
        var targetComponent: String? = null
        var targetMode: Int = TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED
        var targetIsFloating = false

        val a11ySelection = inspectAccessibilityTopWindow(context)

        if (!ElevatedTaskCloser.isShizukuActive) {
            if (!a11ySelection.packageName.isNullOrBlank()) {
                val pkg = a11ySelection.packageName
                val comp = try {
                    context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()
                } catch (_: Exception) { null }
                return ForegroundTaskInfo(
                    taskId = null,
                    packageName = pkg,
                    componentName = comp,
                    windowingMode = if (a11ySelection.isFloatingOverAnotherWindow) TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM else TopTaskSelectionPolicy.WINDOWING_MODE_UNDEFINED,
                    isFloating = a11ySelection.isFloatingOverAnotherWindow
                )
            }
            if (a11ySelection.isOnHomeScreen) {
                Log.i(TAG, "A11Y windows confirm Home screen with no floating app")
                return ForegroundTaskInfo(null, null, null)
            }

            val service = com.sbf.lightspeed.LightspeedAccessibilityService.instance
            val rawRoot = try { service?.rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }
            if (!rawRoot.isNullOrBlank() && isLauncherOrSystem(context, rawRoot)) {
                Log.i(TAG, "Active root is launcher/system ($rawRoot), no top app")
                return ForegroundTaskInfo(null, null, null)
            }
            fun isValid(p: String?) = !p.isNullOrBlank() && p != myPkg && !isLauncherOrSystem(context, p)
            val rawLast = com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage
            val pkg = if (isValid(rawRoot)) rawRoot else if (isValid(rawLast)) rawLast else null
            Log.w(TAG, "A11Y foreground lookup: pkg=$pkg")
            val comp = pkg?.let { p ->
                try {
                    context.packageManager.getLaunchIntentForPackage(p)?.component?.flattenToShortString()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to resolve launch intent component for $p", e)
                    null
                }
            }
            return ForegroundTaskInfo(null, pkg, comp)
        }

        // 1. Primary (Shizuku): Z-ordered live running tasks via IActivityTaskManager.getTasks (<2ms).
        // Properly surfaces visible floating/freeform tasks (AOSP mode=5 and OEM floating modes >= 10)
        // above fullscreen apps and over the Home screen instead of trusting history-sorted getRecentTasks[0].
        var resolvedAuthoritativelyFromRunningTasks = false
        var atm: Any? = null
        try {
            atm = ElevatedTaskCloser.getActivityTaskManager()
            if (atm != null) {
                val runningSnapshots = queryLiveRunningTaskSnapshotsViaAtm(context, atm)
                if (runningSnapshots.isNotEmpty()) {
                    resolvedAuthoritativelyFromRunningTasks = true
                    val selected = TopTaskSelectionPolicy.selectTopCloseableTask(runningSnapshots)
                    if (selected != null) {
                        targetTaskId = selected.taskId
                        targetPkg = selected.packageName
                        targetComponent = selected.componentName
                        targetMode = selected.windowingMode
                        targetIsFloating = TopTaskSelectionPolicy.isFloatingWindowingMode(selected.windowingMode)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Z-ordered running task lookup failed", e)
        }

        // 2. OEM Floating Window Cross-Check via AccessibilityService.windows:
        // If an OEM (e.g. TCL Android 16) hosts a visible floating window in a custom container that
        // was not marked freeform in getTasks (or while Home/underlying app held focus), prefer that
        // visible floating app window and resolve its real taskId.
        if (a11ySelection.isFloatingOverAnotherWindow &&
            !a11ySelection.packageName.isNullOrBlank() &&
            a11ySelection.packageName != targetPkg &&
            !targetIsFloating
        ) {
            val floatingPkg = a11ySelection.packageName
            val floatingTaskId = findTaskIdForPackage(context, floatingPkg, atm)
            Log.i(TAG, "A11Y floating window override: pkg=$floatingPkg taskId=$floatingTaskId (was pkg=$targetPkg)")
            targetTaskId = floatingTaskId
            targetPkg = floatingPkg
            targetComponent = null
            targetMode = TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM
            targetIsFloating = true
        }

        // If getTasks gave an authoritative Home-only answer with no floating window, stop here cleanly.
        if (resolvedAuthoritativelyFromRunningTasks && targetPkg == null) {
            Log.i(TAG, "Top visible running task is launcher/system with no floating window")
            return ForegroundTaskInfo(null, null, null)
        }

        // 3. Fallback 1 (Shizuku): Parse visible Z-ordered tasks from `dumpsys activity activities`
        if (targetPkg == null) {
            try {
                val process = ElevatedTaskCloser.execShizuku(
                    "dumpsys activity activities 2>&1 | grep -E 'Task\\{|topResumedActivity|mResumedActivity|realActivity=|origActivity=|mWindowingMode=' | head -n 140"
                )
                val dumpText = process?.readTextOrKill(2500L).orEmpty()
                if (dumpText.isNotBlank()) {
                    val dumpTasks = TopTaskSelectionPolicy.parseVisibleTasksFromActivitiesDump(dumpText) { pkg ->
                        pkg == myPkg || isLauncherOrSystem(context, pkg)
                    }
                    if (dumpTasks.isNotEmpty()) {
                        val selected = TopTaskSelectionPolicy.selectTopCloseableTask(dumpTasks)
                        if (selected == null) {
                            Log.i(TAG, "dumpsys visible tasks indicate Home screen with no floating window")
                            return ForegroundTaskInfo(null, null, null)
                        }
                        targetTaskId = selected.taskId
                        targetPkg = selected.packageName
                        targetComponent = selected.componentName
                        targetMode = selected.windowingMode
                        targetIsFloating = TopTaskSelectionPolicy.isFloatingWindowingMode(selected.windowingMode)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "dumpsys activity activities lookup failed", e)
            }
        }

        // 4. Fallback 2 (Shizuku): getRecentTasks + windowing-mode check, then mFocusedApp
        if (targetPkg == null && atm != null) {
            try {
                val getRecentTasksMethod = atm.javaClass.methods.firstOrNull { it.name == "getRecentTasks" }
                if (getRecentTasksMethod != null) {
                    val rawResult = when (getRecentTasksMethod.parameterTypes.size) {
                        2 -> getRecentTasksMethod.invoke(atm, 5, 0x0002)
                        3 -> getRecentTasksMethod.invoke(atm, 5, 0x0002, 0)
                        else -> null
                    }
                    val recentTasksList = rawResult?.let { it.javaClass.getMethod("getList").invoke(it) as? List<*> }.orEmpty()
                    if (recentTasksList.isNotEmpty()) {
                        val topItem = recentTasksList[0]
                        if (isLauncherTask(context, topItem)) {
                            Log.i(TAG, "Top recent task is launcher/system, no app in foreground")
                            return ForegroundTaskInfo(null, null, null)
                        }
                        val tId = extractTaskIdFromInfo(topItem)
                        val (pkg, comp) = extractTaskPkgAndComponent(topItem)
                        val mode = extractWindowingMode(topItem)
                        if (pkg != null && !isLauncherOrSystem(context, pkg) && pkg != myPkg && tId > 0) {
                            targetTaskId = tId
                            targetPkg = pkg
                            targetComponent = comp
                            targetMode = mode
                            targetIsFloating = TopTaskSelectionPolicy.isFloatingWindowingMode(mode)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Fallback getRecentTasks lookup failed", e)
            }
        }

        if (targetPkg == null) {
            try {
                val process = ElevatedTaskCloser.execShizuku("dumpsys window 2>&1 | grep -m 1 'mFocusedApp=ActivityRecord'")
                process?.let { p ->
                    val text = p.readTextOrKill().orEmpty()
                    for (line in text.lineSequence()) {
                        val parsed = parseResumedActivityRecord(line)
                        if (parsed != null) {
                            val (pkg, act, tId) = parsed
                            if (isLauncherOrSystem(context, pkg) || pkg == myPkg) {
                                Log.i(TAG, "dumpsys window focused app is launcher/system: $pkg")
                                return ForegroundTaskInfo(null, null, null)
                            }
                            targetTaskId = tId
                            targetPkg = pkg
                            targetComponent = "$pkg/$act"
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "dumpsys window lookup failed", e)
            }
        }

        if (targetPkg != null && targetComponent == null) {
            try {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPkg)
                targetComponent = launchIntent?.component?.flattenToShortString()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to resolve launch intent component for $targetPkg", e)
            }
        }

        return ForegroundTaskInfo(
            taskId = targetTaskId,
            packageName = targetPkg,
            componentName = targetComponent,
            windowingMode = targetMode,
            isFloating = targetIsFloating
        )
    }

    fun getTaskLinesFromDumpsys(): List<String> {
        val process = ElevatedTaskCloser.execShizuku("dumpsys activity activities 2>&1") ?: return emptyList()
        val lines = mutableListOf<String>()
        try {
            BufferedReader(InputStreamReader(process.inputStream)).useLines { seq ->
                for (line in seq) {
                    if (line.contains("Task{")) {
                        lines.add(line.trim())
                        if (lines.size >= 40) break
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading dumpsys activity activities", e)
        } finally {
            try { process.destroy() } catch (e: Exception) { logSwallowed(TAG, "getTaskLinesFromDumpsys:495", e) }
        }
        return lines
    }

    fun isSplittableTask(context: Context, taskId: Int?, pkg: String?): Boolean {
        if (taskId == null || taskId <= 0) {
            Log.w(TAG, "isSplittableTask refusal: taskId is invalid (taskId=$taskId, pkg=$pkg)")
            return false
        }
        if (pkg == "com.android.systemui") {
            Log.w(TAG, "isSplittableTask refusal: package is SystemUI (taskId=$taskId, pkg=$pkg)")
            return false
        }

        try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolveInfo = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            val defaultLauncherPkg = resolveInfo?.activityInfo?.packageName
            if (!pkg.isNullOrBlank() && defaultLauncherPkg != null && pkg == defaultLauncherPkg) {
                Log.w(TAG, "isSplittableTask refusal: package is default home launcher '$pkg' (taskId=$taskId)")
                return false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve default home launcher", e)
        }

        val taskLines = getTaskLinesFromDumpsys()
        val matchedLine = taskLines.firstOrNull {
            it.contains("#$taskId ") || it.contains("#$taskId}") || Regex("""(?<![A-Za-z0-9])id=$taskId""").containsMatchIn(it)
        }
        if (matchedLine != null && matchedLine.contains("type=home")) {
            Log.w(TAG, "isSplittableTask refusal: dumpsys line contains type=home '$matchedLine' (taskId=$taskId, pkg=$pkg)")
            return false
        }

        return true
    }

    fun isTaskInSplit(taskId: Int): Boolean {
        val taskLines = getTaskLinesFromDumpsys()
        val matchedLine = taskLines.firstOrNull {
            it.contains("#$taskId ") || it.contains("#$taskId}")
        }
        return matchedLine?.contains("mode=multi-window") == true
    }

    fun getSplitGroupTaskIds(taskId: Int): Set<Int> {
        val taskLines = getTaskLinesFromDumpsys()
        val matchedLine = taskLines.firstOrNull {
            it.contains("#$taskId ") || it.contains("#$taskId}")
        } ?: return emptySet()
        if (!matchedLine.contains("mode=multi-window")) return emptySet()

        val rootMatch = Regex("""rootTaskId=(\d+)""").find(matchedLine) ?: return emptySet()
        val rootId = rootMatch.groupValues[1]

        val result = mutableSetOf<Int>()
        result.add(taskId)
        for (line in taskLines) {
            if (line.contains("rootTaskId=$rootId") && line.contains("type=standard")) {
                val idMatch = Regex("""#(\d+)""").find(line)
                if (idMatch != null) {
                    idMatch.groupValues[1].toIntOrNull()?.let { result.add(it) }
                }
            }
        }
        return result
    }

    fun isTranssionActivityInMultiWindow(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val brand = (Build.BRAND ?: "").lowercase(Locale.US)
        val manufacturer = (Build.MANUFACTURER ?: "").lowercase(Locale.US)
        val isTranssion = brand.contains("infinix") ||
            brand.contains("tecno") ||
            brand.contains("itel") ||
            manufacturer.contains("transsion")
        if (!isTranssion) return false

        ElevatedTaskCloser.exemptHiddenApis()
        return try {
            val atm = ElevatedTaskCloser.getActivityTaskManager() ?: run {
                val smClass = Class.forName("android.os.ServiceManager")
                val getService = smClass.getMethod("getService", String::class.java)
                val binder = getService.invoke(null, "activity_task") as? android.os.IBinder ?: return false
                val stubClass = Class.forName("android.app.IActivityTaskManager\$Stub")
                val asInterface = stubClass.getMethod("asInterface", android.os.IBinder::class.java)
                asInterface.invoke(null, binder)
            } ?: return false

            val method = atm.javaClass.methods.firstOrNull {
                it.name == "activityInMultiWindow" &&
                    it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == String::class.java
            } ?: return false

            (method.invoke(atm, packageName) as? Boolean) == true
        } catch (e: Exception) {
            Log.w(TAG, "isTranssionActivityInMultiWindow check failed for $packageName", e)
            false
        }
    }

    fun verifyWindowMode(
        taskId: Int?,
        packageName: String?,
        expectedMode: String
    ): Pair<Boolean, String?> {
        if (expectedMode == "freeform" && isTranssionActivityInMultiWindow(packageName)) {
            val info = "transsion:activityInMultiWindow($packageName)=true"
            PopupDiagnostics.lastTopTaskLine = info
            return Pair(true, info)
        }

        val taskLines = getTaskLinesFromDumpsys()
        if (taskLines.isEmpty()) {
            Log.w(TAG, "dumpsys activity activities returned no Task lines (Shizuku active=${ElevatedTaskCloser.isShizukuActive})")
            return Pair(false, "dumpsys returned no Task lines")
        }

        var matchedLine: String? = null
        if (taskId != null && taskId > 0) {
            matchedLine = taskLines.firstOrNull {
                it.contains("#$taskId ") || it.contains("#$taskId}") || Regex("""(?<![A-Za-z0-9])id=$taskId""").containsMatchIn(it)
            }
        }
        if (matchedLine == null && !packageName.isNullOrBlank()) {
            matchedLine = taskLines.firstOrNull { it.contains(packageName) }
        }

        val topTaskLine = taskLines.firstOrNull { !it.contains("type=home") } ?: taskLines.firstOrNull()
        val targetLine = matchedLine ?: topTaskLine

        if (targetLine != null) {
            Log.w(TAG, "Matched dumpsys Task line: $targetLine")
            PopupDiagnostics.lastTopTaskLine = targetLine

            val modeMatches = if (expectedMode == "freeform") {
                targetLine.contains("mode=freeform", ignoreCase = true)
            } else {
                targetLine.contains("mode=multi-window", ignoreCase = true) ||
                    targetLine.contains("(multi-window)", ignoreCase = true)
            }

            return if (modeMatches) {
                Pair(true, targetLine)
            } else {
                Log.w(TAG, "Task line does not contain expected mode ($expectedMode): $targetLine")
                Pair(false, "task not in $expectedMode: $targetLine")
            }
        }

        return Pair(false, "No target task found in dumpsys")
    }

    fun verifyWindowModePolling(
        taskId: Int?,
        packageName: String?,
        expectedMode: String,
        maxWaitMs: Long = 500L,
        stepMs: Long = 150L
    ): Pair<Boolean, String?> {
        val start = SystemClock.uptimeMillis()
        var lastResult: Pair<Boolean, String?> = Pair(false, null)
        while (SystemClock.uptimeMillis() - start < maxWaitMs) {
            val elapsed = SystemClock.uptimeMillis() - start
            val remaining = maxWaitMs - elapsed
            if (remaining <= 0) break
            val sleepTime = minOf(stepMs, remaining)
            try {
                Thread.sleep(sleepTime)
            } catch (_: InterruptedException) {
                return verifyWindowMode(taskId, packageName, expectedMode)
            }
            lastResult = verifyWindowMode(taskId, packageName, expectedMode)
            if (lastResult.first) {
                return lastResult
            }
        }
        return lastResult
    }
}
