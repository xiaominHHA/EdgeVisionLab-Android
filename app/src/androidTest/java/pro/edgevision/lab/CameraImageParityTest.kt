package pro.edgevision.lab

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.random.Random

internal object CameraImageParityTest {
    fun verify() {
        val random = Random(27)
        fun plane(rowStride: Int, pixelStride: Int) =
            YuvPlane(ByteBuffer.wrap(random.nextBytes(300)).apply { position(7) }, rowStride, pixelStride)
        val scratch = IntArray(64) { -1 }
        for (pixelStride in listOf(1, 2)) {
            val planes = listOf(plane(12, 1), plane(11, pixelStride), plane(13, pixelStride))
            for (crop in listOf(Rect(0, 0, 8, 6), Rect(1, 1, 8, 6), Rect(3, 2, 4, 3), Rect(2, 3, 5, 4))) {
                for (degrees in listOf(0, 90, 180, 270)) {
                    val expected = rotateUprightBitmap(referenceBitmap(crop, planes), degrees)
                    val actual = yuvBitmap(crop, planes, degrees, scratch)
                    scratch.fill(-1)
                    try {
                        check(expected.width == actual.width && expected.height == actual.height)
                        check(expected.pixels().contentEquals(actual.pixels())) {
                            "YUV pixel mismatch: crop=$crop degrees=$degrees stride=$pixelStride"
                        }
                    } finally {
                        expected.recycle()
                        actual.recycle()
                    }
                }
            }
        }
    }

    fun benchmark(): String = buildString {
        val random = Random(27)
        for ((width, height) in listOf(640 to 480, 1920 to 1080)) {
            val crop = Rect(0, 0, width, height)
            fun plane(rows: Int, stride: Int, pixelStride: Int) =
                YuvPlane(ByteBuffer.allocateDirect(rows * stride).apply {
                    put(random.nextBytes(capacity()))
                    rewind()
                }, stride, pixelStride)
            val planes = listOf(plane(height, width, 1), plane(height / 2, width, 2),
                plane(height / 2, width, 2))
            val scratch = IntArray(width * height)
            for (degrees in listOf(0, 90)) {
                val baseline = LongArray(30)
                val optimized = LongArray(30)
                fun measure(convert: () -> Bitmap): Long {
                    val start = SystemClock.elapsedRealtimeNanos()
                    val bitmap = convert()
                    val elapsed = SystemClock.elapsedRealtimeNanos() - start
                    bitmap.recycle()
                    return elapsed
                }
                for (round in -16 until baseline.size) {
                    fun old() = measure { rotateUprightBitmap(referenceBitmap(crop, planes), degrees) }
                    fun new() = measure { yuvBitmap(crop, planes, degrees, scratch) }
                    val (before, after) = if (round % 2 == 0) old() to new() else {
                        val after = new()
                        old() to after
                    }
                    if (round >= 0) {
                        baseline[round] = before
                        optimized[round] = after
                    }
                }
                baseline.sort()
                optimized.sort()
                val p50 = ceil(baseline.size * .50).toInt() - 1
                val p95 = ceil(baseline.size * .95).toInt() - 1
                appendLine("camera ${width}x$height rot=$degrees n=${baseline.size} " +
                    "p50_ns=${baseline[p50]}/${optimized[p50]} p95_ns=${baseline[p95]}/${optimized[p95]}")
            }
        }
    }

    private fun Bitmap.pixels() = IntArray(width * height).also {
        getPixels(it, 0, width, 0, 0, width, height)
    }

    private fun referenceBitmap(crop: Rect, planes: List<YuvPlane>): Bitmap {
        val (y, u, v) = planes
        val width = crop.width()
        val height = crop.height()
        val colors = IntArray(width * height)
        for (row in 0 until height) for (column in 0 until width) {
            val px = column + crop.left
            val py = row + crop.top
            val luma = (y[px, py] - 16).coerceAtLeast(0) * 298
            val blue = u[px / 2, py / 2] - 128
            val red = v[px / 2, py / 2] - 128
            fun channel(value: Int) = ((value + 128) shr 8).coerceIn(0, 255)
            colors[row * width + column] = (255 shl 24) or
                (channel(luma + 409 * red) shl 16) or
                (channel(luma - 100 * blue - 208 * red) shl 8) or
                channel(luma + 516 * blue)
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    }
}
