package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SwipeRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.safeReloadPreferences
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * 3-Tab Central Command Swipe-Inward Quick-Hop:
 * Stop 0: Left Deflector tab (`◀`) -> user-chosen accordion
 * Stop 1: HUD Strip tab (center)   -> user-chosen accordion
 * Stop 2: Right Deflector tab (`▶`) -> user-chosen accordion
 */
data class CentralCommandQuickHopStop(
    val targetTab: Int,
    val targetSection: String?,
    val stripLabel: String
)

data class QuickHopAccordionOption(
    val sectionKey: String,
    val labelRes: Int
)

object CentralCommandQuickHopConfig {
    const val SECTION_TAB_TOP = "tab_top"

    val DEFLECTOR_ACCORDION_OPTIONS: List<QuickHopAccordionOption> = listOf(
        QuickHopAccordionOption("deflector_unified_gestures", R.string.cc_qhop_gestures_unified),
        QuickHopAccordionOption("deflector_separate_gestures", R.string.cc_qhop_gestures_separate),
        QuickHopAccordionOption("wings", R.string.cc_qhop_core),
        QuickHopAccordionOption("cybernetic_trackpad", R.string.cc_qhop_trackpad),
        QuickHopAccordionOption(SECTION_TAB_TOP, R.string.cc_qhop_tab_top)
    )

    val HUD_ACCORDION_OPTIONS: List<QuickHopAccordionOption> = listOf(
        QuickHopAccordionOption("flight_deck", R.string.cc_qhop_flight_deck),
        QuickHopAccordionOption("sensor_deck", R.string.cc_qhop_sensor_area),
        QuickHopAccordionOption("telemetry_indicators", R.string.cc_qhop_info_beacons),
        QuickHopAccordionOption("astrogation_airlock", R.string.cc_qhop_airlock),
        QuickHopAccordionOption("sonic_deck", R.string.cc_qhop_sonic_deck),
        QuickHopAccordionOption("vista_deck", R.string.cc_qhop_vista_deck),
        QuickHopAccordionOption("tactical_hardware", R.string.cc_qhop_hull_maneuvers),
        QuickHopAccordionOption("synthetic_gravity", R.string.cc_qhop_gravity),
        QuickHopAccordionOption("refueling_bay", R.string.cc_qhop_refueling),
        QuickHopAccordionOption("config_vault", R.string.cc_qhop_config_vault),
        QuickHopAccordionOption("system_overrides", R.string.cc_qhop_system_override),
        QuickHopAccordionOption("experimental_labs", R.string.cc_qhop_labs),
        QuickHopAccordionOption("about", R.string.cc_qhop_about),
        QuickHopAccordionOption(SECTION_TAB_TOP, R.string.cc_qhop_tab_top)
    )

    fun getLeftSection(prefs: SharedPreferences): String =
        normalizeDeflectorSection(prefs.getString(LightspeedPreferences.KEY_CC_QHOP_LEFT_ACCORDION, "deflector_unified_gestures"))

    fun getHudSection(prefs: SharedPreferences): String =
        normalizeHudSection(prefs.getString(LightspeedPreferences.KEY_CC_QHOP_HUD_ACCORDION, "flight_deck"))

    fun getRightSection(prefs: SharedPreferences): String =
        normalizeDeflectorSection(prefs.getString(LightspeedPreferences.KEY_CC_QHOP_RIGHT_ACCORDION, "deflector_unified_gestures"))

    fun normalizeDeflectorSection(raw: String?): String =
        DEFLECTOR_ACCORDION_OPTIONS.firstOrNull { it.sectionKey == raw }?.sectionKey ?: "deflector_unified_gestures"

    fun normalizeHudSection(raw: String?): String =
        HUD_ACCORDION_OPTIONS.firstOrNull { it.sectionKey == raw }?.sectionKey ?: "flight_deck"

    fun labelForDeflector(sectionKey: String): String {
        val opt = DEFLECTOR_ACCORDION_OPTIONS.firstOrNull { it.sectionKey == sectionKey }
            ?: DEFLECTOR_ACCORDION_OPTIONS.first()
        return lsString(opt.labelRes)
    }

    fun labelForHud(sectionKey: String): String {
        val opt = HUD_ACCORDION_OPTIONS.firstOrNull { it.sectionKey == sectionKey }
            ?: HUD_ACCORDION_OPTIONS.first()
        return lsString(opt.labelRes)
    }

    fun buildStops(context: Context): List<CentralCommandQuickHopStop> {
        val prefs = context.defaultPrefs()
        val leftSec = getLeftSection(prefs)
        val hudSec = getHudSection(prefs)
        val rightSec = getRightSection(prefs)
        return listOf(
            CentralCommandQuickHopStop(
                targetTab = 0,
                targetSection = leftSec.takeIf { it != SECTION_TAB_TOP },
                stripLabel = "◀ ${labelForDeflector(leftSec)}"
            ),
            CentralCommandQuickHopStop(
                targetTab = 1,
                targetSection = hudSec.takeIf { it != SECTION_TAB_TOP },
                stripLabel = labelForHud(hudSec)
            ),
            CentralCommandQuickHopStop(
                targetTab = 2,
                targetSection = rightSec.takeIf { it != SECTION_TAB_TOP },
                stripLabel = "${labelForDeflector(rightSec)} ▶"
            )
        )
    }
}

/**
 * Runtime touch session state for Central Command's 3-tab swipe-inward quick-hop in Category Cruise.
 */
object CentralCommandQuickHopSession {
    @Volatile var isScrubbing: Boolean = false
    @Volatile var startFlankDist: Float = 0f
    @Volatile var activeIndex: Int = 0
    @Volatile var stops: List<CentralCommandQuickHopStop> = emptyList()

    fun start(context: Context, flankDistance: Float) {
        stops = CentralCommandQuickHopConfig.buildStops(context)
        startFlankDist = flankDistance
        activeIndex = 0
        isScrubbing = true
    }

    fun updateIndex(flankDistance: Float, stepPx: Float): Boolean {
        if (!isScrubbing || stops.isEmpty()) return false
        val pull = (flankDistance - startFlankDist).coerceAtLeast(0f)
        val next = (pull / stepPx.coerceAtLeast(1f)).toInt().coerceIn(0, stops.lastIndex)
        val changed = next != activeIndex
        activeIndex = next
        return changed
    }

    fun consumeSelected(): CentralCommandQuickHopStop? {
        if (!isScrubbing) return null
        val chosen = stops.getOrNull(activeIndex) ?: stops.firstOrNull()
        reset()
        return chosen
    }

    fun reset() {
        isScrubbing = false
        startFlankDist = 0f
        activeIndex = 0
    }
}

/**
 * Clean 3-tab Central Command Quick-Hop customizer housed in Flight Control Deck.
 */
@Composable
fun CentralCommandQuickHopConfigCard(
    context: Context,
    prefs: SharedPreferences
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    var expanded by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    @Suppress("UNUSED_EXPRESSION") tick
    val leftSec = CentralCommandQuickHopConfig.getLeftSection(prefs)
    val hudSec = CentralCommandQuickHopConfig.getHudSection(prefs)
    val rightSec = CentralCommandQuickHopConfig.getRightSection(prefs)

    val summary = "◀ ${CentralCommandQuickHopConfig.labelForDeflector(leftSec)} · ${CentralCommandQuickHopConfig.labelForHud(hudSec)} · ${CentralCommandQuickHopConfig.labelForDeflector(rightSec)} ▶"

    fun selectOption(prefKey: String, chosenSectionKey: String) {
        prefs.edit().putString(prefKey, chosenSectionKey).apply()
        LightspeedSafSyncEngine.scheduleDebouncedSync(context)
        tick++
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.045f))
            .border(0.75.dp, primary.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.SwipeRight,
                contentDescription = null,
                tint = primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lsString(R.string.cc_qhop_config_title),
                    color = lsColors.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = summary,
                    color = lsColors.textSecondary,
                    fontSize = 10.5.sp,
                    maxLines = 1
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = lsColors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f))
                Text(
                    text = lsString(R.string.cc_qhop_config_hint),
                    color = lsColors.textSecondary,
                    fontSize = 10.5.sp
                )
                QuickHopTabRow(
                    tabTitle = "◀ ${lsString(R.string.cc_qhop_left_deflector)}",
                    selectedKey = leftSec,
                    selectedLabel = CentralCommandQuickHopConfig.labelForDeflector(leftSec),
                    options = CentralCommandQuickHopConfig.DEFLECTOR_ACCORDION_OPTIONS,
                    onSelect = { chosen ->
                        selectOption(LightspeedPreferences.KEY_CC_QHOP_LEFT_ACCORDION, chosen)
                    }
                )
                QuickHopTabRow(
                    tabTitle = lsString(R.string.cc_qhop_hud_strip),
                    selectedKey = hudSec,
                    selectedLabel = CentralCommandQuickHopConfig.labelForHud(hudSec),
                    options = CentralCommandQuickHopConfig.HUD_ACCORDION_OPTIONS,
                    onSelect = { chosen ->
                        selectOption(LightspeedPreferences.KEY_CC_QHOP_HUD_ACCORDION, chosen)
                    }
                )
                QuickHopTabRow(
                    tabTitle = "${lsString(R.string.cc_qhop_right_deflector)} ▶",
                    selectedKey = rightSec,
                    selectedLabel = CentralCommandQuickHopConfig.labelForDeflector(rightSec),
                    options = CentralCommandQuickHopConfig.DEFLECTOR_ACCORDION_OPTIONS,
                    onSelect = { chosen ->
                        selectOption(LightspeedPreferences.KEY_CC_QHOP_RIGHT_ACCORDION, chosen)
                    }
                )
            }
        }
    }
}

@Composable
private fun QuickHopTabRow(
    tabTitle: String,
    selectedKey: String,
    selectedLabel: String,
    options: List<QuickHopAccordionOption>,
    onSelect: (String) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.05f))
            .clickable { menuExpanded = true }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = tabTitle,
            color = lsColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Box {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(primary.copy(alpha = 0.16f))
                    .border(0.6.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = selectedLabel,
                    color = primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(14.dp)
                )
            }

            DeckThemedDropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    options.forEach { opt ->
                        val isSelected = opt.sectionKey == selectedKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) primary.copy(alpha = 0.16f)
                                    else lsColors.textPrimary.copy(alpha = 0f)
                                )
                                .clickable {
                                    menuExpanded = false
                                    onSelect(opt.sectionKey)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = lsString(opt.labelRes),
                                color = if (isSelected) primary else lsColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Single unified global toggle (ON by default) for slim M3 gesture finger-progress bars
 * across Deflectors (including 2-stage Swipe-Inward) and Top/Bottom Sensor Areas.
 */
@Composable
internal fun GestureFingerProgressToggleRow(
    context: Context,
    prefs: SharedPreferences
) {
    val lsColors = LightspeedStyle.colors
    var enabled by remember {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_GESTURE_GUIDE_GLOBAL_ENABLED, true))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.045f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = lsString(R.string.def_guide_global_title),
                color = lsColors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = lsString(R.string.def_guide_global_sub),
                color = lsColors.textSecondary,
                fontSize = 10.5.sp,
                lineHeight = 14.sp
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        DeckSwitch(
            checked = enabled,
            onCheckedChange = { checked ->
                enabled = checked
                prefs.edit().putBoolean(LightspeedPreferences.KEY_GESTURE_GUIDE_GLOBAL_ENABLED, checked).apply()
                LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                safeReloadPreferences()
            }
        )
    }
}
