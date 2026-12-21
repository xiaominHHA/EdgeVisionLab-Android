package pro.edgevision.lab

import android.content.Context
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import pro.edgevision.lab.inference.FaceInferenceRequest
import pro.edgevision.lab.inference.FaceInferenceResult
import pro.edgevision.lab.inference.InferenceFailure
import pro.edgevision.lab.inference.InferenceStatus
import pro.edgevision.lab.ipc.RemoteInferenceBackend
import pro.edgevision.lab.vision.FrameScheduler
import java.io.File
import java.util.concurrent.TimeUnit

internal class BinderInFlightCheck(private val context: Context) {
    fun run(): String = runBlocking {
        val directory = File(context.cacheDir, "binder-recovery-test")
        check(directory.isDirectory || directory.mkdirs())
        fun request(id: Long) = FaceInferenceRequest(id, SystemClock.elapsedRealtimeNanos(), Process.myPid(),
            ByteArray(80 * 80 * 3), ByteArray(112 * 112 * 3))

        RemoteInferenceBackend(context).use { backend ->
            backend.connect()
            withTimeout(10_000) { backend.stats.first { it.connected } }
            FrameScheduler().use { scheduler ->
                suspend fun awaitPermit() = withTimeout(2_000) {
                    while (scheduler.snapshot().available != 1) delay(5)
                }
                suspend fun readyProbe(): FaceInferenceResult = withTimeout(25_000) {
                    var result: FaceInferenceResult
                    do {
                        val reply = CompletableDeferred<FaceInferenceResult>()
                        val job = checkNotNull(scheduler.submit { id ->
                            val outcome = runBlocking { backend.infer(request(id)) }
                            check(outcome.id == id)
                            reply.complete(outcome)
                        })
                        job.get(5, TimeUnit.SECONDS)
                        awaitPermit()
                        result = reply.await()
                        if (result.status == InferenceStatus.TIMEOUT) delay(100)
                    } while (result.status == InferenceStatus.TIMEOUT)
                    check(result.status == InferenceStatus.READY ||
                        (result.status == InferenceStatus.MODEL_UNAVAILABLE && result.failureReason == InferenceFailure.MODEL_MISSING))
                    result
                }

                var previous = readyProbe()
                val cycles = 3
                repeat(cycles) {
                    val oldPid = requireNotNull(previous.workerPid)
                    check(oldPid > 0 && oldPid != Process.myPid())
                    val started = CompletableDeferred<Long>()
                    val reply = CompletableDeferred<FaceInferenceResult>()
                    val job = checkNotNull(scheduler.submit { id ->
                        val armed = File(directory, "${-id}.arm")
                        val entered = File(directory, "${-id}.entered")
                        check(!entered.exists() && armed.createNewFile())
                        try {
                            started.complete(id)
                            reply.complete(runBlocking { backend.infer(request(-id)) })
                        } finally {
                            armed.delete()
                            entered.delete()
                        }
                    })
                    val id = withTimeout(5_000) { started.await() }
                    val entered = File(directory, "${-id}.entered")
                    withTimeout(5_000) {
                        while (!entered.isFile) {
                            check(!job.isDone) { "Request $id ended before reaching the worker barrier" }
                            delay(5)
                        }
                    }
                    check(!job.isDone && !reply.isCompleted && scheduler.snapshot().inFlight == 1)
                    check(scheduler.submit { error("Unexpected admission while a permit is held") } == null)
                    Process.killProcess(oldPid)
                    job.get(5, TimeUnit.SECONDS)
                    awaitPermit()
                    val failed = reply.await()
                    check(failed.id == -id && failed.status == InferenceStatus.DISCONNECTED &&
                        failed.failureReason == InferenceFailure.BINDER_DISCONNECTED && failed.workerPid == null) {
                        "Request $id ended with ${failed.status}/${failed.failureReason}"
                    }
                    check(scheduler.snapshot().available == 1 && scheduler.snapshot().inFlight == 0)
                    withTimeout(10_000) { backend.stats.first { it.connected } }
                    val recovered = readyProbe()
                    check(recovered.id > id && recovered.workerPid != null && recovered.workerPid != oldPid &&
                        recovered.workerPid != Process.myPid() && recovered.status == previous.status)
                    check(scheduler.snapshot().available == 1 && scheduler.snapshot().inFlight == 0)
                    previous = recovered
                }
                check(scheduler.snapshot().dropped == cycles.toLong())
                "PASS Binder in-flight recovery cycles=$cycles recovered_status=${previous.status}"
            }
        }
    }
}
