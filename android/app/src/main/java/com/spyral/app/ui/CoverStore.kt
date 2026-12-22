package com.spyral.app.ui

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.spyral.app.spotify.HttpResult
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Each station's picture, as Spotify gives it for the playlist (oEmbed, only public playlists), saved on
 * the phone so the edge bar opens without waiting. Same rhythm as the PC (`src/playlistCover.ts`): a
 * station with a picture is asked again once a day, one without every minute, and when Spotify says it
 * is busy (429) nothing is asked for ten minutes, even across a restart. A failure never erases a picture.
 *
 * `text` and `bytes` return null without network. `wallNow` is the wall clock, so days count across restarts.
 */
class CoverStore(
    dir: File,
    private val text: (url: String) -> HttpResult?,
    private val bytes: (url: String) -> ByteArray?,
    private val wallNow: () -> Long,
) {
    private class Item(var url: String?, var checked: Long, var title: String? = null)

    private val pictures = File(dir, "covers")
    private val stateFile = File(dir, "covers.json")
    private val items = mutableMapOf<String, Item>()
    private var busyUntil = 0L

    init {
        load()
    }

    /** The playlist's name as oEmbed last gave it, or null when it never answered (offline, private). */
    fun title(playlistUri: String): String? = idOf(playlistUri)?.let { items[it]?.title }

    /** The saved picture of a station, or null when there is none yet. */
    fun file(playlistUri: String): File? = pictureFile(playlistUri).takeIf { it.isFile }

    /** Asks Spotify for the pictures that are due. Returns the stations whose picture changed. */
    @Synchronized
    fun refresh(playlistUris: List<String>): List<String> {
        val changed = mutableListOf<String>()
        for (uri in playlistUris) {
            val now = wallNow()
            if (now < busyUntil) break
            val id = idOf(uri) ?: continue
            val item = items[id]
            val hasPicture = item?.url != null && file(uri) != null
            val wait = if (hasPicture) DAY_MS else NO_PICTURE_RETRY_MS
            if (item != null && now - item.checked < wait) continue
            val answer = text(OEMBED + URLEncoder.encode("https://open.spotify.com/playlist/$id", "UTF-8"))
            if (answer?.code == 429) {
                busyUntil = now + BUSY_MS
                save()
                break
            }
            val mine = item ?: Item(null, 0).also { items[id] = it }
            mine.checked = now
            answer?.takeIf { it.code == 200 }?.let { oembedTitle(it.body) }?.let { mine.title = it }
            val url = answer?.takeIf { it.code == 200 }?.let { thumbnailOf(it.body) }
            if (url != null && !(url == mine.url && hasPicture)) {
                val data = bytes(url)
                if (data != null && data.isNotEmpty() && writePicture(uri, data)) {
                    mine.url = url
                    changed += uri
                }
            }
            save()
        }
        return changed
    }

    private fun pictureFile(uri: String) = File(pictures, "${idOf(uri) ?: "none"}.img")

    private fun writePicture(uri: String, data: ByteArray): Boolean = try {
        pictures.mkdirs()
        val target = pictureFile(uri)
        val tmp = File(pictures, target.name + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        } else {
            true
        }
    } catch (_: IOException) {
        false
    }

    private fun load() {
        val root = try {
            if (!stateFile.isFile) return
            JsonParser.parseString(stateFile.readText()).asJsonObject
        } catch (_: RuntimeException) {
            return
        } catch (_: IOException) {
            return
        }
        busyUntil = root.get("busyUntil")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0
        val list = root.get("items")?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        for ((id, e) in list.entrySet()) {
            if (!e.isJsonObject) continue
            val o = e.asJsonObject
            val url = o.get("url")?.takeIf { it.isJsonPrimitive }?.asString
            val checked = o.get("checked")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0
            val title = o.get("title")?.takeIf { it.isJsonPrimitive }?.asString
            items[id] = Item(url, checked, title)
        }
    }

    private fun save() {
        val root = JsonObject()
        root.addProperty("busyUntil", busyUntil)
        val list = JsonObject()
        for ((id, item) in items) {
            list.add(id, JsonObject().apply {
                item.url?.let { addProperty("url", it) }
                item.title?.let { addProperty("title", it) }
                addProperty("checked", item.checked)
            })
        }
        root.add("items", list)
        try {
            val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(stateFile)) {
                stateFile.delete()
                tmp.renameTo(stateFile)
            }
        } catch (_: IOException) {
            // Not saved: the pictures are asked again later, nothing is lost.
        }
    }

    private fun thumbnailOf(body: String): String? = try {
        JsonParser.parseString(body).asJsonObject.get("thumbnail_url")
            ?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.startsWith("https://") }
    } catch (_: RuntimeException) {
        null
    }

    private fun idOf(uri: String): String? =
        uri.removePrefix("spotify:playlist:").takeIf { it != uri && it.isNotEmpty() && it.all(Char::isLetterOrDigit) }

    companion object {
        const val DAY_MS = 86_400_000L
        const val NO_PICTURE_RETRY_MS = 60_000L
        const val BUSY_MS = 600_000L
        private const val OEMBED = "https://open.spotify.com/oembed?url="
    }
}

/** Downloads a picture. Null without network or when the answer is not a 200. */
fun httpBytes(url: String): ByteArray? = try {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8_000
    c.readTimeout = 8_000
    if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
} catch (_: IOException) {
    null
}
