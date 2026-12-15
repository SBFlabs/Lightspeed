package com.sbf.lightspeed

import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.safeReloadPreferences

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import com.sbf.lightspeed.settings.BackdropBlurMode
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.CentralCommandActivity
import com.sbf.lightspeed.settings.CentralCommandBackdropBlur
import com.sbf.lightspeed.settings.CentralCommandOverlayHost
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.settings.MainSettingsScreen
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import rikka.shizuku.Shizuku
import com.sbf.lightspeed.system.ShizukuGate

class MainActivity : ComponentActivity() {

    private var delegatedToOverlayHost = false
    private var lastAppliedUseNative: Boolean? = null
    private var lastAppliedBlurRadius: Int = -1
    private var lastAppliedCornerPx: Float = -1f
    private var lastAppliedPanelW: Int = -1
    private var lastAppliedPanelH: Int = -1

    private val notifPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { _ ->
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null && !delegatedToOverlayHost) {
            delegateToOverlayHost(activeService, intent)
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        checkAndRequest()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            autoReviveServiceIfShizukuAvailable()
        }
    }

    private fun delegateToOverlayHost(service: LightspeedAccessibilityService, launchIntent: Intent?) {
        delegatedToOverlayHost = true
        val appCtx = applicationContext
        com.sbf.lightspeed.system.LightspeedShortcutManager.purgeCorruptedIcons(appCtx)
        CoroutineScope(Dispatchers.Default).launch {
            LightspeedToggleActivity.updateDynamicShortcuts(appCtx)
        }
        CentralCommandOverlayHost.show(service, launchIntent)
        super.finish()
        overrideZeroTransition()
    }

    private fun applyBoundedWindowBlur() {
        val snapshot = DeckThemeManager.getSnapshot(this)
        val effectiveBlurPx = snapshot.windowBlurRadiusPx.coerceIn(0, 150)
        val effectiveDimAmount = (DeckThemeManager.liveBackdropOpacityOverride.value ?: snapshot.dimAmount).coerceIn(0f, 0.95f)
        val fallbackBitmap = CentralCommandBackdropBlur.backdropBitmap
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val activeBlurMode = BackdropBlurModeManager.getMode(this)
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(windowManager)
            val useNative = BackdropBlurModeManager.shouldUseNativeBlur(windowManager, activeBlurMode) &&
                effectiveBlurPx > 0
            val useScreenshot = BackdropBlurModeManager.shouldUseScreenshotBlur(windowManager, activeBlurMode) &&
                effectiveBlurPx > 0

            CentralCommandActivity.updateCrossWindowBlurState(nativeSupported && activeBlurMode != BackdropBlurMode.SCREENSHOT)
            CentralCommandActivity.updateBoundedWindowBlurState(useNative)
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
                    window.setGravity(Gravity.CENTER)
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

            val targetDim = if (useScreenshot && fallbackBitmap != null) 0f else effectiveDimAmount
            BackdropBlurModeManager.applyWindowDimAmount(window, targetDim)
        } else {
            CentralCommandActivity.updateCrossWindowBlurState(false)
            CentralCommandActivity.updateBoundedWindowBlurState(false)
            BackdropBlurModeManager.applyWindowDimAmount(window, effectiveDimAmount)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val needsNotifPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null && !needsNotifPerm) {
            delegateToOverlayHost(activeService, intent)
            return
        }

        overrideZeroTransition()
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        CentralCommandBackdropBlur.registerHostWindow(window)
        CentralCommandBackdropBlur.prepareForCentralCommand(windowManager)

        // 1. Request Notification permission on Android 13+ only once Accessibility Core is active
        //    so Day-1 fresh installs are never ambushed by a cold OS dialog over Welcome / Core Setup.
        if (needsNotifPerm && activeService != null) {
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (e: Exception) { logSwallowed("MainActivity", "onCreate:59", e) }

        checkAndRequest()
        com.sbf.lightspeed.system.LightspeedShortcutManager.purgeCorruptedIcons(this)
        lifecycleScope.launch(Dispatchers.Default) {
            LightspeedToggleActivity.updateDynamicShortcuts(this@MainActivity)
        }

        setContent {
            val snapshot = DeckThemeManager.snapshotFlow.collectAsState().value
            val liveBackdropOverride = DeckThemeManager.liveBackdropOpacityOverride.collectAsState().value
            val blurMode = BackdropBlurModeManager.modeFlow.collectAsState().value
            val fallbackBitmap = CentralCommandBackdropBlur.backdropBitmap
            androidx.compose.runtime.LaunchedEffect(snapshot, liveBackdropOverride, fallbackBitmap, blurMode) {
                applyBoundedWindowBlur()
            }

            LightspeedTheme {
                DeckTheme {
                    MainSettingsScreen()
                }
            }
        }

        applyBoundedWindowBlur()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegateToOverlayHost(activeService, intent)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !delegatedToOverlayHost) {
            applyBoundedWindowBlur()
        }
    }

    override fun onResume() {
        super.onResume()
        if (delegatedToOverlayHost) return
        if (CentralCommandBackdropBlur.backdropBitmap == null) {
            CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
                runOnUiThread { applyBoundedWindowBlur() }
            }
        }
        applyBoundedWindowBlur()
        checkAndRequest()
    }

    override fun onPause() {
        super.onPause()
        if (delegatedToOverlayHost) return
        defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
            .putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, false)
            .apply()
        safeReloadPreferences()
    }

    private fun checkAndRequest() {
        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                ShizukuGate.requestIfAllowed()
                } else {
                    autoReviveServiceIfShizukuAvailable()
                }
            }
        } catch (e: Exception) { logSwallowed("MainActivity", "checkAndRequest:116", e) }
    }

    private fun autoReviveServiceIfShizukuAvailable() {
        if (LightspeedAccessibilityService.instance == null || !com.sbf.lightspeed.system.LightspeedWatchdogEngine.isAccessibilityServiceEnabled(this)) {
            lifecycleScope.launch(Dispatchers.IO) {
                com.sbf.lightspeed.system.LightspeedWatchdogEngine.reviveAccessibilityService(this@MainActivity)
            }
        }
    }

    override fun finish() {
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (delegatedToOverlayHost) return
        CentralCommandBackdropBlur.unregisterHostWindow(window)
        CentralCommandBackdropBlur.onWindowHidden(isChangingConfigurations)
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (e: Exception) { logSwallowed("MainActivity", "onDestroy:138", e) }
    }
}
