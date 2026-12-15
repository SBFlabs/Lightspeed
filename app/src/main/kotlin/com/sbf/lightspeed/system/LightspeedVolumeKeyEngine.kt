package com.sbf.lightspeed.system

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import com.sbf.lightspeed.LightspeedStatusBarOverlay
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Android runtime adapter for [VolumeKeyMatrixStateMachine].
 *
 * Bridges Android [KeyEvent], [AudioManager], haptics, [ActionDispatcher], and coroutine timers
 * to the pure Volume Key Matrix state machine.
 */
object LightspeedVolumeKeyEngine {

    private var engineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    @Volatile
    private var activeContext: Context? = null

    private val scheduler = object : VolumeKeyMatrixStateMachine.TimerScheduler {
        override fun scheduleOnce(delayMs: Long, action: () -> Unit): VolumeKeyMatrixStateMachine.TimerHandle {
            val job = engineScope.launch {
                delay(delayMs)
                action()
            }
            return object : VolumeKeyMatrixStateMachine.TimerHandle {
                override fun cancel() {
                    job.cancel()
                }
            }
        }

        override fun scheduleRepeating(intervalMs: Long, action: () -> Unit): VolumeKeyMatrixStateMachine.TimerHandle {
            val job = engineScope.launch {
                while (true) {
                    delay(intervalMs)
                    action()
                }
            }
            return object : VolumeKeyMatrixStateMachine.TimerHandle {
                override fun cancel() {
                    job.cancel()
                }
            }
        }
    }

    private val callbacks = object : VolumeKeyMatrixStateMachine.Callbacks {
        override fun onDispatchAction(actionToken: String) {
            val ctx = activeContext ?: return
            ActionDispatcher.dispatch(actionToken, ctx)
        }

        override fun onHapticClick() {
            val ctx = activeContext ?: return
            LightspeedHapticEngine.click(ctx)
        }

        override fun onHapticHeavyClick() {
            val ctx = activeContext ?: return
            LightspeedHapticEngine.heavyClick(ctx)
        }

        override fun onHapticScrubTick() {
            val ctx = activeContext ?: return
            LightspeedHapticEngine.scrubTick(ctx)
        }

        override fun onVolumeStep(
            key: VolumeKeyMatrixStateMachine.VolumeKey,
            isCustomHud: Boolean,
            cleanSuppression: Boolean
        ): Boolean {
            val ctx = activeContext ?: return false
            return performVolumeStep(
                context = ctx,
                isUp = key == VolumeKeyMatrixStateMachine.VolumeKey.UP,
                isCustomHud = isCustomHud,
                cleanSuppression = cleanSuppression
            )
        }

        override fun onScrubberStep(isForward: Boolean) {
            val ctx = activeContext ?: return
            LightspeedMediaManager.stepHardwareScrubber(ctx, isForward = isForward)
        }
    }

    private val stateMachine = VolumeKeyMatrixStateMachine(
        scheduler = scheduler,
        callbacks = callbacks
    )

    fun stopAutoRepeat() {
        stateMachine.stopAutoRepeat()
    }

    fun onScreenOff() {
        stateMachine.onScreenOff()
    }

    fun reset() {
        stateMachine.reset()
        engineScope.cancel()
        engineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        activeContext = null
    }

    fun handleVolumeKeyEvent(context: Context, event: KeyEvent): Boolean {
        val appContext = context.applicationContext ?: context
        activeContext = appContext

        // SAFETY INTERLOCK: Hardware Key Emergency Cancel (only stop auto-repeat on fresh press)
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                stopAutoRepeat()
            }
            if (com.sbf.lightspeed.system.bot.LightspeedBotEngine.cancelAllAutomationAndRecording(appContext)) {
                return true
            }
        }

        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeKeyMatrixStateMachine.VolumeKey.UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeKeyMatrixStateMachine.VolumeKey.DOWN
            else -> return false
        }

        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> VolumeKeyMatrixStateMachine.KeyAction.DOWN
            KeyEvent.ACTION_UP -> VolumeKeyMatrixStateMachine.KeyAction.UP
            else -> return false
        }

        val now = SystemClock.uptimeMillis()
        val config = readConfig(appContext)
        val isCanceled = (event.flags and KeyEvent.FLAG_CANCELED) != 0

        return stateMachine.handleKeyEvent(
            key = key,
            action = action,
            repeatCount = event.repeatCount,
            isCanceled = isCanceled,
            nowMs = now,
            config = config
        )
    }

    private fun readConfig(context: Context): VolumeKeyMatrixStateMachine.Config {
        val prefs = context.defaultPrefs()
        val bindings = buildMap {
            for (slot in VolumeTriggerSlot.entries) {
                val action = LightspeedKeyEngine.getBoundAction(context, slot)
                if (action != null) {
                    put(slot, action)
                }
            }
        }
        return VolumeKeyMatrixStateMachine.Config(
            gesturesEnabled = LightspeedKeyEngine.isEnabled(context),
            suppressionProfile = LightspeedKeyEngine.getSuppressionProfile(context),
            isCustomVolumeHud = prefs.getBoolean(LightspeedPreferences.KEY_CUSTOM_VOLUME_HUD_ENABLED, false),
            preserveAccessibility = prefs.getBoolean(LightspeedPreferences.KEY_OEM_PRESERVE_ACCESSIBILITY, true),
            autoRepeatEnabled = prefs.getBoolean(LightspeedPreferences.KEY_KEY_HOLD_AUTO_REPEAT, false),
            autoRepeatIntervalMs = prefs.getInt(LightspeedPreferences.KEY_KEY_REPEAT_INTERVAL_MS, 200).toLong(),
            bindings = bindings
        )
    }

    private fun performVolumeStep(
        context: Context,
        isUp: Boolean,
        isCustomHud: Boolean,
        cleanSuppression: Boolean
    ): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val direction = if (isUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        val flags = if (!isCustomHud && cleanSuppression) AudioManager.FLAG_SHOW_UI else 0
        audioManager.adjustSuggestedStreamVolume(direction, AudioManager.USE_DEFAULT_STREAM_TYPE, flags)
        if (isCustomHud) {
            val prefs = context.defaultPrefs()
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val pct = ((cur.toFloat() / max.toFloat()) * 100).roundToInt().coerceIn(0, 100)
            val hudStyle = prefs.getString(
                LightspeedPreferences.KEY_HUD_STYLE_DEFAULT,
                LightspeedPreferences.DEFAULT_HUD_STYLE
            ) ?: LightspeedPreferences.DEFAULT_HUD_STYLE
            val hudColorMode = LightspeedPreferences.resolveHudColorMode(prefs, actionToken = "system:volume")
            LightspeedStatusBarOverlay.showActionHud(
                title = "MEDIA VOLUME",
                value = "$pct%",
                stepIndex = cur,
                totalSteps = max,
                durationMs = 1800L,
                style = hudStyle,
                colorMode = hudColorMode
            )
            return true
        }
        return cleanSuppression
    }
}
