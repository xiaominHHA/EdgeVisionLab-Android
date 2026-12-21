package pro.edgevision.lab.inference

import org.junit.Assert.*
import org.junit.Test

class InferenceBackendTest {
    @Test
    fun unavailableEngineReturnsNoPrediction() {
        val request = FaceInferenceRequest(1, 100, 42, ByteArray(19200), ByteArray(37632))
        val result = LocalInferenceBackend(42, { 110 }).execute(request)
        assertEquals(InferenceStatus.MODEL_UNAVAILABLE, result.status)
        assertNull(result.embedding)
        assertNull(result.liveScore)
        assertNull(result.startedAtNs)
        assertEquals(InferenceFailure.MODEL_MISSING, result.failureReason)
    }

    @Test
    fun forwardsRequestIdentityAndMeasuredStageValues() {
        val request = FaceInferenceRequest(87, 100, 42, ByteArray(19200), ByteArray(37632))
        val result = LocalInferenceBackend(96, { 120 }, FaceEngine { _, _ ->
            FacePrediction(0.9f, FloatArray(512), 1, 5, 7)
        }).execute(request)
        assertEquals(request.id, result.id)
        assertEquals(request.sentAtNs, result.sentAtNs)
        assertEquals(request.callerPid, result.callerPid)
        assertEquals(96, result.workerPid)
        assertEquals(5L, result.padLatencyNs)
        assertEquals(7L, result.recognitionLatencyNs)
    }

    @Test
    fun rejectsMalformedCropLengths() {
        assertThrows(IllegalArgumentException::class.java) {
            FaceInferenceRequest(1, 100, 42, ByteArray(1), ByteArray(37632))
        }
    }

    @Test fun sessionFailuresAreReturnedWithSafeClassification() {
        val request = FaceInferenceRequest(1, 10, 42, ByteArray(19200), ByteArray(37632))
        val failure = LocalInferenceBackend(42, { 12 }, FaceEngine { _, _ ->
            throw ModelSessionFailure(InferenceFailure.PAD_SESSION, IllegalStateException("native detail"))
        }).execute(request)
        assertEquals(InferenceStatus.FAILED, failure.status)
        assertEquals(InferenceFailure.PAD_SESSION, failure.failureReason)
        assertNull(failure.embedding)
        val linkage = LocalInferenceBackend(42, { 12 }, FaceEngine { _, _ ->
            throw UnsatisfiedLinkError()
        }).execute(request)
        assertEquals(InferenceFailure.ORT_LINKAGE, linkage.failureReason)
    }

    @Test fun readinessFailureAndCancellationHaveDistinctOutcomes() {
        val request = FaceInferenceRequest(2, 10, 42, ByteArray(19200), ByteArray(37632))
        val failure = LocalInferenceBackend(42, { 12 }, FaceEngine { _, _ -> error("must not execute") },
            isReady = { throw SecurityException() }).execute(request)
        assertEquals(InferenceFailure.MODEL_RUN, failure.failureReason)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            LocalInferenceBackend(42, { 12 }, FaceEngine { _, _ ->
                throw java.util.concurrent.CancellationException()
            }).execute(request)
        }
    }
}
