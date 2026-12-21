package pro.edgevision.lab.inference

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceSimilarityTest {
    @Test
    fun comparesDirectionsAndRejectsMissingNorm() {
        val a = FloatArray(512).apply { this[15] = 2f }
        val b = FloatArray(512).apply { this[15] = -8f }
        val c = FloatArray(512).apply { this[16] = 1f }
        assertEquals(1.0, cosineSimilarity(a, a), 1e-9)
        assertEquals(-1.0, cosineSimilarity(a, b), 1e-9)
        assertEquals(0.0, cosineSimilarity(a, c), 1e-9)
        assertEquals(-1.0, cosineSimilarity(a, FloatArray(512)), 1e-9)
    }
}
