package pro.edgevision.lab.ipc

import java.io.File
import kotlin.math.exp

class MiniFasModel(file: File, threads: Int = 2, interOpThreads: Int = 0) : AutoCloseable {
    private val model = OrtFaceModel(file, 80, 3, threads, interOpThreads)

    fun logits(bgr: ByteArray): FloatArray = model.run(prepare(bgr))

    override fun close() = model.close()

    companion object {
        fun prepare(bgr: ByteArray): FloatArray = channelFirst(bgr, 80) { it.toFloat() }

        fun classification(logits: FloatArray): Triple<Int, Float, Float> {
            require(logits.size == 3 && logits.all(Float::isFinite))
            val best = logits.indices.maxBy { logits[it] }
            val denominator = logits.sumOf { exp((it - logits[best]).toDouble()) }
            val liveProbability = exp((logits[1] - logits[best]).toDouble()) / denominator
            return Triple(best, liveProbability.toFloat(), (1.0 / denominator).toFloat())
        }
    }
}
