package pro.edgevision.lab

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest
import kotlin.math.ceil

internal object ScrfdInputBufferExperiment {
    fun run(directory: File, timing: Boolean): String = buildString {
        val model = File(directory, "det_500m.onnx")
        val hash = MessageDigest.getInstance("SHA-256").digest(model.readBytes())
            .joinToString("") { "%02x".format(it) }
        val square = checkNotNull(BitmapFactory.decodeFile(File(directory, "parity.png").path))
        val portrait = Bitmap.createScaledBitmap(square, 319, 479, true)
        try {
            ScrfdDetector(model).use { staged ->
                ScrfdDetector(model, directInput = true).use { direct ->
                    appendLine("SCRFD model_sha256=$hash ort_version=${staged.runtimeVersion}")
                    for ((bitmap, centered) in listOf(square to false, portrait to false, portrait to true, square to false)) {
                        check(staged.prepareForParity(bitmap, centered).contentEquals(direct.prepareForParity(bitmap, centered))) {
                            "Input mismatch for ${bitmap.width}x${bitmap.height} centered=$centered"
                        }
                        val expected = staged.inferImage(bitmap, centered)
                        val actual = direct.inferImage(bitmap, centered)
                        check(expected.size == 9 && expected.keys == actual.keys &&
                            expected.all { (name, values) -> values.contentEquals(actual.getValue(name)) }) {
                            "Output mismatch for ${bitmap.width}x${bitmap.height} centered=$centered"
                        }
                    }
                    appendLine("PASS SCRFD staged/direct tensor and output parity")
                    if (timing) {
                        for (centered in listOf(false, true)) {
                            val first = LongArray(24)
                            val second = LongArray(24)
                            for (round in -8 until first.size) {
                                val stagedNs: Long
                                val directNs: Long
                                if (round % 2 == 0) {
                                    stagedNs = staged.measurePreparation(portrait, centered)
                                    directNs = direct.measurePreparation(portrait, centered)
                                } else {
                                    directNs = direct.measurePreparation(portrait, centered)
                                    stagedNs = staged.measurePreparation(portrait, centered)
                                }
                                if (round >= 0) {
                                    first[round] = stagedNs
                                    second[round] = directNs
                                }
                            }
                            first.sort()
                            second.sort()
                            val p50 = ceil(first.size * .50).toInt() - 1
                            val p95 = ceil(first.size * .95).toInt() - 1
                            appendLine("centered=$centered n=${first.size} p50_ns=${first[p50]}/${second[p50]} " +
                                "p95_ns=${first[p95]}/${second[p95]} staged/direct")
                        }
                    }
                }
            }
        } finally {
            if (portrait !== square) portrait.recycle()
            square.recycle()
        }
    }
}
