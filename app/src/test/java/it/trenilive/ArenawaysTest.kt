package it.trenilive

import it.trenilive.api.ArenawaysApi
import it.trenilive.api.ItaloApi
import it.trenilive.api.TreniRepository
import it.trenilive.api.ViaggiaTrenoApi
import it.trenilive.api.parseArenawaysPage
import it.trenilive.domain.ARENAWAYS_ORIGIN
import it.trenilive.domain.TicketSites
import it.trenilive.domain.TrainRef
import java.time.OffsetDateTime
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
}
