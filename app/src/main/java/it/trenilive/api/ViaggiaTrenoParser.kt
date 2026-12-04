package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.NewsItem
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
 * Parses the `cercaNumeroTrenoTrenoAutocomplete/{number}` response: one run per line, in the form
 * `2014 - MILANO CENTRALE - 04/12/26|2014-S01700-1796338800000`. Unlike `cercaNumeroTreno`, it lists every run.
 */
fun parseTrainAutocomplete(text: String): List<TrainSearchResult> = text.lineSequence()
    .map { it.trim() }
    .filter { it.contains('|') }
    .mapNotNull { line ->
        val (label, value) = line.split('|', limit = 2)
        val labelParts = label.split(" - ")
        val valueParts = value.trim().split('-')
        if (labelParts.size < 3 || valueParts.size < 3) return@mapNotNull null
        TrainSearchResult(
            number = valueParts[0].trim(),
            origin = labelParts[1].trim(),
            date = labelParts[2].trim(),
            originCode = valueParts[1].trim(),
            departureDateMillis = valueParts.last().trim().toLongOrNull() ?: return@mapNotNull null,
        )
    }
    .toList()

/**
 * Parses the `cercaNumeroTreno/{number}` JSON: one run object, or an array of them.
 * An empty body means ViaggiaTreno knows no run for the number.
 */
fun parseTrainSearch(text: String): List<TrainSearchResult> {
    if (text.isBlank()) return emptyList()
    val runs = when (val element = json.parseToJsonElement(text)) {
        is JsonArray -> element.map { it.jsonObject }
        is JsonObject -> listOf(element)
        else -> emptyList()
    }
    return runs.mapNotNull { run ->
        val number = run.str("numeroTreno")?.trim() ?: return@mapNotNull null
        val originCode = run.str("codLocOrig")?.trim() ?: return@mapNotNull null
        val millis = run.str("millisDataPartenza")?.toLongOrNull() ?: return@mapNotNull null
        TrainSearchResult(
            number = number,
            origin = run.str("descLocOrig")?.trim().orEmpty(),
            date = formatIsoDate(run.str("dataPartenza")),
            originCode = originCode,
            departureDateMillis = millis,
        )
    }
}

/** Turns `2026-12-04` into `04/12/26`, the format shown for train runs. */
private fun formatIsoDate(iso: String?): String {
    val parts = iso?.split('-') ?: return ""
    if (parts.size != 3) return ""
    return "${parts[2]}/${parts[1]}/${parts[0].takeLast(2)}"
}

/** Parses the `news/0/{language}` JSON array of network notices, newest first. */
fun parseNews(text: String): List<NewsItem> {
    if (text.isBlank()) return emptyList()
    return json.parseToJsonElement(text).jsonArray
        .mapNotNull { element ->
            val item = element.jsonObject
            val title = item.str("titolo")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            NewsItem(title = title, dateMillis = item.long("data"), text = item.str("testo")?.trim().orEmpty())
        }
        .sortedByDescending { it.dateMillis ?: 0L }
}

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
            origin = o.str("origine"),
            destination = o.str("destinazione"),
            originCode = o.str("codOrigine"),
            departureDateMillis = o.long("dataPartenzaTreno"),
            scheduledMillis = o.long(if (arrival) "orarioArrivo" else "orarioPartenza"),
            delayMin = o.int("ritardo"),
            platform = if (arrival) {
                o.str("binarioEffettivoArrivoDescrizione") ?: o.str("binarioProgrammatoArrivoDescrizione")
            } else {
                o.str("binarioEffettivoPartenzaDescrizione") ?: o.str("binarioProgrammatoPartenzaDescrizione")
            },
            platformExpected = if (arrival) o.str("binarioProgrammatoArrivoDescrizione") else o.str("binarioProgrammatoPartenzaDescrizione"),
            platformActual = if (arrival) o.str("binarioEffettivoArrivoDescrizione") else o.str("binarioEffettivoPartenzaDescrizione"),
            done = if (arrival) o.bool("arrivato") == true else o.bool("nonPartito") == false,
            cancelled = o.int("provvedimento") == 1,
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
        notDeparted = o.bool("nonPartito") == true,
        fullName = o.str("compNumeroTreno")?.trim()?.takeIf { it.isNotEmpty() },
        stops = (regular + suppressed).sortedBy { it.first }.map { it.second },
        cancelled = o.str("subTitle")?.contains("cancellat", ignoreCase = true) == true,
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
        arrivalScheduledMillis = o.long("orarioArrivo") ?: o.long("arrivo_teorico"),
        arrivalActualMillis = o.long("arrivoReale"),
        departureScheduledMillis = o.long("orarioPartenza") ?: o.long("partenza_teorica"),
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
