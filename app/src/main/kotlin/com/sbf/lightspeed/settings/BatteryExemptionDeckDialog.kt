package com.sbf.lightspeed.settings

import com.sbf.lightspeed.system.lsString

import com.sbf.lightspeed.R

import com.sbf.lightspeed.ui.theme.LocalDeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTokens
import androidx.compose.runtime.CompositionLocalProvider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedWatchdogEngine
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun BatteryExemptionDeckDialog(
    context: Context,
    onDismiss: () -> Unit,
    onExemptionChanged: () -> Unit = {},
    useOwnWindow: Boolean = true
) {
    val lsColors = LightspeedStyle.colors
    val coroutineScope = rememberCoroutineScope()
    val cautionAmber = lsColors.accentWarn
    val successGreen = lsColors.accentOk
    val pm = context.packageManager

    var isLoading by remember { mutableStateOf(true) }
    var allApps by remember { mutableStateOf<List<BatteryExemptAppItem>>(emptyList()) }
    var pinnedAppsSet by remember { mutableStateOf(LightspeedPreferences.getPinnedBatteryExemptApps(context)) }
    var exemptedPackagesSet by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterMode by rememberSaveable { mutableIntStateOf(0) } // 0: All, 1: Exempted, 2: Pinned

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = with(density) { 90.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }
    var hasCrossedThreshold by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val items = packages.mapNotNull { appInfo ->
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val hasLaunch = pm.getLaunchIntentForPackage(appInfo.packageName) != null
                if (!isSys || hasLaunch) {
                    val label = try { pm.getApplicationLabel(appInfo).toString() } catch (_: Exception) { appInfo.packageName }
                    BatteryExemptAppItem(appInfo.packageName, label, isSys, appInfo)
                } else null
            }.sortedBy { it.label.lowercase() }

            val exempted = items.map { it.packageName }
                .filter { LightspeedWatchdogEngine.isPackageBatteryWhitelisted(context, it) }
                .toSet()

            withContext(Dispatchers.Main) {
                allApps = items
                exemptedPackagesSet = exempted
                isLoading = false
            }
        }
    }

    val activeSnapshotForDialog = LocalDeckTheme.current
    val blurModeForDialog by BackdropBlurModeManager.modeFlow.collectAsState()
    val wm = remember(context) {
        context.getSystemService(android.view.WindowManager::class.java)
    }
    val useBoundedNativeDialog = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
        BackdropBlurModeManager.shouldUseNativeBlur(wm, blurModeForDialog) &&
        activeSnapshotForDialog.windowBlurRadiusPx > 0
    val (availW, availH) = remember(context, context.resources.configuration.orientation) {
        BackdropBlurModeManager.computeUsableScreenBoundsPx(wm, context.resources)
    }
    val horizontalPadPx = with(density) { 16.dp.toPx() }
    val verticalPadPx = with(density) { 36.dp.toPx() }
    val cardWPx = ((availW - horizontalPadPx).coerceAtLeast(1f) * 0.98f).roundToInt().coerceAtLeast(1)
    val cardHPx = ((availH - verticalPadPx).coerceAtLeast(1f) * 0.88f).roundToInt().coerceAtLeast(1)
    val cornerPx = with(density) { activeSnapshotForDialog.cornerRadiusDp.dp.toPx() }

    val dialogBody: @Composable () -> Unit = {
        CompositionLocalProvider(LocalDensity provides density) {
        val activeSnapshot = LocalDeckTheme.current
        val dialogWindow = LocalDeckDialogWindow.current ?: (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(
            useOwnWindow,
            dialogWindow,
            useBoundedNativeDialog,
            cardWPx,
            cardHPx,
            activeSnapshot.windowBlurRadiusPx,
            cornerPx,
            activeSnapshot.dimAmount
        ) {
            if (!useOwnWindow) return@LaunchedEffect
            val win = dialogWindow ?: return@LaunchedEffect
            BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                window = win,
                useBoundedNative = useBoundedNativeDialog,
                widthPx = cardWPx,
                heightPx = cardHPx,
                blurRadiusPx = activeSnapshot.windowBlurRadiusPx,
                cornerRadiusPx = cornerPx,
                dimAmount = activeSnapshot.dimAmount,
                resetVerticalOffsetWhenUnbounded = true
            )
        }
        LaunchedEffect(dialogWindow, useBoundedNativeDialog) {
            val win = dialogWindow ?: return@LaunchedEffect
            if (!useBoundedNativeDialog) return@LaunchedEffect
            snapshotFlow { dragOffsetY.value.roundToInt() }
                .collect { yPx ->
                    val lp = win.attributes
                    if (lp.y != yPx) {
                        lp.y = yPx
                        win.attributes = lp
                    }
                }
        }

        val cardContent: @Composable () -> Unit = {
            DeckGlassCardSurface(
                modifier = (if (useBoundedNativeDialog) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .padding(horizontal = 8.dp, vertical = 18.dp)
                        .fillMaxWidth(0.98f)
                        .fillMaxHeight(0.88f)
                        .offset { IntOffset(0, dragOffsetY.value.roundToInt()) }
                        .blockScrimPassthrough()
                })
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        // Header Drag Handle & Title Region
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragStart = { hasCrossedThreshold = false },
                                        onDragEnd = {
                                            if (dragOffsetY.value >= thresholdPx) {
                                                onDismiss()
                                            } else {
                                                coroutineScope.launch {
                                                    dragOffsetY.animateTo(
                                                        0f,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMediumLow
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            coroutineScope.launch { dragOffsetY.animateTo(0f) }
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            val current = dragOffsetY.value + dragAmount
                                            val newOffset = if (current <= 0f) 0f
                                            else if (current <= thresholdPx) current
                                            else thresholdPx + (current - thresholdPx) * 0.35f

                                            if (!hasCrossedThreshold && newOffset >= thresholdPx) {
                                                hasCrossedThreshold = true
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                LightspeedHapticEngine.tick(context)
                                            } else if (hasCrossedThreshold && newOffset < thresholdPx) {
                                                hasCrossedThreshold = false
                                            }

                                            coroutineScope.launch {
                                                dragOffsetY.snapTo(newOffset)
                                            }
                                        }
                                    )
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp, bottom = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(lsColors.textPrimary.copy(alpha = 0.35f))
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(lsColors.accentInfo.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.BatteryChargingFull,
                                            contentDescription = null,
                                            tint = lsColors.accentInfo,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            lsString(R.string.bat_mgr_title),
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Black,
                                            color = lsColors.textPrimary,
                                            letterSpacing = 0.5.sp
                                        )
                                        Text(
                                            lsString(R.string.bat_mgr_sub),
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.size(32.dp),
                                    colors = IconButtonDefaults.iconButtonColors(containerColor = lsColors.textPrimary.copy(alpha = 0.08f))
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Close", tint = lsColors.textPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Filter Chips Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = filterMode == 0,
                                onClick = { filterMode = 0 },
                                label = { Text("${lsString(R.string.bat_chip_all)} (${allApps.size})", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.weight(1f).height(32.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    containerColor = lsColors.textPrimary.copy(alpha = 0.05f),
                                    labelColor = lsColors.textSecondary
                                )
                            )
                            FilterChip(
                                selected = filterMode == 1,
                                onClick = { filterMode = 1 },
                                label = { Text("${lsString(R.string.bat_chip_safe)} (${exemptedPackagesSet.size})", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.weight(1f).height(32.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = successGreen.copy(alpha = 0.25f),
                                    selectedLabelColor = successGreen,
                                    containerColor = lsColors.textPrimary.copy(alpha = 0.05f),
                                    labelColor = lsColors.textSecondary
                                )
                            )
                            FilterChip(
                                selected = filterMode == 2,
                                onClick = { filterMode = 2 },
                                label = { Text("${lsString(R.string.bat_chip_pinned)} (${pinnedAppsSet.size})", fontSize = 10.sp, fontWeight = FontWeight.Bold) },
                                modifier = Modifier.weight(1f).height(32.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = LightspeedTokens.StatusGold.copy(alpha = 0.25f),
                                    selectedLabelColor = LightspeedTokens.StatusGold,
                                    containerColor = lsColors.textPrimary.copy(alpha = 0.05f),
                                    labelColor = lsColors.textSecondary
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Search Bar
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(lsString(R.string.bat_search_hint), fontSize = 11.5.sp, color = lsColors.textDisabled) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = lsColors.textDisabled, modifier = Modifier.size(14.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = LocalTextStyle.current.copy(fontSize = 11.5.sp, color = lsColors.textPrimary),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = lsColors.textPrimary.copy(alpha = 0.15f),
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                            )
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Filtered and Sorted App List
                        val filteredApps = remember(allApps, searchQuery, pinnedAppsSet, exemptedPackagesSet, filterMode) {
                            val baseList = allApps.filter { item ->
                                when (filterMode) {
                                    1 -> exemptedPackagesSet.contains(item.packageName)
                                    2 -> pinnedAppsSet.contains(item.packageName)
                                    else -> true
                                }
                            }.filter { item ->
                                if (searchQuery.isBlank()) true
                                else {
                                    val q = searchQuery.trim().lowercase()
                                    item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q)
                                }
                            }

                            baseList.sortedWith(
                                compareByDescending<BatteryExemptAppItem> { pinnedAppsSet.contains(it.packageName) }
                                    .thenByDescending { exemptedPackagesSet.contains(it.packageName) }
                                    .thenBy { it.label.lowercase() }
                            )
                        }

                        if (isLoading) {
                            BatteryPowerCellLoader(
                                title = lsString(R.string.picker_load_bat_t),
                                subtitle = lsString(R.string.bat_indexing),
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            )
                        } else if (filteredApps.isEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (searchQuery.isBlank()) lsString(R.string.bat_empty_filter) else lsString(R.string.bat_empty_match),
                                    fontSize = 12.sp,
                                    color = lsColors.textSecondary.copy(alpha = 0.6f)
                                )
                            }
                        } else {
                            val exemptionListState = androidx.compose.foundation.lazy.rememberLazyListState()
                            LazyColumn(
                                state = exemptionListState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalEdgeFade(exemptionListState),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 16.dp)
                            ) {
                                items(
                                    items = filteredApps,
                                    key = { it.packageName }
                                ) { appItem ->
                                    val isPinned = pinnedAppsSet.contains(appItem.packageName)
                                    val isWhitelisted = exemptedPackagesSet.contains(appItem.packageName)

                                    BatteryExemptionAppCard(
                                        context = context,
                                        pm = pm,
                                        appItem = appItem,
                                        isPinned = isPinned,
                                        isWhitelisted = isWhitelisted,
                                        successGreen = successGreen,
                                        cautionAmber = cautionAmber,
                                        coroutineScope = coroutineScope,
                                        onTogglePin = {
                                            val nowPinned = LightspeedPreferences.togglePinnedBatteryExemptApp(context, appItem.packageName)
                                            pinnedAppsSet = LightspeedPreferences.getPinnedBatteryExemptApps(context)
                                            LightspeedHapticEngine.tick(context)
                                            Toast.makeText(
                                                context,
                                                if (nowPinned) lsString(R.string.picker_pinned_toast, appItem.label) else lsString(R.string.picker_unpinned_toast, appItem.label),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onWhitelistChanged = { newStatus ->
                                            exemptedPackagesSet = if (newStatus) {
                                                exemptedPackagesSet + appItem.packageName
                                            } else {
                                                exemptedPackagesSet - appItem.packageName
                                            }
                                            onExemptionChanged()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (useBoundedNativeDialog) {
            cardContent()
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .overlayScrimDismiss(
                            context = context,
                            onTapOutside = onDismiss
                        )
                )
                cardContent()
            }
        }
        }
    }

    if (useOwnWindow) {
        DeckWindowDialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            onConfigureWindow = { win ->
                BackdropBlurModeManager.applyBoundedDeckDialogWindow(
                    window = win,
                    useBoundedNative = useBoundedNativeDialog,
                    widthPx = cardWPx,
                    heightPx = cardHPx,
                    blurRadiusPx = activeSnapshotForDialog.windowBlurRadiusPx,
                    cornerRadiusPx = cornerPx,
                    dimAmount = activeSnapshotForDialog.dimAmount,
                    resetVerticalOffsetWhenUnbounded = true
                )
            },
            content = dialogBody
        )
    } else {
        dialogBody()
    }
}
