package com.sbf.lightspeed.search

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedShortcutManager
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay

private const val WHEEL_LAST = "last"
private const val WHEEL_FAVORITE = "favorite"

/**
 * Search Hub root. Renders a single unified dark canvas over Category Cruise with zero flash.
 * Curtain morph: while typing, the pre-calendar Weather + Date header and 3-tab strip smoothly split
 * outward into <=40dp edge rails flanking the center results (Quick-Capture on invoking edge, Weather/Date opposite).
 */
@Composable
fun SearchHubScreen(
    mode: SearchHubMode,
    invokedFromLeft: Boolean,
    initialTab: Int = 0,
    openQuickNote: Boolean = false,
    sessionNonce: Int = 0,
    settingsRevision: Int = 0,
    hostTopInsetPx: Int = 0,
    hostBottomInsetPx: Int = 0,
    hostLeftInsetPx: Int = 0,
    hostRightInsetPx: Int = 0,
    hostImeBottomPx: Int = 0,
    windowFocused: Boolean = true,
    onExit: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lsColors = LightspeedStyle.colors
    val prefs = remember { context.defaultPrefs() }
    val engines = remember(settingsRevision) {
        SearchEngineCatalog.enabledEngines(context).ifEmpty { SearchEngineCatalog.allEngines(context).take(1) }
    }
    var wheelMode by remember { mutableStateOf(prefs.getString(LightspeedPreferences.KEY_SEARCH_WHEEL_MODE, WHEEL_LAST) ?: WHEEL_LAST) }
    var selectedId by remember {
        val key = if (wheelMode == WHEEL_FAVORITE) LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE else LightspeedPreferences.KEY_SEARCH_LAST_ENGINE
        val saved = prefs.getString(key, null)
        mutableStateOf(engines.firstOrNull { it.id == saved }?.id ?: engines.first().id)
    }
    var query by remember {
        val saved = SearchHubSession.lastQuery
        mutableStateOf(TextFieldValue(saved, TextRange(0, saved.length)))
    }
    var numericKeys by remember { mutableStateOf(false) }
    var focusedRow by remember { mutableIntStateOf(-1) }
    var wheelFlash by remember { mutableStateOf<String?>(null) }
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var addTaskSignal by remember { mutableIntStateOf(0) }
    var addTaskSeedTitle by remember { mutableStateOf("") }
    var agendaRefreshSignal by remember { mutableIntStateOf(0) }
    var tasksRefreshSignal by remember { mutableIntStateOf(0) }
    var weatherSheetSnap by remember { mutableStateOf<SearchWeatherEngine.WeatherSnapshot?>(null) }
    var moveToHabitEvent by remember { mutableStateOf<AgendaEvent?>(null) }
    var engineMenuOpen by remember { mutableStateOf(false) }
    var activeNoteDraft by remember { mutableStateOf<ActiveNoteDraft?>(null) }
    var scratchpadDirtyInSession by remember { mutableStateOf(false) }
    var notesVersion by remember { mutableIntStateOf(0) }
    var noteFocusTrigger by remember { mutableIntStateOf(0) }
    var undoDeletedBatch by remember { mutableStateOf<List<DeletedNoteUndoItem>>(emptyList()) }
    var undoToastNonce by remember { mutableIntStateOf(0) }
    var userEditedQuery by remember(mode, sessionNonce) { mutableStateOf(false) }
    var initialSearchEntry by remember(mode) { mutableStateOf(mode == SearchHubMode.SEARCH) }
    val safSyncEpoch by com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.syncDataEpoch.collectAsState()

    LaunchedEffect(sessionNonce) {
        notesVersion++
        tasksRefreshSignal++
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleAutoPull(
            context,
            minIntervalMs = com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.AUTO_PULL_INTERACTIVE_COOLDOWN_MS
        )
    }
    LaunchedEffect(activeTab) {
        if (activeTab == 1) {
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.requestActionsPull(
                context = context,
                minIntervalMs = 5_000L
            )
        }
    }
    LaunchedEffect(settingsRevision) {
        if (settingsRevision > 0) {
            agendaRefreshSignal++
            wheelMode = prefs.getString(LightspeedPreferences.KEY_SEARCH_WHEEL_MODE, WHEEL_LAST) ?: WHEEL_LAST
            if (engines.none { it.id == selectedId }) {
                selectedId = engines.first().id
            }
        }
    }
    LaunchedEffect(safSyncEpoch) {
        if (safSyncEpoch > 0L) {
            notesVersion++
            tasksRefreshSignal++
            agendaRefreshSignal++
            if (activeNoteDraft?.isScratchpad == true && !scratchpadDirtyInSession) {
                val refreshed = SearchNotesStore.readDraft(context)
                activeNoteDraft = activeNoteDraft?.copy(
                    content = refreshed,
                    persisted = refreshed.trim().isNotEmpty()
                )
            }
        }
    }

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val hostView = LocalView.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0 || hostImeBottomPx > 0
    val listState = rememberLazyListState()
    val isEditingNote = activeTab == 2 && activeNoteDraft != null

    fun flushNoteDraft(draft: ActiveNoteDraft? = activeNoteDraft): ActiveNoteDraft? {
        if (draft == null) return null
        if (draft.isScratchpad) {
            if (scratchpadDirtyInSession) {
                scratchpadDirtyInSession = false
                SearchNotesStore.flushDraftForSync(context, draft.content)
            } else {
                SearchNotesStore.saveDraft(context, draft.content)
            }
            notesVersion++
            val saved = draft.copy(persisted = draft.content.trim().isNotEmpty())
            if (activeNoteDraft?.isScratchpad == true) {
                activeNoteDraft = saved
            }
            return saved
        }
        val trimmed = draft.content.trim()
        val hasRealContent = trimmed.isNotEmpty() && trimmed != "#"
        if (hasRealContent) {
            SearchNotesStore.save(context, draft.fileName, draft.content)
            notesVersion++
            val saved = if (draft.persisted) draft else draft.copy(persisted = true)
            if (activeNoteDraft?.fileName == saved.fileName) {
                activeNoteDraft = saved
            }
            return saved
        } else if (draft.persisted) {
            SearchNotesStore.save(context, draft.fileName, draft.content)
            notesVersion++
        }
        return draft
    }

    fun exitHub() {
        flushNoteDraft()
        onExit()
    }

    /** Opens the single persistent Scratchpad Draft, optionally appending any non-blank search text. */
    fun openScratchpadDraft(seedContent: String) {
        val current = activeNoteDraft
        if (activeTab == 2 && current != null && current.isScratchpad) {
            if (seedContent.isNotBlank()) {
                val merged = if (current.content.isBlank()) seedContent else "${current.content.trimEnd()}\n$seedContent"
                activeNoteDraft = current.copy(content = merged, persisted = true)
                scratchpadDirtyInSession = true
                SearchNotesStore.saveDraft(context, merged)
                notesVersion++
            }
            noteFocusTrigger++
            return
        }
        flushNoteDraft(current)
        val existing = SearchNotesStore.readDraft(context)
        val merged = when {
            seedContent.isBlank() -> existing
            existing.isBlank() -> seedContent
            else -> "${existing.trimEnd()}\n$seedContent"
        }
        if (seedContent.isNotBlank()) {
            scratchpadDirtyInSession = true
            SearchNotesStore.saveDraft(context, merged)
            notesVersion++
        }
        activeNoteDraft = ActiveNoteDraft(
            fileName = SearchNotesRepo.DRAFT_FILE,
            content = merged,
            persisted = merged.trim().isNotEmpty(),
            isScratchpad = true
        )
        activeTab = 2
        noteFocusTrigger++
    }

    /** Creates & opens a distinct standalone `.md` note (separate from Scratchpad Draft). */
    fun openNewStandaloneNote(seedContent: String) {
        flushNoteDraft()
        val fileName = "note_${System.currentTimeMillis()}.md"
        val initialBody = if (seedContent.isBlank()) "" else "# $seedContent\n"
        val hasReal = seedContent.isNotBlank()
        if (hasReal) {
            SearchNotesStore.save(context, fileName, initialBody)
            notesVersion++
        }
        activeNoteDraft = ActiveNoteDraft(
            fileName = fileName,
            content = initialBody,
            persisted = hasReal,
            isScratchpad = false
        )
        activeTab = 2
        noteFocusTrigger++
    }

    fun closeNoteEditorToTab() {
        flushNoteDraft()
        activeNoteDraft = null
        keyboard?.hide()
        focusManager.clearFocus()
    }

    LaunchedEffect(activeNoteDraft?.fileName, activeNoteDraft?.content) {
        val draft = activeNoteDraft ?: return@LaunchedEffect
        if (draft.isScratchpad) {
            delay(140)
            SearchNotesStore.saveDraft(context, draft.content)
            notesVersion++
            return@LaunchedEffect
        }
        val trimmed = draft.content.trim()
        if (trimmed.isNotEmpty() && trimmed != "#") {
            delay(160)
            SearchNotesStore.save(context, draft.fileName, draft.content)
            if (!draft.persisted && activeNoteDraft?.fileName == draft.fileName) {
                activeNoteDraft = draft.copy(persisted = true)
            }
            notesVersion++
        }
    }

    LaunchedEffect(undoToastNonce) {
        if (undoDeletedBatch.isNotEmpty()) {
            delay(4000)
            undoDeletedBatch = emptyList()
        }
    }

    val latestDraftRef = rememberUpdatedState(activeNoteDraft)
    DisposableEffect(Unit) {
        onDispose { flushNoteDraft(latestDraftRef.value) }
    }

    val route = remember(query.text, engines) { SearchEngineRouter.route(query.text, engines) }
    val activeEngine = route.lockedEngine ?: engines.firstOrNull { it.id == selectedId } ?: engines.first()
    val displayEngine = route.lockedEngine ?: route.speculativeEngine ?: activeEngine
    val effectiveQuery = route.query
    val apps = remember(effectiveQuery) { SearchHubSession.match(effectiveQuery) }
    val math = remember(effectiveQuery) { SearchMathEvaluator.evaluate(effectiveQuery) }
    val typing = SearchHubSession.shouldShowSearchResults(mode, query.text, userEditedQuery)
    val hasQuery = effectiveQuery.isNotBlank() && typing
    val rowCount = if (hasQuery) 1 + (if (math != null) 1 else 0) + apps.size else 0
    val historyMode = remember { SearchHistoryStore.mode(context) }
    val history = remember { SearchHistoryStore.recent(context, 3) }

    fun copyMath() {
        val result = math ?: return
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("result", result))
        Toast.makeText(context, lsString(R.string.search_copied, result), Toast.LENGTH_SHORT).show()
    }

    fun fireEngine() {
        if (!hasQuery) return
        SearchHistoryStore.add(context, effectiveQuery)
        prefs.edit().putString(LightspeedPreferences.KEY_SEARCH_LAST_ENGINE, activeEngine.id).apply()
        SearchEngineCatalog.launch(context, activeEngine, effectiveQuery)
        exitHub()
    }

    fun fireRow(index: Int) {
        val mathOffset = if (math != null) 1 else 0
        when {
            index == 0 -> fireEngine()
            math != null && index == 1 -> copyMath()
            else -> apps.getOrNull(index - 1 - mathOffset)?.let {
                LightspeedShortcutManager.launchApp(context, it.packageName)
                exitHub()
            }
        }
    }

    fun toggleWheelMode() {
        val edit = prefs.edit()
        if (wheelMode == WHEEL_LAST) {
            wheelMode = WHEEL_FAVORITE
            edit.putString(LightspeedPreferences.KEY_SEARCH_LAST_ENGINE, selectedId)
            val fav = prefs.getString(LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE, null)
            if (engines.any { it.id == fav }) selectedId = fav!! else edit.putString(LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE, selectedId)
        } else {
            wheelMode = WHEEL_LAST
            val last = prefs.getString(LightspeedPreferences.KEY_SEARCH_LAST_ENGINE, null)
            if (engines.any { it.id == last }) selectedId = last!!
        }
        edit.putString(LightspeedPreferences.KEY_SEARCH_WHEEL_MODE, wheelMode).apply()
        wheelFlash = lsString(if (wheelMode == WHEEL_FAVORITE) R.string.search_wheel_mode_fav else R.string.search_wheel_mode_last)
    }

    val isDirectDashboardRoute = mode == SearchHubMode.DASHBOARD || openQuickNote
    var isDashboardMounted by remember(sessionNonce, mode, openQuickNote) {
        mutableStateOf(isDirectDashboardRoute)
    }
    val searchBarReveal = remember(sessionNonce, mode, openQuickNote) {
        androidx.compose.animation.core.Animatable(if (isDirectDashboardRoute) 1f else 0f)
    }
    val dashboardFade = remember(sessionNonce, mode, openQuickNote) {
        androidx.compose.animation.core.Animatable(if (isDirectDashboardRoute) 1f else 0f)
    }

    LaunchedEffect(wheelFlash) { if (wheelFlash != null) { delay(1100); wheelFlash = null } }
    LaunchedEffect(mode, openQuickNote, sessionNonce, windowFocused) {
        if (openQuickNote) {
            isDashboardMounted = true
            searchBarReveal.snapTo(1f)
            dashboardFade.snapTo(1f)
            openScratchpadDraft("")
        } else if (mode == SearchHubMode.DASHBOARD) {
            // CRITICAL GUARDRAIL: Direct launches into Agenda, Tasks, or Notes mount immediately on Frame 1
            isDashboardMounted = true
            searchBarReveal.snapTo(1f)
            dashboardFade.snapTo(1f)
        } else if (mode == SearchHubMode.SEARCH && windowFocused) {
            if (query.text.isNotEmpty()) {
                query = query.copy(selection = TextRange(0, query.text.length))
            }
            // Frame-1 Search Bar + IME fade-in, then mount dashboard smoothly on the next frame
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
            searchBarReveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 135, easing = FastOutSlowInEasing)
            )
            isDashboardMounted = true
            dashboardFade.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)
            )
            if (!imeVisible) {
                runCatching { focusRequester.requestFocus() }
                keyboard?.show()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(hostView.findFocus() ?: hostView, InputMethodManager.SHOW_IMPLICIT)
            }
            delay(140)
            initialSearchEntry = false
        }
    }
    LaunchedEffect(imeVisible) {
        if (imeVisible) initialSearchEntry = false
    }
    LaunchedEffect(query.text) { focusedRow = -1 }
    LaunchedEffect(focusedRow) { if (focusedRow >= 0) listState.animateScrollToItem(focusedRow) }

    // System Back / inward swipe:
    // - Inline sheet open -> close sheet first
    // - While editing a note -> save draft and return cleanly to the Notes tab
    // - Otherwise -> collapse keyboard first, then dismiss Search Hub
    val latestEngineMenuOpen by rememberUpdatedState(engineMenuOpen)
    val latestWeatherSheet by rememberUpdatedState(weatherSheetSnap)
    val latestMoveHabit by rememberUpdatedState(moveToHabitEvent)
    val latestEditingNote by rememberUpdatedState(isEditingNote)
    val latestImeVisible by rememberUpdatedState(imeVisible)
    DisposableEffect(Unit) {
        SearchHubOverlayHost.setBackHandler {
            when {
                latestEngineMenuOpen -> {
                    engineMenuOpen = false
                    true
                }
                latestMoveHabit != null -> {
                    moveToHabitEvent = null
                    true
                }
                latestWeatherSheet != null -> {
                    weatherSheetSnap = null
                    true
                }
                latestEditingNote -> {
                    closeNoteEditorToTab()
                    true
                }
                latestImeVisible -> {
                    keyboard?.hide()
                    focusManager.clearFocus()
                    true
                }
                else -> false
            }
        }
        onDispose { SearchHubOverlayHost.setBackHandler(null) }
    }
    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler {
            when {
                engineMenuOpen -> engineMenuOpen = false
                moveToHabitEvent != null -> moveToHabitEvent = null
                weatherSheetSnap != null -> weatherSheetSnap = null
                isEditingNote -> closeNoteEditorToTab()
                imeVisible -> {
                    keyboard?.hide()
                    focusManager.clearFocus()
                }
                else -> exitHub()
            }
        }
    }

    val realDirection = LocalLayoutDirection.current
    val statusTopPx = WindowInsets.statusBars.getTop(density)
    val cutoutTopPx = WindowInsets.displayCutout.getTop(density)
    val topInsetPx = maxOf(statusTopPx, cutoutTopPx, hostTopInsetPx)
    val cutoutInsets = WindowInsets.displayCutout
    val navInsets = WindowInsets.navigationBars
    val imeInsets = WindowInsets.ime
    val rawLeftPx = maxOf(navInsets.getLeft(density, realDirection), cutoutInsets.getLeft(density, realDirection), hostLeftInsetPx)
    val rawRightPx = maxOf(navInsets.getRight(density, realDirection), cutoutInsets.getRight(density, realDirection), hostRightInsetPx)
    val startInsetPx = if (realDirection == LayoutDirection.Ltr) rawLeftPx else rawRightPx
    val endInsetPx = if (realDirection == LayoutDirection.Ltr) rawRightPx else rawLeftPx
    val bottomInsetPx = maxOf(navInsets.getBottom(density), cutoutInsets.getBottom(density), imeInsets.getBottom(density), hostBottomInsetPx, hostImeBottomPx)

    CompositionLocalProvider(LocalContentColor provides lsColors.textPrimary) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .background(lsColors.dialogSurface.copy(alpha = 0.14f))
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.24f))
                    )
                )
        ) {
            // Dedicated background scrim tap target (status bar & empty outer areas save draft & exit cleanly)
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { exitHub() } }
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = with(density) { startInsetPx.toDp() },
                        top = with(density) { topInsetPx.toDp() },
                        end = with(density) { endInsetPx.toDp() },
                        bottom = with(density) { bottomInsetPx.toDp() }
                    )
            ) {
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = 0.25f + 0.75f * searchBarReveal.value
                                translationY = (1f - searchBarReveal.value) * (-6f * density.density)
                            }
                    ) {
                        SearchBarRail(
                            query = query,
                            onQueryChange = { next ->
                                userEditedQuery = true
                                query = next
                                SearchHubSession.lastQuery = next.text
                            },
                            engine = displayEngine,
                            engines = engines,
                            onSelectEngine = { selectedId = it.id },
                            lockedByShortcut = route.lockedEngine != null,
                            numeric = numericKeys,
                            mathResult = math,
                            textFocused = focusedRow < 0 && !isEditingNote,
                            focusRequester = focusRequester,
                            onSearch = { fireEngine() },
                            onCopyMath = { copyMath() },
                            onClear = {
                                query = TextFieldValue("")
                                SearchHubSession.lastQuery = ""
                            },
                            onSettings = {
                                flushNoteDraft()
                                keyboard?.hide()
                                focusManager.clearFocus()
                                onOpenSettings()
                            },
                            onPullDownQuickNote = {
                                engineMenuOpen = false
                                val seed = query.text.trim()
                                query = TextFieldValue("")
                                SearchHubSession.lastQuery = ""
                                openScratchpadDraft(seed)
                            },
                            externalEngineMenuOpen = engineMenuOpen,
                            onExternalEngineMenuOpenChange = { engineMenuOpen = it }
                        )
                    }
                    val flyoutBlurDp by animateDpAsState(
                        targetValue = if (engineMenuOpen) 16.dp else 0.dp,
                        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                        label = "engineFlyoutBlur"
                    )
                    val bodyBlurModifier = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && flyoutBlurDp > 0.25.dp) {
                        Modifier.blur(flyoutBlurDp)
                    } else {
                        Modifier
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().then(bodyBlurModifier)) {
                    val showHistory = historyMode != SearchHistoryMode.OFF && mode == SearchHubMode.SEARCH &&
                        !initialSearchEntry && !typing && !imeVisible && history.isNotEmpty()
                    if (showHistory && historyMode == SearchHistoryMode.TOP) {
                        SearchHistoryRows(history) {
                            userEditedQuery = true
                            query = TextFieldValue(it, TextRange(it.length))
                        }
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val curtain by animateFloatAsState(
                            targetValue = if (typing) 1f else 0f,
                            animationSpec = tween(durationMillis = 110, easing = FastOutSlowInEasing),
                            label = "curtain"
                        )
                        val triggerCaptureNote: () -> Unit = {
                            val captured = query.text.trim()
                            query = TextFieldValue("")
                            SearchHubSession.lastQuery = ""
                            userEditedQuery = false
                            openNewStandaloneNote(captured)
                        }
                        val triggerCaptureTask: () -> Unit = {
                            val captured = query.text.trim()
                            addTaskSeedTitle = captured
                            query = TextFieldValue("")
                            SearchHubSession.lastQuery = ""
                            userEditedQuery = false
                            keyboard?.hide()
                            focusManager.clearFocus()
                            activeTab = 1
                            addTaskSignal++
                        }
                        val triggerCaptureEvent: () -> Unit = {
                            val captured = query.text.trim()
                            query = TextFieldValue("")
                            SearchHubSession.lastQuery = ""
                            userEditedQuery = false
                            keyboard?.hide()
                            focusManager.clearFocus()
                            if (openQuickAddCalendarEvent(context, title = captured)) {
                                exitHub()
                            }
                        }

                        val containerWidth = maxWidth
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = if (typing || isDirectDashboardRoute) 1f else dashboardFade.value }
                            ) {
                                if (isDashboardMounted || typing || isDirectDashboardRoute) {
                                SearchDashboardMorphLayer(
                                    curtain = curtain,
                                    fullWidth = containerWidth,
                                    invokedFromLeft = invokedFromLeft,
                                    activeTab = activeTab,
                                    onSelectTab = { nextTab ->
                                        if (activeTab == 2 && nextTab != 2) {
                                            flushNoteDraft()
                                        }
                                        activeTab = nextTab
                                    },
                                    onWeatherHeaderClick = { snap ->
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                        weatherSheetSnap = snap
                                    },
                                    onCaptureEvent = triggerCaptureEvent,
                                    onCaptureTask = triggerCaptureTask,
                                    onCaptureNote = triggerCaptureNote,
                                    onCaptureScratchpad = {
                                        val seed = query.text.trim()
                                        query = TextFieldValue("")
                                        SearchHubSession.lastQuery = ""
                                        userEditedQuery = false
                                        openScratchpadDraft(seed)
                                    },
                                    addTaskSignal = addTaskSignal,
                                    addTaskSeedTitle = addTaskSeedTitle,
                                    agendaRefreshSignal = agendaRefreshSignal,
                                    tasksRefreshSignal = tasksRefreshSignal,
                                    onRequestMoveToHabit = { ev ->
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                        moveToHabitEvent = ev
                                    },
                                    activeNoteDraft = activeNoteDraft,
                                    notesVersion = notesVersion,
                                    noteFocusTrigger = noteFocusTrigger,
                                    onOpenNoteDraft = { draft ->
                                        flushNoteDraft()
                                        activeNoteDraft = draft
                                        activeTab = 2
                                        noteFocusTrigger++
                                    },
                                    onNoteDraftContentChange = { nextText ->
                                        if (activeNoteDraft?.isScratchpad == true && activeNoteDraft?.content != nextText) {
                                            scratchpadDirtyInSession = true
                                        }
                                        activeNoteDraft = activeNoteDraft?.copy(content = nextText)
                                    },
                                    onCloseNoteEditor = { closeNoteEditorToTab() },
                                    onPromoteScratchpad = {
                                        scratchpadDirtyInSession = false
                                        if (activeNoteDraft?.isScratchpad == true) {
                                            SearchNotesStore.saveDraft(context, activeNoteDraft?.content.orEmpty())
                                        } else {
                                            flushNoteDraft()
                                        }
                                        SearchNotesStore.promoteDraftToNote(context)
                                        activeNoteDraft = null
                                        notesVersion++
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                    },
                                    onClearScratchpad = {
                                        scratchpadDirtyInSession = false
                                        SearchNotesStore.clearDraft(context)
                                        activeNoteDraft = null
                                        notesVersion++
                                        keyboard?.hide()
                                        focusManager.clearFocus()
                                    },
                                    onSoftDeleteNotes = { deleted ->
                                        val deletedNames = deleted.map { it.fileName }.toSet()
                                        if (activeNoteDraft?.fileName in deletedNames) {
                                            activeNoteDraft = null
                                        }
                                        undoDeletedBatch = deleted
                                        undoToastNonce++
                                        notesVersion++
                                    },
                                    onNotesMutated = { notesVersion++ },
                                    contentLayoutDirection = realDirection
                                )
                                }
                                val resultsAlpha = ((curtain - 0.15f) / 0.85f).coerceIn(0f, 1f)
                                if (hasQuery && resultsAlpha > 0.01f) {
                                    CompositionLocalProvider(LocalLayoutDirection provides realDirection) {
                                        Box(
                                            Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 40.dp)
                                                .graphicsLayer { alpha = resultsAlpha }
                                        ) {
                                            SearchResultsList(
                                                listState = listState,
                                                engine = activeEngine,
                                                query = effectiveQuery,
                                                mathResult = math,
                                                apps = apps,
                                                focusedRow = focusedRow,
                                                onFireRow = { fireRow(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showHistory && historyMode == SearchHistoryMode.BOTTOM) {
                        SearchHistoryRows(history) {
                            userEditedQuery = true
                            query = TextFieldValue(it, TextRange(it.length))
                        }
                    }
                    }
                }
                SearchThumbBar(
                    engines = engines,
                    displayEngine = displayEngine,
                    imeVisible = imeVisible,
                    numeric = numericKeys,
                    invokedFromLeft = invokedFromLeft,
                    flashLabel = wheelFlash,
                    onStepEngine = { delta ->
                        val i = engines.indexOfFirst { it.id == activeEngine.id }.coerceAtLeast(0)
                        selectedId = engines[((i + delta) % engines.size + engines.size) % engines.size].id
                    },
                    onToggleWheelMode = { toggleWheelMode() },
                    onToggleNumeric = { numericKeys = !numericKeys },
                    onToggleKeyboard = {
                        if (imeVisible) {
                            keyboard?.hide()
                            focusManager.clearFocus()
                        } else {
                            focusRequester.requestFocus()
                            keyboard?.show()
                        }
                    },
                    onVerticalStep = { delta -> focusedRow = (focusedRow + delta).coerceIn(-1, (rowCount - 1).coerceAtLeast(-1)) },
                    onVerticalLift = { if (focusedRow >= 0) fireRow(focusedRow) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)
                )
            }
            if (undoDeletedBatch.isNotEmpty()) {
                val toastShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = with(density) { bottomInsetPx.toDp() } + 64.dp
                        )
                        .fillMaxWidth()
                        .clip(toastShape)
                        .background(lsColors.dialogSurface.copy(alpha = 0.96f))
                        .border(0.8.dp, lsColors.borderSubtle.copy(alpha = 0.8f), toastShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (undoDeletedBatch.size == 1) {
                            lsString(R.string.search_note_moved_trash_one)
                        } else {
                            lsString(R.string.search_note_moved_trash_many, undoDeletedBatch.size)
                        },
                        color = lsColors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = lsString(R.string.search_note_undo),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                undoDeletedBatch.forEach { item ->
                                    SearchNotesStore.restoreFromTrash(context, item)
                                }
                                undoDeletedBatch = emptyList()
                                notesVersion++
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            if (engineMenuOpen) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f))
                        .pointerInput(Unit) { detectTapGestures { engineMenuOpen = false } }
                )
            }
            AnimatedVisibility(
                visible = engineMenuOpen,
                enter = fadeIn(tween(130)) + scaleIn(
                    initialScale = 0.94f,
                    transformOrigin = TransformOrigin(0f, 0f),
                    animationSpec = tween(140, easing = FastOutSlowInEasing)
                ),
                exit = fadeOut(tween(110)) + scaleOut(
                    targetScale = 0.95f,
                    transformOrigin = TransformOrigin(0f, 0f),
                    animationSpec = tween(110)
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = with(density) { startInsetPx.toDp() } + 12.dp,
                        top = with(density) { topInsetPx.toDp() } + 62.dp,
                        end = with(density) { endInsetPx.toDp() } + 12.dp,
                        bottom = with(density) { bottomInsetPx.toDp() } + 56.dp
                    )
            ) {
                SearchEngineFlyoutPanel(
                    engines = engines,
                    selectedEngineId = displayEngine.id,
                    onSelectEngine = { chosen ->
                        selectedId = chosen.id
                        val persistKey = if (wheelMode == WHEEL_FAVORITE) {
                            LightspeedPreferences.KEY_SEARCH_FAVORITE_ENGINE
                        } else {
                            LightspeedPreferences.KEY_SEARCH_LAST_ENGINE
                        }
                        prefs.edit().putString(persistKey, chosen.id).apply()
                        engineMenuOpen = false
                    }
                )
            }
            weatherSheetSnap?.let { snap ->
                SearchWeatherInlineSheet(
                    snapshot = snap,
                    onDismiss = { weatherSheetSnap = null },
                    onOpenSettings = {
                        weatherSheetSnap = null
                        flushNoteDraft()
                        onOpenSettings()
                    }
                )
            }
            moveToHabitEvent?.let { ev ->
                MoveToHabitInlineSheet(
                    event = ev,
                    onConfirmMove = {
                        moveAgendaEventToHabit(context, ev)
                        agendaRefreshSignal++
                        tasksRefreshSignal++
                    },
                    onOpenInCalendar = {
                        val eventId = ev.id
                        moveToHabitEvent = null
                        openCalendarEventInApp(context, eventId)
                        exitHub()
                    },
                    onDismiss = { moveToHabitEvent = null }
                )
            }
        }
    }
}
