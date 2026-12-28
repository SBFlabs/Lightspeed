package com.sbf.lightspeed.search

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.CentralCommandBackdropBlur
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * Zero-PiP `TYPE_ACCESSIBILITY_OVERLAY` Compose host for Search Hub.
 *
 * Focusable for IME input (`SOFT_INPUT_ADJUST_RESIZE` + `ViewCompat` IME inset tracking) and
 * extends behind system bars (`setFitInsetsTypes(0)`) so tapping the top status-bar area hits
 * Search Hub's own outer scrim and dismisses cleanly while Lightspeed's status-bar gesture
 * sensors and edge deflectors remain suppressed.
 */
object SearchHubOverlayHost {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var composeView: ComposeView? = null
    private var rootContainer: FrameLayout? = null
    private var windowManager: WindowManager? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var activeBackHandler: (() -> Boolean)? = null
    private var backInvokedCallback: Any? = null

    private val activeModeState = mutableStateOf(SearchHubMode.SEARCH)
    private val fromLeftState = mutableStateOf(false)
    private val initialTabState = mutableIntStateOf(0)
    private val openQuickNoteState = mutableStateOf(false)
    private val showSettingsState = mutableStateOf(false)
    private val dismissOnSettingsBackState = mutableStateOf(false)
    private val settingsRevisionState = mutableIntStateOf(0)
    private val sessionNonceState = mutableIntStateOf(0)
    private val imeBottomPxState = mutableIntStateOf(0)
    private val safeTopPxState = mutableIntStateOf(0)
    private val safeBottomPxState = mutableIntStateOf(0)
    private val safeLeftPxState = mutableIntStateOf(0)
    private val safeRightPxState = mutableIntStateOf(0)
    private val screenshotBackdropState = mutableStateOf<ImageBitmap?>(null)
    private val windowFocusedState = mutableStateOf(false)

    fun isShowing(): Boolean = rootContainer != null || composeView != null

    internal fun setBackHandler(handler: (() -> Boolean)?) {
        activeBackHandler = handler
    }

    private fun closeSettings() {
        settingsRevisionState.intValue = settingsRevisionState.intValue + 1
        SearchWeatherEngine.liveTickState.intValue++
        if (dismissOnSettingsBackState.value) {
            dismiss()
        } else {
            showSettingsState.value = false
        }
    }

    private fun handleBackAction() {
        if (showSettingsState.value) {
            closeSettings()
            return
        }
        if (activeBackHandler?.invoke() != true) {
            dismiss()
        }
    }

    private fun readFallbackStatusBarTopPx(context: Context): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
    }

    private fun seedInitialSafeInsets(context: Context, wm: WindowManager) {
        var top = 0
        var bottom = 0
        var left = 0
        var right = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val insets = wm.currentWindowMetrics.windowInsets
                val sys = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                top = sys.top
                bottom = sys.bottom
                left = sys.left
                right = sys.right
            } catch (_: Throwable) {
            }
        }
        if (top <= 0) top = readFallbackStatusBarTopPx(context)
        safeTopPxState.intValue = top
        safeBottomPxState.intValue = bottom
        safeLeftPxState.intValue = left
        safeRightPxState.intValue = right
    }

    fun showSettings(service: AccessibilityService) {
        show(
            service = service,
            mode = SearchHubMode.DASHBOARD,
            fromLeftFlank = false,
            initialTab = 0,
            openQuickNote = false,
            openSettingsImmediately = true
        )
    }

    fun show(
        service: AccessibilityService,
        mode: SearchHubMode,
        fromLeftFlank: Boolean,
        initialTab: Int = 0,
        openQuickNote: Boolean = false,
        openSettingsImmediately: Boolean = false
    ) {
        mainHandler.post {
            activeModeState.value = mode
            fromLeftState.value = fromLeftFlank
            initialTabState.intValue = initialTab.coerceIn(0, 2)
            openQuickNoteState.value = openQuickNote
            showSettingsState.value = openSettingsImmediately
            dismissOnSettingsBackState.value = openSettingsImmediately
            sessionNonceState.intValue = sessionNonceState.intValue + 1

            if (composeView != null) {
                val container = rootContainer
                val wm = windowManager
                if (container != null && wm != null && (container.isAttachedToWindow || container.parent != null)) {
                    val lp = container.layoutParams as? WindowManager.LayoutParams
                    if (lp != null) {
                        val wantsIme = !openSettingsImmediately && (mode == SearchHubMode.SEARCH || openQuickNote)
                        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                            if (wantsIme) {
                                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            } else {
                                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                            }
                        try {
                            wm.updateViewLayout(container, lp)
                        } catch (e: Exception) {
                            logSwallowed("SearchHubOverlayHost", "show.updateViewLayout", e)
                        }
                        if (wantsIme) {
                            container.requestFocus()
                            composeView?.requestFocus()
                            container.post {
                                val imm = service.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                val target = container.findFocus() ?: composeView ?: container
                                imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
                            }
                        }
                    }
                }
                (service as? LightspeedAccessibilityService)?.updateOverlaysVisibility()
                return@post
            }

            val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            windowManager = wm
            seedInitialSafeInsets(service, wm)

            val blurMode = BackdropBlurModeManager.getMode(service)
            val snapshot = DeckThemeManager.getSnapshot(service)
            val useNative = BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode)
            val useScreenshot = BackdropBlurModeManager.shouldUseScreenshotBlur(wm, blurMode)
            val blurRadiusPx = snapshot.windowBlurRadiusPx.coerceIn(0, 150)

            fun attachOverlay() {
                if (composeView != null || rootContainer != null) return
                try {
                screenshotBackdropState.value = if (useScreenshot && blurRadiusPx > 0) {
                    CentralCommandBackdropBlur.getBlurredCanvasBitmap(blurRadiusPx.toFloat())?.asImageBitmap()
                } else {
                    null
                }

                val view = ComposeView(service).apply {
                    isFocusableInTouchMode = true
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                }
                val container = object : FrameLayout(service) {
                    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                        super.onWindowFocusChanged(hasWindowFocus)
                        windowFocusedState.value = hasWindowFocus
                        if (hasWindowFocus &&
                            !showSettingsState.value &&
                            (activeModeState.value == SearchHubMode.SEARCH || openQuickNoteState.value)
                        ) {
                            post {
                                if (imeBottomPxState.intValue <= 0) {
                                    val imm = service.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                    val target = findFocus() ?: view
                                    imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
                                }
                            }
                        }
                    }

                    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                                handleBackAction()
                            }
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                }.apply {
                    isFocusableInTouchMode = true
                    addView(
                        view,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
                val owner = OverlayLifecycleOwner()
                owner.attachToView(container)
                owner.attachToView(view)
                owner.onCreate()
                owner.onStart()
                owner.onResume()
                lifecycleOwner = owner

                ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
                    imeBottomPxState.intValue = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                    val sys = insets.getInsetsIgnoringVisibility(
                        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                    )
                    val cutoutTop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        v.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0
                    } else 0
                    safeTopPxState.intValue = maxOf(sys.top, cutoutTop)
                        .let { if (it > 0) it else readFallbackStatusBarTopPx(service) }
                    safeBottomPxState.intValue = sys.bottom
                    safeLeftPxState.intValue = sys.left
                    safeRightPxState.intValue = sys.right
                    insets
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val cb = OnBackInvokedCallback { handleBackAction() }
                    backInvokedCallback = cb
                    container.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: android.view.View) {
                            v.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                                cb
                            )
                        }

                        override fun onViewDetachedFromWindow(v: android.view.View) {
                            v.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb)
                        }
                    })
                }

                view.setContent {
                    val backdrop by screenshotBackdropState
                    val showSettings by showSettingsState
                    val dismissOnSettingsBack by dismissOnSettingsBackState
                    LightspeedTheme(forceDark = true) {
                        DeckTheme {
                            val lsColors = LightspeedStyle.colors
                            Box(Modifier.fillMaxSize()) {
                                backdrop?.let { bmp ->
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (!dismissOnSettingsBack) {
                                    SearchHubScreen(
                                        mode = activeModeState.value,
                                        invokedFromLeft = fromLeftState.value,
                                        initialTab = initialTabState.intValue,
                                        openQuickNote = openQuickNoteState.value,
                                        sessionNonce = sessionNonceState.intValue,
                                        settingsRevision = settingsRevisionState.intValue,
                                        hostTopInsetPx = safeTopPxState.intValue,
                                        hostBottomInsetPx = safeBottomPxState.intValue,
                                        hostLeftInsetPx = safeLeftPxState.intValue,
                                        hostRightInsetPx = safeRightPxState.intValue,
                                        hostImeBottomPx = imeBottomPxState.intValue,
                                        windowFocused = windowFocusedState.value,
                                        onExit = { dismiss() },
                                        onOpenSettings = {
                                            showSettingsState.value = true
                                        }
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showSettings,
                                    enter = fadeIn(tween(160)),
                                    exit = fadeOut(tween(140))
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.88f))
                                            .background(lsColors.dialogSurface.copy(alpha = 0.24f))
                                    ) {
                                        SearchHubSettingsScreen(
                                            onBack = { closeSettings() },
                                            hostTopInsetPx = safeTopPxState.intValue,
                                            hostBottomInsetPx = safeBottomPxState.intValue,
                                            hostLeftInsetPx = safeLeftPxState.intValue,
                                            hostRightInsetPx = safeRightPxState.intValue,
                                            hostImeBottomPx = imeBottomPxState.intValue
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                composeView = view
                rootContainer = container

                @Suppress("DEPRECATION")
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    dimAmount = 0f
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                        if (!openSettingsImmediately && (mode == SearchHubMode.SEARCH || openQuickNote)) {
                            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        } else {
                            WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                        }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && useNative && blurRadiusPx > 0) {
                        flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        blurBehindRadius = blurRadiusPx
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        setFitInsetsTypes(0)
                        setFitInsetsSides(0)
                        setFitInsetsIgnoringVisibility(true)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }

                try {
                    wm.addView(container, params)
                    container.requestFocus()
                    view.requestFocus()
                    ViewCompat.requestApplyInsets(container)
                    CentralCommandBackdropBlur.registerHostOverlayView(container)
                    (service as? LightspeedAccessibilityService)?.updateOverlaysVisibility()
                } catch (e: Exception) {
                    logSwallowed("SearchHubOverlayHost", "show.addView", e)
                    dismiss()
                }
                } catch (t: Throwable) {
                    logSwallowed("SearchHubOverlayHost", "show", t)
                    dismiss()
                }
            }

            if (useScreenshot && !CentralCommandBackdropBlur.hasHudBackdrop()) {
                CentralCommandBackdropBlur.prepareForHudOnly(wm) {
                    mainHandler.post { attachOverlay() }
                }
            } else {
                attachOverlay()
            }
        }
    }

    fun dismiss() {
        mainHandler.post {
            activeBackHandler = null
            showSettingsState.value = false
            dismissOnSettingsBackState.value = false
            imeBottomPxState.intValue = 0
            safeTopPxState.intValue = 0
            safeBottomPxState.intValue = 0
            safeLeftPxState.intValue = 0
            safeRightPxState.intValue = 0
            screenshotBackdropState.value = null
            windowFocusedState.value = false
            val container = rootContainer
            val view = composeView
            if (container != null) {
                CentralCommandBackdropBlur.unregisterHostOverlayView(container)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    (backInvokedCallback as? OnBackInvokedCallback)?.let { cb ->
                        runCatching { container.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb) }
                    }
                }
            } else if (view != null) {
                CentralCommandBackdropBlur.unregisterHostOverlayView(view)
            }
            backInvokedCallback = null
            try {
                lifecycleOwner?.onPause()
                lifecycleOwner?.onStop()
                lifecycleOwner?.onDestroy()
                lifecycleOwner = null
                view?.setContent {}
                val targetToRemove = container ?: view
                if (targetToRemove != null) {
                    windowManager?.removeView(targetToRemove)
                }
                com.sbf.lightspeed.settings.GuidebookSessionMemory.consumeExternalReturnAndReopen(
                    com.sbf.lightspeed.LightspeedAccessibilityService.instance
                )
            } catch (e: Exception) {
                logSwallowed("SearchHubOverlayHost", "dismiss", e)
            }
            composeView = null
            rootContainer = null
            windowManager = null
            LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        }
    }
}
