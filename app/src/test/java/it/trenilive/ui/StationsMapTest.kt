package it.trenilive.ui

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationsMapTest {
    private fun station(code: String, lat: Double, lon: Double) =
        LocatedStation(Station(code, code), GeoPoint(lat, lon))

    @Test
    fun nearbyStationsSeparateAsTheMapZoomsIn() {
        val stations = listOf(
            station("A", 45.0, 7.0),
            station("B", 45.0, 7.01),
            station("C", 41.9, 12.5),
        )
        val zoomedOut = stationClusters(stations, zoom = 5.0, tileSize = 256, cellSize = 56f)
        val zoomedIn = stationClusters(stations, zoom = 18.0, tileSize = 256, cellSize = 56f)
        assertTrue(zoomedOut.any { group -> group.map { it.station.code }.containsAll(listOf("A", "B")) })
        assertEquals(3, zoomedIn.size)
        assertEquals(stations.toSet(), zoomedIn.flatten().toSet())
    }

    @Test
    fun stationsAtTheSameCoordinatesRemainAvailableInOneCluster() {
        val stations = listOf(station("A", 45.0, 7.0), station("B", 45.0, 7.0))
        val clusters = stationClusters(stations, zoom = 20.0, tileSize = 256, cellSize = 56f)
        assertEquals(listOf(stations), clusters)
    }

    @Test
    fun nearbyStationsAcrossCellBoundariesDoNotProduceOverlappingMarkers() {
        val stations = listOf(station("A", 0.0, -0.02), station("B", 0.0, 0.02))
        val clusters = stationClusters(stations, zoom = 10.0, tileSize = 256, cellSize = 56f)
        assertEquals(listOf(stations), clusters)
    }
}
