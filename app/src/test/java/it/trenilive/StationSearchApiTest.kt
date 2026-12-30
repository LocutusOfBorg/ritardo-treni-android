package it.trenilive

import it.trenilive.api.StationSearchApi
import it.trenilive.api.TreniRepository
import it.trenilive.api.ViaggiaTrenoApi
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.Station
import it.trenilive.domain.TrainStop
import it.trenilive.domain.catalogueLocationForNameOnly
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StationSearchApiTest {

    @Test
    fun takesFirstRailwayStationAndSkipsBusStops() {
        val text = """[
            {"lat":"45.2303","lon":"7.6025","class":"highway","type":"bus_stop"},
            {"lat":"45.2302449","lon":"7.6024856","class":"building","type":"train_station"}
        ]"""
        assertEquals(GeoPoint(45.2302449, 7.6024856), StationSearchApi.parseStation(text))
    }

    @Test
    fun noRailwayResultGivesNull() {
        assertNull(StationSearchApi.parseStation("""[{"lat":"45.2","lon":"7.6","class":"highway","type":"bus_stop"}]"""))
        assertNull(StationSearchApi.parseStation("[]"))
    }

    @Test
    fun mapUsesBundledBuscaLocationForStopsWithoutCodes() = runBlocking {
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("[]".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(stationSearch = StationSearchApi(client))
        val stop = TrainStop("BUSCA", null, "", null, null, null, null, null, false)
        val point = GeoPoint(44.520585, 7.481589)
        val catalogue = listOf(LocatedStation(Station("BUSCA", "S00704"), point))
        assertEquals(listOf(point), repository.stopLocations(listOf(stop), catalogue))
        assertEquals(0, requests.get())
    }

    @Test
    fun ambiguousNamesDoNotSelectAnArbitraryStation() {
        val catalogue = listOf(
            LocatedStation(Station("BUSCA", "A"), GeoPoint(44.5, 7.4)),
            LocatedStation(Station("Busca", "B"), GeoPoint(45.0, 7.5)),
        )
        assertNull(catalogueLocationForNameOnly(catalogue, "busca"))
        assertNull(catalogueLocationForNameOnly(catalogue, "unknown"))
    }

    @Test
    fun codedStopsContinueToUseTheirOwnStationCoordinates() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"lat":45.3,"lon":7.6}""".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client))
        val stop = TrainStop("BUSCA", "TEST-CODED-BUSCA", "", null, null, null, null, null, false)
        val catalogue = listOf(LocatedStation(Station("BUSCA", "S00704"), GeoPoint(44.520585, 7.481589)))
        assertEquals(listOf(GeoPoint(45.3, 7.6)), repository.stopLocations(listOf(stop), catalogue))
    }

    @Test
    fun codedStopUsesMatchingCatalogueCodeRatherThanNameOrOperator() = runBlocking {
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"lat":45.3,"lon":7.6}""".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client))
        val stop = TrainStop("SAME NAME", "TEST-GENERAL", "", null, null, null, null, null, false)
        val point = GeoPoint(44.2, 7.5)
        val catalogue = listOf(
            LocatedStation(Station("SAME NAME", "OTHER"), GeoPoint(45.0, 8.0)),
            LocatedStation(Station("OTHER NAME", "TEST-GENERAL"), point),
        )

        assertEquals(listOf(point), repository.stopLocations(listOf(stop), catalogue))
        assertEquals(0, requests.get())
    }

    @Test
    fun ambiguousOrInvalidCatalogueCodeFallsBackToOperator() = runBlocking {
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"lat":45.3,"lon":7.6}""".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client))
        val stops = listOf(
            TrainStop("AMBIGUOUS", "TEST-AMBIGUOUS", "", null, null, null, null, null, false),
            TrainStop("INVALID", "TEST-INVALID", "", null, null, null, null, null, false),
        )
        val catalogue = listOf(
            LocatedStation(Station("AMBIGUOUS", "TEST-AMBIGUOUS"), GeoPoint(44.0, 7.0)),
            LocatedStation(Station("AMBIGUOUS", "TEST-AMBIGUOUS"), GeoPoint(45.0, 8.0)),
            LocatedStation(Station("INVALID", "TEST-INVALID"), GeoPoint(0.0, 0.0)),
        )

        assertEquals(listOf(GeoPoint(45.3, 7.6), GeoPoint(45.3, 7.6)), repository.stopLocations(stops, catalogue))
        assertEquals(2, requests.get())
    }

    @Test
    fun mapUsesCorrectedCatalogueCoordinatesForCrossBorderStops() = runBlocking {
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"lat":44.05,"lon":7.59}""".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client))
        val catalogue = listOf(
            LocatedStation(Station("LA BRIGUE", "S00634"), GeoPoint(44.0625669, 7.6056235)),
            LocatedStation(Station("ST.DALMAS DE TENDE", "S00620"), GeoPoint(44.0558738, 7.5840056)),
        )
        val stops = catalogue.map { TrainStop(it.station.name, it.station.code, "", null, null, null, null, null, false) }

        assertEquals(catalogue.map { it.location }, repository.stopLocations(stops, catalogue))
        assertEquals(0, requests.get())
    }

    @Test
    fun correctedStationFallsBackToOperatorWhenAbsentFromCatalogue() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"lat":44.05,"lon":7.59}""".toResponseBody()).build()
        }.build()
        val repository = TreniRepository(viaggiaTreno = ViaggiaTrenoApi(client))
        val stop = TrainStop("FONTAN SAORGE", "S00621", "", null, null, null, null, null, false)

        assertEquals(listOf(GeoPoint(44.05, 7.59)), repository.stopLocations(listOf(stop)))
    }
}
