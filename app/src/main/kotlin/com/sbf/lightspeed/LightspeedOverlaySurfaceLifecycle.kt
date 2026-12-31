package com.sbf.lightspeed

import android.content.SharedPreferences
import android.content.res.Configuration
import android.util.Log
import android.view.View
import android.view.WindowManager
import com.sbf.lightspeed.system.LightspeedKeyEngine
import com.sbf.lightspeed.system.LightspeedMediaManager
import com.sbf.lightspeed.system.LightspeedNotificationListener
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed

/**
 * True while a view is registered with [WindowManager] — including the pre-VSync window right
 * after `wm.addView()` when `parent` is already a `ViewRootImpl` while `isAttachedToWindow` is
 * still `false`. Always use this instead of bare `isAttachedToWindow` for add/remove lifecycle guards.
 */
internal fun View?.isAddedToWindowManager(): Boolean =
    this != null && (isAttachedToWindow || parent != null)

/**
 * Safely detaches a view from [WindowManager] whenever it is attached OR still pending first VSync
 * (`parent != null`), preventing orphaned duplicate overlay windows across rapid visibility updates.
 */
internal fun View?.safeRemoveFromWindowManager(wm: WindowManager?, logScope: String) {
    if (this == null || wm == null) return
    if (!isAddedToWindowManager()) return
    try {
        wm.removeView(this)
    } catch (e: Exception) {
        logSwallowed("LightspeedOverlaySurfaceLifecycle", logScope, e)
    }
}

/**
 * On-demand WindowManager attachment lifecycle for persistent Accessibility overlays.
 *
 * Instead of keeping disabled, idle, or lockscreen-suppressed overlay views parked at [View.GONE]
 * (which retains `ViewRootImpl`, `HardwareRenderer`, and Skia GL surface state in RAM/VRAM),
 * hidden windows are cleanly detached via `WindowManager.removeView` and re-attached on demand.
 */
internal fun LightspeedAccessibilityService.registerOverlayTelemetryLifecycle() {
    LightspeedNotificationListener.registerTelemetryListener(overlayTelemetryVisibilityListener)
    LightspeedKeyEngine.onNavStateListener = { state ->
        handler.post {
            if (state?.isActive == true) {
                val bar = ensureStatusBarOverlayForHud()
                bar?.onExternalNavStateChanged(true)
            } else {
                statusBarOverlayView?.onExternalNavStateChanged(false)
                updateOverlaysVisibility()
            }
        }
    }
}

internal fun LightspeedAccessibilityService.unregisterOverlayTelemetryLifecycle() {
    LightspeedNotificationListener.unregisterTelemetryListener(overlayTelemetryVisibilityListener)
    if (LightspeedKeyEngine.onNavStateListener != null) {
        LightspeedKeyEngine.onNavStateListener = null
    }
}

internal fun isMeaningfulMediaTelemetry(media: LightspeedNotificationListener.MediaTelemetry?): Boolean {
    if (media == null) return false
    return media.isPlaying || !media.packageName.isNullOrBlank() || media.title.isNotBlank()
}

private fun hasLiveMediaStreamForTopHud(): Boolean {
    if (com.sbf.lightspeed.system.HorizonMediaTelemetryEngine.currentAnchor != null) return true
    return isMeaningfulMediaTelemetry(LightspeedNotificationListener.activeMediaTelemetry)
}

internal fun LightspeedAccessibilityService.shouldAttachStatusBarVisualOverlay(
    prefs: SharedPreferences,
    suppressed: Boolean
): Boolean {
    if (suppressed) return statusBarOverlayView?.isHudActive() == true
    if (statusBarOverlayView?.isHudActive() == true) return true
    if (LightspeedKeyEngine.currentNavState?.isActive == true) return true

    val sensorEnabled = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_ENABLED, false)
    val isSensorPreview = prefs.getBoolean(LightspeedPreferences.KEY_STATUSBAR_PREVIEW, false)
    val sensorTransparency = if (sensorEnabled) {
        prefs.getInt(LightspeedPreferences.KEY_STATUSBAR_TRANSPARENCY, 0)
    } else 0
    if (isSensorPreview || sensorTransparency > 0) return true

    if (prefs.getBoolean(LightspeedPreferences.KEY_HORIZON_RAIL_PREVIEW, false)) return true

    val dlRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_DOWNLOADS_ROUTING, "top_line") ?: "top_line"
    val hasTopDl = (dlRouting == "top_line" || dlRouting == "both") &&
        LightspeedNotificationListener.getPrimaryDownload() != null
    if (hasTopDl) return true

    val mediaRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_MEDIA_ROUTING, "none") ?: "none"
    if ((mediaRouting == "top_line" || mediaRouting == "both") && hasLiveMediaStreamForTopHud()) {
        return true
    }
    return false
}

internal fun LightspeedAccessibilityService.shouldAttachNotchCapsuleOverlay(
    prefs: SharedPreferences,
    shouldHideTopHud: Boolean
): Boolean {
    if (shouldHideTopHud) return false
    if (notchOverlayView?.isExpanded == true) return true

    val isCapsuleEnabled = prefs.getBoolean(LightspeedPreferences.KEY_ORBITAL_CAPSULE_ENABLED, false)
    if (!isCapsuleEnabled) return false

    val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val orientMode = prefs.getString(LightspeedPreferences.KEY_NOTCH_CAPSULE_ORIENTATION_MODE, "both") ?: "both"
    val allowedByOrient = when (orientMode) {
        "portrait_only" -> !isLandscape
        "landscape_only" -> isLandscape
        else -> true
    }
    if (!allowedByOrient) return false

    if (prefs.getBoolean(LightspeedPreferences.KEY_NOTCH_TEST_BEACON, false)) return true

    val dlRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_DOWNLOADS_ROUTING, "notch_pill") ?: "notch_pill"
    val showDl = (dlRouting == "notch_pill" || dlRouting == "both") &&
        LightspeedNotificationListener.getPrimaryDownload() != null
    if (showDl) return true

    val mediaRouting = prefs.getString(LightspeedPreferences.KEY_RAIL_MEDIA_ROUTING, "none") ?: "none"
    if (mediaRouting == "notch_pill" || mediaRouting == "both") {
        val media = LightspeedNotificationListener.activeMediaTelemetry
        if (media != null && media.isPlaying) return true
    }
    return false
}

internal fun LightspeedAccessibilityService.ensureStatusBarOverlayForHud(): LightspeedStatusBarOverlay? {
    if (!LightspeedPreferences.isMasterFlightArmed(this) || isPassThroughActive) return null
    val existing = statusBarOverlayView
    if (existing.isAddedToWindowManager()) {
        existing!!.visibility = View.VISIBLE
        return existing
    }
    setupStatusBarVisualOverlayOnly(defaultPrefs())
    statusBarOverlayView?.visibility = View.VISIBLE
    return statusBarOverlayView
}

internal fun LightspeedAccessibilityService.detachStatusBarVisualOverlayIfIdle() {
    val existing = statusBarOverlayView ?: return
    if (existing.isHudActive()) return
    statusBarOverlayView = null
    existing.safeRemoveFromWindowManager(windowManager, "detachStatusBarVisualOverlayIfIdle")
}

internal fun LightspeedAccessibilityService.syncNotchOverlayAttachment(
    prefs: SharedPreferences,
    shouldHideTopHud: Boolean
) {
    if (shouldAttachNotchCapsuleOverlay(prefs, shouldHideTopHud)) {
        val existing = notchOverlayView
        if (!existing.isAddedToWindowManager()) {
            setupNotchOverlay()
        } else if (existing!!.visibility != View.VISIBLE) {
            existing.visibility = View.VISIBLE
            existing.updateCapsuleLayout()
        }
    } else {
        detachNotchOverlayNow()
    }
}

internal fun LightspeedAccessibilityService.detachNotchOverlayNow() {
    val existing = notchOverlayView ?: return
    notchOverlayView = null
    existing.safeRemoveFromWindowManager(windowManager, "detachNotchOverlayNow")
}

internal fun LightspeedAccessibilityService.syncLeftWingAttachment(
    shouldShow: Boolean,
    pillOnlyMode: Boolean
) {
    val wm = windowManager ?: return
    if (shouldShow) {
        val isCruiseIdle = overlayView == null ||
            overlayView?.currentLayer == CruiseLayer.HIDDEN ||
            overlayView?.currentLayer == CruiseLayer.NEUTRAL
        val hadNotTouchable = (leftWingWindowParams.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0
        if (isCruiseIdle && hadNotTouchable) {
            leftWingWindowParams.flags = leftWingWindowParams.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        val existing = leftWingOverlayView
        if (!existing.isAddedToWindowManager()) {
            existing.safeRemoveFromWindowManager(wm, "syncLeftWingAttachment:stale")
            val wing = LightspeedLeftWingOverlay(this, this)
            wing.isLockscreenPillOnly = pillOnlyMode
            leftWingOverlayView = wing
            try {
                wm.addView(wing, leftWingWindowParams)
                wing.updateMetricsDimensions()
                wing.post {
                    if (wing.isAddedToWindowManager()) {
                        wing.updateMetricsDimensions()
                        wing.invalidate()
                    }
                }
            } catch (e: Exception) {
                leftWingOverlayView = null
                logSwallowed("LightspeedOverlaySurfaceLifecycle", "syncLeftWingAttachment:add", e)
            }
        } else {
            val activeWing = existing!!
            if (isCruiseIdle && hadNotTouchable) {
                try {
                    wm.updateViewLayout(activeWing, leftWingWindowParams)
                } catch (_: Exception) {}
            }
            activeWing.setLockscreenPillOnlyMode(pillOnlyMode)
            if (activeWing.visibility != View.VISIBLE) {
                activeWing.visibility = View.VISIBLE
            }
            activeWing.postInvalidate()
        }
    } else {
        val existing = leftWingOverlayView ?: return
        if (existing.isCurrentlyTouched) {
            existing.visibility = View.GONE
            return
        }
        leftWingOverlayView = null
        existing.safeRemoveFromWindowManager(wm, "syncLeftWingAttachment:remove")
    }
}

internal fun LightspeedAccessibilityService.ensureCruiseOverlayAttached(): LightspeedCruiseOverlay? {
    val wm = windowManager ?: return overlayView
    var view = overlayView
    if (view == null) {
        view = LightspeedCruiseOverlay(this)
        overlayView = view
    }
    if ((windowParams.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) {
        windowParams.flags = windowParams.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
    }
    if (!view.isAddedToWindowManager()) {
        try {
            wm.addView(view, windowParams)
            view.visibility = View.VISIBLE
            view.updateMetricsDimensions()
            view.post {
                if (view.isAddedToWindowManager()) {
                    view.updateMetricsDimensions()
                    view.invalidate()
                }
            }
        } catch (e: Exception) {
            Log.w("LightspeedAccessibility", "Failed attaching LightspeedCruiseOverlay on demand", e)
        }
    }
    return view
}

internal fun LightspeedAccessibilityService.syncCruiseOverlayAttachment(
    shouldShow: Boolean,
    isCruiseIdle: Boolean,
    pillOnlyMode: Boolean
) {
    val wm = windowManager ?: return
    if (shouldShow || !isCruiseIdle) {
        val view = ensureCruiseOverlayAttached() ?: return
        view.setLockscreenPillOnlyMode(pillOnlyMode)
        if (view.visibility != View.VISIBLE) {
            view.visibility = View.VISIBLE
        }
        view.postInvalidate()
    } else {
        val existing = overlayView ?: return
        if (existing.isCurrentlyTouched) {
            existing.visibility = View.GONE
            return
        }
        existing.safeRemoveFromWindowManager(wm, "syncCruiseOverlayAttachment:remove")
    }
}
