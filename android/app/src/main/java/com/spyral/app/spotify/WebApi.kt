package com.spyral.app.spotify

import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One HTTP answer. `retryAfterS` is Spotify's Retry-After header, when present. */
data class HttpResult(val code: Int, val body: String, val retryAfterS: Long?)

sealed interface Durations {
    data class Ok(val ms: Map<String, Long>) : Durations
    /** Spotify asks to wait; `found` is what it had already answered. */
    data class RateLimited(val retryAfterMs: Long, val found: Map<String, Long> = emptyMap()) : Durations
    data object Offline : Durations
    data object Unauthorized : Durations
    data class Failed(val code: Int) : Durations
}

/**
 * Song durations from Spotify's official Web API (`/v1/tracks`), which App Remote's catalog does not give.
 * `get` returns null when there is no network.
 */
class WebApi(private val get: (url: String, token: String) -> HttpResult?) {

    fun durations(trackUris: List<String>, token: String): Durations {
        val found = mutableMapOf<String, Long>()
        for (chunk in trackUris.map { it.removePrefix("spotify:track:") }.chunked(50)) {
            val answer = get("https://api.spotify.com/v1/tracks?ids=" + chunk.joinToString(","), token)
                ?: return Durations.Offline
            when (answer.code) {
                200 -> Unit
                429 -> return Durations.RateLimited((answer.retryAfterS ?: 60) * 1000, found)
                401 -> return Durations.Unauthorized
                else -> return Durations.Failed(answer.code)
            }
            val tracks = try {
                JsonParser.parseString(answer.body).asJsonObject.getAsJsonArray("tracks")
            } catch (_: RuntimeException) {
                return Durations.Failed(answer.code)
            }
            for (e in tracks) {
                if (!e.isJsonObject) continue
                val o = e.asJsonObject
                val id = o.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                val ms = o.get("duration_ms")?.takeIf { it.isJsonPrimitive }?.asLong ?: continue
                found["spotify:track:$id"] = ms
            }
        }
        return Durations.Ok(found)
    }
}

/** The real network call. Null means no network (or it failed before Spotify answered). No pass when `token` is null. */
fun httpGet(url: String, token: String?): HttpResult? = try {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8_000
    c.readTimeout = 8_000
    if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
    val code = c.responseCode
    val stream = if (code in 200..299) c.inputStream else c.errorStream
    val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
    // The answer's code only, never the pass: tells why a length stays guessed.
    if (token != null) android.util.Log.i("Spyral", "web api: $code")
    HttpResult(code, body, c.getHeaderField("Retry-After")?.trim()?.toLongOrNull())
} catch (_: IOException) {
    null
}
