package com.sbf.lightspeed.system

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.sbf.lightspeed.R

/**
 * Simple, unified Temporary Action-Swap controller for opposite sides:
 * - Deflectors: temporarily swaps Left Deflector <-> Right Deflector actions
 * - Sensor Areas: temporarily swaps Top Sensor Area <-> Bottom Sensor Area actions
 * - Both: swaps both pairs simultaneously
 *
 * Auto-reverts cleanly after the user-configured duration (default 5s).
 */
object DeflectorActionResolver {

    const val DEFAULT_DURATION_SEC = 5

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile
    private var swapActive: Boolean = false
    @Volatile
    private var swapExpiresAtMs: Long = 0L
    @Volatile
    private var activeScope: String = LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS

    private var revertRunnable: Runnable? = null
    private var activeToast: Toast? = null

    private fun showSwapToast(appCtx: Context, message: String) {
        mainHandler.post {
            activeToast?.cancel()
            activeToast = Toast.makeText(appCtx, message, Toast.LENGTH_SHORT).also { it.show() }
        }
    }

    fun getDurationSec(context: Context): Int =
        context.defaultPrefs()
            .getInt(LightspeedPreferences.KEY_ACTION_SWAP_DURATION_SEC, DEFAULT_DURATION_SEC)
            .coerceIn(3, 60)

    fun getScope(context: Context): String {
        val raw = context.defaultPrefs().getString(
            LightspeedPreferences.KEY_ACTION_SWAP_SCOPE,
            LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
        )
        return when (raw) {
            LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS,
            LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH -> raw
            else -> LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS
        }
    }

    fun isSwapActive(): Boolean {
        if (!swapActive) return false
        if (System.currentTimeMillis() >= swapExpiresAtMs) {
            swapActive = false
            return false
        }
        return true
    }

    fun isDeflectorSwapActive(): Boolean =
        isSwapActive() && (activeScope == LightspeedPreferences.ACTION_SWAP_SCOPE_DEFLECTORS ||
            activeScope == LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH)

    fun isSensorSwapActive(): Boolean =
        isSwapActive() && (activeScope == LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS ||
            activeScope == LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH)

    fun toggleTemporarySwap(context: Context) {
        val appCtx = context.applicationContext
        if (isSwapActive()) {
            deactivateSwap(appCtx, silent = false)
            return
        }
        val durationSec = getDurationSec(appCtx)
        val scope = getScope(appCtx)

        revertRunnable?.let { mainHandler.removeCallbacks(it) }
        swapActive = true
        activeScope = scope
        swapExpiresAtMs = System.currentTimeMillis() + (durationSec * 1000L)

        LightspeedHapticEngine.deflectorRebound(appCtx)
        val scopeLabel = when (scope) {
            LightspeedPreferences.ACTION_SWAP_SCOPE_SENSORS -> lsString(R.string.action_swap_scope_sensors)
            LightspeedPreferences.ACTION_SWAP_SCOPE_BOTH -> lsString(R.string.action_swap_scope_both)
            else -> lsString(R.string.action_swap_scope_deflectors)
        }
        showSwapToast(
            appCtx,
            lsString(R.string.action_swap_active_toast, scopeLabel, durationSec)
        )

        val runnable = Runnable {
            deactivateSwap(appCtx, silent = false)
        }
        revertRunnable = runnable
        mainHandler.postDelayed(runnable, durationSec * 1000L)
    }

    fun deactivateSwap(context: Context, silent: Boolean = true) {
        revertRunnable?.let { mainHandler.removeCallbacks(it) }
        revertRunnable = null
        val wasActive = swapActive
        swapActive = false
        swapExpiresAtMs = 0L
        if (wasActive && !silent) {
            val appCtx = context.applicationContext
            LightspeedHapticEngine.tick(appCtx)
            showSwapToast(appCtx, lsString(R.string.action_swap_reverted_toast))
        }
    }

    /**
     * Pure-JVM helper: swaps Top <-> Bottom Sensor Area pref keys when sensor swap is active.
     */
    fun swapSensorPrefKey(prefKey: String, sensorSwapActive: Boolean = isSensorSwapActive()): String {
        if (!sensorSwapActive) return prefKey
        return when {
            prefKey.startsWith("pref_macro_action_BOTTOM_STATUSBAR_") ->
                "pref_macro_action_STATUSBAR_" + prefKey.removePrefix("pref_macro_action_BOTTOM_STATUSBAR_")
            prefKey.startsWith("pref_macro_action_STATUSBAR_") ->
                "pref_macro_action_BOTTOM_STATUSBAR_" + prefKey.removePrefix("pref_macro_action_STATUSBAR_")
            else -> prefKey
        }
    }

    /**
     * Resolves a Sensor Area action key, reading the opposite edge (Top <-> Bottom) when active.
     */
    fun resolveSensorAction(context: Context, prefKey: String, defaultFallback: String): String {
        val effectiveKey = swapSensorPrefKey(prefKey)
        val effectiveDefault = if (effectiveKey == prefKey) {
            defaultFallback
        } else {
            com.sbf.lightspeed.settings.LightspeedActionRegistry.getDefaultActionForGestureKey(effectiveKey)
        }
        return context.defaultPrefs().getString(effectiveKey, effectiveDefault) ?: effectiveDefault
    }
}
