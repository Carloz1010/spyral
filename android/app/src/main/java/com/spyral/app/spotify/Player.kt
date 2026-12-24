package com.spyral.app.spotify

/** What Spotify is playing, as App Remote reported it. `atMs` is the elapsedRealtime when it arrived. */
data class PlayState(
    val trackUri: String,
    val name: String,
    val artist: String,
    val imageId: String?,
    val durationMs: Long,
    val positionMs: Long,
    val paused: Boolean,
    val atMs: Long,
)

/** Why the radio cannot play right now. */
enum class Problem { NO_CLIENT_ID, NOT_INSTALLED, NO_PREMIUM, NO_PERMISSION, OFFLINE, LOST, RATE_LIMITED }

/**
 * The Spotify app, seen by the radio. Every call blocks (it runs on the radio's worker thread)
 * and returns false / null when it failed or Spotify is not connected.
 */
interface Player {
    /** True while Spyral let go of Spotify on purpose, in the middle of a song (see `needsLink`). */
    fun resting(): Boolean = false

    /**
     * Shuffle and repeat off. With songs played on their own, "repeat" would replay the same song if a jump
     * came late; without it Spotify moves to another song, which Spyral notices and corrects.
     */
    fun prepare(): Boolean

    /**
     * Plays one song on its own, from 0:00. Not inside its playlist: there Spotify's Automix trims song ends
     * (5–19 s, measured) and reports the trimmed length; a song on its own plays and reports whole.
     */
    fun playTrack(trackUri: String): Boolean
    fun pause(): Boolean
    fun resume(): Boolean
    fun seek(ms: Long): Boolean
    fun state(): PlayState?

    /** Waits for `uri` to sound after the last jump. On timeout returns the latest state since then (maybe another song), or null. */
    fun waitForTrack(uri: String, timeoutMs: Long): PlayState?
    fun waitForPosition(ms: Long, timeoutMs: Long): Boolean
    fun waitForPlaying(timeoutMs: Long): Boolean

    /** Null when Spotify could not say. */
    fun isLiked(uri: String): Boolean?
    fun like(uri: String): Boolean

    /**
     * Asks Spotify where it is right now. Its news only come when something changes, so a stall while
     * loading goes unannounced; this is the check before trusting a projected position.
     */
    fun freshState(): PlayState?

    /** True while the link with the Spotify app works. */
    fun connected(): Boolean

    /** Spotify's Crossfade length in ms (0 when it is off): Spotify starts the next song that early. */
    fun crossfadeMs(): Long

    /** After a reconnection: waits for the first state Spotify sends on the new link (null on timeout). */
    fun waitForFreshState(timeoutMs: Long): PlayState?

    /** Every new state from Spotify (called on any thread). */
    var onState: ((PlayState) -> Unit)?
}

/** Lowers only Spotify for a moment, through Android's audio focus; never the phone's volume. */
interface Ducker {
    /** Blocks about 400 ms, while Android lowers Spotify. False if Android refused. */
    fun duck(): Boolean

    /** Waits a moment and lets Spotify rise again. */
    fun release()
}
