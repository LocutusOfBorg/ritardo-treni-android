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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

    /** Last origin and destination Italo reported per train, kept because its feed can go empty for a train. */
    private val italoEnds = ConcurrentHashMap<String, Pair<String?, String?>>()

    suspend fun searchStations(query: String): List<Station> = viaggiaTreno.searchStations(query)

    suspend fun news(): List<NewsItem> = viaggiaTreno.news()

    suspend fun stationBoard(station: Station, arrival: Boolean): List<BoardEntry> {
        if (station.code.startsWith(ITALO_STATION_PREFIX)) {
            val italoStation = ItaloStation(station.name, station.code.removePrefix(ITALO_STATION_PREFIX))
            val board = italo.board(italoStation)
            val entries = withItaloActuals(italoStation, if (arrival) board.arrivals else board.departures)
            return entries.also { rememberItaloBoard(station.name, it) }
        }
        val base = viaggiaTreno.board(station.code, arrival)
        val italoStation = runCatching { italo.findStation(station.name) }.getOrNull()
            ?: return withViaggiaTrenoStops(station, base)
        val italoEntries = runCatching {
            italo.board(italoStation).let { if (arrival) it.arrivals else it.departures }
        }.getOrNull() ?: return withViaggiaTrenoStops(station, base)
        val entries = withItaloActuals(italoStation, italoEntries)
        rememberItaloBoard(station.name, entries)

        // Italo's entry for a train replaces ViaggiaTreno's, which may be missing it.
        val italoNumbers = entries.map { it.trainNumber }.toSet()
        return (withViaggiaTrenoStops(station, base.filter { it.trainNumber !in italoNumbers }) + entries)
            .sortedBy { it.scheduledMillis ?: Long.MAX_VALUE }
    }

    /** Looks up each ViaggiaTreno train's run so the card can show the station's arrival and departure together. */
    private suspend fun withViaggiaTrenoStops(station: Station, entries: List<BoardEntry>): List<BoardEntry> = coroutineScope {
        val gate = Semaphore(STOP_LOOKUP_PARALLEL)
        entries.map { entry ->
            async {
                val originCode = entry.originCode ?: return@async entry
                val departureMillis = entry.departureDateMillis ?: return@async entry
                if (originCode == ITALO_ORIGIN) return@async entry
                val status = gate.withPermit {
                    runCatching { viaggiaTreno.trainStatus(originCode, entry.trainNumber, departureMillis) }.getOrNull()
                }
                val stop = status?.stops?.firstOrNull { stopAt(it, station) }
                entry.copy(stop = stop, origin = status?.origin ?: entry.origin, destination = status?.destination ?: entry.destination)
            }
        }.awaitAll()
    }

    /**
     * Italo's board only forecasts delays and names one side of the trip. Every train's status gives its origin,
     * destination and stop here. For trains scheduled around now, that stop's actual times replace the forecast.
     */
    private suspend fun withItaloActuals(station: ItaloStation, entries: List<BoardEntry>): List<BoardEntry> = coroutineScope {
        val now = System.currentTimeMillis()
        val stationCode = ITALO_STATION_PREFIX + station.code
        val gate = Semaphore(STOP_LOOKUP_PARALLEL)
        entries.map { entry ->
            async {
                val status = gate.withPermit { runCatching { italo.trainStatus(entry.trainNumber) }.getOrNull() }
                val stop = status?.stops?.firstOrNull { it.code == stationCode }
                if (status != null && (status.origin != null || status.destination != null)) {
                    italoEnds[entry.trainNumber] = status.origin to status.destination
                }
                val (knownOrigin, knownDestination) = italoEnds[entry.trainNumber] ?: (null to null)
                // Same fallback as italoBoardStatus: the board's station and its counterpart fill the ends the feed lacks.
                val boardOrigin = if (entry.arrival) entry.counterpart else station.name
                val boardDestination = if (entry.arrival) station.name else entry.counterpart
                val withEnds = entry.copy(
                    origin = status?.origin ?: knownOrigin ?: boardOrigin,
                    destination = status?.destination ?: knownDestination ?: boardDestination,
                    stop = stop,
                )
                val scheduled = entry.scheduledMillis
                if (scheduled == null || scheduled > now + ACTUAL_LOOKAHEAD_MS || scheduled < now - ACTUAL_LOOKBACK_MS) {
                    withEnds
                } else {
                    italoBoardWithActual(withEnds, stop)
                }
            }
        }.awaitAll()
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
            notDeparted = !entry.arrival && !entry.done,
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

        /** Italo trains scheduled from 3 hours ago to 30 minutes ahead are looked up for their actual station times. */
        const val ACTUAL_LOOKAHEAD_MS = 30 * 60_000L
        const val ACTUAL_LOOKBACK_MS = 3 * 60 * 60_000L

        /** Stop lookups for one board run at a time, so a busy station does not flood ViaggiaTreno. */
        const val STOP_LOOKUP_PARALLEL = 4

        fun stopAt(stop: TrainStop, station: Station): Boolean =
            (stop.code != null && stop.code == station.code) || stop.station.equals(station.name, ignoreCase = true)
    }
}
