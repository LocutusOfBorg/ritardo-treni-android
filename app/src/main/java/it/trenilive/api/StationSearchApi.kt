package it.trenilive.api

import it.trenilive.domain.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Finds a railway station by name in OpenStreetMap (Nominatim), restricted to Italy. It is a fallback for stops
 * that ViaggiaTreno does not place, so the result is only accepted when OpenStreetMap tags it as a railway station.
 */
class StationSearchApi(private val client: OkHttpClient = defaultClient()) {

    /** The position of the railway station called [name], or null when none is found. */
    suspend fun stationLocation(name: String): GeoPoint? = withContext(Dispatchers.IO) {
        // Nominatim allows one request per second, so lookups are sent one at a time.
        requests.withPermit {
            val url = BASE_URL.toHttpUrl().newBuilder()
                .addQueryParameter("q", "stazione di $name")
                .addQueryParameter("format", "json")
                .addQueryParameter("countrycodes", "it")
                .addQueryParameter("limit", "5")
                .build()
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) parseStation(response.body?.string().orEmpty()) else null
            }
        }
    }

    companion object {
        const val BASE_URL = "https://nominatim.openstreetmap.org/search"

        /** The service requires the application to identify itself. */
        const val USER_AGENT = "RitardoTreni-Android"

        private val requests = Semaphore(1)

        private val json = Json { ignoreUnknownKeys = true }

        /** Position of the first result tagged as a railway station, or null when there is none. */
        fun parseStation(text: String): GeoPoint? {
            val results = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return null
            val station = results.map { it.jsonObject }.firstOrNull { place ->
                place["class"]?.jsonPrimitive?.contentOrNull == "railway" ||
                    place["type"]?.jsonPrimitive?.contentOrNull == "train_station"
            } ?: return null
            val lat = station["lat"]?.jsonPrimitive?.doubleOrNull ?: return null
            val lon = station["lon"]?.jsonPrimitive?.doubleOrNull ?: return null
            return GeoPoint(lat, lon)
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
}
