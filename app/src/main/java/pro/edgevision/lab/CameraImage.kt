package pro.edgevision.lab

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import java.nio.ByteBuffer
import androidx.camera.core.ImageProxy

// Owned by the analyzer. Bitmap.createBitmap copies the pixels before the next callback can reuse them.
internal class CameraImageConverter {
    private var colors = IntArray(0)

    fun copyUprightBitmap(image: ImageProxy): Bitmap {
        val planes = image.planes
        require(image.format == ImageFormat.YUV_420_888 && planes.size == 3)
        val crop = image.cropRect
        val size = crop.width() * crop.height()
        if (colors.size < size) colors = IntArray(size)
        return yuvBitmap(crop, planes.map { YuvPlane(it.buffer, it.rowStride, it.pixelStride) },
            image.imageInfo.rotationDegrees, colors)
    }
}

internal fun yuvBitmap(
    crop: Rect,
    planes: List<YuvPlane>,
    degrees: Int = 0,
    colors: IntArray = IntArray(crop.width() * crop.height()),
): Bitmap {
    val width = crop.width()
    val height = crop.height()
    require(width > 0 && height > 0 && colors.size >= width * height)
    val (y, u, v) = planes
    val quarterTurn = degrees == 90 || degrees == 270
    val step = when (degrees) {
        90 -> height
        180 -> -1
        270 -> -height
        else -> 1
    }
    for (row in 0 until height) {
        val py = row + crop.top
        var target = when (degrees) {
            90 -> height - 1 - row
            180 -> (height - row) * width - 1
            270 -> (width - 1) * height + row
            else -> row * width
        }
        var px = crop.left
        while (px < crop.right) {
            val blue = u[px / 2, py / 2] - 128
            val red = v[px / 2, py / 2] - 128
            val redOffset = 409 * red
            val greenOffset = -100 * blue - 208 * red
            val blueOffset = 516 * blue
            colors[target] = argb(y[px, py], redOffset, greenOffset, blueOffset)
            target += step
            // Chroma is shared by adjacent columns within the same even-aligned pair.
            if (px % 2 == 0 && px + 1 < crop.right) {
                colors[target] = argb(y[++px, py], redOffset, greenOffset, blueOffset)
                target += step
            }
            px++
        }
    }
    val bitmap = if (quarterTurn) Bitmap.createBitmap(colors, height, width, Bitmap.Config.ARGB_8888)
        else Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    return when (degrees) {
        0, 90, 180, 270 -> bitmap
        else -> rotateUprightBitmap(bitmap, degrees)
    }
}

private fun argb(y: Int, red: Int, green: Int, blue: Int): Int {
    val luma = (y - 16).coerceAtLeast(0) * 298
    fun channel(value: Int) = ((value + 128) shr 8).coerceIn(0, 255)
    return (255 shl 24) or (channel(luma + red) shl 16) or
        (channel(luma + green) shl 8) or channel(luma + blue)
}

internal fun rotateUprightBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
    if (degrees == 0) return bitmap
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}

internal class YuvPlane(buffer: ByteBuffer, private val rowStride: Int, private val pixelStride: Int) {
    private val bytes = buffer.duplicate()
    private val start = bytes.position()
    operator fun get(x: Int, y: Int) = bytes.get(start + y * rowStride + x * pixelStride).toInt() and 255
}
