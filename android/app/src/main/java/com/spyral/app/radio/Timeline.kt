package com.spyral.app.radio

import kotlin.random.Random

/** One song of a station. `playlistIndex` is its place in Spotify's playlist order (what a jump needs). */
data class Track(
    val uri: String,
    val name: String,
    val artist: String,
    val durationMs: Long,
    val playlistIndex: Int,
    /** True while the duration is Spyral's guess (Spotify did not say yet). */
    val estimated: Boolean = false,
    /** The song cover's id for App Remote's ImagesApi; null in stations saved before phase 3. */
    val imageId: String? = null,
)

/** A place inside a station: which song (in the station's own shuffled order) and how far into it. */
data class Spot(val index: Int, val positionMs: Long)

/**
 * The "real radio" clock, ported from src-tauri/src/clock.rs: every station keeps advancing,
 * whether or not it is being heard. It stores one known point ("at `anchorMs` the station was at
 * `spot`") and computes everything else. Times are elapsedRealtime milliseconds, always passed in.
 * `tracks` is never empty and no track has zero duration.
 */
class Timeline private constructor(
    tracks: List<Track>,
    private var spot: Spot,
    private var anchorMs: Long,
) {
    var tracks: List<Track> = tracks
        private set

    companion object {
        /** Shuffles the songs and starts at a random song and second. Null without playable songs. */
        fun startRandom(tracks: List<Track>, nowMs: Long, random: Random = Random.Default): Timeline? {
            val playable = tracks.filter { it.durationMs > 0 }.shuffled(random)
            val first = playable.firstOrNull() ?: return null
            return Timeline(playable, Spot(0, random.nextLong(first.durationMs)), nowMs)
        }

        /** A timeline in a known state, for tests. */
        internal fun fixed(tracks: List<Track>, spot: Spot, anchorMs: Long) = Timeline(tracks, spot, anchorMs)
    }

    /** The same station after its playlist changed: the sounding song goes on, even if it left the list. */
    fun withSongs(tracks: List<Track>, nowMs: Long, random: Random = Random.Default): Timeline? {
        val fresh = startRandom(tracks, nowMs, random) ?: return null
        val here = at(nowMs)
        val song = track(here.index)
        val place = fresh.tracks.indexOfFirst { it.uri == song.uri }
        val list = if (place >= 0) fresh.tracks else fresh.tracks + song
        val index = if (place >= 0) place else list.size - 1
        return Timeline(list, Spot(index, here.positionMs), nowMs)
    }

    /** Where the station is at `nowMs`. After the last song it starts over. */
    fun at(nowMs: Long): Spot {
        val elapsed = (nowMs - anchorMs).coerceAtLeast(0)
        val lap = tracks.sumOf { it.durationMs }
        var index = spot.index
        var left = (spot.positionMs + elapsed) % lap
        while (true) {
            val duration = tracks[index].durationMs
            if (left < duration) return Spot(index, left)
            left -= duration
            index = indexAfter(index)
        }
    }

    fun track(index: Int): Track = tracks[index % tracks.size]

    fun indexAfter(index: Int): Int = (index + 1) % tracks.size

    /** Corrects the clock to what is really sounding. */
    fun set(spot: Spot, nowMs: Long) {
        this.spot = spot
        anchorMs = nowMs
    }

    /** A song's real duration became known: the station stays where it is, inside the song. */
    fun fixDuration(uri: String, durationMs: Long, nowMs: Long) {
        if (durationMs <= 0) return
        val here = at(nowMs)
        tracks = tracks.map { if (it.uri == uri) it.copy(durationMs = durationMs, estimated = false) else it }
        val length = track(here.index).durationMs
        set(Spot(here.index, here.positionMs % length), nowMs)
    }

    /** Milliseconds until the song sounding at `nowMs` ends. */
    fun msLeft(nowMs: Long): Long {
        val here = at(nowMs)
        return track(here.index).durationMs - here.positionMs
    }
}
