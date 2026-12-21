package pro.edgevision.lab.inference

import org.junit.Assert.*
import org.junit.Test

class CaptureQualityTest {
    private val quality = CaptureQuality()
    private fun image(pixel: (Int, Int) -> Int) = ByteArray(112 * 112 * 3) {
        pixel(it / 3 % 112, it / 336).toByte()
    }

    @Test fun exposureAndDefocus() {
        assertEquals(CaptureIssue.DARK, quality.inspect(image { _, _ -> 20 }))
        assertEquals(CaptureIssue.BRIGHT, quality.inspect(image { _, _ -> 240 }))
        assertEquals(CaptureIssue.BLUR, quality.inspect(image { x, _ -> x + 60 }))
    }

    @Test fun localizesHighlightsAndResetsScratch() {
        for (center in listOf(38, 74, 55)) {
            val issue = quality.inspect(image { x, y ->
                if (x in center-4..center+4 && y in 48..55) 255 else 90 + 20 * (x % 2)
            })
            if (center == 55) assertNull(issue) else assertEquals(CaptureIssue.EYE_GLARE, issue)
        }
    }
}
