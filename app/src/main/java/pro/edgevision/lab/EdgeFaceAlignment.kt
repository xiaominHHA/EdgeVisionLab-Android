package pro.edgevision.lab

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import pro.edgevision.lab.vision.FacePoint

private val targetLandmarks = listOf(
    FacePoint(38.2946f, 51.6963f), FacePoint(73.5318f, 51.5014f),
    FacePoint(56.0252f, 71.7366f), FacePoint(41.5493f, 92.3655f), FacePoint(70.7299f, 92.2041f),
)

internal fun alignedFace(image: Bitmap, points: List<FacePoint>): ByteArray {
    require(points.size == 5 && points.all { it.x.isFinite() && it.y.isFinite() })
    val sourceX = points.map { it.x }.average()
    val sourceY = points.map { it.y }.average()
    val targetX = targetLandmarks.map { it.x }.average()
    val targetY = targetLandmarks.map { it.y }.average()
    var norm = 0.0
    var dot = 0.0
    var cross = 0.0
    for ((source, target) in points.zip(targetLandmarks)) {
        val x = source.x - sourceX
        val y = source.y - sourceY
        val u = target.x - targetX
        val v = target.y - targetY
        norm += x * x + y * y
        dot += x * u + y * v
        cross += x * v - y * u
    }
    require(norm > 1e-6)
    val a = dot / norm
    val b = cross / norm
    val tx = targetX - a * sourceX + b * sourceY
    val ty = targetY - b * sourceX - a * sourceY
    // OpenCV integer coordinates refer to pixel centers; Android Canvas centers are at +0.5.
    val transform = Matrix().apply {
        setValues(floatArrayOf(
            a.toFloat(), -b.toFloat(), (tx + (1 - a + b) / 2).toFloat(),
            b.toFloat(), a.toFloat(), (ty + (1 - a - b) / 2).toFloat(),
            0f, 0f, 1f,
        ))
    }
    val destination = createBitmap(112, 112, Bitmap.Config.ARGB_8888)
    return try {
        Canvas(destination).drawBitmap(image, transform, Paint(Paint.FILTER_BITMAP_FLAG))
        destination.packedPixels(bgr = false)
    } finally {
        destination.recycle()
    }
}
