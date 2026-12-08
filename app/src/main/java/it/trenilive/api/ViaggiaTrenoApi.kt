package it.trenilive.api

import it.trenilive.domain.BoardEntry
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.NewsItem
import it.trenilive.domain.Station
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Client for the public ViaggiaTreno "resteasy" JSON API.
 * The CDN answers 403 without a browser-like User-Agent, so one is always sent.
 */
class ViaggiaTrenoApi(private val client: OkHttpClient = defaultClient()) {

    suspend fun searchStations(query: String): List<Station> =
        parseStations(get("autocompletaStazione", query.trim()))

    /** Departures when [arrival] is false, arrivals otherwise. */
    suspend fun board(stationCode: String, arrival: Boolean, at: Date = Date()): List<BoardEntry> =
        parseBoard(get(if (arrival) "arrivi" else "partenze", stationCode, boardDate(at)), arrival)

    suspend fun trainStatus(originCode: String, number: String, departureMillis: Long): TrainStatus {
        val text = get("andamentoTreno", originCode, number, departureMillis.toString())
        // ViaggiaTreno answers 204 with no body when the run is no longer available, e.g. a saved favourite from a past day.
        check(text.isNotBlank()) { "ViaggiaTreno: nessun dato per questa corsa (la data potrebbe essere passata)" }
        return parseTrainStatus(text)
    }

    suspend fun searchTrain(number: String): List<TrainSearchResult> {
        val runs = parseTrainAutocomplete(get("cercaNumeroTrenoTrenoAutocomplete", number.trim()))
        return runs.ifEmpty { parseTrainSearch(get("cercaNumeroTreno", number.trim())) }
    }

    /** General traffic notices from the "Notizie Infomobilità" section of the ViaggiaTreno site. */
    suspend fun news(): List<NewsItem> = parseNews(get("infomobilitaRSS", "false"))

    suspend fun stationLocation(code: String): GeoPoint? =
        parseStationLocation(get("dettaglioStazione", code, "1"))

    private suspend fun get(vararg segments: String): String = withContext(Dispatchers.IO) {
        val url = BASE_URL.toHttpUrl().newBuilder().apply { segments.forEach(::addPathSegment) }.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "ViaggiaTreno HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }
    }

    private companion object {
        const val BASE_URL = "http://www.viaggiatreno.it/infomobilita/resteasy/viaggiatreno/"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        /** The format the board endpoint expects, as used by the browser site. */
        fun boardDate(at: Date): String = SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0100 (Ora standard dell’Europa centrale)'",
            Locale.US,
        ).apply { timeZone = TimeZone.getTimeZone("Europe/Rome") }.format(at)

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
