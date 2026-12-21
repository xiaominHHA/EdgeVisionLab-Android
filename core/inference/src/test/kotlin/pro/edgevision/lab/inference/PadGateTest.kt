package pro.edgevision.lab.inference

import org.junit.Assert.*
import org.junit.Test

class PadGateTest {
    private val face = PadBounds(0f, 0f, 100f, 100f)
    private val other = PadBounds(110f, 110f, 210f, 210f)
    private fun result(
        label: Int = 1,
        status: InferenceStatus = InferenceStatus.READY,
        vector: FloatArray? = FloatArray(512) { 1f },
        liveScore: Float? = if (label == 1) 0.92f else 0.05f,
    ) = FaceInferenceResult(1, status, 1, sentAtNs = 0, liveScore = liveScore, embedding = vector, padClass = label)

    @Test
    fun confirmationAndEnrollmentUseOnlyCurrentFrame() {
        val gate = PadGate(3)
        assertEquals(PadState.PENDING, gate.observe(face, 1, 2, result()))
        assertNull(gate.takeEnrollment(2))
        assertEquals(PadState.PENDING, gate.observe(face, 2, 3, result()))
        val current = FloatArray(512) { 2f }
        assertEquals(PadState.CONFIRMED, gate.observe(face, 3, 4, result(vector = current)))
        current[0] = 7f
        assertEquals(2f, gate.takeEnrollment(4)!![0], 0f)
        assertNull(gate.takeEnrollment(4))
    }

    @Test
    fun resetsOnMissingOrMultipleFacesTimeoutRejectionAndDiscontinuity() {
        val gate = PadGate(2, maxGapNs = 10)
        fun confirm(at: Long) {
            gate.reset()
            assertEquals(PadState.PENDING, gate.observe(face, at, at, result()))
            assertEquals(PadState.CONFIRMED, gate.observe(face, at + 1, at + 1, result()))
        }
        for ((bounds, response) in listOf(null to null, face to result(status = InferenceStatus.TIMEOUT),
            face to result(label = 0, liveScore = 0.05f), face to result(label = 2, liveScore = 0.05f), other to result())) {
            confirm(1)
            val expected = if (response?.padClass in setOf(0, 2)) PadState.REJECTED else PadState.PENDING
            assertEquals(expected, gate.observe(bounds, 3, 3, response))
            assertNull(gate.takeEnrollment(4))
        }
        confirm(1)
        assertEquals(PadState.PENDING, gate.observe(face, 30, 30, result()))
        assertNull(gate.takeEnrollment(30))
        confirm(1)
        assertEquals(PadState.PENDING, gate.observe(face, 3, 14, result()))
        assertNull(gate.takeEnrollment(14))
    }

    @Test
    fun hysteresisDemotesSingleBorderlineFlickerWithoutAuthorizingAndRejectsConsecutive() {
        val gate = PadGate(2, maxGapNs = 10, rejectFrames = 2, immediateRejectScore = 0.15f)
        assertEquals(PadState.PENDING, gate.observe(face, 1, 1, result()))
        assertEquals(PadState.CONFIRMED, gate.observe(face, 2, 2, result()))

        // Single borderline non-live flicker: immediately revokes confirmation & enrollment, demotes to PENDING
        assertEquals(PadState.PENDING, gate.observe(face, 3, 3, result(label = 2, liveScore = 0.35f)))
        assertNull(gate.takeEnrollment(3))

        // Second consecutive non-live frame immediately escalates to REJECTED
        assertEquals(PadState.REJECTED, gate.observe(face, 4, 4, result(label = 2, liveScore = 0.35f)))
        assertNull(gate.takeEnrollment(4))

        // While not confirmed, even a single borderline non-live frame is immediately REJECTED
        assertEquals(PadState.REJECTED, gate.observe(face, 5, 5, result(label = 2, liveScore = 0.42f)))
    }

    @Test
    fun invalidOrExpiredEmbeddingCannotBeReusedAndResetRevokesCapture() {
        val gate = PadGate(2, enrollmentWindowNs = 10)
        gate.observe(face, 1, 1, result())
        gate.observe(face, 2, 2, result())
        gate.observe(face, 3, 3, result(vector = FloatArray(512)))
        assertNull(gate.takeEnrollment(3))
        gate.observe(face, 4, 4, result())
        assertNull(gate.takeEnrollment(15))
        gate.observe(face, 5, 5, result())
        gate.reset()
        assertNull(gate.takeEnrollment(6))
        assertEquals(PadState.PENDING, gate.observe(face, 6, 6, result()))
    }
}
