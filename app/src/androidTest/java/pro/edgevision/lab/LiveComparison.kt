package pro.edgevision.lab

import android.app.Instrumentation
import android.content.Intent
import android.view.WindowManager
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Opt-in only. Uses the same timed runs and camera permission UI as the app. */
internal fun Instrumentation.runLiveComparison(localOnly: Boolean) = runBlocking {
    val intent = Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    val activity = startActivitySync(intent) as MainActivity
    lateinit var model: AppViewModel
    runOnMainSync {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        model = ViewModelProvider(activity)[AppViewModel::class.java]
    }
    fun send(event: LabEvent) = runOnMainSync { model.dispatch(event) }
    try {
        withTimeout(60_000) { model.state.first { it.live.camera == CameraStatus.Preview } }
        send(LabEvent.SelectPage(LabPage.Benchmark))
        send(LabEvent.SelectBenchmarkDuration(15))
        val rounds = if (localOnly) 3 else 6
        repeat(rounds) { index ->
            delay(1100)
            val mode = if (localOnly || index % 2 == 0) BackendMode.Local else BackendMode.Remote
            send(LabEvent.SelectBackend(mode))
            if (mode == BackendMode.Remote) {
                withTimeout(8000) { model.state.first { it.system.ipc.connected } }
            }
            send(LabEvent.StartBenchmarkRun)
            check(model.state.value.benchmark.recording)
            withTimeout(25_000) { model.state.first { !it.benchmark.recording } }
            check(model.state.value.page == LabPage.Benchmark)
        }
        delay(1800)
        "Completed $rounds timed windows. Verify exported samples and totals before reporting."
    } finally {
        runOnMainSync { activity.finish() }
    }
}
