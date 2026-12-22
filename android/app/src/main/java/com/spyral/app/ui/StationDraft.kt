package com.spyral.app.ui

import com.google.gson.JsonParser
import com.spyral.app.store.StationConfig

const val MAX_STATIONS = 40
const val FALLBACK_NAME = "Playlist nueva"

private val PLAYLIST = Regex("playlist[/:]([A-Za-z0-9]{22})(?![A-Za-z0-9])")

/**
 * The playlist in a link copied from Spotify («Compartir → Copiar enlace»), like
 * https://open.spotify.com/playlist/37i9dQZF1DX10zKzsJ2jva?si=…, or null if it is not one. Same rule as the PC.
 */
fun playlistUri(text: String): String? =
    PLAYLIST.find(text.trim())?.groupValues?.get(1)?.let { "spotify:playlist:$it" }

/** The playlist's name in Spotify's oEmbed answer, or null when the answer has none. */
fun oembedTitle(json: String): String? = try {
    JsonParser.parseString(json).asJsonObject.get("title")?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.ifEmpty { null }
} catch (e: RuntimeException) {
    null
}

/** The editor's list while it is being changed. Nothing is saved until «Guardar cambios». */
class StationDraft(private val initial: List<StationConfig>, now: List<StationConfig> = initial) {
    private val list = now.toMutableList()

    val stations: List<StationConfig> get() = list.toList()
    val changed get() = list.map { it.uri } != initial.map { it.uri }
    val canAdd get() = list.size < MAX_STATIONS
    val canRemove get() = list.size > 1

    /** What is wrong with a pasted link (as a playlist URI, null when it was not one), or null if it can be used. */
    fun check(uri: String?, except: Int?): String? = when {
        uri == null -> "Eso no es un enlace de playlist. En Spotify usa Compartir → Copiar enlace."
        list.withIndex().any { it.value.uri == uri && it.index != except } -> "Esa playlist ya es una de tus estaciones."
        else -> null
    }

    fun add(station: StationConfig) {
        if (canAdd) list += station
    }

    fun replace(index: Int, station: StationConfig) {
        if (index in list.indices) list[index] = station
    }

    /** The order here is the order of the bar. */
    fun move(index: Int, by: Int) {
        val to = index + by
        if (index !in list.indices || to !in list.indices) return
        list.add(to, list.removeAt(index))
    }

    fun remove(index: Int) {
        if (canRemove && index in list.indices) list.removeAt(index)
    }
}

/**
 * The stations with each «Playlist nueva» (added offline) renamed to its playlist's name once Spotify
 * gives it; null when nothing changes. A name Spotify already gave is never touched.
 */
fun namedBySpotify(stations: List<StationConfig>, titleOf: (String) -> String?): List<StationConfig>? {
    var changed = false
    val named = stations.map { s ->
        val title = if (s.name == FALLBACK_NAME) titleOf(s.uri) else null
        if (title != null) changed = true
        if (title != null) s.copy(name = title) else s
    }
    return named.takeIf { changed }
}
