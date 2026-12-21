package pro.edgevision.lab

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import java.nio.ByteBuffer
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import pro.edgevision.lab.benchmark.IdentityStatus
import pro.edgevision.lab.inference.FaceInferenceRequest
import pro.edgevision.lab.inference.FaceInferenceResult
import pro.edgevision.lab.inference.PadState
import pro.edgevision.lab.inference.InferenceStatus
import pro.edgevision.lab.inference.InferenceFailure
import pro.edgevision.lab.inference.LocalInferenceBackend
import pro.edgevision.lab.ipc.AndroidFaceEngine
import pro.edgevision.lab.ipc.EdgeFaceModel
import pro.edgevision.lab.ipc.MiniFasModel
import pro.edgevision.lab.vision.FaceDetectionResult
import pro.edgevision.lab.vision.FacePoint
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlin.math.abs

internal class AndroidQualityChecks(private val context: Context) {
    fun run(): String {
        preprocessing()
        yuvStrideAndRotation()
        CameraImageParityTest.verify()
        store()
        confirmation()
        val recovery = BinderRecoveryCheck(context).run()
        malformedSession()
        return "\nPASS preprocessing (rotation, crop bounds, BGR, RGB normalization)" +
            "\nPASS identity (legacy read, pose update, eyewear profiles, temporal confirmation, encryption, missing key)" +
            "\nPASS app PAD coordinator (Local/Remote, timeout, stale mode, enrollment denied/confirmed/one-use)" +
            "\n$recovery\nPASS malformed ORT session classification\n"
    }

    private fun preprocessing() {
        val bitmap = Bitmap.createBitmap(intArrayOf(Color.RED, Color.BLUE), 2, 1, Bitmap.Config.ARGB_8888)
        val rotated = rotateUprightBitmap(bitmap, 90)
        try {
            check(rotated.width == 1 && rotated.height == 2)
            check(rotated.getPixel(0, 0) == Color.RED && rotated.getPixel(0, 1) == Color.BLUE)
            val clipped = padCrop(rotated, FaceDetectionResult(-1f, -1f, 1f, 2f, 1f, emptyList()))
            check(clipped.size == 80 * 80 * 3)
        } finally { rotated.recycle() }

        val padBytes = ByteArray(80 * 80 * 3).apply { this[0] = 12; this[1] = 64; this[2] = 255.toByte() }
        val pad = MiniFasModel.prepare(padBytes)
        check(pad[0] == 12f && pad[6400] == 64f && pad[12800] == 255f)
        val edgeBytes = ByteArray(112 * 112 * 3).apply { this[0] = 255.toByte(); this[1] = 128.toByte() }
        val edge = EdgeFaceModel.prepare(edgeBytes)
        check(edge[0] == 1f && abs(edge[12544] - 1f / 255f) < 1e-6 && edge[25088] == -1f)
    }

    private fun yuvStrideAndRotation() {
        fun plane(raw: ByteArray, stride: Int, pixelStride: Int) =
            YuvPlane(ByteBuffer.wrap(raw).apply { position(1) }, stride, pixelStride)
        val luma = ByteArray(17) { 82 }
        val u = byteArrayOf(0, 128.toByte(), 0, 90, 0)
        val v = byteArrayOf(0, 128.toByte(), 0, 240.toByte(), 0)
        val bitmap = yuvBitmap(Rect(1, 0, 3, 2), listOf(plane(luma, 8, 1), plane(u, 4, 2), plane(v, 4, 2)))
        val upright = rotateUprightBitmap(bitmap, 90)
        try {
            check(upright.getPixel(0, 0) == Color.rgb(77, 77, 77))
            check(Color.red(upright.getPixel(0, 1)) > 240 && Color.blue(upright.getPixel(0, 1)) < 5)
        } finally { upright.recycle() }
    }

    private fun store() {
        val alias = "edgevision-quality-${UUID.randomUUID()}"
        val filename = "$alias.enc"
        val file = File(context.noBackupFilesDir, filename)
        val vector = FloatArray(512).apply { this[0] = 1f }
        val name = "synthetic-quality-fixture"
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val first = FaceIdentityStore(context, filename, alias)
            check(first.match(vector).status == IdentityStatus.NO_TEMPLATES)
            check(first.match(FloatArray(512)).status == IdentityStatus.INVALID_EMBEDDING)
            check(runCatching { first.enroll(name, FloatArray(512)) }.isFailure)
            first.enroll(name, vector)
            val unfamiliar = FloatArray(512).apply { this[1] = 1f }
            val match = first.match(unfamiliar)
            check(match.status == IdentityStatus.BELOW_THRESHOLD && match.name == null && match.similarity == 0.0)
            val encrypted = file.readBytes()
            check(!encrypted.toString(Charsets.ISO_8859_1).contains(name))
            check(FaceIdentityStore(context, filename, alias).identify(vector) == name)
            val side = vector.copyOf().apply { this[1] = .5f }
            check(runCatching { first.enroll(name, List(3) { unfamiliar }, true) }.isFailure)
            check(encrypted.contentEquals(file.readBytes()))
            first.enroll(name, listOf(vector, side, side), true)
            val reloaded = FaceIdentityStore(context, filename, alias)
            check(reloaded.match(side).similarity!! > .999)
            check(reloaded.match(vector).similarity!! < .999)
            first.enroll(name, List(3) { vector }, true, Appearance.GLASSES)
            first.enroll(name, List(3) { side }, true, Appearance.NO_GLASSES)
            val profiles = FaceIdentityStore(context, filename, alias)
            check(profiles.names() == listOf(name))
            check(profiles.appearances()[name]?.toSet() == Appearance.entries.toSet())
            check(profiles.match(vector).similarity!! > .999)
            check(profiles.match(side).similarity!! > .999)
            check(runCatching { profiles.enroll(name, List(3) { unfamiliar }, true, Appearance.GLASSES) }.isFailure)
            profiles.delete(name)
            check(FaceIdentityStore(context, filename, alias).names().isEmpty())
            FaceIdentityStore(context, filename, alias).enroll(name, vector)
            val previous = file.readBytes()
            keyStore.deleteEntry(alias)
            check(runCatching { FaceIdentityStore(context, filename, alias).match(vector) }.isFailure)
            check(!keyStore.containsAlias(alias))
            check(previous.contentEquals(file.readBytes()))
        } finally {
            keyStore.deleteEntry(alias)
            file.delete()
        }
    }

    private fun confirmation() = runBlocking {
        val alias = "edgevision-pad-quality-${UUID.randomUUID()}"
        val filename = "$alias.enc"
        val identities = FaceIdentityStore(context, filename, alias)
        val viewModels = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AppViewModel(context.applicationContext as Application, identities) as T
        }
        val model = withContext(Dispatchers.Main) { ViewModelProvider.create(viewModels, factory)[AppViewModel::class] }
        try {
            val camera = model.startConfirmationCamera()
            model.setConfirmationCameraStarted(camera, true)
            val face = FaceDetectionResult(0f, 0f, 100f, 100f, 1f, emptyList())
            val vector = FloatArray(512).apply { this[0] = 1f }
            fun observe(session: AppViewModel.FrameSession, status: InferenceStatus = InferenceStatus.READY): AppViewModel.FaceDecision {
                val now = SystemClock.elapsedRealtimeNanos()
                val outcome = FaceInferenceResult(now, status, Process.myPid(), sentAtNs = now, embedding = vector, padClass = 1)
                return model.evaluateFace(session, now, face, outcome)
            }
            val local = model.frameSession(camera)
            val pending = observe(local)
            check(pending.pad == PadState.PENDING && pending.identity.status == IdentityStatus.NOT_EVALUATED)
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.SelectPage(LabPage.People)) }
            withTimeout(3_000) { model.state.first { it.people.enrolledNames != null } }
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.Enroll("synthetic-must-not-enroll")) }
            withTimeout(3_000) { model.state.first { it.people.message?.startsWith("Confirm a live face") == true } }
            check(identities.names().isEmpty())

            withContext(Dispatchers.Main) {
                model.dispatch(LabEvent.SelectPage(LabPage.Live))
                model.dispatch(LabEvent.SelectBackend(BackendMode.Remote))
            }
            check(observe(local).stale)
            val remote = model.frameSession(camera)
            check(remote.mode == BackendMode.Remote)
            repeat(model.padConfirmFrames - 1) {
                check(observe(remote).identity.status == IdentityStatus.NOT_EVALUATED)
            }
            check(observe(remote).identity.status == IdentityStatus.NO_TEMPLATES)
            check(observe(remote, InferenceStatus.TIMEOUT).identity.status == IdentityStatus.NOT_EVALUATED)
            val afterTimeout = observe(remote)
            check(afterTimeout.pad == PadState.PENDING && afterTimeout.identity.status == IdentityStatus.NOT_EVALUATED)
            repeat(model.padConfirmFrames - 1) { observe(remote) }
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.SelectPage(LabPage.People)) }
            model.stopConfirmationCamera(camera)
            withTimeout(3_000) { model.state.first { it.people.message == null } }
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.Enroll("synthetic-confirmed")) }
            withTimeout(3_000) { model.state.first { it.people.message == "Enrolled." } }
            check(identities.match(vector).status == IdentityStatus.MATCHED)
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.Enroll("synthetic-reuse")) }
            withTimeout(3_000) { model.state.first { it.people.message?.startsWith("Confirm a live face") == true } }
            check(identities.names() == listOf("synthetic-confirmed"))
            withContext(Dispatchers.Main) { model.dispatch(LabEvent.BeginPoses("synthetic-confirmed", true)) }
            val next = model.startConfirmationCamera()
            model.setConfirmationCameraStarted(next, true)
            val current = model.frameSession(next)
            fun pose(x: Float): AppViewModel.FaceDecision {
                val now = SystemClock.elapsedRealtimeNanos()
                val result = FaceInferenceResult(now, InferenceStatus.READY, Process.myPid(),
                    sentAtNs = now, embedding = vector, padClass = 1)
                val points = listOf(FacePoint(30f, 30f), FacePoint(70f, 30f), FacePoint(x, 55f))
                return model.evaluateFace(current, now, face.copy(landmarks = points), result)
            }
            repeat(model.padConfirmFrames - 1) { pose(50f) }
            check(pose(50f).identity.status == IdentityStatus.CONFIRMING)
            check(pose(50f).identity.name == "synthetic-confirmed")
            check(model.evaluateFace(current, SystemClock.elapsedRealtimeNanos(), null, null).identity.name == null)
            repeat(model.padConfirmFrames + 2) { pose(50f) }
            repeat(3) { pose(58f) }
            repeat(3) { pose(42f) }
            withTimeout(3_000) { model.state.first { it.page == LabPage.People && it.people.message == "Enrolled." } }
            check(identities.names() == listOf("synthetic-confirmed"))
            model.stopConfirmationCamera(next)
        } finally {
            withContext(Dispatchers.Main) { viewModels.clear() }
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keyStore.deleteEntry(alias)
            File(context.noBackupFilesDir, filename).delete()
        }
    }

    private fun malformedSession() {
        val directory = File(context.cacheDir, "ort-quality-${UUID.randomUUID()}")
        check(directory.mkdir())
        try {
            File(directory, "MiniFASNetV2.onnx").writeBytes(byteArrayOf(7, 8, 9))
            File(directory, "edgeface_xxs.onnx").writeBytes(byteArrayOf(7, 8, 9))
            AndroidFaceEngine(directory).use { engine ->
                val request = FaceInferenceRequest(301, SystemClock.elapsedRealtimeNanos(), Process.myPid(),
                    ByteArray(19200), ByteArray(37632))
                val result = LocalInferenceBackend(Process.myPid(), SystemClock::elapsedRealtimeNanos, engine, engine::ready)
                    .execute(request)
                check(result.status == InferenceStatus.FAILED && result.failureReason == InferenceFailure.PAD_SESSION)
            }
        } finally {
            File(directory, "MiniFASNetV2.onnx").delete()
            File(directory, "edgeface_xxs.onnx").delete()
            directory.delete()
        }
    }

}
