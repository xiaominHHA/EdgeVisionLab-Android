package pro.edgevision.lab.inference

import kotlin.math.abs
import kotlin.math.sqrt

private const val CONTINUITY = 0.55
private const val MAX_GAP_NS = 750_000_000L

/** Each observation contributes equally regardless of the network output norm. */
private fun pool(samples: List<FloatArray>): FloatArray {
    val sum = FloatArray(512)
    for (v in samples) {
        val norm = sqrt(v.sumOf { it.toDouble() * it })
        for (i in v.indices) sum[i] += (v[i] / norm).toFloat()
    }
    return sum
}

/** Position of the nose along the eye axis, in interocular distances. Not a yaw angle. */
fun noseOffset(lx: Float, ly: Float, rx: Float, ry: Float, nx: Float, ny: Float): Float? {
    val dx = rx - lx
    val dy = ry - ly
    val squared = dx * dx + dy * dy
    if (squared <= 0f || !squared.isFinite()) return null
    return (((nx - lx) * dx + (ny - ly) * dy) / squared - .5f)
        .takeIf { it.isFinite() && abs(it) <= .45f }
}

data class PoseProgress(val poses: Int, val samples: Int)

/** One explicitly requested session. Only pass single-face, PAD-confirmed observations. */
class PoseCapture {
    private val templates = mutableListOf<FloatArray>()
    private val batch = mutableListOf<FloatArray>()
    private var firstSide = 0
    private var started: Long? = null
    private var last: Long? = null
    private var finished: Long? = null
    val progress get() = PoseProgress(templates.size, batch.size)

    fun reset() {
        templates.clear()
        batch.clear()
        firstSide = 0
        started = null
        last = null
        finished = null
    }

    fun observe(at: Long, offset: Float?, vector: FloatArray) {
        if (!isValidEmbedding(vector)) return reset()
        if (last?.let { at - it !in 1..MAX_GAP_NS } == true ||
            started?.let { at - it > 45_000_000_000L } == true) reset()
        val anchor = templates.firstOrNull() ?: batch.firstOrNull()
        if (anchor != null && cosineSimilarity(anchor, vector) < CONTINUITY) {
            reset()
            return
        }
        last = at
        if (finished != null) return
        val side = when {
            offset == null || !offset.isFinite() || abs(offset) > .45f -> null
            abs(offset) <= .075f -> 0
            offset >= .13f -> 1
            offset <= -.13f -> -1
            else -> null
        }
        val expected = when (templates.size) {
            0 -> 0
            1 -> if (batch.isEmpty()) side?.takeIf { it != 0 } else firstSide
            else -> -firstSide
        }
        if (side == null || side != expected) {
            batch.clear()
            return
        }
        if (started == null) started = at
        if (templates.size == 1) firstSide = side
        batch.add(vector.copyOf())
        if (batch.size == 3) {
            templates.add(pool(batch))
            batch.clear()
            if (templates.size == 3) finished = at
        }
    }

    fun consume(now: Long): List<FloatArray>? {
        val result = finished?.takeIf { now - it in 0..15_000_000_000L }?.let { templates.toList() }
        reset()
        return result
    }
}

/** No identity hold timer. Re-score the rolling descriptor on every confirmed frame. */
class IdentityWindow {
    private val recent = ArrayDeque<FloatArray>()
    private var last: Long? = null
    private var previousCandidate: String? = null

    fun reset() {
        recent.clear()
        previousCandidate = null
        last = null
    }

    fun observe(at: Long, vector: FloatArray): FloatArray {
        require(isValidEmbedding(vector))
        if (last?.let { at - it !in 1..MAX_GAP_NS } == true ||
            recent.any { cosineSimilarity(it, vector) < CONTINUITY }) reset()
        last = at
        if (recent.size == 4) recent.removeFirst()
        recent.addLast(vector.copyOf())
        return pool(recent)
    }

    fun confirm(candidate: String?): Boolean {
        val confirmed = candidate != null && candidate == previousCandidate
        previousCandidate = candidate
        return confirmed
    }
}

fun templateScore(templates: List<FloatArray>, query: FloatArray): Double {
    val scores = templates.map { cosineSimilarity(it, query) }.sortedDescending()
    return if (scores.size == 1) scores.first() else .7 * scores[0] + .3 * scores[1]
}
