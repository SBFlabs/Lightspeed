package com.sbf.lightspeed

import com.sbf.lightspeed.settings.verticalEdgeFade

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.deckGlassSurface
import com.sbf.lightspeed.settings.resolveOpticalColors
import com.sbf.lightspeed.system.DeviceFontScanner
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LocalDeckTheme

/**
 * Full-section docked 3-Tab Refueling Bay Customization Studio:
 * Tab 0: Gauge & Graph
 * Tab 1: Clock & Layout
 * Tab 2: Power & Sleep
 * Fills the opposite Refueling Bay pane while leaving the live Clock, Battery Gauge,
 * and Charging Graph completely unobstructed for instant preview.
 */
@Composable
fun RefuelingCustomizationPanel(
    isLandscape: Boolean,
    batteryStyle: String,
    gaugeScale: Float,
    graphMode: String,
    graphSpan: String,
    graphUnpluggedMode: String,
    showGraphLabels: Boolean,
    showPrevCharge: Boolean,
    stayOpenOnUnplug: Boolean,
    sleepTimeout: String,
    splitRatio: Float,
    clockFormat: String,
    dateFormat: String,
    clockFont: String,
    showAlarm: Boolean,
    onBatteryStyleChange: (String) -> Unit,
    onGaugeScaleChange: (Float) -> Unit,
    onGraphModeChange: (String) -> Unit,
    onGraphSpanChange: (String) -> Unit,
    onGraphUnpluggedModeChange: (String) -> Unit,
    onShowGraphLabelsChange: (Boolean) -> Unit,
    onShowPrevChargeChange: (Boolean) -> Unit,
    onStayOpenOnUnplugChange: (Boolean) -> Unit,
    onSleepTimeoutChange: (String) -> Unit,
    onSplitRatioChange: (Float) -> Unit,
    onClockFormatChange: (String) -> Unit,
    onDateFormatChange: (String) -> Unit,
    onClockFontChange: (String) -> Unit,
    onShowAlarmChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onDismiss)

    var activeStudioTab by remember { mutableIntStateOf(0) } // 0 = Gauge & Graph, 1 = Clock & Layout, 2 = Power & Sleep
    val scrollState = rememberScrollState()
    LaunchedEffect(isLandscape, activeStudioTab) {
        scrollState.scrollTo(0)
    }

    var isFontListExpanded by remember { mutableStateOf(false) }
    var isStyleListExpanded by remember { mutableStateOf(false) }
    var deviceFonts by remember { mutableStateOf<List<Triple<String, String, FontFamily?>>?>(null) }
    LaunchedEffect(isFontListExpanded) {
        if (isFontListExpanded && deviceFonts == null) {
            deviceFonts = DeviceFontScanner.loadCleanResolvedFontsOnDemand()
        }
    }

    val activeSnapshot = LocalDeckTheme.current
    val opticalColors = activeSnapshot.resolveOpticalColors()
    val shape = RoundedCornerShape(activeSnapshot.cornerRadiusDp.dp)
    val hasInAppBlur = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
        activeSnapshot.windowBlurRadiusPx > 0

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .deckGlassSurface(
                snapshot = activeSnapshot,
                isBlurAvailable = hasInAppBlur,
                isFlyout = true,
                withNoise = true,
                shapeOverride = shape
            )
            .padding(horizontal = if (isLandscape) 14.dp else 16.dp, vertical = if (isLandscape) 6.dp else 8.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(if (isLandscape) 5.dp else 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = opticalColors.readableTintColor,
                        modifier = Modifier.size(16.dp)
                    )
                    val isArabic = LightspeedLocaleEngine.state.primary == LightspeedLocaleEngine.AppLanguage.AR
                    Text(
                        text = lsString(R.string.ref_studio_title),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = opticalColors.readableTintColor,
                        letterSpacing = if (isArabic) 0.sp else 1.1.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = LightspeedStyle.colors.textPrimary.copy(alpha = 0.72f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // 3-Tab Studio Switcher (Gauge & Graph · Clock & Layout · Power & Sleep)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val tabs = listOf(
                    0 to lsString(R.string.ref_studio_tab_gauge_graph),
                    1 to lsString(R.string.ref_studio_tab_clock_layout),
                    2 to lsString(R.string.ref_studio_tab_power_sleep)
                )
                tabs.forEach { (idx, title) ->
                    ModalDeckChipButton(
                        label = title,
                        isSelected = activeStudioTab == idx,
                        onClick = { activeStudioTab = idx },
                        modifier = Modifier.weight(1f),
                        heightDp = 31
                    )
                }
            }

            HorizontalDivider(color = LightspeedStyle.colors.textPrimary.copy(alpha = 0.12f))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalEdgeFade(scrollState)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeStudioTab) {
                    0 -> {
                        BatteryStyleAndSizeSection(
                            batteryStyle = batteryStyle,
                            gaugeScale = gaugeScale,
                            isStyleListExpanded = isStyleListExpanded,
                            onToggleStyleList = { isStyleListExpanded = !isStyleListExpanded },
                            onBatteryStyleChange = { style ->
                                onBatteryStyleChange(style)
                                isStyleListExpanded = false
                            },
                            onGaugeScaleChange = onGaugeScaleChange
                        )
                        TelemetryGraphSection(
                            graphMode = graphMode,
                            graphSpan = graphSpan,
                            graphUnpluggedMode = graphUnpluggedMode,
                            showGraphLabels = showGraphLabels,
                            showPrevCharge = showPrevCharge,
                            onGraphModeChange = onGraphModeChange,
                            onGraphSpanChange = onGraphSpanChange,
                            onGraphUnpluggedModeChange = onGraphUnpluggedModeChange,
                            onShowGraphLabelsChange = onShowGraphLabelsChange,
                            onShowPrevChargeChange = onShowPrevChargeChange
                        )
                    }
                    1 -> {
                        ClockFormatSection(clockFormat, onClockFormatChange)
                        DateFormatSection(dateFormat, onDateFormatChange)
                        FontAndAlarmSection(
                            clockFont = clockFont,
                            showAlarm = showAlarm,
                            isFontListExpanded = isFontListExpanded,
                            onToggleFontList = { isFontListExpanded = !isFontListExpanded },
                            deviceFonts = deviceFonts,
                            onClockFontChange = { key ->
                                onClockFontChange(key)
                                isFontListExpanded = false
                            },
                            onShowAlarmChange = onShowAlarmChange
                        )
                        LayoutRatioSection(
                            isLandscape = isLandscape,
                            splitRatio = splitRatio,
                            onSplitRatioChange = onSplitRatioChange
                        )
                    }
                    else -> {
                        InactivityTimeoutSection(
                            sleepTimeout = sleepTimeout,
                            onSleepTimeoutChange = onSleepTimeoutChange,
                            compactWrap = true
                        )
                        StayOpenOnUnplugSection(
                            stayOpenOnUnplug = stayOpenOnUnplug,
                            onStayOpenOnUnplugChange = onStayOpenOnUnplugChange
                        )
                    }
                }
            }

            HorizontalDivider(color = LightspeedStyle.colors.textPrimary.copy(alpha = 0.12f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                DeckButton(
                    text = lsString(R.string.ref_bay_btn_done),
                    isActive = true,
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 5.dp)
                )
            }
        }
    }
}
