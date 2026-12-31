package com.sbf.lightspeed.settings

import com.sbf.lightspeed.system.safeReloadPreferences
import com.sbf.lightspeed.system.logSwallowed

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.overrideZeroTransition
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import com.sbf.lightspeed.ui.theme.DeckTheme

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.sbf.lightspeed.system.FlightLog
import com.sbf.lightspeed.system.ShizukuGate
import java.util.function.Consumer
import rikka.shizuku.Shizuku

class CentralCommandActivity : ComponentActivity() {
    companion object {
        @Volatile
        var isActive: Boolean = false
            private set

        @Volatile
        var activeInstance: CentralCommandActivity? = null
            private set

        var isCrossWindowBlurActive by mutableStateOf(false)
            private set

        var isBoundedWindowBlurActive by mutableStateOf(false)
            private set

        internal fun updateCrossWindowBlurState(enabled: Boolean) {
            isCrossWindowBlurActive = enabled
        }

        internal fun updateBoundedWindowBlurState(bounded: Boolean) {
            isBoundedWindowBlurActive = bounded
        }

        internal fun setOverlayHostActive(active: Boolean) {
            isActive = active
        }

        internal fun updateAnyActiveWindowBlur(): Int =
            if (CentralCommandOverlayHost.isShowing()) {
                CentralCommandOverlayHost.updateLiveWindowBlur()
            } else {
                activeInstance?.updateLiveWindowBlur() ?: 0
            }

        internal fun previewAnyLiveBlurRadius(radiusPx: Int?) {
            if (CentralCommandOverlayHost.isShowing()) {
                CentralCommandOverlayHost.previewLiveBlurRadius(radiusPx)
            } else {
                activeInstance?.previewLiveBlurRadius(radiusPx)
            }
        }

        internal fun updateAnyActiveWindowOffsetY(offsetYPx: Int) {
            if (CentralCommandOverlayHost.isShowing()) {
                CentralCommandOverlayHost.updateWindowVerticalOffset(offsetYPx)
            } else {
                activeInstance?.updateWindowVerticalOffset(offsetYPx)
            }
        }

        internal fun launch(
            context: android.content.Context,
            targetTab: Int,
            targetSection: String? = null
        ) {
            val extraIntent = Intent().apply {
                if (targetTab in 0..2) putExtra("target_tab", targetTab)
                if (!targetSection.isNullOrBlank()) putExtra("target_section", targetSection)
            }
            launch(context, extraIntent)
        }

        internal fun launch(context: android.content.Context, sourceIntent: Intent? = null) {
            val launchIntent = Intent(context, CentralCommandActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
                sourceIntent?.extras?.let { putExtras(it) }
            }
            try {
                context.startActivity(
                    launchIntent,
                    com.sbf.lightspeed.system.LightspeedShortcutManager.createLaunchBundle(context)
                )
            } catch (e: Exception) {
                logSwallowed("CentralCommandActivity", "launch", e)
                try {
                    context.startActivity(launchIntent)
                } catch (fallback: Exception) {
                    logSwallowed("CentralCommandActivity", "launch.fallback", fallback)
                }
            }
        }

        internal fun updateAnyActiveWindowTransition(fraction: Float) {
            if (CentralCommandOverlayHost.isShowing()) {
                CentralCommandOverlayHost.updateWindowTransitionProgress(fraction)
            } else {
                activeInstance?.updateWindowTransitionProgress(fraction)
            }
        }
    }

    private var delegatedToOverlayHost = false
    private var pendingProxyRequestCode: Int = -1
    private val overlayProxyLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val reqCode = pendingProxyRequestCode
        pendingProxyRequestCode = -1
        if (reqCode >= 0) {
            CentralCommandOverlayHost.deliverProxyResult(reqCode, result.resultCode, result.data)
        }
        super.finish()
        overrideZeroTransition()
    }
    private var crossWindowBlurListener: Consumer<Boolean>? = null
    private var livePreviewBlurRadiusPx: Int? = null
    private var windowTransitionFraction: Float = 0f
    private var lastAppliedUseNative: Boolean? = null
    private var lastAppliedBlurRadius: Int = -1
    private var lastAppliedCornerPx: Float = -1f
    private var lastAppliedPanelW: Int = -1
    private var lastAppliedPanelH: Int = -1
    private var lastAppliedWindowDim: Float = -1f
    private var pendingRotationRunnable: Runnable? = null
    private var awaitingRotationSettle: Boolean = false
    private var outsidePressActive: Boolean = false
    private var outsideLongPressFired: Boolean = false
    private val outsideLongPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val outsideLongPressRunnable = Runnable {
        if (outsidePressActive && !isFinishing && !isDestroyed) {
            outsideLongPressFired = true
            outsidePressActive = false
            com.sbf.lightspeed.system.LightspeedHapticEngine.tick(this)
            com.sbf.lightspeed.system.LightspeedOverlayDismissCoordinator.dismissAll(this)
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        lifecycleScope.launch(Dispatchers.IO) {
            checkAndRequestShizuku()
        }
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            autoReviveServiceIfShizukuAvailable()
        }
    }

    internal fun updateLiveWindowBlur(): Int = applyWindowBlur()

    internal fun updateWindowTransitionProgress(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (kotlin.math.abs(windowTransitionFraction - clamped) < 0.005f &&
            clamped != 0f && clamped != 1f
        ) {
            return
        }
        windowTransitionFraction = clamped
        applyWindowBlur()
    }

    internal fun previewLiveBlurRadius(radiusPx: Int?) {
        val normalized = radiusPx?.coerceIn(0, 150)
        if (livePreviewBlurRadiusPx == normalized) return
        livePreviewBlurRadiusPx = normalized
        applyWindowBlur()
    }

    internal fun updateWindowVerticalOffset(offsetYPx: Int) {
        val lp = window.attributes
        if (lp.y != offsetYPx) {
            lp.y = offsetYPx
            window.attributes = lp
        }
    }

    private fun applyWindowBlur(): Int {
        val snapshot = DeckThemeManager.getSnapshot(this)
        val effectiveBlurPx = (livePreviewBlurRadiusPx ?: snapshot.windowBlurRadiusPx).coerceIn(0, 150)
        val effectiveDimAmount = (DeckThemeManager.liveBackdropOpacityOverride.value ?: snapshot.dimAmount).coerceIn(0f, 0.95f)
        val hasFallbackBackdrop = CentralCommandBackdropBlur.backdropBitmap != null
        val blurMode = BackdropBlurModeManager.getMode(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(windowManager)
            val isOpaquePanel = snapshot.panelAlpha >= 0.99f
            val useNative = !isOpaquePanel && BackdropBlurModeManager.shouldUseNativeBlur(windowManager, blurMode) && effectiveBlurPx > 0
            val useScreenshot = !isOpaquePanel && BackdropBlurModeManager.shouldUseScreenshotBlur(windowManager, blurMode) && effectiveBlurPx > 0

            isCrossWindowBlurActive = nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT
            isBoundedWindowBlurActive = useNative
            val progress = windowTransitionFraction.coerceIn(0f, 1f)
            val targetRadius = if (useNative) {
                BackdropBlurModeManager.scaleTransitionBlurRadius(effectiveBlurPx, progress)
            } else {
                0
            }

            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = window.attributes
            if (lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                window.attributes = lp
            }
            if (useNative) {
                val dm = resources.displayMetrics
                val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(windowManager, resources)
                val targetOrientation = resources.configuration.orientation
                if (awaitingRotationSettle &&
                    !BackdropBlurModeManager.boundsMatchOrientation(availW, availH, targetOrientation)
                ) {
                    return lastAppliedBlurRadius.coerceAtLeast(0)
                }
                val horizontalPadPx = (32f * dm.density).toInt()
                val verticalPadPx = (40f * dm.density).toInt()
                val panelW = ((availW - horizontalPadPx).coerceAtLeast(1) * 0.96f).toInt().coerceAtLeast(1)
                val panelH = ((availH - verticalPadPx).coerceAtLeast(1) * 0.94f).toInt().coerceAtLeast(1)
                val cornerPx = snapshot.cornerRadiusDp * dm.density
                val hasDecor = window.peekDecorView() != null
                if (!hasDecor || lastAppliedUseNative != true || panelW != lastAppliedPanelW || panelH != lastAppliedPanelH) {
                    val sizeLp = window.attributes
                    sizeLp.width = panelW
                    sizeLp.height = panelH
                    sizeLp.gravity = android.view.Gravity.CENTER
                    window.attributes = sizeLp
                    if (hasDecor) {
                        lastAppliedPanelW = panelW
                        lastAppliedPanelH = panelH
                    }
                }
                if (!hasDecor || lastAppliedUseNative != true || lastAppliedBlurRadius != targetRadius || kotlin.math.abs(lastAppliedCornerPx - cornerPx) > 0.5f) {
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                        window = window,
                        targetRadius = targetRadius,
                        cornerRadiusPx = cornerPx
                    )
                    if (hasDecor) {
                        lastAppliedBlurRadius = targetRadius
                        lastAppliedCornerPx = cornerPx
                    }
                }
                if (hasDecor) {
                    lastAppliedUseNative = true
                }
                window.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
                setFinishOnTouchOutside(false)
            } else {
                val hasDecor = window.peekDecorView() != null
                if (!hasDecor || lastAppliedUseNative != false) {
                    val resetLp = window.attributes
                    if (resetLp.y != 0) {
                        resetLp.y = 0
                        window.attributes = resetLp
                    }
                    window.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                    BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(
                        window = window,
                        targetRadius = 0
                    )
                    if (hasDecor) {
                        lastAppliedUseNative = false
                        lastAppliedBlurRadius = 0
                        lastAppliedCornerPx = 0f
                        lastAppliedPanelW = -1
                        lastAppliedPanelH = -1
                    }
                }
            }

            // Always drive WindowManager FLAG_DIM_BEHIND for Central Command's outer backdrop
            // (both bounded native blur AND Material 3 / screenshot-blur modes) so the dimmed
            // backdrop spans 100% edge-to-edge behind status bar & gesture navigation bar instead
            // of clipping inside the floating window's Compose bounds.
            val targetWindowDim = BackdropBlurModeManager.scaleTransitionDimAmount(effectiveDimAmount, progress)
            if (kotlin.math.abs(lastAppliedWindowDim - targetWindowDim) > 0.004f || targetWindowDim == 0f) {
                BackdropBlurModeManager.applyWindowDimAmount(window, targetWindowDim)
                lastAppliedWindowDim = targetWindowDim
            }
            return targetRadius
        } else {
            isCrossWindowBlurActive = false
            isBoundedWindowBlurActive = false
            val progress = windowTransitionFraction.coerceIn(0f, 1f)
            val targetWindowDim = BackdropBlurModeManager.scaleTransitionDimAmount(effectiveDimAmount, progress)
            if (kotlin.math.abs(lastAppliedWindowDim - targetWindowDim) > 0.004f || targetWindowDim == 0f) {
                BackdropBlurModeManager.applyWindowDimAmount(window, targetWindowDim)
                lastAppliedWindowDim = targetWindowDim
            }
            return 0
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val proxyRequestCode = intent.getIntExtra(CentralCommandOverlayHost.EXTRA_OVERLAY_RESULT_PROXY_CODE, -1)
        if (proxyRequestCode >= 0) {
            delegatedToOverlayHost = true
            overrideZeroTransition()
            val targetIntent = CentralCommandOverlayHost.consumePendingProxyIntent(proxyRequestCode)
            if (targetIntent == null) {
                CentralCommandOverlayHost.deliverProxyResult(proxyRequestCode, RESULT_CANCELED, null)
                super.finish()
                overrideZeroTransition()
                return
            }
            pendingProxyRequestCode = proxyRequestCode
            try {
                overlayProxyLauncher.launch(targetIntent)
            } catch (e: Exception) {
                logSwallowed("CentralCommandActivity", "overlayProxyLauncher.launch", e)
                pendingProxyRequestCode = -1
                CentralCommandOverlayHost.deliverProxyResult(proxyRequestCode, RESULT_CANCELED, null)
                super.finish()
                overrideZeroTransition()
            }
            return
        }
        // Host Central Command in a standard translucent floating Activity (TYPE_BASE_APPLICATION)
        // so Android Toasts, Samsung's native Screenshot Toolbar (long screenshots), system dialogs,
        // and TYPE_ACCESSIBILITY_OVERLAY Deflector/Sensor previews always remain unobstructed above it.
        if (CentralCommandOverlayHost.isShowing()) {
            CentralCommandOverlayHost.dismiss()
        }
        isActive = true
        activeInstance = this
        // Edge-to-edge full-screen scrim coverage: ensure the dimmed backdrop covers BOTH
        // the status bar AND navigation bar across phones and tablets (e.g. Lenovo / non-native-blur).
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        com.sbf.lightspeed.system.LightspeedPreferences.migrateLegacyPreferences(defaultPrefs())
        com.sbf.lightspeed.system.LightspeedLocaleEngine.init(this)
        overrideZeroTransition()
        CentralCommandBackdropBlur.registerHostWindow(window)
        CentralCommandBackdropBlur.prepareForCentralCommand(windowManager)

        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (e: Exception) { logSwallowed("CentralCommandActivity", "onCreate:50", e) }

        lifecycleScope.launch(Dispatchers.IO) {
            CentralCommandWarmupCoordinator.warmImmediatelyAsync(applicationContext)
            checkAndRequestShizuku()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = Consumer<Boolean> {
                applyWindowBlur()
            }
            crossWindowBlurListener = listener
            try {
                windowManager.addCrossWindowBlurEnabledListener(listener)
            } catch (e: Exception) {
                logSwallowed("CentralCommandActivity", "addCrossWindowBlurEnabledListener", e)
            }
        } else {
            isCrossWindowBlurActive = false
        }

        setContent {
            val snapshot by DeckThemeManager.snapshotFlow.collectAsState()
            val liveBackdropOverride by DeckThemeManager.liveBackdropOpacityOverride.collectAsState()
            val blurMode by BackdropBlurModeManager.modeFlow.collectAsState()
            val fallbackBitmap = CentralCommandBackdropBlur.backdropBitmap
            val blurActive = isCrossWindowBlurActive
            androidx.compose.runtime.LaunchedEffect(snapshot, liveBackdropOverride, fallbackBitmap, blurActive, blurMode) {
                applyWindowBlur()
            }

            LightspeedTheme {
                DeckTheme {
                    MainSettingsScreen()
                }
            }
        }

        val initialRadius = applyWindowBlur()
        val initialStyleId = DeckThemeManager.getStyleId(this)
        FlightLog.log(
            "central_command",
            isCrossWindowBlurActive,
            "Central Command opened: api=${Build.VERSION.SDK_INT}, crossWindowBlur=$isCrossWindowBlurActive, radius=${initialRadius}px, style=$initialStyleId"
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyWindowBlur()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val openFlightDeck = intent.getBooleanExtra(EXTRA_OPEN_FLIGHT_DECK, false)
        val openTrackpadStyles = intent.getBooleanExtra(EXTRA_OPEN_TRACKPAD_STYLES, false)
        if (openFlightDeck) {
            CentralCommandTabNavigator.triggerFlightDeck()
        }
        if (openTrackpadStyles) {
            CentralCommandTabNavigator.triggerTrackpadShowcase()
        }
        val targetTab = intent.getIntExtra("target_tab", -1)
        if (targetTab in 0..2) {
            CentralCommandTabNavigator.triggerJump(targetTab)
        }
        val isInternalNavigation = intent.hasExtra("target_section") ||
            intent.hasExtra("target_tab") ||
            openFlightDeck ||
            openTrackpadStyles
        val underlyingScreenChanged = !isActive && !isInternalNavigation
        if (underlyingScreenChanged) {
            CentralCommandBackdropBlur.onWindowHidden(false)
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val decor = window.peekDecorView()
        pendingRotationRunnable?.let { decor?.removeCallbacks(it) }
        pendingRotationRunnable = null
        val targetOrientation = newConfig.orientation
        val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(windowManager, resources)
        if (BackdropBlurModeManager.boundsMatchOrientation(availW, availH, targetOrientation)) {
            awaitingRotationSettle = false
            lastAppliedPanelW = -1
            lastAppliedPanelH = -1
            applyWindowBlur()
            decor?.alpha = 1f
            return
        }

        // Wait for WindowMetrics to finish rotating before re-laying out the bounded window so
        // TCL / Android 16 never flashes the old-orientation dimensions sideways and snaps.
        awaitingRotationSettle = true
        decor?.alpha = 0f
        var remainingFrames = 10
        val settle = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) {
                    awaitingRotationSettle = false
                    pendingRotationRunnable = null
                    return
                }
                val (w, h) = BackdropBlurModeManager.computeUsableScreenBoundsPx(windowManager, resources)
                val settled = BackdropBlurModeManager.boundsMatchOrientation(w, h, targetOrientation)
                if (settled || remainingFrames <= 0) {
                    awaitingRotationSettle = false
                    pendingRotationRunnable = null
                    lastAppliedPanelW = -1
                    lastAppliedPanelH = -1
                    applyWindowBlur()
                    decor?.postOnAnimation {
                        if (!isFinishing && !isDestroyed) {
                            decor.alpha = 1f
                        }
                    } ?: run { decor?.alpha = 1f }
                } else {
                    remainingFrames--
                    decor?.postOnAnimation(this)
                }
            }
        }
        pendingRotationRunnable = settle
        decor?.postOnAnimation(settle) ?: run {
            awaitingRotationSettle = false
            pendingRotationRunnable = null
            lastAppliedPanelW = -1
            lastAppliedPanelH = -1
            applyWindowBlur()
        }
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        if (CentralCommandBackdropBlur.backdropBitmap == null) {
            CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
                runOnUiThread { applyWindowBlur() }
            }
        }
        applyWindowBlur()
    }

    override fun onPause() {
        super.onPause()
        if (delegatedToOverlayHost) return
        isActive = false
        // Clear all preview highlights whenever settings leaves the screen — covers
        // every exit path: X button, background tap, back gesture, or an external
        // action (gesture launching another app) that kills the activity unexpectedly.
        defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, false)
            .putBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_LEFT, false)
            .putBoolean(com.sbf.lightspeed.system.bot.LightspeedBotContract.KEY_BOT_TRACKPAD_PREVIEW_RIGHT, false)
            .apply()
        com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(this)
        safeReloadPreferences()
    }

    private fun cancelOutsidePress() {
        outsidePressActive = false
        outsideLongPressFired = false
        outsideLongPressHandler.removeCallbacks(outsideLongPressRunnable)
    }

    private fun handleBoundedOutsideTouch(ev: android.view.MotionEvent): Boolean {
        val decor = window.peekDecorView() ?: return false
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_OUTSIDE -> {
                cancelOutsidePress()
                onBackPressedDispatcher.onBackPressed()
                return true
            }
            android.view.MotionEvent.ACTION_DOWN -> {
                if (BackdropBlurModeManager.isOutsideWindowTouch(
                        actionMasked = ev.actionMasked,
                        x = ev.x,
                        y = ev.y,
                        viewWidth = decor.width,
                        viewHeight = decor.height,
                        slopPx = 0
                    )
                ) {
                    outsidePressActive = true
                    outsideLongPressFired = false
                    outsideLongPressHandler.removeCallbacks(outsideLongPressRunnable)
                    outsideLongPressHandler.postDelayed(
                        outsideLongPressRunnable,
                        android.view.ViewConfiguration.getLongPressTimeout().toLong()
                    )
                    return true
                }
            }
            android.view.MotionEvent.ACTION_UP -> {
                if (outsidePressActive) {
                    val alreadyLongPressed = outsideLongPressFired
                    cancelOutsidePress()
                    if (!alreadyLongPressed) {
                        onBackPressedDispatcher.onBackPressed()
                    }
                    return true
                }
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                if (outsidePressActive || outsideLongPressFired) {
                    cancelOutsidePress()
                    return true
                }
            }
        }
        return false
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        if (ev != null && isBoundedWindowBlurActive && handleBoundedOutsideTouch(ev)) {
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean {
        if (event != null && isBoundedWindowBlurActive && handleBoundedOutsideTouch(event)) {
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun finish() {
        cancelOutsidePress()
        awaitingRotationSettle = false
        pendingRotationRunnable?.let { window.peekDecorView()?.removeCallbacks(it) }
        pendingRotationRunnable = null
        windowTransitionFraction = 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = window.attributes
            if (lp != null && lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                window.attributes = lp
            }
            BackdropBlurModeManager.applyBoundedWindowBackgroundBlur(window, targetRadius = 0)
        }
        BackdropBlurModeManager.applyWindowDimAmount(window, 0f)
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }

    override fun onDestroy() {
        awaitingRotationSettle = false
        pendingRotationRunnable?.let { window.peekDecorView()?.removeCallbacks(it) }
        pendingRotationRunnable = null
        super.onDestroy()
        if (delegatedToOverlayHost) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                try {
                    windowManager.removeCrossWindowBlurEnabledListener(listener)
                } catch (e: Exception) {
                    logSwallowed("CentralCommandActivity", "removeCrossWindowBlurEnabledListener", e)
                }
            }
            crossWindowBlurListener = null
        }
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (e: Exception) { logSwallowed("CentralCommandActivity", "onDestroy:120", e) }
        com.sbf.lightspeed.system.LightspeedIconManager.temporaryPickerCache.clear()
        com.sbf.lightspeed.system.LightspeedShortcutManager.temporaryPickerCache.clear()
        CentralCommandBackdropBlur.unregisterHostWindow(window)
        CentralCommandBackdropBlur.onWindowHidden(isChangingConfigurations)
        if (activeInstance === this) {
            activeInstance = null
        }
        if (!CentralCommandOverlayHost.isShowing()) {
            isActive = false
        }
    }

    private fun checkAndRequestShizuku() {
        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                ShizukuGate.requestIfAllowed()
                } else {
                    autoReviveServiceIfShizukuAvailable()
                }
            }
        } catch (e: Exception) { logSwallowed("CentralCommandActivity", "checkAndRequestShizuku:135", e) }
    }

    private fun autoReviveServiceIfShizukuAvailable() {
        if (LightspeedAccessibilityService.instance == null || !com.sbf.lightspeed.system.LightspeedWatchdogEngine.isAccessibilityServiceEnabled(this)) {
            lifecycleScope.launch(Dispatchers.IO) {
                com.sbf.lightspeed.system.LightspeedWatchdogEngine.reviveAccessibilityService(this@CentralCommandActivity)
            }
        }
    }
}
