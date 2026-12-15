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
    private var lastAppliedUseNative: Boolean? = null
    private var lastAppliedBlurRadius: Int = -1
    private var lastAppliedCornerPx: Float = -1f
    private var lastAppliedPanelW: Int = -1
    private var lastAppliedPanelH: Int = -1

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
            val useNative = BackdropBlurModeManager.shouldUseNativeBlur(windowManager, blurMode) && effectiveBlurPx > 0
            val useScreenshot = BackdropBlurModeManager.shouldUseScreenshotBlur(windowManager, blurMode) && effectiveBlurPx > 0

            isCrossWindowBlurActive = nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT
            isBoundedWindowBlurActive = useNative
            val targetRadius = if (useNative) effectiveBlurPx else 0

            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val lp = window.attributes
            if (lp.blurBehindRadius != 0) {
                lp.blurBehindRadius = 0
                window.attributes = lp
            }
            if (useNative) {
                val dm = resources.displayMetrics
                val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(windowManager, resources)
                val horizontalPadPx = (32f * dm.density).toInt()
                val verticalPadPx = (40f * dm.density).toInt()
                val panelW = ((availW - horizontalPadPx).coerceAtLeast(1) * 0.96f).toInt().coerceAtLeast(1)
                val panelH = ((availH - verticalPadPx).coerceAtLeast(1) * 0.94f).toInt().coerceAtLeast(1)
                val cornerPx = snapshot.cornerRadiusDp * dm.density
                val hasDecor = window.peekDecorView() != null
                if (!hasDecor || lastAppliedUseNative != true || panelW != lastAppliedPanelW || panelH != lastAppliedPanelH) {
                    window.setLayout(panelW, panelH)
                    window.setGravity(android.view.Gravity.CENTER)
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
                setFinishOnTouchOutside(true)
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

            // When fallback screenshot blur is active inside our window, keep window dim at 0
            // so the OS does not dim behind our own blurred screenshot layer (MainSettingsScreen
            // renders the exact live backdropOpacity scrim directly above the window).
            val targetWindowDim = if (useScreenshot && hasFallbackBackdrop) 0f else effectiveDimAmount
            BackdropBlurModeManager.applyWindowDimAmount(window, targetWindowDim)
            return targetRadius
        } else {
            isCrossWindowBlurActive = false
            isBoundedWindowBlurActive = false
            BackdropBlurModeManager.applyWindowDimAmount(window, effectiveDimAmount)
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
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegatedToOverlayHost = true
            CentralCommandOverlayHost.show(activeService, intent)
            super.finish()
            overrideZeroTransition()
            return
        }
        isActive = true
        activeInstance = this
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
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegatedToOverlayHost = true
            CentralCommandOverlayHost.show(activeService, intent)
            super.finish()
            overrideZeroTransition()
            return
        }
        val openFlightDeck = intent.getBooleanExtra(EXTRA_OPEN_FLIGHT_DECK, false)
        val openTrackpadStyles = intent.getBooleanExtra(EXTRA_OPEN_TRACKPAD_STYLES, false)
        if (openFlightDeck) {
            CentralCommandTabNavigator.triggerFlightDeck()
        }
        if (openTrackpadStyles) {
            CentralCommandTabNavigator.triggerTrackpadShowcase()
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

    override fun finish() {
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }

    override fun onDestroy() {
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
