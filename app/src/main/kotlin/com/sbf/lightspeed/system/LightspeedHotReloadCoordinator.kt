package com.sbf.lightspeed.system

import android.content.Context
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.destroyAppWidgetHost
import com.sbf.lightspeed.settings.BackdropBlurModeManager
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier.VaultSyncDomain
import com.sbf.lightspeed.system.bot.LightspeedBotEngine
import com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay
import com.sbf.lightspeed.system.display.LightspeedEyeCareEngine
import com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay
import com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay
import com.sbf.lightspeed.system.sonic.SonicAppVolumeEngine
import com.sbf.lightspeed.system.sonic.SonicChannelRouter
import com.sbf.lightspeed.system.sonic.SonicVoiceIsolationEngine
import com.sbf.lightspeed.widget.LightspeedFolderWidgetProvider
import com.sbf.lightspeed.widget.LightspeedStackWidgetProvider
import com.sbf.lightspeed.widget.LightspeedWidgetHostEngine
import com.sbf.lightspeed.widget.SpacePodWidgetProvider

/**
 * Single source of truth for flushing in-memory caches and hot-reloading live subsystems
 * after full Config Vault restores, factory resets, or domain-scoped Multi-Device Live Sync pulls.
 */
object LightspeedHotReloadCoordinator {

    private const val TAG = "HotReloadCoordinator"

    fun reloadAll(
        context: Context,
        includeAudioAndWidgets: Boolean = true,
        destroyCruiseWidgetHost: Boolean = false
    ) {
        reloadDomains(
            context = context,
            domains = VaultSyncDomain.entries.toSet(),
            includeAudioAndWidgets = includeAudioAndWidgets,
            destroyCruiseWidgetHost = destroyCruiseWidgetHost
        )
    }

    fun reloadDomains(
        context: Context,
        domains: Set<VaultSyncDomain>,
        includeAudioAndWidgets: Boolean = true,
        destroyCruiseWidgetHost: Boolean = false
    ) {
        if (domains.isEmpty()) return
        try {
            if (VaultSyncDomain.COCKPIT_GEARS in domains) {
                CockpitGearRepository.clearCache()
                CockpitGimbalConfigCache.flush()
                LightspeedShortcutManager.clearMemoryCache()
            }
            if (VaultSyncDomain.COCKPIT_GEARS in domains || VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS in domains) {
                LightspeedIconManager.clearCache()
            }
            if (includeAudioAndWidgets && VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS in domains) {
                SonicAppVolumeEngine.refreshActiveAudioPlayers(context)
                SonicVoiceIsolationEngine.initialize(context)
                SonicChannelRouter.applyRoutingRules(context)
            }
            if (VaultSyncDomain.GESTURES_AND_AUTOMATION in domains) {
                LightspeedBotEngine.stopReplay()
                LightspeedBotEngine.stopContinuousLoop()
                LightspeedBotTrackpadOverlay.reload(context)
                LightspeedBotTrackpadOverlay.refreshMacroButtonsState()
                LightspeedBackTapEngine.reloadPreferences()
                LightspeedThreeFingerEngine.syncState(context)
            }
            if (includeAudioAndWidgets &&
                (VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE in domains ||
                    VaultSyncDomain.GESTURES_AND_AUTOMATION in domains ||
                    VaultSyncDomain.THEMES_AND_APPEARANCE in domains)
            ) {
                LightspeedWidgetHostEngine.startIfNeeded(context)
                LightspeedStackWidgetProvider.notifyUpdate(context)
                SpacePodWidgetProvider.notifyUpdate(context)
                LightspeedFolderWidgetProvider.notifyUpdate(context)
            }
            if (VaultSyncDomain.THEMES_AND_APPEARANCE in domains) {
                LightspeedPreferences.refreshDeckGlassStyle(context)
                LightspeedPreferences.refreshDeckBackdropStyle(context)
                LightspeedPreferences.refreshLiquidGlassConfig(context)
                LightspeedPreferences.refreshCentralCommandTypography(context)
                LightspeedLanguageEngine.init(context)
                BackdropBlurModeManager.init(context)
                DeckThemeManager.refresh(context)
            }
            if (VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS in domains ||
                VaultSyncDomain.DEVICE_LOCAL_GEOMETRY_AND_HARDWARE in domains
            ) {
                LightspeedEyeCareEngine.init(context)
                LightspeedSmartPixelsOverlay.init(context)
                LightspeedTelemetryHudOverlay.init(context)
            }
            if (VaultSyncDomain.CRUISE_CATEGORIES_AND_ICONS in domains ||
                VaultSyncDomain.COCKPIT_GEARS in domains ||
                VaultSyncDomain.THEMES_AND_APPEARANCE in domains
            ) {
                LightspeedAccessibilityService.instance?.overlayView?.let { overlay ->
                    overlay.dataBridge.refreshCacheAsync {
                        overlay.post {
                            overlay.categoryAppsCache.clear()
                            overlay.categoryGridCache.clear()
                            overlay.categoryHeightCache.clear()
                            overlay.lastLoadedCategoryId = null
                            if (destroyCruiseWidgetHost) {
                                overlay.destroyAppWidgetHost()
                            }
                            overlay.invalidate()
                        }
                    }
                }
            }
            safeReloadPreferences()
        } catch (e: Exception) {
            logSwallowed(TAG, "reloadDomains", e)
        }
    }
}
