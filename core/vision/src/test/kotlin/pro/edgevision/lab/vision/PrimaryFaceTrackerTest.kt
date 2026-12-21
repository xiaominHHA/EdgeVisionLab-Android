package pro.edgevision.lab.vision

import org.junit.Assert.*
import org.junit.Test

class PrimaryFaceTrackerTest {
    private val tracker = PrimaryFaceTracker()
    private val a = FaceDetectionResult(40f, 40f, 60f, 60f, .9f, emptyList())
    private val b = a.copy(left = 5f, right = 25f)
    private val large = b.copy(right = 45f, bottom = 80f)
    private fun at(t: Long, vararg faces: FaceDetectionResult) = tracker.select(faces.toList(), 100, 100, t)

    @Test fun handlesReorderingAndPersistentChallengers() {
        assertEquals(1, at(1, b, a))
        assertEquals(0, at(2, a, large))
        assertEquals(1, at(3, large, a))
        assertEquals(0, at(4, large, a))
    }

    @Test fun expiresOnMissingOrOldObservations() {
        at(1, a)
        assertNull(at(2, b.copy(left = Float.NaN)))
        assertEquals(1, at(3, a, large))
        assertEquals(0, at(4, a))
        assertEquals(1, at(600_000_005, a, large))
        assertNull(at(600_000_006))
    }
}
