package com.sbf.lightspeed.system.display

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Non-touchable (`FLAG_NOT_TOUCHABLE`) telemetry readout visor view with zero-allocation
 * 120Hz Choreographer FPS sampling and ~30fps Newtonian thruster exhaust animation.
 */
internal class TelemetryVisorView(context: Context) : View(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val prefs = context.defaultPrefs()
    private var metrics: List<TelemetryMetricItem> = emptyList()

    // Cached render/loop flags refreshed on updateMetrics() so doFrame() & onDraw() allocate 0 strings at 120Hz.
    private var cachedStyleKey: String = LightspeedTelemetryHudRenderer.normalizeStyleKey(
        prefs.getString(LightspeedPreferences.KEY_TELEMETRY_HUD_STYLE, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_STYLE)
    )
    private var cachedCompact: Boolean = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_COMPACT, false)
    private var cachedShowFps: Boolean = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_SHOW_FPS, true)
    private var cachedThrustersEnabled: Boolean = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_THRUSTERS_ENABLED, true)
    private var cachedHideHandles: Boolean = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_HIDE_HANDLES, false)

    private var cachedSpec = LightspeedTelemetryHudRenderer.measureHud(context, cachedStyleKey, metrics, density)
    private var lastMeasureSig = ""
    private var pressState = HandlePressState.NONE

    // FPS sampling state
    private var frameCount = 0
    private var lastSampleTimeNs = 0L
    @Volatile private var measuredFps = 0
    private var frameLoopRunning = false

    // Lightweight ~30fps thruster animation state
    private var isHandleHeld = false
    private var lastFrameNs = 0L
    private var lastThrusterDrawNs = 0L
    private var lastMoveUptimeMs = 0L
    private var morphProgress = 0f
    private var leftThrust = 0f
    private var rightThrust = 0f
    private var verticalGimbal = 0f
    private var targetLeftThrust = 0f
    private var targetRightThrust = 0f
    private var targetGimbalY = 0f
    private var flamePhase = 0f

    fun currentSpec(): HudMeasureSpec = cachedSpec

    private fun refreshCachedFlags() {
        cachedStyleKey = LightspeedTelemetryHudRenderer.normalizeStyleKey(
            prefs.getString(LightspeedPreferences.KEY_TELEMETRY_HUD_STYLE, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_STYLE)
        )
        cachedCompact = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_COMPACT, false)
        cachedShowFps = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_SHOW_FPS, true)
        cachedThrustersEnabled = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_THRUSTERS_ENABLED, true)
        cachedHideHandles = prefs.getBoolean(LightspeedPreferences.KEY_TELEMETRY_HUD_HIDE_HANDLES, false)
    }

    private fun needsContinuousFrameLoop(): Boolean =
        isHandleHeld || morphProgress > 0f || leftThrust > 0f || rightThrust > 0f || cachedCompact || cachedShowFps

    fun syncFrameLoop() {
        if (needsContinuousFrameLoop()) startFrameLoop() else stopFrameLoop()
    }

    fun onHandleEngage(isLeft: Boolean) {
        refreshCachedFlags()
        pressState = if (isLeft) HandlePressState.LEFT else HandlePressState.RIGHT
        if (!cachedThrustersEnabled) {
            isHandleHeld = false
            morphProgress = 0f
            leftThrust = 0f
            rightThrust = 0f
            invalidate()
            return
        }
        isHandleHeld = true
        lastMoveUptimeMs = SystemClock.uptimeMillis()
        targetLeftThrust = 0.14f
        targetRightThrust = 0.14f
        targetGimbalY = 0f
        startFrameLoop()
        invalidate()
    }

    fun onHandleMotion(vxDpS: Float, vyDpS: Float) {
        if (!cachedThrustersEnabled) return
        lastMoveUptimeMs = SystemClock.uptimeMillis()
        when {
            vxDpS > 12f -> {
                targetLeftThrust = (vxDpS / 280f).coerceIn(0.24f, 1f)
                targetRightThrust = 0.06f
            }
            vxDpS < -12f -> {
                targetRightThrust = (-vxDpS / 280f).coerceIn(0.24f, 1f)
                targetLeftThrust = 0.06f
            }
            abs(vyDpS) > 22f -> {
                val vThrust = (abs(vyDpS) / 360f).coerceIn(0.22f, 0.72f)
                targetLeftThrust = vThrust
                targetRightThrust = vThrust
            }
        }
        targetGimbalY = (-vyDpS / 380f).coerceIn(-0.45f, 0.45f)
        startFrameLoop()
        invalidate()
    }

    fun onHandleRelease() {
        pressState = HandlePressState.NONE
        isHandleHeld = false
        targetLeftThrust = 0f
        targetRightThrust = 0f
        targetGimbalY = 0f
        invalidate()
    }

    fun startFrameLoop() {
        if (frameLoopRunning) return
        frameLoopRunning = true
        frameCount = 0
        lastSampleTimeNs = 0L
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopFrameLoop() {
        frameLoopRunning = false
        lastSampleTimeNs = 0L
        lastFrameNs = 0L
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!frameLoopRunning) return
        if (lastSampleTimeNs == 0L) {
            lastSampleTimeNs = frameTimeNanos
            frameCount = 0
        } else {
            frameCount++
            val elapsedNs = frameTimeNanos - lastSampleTimeNs
            if (elapsedNs >= 500_000_000L) {
                val rawFps = ((frameCount * 1_000_000_000L).toDouble() / elapsedNs.toDouble()).roundToInt()
                val maxHz = LightspeedRefreshRateEngine.getLiveDisplayHz(context)
                measuredFps = rawFps.coerceIn(1, maxHz)
                frameCount = 0
                lastSampleTimeNs = frameTimeNanos
            }
        }

        val dtSec = if (lastFrameNs == 0L) 0.016f else ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.002f, 0.05f)
        lastFrameNs = frameTimeNanos

        if (isHandleHeld && (SystemClock.uptimeMillis() - lastMoveUptimeMs) > 140L) {
            targetLeftThrust = 0.26f
            targetRightThrust = 0.26f
            targetGimbalY = 0f
        }

        val targetMorph = if (isHandleHeld) 1f else 0f
        val morphStep = (dtSec * 7.5f).coerceIn(0f, 1f)
        val thrustStep = (dtSec * 12f).coerceIn(0f, 1f)
        morphProgress += (targetMorph - morphProgress) * morphStep
        leftThrust += (targetLeftThrust - leftThrust) * thrustStep
        rightThrust += (targetRightThrust - rightThrust) * thrustStep
        verticalGimbal += (targetGimbalY - verticalGimbal) * thrustStep

        if (morphProgress < 0.006f && !isHandleHeld) morphProgress = 0f
        if (leftThrust < 0.005f && targetLeftThrust == 0f) leftThrust = 0f
        if (rightThrust < 0.005f && targetRightThrust == 0f) rightThrust = 0f

        if (isHandleHeld || morphProgress > 0f || leftThrust > 0f || rightThrust > 0f) {
            flamePhase = (flamePhase + dtSec * 3.2f) % 62.8318f
            if ((frameTimeNanos - lastThrusterDrawNs) >= 32_000_000L) {
                lastThrusterDrawNs = frameTimeNanos
                invalidate()
            }
        }

        if (needsContinuousFrameLoop()) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            stopFrameLoop()
        }
    }

    fun getCurrentFps(ctx: Context): Int {
        val hz = LightspeedRefreshRateEngine.getLiveDisplayHz(ctx)
        val m = measuredFps
        return if (m <= 0) hz else m.coerceAtMost(hz)
    }

    fun updateMetrics(newMetrics: List<TelemetryMetricItem>) {
        metrics = newMetrics
        refreshCachedFlags()
        val scalePct = prefs.getInt(LightspeedPreferences.KEY_TELEMETRY_HUD_SCALE, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_SCALE)
        val fontKey = prefs.getString(LightspeedPreferences.KEY_TELEMETRY_HUD_FONT, LightspeedPreferences.DEFAULT_TELEMETRY_HUD_FONT) ?: ""
        cachedSpec = LightspeedTelemetryHudRenderer.measureHud(context, cachedStyleKey, newMetrics, density)
        val sig = "$cachedStyleKey|$scalePct|$fontKey|${cachedSpec.totalWidthPx}x${cachedSpec.totalHeightPx}"
        if (sig != lastMeasureSig) {
            lastMeasureSig = sig
            requestLayout()
        }
        syncFrameLoop()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        cachedSpec = LightspeedTelemetryHudRenderer.measureHud(context, cachedStyleKey, metrics, density)
        setMeasuredDimension(cachedSpec.totalWidthPx, cachedSpec.totalHeightPx)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { LightspeedTelemetryHudOverlay.syncHandleWindowsToVisor(context) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        LightspeedTelemetryHudRenderer.drawHud(
            canvas = canvas,
            context = context,
            styleKey = cachedStyleKey,
            items = metrics,
            spec = cachedSpec,
            pressState = pressState,
            thruster = ThrusterRenderState(
                morph = morphProgress,
                leftThrust = leftThrust,
                rightThrust = rightThrust,
                verticalGimbal = verticalGimbal,
                flamePhase = flamePhase,
                hideIdleHandles = cachedHideHandles
            ),
            d = density
        )
    }
}

/**
 * Compact edge-grip touch window (`leftHandleView` / `rightHandleView`) for dragging the Telemetry HUD
 * while keeping the central telemetry readout window 100% pass-through.
 */
@SuppressLint("ViewConstructor")
internal class TelemetryHandleTouchView(
    context: Context,
    private val isLeft: Boolean
) : View(context) {

    private val density = resources.displayMetrics.density
    private val prefs = context.defaultPrefs()
    private var downRawX = 0f
    private var downRawY = 0f
    private var prevRawX = 0f
    private var prevRawY = 0f
    private var prevUptimeMs = 0L
    private var initialCoreX = 0
    private var initialCoreY = 0
    private var isDragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val vView = LightspeedTelemetryHudOverlay.visorView ?: return false
        val service = LightspeedAccessibilityService.instance ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                LightspeedTelemetryHudOverlay.activeDragIsLeft = isLeft
                downRawX = event.rawX
                downRawY = event.rawY
                prevRawX = event.rawX
                prevRawY = event.rawY
                prevUptimeMs = SystemClock.uptimeMillis()
                initialCoreX = LightspeedTelemetryHudOverlay.coreX
                initialCoreY = LightspeedTelemetryHudOverlay.coreY
                isDragging = false
                LightspeedHapticEngine.tick(context)
                vView.onHandleEngage(isLeft)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val nowMs = SystemClock.uptimeMillis()
                val dtSec = ((nowMs - prevUptimeMs).coerceIn(4L, 80L)) / 1000f
                val stepDx = event.rawX - prevRawX
                val stepDy = event.rawY - prevRawY
                prevRawX = event.rawX
                prevRawY = event.rawY
                prevUptimeMs = nowMs

                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                if (!isDragging && hypot(totalDx.toDouble(), totalDy.toDouble()) > (3f * density)) {
                    isDragging = true
                }
                if (isDragging) {
                    val (screenW, screenH) = LightspeedTelemetryHudOverlay.resolveDisplayBoundsPx(service)
                    val spec = vView.currentSpec()
                    val maxX = (screenW - spec.coreWidthPx).coerceAtLeast(0)
                    val maxY = (screenH - spec.coreHeightPx).coerceAtLeast(0)
                    LightspeedTelemetryHudOverlay.coreX = (initialCoreX + totalDx.roundToInt()).coerceIn(0, maxX)
                    LightspeedTelemetryHudOverlay.coreY = (initialCoreY + totalDy.roundToInt()).coerceIn(0, maxY)
                    LightspeedTelemetryHudOverlay.syncHandleWindowsToVisor(service)
                }
                vView.onHandleMotion(
                    vxDpS = (stepDx / density) / dtSec,
                    vyDpS = (stepDy / density) / dtSec
                )
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                LightspeedTelemetryHudOverlay.activeDragIsLeft = null
                vView.onHandleRelease()
                if (isDragging) {
                    val (posXKey, posYKey) = LightspeedTelemetryHudOverlay.posKeysForOrientation(
                        LightspeedTelemetryHudOverlay.isLandscape(context)
                    )
                    prefs.edit()
                        .putInt(posXKey, LightspeedTelemetryHudOverlay.coreX)
                        .putInt(posYKey, LightspeedTelemetryHudOverlay.coreY)
                        .apply()
                    isDragging = false
                }
                LightspeedTelemetryHudOverlay.syncHandleWindowsToVisor(service)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
