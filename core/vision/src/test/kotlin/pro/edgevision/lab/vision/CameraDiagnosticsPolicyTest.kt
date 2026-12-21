package pro.edgevision.lab.vision

import org.junit.Assert.*
import org.junit.Test

class CameraDiagnosticsPolicyTest {
    @Test fun onlySingleFaceCanReachBackend() {
        assertEquals(FaceRoute.NO_FACE, faceRoute(0))
        assertEquals(FaceRoute.SINGLE_FACE, faceRoute(1))
        assertEquals(FaceRoute.MULTIPLE_FACES, faceRoute(2))
    }

    @Test fun reportsInitialAndPeriodicCounts() {
        assertEquals(listOf(1L, 60L, 120L), (0L..125L).filter(::shouldReportCameraCount))
    }
}
