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
    val stops = (departure + done + pending)
        .distinctBy { it.str("LocationCode") }
        .sortedBy { it.int("StationNumber") ?: 0 }
        .map { italoStop(it, day) }

    return TrainStatus(
        number = schedule.str("TrainNumber").orEmpty(),
        category = ITALO_OPERATOR,
        operator = ITALO_OPERATOR,
        origin = schedule.str("DepartureStationDescription"),
        destination = schedule.str("ArrivalStationDescription"),
        delayMin = (schedule["Distruption"] as? JsonObject)?.int("DelayAmount"),
        lastStation = done.lastOrNull()?.str("LocationDescription"),
        lastDetectionMillis = null,
        arrived = done.isNotEmpty() && pending.isEmpty(),
        stops = stops,
    )
}

private fun italoStop(o: JsonObject, day: Date): TrainStop {
    val scheduled = italoTimeMillis(o.str("EstimatedArrivalTime") ?: o.str("EstimatedDepartureTime"), day)
    val actual = italoTimeMillis(o.str("ActualArrivalTime") ?: o.str("ActualDepartureTime"), day)
    return TrainStop(
        station = o.str("LocationDescription").orEmpty(),
        code = o.str("LocationCode")?.let { ITALO_STATION_PREFIX + it },
        kind = "",
        scheduledMillis = scheduled,
        actualMillis = actual,
        delayMin = if (scheduled != null && actual != null) ((actual - scheduled) / 60_000).toInt() else null,
        platformScheduled = null,
        platformActual = o.str("ActualArrivalPlatform"),
        suppressed = false,
        arrivalScheduledMillis = italoTimeMillis(o.str("EstimatedArrivalTime"), day),
        arrivalActualMillis = italoTimeMillis(o.str("ActualArrivalTime"), day),
        departureScheduledMillis = italoTimeMillis(o.str("EstimatedDepartureTime"), day),
        departureActualMillis = italoTimeMillis(o.str("ActualDepartureTime"), day),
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

private fun italoBoardEntries(items: List<JsonElement>, arrival: Boolean, day: Date): List<BoardEntry> {
    val now = System.currentTimeMillis()
    return items.map { it.jsonObject }.map { o ->
        val scheduled = italoTimeMillis(o.str("OraPassaggio"), day)
        val delay = o.int("Ritardo")
        BoardEntry(
            trainNumber = o.str("Numero").orEmpty(),
            category = ITALO_OPERATOR,
            operator = ITALO_OPERATOR,
            counterpart = o.str("DescrizioneLocalita"),
            arrival = arrival,
            originCode = ITALO_ORIGIN,
            departureDateMillis = null,
            scheduledMillis = scheduled,
            delayMin = delay,
            platform = o.str("Binario"),
            done = scheduled != null && scheduled + (delay ?: 0) * 60_000L < now,
        )
    }
}
