package com.sbf.lightspeed.system

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

internal object AppSwitcherHelper {
    private val TAG = ElevatedTaskCloser.TAG
    private const val RING_SESSION_WINDOW_MS = 4500L

    @Volatile
    private var recentRingTaskIds: List<Int> = emptyList()
    @Volatile
    private var ringCursor: Int = 0
    @Volatile
    private var lastStepUptimeMs: Long = 0L

    fun switchToPreviousApp(context: Context) {
        stepRecentApp(context, stepDirection = 1)
    }

    fun switchToNextApp(context: Context) {
        stepRecentApp(context, stepDirection = -1)
    }

    private fun stepRecentApp(context: Context, stepDirection: Int) {
        Log.i(TAG, "stepRecentApp(dir=$stepDirection) invoked")
        ElevatedTaskCloser.exemptHiddenApis()

        if (ElevatedTaskCloser.isShizukuActive && switchViaShizuku(context, stepDirection)) {
            Log.i(TAG, "Task switched via Shizuku IActivityTaskManager (dir=$stepDirection)")
            return
        }

        switchViaAccessibility()
    }

    private fun switchViaShizuku(context: Context, stepDirection: Int): Boolean {
        return try {
            val myPkg = context.packageName
            val atm = ElevatedTaskCloser.getActivityTaskManager()

            if (atm != null) {
                var recentTasksList: List<*>? = null
                try {
                    val getRecentTasksMethod = atm.javaClass.methods.firstOrNull { it.name == "getRecentTasks" }
                    if (getRecentTasksMethod != null) {
                        val paramsCount = getRecentTasksMethod.parameterTypes.size
                        val rawResult = when (paramsCount) {
                            2 -> getRecentTasksMethod.invoke(atm, 14, 0x0002 /* RECENT_IGNORE_UNAVAILABLE */)
                            3 -> getRecentTasksMethod.invoke(atm, 14, 0x0002, 0)
                            else -> null
                        }
                        if (rawResult != null) {
                            val getListMethod = rawResult.javaClass.getMethod("getList")
                            recentTasksList = getListMethod.invoke(rawResult) as? List<*>
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "getRecentTasks reflection failed", e)
                }

                if (!recentTasksList.isNullOrEmpty()) {
                    val currentTaskItem = recentTasksList[0]
                    val currentTaskId = if (currentTaskItem != null) {
                        try { currentTaskItem.javaClass.getField("taskId").getInt(currentTaskItem) } catch (_: Exception) { -1 }
                    } else -1
                    val splitGroup = if (currentTaskId > 0) ElevatedTaskCloser.getSplitGroupTaskIds(currentTaskId) else emptySet()

                    val freshValidTaskIds = ArrayList<Int>()
                    if (currentTaskId > 0) {
                        freshValidTaskIds.add(currentTaskId)
                    }
                    for (i in 1 until recentTasksList.size) {
                        val taskInfo = recentTasksList[i] ?: continue
                        val tId = try { taskInfo.javaClass.getField("taskId").getInt(taskInfo) } catch (_: Exception) { -1 }
                        if (tId <= 0 || tId in splitGroup || tId in freshValidTaskIds) continue

                        val baseIntentField = try { taskInfo.javaClass.getField("baseIntent") } catch (_: Exception) { null }
                        val intent = baseIntentField?.get(taskInfo) as? Intent
                        val pkg = intent?.component?.packageName ?: intent?.`package`
                        if (pkg != null && !ElevatedTaskCloser.isSystem(pkg) && pkg != myPkg) {
                            freshValidTaskIds.add(tId)
                        }
                    }

                    val now = SystemClock.uptimeMillis()
                    val activeRing: List<Int>
                    val nextCursor: Int
                    if (now - lastStepUptimeMs <= RING_SESSION_WINDOW_MS &&
                        recentRingTaskIds.size >= 2 &&
                        recentRingTaskIds.all { it in freshValidTaskIds }
                    ) {
                        activeRing = recentRingTaskIds
                        nextCursor = (ringCursor + stepDirection + activeRing.size) % activeRing.size
                    } else {
                        activeRing = freshValidTaskIds
                        nextCursor = if (activeRing.size >= 2) {
                            if (stepDirection > 0) 1 else activeRing.lastIndex
                        } else 0
                    }

                    val targetTaskId = activeRing.getOrNull(nextCursor)
                    if (targetTaskId != null && targetTaskId > 0 && targetTaskId != currentTaskId) {
                        recentRingTaskIds = activeRing
                        ringCursor = nextCursor
                        lastStepUptimeMs = now

                        val startActivityFromRecentsMethod = atm.javaClass.methods.firstOrNull { it.name == "startActivityFromRecents" }
                        if (startActivityFromRecentsMethod != null) {
                            when (startActivityFromRecentsMethod.parameterTypes.size) {
                                2 -> startActivityFromRecentsMethod.invoke(atm, targetTaskId, null)
                                3 -> startActivityFromRecentsMethod.invoke(atm, targetTaskId, null, null)
                            }
                            return true
                        }

                        val moveTaskToFrontMethod = atm.javaClass.methods.firstOrNull { it.name == "moveTaskToFront" }
                        if (moveTaskToFrontMethod != null) {
                            when (moveTaskToFrontMethod.parameterTypes.size) {
                                2 -> moveTaskToFrontMethod.invoke(atm, targetTaskId, 0)
                                3 -> moveTaskToFrontMethod.invoke(atm, targetTaskId, 0, null)
                            }
                            return true
                        }
                    }
                }
            }

            val proc = ElevatedTaskCloser.execShizuku("input keyevent KEYCODE_APP_SWITCH && sleep 0.04 && input keyevent KEYCODE_APP_SWITCH")
            proc.waitForOrKill()
            true
        } catch (e: Exception) {
            Log.e(TAG, "switchViaShizuku error", e)
            false
        }
    }

    private fun switchViaAccessibility() {
        val service = com.sbf.lightspeed.LightspeedAccessibilityService.instance
        if (service != null) {
            service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
            Handler(Looper.getMainLooper()).postDelayed({
                service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)
            }, 80L)
        }
    }
}
