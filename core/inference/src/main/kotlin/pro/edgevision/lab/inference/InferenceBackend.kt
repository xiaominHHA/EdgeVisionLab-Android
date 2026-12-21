package pro.edgevision.lab.inference

interface InferenceBackend {
    suspend fun infer(request: FaceInferenceRequest): FaceInferenceResult
}

class FaceInferenceRequest(
    val id: Long,
    val sentAtNs: Long,
    val callerPid: Int,
    val padBgr: ByteArray,
    val alignedRgb: ByteArray,
) {
    init {
        require(padBgr.size == 80 * 80 * 3)
        require(alignedRgb.size == 112 * 112 * 3)
    }
}

enum class InferenceStatus { READY, MODEL_UNAVAILABLE, DISCONNECTED, TIMEOUT, FAILED }

enum class InferenceFailure {
    MODEL_MISSING, PAD_SESSION, EDGEFACE_SESSION, ORT_LINKAGE, MODEL_RUN, CROP,
    INVALID_REQUEST, QUEUE_FULL, NOT_CONNECTED, DUPLICATE_REQUEST, BINDER_TIMEOUT,
    BINDER_DISCONNECTED, BINDER_TRANSACT, INVALID_REPLY,
}

class ModelSessionFailure(val reason: InferenceFailure, failure: Throwable) : RuntimeException(null, failure)

data class FaceInferenceResult(
    val id: Long,
    val status: InferenceStatus,
    val callerPid: Int,
    val workerPid: Int? = null,
    val sentAtNs: Long,
    val receivedAtNs: Long? = null,
    val startedAtNs: Long? = null,
    val finishedAtNs: Long? = null,
    val liveScore: Float? = null,
    val embedding: FloatArray? = null,
    val padClass: Int? = null,
    val padLatencyNs: Long? = null,
    val recognitionLatencyNs: Long? = null,
    val failureReason: InferenceFailure? = null,
    val padPredictedScore: Float? = null,
)

fun interface FaceEngine {
    fun run(padBgr: ByteArray, alignedRgb: ByteArray): FacePrediction
}

data class FacePrediction(val liveScore: Float, val embedding: FloatArray?, val padClass: Int,
    val padLatencyNs: Long? = null, val recognitionLatencyNs: Long? = null,
    val padPredictedScore: Float? = null,
)

class LocalInferenceBackend(
    private val workerPid: Int,
    private val nowNs: () -> Long,
    private val engine: FaceEngine? = null,
    private val isReady: () -> Boolean = { true },
) : InferenceBackend {
    override suspend fun infer(request: FaceInferenceRequest): FaceInferenceResult = execute(request)

    fun execute(request: FaceInferenceRequest): FaceInferenceResult {
        val received = nowNs()
        val base = FaceInferenceResult(
            request.id, InferenceStatus.MODEL_UNAVAILABLE, request.callerPid,
            workerPid, request.sentAtNs, received,
        )
        val start = nowNs()
        return try {
            val loadedEngine = engine
            if (loadedEngine == null || !isReady()) {
                return base.copy(finishedAtNs = nowNs(), failureReason = InferenceFailure.MODEL_MISSING)
            }
            val result = loadedEngine.run(request.padBgr, request.alignedRgb)
            base.copy(
                status = InferenceStatus.READY, startedAtNs = start, finishedAtNs = nowNs(),
                liveScore = result.liveScore, embedding = result.embedding, padClass = result.padClass,
                padLatencyNs = result.padLatencyNs, recognitionLatencyNs = result.recognitionLatencyNs,
                padPredictedScore = result.padPredictedScore,
            )
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val reason = when (error) {
                is ModelSessionFailure -> error.reason
                is LinkageError -> InferenceFailure.ORT_LINKAGE
                is Exception -> InferenceFailure.MODEL_RUN
                else -> throw error
            }
            base.copy(status = InferenceStatus.FAILED, startedAtNs = start, finishedAtNs = nowNs(), failureReason = reason)
        }
    }
}
