package pro.edgevision.lab.benchmark

import java.io.Writer
import kotlin.math.ceil

enum class BenchmarkScenario(val id: String) {
    LIVE_FACE("live_face"), PHOTO_REPLAY("photo_replay"), VIDEO_REPLAY("video_replay"), MULTI_FACE("multi_face");

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

enum class IdentityStatus { NOT_EVALUATED, CONFIRMING, MATCHED, NO_TEMPLATES, BELOW_THRESHOLD, INVALID_EMBEDDING, STORE_ERROR }

enum class RejectReason {
    NO_FACE, MULTIPLE_FACES, DETECTOR_FAILED, BACKEND_FAILED, BACKEND_TIMEOUT,
    PAD_REJECTED, PAD_PENDING, STALE_SESSION, NO_TEMPLATES, BELOW_THRESHOLD, INVALID_EMBEDDING, STORE_ERROR
}

data class FrameDiagnostics(
    val faceDetected: Boolean? = null,
    val padScore: Float? = null,
    val padLabel: Int? = null,
    val padPredictedScore: Float? = null,
    val identityStatus: IdentityStatus? = null,
    val identitySimilarity: Double? = null,
    val rejectReason: RejectReason? = null,
) {
    init {
        require(padLabel == null || padLabel in 0..2)
        require(listOfNotNull(padScore, padPredictedScore).all { it in 0f..1f })
        require(identitySimilarity == null || identitySimilarity in -1.0..1.0)
    }
}

data class ScrfdTimings(
    val preprocessNs: Long,
    val ortNs: Long,
    val outputCopyNs: Long,
    val postprocessNs: Long,
) {
    init { require(listOf(preprocessNs, ortNs, outputCopyNs, postprocessNs).all { it >= 0 }) }
}

data class FrameSample(
    val requestId: Long,
    val acceptedAtNs: Long,
    val startedAtNs: Long,
    val finishedAtNs: Long,
    val ipcRoundTripNs: Long? = null,
    val detectionLatencyNs: Long? = null,
    val padLatencyNs: Long? = null,
    val recognitionLatencyNs: Long? = null,
    val outcome: String? = null,
    val diagnostics: FrameDiagnostics = FrameDiagnostics(),
    val scrfdTimings: ScrfdTimings? = null,
    val cameraCopyNs: Long? = null,
    val workerQueueNs: Long? = null,
    val cameraCallbackAgeNs: Long? = null,
) {
    init {
        require(acceptedAtNs <= startedAtNs && startedAtNs <= finishedAtNs)
        require(listOfNotNull(ipcRoundTripNs, detectionLatencyNs, padLatencyNs, recognitionLatencyNs,
            cameraCopyNs, workerQueueNs, cameraCallbackAgeNs).all { it >= 0 })
    }
}

data class BenchmarkSummary(
    val samples: Int,
    val p50Ns: Long?,
    val p95Ns: Long?,
    val fps: Double?,
    val dropRate: Double?,
    val ipcP95Ns: Long?,
)

fun summarize(samples: List<FrameSample>, dropped: Long, elapsedNs: Long): BenchmarkSummary {
    require(dropped >= 0 && elapsedNs >= 0)
    val latencies = samples.map { it.finishedAtNs - it.acceptedAtNs }
    val callbacks = samples.size + dropped
    return BenchmarkSummary(
        samples.size, percentile(latencies, 0.50), percentile(latencies, 0.95),
        if (elapsedNs > 0) samples.size * 1e9 / elapsedNs else null,
        if (callbacks > 0) dropped.toDouble() / callbacks else null,
        percentile(samples.mapNotNull { it.ipcRoundTripNs }, 0.95),
    )
}

private fun percentile(values: List<Long>, quantile: Double): Long? =
    if (values.isEmpty()) null else values.sorted()[ceil(values.size * quantile).toInt() - 1]

data class BenchmarkConfig(
    val runId: String,
    val deviceModel: String,
    val androidApi: Int,
    val backendMode: String,
    val ortThreads: Int,
    val semaphorePermits: Int,
    val modelVersion: String,
    val inputResolution: String,
    val runtimeVersion: String? = null,
    val profile: String? = null,
    val ortInterOpThreads: Int? = null,
    val binderTimeoutMs: Long? = null,
    val serviceQueueCapacity: Int? = null,
    val scenario: BenchmarkScenario? = null,
    val cameraBackpressure: String? = null,
    val captureKind: String? = null,
)

private const val CONFIG_HEADER = "device_model,android_api,backend_mode,ort_threads,semaphore_permits,model_version,input_resolution"
private const val PROFILE_HEADER = "profile,ort_inter_op_threads,binder_timeout_ms,service_queue_capacity"
private fun BenchmarkConfig.profileFields() = listOf(profile, ortInterOpThreads, binderTimeoutMs, serviceQueueCapacity)
private fun BenchmarkConfig.fields() = listOf(deviceModel, androidApi, backendMode, ortThreads, semaphorePermits, modelVersion, inputResolution)

private fun Writer.csvRow(fields: List<Any?>) {
    appendLine(fields.joinToString(",") { field ->
        val value = field?.toString().orEmpty()
        if (value.any { it in ",\"\n\r" }) "\"${value.replace("\"", "\"\"")}\"" else value
    })
}

class FrameCsvRecorder(private val writer: Writer, private val config: BenchmarkConfig) : AutoCloseable {
    init {
        writer.appendLine(
            "run_id,timestamp,$CONFIG_HEADER,request_id,accepted_ns,started_ns,finished_ns," +
                "detection_latency_ns,pad_latency_ns,recognition_latency_ns,ipc_latency_ns," +
                "end_to_end_latency_ns,processed_frames,dropped_frames,thermal_status,ort_runtime_version,frame_outcome,$PROFILE_HEADER," +
                "scenario_id,face_detected,pad_score,pad_label,pad_predicted_score,identity_status,identity_similarity,reject_reason," +
                "scrfd_preprocess_ns,scrfd_ort_ns,scrfd_output_copy_ns,scrfd_postprocess_ns,camera_copy_ns,worker_queue_ns," +
                "camera_callback_age_ns,camera_backpressure,capture_kind"
        )
    }

    fun append(sample: FrameSample, timestamp: String, processed: Int, dropped: Long, thermal: Int?) {
        val diag = sample.diagnostics
        val scrfd = sample.scrfdTimings
        writer.csvRow(listOf(config.runId, timestamp) + config.fields() + listOf(
            sample.requestId, sample.acceptedAtNs, sample.startedAtNs, sample.finishedAtNs,
            sample.detectionLatencyNs, sample.padLatencyNs, sample.recognitionLatencyNs, sample.ipcRoundTripNs,
            sample.finishedAtNs - sample.acceptedAtNs, processed, dropped, thermal, config.runtimeVersion, sample.outcome,
        ) + config.profileFields() + listOf(config.scenario?.id, diag.faceDetected, diag.padScore, diag.padLabel,
            diag.padPredictedScore, diag.identityStatus, diag.identitySimilarity, diag.rejectReason,
            scrfd?.preprocessNs, scrfd?.ortNs, scrfd?.outputCopyNs, scrfd?.postprocessNs,
            sample.cameraCopyNs, sample.workerQueueNs, sample.cameraCallbackAgeNs, config.cameraBackpressure,
            config.captureKind))
    }

    fun flush() = writer.flush()
    override fun close() = writer.close()
}

data class RunCounters(
    val callbacks: Long = 0,
    val submitted: Long = 0,
    val successful: Long = 0,
    val failed: Long = 0,
    val dropped: Long = 0,
    val skipped: Long = 0,
    val conversionFailed: Long = 0,
) {
    init {
        require(listOf(callbacks, submitted, successful, failed, dropped, skipped, conversionFailed).all { it >= 0 })
        require(callbacks == submitted + dropped + skipped + conversionFailed)
        require(submitted == successful + failed)
    }
}

fun Writer.writeRunTotals(config: BenchmarkConfig, timestamp: String, counters: RunCounters) {
    appendLine(
        "run_id,timestamp,$CONFIG_HEADER,ort_runtime_version,camera_callbacks,submitted_frames," +
            "successful_frames,failed_frames,dropped_frames,skipped_frames,conversion_failed_frames,$PROFILE_HEADER," +
            "scenario_id,camera_backpressure,capture_kind"
    )
    csvRow(listOf(config.runId, timestamp) + config.fields() + listOf(
        config.runtimeVersion, counters.callbacks, counters.submitted, counters.successful, counters.failed,
        counters.dropped, counters.skipped, counters.conversionFailed,
    ) + config.profileFields() + listOf(config.scenario?.id, config.cameraBackpressure, config.captureKind))
}
