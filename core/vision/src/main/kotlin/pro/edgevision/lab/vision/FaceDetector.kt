package pro.edgevision.lab.vision

data class FacePoint(val x: Float, val y: Float)
data class FaceDetectionResult(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val confidence: Float, val landmarks: List<FacePoint>,
)
data class VisionFrame(val width: Int, val height: Int, val rotationDegrees: Int, val rgba: ByteArray)
fun interface FaceDetector {
    fun detect(frame: VisionFrame): List<FaceDetectionResult>
}
