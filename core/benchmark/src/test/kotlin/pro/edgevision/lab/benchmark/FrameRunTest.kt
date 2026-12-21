package pro.edgevision.lab.benchmark

import org.junit.Assert.*
import org.junit.Test

class FrameRunTest {
    @Test
    fun boundedRunCountsOnlyDropsDuringItsOwnWindow() {
        val run = FrameRun(2)
        assertTrue(run.append(FrameSample(1, 0, 5, 10), 8))
        assertTrue(run.append(FrameSample(2, 1_000, 1_005, 1_010), 11))
        assertFalse(run.append(FrameSample(3, 2_000, 2_005, 2_010), 20))
        assertEquals(2, run.summary().samples)
        assertEquals(0.6, requireNotNull(run.summary().dropRate), 1e-9)
    }
}
