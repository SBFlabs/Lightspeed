package com.sbf.lightspeed.system

import android.accessibilityservice.AccessibilityService
import android.app.Dialog
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.sbf.lightspeed.settings.BackdropBlurMode
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.CentralCommandActivity
import com.sbf.lightspeed.settings.CentralCommandBackdropBlur
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.system.sonic.SonicAppVolumeEngine
import com.sbf.lightspeed.system.sonic.SonicChannelRouter
import com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

enum class SystemDeckMode {
    SONIC,
    VISTA
}

/**
 * Single consolidated Overlay WindowManager, OverlayLifecycleOwner, focusability & blur host
 * for both System Decks ([SystemDeckMode.SONIC] & [SystemDeckMode.VISTA]).
 */
object UnifiedSystemDeckHost {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var dialog: Dialog? = null
    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    private val activeModeState = mutableStateOf(SystemDeckMode.VISTA)
    private val continuumEntranceState = mutableStateOf(false)
    private val boundedNativeDialogState = mutableStateOf(false)
    private var activeBackHandler: (() -> Boolean)? = null

    fun isShowing(): Boolean = composeView != null && dialog?.isShowing == true

    fun isShowingMode(mode: SystemDeckMode): Boolean =
        isShowing() && activeModeState.value == mode

    fun updateWindowFocusable(focusable: Boolean) {
        mainHandler.post {
            val view = composeView ?: return@post
            val win = dialog?.window ?: return@post
            if (focusable) {
                win.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            } else {
                win.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            }
            if (focusable) {
                view.isFocusableInTouchMode = true
                view.requestFocus()
                view.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                        activeBackHandler?.invoke() ?: false
                    } else false
                }
            } else {
                view.setOnKeyListener(null)
            }
        }
    }

    internal fun setBackHandler(handler: (() -> Boolean)?) {
        activeBackHandler = handler
    }

    fun show(
        service: AccessibilityService,
        mode: SystemDeckMode,
        fromContinuum: Boolean = false
    ) {
        mainHandler.post {
            activeModeState.value = mode
            continuumEntranceState.value = fromContinuum

            if (composeView != null) {
                return@post
            }

            val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            windowManager = wm

            CentralCommandBackdropBlur.prepareForCentralCommand(wm, ignoreZeroThemeBlur = true)
            val blurMode = BackdropBlurModeManager.getMode(service)
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(wm)
            val snapshot = DeckThemeManager.getSnapshot(service)
            val blurRadius = snapshot.windowBlurRadiusPx.coerceIn(0, 150)
            val useBoundedNative = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) &&
                blurRadius > 0
            boundedNativeDialogState.value = useBoundedNative
            CentralCommandActivity.updateCrossWindowBlurState(
                nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT
            )

            val view = ComposeView(service)
            val owner = OverlayLifecycleOwner()
            owner.attachToView(view)
            owner.onCreate()
            owner.onStart()
            owner.onResume()
            lifecycleOwner = owner

            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.setContent {
                LightspeedTheme(forceDark = true) {
                    DeckTheme {
                        UnifiedSystemDeckDialog(
                            service = service,
                            mode = activeModeState.value,
                            fromContinuum = continuumEntranceState.value,
                            useBoundedNativeDialog = boundedNativeDialogState.value,
                            onSelectMode = { nextMode ->
                                activeModeState.value = nextMode
                                continuumEntranceState.value = false
                            },
                            onDismiss = { dismiss() }
                        )
                    }
                }
            }
            composeView = view

            val dlg = LightspeedHudWindowHost.createAccessibilityOverlayDialog(
                context = service,
                contentView = view,
                touchable = true
            )
            dlg.window?.let { win ->
                if (useBoundedNative) {
                    val dm = service.resources.displayMetrics
                    val density = dm.density
                    val (availW, _) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, service.resources)
                    val maxWPx = (480f * density).toInt().coerceAtLeast(1)
                    val minWPx = (320f * density).toInt().coerceAtMost(availW)
                    val cardWPx = (availW * 0.92f).toInt().coerceIn(minWPx, maxWPx)
                    win.setLayout(cardWPx, WindowManager.LayoutParams.WRAP_CONTENT)
                    win.setGravity(Gravity.CENTER)
                    win.addFlags(
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                    )
                    dlg.setCanceledOnTouchOutside(true)
                    dlg.setCancelable(true)
                    dlg.setOnCancelListener { dismiss() }
                    val cornerPx = snapshot.cornerRadiusDp * density
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                        window = win,
                        targetRadius = blurRadius,
                        cornerRadiusPx = cornerPx
                    )
                    BackdropBlurModeManager.applyWindowDimAmount(win, snapshot.dimAmount)
                } else {
                    win.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                    win.setGravity(Gravity.CENTER)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        win.attributes = win.attributes.apply {
                            setFitInsetsTypes(0)
                            setFitInsetsSides(0)
                            setFitInsetsIgnoringVisibility(true)
                        }
                    }
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(win, 0)
                    BackdropBlurModeManager.applyWindowDimAmount(win, 0f)
                }
                CentralCommandBackdropBlur.registerHostWindow(win)
            }
            dialog = dlg

            try {
                dlg.show()
                com.sbf.lightspeed.LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
            } catch (e: Exception) {
                logSwallowed("UnifiedSystemDeckHost", "show.dialog", e)
                dismiss()
            }
        }
    }

    fun dismiss() {
        mainHandler.post {
            activeBackHandler = null
            boundedNativeDialogState.value = false
            val dlg = dialog
            dialog = null
            dlg?.window?.let { win ->
                CentralCommandBackdropBlur.unregisterHostWindow(win)
            }
            composeView?.let { view ->
                try {
                    lifecycleOwner?.onPause()
                    lifecycleOwner?.onStop()
                    lifecycleOwner?.onDestroy()
                    lifecycleOwner = null
                    view.setContent {}
                } catch (e: Exception) {
                    logSwallowed("UnifiedSystemDeckHost", "dismiss.lifecycle", e)
                }
                composeView = null
            }
            if (dlg != null) {
                try {
                    dlg.dismiss()
                } catch (e: Exception) {
                    logSwallowed("UnifiedSystemDeckHost", "dismiss.dialog", e)
                }
            }
            windowManager = null
            if (!CentralCommandActivity.isActive) {
                CentralCommandBackdropBlur.onWindowHidden(false)
            }
            com.sbf.lightspeed.LightspeedAccessibilityService.instance?.let { svc ->
                svc.updateOverlaysVisibility()
                SonicVoiceIsolationEngine.teardownIfIdle(svc.applicationContext)
                com.sbf.lightspeed.settings.GuidebookSessionMemory.consumeExternalReturnAndReopen(svc)
            }
        }
    }

    fun onSonicMasterToggle(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext ?: context
        val prefs = appCtx.defaultPrefs()
        if (!enabled) {
            if (isShowingMode(SystemDeckMode.SONIC)) {
                dismiss()
            }
            val wasVoiceActive = SonicVoiceIsolationEngine.isEnabled ||
                prefs.getBoolean(LightspeedPreferences.KEY_SONIC_VOICE_ISOLATION_ENABLED, false)
            prefs.edit().putBoolean(SonicDeckManager.KEY_SONIC_VOICE_ISOLATION_STASHED, wasVoiceActive).apply()
            SonicVoiceIsolationEngine.stop(appCtx)
            SonicAppVolumeEngine.stopMonitoring(appCtx)
            SonicChannelRouter.teardown(appCtx)
            SonicVoiceIsolationEngine.teardown(appCtx)
        } else {
            if (SonicVoiceIsolationEngine.needsPrivilegedServiceInBackground(appCtx)) {
                SonicVoiceIsolationEngine.ensureBound(appCtx)
            }
            val shouldRestoreVoice = prefs.getBoolean(SonicDeckManager.KEY_SONIC_VOICE_ISOLATION_STASHED, false)
            if (shouldRestoreVoice) {
                SonicVoiceIsolationEngine.start(appCtx)
            }
            SonicAppVolumeEngine.startMonitoring(appCtx)
            SonicAppVolumeEngine.reapplyAllVolumesToUserService(appCtx)
            SonicAppVolumeEngine.refreshActiveAudioPlayers(appCtx)
            SonicChannelRouter.reapplyPrivilegedRoutes(appCtx)
        }
    }
}
