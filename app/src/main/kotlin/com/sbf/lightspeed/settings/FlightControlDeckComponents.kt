package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.ShellArgGuard
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.ui.theme.LightspeedStyle

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun FlightControlDeckCard(
    context: Context,
    prefs: SharedPreferences,
    onStateChanged: () -> Unit = {},
    previewStyleId: String? = null,
    onPreviewLockedStyle: (DeckThemeSnapshot) -> Unit = {},
    onClearPreview: () -> Unit = {},
    onCustomizeStyle: (String) -> Unit = {},
    onOpenInfinityForFeature: (featureName: String?, expandKey: Boolean) -> Unit = { _, _ -> }
) {
    val lsColors = LightspeedStyle.colors
    var isArmed by remember { mutableStateOf(LightspeedPreferences.isMasterFlightArmed(context)) }
    var isNotifEnabled by remember { mutableStateOf(LightspeedPreferences.isFlightNotificationEnabled(context)) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isArmed) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else lsColors.accentAlert.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val setFlightArmed: (Boolean) -> Unit = { armed ->
                isArmed = armed
                com.sbf.lightspeed.system.LightspeedMasterCutoff.setSystemArmed(context, armed)
                onStateChanged()
            }

            // Master Flight Control: Interactive 1-Tap Cockpit Hero Pad
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        LightspeedHapticEngine.heavyClick(context)
                        setFlightArmed(!isArmed)
                    },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isArmed) lsColors.accentOk.copy(alpha = 0.12f)
                    else lsColors.accentAlert.copy(alpha = 0.10f)
                ),
                border = androidx.compose.foundation.BorderStroke(
                    1.2.dp,
                    if (isArmed) lsColors.accentOk.copy(alpha = 0.5f)
                    else lsColors.accentAlert.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (isArmed) lsColors.accentOk.copy(alpha = 0.22f)
                                else lsColors.accentAlert.copy(alpha = 0.22f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isArmed) Icons.Default.Bolt else Icons.Default.PowerSettingsNew,
                            contentDescription = null,
                            tint = if (isArmed) lsColors.accentOk else lsColors.accentAlert,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            lsString(R.string.fc_master_deck),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Black,
                            color = lsColors.textPrimary,
                            letterSpacing = 0.6.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            if (isArmed) lsString(R.string.fc_reactor_armed)
                            else lsString(R.string.fc_reactor_cutoff),
                            fontSize = 11.sp,
                            color = if (isArmed) lsColors.accentOk else lsColors.accentAlert,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Theme-Aware Optical Deck Customization
            var infinityFeatureContext by remember { mutableStateOf<String?>(null) }
            var showInfinityDialog by remember { mutableStateOf(false) }

            if (showInfinityDialog) {
                LightspeedInfinityDialog(
                    context = context,
                    onDismiss = {
                        showInfinityDialog = false
                        infinityFeatureContext = null
                    },
                    onUnlocked = { onStateChanged() },
                    featureContext = infinityFeatureContext
                )
            }

            HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val unlockEpoch by com.sbf.lightspeed.system.LightspeedInfinityManager.unlockEpoch.collectAsState()
                val isInfinityUnlocked = remember(unlockEpoch) {
                    com.sbf.lightspeed.system.LightspeedInfinityManager.isUnlocked(context)
                }
                val isPermanentlyUnlocked = remember(unlockEpoch) {
                    com.sbf.lightspeed.system.LightspeedInfinityManager.isPermanentlyUnlocked(context)
                }
                val trialStatus = remember(unlockEpoch) {
                    com.sbf.lightspeed.system.LightspeedInfinityManager.getTrialStatus(context)
                }
                DeckStylePickerGrid(
                    context = context,
                    isInfinityUnlocked = isInfinityUnlocked,
                    previewStyleId = previewStyleId,
                    onLockedClick = { featureName ->
                        infinityFeatureContext = featureName
                        showInfinityDialog = true
                        onOpenInfinityForFeature(featureName, false)
                    },
                    onPreviewLockedStyle = { preset ->
                        DeckThemeManager.setPreviewOverride(context, preset.styleId)
                        onPreviewLockedStyle(preset)
                    },
                    onCustomizeStyle = { styleId ->
                        onCustomizeStyle(styleId)
                    },
                    onStyleSelected = {
                        onClearPreview()
                        onStateChanged()
                    }
                )

                // Central Command 3-Tab Swipe-Inward Quick-Hop customizer (prominent at top of Flight Deck)
                CentralCommandQuickHopConfigCard(context = context, prefs = prefs)

                // Lightspeed Infinity Status / Upgrade Card (gold accent even when locked)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            LightspeedHapticEngine.tick(context)
                            infinityFeatureContext = null
                            showInfinityDialog = true
                            onOpenInfinityForFeature(null, false)
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isPermanentlyUnlocked) lsColors.accentGold.copy(alpha = 0.14f) else lsColors.accentGold.copy(alpha = 0.10f),
                    border = androidx.compose.foundation.BorderStroke(
                        if (isPermanentlyUnlocked) 0.8.dp else 1.0.dp,
                        if (isPermanentlyUnlocked) lsColors.accentGold.copy(alpha = 0.45f) else lsColors.accentGold.copy(alpha = 0.48f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isPermanentlyUnlocked) {
                                Text("★", fontSize = 12.sp, color = lsColors.accentGold)
                            } else {
                                RocketFuelCanIcon(modifier = Modifier.size(14.dp), tint = lsColors.accentGold)
                            }
                            Text(
                                text = when {
                                    isPermanentlyUnlocked -> lsString(R.string.fc_inf_active)
                                    trialStatus.isActive -> lsString(R.string.fc_inf_trial_upgrade, trialStatus.remainingDaysCeil)
                                    else -> lsString(R.string.fc_inf_upgrade_gold)
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = lsColors.accentGold,
                                letterSpacing = 0.5.sp,
                                maxLines = 2,
                                lineHeight = 12.5.sp
                            )
                        }
                        if (!trialStatus.isActive) {
                            Text(
                                text = if (isPermanentlyUnlocked) lsString(R.string.fc_unlim_decks) else lsString(R.string.fc_inf_perks_short),
                                fontSize = 10.sp,
                                color = lsColors.accentGold.copy(alpha = 0.90f),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            // Row 3: Home Screen 1-Tap Shortcut Buttons
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    lsString(R.string.fc_hs_shortcuts),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { com.sbf.lightspeed.LightspeedToggleActivity.pinMasterToggleShortcut(context) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(lsString(R.string.fc_pin_flight), fontSize = 11.5.sp)
                    }

                    OutlinedButton(
                        onClick = { com.sbf.lightspeed.LightspeedToggleActivity.pinDeflectorsToggleShortcut(context) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(lsString(R.string.fc_pin_def), fontSize = 11.5.sp)
                    }
                }
            }

            HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            // Row 4: Persistent Flight Control Notification Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        lsString(R.string.fc_notif_title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = lsColors.textPrimary
                    )
                    Text(
                        lsString(R.string.fc_notif_sub),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                    )
                }
                Switch(
                    checked = isNotifEnabled,
                    onCheckedChange = { enabled ->
                        isNotifEnabled = enabled
                        LightspeedPreferences.setFlightNotificationEnabled(context, enabled)
                        com.sbf.lightspeed.system.LightspeedFlightNotificationManager.update(context)
                    },
                    colors = deckSwitchColors()
                )
            }

            HorizontalDivider(color = lsColors.textPrimary.copy(alpha = 0.08f), thickness = 0.8.dp)

            // Row 5: Quick Settings Tiles Notice
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.04f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.DashboardCustomize,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    lsString(R.string.fc_qs_notice),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    lineHeight = 15.sp
                )
            }

            // External Automation Opt-In (Tasker, MacroDroid, ADB)
            var isAutomationExpanded by rememberSaveable { mutableStateOf(false) }
            CollapsibleSubSection(
                title = lsString(R.string.sec_external_automation),
                subtitle = lsString(R.string.secd_tasker_macrodroid_adb_triggers),
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                },
                isExpanded = isAutomationExpanded,
                onToggle = { isAutomationExpanded = !isAutomationExpanded }
            ) {
                var isAutomationAllowed by remember(prefs) {
                    mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION, false))
                }
                var automationSecurityToken by remember(prefs) {
                    mutableStateOf(prefs.getString(LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN, "") ?: "")
                }
                var showAutomationWarningDialog by remember { mutableStateOf(false) }

                DisposableEffect(prefs) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                        if (key == LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION) {
                            isAutomationAllowed = prefs.getBoolean(LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION, false)
                        } else if (key == LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN) {
                            automationSecurityToken = prefs.getString(LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN, "") ?: ""
                        }
                    }
                    prefs.registerOnSharedPreferenceChangeListener(listener)
                    onDispose {
                        prefs.unregisterOnSharedPreferenceChangeListener(listener)
                    }
                }

                if (showAutomationWarningDialog) {
                    DeckDialog(
                        onDismissRequest = { showAutomationWarningDialog = false },
                        title = {
                            Text(
                                "Security warning",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                "External automation lets any app on this device trigger Lightspeed actions. You probably don't need it, and it is a security risk. It is here to give you the ultimate choice. Enable it anyway?"
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    prefs.edit().putBoolean(LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION, true).apply()
                                    try {
                                        com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reloadPreferences()
                                    } catch (e: Exception) { logSwallowed("FlightControlDeckComponents", "FlightControlDeckCard:507", e) }
                                    showAutomationWarningDialog = false
                                }
                            ) {
                                Text(lsString(R.string.fc_enable_anyway))
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showAutomationWarningDialog = false
                                }
                            ) {
                                Text(lsString(R.string.cc_dlg_cancel))
                            }
                        }
                    )
                }

                PrefToggleRow(
                    title = lsString(R.string.fc_ext_auto_title),
                    subtitle = lsString(R.string.fc_ext_auto_sub),
                    isChecked = isAutomationAllowed,
                    onCheckedChange = { newValue ->
                        if (newValue) {
                            showAutomationWarningDialog = true
                        } else {
                            prefs.edit().putBoolean(LightspeedPreferences.KEY_ALLOW_EXTERNAL_AUTOMATION, false).apply()
                            try {
                                com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reloadPreferences()
                            } catch (e: Exception) { logSwallowed("FlightControlDeckComponents", "FlightControlDeckCard:537", e) }
                        }
                    }
                )

                if (isAutomationAllowed) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = lsString(R.string.fc_ext_tok_title),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = lsColors.textPrimary
                        )
                        Text(
                            text = lsString(R.string.fc_ext_tok_sub),
                            fontSize = 9.sp,
                            color = lsColors.textSecondary
                        )
                        OutlinedTextField(
                            value = automationSecurityToken,
                            onValueChange = { input ->
                                val trimmed = input.trim()
                                if (trimmed.isEmpty() || ShellArgGuard.isToken(trimmed)) {
                                    automationSecurityToken = trimmed
                                    prefs.edit().putString(LightspeedPreferences.KEY_STEALTH_CLOAK_TOKEN, trimmed).apply()
                                }
                            },
                            placeholder = { Text(lsString(R.string.fc_ext_tok_hint), fontSize = 10.sp, color = lsColors.textDisabled) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(fontSize = 11.sp, color = lsColors.textPrimary)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val pkg = context.packageName
                val actions = listOf(
                    "TOGGLE_FLIGHT_MODE", "SET_FLIGHT_MODE",
                    "TOGGLE_DEFLECTORS", "TOGGLE_LEFT_DEFLECTOR", "TOGGLE_RIGHT_DEFLECTOR", "SET_DEFLECTOR",
                    "GRAVITY_OVERRIDE_360", "TOGGLE_AUTO_ROTATE", "RESET_GRAVITY", "STEALTH_CLOAK"
                )
                var expandedDropdown by remember { mutableStateOf(false) }
                var selectedAction by remember { mutableStateOf(actions[0]) }
                var selectedTab by remember { mutableIntStateOf(0) }

                val fullAction = if (selectedAction == "STEALTH_CLOAK") "com.sbf.lightspeed.ACTION_STEALTH_CLOAK" else "com.sbf.lightspeed.action.$selectedAction"
                val tokenSuffix = if (automationSecurityToken.isNotBlank()) " --es token $automationSecurityToken" else ""
                val commandText = when (selectedTab) {
                    0 -> "adb shell am broadcast -a $fullAction -p $pkg$tokenSuffix"
                    1 -> "am broadcast -a $fullAction -p $pkg$tokenSuffix"
                    else -> if (automationSecurityToken.isNotBlank()) "Action: $fullAction\nPackage: $pkg\nExtra: token = $automationSecurityToken\nTarget: Broadcast Receiver" else "Action: $fullAction\nPackage: $pkg\nTarget: Broadcast Receiver"
                }

                // Action Dropdown
                OutlinedButton(onClick = { expandedDropdown = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Action: $selectedAction", fontSize = 12.sp)
                }
                DeckThemedDropdownMenu(expanded = expandedDropdown, onDismissRequest = { expandedDropdown = false }) {
                    actions.forEach { action ->
                        DropdownMenuItem(text = { Text(action, fontSize = 12.sp) }, onClick = { 
                            selectedAction = action
                            expandedDropdown = false 
                        })
                    }
                }

                // Tabs
                val tabs = listOf("ADB (PC)", "Shizuku/Shell", "Tasker")
                TabRow(selectedTabIndex = selectedTab, containerColor = Color.Transparent) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = { Text(title, fontSize = 11.sp) }
                        )
                    }
                }

                // Command Box & Copy
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        Text(text = commandText, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = lsColors.textPrimary, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText(lsString(R.string.fc_cmd), commandText))
                            Toast.makeText(context, lsString(R.string.fc_copied), Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (selectedTab == 1) {
                    val shizukuInstructionText = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        "Shizuku can be started with Wireless debugging (needs Wi-Fi), no PC needed after pairing, and again after every reboot."
                    } else {
                        "Wireless debugging is not available. Shizuku must be started from a PC with ADB, and again after every reboot."
                    }
                    Text(
                        text = shizukuInstructionText,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}
