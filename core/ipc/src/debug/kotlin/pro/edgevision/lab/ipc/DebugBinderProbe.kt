package pro.edgevision.lab.ipc

import android.content.Context
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal fun awaitDebugBinderProbe(context: Context, requestId: Long) {
    if (requestId >= 0) return
    val directory = File(context.cacheDir, "binder-recovery-test")
    val armed = File(directory, "$requestId.arm")
    // Rename publishes a single marker after this request starts executing.
    if (armed.renameTo(File(directory, "$requestId.entered"))) {
        try {
            CountDownLatch(1).await(8, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
