package com.spyral.app.ui

import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.spotify.Problem

/** The words the screens show, in one place so the app's screen and the edge bar always say the same. */
object Texts {
    const val OFF = "Radio apagada"

    fun problem(p: Problem): String = when (p) {
            Problem.NO_CLIENT_ID -> "Falta el Client ID"
            Problem.NOT_INSTALLED -> "Instala Spotify"
            Problem.NO_PREMIUM -> "Spyral necesita Spotify Premium"
            Problem.NO_PERMISSION -> "Falta el permiso de Spotify"
            Problem.OFFLINE -> "Sin internet"
            Problem.LOST -> "Reconectando con Spotify…"
            Problem.RATE_LIMITED -> "Spotify pide esperar un momento"
    }

    /**
     * What the welcome says after Spotify's sign-in did not give the permission. `type` is the answer's
     * type (EMPTY: closed without answering) and `error` Spotify's own words, matched loosely because
     * Spotify does not document them.
     */
    fun signInMessage(type: String, error: String?): String {
        val e = error?.lowercase() ?: ""
        return when {
            type == "EMPTY" || error.isNullOrBlank() -> "Spotify se cerró sin dar el permiso. Toca «Dar permiso a Spotify» para intentarlo otra vez."
            "denied" in e -> "En Spotify rechazaste el permiso. Toca «Dar permiso a Spotify» y elige «Aceptar»."
            "redirect" in e -> "Spotify no encuentra la dirección spyral://callback: agrégala en «Redirect URIs» (paso 3 de la guía) y toca «Save»."
            "fingerprint" in e || "package" in e || "app_id" in e || "signature" in e ->
                "Spotify no reconoce esta app: revisa el paquete y la huella en «Android packages» (paso 5 de la guía) y toca «Save»."
            "client" in e -> "Spotify no reconoce ese Client ID. Cópialo otra vez desde «Client ID» en la página de tu app."
            else -> "Spotify no dio el permiso ($error). Revisa el Client ID, la dirección y la huella de la guía."
        }
    }

    /** What the station in the center of the covers is doing, next to its name (like the PC strip). */
    fun stateLine(s: Snapshot, center: Int, live: Boolean): String = when {
        center == s.current && s.mode == Mode.PLAYING ->
            notice(s)?.let { "Sonando · $it" } ?: "Sonando"
        center == s.current && s.mode == Mode.TUNING -> "Sintonizando…"
        s.available.getOrNull(center) == false -> "No disponible"
        live -> "Detente para escuchar"
        else -> "Toca la portada para escuchar"
    }

    /**
     * What the song row says instead of a song, or null when it shows the song that sounds. While a song
     * still sounds it stays shown (cover, artist and Spotify logo) and a problem goes next to the station.
     */
    fun insteadOfSong(s: Snapshot): String? = when {
        s.mode == Mode.PLAYING && s.playing != null -> null
        s.mode == Mode.OFF -> s.problem?.takeIf { it != Problem.RATE_LIMITED }?.let { problem(it) } ?: OFF
        notice(s) != null -> notice(s)
        else -> "Sintonizando…"
    }

    /** A problem worth telling while music plays; Spotify asking to wait does not stop anything. */
    fun notice(s: Snapshot): String? = s.problem?.takeIf { it != Problem.RATE_LIMITED }?.let { problem(it) }

    /** «Actualizar» compares 11 stations in about 20 s: the button says it is working meanwhile. */
    fun refreshLabel(s: Snapshot): String = if (s.refreshing) "Actualizando…" else "Actualizar"
}
