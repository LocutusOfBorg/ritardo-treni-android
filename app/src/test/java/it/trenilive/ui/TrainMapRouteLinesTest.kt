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

    @Test
    fun nonStopStationOffTrackDoesNotCreateASecondParallelLine() {
        val track = listOf(GeoPoint(45.12, 7.70), GeoPoint(45.12, 7.71), GeoPoint(45.12, 7.72))
        val station = GeoPoint(45.121, 7.71)
        val lines = routeLines(
            listOf(0 to track.first(), 1 to track.last()),
            listOf(StopState(true, 0), StopState(false, 0)),
            listOf(track),
            departedIndex = 0,
            detections = listOf(DetectedStation(station, TrackPosition(0, 1), "TORINO STURA", null)),
        )
        val passed = lines.single { it.passed }
        assertEquals(track, passed.points)
        assertFalse(station in passed.points)
    }

    @Test
    fun cancelledSectionIsRedWithoutAFalseDepartureStub() {
        val points = (0..3).map { GeoPoint(44.0 + it * 0.1, 7.0) }
        val lines = routeLines(
            points.mapIndexed { index, point -> index to point },
            listOf(StopState(true, 0), StopState(true, 0), StopState(false, 0, true), StopState(false, 0, true)),
            listOf(listOf(points[0], points[1]), null, listOf(points[2], points[3])),
            departedIndex = 1,
            detections = listOf(DetectedStation(points[2], TrackPosition(1, 0), "BRA", null)),
            cancelledSection = 1..3,
        )
        assertEquals(3, lines.size)
        val cancelled = lines.filter { it.cancelled }
        assertEquals(2, cancelled.size)
        assertTrue(cancelled.all { !it.passed })
        assertTrue(cancelled.first().approximate)
        assertEquals(listOf(points[0], points[1]), lines.last().points)
        assertTrue(lines.last().passed)
    }

    @Test
    fun suppressedStopDoesNotTurnTheTrackRedWhenTrainContinues() {
        val points = (0..2).map { GeoPoint(44.0 + it * 0.1, 7.0) }
        val lines = routeLines(
            points.mapIndexed { index, point -> index to point },
            listOf(StopState(true, 0), StopState(false, 0, true), StopState(true, 0)),
            listOf(null, null),
            departedIndex = -1,
            detections = emptyList(),
        )
        assertTrue(lines.all { it.passed && !it.cancelled })
    }

    @Test
    fun fullyCancelledTrainHasOnlyCancelledLines() {
        val a = GeoPoint(44.0, 7.0)
        val b = GeoPoint(44.1, 7.0)
        val lines = routeLines(
            listOf(0 to a, 1 to b),
            listOf(StopState(false, null, true), StopState(false, null, true)),
            listOf(null),
            departedIndex = 0,
            detections = emptyList(),
            cancelled = true,
        )
        assertEquals(listOf(RouteLine(listOf(a, b), passed = false, approximate = true, cancelled = true)), lines)
    }
}
