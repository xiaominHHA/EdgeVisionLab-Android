package pro.edgevision.lab.ipc

import java.io.File

class EdgeFaceModel(file: File, threads: Int = 2, interOpThreads: Int = 0) : AutoCloseable {
    private val model = OrtFaceModel(file, 112, 512, threads, interOpThreads)

    fun embedding(rgb: ByteArray): FloatArray = model.run(prepare(rgb))

    override fun close() = model.close()

    companion object {
        fun prepare(rgb: ByteArray): FloatArray = channelFirst(rgb, 112) { it / 127.5f - 1f }
    }
}
