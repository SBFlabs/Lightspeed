package com.sbf.lightspeed.settings

import android.accessibilityservice.AccessibilityService
import android.app.Dialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.sbf.lightspeed.LightspeedCruiseHudPods
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHudWindowHost
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * In-place `TYPE_ACCESSIBILITY_OVERLAY` host for the Screen Time Ignore Apps picker so it opens
 * directly above Category Cruise without dismissing or flickering the underlying Cruise overlay.
 */
object ScreenTimeIgnoreOverlayHost {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var dialog: Dialog? = null
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    fun isShowing(): Boolean = dialog?.isShowing == true

    fun show(service: AccessibilityService, onOverlayInvalidate: () -> Unit) {
        mainHandler.post {
            dismissInternal()
            try {
                val view = ComposeView(service)
                val owner = OverlayLifecycleOwner()
                owner.attachToView(view)
                owner.onCreate()
                owner.onStart()
                owner.onResume()
                lifecycleOwner = owner

                val backOwner = object : OnBackPressedDispatcherOwner {
                    override val lifecycle: Lifecycle get() = owner.lifecycle
                    override val onBackPressedDispatcher: OnBackPressedDispatcher =
                        OnBackPressedDispatcher { dismiss() }
                }

                view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                view.setContent {
                    CompositionLocalProvider(
                        LocalOnBackPressedDispatcherOwner provides backOwner,
                        LocalViewModelStoreOwner provides owner
                    ) {
                        LightspeedTheme(forceDark = true) {
                            DeckTheme {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.58f))
                                            .overlayScrimDismiss(
                                                context = service,
                                                onTapOutside = { dismiss() }
                                            )
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.92f)
                                            .widthIn(max = 380.dp)
                                            .blockScrimPassthrough()
                                    ) {
                                        ScreenTimeIgnorePickerCard(
                                            context = service,
                                            onDismissRequest = { dismiss() },
                                            onIgnoreChanged = {
                                                LightspeedCruiseHudPods.refreshTelemetryAsync(service, force = true)
                                                LightspeedCruiseHudPods.onSnapshotUpdated?.invoke()
                                                onOverlayInvalidate()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                composeView = view

                val dlg = LightspeedHudWindowHost.createAccessibilityOverlayDialog(
                    context = service,
                    contentView = view,
                    touchable = true
                )
                dlg.window?.let { win ->
                    win.clearFlags(
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                    )
                    win.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                    @Suppress("DEPRECATION")
                    win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    win.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                }
                dlg.setCancelable(true)
                dlg.setCanceledOnTouchOutside(true)
                dlg.setOnCancelListener { dismiss() }
                dlg.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                        backOwner.onBackPressedDispatcher.onBackPressed()
                        true
                    } else {
                        false
                    }
                }
                dialog = dlg
                dlg.show()
                com.sbf.lightspeed.LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
            } catch (e: Exception) {
                logSwallowed("ScreenTimeIgnoreOverlayHost", "show", e)
                dismissInternal()
            }
        }
    }

    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissInternal()
        } else {
            mainHandler.post { dismissInternal() }
        }
    }

    private fun dismissInternal() {
        val dlg = dialog
        dialog = null
        val owner = lifecycleOwner
        lifecycleOwner = null
        composeView = null
        if (dlg != null) {
            try {
                if (dlg.isShowing) dlg.dismiss()
            } catch (e: Exception) {
                logSwallowed("ScreenTimeIgnoreOverlayHost", "dismiss", e)
            }
        }
        owner?.let {
            try {
                it.onPause()
                it.onStop()
                it.onDestroy()
            } catch (e: Exception) {
                logSwallowed("ScreenTimeIgnoreOverlayHost", "lifecycleDestroy", e)
            }
        }
        com.sbf.lightspeed.LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }
}

@Composable
internal fun ScreenTimeIgnorePickerCard(
    context: Context,
    onDismissRequest: () -> Unit,
    onIgnoreChanged: () -> Unit = {}
) {
    val prefs = remember(context) { context.defaultPrefs() }
    val lsColors = LightspeedStyle.colors
    val ownDeviceId = remember(context) { LightspeedSafSyncEngine.getOrCreateDeviceId(context) }
    var changeRev by remember { mutableIntStateOf(0) }
    // Scope key: "local" = this device, "all" = across all devices, "dev:<deviceId>" = specific synced remote device
    var activeScope by remember { mutableStateOf("local") }
    val remoteSnapshots = remember(changeRev) {
        LightspeedSafSyncEngine.getRemoteScreenTimeSnapshots(context)
    }
    val globalSet = remember(changeRev) {
        prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()
    }
    val localSet = remember(changeRev) {
        prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES, emptySet()) ?: emptySet()
    }
    val activeRemoteSnap = remember(activeScope, remoteSnapshots) {
        if (activeScope.startsWith("dev:")) {
            val targetId = activeScope.removePrefix("dev:")
            remoteSnapshots.firstOrNull { it.deviceId == targetId }
        } else null
    }
    val activeSelectedPackages = remember(activeScope, changeRev, globalSet, localSet, activeRemoteSnap) {
        when {
            activeScope == "all" -> globalSet
            activeScope == "local" -> localSet
            activeRemoteSnap != null -> com.sbf.lightspeed.system.ScreenTimeExclusions.getDeviceIgnoredPackages(
                prefs = prefs,
                deviceId = activeRemoteSnap.deviceId,
                fallback = activeRemoteSnap.localIgnoredPackages
            )
            else -> localSet
        }
    }
    val remoteExtraPackages = remember(activeRemoteSnap, activeSelectedPackages) {
        if (activeRemoteSnap == null) emptySet()
        else buildSet {
            addAll(activeRemoteSnap.topApps.keys)
            for (b in activeRemoteSnap.spans.values) addAll(b.topApps.keys)
            addAll(activeRemoteSnap.localIgnoredPackages)
            addAll(activeSelectedPackages)
        }
    }
    val responsiveListHeight = (LocalConfiguration.current.screenHeightDp * 0.46f).dp.coerceIn(340.dp, 460.dp)

    // Category Cruise floating HUD modal frame (opaque theme-derived outer panel + accent border)
    val hudColorMode = remember(context) { LightspeedPreferences.resolveHudColorMode(prefs) }
    val cruisePalette = remember(context, hudColorMode) {
        DeckThemeManager.snapshotFlow.value.resolveCanvasPalette(context, hudColorMode)
    }
    val cruiseSurface = remember(cruisePalette) {
        Color((cruisePalette.panelOuterArgb and 0x00FFFFFF) or (0xFA shl 24))
    }
    val cruiseAccent = remember(cruisePalette) {
        Color(cruisePalette.primaryAccentArgb or (0xFF shl 24))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cruiseSurface)
            .border(1.2.dp, cruiseAccent.copy(alpha = 0.68f), RoundedCornerShape(14.dp))
            .padding(2.dp)
    ) {
        ConsciousAirlockAppPickerContent(
            context = context,
            prefs = prefs,
            onDismissRequest = onDismissRequest,
            prefKey = LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES,
            title = lsString(R.string.picker_ignore_st_title),
            subtitleTemplate = { count ->
                when {
                    activeScope == "all" -> "$count ignored across all devices"
                    activeRemoteSnap != null -> "$count ignored on ${activeRemoteSnap.deviceName.ifBlank { activeRemoteSnap.deviceId }}"
                    else -> lsString(R.string.picker_ignore_st_sub, count + globalSet.size)
                }
            },
            listHeight = responsiveListHeight,
            selectedPackagesOverride = activeSelectedPackages,
            extraPackages = remoteExtraPackages,
            onTogglePackageOverride = { pkg, shouldIgnore ->
                val next = if (shouldIgnore) activeSelectedPackages + pkg else activeSelectedPackages - pkg
                val now = System.currentTimeMillis()
                when {
                    activeScope == "all" -> {
                        prefs.edit()
                            .putStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, next)
                            .putLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, now)
                            .apply()
                    }
                    activeScope == "local" -> {
                        prefs.edit()
                            .putStringSet(LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES, next)
                            .apply()
                        com.sbf.lightspeed.system.ScreenTimeExclusions.setDeviceIgnoredPackages(
                            prefs = prefs,
                            deviceId = ownDeviceId,
                            packages = next,
                            updatedAtMs = now
                        )
                    }
                    activeRemoteSnap != null -> {
                        com.sbf.lightspeed.system.ScreenTimeExclusions.setDeviceIgnoredPackages(
                            prefs = prefs,
                            deviceId = activeRemoteSnap.deviceId,
                            packages = next,
                            updatedAtMs = now
                        )
                    }
                }
                changeRev++
                LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                onIgnoreChanged()
            },
            headerContent = {
                // Unified scrollable Device Scope Pill Strip: [ This Device ] [ All Devices ] [ Remote Device... ]
                val scopePills = buildList {
                    add(Triple("local", lsString(R.string.st_ignore_scope_local), localSet.size))
                    add(Triple("all", lsString(R.string.st_ignore_scope_global), globalSet.size))
                    for (snap in remoteSnapshots) {
                        val devName = snap.deviceName.ifBlank { snap.deviceId }
                        val devCount = com.sbf.lightspeed.system.ScreenTimeExclusions.getDeviceIgnoredPackages(
                            prefs = prefs,
                            deviceId = snap.deviceId,
                            fallback = snap.localIgnoredPackages
                        ).size
                        add(Triple("dev:${snap.deviceId}", devName, devCount))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for ((scopeKey, label, count) in scopePills) {
                        val selected = activeScope == scopeKey
                        val pillText = if (count > 0) "$label · $count" else label
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) cruiseAccent.copy(alpha = 0.24f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                                )
                                .border(
                                    width = 0.85.dp,
                                    color = if (selected) cruiseAccent.copy(alpha = 0.78f)
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { activeScope = scopeKey }
                                .padding(vertical = 7.dp, horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = pillText,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) cruiseAccent else lsColors.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            aboveListContent = {
                ScreenTimeRecommendedExclusions(
                    prefs = prefs,
                    onChanged = {
                        changeRev++
                        onIgnoreChanged()
                    }
                )
            }
        )
    }
}
