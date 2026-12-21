package pro.edgevision.lab.benchmark

class FrameRun(private val limit: Int? = 300) {
    private val frames = ArrayList<FrameSample>(limit?.coerceAtMost(1024) ?: 512)
    private var firstDropCount = 0L
    private var lastDropCount = 0L

    init { require(limit == null || limit > 0) }

    fun append(frame: FrameSample, dropped: Long): Boolean {
        if (limit != null && frames.size == limit) return false
        if (frames.isEmpty()) firstDropCount = dropped
        require(dropped >= lastDropCount)
        lastDropCount = dropped
        frames.add(frame)
        return true
    }

    val drops: Long get() = lastDropCount - firstDropCount

    fun summary(): BenchmarkSummary {
        val window = if (frames.isEmpty()) 0 else frames.last().finishedAtNs - frames.first().acceptedAtNs
        return summarize(frames, drops, window)
    }
}
