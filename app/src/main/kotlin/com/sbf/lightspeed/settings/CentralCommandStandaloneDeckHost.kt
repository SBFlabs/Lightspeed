package com.sbf.lightspeed.settings

import android.accessibilityservice.AccessibilityService
import android.app.Dialog
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.sbf.lightspeed.system.LightspeedHudWindowHost
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * Standalone floating Central Command sub-decks that can be launched directly from
 * Status Bar sensor gestures, Cockpit Gear Sets, or shortcuts without opening full Central Command.
 */
enum class CentralCommandStandaloneDeck {
    CORE_WATCHDOG,
    PERIMETER_WATCHDOG,
    BATTERY_EXEMPTION
}

/**
 * Hosts standalone Central Command floating decks (`Flight Control Deck / Core Watchdog`,
 * `Perimeter Watchdog`, `Battery Exemption`) inside a single bounded `TYPE_ACCESSIBILITY_OVERLAY`
 * [Dialog] when [com.sbf.lightspeed.LightspeedAccessibilityService] is active.
 *
 * Guarantees identical bounded floating geometry and frame-1 native blur (`Window.setBackgroundBlurRadius`)
 * across all Android 12–16+ devices without ever falling back to full-screen `FLAG_BLUR_BEHIND`.
 */
object CentralCommandStandaloneDeckHost {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var dialog: Dialog? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var hostService: AccessibilityService? = null
    private var windowManager: WindowManager? = null
    private var crossWindowBlurListener: Consumer<Boolean>? = null
    private var activeDeck: CentralCommandStandaloneDeck? = null

    fun isShowing(): Boolean = composeView != null && dialog?.isShowing == true

    fun show(service: AccessibilityService, deck: CentralCommandStandaloneDeck) {
        mainHandler.post {
            if (isShowing()) {
                if (activeDeck == deck) return@post
                dismissInternal()
            }

            val wm = service.getSystemService(WindowManager::class.java) ?: return@post
            hostService = service
            windowManager = wm
            activeDeck = deck

            LightspeedPreferences.migrateLegacyPreferences(service.defaultPrefs())
            LightspeedLocaleEngine.init(service)
            BackdropBlurModeManager.getMode(service)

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
                touchable = true
            )
            dlg.window?.let { win ->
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
            dlg.setCanceledOnTouchOutside(true)
            dlg.setOnCancelListener { dismiss() }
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
                val blurMode by BackdropBlurModeManager.modeFlow.collectAsState()
                val fallbackBitmap = CentralCommandBackdropBlur.backdropBitmap
                LaunchedEffect(snapshot, blurMode, fallbackBitmap) {
                    applyWindowLayoutAndBlur()
                }

                CompositionLocalProvider(
                    LocalDeckDialogWindow provides dlg.window,
                    LocalHostOwnsWindowBlur provides true,
                    LocalOnBackPressedDispatcherOwner provides backOwner,
                    LocalViewModelStoreOwner provides owner
                ) {
                    LightspeedTheme(forceDark = true) {
                        DeckTheme {
                            when (deck) {
                                CentralCommandStandaloneDeck.CORE_WATCHDOG -> {
                                    CentralCommandDeckDialog(
                                        context = service,
                                        prefs = service.defaultPrefs(),
                                        onDismiss = { dismiss() },
                                        onRefreshNeeded = {},
                                        initialScrollToWatchdog = true,
                                        useOwnWindow = false
                                    )
                                }
                                CentralCommandStandaloneDeck.PERIMETER_WATCHDOG -> {
                                    PerimeterServicesDeckDialog(
                                        context = service,
                                        prefs = service.defaultPrefs(),
                                        onDismiss = { dismiss() },
                                        onRefreshNeeded = {},
                                        useOwnWindow = false
                                    )
                                }
                                CentralCommandStandaloneDeck.BATTERY_EXEMPTION -> {
                                    BatteryExemptionDeckDialog(
                                        context = service,
                                        onDismiss = { dismiss() },
                                        onExemptionChanged = {},
                                        useOwnWindow = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
            composeView = view
            dialog = dlg

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = Consumer<Boolean> { applyWindowLayoutAndBlur(forceBlurReapply = true) }
                crossWindowBlurListener = listener
                try {
                    wm.addCrossWindowBlurEnabledListener(listener)
                } catch (e: Exception) {
                    logSwallowed("CentralCommandStandaloneDeckHost", "addCrossWindowBlurEnabledListener", e)
                }
            }

            // Capture screenshot backdrop BEFORE showing Dialog on screenshot-blur OEMs (e.g. Infinix XOS)
            // so the deck never pops in unblurred, hides for capture, and pops in a second time.
            CentralCommandBackdropBlur.prepareForCentralCommand(
                windowManager = wm,
                hideActiveHosts = false
            ) {
                mainHandler.post {
                    if (dialog !== dlg || activeDeck != deck) return@post
                    dlg.window?.let { CentralCommandBackdropBlur.registerHostWindow(it) }
                    applyWindowLayoutAndBlur(forceBlurReapply = true)
                    try {
                        dlg.show()
                    } catch (e: Exception) {
                        logSwallowed("CentralCommandStandaloneDeckHost", "show.dialog", e)
                        dismissInternal()
                        return@post
                    }
                    dlg.window?.let { BackdropBlurModeManager.invalidateAppliedBlurState(it) }
                    applyWindowLayoutAndBlur(forceBlurReapply = true)
                }
            }
        }
    }

    private fun applyWindowLayoutAndBlur(forceBlurReapply: Boolean = false) {
        val service = hostService ?: return
        val win = dialog?.window ?: return
        val wm = windowManager ?: return
        val snapshot = DeckThemeManager.getSnapshot(service)
        val blurMode = BackdropBlurModeManager.getMode(service)
        val effectiveBlurPx = snapshot.windowBlurRadiusPx.coerceIn(0, 150)
        val hasFallbackBackdrop = CentralCommandBackdropBlur.backdropBitmap != null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeSupported = BackdropBlurModeManager.isNativeBlurSupported(wm)
            val isOpaquePanel = snapshot.panelAlpha >= 0.99f
            val useNative = !isOpaquePanel && BackdropBlurModeManager.shouldUseNativeBlur(wm, blurMode) && effectiveBlurPx > 0
            val useScreenshot = !isOpaquePanel && BackdropBlurModeManager.shouldUseScreenshotBlur(wm, blurMode) && effectiveBlurPx > 0

            CentralCommandActivity.updateCrossWindowBlurState(
                nativeSupported && blurMode != BackdropBlurMode.SCREENSHOT
            )

            val dm = service.resources.displayMetrics
            val (availW, availH) = BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, service.resources)
            val horizontalPadPx = 16f * dm.density
            val verticalPadPx = 36f * dm.density
            val cardWPx = ((availW - horizontalPadPx).coerceAtLeast(1f) * 0.98f).roundToInt().coerceAtLeast(1)
            val cardHPx = ((availH - verticalPadPx).coerceAtLeast(1f) * 0.88f).roundToInt().coerceAtLeast(1)
            val cornerPx = snapshot.cornerRadiusDp * dm.density
            val targetDim = if (useScreenshot && hasFallbackBackdrop) 0f else snapshot.dimAmount

            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useNative,
                widthPx = cardWPx,
                heightPx = cardHPx,
                blurRadiusPx = effectiveBlurPx,
                cornerRadiusPx = cornerPx,
                dimAmount = targetDim,
                resetVerticalOffsetWhenUnbounded = true,
                forceBlurReapply = forceBlurReapply
            )
        } else {
            CentralCommandActivity.updateCrossWindowBlurState(false)
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = false,
                widthPx = WindowManager.LayoutParams.MATCH_PARENT,
                heightPx = WindowManager.LayoutParams.MATCH_PARENT,
                blurRadiusPx = 0,
                cornerRadiusPx = 0f,
                dimAmount = snapshot.dimAmount,
                resetVerticalOffsetWhenUnbounded = true,
                forceBlurReapply = forceBlurReapply
            )
        }
    }

    fun dismiss() {
        mainHandler.post { dismissInternal() }
    }

    private fun dismissInternal() {
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            crossWindowBlurListener?.let { listener ->
                try {
                    wm?.removeCrossWindowBlurEnabledListener(listener)
                } catch (e: Exception) {
                    logSwallowed("CentralCommandStandaloneDeckHost", "removeCrossWindowBlurEnabledListener", e)
                }
            }
            crossWindowBlurListener = null
        }

        val dlg = dialog
        dialog = null
        dlg?.window?.let { win ->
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
                logSwallowed("CentralCommandStandaloneDeckHost", "dismiss.composeView", e)
            }
        }
        composeView = null
        try {
            dlg?.dismiss()
        } catch (e: Exception) {
            logSwallowed("CentralCommandStandaloneDeckHost", "dismiss.dialog", e)
        }

        if (!CentralCommandOverlayHost.isShowing() && !CentralCommandActivity.isActive) {
            CentralCommandBackdropBlur.onWindowHidden(false)
        }
        val returnCtx = hostService
        activeDeck = null
        hostService = null
        windowManager = null
        GuidebookSessionMemory.consumeExternalReturnAndReopen(returnCtx)
    }
}
