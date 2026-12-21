package pro.edgevision.lab.inference

enum class EyeDemand { OFF, PREVIEW, CHALLENGE }
enum class EyePlan { IDLE, WAIT, RUN, THERMAL_PAUSE }

/** Single inference worker only. Never queue an additional frame or retain a camera buffer. */
class EyeWorkPolicy {
    private var lastRun: Long? = null
    private var cost = 0L
    private var demand = EyeDemand.OFF
    var runs = 0
        private set
    var skipped = 0
        private set

    fun next(now: Long, requested: EyeDemand, eligible: Boolean, thermal: Int): EyePlan {
        if (demand != requested) {
            demand = requested
            lastRun = null
            runs = 0
            skipped = 0
        }
        if (requested == EyeDemand.OFF) return EyePlan.IDLE
        // Android THERMAL_STATUS_SEVERE and above.
        if (thermal >= 3) return EyePlan.THERMAL_PAUSE
        val base = if (requested == EyeDemand.CHALLENGE) 50L else 180L
        val gap = maxOf(base * 1_000_000, cost * 4) * (if (thermal == 2) 2 else 1)
        if (!eligible || lastRun?.let { now - it < gap } == true) {
            skipped++
            return EyePlan.WAIT
        }
        lastRun = now
        runs++
        return EyePlan.RUN
    }

    fun recordCost(nanos: Long) {
        // Smooth spikes such as cold startup. Limit the sampling period after a slow inference.
        cost = (3 * cost + nanos.coerceIn(0, 100_000_000)) / 4
    }
}
