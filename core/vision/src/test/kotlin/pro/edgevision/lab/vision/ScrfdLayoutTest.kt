package pro.edgevision.lab.vision

import org.junit.Assert.*
import org.junit.Test

class ScrfdLayoutTest {
    @Test
    fun mapsMetadataByShapeAndDecodesAllThreeStrides() {
        val shapes = listOf(12800L, 3200L, 800L).flatMap { rows ->
            listOf(10L, 1L, 4L).map { columns -> "out-$rows-$columns" to longArrayOf(rows, columns) }
        }.reversed().toMap()
        val layout = ScrfdLayout(shapes)
        val outputs = shapes.mapValues { FloatArray((it.value[0] * it.value[1]).toInt()) }
        for (head in layout.heads) {
            val row = (head.grid * 2 + head.stride / 4) * 2
            outputs.getValue(head.scores)[row] = 0.9f
            outputs.getValue(head.scores)[row + 1] = 0.6f
            outputs.getValue(head.boxes).fill(0.5f, row * 4, row * 4 + 8)
            outputs.getValue(head.landmarks)[row * 10] = 0.25f
        }
        val detections = layout.decode(outputs, 0.5f)
        assertEquals(3, detections.size)
        for ((head, detection) in layout.heads.zip(detections)) {
            val center = head.stride / 4 * head.stride
            assertEquals((center - head.stride / 2) * 2f, detection.left, 0f)
            assertEquals((center + head.stride / 4) * 2f, detection.landmarks.first().x, 0f)
            assertEquals(5, detection.landmarks.size)
        }
    }

    @Test
    fun rejectsAmbiguousAndMissingHeads() {
        val bad = (0..8).associate { it.toString() to longArrayOf(800, 1) }
        assertThrows(IllegalArgumentException::class.java) { ScrfdLayout(bad - "8") }
        assertThrows(NoSuchElementException::class.java) { ScrfdLayout(bad) }
    }

    @Test
    fun dropsDegenerateAndLowConfidenceBoxesAndRetainsDistantBoxes() {
        val shapes = listOf(12800L, 3200L, 800L).flatMap { rows ->
            listOf(1L, 4L, 10L).map { columns -> "$rows-$columns" to longArrayOf(rows, columns) }
        }.toMap()
        val outputs = shapes.mapValues { FloatArray((it.value[0] * it.value[1]).toInt()) }
        val scores = outputs.getValue("12800-1")
        val boxes = outputs.getValue("12800-4")
        scores[0] = 0.5f
        scores[1] = 0.9f
        scores[2] = 0.99f
        scores[16] = 0.8f
        scores[32] = 0.49f
        for (row in listOf(0, 1, 16, 32)) boxes.fill(1f, row * 4, row * 4 + 4)
        val results = ScrfdLayout(shapes).decode(outputs, 1f)
        assertEquals(listOf(0.9f, 0.8f), results.map { it.confidence })
        assertEquals(listOf(-8f, 56f), results.map { it.left })
    }
}
