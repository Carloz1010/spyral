package com.spyral.app.radio

import com.spyral.app.spotify.Ducker
import com.spyral.app.spotify.HttpResult
import com.spyral.app.spotify.PlayState
import com.spyral.app.spotify.Player
import com.spyral.app.spotify.WebApi
import com.spyral.app.store.CachedStation
import com.spyral.app.store.StationConfig
import com.spyral.app.store.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

class RadioTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val calls = mutableListOf<String>()
    private var clock = 1_000_000L

    private val a = "spotify:playlist:a"
    private val b = "spotify:playlist:b"
    private val c = "spotify:playlist:c"
    private fun songs(prefix: String) = listOf(
        Track("spotify:track:${prefix}1", "${prefix}1", "x", 165_000, 0),
        Track("spotify:track:${prefix}2", "${prefix}2", "x", 200_000, 1),
        Track("spotify:track:${prefix}3", "${prefix}3", "x", 100_000, 2),
    )

    private inner class FakePlayer : Player {
        override var onState: ((PlayState) -> Unit)? = null
        var current: PlayState? = null
        var liked = false
        var loadMs = 0L
        var connected = true
        var skipWorks = true

        /** How many songs a Spotify that just woke up refuses before it works. */
        var refusals = 0
        var playingWorks = true
        var crossfade = 0L
        var throwOnSkip = false
        var goOfflineOnSkip = false

        /** What waitForFreshState answers after a reconnection. */
        var fresh: PlayState? = null

        /** Songs that waitForTrack answers instead of the asked one, used once each. */
        val wrongAnswers = ArrayDeque<String>()

        /** What Spotify says each song lasts; unknown songs say 0. */
        val realDurations = (songs("a") + songs("b")).associate { it.uri to it.durationMs }.toMutableMap()

        fun at(uri: String, pos: Long, paused: Boolean, atMs: Long = clock) =
            PlayState(uri, uri, "x", null, realDurations[uri] ?: 0, pos, paused, atMs)

        override fun connected() = connected
        var isResting = false
        override fun resting() = isResting

        /** How far Spotify really fell behind without saying so (it stalled loading); seen on the next fresh read. */
        var stallMs = 0L
        override fun freshState(): PlayState? {
            calls += "freshState"
            val c = current ?: return null
            val pos = if (c.paused) c.positionMs else c.positionMs + (clock - c.atMs) - stallMs
            stallMs = 0
            current = c.copy(positionMs = pos, atMs = clock)
            return current
        }
        override fun crossfadeMs() = crossfade
        override fun waitForFreshState(timeoutMs: Long): PlayState? { calls += "waitForFreshState"; current = fresh ?: current; return fresh }

        override fun prepare(): Boolean { calls += "prepare"; return true }
        override fun playTrack(trackUri: String): Boolean {
            calls += "play $trackUri"
            if (throwOnSkip) throw IllegalStateException("broken")
            if (goOfflineOnSkip) online = false
            if (refusals > 0) { refusals--; return false }
            return skipWorks
        }
        override fun pause(): Boolean { calls += "pause"; current = current?.copy(paused = true); return true }
        override fun resume(): Boolean { calls += "resume"; current = current?.copy(paused = false); return true }
        override fun seek(ms: Long): Boolean { calls += "seek $ms"; current = current?.copy(positionMs = ms, atMs = clock); return true }
        override fun state(): PlayState? = current
        override fun waitForTrack(uri: String, timeoutMs: Long): PlayState? {
            calls += "waitForTrack $uri"
            clock += loadMs
            current = at(wrongAnswers.removeFirstOrNull() ?: uri, 0, false)
            return current
        }
        override fun waitForPosition(ms: Long, timeoutMs: Long): Boolean { calls += "waitForPosition"; return true }
        override fun waitForPlaying(timeoutMs: Long): Boolean { calls += "waitForPlaying"; return playingWorks }
        override fun isLiked(uri: String): Boolean { calls += "isLiked"; return liked }
        override fun like(uri: String): Boolean { calls += "like"; liked = true; return true }

        fun emit(uri: String, paused: Boolean) {
            current = at(uri, 0, paused)
            onState?.invoke(current ?: return)
        }
    }

    private val ducker = object : Ducker {
        override fun duck(): Boolean { calls += "duck"; return true }
        override fun release() { calls += "release"; clock += releaseMs }
    }

    /** Real releases wait 150 ms; tests that care about timing set it. */
    private var releaseMs = 0L

    private val player = FakePlayer()
    private val catalogCalls = mutableListOf<String>()

    /** Runs while Spotify reads a station: what the person does meanwhile. */
    private var whileReading: ((String) -> Unit)? = null
    private val catalogOverride = mutableMapOf<String, List<CatalogItem>>()

    /** When set, the radio's steps wait here instead of running at once (like the real worker thread). */
    private var queue: ArrayDeque<() -> Unit>? = null
    private var online = true
    private lateinit var store: Store
    private lateinit var radio: Radio
    private var last: Snapshot? = null

    @Before
    fun setUp() {
        store = Store(tmp.root) {
            """{"stations":[{"name":"A","uri":"$a"},{"name":"B","uri":"$b"},{"name":"C","uri":"$c"}]}"""
        }
        val wall = System.currentTimeMillis()
        store.saveCache(mapOf(a to CachedStation(songs("a"), wall), b to CachedStation(songs("b"), wall)))
        store.saveDurations((songs("a") + songs("b")).associate { it.uri to it.durationMs })
        val catalog = Catalog { uri ->
            catalogCalls += uri
            whileReading?.invoke(uri)
            catalogOverride[uri] ?: songs(uri.removePrefix("spotify:playlist:")).map { CatalogItem(it.uri, it.name, it.artist) }
        }
        val library = Library(store, catalog, WebApi { _, _ -> HttpResult(500, "", null) }) { System.currentTimeMillis() }
        radio = Radio(player, ducker, library, store, { clock }, { step -> queue?.addLast(step) ?: step() }, { null }, Random(7), online = { online })
        radio.onSnapshot = { last = it }
    }

    private fun timeline(station: Int): Timeline = radio.timeline(station) ?: error("no timeline")

    /** Starts off, puts station 0's clock at a known place and tunes it. */
    private fun tuneKnown(station: Int = 0, positionMs: Long = 10_000) {
        radio.start(playLast = false)
        timeline(station).set(Spot(0, positionMs), clock)
        radio.tune(station)
    }

    @Test
    fun tuneRunsTheExactSequence() {
        tuneKnown()
        val track = timeline(0).track(0)
        assertEquals(
            listOf(
                "prepare", "duck", "pause", "play ${track.uri}", "waitForTrack ${track.uri}", "pause",
                "seek 10150", "waitForPosition", "resume", "waitForPlaying", "release", "isLiked",
            ),
            calls,
        )
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(0, last?.current)
        assertEquals(a, store.lastStation())
    }

    @Test
    fun tuneTargetAccountsForLoadingTime() {
        player.loadMs = 1_000
        tuneKnown()
        assertTrue(calls.toString(), "seek 11150" in calls)
    }

    @Test
    fun tooCloseToEndStartsNextSong() {
        radio.start(playLast = false)
        val first = timeline(0).track(0)
        timeline(0).set(Spot(0, first.durationMs - 1_500), clock)
        radio.tune(0)
        val next = timeline(0).track(1)
        assertTrue(calls.toString(), "play ${next.uri}" in calls)
        assertTrue(calls.toString(), "seek 0" in calls)
    }

    @Test
    fun songEndJumpsToTimelineNextWithoutSeek() {
        tuneKnown()
        val next = timeline(0).track(1)
        calls.clear()
        clock += timeline(0).msLeft(clock) - 200
        radio.onTick()
        // No lowering at a song end: the next song starts from 0:00 anyway, and lowering cut the end short.
        assertEquals(listOf("freshState", "play ${next.uri}", "waitForTrack ${next.uri}", "isLiked"), calls)
        assertEquals(Spot(1, 0), timeline(0).at(clock))
    }

    @Test
    fun ticksFarFromTheEndDoNothing() {
        tuneKnown()
        calls.clear()
        clock += 5_000
        radio.onTick()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun spotifyAdvancingOnItsOwnIsCorrected() {
        tuneKnown()
        val next = timeline(0).track(1)
        calls.clear()
        clock += timeline(0).msLeft(clock) + 200
        player.emit("spotify:track:somewhere-else", paused = false)
        assertEquals(listOf("duck", "play ${next.uri}", "waitForTrack ${next.uri}", "release", "isLiked"), calls)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun choosingAnotherSongInSpotifyTurnsRadioOff() {
        tuneKnown()
        calls.clear()
        clock += 20_000
        player.emit("spotify:track:chosen-by-hand", paused = false)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun externalPauseTurnsRadioOff() {
        tuneKnown()
        calls.clear()
        player.emit(timeline(0).track(0).uri, paused = true)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(a, store.lastStation())
    }

    @Test
    fun spotifyPausingAtTheEndOfTheSongIsTheSongEndingNotAnOutsidePause() {
        // A late jump (the worker was busy) with Spotify's Autoplay off: Spotify stops at the end by itself.
        tuneKnown()
        val sounding = timeline(0).track(0)
        val next = timeline(0).track(1)
        calls.clear()
        clock += timeline(0).msLeft(clock) + 300
        player.current = player.at(sounding.uri, player.realDurations.getValue(sounding.uri), paused = true)
        player.onState?.invoke(player.current!!)
        assertTrue(calls.toString(), "play ${next.uri}" in calls)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun aPauseNearTheEndByPositionAloneIsAlsoTheSongEnding() {
        tuneKnown()
        val sounding = timeline(0).track(0)
        calls.clear()
        clock += 2_000
        // Spotify says it stopped 0.8 s before the end, though Spyral's clock thinks there is more left.
        player.current = player.at(sounding.uri, player.realDurations.getValue(sounding.uri) - 800, paused = true)
        player.onState?.invoke(player.current!!)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun startWithoutLastStationStaysOffAndSilent() {
        radio.start(playLast = true)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(listOf(true, true, false), last?.available)
    }

    @Test
    fun startWithLastStationTunesIt() {
        store.saveLastStation(b)
        radio.start(playLast = true)
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(1, last?.current)
    }

    @Test
    fun startTriesAgainWhenSpotifyIsStillWakingUp() {
        store.saveLastStation(b)
        player.refusals = 1
        radio.start(playLast = true)
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(1, last?.current)
    }

    @Test
    fun startTriesAgainOnlyOnce() {
        store.saveLastStation(b)
        player.skipWorks = false
        radio.start(playLast = true)
        assertEquals(2, calls.count { it.startsWith("play ") })
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun startOpenedByTheSystemDoesNotPlay() {
        store.saveLastStation(b)
        radio.start(playLast = false)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun likeNeverRepeatsOrRemoves() {
        tuneKnown()
        player.liked = true
        calls.clear()
        radio.likeCurrent()
        assertEquals(listOf("isLiked"), calls)
        assertEquals(true, last?.liked)

        player.liked = false
        calls.clear()
        radio.likeCurrent()
        assertEquals(listOf("isLiked", "like", "isLiked"), calls)
        assertEquals(true, last?.liked)
    }

    @Test
    fun wrongTrackAfterJumpRereadsStationOnce() {
        radio.start(playLast = false)
        player.wrongAnswers += "spotify:track:moved"
        radio.tune(0)
        assertEquals(listOf(a), catalogCalls)
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(2, calls.count { it.startsWith("play ") })
    }

    @Test
    fun wrongTrackTwiceMakesStationUnavailable() {
        radio.start(playLast = false)
        player.wrongAnswers += listOf("spotify:track:moved", "spotify:track:moved")
        radio.tune(0)
        assertEquals(listOf(a), catalogCalls)
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(false, last?.available?.get(0))
        // It never stays playing the wrong song.
        assertEquals("pause", calls.last { it == "pause" || it == "resume" })
    }

    @Test
    fun unavailableStationIsSkippedByTune() {
        radio.start(playLast = false)
        radio.tune(2)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun nowOnSaysWhatTheStationsClockIsPlaying() {
        radio.start(playLast = false)
        timeline(1).set(Spot(2, 30_000), clock)
        calls.clear()
        var got: com.spyral.app.radio.Track? = null
        radio.nowOn(1) { got = it }
        assertEquals(timeline(1).track(timeline(1).at(clock).index).uri, got?.uri)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun nowOnAnUnavailableStationIsNull() {
        radio.start(playLast = false)
        calls.clear()
        var answered = false
        var got: com.spyral.app.radio.Track? = Track("x", "x", "x", 1, 0)
        radio.nowOn(2) { answered = true; got = it }
        assertTrue(answered)
        assertEquals(null, got)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun turnOffPausesAndKeepsLastStation() {
        tuneKnown()
        calls.clear()
        radio.turnOff()
        assertEquals(listOf("duck", "pause", "release"), calls)
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(a, store.lastStation())
    }

    @Test
    fun stationsKeepAdvancingWhileOff() {
        radio.start(playLast = false)
        val before = timeline(1).at(clock)
        clock += 30_000
        assertFalse(before == timeline(1).at(clock))
        assertNotNull(last)
    }

    @Test
    fun spotifysDurationCorrectsTheSavedOneWhenTheSongArrives() {
        radio.start(playLast = false)
        val song = timeline(0).track(0)
        player.realDurations[song.uri] = 150_000
        timeline(0).set(Spot(0, 10_000), clock)
        radio.tune(0)
        assertEquals(150_000L, timeline(0).track(0).durationMs)
        assertEquals(150_000L, store.durations()[song.uri])
        assertEquals(Spot(0, 10_150), timeline(0).at(clock + 150))
    }

    // ---- found by the code review ----

    @Test
    fun spotifyResumingAfterAnOutsidePauseTunesTheStationAgain() {
        tuneKnown()
        val song = timeline(0).track(0).uri
        player.emit(song, paused = true)
        assertEquals(Mode.OFF, last?.mode)
        calls.clear()
        clock += 20_000
        player.emit(song, paused = false)
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun anotherSongAfterAnOutsidePauseStaysOff() {
        tuneKnown()
        player.emit(timeline(0).track(0).uri, paused = true)
        calls.clear()
        player.emit("spotify:track:not-the-station", paused = false)
        assertTrue(calls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun reconnectingWaitsForAFreshStateAndRespectsAPause() {
        tuneKnown()
        calls.clear()
        player.fresh = player.at(timeline(0).track(0).uri, 12_000, paused = true)
        radio.reconnected()
        assertEquals(listOf("waitForFreshState"), calls)
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun closingSpotifyWhileItPlaysBringsTheStationBackAfterReconnecting() {
        // The person swiped Spotify away (user's choice, 2026-12-21): the music comes back by itself.
        tuneKnown()
        radio.report(com.spyral.app.spotify.Problem.LOST)
        clock += 10_000
        calls.clear()
        player.fresh = player.at(timeline(0).track(0).uri, 12_000, paused = true)
        radio.reconnected()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(null, last?.problem)
    }

    @Test
    fun aRestartedSpotifyWithNothingLoadedAlsoBringsTheStationBack() {
        tuneKnown()
        radio.report(com.spyral.app.spotify.Problem.LOST)
        calls.clear()
        player.fresh = null
        player.current = null
        radio.reconnected()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun aPauseSeenBeforeTheLinkDroppedStaysOff() {
        tuneKnown()
        player.emit(timeline(0).track(0).uri, paused = true)
        radio.report(com.spyral.app.spotify.Problem.LOST)
        calls.clear()
        player.fresh = player.at(timeline(0).track(0).uri, 12_000, paused = true)
        radio.reconnected()
        assertFalse(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun reconnectingWhileStillInStepDoesNotTuneAgain() {
        tuneKnown()
        clock += 20_000
        val here = timeline(0).at(clock)
        calls.clear()
        // The fresh state is 5 s old: its position must be carried forward before comparing.
        player.fresh = player.at(timeline(0).track(here.index).uri, here.positionMs - 5_000, paused = false, atMs = clock - 5_000)
        radio.reconnected()
        assertEquals(listOf("waitForFreshState"), calls)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun noJumpsWhileTheLinkIsLost() {
        tuneKnown()
        radio.report(com.spyral.app.spotify.Problem.LOST)
        calls.clear()
        clock += timeline(0).msLeft(clock) - 100
        radio.onTick()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun crossfadeMovesTheJumpEarlier() {
        player.crossfade = 5_000
        tuneKnown()
        calls.clear()
        clock += timeline(0).msLeft(clock) - 5_200
        radio.onTick()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
    }

    @Test
    fun songThatLeftThePlaylistIsNeverJumpedTo() {
        tuneKnown()
        val leaving = timeline(0).track(0)
        catalogOverride[a] = songs("a").filter { it.uri != leaving.uri }.mapIndexed { i, t -> CatalogItem(t.uri, t.name, t.artist) }
        radio.refresh(force = true)
        val tl = timeline(0)
        val ghost = tl.tracks.indexOfFirst { it.uri == leaving.uri }
        tl.set(Spot(ghost, 1_000), clock)
        calls.clear()
        radio.tune(0)
        assertFalse(calls.toString(), calls.any { it == "waitForTrack ${leaving.uri}" })
    }

    @Test
    fun aJumpRefusedOnAWorkingLinkMarksOnlyThatStation() {
        // Spotify already played a song on this link, so it is ready: a refusal is the station's fault.
        tuneKnown(station = 1)
        player.skipWorks = false
        radio.tune(0)
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(false, last?.available?.get(0))
        assertEquals(true, last?.available?.get(1))
        assertFalse(last?.problem == com.spyral.app.spotify.Problem.LOST)
    }

    @Test
    fun newStationsKeepTheSoundingStationPlaying() {
        tuneKnown(station = 1)
        calls.clear()
        radio.useStations(listOf(StationConfig("B", b), StationConfig("A", a)))
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(0, last?.current)
        assertEquals(listOf(b, a), last?.stations?.map { it.uri })
        assertFalse(calls.toString(), calls.any { it.startsWith("play ") || it == "pause" })
    }

    @Test
    fun newStationsWithoutTheSoundingOneTurnTheRadioOffLowered() {
        tuneKnown(station = 0)
        calls.clear()
        radio.useStations(listOf(StationConfig("B", b)))
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(null, last?.current)
        assertEquals(listOf("duck", "pause", "release"), calls.take(3))
    }

    @Test
    fun aShorterListWithoutTheSoundingStationNeverUsesItsOldNumber() {
        // Review: station 2 playing, the new list has one new station; the old number pointed past its end.
        tuneKnown(station = 1)
        radio.useStations(listOf(StationConfig("D", "spotify:playlist:d")))
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(null, last?.current)
        assertEquals(listOf("spotify:playlist:d"), last?.stations?.map { it.uri })
    }

    @Test
    fun aNewStationIsReadFromSpotifyAndCanPlay() {
        radio.start(playLast = false)
        val d = "spotify:playlist:d"
        radio.useStations(listOf(StationConfig("A", a), StationConfig("D", d)))
        assertTrue(catalogCalls.toString(), d in catalogCalls)
        assertEquals(listOf(true, true), last?.available)
    }

    @Test
    fun aSpotifyThatJustWokeUpRefusingTheFirstSongBlamesNoStation() {
        // Seen on the phone (2026-12-21): Spotify, just opened, refused the first two songs.
        radio.start(playLast = false)
        player.skipWorks = false
        radio.tune(1)
        radio.tune(0)
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(listOf(true, true), last?.available?.take(2))
        player.skipWorks = true
        radio.tune(1)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun afterTheLinkIsLostSpotifyMustProveItIsReadyAgain() {
        // Spotify was closed while station 1 played; when it comes back it is just waking up and refuses the song.
        tuneKnown(station = 1)
        radio.report(com.spyral.app.spotify.Problem.LOST)
        player.skipWorks = false
        radio.reconnected()
        assertEquals(true, last?.available?.get(1))
    }

    @Test
    fun aJumpRefusedWithoutALinkSaysReconnecting() {
        radio.start(playLast = false)
        player.skipWorks = false
        player.connected = false
        radio.tune(0)
        assertEquals(com.spyral.app.spotify.Problem.LOST, last?.problem)
        assertEquals(true, last?.available?.get(0))
    }

    @Test
    fun resumeThatNeverPlaysIsTriedTwiceThenTurnsOff() {
        player.playingWorks = false
        tuneKnown()
        assertEquals(2, calls.count { it == "resume" })
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun spotifyIsNeverLeftTurnedDownAfterAnError() {
        radio.start(playLast = false)
        player.throwOnSkip = true
        try {
            radio.tune(0)
        } catch (_: IllegalStateException) {
        }
        assertEquals(calls.count { it == "duck" }, calls.count { it == "release" })
    }

    @Test
    fun aStationLeftWithoutSongsDoesNotStayTuning() {
        radio.start(playLast = false)
        player.wrongAnswers += "spotify:track:moved"
        // Every song became unavailable in Spotify.
        catalogOverride[a] = songs("a").map { CatalogItem(it.uri, it.name, it.artist, playable = false) }
        radio.tune(0)
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(null, last?.current)
    }

    @Test
    fun refreshReadsOneStationPerStep() {
        radio.start(playLast = false)
        val steps = ArrayDeque<() -> Unit>()
        queue = steps
        radio.refresh(force = true)
        steps.removeFirst()()
        while (catalogCalls.isEmpty() && steps.isNotEmpty()) steps.removeFirst()()
        assertEquals(1, catalogCalls.size)
        while (steps.isNotEmpty()) steps.removeFirst()()
        assertEquals(3, catalogCalls.size)
    }

    @Test
    fun aTuneDuringARefreshWaitsOnlyForTheStationBeingRead() {
        // On the phone a refresh of 11 stations took 20 s and the station changes waited for all of it.
        radio.start(playLast = false)
        val steps = ArrayDeque<() -> Unit>()
        queue = steps
        radio.refresh(force = true)
        // The person changes station while the first one is being read.
        whileReading = { if (catalogCalls.size == 1) radio.tune(1) }
        while (calls.none { it.startsWith("play ") } && steps.isNotEmpty()) steps.removeFirst()()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
        assertEquals(1, catalogCalls.size)
        while (steps.isNotEmpty()) steps.removeFirst()()
        assertEquals(3, catalogCalls.size)
    }

    @Test
    fun aRefreshSaysItIsWorkingUntilTheLastStation() {
        radio.start(playLast = false)
        val steps = ArrayDeque<() -> Unit>()
        queue = steps
        radio.refresh(force = true)
        steps.removeFirst()()
        assertEquals(true, last?.refreshing)
        while (steps.isNotEmpty()) steps.removeFirst()()
        assertEquals(false, last?.refreshing)
    }

    @Test
    fun theClockFollowsWhenTheNextSongReallyStarted() {
        tuneKnown()
        calls.clear()
        releaseMs = 150
        clock += timeline(0).msLeft(clock) + 100
        // Spotify moved on by itself: Spyral lowers it, jumps, and the song arrives before the 150 ms release wait.
        player.emit("spotify:track:somewhere-else", paused = false)
        assertEquals(Spot(1, 150), timeline(0).at(clock))
    }

    @Test
    fun tuningWithoutInternetSaysSoAndLeavesTheMusicAlone() {
        radio.start(playLast = false)
        online = false
        radio.tune(0)
        assertTrue(calls.toString(), calls.isEmpty())
        assertEquals(com.spyral.app.spotify.Problem.OFFLINE, last?.problem)
        assertEquals(true, last?.available?.get(0))
    }

    @Test
    fun losingInternetDuringAJumpNeverTakesTheStationOff() {
        radio.start(playLast = false)
        player.goOfflineOnSkip = true
        player.wrongAnswers += "spotify:track:saved-offline"
        radio.tune(0)
        assertTrue(catalogCalls.isEmpty())
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(com.spyral.app.spotify.Problem.OFFLINE, last?.problem)
        assertEquals(true, last?.available?.get(0))
    }

    @Test
    fun aWorkingTuneClearsTheNoInternetNotice() {
        radio.start(playLast = false)
        online = false
        radio.tune(0)
        online = true
        radio.tune(0)
        assertEquals(null, last?.problem)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun spotifysOwnPositionDecidesWhenTheSongEnds() {
        tuneKnown()
        // Spotify is 1 s behind Spyral's clock (it stalled loading): the end is where Spotify is, not the clock.
        player.current = player.current?.let { it.copy(positionMs = it.positionMs - 1_000) }
        calls.clear()
        clock += timeline(0).msLeft(clock) - 200
        radio.onTick()
        assertFalse(calls.toString(), calls.any { it.startsWith("play ") })
        clock += 900
        radio.onTick()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
    }

    @Test
    fun aSilentStallIsCheckedWithSpotifyBeforeJumping() {
        tuneKnown()
        // Spotify stalled 15 s loading and never said so: its last news projects 0.2 s left, but 15.2 s are left.
        player.stallMs = 15_000
        calls.clear()
        clock += timeline(0).msLeft(clock) - 350
        radio.onTick()
        assertEquals(listOf("freshState"), calls)
        clock += 15_000
        radio.onTick()
        assertTrue(calls.toString(), calls.any { it.startsWith("play ") })
    }

    @Test
    fun eachSongIsPlayedOnItsOwnNotInsideThePlaylist() {
        // Inside a playlist Spotify's Automix trims song ends and reports the trimmed length; a song on its own is whole.
        tuneKnown()
        val playing = timeline(0).track(0)
        assertTrue(calls.toString(), "play ${playing.uri}" in calls)
        assertFalse(calls.toString(), calls.any { it.contains("playlist") })
    }

    @Test
    fun theHeartIsNeverShownForASongItWasNotAskedFor() {
        player.liked = true
        tuneKnown()
        assertEquals(true, last?.liked)
        // Spotify already moved to another song, not yet asked about: the heart says nothing yet.
        player.current = player.at("spotify:track:other", 0, false)
        radio.useStations(store.stations())
        assertEquals(null, last?.liked)
    }

    @Test
    fun aSpotifyThatWakesUpAfterBothTriesStillStartsTheRadio() {
        // Closed for two days, Spotify took 15 s: both tries were over when the song finally started.
        store.saveLastStation(a)
        player.refusals = 2
        radio.start(playLast = true)
        assertEquals(Mode.OFF, last?.mode)
        player.emit(songs("a")[0].uri, paused = false)
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(0, last?.current)
    }

    @Test
    fun turnedOffWhileSpotifyWakesUpTheRadioStaysOff() {
        store.saveLastStation(a)
        player.refusals = 2
        radio.start(playLast = true)
        radio.turnOff()
        player.emit(songs("a")[0].uri, paused = false)
        assertEquals(Mode.OFF, last?.mode)
    }

    /** Tunes station 0 and lets go of Spotify while its first song plays. */
    private fun tuneAndRest(): Timeline {
        tuneKnown()
        player.isResting = true
        calls.clear()
        return timeline(0)
    }

    private fun back(state: PlayState?) {
        player.isResting = false
        player.fresh = state
        radio.reconnected(rested = true)
    }

    @Test
    fun withoutALinkTheSongEndWaitsForIt() {
        tuneAndRest()
        clock += 200_000
        radio.onTick()
        assertEquals(emptyList<String>(), calls)
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(true, last?.available?.get(0))
    }

    @Test
    fun backFromRestTheSameSongIsNotTouchedEvenIfItFellBehind() {
        val tl = tuneAndRest()
        clock += 60_000
        back(player.at(tl.track(0).uri, 55_000, paused = false))
        assertEquals(listOf("waitForFreshState"), calls)
        assertEquals(Mode.PLAYING, last?.mode)
    }

    @Test
    fun pausedWhileRestingTurnsOffAndWaitsForThePlay() {
        val tl = tuneAndRest()
        clock += 60_000
        back(player.at(tl.track(0).uri, 55_000, paused = true))
        assertEquals(Mode.OFF, last?.mode)
        assertEquals(true, last?.waiting)
        player.emit(tl.track(0).uri, paused = false)
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(false, last?.waiting)
    }

    @Test
    fun anotherSongChosenWhileRestingIsRespected() {
        tuneAndRest()
        clock += 60_000
        back(player.at("spotify:track:other", 5_000, paused = false))
        assertEquals(Mode.OFF, last?.mode)
    }

    @Test
    fun ifTheLinkCameLateAndSpotifyMovedOnTheStationGoesOn() {
        val tl = tuneAndRest()
        clock += tl.track(0).durationMs
        back(player.at("spotify:track:autoplay", 3_000, paused = false))
        assertEquals(Mode.PLAYING, last?.mode)
        assertEquals(0, last?.current)
    }

    @Test
    fun ifTheLinkCameLateAndSpotifyStoppedTheStationGoesOn() {
        val tl = tuneAndRest()
        clock += tl.track(0).durationMs
        back(player.at(tl.track(0).uri, 0, paused = true))
        assertEquals(Mode.PLAYING, last?.mode)
    }
}
