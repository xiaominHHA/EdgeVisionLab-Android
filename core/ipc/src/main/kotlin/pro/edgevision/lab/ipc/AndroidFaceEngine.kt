package pro.edgevision.lab.ipc

import android.os.Trace
import android.os.SystemClock
import ai.onnxruntime.OrtEnvironment
import android.os.Process
import android.util.Log
import pro.edgevision.lab.inference.DEFAULT_ORT_THREADS
import pro.edgevision.lab.inference.InferenceFailure
import pro.edgevision.lab.inference.ModelSessionFailure
import pro.edgevision.lab.inference.FaceEngine
import pro.edgevision.lab.inference.FacePrediction
import java.io.File

class AndroidFaceEngine(
    private val directory: File,
    private val threads: Int = DEFAULT_ORT_THREADS,
    private val interOpThreads: Int = 0,
) : FaceEngine, AutoCloseable {
    private var pad: MiniFasModel? = null
    private var recognition: EdgeFaceModel? = null
    private var closed = false

    private val padFile = File(directory, "MiniFASNetV2.onnx")
    private val edgeFile = File(directory, "edgeface_xxs.onnx")
    fun ready(): Boolean = padFile.isFile && edgeFile.isFile

    internal fun availability(): String = "pad_file_present=${padFile.isFile} edgeface_file_present=${edgeFile.isFile}"

    @Synchronized
    override fun run(padBgr: ByteArray, alignedRgb: ByteArray): FacePrediction {
        check(!closed && ready())
        val padModel = pad ?: loadSession("pad", InferenceFailure.PAD_SESSION) { MiniFasModel(padFile, threads, interOpThreads) }.also { pad = it }
        val padStarted = SystemClock.elapsedRealtimeNanos()
        val (padClass, score, predictedScore) = trace("minifas_ort") { MiniFasModel.classification(padModel.logits(padBgr)) }
        val padFinished = SystemClock.elapsedRealtimeNanos()
        val embedding = if (padClass == 1) trace("edgeface_ort") {
            val model = recognition ?: loadSession("edgeface", InferenceFailure.EDGEFACE_SESSION) { EdgeFaceModel(edgeFile, threads, interOpThreads) }
                .also { recognition = it }
            model.embedding(alignedRgb)
        } else null
        return FacePrediction(
            score, embedding, padClass, padFinished - padStarted,
            if (embedding != null) SystemClock.elapsedRealtimeNanos() - padFinished else null,
            padPredictedScore = predictedScore,
        )
    }

    private inline fun <T> loadSession(model: String, reason: InferenceFailure, open: () -> T): T {
        val start = SystemClock.elapsedRealtimeNanos()
        Log.i("EdgeVisionDiag", "event=ort_session pid=${Process.myPid()} model=$model status=START intra_op=$threads inter_op=$interOpThreads")
        return try {
            open().also {
                Log.i("EdgeVisionDiag", "event=ort_session pid=${Process.myPid()} model=$model status=READY " +
                    "ort_version=${OrtEnvironment.getEnvironment().version} duration_ns=${SystemClock.elapsedRealtimeNanos() - start}")
            }
        } catch (error: Throwable) {
            if (error !is Exception && error !is LinkageError) throw error
            Log.w("EdgeVisionDiag", "event=ort_session pid=${Process.myPid()} model=$model status=FAILED " +
                "reason=$reason error_type=${error.javaClass.simpleName} duration_ns=${SystemClock.elapsedRealtimeNanos() - start}")
            throw ModelSessionFailure(reason, error)
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        try { pad?.close() } finally { recognition?.close() }
    }

    private inline fun <T> trace(name: String, block: () -> T): T {
        Trace.beginSection(name)
        try { return block() } finally { Trace.endSection() }
    }
}
