package it.trenilive.api

import it.trenilive.domain.GeoPoint
import it.trenilive.domain.distanceKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Track geometry between two stations from the OpenRailRouting API, which routes over the OpenStreetMap rail network.
 * It only shapes the map line, so callers fall back to a straight line when it returns null.
 */
class RailRoutingApi(private val client: OkHttpClient = defaultClient()) {

    /** The track from [from] to [to], or null when the service finds no connection. */
    suspend fun path(from: GeoPoint, to: GeoPoint): List<GeoPoint>? = withContext(Dispatchers.IO) {
        requestPath(from, to, PROFILE) ?: requestPath(from, to, FALLBACK_PROFILE)
    }

    private fun requestPath(from: GeoPoint, to: GeoPoint, profile: String): List<GeoPoint>? {
        val url = BASE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("point", "${from.lat},${from.lon}")
            .addQueryParameter("point", "${to.lat},${to.lon}")
            .addQueryParameter("profile", profile)
            .addQueryParameter("points_encoded", "false")
            .addQueryParameter("instructions", "false")
            .addQueryParameter("calc_points", "true")
            .build()
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            // The service answers 400 when no connection exists, with a message instead of paths.
            if (response.code == 400) return null
            check(response.isSuccessful) { "OpenRailRouting HTTP ${response.code}" }
            return parseRailPath(checkNotNull(response.body) { "OpenRailRouting: empty response" }.string())
                ?.takeIf { path ->
                    distanceKm(from, path.first()) <= MAX_SNAP_DISTANCE_KM &&
                        distanceKm(to, path.last()) <= MAX_SNAP_DISTANCE_KM
                }
        }
    }

    companion object {
        const val BASE_URL = "https://routing.openrailrouting.org/route"

        /** Prefer the existing profile, then include tracks it cannot route over. */
        const val PROFILE = "tgv_all"
        const val FALLBACK_PROFILE = "all_tracks"

        /** Reject routes snapped to a different, distant railway line. */
        private const val MAX_SNAP_DISTANCE_KM = 0.5

        /** The service requires the application to identify itself. */
        const val USER_AGENT = "RitardoTreni-Android"

        private val json = Json { ignoreUnknownKeys = true }

        /** Track coordinates of the first path, or null when the response has none. */
        fun parseRailPath(text: String): List<GeoPoint>? {
            val paths = json.parseToJsonElement(text).jsonObject["paths"]?.jsonArray ?: return null
            val coordinates = paths.firstOrNull()?.jsonObject?.get("points")?.jsonObject?.get("coordinates")?.jsonArray
                ?: return null
            return coordinates.mapNotNull { pair ->
                // GeoJSON order: [longitude, latitude].
                val values = pair.jsonArray.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                if (values.size < 2) null else GeoPoint(lat = values[1], lon = values[0])
            }.takeIf { it.size >= 2 }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
