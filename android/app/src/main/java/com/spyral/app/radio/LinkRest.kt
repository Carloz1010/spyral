package com.spyral.app.radio

/** The link comes back this long before the song ends (plus Crossfade): connecting takes about 1 s. */
const val BACK_BEFORE_END_MS = 8_000L

/**
 * True while Spyral must hold its link with Spotify. Spotify shows a second, empty notification during the
 * whole link, so Spyral lets go of it in the middle of a song, when nobody is looking (`watching`: Spyral's
 * screen or the bar's menu open) and no step is running (`busy`). Spotify goes on playing by itself.
 */
fun needsLink(s: Snapshot?, now: Long, crossfadeMs: Long, watching: Boolean, busy: Boolean): Boolean {
    if (s == null || watching || busy || s.refreshing || s.mode == Mode.TUNING) return true
    if (s.mode == Mode.OFF) return false
    val song = s.playing?.takeIf { it.durationMs > 0 } ?: return true
    val left = song.durationMs - (song.positionMs + (now - song.atMs))
    return left <= BACK_BEFORE_END_MS + crossfadeMs
}

/**
 * Without the link Spyral does not see a pause, but Android says when the phone's music starts or stops
 * (never whose it is). True when that may be Spotify pausing, or coming back after a pause.
 */
fun soundChangeMatters(s: Snapshot, sounding: Boolean): Boolean =
    if (sounding) s.mode == Mode.OFF && s.waiting else s.mode == Mode.PLAYING
