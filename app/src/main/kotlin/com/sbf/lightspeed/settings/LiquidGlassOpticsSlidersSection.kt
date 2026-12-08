package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Global Backdrop Blur Mode Selector component for theme customization.
 * Persists the user's choice across all 12 Flight Control Deck styles.
 */
@Composable
internal fun BackdropBlurModeSelector(
    selectedMode: BackdropBlurMode,
    onModeSelected: (BackdropBlurMode) -> Unit
) {
    val context = LocalContext.current
    val wm = context.getSystemService(WindowManager::class.java)
    val isNativeAvailable = BackdropBlurModeManager.isNativeBlurSupported(wm)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = lsString(R.string.lg_blur_engine),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp
            )
            Text(
                text = if (isNativeAvailable) lsString(R.string.lg_hw_ready) else lsString(R.string.lg_hw_unavail),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (isNativeAvailable) LightspeedStyle.colors.accentOk else LightspeedStyle.colors.accentWarn
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BackdropBlurMode.values().forEach { mode ->
                val isSelected = mode == selectedMode
                val shape = RoundedCornerShape(10.dp)
                val isUnavailableNative = (mode == BackdropBlurMode.NATIVE && !isNativeAvailable)

                val containerColor = when {
                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    else -> LightspeedStyle.colors.textPrimary.copy(alpha = 0.05f)
                }
                val borderColor = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    else -> LightspeedStyle.colors.textPrimary.copy(alpha = 0.12f)
                }
                val textColor = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    isUnavailableNative -> LightspeedStyle.colors.textPrimary.copy(alpha = 0.45f)
                    else -> LightspeedStyle.colors.textPrimary.copy(alpha = 0.85f)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(shape)
                        .background(containerColor)
                        .border(BorderStroke(1.2.dp, borderColor), shape)
                        .clickable { onModeSelected(mode) }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                        color = textColor
                    )
                }
            }
        }

        // Distinct compact capability status indicator below pills
        if (!isNativeAvailable && selectedMode == BackdropBlurMode.NATIVE) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = LightspeedStyle.colors.accentDanger.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, LightspeedStyle.colors.accentDanger.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = lsString(R.string.lg_hw_disabled),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = LightspeedStyle.colors.accentDanger,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Informational caption explaining the current mode and availability
        val statusExplanation = when (selectedMode) {
            BackdropBlurMode.SCREENSHOT -> "Clipped screenshot-based backdrop blur active. Bypasses OEM firmware limits."
            BackdropBlurMode.NATIVE -> {
                if (isNativeAvailable) "Native OS SurfaceFlinger window blur active."
                else "Native OS blur is disabled by device firmware. Choose Screenshot or Automatic to obtain backdrop blur."
            }
            BackdropBlurMode.AUTOMATIC -> {
                if (isNativeAvailable) "Automatic: Genuine native window blur detected and active."
                else "Automatic: Native blur unavailable on this firmware. Screenshot workaround active."
            }
        }

        Text(
            text = statusExplanation,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            color = if (selectedMode == BackdropBlurMode.NATIVE && !isNativeAvailable) {
                LightspeedStyle.colors.accentDanger
            } else {
                LightspeedStyle.colors.textPrimary.copy(alpha = 0.65f)
            }
        )
    }
}

/**
 * Reusable Optical Slider Row with header label and readout value.
 */
@Composable
internal fun ThemeSliderRow(
    title: String,
    sliderKey: String,
    valueLabel: String,
    currentValueForDialog: String,
    defaultValueDisplay: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    precisionStep: Float? = null,
    onParseTypedValue: (String) -> Float? = { raw ->
        raw.filter { it.isDigit() || it == '.' || it == '-' }.toFloatOrNull()
    },
    onResetToDefault: () -> Unit,
    onValueChange: (Float) -> Unit
) {
    DeckSignatureSliderRow(
        title = title,
        sliderKey = sliderKey,
        value = value,
        valueDisplayText = valueLabel,
        currentValueForDialog = currentValueForDialog,
        defaultValueDisplay = defaultValueDisplay,
        valueRange = range,
        steps = steps,
        precisionStep = precisionStep,
        onValueChange = onValueChange,
        onParseTypedValue = onParseTypedValue,
        onResetToDefault = onResetToDefault
    )
}

/**
 * Optical Parameters Sliders Section for real-time glass tuning.
 */
@Composable
internal fun ThemeOpticalSlidersSection(
    opacity: Float,
    onOpacityChange: (Float) -> Unit,
    backdropOpacity: Float,
    onBackdropOpacityChange: (Float) -> Unit,
    blurRadius: Int,
    onBlurRadiusChange: (Int) -> Unit,
    cornerRadius: Float,
    onCornerRadiusChange: (Float) -> Unit,
    borderWidth: Float,
    onBorderWidthChange: (Float) -> Unit,
    glowStrength: Float,
    onGlowStrengthChange: (Float) -> Unit,
    highlightStrength: Float,
    onHighlightStrengthChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = lsString(R.string.lg_optical_params),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 1.sp
        )

        // Surface Opacity Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_surface_opacity),
            sliderKey = "lg_surface_opacity",
            valueLabel = "${(opacity * 100).roundToInt()}%",
            currentValueForDialog = "${(opacity * 100).roundToInt()}",
            defaultValueDisplay = "78",
            value = opacity,
            range = 0.0f..1.0f,
            precisionStep = 0.01f,
            onParseTypedValue = { raw ->
                raw.filter { it.isDigit() || it == '.' }.toFloatOrNull()?.let { if (it > 1f) it / 100f else it }
            },
            onResetToDefault = { onOpacityChange(0.78f) },
            onValueChange = onOpacityChange
        )

        // Backdrop Opacity Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_backdrop_opacity),
            sliderKey = "lg_backdrop_opacity",
            valueLabel = "${(backdropOpacity * 100).roundToInt()}%",
            currentValueForDialog = "${(backdropOpacity * 100).roundToInt()}",
            defaultValueDisplay = "45",
            value = backdropOpacity,
            range = 0.0f..1.0f,
            precisionStep = 0.01f,
            onParseTypedValue = { raw ->
                raw.filter { it.isDigit() || it == '.' }.toFloatOrNull()?.let { if (it > 1f) it / 100f else it }
            },
            onResetToDefault = { onBackdropOpacityChange(0.45f) },
            onValueChange = onBackdropOpacityChange
        )

        // Blur Radius Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_blur_radius),
            sliderKey = "lg_blur_radius",
            valueLabel = "${blurRadius}px",
            currentValueForDialog = "$blurRadius",
            defaultValueDisplay = "32",
            value = blurRadius.toFloat(),
            range = 0f..80f,
            steps = 79,
            precisionStep = 1f,
            onResetToDefault = { onBlurRadiusChange(32) },
            onValueChange = { onBlurRadiusChange(it.roundToInt()) }
        )

        // Corner Radius Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_corner_radius),
            sliderKey = "lg_corner_radius",
            valueLabel = "${cornerRadius.roundToInt()}dp",
            currentValueForDialog = "${cornerRadius.roundToInt()}",
            defaultValueDisplay = "24",
            value = cornerRadius,
            range = 0f..48f,
            steps = 47,
            precisionStep = 1f,
            onResetToDefault = { onCornerRadiusChange(24f) },
            onValueChange = onCornerRadiusChange
        )

        // Border Width Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_rim_stroke),
            sliderKey = "lg_rim_stroke",
            valueLabel = String.format(Locale.US, "%.1fdp", borderWidth),
            currentValueForDialog = String.format(Locale.US, "%.1f", borderWidth),
            defaultValueDisplay = "1.0",
            value = borderWidth,
            range = 0f..4f,
            steps = 39,
            precisionStep = 0.1f,
            onResetToDefault = { onBorderWidthChange(1.0f) },
            onValueChange = onBorderWidthChange
        )

        // Bloom / Glow Strength Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_bloom_halo),
            sliderKey = "lg_bloom_halo",
            valueLabel = "${(glowStrength * 100).roundToInt()}%",
            currentValueForDialog = "${(glowStrength * 100).roundToInt()}",
            defaultValueDisplay = "35",
            value = glowStrength,
            range = 0f..1f,
            precisionStep = 0.01f,
            onParseTypedValue = { raw ->
                raw.filter { it.isDigit() || it == '.' }.toFloatOrNull()?.let { if (it > 1f) it / 100f else it }
            },
            onResetToDefault = { onGlowStrengthChange(0.35f) },
            onValueChange = onGlowStrengthChange
        )

        // Specular Gleam / Highlight Slider
        ThemeSliderRow(
            title = lsString(R.string.lg_spec_gloss),
            sliderKey = "lg_spec_gloss",
            valueLabel = "${(highlightStrength * 100).roundToInt()}%",
            currentValueForDialog = "${(highlightStrength * 100).roundToInt()}",
            defaultValueDisplay = "25",
            value = highlightStrength,
            range = 0f..1f,
            precisionStep = 0.01f,
            onParseTypedValue = { raw ->
                raw.filter { it.isDigit() || it == '.' }.toFloatOrNull()?.let { if (it > 1f) it / 100f else it }
            },
            onResetToDefault = { onHighlightStrengthChange(0.25f) },
            onValueChange = onHighlightStrengthChange
        )
    }
}
