package pro.edgevision.lab.inference

import kotlin.math.sqrt

fun cosineSimilarity(first: FloatArray, second: FloatArray): Double {
    require(first.size == 512 && second.size == first.size)
    var dot = 0.0
    var firstSquare = 0.0
    var secondSquare = 0.0
    for (index in first.indices) {
        val a = first[index].toDouble()
        val b = second[index].toDouble()
        dot += a * b
        firstSquare += a * a
        secondSquare += b * b
    }
    if (!firstSquare.isFinite() || !secondSquare.isFinite() || firstSquare == 0.0 || secondSquare == 0.0) return -1.0
    return (dot / (sqrt(firstSquare) * sqrt(secondSquare))).coerceIn(-1.0, 1.0)
}
