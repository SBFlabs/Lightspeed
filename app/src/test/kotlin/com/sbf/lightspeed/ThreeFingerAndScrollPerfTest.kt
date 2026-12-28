package com.sbf.lightspeed

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.Surface
import com.sbf.lightspeed.settings.ComposeAccessibilityThrottle
import com.sbf.lightspeed.system.ThreeFingerDirection
import com.sbf.lightspeed.system.ThreeFingerGestureParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreeFingerAndScrollPerfTest {

    @Test
    fun samsungTouchscreenBeatsPointerTouchpadListedEarlier() {
        val samsungGeteventPl = """
            add device 1: /dev/input/event5
              name:     "sec_touchpad"
              events:
                KEY (0001): BTN_TOUCH             BTN_TOOL_FINGER
                ABS (0003): ABS_MT_SLOT           : value 0, min 0, max 9, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_X     : value 0, min 0, max 4095, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 4095, fuzz 0, flat 0, resolution 0
                            ABS_MT_TRACKING_ID    : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_POINTER
            add device 2: /dev/input/event4
              name:     "sec_touchscreen"
              events:
                KEY (0001): BTN_TOUCH
                ABS (0003): ABS_MT_SLOT           : value 0, min 0, max 9, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_X     : value 0, min 0, max 4095, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 4095, fuzz 0, flat 0, resolution 0
                            ABS_MT_TRACKING_ID    : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
        """.trimIndent()

        val spec = ThreeFingerGestureParser.parseTouchscreenSpec(samsungGeteventPl)
        assertNotNull(spec)
        assertEquals("/dev/input/event4", spec!!.devicePath)
        assertTrue(spec.rejectedTouchPaths.contains("/dev/input/event5"))
    }

    @Test
    fun tabletDirectTouchscreenBeatsStylusPenNodeAndSubpixelDigitizerScalesCleanly() {
        val tabletPl = """
            add device 1: /dev/input/event2
              name:     "fts_ts,pen"
              events:
                KEY (0001): BTN_TOUCH             BTN_TOOL_PEN          BTN_STYLUS
                ABS (0003): ABS_MT_POSITION_X     : value 0, min 0, max 1200, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 2000, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
            add device 2: /dev/input/event3
              name:     "fts_ts"
              events:
                KEY (0001): BTN_TOUCH
                ABS (0003): ABS_MT_SLOT           : value 0, min 0, max 9, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_X     : value 0, min 0, max 1200, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 2000, fuzz 0, flat 0, resolution 0
                            ABS_MT_TRACKING_ID    : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
        """.trimIndent()
        val tabletSpec = ThreeFingerGestureParser.parseTouchscreenSpec(tabletPl)
        assertNotNull(tabletSpec)
        assertEquals("/dev/input/event3", tabletSpec!!.devicePath)

        val subpixelPl = """
            add device 1: /dev/input/event9
              name:     "lsinputd-fwd"
              events:
                ABS (0003): ABS_MT_POSITION_X     : value 0, min 0, max 1080, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 2400, fuzz 0, flat 0, resolution 0
            add device 2: /dev/input/event3
              name:     "mtk-tpd"
              events:
                KEY (0001): BTN_TOUCH
                ABS (0003): ABS_MT_SLOT           : value 2, min 0, max 9, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_X     : value 0, min 0, max 17279, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 38975, fuzz 0, flat 0, resolution 0
                            ABS_MT_TRACKING_ID    : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
        """.trimIndent()
        val subpixelSpec = ThreeFingerGestureParser.parseTouchscreenSpec(subpixelPl)
        assertNotNull(subpixelSpec)
        assertEquals("/dev/input/event3", subpixelSpec!!.devicePath)
        assertEquals(2, subpixelSpec.initialSlot)
        // 17279 * 0.085 = 1468 (must NOT be clamped to 600 on 16x subpixel digitizers)
        assertTrue("Expected proportional subpixel threshold > 1200, was ${subpixelSpec.minTravelUnits}", subpixelSpec.minTravelUnits > 1200)
    }

    @Test
    fun parserHandlesNonZeroInitialSlotBtnTouchCleanupAndTrailingReleaseCoords() {
        val parser = ThreeFingerGestureParser(minTravelUnits = 100, cooldownMs = 0L, initialSlot = 2)

        // Simulate mid-attach residual finger on slot 4 + trailing X/Y after ffffffff, followed by BTN_TOUCH UP
        parser.feedLine("EV_ABS ABS_MT_SLOT 00000004", Surface.ROTATION_0, 100L)
        parser.feedLine("EV_ABS ABS_MT_POSITION_X 000001f4", Surface.ROTATION_0, 100L)
        parser.feedLine("EV_ABS ABS_MT_TRACKING_ID ffffffff", Surface.ROTATION_0, 105L)
        // Trailing coordinate in same frame after ffffffff must NOT resurrect slot 4
        parser.feedLine("EV_ABS ABS_MT_POSITION_Y 000001f4", Surface.ROTATION_0, 105L)
        parser.feedLine("EV_KEY BTN_TOUCH UP", Surface.ROTATION_0, 105L)
        parser.feedLine("EV_SYN SYN_REPORT 00000000", Surface.ROTATION_0, 105L)

        // Reset to test initialSlot = 2 without an explicit `ABS_MT_SLOT 2` first line
        parser.reset()
        val land = listOf(
            // Finger in initialSlot (2) arrives directly without ABS_MT_SLOT 2!
            "EV_ABS ABS_MT_TRACKING_ID 00000011",
            "EV_ABS ABS_MT_POSITION_X 00000200",
            "EV_ABS ABS_MT_POSITION_Y 00000200",
            "EV_ABS ABS_MT_SLOT 00000000",
            "EV_ABS ABS_MT_TRACKING_ID 00000012",
            "EV_ABS ABS_MT_POSITION_X 00000200",
            "EV_ABS ABS_MT_POSITION_Y 00000250",
            "EV_ABS ABS_MT_SLOT 00000001",
            "EV_ABS ABS_MT_TRACKING_ID 00000013",
            "EV_ABS ABS_MT_POSITION_X 00000200",
            "EV_ABS ABS_MT_POSITION_Y 000002a0",
            "EV_SYN SYN_REPORT 00000000"
        )
        land.forEach { assertNull(parser.feedLine(it, Surface.ROTATION_0, 200L)) }

        // Splayed 3-finger LEFT swipe: outer finger moves -45 (45% of threshold), inner two move -140 (avg = -108.3)
        val swipeLeft = listOf(
            "EV_ABS ABS_MT_SLOT 00000002",
            "EV_ABS ABS_MT_POSITION_X 000001d3", // 0x200 (512) -> 0x1d3 (467) = -45
            "EV_ABS ABS_MT_SLOT 00000000",
            "EV_ABS ABS_MT_POSITION_X 00000174", // 512 -> 372 = -140
            "EV_ABS ABS_MT_SLOT 00000001",
            "EV_ABS ABS_MT_POSITION_X 00000174"  // 512 -> 372 = -140
        )
        swipeLeft.forEach { assertNull(parser.feedLine(it, Surface.ROTATION_0, 240L)) }
        assertEquals(ThreeFingerDirection.LEFT, parser.feedLine("EV_SYN SYN_REPORT 00000000", Surface.ROTATION_0, 240L))
    }

    @Test
    fun parserDetectsAllFourDirectionsAndLandscapeRotation() {
        fun runChord(dx: Int, dy: Int, rotation: Int = Surface.ROTATION_0): ThreeFingerDirection? {
            val p = ThreeFingerGestureParser(minTravelUnits = 100, cooldownMs = 0L)
            val base = 500
            for (slot in 0..2) {
                p.feedLine("EV_ABS ABS_MT_SLOT $slot", rotation, 10L)
                p.feedLine("EV_ABS ABS_MT_TRACKING_ID ${100 + slot}", rotation, 10L)
                p.feedLine("EV_ABS ABS_MT_POSITION_X ${Integer.toHexString(base + slot * 40)}", rotation, 10L)
                p.feedLine("EV_ABS ABS_MT_POSITION_Y ${Integer.toHexString(base + slot * 40)}", rotation, 10L)
            }
            assertNull(p.feedLine("EV_SYN SYN_REPORT 00000000", rotation, 10L))
            for (slot in 0..2) {
                p.feedLine("EV_ABS ABS_MT_SLOT $slot", rotation, 40L)
                p.feedLine("EV_ABS ABS_MT_POSITION_X ${Integer.toHexString(base + slot * 40 + dx)}", rotation, 40L)
                p.feedLine("EV_ABS ABS_MT_POSITION_Y ${Integer.toHexString(base + slot * 40 + dy)}", rotation, 40L)
            }
            return p.feedLine("EV_SYN SYN_REPORT 00000000", rotation, 40L)
        }

        assertEquals(ThreeFingerDirection.DOWN, runChord(0, 130, Surface.ROTATION_0))
        assertEquals(ThreeFingerDirection.UP, runChord(0, -130, Surface.ROTATION_0))
        assertEquals(ThreeFingerDirection.RIGHT, runChord(130, 0, Surface.ROTATION_0))
        assertEquals(ThreeFingerDirection.LEFT, runChord(-130, 0, Surface.ROTATION_0))

        // In ROTATION_90, raw +Y maps to screen +X (RIGHT) and raw +X maps to screen -Y (UP)
        assertEquals(ThreeFingerDirection.RIGHT, runChord(0, 130, Surface.ROTATION_90))
        assertEquals(ThreeFingerDirection.UP, runChord(130, 0, Surface.ROTATION_90))
    }

    @Test
    fun composeAccessibilityThrottleDistinguishesAssistiveReadersFromGenericServices() {
        // Generic automation/password/gesture services must NOT trigger continuous Compose semantics diffing
        assertFalse(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.sbf.lightspeed"
            )
        )
        assertFalse(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.arlosoft.macrodroid"
            )
        )
        assertFalse(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.x8bit.bitwarden"
            )
        )

        // Screen readers, Voice Access, Touch Exploration, Bot Recorder, and UiAutomation MUST keep full semantics
        assertTrue(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN,
                servicePackageName = "com.example.customreader"
            )
        )
        assertTrue(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.google.android.apps.accessibility.voiceaccess"
            )
        )
        assertTrue(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.sbf.lightspeed",
                isTouchExplorationEnabled = true
            )
        )
        assertTrue(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC,
                servicePackageName = "com.sbf.lightspeed",
                isLightspeedBotInspecting = true
            )
        )
        assertTrue(
            ComposeAccessibilityThrottle.isAssistiveSemanticsConsumer(
                feedbackType = 0,
                servicePackageName = null,
                hasNullResolveInfo = true
            )
        )
    }
}
