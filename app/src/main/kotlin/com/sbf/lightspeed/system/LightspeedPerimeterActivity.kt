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
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeck
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost
import com.sbf.lightspeed.settings.PerimeterServicesDeckDialog
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

class LightspeedPerimeterActivity : ComponentActivity() {
    private var delegatedToOverlayHost = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegatedToOverlayHost = true
            CentralCommandStandaloneDeckHost.show(activeService, CentralCommandStandaloneDeck.PERIMETER_WATCHDOG)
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
                        PerimeterServicesDeckDialog(
                            context = this@LightspeedPerimeterActivity,
                            prefs = defaultPrefs(),
                            onDismiss = {
                                finish()
                            },
                            onRefreshNeeded = {}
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
