package com.sbf.lightspeed.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.flow.distinctUntilChanged

private val RAIL_WIDTH = 38.dp
private val HEADER_HEIGHT = 54.dp
private val TAB_START_Y = 58.dp
internal const val SEARCH_TAB_COUNT = 3
internal const val SEARCH_PAGER_VIRTUAL_COUNT = 30_000
internal const val SEARCH_PAGER_BASE_PAGE = 15_000

internal fun wrapTabIndex(page: Int, count: Int = SEARCH_TAB_COUNT): Int =
    ((page % count) + count) % count

internal fun shortestTabDelta(fromTab: Int, toTab: Int, count: Int = SEARCH_TAB_COUNT): Int {
    val from = wrapTabIndex(fromTab, count)
    val to = wrapTabIndex(toTab, count)
    val raw = to - from
    return when {
        raw > count / 2 -> raw - count
        raw < -count / 2 -> raw + count
        else -> raw
    }
}

/**
 * Unified, card-free Dashboard + Continuous Morphing Curtain (`curtain`: 0 -> 1).
 *
 * - Weather + Date holds a single stable 54dp height (zero IME double-jump) and narrows into
 *   the opposite `<= 40dp` edge rail while typing.
 * - The 3 typographic underline-only Tabs (`Agenda` / `Tasks` / `Notes`) support smooth horizontal
 *   wrap-around swiping (`Notes <-> Agenda`) and morph into 3 invoking-side Quick-Capture icons.
 */
@Composable
fun SearchDashboardMorphLayer(
    curtain: Float,
    fullWidth: Dp,
    invokedFromLeft: Boolean,
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    onWeatherHeaderClick: (SearchWeatherEngine.WeatherSnapshot) -> Unit,
    onCaptureEvent: () -> Unit,
    onCaptureTask: () -> Unit,
    onCaptureNote: () -> Unit,
    onCaptureScratchpad: () -> Unit = {},
    addTaskSignal: Int,
    addTaskSeedTitle: String = "",
    agendaRefreshSignal: Int,
    tasksRefreshSignal: Int,
    onRequestMoveToHabit: (AgendaEvent) -> Unit,
    activeNoteDraft: ActiveNoteDraft?,
    notesVersion: Int,
    noteFocusTrigger: Int,
    onOpenNoteDraft: (ActiveNoteDraft) -> Unit,
    onNoteDraftContentChange: (String) -> Unit,
    onCloseNoteEditor: () -> Unit,
    onPromoteScratchpad: () -> Unit,
    onClearScratchpad: () -> Unit,
    onSoftDeleteNotes: (List<DeletedNoteUndoItem>) -> Unit,
    onNotesMutated: () -> Unit,
    contentLayoutDirection: LayoutDirection
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val bodyAlpha = (1f - curtain * 1.6f).coerceIn(0f, 1f)
    val railAlpha = ((curtain - 0.2f) / 0.8f).coerceIn(0f, 1f)
    val isEditingNote = activeTab == 2 && activeNoteDraft != null

    val tabs = listOf(
        R.string.search_tab_agenda,
        R.string.search_tab_tasks,
        R.string.search_tab_notes
    )
    val railActions = listOf(
        Triple(R.string.search_tab_agenda, Icons.Default.CalendarMonth, onCaptureEvent),
        Triple(R.string.search_tab_tasks, Icons.Default.CheckCircle, onCaptureTask),
        Triple(R.string.search_tab_notes, Icons.Default.Edit, onCaptureNote),
        Triple(R.string.search_target_quick_note, Icons.Default.StickyNote2, onCaptureScratchpad)
    )

    Box(Modifier.fillMaxSize()) {
        WeatherDateMorph(
            curtain = curtain,
            invokedFromLeft = invokedFromLeft,
            fullWidth = fullWidth,
            railWidth = RAIL_WIDTH,
            onHeaderClick = onWeatherHeaderClick
        )

        if (bodyAlpha > 0.01f) {
            SearchDashboardPagerBody(
                bodyAlpha = bodyAlpha,
                canSwipeTabs = curtain < 0.25f && !isEditingNote,
                invokedFromLeft = invokedFromLeft,
                activeTab = activeTab,
                onSelectTab = onSelectTab,
                addTaskSignal = addTaskSignal,
                addTaskSeedTitle = addTaskSeedTitle,
                agendaRefreshSignal = agendaRefreshSignal,
                tasksRefreshSignal = tasksRefreshSignal,
                onRequestMoveToHabit = onRequestMoveToHabit,
                activeNoteDraft = activeNoteDraft,
                notesVersion = notesVersion,
                noteFocusTrigger = noteFocusTrigger,
                onOpenNoteDraft = onOpenNoteDraft,
                onNoteDraftContentChange = onNoteDraftContentChange,
                onCloseNoteEditor = onCloseNoteEditor,
                onPromoteScratchpad = onPromoteScratchpad,
                onClearScratchpad = onClearScratchpad,
                onSoftDeleteNotes = onSoftDeleteNotes,
                onNotesMutated = onNotesMutated,
                contentLayoutDirection = contentLayoutDirection
            )

            val tabSlotWidth = fullWidth / 3f
            tabs.forEachIndexed { index, labelRes ->
                val selected = index == activeTab
                val x = tabSlotWidth * index

                Box(
                    Modifier
                        .offset { IntOffset(x.roundToPx(), TAB_START_Y.roundToPx()) }
                        .width(tabSlotWidth)
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .graphicsLayer { alpha = bodyAlpha }
                        .clickable(enabled = curtain < 0.5f) {
                            if (index != activeTab) {
                                LightspeedHapticEngine.searchHubTick(context)
                            }
                            onSelectTab(index)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            lsString(labelRes),
                            color = if (selected) colors.primary else lsColors.textSecondary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier
                                .width(28.dp)
                                .height(1.5.dp)
                                .background(if (selected) colors.primary else Color.Transparent)
                        )
                    }
                }
            }
        }

        if (railAlpha > 0.01f) {
            Column(
                Modifier
                    .align(if (invokedFromLeft) Alignment.TopStart else Alignment.TopEnd)
                    .width(RAIL_WIDTH)
                    .padding(top = 6.dp)
                    .graphicsLayer { alpha = railAlpha },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                railActions.forEach { (labelRes, icon, captureAction) ->
                    Box(
                        Modifier
                            .size(width = RAIL_WIDTH, height = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = curtain >= 0.5f) {
                                LightspeedHapticEngine.searchHubTick(context)
                                captureAction()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        BareVectorQuickCaptureIcon(
                            icon = icon,
                            contentDescription = lsString(labelRes)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchDashboardPagerBody(
    bodyAlpha: Float,
    canSwipeTabs: Boolean,
    invokedFromLeft: Boolean,
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    addTaskSignal: Int,
    addTaskSeedTitle: String,
    agendaRefreshSignal: Int,
    tasksRefreshSignal: Int,
    onRequestMoveToHabit: (AgendaEvent) -> Unit,
    activeNoteDraft: ActiveNoteDraft?,
    notesVersion: Int,
    noteFocusTrigger: Int,
    onOpenNoteDraft: (ActiveNoteDraft) -> Unit,
    onNoteDraftContentChange: (String) -> Unit,
    onCloseNoteEditor: () -> Unit,
    onPromoteScratchpad: () -> Unit,
    onClearScratchpad: () -> Unit,
    onSoftDeleteNotes: (List<DeletedNoteUndoItem>) -> Unit,
    onNotesMutated: () -> Unit,
    contentLayoutDirection: LayoutDirection
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    val pagerState = rememberPagerState(
        initialPage = SEARCH_PAGER_BASE_PAGE + activeTab.coerceIn(0, SEARCH_TAB_COUNT - 1)
    ) { SEARCH_PAGER_VIRTUAL_COUNT }
    val latestActiveTab by rememberUpdatedState(activeTab)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)
    var mountedSynced by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val cur = wrapTabIndex(pagerState.currentPage)
        val desired = latestActiveTab.coerceIn(0, SEARCH_TAB_COUNT - 1)
        if (cur != desired) {
            val delta = shortestTabDelta(cur, desired)
            pagerState.scrollToPage(pagerState.currentPage + delta)
        }
        mountedSynced = true
    }

    LaunchedEffect(pagerState, mountedSynced) {
        if (!mountedSynced) return@LaunchedEffect
        snapshotFlow { pagerState.isScrollInProgress to wrapTabIndex(pagerState.settledPage) }
            .distinctUntilChanged()
            .collect { (scrolling, tab) ->
                if (!scrolling && tab != latestActiveTab) {
                    LightspeedHapticEngine.searchHubTick(context)
                    latestOnSelectTab(tab)
                }
            }
    }
    LaunchedEffect(activeTab, mountedSynced) {
        if (!mountedSynced) return@LaunchedEffect
        val cur = wrapTabIndex(pagerState.currentPage)
        if (cur != activeTab) {
            val delta = shortestTabDelta(cur, activeTab)
            if (pagerState.isScrollInProgress) {
                pagerState.scrollToPage(pagerState.currentPage + delta)
            } else {
                pagerState.animateScrollToPage(pagerState.currentPage + delta)
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = HEADER_HEIGHT)
            .graphicsLayer { alpha = bodyAlpha }
            .pointerInput(Unit) { detectTapGestures { /* keep dashboard taps from dismissing scrim */ } }
    ) {
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.7f), thickness = 0.6.dp)
        Spacer(Modifier.height(40.dp))
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = canSwipeTabs,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { virtualPage ->
            val tabIndex = wrapTabIndex(virtualPage)
            CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                Box(Modifier.fillMaxSize()) {
                    when (tabIndex) {
                        0 -> SearchAgendaTab(
                            invokedFromLeft = invokedFromLeft,
                            refreshSignal = agendaRefreshSignal,
                            onRequestMoveToHabit = onRequestMoveToHabit
                        )
                        1 -> SearchTasksTab(
                            openAddSignal = addTaskSignal,
                            seedTitle = addTaskSeedTitle,
                            refreshSignal = tasksRefreshSignal
                        )
                        else -> SearchNotesTab(
                            activeDraft = activeNoteDraft,
                            notesVersion = notesVersion,
                            focusTrigger = noteFocusTrigger,
                            onOpenDraft = onOpenNoteDraft,
                            onDraftContentChange = onNoteDraftContentChange,
                            onCloseEditor = onCloseNoteEditor,
                            onPromoteScratchpad = onPromoteScratchpad,
                            onClearScratchpad = onClearScratchpad,
                            onSoftDeleteNotes = onSoftDeleteNotes,
                            onNotesMutated = onNotesMutated
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BareVectorQuickCaptureIcon(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    Box(modifier.size(28.dp)) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = lsColors.textPrimary,
            modifier = Modifier.size(20.dp).align(Alignment.Center)
        )
        Icon(
            Icons.Default.Add,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(11.dp).align(Alignment.BottomEnd)
        )
    }
}
