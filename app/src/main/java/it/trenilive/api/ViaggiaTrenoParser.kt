package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.Station
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

private val json = Json { ignoreUnknownKeys = true }

/**
 * Maps ViaggiaTreno's `codiceCliente` to an operator name.
 * The mapping is inferred from sample boards: 63 appears only on Lombard regional
 * services (Trenord), 1/2/4/18 on Trenitalia services. Unknown codes are "Altro".
 * Italo has not been seen in the sampled boards, so no code is mapped to it yet.
 */
fun operatorFor(codiceCliente: Int?): String = when (codiceCliente) {
    63 -> "Trenord"
    1, 2, 4, 18 -> "Trenitalia"
    else -> "Altro"
}

/** Parses the `autocompletaStazione` response: one `NAME|CODE` per line. */
fun parseStations(text: String): List<Station> = text.lineSequence()
    .map { it.trim() }
    .filter { it.contains('|') }
    .map { line ->
        val (name, code) = line.split('|', limit = 2)
        Station(name.trim(), code.trim())
    }
    .toList()

/**
 * Parses the `cercaNumeroTrenoTrenoAutocomplete` response, e.g.
 * `25526 - MILANO CENTRALE - 03/12/26|25526-S01700-1796252400000`.
 */
fun parseTrainSearch(text: String): List<TrainSearchResult> = text.lineSequence()
    .map { it.trim() }
    .filter { it.contains('|') }
    .mapNotNull { line ->
        val (head, tail) = line.split('|', limit = 2)
        val tailParts = tail.split('-')
        if (tailParts.size < 3) return@mapNotNull null
        val millis = tailParts.last().toLongOrNull() ?: return@mapNotNull null
        val headParts = head.split(" - ")
        TrainSearchResult(
            number = tailParts.first().trim(),
            origin = headParts.getOrNull(1)?.trim().orEmpty(),
            date = headParts.getOrNull(2)?.trim().orEmpty(),
            originCode = tailParts.subList(1, tailParts.size - 1).joinToString("-").trim(),
            departureDateMillis = millis,
        )
    }
    .toList()

/** Parses the `partenze/{station}/{date}` or `arrivi/{station}/{date}` JSON array. */
fun parseBoard(text: String, arrival: Boolean = false): List<BoardEntry> = json.parseToJsonElement(text).jsonArray
    .map { it.jsonObject }
    .map { o ->
        val operator = operatorFor(o.int("codiceCliente"))
        BoardEntry(
            trainNumber = o.str("numeroTreno").orEmpty(),
            category = o.str("categoriaDescrizione")?.trim()?.takeIf { it.isNotEmpty() }
                ?: o.str("categoria")?.trim().orEmpty(),
            operator = operator,
            counterpart = if (arrival) o.str("origine") else o.str("destinazione"),
            arrival = arrival,
            originCode = o.str("codOrigine"),
            departureDateMillis = o.long("dataPartenzaTreno"),
            scheduledMillis = o.long(if (arrival) "orarioArrivo" else "orarioPartenza"),
            delayMin = o.int("ritardo"),
            platform = if (arrival) {
                o.str("binarioEffettivoArrivoDescrizione") ?: o.str("binarioProgrammatoArrivoDescrizione")
            } else {
                o.str("binarioEffettivoPartenzaDescrizione") ?: o.str("binarioProgrammatoPartenzaDescrizione")
            },
            done = if (arrival) o.bool("arrivato") == true else o.bool("nonPartito") == false,
        )
    }

/** Parses the `andamentoTreno/{origin}/{number}/{millis}` JSON object. */
fun parseTrainStatus(text: String): TrainStatus {
    val o = json.parseToJsonElement(text).jsonObject
    val regular = o.array("fermate").map { parseStop(it, suppressed = false) }
    val suppressed = o.array("fermateSoppresse").map { parseStop(it, suppressed = true) }
    return TrainStatus(
        number = o.str("numeroTreno").orEmpty(),
        category = o.str("categoriaDescrizione")?.trim()?.takeIf { it.isNotEmpty() }
            ?: o.str("categoria")?.trim().orEmpty(),
        operator = operatorFor(o.int("codiceCliente")),
        origin = o.str("origine"),
        destination = o.str("destinazione"),
        delayMin = o.int("ritardo"),
        lastStation = o.str("stazioneUltimoRilevamento"),
        lastDetectionMillis = o.long("oraUltimoRilevamento"),
        arrived = o.bool("arrivato") ?: false,
        stops = (regular + suppressed).sortedBy { it.first }.map { it.second },
    )
}

/** Returns the route position (`progressivo`) and the stop, so regular and suppressed stops interleave in route order. */
private fun parseStop(element: JsonElement, suppressed: Boolean): Pair<Int, TrainStop> {
    val o = element.jsonObject
    val stop = TrainStop(
        station = o.str("stazione").orEmpty(),
        code = o.str("id"),
        kind = o.str("tipoFermata").orEmpty(),
        scheduledMillis = o.long("programmata"),
        actualMillis = o.long("effettiva") ?: o.long("partenzaReale") ?: o.long("arrivoReale"),
        delayMin = o.int("ritardo"),
        platformScheduled = o.str("binarioProgrammatoPartenzaDescrizione")
            ?: o.str("binarioProgrammatoArrivoDescrizione"),
        platformActual = o.str("binarioEffettivoPartenzaDescrizione")
            ?: o.str("binarioEffettivoArrivoDescrizione"),
        suppressed = suppressed,
        arrivalScheduledMillis = o.long("orarioArrivo"),
        arrivalActualMillis = o.long("arrivoReale"),
        departureScheduledMillis = o.long("orarioPartenza"),
        departureActualMillis = o.long("partenzaReale"),
    )
    return (o.int("progressivo") ?: 0) to stop
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** Parses `dettaglioStazione`, which holds the station's `lat` and `lon` as numbers. */
fun parseStationLocation(text: String): GeoPoint? {
    val o = json.parseToJsonElement(text).jsonObject
    val lat = (o["lat"] as? JsonPrimitive)?.doubleOrNull ?: return null
    val lon = (o["lon"] as? JsonPrimitive)?.doubleOrNull ?: return null
    return GeoPoint(lat, lon)
}
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
