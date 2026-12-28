package com.sbf.lightspeed.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.BuildConfig
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.BackTapDiagnostics
import com.sbf.lightspeed.system.BackTapTraceRecorder
import com.sbf.lightspeed.system.LightspeedBackTapEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Hull Tap calibration (tap 5 times -> threshold auto-set) plus a debug-only
 * "last 20 attempts" diagnostics panel. Shown under the live impulse meter.
 *
 * @param onCalibrated invoked on the sensor thread with the new threshold once calibration finishes.
 */
@Composable
internal fun HullTapCalibrationPanel(onCalibrated: (Float) -> Unit) {
    var captured by remember { mutableIntStateOf(0) }
    var isCalibrating by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<Float?>(null) }

    DisposableEffect(Unit) {
        LightspeedBackTapEngine.onCalibrationUpdate = { count, result ->
            captured = count
            if (result != null) {
                isCalibrating = false
                lastResult = result
                onCalibrated(result)
            }
        }
        onDispose {
            LightspeedBackTapEngine.cancelCalibration()
            LightspeedBackTapEngine.onCalibrationUpdate = null
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            onClick = {
                if (isCalibrating) {
                    LightspeedBackTapEngine.cancelCalibration()
                    isCalibrating = false
                } else {
                    lastResult = null
                    isCalibrating = true
                    LightspeedBackTapEngine.startCalibration()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = when {
                    isCalibrating -> lsString(R.string.hw_btap_calibrating, captured, LightspeedBackTapEngine.CALIBRATION_TAPS)
                    else -> lsString(R.string.hw_btap_calibrate)
                },
                color = LightspeedStyle.colors.textPrimary
            )
        }
        lastResult?.let {
            Text(
                text = lsString(R.string.hw_btap_calibrated, String.format(Locale.US, "%.1f", it)),
                fontSize = 11.sp,
                color = LightspeedStyle.colors.textSecondary
            )
        }
        if (com.sbf.lightspeed.system.NightlyFeatures.isHullTapDiagnosticsEnabled) {
            BackTapTraceCapturePanel()
            BackTapDiagnosticsPanel()
        }
    }
}

private val TRACE_LABELS = listOf(
    "hand_double",
    "hand_triple",
    "table_double",
    "walking",
    "typing",
    "pocket"
)

/** [NIGHTLY] debug panel: records raw accel + gyro + touch traces as copyable CSV for offline tuning. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackTapTraceCapturePanel() {
    val clipboard = LocalClipboardManager.current
    var selectedLabel by remember { mutableStateOf(TRACE_LABELS.first()) }
    var isRecording by remember { mutableStateOf(BackTapTraceRecorder.isRecording) }
    var sampleCount by remember { mutableIntStateOf(BackTapTraceRecorder.sampleCount) }
    var elapsedMs by remember { mutableLongStateOf(BackTapTraceRecorder.currentElapsedMs()) }
    var copiedBanner by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (BackTapTraceRecorder.isRecording) {
                LightspeedBackTapEngine.stopTraceRecording()
            }
        }
    }

    LaunchedEffect(isRecording) {
        while (true) {
            isRecording = BackTapTraceRecorder.isRecording
            sampleCount = BackTapTraceRecorder.sampleCount
            elapsedMs = if (isRecording) BackTapTraceRecorder.currentElapsedMs() else BackTapTraceRecorder.lastDurationMs
            if (!isRecording) break
            delay(150)
        }
    }

    LaunchedEffect(copiedBanner) {
        if (copiedBanner) {
            delay(2000)
            copiedBanner = false
        }
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "[NIGHTLY] RAW TRACE CAPTURE",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (copiedBanner) "COPIED" else "COPY CSV",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (sampleCount > 0 && !isRecording) MaterialTheme.colorScheme.primary else LightspeedStyle.colors.textSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.clickable(enabled = sampleCount > 0 && !isRecording) {
                        clipboard.setText(AnnotatedString(BackTapTraceRecorder.exportCsv()))
                        copiedBanner = true
                    }
                )
                Text(
                    "CLEAR",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        LightspeedBackTapEngine.stopTraceRecording()
                        BackTapTraceRecorder.clear()
                        isRecording = false
                        sampleCount = 0
                        elapsedMs = 0L
                    }
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TRACE_LABELS.forEach { label ->
                val selected = label == selectedLabel
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                        .border(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !isRecording) { selectedLabel = label }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else LightspeedStyle.colors.textSecondary
                    )
                }
            }
        }

        OutlinedButton(
            onClick = {
                if (isRecording) {
                    LightspeedBackTapEngine.stopTraceRecording()
                    isRecording = false
                    sampleCount = BackTapTraceRecorder.sampleCount
                    elapsedMs = BackTapTraceRecorder.lastDurationMs
                } else {
                    copiedBanner = false
                    LightspeedBackTapEngine.startTraceRecording(selectedLabel)
                    isRecording = true
                    sampleCount = 0
                    elapsedMs = 0L
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = if (isRecording) {
                    String.format(Locale.US, "Stop (%.1fs • %d samples)", elapsedMs / 1000f, sampleCount)
                } else {
                    "Record Trace ($selectedLabel)"
                },
                color = if (isRecording) MaterialTheme.colorScheme.error else LightspeedStyle.colors.textPrimary
            )
        }

        if (sampleCount > 0 && !isRecording) {
            Text(
                text = String.format(
                    Locale.US,
                    "Ready: %s • %d samples (A:%d G:%d T:%d) • %.1fs",
                    BackTapTraceRecorder.lastLabel,
                    sampleCount,
                    BackTapTraceRecorder.accelCount,
                    BackTapTraceRecorder.gyroCount,
                    BackTapTraceRecorder.touchCount,
                    elapsedMs / 1000f
                ),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = LightspeedStyle.colors.textSecondary
            )
        }
    }
}

/** [NIGHTLY] debug panel: last 20 evaluated tap candidates with accept/reject reasons. */
@Composable
private fun BackTapDiagnosticsPanel() {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf(LightspeedBackTapEngine.diagnosticsText()) }
    LaunchedEffect(Unit) {
        var seen = -1
        while (true) {
            val v = BackTapDiagnostics.version
            if (v != seen) {
                seen = v
                text = LightspeedBackTapEngine.diagnosticsText()
            }
            delay(500)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "[NIGHTLY] LAST 20 TAP ATTEMPTS",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "COPY",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { clipboard.setText(AnnotatedString(text)) }
                )
                Text(
                    "CLEAR",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { BackTapDiagnostics.clear() }
                )
            }
        }
        Text(
            text = text,
            fontSize = 9.sp,
            lineHeight = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = LightspeedStyle.colors.textSecondary
        )
    }
}
