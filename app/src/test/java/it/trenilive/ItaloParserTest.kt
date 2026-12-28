package it.trenilive

import it.trenilive.api.italoBoardWithActual
import it.trenilive.api.italoRoute
import it.trenilive.api.italoTimeMillis
import it.trenilive.api.ItaloStation
import it.trenilive.api.italoBoardTrain
import it.trenilive.api.parseItaloBoard
import it.trenilive.api.parseItaloTrain
import it.trenilive.domain.BoardEntry
import it.trenilive.domain.TrainStop
import it.trenilive.domain.stopStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class ItaloParserTest {
    private val day = Calendar.getInstance(TimeZone.getTimeZone("Europe/Rome")).apply {
        set(2026, Calendar.DECEMBER, 4, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.time

    /** Shaped like a real RicercaTrenoService response: origin delayed 49 min, Napoli and Roma Termini reached. */
    private val json = """
        {"IsEmpty":false,"TrainSchedule":{"TrainNumber":"9916",
        "DepartureStationDescription":"Salerno","ArrivalStationDescription":"Torino Porta Nuova",
        "Distruption":{"DelayAmount":49},
        "StazionePartenza":{"LocationCode":"SAL","LocationDescription":"Salerno","StationNumber":0,
            "EstimatedDepartureTime":"06:20","ActualDepartureTime":"07:09",
            "EstimatedArrivalTime":"01:00","ActualArrivalTime":"01:00"},
        "StazioniFerme":[
            {"LocationCode":"NAC","LocationDescription":"Napoli","StationNumber":1,
             "EstimatedArrivalTime":"06:58","ActualArrivalTime":"07:33",
             "EstimatedDepartureTime":"07:20","ActualDepartureTime":"07:55"},
            {"LocationCode":"RMT","LocationDescription":"Roma Termini","StationNumber":2,
             "EstimatedArrivalTime":"08:30","ActualArrivalTime":"09:19",
             "EstimatedDepartureTime":"08:40","ActualDepartureTime":"09:29"}],
        "StazioniNonFerme":[
            {"LocationCode":"TOP","LocationDescription":"Torino Porta Nuova","StationNumber":3,
             "EstimatedArrivalTime":"13:30","ActualArrivalTime":"14:19",
             "EstimatedDepartureTime":"01:00","ActualDepartureTime":"01:00"}]}}
    """.trimIndent()

    @Test
    fun originKeepsItsRealDelayAndNoPlaceholderArrival() {
        val origin = parseItaloTrain(json, day)!!.stops.first()
        assertNull(origin.arrivalScheduledMillis)
        assertEquals(49, origin.delayMin)
    }

    @Test
    fun onlyReachedStopsHaveActualTimes() {
        val stops = parseItaloTrain(json, day)!!.stops
        val terminus = stops.last()
        assertNull(terminus.actualMillis)
        assertNull(terminus.departureScheduledMillis)
        assertTrue(stops[1].actualMillis != null)
    }

    @Test
    fun originForecastDepartureIsNotActualBeforeTheTrainLeaves() {
        val beforeLeaving = """
            {"IsEmpty":false,"TrainSchedule":{"TrainNumber":"8143",
            "DepartureStationDescription":"Roma Termini","ArrivalStationDescription":"Milano Centrale",
            "Distruption":{"DelayAmount":40},
            "StazionePartenza":{"LocationCode":"RMT","LocationDescription":"Roma Termini","StationNumber":0,
                "EstimatedDepartureTime":"13:15","ActualDepartureTime":"13:55",
                "EstimatedArrivalTime":"01:00","ActualArrivalTime":"01:00"},
            "StazioniFerme":[],
            "StazioniNonFerme":[
                {"LocationCode":"FIR","LocationDescription":"Firenze Santa Maria Novella","StationNumber":1,
                 "EstimatedArrivalTime":"14:45","ActualArrivalTime":"","EstimatedDepartureTime":"14:50",
                 "ActualDepartureTime":""}]}}
        """.trimIndent()
        val origin = parseItaloTrain(beforeLeaving, day)!!.stops.first()
        assertNull(origin.departureActualMillis)
        assertNull(origin.delayMin)
        assertTrue(parseItaloTrain(beforeLeaving, day)!!.notDeparted)
    }

    @Test
    fun trainNotYetDepartedIsFlagged() {
        val notLeft = """
            {"IsEmpty":false,"TrainSchedule":{"TrainNumber":"9935",
            "DepartureStationDescription":"Torino Porta Nuova","ArrivalStationDescription":"Napoli",
            "Distruption":{"DelayAmount":7},
            "StazionePartenza":{"LocationCode":"TOP","LocationDescription":"Torino Porta Nuova","StationNumber":0,
                "EstimatedDepartureTime":"11:30","ActualDepartureTime":"",
                "EstimatedArrivalTime":"01:00","ActualArrivalTime":"01:00"},
            "StazioniFerme":[],
            "StazioniNonFerme":[
                {"LocationCode":"OUE","LocationDescription":"Torino Porta di Susa","StationNumber":1,
                 "EstimatedArrivalTime":"11:38","ActualArrivalTime":"11:45",
                 "EstimatedDepartureTime":"11:40","ActualDepartureTime":""}]}}
        """.trimIndent()
        assertTrue(parseItaloTrain(notLeft, day)!!.notDeparted)
        assertFalse(parseItaloTrain(json, day)!!.notDeparted)
    }

    @Test
    fun upcomingStopsAreNotPassed() {
        val status = parseItaloTrain(json, day)!!
        val passed = status.stopStates().map { it.passed }
        assertEquals(listOf(true, true, true, false), passed)
        assertFalse(status.arrived)
    }

    @Test
    fun lastDetectionUsesDepartureOfLastReachedStop() {
        val status = parseItaloTrain(json, day)!!
        val lastReached = status.stops.filter { it.station == status.lastStation }.single()
        assertEquals(lastReached.departureActualMillis, status.lastDetectionMillis)
    }

    private val scheduled = 8 * 60 * 60_000L + 30 * 60_000L

    private fun boardEntry(arrival: Boolean, delayMin: Int) = BoardEntry(
        trainNumber = "9916", category = "Italo", operator = "Italo", counterpart = "Napoli",
        arrival = arrival, originCode = null, departureDateMillis = null,
        scheduledMillis = scheduled, delayMin = delayMin, platform = null,
        done = false,
    )

    private fun stop(arrivalActual: Long? = null, departureActual: Long? = null) = TrainStop(
        station = "Roma Termini", code = "ITALO:RMT", kind = "", scheduledMillis = scheduled,
        actualMillis = arrivalActual ?: departureActual, delayMin = null, platformScheduled = null,
        platformActual = null, suppressed = false,
        arrivalActualMillis = arrivalActual, departureActualMillis = departureActual,
    )

    @Test
    fun boardForecastIsKeptBeforeTheTrainArrives() {
        val entry = boardEntry(arrival = true, delayMin = 20)
        assertEquals(entry, italoBoardWithActual(entry, stop()))
        assertEquals(entry, italoBoardWithActual(entry, null))
    }

    @Test
    fun arrivalBoardUsesActualArrivalAfterArrival() {
        val actual = scheduled + 49 * 60_000L
        val result = italoBoardWithActual(boardEntry(arrival = true, delayMin = 20), stop(arrivalActual = actual))
        assertEquals(49, result.delayMin)
        assertTrue(result.done)
    }

    @Test
    fun departureBoardUsesActualDepartureOnceDeparted() {
        val arrival = scheduled + 49 * 60_000L
        val departure = scheduled + 60 * 60_000L
        val result = italoBoardWithActual(
            boardEntry(arrival = false, delayMin = 20),
            stop(arrivalActual = arrival, departureActual = departure),
        )
        assertEquals(60, result.delayMin)
    }

    @Test
    fun departureBoardFallsBackToArrivalWhileStillAtStation() {
        val arrival = scheduled + 49 * 60_000L
        val result = italoBoardWithActual(boardEntry(arrival = false, delayMin = 20), stop(arrivalActual = arrival))
        assertEquals(49, result.delayMin)
        assertTrue(result.done)
    }

    @Test
    fun boardRouteBecomesStopsWithScheduledTimesAndNoDuplicates() {
        val route = italoRoute(
            "Torino Porta di Susa (13.28) - Milano Expo Rho (14.14) - Milano Expo Rho (14.14) - Milano Centrale (14.30)",
            day,
        )
        assertEquals(listOf("TORINO PORTA DI SUSA", "MILANO EXPO RHO", "MILANO CENTRALE"), route.map { it.station })
        assertEquals(italoTimeMillis("13:28", day), route.first().scheduledMillis)
        assertTrue(italoRoute(null, day).isEmpty())
    }

    @Test
    fun stationBoardCombinesBothHalvesWithoutInventingActualTimes() {
        val board = parseItaloBoard(
            """
            {"IsEmpty":false,
             "ListaTreniArrivo":[{"Numero":"9920","DescrizioneLocalita":"Salerno","OraPassaggio":"13:21",
               "Ritardo":0,"InfoRoute":"Salerno (7.20) - Milano Rogoredo (13.11)"}],
             "ListaTreniPartenza":[{"Numero":"9920","DescrizioneLocalita":"Torino Porta Nuova","OraPassaggio":"13:34",
               "Ritardo":0,"InfoRoute":"Torino Porta di Susa (14.29) - Torino Porta Nuova (14.45)"}]}
            """.trimIndent(),
            day,
        )
        val status = italoBoardTrain("9920", ItaloStation("Milano Centrale", "MC_"), board)!!
        assertEquals("SALERNO", status.origin)
        assertEquals("TORINO PORTA NUOVA", status.destination)
        assertEquals(
            listOf("SALERNO", "MILANO ROGOREDO", "MILANO CENTRALE", "TORINO PORTA DI SUSA", "TORINO PORTA NUOVA"),
            status.stops.map { it.station },
        )
        assertEquals(italoTimeMillis("13:21", day), status.stops[2].arrivalScheduledMillis)
        assertEquals(italoTimeMillis("13:34", day), status.stops[2].departureScheduledMillis)
        assertTrue(status.boardForecast)
        assertFalse(status.boardRouteUnavailable)
        assertTrue(status.stops.all { it.actualMillis == null })
        assertTrue(status.stopStates(now = Long.MAX_VALUE).none { it.passed })
        assertNull(italoBoardTrain("9999", ItaloStation("Milano Centrale", "MC_"), board))
    }
}

