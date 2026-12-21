package pro.edgevision.lab

import android.app.Application
import android.os.Process
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pro.edgevision.lab.benchmark.BenchmarkScenario
import pro.edgevision.lab.benchmark.BenchmarkSummary
import pro.edgevision.lab.benchmark.FrameSample
import pro.edgevision.lab.benchmark.IdentityStatus
import pro.edgevision.lab.inference.*
import pro.edgevision.lab.ipc.IpcStats
import pro.edgevision.lab.ipc.RemoteInferenceBackend
import pro.edgevision.lab.ipc.edgeVisionRuntimeProfile
import pro.edgevision.lab.vision.FaceDetectionResult
import pro.edgevision.lab.vision.SchedulingStats

enum class LabPage { Live, People, System, Benchmark }
enum class CameraStatus { PermissionRequired, Starting, Preview, Failed }
enum class BackendMode { Local, Remote }

data class BenchmarkRunRecord(
    val fileName: String,
    val absolutePath: String,
    val modeLabel: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val hasTotals: Boolean,
)

data class LiveState(
    val camera: CameraStatus = CameraStatus.PermissionRequired,
    val model: InferenceStatus = InferenceStatus.MODEL_UNAVAILABLE,
    val detections: List<FaceDetectionResult>? = null,
    val detectionSample: FrameSample? = null,
    val analysisStatus: InferenceStatus? = null,
    val liveScore: Float? = null,
    val isLive: Boolean? = null,
    val padState: PadState? = null,
    val identity: String? = null,
    val confirming: Boolean = false,
    val issue: CaptureIssue? = null,
    val pose: PoseProgress? = null,
)
data class PeopleState(
    val enrolledNames: List<String>? = null,
    val message: String? = null,
    val appearances: Map<String, List<Appearance>> = emptyMap(),
)
data class SystemState(
    val mainPid: Int = Process.myPid(),
    val ipc: IpcStats = IpcStats(),
    val cameraCallbacks: Long = 0,
    val scheduler: SchedulingStats? = null,
    val mode: BackendMode = BackendMode.Local,
    val workerPid: Int? = null,
    val resources: ResourceTelemetry = ResourceTelemetry(),
    val adaptive: Boolean = false,
    val lastIntervalMs: Long = 0,
    val deferred: Long = 0,
)
data class BenchmarkState(
    val summary: BenchmarkSummary? = null,
    val scenario: BenchmarkScenario = BenchmarkScenario.LIVE_FACE,
    val durationSec: Int = 30,
    val recording: Boolean = false,
    val remainingSec: Int = 0,
    val recentRuns: List<BenchmarkRunRecord> = emptyList(),
)
data class LabUiState(
    val page: LabPage = LabPage.Live,
    val live: LiveState = LiveState(),
    val people: PeopleState = PeopleState(),
    val system: SystemState = SystemState(),
    val benchmark: BenchmarkState = BenchmarkState(),
)

sealed interface LabEvent {
    data class SelectPage(val page: LabPage) : LabEvent
    data class Adaptive(val enabled: Boolean) : LabEvent
    data object ConnectInference : LabEvent
    data class SelectBackend(val mode: BackendMode) : LabEvent
    data class BeginPoses(val name: String, val update: Boolean, val appearance: Appearance = Appearance.DEFAULT) : LabEvent
    data class Enroll(val name: String) : LabEvent
    data class Delete(val name: String) : LabEvent
    data class SelectBenchmarkScenario(val scenario: BenchmarkScenario) : LabEvent
    data class SelectBenchmarkDuration(val seconds: Int) : LabEvent
    data object StartBenchmarkRun : LabEvent
    data object StopBenchmarkRun : LabEvent
    data object RefreshBenchmarkRuns : LabEvent
}

class AppViewModel internal constructor(
    application: Application,
    private val identities: FaceIdentityStore,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, FaceIdentityStore(application))

    internal val runtimeProfile = application.edgeVisionRuntimeProfile()
    private val backend = RemoteInferenceBackend(application, runtimeProfile)
    private val resourceSampler = ProcessResourceSampler(application)
    private val mutableState = MutableStateFlow(LabUiState())
    val state = mutableState.asStateFlow()
    internal data class FrameSession(val camera: Long, val generation: Long, val mode: BackendMode)
    internal data class FaceDecision(val pad: PadState?, val identity: IdentityMatch, val stale: Boolean = false, val issue: CaptureIssue? = null)

    @Suppress("DEPRECATION")
    private val metadata = application.packageManager
        .getApplicationInfo(application.packageName, PackageManager.GET_META_DATA).metaData
    internal val padConfirmFrames = metadata?.getInt("pro.edgevision.lab.PAD_CONFIRM_FRAMES", 3) ?: 3
    internal val cameraBackpressure = metadata
        ?.getString("pro.edgevision.lab.CAMERA_BACKPRESSURE") ?: "keep-latest"
    private val gate = PadGate(padConfirmFrames)
    private val window = IdentityWindow()
    private val poses = PoseCapture()
    private var request: LabEvent.BeginPoses? = null
    private var expiry: Job? = null

    private fun cancelPoses() {
        request = null
        poses.reset()
        expiry?.cancel()
        expiry = null
        mutableState.update { it.copy(live = it.live.copy(pose = null)) }
    }
    private var nextCamera = 0L
    private var activeCamera: Long? = null
    private var generation = 0L
    private var cameraStarted = false
    private var benchmarkTimerJob: Job? = null

    init {
        viewModelScope.launch {
            backend.stats.collect { ipc ->
                mutableState.update { it.copy(system = it.system.copy(ipc = ipc)) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                val sys = mutableState.value.system
                val (mainSnap, workerSnap) = resourceSampler.sample(sys.mainPid, sys.workerPid)
                val sampledAtNs = SystemClock.elapsedRealtimeNanos()
                val combinedCpu = when {
                    mainSnap.cpuPercent != null && workerSnap?.cpuPercent != null ->
                        (mainSnap.cpuPercent + workerSnap.cpuPercent).toFloat()
                    mainSnap.cpuPercent != null -> mainSnap.cpuPercent.toFloat()
                    else -> null
                }
                mutableState.update { current ->
                    val nextHistory = if (combinedCpu != null) {
                        (current.system.resources.cpuHistory + combinedCpu).takeLast(30)
                    } else {
                        current.system.resources.cpuHistory
                    }
                    current.copy(
                        system = current.system.copy(
                            resources = ResourceTelemetry(
                                main = mainSnap,
                                worker = workerSnap,
                                cpuHistory = nextHistory,
                                sampledAtNs = sampledAtNs,
                                sampledMode = sys.mode,
                            ),
                        ),
                    )
                }
                delay(2_000L)
            }
        }
        refreshBenchmarkRunsAsync()
    }

    @Synchronized
    fun dispatch(event: LabEvent) {
        when (event) {
            is LabEvent.SelectPage -> {
                if (event.page != mutableState.value.page) {
                    if (request != null) {
                        cancelPoses()
                        gate.reset()
                    }
                    if (mutableState.value.benchmark.recording && event.page != LabPage.Live) {
                        cancelBenchmarkTimer()
                        mutableState.update {
                            it.copy(benchmark = it.benchmark.copy(recording = false, remainingSec = 0))
                        }
                    }
                    generation++
                    if (event.page != LabPage.People) gate.reset()
                    clearFaceDecision()
                }
                mutableState.update { it.copy(page = event.page) }
                if (event.page == LabPage.People) updatePeople { null }
                if (event.page == LabPage.Benchmark) refreshBenchmarkRunsAsync()
            }
            is LabEvent.Adaptive -> if (state.value.page == LabPage.System && !state.value.benchmark.recording) {
                mutableState.update { it.copy(system = it.system.copy(adaptive = event.enabled, lastIntervalMs = 0, deferred = 0)) }
            }
            LabEvent.ConnectInference -> backend.connect()
            is LabEvent.SelectBackend -> {
                if (mutableState.value.benchmark.recording) return
                if (event.mode == BackendMode.Remote) backend.connect()
                invalidateConfirmation()
                mutableState.update { it.copy(system = it.system.copy(mode = event.mode, workerPid = null)) }
            }
            is LabEvent.BeginPoses -> {
                if (state.value.page != LabPage.People || event.name.isBlank() ||
                    event.name.length > 40 || state.value.benchmark.recording) return
                dispatch(LabEvent.SelectPage(LabPage.Live))
                request = event
                mutableState.update { it.copy(live = it.live.copy(pose = poses.progress)) }
                expiry = viewModelScope.launch {
                    delay(45_000)
                    synchronized(this@AppViewModel) {
                        if (request === event) finishPoses(event, null)
                    }
                }
            }
            is LabEvent.Enroll -> {
                updatePeople {
                    enrollConfirmed(event.name)
                    "Enrolled."
                }
            }
            is LabEvent.Delete -> updatePeople {
                identities.delete(event.name)
                "Deleted."
            }
            is LabEvent.SelectBenchmarkScenario -> {
                if (!mutableState.value.benchmark.recording) {
                    mutableState.update { it.copy(benchmark = it.benchmark.copy(scenario = event.scenario)) }
                }
            }
            is LabEvent.SelectBenchmarkDuration -> {
                if (!mutableState.value.benchmark.recording && event.seconds in setOf(15, 30, 60)) {
                    mutableState.update { it.copy(benchmark = it.benchmark.copy(durationSec = event.seconds)) }
                }
            }
            LabEvent.StartBenchmarkRun -> startTimedBenchmarkRun()
            LabEvent.StopBenchmarkRun -> stopTimedBenchmarkRun()
            LabEvent.RefreshBenchmarkRuns -> refreshBenchmarkRunsAsync()
        }
    }

    private fun startTimedBenchmarkRun() {
        cancelPoses()
        val current = mutableState.value
        if (current.benchmark.recording) return
        val duration = current.benchmark.durationSec
        val scenario = current.benchmark.scenario
        if (current.system.mode == BackendMode.Remote) backend.connect()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                File(getApplication<Application>().filesDir, "benchmark-scenario").writeText(scenario.id)
            }
        }
        generation++
        gate.reset()
        clearFaceDecision()
        mutableState.update {
            it.copy(
                page = LabPage.Live,
                benchmark = it.benchmark.copy(recording = true, remainingSec = duration, summary = null),
            )
        }
        cancelBenchmarkTimer()
        benchmarkTimerJob = viewModelScope.launch {
            var remaining = duration
            while (remaining > 0) {
                delay(1_000L)
                remaining--
                mutableState.update {
                    if (it.benchmark.recording) it.copy(benchmark = it.benchmark.copy(remainingSec = remaining)) else it
                }
            }
            stopTimedBenchmarkRun()
        }
    }

    private fun stopTimedBenchmarkRun() {
        cancelBenchmarkTimer()
        if (!mutableState.value.benchmark.recording) return
        generation++
        gate.reset()
        clearFaceDecision()
        mutableState.update {
            it.copy(
                page = LabPage.Benchmark,
                benchmark = it.benchmark.copy(recording = false, remainingSec = 0),
            )
        }
        refreshBenchmarkRunsAsync()
    }

    private fun cancelBenchmarkTimer() {
        benchmarkTimerJob?.cancel()
        benchmarkTimerJob = null
    }

    private fun refreshBenchmarkRunsAsync() = viewModelScope.launch(Dispatchers.IO) {
        val dir = File(getApplication<Application>().filesDir, "benchmark")
        val records = if (!dir.isDirectory) {
            emptyList()
        } else {
            dir.listFiles { file ->
                file.isFile && file.name.endsWith(".csv") &&
                    !file.name.endsWith(".totals.csv") && !file.name.endsWith(".resources.csv")
            }?.sortedByDescending { it.lastModified() }
                ?.take(20)
                ?.map { file ->
                    val base = file.name.removeSuffix(".csv")
                    val mode = when {
                        base.endsWith("-remote") -> "REMOTE"
                        base.endsWith("-local") -> "LOCAL"
                        else -> "RUN"
                    }
                    BenchmarkRunRecord(
                        fileName = file.name,
                        absolutePath = file.absolutePath,
                        modeLabel = mode,
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        hasTotals = File(dir, "$base.totals.csv").isFile,
                    )
                }.orEmpty()
        }
        mutableState.update { it.copy(benchmark = it.benchmark.copy(recentRuns = records)) }
    }

    private fun updatePeople(change: () -> String?) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            try {
                val message = change()
                identities.appearances().let { PeopleState(it.keys.sorted(), message, it) }
            } catch (error: Exception) {
                mutableState.value.people.copy(message = (error as? IdentityInputException)?.message ?: "Identity store unavailable.")
            }
        }
        mutableState.update { it.copy(people = result) }
    }

    private val backendRequests = AtomicLong()
    private val backendSuccesses = AtomicLong()
    private val backendFailures = AtomicLong()

    internal suspend fun analyzeFace(
        request: FaceInferenceRequest,
        localBackend: InferenceBackend,
        mode: BackendMode,
    ): FaceInferenceResult {
        val submitted = backendRequests.incrementAndGet()
        val started = SystemClock.elapsedRealtimeNanos()
        val result = (if (mode == BackendMode.Remote) backend else localBackend).infer(request)
        val ok = result.status == InferenceStatus.READY
        val count = if (ok) backendSuccesses.incrementAndGet() else backendFailures.incrementAndGet()
        if (count == 1L || count % 60L == 0L) {
            Log.i("EdgeVisionDiag", "event=face_backend pid=${Process.myPid()} mode=$mode request_id=${request.id} " +
                "worker_pid=${result.workerPid} status=${result.status} reason=${result.failureReason ?: "NONE"} " +
                "submitted=$submitted success=${backendSuccesses.get()} failures=${backendFailures.get()} " +
                "duration_ns=${SystemClock.elapsedRealtimeNanos() - started}")
        }
        return result
    }

    private fun identify(embedding: FloatArray?): IdentityMatch =
        if (embedding == null) IdentityMatch(IdentityStatus.INVALID_EMBEDDING) else try { identities.match(embedding) } catch (error: Exception) {
            android.util.Log.e("EdgeVisionLab", "Identity store unavailable (${error.javaClass.simpleName})")
            IdentityMatch(IdentityStatus.STORE_ERROR)
        }

    @Synchronized
    private fun enrollConfirmed(name: String) {
        val embedding = if (state.value.page == LabPage.People) gate.takeEnrollment(SystemClock.elapsedRealtimeNanos()) else null
        if (embedding == null) throw IdentityInputException("Confirm a live face on Live, then return here within 15 seconds.")
        identities.enroll(name, embedding)
    }

    @Synchronized
    internal fun startConfirmationCamera(): Long = (++nextCamera).also {
        activeCamera = it
        cameraStarted = false
        invalidateConfirmation()
    }

    @Synchronized
    internal fun stopConfirmationCamera(camera: Long) {
        if (activeCamera != camera) return
        activeCamera = null
        cameraStarted = false
        generation++
        if (state.value.page != LabPage.People) invalidateConfirmation()
    }

    @Synchronized
    internal fun frameSession(camera: Long): FrameSession =
        FrameSession(camera, generation, state.value.system.mode)

    private fun isCurrent(session: FrameSession): Boolean =
        cameraStarted && session.camera == activeCamera && session.generation == generation &&
            session.mode == state.value.system.mode && state.value.page == LabPage.Live

    private fun clearFaceDecision() {
        window.reset()
        poses.reset()
        mutableState.update { it.copy(live = it.live.copy(
            confirming = false, issue = null, pose = request?.let { poses.progress },
            analysisStatus = null, padState = null, isLive = null, liveScore = null, identity = null,
        )) }
    }

    private fun invalidateConfirmation() {
        generation++
        gate.reset()
        clearFaceDecision()
    }

    @Synchronized
    internal fun interruptConfirmation(camera: Long) {
        if (activeCamera == camera && state.value.page == LabPage.Live) invalidateConfirmation()
    }

    @Synchronized
    internal fun setConfirmationCameraStarted(camera: Long, started: Boolean) {
        if (activeCamera != camera) return
        cameraStarted = started
        if (!started && state.value.page == LabPage.Live) {
            cancelPoses()
            invalidateConfirmation()
        }
    }

    private fun finishPoses(event: LabEvent.BeginPoses, vectors: List<FloatArray>?) {
        cancelPoses()
        gate.reset()
        generation++
        clearFaceDecision()
        mutableState.update { it.copy(page = LabPage.People) }
        updatePeople {
            if (vectors == null) throw IdentityInputException("Pose capture expired.")
            identities.enroll(event.name, vectors, event.update, event.appearance)
            "Enrolled."
        }
    }

    private fun stableMatch(at: Long, vector: FloatArray): IdentityMatch {
        val pooled = window.observe(at, vector)
        val raw = identify(vector)
        if (raw.status != IdentityStatus.MATCHED && raw.status != IdentityStatus.BELOW_THRESHOLD) {
            window.reset()
            return raw
        }
        val candidate = identify(pooled)
        if (raw.name != null && candidate.name != null && raw.name != candidate.name) {
            window.reset()
            return IdentityMatch(IdentityStatus.CONFIRMING)
        }
        if (candidate.status == IdentityStatus.STORE_ERROR) {
            window.reset()
            return candidate
        }
        val confirmed = window.confirm(candidate.name)
        return if (candidate.name != null && !confirmed) {
            IdentityMatch(IdentityStatus.CONFIRMING, similarity = candidate.similarity)
        } else candidate
    }

    @Synchronized
    internal fun evaluateFace(
        session: FrameSession, acceptedAtNs: Long, face: FaceDetectionResult?, analysis: FaceInferenceResult?,
        issue: CaptureIssue? = null,
    ): FaceDecision {
        if (!isCurrent(session)) return FaceDecision(null, IdentityMatch(IdentityStatus.NOT_EVALUATED), stale = true)
        val bounds = face?.let { PadBounds(it.left, it.top, it.right, it.bottom) }
        val pad = gate.observe(bounds, acceptedAtNs, SystemClock.elapsedRealtimeNanos(), analysis)
        if (issue != null) gate.takeEnrollment(acceptedAtNs)
        val vector = analysis?.embedding?.takeIf(::isValidEmbedding)
        val identity = if (pad == PadState.CONFIRMED && face != null && vector != null) {
            request?.let { event ->
                val points = face.landmarks
                val offset = if (points.size >= 3) noseOffset(
                    points[0].x, points[0].y, points[1].x, points[1].y, points[2].x, points[2].y,
                ) else null
                poses.observe(acceptedAtNs, offset.takeIf { issue == null }, vector)
                if (poses.progress.poses == 3) {
                    finishPoses(event, poses.consume(SystemClock.elapsedRealtimeNanos()))
                    return FaceDecision(null, IdentityMatch(IdentityStatus.NOT_EVALUATED), stale = true)
                }
            }
            stableMatch(acceptedAtNs, vector)
        } else {
            window.reset()
            poses.reset()
            IdentityMatch(if (pad == PadState.CONFIRMED) IdentityStatus.INVALID_EMBEDDING else IdentityStatus.NOT_EVALUATED)
        }
        return FaceDecision(pad.takeIf { face != null && analysis?.status == InferenceStatus.READY }, identity, issue = issue)
    }

    fun updateCamera(status: CameraStatus) {
        mutableState.update { it.copy(live = it.live.copy(camera = status)) }
    }

    fun recordFrame(stats: SchedulingStats, intervalNs: Long, deferred: Long) {
        mutableState.update {
            it.copy(system = it.system.copy(cameraCallbacks = it.system.cameraCallbacks + 1, scheduler = stats,
                lastIntervalMs = intervalNs / 1_000_000, deferred = deferred))
        }
    }

    @Synchronized
    internal fun showDetections(
        detections: List<FaceDetectionResult>, sample: FrameSample,
        analysis: FaceInferenceResult?, decision: FaceDecision, session: FrameSession,
    ) {
        if (!isCurrent(session) || decision.stale) return
        mutableState.update {
            it.copy(
                live = it.live.copy(
                    model = InferenceStatus.READY, detections = detections, detectionSample = sample,
                    analysisStatus = analysis?.status, liveScore = analysis?.liveScore,
                    padState = decision.pad,
                    isLive = when (decision.pad) {
                        PadState.CONFIRMED -> true
                        PadState.REJECTED -> false
                        else -> null
                    },
                    identity = decision.identity.name,
                    issue = decision.issue,
                    confirming = decision.identity.status == IdentityStatus.CONFIRMING,
                    pose = request?.let { poses.progress },
                ),
                system = it.system.copy(workerPid = analysis?.workerPid),
            )
        }
    }

    @Synchronized
    fun showDetectionStatus(status: InferenceStatus) {
        invalidateConfirmation()
        mutableState.update {
            it.copy(live = it.live.copy(
                model = status, detections = null, detectionSample = null, analysisStatus = null,
                liveScore = null, isLive = null, identity = null,
            ))
        }
    }

    private val benchmarkCaptureId = AtomicLong()

    internal fun benchmarkPublisher(): (BenchmarkSummary) -> Unit {
        val captureId = benchmarkCaptureId.incrementAndGet()
        return { summary ->
            mutableState.update {
                if (benchmarkCaptureId.get() == captureId) {
                    it.copy(benchmark = it.benchmark.copy(summary = summary))
                } else {
                    it
                }
            }
        }
    }

    override fun onCleared() {
        cancelPoses()
        window.reset()
        gate.reset()
        cancelBenchmarkTimer()
        backend.close()
    }
}
