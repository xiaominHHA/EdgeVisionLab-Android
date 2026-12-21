package pro.edgevision.lab.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object ConsoleIcons {
    private val strokeBrush = SolidColor(Color.White)

    val LiveViewfinder: ImageVector by lazy {
        icon("LiveViewfinder") {
            // Corner brackets
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 8.5f); verticalLineTo(5.5f); quadTo(4f, 4f, 5.5f, 4f); horizontalLineTo(8.5f)
                moveTo(15.5f, 4f); horizontalLineTo(18.5f); quadTo(20f, 4f, 20f, 5.5f); verticalLineTo(8.5f)
                moveTo(20f, 15.5f); verticalLineTo(18.5f); quadTo(20f, 20f, 18.5f, 20f); horizontalLineTo(15.5f)
                moveTo(8.5f, 20f); horizontalLineTo(5.5f); quadTo(4f, 20f, 4f, 18.5f); verticalLineTo(15.5f)
            }
            // Center reticle
            path(stroke = strokeBrush, strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 8.5f); verticalLineTo(15.5f)
                moveTo(8.5f, 12f); horizontalLineTo(15.5f)
            }
        }
    }

    val PeopleRegistry: ImageVector by lazy {
        icon("PeopleRegistry") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                // Head circle (approximated cleanly with arcs)
                moveTo(12f, 5.5f)
                arcTo(3.2f, 3.2f, 0f, true, true, 11.99f, 5.5f)
                // Shoulders
                moveTo(5.5f, 19.2f)
                quadTo(6.2f, 15f, 12f, 15f)
                quadTo(17.8f, 15f, 18.5f, 19.2f)
            }
        }
    }

    val SystemTelemetry: ImageVector by lazy {
        icon("SystemTelemetry") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                // Processor core square
                moveTo(7.5f, 7.5f); horizontalLineTo(16.5f); verticalLineTo(16.5f); horizontalLineTo(7.5f); close()
                // Pins
                moveTo(10f, 4f); verticalLineTo(7.5f)
                moveTo(14f, 4f); verticalLineTo(7.5f)
                moveTo(10f, 16.5f); verticalLineTo(20f)
                moveTo(14f, 16.5f); verticalLineTo(20f)
                moveTo(4f, 10f); horizontalLineTo(7.5f)
                moveTo(4f, 14f); horizontalLineTo(7.5f)
                moveTo(16.5f, 10f); horizontalLineTo(20f)
                moveTo(16.5f, 14f); horizontalLineTo(20f)
            }
        }
    }

    val BenchmarkGauge: ImageVector by lazy {
        icon("BenchmarkGauge") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                // Axes
                moveTo(4.5f, 19.5f); horizontalLineTo(19.5f)
                // Telemetry bars
                moveTo(7.5f, 19.5f); verticalLineTo(13f)
                moveTo(12f, 19.5f); verticalLineTo(8f)
                moveTo(16.5f, 19.5f); verticalLineTo(5.5f)
            }
        }
    }

    val CameraLens: ImageVector by lazy {
        icon("CameraLens") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 8.5f); quadTo(4f, 7f, 5.5f, 7f); horizontalLineTo(8f); lineTo(9.5f, 5f); horizontalLineTo(14.5f); lineTo(16f, 7f); horizontalLineTo(18.5f); quadTo(20f, 7f, 20f, 8.5f)
                verticalLineTo(17.5f); quadTo(20f, 19f, 18.5f, 19f); horizontalLineTo(5.5f); quadTo(4f, 19f, 4f, 17.5f); close()
                moveTo(12f, 10f); arcTo(3f, 3f, 0f, true, true, 11.99f, 10f)
            }
        }
    }

    val LinkPlug: ImageVector by lazy {
        icon("LinkPlug") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(10f, 14f); lineTo(14f, 10f)
                moveTo(8.5f, 10.5f); lineTo(6.5f, 12.5f); arcTo(3.5f, 3.5f, 0f, false, false, 11.5f, 17.5f); lineTo(13.5f, 15.5f)
                moveTo(15.5f, 13.5f); lineTo(17.5f, 11.5f); arcTo(3.5f, 3.5f, 0f, false, false, 12.5f, 6.5f); lineTo(10.5f, 8.5f)
            }
        }
    }

    val RefreshRetry: ImageVector by lazy {
        icon("RefreshRetry") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 17f, 7.1f)
                moveTo(19f, 4.5f); verticalLineTo(8.5f); horizontalLineTo(15f)
            }
        }
    }

    val TrashDelete: ImageVector by lazy {
        icon("TrashDelete") {
            path(stroke = strokeBrush, strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5.5f, 7f); horizontalLineTo(18.5f)
                moveTo(9.5f, 7f); verticalLineTo(5.2f); horizontalLineTo(14.5f); verticalLineTo(7f)
                moveTo(7.5f, 7f); lineTo(8.3f, 19f); horizontalLineTo(15.7f); lineTo(16.5f, 7f)
                moveTo(10.5f, 10.5f); verticalLineTo(15.5f)
                moveTo(13.5f, 10.5f); verticalLineTo(15.5f)
            }
        }
    }

    val WarningTriangle: ImageVector by lazy {
        icon("WarningTriangle") {
            path(stroke = strokeBrush, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 4.5f); lineTo(20f, 18.5f); horizontalLineTo(4f); close()
                moveTo(12f, 10f); verticalLineTo(13.5f)
                moveTo(12f, 16.2f); verticalLineTo(16.4f)
            }
        }
    }

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 20.dp,
            defaultHeight = 20.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
}
