package com.spyral.app.radio

import com.spyral.app.spotify.Durations
import com.spyral.app.spotify.WebApi
import com.spyral.app.store.CachedStation
import com.spyral.app.store.StationConfig
import com.spyral.app.store.Store

/**
 * One entry of a playlist as Spotify's catalog lists it (no duration). `playable` is false for songs Spotify
 * greys out (not available here); they keep their place in the order. `imageId` is the song cover's id for
 * App Remote's ImagesApi.
 */
data class CatalogItem(
    val uri: String,
    val title: String,
    val subtitle: String,
    val playable: Boolean = true,
    val imageId: String? = null,
)

/** Lists a playlist in Spotify's own order. Null means it could not be read (private, deleted, offline). */
fun interface Catalog {
    fun items(playlistUri: String): List<CatalogItem>?
}

sealed interface Refresh {
    data object Done : Refresh
    data class RateLimited(val untilMs: Long) : Refresh
    data object Offline : Refresh
    data object Unauthorized : Refresh
}

/** What Spyral supposes a song lasts until Spotify says (3:30, a common length). */
const val ESTIMATED_MS = 210_000L

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Time to compare this station with Spotify again. */
private fun CachedStation.due(now: Long) = now - checkedAtMs >= DAY_MS

/**
 * Whether Spyral needs Spotify's hour-long pass now: some station of `stations` has songs with a guessed
 * length and is about to be read again. Opening Spotify's sign-in screen for nothing is what this avoids.
 */
fun wantsWebPass(stations: List<String>, cache: Map<String, CachedStation>, now: Long, waitUntil: Long): Boolean =
    // A station never read (or that cannot be read) waits for its first reading: asking now would not help it.
    now >= waitUntil && stations.any { uri -> cache[uri]?.let { s -> s.due(now) && s.tracks.any { it.estimated } } == true }

/**
 * The stations' songs: kept in the phone, compared with Spotify once a day (or on request).
 * Durations are asked only for songs never seen before, because the Web API limits how often
 * Spyral may ask. `wallNow` is the wall clock (System.currentTimeMillis).
 */
class Library(
    private val store: Store,
    private val catalog: Catalog,
    private val web: WebApi,
    private val wallNow: () -> Long,
) {
    private val cache = store.cache().toMutableMap()
    private val durations = store.durations().toMutableMap()
    private var limitedUntilMs = store.webWaitUntil()

    fun cached(uri: String): List<Track> = cache[uri]?.tracks ?: emptyList()

    fun refresh(stations: List<StationConfig>, token: String?, force: Boolean): Refresh {
        val now = wallNow()
        // Once the Web API says no (wait, no internet, pass expired), stop asking it; the stations are still read.
        var webState: Refresh = if (now < limitedUntilMs) Refresh.RateLimited(limitedUntilMs) else Refresh.Done
        for (station in stations) {
            val old = cache[station.uri]
            if (!force && old != null && !old.due(now)) continue
            // Null (unreadable) or empty (a bad answer) never erases songs saved before.
            val items = catalog.items(station.uri)?.takeIf { it.isNotEmpty() || old == null } ?: continue
            val songs = items.withIndex().filter { it.value.uri.startsWith("spotify:track:") && it.value.playable }
            val unknown = songs.map { it.value.uri }.filter { it !in durations }.distinct()
            if (unknown.isNotEmpty() && token != null && webState == Refresh.Done) {
                askWeb(unknown, token, now)?.let { webState = it }
            }
            val tracks = songs.map { (index, item) ->
                val known = durations[item.uri]
                Track(item.uri, item.title, item.subtitle, known ?: ESTIMATED_MS, index, estimated = known == null, imageId = item.imageId)
            }
            // A station with guessed durations is read again in 6 hours (not a day) to ask for the real ones.
            val checked = if (tracks.any { it.estimated }) now - DAY_MS + RETRY_ESTIMATED_MS else now
            cache[station.uri] = CachedStation(tracks, checked)
            store.saveCache(cache)
        }
        return webState
    }

    /** Asks the Web API for durations; null when that went fine (or failed in a way worth retrying later). */
    private fun askWeb(unknown: List<String>, token: String, now: Long): Refresh? =
        when (val answer = web.durations(unknown, token)) {
            is Durations.Ok -> {
                keep(answer.ms)
                null
            }
            is Durations.RateLimited -> {
                keep(answer.found)
                limitedUntilMs = now + answer.retryAfterMs
                store.saveWebWaitUntil(limitedUntilMs)
                Refresh.RateLimited(limitedUntilMs)
            }
            Durations.Offline -> Refresh.Offline
            Durations.Unauthorized -> Refresh.Unauthorized
            is Durations.Failed -> null
        }

    private fun keep(ms: Map<String, Long>) {
        if (ms.isEmpty()) return
        durations.putAll(ms)
        store.saveDurations(durations)
    }

    /** Spotify said how long a song really lasts (it does when the song plays): keep it. */
    fun learn(uri: String, durationMs: Long) {
        if (durationMs <= 0) return
        durations[uri] = durationMs
        store.saveDurations(durations)
        for ((playlist, station) in cache) {
            if (station.tracks.none { it.uri == uri }) continue
            cache[playlist] = station.copy(
                tracks = station.tracks.map { if (it.uri == uri) it.copy(durationMs = durationMs, estimated = false) else it },
            )
        }
        store.saveCache(cache)
    }

    private companion object {
        const val RETRY_ESTIMATED_MS = 6 * 60 * 60 * 1000L
    }
}
