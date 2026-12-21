package com.spyral.app.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as src-tauri/src/clock.rs, so the phone's radio keeps the same time as the PC's. */
class TimelineTest {
    private fun track(name: String, seconds: Long, playlistIndex: Int = 0) =
        Track("spotify:track:$name", name, "", seconds * 1000, playlistIndex)

    private val now = 1_000_000L

    private fun station(positionS: Long, anchor: Long = now) = Timeline.fixed(
        listOf(track("a", 165), track("b", 200), track("c", 100)),
        Spot(0, positionS * 1000),
        anchor,
    )

    private fun after(timeline: Timeline, seconds: Long): Pair<Int, Long> {
        val spot = timeline.at(now + seconds * 1000)
        return spot.index to spot.positionMs / 1000
    }

    @Test
    fun theSongGoesOnWhenThePlaylistChanges() {
        val songs = listOf(track("x", 100), track("a", 165), track("y", 100))
        val changed = assertNotNullAndGet(station(39).withSongs(songs, now))
        val spot = changed.at(now)
        assertEquals("a", changed.track(spot.index).name)
        assertEquals(39_000L, spot.positionMs)

        val others = listOf(track("x", 100), track("y", 100))
        val changed2 = assertNotNullAndGet(station(39).withSongs(others, now))
        val spot2 = changed2.at(now)
        assertEquals("a", changed2.track(spot2.index).name)
        assertNotEquals("b", changed2.track(changed2.indexAfter(spot2.index)).name)
    }

    @Test
    fun sameSongAdvancesWhileAway() = assertEquals(0 to 54L, after(station(39), 15))

    @Test
    fun leftoverTimeGoesToTheNextSong() = assertEquals(1 to 15L, after(station(150), 30))

    @Test
    fun severalSongsCanPass() = assertEquals(2 to 7L, after(station(150), 15 + 200 + 7))

    @Test
    fun songBoundaryBelongsToTheNextSong() = assertEquals(1 to 0L, after(station(150), 15))

    @Test
    fun playlistRepeatsForEver() {
        val timeline = station(0)
        val lap = 165L + 200 + 100
        assertEquals(0 to 0L, after(timeline, lap))
        assertEquals(1 to 5L, after(timeline, lap * 1000 + 170))
    }

    @Test
    fun lapIsRightWhenStartingInTheLastSong() {
        val timeline = station(0)
        timeline.set(Spot(2, 90_000), now)
        assertEquals(0 to 10L, after(timeline, 20))
        assertEquals(2 to 90L, after(timeline, 465))
    }

    @Test
    fun randomStartIsAlwaysInsideTheSong() {
        repeat(500) {
            val timeline = assertNotNullAndGet(Timeline.startRandom(listOf(track("a", 3), track("b", 5)), now))
            val spot = timeline.at(now)
            assertEquals(0, spot.index)
            assertTrue(spot.positionMs < timeline.track(0).durationMs)
        }
    }

    @Test
    fun noPlayableSongsMeansNoStation() {
        assertNull(Timeline.startRandom(listOf(track("a", 0)), now))
        assertNull(Timeline.startRandom(emptyList(), now))
    }

    @Test
    fun msLeftCountsDownTheCurrentSong() {
        val timeline = station(150)
        assertEquals(15_000L, timeline.msLeft(now))
        assertEquals(5_000L, timeline.msLeft(now + 10_000))
    }

    @Test
    fun fixingADurationKeepsTheCurrentPlace() {
        val timeline = station(39)
        timeline.fixDuration("spotify:track:a", 180_000, now)
        assertEquals(0 to 39L, after(timeline, 0))
        assertEquals(0 to 179L, after(timeline, 140))
        assertEquals(1 to 0L, after(timeline, 141))
    }

    @Test
    fun fixingADurationShorterThanThePlaceStaysInsideTheSong() {
        val timeline = station(150)
        timeline.fixDuration("spotify:track:a", 100_000, now)
        val spot = timeline.at(now)
        assertEquals(0, spot.index)
        assertTrue(spot.positionMs < 100_000)
    }

    private fun assertNotNullAndGet(t: Timeline?): Timeline {
        assertNotNull(t)
        return t ?: error("unreachable")
    }
}
