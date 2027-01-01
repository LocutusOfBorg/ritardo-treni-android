package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.ARENAWAYS_ORIGIN
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.LocatedStation
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.NewsItem
import it.trenilive.domain.StrikeNotice
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import it.trenilive.domain.distanceKm
import it.trenilive.domain.comparableName
import it.trenilive.domain.catalogueLocationForNameOnly
import it.trenilive.domain.mergeStationSearchResults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Single entry point for the screens. ViaggiaTreno is the primary source for all operators.
 * Italo fills in Italo trains and station boards; Arenaways supplies train searches and selected boards.
 * An Italo board failure is ignored so ViaggiaTreno's board still shows.
 */
class TreniRepository(
    private val viaggiaTreno: ViaggiaTrenoApi = ViaggiaTrenoApi(),
    private val italo: ItaloApi = ItaloApi(),
    private val rail: RailRoutingApi = RailRoutingApi(),
    private val stationSearch: StationSearchApi = StationSearchApi(),
    private val mitStrikes: MitStrikesApi = MitStrikesApi(),
    private val arenaways: ArenawaysApi = ArenawaysApi(),
) {
    /** Italo board rows by train number, with the station they were listed at. */
    private val italoBoardEntries = ConcurrentHashMap<String, Pair<ItaloStation, ItaloBoard>>()

    /** Last origin and destination Italo reported per train, kept because its feed can go empty for a train. */
    private val italoEnds = ConcurrentHashMap<String, Pair<String?, String?>>()

    /** When each train's origin was last looked up without a result, in epoch millis. */
    private val italoOriginMisses = ConcurrentHashMap<String, Long>()

    suspend fun searchStations(query: String, namesByCode: Map<String, String>): List<Station> =
        mergeStationSearchResults(query, viaggiaTreno.searchStations(query), namesByCode)

    suspend fun news(): List<NewsItem> = viaggiaTreno.news()

    suspend fun strikes(): List<StrikeNotice> = mitStrikes.strikes()

    suspend fun stationBoard(station: Station, arrival: Boolean): List<BoardEntry> {
        if (station.code.startsWith(ITALO_STATION_PREFIX)) {
            val italoStation = ItaloStation(station.name, station.code.removePrefix(ITALO_STATION_PREFIX))
            val board = italo.board(italoStation)
            val entries = withItaloActuals(italoStation, if (arrival) board.arrivals else board.departures)
            return entries.also { rememberItaloBoard(italoStation, board) }
        }
        val base = coroutineScope {
            // ViaggiaTreno's board covers only the next hour or so, so later windows are added.
            val windows = listOf(0L, 2L, 4L).map { hours ->
                async {
                    val at = Date(System.currentTimeMillis() + hours * 3_600_000L)
                    if (hours == 0L) viaggiaTreno.board(station.code, arrival, at)
                    else runCatching { viaggiaTreno.board(station.code, arrival, at) }.getOrDefault(emptyList())
                }
            }
            windows.awaitAll().flatten().distinctBy {
                listOf(it.trainNumber, it.scheduledMillis, it.originCode, it.departureDateMillis, it.origin, it.destination)
            }
        }
        val italoStation = runCatching { italo.findStation(station.name) }.getOrNull()
        val italoBoard = italoStation?.let { runCatching { italo.board(it) }.getOrNull() }
        val italoEntries = if (italoStation != null && italoBoard != null) {
            rememberItaloBoard(italoStation, italoBoard)
            withItaloActuals(italoStation, if (arrival) italoBoard.arrivals else italoBoard.departures)
        } else emptyList()
        val italoNumbers = italoEntries.map { it.trainNumber }.toSet()
        val existing = withViaggiaTrenoStops(station, base.filter { it.trainNumber !in italoNumbers }) + italoEntries
        val arenawaysEntries = arenawaysBoard(station, arrival)
        return (existing.filterNot { old ->
            arenawaysEntries.any { entry ->
                old.trainNumber == entry.trainNumber && old.scheduledMillis != null && entry.scheduledMillis != null &&
                    kotlin.math.abs(old.scheduledMillis - entry.scheduledMillis) < 60_000L &&
                    (old.origin == null || entry.origin == null || comparableName(old.origin) == comparableName(entry.origin)) &&
                    (old.destination == null || entry.destination == null ||
                        comparableName(old.destination) == comparableName(entry.destination))
            }
        } + arenawaysEntries)
            .sortedBy { it.scheduledMillis ?: Long.MAX_VALUE }
    }

    private suspend fun arenawaysBoard(station: Station, arrival: Boolean): List<BoardEntry> = coroutineScope {
        val routes = arenawaysStationRoutes(station)
        if (routes.isEmpty()) return@coroutineScope emptyList()
        val gate = Semaphore(STOP_LOOKUP_PARALLEL)
        val numbers = routes.map { (from, to) ->
            async {
                try {
                    gate.withPermit { arenaways.routeTrainNumbers(from, to) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    logger.log(Level.WARNING, "Arenaways route $from to $to failed", e)
                    emptyList()
                } catch (e: IllegalStateException) {
                    logger.log(Level.WARNING, "Arenaways route $from to $to failed", e)
                    emptyList()
                }
            }
        }.awaitAll().flatten().distinct()
        numbers.map { number ->
            async {
                val status = try {
                    gate.withPermit { arenaways.trainStatus(number) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    logger.log(Level.WARNING, "Arenaways train $number failed", e)
                    null
                } catch (e: IllegalStateException) {
                    logger.log(Level.WARNING, "Arenaways train $number failed", e)
                    null
                }
                if (status == null) {
                    logger.warning("Arenaways train $number was listed on a route but has no live details")
                    return@async null
                }
                val stop = status.stops.firstOrNull { stopAt(it, station) } ?: return@async null
                val scheduled = (if (arrival) stop.arrivalScheduledMillis else stop.departureScheduledMillis)
                    ?: return@async null
                val actual = if (arrival) stop.arrivalActualMillis else stop.departureActualMillis
                BoardEntry(
                    trainNumber = status.number,
                    category = status.category,
                    operator = status.operator,
                    counterpart = if (arrival) status.origin else status.destination,
                    arrival = arrival,
                    originCode = ARENAWAYS_ORIGIN,
                    departureDateMillis = 0L,
                    scheduledMillis = scheduled,
                    delayMin = actual?.let { ((it - scheduled) / 60_000).toInt() } ?: status.delayMin,
                    platform = stop.platformScheduled,
                    platformExpected = stop.platformScheduled,
                    done = actual != null,
                    cancelled = stop.suppressed || status.cancelled,
                    stop = stop,
                    origin = status.origin,
                    destination = status.destination,
                )
            }
        }.awaitAll().filterNotNull()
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
                // Board rows name the far end of the trip: the origin for arrivals, the destination for departures.
                val boardOrigin = if (entry.arrival) entry.counterpart else null
                val boardDestination = if (entry.arrival) null else entry.counterpart
                val withEnds = entry.copy(
                    origin = status?.origin ?: knownOrigin ?: boardOrigin
                        ?: italoOrigin(entry.trainNumber, entry.route.map { it.station }),
                    destination = status?.destination ?: knownDestination ?: boardDestination,
                    stop = stop,
                    italoBoardStationCode = station.code.takeIf { status == null },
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


    private fun rememberItaloBoard(station: ItaloStation, board: ItaloBoard) {
        (board.arrivals + board.departures).forEach { entry ->
            italoBoardEntries[entry.trainNumber] = station to board
            // An arrivals board names the train's origin, so it is kept for the same train's departure views.
            if (entry.arrival && entry.counterpart != null) {
                italoEnds[entry.trainNumber] = entry.counterpart to italoEnds[entry.trainNumber]?.second
            }
        }
    }

    /**
     * An Italo train's origin is listed on the arrivals board of a station it reaches. Boards are asked in route order
     * and the first one that lists the train gives the origin. The result is kept for later views.
     */
    private suspend fun italoOrigin(number: String, stations: List<String>): String? {
        italoEnds[number]?.first?.let { return it }
        val lastMiss = italoOriginMisses[number]
        if (lastMiss != null && System.currentTimeMillis() - lastMiss < ORIGIN_RETRY_MS) return null
        for (name in stations.distinct().take(MAX_ORIGIN_BOARDS)) {
            val station = runCatching { italo.findStation(name) }.getOrNull() ?: continue
            val origin = runCatching { italo.board(station).arrivals }.getOrNull()
                ?.firstOrNull { it.trainNumber == number }?.counterpart ?: continue
            italoEnds[number] = origin to italoEnds[number]?.second
            return origin
        }
        italoOriginMisses[number] = System.currentTimeMillis()
        return null
    }

    /** Italo's per-train lookup can be empty for a train its station boards still list. */
    private fun italoBoardStatus(number: String): TrainStatus? {
        val (station, board) = italoBoardEntries[number.trim()] ?: return null
        return italoBoardTrain(number.trim(), station, board)
    }

    /** Fills the origin, adds it as the first stop when the route lacks it, and gives the stations their Italo codes. */
    private suspend fun completeItalo(status: TrainStatus): TrainStatus = coroutineScope {
        val origin = status.origin ?: if (status.boardForecast) null else italoOrigin(status.number, status.stops.map { it.station })
        val stops = status.stops.map { stop ->
            async {
                val code = stop.code ?: runCatching { italo.findStation(stop.station)?.code }
                    .getOrNull()?.let { ITALO_STATION_PREFIX + it }
                stop.copy(code = code)
            }
        }.awaitAll().toMutableList()
        if (origin != null && stops.firstOrNull()?.station != origin) {
            val code = runCatching { italo.findStation(origin)?.code }.getOrNull()
            stops.add(
                0,
                TrainStop(
                    station = origin,
                    code = code?.let { ITALO_STATION_PREFIX + it },
                    kind = "",
                    scheduledMillis = null,
                    actualMillis = null,
                    delayMin = null,
                    platformScheduled = null,
                    platformActual = null,
                    suppressed = false,
                ),
            )
        }
        val destination = status.destination
        if (status.boardForecast && destination != null && stops.lastOrNull()?.station != destination) {
            val code = runCatching { italo.findStation(destination)?.code }.getOrNull()
            stops.add(
                TrainStop(
                    station = destination,
                    code = code?.let { ITALO_STATION_PREFIX + it },
                    kind = "",
                    scheduledMillis = null,
                    actualMillis = null,
                    delayMin = null,
                    platformScheduled = null,
                    platformActual = null,
                    suppressed = false,
                ),
            )
        }
        status.copy(origin = origin, stops = stops)
    }

    /** Searches ViaggiaTreno first, then the operators' own sources. */
    suspend fun findTrain(number: String): List<TrainSearchResult> {
        val results = viaggiaTreno.searchTrain(number)
        if (results.isNotEmpty()) return results
        val italoStatus = italo.trainStatus(number)
        val status = italoStatus ?: arenaways.trainStatus(number) ?: return emptyList()
        return listOf(
            TrainSearchResult(
                number = status.number.ifEmpty { number.trim() },
                origin = status.origin.orEmpty(),
                date = "",
                originCode = if (italoStatus != null) ITALO_ORIGIN else ARENAWAYS_ORIGIN,
                departureDateMillis = 0L,
            ),
        )
    }

    /** Finds the name for a saved ViaggiaTreno origin absent from the offline catalogue. */
    suspend fun findTrainOrigin(ref: TrainRef): String? =
        if (ref.originCode == ARENAWAYS_ORIGIN) arenaways.trainStatus(ref.number)?.origin
        else viaggiaTreno.searchTrain(ref.number)
            .firstOrNull { it.number == ref.number && it.originCode == ref.originCode && it.origin.isNotBlank() }
            ?.origin

    /** Searches one explicitly selected Italo station when its train lookup has no result. */
    suspend fun findItaloTrainAtStation(number: String, station: Station): List<TrainSearchResult> {
        val italoStation = italo.findStation(station.name) ?: return emptyList()
        val status = italoBoardTrain(number.trim(), italoStation, italo.board(italoStation)) ?: return emptyList()
        return listOf(
            TrainSearchResult(
                number = status.number,
                origin = status.origin.orEmpty(),
                date = "",
                originCode = ITALO_STATION_PREFIX + italoStation.code,
                departureDateMillis = 0L,
            ),
        )
    }

    suspend fun trainStatus(ref: TrainRef): TrainStatus =
        if (ref.originCode == ARENAWAYS_ORIGIN) {
            arenaways.trainStatus(ref.number) ?: error("treno Arenaways non trovato")
        } else if (ref.originCode == ITALO_ORIGIN) {
            italo.trainStatus(ref.number) ?: italoBoardStatus(ref.number)?.let { completeItalo(it) }
                ?: error("treno Italo non trovato")
        } else if (ref.originCode.startsWith(ITALO_STATION_PREFIX)) {
            italo.trainStatus(ref.number) ?: run {
                val station = italo.stationByCode(ref.originCode.removePrefix(ITALO_STATION_PREFIX))
                    ?: error("stazione Italo non trovata")
                val status = italoBoardTrain(ref.number, station, italo.board(station))
                    ?: error("treno Italo non trovato nel tabellone della stazione")
                completeItalo(status)
            }
        } else {
            viaggiaTreno.trainStatus(ref.originCode, ref.number, ref.departureMillis)
        }

    /** Coordinates for each stop, in route order. An entry is null when the station has no known position. */
    suspend fun stopLocations(stops: List<TrainStop>, catalogue: List<LocatedStation> = emptyList()): List<GeoPoint?> = coroutineScope {
        stops.map { stop ->
            async {
                val local = when {
                    stop.code == null -> catalogueLocationForNameOnly(catalogue, stop.station)
                    else -> catalogue.asSequence()
                        .filter { it.station.code == stop.code }
                        .map { it.location }
                        .distinct()
                        .singleOrNull()
                        ?.takeIf { it.isInItaly() }
                }
                local ?: locate(stop.code, stop.station)
            }
        }.awaitAll()
    }

    /**
     * Track geometry for each leg between consecutive positions, in order. A null leg has no known track
     * and should be drawn straight.
     */
    suspend fun railLegs(points: List<GeoPoint>): List<List<GeoPoint>?> = coroutineScope {
        val gate = Semaphore(RAIL_PARALLEL_REQUESTS)
        points.zipWithNext().map { (from, to) ->
            async { gate.withPermit { railLeg(from, to) } }
        }.awaitAll()
    }

    private suspend fun railLeg(from: GeoPoint, to: GeoPoint): List<GeoPoint>? {
        val key = from to to
        railLegs[key]?.let { return it.takeIf { track -> track.isNotEmpty() } }
        val track = try {
            rail.path(from, to)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A network failure is not cached, so the next refresh tries again.
            return null
        }
        // The router can detour many kilometres around a nearby stop; such a track would draw the wrong stretch of line.
        val plausible = track?.takeIf { path ->
            path.zipWithNext().sumOf { (a, b) -> distanceKm(a, b) } <= MAX_RAIL_DETOUR * distanceKm(from, to) + MAX_RAIL_EXTRA_KM
        }
        railLegs[key] = plausible.orEmpty()
        return plausible
    }

    /** Position from the operator's API; when it has none, the railway station is looked up by name. */
    private suspend fun locate(code: String?, name: String): GeoPoint? {
        val key = code ?: "name:$name"
        locations[key]?.let { return it }
        val fromApi = code?.let {
            runCatching {
                if (it.startsWith(ITALO_STATION_PREFIX)) {
                    italo.stationLocation(it.removePrefix(ITALO_STATION_PREFIX))
                } else {
                    viaggiaTreno.stationLocation(it)
                }
            }.getOrNull()?.takeIf { point -> point.isInItaly() }
        }
        val point = fromApi ?: runCatching { stationSearch.stationLocation(name) }.getOrNull()?.takeIf { it.isInItaly() }
            ?: return null
        locations[key] = point
        return point
    }

    private companion object {
        val logger: Logger = Logger.getLogger(TreniRepository::class.java.name)
        /** Station positions do not change, so they are kept for the whole session. */
        val locations = ConcurrentHashMap<String, GeoPoint>()

        /** Track between two consecutive stations; an empty list records that no connection exists. */
        val railLegs = ConcurrentHashMap<Pair<GeoPoint, GeoPoint>, List<GeoPoint>>()

        /** Keeps the map from opening a burst of routing requests at once. */
        const val RAIL_PARALLEL_REQUESTS = 4

        /** A routed track longer than this multiple of the straight distance (plus the extra km) is a detour. */
        const val MAX_RAIL_DETOUR = 2.0
        const val MAX_RAIL_EXTRA_KM = 1.0

        /** Italo trains scheduled from 3 hours ago to 30 minutes ahead are looked up for their actual station times. */
        const val ACTUAL_LOOKAHEAD_MS = 30 * 60_000L
        const val ACTUAL_LOOKBACK_MS = 3 * 60 * 60_000L

        /** Stop lookups for one board run at a time, so a busy station does not flood ViaggiaTreno. */
        const val STOP_LOOKUP_PARALLEL = 4

        /** How many station boards are read to find an Italo train's origin. */
        const val MAX_ORIGIN_BOARDS = 6

        /** A train whose origin was not found on any board is looked up again after this long. */
        const val ORIGIN_RETRY_MS = 10 * 60_000L

        fun stopAt(stop: TrainStop, station: Station): Boolean =
            (stop.code != null && stop.code == station.code) || stop.station.equals(station.name, ignoreCase = true)
    }
}
