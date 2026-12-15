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
import com.sbf.lightspeed.settings.BatteryExemptionDeckDialog
import com.sbf.lightspeed.settings.CentralCommandBackdropBlur
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeck
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

class LightspeedBatteryExemptionActivity : ComponentActivity() {
    private var delegatedToOverlayHost = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activeService = LightspeedAccessibilityService.instance
        if (activeService != null) {
            delegatedToOverlayHost = true
            CentralCommandStandaloneDeckHost.show(activeService, CentralCommandStandaloneDeck.BATTERY_EXEMPTION)
            super.finish()
            overrideZeroTransition()
            return
        }
        overrideZeroTransition()
        CentralCommandBackdropBlur.registerHostWindow(window)
        CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
            CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
        }
        CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)

        setContent {
            LightspeedTheme(forceDark = true) {
                DeckTheme {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        BatteryExemptionDeckDialog(
                            context = this@LightspeedBatteryExemptionActivity,
                            onDismiss = {
                                finish()
                            },
                            onExemptionChanged = {}
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (delegatedToOverlayHost) return
        if (CentralCommandBackdropBlur.backdropBitmap == null) {
            CentralCommandBackdropBlur.prepareForCentralCommand(windowManager) {
                CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
            }
        }
        CentralCommandBackdropBlur.applyStandaloneActivityBlur(this)
    }

    override fun onStop() {
        super.onStop()
        if (delegatedToOverlayHost) return
        CentralCommandBackdropBlur.onWindowHidden(isChangingConfigurations)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (delegatedToOverlayHost) return
        CentralCommandBackdropBlur.unregisterHostWindow(window)
    }

    override fun finish() {
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }
}
