package it.trenilive.api

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.TrainStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/**
 * Client for Italo's public "italoinviaggio" API. ViaggiaTreno does not index Italo trains,
 * so Italo trains and station boards come from here, as in the original project.
 */
class ItaloApi(private val client: OkHttpClient = defaultClient()) {

    @Volatile
    private var stationCache: List<ItaloStation>? = null

    suspend fun trainStatus(number: String): TrainStatus? =
        parseItaloTrain(get(url("RicercaTrenoService").addQueryParameter("TrainNumber", number.trim())))

    suspend fun board(station: ItaloStation): ItaloBoard = parseItaloBoard(
        get(
            url("RicercaStazioneService")
                .addQueryParameter("CodiceStazione", station.code)
                .addQueryParameter("NomeStazione", station.name),
        ),
    )

    /**
     * Finds the Italo station for a ViaggiaTreno station name. Names are compared without case,
     * accents or punctuation. Ambiguous or missing matches return null.
     */
    suspend fun findStation(viaggiaTrenoName: String): ItaloStation? {
        val key = normalize(viaggiaTrenoName).let { if (it.startsWith("reggioemilia")) "reggioemiliaav" else it }
        stations().filter { normalize(it.name) == key }.singleOrNull()?.let { return it }
        // Route names say "Torino Porta di Susa" where the station list says "Torino Porta Susa".
        val loose = normalize(viaggiaTrenoName.replace(Regex("\\bdi\\b", RegexOption.IGNORE_CASE), " "))
        return stations().filter { normalize(it.name.replace(Regex("\\bdi\\b", RegexOption.IGNORE_CASE), " ")) == loose }
            .singleOrNull()
    }

    /** Coordinates of an Italo station by its Italo code (without the `ITALO:` prefix). */
    suspend fun stationLocation(code: String): GeoPoint? = stations().firstOrNull { it.code == code }?.location
    suspend fun stationByCode(code: String): ItaloStation? = stations().firstOrNull { it.code == code }

    private suspend fun stations(): List<ItaloStation> {
        stationCache?.let { return it }
        val parsed = parseItaloStations(
            get(
                url("getStations")
                    .addQueryParameter("ntvAjaxControlAction", "getStations")
                    .addQueryParameter("includeWhiteLabel", "false")
                    .addQueryParameter("lang", "it"),
            ),
        )
        stationCache = parsed
        return parsed
    }

    private fun url(endpoint: String): HttpUrl.Builder =
        "$BASE_URL$endpoint".toHttpUrl().newBuilder()

    private suspend fun get(url: HttpUrl.Builder): String = get(url.build())

    private suspend fun get(url: HttpUrl): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Italo HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }
    }

    private companion object {
        const val BASE_URL = "https://italoinviaggio.italotreno.com/api/"

        fun normalize(name: String): String = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .filter { it.isLetterOrDigit() }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
