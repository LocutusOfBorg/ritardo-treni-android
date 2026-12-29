package it.trenilive

import it.trenilive.api.ArenawaysApi
import it.trenilive.api.ItaloApi
import it.trenilive.api.TreniRepository
import it.trenilive.api.ViaggiaTrenoApi
import it.trenilive.api.parseArenawaysPage
import it.trenilive.api.parseArenawaysRoute
import it.trenilive.domain.ARENAWAYS_ORIGIN
import it.trenilive.domain.Station
import it.trenilive.domain.TicketSites
import it.trenilive.domain.TrainRef
import it.trenilive.ui.refOf
import java.time.OffsetDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

internal fun arenawaysPage(number: String, data: String, unavailable: Boolean = false): String {
    val chunk = """16:["$","div",null,{"children":["$","component","$number",{"trainNumber":"$number","trainData":$data,"unavailable":$unavailable}]}]"""
    return "<html><script>self.__next_f.push([1,${JsonPrimitive(chunk)}])</script></html>"
}

private val train = """
    {"TrainHeader":{"BrandCategory":"Reg","LastCheck":{"PlaceName":"SALUZZO","Time":"2026-12-29T20:44:00+01:00","Delay":"1"}},
     "Path":[
       {"PlaceName":"SAVIGLIANO","Arrived":false,"Departed":true,
        "Departure":{"Time":"2026-12-29T20:22:00+01:00","Delay":"2","Platform":"1"}},
       {"PlaceName":"SALUZZO","Arrived":true,"Departed":true,
        "Arrival":{"Time":"2026-12-29T20:37:00+01:00","Delay":"1"},
        "Departure":{"Time":"2026-12-29T20:43:00+01:00","Delay":"1"}},
       {"PlaceName":"BUSCA","Arrived":false,"Departed":false,
        "Arrival":{"Time":"2026-12-29T21:06:00+01:00","Platform":"2"},
        "Departure":{"Time":"2026-12-29T21:07:00+01:00","Platform":"2"}},
       {"PlaceName":"CUNEO","Arrived":false,"Departed":false,
        "Arrival":{"Time":"2026-12-29T21:27:00+01:00","Platform":"3"}}]}
""".trimIndent()

class ArenawaysTest {
    private fun client(body: String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body(body.toResponseBody()).build()
    }.build()

    @Test
    fun parsesLiveStopsWithoutInventingFutureActuals() {
        val status = parseArenawaysPage(arenawaysPage("11939", train), "11939")!!
        assertEquals("Arenaways", status.operator)
        assertEquals("SAVIGLIANO", status.origin)
        assertEquals("CUNEO", status.destination)
        assertEquals(1, status.delayMin)
        assertEquals("SALUZZO", status.lastStation)
        val expected = OffsetDateTime.parse("2026-12-29T20:24:00+01:00").toInstant().toEpochMilli()
        assertEquals(expected, status.stops.first().departureActualMillis)
        assertNull(status.stops.last().arrivalActualMillis)
        assertFalse(status.arrived)
        assertEquals(TicketSites.ARENAWAYS, TicketSites.forOperator(status.operator))
    }

    @Test
    fun missingAndUnavailableAreDifferent() {
        assertNull(parseArenawaysPage(arenawaysPage("123", "null"), "123"))
        assertThrows(IllegalStateException::class.java) {
            parseArenawaysPage(arenawaysPage("123", "null", true), "123")
        }
        assertThrows(IllegalStateException::class.java) {
            parseArenawaysPage("<html></html>", "123")
        }
    }

    @Test
    fun parsesLongFlightChunks() {
        val padded = train.replace("\"TrainHeader\"", "\"unused\":\"${"x".repeat(200_000)}\",\"TrainHeader\"")
        assertEquals("CUNEO", parseArenawaysPage(arenawaysPage("11939", padded), "11939")!!.destination)
    }

    @Test
    fun searchAndSavedReferenceUseArenaways() = runBlocking {
        val repo = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client("")),
            italo = ItaloApi(client("""{"IsEmpty":true}""")),
            arenaways = ArenawaysApi(client(arenawaysPage("11939", train))),
        )
        val found = repo.findTrain("11939").single()
        assertEquals(ARENAWAYS_ORIGIN, found.originCode)
        val ref = TrainRef(found.number, found.originCode, found.departureDateMillis)
        assertEquals("CUNEO", repo.trainStatus(ref).destination)
        assertEquals("SAVIGLIANO", repo.findTrainOrigin(ref))
    }

    @Test
    fun routeParsingDistinguishesEmptyAndUnavailable() {
        fun page(chunk: String) = "<script>self.__next_f.push([1,${JsonPrimitive(chunk)}])</script>"
        val result = page("""94:["$",{"children":"Trains today"},{"href":"/treno/11939"},{"href":"/treno/11939"}]""")
        assertEquals(listOf("11939"), parseArenawaysRoute(result))
        assertTrue(parseArenawaysRoute(page("""91:["$",{"title":"No trains on this route"}]""")).isEmpty())
        assertThrows(IllegalStateException::class.java) {
            parseArenawaysRoute(page("""91:["$",{"title":"Live data unavailable"}]"""))
        }
        assertThrows(IllegalStateException::class.java) { parseArenawaysRoute("<html></html>") }
    }

    @Test
    fun buscaBoardIncludesArenawaysOnceForArrivalsAndDepartures() = runBlocking {
        val routeChunk = """94:["$",{"children":"Trains today"},{"href":"/treno/11939"}]"""
        val routePage = "<script>self.__next_f.push([1,${JsonPrimitive(routeChunk)}])</script>"
        val arenawaysClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath.contains("/route/")) routePage else arenawaysPage("11939", train)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client("[]")),
            italo = ItaloApi(client("""{"stations":[]}""")),
            arenaways = ArenawaysApi(arenawaysClient),
        )
        val station = Station("BUSCA", "S00704")
        val arrival = repository.stationBoard(station, true).single()
        val departure = repository.stationBoard(station, false).single()
        assertEquals("11939", arrival.trainNumber)
        assertEquals("SAVIGLIANO", arrival.counterpart)
        assertEquals("CUNEO", departure.counterpart)
        assertNull(departure.stop?.departureActualMillis)
        assertEquals(TrainRef("11939", ARENAWAYS_ORIGIN, 0), refOf(departure))
        assertEquals(repository.trainStatus(refOf(departure)!!).number, departure.trainNumber)
    }

    @Test
    fun duplicateBoardRowIsReplacedOnlyForTheSameScheduledRun() = runBlocking {
        val routeChunk = """94:["$",{"children":"Trains today"},{"href":"/treno/11939"}]"""
        val routePage = "<script>self.__next_f.push([1,${JsonPrimitive(routeChunk)}])</script>"
        val arenawaysClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath.contains("/route/")) routePage else arenawaysPage("11939", train)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val time = OffsetDateTime.parse("2026-12-29T21:07:00+01:00").toInstant().toEpochMilli()
        val existing = """
            [{"numeroTreno":"11939","orarioPartenza":$time},
             {"numeroTreno":"11939","orarioPartenza":${time + 3_600_000}},
             {"numeroTreno":"11939","orarioPartenza":$time,"origine":"UNRELATED"}]
        """.trimIndent()
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client(existing)),
            italo = ItaloApi(client("""{"stations":[]}""")),
            arenaways = ArenawaysApi(arenawaysClient),
        )
        val rows = repository.stationBoard(Station("BUSCA", "S00704"), false)
        assertEquals(3, rows.size)
        assertEquals(1, rows.count { it.operator == "Arenaways" })
        assertTrue(rows.any { it.origin == "UNRELATED" })
    }

    @Test
    fun unrelatedStationDoesNotQueryArenaways() = runBlocking {
        val requests = AtomicInteger()
        val arenawaysClient = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("unexpected".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client("[]")),
            italo = ItaloApi(client("""{"stations":[]}""")),
            arenaways = ArenawaysApi(arenawaysClient),
        )
        assertTrue(repository.stationBoard(Station("OTHER", "S99999"), false).isEmpty())
        assertEquals(0, requests.get())
    }
}
