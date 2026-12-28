package it.trenilive

import it.trenilive.api.ItaloApi
import it.trenilive.api.TreniRepository
import it.trenilive.api.ViaggiaTrenoApi
import it.trenilive.domain.ITALO_ORIGIN
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainSearchTest {
    private fun client(response: (String) -> String) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(response(request.url.encodedPath).toResponseBody())
            .build()
    }.build()

    @Test
    fun findsViaggiaTrenoRunsWithoutQueryingItalo() = runBlocking {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "2014 - MILANO CENTRALE - 28/12/26|2014-S01700-1798412400000" }),
            italo = ItaloApi(client { error("Unexpected Italo request") }),
        )
        val result = repository.findTrain("2014").single()
        assertEquals("2014", result.number)
        assertEquals("S01700", result.originCode)
    }

    @Test
    fun fallsBackToItaloAndReportsNoResults() = runBlocking {
        val viaggiaTreno = ViaggiaTrenoApi(client { "" })
        val found = TreniRepository(
            viaggiaTreno = viaggiaTreno,
            italo = ItaloApi(client {
                """{"IsEmpty":false,"TrainSchedule":{"TrainNumber":"9935","DepartureStationDescription":"Torino"}}"""
            }),
        ).findTrain("9935").single()
        assertEquals(ITALO_ORIGIN, found.originCode)
        assertEquals("9935", found.number)
        val missing = TreniRepository(viaggiaTreno = viaggiaTreno, italo = ItaloApi(client { """{"IsEmpty":true}""" }))
        assertTrue(missing.findTrain("99999").isEmpty())
    }

    @Test
    fun italoNetworkFailureIsNotReportedAsNoResults() {
        val repository = TreniRepository(
            viaggiaTreno = ViaggiaTrenoApi(client { "" }),
            italo = ItaloApi(client { throw IOException("Italo unavailable") }),
        )
        val error = assertThrows(IOException::class.java) {
            runBlocking { repository.findTrain("9935") }
        }
        assertEquals("Italo unavailable", error.message)
    }
}
