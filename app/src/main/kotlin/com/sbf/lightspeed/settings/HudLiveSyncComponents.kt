package com.sbf.lightspeed.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic.SyncCategory
import com.sbf.lightspeed.system.sync.SafSyncMergeLogic.SyncScope
import com.sbf.lightspeed.ui.theme.LightspeedStyle

@Composable
internal fun SafSyncCategoryTogglesBlock(
    scopeState: SyncScope,
    onToggleCategory: (SyncCategory, Boolean) -> Unit,
    compact: Boolean = false
) {
    val lsColors = LightspeedStyle.colors
    val rowPaddingV = if (compact) 4.dp else 6.dp
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        SyncCategoryToggleRow(
            title = lsString(R.string.saf_sync_cat_notes),
            subtitle = null,
            checked = scopeState.notes,
            paddingV = rowPaddingV,
            onCheckedChange = { onToggleCategory(SyncCategory.NOTES, it) }
        )
        SyncCategoryToggleRow(
            title = lsString(R.string.saf_sync_cat_actions),
            subtitle = null,
            checked = scopeState.actions,
            paddingV = rowPaddingV,
            onCheckedChange = { onToggleCategory(SyncCategory.ACTIONS, it) }
        )
        SyncCategoryToggleRow(
            title = lsString(R.string.saf_sync_cat_screentime),
            subtitle = null,
            checked = scopeState.screenTime,
            paddingV = rowPaddingV,
            onCheckedChange = { onToggleCategory(SyncCategory.SCREEN_TIME, it) }
        )
        SyncCategoryToggleRow(
            title = lsString(R.string.saf_sync_cat_vault),
            subtitle = lsString(R.string.saf_sync_cat_vault_note),
            checked = scopeState.configVault,
            paddingV = rowPaddingV,
            onCheckedChange = { onToggleCategory(SyncCategory.CONFIG_VAULT, it) }
        )
        if (!scopeState.hasAnyEnabled()) {
            Text(
                text = lsString(R.string.saf_sync_none_selected_hint),
                fontSize = 11.sp,
                color = lsColors.accentWarn
            )
        }
    }
}

@Composable
private fun SyncCategoryToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    paddingV: androidx.compose.ui.unit.Dp,
    onCheckedChange: (Boolean) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = paddingV),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = lsColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    lineHeight = 14.sp
                )
            }
        }
        DeckSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
internal fun formatRemoteInventoryReadout(inventory: LightspeedSafSyncEngine.RemoteFolderInventory): String {
    if (!inventory.hasSyncRoot || !inventory.hasAnyData) {
        return lsString(R.string.saf_sync_remote_empty)
    }
    val parts = mutableListOf<String>()
    if (inventory.hasNotes) {
        parts.add(
            if (inventory.notesCount > 0) {
                lsString(R.string.saf_sync_remote_notes_count, inventory.notesCount)
            } else {
                lsString(R.string.saf_sync_cat_notes)
            }
        )
    }
    if (inventory.hasActions) parts.add(lsString(R.string.saf_sync_cat_actions))
    if (inventory.hasScreenTime) parts.add(lsString(R.string.saf_sync_cat_screentime))
    if (inventory.hasConfigVault) {
        parts.add(
            if (inventory.vaultSliceCount > 0) {
                lsString(R.string.saf_sync_remote_vault_slices_count, inventory.vaultSliceCount)
            } else {
                lsString(R.string.saf_sync_cat_vault)
            }
        )
    }
    return lsString(R.string.saf_sync_remote_present, parts.joinToString(", "))
}

@Composable
internal fun categoryDisplayName(category: SyncCategory): String = when (category) {
    SyncCategory.NOTES -> lsString(R.string.saf_sync_cat_notes)
    SyncCategory.ACTIONS -> lsString(R.string.saf_sync_cat_actions)
    SyncCategory.SCREEN_TIME -> lsString(R.string.saf_sync_cat_screentime)
    SyncCategory.CONFIG_VAULT -> lsString(R.string.saf_sync_cat_vault)
}

@Composable
internal fun SafPreSyncConfirmationDialog(
    folderName: String,
    inventory: LightspeedSafSyncEngine.RemoteFolderInventory,
    initialScope: SyncScope,
    onConfirm: (SyncScope) -> Unit,
    onCancel: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var draftScope by remember(initialScope) { mutableStateOf(initialScope) }
    val enabledLabels = draftScope.enabledCategories().map { categoryDisplayName(it) }
    val disabledLabels = draftScope.disabledCategories().map { categoryDisplayName(it) }
    val noneText = lsString(R.string.saf_sync_summary_none)

    DeckDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Default.CloudSync,
                contentDescription = null,
                tint = lsColors.accentGold
            )
        },
        title = {
            Text(
                text = lsString(R.string.saf_sync_gate_title),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = lsColors.textPrimary
            )
        },
        confirmButton = {
            DeckButton(
                text = lsString(R.string.saf_sync_gate_confirm),
                onClick = { onConfirm(draftScope) },
                isActive = true,
                isEnabled = draftScope.hasAnyEnabled()
            )
        },
        dismissButton = {
            DeckButton(
                text = lsString(R.string.cc_dlg_cancel),
                onClick = onCancel
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = lsString(R.string.saf_sync_gate_folder_label, folderName),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textPrimary
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (inventory.hasAnyData) lsColors.accentGold.copy(alpha = 0.12f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                    .border(
                        width = 0.7.dp,
                        color = if (inventory.hasAnyData) lsColors.accentGold.copy(alpha = 0.35f)
                        else lsColors.textPrimary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp)
                    )
                    .padding(10.dp)
            ) {
                Text(
                    text = if (inventory.hasAnyData) {
                        lsString(R.string.saf_sync_gate_existing_detected, formatRemoteInventoryReadout(inventory))
                    } else {
                        lsString(R.string.saf_sync_gate_empty_folder)
                    },
                    fontSize = 12.sp,
                    color = lsColors.textPrimary
                )
            }

            SafSyncCategoryTogglesBlock(
                scopeState = draftScope,
                onToggleCategory = { cat, enabled ->
                    draftScope = draftScope.withCategory(cat, enabled)
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = lsString(
                        R.string.saf_sync_gate_will_sync,
                        if (enabledLabels.isEmpty()) noneText else enabledLabels.joinToString(", ")
                    ),
                    fontSize = 12.sp,
                    color = lsColors.accent
                )
                Text(
                    text = lsString(
                        R.string.saf_sync_gate_wont_sync,
                        if (disabledLabels.isEmpty()) noneText else disabledLabels.joinToString(", ")
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
internal fun SafClearRemoteDataDialog(
    inventory: LightspeedSafSyncEngine.RemoteFolderInventory,
    onClearCategories: (Set<SyncCategory>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var selectedNotes by remember { mutableStateOf(false) }
    var selectedActions by remember { mutableStateOf(false) }
    var selectedScreenTime by remember { mutableStateOf(false) }
    var selectedVault by remember { mutableStateOf(false) }

    val selectedSet = remember(selectedNotes, selectedActions, selectedScreenTime, selectedVault) {
        buildSet {
            if (selectedNotes) add(SyncCategory.NOTES)
            if (selectedActions) add(SyncCategory.ACTIONS)
            if (selectedScreenTime) add(SyncCategory.SCREEN_TIME)
            if (selectedVault) add(SyncCategory.CONFIG_VAULT)
        }
    }

    DeckDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = lsColors.accentDanger
            )
        },
        title = {
            Text(
                text = lsString(R.string.saf_sync_clear_title),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                color = lsColors.textPrimary
            )
        },
        confirmButton = {
            DeckButton(
                text = lsString(R.string.saf_sync_clear_selected_btn),
                onClick = { onClearCategories(selectedSet, false) },
                isDestructive = true,
                isEnabled = selectedSet.isNotEmpty()
            )
        },
        dismissButton = {
            DeckButton(
                text = lsString(R.string.cc_dlg_cancel),
                onClick = onDismiss
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = lsString(R.string.saf_sync_clear_notice),
                fontSize = 12.sp,
                color = lsColors.textPrimary
            )

            if (inventory.hasNotes) {
                SyncCategoryToggleRow(
                    title = lsString(R.string.saf_sync_cat_notes),
                    subtitle = null,
                    checked = selectedNotes,
                    paddingV = 4.dp,
                    onCheckedChange = { selectedNotes = it }
                )
            }
            if (inventory.hasActions) {
                SyncCategoryToggleRow(
                    title = lsString(R.string.saf_sync_cat_actions),
                    subtitle = null,
                    checked = selectedActions,
                    paddingV = 4.dp,
                    onCheckedChange = { selectedActions = it }
                )
            }
            if (inventory.hasScreenTime) {
                SyncCategoryToggleRow(
                    title = lsString(R.string.saf_sync_cat_screentime),
                    subtitle = null,
                    checked = selectedScreenTime,
                    paddingV = 4.dp,
                    onCheckedChange = { selectedScreenTime = it }
                )
            }
            if (inventory.hasConfigVault) {
                SyncCategoryToggleRow(
                    title = lsString(R.string.saf_sync_cat_vault),
                    subtitle = null,
                    checked = selectedVault,
                    paddingV = 4.dp,
                    onCheckedChange = { selectedVault = it }
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(lsColors.accentDanger.copy(alpha = 0.14f))
                    .clickable { onClearCategories(emptySet(), true) }
                    .padding(vertical = 10.dp, horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = lsColors.accentDanger,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = lsString(R.string.saf_sync_clear_all_btn),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = lsColors.accentDanger
                )
            }
        }
    }
}
