package pro.edgevision.lab

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.ViewModelProvider
import org.json.JSONArray
import org.json.JSONObject
import pro.edgevision.lab.ipc.AndroidFaceEngine
import pro.edgevision.lab.vision.AdaptiveCadence
import pro.edgevision.lab.vision.NamedThreadFactory
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val WINDOW_NS = 3_000_000_000L
private fun clock() = SystemClock.elapsedRealtimeNanos()
private enum class Admission { FIFO, FIXED, ADAPTIVE }

/** Test APK only. No image, embedding, match, name or template is exported. */
private class Window(
    val mode: Admission,
    val detector: ScrfdDetector,
    val engine: AndroidFaceEngine,
    val power: PowerManager,
) {
    private val converter = CameraImageConverter()
    private val permit = if (mode == Admission.FIFO) null else Semaphore(1)
    private val cadence = if (mode == Admission.ADAPTIVE) AdaptiveCadence() else null
    private val worker = Executors.newSingleThreadExecutor(NamedThreadFactory("study-worker"))
    private val heldBytes = AtomicLong()
    private val failure = AtomicReference<Throwable?>()
    private val frames = JSONArray()
    private val resources = JSONArray()
    private var callbacks = 0
    private var busy = 0
    private var skipped = 0
    private var resolution = ""
    private var source = ""
    @Volatile private var cpu: Double? = null
    @Volatile private var thermal: Int? = null
    private var cpuMark = Process.getElapsedCpuTime()
    val start = clock()
    private var lastSample = start

    fun observeResources() {
        val now = clock()
        val used = Process.getElapsedCpuTime()
        if (now - lastSample >= 200_000_000L) {
            cpu = (used - cpuMark) * 100_000_000.0 / (now - lastSample)
            cpuMark = used
            lastSample = now
        }
        thermal = if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus else null
        resources.put(JSONObject().put("at", now - start).put("pssKiB", Debug.getPss())
            .put("cpu", cpu ?: JSONObject.NULL).put("thermal", thermal ?: JSONObject.NULL))
    }

    // Serialized by the CameraX analyzer executor. ImageProxy is always closed by the caller.
    fun offer(image: ImageProxy) {
        val arrived = clock()
        if (arrived - start >= WINDOW_NS || failure.get() != null) return
        callbacks++
        if (cadence?.due(arrived, cpu, thermal) == false) {
            skipped++
            return
        }
        if (permit?.tryAcquire() == false) {
            busy++
            return
        }
        try {
            // Abort the entire trial on excess memory. Never silently throttle the FIFO group.
            val original = converter.copyUprightBitmap(image)
            source = "${original.width}x${original.height}"
            val scale = minOf(1f, 320f / maxOf(original.width, original.height))
            val bitmap = if (scale == 1f) original else try {
                Bitmap.createScaledBitmap(original, (original.width * scale).toInt(),
                    (original.height * scale).toInt(), true)
            } finally {
                original.recycle()
            }
            if (heldBytes.get() + bitmap.allocationByteCount > 96L * 1024 * 1024) {
                bitmap.recycle()
                error("Memory stop")
            }
            val bytes = bitmap.allocationByteCount.toLong()
            heldBytes.addAndGet(bytes)
            resolution = "${bitmap.width}x${bitmap.height}"
            val queued = clock()
            worker.execute {
                try {
                    if (failure.get() != null) return@execute
                    val began = clock()
                    val faces = detector.detect(bitmap)
                    val face = faces.singleOrNull()
                    val result = face?.let { engine.run(padCrop(bitmap, it), alignedFace(bitmap, it.landmarks)) }
                    val finished = clock()
                    cadence?.completed(finished - arrived)
                    frames.put(JSONArray().put(arrived - start).put(queued - start)
                        .put(began - start).put(finished - start).put(faces.size).put(result?.embedding != null))
                } catch (error: Throwable) {
                    failure.compareAndSet(null, error)
                } finally {
                    bitmap.recycle()
                    heldBytes.addAndGet(-bytes)
                    permit?.release()
                }
            }
            cadence?.admitted(arrived)
        } catch (error: Throwable) {
            failure.compareAndSet(null, error)
        }
    }

    fun drain(): JSONObject {
        worker.shutdown()
        check(worker.awaitTermination(45, TimeUnit.SECONDS)) { "Drain timeout" }
        failure.get()?.let { throw it }
        check(heldBytes.get() == 0L && frames.length() > 0 && callbacks == frames.length() + busy + skipped)
        check(permit == null || permit.availablePermits() == 1)
        return JSONObject().put("mode", mode.name).put("callbacks", callbacks).put("busy", busy)
            .put("skipped", skipped).put("source", source).put("resolution", resolution).put("frames", frames).put("resources", resources)
    }
}

@Suppress("DEPRECATION")
internal fun Instrumentation.backpressureStudy(): String {
    val context = targetContext
    val directory = File(context.filesDir, "models")
    val names = listOf("det_500m.onnx", "MiniFASNetV2.onnx", "edgeface_xxs.onnx")
    val hashes = JSONObject()
    for (name in names) {
        val digest = MessageDigest.getInstance("SHA-256")
        File(directory, name).inputStream().buffered().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        hashes.put(name, digest.digest().joinToString("") { "%02x".format(it) })
    }
    val provider = ProcessCameraProvider.getInstance(context).get(15, TimeUnit.SECONDS)
    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    val activity = startActivitySync(intent) as MainActivity
    val analyzer = Executors.newSingleThreadExecutor(NamedThreadFactory("study-analyzer"))
    val camera = ImageAnalysis.Builder().setTargetResolution(Size(320, 240))
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    val preview = Preview.Builder().build()
    lateinit var label: TextView
    val rounds = JSONArray()
    val power = requireNotNull(context.getSystemService(PowerManager::class.java))
    val report = JSONObject().put("sha256", hashes).put("device", Build.MODEL)
        .put("api", Build.VERSION.SDK_INT).put("threads", 2).put("windowNs", WINDOW_NS).put("rounds", rounds)
    var current: Window? = null
    try {
        runOnMainSync {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            ViewModelProvider(activity)[AppViewModel::class.java].dispatch(LabEvent.SelectPage(LabPage.System))
        }
        waitForIdleSync()
        camera.setAnalyzer(analyzer) { image ->
            try { current?.offer(image) } finally { image.close() }
        }
        runOnMainSync {
            val view = PreviewView(activity)
            view.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            label = TextView(activity).apply {
                textSize = 18f
                setTextColor(Color.WHITE)
                setBackgroundColor(0xc0203038.toInt())
                gravity = Gravity.CENTER
                setPadding(16, 44, 16, 44)
                text = "前摄预热 · 请保持单人入镜"
            }
            val layer = FrameLayout(activity)
            layer.isClickable = true
            layer.addView(view)
            layer.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            activity.addContentView(layer, ViewGroup.LayoutParams(-1, -1))
            preview.setSurfaceProvider(view.surfaceProvider)
            provider.bindToLifecycle(activity, CameraSelector.DEFAULT_FRONT_CAMERA, preview, camera)
        }
        ScrfdDetector(File(directory, names.first()), 2).use { detector ->
            report.put("ort", detector.runtimeVersion)
            AndroidFaceEngine(directory, 2).use { engine ->
                val order = listOf(Admission.FIXED, Admission.FIFO, Admission.ADAPTIVE,
                    Admission.FIFO, Admission.ADAPTIVE, Admission.FIXED,
                    Admission.ADAPTIVE, Admission.FIXED, Admission.FIFO)
                for ((index, mode) in (listOf(Admission.FIXED) + order).withIndex()) {
                    runOnMainSync { label.text = if (index == 0) "模型预热" else "实验  $index / 9     ·     $mode" }
                    val window = Window(mode, detector, engine, power)
                    analyzer.submit { current = window }.get()
                    try {
                        while (clock() - window.start < WINDOW_NS) {
                            window.observeResources()
                            Thread.sleep(240)
                        }
                    } finally {
                        analyzer.submit { current = null }.get()
                    }
                    val measured = window.drain()
                    if (index > 0) rounds.put(measured)
                }
            }
        }
        val output = File(context.filesDir, "backpressure-${System.currentTimeMillis()}.json")
        output.writeText(report.toString())
        return "PASS backpressure ${output.name}"
    } finally {
        runOnMainSync {
            camera.clearAnalyzer()
            provider.unbind(camera, preview)
            activity.finish()
        }
        analyzer.shutdown()
    }
}
