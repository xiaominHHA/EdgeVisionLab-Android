package pro.edgevision.lab.vision

/** One instance per stream. Analyzer owns admission, worker feeds back processing cost. */
class AdaptiveCadence {
    private var service = 0L
    private var last: Long? = null
    private var pressured = false
    var intervalNs = 0L
        private set

    @Synchronized
    fun completed(elapsedNs: Long) {
        val sample = elapsedNs.coerceIn(1_000_000L, 300_000_000L)
        service = if (service == 0L) sample else (3 * service + sample) / 4
    }

    // CPU is process CPU in units of one core. Thermal values follow Android PowerManager.
    @Synchronized
    fun due(now: Long, cpu: Double?, thermal: Int?): Boolean {
        pressured = when {
            cpu == null || !cpu.isFinite() || cpu < 145 -> false
            cpu >= 175 -> true
            else -> pressured
        }
        val floor = when {
            thermal != null && thermal >= 3 -> 400L
            thermal == 2 -> 200L
            thermal == 1 -> 125L
            pressured -> 120L
            else -> 50L
        }
        val target = service * (if (pressured) 135 else 95) / 100
        intervalNs = maxOf(floor * 1_000_000L, target).coerceAtMost(400_000_000L)
        return last?.let { now - it >= intervalNs } ?: true
    }

    // Only successful semaphore admission advances the next deadline.
    fun admitted(now: Long) { last = now }
}
