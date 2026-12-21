package pro.edgevision.lab

import android.graphics.Bitmap
import androidx.core.graphics.scale
import pro.edgevision.lab.vision.FaceDetectionResult
import kotlin.math.min

/**
 * Extracts the 2.7x MiniFASNetV2 context window using MiniVision's boundary-shift rule
 * (`CropImage.get_new_box`), shifting the expanded crop inside image bounds instead of
 * asymmetrically truncating when a face is near the frame edge.
 */
internal fun padCrop(image: Bitmap, face: FaceDetectionResult): ByteArray {
    val width = (face.right - face.left).toInt()
    val height = (face.bottom - face.top).toInt()
    require(width > 0 && height > 0)
    val maxX = image.width - 1.0
    val maxY = image.height - 1.0
    val factor = min(2.7, min(maxX / width, maxY / height))
    val centerX = face.left.toInt() + width / 2.0
    val centerY = face.top.toInt() + height / 2.0
    val newWidth = width * factor
    val newHeight = height * factor
    var leftF = centerX - newWidth / 2.0
    var topF = centerY - newHeight / 2.0
    var rightF = centerX + newWidth / 2.0
    var bottomF = centerY + newHeight / 2.0
    if (leftF < 0.0) {
        rightF -= leftF
        leftF = 0.0
    }
    if (topF < 0.0) {
        bottomF -= topF
        topF = 0.0
    }
    if (rightF > maxX) {
        leftF -= (rightF - maxX)
        rightF = maxX
    }
    if (bottomF > maxY) {
        topF -= (bottomF - maxY)
        bottomF = maxY
    }
    val left = leftF.toInt().coerceIn(0, image.width - 1)
    val top = topF.toInt().coerceIn(0, image.height - 1)
    val right = rightF.toInt().coerceIn(left, image.width - 1)
    val bottom = bottomF.toInt().coerceIn(top, image.height - 1)
    val region = Bitmap.createBitmap(image, left, top, right - left + 1, bottom - top + 1)
    val resized = region.scale(80, 80, filter = true)
    return try { resized.packedPixels(bgr = true) } finally {
        if (resized !== region) resized.recycle()
        if (region !== image) region.recycle()
    }
}

internal fun Bitmap.packedPixels(bgr: Boolean): ByteArray {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    val bytes = ByteArray(pixels.size * 3)
    for ((index, color) in pixels.withIndex()) {
        val start = index * 3
        val red = (color shr 16).toByte()
        val blue = color.toByte()
        bytes[start] = if (bgr) blue else red
        bytes[start + 1] = (color shr 8).toByte()
        bytes[start + 2] = if (bgr) red else blue
    }
    return bytes
}
