package com.sbf.lightspeed.settings

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.Window
import android.view.WindowManager
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Single hide -> wait 1–2 frames -> capture -> restore coordinator for screenshot-backed
 * backdrop captures. Ensures Lightspeed activities, dialogs, sheets, and accessibility overlays
 * never appear inside their own backdrop snapshot during theme transitions or HUD triggers.
 */
internal object CentralCommandCaptureMaskHelper {

    internal const val DEFAULT_MASKED_VSYNC_FRAMES = 3
    internal const val MIN_SURFACE_FLINGER_SETTLE_MS = 48L

    internal data class MaskedCaptureWaitPlan(
        val vsyncFrames: Int,
        val postTraversalSettleMs: Long
    )

    internal fun resolveMaskedCaptureWaitPlan(
        didHideAnySurface: Boolean,
        requestedFrameWaitCount: Int = DEFAULT_MASKED_VSYNC_FRAMES,
        extraPreDelayMs: Long = 0L
    ): MaskedCaptureWaitPlan {
        if (!didHideAnySurface) {
            return MaskedCaptureWaitPlan(
                vsyncFrames = 0,
                postTraversalSettleMs = extraPreDelayMs.coerceAtLeast(0L)
            )
        }
        return MaskedCaptureWaitPlan(
            vsyncFrames = requestedFrameWaitCount.coerceIn(DEFAULT_MASKED_VSYNC_FRAMES, 4),
            postTraversalSettleMs = maxOf(extraPreDelayMs.coerceAtLeast(0L), MIN_SURFACE_FLINGER_SETTLE_MS)
        )
    }

    private data class WindowMaskState(
        val prevVisibility: Int,
        val prevAlpha: Float,
        val prevWindowAlpha: Float,
        val prevDimAmount: Float,
        val hadDimFlag: Boolean,
        val hadBlurFlag: Boolean,
        val prevBlurBehindRadius: Int
    )

    private data class ViewMaskState(
        val prevVisibility: Int,
        val prevAlpha: Float
    )

    private val registeredHostWindows = WeakHashMap<Window, Boolean>()
    private val registeredHostViews = WeakHashMap<View, Boolean>()
    private val hiddenWindows = mutableMapOf<Window, WindowMaskState>()
    private val hiddenViews = mutableMapOf<View, ViewMaskState>()
    private val tokenGen = AtomicLong(0L)
    @Volatile
    private var activeMaskToken: Long = 0L
    @Volatile
    private var maskingActive: Boolean = false

    fun isWindowMasked(window: Window?): Boolean {
        if (window == null || !maskingActive) return false
        return synchronized(hiddenWindows) { hiddenWindows.containsKey(window) }
    }

    fun registerWindow(window: Window?) {
        if (window == null) return
        synchronized(registeredHostWindows) {
            registeredHostWindows[window] = true
        }
    }

    fun unregisterWindow(window: Window?) {
        if (window == null) return
        synchronized(registeredHostWindows) {
            registeredHostWindows.remove(window)
        }
        synchronized(hiddenWindows) {
            hiddenWindows.remove(window)
            if (hiddenWindows.isEmpty() && hiddenViews.isEmpty()) {
                maskingActive = false
            }
        }
    }

    fun hasRegisteredWindows(): Boolean {
        return synchronized(registeredHostWindows) {
            registeredHostWindows.isNotEmpty()
        }
    }

    fun registerOverlayView(view: View?) {
        if (view == null) return
        synchronized(registeredHostViews) {
            registeredHostViews[view] = true
        }
    }

    fun unregisterOverlayView(view: View?) {
        if (view == null) return
        synchronized(registeredHostViews) {
            registeredHostViews.remove(view)
        }
        hiddenViews.remove(view)
    }

    fun hasVisibleHostSurfaces(): Boolean {
        val windows = synchronized(registeredHostWindows) { registeredHostWindows.keys.toList() }
        if (windows.any { w ->
                try {
                    w.decorView.visibility == View.VISIBLE && w.decorView.alpha > 0f
                } catch (_: Exception) {
                    false
                }
            }
        ) {
            return true
        }
        val views = synchronized(registeredHostViews) { registeredHostViews.keys.toList() }
        return views.any { it.isAttachedToWindow && it.visibility == View.VISIBLE && it.alpha > 0f }
    }

    /**
     * Hides all visible Lightspeed host windows and overlay views, waits [frameWaitCount]
     * vsync frames via [Choreographer] (after optional [extraPreDelayMs]), invokes [launchCapture]
     * with an idempotent restore callback, and restores all surfaces cleanly once capture finishes.
     */
    fun runMaskedCapture(
        mainHandler: Handler,
        hideActiveHosts: Boolean = true,
        extraPreDelayMs: Long = 0L,
        frameWaitCount: Int = DEFAULT_MASKED_VSYNC_FRAMES,
        launchCapture: (restoreCallback: () -> Unit) -> Unit
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                runMaskedCapture(mainHandler, hideActiveHosts, extraPreDelayMs, frameWaitCount, launchCapture)
            }
            return
        }

        val token = tokenGen.incrementAndGet()
        activeMaskToken = token

        val didHideAny = if (hideActiveHosts) hideAllVisibleSurfaces() else false
        val hasMasked = synchronized(hiddenWindows) { hiddenWindows.isNotEmpty() } || hiddenViews.isNotEmpty()
        val restored = AtomicBoolean(false)
        val restoreCallback: () -> Unit = {
            if (restored.compareAndSet(false, true)) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    restoreIfOwner(token)
                } else {
                    mainHandler.post { restoreIfOwner(token) }
                }
            }
        }

        val plan = resolveMaskedCaptureWaitPlan(
            didHideAnySurface = didHideAny || hasMasked,
            requestedFrameWaitCount = frameWaitCount,
            extraPreDelayMs = extraPreDelayMs
        )

        val triggerCapture = Runnable {
            if (activeMaskToken != token) {
                restoreCallback()
            } else {
                launchCapture(restoreCallback)
            }
        }

        val afterFrames: () -> Unit = {
            if (activeMaskToken != token) {
                restoreCallback()
            } else if (plan.postTraversalSettleMs > 0L) {
                mainHandler.postDelayed(triggerCapture, plan.postTraversalSettleMs)
            } else {
                triggerCapture.run()
            }
        }

        if (plan.vsyncFrames <= 0) {
            afterFrames()
        } else {
            awaitVsyncFrames(plan.vsyncFrames, afterFrames)
        }
    }

    fun restoreAll(mainHandler: Handler) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { restoreAll(mainHandler) }
            return
        }
        activeMaskToken = tokenGen.incrementAndGet()
        restoreMaskedSurfaces()
    }

    private fun restoreIfOwner(token: Long) {
        if (activeMaskToken != token) return
        restoreMaskedSurfaces()
    }

    private fun hideAllVisibleSurfaces(): Boolean {
        var hidAny = false
        val windows = synchronized(registeredHostWindows) { registeredHostWindows.keys.toList() }
        for (w in windows) {
            try {
                val decor = w.decorView
                val attrs = w.attributes
                val alreadyHidden = synchronized(hiddenWindows) { hiddenWindows.containsKey(w) }
                if ((decor.visibility == View.VISIBLE || (attrs?.alpha ?: 1f) > 0f) && !alreadyHidden) {
                    val flags = attrs?.flags ?: 0
                    val hadDim = (flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0
                    val hadBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        (flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0
                    } else false
                    val prevRadius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        attrs?.blurBehindRadius ?: 0
                    } else 0
                    val prevWinAlpha = attrs?.alpha ?: 1f
                    synchronized(hiddenWindows) {
                        hiddenWindows[w] = WindowMaskState(
                            prevVisibility = decor.visibility,
                            prevAlpha = decor.alpha,
                            prevWindowAlpha = prevWinAlpha,
                            prevDimAmount = attrs?.dimAmount ?: 0f,
                            hadDimFlag = hadDim,
                            hadBlurFlag = hadBlur,
                            prevBlurBehindRadius = prevRadius
                        )
                    }
                    maskingActive = true
                    decor.alpha = 0f
                    decor.visibility = View.INVISIBLE
                    w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    w.setDimAmount(0f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        try {
                            w.setBackgroundBlurRadius(0)
                        } catch (_: Exception) {}
                    }
                    val lp = w.attributes
                    if (lp != null) {
                        lp.alpha = 0f
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            lp.blurBehindRadius = 0
                        }
                        w.attributes = lp
                    }
                    hidAny = true
                }
            } catch (_: Exception) {}
        }

        val overlayViews = LinkedHashSet<View>()
        synchronized(registeredHostViews) {
            overlayViews.addAll(registeredHostViews.keys)
        }
        LightspeedAccessibilityService.instance?.collectVisibleOverlayViews()?.let {
            overlayViews.addAll(it)
        }
        overlayViews.addAll(LightspeedBotTrackpadOverlay.collectVisibleOverlayViews())

        for (v in overlayViews) {
            try {
                if (v.isAttachedToWindow && v.visibility == View.VISIBLE && v.alpha > 0f && !hiddenViews.containsKey(v)) {
                    hiddenViews[v] = ViewMaskState(
                        prevVisibility = v.visibility,
                        prevAlpha = v.alpha
                    )
                    maskingActive = true
                    // Alpha-only masking keeps RenderNode transparent without relayoutWindow or ACTION_CANCEL
                    v.alpha = 0f
                    hidAny = true
                }
            } catch (_: Exception) {}
        }
        return hidAny
    }

    private fun restoreMaskedSurfaces() {
        val snapshotHidden = synchronized(hiddenWindows) {
            if (hiddenWindows.isEmpty()) emptyList()
            else hiddenWindows.entries.toList().also { hiddenWindows.clear() }
        }
        val viewSnapshot = if (hiddenViews.isEmpty()) {
            emptyList()
        } else {
            hiddenViews.entries.toList().also { hiddenViews.clear() }
        }
        maskingActive = false

        val hadWindows = snapshotHidden.isNotEmpty()
        if (hadWindows) {
            for ((w, state) in snapshotHidden) {
                try {
                    val lp = w.attributes
                    if (lp != null) {
                        lp.alpha = state.prevWindowAlpha
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            lp.blurBehindRadius = state.prevBlurBehindRadius
                        }
                        w.attributes = lp
                    }
                    w.decorView.visibility = state.prevVisibility
                    w.decorView.alpha = state.prevAlpha
                    if (state.hadDimFlag) {
                        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    } else {
                        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    }
                    w.setDimAmount(state.prevDimAmount)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        if (state.hadBlurFlag) {
                            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        } else {
                            w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        }
                        BackdropBlurModeManager.invalidateAppliedBlurState(w)
                    }
                } catch (_: Exception) {}
            }
        }
        if (viewSnapshot.isNotEmpty()) {
            for ((v, state) in viewSnapshot) {
                try {
                    v.alpha = state.prevAlpha
                } catch (_: Exception) {}
            }
        }
        if (hadWindows) {
            CentralCommandActivity.updateAnyActiveWindowBlur()
        }
    }

    private fun awaitVsyncFrames(remainingFrames: Int, onDone: () -> Unit) {
        if (remainingFrames <= 0) {
            onDone()
            return
        }
        try {
            Choreographer.getInstance().postFrameCallback {
                awaitVsyncFrames(remainingFrames - 1, onDone)
            }
        } catch (_: Exception) {
            onDone()
        }
    }
}
