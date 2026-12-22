package com.spyral.app.store

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.spyral.app.radio.Track
import java.io.File

data class StationConfig(val name: String, val uri: String)

/** A station's songs as last read from Spotify. `checkedAtMs` is wall-clock time. */
data class CachedStation(val tracks: List<Track>, val checkedAtMs: Long)

/**
 * `barLeft`: the edge bar sits on the left edge instead of the right one. `acceptedTerms`: the date of
 * the user agreement the person accepted (null: never). `spotifyAllowed`: Spotify said yes to this Client ID once.
 */
data class Settings(
    val clientId: String = "",
    val liveTuning: Boolean = true,
    val barLeft: Boolean = false,
    val acceptedTerms: String? = null,
    val spotifyAllowed: Boolean = false,
)

/**
 * Spyral's files in the app's private folder (the phone's %APPDATA%\com.spyral.app).
 * Every read falls back to a default when a file is missing or damaged; every write goes to a
 * temporary file first, so a crash never leaves half a file. JSON is read by hand (not by Gson
 * reflection) so a missing field can never become a null inside a Kotlin non-null value.
 */
class Store(private val dir: File, private val bundledStations: () -> String) {

    fun stations(): List<StationConfig> =
        parseStations(read("stations.json")).ifEmpty { parseStations(bundledStations()) }

    /** True when the person saved their own stations in the editor. */
    fun ownStations(): Boolean = File(dir, "stations.json").isFile

    fun saveStations(list: List<StationConfig>) {
        val array = JsonArray()
        list.forEach { s -> array.add(JsonObject().apply { addProperty("name", s.name); addProperty("uri", s.uri) }) }
        write("stations.json", JsonObject().apply { add("stations", array) }.toString())
    }

    /** «Volver a las originales»: the bundled stations come back. */
    fun resetStations() {
        File(dir, "stations.json").delete()
    }

    fun cache(): Map<String, CachedStation> = parse("playlists.json") { root ->
        root.asJsonObject.entrySet().associate { (uri, value) ->
            val o = value.asJsonObject
            uri to CachedStation(tracks(o.getAsJsonArray("tracks")), o.get("checkedAtMs").asLong)
        }
    } ?: emptyMap()

    fun saveCache(cache: Map<String, CachedStation>) {
        val root = JsonObject()
        for ((uri, station) in cache) {
            root.add(uri, JsonObject().apply {
                addProperty("checkedAtMs", station.checkedAtMs)
                add("tracks", JsonArray().apply { station.tracks.forEach { add(trackJson(it)) } })
            })
        }
        write("playlists.json", root.toString())
    }

    fun durations(): Map<String, Long> = parse("durations.json") { root ->
        root.asJsonObject.entrySet().associate { (uri, value) -> uri to value.asLong }
    } ?: emptyMap()

    fun saveDurations(durations: Map<String, Long>) {
        val root = JsonObject()
        durations.forEach { (uri, ms) -> root.addProperty(uri, ms) }
        write("durations.json", root.toString())
    }

    fun lastStation(): String? = read("station.txt")?.trim()?.takeIf { it.startsWith("spotify:playlist:") }

    fun saveLastStation(uri: String?) {
        if (uri == null) File(dir, "station.txt").delete() else write("station.txt", uri)
    }

    /** Height of the edge bar on screen, in pixels from the top, as the person left it. */
    fun barY(): Int? = read("bar.txt")?.trim()?.toIntOrNull()

    fun saveBarY(y: Int) = write("bar.txt", y.toString())

    /** Wall-clock time until which Spotify's Web API asked Spyral not to ask again (0 = no wait). */
    fun webWaitUntil(): Long = read("webwait.txt")?.trim()?.toLongOrNull() ?: 0

    fun saveWebWaitUntil(ms: Long) = write("webwait.txt", ms.toString())

    fun settings(): Settings = parse("settings.json") { root ->
        val o = root.asJsonObject
        Settings(
            clientId = o.get("clientId")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            liveTuning = o.get("liveTuning")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            barLeft = o.get("barLeft")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
            acceptedTerms = o.get("acceptedTerms")?.takeIf { it.isJsonPrimitive }?.asString,
            spotifyAllowed = o.get("spotifyAllowed")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
        )
    } ?: Settings()

    fun saveSettings(settings: Settings) {
        write("settings.json", JsonObject().apply {
            addProperty("clientId", settings.clientId)
            addProperty("liveTuning", settings.liveTuning)
            addProperty("barLeft", settings.barLeft)
            settings.acceptedTerms?.let { addProperty("acceptedTerms", it) }
            addProperty("spotifyAllowed", settings.spotifyAllowed)
        }.toString())
    }

    private fun parseStations(text: String?): List<StationConfig> = try {
        val list = JsonParser.parseString(text ?: return emptyList()).asJsonObject.getAsJsonArray("stations")
        list.map { e ->
            val o = e.asJsonObject
            StationConfig(o.get("name").asString, o.get("uri").asString)
        }.filter { it.uri.startsWith("spotify:playlist:") }
    } catch (_: RuntimeException) {
        emptyList()
    }

    private fun tracks(array: JsonArray): List<Track> = array.map { e ->
        val o = e.asJsonObject
        Track(
            o.get("uri").asString,
            o.get("name").asString,
            o.get("artist").asString,
            o.get("durationMs").asLong,
            o.get("playlistIndex").asInt,
            o.get("estimated")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
            o.get("imageId")?.takeIf { it.isJsonPrimitive }?.asString,
        )
    }

    private fun trackJson(t: Track) = JsonObject().apply {
        addProperty("uri", t.uri)
        addProperty("name", t.name)
        addProperty("artist", t.artist)
        addProperty("durationMs", t.durationMs)
        addProperty("playlistIndex", t.playlistIndex)
        if (t.estimated) addProperty("estimated", true)
        t.imageId?.let { addProperty("imageId", it) }
    }

    private fun <T> parse(name: String, block: (com.google.gson.JsonElement) -> T): T? = try {
        read(name)?.let { block(JsonParser.parseString(it)) }
    } catch (_: RuntimeException) {
        // A damaged file makes Gson throw (JsonParseException, IllegalStateException, ...): use the default.
        null
    }

    private fun read(name: String): String? {
        val f = File(dir, name)
        return if (f.isFile) f.readText() else null
    }

    private fun write(name: String, text: String) {
        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        val target = File(dir, name)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }
}
