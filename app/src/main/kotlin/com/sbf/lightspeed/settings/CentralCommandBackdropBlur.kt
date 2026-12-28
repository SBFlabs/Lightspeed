package com.sbf.lightspeed.settings

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.FlightLog
import com.sbf.lightspeed.system.logSwallowed
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * CompositionLocal providing a live lambda for the card's vertical drag offset [dragOffsetY.value].
 * Read directly inside [Modifier.drawWithContent] to achieve synchronous 120Hz frame-0 drag alignment
 * with zero recomposition and zero layout lag.
 */
val LocalDeckCardDragOffsetY = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * Fallback backdrop blur engine for devices whose OEM firmware disables SurfaceFlinger
 * cross-window blur (`ro.surface_flinger.supports_background_blur` unset, such as Transsion XOS).
 *
 * When `windowManager.isCrossWindowBlurEnabled` is false on Android 12+ (API 31+), captures a
 * single native display snapshot via [LightspeedAccessibilityService.takeScreenshot] through
 * [CentralCommandCaptureMaskHelper] (hide -> wait 1–2 frames -> capture -> restore) so Lightspeed
 * never captures itself.
 */
object CentralCommandBackdropBlur {
    private const val TAG = "CentralCommandBackdropBlur"
    private const val CAPTURE_COOLDOWN_MS = 1200L
    private const val MIN_SCREENSHOT_INTERVAL_MS = 420L
    private const val CAPTURE_TIMEOUT_MS = 550L

    private val captureExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    var backdropBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    var backdropBlurBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    @Volatile
    var blurDownscaleRatio: Float = 1f
        private set

    @Volatile
    private var quarterBackdropBitmap: Bitmap? = null
    @Volatile
    private var cachedCanvasBlurBitmap: Bitmap? = null
    @Volatile
    private var cachedCanvasBlurRadiusBucket: Int = -1
    @Volatile
    private var hudQuarterBackdropBitmap: Bitmap? = null
    @Volatile
    private var hudCachedCanvasBlurBitmap: Bitmap? = null
    @Volatile
    private var hudCachedCanvasBlurRadiusBucket: Int = -1
    @Volatile
    var isHudCapturing: Boolean = false
        private set
    @Volatile
    private var lastHudCaptureTimeMs: Long = 0L
    @Volatile
    private var cachedDenseHudBlurBitmap: Bitmap? = null
    @Volatile
    var capturedDisplayWidthPx: Int = 0
        private set
    @Volatile
    var capturedDisplayHeightPx: Int = 0
        private set

    var isCapturing by mutableStateOf(false)
        private set

    @Volatile
    private var lastCaptureTimeMs: Long = 0L
    @Volatile
    private var lastScreenshotAttemptMs: Long = 0L
    @Volatile
    private var pendingRetryWindowManager: WindowManager? = null
    @Volatile
    private var pendingRetryHideHosts: Boolean = true
    @Volatile
    private var pendingRetryIgnoreZeroThemeBlur: Boolean = false
    @Volatile
    private var pendingRetryAfterCooldown: Boolean = false

    private val readyCallbacks = mutableListOf<() -> Unit>()

    private val retryRunnable = Runnable {
        if (!pendingRetryAfterCooldown) return@Runnable
        pendingRetryAfterCooldown = false
        val wm = pendingRetryWindowManager
        val hideHosts = pendingRetryHideHosts
        val ignoreZero = pendingRetryIgnoreZeroThemeBlur
        pendingRetryWindowManager = null
        prepareForCentralCommand(
            windowManager = wm,
            forceRecapture = true,
            settleDelayMs = 0L,
            hideActiveHosts = hideHosts,
            ignoreZeroThemeBlur = ignoreZero
        )
    }

    fun registerHostWindow(window: Window?) {
        CentralCommandCaptureMaskHelper.registerWindow(window)
    }

    fun unregisterHostWindow(window: Window?) {
        CentralCommandCaptureMaskHelper.unregisterWindow(window)
    }

    fun hasRegisteredHostWindows(): Boolean = CentralCommandCaptureMaskHelper.hasRegisteredWindows()

    fun registerHostOverlayView(view: View?) {
        CentralCommandCaptureMaskHelper.registerOverlayView(view)
    }

    fun unregisterHostOverlayView(view: View?) {
        CentralCommandCaptureMaskHelper.unregisterOverlayView(view)
    }

    private val timeoutRunnable = Runnable {
        isCapturing = false
        isHudCapturing = false
        CentralCommandCaptureMaskHelper.restoreAll(mainHandler)
        flushReadyCallbacks()
    }

    private fun flushReadyCallbacks() {
        val list = synchronized(readyCallbacks) {
            if (readyCallbacks.isEmpty()) emptyList()
            else readyCallbacks.toList().also { readyCallbacks.clear() }
        }
        list.forEach { it.invoke() }
    }

    private fun scheduleCooldownRetry(
        windowManager: WindowManager?,
        hideActiveHosts: Boolean,
        ignoreZeroThemeBlur: Boolean
    ) {
        pendingRetryWindowManager = windowManager
        pendingRetryHideHosts = hideActiveHosts
        pendingRetryIgnoreZeroThemeBlur = ignoreZeroThemeBlur
        pendingRetryAfterCooldown = true
        mainHandler.removeCallbacks(retryRunnable)
        val elapsed = android.os.SystemClock.uptimeMillis() - lastScreenshotAttemptMs
        val delayMs = (MIN_SCREENSHOT_INTERVAL_MS - elapsed).coerceIn(60L, MIN_SCREENSHOT_INTERVAL_MS)
        mainHandler.postDelayed(retryRunnable, delayMs)
    }

    /**
     * Proactively pre-captures the screen backdrop for Canvas Scrubber HUDs when a user's finger
     * first touches the Deflector edge or Status Bar Sensor strip (`ACTION_DOWN`), isolated from
     * Central Command's window `backdropBitmap` so Central Command's own blur never flickers.
     */
    fun prewarmForGesture(context: android.content.Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (backdropBitmap != null && quarterBackdropBitmap != null) return
        val wm = context.getSystemService(android.content.Context.WINDOW_SERVICE) as? WindowManager ?: return
        val mode = BackdropBlurModeManager.getMode(context)
        if (!BackdropBlurModeManager.shouldUseScreenshotBlur(wm, mode)) return
        if (DeckThemeManager.snapshotFlow.value.windowBlurRadiusPx <= 0) return
        val now = android.os.SystemClock.uptimeMillis()
        if (hudQuarterBackdropBitmap != null && (now - lastHudCaptureTimeMs) < CAPTURE_COOLDOWN_MS) return
        if (isHudCapturing || isCapturing) return
        prepareForHudOnly(wm)
    }

    /**
     * Captures a 1/4-res blurred software bitmap exclusively for Canvas Scrubber HUDs without
     * mutating [backdropBitmap] or [isCapturing] (preserving Central Command's active window blur).
     */
    fun prepareForHudOnly(
        windowManager: WindowManager?,
        forceScreenshot: Boolean = false,
        onReady: (() -> Unit)? = null
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            isHudCapturing = false
            onReady?.invoke()
            return
        }
        if (backdropBitmap != null && quarterBackdropBitmap != null) {
            isHudCapturing = false
            onReady?.invoke()
            return
        }
        val service = LightspeedAccessibilityService.instance
        val mode = if (service != null) BackdropBlurModeManager.getMode(service) else BackdropBlurModeManager.modeFlow.value
        val shouldScreenshot = forceScreenshot || BackdropBlurModeManager.shouldUseScreenshotBlur(windowManager, mode)
        if (!shouldScreenshot || service == null) {
            isHudCapturing = false
            onReady?.invoke()
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (hudQuarterBackdropBitmap != null && (now - lastHudCaptureTimeMs) < CAPTURE_COOLDOWN_MS) {
            isHudCapturing = false
            onReady?.invoke()
            return
        }
        if (onReady != null) {
            synchronized(readyCallbacks) { readyCallbacks.add(onReady) }
        }
        if (isHudCapturing) return

        isHudCapturing = true
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)

        try {
            lastScreenshotAttemptMs = android.os.SystemClock.uptimeMillis()
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                captureExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            hwBuffer.close()
                            if (hwBitmap != null) {
                                val fullW = hwBitmap.width
                                val fullH = hwBitmap.height
                                val qW = (fullW / 4).coerceAtLeast(1)
                                val qH = (fullH / 4).coerceAtLeast(1)
                                val swSmall = try {
                                    val scaledHw = Bitmap.createScaledBitmap(hwBitmap, qW, qH, true)
                                    val sw = scaledHw.copy(Bitmap.Config.ARGB_8888, false)
                                    if (scaledHw !== hwBitmap && scaledHw !== sw) scaledHw.recycle()
                                    sw
                                } catch (_: Exception) {
                                    try {
                                        val sw = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        val scaled = Bitmap.createScaledBitmap(sw, qW, qH, true)
                                        if (scaled !== sw) sw.recycle()
                                        scaled
                                    } catch (_: Exception) { null }
                                }
                                hwBitmap.recycle()
                                val defaultRadiusPx = DeckThemeManager.snapshotFlow.value.windowBlurRadiusPx.toFloat()
                                val preBucket = (defaultRadiusPx / 8f).roundToInt().coerceIn(1, 20)
                                val preBlurred = if (swSmall != null) {
                                    try {
                                        dualFastBoxBlur(swSmall, (preBucket * 2).coerceIn(2, 24), preBucket.coerceIn(2, 16))
                                    } catch (_: Exception) { null }
                                } else null
                                lastHudCaptureTimeMs = android.os.SystemClock.uptimeMillis()
                                mainHandler.post {
                                    mainHandler.removeCallbacks(timeoutRunnable)
                                    capturedDisplayWidthPx = fullW
                                    capturedDisplayHeightPx = fullH
                                    hudQuarterBackdropBitmap = swSmall
                                    hudCachedCanvasBlurBitmap = preBlurred
                                    hudCachedCanvasBlurRadiusBucket = if (preBlurred != null) preBucket else -1
                                    isHudCapturing = false
                                    flushReadyCallbacks()
                                }
                                return
                            }
                        } catch (e: Exception) {
                            logSwallowed(TAG, "prepareForHudOnly", e)
                        }
                        mainHandler.post {
                            mainHandler.removeCallbacks(timeoutRunnable)
                            isHudCapturing = false
                            flushReadyCallbacks()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        mainHandler.post {
                            mainHandler.removeCallbacks(timeoutRunnable)
                            isHudCapturing = false
                            flushReadyCallbacks()
                        }
                    }
                }
            )
        } catch (e: Exception) {
            logSwallowed(TAG, "prepareForHudOnly", e)
            mainHandler.removeCallbacks(timeoutRunnable)
            isHudCapturing = false
            flushReadyCallbacks()
        }
    }

    fun onHudHidden() {
        isHudCapturing = false
        hudQuarterBackdropBitmap = null
        hudCachedCanvasBlurBitmap = null
        hudCachedCanvasBlurRadiusBucket = -1
        lastHudCaptureTimeMs = 0L
    }

    /**
     * Checks if native cross-window blur is active and inspects the user's BackdropBlurMode;
     * initiates an Accessibility screenshot capture via [CentralCommandCaptureMaskHelper] if
     * screenshot blur is required.
     */
    fun prepareForCentralCommand(
        windowManager: WindowManager?,
        forceRecapture: Boolean = false,
        settleDelayMs: Long = 0L,
        hideActiveHosts: Boolean = true,
        ignoreZeroThemeBlur: Boolean = false,
        onReady: (() -> Unit)? = null
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            isCapturing = false
            onReady?.invoke()
            return
        }
        val service = LightspeedAccessibilityService.instance
        val mode = if (service != null) BackdropBlurModeManager.getMode(service) else BackdropBlurModeManager.modeFlow.value
        val activeSnapshot = DeckThemeManager.snapshotFlow.value
        val activeThemeBlur = activeSnapshot.windowBlurRadiusPx
        val isOpaquePanel = activeSnapshot.panelAlpha >= 0.99f
        val shouldScreenshot = BackdropBlurModeManager.shouldUseScreenshotBlur(windowManager, mode) &&
            (ignoreZeroThemeBlur || (activeThemeBlur > 0 && !isOpaquePanel))

        if (!shouldScreenshot) {
            pendingRetryAfterCooldown = false
            pendingRetryWindowManager = null
            mainHandler.removeCallbacks(retryRunnable)
            backdropBitmap = null
            backdropBlurBitmap = null
            blurDownscaleRatio = 1f
            quarterBackdropBitmap = null
            cachedCanvasBlurBitmap = null
            cachedCanvasBlurRadiusBucket = -1
            cachedDenseHudBlurBitmap = null
            isCapturing = false
            CentralCommandCaptureMaskHelper.restoreAll(mainHandler)
            onReady?.invoke()
            return
        }

        if (service == null) {
            isCapturing = false
            CentralCommandCaptureMaskHelper.restoreAll(mainHandler)
            onReady?.invoke()
            return
        }

        val now = android.os.SystemClock.uptimeMillis()
        if (!forceRecapture && backdropBitmap != null && (now - lastCaptureTimeMs) < CAPTURE_COOLDOWN_MS) {
            isCapturing = false
            onReady?.invoke()
            return
        }

        if (onReady != null) {
            synchronized(readyCallbacks) { readyCallbacks.add(onReady) }
        }
        if (isCapturing) {
            if (forceRecapture) {
                scheduleCooldownRetry(windowManager, hideActiveHosts, ignoreZeroThemeBlur)
            }
            return
        }

        val sinceLastAttempt = now - lastScreenshotAttemptMs
        if (forceRecapture && sinceLastAttempt < MIN_SCREENSHOT_INTERVAL_MS) {
            scheduleCooldownRetry(windowManager, hideActiveHosts, ignoreZeroThemeBlur)
            return
        }

        pendingRetryAfterCooldown = false
        mainHandler.removeCallbacks(retryRunnable)
        isCapturing = true
        val effectiveHideHosts = hideActiveHosts || CentralCommandCaptureMaskHelper.hasVisibleHostSurfaces()
        val expectedSettleBudgetMs = if (effectiveHideHosts) {
            maxOf(settleDelayMs.coerceAtLeast(0L), CentralCommandCaptureMaskHelper.MIN_SURFACE_FLINGER_SETTLE_MS) + 120L
        } else {
            settleDelayMs.coerceAtLeast(0L)
        }
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS + expectedSettleBudgetMs)

        CentralCommandCaptureMaskHelper.runMaskedCapture(
            mainHandler = mainHandler,
            hideActiveHosts = effectiveHideHosts,
            extraPreDelayMs = settleDelayMs.coerceAtLeast(0L),
            frameWaitCount = CentralCommandCaptureMaskHelper.DEFAULT_MASKED_VSYNC_FRAMES
        ) { restoreMask ->
            try {
                val currentService = LightspeedAccessibilityService.instance ?: run {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    isCapturing = false
                    restoreMask()
                    flushReadyCallbacks()
                    return@runMaskedCapture
                }
                lastScreenshotAttemptMs = android.os.SystemClock.uptimeMillis()
                currentService.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    captureExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            try {
                                val hwBuffer = screenshot.hardwareBuffer
                                val colorSpace = screenshot.colorSpace
                                val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                                hwBuffer.close()
                                if (hwBitmap != null) {
                                    val fullW = hwBitmap.width
                                    val fullH = hwBitmap.height
                                    val blurW = (fullW / 3).coerceAtLeast(1)
                                    val blurH = (fullH / 3).coerceAtLeast(1)
                                    val imgBlurScaled = try {
                                        val scaledForBlur = Bitmap.createScaledBitmap(hwBitmap, blurW, blurH, true)
                                        scaledForBlur.asImageBitmap() to (blurW.toFloat() / fullW.coerceAtLeast(1).toFloat())
                                    } catch (_: Exception) {
                                        null
                                    }
                                    val qW = (fullW / 4).coerceAtLeast(1)
                                    val qH = (fullH / 4).coerceAtLeast(1)
                                    val swSmall = try {
                                        val scaledHw = Bitmap.createScaledBitmap(hwBitmap, qW, qH, true)
                                        val sw = scaledHw.copy(Bitmap.Config.ARGB_8888, false)
                                        if (scaledHw !== hwBitmap && scaledHw !== sw) scaledHw.recycle()
                                        sw
                                    } catch (_: Exception) {
                                        try {
                                            val sw = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                            val scaled = Bitmap.createScaledBitmap(sw, qW, qH, true)
                                            if (scaled !== sw) sw.recycle()
                                            scaled
                                        } catch (_: Exception) { null }
                                    }
                                    val finalBlurImg = imgBlurScaled?.first ?: swSmall?.asImageBitmap()
                                    val finalBlurScale = imgBlurScaled?.second
                                        ?: if (swSmall != null) qW.toFloat() / fullW.coerceAtLeast(1).toFloat() else 1f
                                    if (finalBlurImg != null) {
                                        hwBitmap.recycle()
                                    }
                                    val imgBitmap = finalBlurImg ?: hwBitmap.asImageBitmap()
                                    val defaultRadiusPx = DeckThemeManager.snapshotFlow.value.windowBlurRadiusPx.toFloat()
                                    val preBucket = (defaultRadiusPx / 8f).roundToInt().coerceIn(1, 20)
                                    val preBlurred = if (swSmall != null) {
                                        try {
                                            dualFastBoxBlur(swSmall, (preBucket * 2).coerceIn(2, 24), preBucket.coerceIn(2, 16))
                                        } catch (_: Exception) { null }
                                    } else null
                                    lastCaptureTimeMs = android.os.SystemClock.uptimeMillis()
                                    mainHandler.post {
                                        mainHandler.removeCallbacks(timeoutRunnable)
                                        capturedDisplayWidthPx = fullW
                                        capturedDisplayHeightPx = fullH
                                        quarterBackdropBitmap = swSmall
                                        cachedCanvasBlurBitmap = preBlurred
                                        cachedCanvasBlurRadiusBucket = if (preBlurred != null) preBucket else -1
                                        cachedDenseHudBlurBitmap = null
                                        backdropBlurBitmap = finalBlurImg
                                        blurDownscaleRatio = finalBlurScale
                                        backdropBitmap = imgBitmap
                                        isCapturing = false
                                        restoreMask()
                                        flushReadyCallbacks()
                                    }
                                    FlightLog.log(
                                        "central_command",
                                        true,
                                        "OEM cross-window blur fallback active: 3x pre-downscaled buffer (${blurW}x${blurH} from ${fullW}x${fullH})"
                                    )
                                    return
                                }
                            } catch (e: Exception) {
                                logSwallowed(TAG, "onSuccess", e)
                            }
                            mainHandler.post {
                                mainHandler.removeCallbacks(timeoutRunnable)
                                isCapturing = false
                                restoreMask()
                                flushReadyCallbacks()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            mainHandler.post {
                                mainHandler.removeCallbacks(timeoutRunnable)
                                isCapturing = false
                                restoreMask()
                                flushReadyCallbacks()
                                if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                    scheduleCooldownRetry(windowManager, effectiveHideHosts, ignoreZeroThemeBlur)
                                }
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                logSwallowed(TAG, "takeScreenshot", e)
                mainHandler.removeCallbacks(timeoutRunnable)
                isCapturing = false
                restoreMask()
                flushReadyCallbacks()
            }
        }
    }

    /**
     * Clears any cached backdrop bitmap immediately.
     */
    fun clearBitmap() {
        pendingRetryAfterCooldown = false
        pendingRetryWindowManager = null
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(timeoutRunnable)
        backdropBitmap = null
        backdropBlurBitmap = null
        blurDownscaleRatio = 1f
        quarterBackdropBitmap = null
        cachedCanvasBlurBitmap = null
        cachedCanvasBlurRadiusBucket = -1
        cachedDenseHudBlurBitmap = null
        lastCaptureTimeMs = 0L
        CentralCommandCaptureMaskHelper.restoreAll(mainHandler)
        flushReadyCallbacks()
    }

    /**
     * Releases the cached snapshot when Central Command closes so the next launch
     * captures the newly visible foreground app or wallpaper.
     */
    fun onWindowHidden(isChangingConfigurations: Boolean) {
        if (!isChangingConfigurations) {
            pendingRetryAfterCooldown = false
            pendingRetryWindowManager = null
            mainHandler.removeCallbacks(retryRunnable)
            mainHandler.removeCallbacks(timeoutRunnable)
            isCapturing = false
            backdropBitmap = null
            backdropBlurBitmap = null
            blurDownscaleRatio = 1f
            quarterBackdropBitmap = null
            cachedCanvasBlurBitmap = null
            cachedCanvasBlurRadiusBucket = -1
            cachedDenseHudBlurBitmap = null
            lastCaptureTimeMs = 0L
            CentralCommandCaptureMaskHelper.restoreAll(mainHandler)
            flushReadyCallbacks()
        }
    }

    /**
     * Returns an ultra-dense (~1/10th screen resolution, dual-pass blurred) ambient color cloud
     * [Bitmap] for Deflector Scrubber HUDs (Option A: frosted control center style).
     * Dissolves sharp video details into pure ambient color clouds so blending at ~45% opacity
     * lets live video motion underneath breathe through without looking frozen in time.
     */
    fun getDenseHudBackdropBitmap(): Bitmap? {
        cachedDenseHudBlurBitmap?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        val src = quarterBackdropBitmap ?: return null
        return try {
            val tinyW = (src.width * 2 / 5).coerceAtLeast(16)
            val tinyH = (src.height * 2 / 5).coerceAtLeast(16)
            val tiny = Bitmap.createScaledBitmap(src, tinyW, tinyH, true)
            val pass2 = dualFastBoxBlur(tiny, 12, 10)
            if (tiny !== src && tiny !== pass2) tiny.recycle()
            cachedDenseHudBlurBitmap = pass2
            pass2
        } catch (_: Exception) {
            null
        }
    }

    fun hasHudBackdrop(): Boolean = hudQuarterBackdropBitmap != null || quarterBackdropBitmap != null

    /**
     * Returns a cached 1/4-resolution blurred software [Bitmap] for Canvas-based Scrubber HUDs.
     * Uses fast separable box blur on the already-downscaled snapshot for 120Hz zero-allocation draw.
     */
    fun getBlurredCanvasBitmap(radiusPx: Float): Bitmap? {
        val bucket = (radiusPx / 8f).roundToInt().coerceIn(1, 20)
        val hudSrc = hudQuarterBackdropBitmap
        if (hudSrc != null && !hudSrc.isRecycled) {
            hudCachedCanvasBlurBitmap?.let { cached ->
                if (!cached.isRecycled && hudCachedCanvasBlurRadiusBucket == bucket) return cached
            }
            val blurred = dualFastBoxBlur(hudSrc, (bucket * 2).coerceIn(2, 24), bucket.coerceIn(2, 16))
            hudCachedCanvasBlurBitmap = blurred
            hudCachedCanvasBlurRadiusBucket = bucket
            return blurred
        }
        val src = quarterBackdropBitmap ?: return null
        cachedCanvasBlurBitmap?.let { cached ->
            if (!cached.isRecycled && cachedCanvasBlurRadiusBucket == bucket) return cached
        }
        val blurred = dualFastBoxBlur(src, (bucket * 2).coerceIn(2, 24), bucket.coerceIn(2, 16))
        cachedCanvasBlurBitmap = blurred
        cachedCanvasBlurRadiusBucket = bucket
        return blurred
    }

    private fun dualFastBoxBlur(src: Bitmap, radius1: Int, radius2: Int): Bitmap {
        val w = src.width
        val h = src.height
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val pix = IntArray(w * h)
        out.getPixels(pix, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        boxBlurPass(pix, tmp, w, h, radius1)
        boxBlurPass(pix, tmp, w, h, radius2)
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxBlurPass(pix: IntArray, tmp: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        // Horizontal pass
        for (y in 0 until h) {
            var rSum = 0; var gSum = 0; var bSum = 0
            val rowOff = y * w
            for (k in -radius..radius) {
                val c = pix[rowOff + k.coerceIn(0, w - 1)]
                rSum += (c shr 16) and 0xff
                gSum += (c shr 8) and 0xff
                bSum += c and 0xff
            }
            for (x in 0 until w) {
                tmp[rowOff + x] = (0xff shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addIdx = (x + radius + 1).coerceAtMost(w - 1)
                val subIdx = (x - radius).coerceAtLeast(0)
                val cAdd = pix[rowOff + addIdx]
                val cSub = pix[rowOff + subIdx]
                rSum += ((cAdd shr 16) and 0xff) - ((cSub shr 16) and 0xff)
                gSum += ((cAdd shr 8) and 0xff) - ((cSub shr 8) and 0xff)
                bSum += (cAdd and 0xff) - (cSub and 0xff)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0; var gSum = 0; var bSum = 0
            for (k in -radius..radius) {
                val c = tmp[k.coerceIn(0, h - 1) * w + x]
                rSum += (c shr 16) and 0xff
                gSum += (c shr 8) and 0xff
                bSum += c and 0xff
            }
            for (y in 0 until h) {
                pix[y * w + x] = (0xff shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addIdx = (y + radius + 1).coerceAtMost(h - 1)
                val subIdx = (y - radius).coerceAtLeast(0)
                val cAdd = tmp[addIdx * w + x]
                val cSub = tmp[subIdx * w + x]
                rSum += ((cAdd shr 16) and 0xff) - ((cSub shr 16) and 0xff)
                gSum += ((cAdd shr 8) and 0xff) - ((cSub shr 8) and 0xff)
                bSum += (cAdd and 0xff) - (cSub and 0xff)
            }
        }
    }

    /**
     * Synchronizes cross-window blur state for standalone floating host activities
     * (Watchdog, Perimeter, Battery Exemption) while keeping the host Activity window itself
     * transparent and free of full-screen `FLAG_BLUR_BEHIND` / double-dimming so the child
     * `DeckWindowDialog` owns the sole bounded floating window and bounded native blur.
     */
    fun applyStandaloneActivityBlur(activity: android.app.Activity) {
        val window = activity.window ?: return
        val wm = activity.windowManager ?: return
        val blurMode = BackdropBlurModeManager.getMode(activity)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(wm)
            CentralCommandActivity.updateCrossWindowBlurState(nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT)
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = window.attributes
            if (lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                window.attributes = lp
            }
            BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(window, 0)
        } else {
            CentralCommandActivity.updateCrossWindowBlurState(false)
        }
        BackdropBlurModeManager.applyWindowDimAmount(window, 0f)
    }
}
