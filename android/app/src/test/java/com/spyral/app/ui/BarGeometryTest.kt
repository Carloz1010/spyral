package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarGeometryTest {
    @Test
    fun missingPositionGoesToTheMiddle() = assertEquals(920, clampBarY(null, 2000, 160))

    @Test
    fun barStaysOnScreenAfterRotation() = assertEquals(920, clampBarY(1900, 1080, 160))

    @Test
    fun negativeGoesToTheTop() = assertEquals(0, clampBarY(-50, 2000, 160))
}

class ReelSpotsTest {
    private fun spots(half: Float) = reelSpots(half, big = 72f, mid = 48f, small = 36f, maxGap = 8f, minGap = 2f)

    @Test
    fun roomyReelUsesTheFullGap() = assertEquals(ReelSpots(68f, 118f), spots(160f))

    @Test
    fun narrowReelTightensTheGapsSoNothingIsCut() {
        val s = spots(128f)
        assertEquals(ReelSpots(64f, 110f), s)
        assertTrue(s.outer!! + 18f <= 128f)
    }

    @Test
    fun outerCoversHideWhenTheyWouldBeCut() = assertEquals(ReelSpots(68f, null), spots(110f))

    @Test
    fun onlyTheCenterWhenEvenNeighborsDoNotFit() = assertEquals(ReelSpots(null, null), spots(70f))
}

class ConnectingSnapshotTest {
    private val stations = listOf(com.spyral.app.store.StationConfig("A", "spotify:playlist:a"), com.spyral.app.store.StationConfig("B", "spotify:playlist:b"))

    @Test
    fun beforeSpotifyAnswersTheMenuSaysItIsConnecting() {
        val s = connectingSnapshot(stations, online = true)
        assertEquals(com.spyral.app.radio.Mode.OFF, s.mode)
        assertEquals(listOf(true, true), s.available)
        assertEquals("Reconectando con Spotify…", Texts.insteadOfSong(s))
    }

    @Test
    fun withoutInternetItSaysSoFromTheStart() =
        assertEquals("Sin internet", Texts.insteadOfSong(connectingSnapshot(stations, online = false)))
}
