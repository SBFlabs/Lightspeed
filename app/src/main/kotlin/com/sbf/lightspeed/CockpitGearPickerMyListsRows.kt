package com.sbf.lightspeed

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.settings.DeckDialog
import com.sbf.lightspeed.settings.LightspeedActionRegistry
import com.sbf.lightspeed.settings.resolveDynamicTokenLabel
import com.sbf.lightspeed.system.ActionCustomList
import com.sbf.lightspeed.system.ActionCustomListsRepository
import com.sbf.lightspeed.system.LightspeedIconManager
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun appendMyListsPickerRows(
    out: MutableList<PickerRowItem>,
    prefs: android.content.SharedPreferences,
    labelCache: Map<String, String>,
    searchQuery: String,
    expandedSubsections: Set<String>,
    isHoldOrScrubGesture: Boolean,
    scrubTokens: Set<String>,
    context: Context?
) {
    val lists = ActionCustomListsRepository.load(prefs)
    val parentKey = "category:my_lists"
    val hasSearch = searchQuery.isNotBlank()
    val filteredLists = if (!hasSearch) {
        lists
    } else {
        lists.mapNotNull { list ->
            val listMatches = list.name.contains(searchQuery, ignoreCase = true)
            val matchedItems = list.items.filter { tok ->
                if (!isHoldOrScrubGesture && tok in scrubTokens) return@filter false
                val lbl = labelCache[tok] ?: (context?.let { resolveDynamicTokenLabel(it, tok) } ?: tok)
                listMatches || lbl.contains(searchQuery, ignoreCase = true) || tok.contains(searchQuery, ignoreCase = true)
            }
            if (listMatches || matchedItems.isNotEmpty()) list.copy(items = matchedItems) else null
        }
    }

    if (hasSearch && filteredLists.isEmpty()) return

    val isParentExpanded = expandedSubsections.contains(parentKey) || hasSearch
    out.add(PickerRowItem.MyListsHeader(listCount = filteredLists.size, isExpanded = isParentExpanded))

    if (!isParentExpanded) return
    if (filteredLists.isEmpty()) {
        out.add(PickerRowItem.MyListsEmptyRow())
        return
    }

    filteredLists.forEachIndexed { idx, customList ->
        val subKey = "my_list:${customList.id}"
        val isSubExpanded = expandedSubsections.contains(subKey) || hasSearch
        out.add(
            PickerRowItem.MyListSubHeader(
                list = customList,
                index = idx,
                totalLists = filteredLists.size,
                isExpanded = isSubExpanded
            )
        )
        if (isSubExpanded) {
            val visibleItems = customList.items.filter { isHoldOrScrubGesture || it !in scrubTokens }
            if (visibleItems.isEmpty()) {
                out.add(PickerRowItem.MyListEmptyItemsRow(customList.id))
            } else {
                visibleItems.forEachIndexed { itemIdx, tok ->
                    val label = labelCache[tok]
                        ?: (context?.let { resolveDynamicTokenLabel(it, tok) } ?: tok)
                    out.add(
                        PickerRowItem.MyListItemRow(
                            listId = customList.id,
                            token = tok,
                            label = label,
                            index = itemIdx,
                            totalItems = visibleItems.size
                        )
                    )
                }
            }
        }
    }
}

@Composable
internal fun PickerMyListsHeaderRow(
    item: PickerRowItem.MyListsHeader,
    dynamicPrimary: Color,
    dynamicSecondary: Color,
    onClick: () -> Unit,
    onCreateList: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(LightspeedStyle.colors.textPrimary.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.FolderSpecial,
            contentDescription = null,
            tint = dynamicPrimary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = "${lsString(R.string.picker_my_lists_title)} (${item.listCount})",
            color = LightspeedStyle.colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(dynamicPrimary.copy(alpha = 0.16f))
                .border(0.8.dp, dynamicPrimary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .clickable(onClick = onCreateList)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = lsString(R.string.picker_my_lists_new),
                    tint = dynamicPrimary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = lsString(R.string.picker_my_lists_new),
                    color = dynamicPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = dynamicSecondary,
            modifier = Modifier
                .size(20.dp)
                .rotate(if (item.isExpanded) 180f else 0f)
        )
    }
}

@Composable
internal fun PickerMyListsEmptyRow(
    dynamicPrimary: Color,
    onCreateList: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(LightspeedStyle.colors.textPrimary.copy(alpha = 0.03f))
            .clickable(onClick = onCreateList)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = lsString(R.string.picker_my_lists_empty),
            color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.8f),
            fontSize = 11.5.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Default.PlaylistAdd,
            contentDescription = null,
            tint = dynamicPrimary,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun PickerMyListSubHeaderRow(
    item: PickerRowItem.MyListSubHeader,
    isEditingItemsTarget: Boolean,
    dynamicPrimary: Color,
    dynamicSecondary: Color,
    onToggleExpand: () -> Unit,
    onToggleAddItemsMode: () -> Unit,
    onRename: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val bgColor = if (isEditingItemsTarget) {
        dynamicPrimary.copy(alpha = 0.16f)
    } else {
        LightspeedStyle.colors.textPrimary.copy(alpha = 0.045f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor)
            .then(
                if (isEditingItemsTarget) {
                    Modifier.border(1.dp, dynamicPrimary.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = dynamicPrimary,
            modifier = Modifier
                .size(18.dp)
                .rotate(if (item.isExpanded) 0f else -90f)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${item.list.name} (${item.list.items.size})",
                color = LightspeedStyle.colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallListActionIcon(
                icon = if (isEditingItemsTarget) Icons.Default.PlaylistAddCheck else Icons.Default.PlaylistAdd,
                contentDescription = lsString(R.string.picker_my_lists_add_items),
                tint = if (isEditingItemsTarget) dynamicPrimary else dynamicSecondary,
                onClick = onToggleAddItemsMode
            )
            if (item.index > 0) {
                SmallListActionIcon(
                    icon = Icons.Default.KeyboardArrowUp,
                    contentDescription = lsString(R.string.picker_my_lists_move_up),
                    tint = LightspeedStyle.colors.textSecondary,
                    onClick = onMoveUp
                )
            }
            if (item.index < item.totalLists - 1) {
                SmallListActionIcon(
                    icon = Icons.Default.KeyboardArrowDown,
                    contentDescription = lsString(R.string.picker_my_lists_move_down),
                    tint = LightspeedStyle.colors.textSecondary,
                    onClick = onMoveDown
                )
            }
            SmallListActionIcon(
                icon = Icons.Default.Edit,
                contentDescription = lsString(R.string.picker_my_lists_rename),
                tint = LightspeedStyle.colors.textSecondary,
                onClick = onRename
            )
            SmallListActionIcon(
                icon = Icons.Default.DeleteOutline,
                contentDescription = lsString(R.string.picker_my_lists_delete),
                tint = LightspeedStyle.colors.accentDanger.copy(alpha = 0.85f),
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun SmallListActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
internal fun PickerMyListEmptyItemsRow(
    dynamicPrimary: Color,
    onStartAddItems: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 6.dp, top = 2.dp, bottom = 3.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(LightspeedStyle.colors.textPrimary.copy(alpha = 0.025f))
            .clickable(onClick = onStartAddItems)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = lsString(R.string.picker_my_lists_empty_items),
            color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.78f),
            fontSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = lsString(R.string.picker_my_lists_add_items),
            color = dynamicPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PickerMyListItemRow(
    item: PickerRowItem.MyListItemRow,
    isChecked: Boolean,
    context: Context,
    dynamicPrimary: Color,
    onSelect: () -> Unit,
    onLongClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    var iconBitmap by remember(item.token) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.token) {
        iconBitmap = withContext(Dispatchers.IO) {
            when {
                item.token.startsWith("app:") -> {
                    val pkg = item.token.removePrefix("app:")
                    LightspeedActionRegistry.getIconBitmap(context, pkg)
                }
                item.token.startsWith("shortcut:") || item.token.startsWith("custom:") -> {
                    LightspeedShortcutManager.resolveIconBitmap(context, item.token)
                        ?: run {
                            val pkg = LightspeedShortcutManager.parseToken(item.token).packageName
                            if (pkg.isNotBlank()) LightspeedIconManager.getIconBitmap(context, pkg) else null
                        }
                }
                else -> null
            }
        }
    }

    val typeBadge = remember(item.token) {
        when {
            item.token.startsWith("app:") -> lsString(R.string.picker_my_lists_badge_app)
            item.token.contains("type=activity") -> lsString(R.string.picker_my_lists_badge_activity)
            item.token.contains("type=app_shortcut") -> lsString(R.string.picker_my_lists_badge_app_shortcut)
            item.token.contains("type=home_shortcut") || item.token.contains("type=pinned") || item.token.contains("type=intent") ->
                lsString(R.string.picker_my_lists_badge_home_shortcut)
            item.token.startsWith("bot:") -> lsString(R.string.picker_my_lists_badge_macro)
            else -> lsString(R.string.picker_my_lists_badge_system)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 4.dp, top = 1.dp, bottom = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isChecked) dynamicPrimary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .combinedClickable(
                onClick = onSelect,
                onLongClick = onLongClick
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap!!.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
        } else {
            Icon(
                imageVector = resolveSystemActionIcon(item.token),
                contentDescription = null,
                tint = dynamicPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.label,
                color = LightspeedStyle.colors.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = typeBadge,
                color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.72f),
                fontSize = 10.sp,
                maxLines = 1
            )
        }
        if (isChecked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = dynamicPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        if (item.index > 0) {
            SmallListActionIcon(
                icon = Icons.Default.KeyboardArrowUp,
                contentDescription = lsString(R.string.picker_my_lists_move_up),
                tint = LightspeedStyle.colors.textSecondary.copy(alpha = 0.75f),
                onClick = onMoveUp
            )
        }
        if (item.index < item.totalItems - 1) {
            SmallListActionIcon(
                icon = Icons.Default.KeyboardArrowDown,
                contentDescription = lsString(R.string.picker_my_lists_move_down),
                tint = LightspeedStyle.colors.textSecondary.copy(alpha = 0.75f),
                onClick = onMoveDown
            )
        }
        SmallListActionIcon(
            icon = Icons.Default.Close,
            contentDescription = lsString(R.string.picker_my_lists_remove_item),
            tint = LightspeedStyle.colors.textSecondary.copy(alpha = 0.75f),
            onClick = onRemove
        )
    }
}

@Composable
internal fun PickerMyListAddBanner(
    targetList: ActionCustomList,
    dynamicPrimary: Color,
    onDone: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(dynamicPrimary.copy(alpha = 0.16f))
            .border(1.dp, dynamicPrimary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.PlaylistAdd,
            contentDescription = null,
            tint = dynamicPrimary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = lsString(R.string.picker_my_lists_adding_banner, targetList.name),
                color = LightspeedStyle.colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = lsString(R.string.picker_my_lists_adding_hint),
                color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.85f),
                fontSize = 10.5.sp
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(dynamicPrimary)
                .clickable(onClick = onDone)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = lsString(R.string.picker_my_lists_done),
                color = Color.Black,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
internal fun MyListNameDialog(
    title: String,
    initialName: String,
    dynamicPrimary: Color,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    DeckDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                color = LightspeedStyle.colors.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = lsString(R.string.picker_my_lists_name_hint),
                            color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.6f)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = dynamicPrimary,
                        unfocusedBorderColor = LightspeedStyle.colors.textSecondary.copy(alpha = 0.35f),
                        focusedTextColor = LightspeedStyle.colors.textPrimary,
                        unfocusedTextColor = LightspeedStyle.colors.textPrimary,
                        cursorColor = dynamicPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = dynamicPrimary)
            ) {
                Text(lsString(R.string.cc_common_save), color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(lsString(R.string.cc_common_cancel), color = LightspeedStyle.colors.textSecondary)
            }
        }
    )
}

@Composable
internal fun MyListDeleteConfirmDialog(
    listName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    DeckDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = lsString(R.string.picker_my_lists_delete_title),
                color = LightspeedStyle.colors.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        },
        text = {
            Text(
                text = lsString(R.string.picker_my_lists_delete_body, listName),
                color = LightspeedStyle.colors.textSecondary,
                fontSize = 13.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = LightspeedStyle.colors.accentDanger)
            ) {
                Text(lsString(R.string.picker_my_lists_delete), color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(lsString(R.string.cc_common_cancel), color = LightspeedStyle.colors.textSecondary)
            }
        }
    )
}
