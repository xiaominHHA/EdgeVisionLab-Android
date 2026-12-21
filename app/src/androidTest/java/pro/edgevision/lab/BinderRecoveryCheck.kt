package pro.edgevision.lab

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import pro.edgevision.lab.inference.FaceInferenceRequest
import pro.edgevision.lab.inference.FaceInferenceResult
import pro.edgevision.lab.inference.InferenceFailure
import pro.edgevision.lab.inference.InferenceStatus
import pro.edgevision.lab.ipc.RemoteInferenceBackend
import java.io.File
import java.security.MessageDigest

internal class BinderRecoveryCheck(private val context: Context) {
    fun run(requireModels: Boolean = false): String = runBlocking {
        RemoteInferenceBackend(context).use { backend ->
            val now = SystemClock::elapsedRealtimeNanos
            fun request(id: Long) = FaceInferenceRequest(id, now(), Process.myPid(),
                ByteArray(80 * 80 * 3), ByteArray(112 * 112 * 3))
            val disconnected = backend.infer(request(201))
            check(disconnected.status == InferenceStatus.DISCONNECTED && disconnected.failureReason == InferenceFailure.NOT_CONNECTED)
            check(backend.stats.value.sent == 0L && backend.stats.value.completed == 0L)
            backend.connect()
            withTimeout(10_000) { backend.stats.first { it.connected } }
            var nextId = 202L
            var firstReplyAt: Long? = null
            suspend fun probe(): FaceInferenceResult = withTimeout(20_000) {
                var result: FaceInferenceResult
                do {
                    val id = nextId++
                    result = backend.infer(request(id))
                    check(result.id == id)
                    if (result.workerPid != null && firstReplyAt == null) firstReplyAt = now()
                    if (result.status == InferenceStatus.TIMEOUT) delay(100)
                } while (result.status == InferenceStatus.TIMEOUT)
                check(result.status == InferenceStatus.READY ||
                    (!requireModels && result.status == InferenceStatus.MODEL_UNAVAILABLE &&
                        result.failureReason == InferenceFailure.MODEL_MISSING)) {
                    "Binder probe failed: ${result.status}/${result.failureReason}"
                }
                result
            }
            val first = probe()
            val before = backend.stats.value
            check(before.sent >= 1L && before.completed >= 1L)
            val oldPid = requireNotNull(first.workerPid)
            check(oldPid > 0 && oldPid != Process.myPid())

            // Observe the transitions before killing the same-UID worker.
            val transitions = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(10_000) {
                    backend.stats.first { !it.connected }
                    val lostAt = now()
                    backend.stats.first { it.connected }
                    lostAt to now()
                }
            }
            val killedAt = now()
            Process.killProcess(oldPid)
            val (lostAt, connectedAt) = transitions.await()
            firstReplyAt = null
            val recovered = probe()
            val recoveredAt = now()
            val newPid = requireNotNull(recovered.workerPid)
            check(newPid > 0 && newPid != oldPid && newPid != Process.myPid())
            check(recovered.status == first.status && recovered.failureReason == first.failureReason) {
                "Recovered Binder probe failed: ${recovered.status}/${recovered.failureReason}"
            }
            val after = backend.stats.value
            check(after.completed > before.completed)
            check(after.sent - before.sent == after.timedOut - before.timedOut + 1)
            check(after.successful == before.successful + if (recovered.status == InferenceStatus.READY) 1 else 0)
            val models = File(context.filesDir, "models")
            val hashes = listOf("MiniFASNetV2.onnx", "edgeface_xxs.onnx").joinToString(" ") { name ->
                val file = File(models, name)
                "$name=${if (file.isFile) sha256(file) else "absent"}"
            }
            "PASS Binder idle-worker recovery status=${recovered.status} old_pid=$oldPid new_pid=$newPid " +
                "disconnect_ns=${lostAt - killedAt} reconnect_ns=${connectedAt - killedAt} " +
                "first_reply_ns=${requireNotNull(firstReplyAt) - killedAt} recovered_ns=${recoveredAt - killedAt} " +
                "initial_timeouts=${before.timedOut} recovery_timeouts=${after.timedOut - before.timedOut} " +
                "ort_version=${OrtEnvironment.getEnvironment().version} $hashes"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
