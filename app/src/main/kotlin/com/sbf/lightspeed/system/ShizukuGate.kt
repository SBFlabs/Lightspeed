package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuGate {
    private const val LEGACY_PREF_NAME = "shizuku_gate"
    private const val LEGACY_KEY_MODE = "mode"
    const val KEY_SHIZUKU_GATE_MODE = "pref_shizuku_gate_mode"
    const val KEY_SHIZUKU_GATE_DENIED = "pref_shizuku_gate_denied"
    const val KEY_SHIZUKU_EXPLICIT_DISABLED = "pref_shizuku_explicit_disabled"
    const val MODE_UNSET = 0
    const val MODE_FULL = 1
    const val MODE_ACCESSIBILITY_ONLY = 2

    private var prefs: SharedPreferences? = null
    private var requestedThisProcess = false
    private var listenerRegistered = false

    private val resultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == ElevatedTaskCloser.SHIZUKU_REQ_CODE) {
            setDenied(grantResult != PackageManager.PERMISSION_GRANTED)
            com.sbf.lightspeed.settings.CentralCommandOverlayHost.restoreAfterSystemPermissionDialog()
        }
    }

    fun init(context: Context) {
        if (prefs == null) {
            val defaultPrefs = context.applicationContext.defaultPrefs()
            if (!defaultPrefs.contains(KEY_SHIZUKU_GATE_MODE)) {
                val legacy = context.applicationContext.getSharedPreferences(LEGACY_PREF_NAME, Context.MODE_PRIVATE)
                if (legacy.contains(LEGACY_KEY_MODE)) {
                    defaultPrefs.edit()
                        .putInt(KEY_SHIZUKU_GATE_MODE, legacy.getInt(LEGACY_KEY_MODE, MODE_UNSET))
                        .apply()
                }
            }
            prefs = defaultPrefs
        }
    }

    fun getMode(): Int = prefs?.getInt(KEY_SHIZUKU_GATE_MODE, MODE_UNSET) ?: MODE_UNSET
    fun setMode(mode: Int) { prefs?.edit()?.putInt(KEY_SHIZUKU_GATE_MODE, mode)?.apply() }
    fun isAccessibilityOnly(): Boolean = getMode() == MODE_ACCESSIBILITY_ONLY
    fun isExplicitlyDisabled(): Boolean = prefs?.getBoolean(KEY_SHIZUKU_EXPLICIT_DISABLED, false) ?: false
    fun isShizukuUsable(context: Context? = null): Boolean = ElevatedTaskCloser.isShizukuActive
    private fun isDenied(): Boolean = prefs?.getBoolean(KEY_SHIZUKU_GATE_DENIED, false) ?: false
    private fun setDenied(value: Boolean) { prefs?.edit()?.putBoolean(KEY_SHIZUKU_GATE_DENIED, value)?.apply() }

    /**
     * Auto-promotes [MODE_ACCESSIBILITY_ONLY] / [MODE_UNSET] to [MODE_FULL] when Shizuku is
     * already running and granted, unless the user explicitly disabled Shizuku in System Override.
     */
    fun promoteIfGranted() {
        if (shouldAutoPromoteMode(getMode(), isExplicitlyDisabled(), granted = true)) {
            setMode(MODE_FULL)
        }
        if (isDenied()) {
            setDenied(false)
        }
    }

    /** Pure JVM policy helper: granted Shizuku is usable unless explicitly disabled in System Override. */
    fun resolveShizukuUsable(
        explicitlyDisabled: Boolean,
        binderAlive: Boolean,
        permissionGranted: Boolean
    ): Boolean = !explicitlyDisabled && binderAlive && permissionGranted

    /** Pure JVM policy helper: promotes MODE_UNSET or MODE_ACCESSIBILITY_ONLY to MODE_FULL when granted. */
    fun shouldAutoPromoteMode(
        currentMode: Int,
        explicitlyDisabled: Boolean,
        granted: Boolean
    ): Boolean = !explicitlyDisabled && granted && currentMode != MODE_FULL

    fun requestIfAllowed(): Boolean {
        if (getMode() == MODE_UNSET) return false
        if (isAccessibilityOnly()) return false
        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                setDenied(false)
                return false
            }
        } catch (_: Exception) { }
        if (isDenied() || requestedThisProcess) return false
        requestedThisProcess = true
        return try {
            if (!listenerRegistered) {
                listenerRegistered = true
                Shizuku.addRequestPermissionResultListener(resultListener)
            }
            if (com.sbf.lightspeed.settings.CentralCommandOverlayHost.isShowing()) {
                com.sbf.lightspeed.settings.CentralCommandOverlayHost.hideForSystemPermissionDialog()
            }
            Shizuku.requestPermission(ElevatedTaskCloser.SHIZUKU_REQ_CODE)
            true
        } catch (_: Exception) {
            requestedThisProcess = false
            com.sbf.lightspeed.settings.CentralCommandOverlayHost.restoreAfterSystemPermissionDialog()
            false
        }
    }
    fun needsChoice(): Boolean {
        if (getMode() != MODE_UNSET) return false
        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                setMode(MODE_FULL)
                return false
            }
        } catch (_: Exception) { }
        return true
    }

    fun chooseFull() {
        prefs?.edit()?.putBoolean(KEY_SHIZUKU_EXPLICIT_DISABLED, false)?.apply()
        setMode(MODE_FULL)
        setDenied(false)
        requestedThisProcess = false
        requestIfAllowed()
    }

    fun chooseAccessibilityOnly(explicitOverride: Boolean = false) {
        setMode(MODE_ACCESSIBILITY_ONLY)
        prefs?.edit()?.putBoolean(KEY_SHIZUKU_EXPLICIT_DISABLED, explicitOverride)?.apply()
    }

    private var lastNeedsToast = 0L
    fun blockedByMode(context: Context): Boolean {
        if (!isAccessibilityOnly()) return false
        if (ElevatedTaskCloser.isShizukuActive) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastNeedsToast > 3000) {
            lastNeedsToast = now
            val app = context.applicationContext
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(app, "This needs Shizuku. Turn off \"Accessibility Service only\" in System Override.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        return true
    }

}
