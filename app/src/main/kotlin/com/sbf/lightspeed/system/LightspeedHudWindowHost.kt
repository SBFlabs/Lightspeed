package com.sbf.lightspeed.system

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.DeckThemeManager
import kotlin.math.roundToInt

/**
 * Persistent `TYPE_ACCESSIBILITY_OVERLAY` Dialog host for HUD Scrubber Actions when native
 * hardware live blur (`Window.setBackgroundBlurRadius`) is active.
 *
 * Keeps native blur strictly bounded to the active HUD card/orb geometry while leaving the
 * surrounding screen clear and passing 100% of touch/focus events through (`FLAG_NOT_TOUCHABLE`
 * + `FLAG_NOT_FOCUSABLE`).
 */
internal object LightspeedHudWindowHost {

    internal data class HudCardGeometry(
        val leftPx: Int,
        val topPx: Int,
        val widthPx: Int,
        val heightPx: Int,
        val blurCornerRadiusPx: Float
    )

    internal data class HudRenderState(
        val style: String,
        val title: String,
        val value: String,
        val stepIndex: Int,
        val totalSteps: Int,
        val screenW: Float,
        val topY: Float,
        val hudCenterY: Float,
        val primaryColor: Int,
        val density: Float,
        val isLeftFlank: Boolean,
        val useCentralTheme: Boolean,
        val colorMode: String,
        val alpha: Float,
        val geometry: HudCardGeometry
    )

    private var dialog: Dialog? = null
    private var hudView: HudCanvasView? = null
    private var activeState: HudRenderState? = null
    private var lastAppliedGeom: HudCardGeometry? = null
    private var lastAppliedBlurRadius: Int = -1
    private var lastAppliedAlpha: Float = -1f
    private var dialogCreatedAtCcGen: Int = -1

    fun isShowing(): Boolean = activeState != null && dialog?.isShowing == true

    fun shouldUseNativeWindow(
        context: Context,
        style: String?,
        colorMode: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        if (LightspeedHudRenderer.isFramelessShadeStyle(style)) return false
        if (colorMode == LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC) return false
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        val blurMode = BackdropBlurModeManager.getMode(context)
        if (!BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode)) return false
        val snapshot = DeckThemeManager.snapshotFlow.value
        return snapshot.windowBlurRadiusPx.coerceIn(0, 150) > 0
    }

    fun resolveCardGeometry(
        style: String,
        hasGauge: Boolean,
        screenW: Float,
        topY: Float,
        hudCenterY: Float,
        d: Float,
        spec: HudThemeSpec,
        isLeftFlank: Boolean = false
    ): HudCardGeometry {
        val cx = screenW / 2f
        val leftF: Float
        val topF: Float
        val wF: Float
        val hF: Float
        val cornerF: Float

        when (style) {
            "modern_symbol_pill" -> {
                wF = 276f * d
                hF = 56f * d
                leftF = cx - wF / 2f
                topF = topY
                cornerF = hF / 2f
            }
            "modern_slim_slider" -> {
                wF = 264f * d
                hF = 48f * d
                leftF = cx - wF / 2f
                topF = topY
                cornerF = hF / 2f
            }
            "signature_sonic_eq",
            "signature_solar_lux",
            "signature_chrono_dial",
            "signature_kinetic_thruster",
            "signature_gravity_gyro" -> {
                wF = 292f * d
                hF = 68f * d
                leftF = cx - wF / 2f
                topF = topY
                cornerF = 20f * d
            }
            "modern_floating_orb" -> {
                val r = 58f * d
                wF = r * 2f
                hF = r * 2f
                leftF = cx - r
                topF = hudCenterY - r
                cornerF = r
            }
            "tachyon_dial" -> {
                val r = 64f * d
                wF = r * 2f
                hF = r * 2f
                leftF = cx - r
                topF = hudCenterY - r
                cornerF = r
            }
            "cockpit_reticle" -> {
                val r = (56f * d) + (14f * d)
                wF = r * 2f
                hF = r * 2f
                leftF = cx - r
                topF = hudCenterY - r
                cornerF = r
            }
            "quantum_horizon" -> {
                wF = 324f * d
                hF = 88f * d
                leftF = cx - wF / 2f
                topF = topY
                cornerF = (spec.cornerRadiusPx * 1.35f).coerceIn(0f, hF / 2f)
            }
            "edge_blade" -> {
                wF = 236f * d
                hF = 78f * d
                leftF = if (isLeftFlank) (18f * d) else (cx * 2f - wF - (18f * d))
                topF = hudCenterY - hF / 2f
                val baseChamfer = if (spec.isCentralTheme) spec.cornerRadiusPx else (8f * d)
                cornerF = (baseChamfer * 1.35f).coerceIn(0f, hF / 2f)
            }
            else -> {
                wF = 316f * d
                hF = if (hasGauge) (86f * d) else (64f * d)
                leftF = cx - wF / 2f
                topF = topY
                val baseChamfer = if (spec.isCentralTheme) spec.cornerRadiusPx else (10f * d)
                cornerF = (baseChamfer * 1.35f).coerceIn(0f, hF / 2f)
            }
        }

        val widthPx = wF.roundToInt().coerceAtLeast(1)
        val heightPx = hF.roundToInt().coerceAtLeast(1)
        val maxLeft = (screenW.roundToInt() - widthPx).coerceAtLeast(0)
        return HudCardGeometry(
            leftPx = leftF.roundToInt().coerceIn(0, maxLeft),
            topPx = topF.roundToInt().coerceAtLeast(0),
            widthPx = widthPx,
            heightPx = heightPx,
            blurCornerRadiusPx = cornerF.coerceAtLeast(0f)
        )
    }

    fun showOrUpdate(
        context: Context,
        style: String,
        title: String,
        value: String,
        stepIndex: Int,
        totalSteps: Int,
        screenW: Float,
        topY: Float,
        hudCenterY: Float,
        primaryColor: Int,
        density: Float,
        isLeftFlank: Boolean,
        colorMode: String,
        alpha: Float
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        if (clampedAlpha <= 0.01f) {
            hide()
            return
        }

        val useCentralTheme = colorMode != LightspeedPreferences.COCKPIT_COLOR_MODE_M3_DYNAMIC
        val spec = LightspeedHudThemeHelper.resolveSpec(useCentralTheme, primaryColor, density, colorMode)
        val hasGauge = totalSteps > 0 && stepIndex >= 0
        val geom = resolveCardGeometry(
            style = style,
            hasGauge = hasGauge,
            screenW = screenW,
            topY = topY,
            hudCenterY = hudCenterY,
            d = density,
            spec = spec,
            isLeftFlank = isLeftFlank
        )
        val blurRadius = DeckThemeManager.snapshotFlow.value.windowBlurRadiusPx.coerceIn(0, 150)

        val nextState = HudRenderState(
            style = style,
            title = title,
            value = value,
            stepIndex = stepIndex,
            totalSteps = totalSteps,
            screenW = screenW,
            topY = topY,
            hudCenterY = hudCenterY,
            primaryColor = primaryColor,
            density = density,
            isLeftFlank = isLeftFlank,
            useCentralTheme = useCentralTheme,
            colorMode = colorMode,
            alpha = clampedAlpha,
            geometry = geom
        )
        activeState = nextState

        val dlg = ensureDialog(context)
        val win = dlg.window
        if (win != null) {
            val geomChanged = lastAppliedGeom != geom
            val alphaChanged = kotlin.math.abs(lastAppliedAlpha - clampedAlpha) > 0.01f
            if (geomChanged || alphaChanged) {
                val lp = win.attributes
                @Suppress("RtlHardcoded")
                lp.gravity = Gravity.TOP or Gravity.LEFT
                lp.x = geom.leftPx
                lp.y = geom.topPx
                lp.width = geom.widthPx
                lp.height = geom.heightPx
                lp.alpha = clampedAlpha
                lp.dimAmount = 0f
                lp.flags = lp.flags or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                lp.flags = lp.flags and
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv() and
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    lp.blurBehindRadius = 0
                }
                win.attributes = lp
                lastAppliedGeom = geom
                lastAppliedAlpha = clampedAlpha
            }
            if (geomChanged || lastAppliedBlurRadius != blurRadius) {
                BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                    window = win,
                    targetRadius = blurRadius,
                    cornerRadiusPx = geom.blurCornerRadiusPx
                )
                lastAppliedBlurRadius = blurRadius
            }
        }

        try {
            if (!dlg.isShowing) {
                dlg.show()
            } else {
                val decor = win?.decorView
                if (decor != null && decor.visibility != View.VISIBLE) {
                    decor.visibility = View.VISIBLE
                }
            }
        } catch (e: Exception) {
            logSwallowed("LightspeedHudWindowHost", "showOrUpdate", e)
            dismiss()
            return
        }

        hudView?.postInvalidateOnAnimation()
    }

    fun hide() {
        activeState = null
        val dlg = dialog ?: return
        try {
            if (dlg.isShowing) {
                dlg.hide()
            }
        } catch (e: Exception) {
            logSwallowed("LightspeedHudWindowHost", "hide", e)
        }
    }

    fun dismiss() {
        activeState = null
        lastAppliedGeom = null
        lastAppliedBlurRadius = -1
        lastAppliedAlpha = -1f
        val dlg = dialog
        dialog = null
        hudView = null
        if (dlg != null) {
            try {
                dlg.dismiss()
            } catch (e: Exception) {
                logSwallowed("LightspeedHudWindowHost", "dismiss", e)
            }
        }
    }

    /**
     * Shared factory for lightweight `TYPE_ACCESSIBILITY_OVERLAY` floating HUD dialogs with
     * bounded native blur support and synchronized layout direction.
     */
    fun createAccessibilityOverlayDialog(
        context: Context,
        contentView: View,
        touchable: Boolean,
        onTouchOutside: (() -> Boolean)? = null
    ): Dialog {
        val themedCtx = ContextThemeWrapper(context, R.style.Theme_Lightspeed_HudDialog)
        val targetDir = context.resources.configuration.layoutDirection
        contentView.layoutDirection = targetDir
        val dlg = if (onTouchOutside != null) {
            val touchSlop = android.view.ViewConfiguration.get(themedCtx).scaledWindowTouchSlop
            object : android.app.Dialog(themedCtx, R.style.Theme_Lightspeed_HudDialog) {
                override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
                    val decor = window?.peekDecorView()
                    if (com.sbf.lightspeed.settings.BackdropBlurModeManager.isOutsideWindowTouch(
                            actionMasked = event.actionMasked,
                            x = event.x,
                            y = event.y,
                            viewWidth = decor?.width ?: 0,
                            viewHeight = decor?.height ?: 0,
                            slopPx = touchSlop
                        ) && onTouchOutside.invoke()
                    ) {
                        return true
                    }
                    return super.onTouchEvent(event)
                }
            }
        } else {
            android.app.Dialog(themedCtx, R.style.Theme_Lightspeed_HudDialog)
        }
        return dlg.apply {
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            setContentView(contentView)
            window?.let { win ->
                win.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                win.clearFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                        WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                )
                var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                flags = flags or if (touchable) {
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                } else {
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                }
                win.addFlags(flags)
                win.setDimAmount(0f)
                win.decorView.layoutDirection = targetDir
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val lp = win.attributes
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    win.attributes = lp
                }
            }
        }
    }

    private fun ensureDialog(context: Context): Dialog {
        val currentCcGen = com.sbf.lightspeed.settings.CentralCommandOverlayHost.currentZOrderGeneration()
        val existing = dialog
        if (existing != null) {
            if (com.sbf.lightspeed.settings.CentralCommandOverlayHost.isShowing() &&
                dialogCreatedAtCcGen != currentCcGen
            ) {
                dismiss()
            } else {
                return existing
            }
        }
        val view = HudCanvasView(ContextThemeWrapper(context, R.style.Theme_Lightspeed_HudDialog))
        val dlg = createAccessibilityOverlayDialog(
            context = context,
            contentView = view,
            touchable = false
        )
        dialog = dlg
        hudView = view
        dialogCreatedAtCcGen = currentCcGen
        return dlg
    }

    private class HudCanvasView(context: Context) : View(context) {
        init {
            isClickable = false
            isFocusable = false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val state = activeState ?: return
            val saveCount = canvas.save()
            canvas.translate(-state.geometry.leftPx.toFloat(), -state.geometry.topPx.toFloat())
            LightspeedHudRenderer.renderHud(
                canvas = canvas,
                style = state.style,
                title = state.title,
                value = state.value,
                stepIndex = state.stepIndex,
                totalSteps = state.totalSteps,
                centerX = state.screenW / 2f,
                centerY = state.hudCenterY,
                topY = state.topY,
                primaryColor = state.primaryColor,
                density = state.density,
                isLeftFlank = state.isLeftFlank,
                useCentralTheme = state.useCentralTheme,
                colorMode = state.colorMode
            )
            canvas.restoreToCount(saveCount)
        }
    }
}
