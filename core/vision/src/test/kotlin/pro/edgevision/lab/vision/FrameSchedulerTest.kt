package pro.edgevision.lab.vision

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class FrameSchedulerTest {
    @Test
    fun prepareFailureAndWorkerFailureReturnPermit() {
        FrameScheduler().use { scheduler ->
            assertThrows(IllegalStateException::class.java) {
                scheduler.submit({ error("frame conversion failed") }) { _, _ -> }
            }
            assertEquals(1, scheduler.snapshot().available)
            val failed = requireNotNull(scheduler.submit { error("inference failed") })
            assertThrows(ExecutionException::class.java) { failed.get(2, TimeUnit.SECONDS) }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (scheduler.snapshot().available == 0 && System.nanoTime() < deadline) Thread.yield()
            assertEquals(1, scheduler.snapshot().available)
        }
    }

    @Test
    fun cancelQueuedWorkReleasesExactlyOnePermit() {
        FrameScheduler(2).use { scheduler ->
            val started = CountDownLatch(1)
            val finish = CountDownLatch(1)
            try {
                assertNotNull(scheduler.submit {
                    started.countDown()
                    finish.await(2, TimeUnit.SECONDS)
                })
                assertTrue(started.await(2, TimeUnit.SECONDS))
                var discarded = 0
                val queued = requireNotNull(scheduler.submit({ 3 }, discard = { discarded += it }) { _, _ ->
                    error("must not execute")
                })
                assertNull(scheduler.submit { error("must be dropped") })
                assertTrue(queued.cancel(false))
                assertEquals(3, discarded)
                assertEquals(1, scheduler.snapshot().available)
                assertEquals(1L, scheduler.snapshot().dropped)
            } finally {
                finish.countDown()
            }
        }
    }

    @Test
    fun shutdownDuringPreparationDiscardsTheInputAndReturnsThePermit() {
        val scheduler = FrameScheduler()
        var discarded = 0
        val rejected = scheduler.submit({
            scheduler.close()
            3
        }, discard = { discarded += it }) { _, _ -> error("must not execute") }
        assertNull(rejected)
        assertEquals(3, discarded)
        assertEquals(1, scheduler.snapshot().available)
        assertEquals(1L, scheduler.snapshot().dropped)
    }

    @Test
    fun runningCancellationKeepsPermitUntilWorkerActuallyLeaves() {
        val started = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val drained = CountDownLatch(1)
        val scheduler = FrameScheduler(onDrained = { drained.countDown() })
        try {
            val task = requireNotNull(scheduler.submit {
                started.countDown()
                unblock.await(3, TimeUnit.SECONDS)
            })
            assertTrue(started.await(2, TimeUnit.SECONDS))
            assertTrue(task.cancel(false))
            assertEquals(0, scheduler.snapshot().available)
            assertNull(scheduler.submit { error("must not run") })
        } finally {
            unblock.countDown()
            scheduler.close()
        }
        assertTrue(drained.await(2, TimeUnit.SECONDS))
        assertEquals(1, scheduler.snapshot().available)
        assertNull(scheduler.submit { error("closed scheduler") })
        assertEquals(1, scheduler.snapshot().available)
    }

    @Test
    fun timeoutAndInterruptReleaseOnePermit() {
        val started = CountDownLatch(1)
        val drained = CountDownLatch(1)
        val scheduler = FrameScheduler(onDrained = { drained.countDown() })
        try {
            val task = requireNotNull(scheduler.submit {
                started.countDown()
                CountDownLatch(1).await()
            })
            assertTrue(started.await(2, TimeUnit.SECONDS))
            assertThrows(java.util.concurrent.TimeoutException::class.java) { task.get(10, TimeUnit.MILLISECONDS) }
            assertTrue(task.cancel(true))
        } finally { scheduler.close() }
        assertTrue(drained.await(2, TimeUnit.SECONDS))
        assertEquals(1, scheduler.snapshot().available)
    }
}
