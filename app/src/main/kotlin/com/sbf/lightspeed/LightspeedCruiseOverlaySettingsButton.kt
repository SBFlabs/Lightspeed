package com.sbf.lightspeed

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import com.sbf.lightspeed.settings.CentralCommandActivity

internal fun LightspeedCruiseOverlay.settingsButtonCx(): Float = 0f

internal fun LightspeedCruiseOverlay.settingsButtonCy(): Float = 0f

internal fun LightspeedCruiseOverlay.isSettingsButtonHit(x: Float, y: Float): Boolean = false

internal fun LightspeedCruiseOverlay.drawSettingsButton(canvas: Canvas, paint: Paint) {
    // Top right settings area removed per user directive
}

internal fun LightspeedCruiseOverlay.openSettingsFromButton() {
    dismissOverlay()
    CentralCommandActivity.launch(context)
}
