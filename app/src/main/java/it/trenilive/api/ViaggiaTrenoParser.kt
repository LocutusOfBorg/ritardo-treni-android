package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.NewsItem
import it.trenilive.domain.NewsLink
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
import java.time.LocalDate
import java.time.ZoneId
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

private const val NEWS_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

private val NEWS_ITEM_START = Regex("<li\\b")
private val NEWS_TITLE = Regex("headingNewsAccordion[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
private val NEWS_DATE = Regex("<h4>\\s*(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})\\s*</h4>")
private val NEWS_BODY = Regex("info-text[^\"]*\"[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
private val NEWS_LINK = Regex("<a\\s[^>]*?href=\"(https?://[^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
private val HTML_TAG = Regex("<[^>]+>")
private val HTML_ENTITY = Regex("&(#\\d+|amp|lt|gt|quot|nbsp);")

/**
 * Parses the `infomobilitaRSS/false` HTML fragment: one `<li>` per general traffic notice,
 * with its title, a `dd.MM.yyyy` date and the body text. Newest first.
 * Notices older than [NEWS_MAX_AGE_MS] are dropped, since the feed keeps old entries.
 */
fun parseNews(html: String, now: Long = System.currentTimeMillis()): List<NewsItem> {
    if (html.isBlank()) return emptyList()
    return html.split(NEWS_ITEM_START).drop(1)
        .mapNotNull { chunk ->
            val title = NEWS_TITLE.find(chunk)?.groupValues?.get(1)?.let(::plainText)?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val rawBody = NEWS_BODY.find(chunk)?.groupValues?.get(1).orEmpty()
            NewsItem(
                title = title,
                dateMillis = newsDateMillis(chunk),
                text = plainText(rawBody),
                links = newsLinks(rawBody),
            )
        }
        .filter { (it.dateMillis ?: 0L) >= now - NEWS_MAX_AGE_MS }
        .sortedByDescending { it.dateMillis ?: 0L }
}

/** The http(s) links inside a notice body, without duplicates. Labels fall back to the URL when the anchor is empty. */
private fun newsLinks(rawBody: String): List<NewsLink> = NEWS_LINK.findAll(rawBody)
    .map { match ->
        val url = match.groupValues[1].replace("&amp;", "&")
        NewsLink(label = plainText(match.groupValues[2]).ifEmpty { url }, url = url)
    }
    .distinctBy { it.url }
    .toList()

private fun newsDateMillis(chunk: String): Long? {
    val match = NEWS_DATE.find(chunk) ?: return null
    val (day, month, year) = match.groupValues.drop(1).map { it.toInt() }
    return runCatching {
        LocalDate.of(year, month, day).atStartOfDay(ROME_ZONE).toInstant().toEpochMilli()
    }.getOrNull()
}

private fun plainText(html: String): String = HTML_ENTITY.replace(HTML_TAG.replace(html, " ")) { match ->
    when (val code = match.groupValues[1]) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "nbsp" -> " "
        else -> code.drop(1).toInt().toChar().toString()
    }
}.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

private val ROME_ZONE = ZoneId.of("Europe/Rome")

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
            cancelled = isCancelled(o),
            partialCancellation = partialCancellation(o),
        )
    }

/**
 * A train is cancelled when `provvedimento` is 1, or its subtitle says so for the whole run.
 * A subtitle that names two stations ("Treno cancellato da A a B") is a partial cancellation and is not a whole-train cancel.
 */
private fun isCancelled(o: JsonObject): Boolean =
    o.int("provvedimento") == 1 ||
        (o.str("subTitle")?.contains("cancellat", ignoreCase = true) == true && partialCancellation(o) == null)

private val PARTIAL_CANCELLATION = Regex("cancellat\\w* da .+ a .+", RegexOption.IGNORE_CASE)

/** ViaggiaTreno's notice for a run cancelled between two stations, shown as written. */
private fun partialCancellation(o: JsonObject): String? =
    o.str("subTitle")?.trim()?.takeIf { PARTIAL_CANCELLATION.containsMatchIn(it) }

private val PARTIAL_STATIONS = Regex("cancellat\\w* da (.+?) a (.+?)(?:\\.|$)", RegexOption.IGNORE_CASE)

/** The station where a partially cancelled run stops running, e.g. VENTIMIGLIA for "da A a VENTIMIGLIA". */
fun partialCancellationEnd(notice: String): String? =
    PARTIAL_STATIONS.find(notice)?.groupValues?.get(2)?.trim()

/** Marks the stops after the "da" station up to and including the "a" station as suppressed. */
private fun markPartiallyCancelledStops(stops: List<TrainStop>, notice: String?): List<TrainStop> {
    val match = notice?.let { PARTIAL_STATIONS.find(it) } ?: return stops
    val from = match.groupValues[1].trim()
    val to = match.groupValues[2].trim()
    val fromIndex = stops.indexOfFirst { it.station.equals(from, ignoreCase = true) }
    val toIndex = stops.indexOfFirst { it.station.equals(to, ignoreCase = true) }
    if (fromIndex < 0 || toIndex <= fromIndex) return stops
    return stops.mapIndexed { i, stop ->
        if (i in (fromIndex + 1)..toIndex) stop.copy(suppressed = true) else stop
    }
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
        stops = markPartiallyCancelledStops(
            (regular + suppressed).sortedBy { it.first }.map { it.second },
            partialCancellation(o),
        ),
        cancelled = isCancelled(o),
        partialCancellation = partialCancellation(o),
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
