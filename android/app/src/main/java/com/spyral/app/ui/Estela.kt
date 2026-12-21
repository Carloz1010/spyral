package com.spyral.app.ui

import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.spotify.PlayState

/** The words and numbers of Spyral's main screen («Estela», like the PC window). Null = no snapshot yet. */
object Estela {
    /** The red line over the song, next to the small spiral. */
    fun label(s: Snapshot?): String {
        val station = s?.current?.let { s.stations.getOrNull(it)?.name }
        return when {
            s == null || station == null -> "Spyral"
            s.mode == Mode.PLAYING -> "Sonando · $station"
            s.mode == Mode.TUNING -> "Sintonizando · $station"
            else -> "Spyral"
        }
    }

    /** The big line: the song, the station that is coming, or that the radio is off. */
    fun title(s: Snapshot?): String = when {
        s == null -> "Conectando con Spotify…"
        s.mode == Mode.PLAYING && s.playing != null -> s.playing.name
        s.mode == Mode.OFF -> Texts.OFF
        else -> s.current?.let { s.stations.getOrNull(it)?.name } ?: "Sintonizando…"
    }

    fun subtitle(s: Snapshot?): String? = when {
        s == null -> null
        s.mode == Mode.PLAYING && s.playing != null -> s.playing.artist
        s.mode == Mode.OFF -> "Elige una estación."
        else -> "Entrando en la canción que suena ahora."
    }

    /** A problem worth telling, under the song; Spotify asking to wait stops nothing, so it is not said. */
    fun notice(s: Snapshot?): String? = s?.let { Texts.notice(it) }

    /** How far the song is, 0..1, moving with the clock while it plays (the bar is only to look at). */
    fun progress(p: PlayState?, nowMs: Long): Float {
        if (p == null || p.durationMs <= 0) return 0f
        val at = if (p.paused) p.positionMs else p.positionMs + (nowMs - p.atMs)
        return (at.toFloat() / p.durationMs).coerceIn(0f, 1f)
    }

    /** «Encender · última estación»: the last one heard if it can play, else the first that can. */
    fun powerOnStation(s: Snapshot, lastUri: String?): Int? {
        val last = s.stations.indexOfFirst { it.uri == lastUri }
        if (last >= 0 && s.available.getOrElse(last) { false }) return last
        return s.available.indexOfFirst { it }.takeIf { it >= 0 }
    }
}
