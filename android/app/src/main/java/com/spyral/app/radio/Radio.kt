package com.spyral.app.radio

import com.spyral.app.spotify.Ducker
import com.spyral.app.spotify.PlayState
import com.spyral.app.spotify.Player
import com.spyral.app.spotify.Problem
import com.spyral.app.store.StationConfig
import com.spyral.app.store.Store
import kotlin.math.abs
import kotlin.random.Random

enum class Mode { OFF, TUNING, PLAYING }

/** Everything a screen needs to draw the radio. `current` is null when off. */
data class Snapshot(
    val stations: List<StationConfig>,
    val available: List<Boolean>,
    val current: Int?,
    val mode: Mode,
    val playing: PlayState?,
    val liked: Boolean?,
    val problem: Problem?,
    /** True while «Actualizar» compares the stations with Spotify. */
    val refreshing: Boolean = false,
    /** Off, but the station comes back by itself when Spotify plays again (a call ended, the person pressed play). */
    val waiting: Boolean = false,
)

/**
 * The radio: which station sounds, and the exact Spotify steps to change it without two songs ever
 * sounding together. Every public method queues its work on `run` (one worker thread), so nothing here
 * runs at the same time. `now` is elapsedRealtime; `token` is the 60-minute Web API pass, or null.
 */
class Radio(
    private val player: Player,
    private val ducker: Ducker,
    private val library: Library,
    private val store: Store,
    private val now: () -> Long,
    private val run: (() -> Unit) -> Unit,
    private val token: () -> String?,
    private val random: Random = Random.Default,
    /** True while the phone has internet; without it Spotify cannot load a station's songs. */
    private val online: () -> Boolean = { true },
    /** Diagnostic lines (no secrets): only timing, to measure the radio on the phone. */
    private val log: (String) -> Unit = {},
) {
    var onSnapshot: ((Snapshot) -> Unit)? = null

    private var stations = store.stations()
    private val timelines = mutableMapOf<String, Timeline>()
    private val sourceTracks = mutableMapOf<String, List<Track>>()
    private val unavailable = mutableSetOf<String>()
    /** Spotify played a song on this link, so it is awake: from then on a refused song is the station's fault. */
    private var spotifyReady = false

    /** The link dropped while music played (Spotify closed or killed): the station comes back after reconnecting. */
    private var lostWhilePlaying = false

    /** Which refresh is running: a newer one stops the older one's remaining steps. */
    private var refreshRound = 0
    private var refreshing = false
    private var current: Int? = null
    private var mode = Mode.OFF
    private var soundingIndex = 0
    private var liked: Boolean? = null
    /** The song `liked` answers for: the heart is shown only next to that song. */
    private var likedFor: String? = null
    private var problem: Problem? = null
    @Volatile var crossfadeMs = 0L
        private set

    /** The station that was playing when something outside Spyral paused Spotify (a call, an assistant, the card). */
    private var pausedStation: Int? = null

    init {
        // Spotify's states queue behind any running sequence, and are judged against the newest state then.
        player.onState = { run { stateChanged() } }
    }

    /** Builds every station's clock from the saved songs. `playLast` plays the last station heard. */
    fun start(playLast: Boolean) = run {
        stations.forEach { rebuild(it.uri) }
        val i = stations.indexOfFirst { it.uri == store.lastStation() }
        if (!playLast || i < 0 || !isAvailable(i)) return@run publish()
        tuneNow(i)
        // A Spotify that was closed takes a few seconds to wake up and may miss the first song: once more.
        if (mode == Mode.OFF && !spotifyReady && problem == null) tuneNow(i)
        // Closed for days it can take longer than both tries: when its song finally sounds, the radio takes it from there.
        if (mode == Mode.OFF && !spotifyReady && problem == null) {
            pausedStation = i
            publish()
        }
    }

    fun tune(station: Int) = run { tuneNow(station) }

    /**
     * The editor saved a new list. Stations that stay keep their clocks and the one sounding keeps
     * playing (only its place changes); if it was removed, Spotify is lowered and paused. New ones are read.
     */
    fun useStations(list: List<StationConfig>) = run {
        if (list.isEmpty()) return@run
        val sounding = current?.let { stations.getOrNull(it)?.uri }
        val paused = pausedStation?.let { stations.getOrNull(it)?.uri }
        stations = list
        // The numbers first: rebuild() reads `current`, and an old number may point past the new list's end.
        pausedStation = paused?.let { u -> list.indexOfFirst { it.uri == u }.takeIf { it >= 0 } }
        current = sounding?.let { u -> list.indexOfFirst { it.uri == u }.takeIf { it >= 0 } }
        if (sounding != null && current == null) {
            if (mode == Mode.PLAYING) ducked { player.pause() }
            mode = Mode.OFF
            lostWhilePlaying = false
        }
        val kept = list.mapTo(HashSet()) { it.uri }
        timelines.keys.retainAll(kept)
        sourceTracks.keys.retainAll(kept)
        unavailable.retainAll(kept)
        list.forEach { rebuild(it.uri) }
        publish()
        refresh(force = false)
    }

    /** What the station's clock says is playing now, for the screen's preview; null when it has no songs. Asks Spotify nothing. */
    fun nowOn(station: Int, done: (Track?) -> Unit) = run {
        val tl = timeline(station)?.takeIf { isAvailable(station) }
        done(tl?.let { it.track(it.at(now()).index) })
    }

    fun turnOff() = run {
        pausedStation = null
        if (mode == Mode.OFF) return@run
        ducked {
            player.pause()
        }
        mode = Mode.OFF
        current = null
        publish()
    }

    /**
     * Compares the stations with Spotify (only those older than a day, or all with `force`), one station
     * per step. Each step queues the next one only when it ends, so a station change or a song-end jump
     * asked meanwhile waits for one station, not for all of them (11 took 20 s on the phone). A new
     * refresh replaces one still running. `force` is «Actualizar»: the screens say it is working.
     */
    fun refresh(force: Boolean) = run {
        if (force) unavailable.clear()
        val round = ++refreshRound
        if (force) refreshing = true
        refreshStep(stations, 0, force, round)
    }

    private fun refreshStep(list: List<StationConfig>, i: Int, force: Boolean, round: Int) {
        if (round != refreshRound) return
        if (i >= list.size) {
            if (refreshing) {
                refreshing = false
                publish()
            }
            return
        }
        val station = list[i]
        when (library.refresh(listOf(station), token(), force)) {
            is Refresh.RateLimited -> problem = Problem.RATE_LIMITED
            Refresh.Offline -> problem = Problem.OFFLINE
            Refresh.Done, Refresh.Unauthorized ->
                if (problem == Problem.RATE_LIMITED || problem == Problem.OFFLINE) problem = null
        }
        rebuild(station.uri)
        publish()
        run { refreshStep(list, i + 1, force, round) }
    }

    /** Saves the sounding song in Me gusta. If it is already there it only says so; it never removes one. */
    fun likeCurrent() = run {
        if (mode != Mode.PLAYING) return@run
        val song = soundingTrack() ?: return@run
        if (player.isLiked(song.uri) == true) {
            liked = true
        } else if (player.like(song.uri)) {
            liked = player.isLiked(song.uri) ?: true
        }
        likedFor = song.uri
        publish()
    }

    /** Called about every 200 ms while playing: jumps to the station's next song as the current one ends. */
    fun onTick() = run {
        // Without the link a jump cannot work; reconnected() puts the station back in step.
        if (mode != Mode.PLAYING || problem == Problem.LOST || player.resting()) return@run
        val tl = currentTimeline() ?: return@run
        val t = now()
        // What is heard is Spotify's position (it can fall behind the clock while loading); the clock is the fallback.
        val s = player.state()?.takeIf { it.trackUri == tl.track(soundingIndex).uri && !it.paused && it.durationMs > 0 }
        val spotifyLeft = s?.let { it.durationMs - (it.positionMs + (t - it.atMs)) }
        val due = if (spotifyLeft != null) {
            spotifyLeft <= END_LEAD_MS + crossfadeMs
        } else {
            tl.at(t).index != soundingIndex || tl.msLeft(t) <= END_LEAD_MS + crossfadeMs
        }
        if (due && spotifyLeft != null) {
            // Spotify may have stalled without saying so: ask where it really is before cutting the song.
            val fresh = player.freshState()
                ?.takeIf { it.trackUri == tl.track(soundingIndex).uri && !it.paused && it.durationMs > 0 }
            val freshLeft = fresh?.let { it.durationMs - it.positionMs }
            if (freshLeft != null && freshLeft > END_LEAD_MS + crossfadeMs) {
                log("jump held: projected=$spotifyLeft real=$freshLeft")
                return@run
            }
        }
        if (due) {
            log("jump: clockLeft=${tl.msLeft(t)} spotifyLeft=$spotifyLeft crossfade=$crossfadeMs")
            jumpToNext(lower = false)
        }
    }

    /** The service tells the radio about connection problems (or null when they are over). */
    fun report(problem: Problem?) = run {
        if (problem == Problem.LOST && mode == Mode.PLAYING) lostWhilePlaying = true
        if (problem == Problem.LOST) spotifyReady = false
        this.problem = problem
        publish()
    }

    /**
     * After a reconnection, with the first state of the new link: a pause or another song means Off
     * (Spyral never fights back); the station's own songs out of step are tuned again. When the link
     * dropped while music played, a stopped or empty Spotify means Spotify was closed: the station
     * comes back by itself (user's choice, 2026-12-21). A pause seen before the drop already turned it Off.
     * `rested`: Spyral had let go on purpose. Then the station's own song is left alone, and if the link came
     * back after the song's end, whatever Spotify did next was not the person.
     */
    fun reconnected(rested: Boolean = false) = run {
        if (problem == Problem.LOST) problem = null
        val closed = lostWhilePlaying
        lostWhilePlaying = false
        val i = current
        val tl = currentTimeline()
        if (mode != Mode.PLAYING || i == null || tl == null) return@run publish()
        val s = player.waitForFreshState(3_000) ?: return@run if (closed) tuneNow(i) else publish()
        val songOver = rested && tl.at(now()).index != soundingIndex
        when {
            s.paused && (closed || songOver) -> return@run tuneNow(i)
            s.paused -> {
                mode = Mode.OFF
                pausedStation = i
                current = null
            }
            rested && s.trackUri == tl.track(soundingIndex).uri -> Unit
            songOver -> return@run tuneNow(i)
            tl.tracks.none { it.uri == s.trackUri } -> {
                mode = Mode.OFF
                current = null
            }
            else -> {
                val t = now()
                val here = tl.at(t)
                val position = s.positionMs + (t - s.atMs)
                val inStep = s.trackUri == tl.track(here.index).uri && abs(position - here.positionMs) < DRIFT_MS
                if (!inStep) return@run tuneNow(i)
            }
        }
        publish()
    }

    internal fun timeline(station: Int): Timeline? = stations.getOrNull(station)?.let { timelines[it.uri] }

    private fun tuneNow(i: Int, retried: Boolean = false, alreadyDucked: Boolean = false) {
        val uri = stations.getOrNull(i)?.uri ?: return
        val tl = timelines[uri]
        if (tl == null || uri in unavailable) {
            if (alreadyDucked) ducker.release()
            if (mode == Mode.TUNING) {
                mode = Mode.OFF
                current = null
            }
            return publish()
        }
        if (!online()) {
            // Without internet the jump would fail or land on a saved song: say so and leave the music as it is.
            if (alreadyDucked) ducker.release()
            if (mode == Mode.TUNING) {
                mode = Mode.OFF
                current = null
            }
            problem = Problem.OFFLINE
            return publish()
        }
        pausedStation = null
        var ducked = alreadyDucked
        try {
            mode = Mode.TUNING
            current = i
            publish()
            player.prepare()
            crossfadeMs = player.crossfadeMs()
            if (!ducked) {
                ducker.duck()
                ducked = true
            }
            player.pause()
            val start = tl.at(now())
            val near = tl.msLeft(now()) < NEAR_END_MS + crossfadeMs
            val chosen = playable(uri, tl, if (near) tl.indexAfter(start.index) else start.index)
            val track = tl.track(chosen)
            // A Spotify that just woke up refuses songs for a few seconds: that is not the station's fault.
            if (!player.playTrack(track.uri)) return fail(uri.takeIf { spotifyReady })
            val arrived = player.waitForTrack(track.uri, 5_000) ?: return fail(null)
            if (arrived.trackUri != track.uri) {
                // Spotify played another song than the one asked (the song may have left the playlist):
                // read the station again, once, and tune from the fresh list.
                player.pause()
                if (retried || !online()) return fail(uri)
                library.refresh(listOf(stations[i]), token(), force = true)
                rebuild(uri)
                ducked = false
                return tuneNow(i, retried = true, alreadyDucked = true)
            }
            player.pause()
            learn(uri, tl, arrived)
            val here = tl.at(now() + LEAD_MS)
            val target = if (here.index == chosen) here.positionMs else 0
            player.seek(target)
            player.waitForPosition(target, 3_000)
            val resumedAt = now()
            val playing = (player.resume() && player.waitForPlaying(3_000)) ||
                (player.resume() && player.waitForPlaying(3_000))
            if (!playing) return fail(null)
            ducker.release()
            ducked = false
            // The seek followed the clock; only a song started from 0 (instead of the old one's last seconds) moves it.
            if (here.index != chosen) tl.set(Spot(chosen, 0), resumedAt)
            soundingIndex = chosen
            store.saveLastStation(uri)
            spotifyReady = true
            mode = Mode.PLAYING
            if (problem == Problem.LOST || problem == Problem.OFFLINE) problem = null
            liked = player.isLiked(track.uri)
            likedFor = track.uri
            publish()
        } finally {
            if (ducked) ducker.release()
        }
    }

    /**
     * The current song ended (or Spotify moved on): goes to the station's next song, from its start. At a song end (`lower` false) Spotify is not lowered: the next song
     * starts from 0:00 anyway, and lowering cut the end short. When Spotify already moved on to a song that
     * is not the station's (`lower` true), it is lowered while Spyral jumps.
     */
    private fun jumpToNext(lower: Boolean) {
        val i = current ?: return
        val uri = stations[i].uri
        val tl = currentTimeline() ?: return
        val next = playable(uri, tl, tl.indexAfter(soundingIndex))
        val track = tl.track(next)
        var ducked = false
        try {
            if (lower) {
                ducker.duck()
                ducked = true
            }
            // A Spotify that just woke up refuses songs for a few seconds: that is not the station's fault.
            if (!player.playTrack(track.uri)) return fail(uri.takeIf { spotifyReady })
            val arrived = player.waitForTrack(track.uri, 5_000)
            if (arrived?.trackUri != track.uri) {
                // The full sequence finds the right song (staying low if it already is).
                val wasDucked = ducked
                ducked = false
                return tuneNow(i, alreadyDucked = wasDucked)
            }
            if (ducked) ducker.release()
            ducked = false
            // The clock counts from when the song really arrived, not from after the waits.
            tl.set(Spot(next, arrived.positionMs), arrived.atMs)
            soundingIndex = next
            learn(uri, tl, arrived)
            liked = player.isLiked(track.uri)
            likedFor = track.uri
            publish()
        } finally {
            if (ducked) ducker.release()
        }
    }

    /**
     * A new state from Spotify: the person paused, Spotify advanced, the person chose another song,
     * or Spotify resumed by itself after an outside pause (a call ended).
     */
    private fun stateChanged() {
        val s = player.state() ?: return
        if (mode == Mode.OFF) {
            val p = pausedStation ?: return
            val ours = timelines[stations[p].uri]?.tracks?.any { it.uri == s.trackUri } == true
            if (!s.paused && ours) tuneNow(p)
            return
        }
        if (mode != Mode.PLAYING) return
        val tl = currentTimeline() ?: return
        val sounding = tl.track(soundingIndex)
        if (s.paused) {
            // Spotify stops by itself at the end of a song played on its own (Autoplay off) when the jump
            // came late: that is the song ending, not the person pausing.
            val t = now()
            val atTheEnd = s.trackUri == sounding.uri &&
                ((s.durationMs > 0 && s.durationMs - s.positionMs <= PAUSED_AT_END_MS) || tl.at(t).index != soundingIndex)
            if (atTheEnd) return jumpToNext(lower = false)
            pausedStation = current
            mode = Mode.OFF
            current = null
            return publish()
        }
        if (s.trackUri == sounding.uri) return
        val t = now()
        val songIsEnding = tl.at(t).index != soundingIndex || tl.msLeft(t) <= AUTO_ADVANCE_MS + crossfadeMs
        if (songIsEnding) return jumpToNext(lower = true)
        // Far from the end: the person picked something else in Spotify. Spyral steps aside.
        mode = Mode.OFF
        current = null
        publish()
    }

    /** Spotify says how long the arrived song lasts: keep it, and fix the clock if the saved one was off. */
    private fun learn(uri: String, tl: Timeline, arrived: PlayState) {
        val saved = tl.tracks.firstOrNull { it.uri == arrived.trackUri } ?: return
        if (arrived.durationMs <= 0) return
        if (!saved.estimated && abs(saved.durationMs - arrived.durationMs) < SAME_DURATION_MS) return
        library.learn(arrived.trackUri, arrived.durationMs)
        tl.fixDuration(arrived.trackUri, arrived.durationMs, now())
        sourceTracks[uri] = library.cached(uri)
    }

    /**
     * A sequence could not finish: Spotify is paused and the radio is Off. Without a link it says
     * «Reconectando…»; with a working link, `station` (when given) is the one that refused and is left out.
     */
    private fun fail(station: String?) {
        player.pause()
        when {
            !player.connected() -> problem = Problem.LOST
            // Without internet no station is to blame.
            !online() -> problem = Problem.OFFLINE
            station != null -> unavailable += station
        }
        mode = Mode.OFF
        current = null
        publish()
    }

    /** Runs `block` with Spotify lowered, and always lets it rise again. */
    private fun ducked(block: () -> Unit) {
        ducker.duck()
        try {
            block()
        } finally {
            ducker.release()
        }
    }

    /** The first song from `index` on that is still in the playlist (one that left it keeps its time, but is never played). */
    private fun playable(uri: String, tl: Timeline, index: Int): Int {
        val inPlaylist = library.cached(uri).mapTo(HashSet()) { it.uri }
        var k = index
        repeat(tl.tracks.size) {
            if (tl.track(k).uri in inPlaylist) return k
            k = tl.indexAfter(k)
        }
        return index
    }

    /** Updates a station's clock when its saved songs changed; the sounding song goes on. */
    private fun rebuild(uri: String) {
        val tracks = library.cached(uri)
        val old = timelines[uri]
        if (old != null && sourceTracks[uri] == tracks) return
        if (old != null && sameSongs(sourceTracks[uri], tracks)) {
            // Only durations changed (Spotify said the real ones): fix them, keep the order.
            val t = now()
            tracks.forEach { new -> if (old.tracks.any { it.uri == new.uri && it.durationMs != new.durationMs }) old.fixDuration(new.uri, new.durationMs, t) }
            sourceTracks[uri] = tracks
            return
        }
        sourceTracks[uri] = tracks
        val t = now()
        val sounding = mode == Mode.PLAYING && current?.let { stations[it].uri } == uri
        val keep = old != null && (sounding || tracks.any { it.uri == old.track(old.at(t).index).uri })
        val fresh = if (keep && old != null) old.withSongs(tracks, t, random) else Timeline.startRandom(tracks, t, random)
        if (fresh == null) timelines.remove(uri) else timelines[uri] = fresh
        if (sounding && fresh != null && old != null) {
            soundingIndex = fresh.at(t).index
        }
    }

    private fun sameSongs(a: List<Track>?, b: List<Track>) =
        a != null && a.map { it.uri to it.playlistIndex } == b.map { it.uri to it.playlistIndex }

    private fun isAvailable(i: Int) = stations[i].uri.let { timelines.containsKey(it) && it !in unavailable }

    private fun currentTimeline(): Timeline? = current?.let { timelines[stations[it].uri] }

    private fun soundingTrack(): Track? = currentTimeline()?.track(soundingIndex)

    private fun publish() {
        val state = player.state()
        onSnapshot?.invoke(
            Snapshot(
                stations = stations,
                available = stations.indices.map { isAvailable(it) },
                current = current,
                mode = mode,
                playing = state,
                liked = liked.takeIf { mode == Mode.PLAYING && state != null && state.trackUri == likedFor },
                problem = problem,
                refreshing = refreshing,
                waiting = mode == Mode.OFF && pausedStation != null,
            ),
        )
    }

    private companion object {
        /** How long before the end (by Spotify's position) the jump starts: the check and the jump take 0.1–0.3 s, and the tick comes every 0.2 s. */
        const val END_LEAD_MS = 500L

        /** A pause this close to the end of the sounding song is Spotify stopping at its end. */
        const val PAUSED_AT_END_MS = 1_500L

        /** Spotify takes about this long to sound after resume; the seek aims that far ahead. */
        const val LEAD_MS = 150L

        /** Tuning closer than this to a song's end plays the next song instead. */
        const val NEAR_END_MS = 2_000L

        /** A song change this close to the end (plus Crossfade) is Spotify advancing on its own, not the person. */
        const val AUTO_ADVANCE_MS = 3_000L

        /** Durations closer than this are the same song length (the Web API and the app round differently). */
        const val SAME_DURATION_MS = 1_000L

        /** Further than this from the clock after a reconnection, the station is tuned again. */
        const val DRIFT_MS = 3_000L
    }
}
