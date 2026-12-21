package pro.edgevision.lab.inference

/** Heuristic capture guidance on aligned 112x112 packed RGB. No storage or identity decisions. */
enum class CaptureIssue { DARK, BRIGHT, BLUR, EYE_GLARE }

class CaptureQuality {
    private val y = IntArray(112 * 112)

    // Worker-confined. Use aligned eye centers (38,52), (74,52) in the EdgeFace crop.
    fun inspect(rgb: ByteArray): CaptureIssue? {
        require(rgb.size == y.size * 3)
        for (i in y.indices) {
            val p = 3 * i
            y[i] = (77 * (rgb[p].toInt() and 255) + 150 * (rgb[p+1].toInt() and 255) +
                29 * (rgb[p+2].toInt() and 255)) shr 8
        }
        var luminance = 0
        var edges = 0L
        var left = 0
        var right = 0
        for (row in 26 until 96) for (col in 20 until 92) {
            val i = row * 112 + col
            val value = y[i]
            luminance += value
            val lap = 4 * value - y[i-1] - y[i+1] - y[i-112] - y[i+112]
            edges += lap * lap
            if (row in 44..59 && value >= 245) {
                if (col in 26..49) left++
                if (col in 62..85) right++
            }
        }
        val count = 70 * 72
        return when {
            luminance < 40 * count -> CaptureIssue.DARK
            luminance > 225 * count -> CaptureIssue.BRIGHT
            maxOf(left, right) >= 39 -> CaptureIssue.EYE_GLARE
            edges < 12L * count -> CaptureIssue.BLUR
            else -> null
        }
    }
}
