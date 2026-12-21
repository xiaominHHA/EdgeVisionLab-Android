package pro.edgevision.lab

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log
import pro.edgevision.lab.benchmark.BenchmarkConfig
import pro.edgevision.lab.benchmark.BenchmarkScenario
import pro.edgevision.lab.benchmark.BenchmarkSummary
import pro.edgevision.lab.benchmark.FrameCsvRecorder
import pro.edgevision.lab.benchmark.FrameRun
import pro.edgevision.lab.benchmark.FrameSample
import pro.edgevision.lab.benchmark.RunCounters
import pro.edgevision.lab.benchmark.writeRunTotals
import pro.edgevision.lab.inference.RuntimeProfile
import pro.edgevision.lab.vision.SCRFD_SIZE
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal class CameraBenchmarkCapture(
    context: Context,
    private val models: File,
    private val profile: RuntimeProfile,
    private val publish: (BenchmarkSummary) -> Unit,
    private val resources: () -> ResourceTelemetry,
    private val cameraBackpressure: String,
    private val explicitScenario: BenchmarkScenario? = null,
    private val unlimitedSamples: Boolean = false,
    private val onClosed: () -> Unit = {},
) : AutoCloseable {
    private val scenario by lazy {
        explicitScenario ?: run {
            val setting = File(context.filesDir, "benchmark-scenario")
            try {
                if (setting.isFile && setting.length() <= 64) BenchmarkScenario.fromId(setting.readText().trim()) else null
            } catch (_: java.io.IOException) {
                null
            }
        }
    }
    private val directory = File(context.filesDir, "benchmark")
    private val power = context.getSystemService(PowerManager::class.java)
    private val modelVersion by lazy {
        listOf("det_500m.onnx", "MiniFASNetV2.onnx", "edgeface_xxs.onnx").joinToString("/") { name ->
            val file = File(models, name)
            if (file.isFile) digest(file) else "absent"
        }
    }
    private val runtimeVersion by lazy {
        try {
            OrtEnvironment.getEnvironment().version
        } catch (error: LinkageError) {
            Log.w("EdgeVisionLab", "Benchmark runtime unavailable (${error.javaClass.simpleName})")
            "unavailable"
        }
    }
    private val runs = ConcurrentHashMap<BackendMode, Run>()
    private var latestSampledRun: Run? = null

    fun callback(mode: BackendMode): Run = runs.computeIfAbsent(mode) { Run(it) }.also {
        it.callbacks.incrementAndGet()
    }

    // Analyzer writes counters only. CSV and latency samples belong to the worker through drain.
    inner class Run(private val mode: BackendMode) : AutoCloseable {
        val callbacks = AtomicLong()
        val submitted = AtomicLong()
        val dropped = AtomicLong()
        val skipped = AtomicLong()
        val conversionFailed = AtomicLong()
        private var successful = 0L
        private var failed = 0L
        private val run = FrameRun(limit = if (unlimitedSamples) null else 300)
        private var writer: FrameCsvRecorder? = null
        private var samples = 0
        private var firstAcceptedNs = 0L
        private var lastResourceNs = -1L
        private val config by lazy {
            BenchmarkConfig(
                UUID.randomUUID().toString(), Build.MODEL, Build.VERSION.SDK_INT, mode.name.lowercase(),
                profile.ortIntraOpThreads, profile.semaphorePermits, modelVersion, "${SCRFD_SIZE}x$SCRFD_SIZE",
                runtimeVersion, profile.id, profile.ortInterOpThreads, profile.binderTimeoutMs, profile.serviceQueueCapacity, scenario,
                cameraBackpressure = cameraBackpressure,
                captureKind = if (unlimitedSamples) "timed" else "preview",
            )
        }
        private val basename get() = "${config.runId}-${config.backendMode}"

        fun cancelled() { failed++ }

        fun record(sample: FrameSample, succeeded: Boolean) {
            if (succeeded) successful++ else failed++
            if (!run.append(sample, dropped.get())) return
            samples++
            latestSampledRun = this
            if (samples == 1) {
                firstAcceptedNs = sample.acceptedAtNs
                export("open") {
                    directory.mkdirs()
                    val stream = File(directory, "$basename.csv").bufferedWriter()
                    try {
                        writer = FrameCsvRecorder(stream, config)
                    } catch (error: Exception) {
                        stream.close()
                        throw error
                    }
                }
            }
            export("write") {
                val thermal = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus else null
                writer?.append(sample, Instant.now().toString(), samples, run.drops, thermal)
                writer?.flush()
            }
            export("resources") { appendResources(sample.finishedAtNs) }
            if (samples == 1 || samples % 10 == 0) publish(run.summary())
        }

        private fun appendResources(finishedAtNs: Long) {
            val telemetry = resources()
            val time = telemetry.sampledAtNs ?: return
            if (telemetry.sampledMode != mode || time < firstAcceptedNs ||
                time > finishedAtNs || time <= lastResourceNs) return
            val file = File(directory, "$basename.resources.csv")
            FileOutputStream(file, lastResourceNs >= 0).bufferedWriter().use { out ->
                if (lastResourceNs < 0) {
                    out.appendLine("run_id,sampled_ns,role,pid,cpu_percent,pss_mb,thread_count")
                }
                fun write(role: String, row: ProcessResourceSnapshot) {
                    out.appendLine(listOf(config.runId, time, role, row.pid, row.cpuPercent, row.pssMb,
                        row.threadCount).joinToString(",") { it?.toString().orEmpty() })
                }
                telemetry.main?.let { write("main", it) }
                telemetry.worker?.takeIf { mode == BackendMode.Remote }?.let { write("worker", it) }
            }
            lastResourceNs = time
        }

        fun summary() = run.summary()

        override fun close() {
            export("close") { writer?.close() }
            writer = null
            export("totals") {
                directory.mkdirs()
                val totals = RunCounters(callbacks.get(), submitted.get(), successful, failed, dropped.get(),
                    skipped.get(), conversionFailed.get())
                val target = File(directory, "$basename.totals.csv")
                val pending = File(directory, "$basename.totals.csv.part")
                try {
                    pending.bufferedWriter().use { it.writeRunTotals(config, Instant.now().toString(), totals) }
                    Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    pending.delete()
                }
            }
        }
    }

    override fun close() {
        runs.values.forEach { it.close() }
        latestSampledRun?.let { publish(it.summary()) }
        latestSampledRun = null
        runs.clear()
        onClosed()
    }

    private inline fun export(operation: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            Log.w("EdgeVisionLab", "Benchmark $operation failed (${error.javaClass.simpleName})")
        }
    }

    private fun digest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = stream.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
