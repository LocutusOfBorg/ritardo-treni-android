package it.trenilive

import it.trenilive.api.StationSearchApi
import it.trenilive.domain.GeoPoint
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
}
