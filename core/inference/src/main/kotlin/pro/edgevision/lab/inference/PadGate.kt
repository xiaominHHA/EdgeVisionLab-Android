package pro.edgevision.lab.inference

import kotlin.math.max
import kotlin.math.min

enum class PadState { PENDING, CONFIRMED, REJECTED }

data class PadBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    internal fun overlap(other: PadBounds): Float {
        val intersection = max(0f, min(right, other.right) - max(left, other.left)) *
            max(0f, min(bottom, other.bottom) - max(top, other.top))
        val union = (right - left) * (bottom - top) +
            (other.right - other.left) * (other.bottom - other.top) - intersection
        return if (union > 0f) intersection / union else 0f
    }
}

fun isValidEmbedding(vector: FloatArray): Boolean =
    vector.size == 512 && vector.all(Float::isFinite) && vector.any { it != 0f }

/**
 * Temporal anti-spoofing gate owned by the app result coordinator (all access serialized by caller).
 *
 * Security invariants:
 * - Entry into [PadState.CONFIRMED] requires [confirmationFrames] consecutive valid live frames
 *   with continuous face overlap ([minOverlap]) and freshness ([maxGapNs]).
 * - Any non-live frame immediately revokes [PadState.CONFIRMED] and clears enrollment capture,
 *   so identity matching and enrollment are never authorized on a non-live frame.
 * - Hysteresis on rejection: while already confirmed, a single borderline non-live flicker
 *   (liveScore >= [immediateRejectScore]) demotes to [PadState.PENDING] rather than flashing
 *   [PadState.REJECTED]; [rejectFrames] consecutive non-live frames or a high-confidence spoof
 *   immediately triggers [PadState.REJECTED].
 */
class PadGate(
    private val confirmationFrames: Int,
    private val maxGapNs: Long = 1_500_000_000L,
    private val minOverlap: Float = .35f,
    private val enrollmentWindowNs: Long = 15_000_000_000L,
    private val rejectFrames: Int = 2,
    private val immediateRejectScore: Float = 0.15f,
) {
    init {
        require(confirmationFrames in 2..10)
        require(maxGapNs > 0 && minOverlap > 0f && minOverlap <= 1f && enrollmentWindowNs > 0)
        require(rejectFrames in 1..5 && immediateRejectScore in 0f..1f)
    }

    private var previous: PadBounds? = null
    private var previousAt: Long = 0
    private var consecutive = 0
    private var consecutiveNonLive = 0
    private var confirmed = false
    private var capture: Capture? = null
    private data class Capture(val atNs: Long, val vector: FloatArray)

    fun reset() {
        previous = null
        consecutive = 0
        consecutiveNonLive = 0
        confirmed = false
        capture = null
    }

    fun observe(face: PadBounds?, acceptedAtNs: Long, nowNs: Long, result: FaceInferenceResult?): PadState {
        capture = null
        if (face == null || result?.status != InferenceStatus.READY ||
            result.padClass?.let { it in 0..2 } != true || nowNs - acceptedAtNs !in 0..maxGapNs
        ) {
            reset()
            return PadState.PENDING
        }
        val continuous = previous?.overlap(face)?.let { it >= minOverlap } == true &&
            acceptedAtNs - previousAt in 1..maxGapNs
        if (!continuous) {
            consecutive = 0
            consecutiveNonLive = 0
            confirmed = false
        }
        previous = face
        previousAt = acceptedAtNs

        if (result.padClass != 1) {
            val wasConfirmed = confirmed
            confirmed = false
            consecutive = 0
            consecutiveNonLive++
            val severeSpoof = result.liveScore != null && result.liveScore < immediateRejectScore
            if (!wasConfirmed || severeSpoof || consecutiveNonLive >= rejectFrames) {
                reset()
                return PadState.REJECTED
            }
            // Single borderline flicker after confirmation: revoke authorization immediately,
            // stay in PENDING for 1 frame so UI does not flash false-alarm REJECTED.
            return PadState.PENDING
        }

        consecutiveNonLive = 0
        consecutive = (consecutive + 1).coerceAtMost(confirmationFrames)
        if (consecutive < confirmationFrames) {
            confirmed = false
            return PadState.PENDING
        }
        confirmed = true
        result.embedding?.takeIf(::isValidEmbedding)?.let { capture = Capture(acceptedAtNs, it.copyOf()) }
        return PadState.CONFIRMED
    }

    fun takeEnrollment(nowNs: Long): FloatArray? {
        val candidate = capture
        capture = null
        return candidate?.takeIf { nowNs - it.atNs in 0..enrollmentWindowNs }?.vector
    }
}
