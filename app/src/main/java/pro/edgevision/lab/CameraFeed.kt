package pro.edgevision.lab

import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.os.PowerManager
import pro.edgevision.lab.vision.AdaptiveCadence
import android.os.SystemClock
import android.os.Process
import android.os.Trace
import androidx.camera.core.CameraSelector
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.runBlocking
import pro.edgevision.lab.benchmark.FrameSample
import pro.edgevision.lab.benchmark.FrameDiagnostics
import pro.edgevision.lab.benchmark.IdentityStatus
import pro.edgevision.lab.benchmark.RejectReason
import pro.edgevision.lab.inference.*
import pro.edgevision.lab.ipc.AndroidFaceEngine
import pro.edgevision.lab.vision.FaceDetectionResult
import pro.edgevision.lab.vision.FaceRoute
import pro.edgevision.lab.vision.FrameScheduler
import pro.edgevision.lab.vision.NamedThreadFactory
import pro.edgevision.lab.vision.PreviewCoordinates
import pro.edgevision.lab.vision.PrimaryFaceTracker
import pro.edgevision.lab.vision.faceRoute
import pro.edgevision.lab.vision.shouldReportCameraCount
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private class DetectionOverlay(
    val width: Int,
    val height: Int,
    val faces: List<FaceDetectionResult>,
    val primary: Int?,
    val sample: FrameSample,
) {
    var drawn = false
}

@Composable
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CameraFeed(model: AppViewModel, modifier: Modifier = Modifier, attempt: Int = 0) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    var overlay by remember(view) { mutableStateOf<DetectionOverlay?>(null) }
    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        val result = overlay
        if (result != null) CameraOverlay(result, Modifier.fillMaxSize())
    }
    DisposableEffect(view, owner, attempt) {
        val main = ContextCompat.getMainExecutor(context)
        val analyzer = Executors.newSingleThreadExecutor(NamedThreadFactory("camera-analyzer"))
        val imageConverter = CameraImageConverter()
        val modelFile = File(context.filesDir, "models/det_500m.onnx")
        var detector: ScrfdDetector? = null
        val failed = AtomicBoolean(false)
        val diagnostics = CameraDiagnostics()
        val focus = PrimaryFaceTracker()
        val quality = pro.edgevision.lab.inference.CaptureQuality()
        val cameraSession = model.startConfirmationCamera()
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.setConfirmationCameraStarted(cameraSession, true)
                Lifecycle.Event.ON_STOP -> model.setConfirmationCameraStarted(cameraSession, false)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(lifecycleObserver)
        var previousFilePresent: Boolean? = null
        var conversionFailed = false
        val profile = model.runtimeProfile
        val faceEngine = AndroidFaceEngine(modelFile.parentFile!!, profile.ortIntraOpThreads, profile.ortInterOpThreads)
        val localBackend = LocalInferenceBackend(Process.myPid(), SystemClock::elapsedRealtimeNanos, faceEngine, faceEngine::ready)
        val benchState = model.state.value.benchmark
        val cadence = if (model.state.value.system.adaptive) AdaptiveCadence() else null
        val power = context.getSystemService(PowerManager::class.java)
        var deferred = 0L
        var thermal: Int? = null
        var sampled = 0L
        val recording = CameraBenchmarkCapture(
            context = context,
            models = requireNotNull(modelFile.parentFile),
            profile = profile,
            publish = model.benchmarkPublisher(),
            resources = { model.state.value.system.resources },
            cameraBackpressure = model.cameraBackpressure + if (cadence != null) "-adaptive" else "",
            explicitScenario = if (benchState.recording) benchState.scenario else null,
            unlimitedSamples = benchState.recording,
            onClosed = { model.dispatch(LabEvent.RefreshBenchmarkRuns) },
        )
        val scheduler = FrameScheduler(capacity = profile.semaphorePermits, onDrained = {
            try { recording.close() } finally {
                try { detector?.close() } finally { faceEngine.close() }
            }
        })
        val disposed = AtomicBoolean(false)
        val future = ProcessCameraProvider.getInstance(context)
        val realTimeCameraClock = AtomicBoolean(false)
        val analysis = ImageAnalysis.Builder().apply {
            if (model.cameraBackpressure == "fifo-2") {
                setBackpressureStrategy(ImageAnalysis.STRATEGY_BLOCK_PRODUCER)
                setImageQueueDepth(2)
            } else {
                setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            }
        }
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        var provider: ProcessCameraProvider? = null
        overlay = null
        model.updateCamera(CameraStatus.Starting)
        model.showDetectionStatus(InferenceStatus.MODEL_UNAVAILABLE)
        diagnostics.log("camera_start")
        analysis.setAnalyzer(analyzer) { image ->
            val accepted = SystemClock.elapsedRealtimeNanos()
            val captured = image.imageInfo.timestamp.takeIf { realTimeCameraClock.get() && it in 1..accepted }
            val count = diagnostics.callbacks.incrementAndGet()
            val session = model.frameSession(cameraSession)
            val mode = session.mode
            val run = recording.callback(mode)
            try {
                val present = modelFile.isFile
                if (!disposed.get() && previousFilePresent != present) {
                    previousFilePresent = present
                    diagnostics.log("scrfd_file", "present=$present")
                    if (!present) main.execute {
                        if (!disposed.get()) {
                            overlay = null
                            model.showDetectionStatus(InferenceStatus.MODEL_UNAVAILABLE)
                        }
                    }
                }
                if (!disposed.get() && !failed.get() && present) {
                    if (cadence != null) {
                        if (Build.VERSION.SDK_INT >= 29 && accepted - sampled >= 500_000_000L) {
                            thermal = power?.currentThermalStatus
                            sampled = accepted
                        }
                        val resources = model.state.value.system.resources
                        val cpu = resources.main?.cpuPercent?.takeIf {
                            resources.sampledMode == mode && accepted - (resources.sampledAtNs ?: 0L) in 0..3_000_000_000L
                        }?.plus(if (mode == BackendMode.Remote) resources.worker?.cpuPercent ?: 0.0 else 0.0)
                        if (!cadence.due(accepted, cpu, thermal)) {
                            deferred++
                            run.skipped.incrementAndGet()
                            return@setAnalyzer
                        }
                    }
                    traced("camera_callback") {
                        var copyNs = 0L
                        var copiedAt = accepted
                        val submitted = scheduler.submit({
                            val copyStart = SystemClock.elapsedRealtimeNanos()
                            traced("frame_copy") { imageConverter.copyUprightBitmap(image) }.also {
                                copiedAt = SystemClock.elapsedRealtimeNanos()
                                copyNs = copiedAt - copyStart
                                conversionFailed = false
                            }
                        }, discard = { it.recycle() }) { requestId, bitmap ->
                            val started = SystemClock.elapsedRealtimeNanos()
                            var sampleRecorded = false
                            try {
                                if (!failed.get() && !disposed.get()) {
                                    val engine = detector ?: run {
                                        diagnostics.log("scrfd_load", "status=START")
                                        val loadStart = SystemClock.elapsedRealtimeNanos()
                                        ScrfdDetector(modelFile, profile.ortIntraOpThreads, profile.ortInterOpThreads).also {
                                            detector = it
                                            diagnostics.log("scrfd_load", "status=READY ort_version=${it.runtimeVersion} duration_ns=${SystemClock.elapsedRealtimeNanos() - loadStart}")
                                        }
                                    }
                                    val detection = traced("scrfd_inference") { engine.detectTimed(bitmap) }
                                    val faces = detection.faces
                                    val detectedAt = SystemClock.elapsedRealtimeNanos()
                                    val route = faceRoute(faces.size)
                                    diagnostics.route(route)
                                    val successful = diagnostics.succeeded.incrementAndGet()
                                    if (shouldReportCameraCount(successful)) {
                                        diagnostics.log("scrfd_result", "request_id=$requestId status=READY route=$route duration_ns=${detectedAt - started}")
                                    }
                                    val face = if (route == FaceRoute.SINGLE_FACE) faces.single() else null
                                    var issue: pro.edgevision.lab.inference.CaptureIssue? = null
                                    var dispatched = false
                                    val analysis = if (face == null) null else try {
                                        val pad = traced("pad_crop") { padCrop(bitmap, face) }
                                        val rgb = traced("edgeface_align") { alignedFace(bitmap, face.landmarks) }
                                        issue = traced("capture_quality") { quality.inspect(rgb) }
                                        val sent = SystemClock.elapsedRealtimeNanos()
                                        val request = FaceInferenceRequest(requestId, sent, Process.myPid(), pad, rgb)
                                        dispatched = true
                                        traced("face_backend") { runBlocking { model.analyzeFace(request, localBackend, mode) } }
                                    } catch (error: Exception) {
                                        val reason = if (dispatched) InferenceFailure.MODEL_RUN else InferenceFailure.CROP
                                        diagnostics.log("face_dispatch", "status=FAILED request_id=$requestId mode=$mode " +
                                            "reason=$reason error_type=${error.javaClass.simpleName} duration_ns=${SystemClock.elapsedRealtimeNanos() - detectedAt}")
                                        FaceInferenceResult(requestId, InferenceStatus.FAILED, Process.myPid(), sentAtNs = detectedAt, failureReason = reason)
                                    }
                                    val received = SystemClock.elapsedRealtimeNanos()
                                    val decision = model.evaluateFace(session, accepted, face, analysis, issue)
                                    val identity = decision.identity
                                    val finished = SystemClock.elapsedRealtimeNanos()
                                    val ipc = analysis?.takeIf { mode == BackendMode.Remote && it.receivedAtNs != null }
                                        ?.let { received - it.sentAtNs }
                                    cadence?.completed(finished - accepted)
                                    val sample = FrameSample(
                                        requestId, accepted, started, finished, ipc, detectedAt - started,
                                        analysis?.padLatencyNs, analysis?.recognitionLatencyNs,
                                        analysis?.status?.name ?: route.name,
                                        FrameDiagnostics(
                                            faceDetected = faces.isNotEmpty(),
                                            padScore = analysis?.liveScore,
                                            padLabel = analysis?.padClass,
                                            padPredictedScore = analysis?.padPredictedScore,
                                            identityStatus = identity.status,
                                            identitySimilarity = identity.similarity,
                                            rejectReason = when {
                                                decision.stale -> RejectReason.STALE_SESSION
                                                route == FaceRoute.NO_FACE -> RejectReason.NO_FACE
                                                route == FaceRoute.MULTIPLE_FACES -> RejectReason.MULTIPLE_FACES
                                                analysis?.status == InferenceStatus.TIMEOUT -> RejectReason.BACKEND_TIMEOUT
                                                analysis?.status != InferenceStatus.READY -> RejectReason.BACKEND_FAILED
                                                decision.pad == PadState.REJECTED -> RejectReason.PAD_REJECTED
                                                decision.pad != PadState.CONFIRMED -> RejectReason.PAD_PENDING
                                                else -> identity.status.rejectReason()
                                            },
                                        ),
                                        scrfdTimings = detection.timings,
                                        cameraCopyNs = copyNs,
                                        workerQueueNs = started - copiedAt,
                                        cameraCallbackAgeNs = captured?.let { accepted - it },
                                    )
                                    sampleRecorded = true
                                    run.record(sample, analysis == null || analysis.status == InferenceStatus.READY)
                                    val primary = focus.select(faces, bitmap.width, bitmap.height, accepted)
                                    val result = DetectionOverlay(bitmap.width, bitmap.height, faces, primary, sample)
                                    main.execute {
                                        if (!disposed.get()) {
                                            overlay = result
                                            model.showDetections(faces, sample, analysis, decision, session)
                                        }
                                    }
                                }
                            } catch (error: Throwable) {
                                if (error !is Exception && error !is LinkageError) throw error
                                diagnostics.detectorFailures.incrementAndGet()
                                val event = if (detector == null) "scrfd_load" else "camera_worker"
                                diagnostics.log(event, "status=FAILED request_id=$requestId error_type=${error.javaClass.simpleName} duration_ns=${SystemClock.elapsedRealtimeNanos() - accepted}")
                                if (detector == null || error is LinkageError) failed.set(true)
                                model.interruptConfirmation(cameraSession)
                                if (!sampleRecorded) {
                                    val finished = SystemClock.elapsedRealtimeNanos()
                                    sampleRecorded = true
                                    run.record(FrameSample(requestId, accepted, started, finished, outcome = "WORKER_FAILED",
                                        diagnostics = FrameDiagnostics(rejectReason = RejectReason.DETECTOR_FAILED),
                                        cameraCopyNs = copyNs, workerQueueNs = started - copiedAt,
                                        cameraCallbackAgeNs = captured?.let { accepted - it }), false)
                                }
                                main.execute {
                                    if (!disposed.get()) {
                                        overlay = null
                                        model.showDetectionStatus(InferenceStatus.FAILED)
                                    }
                                }
                            } finally {
                                if (!sampleRecorded) run.cancelled()
                                bitmap.recycle()
                            }
                        }
                        if (submitted != null) {
                            cadence?.admitted(accepted)
                            diagnostics.submitted.incrementAndGet()
                            run.submitted.incrementAndGet()
                        } else {
                            run.dropped.incrementAndGet()
                        }
                    }
                } else {
                    run.skipped.incrementAndGet()
                }
            } catch (error: Exception) {
                run.conversionFailed.incrementAndGet()
                model.interruptConfirmation(cameraSession)
                val failures = diagnostics.conversionFailures.incrementAndGet()
                if (shouldReportCameraCount(failures)) {
                    diagnostics.log("frame_conversion", "status=FAILED error_type=${error.javaClass.simpleName} duration_ns=${SystemClock.elapsedRealtimeNanos() - accepted}")
                }
                if (!conversionFailed) {
                    conversionFailed = true
                    main.execute {
                        if (!disposed.get()) {
                            overlay = null
                            model.showDetectionStatus(InferenceStatus.FAILED)
                        }
                    }
                }
            } finally {
                image.close()
                if (!disposed.get()) {
                    val stats = scheduler.snapshot()
                    if (shouldReportCameraCount(count)) diagnostics.summary(stats.dropped)
                    model.recordFrame(stats, cadence?.intervalNs ?: 0L, deferred)
                }
            }
        }
        future.addListener({
            view.doOnLayout {
                if (!disposed.get()) {
                    try {
                        val active = future.get()
                        provider = active
                        val viewport = checkNotNull(view.viewPort)
                        analysis.targetRotation = viewport.rotation
                        preview.targetRotation = viewport.rotation
                        val group = UseCaseGroup.Builder().setViewPort(viewport)
                            .addUseCase(preview).addUseCase(analysis).build()
                        val camera = active.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, group)
                        // Missing clock metadata leaves sensor-relative timing unavailable.
                        realTimeCameraClock.set(runCatching {
                            Camera2CameraInfo.from(camera.cameraInfo)
                                .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
                                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
                        }.getOrDefault(false))
                        diagnostics.log("camera_bound", "status=READY")
                        model.updateCamera(CameraStatus.Preview)
                    } catch (error: Exception) {
                        diagnostics.log("camera_bound", "status=FAILED error_type=${error.javaClass.simpleName}")
                        model.updateCamera(CameraStatus.Failed)
                    }
                }
            }
        }, main)
        onDispose {
            disposed.set(true)
            owner.lifecycle.removeObserver(lifecycleObserver)
            model.stopConfirmationCamera(cameraSession)
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            analyzer.execute {
                diagnostics.summary(scheduler.snapshot().dropped)
                scheduler.close()
            }
            analyzer.shutdown()
        }
    }
}

@Composable
private fun CameraOverlay(result: DetectionOverlay, modifier: Modifier) {
    val text = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE } }
    Canvas(modifier) {
        traced("ui_render") {
            if (!result.drawn) {
                result.drawn = true
                if (Build.VERSION.SDK_INT >= 29 && Trace.isEnabled()) {
                    val now = SystemClock.elapsedRealtimeNanos()
                    Trace.setCounter("overlay_request_id", result.sample.requestId)
                    Trace.setCounter("overlay_callback_to_draw_ns", now - result.sample.acceptedAtNs)
                    Trace.setCounter("overlay_finish_to_draw_ns", now - result.sample.finishedAtNs)
                    result.sample.cameraCallbackAgeNs?.let {
                        Trace.setCounter("overlay_capture_to_draw_ns", now - result.sample.acceptedAtNs + it)
                    }
                }
            }
            val projection = PreviewCoordinates(result.width, result.height, size.width, size.height, mirrored = true)
            val scale = projection.scale
            text.textSize = 14 * density
            for ((index, face) in result.faces.withIndex()) {
                val focused = index == result.primary
                val color = if (focused) Color(0xFF98DDC8) else Color(0xFFFFC677)
                val topLeft = Offset(projection.x(face.right), projection.y(face.top))
                drawRect(color, topLeft, Size((face.right - face.left) * scale, (face.bottom - face.top) * scale), style = Stroke(if (focused) 3 * density else density))
                for (point in face.landmarks) drawCircle(color, 3 * density, Offset(projection.x(point.x), projection.y(point.y)))
                drawContext.canvas.nativeCanvas.drawText(
                    String.format(Locale.ROOT, "%.0f%%", face.confidence * 100), topLeft.x,
                    (topLeft.y - 4 * density).coerceAtLeast(text.textSize), text,
                )
            }
        }
    }
}

private fun IdentityStatus.rejectReason(): RejectReason? = when (this) {
    IdentityStatus.NO_TEMPLATES -> RejectReason.NO_TEMPLATES
    IdentityStatus.BELOW_THRESHOLD -> RejectReason.BELOW_THRESHOLD
    IdentityStatus.INVALID_EMBEDDING -> RejectReason.INVALID_EMBEDDING
    IdentityStatus.STORE_ERROR -> RejectReason.STORE_ERROR
    IdentityStatus.CONFIRMING, IdentityStatus.MATCHED, IdentityStatus.NOT_EVALUATED -> null
}
