package pro.edgevision.lab

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.os.Trace
import android.os.SystemClock
import androidx.core.graphics.scale
import pro.edgevision.lab.benchmark.ScrfdTimings
import pro.edgevision.lab.vision.*
import pro.edgevision.lab.inference.DEFAULT_ORT_THREADS
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

internal class ScrfdDetector(
    model: File,
    threads: Int = DEFAULT_ORT_THREADS,
    interOpThreads: Int = 0,
    directInput: Boolean = false,
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    val runtimeVersion: String get() = environment.version
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        if (interOpThreads > 0) options.setInterOpNumThreads(interOpThreads)
        environment.createSession(model.absolutePath, options)
    }
    private val inputName: String
    private val layout: ScrfdLayout
    private val pixels = IntArray(SCRFD_SIZE * SCRFD_SIZE)
    private val normalized = if (directInput) null else FloatArray(INPUT_VALUES)
    private val tensorData = ByteBuffer.allocateDirect(INPUT_VALUES * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val inputTensor: OnnxTensor

    init {
        try {
            val input = session.inputInfo.entries.single()
            val shape = (input.value.info as TensorInfo).also { require(it.type == OnnxJavaType.FLOAT) }.shape
            require(shape.size == 4 && shape[0] == 1L && shape[1] == 3L &&
                shape.drop(2).all { it == -1L || it == SCRFD_SIZE.toLong() })
            inputName = input.key
            layout = ScrfdLayout(session.outputInfo.mapValues {
                (it.value.info as TensorInfo).also { info -> require(info.type == OnnxJavaType.FLOAT) }.shape
            })
            inputTensor = OnnxTensor.createTensor(environment, tensorData,
                longArrayOf(1, 3, SCRFD_SIZE.toLong(), SCRFD_SIZE.toLong()))
        } catch (failure: Throwable) {
            session.close()
            throw failure
        }
    }

    data class Detection(val faces: List<FaceDetectionResult>, val timings: ScrfdTimings)

    private data class Transform(val scaleX: Float, val scaleY: Float, val offsetX: Float = 0f, val offsetY: Float = 0f)

    fun detect(bitmap: Bitmap): List<FaceDetectionResult> = detectTimed(bitmap).faces

    fun detectTimed(bitmap: Bitmap): Detection {
        val start = SystemClock.elapsedRealtimeNanos()
        val transform = traced("scrfd_preprocess") { prepareInput(bitmap) }
        val prepared = SystemClock.elapsedRealtimeNanos()
        val result = traced("scrfd_ort") { runTensor() }
        val inferred = SystemClock.elapsedRealtimeNanos()
        val outputs = result.use { traced("scrfd_output_copy") { copyOutputs(it) } }
        val copied = SystemClock.elapsedRealtimeNanos()
        var faces = traced("scrfd_decode") {
            layout.decode(outputs, transform.scaleX, transform.scaleY, transform.offsetX, transform.offsetY)
        }
        var postFinished = SystemClock.elapsedRealtimeNanos()

        var preprocessNs = prepared - start
        var ortNs = inferred - prepared
        var outputCopyNs = copied - inferred
        var postprocessNs = postFinished - copied

        // Close-up fallback: when a large face fills the frame (>512px in 640x640 space),
        // SCRFD stride-32 anchors lose border context. Retry once with centered 25% margin.
        if (faces.isEmpty()) {
            val fbStart = SystemClock.elapsedRealtimeNanos()
            val fbTransform = traced("scrfd_closeup_preprocess") { prepareInput(bitmap, centered = true) }
            val fbPrepared = SystemClock.elapsedRealtimeNanos()
            val fbResult = traced("scrfd_closeup_ort") { runTensor() }
            val fbInferred = SystemClock.elapsedRealtimeNanos()
            val fbOutputs = fbResult.use { traced("scrfd_closeup_copy") { copyOutputs(it) } }
            val fbCopied = SystemClock.elapsedRealtimeNanos()
            faces = traced("scrfd_closeup_decode") {
                layout.decode(fbOutputs, fbTransform.scaleX, fbTransform.scaleY, fbTransform.offsetX, fbTransform.offsetY)
            }
            postFinished = SystemClock.elapsedRealtimeNanos()
            preprocessNs += fbPrepared - fbStart
            ortNs += fbInferred - fbPrepared
            outputCopyNs += fbCopied - fbInferred
            postprocessNs += postFinished - fbCopied
        }

        return Detection(faces, ScrfdTimings(preprocessNs, ortNs, outputCopyNs, postprocessNs))
    }

    // Exercises the exact zero-margin camera input and output path in model-parity instrumentation.
    internal fun inferImage(bitmap: Bitmap, centered: Boolean = false): Map<String, FloatArray> {
        prepareInput(bitmap, centered)
        return runTensor().use(::copyOutputs)
    }

    internal fun prepareForParity(bitmap: Bitmap, centered: Boolean): FloatArray {
        prepareInput(bitmap, centered)
        return FloatArray(INPUT_VALUES).also { tensorData.duplicate().get(it) }
    }

    internal fun measurePreparation(bitmap: Bitmap, centered: Boolean): Long {
        val start = SystemClock.elapsedRealtimeNanos()
        prepareInput(bitmap, centered)
        return SystemClock.elapsedRealtimeNanos() - start
    }

    private fun prepareInput(bitmap: Bitmap, centered: Boolean = false): Transform {
        val data = normalized
        return if (data == null) {
            preprocessInto(bitmap, pixels, centered,
                put = { index, value -> tensorData.put(index, value) },
                fill = { from, end -> for (index in from until end) tensorData.put(index, PADDING) })
        } else {
            preprocessInto(bitmap, pixels, centered, put = { index, value -> data[index] = value },
                fill = { from, until -> data.fill(PADDING, from, until) }).also { loadTensor(data) }
        }
    }

    private fun runTensor(): OrtSession.Result = session.run(mapOf(inputName to inputTensor))

    private fun loadTensor(values: FloatArray) {
        tensorData.clear()
        tensorData.put(values)
        tensorData.rewind()
    }

    private fun copyOutputs(result: OrtSession.Result): Map<String, FloatArray> =
        result.associate { entry ->
            val buffer = (entry.value as OnnxTensor).floatBuffer
            entry.key to FloatArray(buffer.remaining()).also { buffer.get(it) }
        }

    override fun close() {
        try { inputTensor.close() } finally { session.close() }
    }

    data class Input(val values: FloatArray, val scale: Float)

    companion object {
        private const val CLOSEUP_MARGIN_FRACTION = 0.25f
        private const val INPUT_VALUES = SCRFD_SIZE * SCRFD_SIZE * 3
        private const val PADDING = -127.5f / 128f

        fun preprocess(bitmap: Bitmap): Input {
            val pixels = IntArray(SCRFD_SIZE * SCRFD_SIZE)
            val data = FloatArray(INPUT_VALUES)
            val transform = preprocessInto(bitmap, pixels, false,
                put = { index, value -> data[index] = value },
                fill = { from, until -> data.fill(PADDING, from, until) })
            return Input(data, transform.scaleY)
        }

        private inline fun preprocessInto(
            bitmap: Bitmap,
            pixels: IntArray,
            centered: Boolean,
            put: (Int, Float) -> Unit,
            fill: (Int, Int) -> Unit,
        ): Transform {
            val usable = if (centered) (SCRFD_SIZE / (1.0 + 2.0 * CLOSEUP_MARGIN_FRACTION)).toInt() else SCRFD_SIZE
            val scale = min(usable.toDouble() / bitmap.width, usable.toDouble() / bitmap.height)
            val width = (bitmap.width * scale).toInt().coerceIn(1, usable)
            val height = (bitmap.height * scale).toInt().coerceIn(1, usable)
            val offsetX = if (centered) (SCRFD_SIZE - width) / 2 else 0
            val offsetY = if (centered) (SCRFD_SIZE - height) / 2 else 0
            val resized = bitmap.scale(width, height, filter = true)
            try {
                resized.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                if (resized !== bitmap) resized.recycle()
            }
            val plane = SCRFD_SIZE * SCRFD_SIZE
            if (centered) {
                fill(0, INPUT_VALUES)
            } else if (width != SCRFD_SIZE || height != SCRFD_SIZE) {
                for (channel in 0..2) {
                    val offset = channel * plane
                    if (width != SCRFD_SIZE) {
                        for (y in 0 until height) {
                            val row = offset + y * SCRFD_SIZE
                            fill(row + width, row + SCRFD_SIZE)
                        }
                    }
                    fill(offset + height * SCRFD_SIZE, offset + plane)
                }
            }
            for (y in 0 until height) for (x in 0 until width) {
                val color = pixels[y * width + x]
                val index = (y + offsetY) * SCRFD_SIZE + x + offsetX
                put(index, ((color shr 16 and 255) - 127.5f) / 128f)
                put(plane + index, ((color shr 8 and 255) - 127.5f) / 128f)
                put(plane * 2 + index, ((color and 255) - 127.5f) / 128f)
            }
            return Transform(
                scaleX = width.toFloat() / bitmap.width,
                scaleY = height.toFloat() / bitmap.height,
                offsetX = offsetX.toFloat(),
                offsetY = offsetY.toFloat(),
            )
        }
    }
}

internal inline fun <T> traced(section: String, action: () -> T): T {
    Trace.beginSection(section)
    try { return action() } finally { Trace.endSection() }
}
