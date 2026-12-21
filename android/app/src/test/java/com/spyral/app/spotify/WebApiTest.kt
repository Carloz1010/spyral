package com.spyral.app.spotify

import org.junit.Assert.assertEquals
import org.junit.Test

class WebApiTest {
    private fun uris(n: Int) = (1..n).map { "spotify:track:t$it" }

    /** Answers like /v1/tracks: every asked id with duration = its number × 1000. */
    private fun okFor(url: String): HttpResult {
        val ids = url.substringAfter("ids=").split(",")
        val items = ids.joinToString(",") { id -> """{"id":"$id","duration_ms":${id.removePrefix("t").toLong() * 1000}}""" }
        return HttpResult(200, """{"tracks":[$items]}""", null)
    }

    @Test
    fun chunksOf50() {
        val calls = mutableListOf<Int>()
        val api = WebApi { url, token ->
            assertEquals("tok", token)
            calls += url.substringAfter("ids=").split(",").size
            okFor(url)
        }
        val result = api.durations(uris(120), "tok")
        assertEquals(listOf(50, 50, 20), calls)
        assertEquals(120, (result as Durations.Ok).ms.size)
        assertEquals(7_000L, result.ms["spotify:track:t7"])
    }

    @Test
    fun nullEntriesAreSkipped() {
        val api = WebApi { _, _ -> HttpResult(200, """{"tracks":[{"id":"t1","duration_ms":5000},null]}""", null) }
        assertEquals(Durations.Ok(mapOf("spotify:track:t1" to 5000L)), api.durations(uris(2), "tok"))
    }

    @Test
    fun rateLimitUsesRetryAfter() {
        val api = WebApi { _, _ -> HttpResult(429, "{}", 30) }
        assertEquals(Durations.RateLimited(30_000), api.durations(uris(3), "tok"))
    }

    @Test
    fun rateLimitWithoutHeaderWaits60s() {
        val api = WebApi { _, _ -> HttpResult(429, "{}", null) }
        assertEquals(Durations.RateLimited(60_000), api.durations(uris(3), "tok"))
    }

    @Test
    fun noNetworkIsOffline() {
        assertEquals(Durations.Offline, WebApi { _, _ -> null }.durations(uris(3), "tok"))
    }

    @Test
    fun unauthorizedIsReported() {
        assertEquals(Durations.Unauthorized, WebApi { _, _ -> HttpResult(401, "{}", null) }.durations(uris(3), "tok"))
    }

    @Test
    fun otherErrorsStopAtTheFirstFailure() {
        var calls = 0
        val api = WebApi { _, _ -> calls++; HttpResult(500, "", null) }
        assertEquals(Durations.Failed(500), api.durations(uris(120), "tok"))
        assertEquals(1, calls)
    }

    @Test
    fun nothingToAskMakesNoCall() {
        var calls = 0
        assertEquals(Durations.Ok(emptyMap()), WebApi { _, _ -> calls++; null }.durations(emptyList(), "tok"))
        assertEquals(0, calls)
    }
}
