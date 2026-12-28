package com.sbf.lightspeed.system

import com.sbf.lightspeed.search.SearchHubOverlayHost
import com.sbf.lightspeed.settings.CentralCommandOverlayHost
import com.sbf.lightspeed.settings.CentralCommandStandaloneDeckHost
import com.sbf.lightspeed.settings.ScreenTimeIgnoreOverlayHost
import com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay
import com.sbf.lightspeed.system.display.LightspeedEyeRestOverlay
import com.sbf.lightspeed.system.display.LightspeedTouchLockOverlay

/**
 * Single registry of all `TYPE_ACCESSIBILITY_OVERLAY` Compose hosts so global scrim dismissal
 * ([LightspeedOverlayDismissCoordinator]) and underlying gesture-sensor / edge-deflector suppression
 * (`LightspeedAccessibilityService.updateOverlaysVisibility`) never drift when new overlay hosts are added.
 */
object OverlaySurfaceRegistry {

    data class SurfaceEntry(
        val id: String,
        val isShowing: () -> Boolean,
        val dismiss: () -> Unit,
        val participatesInGlobalDismiss: Boolean,
        val suppressesStatusBarSensors: Boolean,
        val suppressesEdgeDeflectors: Boolean
    )

    val surfaces: List<SurfaceEntry> = listOf(
        SurfaceEntry(
            id = "CentralCommandOverlayHost",
            isShowing = { CentralCommandOverlayHost.isShowing() },
            dismiss = { CentralCommandOverlayHost.dismiss() },
            participatesInGlobalDismiss = true,
            // Keep false so live Sensor Area / Deflector calibration previews inside Central Command stay visible
            suppressesStatusBarSensors = false,
            suppressesEdgeDeflectors = false
        ),
        SurfaceEntry(
            id = "CentralCommandStandaloneDeckHost",
            isShowing = { CentralCommandStandaloneDeckHost.isShowing() },
            dismiss = { CentralCommandStandaloneDeckHost.dismiss() },
            participatesInGlobalDismiss = true,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = false
        ),
        SurfaceEntry(
            id = "UnifiedSystemDeckHost",
            isShowing = { UnifiedSystemDeckHost.isShowing() },
            dismiss = { UnifiedSystemDeckHost.dismiss() },
            participatesInGlobalDismiss = true,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = false
        ),
        SurfaceEntry(
            id = "SearchHubOverlayHost",
            isShowing = { SearchHubOverlayHost.isShowing() },
            dismiss = { SearchHubOverlayHost.dismiss() },
            participatesInGlobalDismiss = true,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = true
        ),
        SurfaceEntry(
            id = "ScreenTimeIgnoreOverlayHost",
            isShowing = { ScreenTimeIgnoreOverlayHost.isShowing() },
            dismiss = { ScreenTimeIgnoreOverlayHost.dismiss() },
            participatesInGlobalDismiss = true,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = true
        ),
        SurfaceEntry(
            id = "LightspeedEyeRestOverlay",
            isShowing = { LightspeedEyeRestOverlay.isShowing() },
            dismiss = { LightspeedEyeRestOverlay.dismiss() },
            participatesInGlobalDismiss = true,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = false
        ),
        SurfaceEntry(
            id = "LightspeedConsciousAirlockOverlay",
            isShowing = { LightspeedConsciousAirlockOverlay.isShowing },
            dismiss = { LightspeedConsciousAirlockOverlay.dismiss() },
            // Intentional 5-second mindful interlock: must not be bypassed by global scrim dismiss
            participatesInGlobalDismiss = false,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = true
        ),
        SurfaceEntry(
            id = "LightspeedTouchLockOverlay",
            isShowing = { LightspeedTouchLockOverlay.isShowing() },
            dismiss = { LightspeedTouchLockOverlay.dismiss() },
            // Intentional screen touch-lock shield: unlocked only via interlocking gears or screen-off
            participatesInGlobalDismiss = false,
            suppressesStatusBarSensors = true,
            suppressesEdgeDeflectors = true
        )
    )

    fun dismissAllParticipating(entries: List<SurfaceEntry> = surfaces) {
        for (entry in entries) {
            if (entry.participatesInGlobalDismiss) {
                runCatching { entry.dismiss() }
            }
        }
    }

    fun anySuppressingStatusBarSensors(entries: List<SurfaceEntry> = surfaces): Boolean =
        entries.any { it.suppressesStatusBarSensors && runCatching { it.isShowing() }.getOrDefault(false) }

    fun anySuppressingEdgeDeflectors(entries: List<SurfaceEntry> = surfaces): Boolean =
        entries.any { it.suppressesEdgeDeflectors && runCatching { it.isShowing() }.getOrDefault(false) }
}
