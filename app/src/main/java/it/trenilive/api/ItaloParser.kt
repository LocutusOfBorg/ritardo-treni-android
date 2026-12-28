package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonElement
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

const val ITALO_OPERATOR = "Italo"

/** A station as listed by Italo's own API. */
data class ItaloStation(val name: String, val code: String, val location: GeoPoint? = null)

/** Italo sends station names in title case, ViaggiaTreno in uppercase; uppercase keeps both sources the same. */
private fun italoStationName(name: String?): String? = name?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

/** Station boards from Italo, split into the two tabs. */
data class ItaloBoard(val arrivals: List<BoardEntry>, val departures: List<BoardEntry>)

private val json = Json { ignoreUnknownKeys = true }
private val ROME = TimeZone.getTimeZone("Europe/Rome")

/** Converts Italo's "HH:mm" to epoch millis on the Rome-local day of [day]. Italo sends no date. */
fun italoTimeMillis(hhmm: String?, day: Date = Date()): Long? {
    val parts = hhmm?.split(':') ?: return null
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return Calendar.getInstance(ROME).apply {
        time = day
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** Keeps only stations served by Italo trains (not Italo bus or maintenance stops). */
fun parseItaloStations(text: String): List<ItaloStation> =
    json.parseToJsonElement(text).jsonObject.array("stations")
        .map { it.jsonObject }
        .filter { it.bool("isItaloStation") == true && it.bool("isItabusStation") != true && it.bool("isMAC") != true }
        .mapNotNull { s ->
            val code = s.str("stationCode") ?: return@mapNotNull null
            val name = s.str("name") ?: return@mapNotNull null
            val location = s.str("latitude")?.toDoubleOrNull()?.let { lat ->
                s.str("longitude")?.toDoubleOrNull()?.let { lon -> GeoPoint(lat, lon) }
            }
            ItaloStation(name, code, location)
        }

/** Parses `RicercaTrenoService`. Returns null when Italo does not know the train. */
fun parseItaloTrain(text: String, day: Date = Date()): TrainStatus? {
    val root = json.parseToJsonElement(text).jsonObject
    if (root.bool("IsEmpty") == true) return null
    val schedule = root["TrainSchedule"] as? JsonObject ?: return null

    val done = schedule.array("StazioniFerme").map { it.jsonObject }
    val pending = schedule.array("StazioniNonFerme").map { it.jsonObject }
    val departure = (schedule["StazionePartenza"] as? JsonObject)?.let { listOf(it) }.orEmpty()
    val originCode = departure.firstOrNull()?.str("LocationCode")
    val reachedCodes = done.mapNotNull { it.str("LocationCode") }.toSet()
    val stops = (departure + done + pending)
        .distinctBy { it.str("LocationCode") }
        .sortedBy { it.int("StationNumber") ?: 0 }
        .map { o ->
            val code = o.str("LocationCode")
            italoStop(o, day, origin = code == originCode, reached = code in reachedCodes, left = done.isNotEmpty())
        }

    // Italo has no detection timestamp: the last reached stop's time stands in for it. A train still en route was last seen leaving that stop, so its departure time is used; at the final stop the arrival is used.
    val lastReachedCode = done.lastOrNull()?.str("LocationCode")?.let { ITALO_STATION_PREFIX + it }
    val lastReachedStop = stops.lastOrNull { it.code == lastReachedCode }
    val arrivedAtEnd = done.isNotEmpty() && pending.isEmpty()
    return TrainStatus(
        number = schedule.str("TrainNumber").orEmpty(),
        category = ITALO_OPERATOR,
        operator = ITALO_OPERATOR,
        origin = italoStationName(schedule.str("DepartureStationDescription")),
        destination = italoStationName(schedule.str("ArrivalStationDescription")),
        delayMin = (schedule["Distruption"] as? JsonObject)?.int("DelayAmount"),
        lastStation = italoStationName(done.lastOrNull()?.str("LocationDescription")),
        lastDetectionMillis = if (arrivedAtEnd) {
            lastReachedStop?.arrivalActualMillis
        } else {
            lastReachedStop?.departureActualMillis ?: lastReachedStop?.arrivalActualMillis
        },
        arrived = arrivedAtEnd,
        stops = stops,
        // Italo has no `nonPartito`. Its origin departure field is a forecast until the train leaves, so a train with no reached stop counts as not departed.
        notDeparted = done.isEmpty(),
    )
}

/**
 * Italo fills the actual fields of stops not reached yet with predictions, and the origin's arrival and the
 * terminus' departure with a placeholder "01:00". Only reached stops therefore keep their actual times, and
 * the origin keeps only its departure, so passed stops and delays are not invented.
 */
private fun italoStop(o: JsonObject, day: Date, origin: Boolean, reached: Boolean, left: Boolean): TrainStop {
    val arrivalScheduled = if (origin) null else italoTimeMillis(o.str("EstimatedArrivalTime"), day)
    val arrivalActual = if (reached && !origin) italoTimeMillis(o.str("ActualArrivalTime"), day) else null
    val departureScheduled = if (origin || reached) italoTimeMillis(o.str("EstimatedDepartureTime"), day) else null
    // The origin's departure field holds a forecast until the train has left, so it is only trusted after a stop is reached.
    val departureActual = if (reached || (origin && left)) italoTimeMillis(o.str("ActualDepartureTime"), day) else null
    val scheduled = arrivalScheduled ?: departureScheduled
    val actual = arrivalActual ?: departureActual
    return TrainStop(
        station = italoStationName(o.str("LocationDescription")).orEmpty(),
        code = o.str("LocationCode")?.let { ITALO_STATION_PREFIX + it },
        kind = "",
        scheduledMillis = scheduled,
        actualMillis = actual,
        delayMin = if (scheduled != null && actual != null) ((actual - scheduled) / 60_000).toInt() else null,
        platformScheduled = null,
        platformActual = o.str("ActualArrivalPlatform"),
        suppressed = false,
        arrivalScheduledMillis = arrivalScheduled,
        arrivalActualMillis = arrivalActual,
        departureScheduledMillis = departureScheduled,
        departureActualMillis = departureActual,
    )
}

/** Parses `RicercaStazioneService` into arrivals and departures. */
fun parseItaloBoard(text: String, day: Date = Date()): ItaloBoard {
    val root = json.parseToJsonElement(text).jsonObject
    if (root.bool("IsEmpty") == true) return ItaloBoard(emptyList(), emptyList())
    return ItaloBoard(
        arrivals = italoBoardEntries(root.array("ListaTreniArrivo"), arrival = true, day = day),
        departures = italoBoardEntries(root.array("ListaTreniPartenza"), arrival = false, day = day),
    )
}

/** Builds a forecast from both sides of one station board without inventing actual times or a live position. */
fun italoBoardTrain(number: String, station: ItaloStation, board: ItaloBoard): TrainStatus? {
    val arrival = board.arrivals.firstOrNull { it.trainNumber == number }
    val departure = board.departures.firstOrNull { it.trainNumber == number }
    val entry = departure ?: arrival ?: return null
    val stationStop = TrainStop(
        station = station.name.uppercase(),
        code = ITALO_STATION_PREFIX + station.code,
        kind = "",
        scheduledMillis = arrival?.scheduledMillis ?: departure?.scheduledMillis,
        actualMillis = null,
        delayMin = null,
        platformScheduled = entry.platform,
        platformActual = null,
        suppressed = false,
        arrivalScheduledMillis = arrival?.scheduledMillis,
        departureScheduledMillis = departure?.scheduledMillis,
    )
    val stops = (arrival?.route.orEmpty() + stationStop + departure?.route.orEmpty())
        .distinctBy { it.station }
    return TrainStatus(
        number = number,
        category = ITALO_OPERATOR,
        operator = ITALO_OPERATOR,
        origin = arrival?.counterpart,
        destination = departure?.counterpart,
        delayMin = entry.delayMin,
        lastStation = null,
        lastDetectionMillis = null,
        arrived = false,
        stops = stops,
        scheduledMillis = entry.scheduledMillis,
        platform = entry.platform?.takeIf { it.isNotBlank() && it != "N/A" },
        boardForecast = true,
        boardRouteUnavailable = arrival?.route.isNullOrEmpty() && departure?.route.isNullOrEmpty(),
    )
}

private fun italoBoardEntries(items: List<JsonElement>, arrival: Boolean, day: Date): List<BoardEntry> {
    val now = System.currentTimeMillis()
    return items.map { it.jsonObject }.map { o ->
        val scheduled = italoTimeMillis(o.str("OraPassaggio"), day)
        val delay = o.int("Ritardo")
        BoardEntry(
            trainNumber = o.str("Numero").orEmpty(),
            category = ITALO_OPERATOR,
            operator = ITALO_OPERATOR,
            counterpart = italoStationName(o.str("DescrizioneLocalita")),
            arrival = arrival,
            originCode = ITALO_ORIGIN,
            departureDateMillis = null,
            scheduledMillis = scheduled,
            delayMin = delay,
            platform = o.str("Binario"),
            platformExpected = o.str("Binario"),
            done = scheduled != null && scheduled + (delay ?: 0) * 60_000L < now,
            route = italoRoute(o.str("InfoRoute"), day),
        )
    }
}

private val routeStopPattern = Regex("""^(.+?)\s*\((\d{1,2})[.:](\d{2})\)$""")

/**
 * Parses Italo's `InfoRoute`, e.g. "Torino Porta di Susa (13.28) - Milano Centrale (14.30)". A station listed twice
 * (arrival and departure) is kept once, with its first time.
 */
fun italoRoute(text: String?, day: Date): List<TrainStop> {
    if (text.isNullOrBlank()) return emptyList()
    val stops = mutableListOf<TrainStop>()
    text.split(" - ").forEach { part ->
        val match = routeStopPattern.find(part.trim()) ?: return@forEach
        val station = italoStationName(match.groupValues[1]) ?: return@forEach
        if (stops.lastOrNull()?.station == station) return@forEach
        val scheduled = italoTimeMillis("${match.groupValues[2]}:${match.groupValues[3]}", day)
        stops += TrainStop(
            station = station,
            code = null,
            kind = "",
            scheduledMillis = scheduled,
            actualMillis = null,
            delayMin = null,
            platformScheduled = null,
            platformActual = null,
            suppressed = false,
            arrivalScheduledMillis = scheduled,
        )
    }
    return stops
}

/**
 * Replaces the board's forecast delay with the train's actual time at this station, once the train feed has it.
 * Before the train arrives the board forecast stays. An arrival board uses the arrival; a departure board uses the
 * departure and falls back to the arrival while the train is still at the station.
 */
fun italoBoardWithActual(entry: BoardEntry, stop: TrainStop?): BoardEntry {
    val scheduled = entry.scheduledMillis ?: return entry
    val actual = if (entry.arrival) {
        stop?.arrivalActualMillis
    } else {
        stop?.departureActualMillis ?: stop?.arrivalActualMillis
    } ?: return entry
    return entry.copy(delayMin = ((actual - scheduled) / 60_000).toInt(), done = true)
}
