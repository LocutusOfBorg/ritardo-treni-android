package it.trenilive

import it.trenilive.api.RailRoutingApi
import it.trenilive.domain.GeoPoint
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RailRoutingApiTest {

    private val from = GeoPoint(44.520599, 7.481594)
    private val to = GeoPoint(44.570196, 7.482075)
    private val path = """{"paths":[{"points":{"coordinates":[[7.481594,44.520599],[7.482075,44.570196]]}}]}"""

    private fun client(handler: (String) -> Pair<Int, String>) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val (code, body) = handler(request.url.queryParameter("profile").orEmpty())
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("test").body(body.toResponseBody()).build()
    }.build()

    @Test
    fun usesExistingProfileWhenItFindsTrack() = runBlocking {
        val calls = mutableListOf<String>()
        val api = RailRoutingApi(client { profile -> calls.add(profile); 200 to path })
        assertEquals(listOf(from, to), api.path(from, to))
        assertEquals(listOf("tgv_all"), calls)
    }

    @Test
    fun fallsBackToAnyTrackWhenDefaultCannotFindRoute() = runBlocking {
        val calls = mutableListOf<String>()
        val api = RailRoutingApi(client { profile ->
            calls.add(profile)
            if (profile == "tgv_all") 400 to """{"message":"Cannot find point"}""" else 200 to path
        })
        assertEquals(listOf(from, to), api.path(from, to))
        assertEquals(listOf("tgv_all", "all_tracks"), calls)
    }

    @Test
    fun bothProfilesWithoutRouteReturnNull() = runBlocking {
        val api = RailRoutingApi(client { 400 to """{"message":"No route"}""" })
        assertNull(api.path(from, to))
    }

    @Test
    fun serverFailureIsNotTreatedAsMissingTrack() {
        val calls = mutableListOf<String>()
        val api = RailRoutingApi(client { profile -> calls.add(profile); 503 to """{"message":"unavailable"}""" })
        assertThrows(IllegalStateException::class.java) { runBlocking { api.path(from, to) } }
        assertEquals(listOf("tgv_all"), calls)
    }

    @Test
    fun railPathReadsGeoJsonLongitudeLatitudeOrder() {
        val text = """{"paths":[{"distance":10.0,"points":{"type":"LineString","coordinates":[[7.678,45.0625],[7.7,45.07],[7.71,45.08]]}}]}"""
        assertEquals(
            listOf(GeoPoint(45.0625, 7.678), GeoPoint(45.07, 7.7), GeoPoint(45.08, 7.71)),
            RailRoutingApi.parseRailPath(text),
        )
    }

    @Test
    fun errorResponseHasNoPath() {
        assertNull(RailRoutingApi.parseRailPath("""{"message":"Connection between locations not found"}"""))
    }
}
