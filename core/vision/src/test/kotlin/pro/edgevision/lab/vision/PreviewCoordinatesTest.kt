package pro.edgevision.lab.vision

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewCoordinatesTest {
    @Test
    fun centerCropMirrorsHorizontalCoordinatesWhilePreservingVerticalCoordinates() {
        val projection = PreviewCoordinates(200, 100, 100f, 100f, mirrored = true)
        assertEquals(90f, projection.x(60f), 0f)
        assertEquals(10f, projection.x(140f), 0f)
        assertEquals(20f, projection.y(20f), 0f)
        assertEquals(10f, PreviewCoordinates(200, 100, 100f, 100f, mirrored = false).x(60f), 0f)
    }
}
