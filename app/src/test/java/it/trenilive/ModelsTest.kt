package it.trenilive

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.Station
import it.trenilive.domain.TrackPosition
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import it.trenilive.domain.TrainType
import it.trenilive.domain.catalogueLocation
import it.trenilive.domain.etaAt
import it.trenilive.domain.lastDetectedIndex
import it.trenilive.domain.nearestTrackPosition
import it.trenilive.domain.stopStates
import it.trenilive.domain.travelledThrough
import it.trenilive.domain.trainTypeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelsTest {
    private fun stop(name: String, code: String, scheduled: Long, actual: Long?, delay: Int?) = TrainStop(
        station = name,
        code = code,
        kind = "",
        scheduledMillis = scheduled,
        actualMillis = actual,
        delayMin = delay,
        platformScheduled = null,
        platformActual = null,
        suppressed = false,
    )

    private val minute = 60_000L

    @Test
    fun trenitaliaLongCategoryNamesAreHighSpeed() {
        assertEquals(TrainType.HIGH_SPEED, trainTypeOf("EC FR", "Trenitalia"))
        assertEquals(TrainType.HIGH_SPEED, trainTypeOf("FRECCIA  ROSSA", "Trenitalia"))
        assertEquals(TrainType.INTERCITY, trainTypeOf("INTERCITY NOTTE", "Trenitalia"))
        assertEquals(TrainType.INTERCITY, trainTypeOf("IC", "Trenitalia"))
    }

    @Test
    fun italoIsDetectedByOperatorWhateverTheCategory() {
        assertEquals(TrainType.ITALO, trainTypeOf("ITALO", "Italo"))
        assertEquals(TrainType.HIGH_SPEED, trainTypeOf("FR", "Trenitalia"))
        assertEquals(TrainType.REGIONAL, trainTypeOf("REG", "Trenord"))
        assertEquals(TrainType.OTHER, trainTypeOf("XYZ", "Trenitalia"))
    }

    @Test
    fun upcomingStopExpectedTimeUsesLastCheckpointDelay() {
        val status = TrainStatus(
            number = "9600", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 12, lastStation = "A", lastDetectionMillis = null, arrived = false,
            stops = listOf(
                stop("A", "S1", scheduled = 0, actual = 0, delay = 10),
                stop("B", "S2", scheduled = 10 * minute, actual = null, delay = 0),
            ),
        )
        val eta = status.etaAt(Station("B", "S2"))
        assertEquals(false, eta?.passed)
        assertEquals(10, eta?.delayMin)
        assertEquals(20 * minute, eta?.expectedMillis)
    }

    @Test
    fun italoStopsWithoutPositionArePassedByScheduledTime() {
        val status = TrainStatus(
            number = "8143", category = "FR", operator = "Italo", origin = "TORINO PORTA NUOVA", destination = null,
            delayMin = 0, lastStation = null, lastDetectionMillis = null, arrived = false,
            stops = listOf(
                stop("A", "S1", scheduled = 0, actual = null, delay = null),
                stop("B", "S2", scheduled = 10 * minute, actual = null, delay = null),
                stop("C", "S3", scheduled = 30 * minute, actual = null, delay = null),
            ),
        )
        val states = status.stopStates(now = 15 * minute).map { it.passed }
        assertEquals(listOf(true, true, false), states)
    }

    @Test
    fun lastDetectedStationMatchesDespiteAccentAndApostrophe() {
        val status = TrainStatus(
            number = "3126", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 1, lastStation = "MONDOVI'", lastDetectionMillis = null, arrived = false,
            stops = listOf(
                stop("CEVA", "S1", scheduled = 0, actual = 0, delay = 3),
                stop("MONDOVÌ", "S2", scheduled = 10 * minute, actual = 10 * minute, delay = 1),
                stop("FOSSANO", "S3", scheduled = 20 * minute, actual = null, delay = null),
            ),
        )
        assertEquals(1, status.lastDetectedIndex())
    }

    @Test
    fun laterDetectedStopMarksEarlierStopsPassedWithoutInventingActualTimes() {
        val bragno = stop("BRAGNO", "S1", scheduled = 0, actual = null, delay = null)
        val status = TrainStatus(
            number = "3128", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 2, lastStation = "NEXT", lastDetectionMillis = null, arrived = false,
            stops = listOf(
                bragno,
                stop("NEXT", "S2", scheduled = 10 * minute, actual = null, delay = 2),
                stop("LATER", "S3", scheduled = 20 * minute, actual = null, delay = null),
            ),
        )
        assertEquals(listOf(true, true, false), status.stopStates().map { it.passed })
        assertNull(bragno.actualMillis)
        assertNull(bragno.departureActualMillis)
    }

    @Test
    fun laterActualStopMarksMissingEarlierDetectionPassed() {
        val status = TrainStatus(
            number = "3128", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 2, lastStation = "UNLISTED", lastDetectionMillis = null, arrived = false,
            stops = listOf(
                stop("BRAGNO", "S1", scheduled = 0, actual = null, delay = null),
                stop("NEXT", "S2", scheduled = 10 * minute, actual = 12 * minute, delay = 2),
                stop("LATER", "S3", scheduled = 20 * minute, actual = null, delay = null),
            ),
        )
        assertEquals(listOf(true, true, false), status.stopStates().map { it.passed })
    }

    @Test
    fun missingDetectionDoesNotMakeFutureStopsPassed() {
        val status = TrainStatus(
            number = "3128", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 0, lastStation = "UNLISTED", lastDetectionMillis = null, arrived = false,
            stops = listOf(
                stop("BRAGNO", "S1", scheduled = 0, actual = null, delay = null),
                stop("NEXT", "S2", scheduled = 10 * minute, actual = null, delay = null),
            ),
        )
        assertEquals(listOf(false, false), status.stopStates(now = 30 * minute).map { it.passed })
    }

    @Test
    fun arrivalAtAnEarlierStationDoesNotMarkLaterStopsPassed() {
        val status = TrainStatus(
            number = "26406", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 0, lastStation = "CARMAGNOLA", lastDetectionMillis = null, arrived = true,
            stops = listOf(
                stop("CARMAGNOLA", "S1", 0, 0, 0),
                stop("ALBA", "S2", minute, null, null),
            ),
        )
        assertEquals(listOf(true, false), status.stopStates().map { it.passed })
    }

    @Test
    fun fullyCancelledTrainDoesNotMarkStopsPassed() {
        val status = TrainStatus(
            number = "1", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 0, lastStation = null, lastDetectionMillis = null, arrived = true, cancelled = true,
            stops = listOf(stop("A", "S1", 0, null, null)),
        )
        assertEquals(listOf(false), status.stopStates(now = minute).map { it.passed })
        assertEquals(listOf(true), status.stopStates(now = minute).map { it.cancelled })
    }

    @Test
    fun unknownStationHasNoEta() {
        val status = TrainStatus(
            number = "9600", category = "REG", operator = "Trenitalia", origin = null, destination = null,
            delayMin = 0, lastStation = null, lastDetectionMillis = null, arrived = false,
            stops = listOf(stop("A", "S1", scheduled = 0, actual = null, delay = 0)),
        )
        assertNull(status.etaAt(Station("Z", "S9")))
    }

    @Test
    fun detectedPointSnapsToNearestTrackVertexOfItsLeg() {
        val legs = listOf(
            listOf(GeoPoint(44.0, 7.0), GeoPoint(44.1, 7.1)),
            listOf(GeoPoint(44.2, 7.2), GeoPoint(44.3, 7.3), GeoPoint(44.4, 7.4)),
        )
        assertEquals(TrackPosition(leg = 1, vertex = 1), nearestTrackPosition(legs, GeoPoint(44.3, 7.31)))
    }

    @Test
    fun travelledLineRunsPastDetectedStationOnlyByTheGivenDistance() {
        val track = (0..10).map { GeoPoint(44.0 + it * 0.001, 7.0) } // about 111 m between vertices
        val travelled = travelledThrough(track, vertex = 2, station = track[2], pastKm = 0.3)
        assertEquals(track.take(3) + track[2] + track.subList(3, 6), travelled)
        assertEquals(track.take(3) + track[2] + track.subList(3, 11), travelledThrough(track, 2, track[2], 5.0))
    }

    @Test
    fun catalogueMatchesStationNameDespiteApostropheAndAccent() {
        val catalogue = listOf(LocatedStation(Station("TRINITÀ", "S9"), GeoPoint(44.6, 7.6)))
        assertEquals(GeoPoint(44.6, 7.6), catalogueLocation(catalogue, "TRINITA'"))
        assertNull(catalogueLocation(catalogue, "FOSSANO"))
    }
}
