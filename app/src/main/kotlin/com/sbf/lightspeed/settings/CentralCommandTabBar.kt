package com.sbf.lightspeed.settings

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object CentralCommandTabNavigator {
    val jumpChannel = Channel<Int>(Channel.CONFLATED)
    val sectionJumpChannel = Channel<Pair<Int, String?>>(Channel.CONFLATED)
    val pendingJumpTab = MutableStateFlow<Int?>(null)
    val flightDeckChannel = Channel<Unit>(Channel.CONFLATED)
    val trackpadShowcaseChannel = Channel<Unit>(Channel.CONFLATED)
    val openGuidebookChannel = Channel<Unit>(Channel.CONFLATED)
    val expandLabsTrackpadTick = MutableStateFlow(0)
    val expandAboutTick = MutableStateFlow(0)
    val deflectorRevealRequest = MutableStateFlow<Triple<Int, String, Int>?>(null)
    private var revealNonce = 0

    fun requestDeflectorReveal(tabIndex: Int, rowKey: String) {
        revealNonce++
        deflectorRevealRequest.value = Triple(tabIndex, rowKey, revealNonce)
    }

    fun triggerJump(targetTab: Int) {
        jumpChannel.trySend(targetTab)
        pendingJumpTab.value = targetTab
    }

    fun triggerSectionJump(targetTab: Int, targetSection: String?) {
        sectionJumpChannel.trySend(targetTab to targetSection)
    }

    fun triggerFlightDeck() {
        flightDeckChannel.trySend(Unit)
    }

    fun triggerTrackpadShowcase() {
        trackpadShowcaseChannel.trySend(Unit)
    }

    fun triggerOpenGuidebook() {
        openGuidebookChannel.trySend(Unit)
    }
}

/**
 * Isolated 3-tab navigator for Central Command.
 * Isolates [PagerState.currentPage] inside a derived state and glides the active pill
 * via [Modifier.drawBehind] so horizontal swipes never invalidate sibling tabs or
 * trigger layout passes across the 50% threshold.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CentralCommandTabBar(
    context: Context,
    pagerState: PagerState,
    languageMode: LightspeedLanguageEngine.LanguageMode,
    onOpenPopover: (Int) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val localeState = LightspeedLocaleEngine.state

    var lastTapTab by remember { mutableIntStateOf(-1) }
    var lastTapTimeMs by remember { mutableLongStateOf(0L) }

    val tabTitles = remember(languageMode, localeState) {
        listOf(
            LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.TAB_LEFT, languageMode),
            LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.TAB_CENTER, languageMode),
            LightspeedLanguageEngine.resolve(LightspeedVocabulary.Key.TAB_RIGHT, languageMode)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.06f))
            .padding(4.dp)
            .drawBehind {
                val gapPx = 4.dp.toPx()
                val tabWidth = ((size.width - gapPx * 2f) / 3f).coerceAtLeast(1f)
                val rawPos = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                val effectiveIndex = if (isRtl) 2f - rawPos else rawPos
                val pillX = effectiveIndex * (tabWidth + gapPx)
                val radiusPx = 12.dp.toPx()
                val indicatorW = 14.dp.toPx()
                val indicatorH = 2.dp.toPx()
                val indicatorX = pillX + (tabWidth - indicatorW) / 2f
                val indicatorY = (size.height - 6.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(pillX, 0f),
                    size = Size(tabWidth, size.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
                drawRoundRect(
                    color = onPrimaryColor.copy(alpha = 0.75f),
                    topLeft = Offset(indicatorX, indicatorY),
                    size = Size(indicatorW, indicatorH),
                    cornerRadius = CornerRadius(indicatorH / 2f, indicatorH / 2f)
                )
            },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val unselectedTextColor = lsColors.textPrimary.copy(alpha = 0.75f)
        tabTitles.forEachIndexed { index, tabTitle ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = {
                            val now = android.os.SystemClock.uptimeMillis()
                            val isRapidDoubleTap = (lastTapTab == index && now - lastTapTimeMs <= 420L)
                            lastTapTab = index
                            lastTapTimeMs = now
                            if (pagerState.currentPage == index || isRapidDoubleTap) {
                                LightspeedHapticEngine.heavyClick(context)
                                onOpenPopover(index)
                            } else {
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }
                        },
                        onLongClick = {
                            LightspeedHapticEngine.heavyClick(context)
                            onOpenPopover(index)
                        }
                    )
                    .padding(top = 6.dp, bottom = 9.dp, start = 4.dp, end = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = tabTitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = unselectedTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            val rawPos = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                            val sel = (1f - kotlin.math.abs(rawPos - index)).coerceIn(0f, 1f)
                            alpha = 1f - sel
                        }
                    )
                    Text(
                        text = tabTitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = onPrimaryColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            val rawPos = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                            alpha = (1f - kotlin.math.abs(rawPos - index)).coerceIn(0f, 1f)
                        }
                    )
                }
            }
        }
    }
}
