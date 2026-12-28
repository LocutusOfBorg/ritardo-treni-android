package it.trenilive

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.Station
import it.trenilive.domain.distanceKm
import it.trenilive.domain.nearestStations
import it.trenilive.domain.parseStationCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyStationsTest {

    private val milanCentrale = GeoPoint(45.486347, 9.204528)
    private val romaTermini = GeoPoint(41.900636, 12.502026)

    @Test
    fun catalogueSkipsMalformedLines() {
        val parsed = parseStationCatalogue("S01700,MILANO CENTRALE,45.486347,9.204528\nbroken\nS1,X,abc,9.0\n")
        assertEquals(listOf(Station("MILANO CENTRALE", "S01700")), parsed.located.map { it.station })
        assertEquals(mapOf("S01700" to "MILANO CENTRALE"), parsed.namesByCode)
    }

    @Test
    fun catalogueIncludesNamesWithoutInventingPositions() {
        val parsed = parseStationCatalogue(
            "S00088,TORINO AEROPORTO DI CASELLE,,\n" +
                "S01700,MILANO CENTRALE,45.486347,9.204528\n" +
                "S1,INCOMPLETE,45.0,\n",
        )
        assertEquals("TORINO AEROPORTO DI CASELLE", parsed.namesByCode["S00088"])
        assertNull(parsed.namesByCode["S1"])
        assertEquals(listOf("MILANO CENTRALE"), nearestStations(parsed.located, milanCentrale, 5).map { it.station.name })
    }

    @Test
    fun nearestReturnsClosestStationsFirstUpToLimit() {
        val catalogue = listOf(
            LocatedStation(Station("ROMA TERMINI", "S08409"), romaTermini),
            LocatedStation(Station("MILANO CENTRALE", "S01700"), milanCentrale),
            LocatedStation(Station("MONZA", "S01800"), GeoPoint(45.5845, 9.2744)),
        )
        val nearest = nearestStations(catalogue, GeoPoint(45.4642, 9.19), limit = 2)
        assertEquals(listOf("MILANO CENTRALE", "MONZA"), nearest.map { it.station.name })
        assertTrue(nearest[0].km < nearest[1].km)
    }

    @Test
    fun distanceBetweenMilanAndRomeIsAboutFourHundredSeventyEightKm() {
        val km = distanceKm(milanCentrale, romaTermini)
        assertTrue("was $km", km in 470.0..485.0)
    }
}
