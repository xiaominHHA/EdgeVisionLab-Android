package pro.edgevision.lab.vision

import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class NamedThreadFactory(private val prefix: String) : ThreadFactory {
    private val sequence = AtomicLong()
    override fun newThread(task: Runnable) = Thread(task, "$prefix-${sequence.incrementAndGet()}")
}

data class SchedulingStats(val available: Int, val inFlight: Int, val processed: Long, val dropped: Long)

class FrameScheduler(private val capacity: Int = 1, onDrained: () -> Unit = {}) : AutoCloseable {
    init { require(capacity > 0) }

    private val permits = Semaphore(capacity)
    private companion object { val nextId = AtomicLong() }
    private val processed = AtomicLong()
    private val dropped = AtomicLong()
    private val worker = object : ThreadPoolExecutor(
        1, 1, 0, TimeUnit.MILLISECONDS, LinkedBlockingQueue(capacity),
        NamedThreadFactory("edge-infer-worker"),
    ) { override fun terminated() = onDrained() }

    fun snapshot(): SchedulingStats {
        val available = permits.availablePermits()
        return SchedulingStats(available, capacity - available, processed.get(), dropped.get())
    }

    fun submit(task: (Long) -> Unit): FutureTask<Unit>? = submit({ Unit }) { id, _ -> task(id) }

    fun <T> submit(
        prepare: () -> T,
        discard: (T) -> Unit = {},
        task: (Long, T) -> Unit,
    ): FutureTask<Unit>? {
        if (worker.isShutdown || !permits.tryAcquire()) {
            dropped.incrementAndGet()
            return null
        }
        val input = try {
            prepare()
        } catch (failure: Throwable) {
            permits.release()
            throw failure
        }
        val id = nextId.incrementAndGet()
        fun discardAndRelease() {
            try { discard(input) } finally { permits.release() }
        }
        var enteredTask = false
        val job = object : FutureTask<Unit>({
            enteredTask = true
            task(id, input)
            processed.incrementAndGet()
            Unit
        }) {
            override fun run() {
                try { super.run() } finally {
                    if (enteredTask) permits.release() else discardAndRelease()
                }
            }

            override fun done() {
                if (isCancelled && worker.remove(this)) discardAndRelease()
            }
        }
        return try {
            worker.execute(job)
            job
        } catch (_: RejectedExecutionException) {
            dropped.incrementAndGet()
            discardAndRelease()
            null
        }
    }

    override fun close() {
        // Drain queued work so each acquired permit has exactly one release path.
        worker.shutdown()
    }
}
