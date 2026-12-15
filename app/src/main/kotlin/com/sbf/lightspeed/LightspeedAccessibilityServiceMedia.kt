package com.sbf.lightspeed

import com.sbf.lightspeed.system.logSwallowed
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.app.KeyguardManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.sbf.lightspeed.system.LightspeedKeyEngine
import com.sbf.lightspeed.system.LightspeedMediaScrubberOverlay
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs

    fun LightspeedAccessibilityService.showMediaScrubber() {
        LightspeedStatusBarOverlay.hideActionHudNow()
        handler.post {
            val d = resources.displayMetrics.density
            val wm = windowManager
            val prefs = defaultPrefs()
            val mode = com.sbf.lightspeed.system.LightspeedPreferences.resolveHudColorMode(
                prefs,
                actionToken = "system:media_scrubber"
            )
            val blurMode = com.sbf.lightspeed.settings.BackdropBlurModeManager.getMode(this)
            val snapshot = com.sbf.lightspeed.settings.DeckThemeManager.getSnapshot(this)
            val blurRadiusPx = snapshot.windowBlurRadiusPx.coerceIn(0, 150)
            val useNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                mode != com.sbf.lightspeed.system.LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC &&
                com.sbf.lightspeed.settings.BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) &&
                blurRadiusPx > 0

            if (!useNativeBlur) {
                com.sbf.lightspeed.settings.CentralCommandBackdropBlur.prepareForHudOnly(
                    windowManager = wm
                ) {
                    mediaScrubberOverlayView?.postInvalidateOnAnimation()
                }
            }
            if (mediaScrubberOverlayView != null) {
                mediaScrubberOverlayView?.updateTrackInfo()
                return@post
            }

            val overlay = LightspeedMediaScrubberOverlay(this) {
                hideMediaScrubber()
            }
            if (useNativeBlur) {
                overlay.isHostedInBoundedDialog = true
                val cardW = (330f * d).toInt().coerceAtMost(resources.displayMetrics.widthPixels).coerceAtLeast(1)
                val cardH = (96f * d).toInt().coerceAtLeast(1)
                val spec = com.sbf.lightspeed.system.LightspeedHudThemeHelper.resolveSpec(
                    useCentralTheme = true,
                    primaryColor = snapshot.effectiveTintArgb.toInt(),
                    density = d,
                    colorMode = mode
                )
                val cornerPx = ((if (spec.isCentralTheme) spec.cornerRadiusPx else (12f * d)) * 1.35f)
                    .coerceIn(0f, cardH / 2f)
                val dlg = com.sbf.lightspeed.system.LightspeedHudWindowHost.createAccessibilityOverlayDialog(
                    context = this,
                    contentView = overlay,
                    touchable = true
                ).apply {
                    window?.let { win ->
                        win.setLayout(cardW, cardH)
                        win.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                        val lp = win.attributes
                        lp.y = (70 * d).toInt()
                        win.attributes = lp
                        com.sbf.lightspeed.settings.BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                            window = win,
                            targetRadius = blurRadiusPx,
                            cornerRadiusPx = cornerPx
                        )
                    }
                }
                mediaScrubberDialog = dlg
                mediaScrubberOverlayView = overlay
                try {
                    dlg.show()
                } catch (e: Exception) {
                    logSwallowed("LightspeedAccessibilityServiceMedia", "showMediaScrubber:dialog", e)
                    mediaScrubberDialog = null
                    mediaScrubberOverlayView = null
                }
                return@post
            }

            val widthPx = (350 * d).toInt().coerceAtMost(resources.displayMetrics.widthPixels)
            val heightPx = (116 * d).toInt()

            val params = WindowManager.LayoutParams(
                widthPx,
                heightPx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (60 * d).toInt()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            mediaScrubberOverlayView = overlay
            try {
                windowManager?.addView(overlay, params)
            } catch (e: Exception) { logSwallowed("LightspeedAccessibilityServiceMedia", "showMediaScrubber:69", e) }
        }
    }

    fun LightspeedAccessibilityService.hideMediaScrubber() {
        handler.post {
            val dlg = mediaScrubberDialog
            mediaScrubberDialog = null
            val view = mediaScrubberOverlayView
            mediaScrubberOverlayView = null
            if (dlg != null) {
                try {
                    dlg.dismiss()
                } catch (e: Exception) { logSwallowed("LightspeedAccessibilityServiceMedia", "hideMediaScrubber:dialog", e) }
            } else if (view != null) {
                try {
                    windowManager?.removeView(view)
                } catch (e: Exception) { logSwallowed("LightspeedAccessibilityServiceMedia", "hideMediaScrubber:78", e) }
            }
        }
    }

    fun LightspeedAccessibilityService.updateMediaScrubberProgress() {
        handler.post {
            if (mediaScrubberOverlayView != null) {
                mediaScrubberOverlayView?.updateTrackInfo()
            } else {
                showMediaScrubber()
            }
        }
    }

