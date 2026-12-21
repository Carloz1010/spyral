package com.spyral.app.ui

import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.store.StationConfig
import com.spyral.app.spotify.PlayState
import com.spyral.app.spotify.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EstelaTest {
    private val stations = listOf(
        StationConfig("Pop Up", "spotify:playlist:a"),
        StationConfig("Salsa Classics", "spotify:playlist:b"),
        StationConfig("mint", "spotify:playlist:c"),
    )
    private val song = PlayState("spotify:track:1", "BbY WOW", "KAROL G", "spotify:image:x", 200_000, 50_000, false, 1_000)

    private fun snap(mode: Mode, current: Int? = 0, playing: PlayState? = song, problem: Problem? = null, available: List<Boolean> = listOf(true, true, true)) =
        Snapshot(stations, available, current, mode, playing, liked = false, problem = problem)

    @Test
    fun labelSaysWhatTheRadioDoesAndWhere() {
        assertEquals("Sonando · Pop Up", Estela.label(snap(Mode.PLAYING)))
        assertEquals("Sintonizando · Salsa Classics", Estela.label(snap(Mode.TUNING, current = 1, playing = null)))
        assertEquals("Spyral", Estela.label(snap(Mode.OFF, current = null, playing = null)))
        assertEquals("Spyral", Estela.label(null))
    }

    @Test
    fun titleIsTheSongTheComingStationOrOff() {
        assertEquals("BbY WOW", Estela.title(snap(Mode.PLAYING)))
        assertEquals("Salsa Classics", Estela.title(snap(Mode.TUNING, current = 1, playing = null)))
        assertEquals("Radio apagada", Estela.title(snap(Mode.OFF, current = null, playing = null)))
    }

    @Test
    fun beforeTheFirstSnapshotItSaysItIsConnecting() {
        assertEquals("Conectando con Spotify…", Estela.title(null))
        assertNull(Estela.subtitle(null))
        assertNull(Estela.notice(null))
    }

    @Test
    fun subtitleIsTheArtistOrAHint() {
        assertEquals("KAROL G", Estela.subtitle(snap(Mode.PLAYING)))
        assertEquals("Entrando en la canción que suena ahora.", Estela.subtitle(snap(Mode.TUNING, current = 1, playing = null)))
        assertEquals("Elige una estación.", Estela.subtitle(snap(Mode.OFF, current = null, playing = null)))
    }

    @Test
    fun noticeShowsProblemsButNotSpotifyAskingToWait() {
        assertEquals("Sin internet", Estela.notice(snap(Mode.PLAYING, problem = Problem.OFFLINE)))
        assertNull(Estela.notice(snap(Mode.PLAYING, problem = Problem.RATE_LIMITED)))
        assertNull(Estela.notice(snap(Mode.PLAYING)))
    }

    @Test
    fun progressMovesWithTheClockWhilePlaying() {
        assertEquals(0.25f, Estela.progress(song, 1_000), 0.0001f)
        assertEquals(0.30f, Estela.progress(song, 11_000), 0.0001f)
    }

    @Test
    fun progressStandsStillWhilePaused() {
        assertEquals(0.25f, Estela.progress(song.copy(paused = true), 60_000), 0.0001f)
    }

    @Test
    fun progressNeverGoesPastTheEnd() {
        assertEquals(1f, Estela.progress(song, 10_000_000), 0f)
        assertEquals(0f, Estela.progress(song.copy(positionMs = -5_000), 1_000), 0f)
    }

    @Test
    fun progressWithoutASongOrLengthIsZero() {
        assertEquals(0f, Estela.progress(null, 1_000), 0f)
        assertEquals(0f, Estela.progress(song.copy(durationMs = 0), 1_000), 0f)
    }

    @Test
    fun powerOnPlaysTheLastStation() {
        assertEquals(1, Estela.powerOnStation(snap(Mode.OFF), "spotify:playlist:b"))
    }

    @Test
    fun powerOnSkipsAnUnavailableLastStation() {
        val s = snap(Mode.OFF, available = listOf(false, false, true))
        assertEquals(2, Estela.powerOnStation(s, "spotify:playlist:b"))
        assertEquals(2, Estela.powerOnStation(s, null))
        assertNull(Estela.powerOnStation(snap(Mode.OFF, available = listOf(false, false, false)), null))
    }
}
