package pro.edgevision.lab.inference

import org.junit.Assert.*
import org.junit.Test

class RuntimeProfileTest {
    @Test
    fun profilesShareTheSameBackpressureAndTimeoutForThreadComparisons() {
        val baseline = RuntimeProfile.parse("baseline")
        val single = RuntimeProfile.parse("single-thread")
        assertEquals(2, baseline.ortIntraOpThreads)
        assertEquals(1, single.ortIntraOpThreads)
        assertEquals(0, baseline.ortInterOpThreads)
        assertEquals(1, single.ortInterOpThreads)
        for (profile in listOf(baseline, single)) {
            assertEquals(1, profile.semaphorePermits)
            assertEquals(2, profile.serviceQueueCapacity)
            assertEquals(2_000L, profile.binderTimeoutMs)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownProfile() {
        RuntimeProfile.parse("typo")
    }
}
