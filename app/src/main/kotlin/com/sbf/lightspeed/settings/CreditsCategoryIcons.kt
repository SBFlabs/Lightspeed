package com.sbf.lightspeed.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom lightweight Kotlin vector icons for the categorized Credits & Acknowledgments dialog.
 * Crisp 24dp stroke geometry with zero bitmap assets or third-party dependencies.
 */
internal object CreditsCategoryIcons {
    val Search: ImageVector by lazy {
        ImageVector.Builder(
            name = "CreditsSearch",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(11f, 4f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = false, 11f, 18f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = false, 11f, 4f)
                moveTo(16.2f, 16.2f)
                lineTo(20.5f, 20.5f)
            }
        }.build()
    }

    val Shield: ImageVector by lazy {
        ImageVector.Builder(
            name = "CreditsShield",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16.2f, 16f, 19.6f, 12f, 21f)
                curveTo(8f, 19.6f, 5f, 16.2f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
                moveTo(9.2f, 12.2f)
                lineTo(11.1f, 14.1f)
                lineTo(15f, 10.1f)
            }
        }.build()
    }

    val AudioWaves: ImageVector by lazy {
        ImageVector.Builder(
            name = "CreditsAudioWaves",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 10f)
                verticalLineTo(14f)
                moveTo(8f, 7f)
                verticalLineTo(17f)
                moveTo(12f, 4f)
                verticalLineTo(20f)
                moveTo(16f, 7f)
                verticalLineTo(17f)
                moveTo(20f, 10f)
                verticalLineTo(14f)
            }
        }.build()
    }

    val Toolbox: ImageVector by lazy {
        ImageVector.Builder(
            name = "CreditsToolbox",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.5f, 7f)
                verticalLineTo(5.5f)
                curveTo(8.5f, 4.7f, 9.2f, 4f, 10f, 4f)
                horizontalLineTo(14f)
                curveTo(14.8f, 4f, 15.5f, 4.7f, 15.5f, 5.5f)
                verticalLineTo(7f)
                moveTo(4f, 9f)
                curveTo(4f, 7.9f, 4.9f, 7f, 6f, 7f)
                horizontalLineTo(18f)
                curveTo(19.1f, 7f, 20f, 7.9f, 20f, 9f)
                verticalLineTo(18f)
                curveTo(20f, 19.1f, 19.1f, 20f, 18f, 20f)
                horizontalLineTo(6f)
                curveTo(4.9f, 20f, 4f, 19.1f, 4f, 18f)
                close()
                moveTo(4f, 12.5f)
                horizontalLineTo(20f)
                moveTo(10.5f, 12.5f)
                verticalLineTo(14.5f)
                horizontalLineTo(13.5f)
                verticalLineTo(12.5f)
            }
        }.build()
    }

    val Terminal: ImageVector by lazy {
        ImageVector.Builder(
            name = "CreditsTerminal",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 6f)
                curveTo(4f, 4.9f, 4.9f, 4f, 6f, 4f)
                horizontalLineTo(18f)
                curveTo(19.1f, 4f, 20f, 4.9f, 20f, 6f)
                verticalLineTo(18f)
                curveTo(20f, 19.1f, 19.1f, 20f, 18f, 20f)
                horizontalLineTo(6f)
                curveTo(4.9f, 20f, 4f, 19.1f, 4f, 18f)
                close()
                moveTo(8f, 10f)
                lineTo(11f, 12.5f)
                lineTo(8f, 15f)
                moveTo(12.5f, 15f)
                horizontalLineTo(16.5f)
            }
        }.build()
    }
}
