package pro.edgevision.lab.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Geometry-only preview focus. Never authorizes recognition or changes detector output. */
class PrimaryFaceTracker {
    private var previous: FaceDetectionResult? = null
    private var lastNs = 0L
    private var challenger: FaceDetectionResult? = null
    private var wins = 0

    fun select(faces: List<FaceDetectionResult>, width: Int, height: Int, now: Long): Int? {
        require(width > 0 && height > 0)
        val valid = faces.indices.filter {
            val f = faces[it]
            f.right > f.left && f.bottom > f.top && f.confidence in 0f..1f &&
                listOf(f.left, f.top, f.right, f.bottom).all(Float::isFinite)
        }
        fun rank(i: Int): Float {
            val f = faces[i]
            val dx = abs((f.left + f.right) / width - 1f).coerceAtMost(1f)
            val dy = abs((f.top + f.bottom) / height - 1f).coerceAtMost(1f)
            return area(f) * (.5f + .5f * f.confidence) * (1f - .25f * (dx + dy))
        }
        val best = valid.maxByOrNull(::rank)
        val old = previous?.takeIf { now - lastNs in 1..500_000_000L }
        val current = old?.let { box ->
            valid.maxByOrNull { overlap(box, faces[it]) }?.takeIf { overlap(box, faces[it]) >= .35f }
        }
        var selected = current ?: best
        if (current != null && best != null && rank(best) > rank(current) * 1.4f) {
            wins = if ((challenger?.let { overlap(it, faces[best]) } ?: 0f) >= .35f) wins + 1 else 1
            challenger = faces[best]
            if (wins >= 3) selected = best
        } else {
            wins = 0
            challenger = null
        }
        previous = selected?.let { faces[it] }
        lastNs = now
        return selected
    }

    private fun area(f: FaceDetectionResult) = (f.right - f.left) * (f.bottom - f.top)

    private fun overlap(a: FaceDetectionResult, b: FaceDetectionResult): Float {
        val intersection = max(0f, min(a.right, b.right) - max(a.left, b.left)) *
            max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        return intersection / (area(a) + area(b) - intersection)
    }
}
