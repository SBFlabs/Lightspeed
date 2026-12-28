package com.sbf.lightspeed.settings

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import java.util.concurrent.ConcurrentHashMap
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.FlightLog
import com.sbf.lightspeed.system.LightspeedIconManager
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.LightspeedWatchdogEngine
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.ShizukuGate
import com.sbf.lightspeed.system.LightspeedHudWindowHost
import com.sbf.lightspeed.system.bot.LightspeedBotContract
import com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.safeReloadPreferences
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.util.function.Consumer

/**
 * Hosts Central Command inside a bounded `TYPE_ACCESSIBILITY_OVERLAY` [Dialog] when
 * [LightspeedAccessibilityService] is active so `Window.setBackgroundBlurRadius` composites
 * cleanly on Android 16+ devices (e.g. TCL) where Activity windows do not blur.
 */
object CentralCommandOverlayHost {

    internal const val EXTRA_OVERLAY_RESULT_PROXY_CODE = "extra_overlay_result_proxy_code"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val zOrderGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private val pendingProxyIntents = ConcurrentHashMap<Int, Intent>()
    private var hiddenForProxyResult: Boolean = false
    private var hiddenForSystemPermission: Boolean = false
    private var dialog: Dialog? = null
    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var hostService: AccessibilityService? = null
    private var crossWindowBlurListener: Consumer<Boolean>? = null

    private var livePreviewBlurRadiusPx: Int? = null
    private var windowTransitionFraction: Float = 0f
    private var lastAppliedUseNative: Boolean? = null
    private var lastAppliedBlurRadius: Int = -1
    private var lastAppliedCornerPx: Float = -1f
    private var lastAppliedPanelW: Int = -1
    private var lastAppliedPanelH: Int = -1
    private var lastAppliedWindowDim: Float = -1f
    private var activeLaunchIntent: Intent? = null

    private val overlayActivityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?
        ) {
            val service = hostService
            if (service == null) {
                dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                return
            }
            val targetIntent = try {
                contract.createIntent(service, input)
            } catch (e: Exception) {
                logSwallowed("CentralCommandOverlayHost", "onLaunch.createIntent", e)
                dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                return
            }
            pendingProxyIntents[requestCode] = targetIntent
            mainHandler.post {
                val dlg = dialog
                if (dlg != null && dlg.isShowing) {
                    hiddenForProxyResult = true
                    clearNativeBlurImmediately(dlg.window)
                    try {
                        dlg.hide()
                    } catch (e: Exception) {
                        logSwallowed("CentralCommandOverlayHost", "onLaunch.hideDialog", e)
                    }
                }
                try {
                    val proxyIntent = Intent(service, CentralCommandActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(EXTRA_OVERLAY_RESULT_PROXY_CODE, requestCode)
                    }
                    service.startActivity(proxyIntent)
                } catch (e: Exception) {
                    logSwallowed("CentralCommandOverlayHost", "onLaunch.startProxy", e)
                    pendingProxyIntents.remove(requestCode)
                    restoreAfterProxyResult()
                    dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                }
            }
        }
    }

    private val overlayActivityResultOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry
            get() = overlayActivityResultRegistry
    }

    internal fun consumePendingProxyIntent(requestCode: Int): Intent? =
        pendingProxyIntents.remove(requestCode)

    internal fun deliverProxyResult(requestCode: Int, resultCode: Int, data: Intent?) {
        mainHandler.post {
            restoreAfterProxyResult()
            overlayActivityResultRegistry.dispatchResult(requestCode, resultCode, data)
        }
    }

    private fun restoreAfterProxyResult() {
        if (!hiddenForProxyResult) return
        hiddenForProxyResult = false
        val dlg = dialog ?: return
        try {
            if (!dlg.isShowing) {
                windowTransitionFraction = 1f
                dlg.show()
                resetAppliedWindowCache()
                applyWindowBlur()
            }
        } catch (e: Exception) {
            logSwallowed("CentralCommandOverlayHost", "restoreAfterProxyResult", e)
        }
    }

    fun isShowing(): Boolean = composeView != null && (dialog?.isShowing == true || hiddenForProxyResult || hiddenForSystemPermission)

    internal fun currentZOrderGeneration(): Int = zOrderGeneration.get()

    internal fun onConfigurationChanged() {
        mainHandler.post {
            if (!isShowing()) return@post
            val svc = hostService ?: return@post
            val wm = windowManager ?: return@post
            val decor = dialog?.window?.peekDecorView()
            val targetOrientation = svc.resources.configuration.orientation
            val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, svc.resources)
            if (BackdropBlurModeManager.boundsMatchOrientation(availW, availH, targetOrientation)) {
                resetAppliedWindowCache()
                applyWindowBlur()
                decor?.alpha = 1f
                return@post
            }
            decor?.alpha = 0f
            var remaining = 8
            val settle = object : Runnable {
                override fun run() {
                    if (!isShowing()) return
                    val (w, h) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, svc.resources)
                    if (BackdropBlurModeManager.boundsMatchOrientation(w, h, targetOrientation) || remaining <= 0) {
                        resetAppliedWindowCache()
                        applyWindowBlur()
                        decor?.postOnAnimation { decor.alpha = 1f } ?: run { decor?.alpha = 1f }
                    } else {
                        remaining--
                        decor?.postOnAnimation(this) ?: mainHandler.postDelayed(this, 16L)
                    }
                }
            }
            decor?.postOnAnimation(settle) ?: mainHandler.postDelayed(settle, 16L)
        }
    }

    internal fun hideForSystemPermissionDialog() {
        mainHandler.post {
            val dlg = dialog ?: return@post
            if (dlg.isShowing) {
                hiddenForSystemPermission = true
                clearNativeBlurImmediately(dlg.window)
                try {
                    dlg.hide()
                } catch (e: Exception) {
                    logSwallowed("CentralCommandOverlayHost", "hideForSystemPermissionDialog", e)
                }
            }
        }
    }

    internal fun restoreAfterSystemPermissionDialog() {
        mainHandler.post {
            if (!hiddenForSystemPermission) return@post
            hiddenForSystemPermission = false
            val dlg = dialog ?: return@post
            try {
                if (!dlg.isShowing) {
                    windowTransitionFraction = 1f
                    dlg.show()
                    zOrderGeneration.incrementAndGet()
                    resetAppliedWindowCache()
                    applyWindowBlur()
                }
            } catch (e: Exception) {
                logSwallowed("CentralCommandOverlayHost", "restoreAfterSystemPermissionDialog", e)
            }
        }
    }

    internal fun updateLiveWindowBlur(): Int {
        if (!isShowing()) return 0
        return applyWindowBlur()
    }

    internal fun updateWindowTransitionProgress(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (kotlin.math.abs(windowTransitionFraction - clamped) < 0.005f &&
            clamped != 0f && clamped != 1f
        ) {
            return
        }
        windowTransitionFraction = clamped
        if (isShowing()) {
            applyWindowBlur()
        }
    }

    internal fun previewLiveBlurRadius(radiusPx: Int?) {
        val normalized = radiusPx?.coerceIn(0, 150)
        if (livePreviewBlurRadiusPx == normalized) return
        livePreviewBlurRadiusPx = normalized
        if (isShowing()) {
            applyWindowBlur()
        }
    }

    internal fun updateWindowVerticalOffset(offsetYPx: Int) {
        val win = dialog?.window ?: return
        val lp = win.attributes
        if (lp.y != offsetYPx) {
            lp.y = offsetYPx
            win.attributes = lp
        }
    }

    fun show(service: AccessibilityService, launchIntent: Intent? = null) {
        mainHandler.post {
            if (isShowing()) {
                launchIntent?.let { handleNewIntent(it) }
                return@post
            }

            val wm = service.getSystemService(WindowManager::class.java) ?: return@post
            hostService = service
            windowManager = wm
            activeLaunchIntent = launchIntent
            windowTransitionFraction = 0f
            resetAppliedWindowCache()

            LightspeedPreferences.migrateLegacyPreferences(service.defaultPrefs())
            LightspeedLocaleEngine.init(service)

            val view = ComposeView(service)
            val owner = OverlayLifecycleOwner()
            owner.attachToView(view)
            owner.onCreate()
            owner.onStart()
            owner.onResume()
            lifecycleOwner = owner

            val backOwner = object : OnBackPressedDispatcherOwner {
                override val lifecycle: Lifecycle get() = owner.lifecycle
                override val onBackPressedDispatcher: OnBackPressedDispatcher =
                    OnBackPressedDispatcher { dismiss() }
            }

            val dlg = LightspeedHudWindowHost.createAccessibilityOverlayDialog(
                context = service,
                contentView = view,
                touchable = true,
                onTouchOutside = {
                    backOwner.onBackPressedDispatcher.onBackPressed()
                    true
                }
            )
            dlg.window?.let { win ->
                owner.attachToView(win.decorView)
                win.clearFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                )
                win.addFlags(
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                )
                @Suppress("DEPRECATION")
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            dlg.setCancelable(true)
            dlg.setCanceledOnTouchOutside(false)
            dlg.setOnCancelListener { backOwner.onBackPressedDispatcher.onBackPressed() }
            dlg.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    backOwner.onBackPressedDispatcher.onBackPressed()
                    true
                } else {
                    false
                }
            }

            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            view.setContent {
                val snapshot by DeckThemeManager.snapshotFlow.collectAsState()
                val liveBackdropOverride by DeckThemeManager.liveBackdropOpacityOverride.collectAsState()
                val blurMode by BackdropBlurModeManager.modeFlow.collectAsState()
                val fallbackBitmap = CentralCommandBackdropBlur.backdropBitmap
                val blurActive = CentralCommandActivity.isCrossWindowBlurActive
                LaunchedEffect(snapshot, liveBackdropOverride, fallbackBitmap, blurActive, blurMode) {
                    applyWindowBlur()
                }

                CompositionLocalProvider(
                    LocalHostOwnsWindowBlur provides true,
                    LocalOnBackPressedDispatcherOwner provides backOwner,
                    LocalViewModelStoreOwner provides owner,
                    LocalActivityResultRegistryOwner provides overlayActivityResultOwner
                ) {
                    LightspeedTheme {
                        DeckTheme {
                            MainSettingsScreen(
                                launchIntent = activeLaunchIntent,
                                onDismissHost = { dismiss() }
                            )
                        }
                    }
                }
            }
            composeView = view
            dialog = dlg

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = Consumer<Boolean> { applyWindowBlur() }
                crossWindowBlurListener = listener
                try {
                    wm.addCrossWindowBlurEnabledListener(listener)
                } catch (e: Exception) {
                    logSwallowed("CentralCommandOverlayHost", "addCrossWindowBlurEnabledListener", e)
                }
            }

            // Capture screenshot backdrop BEFORE showing the Central Command Dialog on screenshot-blur
            // devices (Samsung Mali / Infinix) so the screen NEVER darkens first while Central Command waits.
            CentralCommandBackdropBlur.prepareForCentralCommand(
                windowManager = wm,
                hideActiveHosts = false
            ) {
                mainHandler.post {
                    if (dialog !== dlg || composeView !== view) return@post
                    dlg.window?.let { CentralCommandBackdropBlur.registerHostWindow(it) }
                    val initialRadius = applyWindowBlur()
                    val initialStyleId = DeckThemeManager.getStyleId(service)
                    CentralCommandActivity.setOverlayHostActive(true)
                    FlightLog.log(
                        "central_command",
                        CentralCommandActivity.isCrossWindowBlurActive,
                        "Central Command overlay opened: api=${Build.VERSION.SDK_INT}, crossWindowBlur=${CentralCommandActivity.isCrossWindowBlurActive}, radius=${initialRadius}px, style=$initialStyleId"
                    )

                    try {
                        dlg.show()
                        zOrderGeneration.incrementAndGet()
                    } catch (e: Exception) {
                        logSwallowed("CentralCommandOverlayHost", "show.dialog", e)
                        dismiss()
                        return@post
                    }

                    dlg.window?.let { BackdropBlurModeManager.invalidateAppliedBlurState(it) }
                    resetAppliedWindowCache()
                    applyWindowBlur()

                    owner.lifecycleScope.launch(Dispatchers.IO) {
                        CentralCommandWarmupCoordinator.warmImmediatelyAsync(service.applicationContext)
                        checkAndRequestShizuku(service)
                    }
                }
            }
        }
    }

    private fun handleNewIntent(intent: Intent) {
        activeLaunchIntent = intent
        if (GuidebookSessionMemory.consumeOpenOnLaunch()) {
            CentralCommandTabNavigator.triggerOpenGuidebook()
        }
        val openFlightDeck = intent.getBooleanExtra(EXTRA_OPEN_FLIGHT_DECK, false)
        val openTrackpadStyles = intent.getBooleanExtra(EXTRA_OPEN_TRACKPAD_STYLES, false)
        if (openFlightDeck) {
            CentralCommandTabNavigator.triggerFlightDeck()
        }
        if (openTrackpadStyles) {
            CentralCommandTabNavigator.triggerTrackpadShowcase()
        }
        val targetTab = intent.getIntExtra("target_tab", -1)
        val targetSection = intent.getStringExtra("target_section")
        if (!targetSection.isNullOrBlank()) {
            CentralCommandTabNavigator.triggerSectionJump(
                if (targetTab in 0..2) targetTab else 1,
                targetSection
            )
        } else if (targetTab in 0..2) {
            CentralCommandTabNavigator.triggerSectionJump(targetTab, null)
        }
    }

    private fun applyWindowBlur(): Int {
        val service = hostService ?: return 0
        val win = dialog?.window ?: return 0
        val wm = windowManager ?: return 0
        val snapshot = DeckThemeManager.getSnapshot(service)
        val effectiveBlurPx = (livePreviewBlurRadiusPx ?: snapshot.windowBlurRadiusPx).coerceIn(0, 150)
        val effectiveDimAmount = (DeckThemeManager.liveBackdropOpacityOverride.value ?: snapshot.dimAmount).coerceIn(0f, 0.95f)
        val hasFallbackBackdrop = CentralCommandBackdropBlur.backdropBitmap != null
        val blurMode = BackdropBlurModeManager.getMode(service)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(wm)
            val isOpaquePanel = snapshot.panelAlpha >= 0.99f
            val useNative = !isOpaquePanel && BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) && effectiveBlurPx > 0
            val useScreenshot = !isOpaquePanel && BackdropBlurModeManager.shouldUseScreenshotBlur(wm, blurMode) && effectiveBlurPx > 0

            CentralCommandActivity.updateCrossWindowBlurState(nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT)
            CentralCommandActivity.updateBoundedWindowBlurState(useNative)
            val progress = windowTransitionFraction.coerceIn(0f, 1f)
            val targetRadius = if (useNative) {
                BackdropBlurModeManager.scaleTransitionBlurRadius(effectiveBlurPx, progress)
            } else {
                0
            }

            win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = win.attributes
            if (lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                win.attributes = lp
            }

            if (useNative) {
                val dm = service.resources.displayMetrics
                val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, service.resources)
                val horizontalPadPx = (32f * dm.density).toInt()
                val verticalPadPx = (40f * dm.density).toInt()
                val panelW = ((availW - horizontalPadPx).coerceAtLeast(1) * 0.96f).toInt().coerceAtLeast(1)
                val panelH = ((availH - verticalPadPx).coerceAtLeast(1) * 0.94f).toInt().coerceAtLeast(1)
                val cornerPx = snapshot.cornerRadiusDp * dm.density

                if (lastAppliedUseNative != true || panelW != lastAppliedPanelW || panelH != lastAppliedPanelH) {
                    win.setLayout(panelW, panelH)
                    win.setGravity(Gravity.CENTER)
                    lastAppliedPanelW = panelW
                    lastAppliedPanelH = panelH
                }
                if (lastAppliedUseNative != true || lastAppliedBlurRadius != targetRadius || kotlin.math.abs(lastAppliedCornerPx - cornerPx) > 0.5f) {
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                        window = win,
                        targetRadius = targetRadius,
                        cornerRadiusPx = cornerPx
                    )
                    lastAppliedBlurRadius = targetRadius
                    lastAppliedCornerPx = cornerPx
                }
                lastAppliedUseNative = true
            } else {
                if (lastAppliedUseNative != false) {
                    val resetLp = win.attributes
                    if (resetLp.y != 0) {
                        resetLp.y = 0
                        win.attributes = resetLp
                    }
                    win.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                    win.setGravity(Gravity.CENTER)
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                        window = win,
                        targetRadius = 0
                    )
                    lastAppliedUseNative = false
                    lastAppliedBlurRadius = 0
                    lastAppliedCornerPx = 0f
                    lastAppliedPanelW = -1
                    lastAppliedPanelH = -1
                }
            }

            // Only dim at the WindowManager level when bounded native blur is active (no Compose outer scrim),
            // ramping in lockstep with the panel open/close transition so neither blur nor dim pops early or lingers.
            val targetWindowDim = if (useNative) {
                BackdropBlurModeManager.scaleTransitionDimAmount(effectiveDimAmount, progress)
            } else {
                0f
            }
            if (kotlin.math.abs(lastAppliedWindowDim - targetWindowDim) > 0.004f || targetWindowDim == 0f) {
                BackdropBlurModeManager.applyWindowDimAmount(win, targetWindowDim)
                lastAppliedWindowDim = targetWindowDim
            }
            return targetRadius
        } else {
            CentralCommandActivity.updateCrossWindowBlurState(false)
            CentralCommandActivity.updateBoundedWindowBlurState(false)
            BackdropBlurModeManager.applyWindowDimAmount(win, 0f)
            return 0
        }
    }

    fun dismiss() {
        mainHandler.post {
            val service = hostService
            val wm = windowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                crossWindowBlurListener?.let { listener ->
                    try {
                        wm?.removeCrossWindowBlurEnabledListener(listener)
                    } catch (e: Exception) {
                        logSwallowed("CentralCommandOverlayHost", "removeCrossWindowBlurEnabledListener", e)
                    }
                }
                crossWindowBlurListener = null
            }

            if (service != null) {
                service.defaultPrefs().edit()
                    .putBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
                    .putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, false)
                    .putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, false)
                    .putBoolean(LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_LEFT, false)
                    .putBoolean(LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_RIGHT, false)
                    .apply()
                LightspeedBotTrackpadOverlay.reload(service)
                safeReloadPreferences()
            }

            val dlg = dialog
            dialog = null
            dlg?.window?.let { win ->
                clearNativeBlurImmediately(win)
                CentralCommandBackdropBlur.unregisterHostWindow(win)
            }
            composeView?.let { view ->
                try {
                    lifecycleOwner?.onPause()
                    lifecycleOwner?.onStop()
                    lifecycleOwner?.onDestroy()
                    lifecycleOwner = null
                    view.setContent {}
                } catch (e: Exception) {
                    logSwallowed("CentralCommandOverlayHost", "dismiss.composeView", e)
                }
            }
            composeView = null
            try {
                dlg?.dismiss()
            } catch (e: Exception) {
                logSwallowed("CentralCommandOverlayHost", "dismiss.dialog", e)
            }

            LightspeedIconManager.temporaryPickerCache.clear()
            LightspeedShortcutManager.temporaryPickerCache.clear()
            CentralCommandBackdropBlur.onWindowHidden(false)
            CentralCommandActivity.setOverlayHostActive(false)
            CentralCommandActivity.updateBoundedWindowBlurState(false)
            pendingProxyIntents.clear()
            hiddenForProxyResult = false
            hiddenForSystemPermission = false
            livePreviewBlurRadiusPx = null
            windowTransitionFraction = 0f
            activeLaunchIntent = null
            hostService = null
            windowManager = null
            resetAppliedWindowCache()
        }
    }

    private fun clearNativeBlurImmediately(win: android.view.Window?) {
        if (win == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = win.attributes
            if (lp != null && lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                win.attributes = lp
            }
            BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(win, targetRadius = 0)
        }
        BackdropBlurModeManager.applyWindowDimAmount(win, 0f)
        lastAppliedBlurRadius = 0
        lastAppliedWindowDim = 0f
    }

    private fun resetAppliedWindowCache() {
        lastAppliedUseNative = null
        lastAppliedBlurRadius = -1
        lastAppliedCornerPx = -1f
        lastAppliedPanelW = -1
        lastAppliedPanelH = -1
        lastAppliedWindowDim = -1f
    }

    private fun checkAndRequestShizuku(service: AccessibilityService) {
        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    ShizukuGate.requestIfAllowed()
                } else if (LightspeedAccessibilityService.instance == null || !LightspeedWatchdogEngine.isAccessibilityServiceEnabled(service)) {
                    LightspeedWatchdogEngine.reviveAccessibilityService(service)
                }
            }
        } catch (e: Exception) {
            logSwallowed("CentralCommandOverlayHost", "checkAndRequestShizuku", e)
        }
    }
}
