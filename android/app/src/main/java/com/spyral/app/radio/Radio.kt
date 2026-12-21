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
) {
    var onSnapshot: ((Snapshot) -> Unit)? = null

    private val stations = store.stations()
    private val timelines = mutableMapOf<String, Timeline>()
    private val sourceTracks = mutableMapOf<String, List<Track>>()
    private val unavailable = mutableSetOf<String>()
    private var current: Int? = null
    private var mode = Mode.OFF
    private var soundingIndex = 0
    private var liked: Boolean? = null
    private var problem: Problem? = null
    private var crossfadeMs = 0L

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
        if (playLast && i >= 0 && isAvailable(i)) tuneNow(i) else publish()
    }

    fun tune(station: Int) = run { tuneNow(station) }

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
     * per step, so the song-end jumps queued in between are not held up.
     */
    fun refresh(force: Boolean) {
        if (force) run { unavailable.clear() }
        for (station in stations) run {
            when (library.refresh(listOf(station), token(), force)) {
                is Refresh.RateLimited -> problem = Problem.RATE_LIMITED
                Refresh.Offline -> problem = Problem.OFFLINE
                Refresh.Done, Refresh.Unauthorized ->
                    if (problem == Problem.RATE_LIMITED || problem == Problem.OFFLINE) problem = null
            }
            rebuild(station.uri)
            publish()
        }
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
        publish()
    }

    /** Called about every 200 ms while playing: jumps to the station's next song as the current one ends. */
    fun onTick() = run {
        // Without the link a jump cannot work; reconnected() puts the station back in step.
        if (mode != Mode.PLAYING || problem == Problem.LOST) return@run
        val tl = currentTimeline() ?: return@run
        val t = now()
        if (tl.at(t).index != soundingIndex || tl.msLeft(t) <= END_LEAD_MS + crossfadeMs) jumpToNext()
    }

    /** The service tells the radio about connection problems (or null when they are over). */
    fun report(problem: Problem?) = run {
        this.problem = problem
        publish()
    }

    /**
     * After a reconnection, with the first state of the new link: a pause or another song means Off
     * (Spyral never fights back); the station's own songs out of step are tuned again.
     */
    fun reconnected() = run {
        if (problem == Problem.LOST) problem = null
        val i = current
        val tl = currentTimeline()
        if (mode != Mode.PLAYING || i == null || tl == null) return@run publish()
        val s = player.waitForFreshState(3_000) ?: return@run publish()
        when {
            s.paused -> {
                mode = Mode.OFF
                pausedStation = i
                current = null
            }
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
            if (!player.skipTo(uri, track.playlistIndex)) return fail(uri)
            val arrived = player.waitForTrack(track.uri, 5_000) ?: return fail(null)
            if (arrived.trackUri != track.uri) {
                // Spotify's playlist order changed since it was saved: read it again, once.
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
            mode = Mode.PLAYING
            if (problem == Problem.LOST || problem == Problem.OFFLINE) problem = null
            liked = player.isLiked(track.uri)
            publish()
        } finally {
            if (ducked) ducker.release()
        }
    }

    /** The current song ended (or Spotify moved on): go to the station's next song, from its start. */
    private fun jumpToNext() {
        val i = current ?: return
        val uri = stations[i].uri
        val tl = currentTimeline() ?: return
        val next = playable(uri, tl, tl.indexAfter(soundingIndex))
        val track = tl.track(next)
        var ducked = false
        try {
            ducker.duck()
            ducked = true
            if (!player.skipTo(uri, track.playlistIndex)) return fail(uri)
            val arrived = player.waitForTrack(track.uri, 5_000)
            if (arrived?.trackUri != track.uri) {
                // Stay low while the full sequence finds the right song.
                ducked = false
                return tuneNow(i, alreadyDucked = true)
            }
            ducker.release()
            ducked = false
            // The clock counts from when the song really arrived, not from after the waits.
            tl.set(Spot(next, arrived.positionMs), arrived.atMs)
            soundingIndex = next
            learn(uri, tl, arrived)
            liked = player.isLiked(track.uri)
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
            pausedStation = current
            mode = Mode.OFF
            current = null
            return publish()
        }
        if (s.trackUri == sounding.uri) return
        val t = now()
        val songIsEnding = tl.at(t).index != soundingIndex || tl.msLeft(t) <= AUTO_ADVANCE_MS + crossfadeMs
        if (songIsEnding) return jumpToNext()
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
        onSnapshot?.invoke(
            Snapshot(
                stations = stations,
                available = stations.indices.map { isAvailable(it) },
                current = current,
                mode = mode,
                playing = player.state(),
                liked = liked.takeIf { mode == Mode.PLAYING },
                problem = problem,
            ),
        )
    }

    private companion object {
        /** How long before a song's end the jump to the next one starts (the duck itself takes 400 ms). Tuned on the phone. */
        const val END_LEAD_MS = 400L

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
