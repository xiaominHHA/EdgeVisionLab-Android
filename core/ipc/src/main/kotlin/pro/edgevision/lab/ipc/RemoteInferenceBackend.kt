package pro.edgevision.lab.ipc

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import android.os.SystemClock
import android.os.Process
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import pro.edgevision.lab.inference.*

data class IpcStats(
    val connected: Boolean = false,
    val sent: Long = 0,
    val completed: Long = 0,
    val timedOut: Long = 0,
    val lastRoundTripNs: Long? = null,
    val successful: Long = 0,
    val failed: Long = 0,
)

class RemoteInferenceBackend(
    context: Context,
    private val profile: RuntimeProfile = context.edgeVisionRuntimeProfile(),
) : InferenceBackend, AutoCloseable {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableStats = MutableStateFlow(IpcStats())
    val stats = mutableStats.asStateFlow()
    private var binder: IBinder? = null
    private var connection: ServiceConnection? = null
    private var death: IBinder.DeathRecipient? = null
    private var retry: Job? = null
    private var backoff = 250L
    private var closed = false
    private val pending = mutableMapOf<Long, CompletableDeferred<Bundle?>>()

    fun connect() {
        scope.launch { if (connection == null && !closed) bind() }
    }

    private fun bind() {
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (connection !== this) return
                val recipient = IBinder.DeathRecipient {
                    scope.launch { if (binder === service) reconnect() }
                }
                try {
                    service.linkToDeath(recipient, 0)
                } catch (_: RemoteException) {
                    reconnect()
                    return
                }
                binder = service
                death = recipient
                backoff = 250L
                retry?.cancel()
                mutableStats.value = mutableStats.value.copy(connected = true)
                diagnostic("binder_connection", "status=CONNECTED")
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (connection === this) reconnect()
            }

            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
        }
        connection = link
        val bound = try {
            app.bindService(Intent(app, InferenceService::class.java), link, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        }
        if (!bound) {
            diagnostic("binder_connection", "status=BIND_FAILED")
            connection = null
            reconnect()
        }
    }

    private fun disconnect() {
        val wasConnected = binder != null
        death?.let { binder?.unlinkToDeath(it, 0) }
        death = null
        binder = null
        val link = connection
        connection = null
        if (link != null) {
            try { app.unbindService(link) } catch (_: IllegalArgumentException) {
                diagnostic("binder_connection", "status=ALREADY_UNBOUND")
            }
        }
        pending.values.forEach { it.complete(null) }
        pending.clear()
        mutableStats.value = mutableStats.value.copy(connected = false)
        if (wasConnected) diagnostic("binder_connection", "status=DISCONNECTED")
    }

    private fun reconnect() {
        disconnect()
        retry?.cancel()
        if (closed) return
        retry = scope.launch {
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(8_000)
            if (connection == null) bind()
        }
    }

    override suspend fun infer(request: FaceInferenceRequest): FaceInferenceResult =
        withContext(Dispatchers.Main.immediate) {
            val base = FaceInferenceResult(request.id, InferenceStatus.DISCONNECTED, request.callerPid, sentAtNs = request.sentAtNs)
            val start = SystemClock.elapsedRealtimeNanos()
            val deadlineMs = SystemClock.elapsedRealtime() + profile.binderTimeoutMs
            fun failure(status: InferenceStatus, reason: InferenceFailure) =
                report(base.copy(status = status, failureReason = reason), start, hasReply = false)

            val service = binder ?: return@withContext failure(InferenceStatus.DISCONNECTED, InferenceFailure.NOT_CONNECTED)
            if (pending.containsKey(request.id)) {
                return@withContext failure(InferenceStatus.FAILED, InferenceFailure.DUPLICATE_REQUEST)
            }
            val reply = CompletableDeferred<Bundle?>()
            pending[request.id] = reply
            try {
                val callback = object : IInferenceCallback.Stub() {
                    override fun completed(id: Long, payload: Bundle) {
                        if (id == request.id) reply.complete(payload)
                        else diagnostic("binder_callback", "status=INVALID_REQUEST_ID expected_id=${request.id} request_id=$id")
                    }
                }
                IInferenceService.Stub.asInterface(service).infer(
                    request.id, request.sentAtNs, request.callerPid, deadlineMs, request.padBgr, request.alignedRgb, callback,
                )
                mutableStats.value = mutableStats.value.let { it.copy(sent = it.sent + 1) }
                val sent = mutableStats.value.sent
                if (sent == 1L || sent % 60L == 0L) diagnostic("binder_send", "request_id=${request.id} sent=$sent")
                val outcome = withTimeoutOrNull(deadlineMs - SystemClock.elapsedRealtime()) { Box(reply.await()) }
                if (outcome == null) {
                    return@withContext failure(InferenceStatus.TIMEOUT, InferenceFailure.BINDER_TIMEOUT)
                }
                val payload = outcome.payload
                    ?: return@withContext failure(InferenceStatus.DISCONNECTED, InferenceFailure.BINDER_DISCONNECTED)
                val decoded = try {
                    base.copy(
                        status = InferenceStatus.valueOf(requireNotNull(payload.getString("status"))),
                        workerPid = payload.getInt("workerPid"),
                        receivedAtNs = payload.optionalLong("received"),
                        startedAtNs = payload.optionalLong("started"),
                        finishedAtNs = payload.optionalLong("finished"),
                        padPredictedScore = payload.getFloat("padPredictedScore").takeIf { payload.containsKey("padPredictedScore") },
                        liveScore = payload.getFloat("liveScore").takeIf { payload.containsKey("liveScore") },
                        embedding = payload.getFloatArray("embedding"),
                        padLatencyNs = payload.optionalLong("padNs"),
                        recognitionLatencyNs = payload.optionalLong("recognitionNs"),
                        padClass = payload.getInt("padClass").takeIf { payload.containsKey("padClass") },
                        failureReason = payload.getString("failureReason")?.let { InferenceFailure.valueOf(it) },
                    )
                } catch (_: IllegalArgumentException) {
                    return@withContext failure(InferenceStatus.FAILED, InferenceFailure.INVALID_REPLY)
                }
                report(decoded, start, hasReply = true)
            } catch (_: RemoteException) {
                reconnect()
                failure(InferenceStatus.DISCONNECTED, InferenceFailure.BINDER_TRANSACT)
            } finally {
                if (pending[request.id] === reply) pending.remove(request.id)
                reply.cancel()
            }
        }

    private fun report(result: FaceInferenceResult, start: Long, hasReply: Boolean): FaceInferenceResult {
        val elapsed = SystemClock.elapsedRealtimeNanos() - start
        val old = mutableStats.value
        val ok = result.status == InferenceStatus.READY
        val updated = old.copy(
            completed = old.completed + if (hasReply) 1 else 0,
            successful = old.successful + if (ok) 1 else 0,
            failed = old.failed + if (ok) 0 else 1,
            timedOut = old.timedOut + if (result.status == InferenceStatus.TIMEOUT) 1 else 0,
            lastRoundTripNs = if (hasReply) elapsed else old.lastRoundTripNs,
        )
        mutableStats.value = updated
        val count = if (ok) updated.successful else updated.failed
        if (count == 1L || count % 60L == 0L || !ok && result.status != InferenceStatus.MODEL_UNAVAILABLE) {
            diagnostic("binder_result", "request_id=${result.id} worker_pid=${result.workerPid} " +
                "status=${result.status} reason=${result.failureReason ?: "NONE"} sent=${updated.sent} " +
                "completed=${updated.completed} success=${updated.successful} failures=${updated.failed} " +
                "timeout=${updated.timedOut} duration_ns=$elapsed")
        }
        return result
    }

    private fun diagnostic(event: String, fields: String) {
        Log.i("EdgeVisionDiag", "event=$event pid=${Process.myPid()} $fields")
    }

    override fun close() {
        scope.launch {
            closed = true
            retry?.cancel()
            disconnect()
            scope.cancel()
        }
    }

    private class Box(val payload: Bundle?)
    private fun Bundle.optionalLong(key: String): Long? = getLong(key).takeIf { containsKey(key) }
}
