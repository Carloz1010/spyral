package com.spyral.app.spotify

import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.types.ListItem
import com.spyral.app.radio.Catalog
import com.spyral.app.radio.CatalogItem
import java.util.concurrent.TimeUnit

/** Reads a whole playlist, in Spotify's order, without playing anything (App Remote's content catalog). */
class AppRemoteCatalog(private val remote: () -> SpotifyAppRemote?) : Catalog {
    override fun items(playlistUri: String): List<CatalogItem>? {
        val r = remote()?.takeIf { it.isConnected } ?: return null
        val parent = ListItem(playlistUri, playlistUri, null, "", "", false, true)
        val got = mutableListOf<CatalogItem>()
        while (got.size < MAX) {
            val page = try {
                val res = r.contentApi.getChildrenOfItem(parent, 50, got.size).await(10, TimeUnit.SECONDS)
                if (res.isSuccessful) res.data else null
            } catch (_: RuntimeException) {
                null
            } ?: return null
            page.items.forEach { got += CatalogItem(it.uri ?: "", it.title ?: "", it.subtitle ?: "", it.playable, it.imageUri?.raw) }
            if (page.items.isEmpty() || got.size >= page.total) break
        }
        return got
    }

    private companion object {
        /** Spotify playlists hold at most 10 000 songs; this only stops a broken answer from looping. */
        const val MAX = 10_000
    }
}
