package com.sbf.lightspeed.system

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Surface
import android.content.pm.ActivityInfo
import android.hardware.SensorManager
import android.view.OrientationEventListener
import com.sbf.lightspeed.LightspeedAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Synthetic Gravity Engine Manager.
 *
 * Strict Resolution Hierarchy:
 * - Priority 1: Runtime Manual Gesture Override (Instant user veto; overrides all guards and app rules).
 * - Priority 2: Protected Context Guardrails (Keyguard, Launcher, and Phone/VoIP calls lock to portrait when no manual gesture override is active).
 * - Priority 3: Per-App Launch Baseline (Enforced on foreground switch; resets transient override on new app entry).
 * - Priority 4: Master Auto-Rotate baseline (Configurable default: Auto-Rotate Off [0° Locked] vs Auto-Rotate On [360° Gyro]).
 *
 * Transient Override Lifetime Boundaries:
 * - Yields/Clears: On app/task switch, screen turn-off / device lock (ACTION_SCREEN_OFF), or incoming/outgoing phone call.
 * - Preserved: During incoming heads-up notifications and when opening system overlays (Central Command, Notification Shade).
 */
object GravityScrubLogic {
    /**
     * Monotonically maps a normalized scrub fraction [0f, 1f] to one of the 4 gravity stops.
     */
    fun fractionToStop(fraction: Float): LightspeedOrientationManager.GravityScrubStop {
        val idx = kotlin.math.round(fraction.coerceIn(0f, 1f) * 3f).toInt().coerceIn(0, 3)
        return LightspeedOrientationManager.GravityScrubStop.entries[idx]
    }

    /**
     * Steps monotonically across the 4 gravity scrub stops, clamping at [0, 3].
     */
    fun stepIndex(currentIndex: Int, stepDelta: Int): Int {
        return (currentIndex + stepDelta).coerceIn(0, LightspeedOrientationManager.GravityScrubStop.entries.lastIndex)
    }

    /**
     * Pure preview step resolution: returns (nextIndex, shouldFireHaptic) without mutating system orientation.
     */
    fun resolvePreviewStep(currentIndex: Int, stepDelta: Int): Pair<Int, Boolean> {
        val clampedStart = currentIndex.coerceIn(0, LightspeedOrientationManager.GravityScrubStop.entries.lastIndex)
        val next = stepIndex(clampedStart, stepDelta)
        return next to (next != clampedStart)
    }

    /**
     * Returns true only when a valid pending stop should be committed on finger lift (never on cancel/abort).
     */
    fun shouldCommitOnLift(pendingStopIndex: Int, isCancel: Boolean): Boolean {
        return !isCancel && pendingStopIndex in 0..LightspeedOrientationManager.GravityScrubStop.entries.lastIndex
    }
}

object LightspeedOrientationManager {
    private const val TAG = "SyntheticGravityEngine"

    const val ACTION_AUTO_ROTATE_TOGGLE = "system:auto_rotate_toggle"
    const val ACTION_GRAVITY_RESET = "system:gravity_reset"
    const val ACTION_GRAVITY_TOGGLE_MASTER = "system:gravity_toggle_master"
    const val ACTION_GRAVITY_OVERRIDE_360 = "system:gravity_override_360"
    const val ACTION_GRAVITY_OVERRIDE_LANDSCAPE = "system:gravity_override_landscape"
    const val ACTION_GRAVITY_OVERRIDE_PORTRAIT = "system:gravity_override_portrait"
    const val ACTION_GRAVITY_OVERRIDE_SENSOR_PORTRAIT = "system:gravity_override_sensor_portrait"
    const val ACTION_SCRUB_GRAVITY = "system:scrub_gravity"

    // Backward-compatibility aliases
    const val ACTION_TOGGLE_ROTATION = "system:orientation_toggle"
    const val ACTION_FORCE_PORTRAIT = "system:orientation_portrait"
    const val ACTION_FORCE_SENSOR_360 = "system:orientation_sensor_360"
    const val ACTION_SENSOR_PORTRAIT = "system:orientation_sensor_portrait"

    enum class GravityScrubStop(val index: Int, val hudLabel: String) {
        AUTO_ROTATE_OFF(0, "AUTO-ROTATE OFF"),
        AUTO_ROTATE_ON(1, "AUTO-ROTATE ON"),
        SENSOR_PORTRAIT(2, "SENSOR PORTRAIT (0°/180°)"),
        GYRO_360(3, "360° GYRO SENSOR")
    }

    fun fractionToGravityScrubStop(fraction: Float): GravityScrubStop =
        GravityScrubLogic.fractionToStop(fraction)

    fun stepGravityScrubIndex(currentIndex: Int, stepDelta: Int): Int =
        GravityScrubLogic.stepIndex(currentIndex, stepDelta)

    private fun showGravityActionHud(
        context: Context,
        title: String,
        value: String,
        stepIndex: Int = -1,
        totalSteps: Int = 0,
        durationMs: Long = 1800L,
        actionToken: String? = null
    ): Boolean {
        val prefs = context.defaultPrefs()
        val style = LightspeedPreferences.resolveHudStyle(prefs, gestureActionKey = null, actionToken = actionToken ?: "system:gravity_override_360")
        val colorMode = LightspeedPreferences.resolveHudColorMode(prefs, actionToken = actionToken)
        return com.sbf.lightspeed.LightspeedStatusBarOverlay.showActionHud(
            title = title,
            value = value,
            stepIndex = stepIndex,
            totalSteps = totalSteps,
            durationMs = durationMs,
            style = style,
            colorMode = colorMode
        )
    }

    enum class GravityOverrideMode {
        FORCE_PORTRAIT,
        FORCE_LANDSCAPE,
        FORCE_360,
        FORCE_SENSOR_PORTRAIT
    }

    @Volatile
    var manualGestureOverride: GravityOverrideMode? = null
        private set

    @Volatile
    private var lastForegroundPackage: String? = null
    @Volatile
    private var lastEvaluatedPkg: String? = null
    @Volatile
    private var lastEvaluatedLocked: Boolean? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingDebounceRunnable: Runnable? = null

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var cascadeJob: Job? = null

    @Volatile
    private var manualNativeRotationActive = false

    @Volatile
    private var isSensorPortraitDriverActive = false
    private var sensorPortraitListener: OrientationEventListener? = null
    @Volatile
    private var currentSensorPortraitOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

    fun startActiveSensorPortraitDriver(context: Context) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive == false) {
            stopActiveSensorPortraitDriver()
            return
        }
        if (isSensorPortraitDriverActive) return
        isSensorPortraitDriverActive = true

        val appContext = context.applicationContext
        if (sensorPortraitListener == null) {
            sensorPortraitListener = object : OrientationEventListener(appContext, SensorManager.SENSOR_DELAY_UI) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN || !isSensorPortraitDriverActive) return

                    // Dynamic Gyro Inversion:
                    // Upright 0° cone: 315°..360° or 0°..45°
                    // Inverted 180° cone: 135°..225°
                    // Landscape angles (45°..135° and 225°..315°): ignored to strictly enforce portrait
                    val target = when {
                        orientation >= 315 || orientation <= 45 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        orientation in 135..225 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
                        else -> null
                    }

                    if (target != null && target != currentSensorPortraitOrientation) {
                        currentSensorPortraitOrientation = target
                        Log.i(TAG, "Active Sensor Portrait dynamic flip: $target (angle=$orientation°)")
                        val mode = LightspeedPreferences.getGravityEnforcementEngine(appContext)
                        if (mode != LightspeedPreferences.GRAVITY_ENGINE_WINDOW_ANCHOR) {
                            val sysRot = if (target == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) Surface.ROTATION_0 else Surface.ROTATION_180
                            LightspeedOrientationEngine.writeSystemSetting(appContext, Settings.System.USER_ROTATION, sysRot)
                        }
                        if (mode != LightspeedPreferences.GRAVITY_ENGINE_SYSTEM_SETTINGS) {
                            LightspeedAccessibilityService.instance?.updateForcedOrientation(target)
                        }
                    }
                }
            }
        }
        try {
            sensorPortraitListener?.enable()
            val mode = LightspeedPreferences.getGravityEnforcementEngine(appContext)
            if (mode != LightspeedPreferences.GRAVITY_ENGINE_WINDOW_ANCHOR) {
                val sysRot = if (currentSensorPortraitOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) Surface.ROTATION_0 else Surface.ROTATION_180
                LightspeedOrientationEngine.writeSystemSetting(appContext, Settings.System.USER_ROTATION, sysRot)
            }
            if (mode != LightspeedPreferences.GRAVITY_ENGINE_SYSTEM_SETTINGS) {
                LightspeedAccessibilityService.instance?.updateForcedOrientation(currentSensorPortraitOrientation)
            }
            Log.i(TAG, "Enabled Active Sensor Portrait Driver")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enable OrientationEventListener", e)
        }
    }

    fun stopActiveSensorPortraitDriver() {
        if (!isSensorPortraitDriverActive) return
        isSensorPortraitDriverActive = false
        try {
            sensorPortraitListener?.disable()
            Log.i(TAG, "Disabled Active Sensor Portrait Driver")
        } catch (e: Exception) { logSwallowed(TAG, "stopActiveSensorPortraitDriver:122", e) }
    }

    fun canWriteSettings(context: Context): Boolean = LightspeedOrientationEngine.canWriteSettings(context)

    fun resetGravity(context: Context) {
        Log.i(TAG, "Restoring Default Gravity baseline")
        manualGestureOverride = null
        manualNativeRotationActive = false
        LightspeedOrientationEngine.releaseForcedOrientation(context)
        val shown = showGravityActionHud(
            context = context,
            title = "GRAVITY RESTORED",
            value = "DEFAULT BASELINE",
            durationMs = 1800L,
            actionToken = ACTION_GRAVITY_RESET
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "Gravity Restored", android.widget.Toast.LENGTH_SHORT).show()
        }
        evaluateGravityCascade(context)
    }

    fun toggleNativeAutoRotate(context: Context) {
        if (!LightspeedOrientationEngine.hasPermission(context)) {
            LightspeedOrientationEngine.requestWriteSettingsPermission(context)
            return
        }

        val behavior = LightspeedPreferences.getActionBehavior(context, "system:auto_rotate_toggle", "toggle")
        if (behavior == "button") {
            LightspeedOrientationEngine.setMasterAutoRotateBaseline(context, true)
            manualGestureOverride = null
            LightspeedOrientationEngine.setAutoRotateEnabled(context, true)
            val shown = showGravityActionHud(
                context = context,
                title = "AUTO-ROTATE",
                value = "AUTO-ROTATE ON (FORCED)",
                stepIndex = GravityScrubStop.AUTO_ROTATE_ON.index,
                totalSteps = GravityScrubStop.entries.size,
                durationMs = 1800L,
                actionToken = ACTION_AUTO_ROTATE_TOGGLE
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "Auto-Rotate: AUTO-ROTATE ON (FORCED)", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        } else if (behavior == "button_off") {
            LightspeedOrientationEngine.setMasterAutoRotateBaseline(context, false)
            manualGestureOverride = null
            LightspeedOrientationEngine.setAutoRotateEnabled(context, false)
            val shown = showGravityActionHud(
                context = context,
                title = "AUTO-ROTATE",
                value = "AUTO-ROTATE OFF (FORCED)",
                stepIndex = GravityScrubStop.AUTO_ROTATE_OFF.index,
                totalSteps = GravityScrubStop.entries.size,
                durationMs = 1800L,
                actionToken = ACTION_AUTO_ROTATE_TOGGLE
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "Auto-Rotate: AUTO-ROTATE OFF (FORCED)", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }

        val currentBaseline = LightspeedOrientationEngine.getMasterAutoRotateBaseline(context)
        val newBaseline = !currentBaseline
        Log.i(TAG, "Toggling native auto-rotate baseline: $currentBaseline -> $newBaseline")
        LightspeedOrientationEngine.setMasterAutoRotateBaseline(context, newBaseline)

        // Clear transient manual override
        manualGestureOverride = null

        // Apply immediately to system (Pure Native Android Auto-Rotate)
        if (newBaseline) {
            LightspeedOrientationEngine.setAutoRotateEnabled(context, true)
        } else {
            LightspeedOrientationEngine.setAutoRotateEnabled(context, false)
        }

        // Avionics HUD feedback
        val label = if (newBaseline) "AUTO-ROTATE ON" else "AUTO-ROTATE OFF (LOCKED)"
        val shown = showGravityActionHud(
            context = context,
            title = "AUTO-ROTATE",
            value = label,
            stepIndex = if (newBaseline) GravityScrubStop.AUTO_ROTATE_ON.index else GravityScrubStop.AUTO_ROTATE_OFF.index,
            totalSteps = GravityScrubStop.entries.size,
            durationMs = 1800L,
            actionToken = ACTION_AUTO_ROTATE_TOGGLE
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "Auto-Rotate: $label", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun isActionOverrideAllowed(context: Context): Boolean {
        val prefs = context.defaultPrefs()
        val expiration = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION) ?: LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION
        return expiration != LightspeedPreferences.ORIENTATION_OVERRIDE_EXPIRATION_DISABLED
    }

    fun overrideTransient360(context: Context) {
        if (!isActionOverrideAllowed(context)) {
            showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "ACTIONS DISABLED (BUCKETS ONLY)",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_360
            )
            return
        }
        val behavior = LightspeedPreferences.getActionBehavior(context, "system:gravity_override_360", "toggle")
        if (behavior == "toggle" && manualGestureOverride == GravityOverrideMode.FORCE_360) {
            Log.i(TAG, "Disengaging transient 360° Gyro override")
            manualGestureOverride = null
            evaluateGravityCascade(context)
            val shown = showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "360° GYRO DISENGAGED",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_360
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "360° Gyro Disengaged", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        Log.i(TAG, "Engaging transient 360° Gyro override")
        manualGestureOverride = GravityOverrideMode.FORCE_360
        LightspeedOrientationEngine.forceSensor360(context)
        val shown = showGravityActionHud(
            context = context,
            title = "GRAVITY OVERRIDE",
            value = "FORCED 360° GYRO",
            stepIndex = GravityScrubStop.GYRO_360.index,
            totalSteps = GravityScrubStop.entries.size,
            durationMs = 1800L,
            actionToken = ACTION_GRAVITY_OVERRIDE_360
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "360° Gyro Forced", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun overrideTransientLandscape(context: Context) {
        if (!isActionOverrideAllowed(context)) {
            showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "ACTIONS DISABLED (BUCKETS ONLY)",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_LANDSCAPE
            )
            return
        }
        val behavior = LightspeedPreferences.getActionBehavior(context, "system:gravity_override_landscape", "toggle")
        if (behavior == "toggle" && manualGestureOverride == GravityOverrideMode.FORCE_LANDSCAPE) {
            Log.i(TAG, "Disengaging transient Landscape override")
            manualGestureOverride = null
            evaluateGravityCascade(context)
            val shown = showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "LANDSCAPE DISENGAGED",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_LANDSCAPE
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "Landscape Disengaged", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        Log.i(TAG, "Engaging transient Landscape override")
        manualGestureOverride = GravityOverrideMode.FORCE_LANDSCAPE
        LightspeedOrientationEngine.forceLandscape(context)
        val shown = showGravityActionHud(
            context = context,
            title = "GRAVITY OVERRIDE",
            value = "FORCED LANDSCAPE (90°)",
            durationMs = 1800L,
            actionToken = ACTION_GRAVITY_OVERRIDE_LANDSCAPE
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "Landscape Forced", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun overrideTransientPortrait(context: Context) {
        if (!isActionOverrideAllowed(context)) {
            showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "ACTIONS DISABLED (BUCKETS ONLY)",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_PORTRAIT
            )
            return
        }
        val behavior = LightspeedPreferences.getActionBehavior(context, "system:gravity_override_portrait", "toggle")
        if (behavior == "toggle" && manualGestureOverride == GravityOverrideMode.FORCE_PORTRAIT) {
            Log.i(TAG, "Disengaging transient Portrait override")
            manualGestureOverride = null
            evaluateGravityCascade(context)
            val shown = showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "PORTRAIT DISENGAGED",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_PORTRAIT
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "Portrait Disengaged", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        Log.i(TAG, "Engaging transient Portrait override")
        manualGestureOverride = GravityOverrideMode.FORCE_PORTRAIT
        LightspeedOrientationEngine.forcePortrait(context)
        val shown = showGravityActionHud(
            context = context,
            title = "GRAVITY OVERRIDE",
            value = "FORCED PORTRAIT (0°)",
            durationMs = 1800L,
            actionToken = ACTION_GRAVITY_OVERRIDE_PORTRAIT
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "Portrait Forced", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun overrideTransientSensorPortrait(context: Context) {
        if (!isActionOverrideAllowed(context)) {
            showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "ACTIONS DISABLED (BUCKETS ONLY)",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_SENSOR_PORTRAIT
            )
            return
        }
        val behavior = LightspeedPreferences.getActionBehavior(context, "system:gravity_override_sensor_portrait", "toggle")
        if (behavior == "toggle" && manualGestureOverride == GravityOverrideMode.FORCE_SENSOR_PORTRAIT) {
            Log.i(TAG, "Disengaging transient Sensor Portrait override")
            manualGestureOverride = null
            stopActiveSensorPortraitDriver()
            evaluateGravityCascade(context)
            val shown = showGravityActionHud(
                context = context,
                title = "GRAVITY OVERRIDE",
                value = "SENSOR PORTRAIT DISENGAGED",
                durationMs = 1500L,
                actionToken = ACTION_GRAVITY_OVERRIDE_SENSOR_PORTRAIT
            )
            if (!shown) {
                android.widget.Toast.makeText(context, "Sensor Portrait Disengaged", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        Log.i(TAG, "Engaging transient Sensor Portrait override")
        manualGestureOverride = GravityOverrideMode.FORCE_SENSOR_PORTRAIT
        startActiveSensorPortraitDriver(context)
        val shown = showGravityActionHud(
            context = context,
            title = "GRAVITY OVERRIDE",
            value = "SENSOR PORTRAIT (0°/180°)",
            stepIndex = GravityScrubStop.SENSOR_PORTRAIT.index,
            totalSteps = GravityScrubStop.entries.size,
            durationMs = 1800L,
            actionToken = ACTION_GRAVITY_OVERRIDE_SENSOR_PORTRAIT
        )
        if (!shown) {
            android.widget.Toast.makeText(context, "Sensor Portrait Forced", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun getCurrentGravityScrubStop(context: Context): GravityScrubStop {
        return when {
            manualGestureOverride == GravityOverrideMode.FORCE_360 -> GravityScrubStop.GYRO_360
            manualGestureOverride == GravityOverrideMode.FORCE_SENSOR_PORTRAIT -> GravityScrubStop.SENSOR_PORTRAIT
            LightspeedOrientationEngine.isAutoRotateEnabled(context) -> GravityScrubStop.AUTO_ROTATE_ON
            else -> GravityScrubStop.AUTO_ROTATE_OFF
        }
    }

    fun applyGravityScrubStop(context: Context, stop: GravityScrubStop): Boolean {
        when (stop) {
            GravityScrubStop.AUTO_ROTATE_OFF,
            GravityScrubStop.AUTO_ROTATE_ON -> {
                if (!LightspeedOrientationEngine.hasPermission(context)) {
                    LightspeedOrientationEngine.requestWriteSettingsPermission(context)
                    return false
                }
                val enable = stop == GravityScrubStop.AUTO_ROTATE_ON
                manualGestureOverride = null
                stopActiveSensorPortraitDriver()
                LightspeedOrientationEngine.releaseForcedOrientation(context)
                LightspeedOrientationEngine.setMasterAutoRotateBaseline(context, enable)
                LightspeedOrientationEngine.setAutoRotateEnabled(context, enable)
                return true
            }
            GravityScrubStop.SENSOR_PORTRAIT -> {
                if (!isActionOverrideAllowed(context)) return false
                manualGestureOverride = GravityOverrideMode.FORCE_SENSOR_PORTRAIT
                startActiveSensorPortraitDriver(context)
                return true
            }
            GravityScrubStop.GYRO_360 -> {
                if (!isActionOverrideAllowed(context)) return false
                stopActiveSensorPortraitDriver()
                manualGestureOverride = GravityOverrideMode.FORCE_360
                LightspeedOrientationEngine.forceSensor360(context)
                return true
            }
        }
    }

    fun cycleGravityScrub(context: Context) {
        val current = getCurrentGravityScrubStop(context)
        val nextIdx = (current.index + 1) % GravityScrubStop.entries.size
        val nextStop = GravityScrubStop.entries[nextIdx]
        if (applyGravityScrubStop(context, nextStop)) {
            val shown = showGravityActionHud(
                context = context,
                title = "SYNTHETIC GRAVITY",
                value = nextStop.hudLabel,
                stepIndex = nextStop.index,
                totalSteps = GravityScrubStop.entries.size,
                durationMs = 1800L,
                actionToken = ACTION_SCRUB_GRAVITY
            )
            if (!shown) {
                android.widget.Toast.makeText(context, nextStop.hudLabel, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Aliases for backward compatibility
    fun forcePortrait(context: Context) = overrideTransientPortrait(context)
    fun forceSensor360(context: Context) = overrideTransient360(context)
    fun setSensorPortrait(context: Context) = overrideTransientSensorPortrait(context)

    fun onExternalAutoRotateChanged(context: Context, isEnabled: Boolean) {
        Log.i(TAG, "External Auto-Rotate change synced: $isEnabled")
        LightspeedOrientationEngine.setMasterAutoRotateBaseline(context, isEnabled)
        val policy = LightspeedPreferences.getManualNativeRotationPolicy(context)
        val prefs = context.defaultPrefs()
        if (policy != LightspeedPreferences.MANUAL_NATIVE_POLICY_BUCKET_WINS &&
            LightspeedOrientationEngine.forcedActive &&
            manualGestureOverride == null &&
            prefs.getBoolean(LightspeedPreferences.KEY_SYNTHETIC_GRAVITY_ENABLED, false)
        ) {
            manualNativeRotationActive = true
            Log.i(TAG, "Manual native rotation active (policy: $policy), releasing forced orientation")
            evaluateGravityCascade(context)
        }
    }

    fun onForegroundPackageChanged(context: Context, newPackage: String?, isLocked: Boolean) {
        var targetPkg = newPackage
        val isLauncher = LightspeedOrientationEngine.isLauncherPackage(context, targetPkg)
        val isSysUi = targetPkg == "com.android.systemui" || targetPkg == "com.transsion.systemui" || targetPkg == "com.infinix.systemui"

        // Ignore transient SystemUI window state changes during app-switch recents animations
        // unless notification shade or lockscreen (keyguard:lockscreen) is actually active
        if (isSysUi && !isLocked) {
            val isShadeActive = LightspeedAccessibilityService.instance?.isNotificationShadeActive == true
            if (!isShadeActive) {
                return
            }
        }

        if (!isLauncher && (targetPkg == null || (isSysUi && !isLocked))) {
            targetPkg = if (!lastForegroundPackage.isNullOrBlank() && lastForegroundPackage != "com.android.systemui" && lastForegroundPackage != "com.transsion.systemui" && lastForegroundPackage != "com.infinix.systemui" && lastForegroundPackage != "android") {
                lastForegroundPackage
            } else {
                LightspeedOrientationEngine.getDefaultLauncherPackage(context)
            }
        }
        val isSelf = targetPkg != null && (targetPkg == context.packageName || targetPkg.contains("com.sbf.lightspeed"))

        if (isSelf) return

        if (targetPkg == lastEvaluatedPkg && isLocked == lastEvaluatedLocked) {
            return
        }
        lastEvaluatedPkg = targetPkg
        lastEvaluatedLocked = isLocked

        if (!targetPkg.isNullOrBlank() && targetPkg != lastForegroundPackage) {
            lastForegroundPackage = targetPkg
            com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay.onForegroundPackageChanged(targetPkg)
            com.sbf.lightspeed.system.display.LightspeedDisplayWellnessResetEngine.onAppSwitch(context)
            val prefs = context.defaultPrefs()
            val expiration = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION) ?: LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION
            if (expiration == LightspeedPreferences.ORIENTATION_OVERRIDE_EXPIRATION_UNTIL_APP_SWITCH) {
                manualGestureOverride = null
            }
            if (LightspeedPreferences.getManualNativeRotationPolicy(context) == LightspeedPreferences.MANUAL_NATIVE_POLICY_UNTIL_APP_SWITCH) {
                manualNativeRotationActive = false
            }
        }
        cascadeJob?.cancel()
        pendingDebounceRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDebounceRunnable = Runnable {
            evaluateGravityCascade(context, isLocked = isLocked, foregroundPackage = targetPkg)
        }.also { mainHandler.postDelayed(it, 160L) }
    }

    fun onScreenOff(context: Context) {
        lastEvaluatedPkg = null
        lastEvaluatedLocked = null
        stopActiveSensorPortraitDriver()
        LightspeedOrientationEngine.releaseForcedOrientation(context)
        if (LightspeedPreferences.getManualNativeRotationPolicy(context) == LightspeedPreferences.MANUAL_NATIVE_POLICY_UNTIL_SCREEN_LOCK) {
            manualNativeRotationActive = false
        }
        val prefs = context.defaultPrefs()
        val expiration = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION) ?: LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION
        if (expiration != LightspeedPreferences.ORIENTATION_OVERRIDE_EXPIRATION_PERSISTENT) {
            manualGestureOverride = null
        }
    }

    fun onDeviceUnlocked(context: Context) {
        if (LightspeedPreferences.getManualNativeRotationPolicy(context) == LightspeedPreferences.MANUAL_NATIVE_POLICY_UNTIL_SCREEN_LOCK) {
            manualNativeRotationActive = false
        }
        val prefs = context.defaultPrefs()
        val expiration = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION) ?: LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION
        if (expiration != LightspeedPreferences.ORIENTATION_OVERRIDE_EXPIRATION_PERSISTENT) {
            Log.i(TAG, "Device unlocked - clearing transient lockscreen manual overrides")
            manualGestureOverride = null
        }
    }

    fun onCallStateChanged(context: Context) {
        val prefs = context.defaultPrefs()
        val expiration = prefs.getString(LightspeedPreferences.KEY_ORIENTATION_OVERRIDE_EXPIRATION, LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION) ?: LightspeedPreferences.DEFAULT_ORIENTATION_OVERRIDE_EXPIRATION
        if (expiration == LightspeedPreferences.ORIENTATION_OVERRIDE_EXPIRATION_UNTIL_APP_SWITCH) {
            manualGestureOverride = null
        }
        evaluateGravityCascade(context)
    }

    fun evaluateContextGuardrails(context: Context, isLocked: Boolean, currentPackage: String?) {
        onForegroundPackageChanged(context, currentPackage, isLocked)
    }

    fun evaluateGravityCascade(context: Context, isLocked: Boolean? = null, foregroundPackage: String? = null) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive == false) {
            stopActiveSensorPortraitDriver()
            return
        }
        val prefs = context.defaultPrefs()

        // Priority 1: Runtime Manual Gesture Override (Instant user veto; ALWAYS active & independent of automation toggle)
        if (isActionOverrideAllowed(context)) {
            manualGestureOverride?.let { override ->
                when (override) {
                    GravityOverrideMode.FORCE_PORTRAIT -> {
                        LightspeedOrientationEngine.forcePortrait(context)
                    }
                    GravityOverrideMode.FORCE_LANDSCAPE -> {
                        LightspeedOrientationEngine.forceLandscape(context)
                    }
                    GravityOverrideMode.FORCE_360 -> {
                        LightspeedOrientationEngine.forceSensor360(context)
                    }
                    GravityOverrideMode.FORCE_SENSOR_PORTRAIT -> {
                        LightspeedOrientationEngine.setSensorPortrait(context)
                    }
                }
                return
            }
        }

        val nativeRotationPolicy = LightspeedPreferences.getManualNativeRotationPolicy(context)
        if (nativeRotationPolicy == LightspeedPreferences.MANUAL_NATIVE_POLICY_BUCKET_WINS) {
            manualNativeRotationActive = false
        } else if (manualNativeRotationActive) {
            LightspeedOrientationEngine.releaseForcedOrientation(context)
            return
        }

        // Master Automation Interlock: If Synthetic Gravity Engine (per-app buckets) is disabled,
        // bypass per-app evaluation and restore the user's Master Auto-Rotate baseline.
        if (!prefs.getBoolean(LightspeedPreferences.KEY_SYNTHETIC_GRAVITY_ENABLED, false)) {
            LightspeedOrientationEngine.releaseForcedOrientation(context)
            return
        }

        val targetPackage = foregroundPackage ?: lastForegroundPackage
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val locked = isLocked ?: (keyguardManager?.isKeyguardLocked == true)

        val strictPortraitApps = LightspeedOrientationEngine.getAssignedPackages(context, LightspeedOrientationEngine.AttitudeBucket.STRICT_PORTRAIT)
        val sensorPortraitApps = LightspeedOrientationEngine.getAssignedPackages(context, LightspeedOrientationEngine.AttitudeBucket.SENSOR_PORTRAIT)
        val sensorLandscapeApps = LightspeedOrientationEngine.getAssignedPackages(context, LightspeedOrientationEngine.AttitudeBucket.SENSOR_LANDSCAPE)
        val sensor360Apps = LightspeedOrientationEngine.getAssignedPackages(context, LightspeedOrientationEngine.AttitudeBucket.SENSOR_360)

        // Priority 2: Keyguard Lock Screen (Explicit assignment if user configured keyguard:lockscreen)
        if (locked) {
            val lockscreenToken = "keyguard:lockscreen"
            when {
                strictPortraitApps.contains(lockscreenToken) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forcePortrait(context)
                    return
                }
                sensorPortraitApps.contains(lockscreenToken) -> {
                    LightspeedOrientationEngine.setSensorPortrait(context)
                    return
                }
                sensorLandscapeApps.contains(lockscreenToken) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forceLandscape(context)
                    return
                }
                sensor360Apps.contains(lockscreenToken) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forceSensor360(context)
                    return
                }
            }
        }

        // Priority 3: Per-App Launch Rules (Enforced on foreground switch)
        val isTargetLauncher = LightspeedOrientationEngine.isLauncherPackage(context, targetPackage)
        val isTargetSysUi = targetPackage == "com.android.systemui" || targetPackage == "com.transsion.systemui" || targetPackage == "com.infinix.systemui"
        val resolvedPackage = if (!locked && !isTargetLauncher && (targetPackage.isNullOrBlank() || isTargetSysUi || targetPackage == "android")) {
            LightspeedOrientationEngine.getDefaultLauncherPackage(context)
        } else {
            targetPackage
        }
        val isResolvedLauncher = isTargetLauncher || LightspeedOrientationEngine.isLauncherPackage(context, resolvedPackage)

        fun inBucket(bucketSet: Set<String>): Boolean {
            if (resolvedPackage != null && bucketSet.contains(resolvedPackage)) return true
            if (targetPackage != null && bucketSet.contains(targetPackage)) return true
            if (isResolvedLauncher) {
                val allLaunchers = LightspeedOrientationEngine.getLauncherPackages(context)
                if (bucketSet.any { it in allLaunchers || it in LightspeedOrientationEngine.KNOWN_TRANSSION_LAUNCHERS }) return true
                if (bucketSet.any { it.contains("launcher", ignoreCase = true) || it.contains("Launcher") }) return true
            }
            return false
        }

        if (!resolvedPackage.isNullOrBlank()) {
            when {
                inBucket(strictPortraitApps) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forcePortrait(context)
                    return
                }
                inBucket(sensorPortraitApps) -> {
                    LightspeedOrientationEngine.setSensorPortrait(context)
                    return
                }
                inBucket(sensorLandscapeApps) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forceLandscape(context)
                    return
                }
                inBucket(sensor360Apps) -> {
                    stopActiveSensorPortraitDriver()
                    LightspeedOrientationEngine.forceSensor360(context)
                    return
                }
            }
        }

        // Priority 4: User's Master Auto-Rotate (Fallback for unassigned apps / native)
        stopActiveSensorPortraitDriver()
        LightspeedOrientationEngine.releaseForcedOrientation(context)
    }
}
