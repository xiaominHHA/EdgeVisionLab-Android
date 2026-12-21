package pro.edgevision.lab.vision

import org.junit.Assert.*
import org.junit.Test

class AdaptiveCadenceTest {
    private val policy = AdaptiveCadence()
    private fun due(ms: Long, cpu: Double? = null, thermal: Int? = null) =
        policy.due(ms * 1_000_000, cpu, thermal)

    @Test fun neverChargesRejectedSubmission() {
        assertTrue(due(0))
        policy.admitted(0)
        assertFalse(due(49))
        assertTrue(due(50))
        assertTrue(due(51))
    }

    @Test fun cpuHysteresisAndMissingSensors() {
        policy.admitted(0)
        assertFalse(due(80, 180.0))
        assertFalse(due(90, 150.0))
        assertTrue(due(91, 140.0))
        assertTrue(due(92, 160.0))
        assertTrue(due(93, Double.NaN))
    }

    @Test fun thermalAndSmoothedLatency() {
        policy.admitted(0)
        policy.completed(100_000_000)
        assertFalse(due(94))
        assertTrue(due(95))
        policy.completed(180_000_000)
        assertFalse(due(100))
        assertTrue(due(114))
        assertFalse(due(199, thermal = 2))
        assertFalse(due(399, thermal = 3))
        assertTrue(due(400, thermal = 3))
    }
}
