package com.sbf.lightspeed.search

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.BuildConfig
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.DeckDialog
import com.sbf.lightspeed.settings.DeckSwitch
import com.sbf.lightspeed.system.LightspeedCalendarCountdownEngine
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

private enum class SlotEdge { TOP, BOTTOM }

@Composable
fun SearchHubSettingsScreen(
    onBack: () -> Unit,
    hostTopInsetPx: Int = 0,
    hostBottomInsetPx: Int = 0,
    hostLeftInsetPx: Int = 0,
    hostRightInsetPx: Int = 0,
    hostImeBottomPx: Int = 0
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    var version by remember { mutableIntStateOf(0) } // bump to re-read prefs after edits
    var slotDialog by remember { mutableStateOf<SlotEdge?>(null) }
    var slotAppPicker by remember { mutableStateOf<SlotEdge?>(null) }
    var browserPicker by remember { mutableStateOf(false) }
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var showCalendarPicker by remember { mutableStateOf(false) }
    var showSecondaryCalPicker by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var detailEngine by remember { mutableStateOf<SearchEngine?>(null) }
    var filter by remember { mutableStateOf("") }
    var expandedCategories by remember {
        mutableStateOf(
            context.defaultPrefs()
                .getStringSet(LightspeedPreferences.KEY_SEARCH_EXPANDED_CATEGORIES, emptySet())
                ?.toSet()
                ?: emptySet()
        )
    }
    fun updateExpandedCategories(next: Set<String>) {
        expandedCategories = next
        context.defaultPrefs().edit()
            .putStringSet(LightspeedPreferences.KEY_SEARCH_EXPANDED_CATEGORIES, next.toSet())
            .apply()
    }
    var weatherRefreshTick by remember { mutableIntStateOf(0) }
    val weatherSnap = rememberWeatherSnapshot(refreshSignal = weatherRefreshTick)
    val breezyDiag = remember(version, weatherRefreshTick) { SearchWeatherEngine.getBreezyDiagnostics(context) }
    val activityResultOwner = LocalActivityResultRegistryOwner.current
    val breezyPermLauncher = if (activityResultOwner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) weatherRefreshTick++
        }
    } else null
    val calPermLauncher = if (activityResultOwner != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                version++
                showCalendarPicker = true
            }
        }
    } else null

    @Suppress("UNUSED_EXPRESSION") version
    val top = SearchSlotConfig.top(context)
    val bottom = SearchSlotConfig.bottom(context)
    val historyMode = SearchHistoryStore.mode(context)
    val globalTargetBrowser = SearchEngineCatalog.globalTargetBrowser(context)
    val customTargetUrl = context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_CUSTOM_TARGET_URL, "").orEmpty()
    val secondaryCal = SearchWeatherEngine.SecondaryCalendarSystem.fromPref(
        context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_SECONDARY_CALENDAR, "off")
    )
    val enabled = SearchEngineCatalog.enabledIds(context)
    val favoriteId = context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE, null)
    val categories = SearchEngineCatalog.allCategories(context)
    val allCollapsed = categories.isEmpty() || categories.none { it.id in expandedCategories }
    val hasCalendarPerm = LightspeedCalendarCountdownEngine.hasCalendarPermission(context)
    val selectedCalIds = getSelectedAgendaCalendarIds(context)

    fun openAppPermissionSettings() {
        SearchHubOverlayHost.dismiss()
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (e: Exception) {
            logSwallowed("SearchHubSettingsScreen", "openAppPermissionSettings", e)
        }
    }

    val topInsetPx = maxOf(
        WindowInsets.statusBars.getTop(density),
        WindowInsets.displayCutout.getTop(density),
        hostTopInsetPx
    )
    val rawLeftPx = maxOf(
        WindowInsets.navigationBars.getLeft(density, layoutDirection),
        WindowInsets.displayCutout.getLeft(density, layoutDirection),
        hostLeftInsetPx
    )
    val rawRightPx = maxOf(
        WindowInsets.navigationBars.getRight(density, layoutDirection),
        WindowInsets.displayCutout.getRight(density, layoutDirection),
        hostRightInsetPx
    )
    val startInsetDp = with(density) { (if (layoutDirection == LayoutDirection.Ltr) rawLeftPx else rawRightPx).toDp() }
    val endInsetDp = with(density) { (if (layoutDirection == LayoutDirection.Ltr) rawRightPx else rawLeftPx).toDp() }
    val topInsetDp = with(density) { topInsetPx.toDp() }
    val bottomInsetDp = with(density) {
        maxOf(
            WindowInsets.navigationBars.getBottom(density),
            WindowInsets.displayCutout.getBottom(density),
            WindowInsets.ime.getBottom(density),
            hostBottomInsetPx,
            hostImeBottomPx
        ).toDp()
    }

    fun slotLabel(slot: OverscrollSlot) = when (slot) {
        OverscrollSlot.SearchHub -> lsString(R.string.search_slot_hub)
        OverscrollSlot.CentralCommand -> lsString(R.string.search_slot_cc)
        is OverscrollSlot.ExternalApp -> slot.packageName
    }

    CompositionLocalProvider(LocalContentColor provides lsColors.textPrimary) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = startInsetDp, end = endInsetDp, bottom = bottomInsetDp)
        ) {
            // Entire status-bar + header strip acts as a full-width Back target (vital when deflectors are hidden)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onBack)
                    .padding(top = topInsetDp)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = lsString(R.string.search_back_cd),
                        tint = lsColors.textPrimary
                    )
                    Text(
                        lsString(R.string.search_settings_title) + if (NightlyFeatures.IS_SEARCH_HUB_TAGGED_NIGHTLY && BuildConfig.DEBUG) NightlyFeatures.BADGE_SUFFIX else "",
                        color = lsColors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                }
            }
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { SectionLabel(lsString(R.string.search_section_slots)) }
                item { ValueRow(lsString(R.string.search_slot_top), slotLabel(top)) { slotDialog = SlotEdge.TOP } }
                item { ValueRow(lsString(R.string.search_slot_bottom), slotLabel(bottom)) { slotDialog = SlotEdge.BOTTOM } }

                item {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            lsString(R.string.search_section_history),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = colors.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            lsString(R.string.search_clear_inline),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { SearchHistoryStore.clear(context) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            SearchHistoryMode.OFF to R.string.search_history_off,
                            SearchHistoryMode.TOP to R.string.search_history_top,
                            SearchHistoryMode.BOTTOM to R.string.search_history_bottom
                        ).forEach { (m, res) ->
                            DeckButton(isActive = historyMode == m, modifier = Modifier.weight(1f), onClick = {
                                context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_HISTORY_MODE, m.value).apply()
                                version++
                            }) { Text(lsString(res), fontSize = 12.sp, maxLines = 1) }
                        }
                    }
                }

                item { SectionLabel(lsString(R.string.search_section_target)) }
                item {
                    ValueRow(
                        lsString(R.string.search_target_browser),
                        when (globalTargetBrowser) {
                            "" -> lsString(R.string.search_target_default)
                            SearchEngineCatalog.TARGET_CUSTOM_TABS -> lsString(R.string.search_target_custom_tabs)
                            SearchEngineCatalog.TARGET_CHOOSER -> lsString(R.string.search_target_chooser)
                            else -> globalTargetBrowser
                        }
                    ) { browserPicker = true }
                }
                item {
                    ValueRow(
                        lsString(R.string.search_target_custom_url_label),
                        customTargetUrl.ifBlank { lsString(R.string.search_target_custom_url_unset) }
                    ) { showCustomUrlDialog = true }
                }

                item { SectionLabel(lsString(R.string.search_section_agenda)) }
                item {
                    val calValue = when {
                        !hasCalendarPerm -> lsString(R.string.search_agenda_perm_btn)
                        selectedCalIds.isEmpty() -> lsString(R.string.search_agenda_calendars_all)
                        else -> lsString(R.string.search_agenda_calendars_count, selectedCalIds.size)
                    }
                    ValueRow(lsString(R.string.search_agenda_calendars_label), calValue) {
                        LightspeedHapticEngine.searchHubTick(context)
                        if (!hasCalendarPerm) {
                            if (calPermLauncher != null) {
                                calPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                            } else {
                                openAppPermissionSettings()
                            }
                        } else {
                            showCalendarPicker = true
                        }
                    }
                }
                item {
                    ValueRow(
                        lsString(R.string.search_secondary_calendar_label),
                        lsString(secondaryCal.labelRes)
                    ) {
                        LightspeedHapticEngine.searchHubTick(context)
                        showSecondaryCalPicker = true
                    }
                }
                item { SectionLabel(lsString(R.string.search_section_weather)) }
                item {
                    val statusValue = buildString {
                        append(SearchWeatherEngine.formatTierLabel(weatherSnap))
                        weatherSnap.tempLabel?.let { append(" · ").append(it) }
                    }
                    OfflineWeatherWaterfallSection(
                        activeTier = weatherSnap.tier,
                        statusValue = statusValue,
                        breezyInstalled = breezyDiag.installedPackage != null,
                        breezyHasPermission = breezyDiag.hasReadPermission,
                        onGrantBreezyPermission = {
                            LightspeedHapticEngine.searchHubTick(context)
                            if (breezyDiag.installedPackage != null) {
                                if (breezyPermLauncher != null) {
                                    breezyPermLauncher.launch("${breezyDiag.installedPackage}.READ_PROVIDER")
                                } else {
                                    openAppPermissionSettings()
                                }
                            }
                        },
                        onRefresh = {
                            LightspeedHapticEngine.searchHubTick(context)
                            weatherRefreshTick++
                        }
                    )
                }

                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            lsString(R.string.search_section_catalog),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = colors.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            modifier = Modifier
                                .heightIn(min = 32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.primary.copy(alpha = 0.14f))
                                .border(0.7.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .clickable {
                                    LightspeedHapticEngine.searchHubTick(context)
                                    showCustom = true
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                lsString(R.string.search_custom_add),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                                maxLines = 1
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceVariant.copy(alpha = 0.5f))
                                .clickable {
                                    LightspeedHapticEngine.searchHubTick(context)
                                    updateExpandedCategories(
                                        if (allCollapsed) categories.map { it.id }.toSet() else emptySet()
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (allCollapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                                contentDescription = lsString(if (allCollapsed) R.string.search_expand_all else R.string.search_collapse_all),
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                item {
                    SearchFilterBar(value = filter, onValueChange = { filter = it }, hint = lsString(R.string.search_filter_hint))
                }
                items(categories, key = { "cat_deck_" + it.id }) { cat ->
                    val engines = cat.engines.filter { filter.isBlank() || it.name.contains(filter, true) || it.alias.contains(filter, true) }
                    if (engines.isNotEmpty()) {
                        val open = filter.isNotBlank() || cat.id in expandedCategories
                        val enabledCount = engines.count { it.id in enabled }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.surfaceVariant.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        LightspeedHapticEngine.searchHubTick(context)
                                        updateExpandedCategories(
                                            if (cat.id in expandedCategories) expandedCategories - cat.id else expandedCategories + cat.id
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = cat.name,
                                    color = lsColors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$enabledCount/${engines.size}",
                                    color = lsColors.textSecondary,
                                    fontSize = 12.sp
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            if (open) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 8.dp, bottom = 10.dp)
                                ) {
                                    engines.forEachIndexed { idx, engine ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                color = lsColors.borderSubtle.copy(alpha = 0.45f),
                                                thickness = 0.5.dp
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable { detailEngine = engine }
                                                .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            EngineBadge(engine.alias, highlighted = engine.id == favoriteId, size = 32.dp)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(engine.name, color = lsColors.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(engine.aliases.joinToString(" / "), fontSize = 11.sp, color = lsColors.textSecondary)
                                            }
                                            IconButton(onClick = { detailEngine = engine }) {
                                                Icon(Icons.Default.Tune, contentDescription = lsString(R.string.search_engine_options_cd), tint = lsColors.textPrimary.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
                                            }
                                            DeckSwitch(checked = engine.id in enabled, onCheckedChange = {
                                                SearchEngineCatalog.setEnabled(context, engine.id, it); version++
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.size(24.dp)) }
            }
        }
    }

    slotDialog?.let { edge ->
        DeckDialog(
            onDismissRequest = { slotDialog = null },
            title = { Text(lsString(if (edge == SlotEdge.TOP) R.string.search_slot_top else R.string.search_slot_bottom)) },
            dismissButton = { DeckButton(onClick = { slotDialog = null }) { Text(lsString(R.string.search_cancel)) } }
        ) {
            fun apply(slot: OverscrollSlot) {
                if (edge == SlotEdge.TOP) SearchSlotConfig.setTop(context, slot) else SearchSlotConfig.setBottom(context, slot)
                slotDialog = null; version++
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DeckButton(modifier = Modifier.fillMaxWidth(), onClick = { apply(OverscrollSlot.SearchHub) }) { Text(lsString(R.string.search_slot_hub)) }
                DeckButton(modifier = Modifier.fillMaxWidth(), onClick = { apply(OverscrollSlot.CentralCommand) }) { Text(lsString(R.string.search_slot_cc)) }
                DeckButton(modifier = Modifier.fillMaxWidth(), onClick = { slotAppPicker = edge; slotDialog = null }) { Text(lsString(R.string.search_slot_app)) }
            }
        }
    }
    slotAppPicker?.let { edge ->
        SearchAppPickerDialog(
            title = lsString(R.string.search_slot_app),
            mode = AppPickerMode.LAUNCHABLE_APP,
            leadingOptions = emptyList(),
            onPick = { pkg ->
                val slot = OverscrollSlot.ExternalApp(pkg)
                if (edge == SlotEdge.TOP) SearchSlotConfig.setTop(context, slot) else SearchSlotConfig.setBottom(context, slot)
                slotAppPicker = null; version++
            },
            onDismiss = { slotAppPicker = null }
        )
    }
    if (browserPicker) {
        SearchAppPickerDialog(
            title = lsString(R.string.search_target_browser),
            mode = AppPickerMode.TARGET_BROWSER,
            leadingOptions = listOf(
                lsString(R.string.search_target_default) to "",
                lsString(R.string.search_target_custom_tabs) to SearchEngineCatalog.TARGET_CUSTOM_TABS,
                lsString(R.string.search_target_chooser) to SearchEngineCatalog.TARGET_CHOOSER
            ),
            onPick = {
                context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_TARGET_BROWSER, it).apply()
                browserPicker = false; version++
            },
            onDismiss = { browserPicker = false }
        )
    }
    if (showCustomUrlDialog) {
        var draftUrl by remember {
            mutableStateOf(context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_CUSTOM_TARGET_URL, "").orEmpty())
        }
        DeckDialog(
            onDismissRequest = { showCustomUrlDialog = false },
            title = { Text(lsString(R.string.search_target_custom_url_label), color = lsColors.textPrimary) },
            confirmButton = {
                DeckButton(
                    isActive = true,
                    onClick = {
                        val trimmed = draftUrl.trim()
                        context.defaultPrefs().edit().apply {
                            if (trimmed.isEmpty()) remove(LightspeedPreferences.KEY_SEARCH_CUSTOM_TARGET_URL)
                            else putString(LightspeedPreferences.KEY_SEARCH_CUSTOM_TARGET_URL, trimmed)
                        }.apply()
                        showCustomUrlDialog = false
                        version++
                    }
                ) { Text(lsString(R.string.search_save)) }
            },
            dismissButton = {
                DeckButton(onClick = { showCustomUrlDialog = false }) { Text(lsString(R.string.search_cancel)) }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(lsString(R.string.search_target_custom_url_hint), color = lsColors.textSecondary, fontSize = 12.sp)
                SearchFilterBar(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    hint = "https://example.com/search?q={query}"
                )
            }
        }
    }
    if (showCalendarPicker) {
        AgendaCalendarFilterDialog(
            initialSelectedIds = selectedCalIds,
            onSave = { nextIds ->
                setSelectedAgendaCalendarIds(context, nextIds)
                showCalendarPicker = false
                version++
            },
            onDismiss = { showCalendarPicker = false }
        )
    }
    if (showSecondaryCalPicker) {
        DeckDialog(
            onDismissRequest = { showSecondaryCalPicker = false },
            title = { Text(lsString(R.string.search_secondary_calendar_label), color = lsColors.textPrimary) },
            dismissButton = {
                DeckButton(onClick = { showSecondaryCalPicker = false }) {
                    Text(lsString(R.string.search_close))
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchWeatherEngine.SecondaryCalendarSystem.entries.forEach { sys ->
                    DeckButton(
                        isActive = sys == secondaryCal,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            context.defaultPrefs().edit()
                                .putString(LightspeedPreferences.KEY_SEARCH_SECONDARY_CALENDAR, sys.prefValue)
                                .apply()
                            SearchWeatherEngine.liveTickState.intValue++
                            version++
                            showSecondaryCalPicker = false
                        }
                    ) {
                        Text(lsString(sys.labelRes), maxLines = 1)
                    }
                }
            }
        }
    }
    if (showCustom) SearchCustomEngineDialog(onDismiss = { showCustom = false }, onSaved = { showCustom = false; version++ })
    detailEngine?.let { engine ->
        EngineDetailDialog(engine, isFavorite = engine.id == favoriteId, onChanged = { version++ }, onDismiss = { detailEngine = null })
    }
}

@Composable
private fun EngineDetailDialog(engine: SearchEngine, isFavorite: Boolean, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    var pickTarget by remember { mutableStateOf(false) }
    val target = SearchEngineCatalog.targetFor(context, engine.id)
    DeckDialog(
        onDismissRequest = onDismiss,
        title = { Text(engine.name, color = lsColors.textPrimary) },
        dismissButton = { DeckButton(onClick = onDismiss) { Text(lsString(R.string.search_close)) } }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(engine.urlTemplate, fontSize = 11.sp, color = lsColors.textSecondary)
            ValueRow(
                lsString(R.string.search_engine_open_with),
                when (target) {
                    "" -> lsString(R.string.search_target_inherit)
                    SearchEngineCatalog.TARGET_CUSTOM_TABS -> lsString(R.string.search_target_custom_tabs)
                    SearchEngineCatalog.TARGET_CHOOSER -> lsString(R.string.search_target_chooser)
                    else -> target
                }
            ) { pickTarget = true }
            DeckButton(isActive = isFavorite, modifier = Modifier.fillMaxWidth(), onClick = {
                context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE, engine.id).apply()
                SearchEngineCatalog.setEnabled(context, engine.id, true)
                onChanged(); onDismiss()
            }) {
                Icon(if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(lsString(R.string.search_engine_favorite))
            }
            if (engine.isCustom) {
                DeckButton(isDestructive = true, modifier = Modifier.fillMaxWidth(), onClick = {
                    SearchEngineCatalog.deleteCustomEngine(context, engine.id); onChanged(); onDismiss()
                }) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(lsString(R.string.search_delete))
                }
            }
        }
    }
    if (pickTarget) {
        SearchAppPickerDialog(
            title = lsString(R.string.search_engine_open_with),
            mode = AppPickerMode.TARGET_BROWSER,
            leadingOptions = listOf(
                lsString(R.string.search_target_inherit) to "",
                lsString(R.string.search_target_custom_tabs) to SearchEngineCatalog.TARGET_CUSTOM_TABS,
                lsString(R.string.search_target_chooser) to SearchEngineCatalog.TARGET_CHOOSER
            ),
            onPick = { SearchEngineCatalog.setTargetFor(context, engine.id, it); pickTarget = false; onChanged() },
            onDismiss = { pickTarget = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    val lsColors = LightspeedStyle.colors
    val stackValue = value.length > 22
    if (stackValue) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(lsColors.textPrimary.copy(alpha = 0.05f))
                .border(0.7.dp, lsColors.borderSubtle, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, color = lsColors.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = lsColors.textSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(lsColors.textPrimary.copy(alpha = 0.05f))
                .border(0.7.dp, lsColors.borderSubtle, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = lsColors.textPrimary, modifier = Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = lsColors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

@Composable
private fun OfflineWeatherWaterfallSection(
    activeTier: SearchWeatherEngine.WeatherTier,
    statusValue: String,
    breezyInstalled: Boolean,
    breezyHasPermission: Boolean,
    onGrantBreezyPermission: () -> Unit,
    onRefresh: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    var isDetailsExpanded by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.05f))
            .border(0.7.dp, lsColors.borderSubtle, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(lsString(R.string.search_weather_source_label), color = lsColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(statusValue, color = colors.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DeckButton(onClick = onRefresh) {
                Text(lsString(R.string.search_weather_refresh), fontSize = 12.sp)
            }
        }
        if (breezyInstalled && !breezyHasPermission) {
            DeckButton(isActive = true, modifier = Modifier.fillMaxWidth(), onClick = onGrantBreezyPermission) {
                Text(lsString(R.string.search_weather_grant_breezy), fontSize = 12.sp)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { isDetailsExpanded = !isDetailsExpanded }
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = lsString(R.string.search_weather_tiers_toggle),
                color = lsColors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Icon(
                imageVector = if (isDetailsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = lsColors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
        if (isDetailsExpanded) {
            Text(
                lsString(R.string.search_weather_setup_body),
                color = lsColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)

            // Tier 1A: Breezy Weather ContentProvider
            WeatherWaterfallTierRow(
                title = lsString(R.string.search_weather_tier1a_title),
                description = lsString(R.string.search_weather_breezy_setup),
                isActive = activeTier == SearchWeatherEngine.WeatherTier.TIER1_BREEZY_PROVIDER
            )
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.35f), thickness = 0.5.dp)

            // Tier 1B: Gadgetbridge / Generic Weather Broadcasts
            WeatherWaterfallTierRow(
                title = lsString(R.string.search_weather_tier1b_title),
                description = lsString(R.string.search_weather_tier1b_desc),
                isActive = activeTier == SearchWeatherEngine.WeatherTier.TIER1_GADGETBRIDGE
            )
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.35f), thickness = 0.5.dp)

            // Tier 2: Active Weather Notifications
            WeatherWaterfallTierRow(
                title = lsString(R.string.search_weather_tier2_title),
                description = lsString(R.string.search_weather_tier2_desc),
                isActive = activeTier == SearchWeatherEngine.WeatherTier.TIER2_NOTIFICATION
            )
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.35f), thickness = 0.5.dp)

            // Tier 3: Offline Sky & Date Fallback
            WeatherWaterfallTierRow(
                title = lsString(R.string.search_weather_tier3_title),
                description = lsString(R.string.search_weather_tier3_desc),
                isActive = activeTier == SearchWeatherEngine.WeatherTier.TIER3_OFFLINE
            )
        }
    }
}

@Composable
private fun WeatherWaterfallTierRow(
    title: String,
    description: String,
    isActive: Boolean
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                color = if (isActive) colors.primary else lsColors.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (isActive) {
                Text(
                    text = lsString(R.string.search_weather_tier_active),
                    color = colors.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            text = description,
            color = lsColors.textSecondary,
            fontSize = 11.5.sp,
            lineHeight = 15.5.sp
        )
    }
}

@Composable
private fun AgendaCalendarFilterDialog(
    initialSelectedIds: Set<String>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val calendars = remember { LightspeedCalendarCountdownEngine.getDeviceCalendars(context, forceRefresh = true) }
    var selected by remember { mutableStateOf(initialSelectedIds) }

    DeckDialog(
        onDismissRequest = onDismiss,
        title = { Text(lsString(R.string.search_agenda_calendars_label), color = lsColors.textPrimary) },
        confirmButton = {
            DeckButton(isActive = true, onClick = { onSave(selected) }) {
                Text(lsString(R.string.search_save))
            }
        },
        dismissButton = {
            DeckButton(onClick = onDismiss) { Text(lsString(R.string.search_cancel)) }
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(key = "__ALL__") {
                CalendarPickerRow(
                    title = lsString(R.string.search_agenda_calendars_all),
                    subtitle = lsString(R.string.search_agenda_calendars_all_sub),
                    dotColor = colors.primary,
                    selected = selected.isEmpty(),
                    onClick = { selected = emptySet() }
                )
            }
            items(calendars, key = { it.id }) { cal ->
                val idStr = cal.id.toString()
                val isSelected = idStr in selected
                CalendarPickerRow(
                    title = cal.displayName,
                    subtitle = cal.accountName,
                    dotColor = Color(cal.color),
                    selected = isSelected,
                    onClick = {
                        selected = if (isSelected) selected - idStr else selected + idStr
                    }
                )
            }
        }
    }
}

@Composable
private fun CalendarPickerRow(
    title: String,
    subtitle: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = lsColors.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        color = lsColors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    }
}
