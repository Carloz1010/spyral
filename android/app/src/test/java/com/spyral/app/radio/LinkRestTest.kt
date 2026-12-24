package com.spyral.app.radio

import com.spyral.app.spotify.PlayState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkRestTest {
    private fun playing(left: Long, at: Long = 1_000) =
        PlayState("spotify:track:x", "x", "x", null, 200_000, 200_000 - left, false, at)

    private fun snapshot(mode: Mode, song: PlayState? = playing(100_000), refreshing: Boolean = false, waiting: Boolean = false) =
        Snapshot(emptyList(), emptyList(), 0, mode, song, null, null, refreshing, waiting)

    @Test
    fun inTheMiddleOfASongTheLinkCanRest() =
        assertFalse(needsLink(snapshot(Mode.PLAYING), 1_000, 0, watching = false, busy = false))

    @Test
    fun theLinkIsBackBeforeTheSongEnds() {
        assertTrue(needsLink(snapshot(Mode.PLAYING), 1_000 + 93_000, 0, watching = false, busy = false))
        assertFalse(needsLink(snapshot(Mode.PLAYING), 1_000 + 85_000, 0, watching = false, busy = false))
        // Crossfade starts the next song earlier.
        assertTrue(needsLink(snapshot(Mode.PLAYING), 1_000 + 85_000, 12_000, watching = false, busy = false))
    }

    @Test
    fun whileSomeoneLooksOrTheRadioWorksTheLinkStays() {
        assertTrue(needsLink(snapshot(Mode.PLAYING), 1_000, 0, watching = true, busy = false))
        assertTrue(needsLink(snapshot(Mode.PLAYING), 1_000, 0, watching = false, busy = true))
        assertTrue(needsLink(snapshot(Mode.TUNING), 1_000, 0, watching = false, busy = false))
        assertTrue(needsLink(snapshot(Mode.OFF, refreshing = true), 1_000, 0, watching = false, busy = false))
    }

    @Test
    fun withoutASongLengthTheLinkStays() {
        assertTrue(needsLink(null, 1_000, 0, watching = false, busy = false))
        assertTrue(needsLink(snapshot(Mode.PLAYING, song = null), 1_000, 0, watching = false, busy = false))
        assertTrue(needsLink(snapshot(Mode.PLAYING, song = playing(0).copy(durationMs = 0)), 1_000, 0, watching = false, busy = false))
    }

    @Test
    fun turnedOffTheLinkRests() =
        assertFalse(needsLink(snapshot(Mode.OFF), 1_000, 0, watching = false, busy = false))

    @Test
    fun aSoundThatStopsOrStartsIsWorthALook() {
        // The person paused, or a call came in.
        assertTrue(soundChangeMatters(snapshot(Mode.PLAYING), sounding = false))
        assertFalse(soundChangeMatters(snapshot(Mode.PLAYING), sounding = true))
        // The call ended and Spotify goes on.
        assertTrue(soundChangeMatters(snapshot(Mode.OFF, waiting = true), sounding = true))
        // The radio is off for good: another app's sound is not Spyral's business.
        assertFalse(soundChangeMatters(snapshot(Mode.OFF), sounding = true))
    }
}
