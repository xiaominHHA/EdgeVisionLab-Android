package pro.edgevision.lab.ipc

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.FloatBuffer

internal class OrtFaceModel(
    file: File,
    private val size: Int,
    private val outputSize: Int,
    threads: Int,
    interOpThreads: Int,
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use {
        it.setIntraOpNumThreads(threads)
        if (interOpThreads > 0) it.setInterOpNumThreads(interOpThreads)
        environment.createSession(file.absolutePath, it)
    }
    private val name: String

    init {
        try {
            val input = session.inputInfo.entries.single()
            val inputInfo = input.value.info as TensorInfo
            val output = session.outputInfo.values.single().info as TensorInfo
            val shape = inputInfo.shape
            require(inputInfo.type == OnnxJavaType.FLOAT && output.type == OnnxJavaType.FLOAT)
            require(shape.size == 4 && shape[0] in listOf(-1L, 1L) &&
                shape.drop(1) == listOf(3L, size.toLong(), size.toLong()))
            require(output.shape.size == 2 && output.shape[0] in listOf(-1L, 1L) && output.shape[1] == outputSize.toLong())
            name = input.key
        } catch (failure: Exception) {
            session.close()
            throw failure
        }
    }

    fun run(input: FloatArray): FloatArray {
        require(input.size == 3 * size * size)
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
            session.run(mapOf(name to tensor)).use { result ->
                val buffer = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(outputSize).also {
                    check(buffer.remaining() == it.size)
                    buffer.get(it)
                    check(it.all(Float::isFinite))
                }
            }
        }
    }

    override fun close() = session.close()
}

internal fun channelFirst(bytes: ByteArray, size: Int, normalize: (Int) -> Float): FloatArray {
    val plane = size * size
    require(bytes.size == plane * 3)
    return FloatArray(bytes.size) { index ->
        normalize(bytes[index % plane * 3 + index / plane].toInt() and 255)
    }
}
