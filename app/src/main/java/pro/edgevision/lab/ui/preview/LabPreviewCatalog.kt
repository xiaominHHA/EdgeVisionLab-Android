package pro.edgevision.lab.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import pro.edgevision.lab.*
import pro.edgevision.lab.benchmark.BenchmarkSummary
import pro.edgevision.lab.benchmark.FrameSample
import pro.edgevision.lab.inference.InferenceStatus
import pro.edgevision.lab.inference.PadState
import pro.edgevision.lab.ipc.IpcStats
import pro.edgevision.lab.ui.screens.BenchmarkScreen
import pro.edgevision.lab.ui.screens.LiveScreen
import pro.edgevision.lab.ui.screens.PeopleScreen
import pro.edgevision.lab.ui.screens.SystemScreen
import pro.edgevision.lab.ui.theme.EdgeVisionTheme
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import pro.edgevision.lab.vision.FaceDetectionResult
import pro.edgevision.lab.vision.FacePoint
import pro.edgevision.lab.vision.SchedulingStats

/**
 * Preview-only UI fixtures and entrypoints.
 * Never referenced by production runtime paths.
 * Add `debugImplementation("androidx.compose.ui:ui-tooling-preview")` to `app/build.gradle.kts`
 * to attach `@Preview` annotations directly in Android Studio.
 */
object LabPreviewFixtures {
    val liveConfirmed = LiveState(
        camera = CameraStatus.Preview,
        model = InferenceStatus.READY,
        detections = listOf(
            FaceDetectionResult(
                left = 120f,
                top = 180f,
                right = 460f,
                bottom = 580f,
                confidence = 0.89f,
                landmarks = listOf(
                    FacePoint(220f, 320f),
                    FacePoint(360f, 320f),
                    FacePoint(290f, 400f),
                    FacePoint(240f, 480f),
                    FacePoint(340f, 480f),
                ),
            ),
        ),
        detectionSample = FrameSample(
            requestId = 42,
            acceptedAtNs = 1_000_000_000L,
            startedAtNs = 1_002_000_000L,
            finishedAtNs = 1_072_800_000L,
            ipcRoundTripNs = 14_200_000L,
            detectionLatencyNs = 31_400_000L,
            padLatencyNs = 18_600_000L,
            recognitionLatencyNs = 19_200_000L,
        ),
        analysisStatus = InferenceStatus.READY,
        liveScore = 0.84f,
        isLive = true,
        padState = PadState.CONFIRMED,
        identity = "operator-01",
    )

    val liveModelUnavailable = LiveState(
        camera = CameraStatus.Preview,
        model = InferenceStatus.MODEL_UNAVAILABLE,
        detections = null,
    )

    val peoplePopulated = PeopleState(
        enrolledNames = listOf("operator-01", "qa-engineer"),
        message = "Enrolled.",
    )

    val systemRemoteActive = SystemState(
        mainPid = 26146,
        workerPid = 26204,
        mode = BackendMode.Remote,
        cameraCallbacks = 1_248,
        ipc = IpcStats(
            connected = true,
            sent = 312,
            completed = 311,
            timedOut = 1,
            lastRoundTripNs = 11_400_000L,
            successful = 310,
            failed = 2,
        ),
        scheduler = SchedulingStats(
            available = 1,
            inFlight = 1,
            processed = 312,
            dropped = 9,
        ),
    )

    val benchmarkActive = BenchmarkState(
        summary = BenchmarkSummary(
            samples = 180,
            p50Ns = 64_200_000L,
            p95Ns = 91_800_000L,
            fps = 14.8,
            dropRate = 0.032,
            ipcP95Ns = 15_400_000L,
        ),
    )
}

@Composable
fun LiveScreenActivePreview() {
    EdgeVisionTheme {
        LiveScreen(
            state = LabPreviewFixtures.liveConfirmed,
            backendMode = BackendMode.Remote,
            ipcConnected = true,
            hasCameraPermission = true,
            onRequestCameraPermission = {},
            onRetryPreview = {},
            cameraPreview = { mod ->
                Box(
                    mod.background(EdgeVisionThemeTokens.colors.surfaceRecessed),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("CameraFeed Preview Surface", color = EdgeVisionThemeTokens.colors.textMuted)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun PeopleScreenPreview() {
    EdgeVisionTheme {
        PeopleScreen(
            state = LabPreviewFixtures.peoplePopulated,
            onEnroll = {},
            onDelete = {},
        )
    }
}

@Composable
fun SystemScreenPreview() {
    EdgeVisionTheme {
        SystemScreen(
            state = LabPreviewFixtures.systemRemoteActive,
            onSelectBackend = {},
            onConnectInference = {},
        )
    }
}

@Composable
fun BenchmarkScreenPreview() {
    EdgeVisionTheme {
        BenchmarkScreen(
            state = LabPreviewFixtures.benchmarkActive,
            backendMode = BackendMode.Remote,
            onSelectBackend = {},
            onSelectScenario = {},
            onSelectDuration = {},
            onStartRun = {},
            onStopRun = {},
            onExportRun = {},
        )
    }
}
