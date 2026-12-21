package pro.edgevision.lab.vision

import kotlin.math.max
import kotlin.math.min

const val SCRFD_SIZE = 640

class ScrfdHead(
    val stride: Int,
    val scores: String,
    val boxes: String,
    val landmarks: String,
) {
    val grid: Int get() = SCRFD_SIZE / stride
    val rows: Int get() = grid * grid * 2
}

class ScrfdLayout(shapes: Map<String, LongArray>) {
    val heads: List<ScrfdHead>

    init {
        require(shapes.size == 9)
        heads = listOf(8, 16, 32).map { stride ->
            val grid = SCRFD_SIZE / stride
            val rows = (grid * grid * 2).toLong()
            fun output(columns: Long): String =
                shapes.entries.single { it.value.contentEquals(longArrayOf(rows, columns)) }.key
            ScrfdHead(stride, output(1), output(4), output(10))
        }
    }

    fun decode(
        outputs: Map<String, FloatArray>,
        scale: Float,
        threshold: Float = 0.5f,
        nmsThreshold: Float = 0.4f,
    ): List<FaceDetectionResult> = decode(
        outputs = outputs,
        scaleX = scale,
        scaleY = scale,
        offsetX = 0f,
        offsetY = 0f,
        threshold = threshold,
        nmsThreshold = nmsThreshold,
    )

    fun decode(
        outputs: Map<String, FloatArray>,
        scaleX: Float,
        scaleY: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        threshold: Float = 0.5f,
        nmsThreshold: Float = 0.4f,
    ): List<FaceDetectionResult> {
        require(scaleX > 0f && scaleY > 0f)
        val candidates = buildList {
            for (head in heads) {
                val scores = outputs.getValue(head.scores)
                val boxes = outputs.getValue(head.boxes)
                val points = outputs.getValue(head.landmarks)
                require(scores.size == head.rows && boxes.size == head.rows * 4 && points.size == head.rows * 10)
                for (row in scores.indices) {
                    val score = scores[row]
                    if (!score.isFinite() || score < threshold) continue
                    val box = row * 4
                    val point = row * 10
                    val centerX = (row / 2 % head.grid) * head.stride
                    val centerY = (row / 2 / head.grid) * head.stride
                    val left = (centerX - boxes[box] * head.stride - offsetX) / scaleX
                    val top = (centerY - boxes[box + 1] * head.stride - offsetY) / scaleY
                    val right = (centerX + boxes[box + 2] * head.stride - offsetX) / scaleX
                    val bottom = (centerY + boxes[box + 3] * head.stride - offsetY) / scaleY
                    if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite() ||
                        left >= right || top >= bottom) continue
                    val landmarks = List(5) { index ->
                        FacePoint(
                            (centerX + points[point + index * 2] * head.stride - offsetX) / scaleX,
                            (centerY + points[point + index * 2 + 1] * head.stride - offsetY) / scaleY,
                        )
                    }
                    if (landmarks.all { it.x.isFinite() && it.y.isFinite() }) {
                        add(FaceDetectionResult(left, top, right, bottom, score, landmarks))
                    }
                }
            }
        }
        val retained = mutableListOf<FaceDetectionResult>()
        for (candidate in candidates.sortedByDescending { it.confidence }) {
            if (retained.none { overlap(it, candidate) > nmsThreshold }) retained.add(candidate)
        }
        return retained
    }
}

private fun overlap(a: FaceDetectionResult, b: FaceDetectionResult): Float {
    val width = max(0f, min(a.right, b.right) - max(a.left, b.left) + 1)
    val height = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top) + 1)
    val intersection = width * height
    fun area(face: FaceDetectionResult) = (face.right - face.left + 1) * (face.bottom - face.top + 1)
    return intersection / (area(a) + area(b) - intersection)
}
