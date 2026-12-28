package com.sbf.lightspeed

import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal var vitalsStoragePendingUninstallPkg: String? = null
internal val vitalsStorageAppUninstallRects = LinkedHashMap<String, RectF>()
internal val vitalsStorageAppCleanCacheRects = LinkedHashMap<String, RectF>()
internal val vitalsStorageConfirmInstantRect = RectF()
internal val vitalsStorageConfirmPromptRect = RectF()
internal val vitalsStorageCancelRect = RectF()
private val vitalsStorageUninstallExecutor = Executors.newSingleThreadExecutor()

internal fun LightspeedCruiseOverlay.handleVitalsStorageTabTouch(x: Float, y: Float): Boolean {
    if ((!vitalsStorageRefreshPillRect.isEmpty && vitalsStorageRefreshPillRect.contains(x, y)) ||
        (!vitalsStorageChangeBannerRect.isEmpty && vitalsStorageChangeBannerRect.contains(x, y))
    ) {
        triggerHardwareHaptic(18, 90)
        LightspeedStorageAnalyzer.clearCache()
        switchVitalsTaskTab("storage", forceRefresh = true)
        return true
    }
    if (!vitalsStorageSystemPillRect.isEmpty && vitalsStorageSystemPillRect.contains(x, y)) {
        triggerHardwareHaptic(16, 80)
        vitalsStorageShowSystemApps = !vitalsStorageShowSystemApps
        context.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_VITALS_STORAGE_SHOW_SYSTEM, vitalsStorageShowSystemApps)
            .apply()
        switchVitalsTaskTab("storage", forceRefresh = false)
        return true
    }
    for ((vKey, rect) in vitalsStorageVolumePillRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            vitalsStorageVolumeFilter = vKey
            applyStorageFilterAndSort(persistPrefs = true)
            invalidate()
            return true
        }
    }
    for ((sKey, rect) in vitalsStorageSortPillRects) {
        if (rect.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            if (vitalsStorageSortKey == sKey) {
                vitalsStorageSortReversed = !vitalsStorageSortReversed
            } else {
                vitalsStorageSortKey = sKey
                vitalsStorageSortReversed = false
            }
            applyStorageFilterAndSort(persistPrefs = true)
            invalidate()
            return true
        }
    }
    if (!vitalsStorageReversePillRect.isEmpty && vitalsStorageReversePillRect.contains(x, y)) {
        triggerHardwareHaptic(16, 80)
        vitalsStorageSortReversed = !vitalsStorageSortReversed
        applyStorageFilterAndSort(persistPrefs = true)
        invalidate()
        return true
    }
    if (!vitalsStorageSdHealthInfoRect.isEmpty) {
        val sdDp = resources.displayMetrics.density
        val hit = RectF(vitalsStorageSdHealthInfoRect).apply { inset(-6f * sdDp, -6f * sdDp) }
        if (hit.contains(x, y)) {
            triggerHardwareHaptic(16, 80)
            showVitalsSdHealthInfo = !showVitalsSdHealthInfo
            invalidate()
            return true
        }
    }
    if (!vitalsStoragePermBannerRect.isEmpty && vitalsStoragePermBannerRect.contains(x, y)) {
        triggerHardwareHaptic(20, 100)
        closeVitalsTaskManagerModal()
        dismissOverlay()
        com.sbf.lightspeed.system.LightspeedPermissionIntents.openUsageAccessSettings(context)
        return true
    }
    val pendingPkg = vitalsStoragePendingUninstallPkg
    if (pendingPkg != null) {
        if (!vitalsStorageConfirmInstantRect.isEmpty && vitalsStorageConfirmInstantRect.contains(x, y)) {
            triggerHardwareHaptic(24, 120)
            vitalsStoragePendingUninstallPkg = null
            if (com.sbf.lightspeed.system.ElevatedTaskCloser.isShizukuActive &&
                com.sbf.lightspeed.system.ShellArgGuard.isPackage(pendingPkg)
            ) {
                vitalsAllStorageApps = vitalsAllStorageApps.filterNot { it.packageName == pendingPkg }
                applyStorageFilterAndSort(preserveScroll = true)
                invalidate()
                vitalsStorageUninstallExecutor.execute {
                    var uninstalled = false
                    try {
                        val proc = com.sbf.lightspeed.system.ElevatedTaskCloser.execShizukuArgv(
                            "pm", "uninstall", "--user", "0", pendingPkg
                        )
                        if (proc != null) {
                            val finished = proc.waitFor(5, TimeUnit.SECONDS)
                            uninstalled = finished && runCatching { proc.exitValue() == 0 }.getOrDefault(false)
                            proc.destroy()
                        }
                    } catch (_: Exception) {}
                    if (!uninstalled) {
                        LightspeedStorageAnalyzer.refreshPackageInCacheAsync(
                            context = context,
                            packageName = pendingPkg,
                            onUpdated = { updated ->
                                post {
                                    if (isVitalsModalOpen && vitalsActiveTabKey == "storage") {
                                        vitalsAllStorageApps = updated.entries
                                        applyStorageFilterAndSort(persistPrefs = false, preserveScroll = true)
                                        invalidate()
                                    }
                                }
                            }
                        )
                    }
                }
            }
            return true
        }
        if (!vitalsStorageConfirmPromptRect.isEmpty && vitalsStorageConfirmPromptRect.contains(x, y)) {
            triggerHardwareHaptic(22, 110)
            vitalsStoragePendingUninstallPkg = null
            closeVitalsTaskManagerModal()
            dismissOverlay()
            try {
                val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pendingPkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
            return true
        }
        vitalsStoragePendingUninstallPkg = null
        triggerHardwareHaptic(14, 70)
        invalidate()
        return true
    }
    val pillTouchDp = resources.displayMetrics.density
    val pillHitRect = RectF()
    for ((pkg, rect) in vitalsStorageAppCleanCacheRects) {
        pillHitRect.set(rect)
        pillHitRect.inset(-1.5f * pillTouchDp, -5f * pillTouchDp)
        if (pillHitRect.contains(x, y)) {
            triggerHardwareHaptic(18, 95)
            val entry = vitalsAllStorageApps.firstOrNull { it.packageName == pkg }
            LightspeedAppCacheCleaner.cleanAppCache(
                context = context,
                packageName = pkg,
                appLabel = entry?.label ?: pkg,
                knownCacheBytes = entry?.cacheBytes ?: 0L,
                onBeforeOpenSettings = {
                    closeVitalsTaskManagerModal()
                    dismissOverlay()
                },
                onStateChanged = { invalidate() },
                onStorageUpdated = { updated ->
                    if (isVitalsModalOpen && vitalsActiveTabKey == "storage") {
                        vitalsAllStorageApps = updated.entries
                        vitalsHasUsageAccessForStorage = updated.hasUsageAccess
                        vitalsStorageHasExternalApps = updated.hasExternalApps
                        vitalsStorageNewlyResolvedMs[pkg] = SystemClock.uptimeMillis()
                        applyStorageFilterAndSort(
                            persistPrefs = false,
                            preserveScroll = true
                        )
                        invalidate()
                    }
                }
            )
            return true
        }
    }
    for ((pkg, rect) in vitalsStorageAppUninstallRects) {
        pillHitRect.set(rect)
        pillHitRect.inset(-1.5f * pillTouchDp, -5f * pillTouchDp)
        if (pillHitRect.contains(x, y)) {
            triggerHardwareHaptic(18, 90)
            vitalsStoragePendingUninstallPkg = pkg
            invalidate()
            return true
        }
    }
    for ((pkg, rect) in vitalsStorageAppInfoRects) {
        pillHitRect.set(rect)
        pillHitRect.inset(-1.5f * pillTouchDp, -5f * pillTouchDp)
        if (pillHitRect.contains(x, y)) {
            triggerHardwareHaptic(20, 100)
            LightspeedStorageAnalyzer.markPackageInspected(pkg)
            closeVitalsTaskManagerModal()
            dismissOverlay()
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$pkg")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
            return true
        }
    }
    return false
}
