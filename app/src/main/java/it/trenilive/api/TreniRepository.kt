package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.NewsItem
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * Single entry point for the screens. ViaggiaTreno is the primary source for all operators.
 * Italo fills in Italo trains and Italo station boards, and any Italo failure is ignored so the
 * ViaggiaTreno data still shows.
 */
class TreniRepository(
    private val viaggiaTreno: ViaggiaTrenoApi = ViaggiaTrenoApi(),
    private val italo: ItaloApi = ItaloApi(),
) {
    /** Italo board rows by train number, with the station they were listed at. */
    private val italoBoardEntries = ConcurrentHashMap<String, Pair<String, BoardEntry>>()

    suspend fun searchStations(query: String): List<Station> = viaggiaTreno.searchStations(query)

    suspend fun news(): List<NewsItem> = viaggiaTreno.news()

    suspend fun stationBoard(station: Station, arrival: Boolean): List<BoardEntry> {
        if (station.code.startsWith(ITALO_STATION_PREFIX)) {
            val italoStation = ItaloStation(station.name, station.code.removePrefix(ITALO_STATION_PREFIX))
            val board = italo.board(italoStation)
            return (if (arrival) board.arrivals else board.departures).also { rememberItaloBoard(station.name, it) }
        }
        val base = viaggiaTreno.board(station.code, arrival)
        val italoEntries = runCatching {
            italo.findStation(station.name)?.let { italo.board(it) }
        }.getOrNull()?.let { if (arrival) it.arrivals else it.departures } ?: return base
        rememberItaloBoard(station.name, italoEntries)

        // Italo's entry for a train replaces ViaggiaTreno's, which may be missing it.
        val italoNumbers = italoEntries.map { it.trainNumber }.toSet()
        return (base.filter { it.trainNumber !in italoNumbers } + italoEntries)
            .sortedBy { it.scheduledMillis ?: Long.MAX_VALUE }
    }

    private fun rememberItaloBoard(stationName: String, entries: List<BoardEntry>) {
        entries.forEach { italoBoardEntries[it.trainNumber] = stationName to it }
    }

    /** Italo's per-train lookup can be empty for a train its station boards still list. */
    private fun italoBoardStatus(number: String): TrainStatus? {
        val (stationName, entry) = italoBoardEntries[number.trim()] ?: return null
        val (origin, destination) = if (entry.arrival) entry.counterpart to stationName else stationName to entry.counterpart
        return TrainStatus(
            number = entry.trainNumber,
            category = entry.category,
            operator = entry.operator,
            origin = origin,
            destination = destination,
            delayMin = entry.delayMin,
            lastStation = null,
            lastDetectionMillis = null,
            arrived = entry.done,
            stops = emptyList(),
            scheduledMillis = entry.scheduledMillis,
            platform = entry.platform?.takeIf { it.isNotBlank() && it != "N/A" },
        )
    }

    /** Searches ViaggiaTreno first and falls back to Italo when it does not know the number. */
    suspend fun findTrain(number: String): List<TrainSearchResult> {
        val results = viaggiaTreno.searchTrain(number)
        if (results.isNotEmpty()) return results
        val status = runCatching { italo.trainStatus(number) }.getOrNull() ?: return emptyList()
        return listOf(
            TrainSearchResult(
                number = status.number.ifEmpty { number.trim() },
                origin = status.origin.orEmpty(),
                date = "",
                originCode = ITALO_ORIGIN,
                departureDateMillis = 0L,
            ),
        )
    }

    suspend fun trainStatus(ref: TrainRef): TrainStatus =
        if (ref.originCode == ITALO_ORIGIN) {
            italo.trainStatus(ref.number) ?: italoBoardStatus(ref.number) ?: error("treno Italo non trovato")
        } else {
            viaggiaTreno.trainStatus(ref.originCode, ref.number, ref.departureMillis)
        }

    /** Coordinates for each stop, in route order. An entry is null when the station has no known position. */
    suspend fun stopLocations(stops: List<TrainStop>): List<GeoPoint?> = coroutineScope {
        stops.map { stop -> async { stop.code?.let { locate(it) } } }.awaitAll()
    }

    private suspend fun locate(code: String): GeoPoint? {
        locations[code]?.let { return it }
        val point = runCatching {
            if (code.startsWith(ITALO_STATION_PREFIX)) {
                italo.stationLocation(code.removePrefix(ITALO_STATION_PREFIX))
            } else {
                viaggiaTreno.stationLocation(code)
            }
        }.getOrNull()?.takeIf { it.isInItaly() } ?: return null
        locations[code] = point
        return point
    }

    private companion object {
        /** Station positions do not change, so they are kept for the whole session. */
        val locations = ConcurrentHashMap<String, GeoPoint>()
    }
}
