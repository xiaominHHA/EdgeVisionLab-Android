package pro.edgevision.lab.inference

import org.junit.Assert.assertEquals
import org.junit.Test

class EyeWorkPolicyTest {
    private val policy = EyeWorkPolicy()

    @Test fun skipsIneligibleAndThrottlesBeforeOverheating() {
        assertEquals(EyePlan.IDLE, policy.next(0, EyeDemand.OFF, true, 0))
        assertEquals(EyePlan.WAIT, policy.next(1, EyeDemand.PREVIEW, false, 0))
        assertEquals(EyePlan.RUN, policy.next(2, EyeDemand.PREVIEW, true, 0))
        assertEquals(EyePlan.WAIT, policy.next(200_000_000, EyeDemand.PREVIEW, true, 2))
        assertEquals(EyePlan.THERMAL_PAUSE, policy.next(500_000_000, EyeDemand.PREVIEW, true, 3))
        assertEquals(1, policy.runs)
    }

    @Test fun actionResamplesFasterButRespectsCostBudget() {
        policy.next(0, EyeDemand.PREVIEW, true, 0)
        assertEquals(EyePlan.RUN, policy.next(1, EyeDemand.CHALLENGE, true, 0))
        assertEquals(EyePlan.RUN, policy.next(60_000_001, EyeDemand.CHALLENGE, true, 0))
        policy.recordCost(100_000_000)
        assertEquals(EyePlan.WAIT, policy.next(120_000_001, EyeDemand.CHALLENGE, true, 0))
        assertEquals(EyePlan.RUN, policy.next(160_000_001, EyeDemand.CHALLENGE, true, 0))
    }
}
