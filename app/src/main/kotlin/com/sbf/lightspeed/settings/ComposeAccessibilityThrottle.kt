package com.sbf.lightspeed.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Handler
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import com.sbf.lightspeed.system.bot.LightspeedBotEngine
import com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay
import com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay
import java.lang.reflect.Field

/**
 * Throttles self-triggered Compose 1.7 accessibility semantics tree diffing inside Lightspeed's
 * high-density Compose settings surfaces when only non-reader `FEEDBACK_GENERIC` background
 * services (such as Lightspeed itself, MacroDroid, Bitwarden, or text expanders) are enabled.
 *
 * Why this exists:
 * Compose 1.7's `AndroidComposeViewAccessibilityDelegateCompat` enables full-tree semantics
 * diffing (`semanticsChangeChecker` on every scroll pixel + 100ms `boundsUpdatesEventLoop`)
 * whenever `AccessibilityManager.getEnabledAccessibilityServiceList(FEEDBACK_ALL_MASK)` is
 * non-empty. Because Lightspeed itself is an enabled `FEEDBACK_GENERIC` accessibility service,
 * every pixel of `LazyColumn` scrolling otherwise runs quadratic `O(N^2)` geometry sorting across
 * hundreds of nodes (~13-17 ms/frame on mid-range 90 Hz SoCs, dropping scroll to ~24 fps).
 *
 * Whenever a real assistive reader or UI inspector is active (TalkBack, touch exploration,
 * BrailleBack, Select to Speak, Switch Access, Voice Access, UIAutomator, or Lightspeed Bot
 * deep-scan recording), full 100ms Compose semantics synchronization is immediately preserved.
 */
internal object ComposeAccessibilityThrottle {

    internal const val ASSISTIVE_FEEDBACK_MASK: Int =
        AccessibilityServiceInfo.FEEDBACK_SPOKEN or
            AccessibilityServiceInfo.FEEDBACK_HAPTIC or
            AccessibilityServiceInfo.FEEDBACK_AUDIBLE or
            AccessibilityServiceInfo.FEEDBACK_VISUAL or
            AccessibilityServiceInfo.FEEDBACK_BRAILLE

    private const val ACTIVE_BATCH_INTERVAL_MS = 100L
    private const val IDLE_BATCH_INTERVAL_MS = 60_000L

    private val KNOWN_ASSISTIVE_PACKAGES = setOf(
        "com.google.android.marvin.talkback",
        "com.android.talkback",
        "com.samsung.android.accessibility.talkback",
        "com.google.android.apps.accessibility.voiceaccess",
        "com.google.android.apps.accessibility.maui.actionblocks"
    )

    private class DelegateReflectionHandles(
        val delegateClass: Class<*>,
        val enabledServicesField: Field,
        val handlerField: Field?,
        val semanticsCheckerField: Field?,
        val checkingFlagField: Field?
    )

    // `androidx.compose.ui.platform.**` is explicitly kept in `app/proguard-rules.pro`.
    private val reflectionHandles: DelegateReflectionHandles? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        runCatching {
            val cls = Class.forName("androidx.compose.ui.platform.AndroidComposeViewAccessibilityDelegateCompat")
            val enabledField = cls.getDeclaredField("enabledServices").apply { isAccessible = true }
            val handlerField = runCatching { cls.getDeclaredField("handler").apply { isAccessible = true } }.getOrNull()
            val checkerField = runCatching { cls.getDeclaredField("semanticsChangeChecker").apply { isAccessible = true } }.getOrNull()
            val flagField = runCatching { cls.getDeclaredField("checkingForSemanticsChanges").apply { isAccessible = true } }.getOrNull()
            DelegateReflectionHandles(cls, enabledField, handlerField, checkerField, flagField)
        }.getOrNull()
    }

    internal fun isAssistiveSemanticsConsumer(
        feedbackType: Int,
        servicePackageName: String?,
        hasNullResolveInfo: Boolean = false,
        isTouchExplorationEnabled: Boolean = false,
        isLightspeedBotInspecting: Boolean = false
    ): Boolean {
        if (isTouchExplorationEnabled || isLightspeedBotInspecting || hasNullResolveInfo) return true
        if ((feedbackType and ASSISTIVE_FEEDBACK_MASK) != 0) return true
        val pkg = servicePackageName?.trim()?.lowercase().orEmpty()
        if (pkg.isEmpty()) return false
        return pkg in KNOWN_ASSISTIVE_PACKAGES ||
            pkg.contains("talkback") ||
            pkg.contains("voiceaccess") ||
            pkg.contains("switchaccess") ||
            pkg.contains("braille")
    }

    internal fun isLightspeedBotInspectingNow(): Boolean =
        LightspeedBotEngine.isRecording ||
            LightspeedBotEngine.isReplaying ||
            LightspeedBotEngine.isLooping ||
            LightspeedBotRecorderOverlay.isShowing ||
            LightspeedBotTrackpadOverlay.isDeepScanNeeded()

    internal fun hasActiveAssistiveConsumer(am: AccessibilityManager): Boolean {
        if (!am.isEnabled) return false
        val touchExploration = am.isTouchExplorationEnabled
        val botInspecting = isLightspeedBotInspectingNow()
        if (touchExploration || botInspecting) return true
        val enabledList = runCatching {
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrNull() ?: return false
        return enabledList.any { info ->
            val resolveInfo = info.resolveInfo
            isAssistiveSemanticsConsumer(
                feedbackType = info.feedbackType,
                servicePackageName = resolveInfo?.serviceInfo?.packageName,
                hasNullResolveInfo = resolveInfo == null,
                isTouchExplorationEnabled = false,
                isLightspeedBotInspecting = false
            )
        }
    }

    private fun resolveComposeRootView(start: View): View {
        var cur: View? = start
        while (cur != null) {
            if (cur is RootForTest) return cur
            cur = cur.parent as? View
        }
        return start
    }

    @OptIn(ExperimentalComposeUiApi::class)
    fun syncForView(view: View) {
        val am = view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return
        val rootView = resolveComposeRootView(view)
        val assistiveActive = hasActiveAssistiveConsumer(am)

        (rootView as? RootForTest)?.setAccessibilityEventBatchIntervalMillis(
            if (assistiveActive) ACTIVE_BATCH_INTERVAL_MS else IDLE_BATCH_INTERVAL_MS
        )

        val handles = reflectionHandles ?: return
        val delegate = ViewCompat.getAccessibilityDelegate(rootView) ?: return
        if (!handles.delegateClass.isInstance(delegate)) return

        runCatching {
            if (assistiveActive) {
                val fullList = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                handles.enabledServicesField.set(delegate, fullList)
            } else {
                handles.enabledServicesField.set(delegate, emptyList<AccessibilityServiceInfo>())
                val handler = handles.handlerField?.get(delegate) as? Handler
                val checker = handles.semanticsCheckerField?.get(delegate) as? Runnable
                if (handler != null && checker != null) {
                    handler.removeCallbacks(checker)
                }
                handles.checkingFlagField?.setBoolean(delegate, false)
            }
        }
    }
}

@Composable
internal fun SyncComposeAccessibilityThrottle() {
    val view = LocalView.current
    LaunchedEffect(view) {
        ComposeAccessibilityThrottle.syncForView(view)
        withFrameNanos { }
        ComposeAccessibilityThrottle.syncForView(view)
    }
    DisposableEffect(view) {
        val am = view.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val resyncPosted = Runnable { ComposeAccessibilityThrottle.syncForView(view) }
        val a11yListener = AccessibilityManager.AccessibilityStateChangeListener {
            // Post so we run immediately after Compose's own enabledStateListener refreshes enabledServices.
            view.post(resyncPosted)
        }
        val touchListener = AccessibilityManager.TouchExplorationStateChangeListener {
            view.post(resyncPosted)
        }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) view.post(resyncPosted)
        }
        ComposeAccessibilityThrottle.syncForView(view)
        am?.addAccessibilityStateChangeListener(a11yListener)
        am?.addTouchExplorationStateChangeListener(touchListener)
        val vto = view.viewTreeObserver
        if (vto.isAlive) {
            vto.addOnWindowFocusChangeListener(focusListener)
        }
        onDispose {
            view.removeCallbacks(resyncPosted)
            am?.removeAccessibilityStateChangeListener(a11yListener)
            am?.removeTouchExplorationStateChangeListener(touchListener)
            val currentVto = view.viewTreeObserver
            if (currentVto.isAlive) {
                currentVto.removeOnWindowFocusChangeListener(focusListener)
            }
        }
    }
}
