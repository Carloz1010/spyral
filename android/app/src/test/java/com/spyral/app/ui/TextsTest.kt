package com.spyral.app.ui

import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.spotify.PlayState
import com.spyral.app.spotify.Problem
import com.spyral.app.store.StationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextsTest {
    private val song = PlayState("spotify:track:x", "Canción", "Artista", "img", 200_000, 10_000, false, 0)

    private fun snap(
        mode: Mode,
        current: Int?,
        available: List<Boolean> = listOf(true, true, true),
        playing: PlayState? = null,
        problem: Problem? = null,
    ) = Snapshot(
        stations = listOf(StationConfig("A", "a"), StationConfig("B", "b"), StationConfig("C", "c")),
        available = available,
        current = current,
        mode = mode,
        playing = playing,
        liked = null,
        problem = problem,
    )

    @Test
    fun playingCenterSaysSonando() = assertEquals("Sonando", Texts.stateLine(snap(Mode.PLAYING, 1), 1, live = true))

    @Test
    fun tuningCenterSaysSintonizando() = assertEquals("Sintonizando…", Texts.stateLine(snap(Mode.TUNING, 1), 1, live = true))

    @Test
    fun otherStationWithLiveTuningSaysStay() =
        assertEquals("Detente para escuchar", Texts.stateLine(snap(Mode.PLAYING, 1), 2, live = true))

    @Test
    fun otherStationWithoutLiveTuningSaysTap() =
        assertEquals("Toca la portada para escuchar", Texts.stateLine(snap(Mode.PLAYING, 1), 2, live = false))

    @Test
    fun unavailableStationSaysSo() =
        assertEquals("No disponible", Texts.stateLine(snap(Mode.OFF, null, listOf(true, true, false)), 2, live = true))

    @Test
    fun everyProblemHasATextAndNoneSaysSinConectar() {
        for (p in Problem.entries) {
            assertTrue(p.name, Texts.problem(p).isNotBlank())
            assertFalse(p.name, Texts.problem(p).contains("Sin conectar"))
        }
        assertEquals("Sin internet", Texts.problem(Problem.OFFLINE))
        assertEquals("Reconectando con Spotify…", Texts.problem(Problem.LOST))
    }

    @Test
    fun aPlayingSongIsShown() = assertNull(Texts.insteadOfSong(snap(Mode.PLAYING, 0, playing = song)))

    @Test
    fun offSaysRadioApagada() = assertEquals("Radio apagada", Texts.insteadOfSong(snap(Mode.OFF, null, playing = song)))

    @Test
    fun aProblemWhileTheSongStillPlaysKeepsTheSong() =
        assertNull(Texts.insteadOfSong(snap(Mode.PLAYING, 0, playing = song, problem = Problem.OFFLINE)))

    @Test
    fun aProblemWhileTheSongStillPlaysIsSaidNextToTheStation() =
        assertEquals("Sonando · Sin internet", Texts.stateLine(snap(Mode.PLAYING, 0, playing = song, problem = Problem.OFFLINE), 0, live = true))

    @Test
    fun aLostLinkWhileTuningIsSaidInsteadOfTheOldSong() =
        assertEquals("Reconectando con Spotify…", Texts.insteadOfSong(snap(Mode.TUNING, 0, playing = song, problem = Problem.LOST)))

    @Test
    fun offWithoutInternetSaysSo() =
        assertEquals("Sin internet", Texts.insteadOfSong(snap(Mode.OFF, null, problem = Problem.OFFLINE)))

    @Test
    fun spotifyAskingToWaitDoesNotHideTheSong() =
        assertNull(Texts.insteadOfSong(snap(Mode.PLAYING, 0, playing = song, problem = Problem.RATE_LIMITED)))

    @Test
    fun tuningWithoutASongYetSaysSintonizando() =
        assertEquals("Sintonizando…", Texts.insteadOfSong(snap(Mode.TUNING, 0)))

    @Test
    fun spotifyAskingToWaitDoesNotHideSintonizando() =
        assertEquals("Sintonizando…", Texts.insteadOfSong(snap(Mode.TUNING, 0, playing = song, problem = Problem.RATE_LIMITED)))

    @Test
    fun theRefreshButtonSaysWhenItIsWorking() {
        assertEquals("Actualizar", Texts.refreshLabel(snap(Mode.PLAYING, 0)))
        assertEquals("Actualizando…", Texts.refreshLabel(snap(Mode.PLAYING, 0).copy(refreshing = true)))
    }
}
