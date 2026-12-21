package pro.edgevision.lab.ipc

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import pro.edgevision.lab.inference.*
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class InferenceService : Service() {
    private val profile by lazy { edgeVisionRuntimeProfile() }
    private val engine by lazy {
        AndroidFaceEngine(File(filesDir, "models"), profile.ortIntraOpThreads, profile.ortInterOpThreads)
    }
    private val backend by lazy { LocalInferenceBackend(Process.myPid(), SystemClock::elapsedRealtimeNanos, engine, engine::ready) }

    private val executor by lazy {
        object : ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(profile.serviceQueueCapacity),
            { Thread(it, "edge-infer-worker") },
        ) {
            override fun terminated() = engine.close()
        }
    }

    private val requests = AtomicLong()
    private val successes = AtomicLong()
    private val failures = AtomicLong()

    private val endpoint = object : IInferenceService.Stub() {
        override fun infer(id: Long, sentAtNs: Long, callerPid: Int, deadlineMs: Long, padBgr: ByteArray, alignedRgb: ByteArray, callback: IInferenceCallback) {
            val received = SystemClock.elapsedRealtimeNanos()
            val count = requests.incrementAndGet()
            if (count == 1L || count % 60L == 0L) {
                Log.i("EdgeVisionDiag", "event=binder_service_request pid=${Process.myPid()} request_id=$id requests=$count")
            }
            val failure = FaceInferenceResult(id, InferenceStatus.FAILED, callerPid, Process.myPid(), sentAtNs, received)
            try {
                val request = FaceInferenceRequest(id, sentAtNs, callerPid, padBgr, alignedRgb)
                executor.execute {
                    awaitDebugBinderProbe(this@InferenceService, id)
                    if (SystemClock.elapsedRealtime() < deadlineMs) {
                        reply(callback, backend.execute(request).copy(receivedAtNs = received))
                    } else {
                        reply(callback, failure.copy(status = InferenceStatus.TIMEOUT, failureReason = InferenceFailure.BINDER_TIMEOUT))
                    }
                }
            } catch (_: IllegalArgumentException) {
                reply(callback, failure.copy(failureReason = InferenceFailure.INVALID_REQUEST))
            } catch (_: RejectedExecutionException) {
                reply(callback, failure.copy(failureReason = InferenceFailure.QUEUE_FULL))
            }
        }
    }

    override fun onBind(intent: Intent): IInferenceService.Stub {
        Log.i("EdgeVisionDiag", "event=binder_service_bound pid=${Process.myPid()} session_state=LAZY ${engine.availability()}")
        return endpoint
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun reply(callback: IInferenceCallback, result: FaceInferenceResult) {
        val accepted = result.status == InferenceStatus.READY
        val count = if (accepted) successes.incrementAndGet() else failures.incrementAndGet()
        if (count == 1L || count % 60L == 0L || !accepted && result.failureReason != InferenceFailure.MODEL_MISSING) {
            val elapsed = result.receivedAtNs?.let { SystemClock.elapsedRealtimeNanos() - it }
            Log.i("EdgeVisionDiag", "event=binder_service_result pid=${Process.myPid()} request_id=${result.id} " +
                "status=${result.status} reason=${result.failureReason ?: "NONE"} requests=${requests.get()} " +
                "success=${successes.get()} failures=${failures.get()} duration_ns=$elapsed ${engine.availability()}")
        }
        val payload = Bundle().apply {
            result.failureReason?.let { putString("failureReason", it.name) }
            putString("status", result.status.name)
            putInt("workerPid", Process.myPid())
            result.receivedAtNs?.let { putLong("received", it) }
            result.startedAtNs?.let { putLong("started", it) }
            result.finishedAtNs?.let { putLong("finished", it) }
            result.padPredictedScore?.let { putFloat("padPredictedScore", it) }
            result.liveScore?.let { putFloat("liveScore", it) }
            result.embedding?.let { putFloatArray("embedding", it) }
            result.padLatencyNs?.let { putLong("padNs", it) }
            result.recognitionLatencyNs?.let { putLong("recognitionNs", it) }
            result.padClass?.let { putInt("padClass", it) }
        }
        try {
            callback.completed(result.id, payload)
        } catch (_: RemoteException) {
            Log.w("EdgeVisionDiag", "event=binder_reply_failed pid=${Process.myPid()} request_id=${result.id}")
        }
    }
}
