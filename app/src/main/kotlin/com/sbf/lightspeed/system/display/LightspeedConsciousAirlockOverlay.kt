package com.sbf.lightspeed.system.display

import com.sbf.lightspeed.system.lsString

import com.sbf.lightspeed.R

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.TopAppCloser
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.LightspeedAppCategorizer
import com.sbf.lightspeed.LightspeedDataBridge
import com.sbf.lightspeed.settings.resolveCanvasPalette
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import kotlin.math.sin

/**
 * Conscious 5-Second Delay ("Mindful Airlock") for Addictive Apps.
 *
 * Full-bleed edge-to-edge overlay covering the entire physical display (including
 * the status bar and camera punch-hole cutout area in fullscreen games).
 * Styled with the Deep Space Category Cruise starry astrogation field and a
 * responsive Portrait + Landscape layout so action buttons never clip off-screen.
 */
object LightspeedConsciousAirlockOverlay {

    private const val SHOW_DEBOUNCE_MS = 85L
    private const val TRANSIENT_DISMISS_DEBOUNCE_MS = 220L
    private const val TRANSIENT_DISMISS_RECHECK_MS = 350L
    private const val MAX_TRANSIENT_DISMISS_RECHECKS = 3
    private const val FOREGROUND_LIVENESS_INTERVAL_MS = 800L
    private const val ABORT_CLOSE_DISPATCH_DELAY_MS = 80L
    private const val LOG_TAG = "LightspeedAirlock"
    private const val PREFS_AIRLOCK_RUNTIME = "lightspeed_airlock_runtime"
    private const val KEY_GRACE_PREFIX = "grace_"
    private const val KEY_OPENS_24H_PREFIX = "opens24h_"
    private val sessionEngine = AirlockSessionEngine()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun runtimePrefs(context: Context) =
        context.getSharedPreferences(PREFS_AIRLOCK_RUNTIME, Context.MODE_PRIVATE)

    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var pendingShowRunnable: Runnable? = null
    private var pendingDismissRunnable: Runnable? = null
    private var livenessCheckRunnable: Runnable? = null
    private var pendingPackage: String? = null
    private var showingPackage: String? = null

    val isShowing: Boolean
        get() = composeView != null

    fun isActiveOrPending(): Boolean =
        composeView != null || pendingShowRunnable != null || pendingPackage != null

    /**
     * Immediately cancels or aborts an active/pending Airlock when the user triggers
     * Close App externally (e.g. via Lightspeed edge gesture) so the countdown stops on frame 0
     * without granting any grace period.
     */
    fun onExternalCloseOrAbort(context: Context? = null, targetPkg: String? = null) {
        val pkg = targetPkg ?: showingPackage ?: pendingPackage
        if (pkg != null) {
            val now = SystemClock.elapsedRealtime()
            sessionEngine.onAbort(pkg, now)
            if (com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage == pkg) {
                com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage = null
            }
            if (context != null) {
                runtimePrefs(context).edit().remove("$KEY_GRACE_PREFIX$pkg").apply()
            }
        }
        if (composeView != null || pendingShowRunnable != null) {
            trace("dismiss from external close/abort (pkg=$pkg)")
            dismiss()
        }
    }

    /**
     * Cancels a queued transient dismiss when the gated app remains the active foreground target.
     */
    fun cancelTransientDismiss(activePkg: String? = null) {
        if (activePkg == null || activePkg == showingPackage || activePkg == pendingPackage) {
            pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingDismissRunnable = null
        }
    }

    /**
     * Notes a genuine non-transient foreground app transition.
     */
    fun noteForegroundApp(
        context: Context? = null,
        packageName: String?,
        className: String = "",
        isFullScreen: Boolean = true
    ) {
        val isGated = if (context != null && !packageName.isNullOrBlank()) {
            val prefs = context.defaultPrefs()
            val pkgGated = prefs.getBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_ENABLED, false) &&
                (prefs.getStringSet(LightspeedPreferences.KEY_CONSCIOUS_DELAY_PACKAGES, emptySet())
                    ?.contains(packageName) == true)
            pkgGated
        } else {
            false
        }
        if (isGated && context != null && !packageName.isNullOrBlank()) {
            val prefs = context.defaultPrefs()
            val bypassed = com.sbf.lightspeed.system.BrowserSurfaceClassifier.shouldBypassAirlock(
                packageName = packageName,
                className = className,
                bypassCustomTabs = LightspeedPreferences.isAirlockCustomTabsBypassed(prefs),
                bypassPwas = LightspeedPreferences.isAirlockPwasBypassed(prefs)
            ) || com.sbf.lightspeed.system.ChatBubbleSurfaceClassifier.shouldBypassAirlock(
                packageName = packageName,
                className = className,
                isFullScreen = isFullScreen,
                bypassChatBubbles = LightspeedPreferences.isAirlockChatBubblesBypassed(prefs)
            )
            if (bypassed) return
        }
        sessionEngine.noteRealForegroundApp(
            packageName = packageName,
            className = className,
            isFullScreen = isFullScreen,
            ownPackageName = context?.packageName.orEmpty(),
            nowMs = SystemClock.elapsedRealtime(),
            isGated = isGated
        )
    }

    fun onScreenLocked() {
        val now = SystemClock.elapsedRealtime()
        val stampedPkg = sessionEngine.onScreenLocked(now)
        val ctx = com.sbf.lightspeed.LightspeedAccessibilityService.instance
        if (stampedPkg != null && ctx != null) {
            runtimePrefs(ctx).edit().putLong("$KEY_GRACE_PREFIX$stampedPkg", now).apply()
        }
        dismiss()
    }

    fun onNotificationShadeEvent(isRecents: Boolean = false) {
        sessionEngine.onNotificationShadeEvent(SystemClock.elapsedRealtime(), isRecents)
    }

    fun onLauncherWindowEvent(
        isFullScreen: Boolean,
        fromNonFullscreenResolve: Boolean,
        originalEventPkg: String?
    ) {
        sessionEngine.onLauncherWindowEvent(
            isFullScreen = isFullScreen,
            fromNonFullscreenResolve = fromNonFullscreenResolve,
            originalEventPkg = originalEventPkg,
            nowMs = SystemClock.elapsedRealtime()
        )
    }

    fun clearAuthorizedSession() {
        sessionEngine.onSystemHomeOrRecentsPressed(
            clearSession = true,
            nowMs = SystemClock.elapsedRealtime()
        )
    }

    fun onSystemHomeOrRecentsPressed(clearSession: Boolean = false) {
        sessionEngine.onSystemHomeOrRecentsPressed(
            clearSession = clearSession,
            nowMs = SystemClock.elapsedRealtime()
        )
        if (composeView != null || pendingShowRunnable != null) {
            trace("dismiss from system Home/Recents action (clearSession=$clearSession)")
            dismiss()
        }
    }

    private fun recordAndCountLocalOpens24h(context: Context, packageName: String, recordNow: Boolean): Int {
        val prefs = runtimePrefs(context)
        val key = "$KEY_OPENS_24H_PREFIX$packageName"
        val nowWall = System.currentTimeMillis()
        val raw = prefs.getString(key, "").orEmpty()
        val existing = if (raw.isBlank()) {
            emptyList()
        } else {
            raw.split(',').mapNotNull { it.trim().toLongOrNull() }
        }
        val updated = AirlockSessionEngine.pruneLocalOpenTimestamps(
            timestamps = existing,
            nowMs = nowWall,
            recordNow = recordNow
        )
        if (recordNow || updated.size != existing.size) {
            prefs.edit().putString(key, updated.joinToString(",")).apply()
        }
        return updated.size
    }

    private fun countLocalOpensForWindow(context: Context, packageName: String, rolling24h: Boolean): Int {
        val prefs = runtimePrefs(context)
        val key = "$KEY_OPENS_24H_PREFIX$packageName"
        val nowWall = System.currentTimeMillis()
        val raw = prefs.getString(key, "").orEmpty()
        if (raw.isBlank()) return 1
        val timestamps = raw.split(',').mapNotNull { it.trim().toLongOrNull() }
        val windowStart = if (rolling24h) {
            (nowWall - AirlockSessionEngine.ROLLING_WINDOW_24H_MS).coerceAtLeast(0L)
        } else {
            LightspeedUsageStats.startOfTodayMillis()
        }
        return timestamps.count { it in windowStart..nowWall }.coerceAtLeast(1)
    }

    private fun resolveTopPackageBypassingOverlay(service: AccessibilityService, guardedPkg: String?): String? {
        // 1. Prefer live Shizuku ActivityTaskManager inspection (instant, zero UsageStats lag)
        if (com.sbf.lightspeed.system.ElevatedTaskCloser.isShizukuActive) {
            val info = try {
                com.sbf.lightspeed.system.TaskInspector.getTopForegroundTaskInfo(service)
            } catch (_: Exception) {
                null
            }
            if (info != null) {
                return info.packageName ?: "__launcher__"
            }
        }
        // 2. Check UsageEvents resume vs pause/stop ordering so a closed app's stale
        //    ACTIVITY_RESUMED event can never trick Airlock into staying open.
        if (!guardedPkg.isNullOrBlank()) {
            val stillResumed = LightspeedUsageStats.isPackageActivelyResumed(service, guardedPkg, 4500L)
            if (stillResumed == false) return "__closed__"
            if (stillResumed == true) return guardedPkg
        }
        val resumedPkg = LightspeedUsageStats.queryLatestResumedPackage(service, 3500L)
        if (!resumedPkg.isNullOrBlank()) return resumedPkg
        return null
    }

    private fun startForegroundLivenessWatchdog(service: AccessibilityService, targetPkg: String) {
        livenessCheckRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (composeView == null || showingPackage != targetPkg) {
                    livenessCheckRunnable = null
                    return
                }
                val inspection = com.sbf.lightspeed.system.bot.LightspeedBotScreenScanner.inspectTopAppWindow(service)
                val topPkg = inspection.packageName
                if (!topPkg.isNullOrBlank() && topPkg != targetPkg) {
                    trace("liveness watchdog dismiss: guarded=$targetPkg confirmedTop=$topPkg")
                    dismiss()
                    return
                }
                if (topPkg != targetPkg && !inspection.hasUnresolvedFullscreenTopApp) {
                    val bypassPkg = resolveTopPackageBypassingOverlay(service, targetPkg)
                    if (!bypassPkg.isNullOrBlank() && bypassPkg != targetPkg) {
                        trace("liveness watchdog dismiss (bypass): guarded=$targetPkg top=$bypassPkg")
                        dismiss()
                        return
                    }
                }
                mainHandler.postDelayed(this, FOREGROUND_LIVENESS_INTERVAL_MS)
            }
        }
        livenessCheckRunnable = r
        mainHandler.postDelayed(r, FOREGROUND_LIVENESS_INTERVAL_MS)
    }

    /**
     * Debounced auto-dismiss used on Launcher/Recents transitions so brief system overlays,
     * Android 12+ SplashScreen starting windows, or in-app reloads never flicker Airlock
     * off and back on repeatedly, while genuine Home / Recents exits still dismiss cleanly.
     */
    fun scheduleTransientDismiss(
        attempt: Int = 0,
        confirmedFullscreenExit: Boolean = false,
        source: String? = null
    ) {
        if (composeView == null && pendingShowRunnable == null) return
        pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            pendingDismissRunnable = null
            val guardedPkg = showingPackage ?: pendingPackage
            val svc = com.sbf.lightspeed.LightspeedAccessibilityService.instance
            val inspection = com.sbf.lightspeed.system.bot.LightspeedBotScreenScanner.inspectTopAppWindow(svc)
            val topPkg = inspection.packageName
            if (guardedPkg != null && (topPkg == guardedPkg || inspection.hasUnresolvedFullscreenTopApp)) {
                if (attempt < MAX_TRANSIENT_DISMISS_RECHECKS) {
                    trace("transient dismiss deferred: $guardedPkg still top/splash (attempt=$attempt)")
                    scheduleTransientDismiss(attempt + 1, confirmedFullscreenExit, source)
                } else {
                    trace("transient dismiss dropped: $guardedPkg stayed top/splash; keeping Airlock")
                }
                return@Runnable
            }
            if (!topPkg.isNullOrBlank() && topPkg != guardedPkg) {
                trace("transient dismiss executing: guarded=$guardedPkg confirmedTop=$topPkg attempt=$attempt source=$source")
                dismiss()
                return@Runnable
            }
            val resolvedBypassPkg = if (svc != null && guardedPkg != null) resolveTopPackageBypassingOverlay(svc, guardedPkg) else null
            if (guardedPkg != null && resolvedBypassPkg == guardedPkg) {
                if (attempt < MAX_TRANSIENT_DISMISS_RECHECKS) {
                    trace("transient dismiss deferred (bypass): $guardedPkg still resumed (attempt=$attempt)")
                    scheduleTransientDismiss(attempt + 1, confirmedFullscreenExit, source)
                } else {
                    trace("transient dismiss dropped (bypass): $guardedPkg stayed resumed; keeping Airlock")
                }
            } else if (!resolvedBypassPkg.isNullOrBlank() && resolvedBypassPkg != guardedPkg) {
                trace("transient dismiss executing (bypass): guarded=$guardedPkg top=$resolvedBypassPkg attempt=$attempt source=$source")
                dismiss()
            } else {
                val ageMs = SystemClock.elapsedRealtime() - sessionEngine.lastShownElapsedMs
                if (confirmedFullscreenExit && ageMs >= 700L) {
                    trace("transient dismiss executing (fullscreen exit): guarded=$guardedPkg ageMs=$ageMs source=$source")
                    dismiss()
                } else if (confirmedFullscreenExit && attempt < MAX_TRANSIENT_DISMISS_RECHECKS) {
                    trace("transient dismiss deferred (<700ms quick close): guarded=$guardedPkg ageMs=$ageMs attempt=$attempt source=$source")
                    scheduleTransientDismiss(attempt + 1, confirmedFullscreenExit = true, source = source)
                } else {
                    trace("transient dismiss skipped: unresolved null top during splash/transition (confirmed=$confirmedFullscreenExit ageMs=$ageMs source=$source)")
                }
            }
        }
        pendingDismissRunnable = r
        mainHandler.postDelayed(r, if (attempt == 0) TRANSIENT_DISMISS_DEBOUNCE_MS else TRANSIENT_DISMISS_RECHECK_MS)
    }

    internal fun trace(msg: String) {
        android.util.Log.d(LOG_TAG, msg)
    }

    private fun isInteractiveAndUnlocked(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        if (pm != null && !pm.isInteractive) return false
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (km != null && km.isKeyguardLocked) return false
        return true
    }

    fun checkAndShowAirlock(
        service: AccessibilityService,
        packageName: String,
        className: String = "",
        isFullScreen: Boolean = true,
        isOverlayEvent: Boolean = false
    ): Boolean {
        val prefs = service.defaultPrefs()
        if (!prefs.getBoolean(LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_ENABLED, false)) return false

        if (composeView != null && showingPackage == packageName) {
            cancelTransientDismiss(packageName)
            return false
        }
        if (pendingShowRunnable != null && pendingPackage == packageName) {
            cancelTransientDismiss(packageName)
            return true
        }

        val targetApps = prefs.getStringSet(LightspeedPreferences.KEY_CONSCIOUS_DELAY_PACKAGES, emptySet()) ?: emptySet()
        val isTargetGated = targetApps.contains(packageName) ||
            (com.sbf.lightspeed.system.BrowserSurfaceClassifier.isStandaloneWebApkPackage(packageName) &&
                !LightspeedPreferences.isAirlockPwasBypassed(prefs) &&
                targetApps.any { it.contains("chrome") || it.contains("brave") || it.contains("sbrowser") || it.contains("cromite") || it.contains("vivaldi") || it.contains("edge") })
        val now = SystemClock.elapsedRealtime()
        val persisted = runtimePrefs(service).getLong("$KEY_GRACE_PREFIX$packageName", -1L)
        val evaluation = sessionEngine.evaluateAppEvent(
            packageName = packageName,
            className = className,
            isFullScreen = isFullScreen,
            isOverlayEvent = isOverlayEvent,
            isGated = isTargetGated,
            isInteractiveAndUnlocked = isInteractiveAndUnlocked(service),
            nowMs = now,
            persistedGraceMs = persisted,
            isInputMethod = com.sbf.lightspeed.system.LightspeedForegroundTracker.isInputMethodPackage(service, packageName),
            ownPackageName = service.packageName,
            gracePeriodMs = LightspeedPreferences.getAirlockGracePeriodMs(prefs),
            bypassCustomTabs = LightspeedPreferences.isAirlockCustomTabsBypassed(prefs),
            bypassPwas = LightspeedPreferences.isAirlockPwasBypassed(prefs),
            bypassChatBubbles = LightspeedPreferences.isAirlockChatBubblesBypassed(prefs)
        )

        if (evaluation.shouldClearPersistedGrace) {
            runtimePrefs(service).edit().remove("$KEY_GRACE_PREFIX$packageName").apply()
        }
        if (evaluation.shouldPersistGrace && evaluation.refreshedGraceMs != null) {
            runtimePrefs(service).edit().putLong("$KEY_GRACE_PREFIX$packageName", evaluation.refreshedGraceMs).apply()
        }
        if (evaluation.shouldCancelTransientDismiss) {
            cancelTransientDismiss(packageName)
        }

        if (evaluation.decision != AirlockSessionEngine.Decision.SHOW) {
            trace("skip $packageName: ${evaluation.decision}")
            return false
        }

        trace("scheduling Airlock for $packageName (fresh launch outside grace)")

        pendingShowRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDismissRunnable = null
        pendingPackage = packageName
        val runnable = Runnable {
            pendingShowRunnable = null
            show(service, packageName)
        }
        pendingShowRunnable = runnable
        mainHandler.postDelayed(runnable, SHOW_DEBOUNCE_MS)
        return true
    }

    @Suppress("DEPRECATION")
    private fun show(service: AccessibilityService, targetPkg: String) {
        if (composeView != null) return
        if (pendingPackage != targetPkg) return
        if (!isInteractiveAndUnlocked(service)) {
            pendingPackage = null
            return
        }
        val currentFg = com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage
        if (!currentFg.isNullOrBlank() && currentFg != targetPkg) {
            pendingPackage = null
            return
        }

        val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm

        val lifecycle = OverlayLifecycleOwner().apply {
            onCreate()
        }
        lifecycleOwner = lifecycle

        val performAbort = {
            val now = SystemClock.elapsedRealtime()
            sessionEngine.onAbort(targetPkg, now)
            if (com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage == targetPkg) {
                com.sbf.lightspeed.LightspeedAccessibilityService.lastAppPackage = null
            }
            runtimePrefs(service).edit().remove("$KEY_GRACE_PREFIX$targetPkg").apply()
            val abortMode = service.defaultPrefs().getString(
                LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_ABORT_MODE,
                LightspeedPreferences.AIRLOCK_ABORT_MODE_CLOSE_APP
            ) ?: LightspeedPreferences.AIRLOCK_ABORT_MODE_CLOSE_APP
            dismiss()
            mainHandler.postDelayed({
                if (abortMode == LightspeedPreferences.AIRLOCK_ABORT_MODE_GO_HOME) {
                    service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                } else {
                    TopAppCloser.closePackageWithReturn(
                        context = service,
                        targetPkg = targetPkg,
                        onFallbackHome = {
                            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                        }
                    )
                }
            }, ABORT_CLOSE_DISPATCH_DELAY_MS)
        }

        val localOpensCount = recordAndCountLocalOpens24h(service, targetPkg, recordNow = true)
        val view = ComposeView(service).apply {
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                    performAbort()
                    true
                } else {
                    false
                }
            }
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                LightspeedTheme {
                    ConsciousAirlockContent(
                        service = service,
                        packageName = targetPkg,
                        fallbackLocalOpens24h = localOpensCount,
                        onToggleWindowModeSync = { nextRolling24h ->
                            syncAirlockWindowMode(service, nextRolling24h)
                        },
                        loadTelemetry = { appLabel, hasUsageAccess, isRolling24h ->
                            loadAirlockTelemetry(service, targetPkg, appLabel, hasUsageAccess, isRolling24h)
                        },
                        onProceed = {
                            val now = SystemClock.elapsedRealtime()
                            sessionEngine.onProceed(targetPkg, now)
                            runtimePrefs(service).edit().putLong("$KEY_GRACE_PREFIX$targetPkg", now).apply()
                            dismiss()
                        },
                        onAbort = { performAbort() }
                    )
                }
            }
        }
        lifecycle.attachToView(view)
        lifecycle.onStart()
        lifecycle.onResume()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            @Suppress("RtlHardcoded")
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
        }

        try {
            wm.addView(view, params)
            composeView = view
            showingPackage = targetPkg
            pendingPackage = null
            sessionEngine.onOverlayShown(targetPkg, SystemClock.elapsedRealtime())
            startForegroundLivenessWatchdog(service, targetPkg)
            view.requestFocus()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.post {
                    try {
                        view.windowInsetsController?.let { controller ->
                            controller.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
                            controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
            dismiss()
        }
    }

    fun dismiss() {
        if (composeView != null || pendingShowRunnable != null) {
            trace("dismiss() showing=$showingPackage pending=$pendingPackage")
        }
        pendingShowRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingShowRunnable = null
        pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDismissRunnable = null
        livenessCheckRunnable?.let { mainHandler.removeCallbacks(it) }
        livenessCheckRunnable = null
        pendingPackage = null
        val removeNow = {
            val v = composeView
            if (v != null) {
                try {
                    windowManager?.removeView(v)
                } catch (_: Exception) {}
                composeView = null
            }
            showingPackage = null
            lifecycleOwner?.onDestroy()
            lifecycleOwner = null
            windowManager = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeNow()
        } else {
            mainHandler.post(removeNow)
        }
    }

    private fun syncAirlockWindowMode(service: Context, nextRolling24h: Boolean) {
        service.defaultPrefs().edit()
            .putString(
                LightspeedPreferences.KEY_CONSCIOUS_AIRLOCK_WINDOW_MODE,
                if (nextRolling24h) LightspeedPreferences.AIRLOCK_WINDOW_MODE_ROLLING_24H
                else LightspeedPreferences.AIRLOCK_WINDOW_MODE_FIXED_TODAY
            )
            .putLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, System.currentTimeMillis())
            .apply()
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(service)
    }

    private fun loadAirlockTelemetry(
        service: Context,
        packageName: String,
        appLabel: String,
        hasUsageAccess: Boolean,
        isRolling24h: Boolean
    ): AirlockTelemetry {
        val localUsageMap = if (hasUsageAccess) {
            LightspeedUsageStats.usageMillisForAirlockWindow(service, rolling24h = isRolling24h)
        } else {
            emptyMap()
        }
        val syncActive = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.isSyncEnabled(service) &&
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getSyncScope(service).screenTime
        val remoteSnapshots = if (syncActive) {
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.getRemoteScreenTimeSnapshots(service)
        } else {
            emptyList()
        }
        val usageMap = LinkedHashMap<String, Long>(localUsageMap)
        if (remoteSnapshots.isNotEmpty()) {
            val spanKey = if (isRolling24h) "24h" else "1d"
            for (snap in remoteSnapshots) {
                for ((pkg, ms) in snap.resolveSpan(spanKey).second) {
                    if (ms > 0L) usageMap[pkg] = (usageMap[pkg] ?: 0L) + ms
                }
            }
        }
        val localOpens = if (hasUsageAccess) {
            maxOf(LightspeedUsageStats.countAppOpensForAirlockWindow(service, packageName, rolling24h = isRolling24h), 1)
        } else {
            countLocalOpensForWindow(service, packageName, rolling24h = isRolling24h)
        }
        val nowWall = System.currentTimeMillis()
        val todayDateKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(nowWall))
        val remoteOpens = com.sbf.lightspeed.system.sync.SafSyncMergeLogic.aggregateAppOpens(
            snapshots = remoteSnapshots,
            targetPkg = packageName,
            rolling24h = isRolling24h,
            todayDateKey = todayDateKey,
            nowMs = nowWall
        )
        val opensCount = (localOpens + remoteOpens).coerceAtLeast(1)
        val appMs = usageMap[packageName] ?: 0L
        val appMins = (appMs / 60000L).toInt()
        val appHrs = appMins / 60
        val appRemMins = appMins % 60
        val appFormatted = if (isRolling24h) {
            if (appHrs > 0) lsString(R.string.airlock_time_hm_24h, appHrs, appRemMins) else lsString(R.string.airlock_time_m_24h, appMins)
        } else {
            if (appHrs > 0) lsString(R.string.airlock_time_hm_today, appHrs, appRemMins) else lsString(R.string.airlock_time_m_today, appMins)
        }

        val pm = service.packageManager
        val appInfo = try { pm.getApplicationInfo(packageName, 0) } catch (_: Exception) { null }
        val overrideCat = LightspeedPreferences.getAppCategoryOverride(service, packageName)
        val catId = if (overrideCat != null && LightspeedDataBridge.DRAWER_CATEGORIES.any { it.id == overrideCat }) {
            overrideCat
        } else if (appInfo != null) {
            LightspeedAppCategorizer.categorize(appInfo, packageName, appLabel)
        } else {
            "other"
        }

        val categoryNode = LightspeedDataBridge.DRAWER_CATEGORIES.firstOrNull { it.id == catId }
        val catLabel = LightspeedDataBridge.localizedCategoryLabel(
            catId,
            categoryNode?.label ?: lsString(R.string.airlock_other_sector)
        )

        var sectorMs = 0L
        for ((pkg, ms) in usageMap) {
            val pkgAppInfo = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
            val pkgOverride = LightspeedPreferences.getAppCategoryOverride(service, pkg)
            val targetCat = if (pkgOverride != null && LightspeedDataBridge.DRAWER_CATEGORIES.any { it.id == pkgOverride }) {
                pkgOverride
            } else if (pkgAppInfo != null) {
                val lbl = try { pm.getApplicationLabel(pkgAppInfo).toString() } catch (_: Exception) { pkg }
                LightspeedAppCategorizer.categorize(pkgAppInfo, pkg, lbl)
            } else {
                "other"
            }

            if (targetCat == catId) {
                sectorMs += ms
            }
        }

        val secMins = (sectorMs / 60000L).toInt()
        val secHrs = secMins / 60
        val secRemMins = secMins % 60
        val sectorFormatted = if (isRolling24h) {
            if (secHrs > 0) lsString(R.string.airlock_time_hm_24h, secHrs, secRemMins) else lsString(R.string.airlock_time_m_24h, secMins)
        } else {
            if (secHrs > 0) lsString(R.string.airlock_time_hm_today, secHrs, secRemMins) else lsString(R.string.airlock_time_m_today, secMins)
        }

        return AirlockTelemetry(catLabel, appFormatted, sectorFormatted, opensCount)
    }
}
