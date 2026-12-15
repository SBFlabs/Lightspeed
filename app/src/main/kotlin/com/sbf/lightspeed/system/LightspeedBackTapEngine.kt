package com.sbf.lightspeed.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.sbf.lightspeed.LightspeedAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.sbf.lightspeed.BuildConfig

/**
 * Pure-Kotlin signal-gating and scope policy for [LightspeedBackTapEngine].
 * Kept outside [LightspeedBackTapEngine] so JVM unit tests do not initialize Android's Looper.
 */
internal object BackTapPolicy {
    const val MIN_TAP_SPACING_MS = 90L // shortest valid gap between two taps of one sequence
    const val TOUCH_KEY_SUPPRESS_WINDOW_MS = 150L
    const val DOUBLE_TAP_MAX_WINDOW_MS = 450L
    const val TRIPLE_TAP_MAX_WINDOW_MS = 700L
    const val TAP_DISAMBIGUATION_DELAY_MS = 250L

    fun shouldMonitorForScope(
        scope: String,
        isScreenOn: Boolean,
        isBatteryLowOrPowerSave: Boolean
    ): Boolean = when (scope) {
        "screen_on" -> isScreenOn
        "screen_off" -> !isScreenOn && !isBatteryLowOrPowerSave
        "always" -> isScreenOn || !isBatteryLowOrPowerSave
        else -> isScreenOn
    }
}

/**
 * Back Tap (Hull Tap) Engine for Lightspeed.
 *
 * Utilizes Sensor.TYPE_LINEAR_ACCELERATION (with Z-axis dominance + quiet-valley pulse-shape gating),
 * optional screen-on gyroscope rotation rejection, and brief touch/key suppression to detect crisp
 * Double Tap (90-450ms) and Triple Tap (<= 700ms) impulses while minimizing false triggers.
 */
object LightspeedBackTapEngine : SensorEventListener {
    private const val TAG = "LightspeedBackTap"
    const val DEFAULT_THRESHOLD = 5.5f // effective peak (m/s^2) on the high-passed Z signal when quiet
    const val MIN_THRESHOLD = 3.0f
    const val MAX_THRESHOLD = 18.0f
    const val CALIBRATION_TAPS = 5
    private const val CALIBRATION_CAPTURE_THRESHOLD = 2.0f
    private const val TOUCH_KEY_SUPPRESS_WINDOW_MS = BackTapPolicy.TOUCH_KEY_SUPPRESS_WINDOW_MS
    private const val DOUBLE_TAP_MAX_WINDOW_MS = BackTapPolicy.DOUBLE_TAP_MAX_WINDOW_MS
    private const val TRIPLE_TAP_MAX_WINDOW_MS = BackTapPolicy.TRIPLE_TAP_MAX_WINDOW_MS
    private const val TAP_DISAMBIGUATION_DELAY_MS = BackTapPolicy.TAP_DISAMBIGUATION_DELAY_MS

    private var engineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var linearAccelSensor: Sensor? = null
    private var rawAccelSensor: Sensor? = null
    private var gyroSensor: Sensor? = null
    private var powerManager: PowerManager? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // Dedicated background HandlerThread for sensor event processing
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isSensorRegistered = false
    private var isRawAccelRegistered = false
    private var isGyroRegistered = false
    private var isLiveSamplingActive = false
    @Volatile private var isTraceRecording = false
    private var isScreenOn = true
    private var isBatteryLowOrPowerSave = false
    private var currentBatteryLevel = 100

    private var touchMonitorView: View? = null
    private var touchMonitorWm: WindowManager? = null

    /**
     * Read-only property returning whether the device supports TYPE_LINEAR_ACCELERATION sensor.
     */
    val isSupported: Boolean
        get() {
            if (linearAccelSensor != null) return true
            val ctx = appContext ?: return false
            val sm = sensorManager ?: (ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
            return sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null
        }

    private fun ensureSensorsInitialized(context: Context) {
        val ctx = appContext ?: context.applicationContext.also { appContext = it }
        val sm = sensorManager ?: (ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.also { sensorManager = it }
        if (sm != null) {
            if (linearAccelSensor == null) {
                linearAccelSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            }
            if (rawAccelSensor == null) {
                rawAccelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                    ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER_UNCALIBRATED)
            }
            if (gyroSensor == null) {
                gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            }
        }
    }

    fun isSupported(context: Context): Boolean {
        ensureSensorsInitialized(context)
        return isSupported
    }

    private val tapTimestamps = mutableListOf<Long>()
    private var pendingDoubleTapJob: Job? = null
    private val detector = BackTapDetector().apply {
        onAttempt = { attempt -> if (BuildConfig.DEBUG) BackTapDiagnostics.record(attempt) }
    }
    private var sampleCount = 0
    private var sampleWindowStartMs = 0L
    @Volatile var measuredSampleRateHz = 0f
        private set

    // Calibration: capture CALIBRATION_TAPS taps, then set the threshold to 60% of their median peak.
    private val calibrationPeaks = mutableListOf<Float>()
    @Volatile private var isCalibrating = false
    /** (tapsCaptured, resultThresholdOrNull) -- invoked on the sensor thread. */
    var onCalibrationUpdate: ((Int, Float?) -> Unit)? = null

    fun startCalibration() {
        synchronized(calibrationPeaks) { calibrationPeaks.clear() }
        isCalibrating = true
        onCalibrationUpdate?.invoke(0, null)
    }

    fun cancelCalibration() {
        isCalibrating = false
        synchronized(calibrationPeaks) { calibrationPeaks.clear() }
    }

    fun startTraceRecording(label: String) {
        if (!BuildConfig.DEBUG) return
        appContext?.let { ensureSensorsInitialized(it) }
        val accelDesc = rawAccelSensor?.let { "${it.name} minDelayUs=${it.minDelay} maxRange=${it.maximumRange}" }
            ?: if (linearAccelSensor != null) "none (fallback=linear_accel)" else "none"
        val gyroDesc = gyroSensor?.let { "${it.name} minDelayUs=${it.minDelay}" } ?: "none"
        val linDesc = linearAccelSensor?.let { "${it.name} minDelayUs=${it.minDelay}" } ?: "none"
        val metadata = listOf(
            "device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT}",
            "rawAccel=$accelDesc",
            "gyro=$gyroDesc",
            "linearAccel=$linDesc"
        )
        BackTapTraceRecorder.start(label, metadata)
        isTraceRecording = true
        evaluateMonitoringState()
    }

    fun stopTraceRecording() {
        if (!isTraceRecording && !BackTapTraceRecorder.isRecording) return
        BackTapTraceRecorder.stop()
        isTraceRecording = false
        evaluateMonitoringState()
    }

    fun diagnosticsText(): String {
        val ctx = appContext
        val thr = ctx?.let { getThreshold(it) } ?: cachedThreshold
        return BackTapDiagnostics.asText(thr, measuredSampleRateHz)
    }
    @Volatile private var touchKeySuppressedUntilMs = 0L
    @Volatile private var isScreenReceiverRegistered = false
    @Volatile private var isBatteryReceiverRegistered = false
    @Volatile private var cachedThreshold = DEFAULT_THRESHOLD

    // Live Impulse stream for UI calibration meter
    var onLiveImpulseListener: ((currentZ: Float, threshold: Float, crossed: Boolean) -> Unit)? = null

    private val screenPowerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (context == null || intent == null) return
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenOn = true
                    evaluateMonitoringState()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOn = false
                    evaluateMonitoringState()
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    checkFailsafeStatus()
                }
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            updateBatteryLevelFromIntent(intent)
            checkFailsafeStatus()
        }
    }

    private fun updateBatteryLevelFromIntent(intent: Intent?) {
        if (intent == null) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            currentBatteryLevel = (level * 100) / scale
        }
    }

    fun noteTouchOrKeyActivity(windowMs: Long = TOUCH_KEY_SUPPRESS_WINDOW_MS) {
        if (BuildConfig.DEBUG && BackTapTraceRecorder.isRecording) {
            BackTapTraceRecorder.recordTouch(SystemClock.elapsedRealtimeNanos())
        }
        val target = SystemClock.uptimeMillis() + windowMs.coerceIn(50L, 400L)
        if (target > touchKeySuppressedUntilMs) {
            touchKeySuppressedUntilMs = target
        }
    }

    private fun syncReceiverRegistrations(needScreenReceiver: Boolean, needBatteryReceiver: Boolean) {
        val ctx = appContext ?: return
        if (needScreenReceiver && !isScreenReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            try {
                ContextCompat.registerReceiver(ctx, screenPowerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                isScreenReceiverRegistered = true
            } catch (e: Exception) {
                logSwallowed(TAG, "registerScreenReceiver", e)
            }
        } else if (!needScreenReceiver && isScreenReceiverRegistered) {
            try {
                ctx.unregisterReceiver(screenPowerReceiver)
            } catch (e: Exception) {
                logSwallowed(TAG, "unregisterScreenReceiver", e)
            }
            isScreenReceiverRegistered = false
        }

        if (needBatteryReceiver && !isBatteryReceiverRegistered) {
            try {
                val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                updateBatteryLevelFromIntent(sticky)
                ContextCompat.registerReceiver(
                    ctx,
                    batteryReceiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                isBatteryReceiverRegistered = true
            } catch (e: Exception) {
                logSwallowed(TAG, "registerBatteryReceiver", e)
            }
        } else if (!needBatteryReceiver && isBatteryReceiverRegistered) {
            try {
                ctx.unregisterReceiver(batteryReceiver)
            } catch (e: Exception) {
                logSwallowed(TAG, "unregisterBatteryReceiver", e)
            }
            isBatteryReceiverRegistered = false
        }
    }

    fun init(context: Context) {
        ensureSensorsInitialized(context)
        powerManager = appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager

        try {
            wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Lightspeed:BackTapWakeLock")
            wakeLock?.setReferenceCounted(false)
        } catch (e: Exception) { logSwallowed(TAG, "init:104", e) }

        appContext?.let { cachedThreshold = getThreshold(it) }
        isScreenOn = powerManager?.isInteractive ?: true
        checkFailsafeStatus()
        evaluateMonitoringState()
    }

    fun reloadPreferences() {
        appContext?.let { cachedThreshold = getThreshold(it) }
        checkFailsafeStatus()
        evaluateMonitoringState()
    }

    fun getThreshold(context: Context): Float {
        val prefs = context.defaultPrefs()
        val resolved = try {
            if (prefs.contains(LightspeedPreferences.KEY_BACK_TAP_THRESHOLD)) {
                try {
                    prefs.getFloat(LightspeedPreferences.KEY_BACK_TAP_THRESHOLD, DEFAULT_THRESHOLD)
                } catch (_: Exception) {
                    prefs.getInt(LightspeedPreferences.KEY_BACK_TAP_THRESHOLD, (DEFAULT_THRESHOLD * 10).toInt()) / 10f
                }
            } else {
                DEFAULT_THRESHOLD
            }
        } catch (_: Exception) {
            DEFAULT_THRESHOLD
        }
        cachedThreshold = resolved
        return resolved
    }

    fun startLiveSampling(context: Context) {
        ensureSensorsInitialized(context)
        isLiveSamplingActive = true
        evaluateMonitoringState()
    }

    fun stopLiveSampling() {
        isLiveSamplingActive = false
        onLiveImpulseListener = null
        evaluateMonitoringState()
    }

    private fun checkFailsafeStatus() {
        val ctx = appContext ?: return
        val pm = powerManager ?: (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)
        val isPowerSave = pm?.isPowerSaveMode == true
        val isLowBattery = currentBatteryLevel <= 20

        val oldState = isBatteryLowOrPowerSave
        isBatteryLowOrPowerSave = isPowerSave || isLowBattery

        if (oldState != isBatteryLowOrPowerSave) {
            evaluateMonitoringState()
        }
    }

    private fun evaluateMonitoringState() {
        if (isLiveSamplingActive || isTraceRecording) {
            syncReceiverRegistrations(needScreenReceiver = true, needBatteryReceiver = false)
            startMonitoring(allowWakeLock = false)
            return
        }

        val ctx = appContext ?: return
        val prefs = ctx.defaultPrefs()
        val isEnabled = prefs.getBoolean(LightspeedPreferences.KEY_BACK_TAP_ENABLED, false)
        val scope = prefs.getString(LightspeedPreferences.KEY_BACK_TAP_SCOPE, "screen_on") ?: "screen_on"

        val scopeRequiresWakeLock = scope == "screen_off" || scope == "always"
        syncReceiverRegistrations(
            needScreenReceiver = isEnabled,
            needBatteryReceiver = isEnabled && scopeRequiresWakeLock
        )
        if (!isEnabled || !scopeRequiresWakeLock) {
            releaseWakeLock()
        }

        if (!isEnabled || linearAccelSensor == null) {
            stopMonitoring()
            return
        }

        val shouldMonitor = BackTapPolicy.shouldMonitorForScope(scope, isScreenOn, isBatteryLowOrPowerSave)

        if (shouldMonitor) {
            // Only acquire wake lock for screen-off scopes, cap at 30 min (not 2 hours)
            startMonitoring(allowWakeLock = (!isScreenOn && scopeRequiresWakeLock && !isBatteryLowOrPowerSave))
        } else {
            stopMonitoring()
        }
    }

    private fun startMonitoring(allowWakeLock: Boolean) {
        val hasAnyAccel = linearAccelSensor != null || (isTraceRecording && rawAccelSensor != null)
        if (hasAnyAccel) {
            if (sensorThread == null) {
                sensorThread = HandlerThread("LightspeedBackTapThread").apply { start() }
                sensorHandler = Handler(sensorThread!!.looper)
            }
            if (linearAccelSensor != null && !isSensorRegistered) {
                val registered = sensorManager?.registerListener(
                    this,
                    linearAccelSensor,
                    SensorManager.SENSOR_DELAY_FASTEST,
                    0, // maxReportLatencyUs: no FIFO batching, deliver every sample immediately
                    sensorHandler
                ) == true
                isSensorRegistered = registered
                Log.d(TAG, "Back Tap accel registered on HandlerThread: $registered")
            }
            val shouldRegisterRawAccel = isTraceRecording && rawAccelSensor != null
            if (shouldRegisterRawAccel && !isRawAccelRegistered) {
                isRawAccelRegistered = sensorManager?.registerListener(
                    this,
                    rawAccelSensor,
                    SensorManager.SENSOR_DELAY_FASTEST,
                    0,
                    sensorHandler
                ) == true
            } else if (!shouldRegisterRawAccel && isRawAccelRegistered) {
                unregisterRawAccelOnly()
            }
            val shouldRegisterGyro = ((isScreenOn && !isLiveSamplingActive) || isTraceRecording) && gyroSensor != null
            if (shouldRegisterGyro && !isGyroRegistered) {
                val gyroRate = if (isTraceRecording) SensorManager.SENSOR_DELAY_FASTEST else SensorManager.SENSOR_DELAY_GAME
                isGyroRegistered = sensorManager?.registerListener(
                    this,
                    gyroSensor,
                    gyroRate,
                    0,
                    sensorHandler
                ) == true
            } else if (!shouldRegisterGyro && isGyroRegistered) {
                unregisterGyroOnly()
            }
        }

        updateOutsideTouchMonitor(active = (isSensorRegistered || isRawAccelRegistered) && isScreenOn && (!isLiveSamplingActive || isTraceRecording))

        if (allowWakeLock) {
            try {
                if (wakeLock?.isHeld != true) {
                    wakeLock?.acquire(30 * 60 * 1000L) // 30-minute safety cap (was 2 hours)
                    Log.d(TAG, "Acquired partial wakelock for screen-off back tap (30m cap)")
                }
            } catch (e: Exception) { logSwallowed(TAG, "startMonitoring:233", e) }
        } else {
            releaseWakeLock()
        }
    }

    private fun unregisterRawAccelOnly() {
        val accel = rawAccelSensor
        if (isRawAccelRegistered && accel != null) {
            try {
                sensorManager?.unregisterListener(this, accel)
            } catch (_: Exception) {}
        }
        isRawAccelRegistered = false
    }

    private fun unregisterGyroOnly() {
        val gyro = gyroSensor
        if (isGyroRegistered && gyro != null) {
            try {
                sensorManager?.unregisterListener(this, gyro)
            } catch (_: Exception) {}
        }
        isGyroRegistered = false
    }

    private fun updateOutsideTouchMonitor(active: Boolean) {
        val action = {
            if (active && (isSensorRegistered || isRawAccelRegistered) && isScreenOn && (!isLiveSamplingActive || isTraceRecording)) {
                if (touchMonitorView == null) {
                    val svc = LightspeedAccessibilityService.instance
                    val wm = svc?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    if (svc != null && wm != null) {
                        val view = object : View(svc) {
                            override fun onTouchEvent(event: MotionEvent?): Boolean {
                                if (event?.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                                    noteTouchOrKeyActivity(TOUCH_KEY_SUPPRESS_WINDOW_MS)
                                }
                                return false
                            }
                        }.apply {
                            isClickable = false
                            isFocusable = false
                        }
                        @Suppress("DEPRECATION")
                        val params = WindowManager.LayoutParams(
                            1,
                            1,
                            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                            PixelFormat.TRANSLUCENT
                        ).apply {
                            @Suppress("RtlHardcoded")
                            gravity = Gravity.TOP or Gravity.LEFT
                            x = 0
                            y = 0
                        }
                        try {
                            wm.addView(view, params)
                            touchMonitorView = view
                            touchMonitorWm = wm
                        } catch (_: Exception) {}
                    }
                }
            } else {
                val v = touchMonitorView
                if (v != null) {
                    try { touchMonitorWm?.removeView(v) } catch (_: Exception) {}
                    touchMonitorView = null
                    touchMonitorWm = null
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    private fun stopMonitoring() {
        updateOutsideTouchMonitor(active = false)
        if (isSensorRegistered || isRawAccelRegistered || isGyroRegistered) {
            try {
                sensorManager?.unregisterListener(this)
            } catch (e: Exception) { logSwallowed("LightspeedBackTapEngine", "stopMonitoring:264", e) }
            isSensorRegistered = false
            isRawAccelRegistered = false
            isGyroRegistered = false
            Log.d(TAG, "Back Tap sensor unregistered")
        }

        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null

        releaseWakeLock()
        resetState()
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Log.d(TAG, "Released partial wakelock")
            }
        } catch (e: Exception) { logSwallowed(TAG, "releaseWakeLock:262", e) }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER ||
            event.sensor.type == Sensor.TYPE_ACCELEROMETER_UNCALIBRATED
        ) {
            if (BuildConfig.DEBUG && BackTapTraceRecorder.isRecording) {
                val ok = BackTapTraceRecorder.recordAccel(
                    event.timestamp,
                    event.values.getOrNull(0) ?: 0f,
                    event.values.getOrNull(1) ?: 0f,
                    event.values.getOrNull(2) ?: 0f
                )
                if (!ok && isTraceRecording) {
                    mainHandler.post { stopTraceRecording() }
                }
            }
            return
        }

        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            val wx = event.values.getOrNull(0) ?: 0f
            val wy = event.values.getOrNull(1) ?: 0f
            val wz = event.values.getOrNull(2) ?: 0f
            if (BuildConfig.DEBUG && BackTapTraceRecorder.isRecording) {
                val ok = BackTapTraceRecorder.recordGyro(event.timestamp, wx, wy, wz)
                if (!ok && isTraceRecording) {
                    mainHandler.post { stopTraceRecording() }
                }
            }
            val shouldAbort = detector.onGyroSample(wx, wy, wz, SystemClock.uptimeMillis())
            if (shouldAbort) {
                resetState(clearValley = false)
            }
            return
        }

        if (event.sensor.type != Sensor.TYPE_LINEAR_ACCELERATION) return

        val lx = event.values.getOrNull(0) ?: 0f
        val ly = event.values.getOrNull(1) ?: 0f
        val lz = event.values.getOrNull(2) ?: 0f
        if (BuildConfig.DEBUG && BackTapTraceRecorder.isRecording && !isRawAccelRegistered) {
            val ok = BackTapTraceRecorder.recordAccel(event.timestamp, lx, ly, lz)
            if (!ok && isTraceRecording) {
                mainHandler.post { stopTraceRecording() }
            }
        }

        val now = SystemClock.uptimeMillis()
        updateSampleRate(now)

        val calibrating = isCalibrating
        val userThreshold = cachedThreshold
        val peak = detector.onAccelSample(
            x = lx,
            y = ly,
            z = lz,
            nowMs = now,
            userThreshold = userThreshold,
            touchSuppressedUntilMs = touchKeySuppressedUntilMs,
            thresholdOverride = if (calibrating) CALIBRATION_CAPTURE_THRESHOLD else null
        )
        val eff = if (calibrating) CALIBRATION_CAPTURE_THRESHOLD else detector.effectiveThreshold(userThreshold)
        val hpZ = detector.lastHpZ
        onLiveImpulseListener?.invoke(hpZ, eff, peak != null || hpZ >= eff)

        if (peak == null) return
        if (calibrating) {
            handleCalibrationPeak(peak)
            return
        }
        if (isLiveSamplingActive) return
        handleTapDetected(now)
    }

    private fun updateSampleRate(now: Long) {
        if (sampleWindowStartMs == 0L) sampleWindowStartMs = now
        sampleCount++
        val elapsed = now - sampleWindowStartMs
        if (elapsed >= 2000L) {
            measuredSampleRateHz = sampleCount * 1000f / elapsed
            sampleCount = 0
            sampleWindowStartMs = now
        }
    }

    private fun handleCalibrationPeak(peak: Float) {
        val captured: Int
        val result: Float?
        synchronized(calibrationPeaks) {
            calibrationPeaks.add(peak)
            captured = calibrationPeaks.size
            result = if (captured >= CALIBRATION_TAPS) BackTapCalibration.thresholdFromPeaks(calibrationPeaks.toList()) else null
            if (result != null) calibrationPeaks.clear()
        }
        if (result != null) {
            isCalibrating = false
            appContext?.defaultPrefs()?.edit()?.putFloat(LightspeedPreferences.KEY_BACK_TAP_THRESHOLD, result)?.apply()
            cachedThreshold = result
            detector.reset()
        }
        onCalibrationUpdate?.invoke(captured, result)
    }

    private fun handleTapDetected(now: Long) {
        val ctx = appContext ?: return
        val prefs = ctx.defaultPrefs()
        val doubleAction = prefs.getString(LightspeedPreferences.KEY_BACK_TAP_DOUBLE, null)?.takeIf { it.isNotBlank() && it != "none" }
        val tripleAction = prefs.getString(LightspeedPreferences.KEY_BACK_TAP_TRIPLE, null)?.takeIf { it.isNotBlank() && it != "none" }

        if (doubleAction == null && tripleAction == null) return

        synchronized(tapTimestamps) {
            // Prune timestamps older than window
            tapTimestamps.removeAll { now - it > TRIPLE_TAP_MAX_WINDOW_MS }
            tapTimestamps.add(now)

            when (tapTimestamps.size) {
                1 -> {
                    // First tap in sequence: wait for subsequent taps
                }
                2 -> {
                    val dt = tapTimestamps[1] - tapTimestamps[0]
                    if (dt in BackTapPolicy.MIN_TAP_SPACING_MS..DOUBLE_TAP_MAX_WINDOW_MS) {
                        if (tripleAction != null) {
                            // Delay double tap execution briefly to check if a 3rd tap arrives
                            pendingDoubleTapJob?.cancel()
                            pendingDoubleTapJob = engineScope.launch {
                                delay(TAP_DISAMBIGUATION_DELAY_MS)
                                if (doubleAction != null) {
                                    executeTapAction(doubleAction, isTriple = false)
                                }
                                resetState()
                            }
                        } else if (doubleAction != null) {
                            executeTapAction(doubleAction, isTriple = false)
                            resetState()
                        }
                    } else {
                        // Tap spacing outside valid window -> treat this as first tap of new sequence
                        tapTimestamps.clear()
                        tapTimestamps.add(now)
                    }
                }
                3 -> {
                    val dtTotal = tapTimestamps[2] - tapTimestamps[0]
                    val dtLast = tapTimestamps[2] - tapTimestamps[1]
                    if (dtTotal <= TRIPLE_TAP_MAX_WINDOW_MS && dtLast in BackTapPolicy.MIN_TAP_SPACING_MS..DOUBLE_TAP_MAX_WINDOW_MS) {
                        pendingDoubleTapJob?.cancel()
                        pendingDoubleTapJob = null
                        if (tripleAction != null) {
                            executeTapAction(tripleAction, isTriple = true)
                        } else if (doubleAction != null) {
                            executeTapAction(doubleAction, isTriple = false)
                        }
                        resetState()
                    } else {
                        resetState()
                    }
                }
                else -> {
                    resetState()
                }
            }
        }
    }

    private fun executeTapAction(actionToken: String, isTriple: Boolean) {
        val ctx = appContext ?: return
        if (isTriple) {
            LightspeedHapticEngine.heavyClick(ctx)
        } else {
            LightspeedHapticEngine.click(ctx)
        }
        engineScope.launch(Dispatchers.Main) {
            ActionDispatcher.dispatch(actionToken, ctx)
        }
    }

    private fun resetState(clearValley: Boolean = true) {
        synchronized(tapTimestamps) {
            tapTimestamps.clear()
        }
        pendingDoubleTapJob?.cancel()
        pendingDoubleTapJob = null
        detector.reset()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    fun destroy() {
        stopTraceRecording()
        engineScope.cancel()
        engineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        stopMonitoring()
        syncReceiverRegistrations(needScreenReceiver = false, needBatteryReceiver = false)
        appContext = null
        sensorManager = null
        linearAccelSensor = null
        rawAccelSensor = null
        gyroSensor = null
        powerManager = null
        wakeLock = null
    }
}
