package com.sbf.lightspeed.system

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.overrideZeroTransition
import com.sbf.lightspeed.settings.CentralCommandDeckDialog
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeck
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * Lightweight, zero-transition floating activity for the Core Watchdog action.
 * Delegates to [CentralCommandStandaloneDeckHost] when [LightspeedAccessibilityService] is active
 * so Flight Control Deck always opens in a bounded floating overlay window with bounded native blur.
 */
class LightspeedCoreWatchdogActivity : ComponentActivity() {
    private var delegatedToOverlayHost = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegatedToOverlayHost = true
            CentralCommandStandaloneDeckHost.show(activeService, CentralCommandStandaloneDeck.CORE_WATCHDOG)
            super.finish()
            overrideZeroTransition()
            return
        }
        overrideZeroTransition()
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.registerHostWindow(window)
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
            com.sbf.lightspeed.settings.CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
        }
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)

        setContent {
            LightspeedTheme(forceDark = true) {
                DeckTheme {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CentralCommandDeckDialog(
                            context = this@LightspeedCoreWatchdogActivity,
                            prefs = defaultPrefs(),
                            onDismiss = {
                                finish()
                            },
                            onRefreshNeeded = {},
                            initialScrollToWatchdog = true
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (delegatedToOverlayHost) return
        if (com.sbf.lightspeed.settings.CentralCommandBackdropBlur.backdropBitmap == null) {
            com.sbf.lightspeed.settings.CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
                com.sbf.lightspeed.settings.CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
            }
        }
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
    }

    override fun onStop() {
        super.onStop()
        if (delegatedToOverlayHost) return
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.onWindowHidden(isChangingConfigurations)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (delegatedToOverlayHost) return
        com.sbf.lightspeed.settings.CentralCommandBackdropBlur.unregisterHostWindow(window)
    }

    override fun finish() {
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }
}
