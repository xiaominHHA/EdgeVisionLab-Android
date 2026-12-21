package pro.edgevision.lab

import android.os.Process
import android.util.Log
import pro.edgevision.lab.vision.FaceRoute
import java.util.concurrent.atomic.AtomicLong

private val cameraSessionIds = AtomicLong()

internal class CameraDiagnostics {
    private val session = cameraSessionIds.incrementAndGet()
    val callbacks = AtomicLong()
    val submitted = AtomicLong()
    val succeeded = AtomicLong()
    val conversionFailures = AtomicLong()
    val noFace = AtomicLong()
    val multipleFaces = AtomicLong()
    val detectorFailures = AtomicLong()

    fun route(route: FaceRoute) {
        when (route) {
            FaceRoute.NO_FACE -> noFace.incrementAndGet()
            FaceRoute.MULTIPLE_FACES -> multipleFaces.incrementAndGet()
            FaceRoute.SINGLE_FACE -> Unit
        }
    }

    fun log(event: String, fields: String = "") {
        Log.i("EdgeVisionDiag", "event=$event pid=${Process.myPid()} camera_session=$session $fields")
    }

    fun summary(dropped: Long) = log(
        "camera_summary", "callbacks=${callbacks.get()} submitted=${submitted.get()} " +
            "scrfd_success=${succeeded.get()} scrfd_failed=${detectorFailures.get()} conversion_failed=${conversionFailures.get()} " +
            "dropped=$dropped no_face=${noFace.get()} multiple_faces=${multipleFaces.get()}",
    )
}
