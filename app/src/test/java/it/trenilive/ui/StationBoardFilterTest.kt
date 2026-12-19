package it.trenilive.ui

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.TrainStop
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationBoardFilterTest {
    @Test
    fun departureIsNotHiddenJustBecauseItLeftItsOrigin() {
        val entry = boardEntry(done = true, stop = stop())

        assertFalse(hasPassedAtBoardStation(entry))
    }

    @Test
    fun departureIsHiddenAfterLeavingTheMonitoredStation() {
        val entry = boardEntry(done = false, stop = stop(departureActualMillis = 1234L))

        assertTrue(hasPassedAtBoardStation(entry))
    }

    @Test
    fun arrivalsKeepUsingTheirArrivalAtTheMonitoredStation() {
        assertTrue(hasPassedAtBoardStation(boardEntry(arrival = true, done = true)))
        assertFalse(hasPassedAtBoardStation(boardEntry(arrival = true, done = false)))
    }

    @Test
    fun cancelledTrainIsNotConsideredDepartedOrArrived() {
        assertFalse(boardEntry(done = true, cancelled = true).let(::hasPassedAtBoardStation))
    }

    @Test
    fun missingStopStatusDoesNotInventADeparture() {
        assertFalse(boardEntry(done = true).let(::hasPassedAtBoardStation))
        assertFalse(boardEntry(done = true, originCode = ITALO_ORIGIN).let(::hasPassedAtBoardStation))
    }

    @Test
    fun arrivalAtPlatformIsNotDeparture() {
        val entry = boardEntry(done = true, stop = stop(arrivalActualMillis = 1200L))

        assertFalse(hasPassedAtBoardStation(entry))
    }

    private fun boardEntry(
        arrival: Boolean = false,
        done: Boolean,
        cancelled: Boolean = false,
        originCode: String? = "S001",
        stop: TrainStop? = null,
    ) = BoardEntry(
        trainNumber = "1234",
        category = "REG",
        operator = "Trenitalia",
        counterpart = null,
        arrival = arrival,
        originCode = originCode,
        departureDateMillis = 0L,
        scheduledMillis = 1000L,
        delayMin = null,
        platform = null,
        done = done,
        cancelled = cancelled,
        stop = stop,
    )

    private fun stop(departureActualMillis: Long? = null, arrivalActualMillis: Long? = null) = TrainStop(
        station = "Monitored station",
        code = "S002",
        kind = "",
        scheduledMillis = 1000L,
        actualMillis = departureActualMillis,
        delayMin = null,
        platformScheduled = null,
        platformActual = null,
        suppressed = false,
        arrivalActualMillis = arrivalActualMillis,
        departureActualMillis = departureActualMillis,
    )
}
