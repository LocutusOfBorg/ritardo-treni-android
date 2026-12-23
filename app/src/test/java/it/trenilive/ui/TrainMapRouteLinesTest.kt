package it.trenilive.ui

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.StopState
import it.trenilive.domain.TrackPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainMapRouteLinesTest {
    @Test
    fun passedTrackIsDrawnAboveOverlappingUpcomingTrack() {
        val savigliano = GeoPoint(44.651337, 7.663748)
        val northOfFossano = GeoPoint(44.55577, 7.717601)
        val fossano = GeoPoint(44.550231, 7.717971)
        val centallo = GeoPoint(44.496223, 7.591035)
        val incoming = listOf(savigliano, northOfFossano, fossano)
        val outgoing = listOf(fossano, northOfFossano, fossano, centallo)

        val lines = routeLines(
            listOf(0 to savigliano, 1 to fossano, 2 to centallo),
            listOf(StopState(true, 0), StopState(true, 0), StopState(false, 0)),
            listOf(incoming, outgoing),
            departedIndex = -1,
            detections = emptyList(),
        )

        assertEquals(outgoing, lines.first().points)
        assertFalse(lines.first().passed)
        assertEquals(incoming, lines.last().points)
        assertTrue(lines.last().passed)
    }

    @Test
    fun nonStopDetectionIsDrawnAboveUpcomingTrack() {
        val track = listOf(GeoPoint(44.0, 7.0), GeoPoint(44.01, 7.0), GeoPoint(44.02, 7.0))
        val lines = routeLines(
            listOf(0 to track.first(), 1 to track.last()),
            listOf(StopState(true, 0), StopState(false, 0)),
            listOf(track),
            departedIndex = 0,
            detections = listOf(DetectedStation(track[1], TrackPosition(0, 1), "Station", null)),
        )

        assertEquals(listOf(false, true), lines.map { it.passed })
        assertTrue(track[1] in lines.last().points)
    }
}
