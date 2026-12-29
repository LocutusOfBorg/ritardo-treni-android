package it.trenilive.api

import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import it.trenilive.domain.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

class ArenawaysApi(private val client: OkHttpClient = defaultClient()) {
    suspend fun trainStatus(number: String): TrainStatus? = withContext(Dispatchers.IO) {
        require(number.isNotBlank() && number.all { it in '0'..'9' }) { "Invalid Arenaways train number" }
        val url = "https://arenaways.it/en/train/".toHttpUrl().newBuilder()
            .addPathSegment(number).build()
        parseArenawaysPage(get(url), number)
    }

    suspend fun routeTrainNumbers(from: String, to: String): List<String> = withContext(Dispatchers.IO) {
        val url = "https://arenaways.it/en/train/route/".toHttpUrl().newBuilder()
            .addPathSegment(from).addPathSegment(to).build()
        parseArenawaysRoute(get(url))
    }

    private fun get(url: okhttp3.HttpUrl): String =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "Arenaways HTTP ${response.code}" }
            checkNotNull(response.body) { "Arenaways: empty response" }.string()
        }

    private companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}

private val arenawaysJson = Json { ignoreUnknownKeys = true }
private const val flightPrefix = "self.__next_f.push([1,"

internal fun arenawaysStationRoutes(station: Station): List<Pair<String, String>> {
    val names = mapOf(
        "S00610" to "cuneo", "S00704" to "busca", "S00702" to "costigliole saluzzo",
        "S00701" to "verzuolo", "S00700" to "manta", "S00547" to "saluzzo",
        "S00604" to "savigliano",
    )
    val name = names[station.code] ?: return emptyList()
    return listOf(
        "cuneo" to "savigliano", "savigliano" to "cuneo",
        name to "cuneo", name to "savigliano", "cuneo" to name, "savigliano" to name,
    ).filter { it.first != it.second }.distinct()
}

private fun flightChunks(html: String): Sequence<String> = sequence {
    for (script in Jsoup.parse(html).select("script")) {
        val source = script.data()
        var index = 0
        while (true) {
            val start = source.indexOf(flightPrefix, index).takeIf { it >= 0 } ?: break
            val quote = start + flightPrefix.length
            check(source.getOrNull(quote) == '"') { "Arenaways: invalid page data" }
            var end = quote + 1
            var escaped = false
            while (end < source.length) {
                val char = source[end]
                if (!escaped && char == '"') break
                escaped = !escaped && char == '\\'
                end++
            }
            check(end < source.length) { "Arenaways: incomplete page data" }
            index = end + 1
            val chunk = (arenawaysJson.parseToJsonElement(source.substring(quote, index)) as? JsonPrimitive)
                ?.contentOrNull ?: continue
            yield(chunk)
        }
    }
}

internal fun parseArenawaysPage(html: String, number: String): TrainStatus? {
    for (chunk in flightChunks(html)) {
        val colon = chunk.indexOf(':')
        if (colon < 0 || !chunk.contains("\"trainData\"")) continue
        val root = arenawaysJson.parseToJsonElement(chunk.substring(colon + 1))
        val props = findTrainProps(root, number) ?: continue
        check(props.boolean("unavailable") != true) { "Arenaways: live data unavailable" }
        val data = props["trainData"]
        if (data == JsonNull) return null
        return parseArenawaysTrain(checkNotNull(data as? JsonObject) { "Arenaways: invalid train data" }, number)
    }
    error("Arenaways: train data missing from page")
}

internal fun parseArenawaysRoute(html: String): List<String> {
    for (chunk in flightChunks(html)) {
        val colon = chunk.indexOf(':')
        if (colon < 0) continue
        if (chunk.contains("\"title\":\"No trains on this route\"")) return emptyList()
        if (chunk.contains("\"title\":\"Live data unavailable\"")) error("Arenaways: live data unavailable")
        if (!chunk.contains("\"children\":\"Trains today\"")) continue
        val root = arenawaysJson.parseToJsonElement(chunk.substring(colon + 1))
        val numbers = routeNumbers(root).distinct()
        check(numbers.isNotEmpty()) { "Arenaways: train links missing from route results" }
        return numbers
    }
    error("Arenaways: route data missing from page")
}

private fun routeNumbers(element: JsonElement): List<String> = when (element) {
    is JsonObject -> {
        val match = element.text("href")?.let { Regex("^/treno/([0-9]+)$").matchEntire(it) }
        listOfNotNull(match?.groupValues?.get(1)) + element.values.flatMap(::routeNumbers)
    }
    is JsonArray -> element.flatMap(::routeNumbers)
    else -> emptyList()
}

private fun findTrainProps(element: JsonElement, number: String): JsonObject? = when (element) {
    is JsonObject -> {
        if (element.text("trainNumber") == number && "trainData" in element) element
        else element.values.firstNotNullOfOrNull { findTrainProps(it, number) }
    }
    is JsonArray -> element.firstNotNullOfOrNull { findTrainProps(it, number) }
    else -> null
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.integer(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.time(): Long? = text("Time")?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }

private fun parseArenawaysTrain(data: JsonObject, number: String): TrainStatus {
    val header = checkNotNull(data.obj("TrainHeader")) { "Arenaways: missing train header" }
    val path = checkNotNull(data["Path"] as? JsonArray) { "Arenaways: missing train route" }
    check(path.isNotEmpty()) { "Arenaways: empty train route" }
    val stops = path.map { element ->
        val item = checkNotNull(element as? JsonObject) { "Arenaways: invalid stop" }
        val arrival = item.obj("Arrival")
        val departure = item.obj("Departure")
        val arrivalTime = arrival?.time()
        val departureTime = departure?.time()
        val arrivalActual = arrivalTime?.takeIf { item.boolean("Arrived") == true }
            ?.plus((arrival?.integer("Delay") ?: 0) * 60_000L)
        val departureActual = departureTime?.takeIf { item.boolean("Departed") == true }
            ?.plus((departure?.integer("Delay") ?: 0) * 60_000L)
        val event = arrival ?: departure
        TrainStop(
            station = checkNotNull(item.text("PlaceName")) { "Arenaways: missing station name" },
            code = null,
            kind = "",
            scheduledMillis = arrivalTime ?: departureTime,
            actualMillis = arrivalActual ?: departureActual,
            delayMin = if (arrivalActual != null) arrival?.integer("Delay") ?: 0
                else if (departureActual != null) departure?.integer("Delay") ?: 0 else null,
            platformScheduled = event?.text("Platform"),
            platformActual = null,
            suppressed = listOfNotNull(arrival, departure).any { it.boolean("Cancelled") == true },
            arrivalScheduledMillis = arrivalTime,
            arrivalActualMillis = arrivalActual,
            departureScheduledMillis = departureTime,
            departureActualMillis = departureActual,
        )
    }
    val last = header.obj("LastCheck")
    val finalStop = path.last() as JsonObject
    return TrainStatus(
        number = number,
        category = header.text("BrandCategory") ?: "REG",
        operator = "Arenaways",
        origin = stops.first().station,
        destination = stops.last().station,
        delayMin = last?.let { it.integer("Delay") ?: 0 },
        lastStation = last?.text("PlaceName"),
        lastDetectionMillis = last?.time(),
        arrived = finalStop.boolean("Arrived") == true,
        notDeparted = (path.first() as JsonObject).boolean("Departed") != true,
        stops = stops,
    )
}
