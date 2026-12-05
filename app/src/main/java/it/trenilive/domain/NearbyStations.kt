package it.trenilive.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A station with its coordinates, as listed in the bundled catalogue. */
data class LocatedStation(val station: Station, val location: GeoPoint)

data class NearbyStation(val station: Station, val km: Double)

/** Parses `code,name,lat,lon` lines. Malformed lines are skipped. */
fun parseStationCatalogue(csv: String): List<LocatedStation> = csv.lineSequence().mapNotNull { line ->
    val parts = line.split(',')
    if (parts.size != 4) return@mapNotNull null
    val lat = parts[2].toDoubleOrNull() ?: return@mapNotNull null
    val lon = parts[3].toDoubleOrNull() ?: return@mapNotNull null
    LocatedStation(Station(parts[1], parts[0]), GeoPoint(lat, lon))
}.toList()

/** The [limit] stations closest to [from], nearest first. */
fun nearestStations(catalogue: List<LocatedStation>, from: GeoPoint, limit: Int): List<NearbyStation> =
    catalogue.map { NearbyStation(it.station, distanceKm(from, it.location)) }
        .sortedBy { it.km }
        .take(limit)

/** Coordinates of the catalogue station named [name], matched loosely like [lastDetectedIndex]. */
fun catalogueLocation(catalogue: List<LocatedStation>, name: String): GeoPoint? {
    val wanted = comparableName(name)
    return catalogue.firstOrNull { comparableName(it.station.name) == wanted }?.location
}

/** A point on the rail track: the leg it lies on and the index of the track vertex nearest to it. */
data class TrackPosition(val leg: Int, val vertex: Int)

/** The track vertex nearest to [point] across all known legs, or null when no leg has a track. */
fun nearestTrackPosition(legs: List<List<GeoPoint>?>, point: GeoPoint): TrackPosition? {
    var best: TrackPosition? = null
    var bestKm = Double.MAX_VALUE
    legs.forEachIndexed { leg, track ->
        track?.forEachIndexed { vertex, p ->
            val km = distanceKm(p, point)
            if (km < bestKm) {
                bestKm = km
                best = TrackPosition(leg, vertex)
            }
        }
    }
    return best
}

/**
 * The travelled part of [track] once a train has been detected at [station], which sits on the track at
 * [vertex]. The line runs up to the station and then continues [pastKm] further along the track, since a
 * train that does not stop there has already gone beyond it.
 */
fun travelledThrough(track: List<GeoPoint>, vertex: Int, station: GeoPoint, pastKm: Double): List<GeoPoint> {
    val beyond = mutableListOf<GeoPoint>()
    var covered = 0.0
    for (i in vertex + 1 until track.size) {
        if (covered >= pastKm) break
        covered += distanceKm(track[i - 1], track[i])
        beyond.add(track[i])
    }
    return track.take(vertex + 1) + station + beyond
}

/** Great-circle distance in kilometres (haversine). */
fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * EARTH_RADIUS_KM * asin(sqrt(h))
}

private const val EARTH_RADIUS_KM = 6371.0
