package com.sbf.lightspeed.system.display

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.sbf.lightspeed.DEFAULT_TOUCH_LOCK_BRIGHTNESS
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.R
import com.sbf.lightspeed.RefuelingTouchLockOverlay
import com.sbf.lightspeed.resolveTouchLockWindowBrightness
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * System-Wide App Touch Lock Overlay (One UI Game Booster Touch Protection style).
 *
 * Reuses [RefuelingTouchLockOverlay] and Refueling Bay's exact OLED dimming mechanism
 * (`screenBrightness = 0.01f` + pure black OLED veil + `FLAG_KEEP_SCREEN_ON`) so users can
 * lock touches over any foreground app (games, video players, readers) and unlock with the
 * identical borderless, fading press-hold-drag interlocking gears gesture.
 */
object LightspeedTouchLockOverlay {

    private const val TAG = "LightspeedTouchLockOverlay"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    private var oledDimState by mutableStateOf(true)
    private var dimBrightnessState by mutableFloatStateOf(DEFAULT_TOUCH_LOCK_BRIGHTNESS)
    private var completeBlackoutState by mutableStateOf(false)
    private var revealState by mutableStateOf(false)

    fun isShowing(): Boolean = composeView != null

    fun toggle(context: Context) {
        if (isShowing()) {
            dismiss()
        } else {
            show(context)
        }
    }

    fun show(context: Context) {
        mainHandler.post {
            val service = (context as? LightspeedAccessibilityService)
                ?: LightspeedAccessibilityService.instance
            if (service == null) {
                try {
                    Toast.makeText(
                        context.applicationContext ?: context,
                        lsString(R.string.touch_lock_needs_service),
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (_: Exception) {
                }
                return@post
            }
            if (composeView != null) return@post

            val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            val prefs = service.defaultPrefs()
            oledDimState = prefs.getBoolean(LightspeedPreferences.KEY_TOUCH_LOCK_OLED_DIM, true)
            dimBrightnessState = prefs.getFloat(
                LightspeedPreferences.KEY_TOUCH_LOCK_BRIGHTNESS,
                DEFAULT_TOUCH_LOCK_BRIGHTNESS
            ).coerceIn(0f, 1f)
            completeBlackoutState = prefs.getBoolean(LightspeedPreferences.KEY_TOUCH_LOCK_COMPLETE_BLACKOUT, false)
            revealState = false

            val lifecycle = OverlayLifecycleOwner().apply { onCreate() }
            lifecycleOwner = lifecycle
            windowManager = wm

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                screenBrightness = resolveTouchLockWindowBrightness(
                    oledDimEnabled = oledDimState,
                    completeBlackoutEnabled = completeBlackoutState,
                    dimBrightness = dimBrightnessState,
                    isOverlayRevealed = false
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    setFitInsetsTypes(0)
                    setFitInsetsSides(0)
                    setFitInsetsIgnoringVisibility(true)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            windowParams = params

            val view = ComposeView(service).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    DeckTheme {
                        LightspeedTheme(forceDark = true) {
                            RefuelingTouchLockOverlay(
                                context = service,
                                onUnlocked = { dismiss() },
                                oledDimEnabled = oledDimState,
                                onToggleOledDim = { next ->
                                    oledDimState = next
                                    prefs.edit()
                                        .putBoolean(LightspeedPreferences.KEY_TOUCH_LOCK_OLED_DIM, next)
                                        .apply()
                                    syncWindowBrightness()
                                },
                                dimBrightness = dimBrightnessState,
                                onDimBrightnessChange = { next ->
                                    val clamped = next.coerceIn(0f, 1f)
                                    dimBrightnessState = clamped
                                    prefs.edit()
                                        .putFloat(LightspeedPreferences.KEY_TOUCH_LOCK_BRIGHTNESS, clamped)
                                        .apply()
                                    syncWindowBrightness()
                                },
                                completeBlackoutEnabled = completeBlackoutState,
                                onToggleCompleteBlackout = { next ->
                                    completeBlackoutState = next
                                    prefs.edit()
                                        .putBoolean(LightspeedPreferences.KEY_TOUCH_LOCK_COMPLETE_BLACKOUT, next)
                                        .apply()
                                    syncWindowBrightness()
                                },
                                onRevealStateChanged = { revealed ->
                                    revealState = revealed
                                    syncWindowBrightness()
                                },
                                autohideSubText = lsString(R.string.touch_lock_app_autohide_sub)
                            )
                        }
                    }
                }
            }

            lifecycle.attachToView(view)
            lifecycle.onStart()
            lifecycle.onResume()

            try {
                wm.addView(view, params)
                composeView = view
                LightspeedHapticEngine.deflectorClick(service)
                service.updateOverlaysVisibility()
            } catch (e: Exception) {
                logSwallowed(TAG, "show", e)
                dismissInternal()
            }
        }
    }

    private fun syncWindowBrightness() {
        val view = composeView ?: return
        val params = windowParams ?: return
        val wm = windowManager ?: return
        val target = resolveTouchLockWindowBrightness(
            oledDimEnabled = oledDimState,
            completeBlackoutEnabled = completeBlackoutState,
            dimBrightness = dimBrightnessState,
            isOverlayRevealed = revealState
        )
        if (params.screenBrightness != target) {
            params.screenBrightness = target
            try {
                wm.updateViewLayout(view, params)
            } catch (e: Exception) {
                logSwallowed(TAG, "syncWindowBrightness", e)
            }
        }
    }

    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissInternal()
        } else {
            mainHandler.post { dismissInternal() }
        }
    }

    private fun dismissInternal() {
        val v = composeView
        if (v != null) {
            val wm = (v.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: windowManager
            try {
                wm?.removeView(v)
            } catch (e: Exception) {
                logSwallowed(TAG, "dismissInternal", e)
            }
            composeView = null
        }
        windowParams = null
        windowManager = null
        revealState = false
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        val svc = LightspeedAccessibilityService.instance
        svc?.updateOverlaysVisibility()
        com.sbf.lightspeed.settings.GuidebookSessionMemory.consumeExternalReturnAndReopen(svc)
    }
}
