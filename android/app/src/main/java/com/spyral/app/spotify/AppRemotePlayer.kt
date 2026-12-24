package com.spyral.app.spotify

import android.os.SystemClock
import android.graphics.Bitmap
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.PlayerState
import com.spotify.protocol.types.Repeat
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** [Player] on top of Spotify App Remote. `attach` swaps in a new connection after a reconnect. */
class AppRemotePlayer : Player {
    /** How many states the subscription has sent: tells a fresh answer whether news came meanwhile. */
    private var events = 0L
    @Volatile private var remote: SpotifyAppRemote? = null
    private val lock = Object()
    private var latest: PlayState? = null
    private var commandAt = 0L
    private var attachedAt = 0L

    /** The song sounding when the last command was sent, to tell a real arrival from a late old event. */
    private var trackAtCommand: String? = null

    @Volatile private var resting = false

    override var onState: ((PlayState) -> Unit)? = null

    override fun resting() = resting

    /** Lets go of Spotify, which keeps playing: the last state stays, so the screens still know the song. */
    fun rest() {
        resting = true
        remote = null
    }

    fun attach(r: SpotifyAppRemote?) {
        val rested = resting && r != null
        remote = r
        resting = false
        // States from an older link are not to be trusted after a reconnection.
        synchronized(lock) {
            if (!rested) latest = null
            attachedAt = SystemClock.elapsedRealtime()
        }
        r ?: return
        r.playerApi.subscribeToPlayerState().setEventCallback { s -> received(s) }
    }

    private fun received(s: PlayerState) {
        val state = toPlayState(s) ?: return
        val before = synchronized(lock) { latest }
        if (before?.trackUri != state.trackUri || before.paused != state.paused) {
            android.util.Log.i("Spyral", "spotify: ${state.name} paused=${state.paused} at=${state.positionMs} length=${state.durationMs}")
        }
        synchronized(lock) {
            latest = state
            events++
            lock.notifyAll()
        }
        onState?.invoke(state)
    }

    override fun freshState(): PlayState? {
        val asked = synchronized(lock) { events }
        val state = toPlayState(call { it.playerApi.playerState } ?: return null) ?: return null
        synchronized(lock) {
            // Only a newer answer replaces what the subscription already said: if Spotify sent news while
            // this question travelled (a pause, another song), that news is newer and stays.
            if (events == asked && latest?.trackUri == state.trackUri) latest = state
            return latest?.takeIf { events != asked } ?: state
        }
    }

    private fun toPlayState(s: PlayerState): PlayState? {
        val t = s.track ?: return null
        return PlayState(
            trackUri = t.uri ?: return null,
            name = t.name ?: "",
            artist = t.artist?.name ?: "",
            imageId = t.imageUri?.raw,
            durationMs = t.duration,
            positionMs = s.playbackPosition,
            paused = s.isPaused,
            atMs = SystemClock.elapsedRealtime(),
        )
    }

    private fun <T> call(make: (SpotifyAppRemote) -> CallResult<T>): T? {
        val r = remote?.takeIf { it.isConnected } ?: return null
        return try {
            val res = make(r).await(6, TimeUnit.SECONDS)
            if (res.isSuccessful) res.data else null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Commands answer with an empty item; success is "not null". */
    private fun <T> command(make: (SpotifyAppRemote) -> CallResult<T>): Boolean {
        synchronized(lock) {
            commandAt = SystemClock.elapsedRealtime()
            trackAtCommand = latest?.trackUri
        }
        return call(make) != null
    }

    override fun prepare(): Boolean =
        command { it.playerApi.setShuffle(false) } && command { it.playerApi.setRepeat(Repeat.OFF) }

    override fun playTrack(trackUri: String) = command { it.playerApi.play(trackUri) }

    override fun pause() = command { it.playerApi.pause() }
    override fun resume() = command { it.playerApi.resume() }
    override fun seek(ms: Long) = command { it.playerApi.seekTo(ms) }
    override fun state(): PlayState? = synchronized(lock) { latest }

    /** Waits for a state that arrived after the last command and matches; returns it, or null on timeout. */
    private fun waitFor(timeoutMs: Long, match: (PlayState) -> Boolean): PlayState? {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        synchronized(lock) {
            while (true) {
                val s = latest
                if (s != null && s.atMs >= commandAt && match(s)) return s
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) return null
                lock.wait(left)
            }
        }
    }

    override fun waitForTrack(uri: String, timeoutMs: Long): PlayState? {
        waitFor(timeoutMs) { it.trackUri == uri }?.let { return it }
        // Timed out: report another song only if one really arrived (not a late event of the old one).
        return synchronized(lock) { latest?.takeIf { it.atMs >= commandAt && it.trackUri != trackAtCommand } }
    }

    override fun waitForPosition(ms: Long, timeoutMs: Long) =
        waitFor(timeoutMs) { abs(it.positionMs - ms) < 2_000 } != null

    override fun waitForPlaying(timeoutMs: Long) = waitFor(timeoutMs) { !it.paused } != null

    override fun connected() = remote?.isConnected == true

    override fun crossfadeMs(): Long {
        val c = call { it.playerApi.crossfadeState } ?: return 0
        if (!c.isEnabled) return 0
        // The SDK does not say the unit; a small number is seconds.
        return if (c.duration < 100) c.duration * 1000L else c.duration.toLong()
    }

    override fun waitForFreshState(timeoutMs: Long): PlayState? {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        synchronized(lock) {
            while (true) {
                latest?.takeIf { it.atMs >= attachedAt }?.let { return it }
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) return null
                lock.wait(left)
            }
        }
    }

    override fun isLiked(uri: String): Boolean? = call { it.userApi.getLibraryState(uri) }?.isAdded

    override fun like(uri: String): Boolean = call { it.userApi.addToLibrary(uri) } != null

    /** A song's cover, small (the bar shows it at 44 dp). Waits for Spotify: call it off the main thread. */
    /** A song cover at MEDIUM size: THUMBNAIL looked blurry both in the edge bar and on the screen. */
    fun songImage(imageId: String): Bitmap? = call { it.imagesApi.getImage(ImageUri(imageId), Image.Dimension.MEDIUM) }
}
