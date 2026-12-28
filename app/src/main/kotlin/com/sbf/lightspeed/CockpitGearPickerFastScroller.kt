package com.sbf.lightspeed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.ceil

/**
 * Adaptive 1-or-2 Column A-Z Alphabet Fast-Scroll Scrubber Sidebar and floating HUD letter overlay.
 *
 * Automatically switches from 1 column to 2 side-by-side columns whenever the actual measured
 * vertical height cannot comfortably fit the full letter set (zero 14-letter downsampling).
 */
@Composable
internal fun CockpitGearPickerAlphabetScroller(
    flatItemsList: List<PickerRowItem>,
    letterIndices: Map<Char, Int>,
    listState: LazyListState,
    coroutineScope: CoroutineScope,
    dynamicPrimary: Color,
    dynamicSecondary: Color,
    modifier: Modifier = Modifier,
    onHudStateChange: ((show: Boolean, letter: String) -> Unit)? = null
) {
    val lsColors = LightspeedStyle.colors
    val density = LocalDensity.current
    var sideBarHeight by remember { mutableFloatStateOf(1f) }
    var sideBarWidth by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var showHud by remember { mutableStateOf(false) }
    var hudLetter by remember { mutableStateOf("") }

    val fullLetters = remember(letterIndices) {
        val fullLatin = ('A'..'Z').toList()
        val nonLatinOrdered = letterIndices.keys.filter { it != '#' && it !in 'A'..'Z' }
        listOf('#') + fullLatin + nonLatinOrdered
    }

    val hasMeasuredHeight = sideBarHeight > 1f
    val availableHeightDp = if (hasMeasuredHeight) with(density) { sideBarHeight.toDp().value } else 500f
    // Switch to 2 columns whenever 1 column would squeeze letters below ~12.8dp per slot
    val useTwoColumns = hasMeasuredHeight && availableHeightDp < (fullLetters.size * 12.8f)
    val splitIndex = remember(fullLetters) { ceil(fullLetters.size / 2.0).toInt().coerceAtLeast(1) }
    val leftColLetters = remember(fullLetters, splitIndex) { fullLetters.subList(0, splitIndex) }
    val rightColLetters = remember(fullLetters, splitIndex) { fullLetters.subList(splitIndex, fullLetters.size) }

    fun updateHud(show: Boolean, letter: String) {
        showHud = show
        hudLetter = letter
        onHudStateChange?.invoke(show, letter)
    }

    val outerWidthDp = if (useTwoColumns) 42.dp else 28.dp
    val pillWidthDp = if (useTwoColumns) 36.dp else 20.dp

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(outerWidthDp)
                .padding(start = 5.dp)
                .align(Alignment.CenterEnd)
                .onGloballyPositioned {
                    sideBarHeight = it.size.height.toFloat().coerceAtLeast(1f)
                    sideBarWidth = it.size.width.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(flatItemsList, letterIndices, fullLetters, useTwoColumns) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var hasDragged = false
                            val initialY = down.position.y
                            updateHud(true, hudLetter)

                            fun calculateInterpolatedIndex(xPos: Float, yPos: Float) {
                                if (flatItemsList.isEmpty() || fullLetters.isEmpty()) return
                                val activeCol = if (useTwoColumns) {
                                    if (xPos < sideBarWidth * 0.5f && leftColLetters.isNotEmpty()) leftColLetters
                                    else if (rightColLetters.isNotEmpty()) rightColLetters
                                    else leftColLetters
                                } else {
                                    fullLetters
                                }
                                val colOffset = if (useTwoColumns && activeCol === rightColLetters) splitIndex else 0
                                val colRatio = (yPos / sideBarHeight).coerceIn(0f, 0.999f)
                                val fractionalInCol = colRatio * activeCol.size
                                val colIdx = fractionalInCol.toInt().coerceIn(0, activeCol.lastIndex)
                                val fractionWithinLetter = fractionalInCol - colIdx
                                val globalLetterIndex = (colOffset + colIdx).coerceIn(0, fullLetters.lastIndex)

                                var startListIdx = -1
                                var searchStart = globalLetterIndex
                                while (searchStart >= 0) {
                                    val l = fullLetters[searchStart]
                                    if (letterIndices.containsKey(l)) {
                                        startListIdx = letterIndices[l]!!
                                        break
                                    }
                                    searchStart--
                                }
                                if (startListIdx == -1) startListIdx = 0

                                var endListIdx = -1
                                var searchEnd = globalLetterIndex + 1
                                while (searchEnd < fullLetters.size) {
                                    val l = fullLetters[searchEnd]
                                    if (letterIndices.containsKey(l)) {
                                        endListIdx = letterIndices[l]!!
                                        break
                                    }
                                    searchEnd++
                                }
                                if (endListIdx == -1) endListIdx = flatItemsList.size - 1
                                if (endListIdx < startListIdx) endListIdx = startListIdx

                                val finalFloatIdx = startListIdx + (fractionWithinLetter * (endListIdx - startListIdx))
                                val finalListIdx = finalFloatIdx.toInt().coerceIn(0, flatItemsList.size - 1)

                                coroutineScope.launch { listState.scrollToItem(finalListIdx) }

                                val item = flatItemsList[finalListIdx]
                                val label = when (item) {
                                    is PickerRowItem.MyListsHeader -> "My Lists"
                                    is PickerRowItem.MyListsEmptyRow -> "My Lists"
                                    is PickerRowItem.MyListSubHeader -> item.list.name
                                    is PickerRowItem.MyListEmptyItemsRow -> "My Lists"
                                    is PickerRowItem.MyListItemRow -> item.label
                                    is PickerRowItem.SystemHeader -> "System Actions"
                                    is PickerRowItem.SystemCategoryHeader -> item.title
                                    is PickerRowItem.SystemSubgroupHeader -> item.title
                                    is PickerRowItem.SystemAction -> item.label
                                    is PickerRowItem.SystemCustomizationOption -> item.title
                                    is PickerRowItem.SystemCustomizationSlider -> item.title
                                    is PickerRowItem.AppHeader -> item.appName
                                    is PickerRowItem.SubHeader -> item.label.substringBefore(" (")
                                    is PickerRowItem.ShortcutAction -> item.label
                                }
                                val cleanLabel = label.trimStart {
                                    it.isWhitespace() || Character.getType(it) == Character.FORMAT.toInt()
                                }
                                val displayHudText = if (cleanLabel.length >= 2) {
                                    cleanLabel.take(1).uppercase() + cleanLabel.substring(1, 2).lowercase()
                                } else {
                                    cleanLabel.uppercase()
                                }
                                updateHud(true, displayHudText)
                            }

                            calculateInterpolatedIndex(
                                down.position.x,
                                initialY.coerceIn(0f, sideBarHeight)
                            )

                            while (true) {
                                val event = awaitPointerEvent()
                                val dragChange = event.changes.firstOrNull()
                                if (dragChange != null && dragChange.pressed) {
                                    val dragY = dragChange.position.y.coerceIn(0f, sideBarHeight)
                                    val dragX = dragChange.position.x
                                    if (!hasDragged && (kotlin.math.abs(dragY - initialY) > 6f || kotlin.math.abs(dragX - down.position.x) > 6f)) {
                                        hasDragged = true
                                        isDragging = true
                                    }

                                    if (hasDragged) {
                                        calculateInterpolatedIndex(dragX, dragY)
                                    }
                                    dragChange.consume()
                                } else {
                                    isDragging = false
                                    updateHud(false, hudLetter)
                                    break
                                }
                            }
                        }
                    }
                }
        ) {
            val rowsPerCol = if (useTwoColumns) leftColLetters.size else fullLetters.size
            val slotDp = if (rowsPerCol > 0) availableHeightDp / rowsPerCol else 14f
            val fontSizeSp = when {
                slotDp < 10.5f -> 7.2.sp
                slotDp < 12.5f -> 8.0.sp
                else -> 8.8.sp
            }
            val railShape = RoundedCornerShape(10.dp)
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(pillWidthDp)
                    .align(Alignment.Center)
                    .clip(railShape)
                    .background(lsColors.textPrimary.copy(alpha = if (isDragging || showHud) 0.10f else 0.05f))
                    .border(
                        width = 0.5.dp,
                        color = if (isDragging || showHud) dynamicPrimary.copy(alpha = 0.45f) else lsColors.borderSubtle,
                        shape = railShape
                    )
                    .padding(vertical = 3.dp, horizontal = if (useTwoColumns) 2.dp else 0.dp)
            ) {
                val columns = if (useTwoColumns) listOf(leftColLetters, rightColLetters) else listOf(fullLetters)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    columns.forEach { colLetters ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceEvenly,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            colLetters.forEach { letter ->
                                val hasApps = letter == '#' || letterIndices.containsKey(letter)
                                val isActiveLetter = (isDragging || showHud) && hudLetter.startsWith(letter.toString(), ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .then(
                                            if (isActiveLetter) {
                                                Modifier
                                                    .size(14.dp)
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(dynamicPrimary)
                                            } else {
                                                Modifier
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = letter.toString(),
                                        fontSize = fontSizeSp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isActiveLetter -> MaterialTheme.colorScheme.onPrimary
                                            hasApps -> dynamicSecondary
                                            else -> lsColors.textPrimary.copy(alpha = 0.22f)
                                        },
                                        style = TextStyle(
                                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            lineHeight = fontSizeSp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (onHudStateChange == null && showHud && hudLetter.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
                    .size(80.dp)
                    .background(com.sbf.lightspeed.ui.theme.LightspeedTokens.TacticalSurfaceCard.copy(alpha = 0.94f), shape = RoundedCornerShape(16.dp))
                    .border(2.2.dp, dynamicPrimary, shape = RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = hudLetter,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = lsColors.textPrimary
                )
            }
        }
    }
}
