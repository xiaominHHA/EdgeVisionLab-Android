package pro.edgevision.lab.inference

import org.junit.Assert.*
import org.junit.Test

class IdentityEvidenceTest {
    private val a = FloatArray(512).apply { this[0] = 1f }
    private val b = FloatArray(512).apply { this[1] = 1f }
    private val capture = PoseCapture()
    private var time = 0L

    private fun hold(offset: Float?, frames: Int = 3, vector: FloatArray = a) {
        repeat(frames) { capture.observe(++time, offset, vector) }
    }

    @Test fun noseIsScaleAndRollInvariant() {
        assertEquals(.2f, noseOffset(0f, 0f, 10f, 0f, 7f, 10f)!!, .001f)
        assertEquals(.2f, noseOffset(0f, 0f, 0f, 20f, -20f, 14f)!!, .001f)
        assertNull(noseOffset(1f, 1f, 1f, 1f, 1f, 1f))
        assertNull(noseOffset(1f, 1f, 5f, 1f, Float.NaN, 1f))
    }

    @Test fun oppositeSideAndConsecutiveSamplesRequired() {
        hold(0f)
        hold(.18f, 2)
        hold(null)
        hold(.18f, 1)
        assertEquals(PoseProgress(1, 1), capture.progress)
        hold(.18f)
        hold(.18f)
        assertEquals(PoseProgress(2, 0), capture.progress)
        hold(-.18f)
        assertEquals(3, capture.consume(time)!!.size)
        assertNull(capture.consume(time))
    }

    @Test fun wrongPersonOrLongGapLosesAllProgress() {
        hold(0f)
        hold(.2f, 1, b)
        assertEquals(0, capture.progress.poses)
        hold(0f)
        time += 800_000_000
        hold(.2f)
        assertEquals(0, capture.progress.poses)
    }

    @Test fun expiredAndIncompleteAreNotSaved() {
        hold(0f)
        assertNull(capture.consume(time))
        hold(0f)
        hold(-.2f)
        hold(.2f)
        assertNull(capture.consume(time + 15_000_000_001))
    }

    @Test fun noStaleNameOnSwitchGapOrRejection() {
        val w = IdentityWindow()
        fun frame(v: FloatArray, id: String?): Boolean {
            w.observe(++time, v)
            return w.confirm(id)
        }
        assertFalse(frame(a, "A"))
        assertTrue(frame(a, "A"))
        assertFalse(frame(b, "A"))
        assertFalse(frame(b, "B"))
        assertTrue(frame(b, "B"))
        assertFalse(frame(b, null))
        assertFalse(frame(b, "B"))
        time += 800_000_000
        assertFalse(frame(b, "B"))
        w.reset()
        assertFalse(frame(b, "B"))
    }

    @Test fun poolingCancelsOpposingNoiseAndCopiesInputs() {
        val w = IdentityWindow()
        val sample = a.copyOf().apply { this[1] = .4f }
        w.observe(1, sample)
        sample[1] = -.4f
        assertEquals(1.0, cosineSimilarity(a, w.observe(2, sample)), .00001)
    }

    @Test fun singleTemplateKeepsCosineAndThreeViewsNeedSupport() {
        assertEquals(1.0, templateScore(listOf(a), a), .00001)
        assertEquals(.7, templateScore(listOf(a, b, b), a), .00001)
    }
}
