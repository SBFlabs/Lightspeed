package com.sbf.lightspeed

import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.DeflectorActionResolver
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedPreferencesDefaults

private fun getDefaultMacroAction(gestureName: String, isLeft: Boolean): String {
    val prefix = if (isLeft) "pref_macro_action_LEFT_UNIFIED_" else "pref_macro_action_UNIFIED_"
    return LightspeedPreferencesDefaults.getDefaultActionForGestureKey(prefix + gestureName)
}

internal fun LightspeedCruiseOverlay.resolveMacroActionWithKey(
    zone: TouchZone,
    gesture: MacroGesture
): Pair<String, String> {
    val zoneName = if (zone == TouchZone.TOP_EDGE) "TOP" else "BOTTOM"
    val prefs = prefs()
    val isFlankUnified = prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_RIGHT_LINK_FLANK_ACTIONS, true)
    val gestMode = prefs.getString("pref_symmetry_gesture_mode", "independent") ?: "independent"
    val baseFromLeft = when (gestMode) {
        "left" -> true
        "right" -> false
        else -> isOpenedFromLeftFlank
    }
    val isFromLeft = if (DeflectorActionResolver.isDeflectorSwapActive()) !baseFromLeft else baseFromLeft

    val gestureKey = if (gesture == MacroGesture.NONE) "TAP_HOLD" else gesture.name

    val (resolvedKey, normalAction) = if (isFromLeft) {
        val isLeftUnified = prefs.getBoolean(LightspeedPreferences.KEY_SIDEBAR_LEFT_LINK_FLANK_ACTIONS, true)
        val leftGesture = when (gestureKey) {
            "SWIPE_LEFT" -> "SWIPE_RIGHT"
            "SWIPE_LEFT_UP" -> "SWIPE_RIGHT_UP"
            "SWIPE_LEFT_DOWN" -> "SWIPE_RIGHT_DOWN"
            "SWIPE_LEFT_BACK" -> "SWIPE_RIGHT_BACK"
            "SWIPE_UP_LEFT" -> "SWIPE_UP_RIGHT"
            "SWIPE_DOWN_LEFT" -> "SWIPE_DOWN_RIGHT"
            "SWIPE_LEFT_HOLD" -> "SWIPE_RIGHT_HOLD"
            "SWIPE_LEFT_UP_HOLD" -> "SWIPE_RIGHT_UP_HOLD"
            "SWIPE_LEFT_DOWN_HOLD" -> "SWIPE_RIGHT_DOWN_HOLD"
            "SWIPE_LEFT_BACK_HOLD" -> "SWIPE_RIGHT_BACK_HOLD"
            "SWIPE_UP_LEFT_HOLD" -> "SWIPE_UP_RIGHT_HOLD"
            "SWIPE_DOWN_LEFT_HOLD" -> "SWIPE_DOWN_RIGHT_HOLD"
            else -> gestureKey
        }
        val isLeftGestureUnified = LightspeedPreferences.isGestureUnified(context, isLeft = true, leftGesture)
        val leftZone = if (isLeftUnified && isLeftGestureUnified) "LEFT_UNIFIED" else "LEFT_$zoneName"
        val leftKey = "pref_macro_action_${leftZone}_$leftGesture"
        val explicitAction = prefs.getString(leftKey, null)
        if (!explicitAction.isNullOrEmpty() && explicitAction != "none") {
            leftKey to explicitAction
        } else {
            val isRightGestureUnified = LightspeedPreferences.isGestureUnified(context, isLeft = false, gestureKey)
            val rightZone = if (isFlankUnified && isRightGestureUnified) "UNIFIED" else zoneName
            val rightKey = "pref_macro_action_${rightZone}_$gestureKey"
            val rightAction = prefs.getString(rightKey, null)
            if (!rightAction.isNullOrEmpty() && rightAction != "none") {
                rightKey to rightAction
            } else {
                leftKey to getDefaultMacroAction(leftGesture, isLeft = true)
            }
        }
    } else {
        val isGestureUnified = LightspeedPreferences.isGestureUnified(context, isLeft = false, gestureKey)
        val dynamicZone = if (isFlankUnified && isGestureUnified) "UNIFIED" else zoneName
        val actionKey = "pref_macro_action_${dynamicZone}_$gestureKey"
        val explicit = prefs.getString(actionKey, null)
        val act = if (!explicit.isNullOrEmpty() && explicit != "none") {
            explicit
        } else {
            getDefaultMacroAction(gestureKey, isLeft = false)
        }
        actionKey to act
    }

    return resolvedKey to normalAction
}

internal fun LightspeedCruiseOverlay.executeMacroAction(zone: TouchZone, gesture: MacroGesture) {
    val (_, actionValue) = resolveMacroActionWithKey(zone, gesture)
    if (actionValue == "none" || actionValue.isBlank()) {
        uiHandler.postDelayed({ dismissOverlay() }, 40L)
        return
    }
    triggerDeflectorHaptic(isClick = true)
    ActionDispatcher.execute(service ?: context, actionValue)
    uiHandler.postDelayed({ dismissOverlay() }, 60L)
}
