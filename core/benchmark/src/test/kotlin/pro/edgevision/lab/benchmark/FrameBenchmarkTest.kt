package pro.edgevision.lab.benchmark

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class FrameBenchmarkTest {
    @Test
    fun emptyRunHasNoLatencyOrDropRatio() {
        val summary = summarize(emptyList(), 0, 0)
        assertNull(summary.p50Ns)
        assertNull(summary.dropRate)
        assertNull(summary.fps)
    }

    @Test
    fun summarizesAndRecordsOptionalIpc() {
        val samples = listOf(FrameSample(1, 5, 10, 15), FrameSample(2, 20, 25, 50, 8))
        val summary = summarize(samples, 2, 1_000_000_000)
        assertEquals(BenchmarkSummary(2, 10, 30, 2.0, 0.5, 8), summary)
        val text = StringWriter()
        val config = BenchmarkConfig("r1", "device, name", 36, "local", 2, 1, "sha", "640x640")
        FrameCsvRecorder(text, config).use { recorder ->
            samples.forEachIndexed { index, sample -> recorder.append(sample, "2026-01-01T00:00:00Z", index + 1, 2, null) }
        }
        assertTrue(text.toString().startsWith("run_id,timestamp,device_model,"))
        assertTrue(text.toString().contains("\r\n").not())
        assertTrue(text.toString().contains("r1,2026-01-01T00:00:00Z,\"device, name\",36,local"))
        assertTrue(text.toString().contains(",2,20,25,50,,,,8,30,2,2,"))
        assertTrue(text.toString().endsWith(",,,,\n"))
    }
    @Test
    fun exportsTotalsEvenWhenAllCallbacksWereSkipped() {
        val writer = StringWriter()
        val config = BenchmarkConfig("r1", "unit", 36, "remote", 2, 1, "absent", "640x640", "1.24.3", "baseline", 0, 2_000, 2)
        writer.writeRunTotals(config, "2026-01-01T00:00:00Z", RunCounters(callbacks = 2, skipped = 2))
        assertTrue(writer.toString().contains("camera_callbacks,submitted_frames,successful_frames,failed_frames"))
        assertTrue(writer.toString().endsWith("1.24.3,2,0,0,0,0,2,0,baseline,0,2000,2,,,\n"))
    }

    @Test
    fun writesAnonymousDiagnosticsAndSeparatesPadScores() {
        val writer = StringWriter()
        val config = BenchmarkConfig("r1", "unit", 36, "remote", 2, 1, "sha", "640x640",
            scenario = BenchmarkScenario.VIDEO_REPLAY, cameraBackpressure = "fifo-2", captureKind = "timed")
        FrameCsvRecorder(writer, config).use {
            it.append(FrameSample(1, 1, 2, 3, diagnostics = FrameDiagnostics(
                true, .07f, 2, .92f, IdentityStatus.NOT_EVALUATED, rejectReason = RejectReason.PAD_REJECTED,
            ), scrfdTimings = ScrfdTimings(11, 22, 33, 44), cameraCopyNs = 1, workerQueueNs = 0,
                cameraCallbackAgeNs = 12), "2026-01-01T00:00:00Z", 1, 0, null)
        }
        assertTrue(writer.toString().endsWith("video_replay,true,0.07,2,0.92,NOT_EVALUATED,,PAD_REJECTED,11,22,33,44,1,0,12,fifo-2,timed\n"))
        assertNull(BenchmarkScenario.fromId("person-name"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidDiagnosticScores() {
        FrameDiagnostics(padScore = Float.NaN)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTotalsWithUnaccountedSubmission() {
        RunCounters(callbacks = 1, submitted = 1)
    }
}
