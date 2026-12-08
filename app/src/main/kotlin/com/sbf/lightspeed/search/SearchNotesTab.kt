package com.sbf.lightspeed.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NotesShelfView { ACTIVE, TRASH }

/**
 * Full-width Notes tab storing local `.md` files with:
 * - Single persistent Scratchpad Draft + Trash edge strip (no user folders, no Archive).
 * - Long-press morphs the note row in-place into a 3-slot bar: Pin (start) | Delete (dead-center) | Multi-Select (end).
 * - Soft-delete to Trash backed by an inline Lightspeed bottom toast with timed Undo.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchNotesTab(
    activeDraft: ActiveNoteDraft?,
    notesVersion: Int,
    focusTrigger: Int,
    onOpenDraft: (ActiveNoteDraft) -> Unit,
    onDraftContentChange: (String) -> Unit,
    onCloseEditor: () -> Unit,
    onPromoteScratchpad: () -> Unit,
    onClearScratchpad: () -> Unit,
    onSoftDeleteNotes: (List<DeletedNoteUndoItem>) -> Unit,
    onNotesMutated: () -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val editorFocusRequester = remember { FocusRequester() }
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    val prefs = remember { context.defaultPrefs() }
    var shelfView by remember { mutableStateOf(NotesShelfView.ACTIVE) }
    var sortMode by remember {
        mutableStateOf(NoteSortMode.fromWire(prefs.getString(LightspeedPreferences.KEY_SEARCH_NOTES_SORT, NoteSortMode.MODIFIED.wire)))
    }
    var actionBarFileName by remember { mutableStateOf<String?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var inlineToastMessage by remember { mutableStateOf<String?>(null) }
    var showSortFlyout by remember { mutableStateOf(false) }

    val safSyncEpoch by com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.syncDataEpoch.collectAsState()
    val notes = remember(notesVersion, safSyncEpoch, activeDraft?.fileName, sortMode) { SearchNotesStore.list(context, sortMode) }
    val trashNotes = remember(notesVersion, safSyncEpoch, shelfView) { SearchNotesStore.listTrash(context) }
    val hasScratchpadContent = remember(notesVersion, safSyncEpoch, activeDraft?.content) { SearchNotesStore.hasDraftContent(context) }

    LaunchedEffect(shelfView) {
        actionBarFileName = null
        multiSelectMode = false
        selectedFiles = emptySet()
        confirmEmptyTrash = false
    }
    LaunchedEffect(confirmEmptyTrash) {
        if (confirmEmptyTrash) {
            delay(3200)
            confirmEmptyTrash = false
        }
    }
    LaunchedEffect(inlineToastMessage) {
        if (inlineToastMessage != null) {
            delay(2600)
            inlineToastMessage = null
        }
    }

    if (activeDraft != null) {
        var tfv by remember(activeDraft.fileName) {
            mutableStateOf(TextFieldValue(activeDraft.content, TextRange(activeDraft.content.length)))
        }
        LaunchedEffect(activeDraft.fileName, activeDraft.content) {
            if (tfv.text != activeDraft.content) {
                tfv = TextFieldValue(activeDraft.content, TextRange(activeDraft.content.length))
            }
        }
        LaunchedEffect(activeDraft.fileName, focusTrigger) {
            if (focusTrigger > 0) {
                delay(45)
                editorFocusRequester.requestFocus()
                keyboard?.show()
            }
        }
        Column(Modifier.fillMaxSize().padding(top = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCloseEditor() }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = lsString(R.string.search_back_cd),
                        tint = lsColors.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (activeDraft.isScratchpad) {
                            lsString(R.string.search_scratchpad_title)
                        } else {
                            lsString(R.string.search_note_editor_title)
                        },
                        color = lsColors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (activeDraft.isScratchpad) {
                    if (tfv.text.isNotBlank()) {
                        Text(
                            text = lsString(R.string.search_scratchpad_clear),
                            color = lsColors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onClearScratchpad() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = lsString(R.string.search_scratchpad_promote),
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onPromoteScratchpad() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    } else {
                        Text(
                            text = lsString(R.string.ls_close),
                            color = colors.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onCloseEditor() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Text(
                        lsString(R.string.search_save),
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onCloseEditor() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.6f), thickness = 0.6.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 2.dp)
            ) {
                if (tfv.text.isEmpty()) {
                    Text(
                        text = if (activeDraft.isScratchpad) {
                            lsString(R.string.search_scratchpad_hint)
                        } else {
                            lsString(R.string.search_note_hint)
                        },
                        color = lsColors.textSecondary,
                        fontSize = 13.sp
                    )
                }
                BasicTextField(
                    value = tfv,
                    onValueChange = { next ->
                        tfv = next
                        onDraftContentChange(next.text)
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = lsColors.textPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxSize().focusRequester(editorFocusRequester)
                )
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(top = 6.dp)) {
        if (multiSelectMode && shelfView == NotesShelfView.ACTIVE) {
            // 3-slot multi-select bar: Count (start) | Delete (isolated dead-center) | Done (end)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lsString(R.string.search_notes_selected_count, selectedFiles.size),
                    color = lsColors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                val canDelete = selectedFiles.isNotEmpty()
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canDelete) colors.error.copy(alpha = 0.16f) else lsColors.textPrimary.copy(alpha = 0.05f))
                        .clickable(enabled = canDelete) {
                            LightspeedHapticEngine.searchHubTick(context)
                            val deleted = selectedFiles.mapNotNull { file ->
                                SearchNotesStore.softDeleteToTrash(context, file)
                            }
                            multiSelectMode = false
                            selectedFiles = emptySet()
                            if (deleted.isNotEmpty()) {
                                onSoftDeleteNotes(deleted)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = lsString(R.string.search_note_delete),
                        tint = if (canDelete) colors.error else lsColors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = lsString(R.string.search_note_delete),
                        color = if (canDelete) colors.error else lsColors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        text = lsString(R.string.cc_dlg_done),
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                multiSelectMode = false
                                selectedFiles = emptySet()
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        } else {
            // Compact edge header: Notes / Trash + Scratchpad entry + New note
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (shelfView == NotesShelfView.TRASH) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { shelfView = NotesShelfView.ACTIVE }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = lsString(R.string.search_back_cd),
                            tint = lsColors.textPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = lsString(R.string.search_note_trash),
                            color = colors.primary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    if (trashNotes.isNotEmpty()) {
                        Text(
                            text = if (confirmEmptyTrash) {
                                lsString(R.string.search_note_confirm_empty_trash)
                            } else {
                                lsString(R.string.search_note_empty_trash)
                            },
                            color = colors.error,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (confirmEmptyTrash) colors.error.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable {
                                    LightspeedHapticEngine.searchHubTick(context)
                                    if (!confirmEmptyTrash) {
                                        confirmEmptyTrash = true
                                    } else {
                                        confirmEmptyTrash = false
                                        SearchNotesStore.emptyTrash(context)
                                        inlineToastMessage = lsString(R.string.search_note_trash_emptied)
                                        onNotesMutated()
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    val sortOptions = listOf(
                        NoteSortMode.MODIFIED to R.string.search_sort_modified,
                        NoteSortMode.CREATED to R.string.search_sort_created,
                        NoteSortMode.ALPHA to R.string.search_sort_alpha,
                        NoteSortMode.CUSTOM to R.string.search_sort_custom
                    )
                    val activeSortLabel = lsString(sortOptions.firstOrNull { it.first == sortMode }?.second ?: R.string.search_sort_modified)

                    // Start cluster: Sort (matching Actions toolbar symmetry)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (showSortFlyout) colors.primary.copy(alpha = 0.2f)
                                else lsColors.textPrimary.copy(alpha = 0.06f)
                            )
                            .border(
                                0.6.dp,
                                if (showSortFlyout) colors.primary.copy(alpha = 0.65f) else lsColors.borderSubtle,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                LightspeedHapticEngine.searchHubTick(context)
                                showSortFlyout = !showSortFlyout
                            }
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Sort,
                            contentDescription = lsString(R.string.search_sort_button_cd),
                            tint = colors.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = activeSortLabel,
                            color = lsColors.textPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = lsColors.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    // End cluster: Scratchpad + Trash + New
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                LightspeedHapticEngine.searchHubTick(context)
                                onOpenDraft(
                                    ActiveNoteDraft(
                                        fileName = SearchNotesRepo.DRAFT_FILE,
                                        content = SearchNotesStore.readDraft(context),
                                        persisted = hasScratchpadContent,
                                        isScratchpad = true
                                    )
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (hasScratchpadContent) colors.primary
                                    else lsColors.textSecondary.copy(alpha = 0.65f)
                                )
                        )
                        Text(
                            text = lsString(R.string.search_scratchpad_title),
                            color = if (hasScratchpadContent) colors.primary else lsColors.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (hasScratchpadContent) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                        if (hasScratchpadContent) {
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary)
                            )
                        }
                    }

                    Text(
                        text = if (trashNotes.isNotEmpty()) {
                            "${lsString(R.string.search_note_trash)} (${trashNotes.size})"
                        } else {
                            lsString(R.string.search_note_trash)
                        },
                        color = lsColors.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                LightspeedHapticEngine.searchHubTick(context)
                                showSortFlyout = false
                                shelfView = NotesShelfView.TRASH
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    )

                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                LightspeedHapticEngine.searchHubTick(context)
                                showSortFlyout = false
                                onOpenDraft(
                                    ActiveNoteDraft(
                                        fileName = "note_${System.currentTimeMillis()}.md",
                                        content = "",
                                        persisted = false,
                                        isScratchpad = false
                                    )
                                )
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = colors.primary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(lsString(R.string.search_note_new), color = colors.primary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            if (shelfView == NotesShelfView.ACTIVE && showSortFlyout) {
                val sortOptions = listOf(
                    NoteSortMode.MODIFIED to R.string.search_sort_modified,
                    NoteSortMode.CREATED to R.string.search_sort_created,
                    NoteSortMode.ALPHA to R.string.search_sort_alpha,
                    NoteSortMode.CUSTOM to R.string.search_sort_custom
                )
                InlineSortFlyout(
                    options = sortOptions.map { (mode, res) -> mode to lsString(res) },
                    selected = sortMode,
                    onSelect = { mode ->
                        LightspeedHapticEngine.searchHubTick(context)
                        sortMode = mode
                        prefs.edit().putString(LightspeedPreferences.KEY_SEARCH_NOTES_SORT, mode.wire).apply()
                        showSortFlyout = false
                    }
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.5.dp)

        val visibleNotes = when (shelfView) {
            NotesShelfView.ACTIVE -> notes
            NotesShelfView.TRASH -> trashNotes
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (visibleNotes.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when (shelfView) {
                            NotesShelfView.ACTIVE -> lsString(R.string.search_note_empty)
                            NotesShelfView.TRASH -> lsString(R.string.search_note_trash_empty)
                        },
                        color = lsColors.textSecondary,
                        fontSize = 13.sp
                    )
                    if (shelfView == NotesShelfView.ACTIVE) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = lsString(R.string.search_note_scratchpad_hint),
                            color = lsColors.textSecondary.copy(alpha = 0.8f),
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                val density = LocalDensity.current
                val dragStepPx = with(density) { 44.dp.toPx() }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visibleNotes, key = { it.fileName }) { note ->
                        val isSelected = note.fileName in selectedFiles
                        val showInlineActions = shelfView == NotesShelfView.ACTIVE &&
                            !multiSelectMode &&
                            actionBarFileName == note.fileName
                        val showDragHandle = shelfView == NotesShelfView.ACTIVE &&
                            !multiSelectMode &&
                            sortMode == NoteSortMode.CUSTOM &&
                            !showInlineActions

                        Column(Modifier.fillMaxWidth()) {
                            if (showInlineActions) {
                                // Morph long-pressed row IN-PLACE into 3-slot bar: Pin (start) | Delete (dead-center) | Multi-Select (end)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.primary.copy(alpha = 0.10f))
                                        .combinedClickable(
                                            onClick = {
                                                LightspeedHapticEngine.searchHubTick(context)
                                                actionBarFileName = null
                                            },
                                            onLongClick = {
                                                LightspeedHapticEngine.searchHubTick(context)
                                                actionBarFileName = null
                                            }
                                        )
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Start slot: Pin / Unpin
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        Row(
                                            modifier = Modifier
                                                .heightIn(min = 36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    LightspeedHapticEngine.searchHubTick(context)
                                                    SearchNotesStore.togglePin(context, note.fileName)
                                                    actionBarFileName = null
                                                    onNotesMutated()
                                                }
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.PushPin,
                                                contentDescription = null,
                                                tint = if (note.isPinned) colors.primary else lsColors.textPrimary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = if (note.isPinned) lsString(R.string.search_note_unpin) else lsString(R.string.search_note_pin),
                                                color = if (note.isPinned) colors.primary else lsColors.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    // Dead-center isolated slot: Delete
                                    Row(
                                        modifier = Modifier
                                            .heightIn(min = 36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.error.copy(alpha = 0.14f))
                                            .clickable {
                                                LightspeedHapticEngine.searchHubTick(context)
                                                actionBarFileName = null
                                                val deleted = SearchNotesStore.softDeleteToTrash(context, note.fileName)
                                                if (deleted != null) {
                                                    onSoftDeleteNotes(listOf(deleted))
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = colors.error,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = lsString(R.string.search_note_delete),
                                            color = colors.error,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }

                                    // End slot: Multi-Select
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                        Row(
                                            modifier = Modifier
                                                .heightIn(min = 36.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    LightspeedHapticEngine.searchHubTick(context)
                                                    actionBarFileName = null
                                                    multiSelectMode = true
                                                    selectedFiles = setOf(note.fileName)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Checklist,
                                                contentDescription = null,
                                                tint = lsColors.textPrimary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = lsString(R.string.search_note_select),
                                                color = lsColors.textPrimary,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSelected) colors.primary.copy(alpha = 0.10f)
                                            else androidx.compose.ui.graphics.Color.Transparent
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                when {
                                                    multiSelectMode && shelfView == NotesShelfView.ACTIVE -> {
                                                        selectedFiles = if (isSelected) selectedFiles - note.fileName else selectedFiles + note.fileName
                                                    }
                                                    shelfView == NotesShelfView.ACTIVE -> {
                                                        actionBarFileName = null
                                                        onOpenDraft(
                                                            ActiveNoteDraft(
                                                                fileName = note.fileName,
                                                                content = note.body,
                                                                persisted = true,
                                                                isScratchpad = false
                                                            )
                                                        )
                                                    }
                                                }
                                            },
                                            onLongClick = {
                                                if (shelfView == NotesShelfView.ACTIVE && !multiSelectMode) {
                                                    LightspeedHapticEngine.searchHubTick(context)
                                                    actionBarFileName = note.fileName
                                                }
                                            }
                                        )
                                        .padding(horizontal = 4.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (multiSelectMode && shelfView == NotesShelfView.ACTIVE) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                            contentDescription = null,
                                            tint = if (isSelected) colors.primary else lsColors.textSecondary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    } else if (showDragHandle) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 36.dp, height = 36.dp)
                                                .pointerInput(note.fileName, visibleNotes.size) {
                                                    var dragAccum = 0f
                                                    detectVerticalDragGestures(
                                                        onDragStart = {
                                                            dragAccum = 0f
                                                            LightspeedHapticEngine.searchHubTick(context)
                                                        },
                                                        onVerticalDrag = { change, dragAmount ->
                                                            change.consume()
                                                            dragAccum += dragAmount
                                                            val steps = (dragAccum / dragStepPx).toInt()
                                                            if (steps != 0) {
                                                                dragAccum -= steps * dragStepPx
                                                                val currentNames = visibleNotes.map { it.fileName }
                                                                val fromIdx = currentNames.indexOf(note.fileName)
                                                                if (fromIdx >= 0) {
                                                                    val samePin = visibleNotes[fromIdx].isPinned
                                                                    val toIdx = (fromIdx + steps).coerceIn(0, currentNames.lastIndex)
                                                                    if (toIdx != fromIdx && visibleNotes[toIdx].isPinned == samePin) {
                                                                        val reordered = reorderCustomNoteOrder(currentNames, fromIdx, toIdx)
                                                                        SearchNotesStore.saveCustomOrder(context, reordered)
                                                                        LightspeedHapticEngine.searchHubTick(context)
                                                                        onNotesMutated()
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    )
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DragHandle,
                                                contentDescription = lsString(R.string.search_note_drag_cd),
                                                tint = lsColors.textSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(2.dp))
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            if (note.isPinned && shelfView == NotesShelfView.ACTIVE) {
                                                Icon(
                                                    Icons.Default.PushPin,
                                                    contentDescription = null,
                                                    tint = colors.primary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Text(
                                                note.title,
                                                color = lsColors.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                dateFmt.format(Date(note.modifiedMs)),
                                                color = lsColors.textSecondary,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        if (note.preview.isNotBlank()) {
                                            Text(
                                                note.preview,
                                                color = lsColors.textSecondary,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (shelfView == NotesShelfView.TRASH) {
                                        IconButton(
                                            onClick = {
                                                SearchNotesStore.restoreFromTrash(
                                                    context,
                                                    DeletedNoteUndoItem(note.fileName, wasPinned = false)
                                                )
                                                onNotesMutated()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Restore,
                                                contentDescription = lsString(R.string.search_note_restore),
                                                tint = colors.primary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                SearchNotesStore.permanentlyDeleteFromTrash(context, note.fileName)
                                                inlineToastMessage = lsString(R.string.search_note_deleted_permanently)
                                                onNotesMutated()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteForever,
                                                contentDescription = lsString(R.string.search_note_delete),
                                                tint = colors.error,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                        }
                    }
                }
            }
            inlineToastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(lsColors.dialogSurface.copy(alpha = 0.96f))
                        .border(0.7.dp, lsColors.borderSubtle, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(msg, color = lsColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
