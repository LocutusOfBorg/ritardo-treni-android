package it.trenilive

import it.trenilive.api.RailRoutingApi
import it.trenilive.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RailRoutingApiTest {

    @Test
    fun railPathReadsGeoJsonLongitudeLatitudeOrder() {
        val text = """{"paths":[{"distance":10.0,"points":{"type":"LineString","coordinates":[[7.678,45.0625],[7.7,45.07],[7.71,45.08]]}}]}"""
        assertEquals(
            listOf(GeoPoint(45.0625, 7.678), GeoPoint(45.07, 7.7), GeoPoint(45.08, 7.71)),
            RailRoutingApi.parseRailPath(text),
        )
    }

    @Test
    fun errorResponseHasNoPath() {
        assertNull(RailRoutingApi.parseRailPath("""{"message":"Connection between locations not found"}"""))
    }
}
