package com.spyral.app.ui

import com.spyral.app.store.StationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StationDraftTest {
    private val id = "37i9dQZF1DX10zKzsJ2jva"
    private val other = "37i9dQZF1DXcBWIGoYBM5M"
    private fun st(n: Int) = StationConfig("S$n", "spotify:playlist:${n.toString().padStart(22, 'a')}")

    @Test
    fun aShareLinkWithExtraTextGivesThePlaylist() {
        assertEquals("spotify:playlist:$id", playlistUri("Escucha esto https://open.spotify.com/playlist/$id?si=abc123 ✨"))
    }

    @Test
    fun theSpotifyUriFormIsAccepted() {
        assertEquals("spotify:playlist:$id", playlistUri(" spotify:playlist:$id "))
    }

    @Test
    fun aSongLinkOrAShortIdIsNotAPlaylist() {
        assertNull(playlistUri("https://open.spotify.com/track/$id"))
        assertNull(playlistUri("https://open.spotify.com/playlist/abc"))
        assertNull(playlistUri("https://open.spotify.com/playlist/${id}X"))
    }

    @Test
    fun oembedTitleIsReadAndBadAnswersAreNull() {
        assertEquals("Pop Up", oembedTitle("""{"title":"Pop Up","type":"rich"}"""))
        assertNull(oembedTitle("""{"type":"rich"}"""))
        assertNull(oembedTitle("<html>"))
        assertNull(oembedTitle("""{"title":"  "}"""))
    }

    @Test
    fun checkGivesThePcMessages() {
        val d = StationDraft(listOf(StationConfig("A", "spotify:playlist:$id")))
        assertEquals("Eso no es un enlace de playlist. En Spotify usa Compartir → Copiar enlace.", d.check(null, null))
        assertEquals("Esa playlist ya es una de tus estaciones.", d.check("spotify:playlist:$id", null))
        assertNull(d.check("spotify:playlist:$id", 0))
        assertNull(d.check("spotify:playlist:$other", null))
    }

    @Test
    fun addReplaceMoveAndChanged() {
        val d = StationDraft(listOf(st(1), st(2)))
        assertFalse(d.changed)
        d.move(0, -1)
        assertEquals(listOf(st(1), st(2)), d.stations)
        d.move(1, 1)
        assertEquals(listOf(st(1), st(2)), d.stations)
        d.move(0, 1)
        assertEquals(listOf(st(2), st(1)), d.stations)
        assertTrue(d.changed)
        d.move(1, -1)
        assertFalse(d.changed)
        d.add(st(3))
        assertEquals(st(3), d.stations.last())
        d.replace(2, st(4))
        assertEquals(listOf(st(1), st(2), st(4)), d.stations)
        assertTrue(d.changed)
    }

    @Test
    fun theLastStationCannotBeRemoved() {
        val d = StationDraft(listOf(st(1), st(2)))
        assertTrue(d.canRemove)
        d.remove(0)
        assertEquals(listOf(st(2)), d.stations)
        assertFalse(d.canRemove)
        d.remove(0)
        assertEquals(listOf(st(2)), d.stations)
    }

    @Test
    fun fortyIsTheLimit() {
        val d = StationDraft((1..39).map(::st))
        assertTrue(d.canAdd)
        d.add(st(40))
        assertFalse(d.canAdd)
        d.add(st(41))
        assertEquals(MAX_STATIONS, d.stations.size)
    }

    @Test
    fun aPlaceholderNameTakesSpotifysOnceItIsKnown() {
        val list = listOf(StationConfig("Rock", "spotify:playlist:a"), StationConfig(FALLBACK_NAME, "spotify:playlist:b"))
        val titles = mapOf("spotify:playlist:a" to "Otro nombre", "spotify:playlist:b" to "Peaceful Piano")
        // Only the placeholder changes: a name already given stays as it is.
        assertEquals(
            listOf(StationConfig("Rock", "spotify:playlist:a"), StationConfig("Peaceful Piano", "spotify:playlist:b")),
            namedBySpotify(list) { titles[it] },
        )
        assertNull(namedBySpotify(list) { null })
        assertNull(namedBySpotify(listOf(StationConfig("Rock", "spotify:playlist:a"))) { titles[it] })
    }
}
