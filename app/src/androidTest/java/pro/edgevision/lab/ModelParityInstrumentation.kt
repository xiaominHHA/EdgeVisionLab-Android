package pro.edgevision.lab

import android.app.Activity
import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import pro.edgevision.lab.inference.*
import pro.edgevision.lab.ipc.*
import pro.edgevision.lab.vision.FaceDetectionResult
import pro.edgevision.lab.vision.FacePoint
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs

class ModelParityInstrumentation : Instrumentation() {
    private var arguments: Bundle? = null
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        this.arguments = arguments
        start()
    }

    override fun onStart() {
        val report = Bundle()
        try {
            if (arguments?.getString("backpressureStudy") == "true") {
                report.putString("stream", backpressureStudy())
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("liveComparison") == "true") {
                report.putString("stream", runLiveComparison(localOnly = arguments?.getString("localOnly") == "true"))
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("camera") == "true") {
                CameraImageParityTest.verify()
                val timing = if (arguments?.getString("timing") == "true") CameraImageParityTest.benchmark() else ""
                report.putString("stream", "\nPASS YUV crop, stride and pixel parity\n$timing")
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("quality") == "true") {
                report.putString("stream", AndroidQualityChecks(targetContext).run())
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("binderRecovery") == "true") {
                report.putString("stream", BinderRecoveryCheck(targetContext).run(
                    requireModels = arguments?.getString("requireModels") == "true"))
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("binderInFlight") == "true") {
                report.putString("stream", BinderInFlightCheck(targetContext).run())
                finish(Activity.RESULT_OK, report)
                return
            }
            if (arguments?.getString("edgeFaceComparison") == "true") {
                val rounds = arguments?.getString("rounds")?.toInt() ?: 40
                val session = arguments?.getString("edgeFaceSession")
                val directory = if (session == null) File(targetContext.filesDir, "edgeface-ab") else {
                    require(session.matches(Regex("edgeface-ab-[a-f0-9]{32}")))
                    File(targetContext.cacheDir, session)
                }
                report.putString("stream", "\n" + EdgeFaceComparison.run(directory, rounds))
                finish(Activity.RESULT_OK, report)
                return
            }
            val dir = File(targetContext.filesDir, "models")
            if (arguments?.getString("scrfdBuffer") == "true") {
                val reportText = ScrfdInputBufferExperiment.run(dir, arguments?.getString("timing") == "true")
                report.putString("stream", "\n$reportText")
                finish(Activity.RESULT_OK, report)
                return
            }
            val bitmap = checkNotNull(BitmapFactory.decodeFile(File(dir, "parity.png").path))
            val outputs = try {
                val input = ScrfdDetector.preprocess(bitmap).values
                compare(input, File(dir, "input.f32"), 1e-7f, 0f)
                ScrfdDetector(File(dir, "det_500m.onnx")).use { detector ->
                    val initial = detector.inferImage(bitmap)
                    val other = android.graphics.Bitmap.createBitmap(123, 257, android.graphics.Bitmap.Config.ARGB_8888)
                    try { detector.inferImage(other) } finally { other.recycle() }
                    val repeated = detector.inferImage(bitmap)
                    check(initial.keys == repeated.keys && initial.all { (key, values) ->
                        values.contentEquals(repeated.getValue(key))
                    }) { "SCRFD reusable buffers retained stale data after changing image dimensions" }
                    repeated
                }
            } finally { bitmap.recycle() }
            var maxError = 0f
            for ((name, values) in outputs) {
                maxError = maxOf(maxError, compare(values, File(dir, "scrfd-$name.f32"), 1e-4f, 1e-4f))
            }
            check(outputs.size == 9)
            val faceReport = if (arguments?.getString("all") == "true") verifyFaceModels(dir) else ""
            val imageReport = if (arguments?.getString("images") == "true") verifyUpstreamImages(dir) else ""
            report.putString("stream", "\nSCRFD Android/Python parity passed for input and 9 outputs. Max absolute output error: $maxError\n$faceReport$imageReport")
            finish(Activity.RESULT_OK, report)
        } catch (error: Throwable) {
            report.putString("stream", error.stackTraceToString())
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private fun verifyFaceModels(dir: File): String {
        fun image(name: String) = checkNotNull(BitmapFactory.decodeFile(File(dir, name).path))
        val padPng = image("pad.png")
        val edgePng = image("edgeface.png")
        val pad = try { padPng.packedPixels(bgr = true) } finally { padPng.recycle() }
        val rgb = try { edgePng.packedPixels(bgr = false) } finally { edgePng.recycle() }
        compare(MiniFasModel.prepare(pad), File(dir, "pad-input.f32"), 0f, 0f)
        compare(EdgeFaceModel.prepare(rgb), File(dir, "edgeface-input.f32"), 1e-7f, 0f)
        val geometry = image("geometry.png")
        val landmarks = listOf(
            FacePoint(58.2946f, 66.6963f), FacePoint(93.5318f, 66.5014f),
            FacePoint(76.0252f, 86.7366f), FacePoint(61.5493f, 107.3655f), FacePoint(90.7299f, 107.2041f),
        )
        try {
            val face = FaceDetectionResult(50f, 55f, 105f, 115f, 1f, landmarks)
            compare(MiniFasModel.prepare(padCrop(geometry, face)), File(dir, "pad-input.f32"), 2f, 0f)
            compare(EdgeFaceModel.prepare(alignedFace(geometry, landmarks)), File(dir, "edgeface-input.f32"), 0.016f, 0f)
        } finally { geometry.recycle() }
        val logits = MiniFasModel(File(dir, "MiniFASNetV2.onnx")).use { it.logits(pad) }
        val embedding = EdgeFaceModel(File(dir, "edgeface_xxs.onnx")).use { it.embedding(rgb) }
        val padError = compare(logits, File(dir, "pad-output.f32"), 1e-4f, 1e-4f)
        val edgeError = compare(embedding, File(dir, "edgeface-output.f32"), 1e-4f, 1e-4f)
        val request = FaceInferenceRequest(1, SystemClock.elapsedRealtimeNanos(), Process.myPid(), pad, rgb)
        val local = AndroidFaceEngine(dir).use { engine ->
            LocalInferenceBackend(Process.myPid(), SystemClock::elapsedRealtimeNanos, engine, engine::ready).execute(request)
        }
        check(local.status == InferenceStatus.READY && local.workerPid == Process.myPid())
        check(local.padClass == MiniFasModel.classification(logits).first)
        check((local.embedding != null) == (local.padClass == 1))
        val remote = runRemote(request)
        check(remote.status == InferenceStatus.READY && remote.workerPid != null && remote.workerPid != Process.myPid())
        check(remote.padClass == local.padClass && remote.liveScore == local.liveScore)
        check(remote.padPredictedScore == local.padPredictedScore && requireNotNull(remote.padPredictedScore) >= requireNotNull(remote.liveScore))
        check((remote.embedding != null) == (remote.padClass == 1))
        val store = FaceIdentityStore(targetContext)
        val testName = "__parity_${SystemClock.elapsedRealtimeNanos()}"
        try {
            store.enroll(testName, embedding)
            check(FaceIdentityStore(targetContext).identify(embedding) == testName)
            check(!runCatching { store.enroll(testName, embedding) }.isSuccess)
            check(store.identify(FloatArray(512) { -embedding[it] }) == null)
        } finally { store.delete(testName) }
        check(testName !in FaceIdentityStore(targetContext).names())
        return "PAD error=$padError, EdgeFace error=$edgeError, local PID=${local.workerPid}, remote PID=${remote.workerPid}; geometry, liveness gate and identity passed.\n"
    }


    private fun verifyUpstreamImages(dir: File): String = buildString {
        ScrfdDetector(File(dir, "det_500m.onnx")).use { detector ->
            AndroidFaceEngine(dir).use { engine ->
                for ((name, expected) in listOf("image_T1.png" to 1, "image_F1.png" to 0, "image_F2.png" to 2)) {
                    val bitmap = checkNotNull(BitmapFactory.decodeFile(File(dir, name).path))
                    try {
                        val face = detector.detect(bitmap).first()
                        val pad = padCrop(bitmap, face)
                        val rgb = alignedFace(bitmap, face.landmarks)
                        val prediction = engine.run(pad, rgb)
                        if (expected == 1) {
                            val request = FaceInferenceRequest(2, SystemClock.elapsedRealtimeNanos(), Process.myPid(), pad, rgb)
                            val remote = runRemote(request)
                            check(remote.status == InferenceStatus.READY && remote.padClass == 1)
                            check(requireNotNull(remote.embedding).contentEquals(requireNotNull(prediction.embedding)))
                            appendLine("Live fixture also passed the Binder and EdgeFace path, worker PID=${remote.workerPid}")
                        }
                        check(prediction.padClass == expected) { "$name: got ${prediction.padClass}, expected $expected" }
                        check((prediction.embedding != null) == (expected == 1))
                        appendLine("$name: SCRFD face and landmarks, PAD class ${prediction.padClass}, recognition ran=${prediction.embedding != null}")
                    } finally { bitmap.recycle() }
                }
            }
        }
    }


    private fun runRemote(request: FaceInferenceRequest): FaceInferenceResult =
        RemoteInferenceBackend(targetContext).use { backend ->
            backend.connect()
            runBlocking {
                withTimeout(5_000) { backend.stats.first { it.connected } }
                backend.infer(request)
            }
        }


    private fun compare(values: FloatArray, file: File, absolute: Float, relative: Float): Float {
        check(file.length() == 4L * values.size)
        var maximum = 0f
        DataInputStream(file.inputStream().buffered()).use { stream ->
            for (index in values.indices) {
                val expected = stream.readFloat()
                val delta = abs(expected - values[index])
                check(delta <= absolute + relative * abs(expected)) {
                    "${file.name}[$index] expected $expected, got ${values[index]}"
                }
                maximum = maxOf(delta, maximum)
            }
        }
        return maximum
    }
}
