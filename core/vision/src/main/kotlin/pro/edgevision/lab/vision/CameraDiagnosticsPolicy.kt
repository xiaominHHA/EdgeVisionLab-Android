package pro.edgevision.lab.vision

enum class FaceRoute { NO_FACE, SINGLE_FACE, MULTIPLE_FACES }

fun faceRoute(count: Int): FaceRoute {
    require(count >= 0)
    return when (count) {
        0 -> FaceRoute.NO_FACE
        1 -> FaceRoute.SINGLE_FACE
        else -> FaceRoute.MULTIPLE_FACES
    }
}

fun shouldReportCameraCount(count: Long): Boolean = count == 1L || count > 0L && count % 60L == 0L
