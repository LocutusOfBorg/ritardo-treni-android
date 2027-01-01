package it.trenilive

import it.trenilive.api.ItaloApi
import it.trenilive.api.ArenawaysApi
import it.trenilive.api.TreniRepository
import it.trenilive.api.ViaggiaTrenoApi
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.RecentTrain
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.stopStates
import it.trenilive.ui.refOf
import it.trenilive.ui.mergeLegacyItaloRecents
import it.trenilive.ui.recordRecentTrain
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TrainSearchTest {
    private fun client(response: (String) -> String) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(response(request.url.encodedPath).toResponseBody())
            .build()
    }.build()

    @Test
    fun stationSearchAddsCatalogueSubstringMatchesAndKeepsOnlineResultsFirst() = runBlocking {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "LINGOTTO|S99999\nTORINO LINGOTTO|S00452" }),
        )
        val catalogue = mapOf(
            "S00452" to "TORINO LINGOTTO",
            "S00001" to "LINGOTTO OVEST",
            "S00002" to "ROMA TERMINI",
        )
        assertEquals(
            listOf(
                Station("LINGOTTO", "S99999"),
                Station("TORINO LINGOTTO", "S00452"),
                Station("LINGOTTO OVEST", "S00001"),
            ),
            repository.searchStations("lingotto", catalogue),
        )
    }

    @Test
    fun stationSearchFindsCatalogueNamesWithoutCoordinatesOrMatchingAccents() = runBlocking {
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client { "" }))
        val catalogue = mapOf("S00090" to "CIRIÈ", "S00452" to "TORINO LINGOTTO")
        assertEquals(listOf(Station("CIRIÈ", "S00090")), repository.searchStations("cirie", catalogue))
        assertEquals(listOf(Station("TORINO LINGOTTO", "S00452")), repository.searchStations(" lingotto ", catalogue))
        assertEquals(emptyList<Station>(), repository.searchStations("unknown", catalogue))
    }

    @Test
    fun mergesLegacyItaloRecentWithItsOnlyStationBackedReference() {
        val legacy = TrainRef("9916", ITALO_ORIGIN, 0L)
        val board = TrainRef("9916", "ITALO:OUE", 0L)
        val other = TrainRef("3249", "S00219", 1L)
        val saved = listOf(RecentTrain(legacy), RecentTrain(other), RecentTrain(board))
        assertEquals(listOf(RecentTrain(board), RecentTrain(other)), mergeLegacyItaloRecents(saved))
        assertEquals(
            listOf(RecentTrain(board), RecentTrain(other)),
            recordRecentTrain(listOf(RecentTrain(other), RecentTrain(board)), legacy),
        )
    }

    @Test
    fun retainsAmbiguousItaloReferencesAndDistinctSameNumberRuns() {
        val entries = listOf(
            RecentTrain(TrainRef("9916", ITALO_ORIGIN, 0L)),
            RecentTrain(TrainRef("9916", "ITALO:OUE", 0L)),
            RecentTrain(TrainRef("9916", "ITALO:TOP", 0L)),
            RecentTrain(TrainRef("66", "S01700", 1L)),
            RecentTrain(TrainRef("66", "S01066", 1L)),
        )
        assertEquals(entries, mergeLegacyItaloRecents(entries))
    }

    @Test
    fun findsViaggiaTrenoRunsWithoutQueryingItalo() = runBlocking {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "2014 - MILANO CENTRALE - 28/12/26|2014-S01700-1798412400000" }),
            italo = ItaloApi(client { error("Unexpected Italo request") }),
        )
        val result = repository.findTrain("2014").single()
        assertEquals("2014", result.number)
        assertEquals("S01700", result.originCode)
    }

    @Test
    fun missingCatalogueOriginUsesTheMatchingTrainAndStationCode() = runBlocking {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client {
                """
                26406 - TORINO PORTA NUOVA - 28/12/26|26406-S00219-1798412400000
                26406 - CIRIE' - 28/12/26|26406-S00090-1798412400000
                """.trimIndent()
            }),
            italo = ItaloApi(client { error("Unexpected Italo request") }),
        )
        assertEquals("CIRIE'", repository.findTrainOrigin(TrainRef("26406", "S00090", 0L)))
        assertNull(repository.findTrainOrigin(TrainRef("26406", "S99999", 0L)))
    }

    @Test
    fun missingCatalogueOriginPropagatesNetworkErrors() {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { throw IOException("ViaggiaTreno unavailable") }),
        )
        val error = assertThrows(IOException::class.java) {
            runBlocking { repository.findTrainOrigin(TrainRef("26406", "S00090", 0L)) }
        }
        assertEquals("ViaggiaTreno unavailable", error.message)
    }

    @Test
    fun fallsBackToItaloAndReportsNoResults() = runBlocking {
        val viaggiaTreno = ViaggiaTrenoApi(client { "" })
        val found = TreniRepository(
            viaggiaTreno = viaggiaTreno,
            italo = ItaloApi(client {
                """{"IsEmpty":false,"TrainSchedule":{"TrainNumber":"9935","DepartureStationDescription":"Torino"}}"""
            }),
        ).findTrain("9935").single()
        assertEquals(ITALO_ORIGIN, found.originCode)
        assertEquals("9935", found.number)
        val missing = TreniRepository(
            viaggiaTreno = viaggiaTreno,
            italo = ItaloApi(client { """{"IsEmpty":true}""" }),
            arenaways = ArenawaysApi(client { arenawaysPage("99999", "null") }),
        )
        assertTrue(missing.findTrain("99999").isEmpty())
    }

    @Test
    fun italoNetworkFailureIsNotReportedAsNoResults() {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "" }),
            italo = ItaloApi(client { throw IOException("Italo unavailable") }),
        )
        val error = assertThrows(IOException::class.java) {
            runBlocking { repository.findTrain("9935") }
        }
        assertEquals("Italo unavailable", error.message)
    }

    @Test
    fun stationBoardSearchCanBeReopenedWithANewRepository() = runBlocking {
        val stations = """
            {"stations":[
              {"name":"Milano Centrale","stationCode":"MC_","isItaloStation":true},
              {"name":"Salerno","stationCode":"SAL","isItaloStation":true},
              {"name":"Torino Porta Nuova","stationCode":"TOP","isItaloStation":true}]}
        """.trimIndent()
        val board = """
            {"IsEmpty":false,
             "ListaTreniArrivo":[{"Numero":"9920","DescrizioneLocalita":"Salerno","OraPassaggio":"13:21",
               "Ritardo":0,"InfoRoute":"Salerno (7.20)"}],
             "ListaTreniPartenza":[{"Numero":"9920","DescrizioneLocalita":"Torino Porta Nuova","OraPassaggio":"13:34",
               "Ritardo":0,"InfoRoute":"Torino Porta Nuova (14.45)"}]}
        """.trimIndent()
        fun repository() = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "" }),
            italo = ItaloApi(client { path ->
                when {
                    path.endsWith("/getStations") -> stations
                    path.endsWith("/RicercaTrenoService") -> """{"IsEmpty":true}"""
                    path.endsWith("/RicercaStazioneService") -> board
                    else -> error("Unexpected Italo endpoint: $path")
                }
            }),
        )
        val search = repository().findItaloTrainAtStation("9920", Station("MILANO CENTRALE", "S01700")).single()
        assertEquals(ITALO_STATION_PREFIX + "MC_", search.originCode)
        val ref = TrainRef(search.number, search.originCode, search.departureDateMillis)
        val status = repository().trainStatus(ref)
        assertTrue(status.boardForecast)
        assertEquals("SALERNO", status.origin)
        assertEquals("TORINO PORTA NUOVA", status.destination)
        assertEquals(listOf("SALERNO", "MILANO CENTRALE", "TORINO PORTA NUOVA"), status.stops.map { it.station })
    }

    @Test
    fun emptyItaloRouteKeepsBoardStationAndCanBeReopened() = runBlocking {
        val stations = """
            {"stations":[
              {"name":"Salerno","stationCode":"SAL","isItaloStation":true},
              {"name":"Torino Porta Nuova","stationCode":"TOP","isItaloStation":true}]}
        """.trimIndent()
        val board = """
            {"IsEmpty":false,
             "ListaTreniArrivo":[{"Numero":"9916","DescrizioneLocalita":"Salerno","OraPassaggio":"13:30",
               "Ritardo":0,"InfoRoute":""}],
             "ListaTreniPartenza":[]}
        """.trimIndent()
        fun repository() = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { error("Unexpected ViaggiaTreno request") }),
            italo = ItaloApi(client { path ->
                when {
                    path.endsWith("/getStations") -> stations
                    path.endsWith("/RicercaTrenoService") -> """{"IsEmpty":true}"""
                    path.endsWith("/RicercaStazioneService") -> board
                    else -> error("Unexpected Italo endpoint: $path")
                }
            }),
        )
        val repo = repository()
        val entry = repo.stationBoard(Station("TORINO PORTA NUOVA", "ITALO:TOP"), arrival = true).single()
        val ref = refOf(entry)!!
        assertEquals(TrainRef("9916", "ITALO:TOP", 0L), ref)
        val legacy = repo.trainStatus(TrainRef("9916", ITALO_ORIGIN, 0L))
        val reopened = repository().trainStatus(ref)
        for (status in listOf(legacy, reopened)) {
            assertEquals(listOf("SALERNO", "TORINO PORTA NUOVA"), status.stops.map { it.station })
            assertEquals("ITALO:TOP", status.stops.last().code)
            assertTrue(status.stops.last().arrivalScheduledMillis != null)
            assertTrue(status.stops.all { it.actualMillis == null })
            assertTrue(status.boardForecast)
            assertTrue(status.boardRouteUnavailable)
            assertFalse(status.arrived)
            assertFalse(status.notDeparted)
            assertNull(status.lastStation)
            assertTrue(status.stopStates(now = Long.MAX_VALUE).none { it.passed })
        }
    }

    @Test
    fun emptyItaloDepartureRouteIncludesKnownDestination() = runBlocking {
        val stations = """
            {"stations":[
              {"name":"Salerno","stationCode":"SAL","isItaloStation":true},
              {"name":"Torino Porta Nuova","stationCode":"TOP","isItaloStation":true}]}
        """.trimIndent()
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { error("Unexpected ViaggiaTreno request") }),
            italo = ItaloApi(client { path ->
                when {
                    path.endsWith("/getStations") -> stations
                    path.endsWith("/RicercaTrenoService") -> """{"IsEmpty":true}"""
                    path.endsWith("/RicercaStazioneService") -> """
                        {"IsEmpty":false,"ListaTreniArrivo":[],
                         "ListaTreniPartenza":[{"Numero":"9916","DescrizioneLocalita":"Torino Porta Nuova",
                         "OraPassaggio":"06:20","Ritardo":0,"InfoRoute":""}]}
                    """.trimIndent()
                    else -> error("Unexpected Italo endpoint: $path")
                }
            }),
        )
        val status = repository.trainStatus(TrainRef("9916", "ITALO:SAL", 0L))
        assertEquals(listOf("SALERNO", "TORINO PORTA NUOVA"), status.stops.map { it.station })
        assertEquals("ITALO:TOP", status.stops.last().code)
        assertTrue(status.boardRouteUnavailable)
    }

    @Test
    fun boardEntryKeepsLegacyReferenceWhenLiveDetailsAreAvailable() = runBlocking {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { error("Unexpected ViaggiaTreno request") }),
            italo = ItaloApi(client { path ->
                when {
                    path.endsWith("/RicercaTrenoService") -> """
                        {"IsEmpty":false,"TrainSchedule":{"TrainNumber":"9916",
                         "DepartureStationDescription":"Salerno","ArrivalStationDescription":"Torino Porta Nuova"}}
                    """.trimIndent()
                    path.endsWith("/RicercaStazioneService") -> """
                        {"IsEmpty":false,"ListaTreniArrivo":[{"Numero":"9916","DescrizioneLocalita":"Salerno",
                         "OraPassaggio":"13:30","Ritardo":0}],"ListaTreniPartenza":[]}
                    """.trimIndent()
                    else -> error("Unexpected Italo endpoint: $path")
                }
            }),
        )
        val entry = repository.stationBoard(Station("TORINO PORTA NUOVA", "ITALO:TOP"), arrival = true).single()
        assertEquals(TrainRef("9916", ITALO_ORIGIN, 0L), refOf(entry))
    }
}
