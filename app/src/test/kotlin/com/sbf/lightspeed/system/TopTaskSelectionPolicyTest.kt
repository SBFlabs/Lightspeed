package com.sbf.lightspeed.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopTaskSelectionPolicyTest {

    @Test
    fun floatingFreeformWindowOverFullscreenAppIsSelectedEvenWhenFullscreenFocused() {
        val tasks = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 101,
                packageName = "com.android.chrome",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 202,
                packageName = "com.whatsapp",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM,
                isVisible = true,
                isFocused = false,
                zOrderIndex = 1
            )
        )
        val chosen = TopTaskSelectionPolicy.selectTopCloseableTask(tasks)
        assertEquals(202, chosen?.taskId)
        assertEquals("com.whatsapp", chosen?.packageName)
    }

    @Test
    fun floatingFreeformWindowOverHomeScreenIsSelectedEvenWhenLauncherFocused() {
        val tasks = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 1,
                packageName = "com.tcl.launcher",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                isLauncherOrSystem = true,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 305,
                packageName = "com.google.android.calculator",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM,
                isVisible = true,
                isFocused = false,
                zOrderIndex = 1
            )
        )
        val chosen = TopTaskSelectionPolicy.selectTopCloseableTask(tasks)
        assertEquals(305, chosen?.taskId)
        assertEquals("com.google.android.calculator", chosen?.packageName)
    }

    @Test
    fun oemCustomFloatingModeOverFullscreenAppIsSelected() {
        val tasks = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 41,
                packageName = "com.google.android.youtube",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 42,
                packageName = "org.telegram.messenger",
                windowingMode = 102, // OEM custom floating windowing mode
                isVisible = true,
                isFocused = false,
                zOrderIndex = 1
            )
        )
        val chosen = TopTaskSelectionPolicy.selectTopCloseableTask(tasks)
        assertEquals(42, chosen?.taskId)
        assertEquals("org.telegram.messenger", chosen?.packageName)
    }

    @Test
    fun invisibleBackgroundFreeformTaskDoesNotOverrideVisibleFullscreenApp() {
        val tasks = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 77,
                packageName = "com.whatsapp",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM,
                isVisible = false,
                isFocused = false,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 88,
                packageName = "com.android.chrome",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                zOrderIndex = 1
            )
        )
        val chosen = TopTaskSelectionPolicy.selectTopCloseableTask(tasks)
        assertEquals(88, chosen?.taskId)
        assertEquals("com.android.chrome", chosen?.packageName)
    }

    @Test
    fun pipWindowIsIgnoredOverHomeAndOverFullscreenApp() {
        val overHome = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 50,
                packageName = "com.google.android.youtube",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_PINNED,
                isVisible = true,
                isFocused = false,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 1,
                packageName = "com.tcl.launcher",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                isLauncherOrSystem = true,
                zOrderIndex = 1
            )
        )
        assertNull(TopTaskSelectionPolicy.selectTopCloseableTask(overHome))

        val overFullscreen = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 50,
                packageName = "com.google.android.youtube",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_PINNED,
                isVisible = true,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 60,
                packageName = "com.reddit.frontpage",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_FULLSCREEN,
                isVisible = true,
                isFocused = true,
                zOrderIndex = 1
            )
        )
        assertEquals(60, TopTaskSelectionPolicy.selectTopCloseableTask(overFullscreen)?.taskId)
    }

    @Test
    fun splitScreenSelectsFocusedPane() {
        val tasks = listOf(
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 10,
                packageName = "com.android.chrome",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_MULTI_WINDOW,
                isVisible = true,
                isFocused = false,
                zOrderIndex = 0
            ),
            TopTaskSelectionPolicy.TaskSnapshot(
                taskId = 11,
                packageName = "com.whatsapp",
                windowingMode = TopTaskSelectionPolicy.WINDOWING_MODE_MULTI_WINDOW,
                isVisible = true,
                isFocused = true,
                zOrderIndex = 1
            )
        )
        assertEquals(11, TopTaskSelectionPolicy.selectTopCloseableTask(tasks)?.taskId)
    }

    @Test
    fun dumpsysActivitiesParserDetectsFreeformOverFullscreenAndHome() {
        val dump = """
            topResumedActivity=ActivityRecord{aaaa u0 com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity t120}
              * Task{1111 #125 type=standard A=10200:com.whatsapp U=0 visible=true visibleRequested=true mode=freeform translucent=false sz=1}
                realActivity=com.whatsapp/.HomeActivity
              * Task{2222 #120 type=standard A=10150:com.android.chrome U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                mResumedActivity: ActivityRecord{aaaa u0 com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity t120}
              * Task{3333 #1 type=home A=10010:com.tcl.launcher U=0 visible=false mode=fullscreen sz=1}
        """.trimIndent()

        val parsed = TopTaskSelectionPolicy.parseVisibleTasksFromActivitiesDump(dump) {
            it == "com.tcl.launcher"
        }
        val selected = TopTaskSelectionPolicy.selectTopCloseableTask(parsed)
        assertEquals(125, selected?.taskId)
        assertEquals("com.whatsapp", selected?.packageName)
        assertEquals(TopTaskSelectionPolicy.WINDOWING_MODE_FREEFORM, selected?.windowingMode)
    }

    @Test
    fun a11yWindowSelectionDetectsFloatingOverHomeAndOverFullscreenWithoutConfusingSplit() {
        val floatingOverHome = listOf(
            TopTaskSelectionPolicy.A11yWindowSnapshot(
                packageName = "com.tcl.launcher",
                layer = 10,
                left = 0, top = 0, right = 1200, bottom = 2000,
                isFocused = true, isActive = true, isLauncher = true
            ),
            TopTaskSelectionPolicy.A11yWindowSnapshot(
                packageName = "com.whatsapp",
                layer = 25,
                left = 300, top = 250, right = 1050, bottom = 1450,
                isFocused = false, isActive = false
            )
        )
        val selHome = TopTaskSelectionPolicy.selectTopAccessibleAppWindow(floatingOverHome, 1200, 2000)
        assertEquals("com.whatsapp", selHome.packageName)
        assertTrue(selHome.isFloatingOverAnotherWindow)
        assertFalse(selHome.isOnHomeScreen)

        val splitPanes = listOf(
            TopTaskSelectionPolicy.A11yWindowSnapshot(
                packageName = "com.android.chrome",
                layer = 20,
                left = 0, top = 0, right = 600, bottom = 2000,
                isFocused = false, isActive = false
            ),
            TopTaskSelectionPolicy.A11yWindowSnapshot(
                packageName = "com.whatsapp",
                layer = 19,
                left = 600, top = 0, right = 1200, bottom = 2000,
                isFocused = true, isActive = true
            )
        )
        val selSplit = TopTaskSelectionPolicy.selectTopAccessibleAppWindow(splitPanes, 1200, 2000)
        assertEquals("com.whatsapp", selSplit.packageName)
        assertFalse(selSplit.isFloatingOverAnotherWindow)

        val homeOnly = listOf(
            TopTaskSelectionPolicy.A11yWindowSnapshot(
                packageName = "com.tcl.launcher",
                layer = 10,
                left = 0, top = 0, right = 1200, bottom = 2000,
                isFocused = true, isActive = true, isLauncher = true
            )
        )
        val selHomeOnly = TopTaskSelectionPolicy.selectTopAccessibleAppWindow(homeOnly, 1200, 2000)
        assertNull(selHomeOnly.packageName)
        assertTrue(selHomeOnly.isOnHomeScreen)
    }
}
