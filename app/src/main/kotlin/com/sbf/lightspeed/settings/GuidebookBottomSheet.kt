package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.system.lsString

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuidebookBottomSheet(
    onDismiss: () -> Unit,
    onNavigateToSection: (tabIndex: Int, sectionKey: String) -> Unit,
    onReplayWelcome: (() -> Unit)? = null,
    inWindowMorph: Boolean = false
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(GuidebookSessionMemory.lastCategory) }
    var expandRequest by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    val isWideLayout = isLandscape || configuration.screenWidthDp >= 600
    val isCompactLandscape = isLandscape && configuration.screenHeightDp < 460
    val viewMode by LightspeedLanguageEngine.modeFlow.collectAsState()

    val localeState = LightspeedLocaleEngine.state
    val filteredEntries = remember(searchQuery, selectedCategory, localeState) {
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.lowercase(Locale.getDefault())
            GUIDEBOOK_ENTRIES.filter {
                lsString(it.vesselTitleRes).lowercase(Locale.getDefault()).contains(q) ||
                    lsString(it.androidTitleRes).lowercase(Locale.getDefault()).contains(q) ||
                    lsString(it.vesselLoreRes).lowercase(Locale.getDefault()).contains(q) ||
                    lsString(it.androidUtilityRes).lowercase(Locale.getDefault()).contains(q)
            }
        } else {
            GUIDEBOOK_ENTRIES.filter { it.category == selectedCategory }
        }
    }

    val initialPage = remember(selectedCategory, filteredEntries.size) {
        if (searchQuery.isBlank() && selectedCategory == GuidebookSessionMemory.lastCategory) {
            GuidebookSessionMemory.lastPageIndex.coerceIn(0, (filteredEntries.size - 1).coerceAtLeast(0))
        } else {
            0
        }
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { filteredEntries.size.coerceAtLeast(1) }
    )

    var prevCategory by remember { mutableStateOf(selectedCategory) }
    LaunchedEffect(selectedCategory, searchQuery) {
        if (selectedCategory != prevCategory || searchQuery.isNotBlank()) {
            prevCategory = selectedCategory
            GuidebookSessionMemory.lastCategory = selectedCategory
            GuidebookSessionMemory.lastPageIndex = 0
            pagerState.scrollToPage(0)
        }
    }
    LaunchedEffect(pagerState.currentPage, selectedCategory, searchQuery) {
        if (searchQuery.isBlank()) {
            GuidebookSessionMemory.lastCategory = selectedCategory
            GuidebookSessionMemory.lastPageIndex = pagerState.currentPage
        }
    }

    val activeDensity = LocalDensity.current
    val activeLayoutDirection = LocalLayoutDirection.current
    val targetAndroidDir = if (activeLayoutDirection == LayoutDirection.Rtl) {
        android.view.View.LAYOUT_DIRECTION_RTL
    } else {
        android.view.View.LAYOUT_DIRECTION_LTR
    }
    val activeSnapshot = LocalDeckTheme.current
    val cornerDp = activeSnapshot.cornerRadiusDp.dp
    // Top two corners curved to theme radius; bottom two corners razor-sharp (0.dp) rooted to bottom edge
    val sheetShape = RoundedCornerShape(topStart = cornerDp, topEnd = cornerDp, bottomEnd = 0.dp, bottomStart = 0.dp)
    val morphShape = RoundedCornerShape(cornerDp)

    val guidebookBody: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (inWindowMorph) {
                        Modifier.padding(
                            top = if (isCompactLandscape) 8.dp else 12.dp,
                            start = 14.dp,
                            end = 14.dp,
                            bottom = if (isCompactLandscape) 8.dp else 12.dp
                        )
                    } else {
                        Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(
                                top = if (isCompactLandscape) 6.dp else 8.dp,
                                start = 16.dp,
                                end = 16.dp,
                                bottom = if (isCompactLandscape) 8.dp else 12.dp
                            )
                    }
                ),
            verticalArrangement = Arrangement.spacedBy(if (isCompactLandscape) 6.dp else 8.dp)
        ) {
            if (!inWindowMorph) {
                // Drag handle pill (only for bottom-sheet presentation)
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(lsColors.textPrimary.copy(alpha = 0.32f))
                    )
                }
            }

                    // Refined Editorial Masthead
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isCompactLandscape) 30.dp else 34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(primary.copy(alpha = 0.14f))
                                    .border(0.8.dp, primary.copy(alpha = 0.36f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = primary,
                                    modifier = Modifier.size(if (isCompactLandscape) 15.dp else 18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                BilingualTitleText(
                                    title = LightspeedLanguageEngine.resolve(
                                        LightspeedVocabulary.Key.GUIDEBOOK,
                                        viewMode
                                    ),
                                    fontSize = if (isCompactLandscape) 15.sp else 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = lsColors.textPrimary,
                                    preferStacked = true,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!isCompactLandscape) {
                                    Text(
                                        text = if (viewMode == LightspeedLanguageEngine.LanguageMode.CLEAR_COMMS) {
                                            lsString(R.string.ls_guidebook_sub_clear)
                                        } else {
                                            lsString(R.string.ls_guidebook_sub_lore)
                                        },
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        color = lsColors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .border(0.7.dp, lsColors.textPrimary.copy(alpha = 0.14f), CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = lsString(R.string.ls_close),
                                tint = lsColors.textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    GuidebookLanguageSlider()

                    if (isWideLayout) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GuidebookModeSelector(
                                viewMode = viewMode,
                                onSelectMode = { LightspeedLanguageEngine.setMode(context, it) },
                                modifier = Modifier.weight(0.92f)
                            )
                            GuidebookSearchAndMenuBar(
                                context = context,
                                searchQuery = searchQuery,
                                onQueryChange = {
                                    searchQuery = it
                                    if (it.isNotEmpty()) expandRequest++
                                },
                                selectedCategory = selectedCategory,
                                onSelectCategory = {
                                    searchQuery = ""
                                    selectedCategory = it
                                    expandRequest++
                                },
                                onReplayWelcome = onReplayWelcome,
                                modifier = Modifier.weight(1.25f)
                            )
                        }
                    } else {
                        GuidebookModeSelector(
                            viewMode = viewMode,
                            onSelectMode = { LightspeedLanguageEngine.setMode(context, it) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        GuidebookSearchAndMenuBar(
                            context = context,
                            searchQuery = searchQuery,
                            onQueryChange = {
                                searchQuery = it
                                if (it.isNotEmpty()) expandRequest++
                            },
                            selectedCategory = selectedCategory,
                            onSelectCategory = {
                                searchQuery = ""
                                selectedCategory = it
                                expandRequest++
                            },
                            onReplayWelcome = onReplayWelcome,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Swipeable Chapter Book Pager (1 full card per page — zero text truncation!)
                    if (filteredEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lsString(R.string.gb_no_results),
                                fontSize = 13.sp,
                                color = lsColors.textSecondary
                            )
                        }
                    } else {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            pageSpacing = 12.dp
                        ) { pageIdx ->
                            val entry = filteredEntries.getOrNull(pageIdx) ?: return@HorizontalPager
                            GuidebookCard(
                                context = context,
                                entry = entry,
                                viewMode = viewMode,
                                pageNumber = pageIdx + 1,
                                totalPages = filteredEntries.size,
                                isActivePage = pageIdx == pagerState.currentPage,
                                onDismissSheet = onDismiss,
                                onNavigateToSection = onNavigateToSection,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Book Page Controls (RTL-aware chevron buttons + animated progress bar + Next Chapter pill)
                        val curPage = pagerState.currentPage.coerceIn(0, filteredEntries.lastIndex)
                        val nextChap = if (searchQuery.isBlank() && curPage == filteredEntries.lastIndex) {
                            selectedCategory.nextChapter()
                        } else null

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 40.dp, height = 34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (curPage > 0) primary.copy(alpha = 0.14f)
                                        else lsColors.textPrimary.copy(alpha = 0.04f)
                                    )
                                    .border(
                                        0.7.dp,
                                        if (curPage > 0) primary.copy(alpha = 0.36f) else lsColors.borderSubtle.copy(alpha = 0.32f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable(enabled = curPage > 0) {
                                        LightspeedHapticEngine.tick(context)
                                        scope.launch { pagerState.animateScrollToPage(curPage - 1) }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = null,
                                    tint = if (curPage > 0) primary else lsColors.textSecondary.copy(alpha = 0.35f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                filteredEntries.indices.forEach { idx ->
                                    val active = idx == curPage
                                    val dotWidth by animateDpAsState(
                                        targetValue = if (active) 18.dp else 6.dp,
                                        animationSpec = tween(durationMillis = 180),
                                        label = "guidebook_page_dot"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(width = dotWidth, height = 6.dp)
                                            .clip(CircleShape)
                                            .background(if (active) primary else lsColors.textPrimary.copy(alpha = 0.22f))
                                            .clickable {
                                                LightspeedHapticEngine.tick(context)
                                                scope.launch { pagerState.animateScrollToPage(idx) }
                                            }
                                    )
                                }
                            }

                            if (nextChap != null) {
                                Row(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(primary.copy(alpha = 0.18f))
                                        .border(0.8.dp, primary.copy(alpha = 0.48f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            LightspeedHapticEngine.tick(context)
                                            selectedCategory = nextChap
                                            expandRequest++
                                        }
                                        .padding(horizontal = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = lsString(nextChap.labelRes),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primary,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            } else {
                                val canNext = curPage < filteredEntries.lastIndex
                                Box(
                                    modifier = Modifier
                                        .size(width = 40.dp, height = 34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (canNext) primary.copy(alpha = 0.14f)
                                            else lsColors.textPrimary.copy(alpha = 0.04f)
                                        )
                                        .border(
                                            0.7.dp,
                                            if (canNext) primary.copy(alpha = 0.36f) else lsColors.borderSubtle.copy(alpha = 0.32f),
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable(enabled = canNext) {
                                            LightspeedHapticEngine.tick(context)
                                            scope.launch { pagerState.animateScrollToPage(curPage + 1) }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = if (canNext) primary else lsColors.textSecondary.copy(alpha = 0.35f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
        }
    }

    if (inWindowMorph) {
        androidx.activity.compose.BackHandler { onDismiss() }
        CompositionLocalProvider(LocalHostOwnsWindowBlur provides true) {
            DeckGlassCardSurface(
                modifier = Modifier
                    .fillMaxSize()
                    .blockScrimPassthrough(),
                isStackedModal = false,
                shapeOverride = morphShape
            ) {
                guidebookBody()
            }
        }
        return
    }

    DeckAdaptiveBottomSheet(
        onDismissRequest = onDismiss,
        shape = sheetShape,
        skipPartiallyExpanded = true,
        maxSheetWidth = if (isWideLayout) 780.dp else null,
        expandRequest = expandRequest
    ) {
        val sheetView = LocalView.current
        val sheetWindow = LocalDeckDialogWindow.current ?: (sheetView.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (sheetView.layoutDirection != targetAndroidDir) {
                sheetView.layoutDirection = targetAndroidDir
            }
            sheetView.rootView?.let { root ->
                if (root.layoutDirection != targetAndroidDir) {
                    root.layoutDirection = targetAndroidDir
                }
            }
        }
        DisposableEffect(sheetWindow) {
            CentralCommandBackdropBlur.registerHostWindow(sheetWindow)
            onDispose {
                CentralCommandBackdropBlur.unregisterHostWindow(sheetWindow)
            }
        }
        CompositionLocalProvider(
            LocalDensity provides activeDensity,
            LocalLayoutDirection provides activeLayoutDirection
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.94f)
                    .clip(sheetShape)
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(sheetShape)
                ) {
                    ClippedFallbackBlurLayer(snapshot = activeSnapshot)
                }
                val hasSheetBlur = CentralCommandBackdropBlur.backdropBitmap != null
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .deckGlassSurface(
                            snapshot = activeSnapshot,
                            isBlurAvailable = hasSheetBlur,
                            isStackedModal = true,
                            shapeOverride = sheetShape
                        )
                )
                guidebookBody()
            }
        }
    }
}

@Composable
private fun GuidebookModeSelector(
    viewMode: LightspeedLanguageEngine.LanguageMode,
    onSelectMode: (LightspeedLanguageEngine.LanguageMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .border(0.7.dp, lsColors.textPrimary.copy(alpha = 0.12f), shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        listOf(
            LightspeedLanguageEngine.LanguageMode.CO_PILOT to lsString(R.string.ls_vocab_bilingual),
            LightspeedLanguageEngine.LanguageMode.VESSEL_LORE to lsString(R.string.ls_vocab_space_lore),
            LightspeedLanguageEngine.LanguageMode.CLEAR_COMMS to lsString(R.string.ls_vocab_clear_comms)
        ).forEach { (mode, label) ->
            val isSelected = viewMode == mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelectMode(mode) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else lsColors.textPrimary.copy(alpha = 0.78f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
