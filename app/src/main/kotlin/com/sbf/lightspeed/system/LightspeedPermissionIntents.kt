package com.sbf.lightspeed.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.sbf.lightspeed.LightspeedAccessibilityService

/**
 * Centralized launcher for Android system permission Settings screens.
 *
 * Every applicable permission intent targets Lightspeed directly via `package:` URI
 * and/or AOSP `:settings:fragment_args_key` / `:settings:show_fragment_args` highlight
 * extras so the user lands directly on Lightspeed's toggle or scrolled-to row, with
 * safe fallback to the generic settings screen if an OEM rejects the targeted intent.
 */
object LightspeedPermissionIntents {

    const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    const val EXTRA_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"

    /**
     * Attaches AOSP Settings scroll-and-highlight extras for [highlightKey]
     * (either a package name or a flattened `ComponentName`).
     */
    fun applySettingsHighlightExtras(intent: Intent, highlightKey: String): Intent {
        if (highlightKey.isBlank()) return intent
        val bundle = Bundle().apply {
            putString(EXTRA_FRAGMENT_ARG_KEY, highlightKey)
        }
        intent.putExtra(EXTRA_FRAGMENT_ARG_KEY, highlightKey)
        intent.putExtra(EXTRA_SHOW_FRAGMENT_ARGS, bundle)
        return intent
    }

    /**
     * Builds the primary + fallback intent chain for Usage Access settings.
     * Targets [packageName] directly via `package:` URI and highlight extras,
     * falling back to the Usage Access list (highlighted) and plain list.
     */
    fun buildUsageAccessIntents(packageName: String): List<Intent> {
        val pkgUri = Uri.parse("package:$packageName")
        val direct = applySettingsHighlightExtras(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val highlightedList = applySettingsHighlightExtras(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val plainList = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(direct, highlightedList, plainList)
    }

    fun openUsageAccessSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildUsageAccessIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for Accessibility settings,
     * scrolling/highlighting [componentId] (defaults to Lightspeed's AccessibilityService).
     */
    fun buildAccessibilityIntents(context: Context, componentId: String? = null): List<Intent> {
        val targetKey = componentId?.takeIf { it.isNotBlank() }
            ?: ComponentName(context, LightspeedAccessibilityService::class.java).flattenToString()
        val highlighted = applySettingsHighlightExtras(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            targetKey
        )
        val plain = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(highlighted, plain)
    }

    fun openAccessibilitySettings(context: Context, componentId: String? = null): Boolean =
        launchFirstResolvable(context, buildAccessibilityIntents(context, componentId))

    /**
     * Builds the primary + fallback intent chain for Notification Listener settings.
     * On Android 11+ (API 30+), tries [Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS]
     * for [LightspeedNotificationListener], then falls back to highlighted/plain
     * [Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS], and finally [Settings.ACTION_SETTINGS].
     */
    fun buildNotificationListenerIntents(context: Context): List<Intent> {
        val listenerComponent = ComponentName(context, LightspeedNotificationListener::class.java).flattenToString()
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            intents += Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        intents += applySettingsHighlightExtras(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            listenerComponent
        )
        intents += Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intents += Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intents
    }

    fun openNotificationListenerSettings(context: Context): Boolean =
        launchFirstResolvable(context, buildNotificationListenerIntents(context))

    /**
     * Builds the primary + fallback intent chain for Notification Policy (DND) access.
     */
    fun buildNotificationPolicyAccessIntents(packageName: String): List<Intent> {
        val highlighted = applySettingsHighlightExtras(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val plain = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(highlighted, plain)
    }

    fun openNotificationPolicyAccessSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildNotificationPolicyAccessIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for Modify System Settings (`WRITE_SETTINGS`).
     */
    fun buildWriteSettingsIntents(packageName: String): List<Intent> {
        val pkgUri = Uri.parse("package:$packageName")
        val direct = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val highlightedList = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val plainList = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(direct, highlightedList, plainList)
    }

    fun openWriteSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildWriteSettingsIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for Battery Optimization exclusion.
     */
    fun buildIgnoreBatteryOptimizationIntents(packageName: String): List<Intent> {
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            intents += Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            intents += applySettingsHighlightExtras(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                packageName
            )
            intents += Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return intents
    }

    fun openIgnoreBatteryOptimizationSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildIgnoreBatteryOptimizationIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for Draw Over Other Apps (`SYSTEM_ALERT_WINDOW`).
     */
    fun buildOverlayPermissionIntents(packageName: String): List<Intent> {
        val pkgUri = Uri.parse("package:$packageName")
        val direct = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val highlightedList = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        return listOf(direct, highlightedList)
    }

    fun openOverlayPermissionSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildOverlayPermissionIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for Exact Alarms (`SCHEDULE_EXACT_ALARM`, API 31+).
     */
    fun buildExactAlarmIntents(packageName: String): List<Intent> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return emptyList()
        val pkgUri = Uri.parse("package:$packageName")
        val direct = applySettingsHighlightExtras(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return listOf(direct, appDetails)
    }

    fun openExactAlarmSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildExactAlarmIntents(packageName))

    /**
     * Builds the primary + fallback intent chain for All Files Access (`MANAGE_EXTERNAL_STORAGE`, API 30+).
     */
    fun buildAllFilesAccessIntents(packageName: String): List<Intent> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val pkgUri = Uri.parse("package:$packageName")
        val direct = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        val highlightedList = applySettingsHighlightExtras(
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            packageName
        )
        return listOf(direct, highlightedList)
    }

    fun openAllFilesAccessSettings(context: Context, packageName: String = context.packageName): Boolean =
        launchFirstResolvable(context, buildAllFilesAccessIntents(packageName))

    private fun launchFirstResolvable(context: Context, candidates: List<Intent>): Boolean {
        if (com.sbf.lightspeed.settings.CentralCommandOverlayHost.isShowing()) {
            com.sbf.lightspeed.settings.CentralCommandOverlayHost.dismiss()
        }
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
                // OEM rejected targeted intent or extras; try next fallback.
            }
        }
        return false
    }
}
