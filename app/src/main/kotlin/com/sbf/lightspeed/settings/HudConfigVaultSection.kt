package com.sbf.lightspeed.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.launch

@Composable
fun HudConfigVaultSection(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onExportClicked: () -> Unit,
    onShowImportOptions: () -> Unit,
    onShowResetConfirm: () -> Unit,
    languageMode: LightspeedLanguageEngine.LanguageMode = LightspeedLanguageEngine.modeFlow.value
) {
    val lsColors = LightspeedStyle.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unlockEpoch by LightspeedInfinityManager.unlockEpoch.collectAsState()
    val isInfinityUnlocked = remember(unlockEpoch) { LightspeedInfinityManager.isUnlocked(context) }
    val canStartTrial = remember(unlockEpoch) { LightspeedInfinityManager.canStartTrial(context) }
    val syncStatus by LightspeedSafSyncEngine.status.collectAsState()
    val remoteInventory by LightspeedSafSyncEngine.remoteInventory.collectAsState()
    val syncDataEpoch by LightspeedSafSyncEngine.syncDataEpoch.collectAsState()
    var showInfinityDialog by remember { mutableStateOf(false) }
    var syncScope by remember { mutableStateOf(LightspeedSafSyncEngine.getSyncScope(context)) }
    var triggerConfig by remember { mutableStateOf(LightspeedSafSyncEngine.getSyncTriggers(context)) }
    var enabledVaultSlices by remember { mutableStateOf(LightspeedSafSyncEngine.getEnabledVaultSlices(context)) }
    var gearSetIds by remember { mutableStateOf(LightspeedSafSyncEngine.discoverGearSetIds(context)) }
    var pendingGateFolderName by remember { mutableStateOf<String?>(null) }
    var pendingGateInventory by remember { mutableStateOf<LightspeedSafSyncEngine.RemoteFolderInventory?>(null) }
    var showClearRemoteDialog by remember { mutableStateOf(false) }
    var showRemoteBreakdown by remember { mutableStateOf(false) }

    val prefs = remember { context.defaultPrefs() }
    var isLiveSyncCollapsed by remember {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_LIVE_SYNC_CARD_COLLAPSED, false))
    }
    var isLiveSyncAtBottom by remember {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_LIVE_SYNC_CARD_AT_BOTTOM, false))
    }

    LaunchedEffect(isExpanded, syncDataEpoch) {
        if (isExpanded) {
            syncScope = LightspeedSafSyncEngine.getSyncScope(context)
            triggerConfig = LightspeedSafSyncEngine.getSyncTriggers(context)
            gearSetIds = LightspeedSafSyncEngine.discoverGearSetIds(context)
            enabledVaultSlices = LightspeedSafSyncEngine.getEnabledVaultSlices(context, gearSetIds)
            val status = LightspeedSafSyncEngine.refreshStatus(context)
            if (status.state != LightspeedSafSyncEngine.SyncState.DISABLED &&
                status.state != LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT
            ) {
                LightspeedSafSyncEngine.inspectRemoteFolder(context)
            }
        }
    }

    LaunchedEffect(remoteInventory.remoteGearSetIds) {
        if (isExpanded) {
            val updated = LightspeedSafSyncEngine.discoverGearSetIds(context)
            gearSetIds = updated
            enabledVaultSlices = LightspeedSafSyncEngine.getEnabledVaultSlices(context, updated)
        }
    }

    val treePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = LightspeedSafSyncEngine.onTreePicked(context, uri, autoSync = false)
                if (!ok) {
                    Toast.makeText(context, lsString(R.string.saf_sync_reconnect_toast), Toast.LENGTH_SHORT).show()
                } else {
                    val label = LightspeedSafSyncEngine.validateTreeAccess(context, uri) ?: "Sync Folder"
                    val inv = LightspeedSafSyncEngine.inspectRemoteFolder(context, uri)
                    pendingGateFolderName = label
                    pendingGateInventory = inv
                }
            }
        }
    }

    CompactAccordionSection(
        title = LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.SHIP_DATA_VAULT, languageMode),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        },
        isExpanded = isExpanded,
        onToggle = onToggle
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val liveSyncCard: @Composable () -> Unit = {
            // Multi-Device Live SAF Sync Card (Infinity)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .border(
                        width = 0.8.dp,
                        color = if (syncStatus.state == LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT) {
                            lsColors.accentWarn.copy(alpha = 0.65f)
                        } else {
                            lsColors.accentGold.copy(alpha = if (isInfinityUnlocked) 0.25f else 0.18f)
                        },
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable {
                        if (!isInfinityUnlocked) {
                            showInfinityDialog = true
                        } else if (isLiveSyncCollapsed) {
                            isLiveSyncCollapsed = false
                            prefs.edit().putBoolean(LightspeedPreferences.KEY_LIVE_SYNC_CARD_COLLAPSED, false).apply()
                        } else if (syncStatus.state == LightspeedSafSyncEngine.SyncState.DISABLED ||
                            syncStatus.state == LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT
                        ) {
                            treePickerLauncher.launch(null)
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val subText = when {
                    !isInfinityUnlocked -> lsString(R.string.saf_sync_desc_locked)
                    syncStatus.state == LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT ->
                        syncStatus.detail?.takeIf { it.isNotBlank() }?.let {
                            "${lsString(R.string.saf_sync_status_reconnect)}: $it"
                        } ?: lsString(R.string.saf_sync_status_reconnect)
                    syncStatus.state == LightspeedSafSyncEngine.SyncState.SYNCING ->
                        lsString(R.string.saf_sync_status_syncing)
                    syncStatus.state == LightspeedSafSyncEngine.SyncState.SYNCED && syncStatus.lastSyncMs > 0L -> {
                        val rel = formatLocalizedRelativeSyncTime(
                            lastSyncMs = syncStatus.lastSyncMs,
                            nowMs = System.currentTimeMillis(),
                            language = LightspeedLocaleEngine.state.primary
                        )
                        lsString(R.string.saf_sync_status_synced, syncStatus.folderLabel ?: "Folder", rel)
                    }
                    syncStatus.state == LightspeedSafSyncEngine.SyncState.READY ->
                        lsString(R.string.saf_sync_status_ready, syncStatus.folderLabel ?: "Folder")
                    syncStatus.state == LightspeedSafSyncEngine.SyncState.ERROR ->
                        syncStatus.detail?.takeIf { it.isNotBlank() }?.let {
                            "$it — ${lsString(R.string.saf_sync_retry_hint)}"
                        } ?: lsString(R.string.saf_sync_status_error)
                    else -> lsString(R.string.saf_sync_desc)
                }

                val isSyncingNow = syncStatus.state == LightspeedSafSyncEngine.SyncState.SYNCING
                val canQuickSync = isInfinityUnlocked &&
                    syncStatus.state != LightspeedSafSyncEngine.SyncState.DISABLED &&
                    syncStatus.state != LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT
                val syncSpinDeg = if (isSyncingNow) {
                    val spinTransition = rememberInfiniteTransition(label = "live_sync_spin")
                    spinTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 900, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "live_sync_spin_deg"
                    ).value
                } else {
                    0f
                }
                val triggerQuickSync: () -> Unit = {
                    LightspeedHapticEngine.tick(context)
                    when {
                        !isInfinityUnlocked -> showInfinityDialog = true
                        syncStatus.state == LightspeedSafSyncEngine.SyncState.DISABLED ||
                            syncStatus.state == LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT -> {
                            treePickerLauncher.launch(null)
                        }
                        !isSyncingNow -> {
                            scope.launch { LightspeedSafSyncEngine.syncNow(context) }
                        }
                    }
                }

                // Clean top-aligned header row: Tappable animated golden Sync icon + Title & Badges + Move/Collapse arrows
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(lsColors.accentGold.copy(alpha = if (isSyncingNow) 0.28f else 0.16f))
                            .border(
                                width = if (canQuickSync) 0.8.dp else 0.dp,
                                color = if (canQuickSync) lsColors.accentGold.copy(alpha = 0.42f) else lsColors.accentGold.copy(alpha = 0f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = !isSyncingNow) { triggerQuickSync() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSyncingNow) Icons.Default.Sync else Icons.Default.CloudSync,
                            contentDescription = lsString(R.string.saf_sync_btn_sync_now),
                            tint = lsColors.accentGold,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = syncSpinDeg }
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = lsString(R.string.saf_sync_title),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = lsColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "BETA",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                            )
                            if (!isInfinityUnlocked) {
                                Text(
                                    text = "INFINITY",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = lsColors.accentGold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(lsColors.accentGold.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable {
                                val next = !isLiveSyncAtBottom
                                isLiveSyncAtBottom = next
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_LIVE_SYNC_CARD_AT_BOTTOM, next).apply()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isLiveSyncAtBottom) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = if (isLiveSyncAtBottom) "Move to top" else "Move to bottom",
                            tint = lsColors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable {
                                val next = !isLiveSyncCollapsed
                                isLiveSyncCollapsed = next
                                prefs.edit().putBoolean(LightspeedPreferences.KEY_LIVE_SYNC_CARD_COLLAPSED, next).apply()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isLiveSyncCollapsed) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (isLiveSyncCollapsed) "Expand" else "Collapse",
                            tint = lsColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Status subtext + right-thumb 1-tap Sync icon button directly beneath the top-right arrows (works even while collapsed!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = subText,
                        fontSize = 11.8.sp,
                        lineHeight = 16.sp,
                        maxLines = if (isLiveSyncCollapsed) 2 else 3,
                        overflow = TextOverflow.Ellipsis,
                        color = when (syncStatus.state) {
                            LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT -> lsColors.accentWarn
                            LightspeedSafSyncEngine.SyncState.ERROR -> lsColors.accentDanger
                            else -> lsColors.textSecondary.copy(alpha = 0.88f)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    if (canQuickSync) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(lsColors.accentGold.copy(alpha = if (isSyncingNow) 0.28f else 0.16f))
                                .border(0.8.dp, lsColors.accentGold.copy(alpha = 0.45f), CircleShape)
                                .clickable(enabled = !isSyncingNow) { triggerQuickSync() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = lsString(R.string.saf_sync_btn_sync_now),
                                tint = lsColors.accentGold,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = syncSpinDeg }
                            )
                        }
                    }
                }

                if (!isInfinityUnlocked && !isLiveSyncCollapsed && canStartTrial) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.25f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(lsColors.accentGold.copy(alpha = 0.16f))
                                .border(0.9.dp, lsColors.accentGold.copy(alpha = 0.48f), RoundedCornerShape(10.dp))
                                .clickable {
                                    LightspeedHapticEngine.tick(context)
                                    if (LightspeedInfinityManager.startTrial(context)) {
                                        Toast.makeText(
                                            context,
                                            lsString(R.string.inf_trial_started_toast),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lsString(R.string.inf_trial_start_btn),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = lsColors.accentGold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.9f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .border(0.8.dp, lsColors.borderSubtle, RoundedCornerShape(10.dp))
                                .clickable { showInfinityDialog = true }
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lsString(R.string.inf_btn_get_key_short),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = lsColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (isInfinityUnlocked && !isLiveSyncCollapsed) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val primaryLabel = when (syncStatus.state) {
                            LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT -> lsString(R.string.saf_sync_btn_reconnect)
                            LightspeedSafSyncEngine.SyncState.DISABLED -> lsString(R.string.saf_sync_btn_choose_folder)
                            else -> lsString(R.string.saf_sync_btn_sync_now)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                .clickable {
                                    when (syncStatus.state) {
                                        LightspeedSafSyncEngine.SyncState.DISABLED,
                                        LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT -> treePickerLauncher.launch(null)
                                        LightspeedSafSyncEngine.SyncState.SYNCING -> Unit
                                        else -> scope.launch { LightspeedSafSyncEngine.syncNow(context) }
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (syncStatus.state == LightspeedSafSyncEngine.SyncState.DISABLED ||
                                    syncStatus.state == LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT
                                ) Icons.Default.FolderOpen else Icons.Default.CloudSync,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = primaryLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (syncStatus.state != LightspeedSafSyncEngine.SyncState.DISABLED) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                    .clickable { treePickerLauncher.launch(null) }
                                    .padding(vertical = 8.dp, horizontal = 10.dp)
                            ) {
                                Text(
                                    text = lsString(R.string.saf_sync_btn_change),
                                    fontSize = 12.sp,
                                    color = lsColors.textPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(lsColors.accentDanger.copy(alpha = 0.12f))
                                    .clickable { LightspeedSafSyncEngine.disconnectFolder(context) }
                                    .padding(vertical = 8.dp, horizontal = 10.dp)
                            ) {
                                Text(
                                    text = lsString(R.string.saf_sync_btn_disconnect),
                                    fontSize = 12.sp,
                                    color = lsColors.accentDanger,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (syncStatus.state != LightspeedSafSyncEngine.SyncState.DISABLED &&
                        syncStatus.state != LightspeedSafSyncEngine.SyncState.NEEDS_RECONNECT
                    ) {
                        HorizontalDivider(
                            color = lsColors.textPrimary.copy(alpha = 0.08f),
                            thickness = 0.5.dp
                        )
                        SafSyncGranularAccordionsBlock(
                            scopeState = syncScope,
                            triggerConfig = triggerConfig,
                            enabledSlices = enabledVaultSlices,
                            gearSetIds = gearSetIds,
                            onToggleCategory = { cat, enabled ->
                                val next = syncScope.withCategory(cat, enabled)
                                syncScope = next
                                LightspeedSafSyncEngine.setCategoryEnabled(context, cat, enabled)
                            },
                            onUpdateTriggers = { transform ->
                                triggerConfig = LightspeedSafSyncEngine.updateSyncTriggers(context, transform)
                            },
                            onToggleSlice = { sliceId, enabled ->
                                LightspeedSafSyncEngine.setVaultSliceEnabled(context, sliceId, enabled)
                                enabledVaultSlices = if (enabled) {
                                    enabledVaultSlices + sliceId
                                } else {
                                    enabledVaultSlices - sliceId
                                }
                            }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showRemoteBreakdown = !showRemoteBreakdown }
                                .padding(vertical = 3.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = formatRemoteInventoryReadout(remoteInventory),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = lsString(R.string.saf_sync_inventory_toggle_cd),
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (showRemoteBreakdown) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                val yes = lsString(R.string.saf_sync_present_yes)
                                val no = lsString(R.string.saf_sync_present_no)
                                val notesLabel = if (remoteInventory.hasNotes) {
                                    lsString(R.string.saf_sync_remote_notes_count, remoteInventory.notesCount)
                                } else {
                                    "${lsString(R.string.saf_sync_cat_notes)}: $no"
                                }
                                Text(
                                    text = "• $notesLabel",
                                    fontSize = 11.sp,
                                    color = lsColors.textPrimary
                                )
                                Text(
                                    text = "• ${lsString(R.string.saf_sync_cat_actions)}: ${if (remoteInventory.hasActions) yes else no}",
                                    fontSize = 11.sp,
                                    color = lsColors.textSecondary
                                )
                                Text(
                                    text = "• ${lsString(R.string.saf_sync_cat_screentime)}: ${if (remoteInventory.hasScreenTime) yes else no}",
                                    fontSize = 11.sp,
                                    color = lsColors.textSecondary
                                )
                                val vaultLabel = when {
                                    remoteInventory.vaultSliceCount > 0 ->
                                        lsString(R.string.saf_sync_remote_vault_slices_count, remoteInventory.vaultSliceCount)
                                    remoteInventory.hasConfigVault ->
                                        "${lsString(R.string.saf_sync_cat_vault)}: $yes"
                                    else ->
                                        "${lsString(R.string.saf_sync_cat_vault)}: $no"
                                }
                                Text(
                                    text = "• $vaultLabel",
                                    fontSize = 11.sp,
                                    color = lsColors.textSecondary
                                )
                            }
                        }
                        if (remoteInventory.hasAnyData) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(lsColors.accentDanger.copy(alpha = 0.12f))
                                        .clickable { showClearRemoteDialog = true }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = lsColors.accentDanger,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = lsString(R.string.saf_sync_btn_clear_remote),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = lsColors.accentDanger
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            if (!isLiveSyncAtBottom) {
                liveSyncCard()
                Text(
                    text = lsString(R.string.saf_sync_auto_backup_tip),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = lsColors.textSecondary.copy(alpha = 0.82f),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // Export Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .clickable { onExportClicked() }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = "Export", tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(lsString(R.string.vault_export_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = lsColors.textPrimary)
                    Text(lsString(R.string.vault_export_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                }
            }

            // Import Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .clickable { onShowImportOptions() }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(lsString(R.string.vault_import_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = lsColors.textPrimary)
                    Text(lsString(R.string.vault_import_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                }
            }

            // Reset Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                    .clickable { onShowResetConfirm() }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(lsString(R.string.vault_reset_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.error)
                    Text(lsString(R.string.vault_reset_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                }
            }

            if (isLiveSyncAtBottom) {
                liveSyncCard()
                Text(
                    text = lsString(R.string.saf_sync_auto_backup_tip),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = lsColors.textSecondary.copy(alpha = 0.82f),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    if (showInfinityDialog) {
        LightspeedInfinityDialog(
            context = context,
            onDismiss = { showInfinityDialog = false },
            featureContext = lsString(R.string.saf_sync_title)
        )
    }

    val gateFolder = pendingGateFolderName
    val gateInv = pendingGateInventory
    if (gateFolder != null && gateInv != null) {
        SafPreSyncConfirmationDialog(
            folderName = gateFolder,
            inventory = gateInv,
            initialScope = syncScope,
            onConfirm = { confirmedScope ->
                syncScope = confirmedScope
                LightspeedSafSyncEngine.setSyncScope(context, confirmedScope)
                pendingGateFolderName = null
                pendingGateInventory = null
                scope.launch { LightspeedSafSyncEngine.syncNow(context) }
            },
            onCancel = {
                pendingGateFolderName = null
                pendingGateInventory = null
                LightspeedSafSyncEngine.disconnectFolder(context)
            }
        )
    }

    if (showClearRemoteDialog) {
        SafClearRemoteDataDialog(
            inventory = remoteInventory,
            onClearCategories = { categories, clearAll ->
                showClearRemoteDialog = false
                scope.launch {
                    val ok = LightspeedSafSyncEngine.clearRemoteData(context, categories, clearAll)
                    Toast.makeText(
                        context,
                        lsString(if (ok) R.string.saf_sync_clear_done_toast else R.string.saf_sync_clear_failed_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDismiss = { showClearRemoteDialog = false }
        )
    }
}

internal enum class RelativePluralForm { ONE, DUAL, ONE_PLURAL, FEW, MANY }

/**
 * Pure plural-form classifier for localized Live Sync relative timestamps across EN, AR, ES, PT, RU.
 */
internal fun selectRelativePluralForm(
    count: Int,
    language: LightspeedLocaleEngine.AppLanguage
): RelativePluralForm {
    if (count <= 1) return RelativePluralForm.ONE
    return when (language) {
        LightspeedLocaleEngine.AppLanguage.AR -> when {
            count == 2 -> RelativePluralForm.DUAL
            count % 100 in 3..10 -> RelativePluralForm.FEW
            else -> RelativePluralForm.MANY
        }
        LightspeedLocaleEngine.AppLanguage.RU -> {
            val mod100 = count % 100
            val mod10 = count % 10
            when {
                mod10 == 1 && mod100 != 11 -> RelativePluralForm.ONE_PLURAL
                mod10 in 2..4 && mod100 !in 12..14 -> RelativePluralForm.FEW
                else -> RelativePluralForm.MANY
            }
        }
        else -> RelativePluralForm.MANY
    }
}

private fun resolveRelativeUnit(
    count: Int,
    language: LightspeedLocaleEngine.AppLanguage,
    oneRes: Int,
    dualRes: Int,
    onePluralRes: Int,
    fewRes: Int,
    manyRes: Int
): String = when (selectRelativePluralForm(count, language)) {
    RelativePluralForm.ONE -> lsString(oneRes)
    RelativePluralForm.DUAL -> lsString(dualRes)
    RelativePluralForm.ONE_PLURAL -> lsString(onePluralRes, count)
    RelativePluralForm.FEW -> lsString(fewRes, count)
    RelativePluralForm.MANY -> lsString(manyRes, count)
}

/**
 * Formats a relative sync timestamp using Lightspeed's active in-app locale ([LightspeedLocaleEngine])
 * instead of Android's system-locale `DateUtils`, preventing English fallbacks in AR/RU/ES/PT.
 */
internal fun formatLocalizedRelativeSyncTime(
    lastSyncMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    language: LightspeedLocaleEngine.AppLanguage = LightspeedLocaleEngine.state.primary
): String {
    val elapsedMs = (nowMs - lastSyncMs).coerceAtLeast(0L)
    val minutes = elapsedMs / 60_000L
    if (minutes < 1L) return lsString(R.string.saf_sync_rel_just_now)
    if (minutes < 60L) {
        return resolveRelativeUnit(
            count = minutes.toInt(),
            language = language,
            oneRes = R.string.saf_sync_rel_min_one,
            dualRes = R.string.saf_sync_rel_min_dual,
            onePluralRes = R.string.saf_sync_rel_min_one_plural,
            fewRes = R.string.saf_sync_rel_min_few,
            manyRes = R.string.saf_sync_rel_min_many
        )
    }
    val hours = minutes / 60L
    if (hours < 24L) {
        return resolveRelativeUnit(
            count = hours.toInt(),
            language = language,
            oneRes = R.string.saf_sync_rel_hour_one,
            dualRes = R.string.saf_sync_rel_hour_dual,
            onePluralRes = R.string.saf_sync_rel_hour_one_plural,
            fewRes = R.string.saf_sync_rel_hour_few,
            manyRes = R.string.saf_sync_rel_hour_many
        )
    }
    val days = (hours / 24L).coerceAtLeast(1L)
    return resolveRelativeUnit(
        count = days.toInt(),
        language = language,
        oneRes = R.string.saf_sync_rel_day_one,
        dualRes = R.string.saf_sync_rel_day_dual,
        onePluralRes = R.string.saf_sync_rel_day_one_plural,
        fewRes = R.string.saf_sync_rel_day_few,
        manyRes = R.string.saf_sync_rel_day_many
    )
}
