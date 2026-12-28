package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.LightspeedBackTapEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.system.logSwallowed

@Composable
fun rememberCentralCommandState(
    context: Context,
    prefs: SharedPreferences,
    toggleAllTrigger: Int,
    onRefreshNeeded: () -> Unit
): CentralCommandState {
    val currentLanguageMode by LightspeedLanguageEngine.modeFlow.collectAsState()

    // Tab Display Profiles & Blueprint State
    val tabMode0State = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_0, "custom_pinned") ?: "custom_pinned") }
    var tabMode0 by tabMode0State
    val pinnedSection0State = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_0, "left_unified_gestures") ?: "left_unified_gestures") }
    val pinnedSection0 by pinnedSection0State
    val sectionOrder0StrState = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_0, "left_center,left_unified,left_trackpad") ?: "left_center,left_unified,left_trackpad") }

    val tabMode1State = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_1, "custom_pinned") ?: "custom_pinned") }
    var tabMode1 by tabMode1State
    val pinnedSection1State = rememberSaveable {
        mutableStateOf(
            prefs.getString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_1, "config_vault") ?: "config_vault"
        )
    }
    val pinnedSection1 by pinnedSection1State
    val sectionOrder1StrState = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_1, HudStripTabOrderHelper.DEFAULT_ORDER_CSV) ?: HudStripTabOrderHelper.DEFAULT_ORDER_CSV) }

    val tabMode2State = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_ACCORDION_MODE_2, "custom_pinned") ?: "custom_pinned") }
    var tabMode2 by tabMode2State
    val pinnedSection2State = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_PINNED_ACCORDION_2, "unified_gestures") ?: "unified_gestures") }
    val pinnedSection2 by pinnedSection2State
    val sectionOrder2StrState = rememberSaveable { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_TAB_SECTION_ORDER_2, "center,unified,trackpad") ?: "center,unified,trackpad") }

    val popoverTabTargetState = rememberSaveable { mutableStateOf<Int?>(null) }
    val blueprintTabTargetState = rememberSaveable { mutableStateOf<Int?>(null) }

    // Left Deflector Accordion States
    val isLeftCenterExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_expanded") true else if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned") pinnedSection0 == "left_center" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_LEFT_CENTER_EXPANDED, true)) }
    var isLeftCenterExpanded by isLeftCenterExpandedState
    val isLeftTopExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_expanded") true else if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned") pinnedSection0 == "left_top" || pinnedSection0.startsWith("left_top_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_LEFT_TOP_EXPANDED, false)) }
    var isLeftTopExpanded by isLeftTopExpandedState
    val isLeftBottomExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_expanded") true else if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned") pinnedSection0 == "left_bottom" || pinnedSection0.startsWith("left_bottom_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_LEFT_BOTTOM_EXPANDED, false)) }
    var isLeftBottomExpanded by isLeftBottomExpandedState
    val isLeftFlankUnifiedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_LINK_FLANK, true)) }
    val isLeftFlankUnified by isLeftFlankUnifiedState
    val isLeftUnifiedExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_expanded") true else if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned") pinnedSection0 == "left_unified" || pinnedSection0.startsWith("left_unified_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_LEFT_UNIFIED_EXPANDED, true)) }
    var isLeftUnifiedExpanded by isLeftUnifiedExpandedState
    val isLeftTrackpadExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_expanded") true else if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned") pinnedSection0 == "left_trackpad" || pinnedSection0.startsWith("left_trackpad_") else prefs.getBoolean("pref_accordion_trackpad_left", false)) }
    var isLeftTrackpadExpanded by isLeftTrackpadExpandedState

    // Left Deflector Sub-Section States
    val isLeftCenterGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_LEFT_CENTER, false)) }
    val isLeftUnifiedGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_unified_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_LEFT_UNIFIED, false)) }
    val isLeftUnifiedScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_unified_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_LEFT_UNIFIED, false)) }
    val isLeftUnifiedGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_unified_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_LEFT_UNIFIED, true)) }
    val isLeftTopGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_top_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_LEFT_TOP, false)) }
    val isLeftTopScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_top_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_LEFT_TOP, false)) }
    val isLeftTopGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_top_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_LEFT_TOP, true)) }
    val isLeftBottomGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_bottom_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_LEFT_BOTTOM, false)) }
    val isLeftBottomScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_bottom_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_LEFT_BOTTOM, false)) }
    val isLeftBottomGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.contains("_")) pinnedSection0 == "left_bottom_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_LEFT_BOTTOM, true)) }
    val isLeftTrackpadGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.startsWith("left_trackpad_")) pinnedSection0 == "left_trackpad_geo" else prefs.getBoolean("pref_sub_trackpad_geo_left", false)) }
    val isLeftTrackpadPhysicsExpandedState = rememberSaveable { mutableStateOf(if (tabMode0 == "all_collapsed") false else if (tabMode0 == "custom_pinned" && pinnedSection0.startsWith("left_trackpad_")) pinnedSection0 == "left_trackpad_physics" else prefs.getBoolean("pref_sub_trackpad_physics_left", false)) }

    // HUD Strip Accordion States
    val isSensorDeckExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "sensor_deck" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_SENSOR_DECK_EXPANDED, false)) }
    var isSensorDeckExpanded by isSensorDeckExpandedState
    val isSyntheticGravityExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "synthetic_gravity" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_SYNTHETIC_GRAVITY_EXPANDED, false)) }
    var isSyntheticGravityExpanded by isSyntheticGravityExpandedState
    val isAstrogationAirlockExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "astrogation_airlock" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_ASTROGATION_AIRLOCK_EXPANDED, false)) }
    var isAstrogationAirlockExpanded by isAstrogationAirlockExpandedState
    val isSonicDeckExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "sonic_deck" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_SONIC_DECK_EXPANDED, false)) }
    var isSonicDeckExpanded by isSonicDeckExpandedState
    val isVistaDeckExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "vista_deck" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_VISTA_DECK_EXPANDED, false)) }
    var isVistaDeckExpanded by isVistaDeckExpandedState
    val isTelemetryExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "telemetry_indicators" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_TELEMETRY_EXPANDED, false)) }
    var isTelemetryExpanded by isTelemetryExpandedState
    val isTacticalHardwareExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "tactical_hardware" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_TACTICAL_HARDWARE_EXPANDED, false)) }
    var isTacticalHardwareExpanded by isTacticalHardwareExpandedState
    val isRefuelingExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "refueling_bay" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_REFUELING_EXPANDED, false)) }
    var isRefuelingExpanded by isRefuelingExpandedState
    val isConfigVaultExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "config_vault" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_BACKUP_EXPANDED, false)) }
    var isConfigVaultExpanded by isConfigVaultExpandedState
    val isSystemOverridesExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "system_overrides" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_SYSTEM_OVERRIDES_EXPANDED, false)) }
    var isSystemOverridesExpanded by isSystemOverridesExpandedState
    val isExperimentalLabsExpandedState = rememberSaveable { mutableStateOf(if (tabMode1 == "all_expanded") true else if (tabMode1 == "all_collapsed") false else if (tabMode1 == "custom_pinned") pinnedSection1 == "experimental_labs" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_EXPERIMENTAL_LABS_EXPANDED, false)) }
    var isExperimentalLabsExpanded by isExperimentalLabsExpandedState

    // Power Button & Sub-Sections
    val singlePressTapCountState = rememberSaveable { mutableIntStateOf(0) }
    val isSinglePressUnlockedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_POWER_SINGLE_PRESS_UNLOCKED, false)) }
    val isSubVolumeExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_VOLUME_EXPANDED, false)) }
    val isSubPowerExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_POWER_EXPANDED, true)) }
    val isSubHullTapExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_HULLTAP_EXPANDED, false)) }
    val isSubHullTapExpanded by isSubHullTapExpandedState
    val isSubHullTapDiagnosticsExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_HULLTAP_DIAGNOSTICS_EXPANDED, false)) }
    val isSubHullTapDiagnosticsExpanded by isSubHullTapDiagnosticsExpandedState

    val showOemShieldDialogState = rememberSaveable { mutableStateOf(false) }
    val showBatteryWarningDialogState = rememberSaveable { mutableStateOf(false) }
    val showNotificationAccessDialogState = rememberSaveable { mutableStateOf(false) }
    val showAmoledWarningDialogState = rememberSaveable { mutableStateOf(false) }
    val pendingBackTapScopeState = rememberSaveable { mutableStateOf("screen_on") }

    val isStatusBarGeoExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_STATUSBAR, false)) }
    val isStatusBarGeoExpanded by isStatusBarGeoExpandedState
    val isStatusBarScrubExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_STATUSBAR, false)) }
    val isStatusBarGesturesExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_STATUSBAR, false)) }
    val isHorizonRailGeomExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_GEOM, false)) }
    val isHorizonRailGeomExpanded by isHorizonRailGeomExpandedState
    val isHorizonRailColorExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_COLOR, false)) }
    val isHorizonRailColorExpanded by isHorizonRailColorExpandedState
    val isHorizonRailTextExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_HORIZON_RAIL_TEXT, false)) }
    val isHorizonRailTextExpanded by isHorizonRailTextExpandedState
    val isNotchCalibExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_NOTCH_CALIB, false)) }
    val isNotchCalibExpanded by isNotchCalibExpandedState
    val isMarqueeSubSectionExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_NOTCH_MARQUEE, false)) }
    val isOemNoticeDemotedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_OEM_NOTCH_NOTICE_DEMOTED, false)) }

    // Live Impulse Calibration Meter State (Hull Tap)
    val currentZImpulseState = remember { mutableFloatStateOf(0f) }
    var currentZImpulse by currentZImpulseState
    val currentThresholdState = remember { mutableFloatStateOf(LightspeedBackTapEngine.getThreshold(context)) }
    var currentThreshold by currentThresholdState
    val thresholdCrossedFlashState = remember { mutableStateOf(false) }
    var thresholdCrossedFlash by thresholdCrossedFlashState

    val pagerState = rememberPagerState(initialPage = 1, pageCount = { 3 })

    // Accelerometer sampling hook (active only when Diagnostics & Calibration is expanded)
    val isHullTapMeterActive by remember {
        derivedStateOf {
            isTacticalHardwareExpanded && isSubHullTapExpanded && isSubHullTapDiagnosticsExpanded && (pagerState.currentPage == 1)
        }
    }
    DisposableEffect(isHullTapMeterActive) {
        if (isHullTapMeterActive) {
            var lastMeterUpdateMs = 0L
            LightspeedBackTapEngine.startLiveSampling(context)
            LightspeedBackTapEngine.onLiveImpulseListener = { zVal, thresh, isCrossed ->
                val now = android.os.SystemClock.uptimeMillis()
                if (isCrossed || now - lastMeterUpdateMs >= 66L) {
                    lastMeterUpdateMs = now
                    currentZImpulse = zVal
                    currentThreshold = thresh
                    thresholdCrossedFlash = isCrossed
                }
            }
        } else {
            currentZImpulse = 0f
            thresholdCrossedFlash = false
        }
        onDispose {
            LightspeedBackTapEngine.stopLiveSampling()
            currentZImpulse = 0f
            thresholdCrossedFlash = false
        }
    }

    // Right Deflector Accordion States
    val isCenterExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_expanded") true else if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned") pinnedSection2 == "center" else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_CENTER_EXPANDED, true)) }
    var isCenterExpanded by isCenterExpandedState
    val isTopExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_expanded") true else if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned") pinnedSection2 == "top" || pinnedSection2.startsWith("top_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_TOP_EXPANDED, false)) }
    var isTopExpanded by isTopExpandedState
    val isBottomExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_expanded") true else if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned") pinnedSection2 == "bottom" || pinnedSection2.startsWith("bottom_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_BOTTOM_EXPANDED, false)) }
    var isBottomExpanded by isBottomExpandedState
    val isRightFlankUnifiedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_LINK_FLANK, true)) }
    val isRightFlankUnified by isRightFlankUnifiedState
    val isRightUnifiedExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_expanded") true else if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned") pinnedSection2 == "unified" || pinnedSection2.startsWith("unified_") else prefs.getBoolean(LightspeedPreferences.KEY_SECTION_RIGHT_UNIFIED_EXPANDED, true)) }
    var isRightUnifiedExpanded by isRightUnifiedExpandedState
    val isTrackpadExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_expanded") true else if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned") pinnedSection2 == "trackpad" || pinnedSection2.startsWith("trackpad_") else prefs.getBoolean("pref_accordion_trackpad_right", false)) }
    var isTrackpadExpanded by isTrackpadExpandedState

    // Dual Watchdog Sub-Section States
    val isInnerWatchdogExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_INNER_WATCHDOG_LABS, true)) }
    val isOuterWatchdogExpandedState = rememberSaveable { mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_OUTER_WATCHDOG_LABS, true)) }

    // Right Deflector Sub-Section States
    val isCenterGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_CENTER, false)) }
    val isRightUnifiedGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "unified_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_RIGHT_UNIFIED, false)) }
    val isRightUnifiedScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "unified_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_RIGHT_UNIFIED, false)) }
    val isRightUnifiedGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "unified_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_RIGHT_UNIFIED, true)) }
    val isTopGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "top_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_TOP, false)) }
    val isTopScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "top_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_TOP, false)) }
    val isTopGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "top_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_TOP, true)) }
    val isBottomGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "bottom_geo" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GEO_BOTTOM, false)) }
    val isBottomScrubExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "bottom_scrub" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_SCRUB_BOTTOM, false)) }
    val isBottomGesturesExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.contains("_")) pinnedSection2 == "bottom_gestures" else prefs.getBoolean(LightspeedPreferences.KEY_SUB_GESTURES_BOTTOM, true)) }
    val isTrackpadGeoExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.startsWith("trackpad_")) pinnedSection2 == "trackpad_geo" else prefs.getBoolean("pref_sub_trackpad_geo_right", false)) }
    val isTrackpadPhysicsExpandedState = rememberSaveable { mutableStateOf(if (tabMode2 == "all_collapsed") false else if (tabMode2 == "custom_pinned" && pinnedSection2.startsWith("trackpad_")) pinnedSection2 == "trackpad_physics" else prefs.getBoolean("pref_sub_trackpad_physics_right", false)) }

    val listState0 = rememberLazyListState()
    val listState1 = rememberLazyListState()
    val listState2 = rememberLazyListState()

    val showUnifyInfoDialogState = remember { mutableStateOf(false) }
    val showSymmetryInfoDialogState = remember { mutableStateOf(false) }
    val showPasteJsonDialogState = remember { mutableStateOf(false) }
    val pastedJsonTextState = remember { mutableStateOf("") }
    val showUnifyTemplateDialogForLeftState = remember { mutableStateOf(false) }
    val showUnifyTemplateDialogForRightState = remember { mutableStateOf(false) }
    val showImportOptionsDialogState = remember { mutableStateOf(false) }
    val showResetConfirmDialogState = remember { mutableStateOf(false) }

    val dynamicActionTokens = LightspeedActionRegistry.allTokens
    val tokenLabelCache = LightspeedActionRegistry.labelCache

    LaunchedEffect(Unit) {
        val (alreadyReady, activeRawTokens) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val raw = prefs.all
                .filterKeys { it.startsWith("pref_macro_action_") || it.startsWith("pref_key_") }
                .values
                .mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
            val ready = LightspeedActionRegistry.allTokens.isNotEmpty() &&
                raw.all { LightspeedActionRegistry.labelCache.containsKey(it) }
            ready to raw
        }
        if (!alreadyReady) {
            // Only resolve configured action tokens + installed launcher labels on startup;
            // deep exported activity/shortcut indexing runs lazily inside CockpitGearPickerActivity.
            LightspeedActionRegistry.initializeAsync(context, activeRawTokens)
        }
    }

    val sectionTitles0 = remember(isLeftFlankUnified, currentLanguageMode, LightspeedLocaleEngine.state) {
        val trackpadTitle = com.sbf.lightspeed.system.lsString(com.sbf.lightspeed.R.string.sec_cybernetic_trackpad)
        if (isLeftFlankUnified) {
            mapOf(
                "left_center" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.CORE_ZONE),
                "left_unified" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.UNIFIED_DEFLECTORS),
                "left_trackpad" to trackpadTitle
            )
        } else {
            mapOf(
                "left_center" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.CORE_ZONE),
                "left_top" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.UPPER_FLANK),
                "left_bottom" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.LOWER_FLANK),
                "left_trackpad" to trackpadTitle
            )
        }
    }

    val sectionTitles1 = remember(currentLanguageMode, LightspeedLocaleEngine.state) {
        mapOf(
            "sensor_deck" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.SENSOR_AREA),
            "telemetry_indicators" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.TELEMETRY_AND_INDICATORS),
            "astrogation_airlock" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.ASTROGATION_AIRLOCK, currentLanguageMode),
            "tactical_hardware" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.TACTICAL_HARDWARE),
            "synthetic_gravity" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.GRAVITY_ENGINE),
            "refueling_bay" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.REFUELING_BAY),
            "system_overrides" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.SYSTEM_OVERRIDES),
            "config_vault" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.SHIP_DATA_VAULT),
            "sonic_deck" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.SONIC_DECK, currentLanguageMode),
            "vista_deck" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.VISTA_DECK, currentLanguageMode),
            "experimental_labs" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.EXPERIMENTAL_LABS)
        )
    }

    val sectionTitles2 = remember(isRightFlankUnified, currentLanguageMode, LightspeedLocaleEngine.state) {
        val trackpadTitle = com.sbf.lightspeed.system.lsString(com.sbf.lightspeed.R.string.sec_cybernetic_trackpad)
        if (isRightFlankUnified) {
            mapOf(
                "center" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.CORE_ZONE),
                "unified" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.UNIFIED_DEFLECTORS),
                "trackpad" to trackpadTitle
            )
        } else {
            mapOf(
                "center" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.CORE_ZONE),
                "top" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.UPPER_FLANK),
                "bottom" to LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.LOWER_FLANK),
                "trackpad" to trackpadTitle
            )
        }
    }

    var allExpandedState by remember { mutableStateOf(false) }
    LaunchedEffect(toggleAllTrigger) {
        if (toggleAllTrigger > 0) {
            allExpandedState = !allExpandedState
            when (pagerState.currentPage) {
                0 -> {
                    isLeftCenterExpanded = allExpandedState
                    isLeftTopExpanded = allExpandedState
                    isLeftBottomExpanded = allExpandedState
                    isLeftUnifiedExpanded = allExpandedState
                    isLeftTrackpadExpanded = allExpandedState
                    val leftGeoActive = allExpandedState && (
                        isLeftCenterGeoExpandedState.value ||
                        (if (isLeftFlankUnified) isLeftUnifiedGeoExpandedState.value else isLeftTopGeoExpandedState.value || isLeftBottomGeoExpandedState.value) ||
                        isLeftTrackpadGeoExpandedState.value
                    )
                    prefs.edit()
                        .putBoolean(LightspeedPreferences.KEY_SECTION_LEFT_CENTER_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_LEFT_TOP_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_LEFT_BOTTOM_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_LEFT_UNIFIED_EXPANDED, allExpandedState)
                        .putBoolean("pref_accordion_trackpad_left", allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_PREVIEW, leftGeoActive)
                        .apply()
                }
                1 -> {
                    isSensorDeckExpanded = allExpandedState
                    isSyntheticGravityExpanded = allExpandedState
                    isAstrogationAirlockExpanded = allExpandedState
                    isSonicDeckExpanded = allExpandedState
                    isVistaDeckExpanded = allExpandedState
                    isTelemetryExpanded = allExpandedState
                    isTacticalHardwareExpanded = allExpandedState
                    isRefuelingExpanded = allExpandedState
                    isSystemOverridesExpanded = allExpandedState
                    isConfigVaultExpanded = allExpandedState
                    isExperimentalLabsExpanded = allExpandedState
                    val anyRail = isHorizonRailGeomExpanded || isHorizonRailColorExpanded || isHorizonRailTextExpanded
                    val notchActive = allExpandedState && isNotchCalibExpanded
                    val railActive = allExpandedState && anyRail
                    prefs.edit()
                        .putBoolean(LightspeedPreferences.KEY_SECTION_SENSOR_DECK_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_SYNTHETIC_GRAVITY_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_ASTROGATION_AIRLOCK_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_SONIC_DECK_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_VISTA_DECK_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_TELEMETRY_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_TACTICAL_HARDWARE_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_REFUELING_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_SYSTEM_OVERRIDES_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_BACKUP_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_EXPERIMENTAL_LABS_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, allExpandedState && isStatusBarGeoExpanded)
                        .putBoolean(LightspeedPreferences.KEY_NOTCH_TEST_BEACON, notchActive)
                        .putBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW, railActive)
                        .apply()
                    try { LightspeedAccessibilityService.instance?.reloadPreferences() } catch (e: Exception) { logSwallowed("CentralCommandState", "rememberCentralCommandState:369", e) }
                }
                2 -> {
                    isCenterExpanded = allExpandedState
                    isTopExpanded = allExpandedState
                    isBottomExpanded = allExpandedState
                    isRightUnifiedExpanded = allExpandedState
                    isTrackpadExpanded = allExpandedState
                    val rightGeoActive = allExpandedState && (
                        isCenterGeoExpandedState.value ||
                        (if (isRightFlankUnified) isRightUnifiedGeoExpandedState.value else isTopGeoExpandedState.value || isBottomGeoExpandedState.value) ||
                        isTrackpadGeoExpandedState.value
                    )
                    prefs.edit()
                        .putBoolean(LightspeedPreferences.KEY_SECTION_CENTER_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_TOP_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_BOTTOM_EXPANDED, allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SECTION_RIGHT_UNIFIED_EXPANDED, allExpandedState)
                        .putBoolean("pref_accordion_trackpad_right", allExpandedState)
                        .putBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_PREVIEW, rightGeoActive)
                        .apply()
                }
            }
        }
    }

    val navState = remember {
        CentralCommandNavState(
            tabMode0State = tabMode0State,
            pinnedSection0State = pinnedSection0State,
            sectionOrder0StrState = sectionOrder0StrState,
            tabMode1State = tabMode1State,
            pinnedSection1State = pinnedSection1State,
            sectionOrder1StrState = sectionOrder1StrState,
            tabMode2State = tabMode2State,
            pinnedSection2State = pinnedSection2State,
            sectionOrder2StrState = sectionOrder2StrState,
            popoverTabTargetState = popoverTabTargetState,
            blueprintTabTargetState = blueprintTabTargetState
        )
    }

    val leftDeflectorState = remember {
        DeflectorAccordionState(
            isCenterExpandedState = isLeftCenterExpandedState,
            isTopExpandedState = isLeftTopExpandedState,
            isBottomExpandedState = isLeftBottomExpandedState,
            isFlankUnifiedState = isLeftFlankUnifiedState,
            isUnifiedExpandedState = isLeftUnifiedExpandedState,
            isCenterGeoExpandedState = isLeftCenterGeoExpandedState,
            isUnifiedGeoExpandedState = isLeftUnifiedGeoExpandedState,
            isUnifiedScrubExpandedState = isLeftUnifiedScrubExpandedState,
            isUnifiedGesturesExpandedState = isLeftUnifiedGesturesExpandedState,
            isTopGeoExpandedState = isLeftTopGeoExpandedState,
            isTopScrubExpandedState = isLeftTopScrubExpandedState,
            isTopGesturesExpandedState = isLeftTopGesturesExpandedState,
            isBottomGeoExpandedState = isLeftBottomGeoExpandedState,
            isBottomScrubExpandedState = isLeftBottomScrubExpandedState,
            isBottomGesturesExpandedState = isLeftBottomGesturesExpandedState,
            isTrackpadExpandedState = isLeftTrackpadExpandedState,
            isTrackpadGeoExpandedState = isLeftTrackpadGeoExpandedState,
            isTrackpadPhysicsExpandedState = isLeftTrackpadPhysicsExpandedState
        )
    }

    val rightDeflectorState = remember {
        DeflectorAccordionState(
            isCenterExpandedState = isCenterExpandedState,
            isTopExpandedState = isTopExpandedState,
            isBottomExpandedState = isBottomExpandedState,
            isFlankUnifiedState = isRightFlankUnifiedState,
            isUnifiedExpandedState = isRightUnifiedExpandedState,
            isCenterGeoExpandedState = isCenterGeoExpandedState,
            isUnifiedGeoExpandedState = isRightUnifiedGeoExpandedState,
            isUnifiedScrubExpandedState = isRightUnifiedScrubExpandedState,
            isUnifiedGesturesExpandedState = isRightUnifiedGesturesExpandedState,
            isTopGeoExpandedState = isTopGeoExpandedState,
            isTopScrubExpandedState = isTopScrubExpandedState,
            isTopGesturesExpandedState = isTopGesturesExpandedState,
            isBottomGeoExpandedState = isBottomGeoExpandedState,
            isBottomScrubExpandedState = isBottomScrubExpandedState,
            isBottomGesturesExpandedState = isBottomGesturesExpandedState,
            isTrackpadExpandedState = isTrackpadExpandedState,
            isTrackpadGeoExpandedState = isTrackpadGeoExpandedState,
            isTrackpadPhysicsExpandedState = isTrackpadPhysicsExpandedState,
            isInnerWatchdogExpandedState = isInnerWatchdogExpandedState,
            isOuterWatchdogExpandedState = isOuterWatchdogExpandedState
        )
    }

    val hudStripState = remember {
        HudStripAccordionState(
            isSensorDeckExpandedState = isSensorDeckExpandedState,
            isSyntheticGravityExpandedState = isSyntheticGravityExpandedState,
            isAstrogationAirlockExpandedState = isAstrogationAirlockExpandedState,
            isSonicDeckExpandedState = isSonicDeckExpandedState,
            isVistaDeckExpandedState = isVistaDeckExpandedState,
            isTelemetryExpandedState = isTelemetryExpandedState,
            isTacticalHardwareExpandedState = isTacticalHardwareExpandedState,
            isRefuelingExpandedState = isRefuelingExpandedState,
            isConfigVaultExpandedState = isConfigVaultExpandedState,
            isSystemOverridesExpandedState = isSystemOverridesExpandedState,
            isExperimentalLabsExpandedState = isExperimentalLabsExpandedState,
            singlePressTapCountState = singlePressTapCountState,
            isSinglePressUnlockedState = isSinglePressUnlockedState,
            isSubVolumeExpandedState = isSubVolumeExpandedState,
            isSubPowerExpandedState = isSubPowerExpandedState,
            isSubHullTapExpandedState = isSubHullTapExpandedState,
            isSubHullTapDiagnosticsExpandedState = isSubHullTapDiagnosticsExpandedState,
            isStatusBarGeoExpandedState = isStatusBarGeoExpandedState,
            isStatusBarScrubExpandedState = isStatusBarScrubExpandedState,
            isStatusBarGesturesExpandedState = isStatusBarGesturesExpandedState,
            isHorizonRailGeomExpandedState = isHorizonRailGeomExpandedState,
            isHorizonRailColorExpandedState = isHorizonRailColorExpandedState,
            isHorizonRailTextExpandedState = isHorizonRailTextExpandedState,
            isNotchCalibExpandedState = isNotchCalibExpandedState,
            isMarqueeSubSectionExpandedState = isMarqueeSubSectionExpandedState,
            isOemNoticeDemotedState = isOemNoticeDemotedState,
            currentZImpulseState = currentZImpulseState,
            currentThresholdState = currentThresholdState,
            thresholdCrossedFlashState = thresholdCrossedFlashState
        )
    }

    val dialogState = remember {
        CentralCommandDialogState(
            showUnifyInfoDialogState = showUnifyInfoDialogState,
            showSymmetryInfoDialogState = showSymmetryInfoDialogState,
            showPasteJsonDialogState = showPasteJsonDialogState,
            pastedJsonTextState = pastedJsonTextState,
            showUnifyTemplateDialogForLeftState = showUnifyTemplateDialogForLeftState,
            showUnifyTemplateDialogForRightState = showUnifyTemplateDialogForRightState,
            showImportOptionsDialogState = showImportOptionsDialogState,
            showResetConfirmDialogState = showResetConfirmDialogState,
            showOemShieldDialogState = showOemShieldDialogState,
            showBatteryWarningDialogState = showBatteryWarningDialogState,
            showNotificationAccessDialogState = showNotificationAccessDialogState,
            showAmoledWarningDialogState = showAmoledWarningDialogState,
            pendingBackTapScopeState = pendingBackTapScopeState
        )
    }

    val toggleSection = rememberToggleSection(
        prefs = prefs,
        nav = navState,
        leftDeflector = leftDeflectorState,
        rightDeflector = rightDeflectorState,
        hudStrip = hudStripState
    )
    val toggleSubSection = rememberToggleSubSection(
        prefs = prefs,
        nav = navState,
        leftDeflector = leftDeflectorState,
        rightDeflector = rightDeflectorState,
        hudStrip = hudStripState
    )
    val applyTabMode = rememberApplyTabMode(
        prefs = prefs,
        nav = navState,
        leftDeflector = leftDeflectorState,
        rightDeflector = rightDeflectorState,
        hudStrip = hudStripState
    )

    return remember(sectionTitles0, sectionTitles1, sectionTitles2, dynamicActionTokens, tokenLabelCache) {
        CentralCommandState(
            nav = navState,
            leftDeflector = leftDeflectorState,
            rightDeflector = rightDeflectorState,
            hudStrip = hudStripState,
            dialogs = dialogState,
            listState0 = listState0,
            listState1 = listState1,
            listState2 = listState2,
            pagerState = pagerState,
            dynamicActionTokens = dynamicActionTokens,
            tokenLabelCache = tokenLabelCache,
            sectionTitles0 = sectionTitles0,
            sectionTitles1 = sectionTitles1,
            sectionTitles2 = sectionTitles2,
            toggleSection = toggleSection,
            toggleSubSection = toggleSubSection,
            applyTabMode = applyTabMode
        )
    }
}
