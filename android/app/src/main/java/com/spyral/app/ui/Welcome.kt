package com.spyral.app.ui

import java.security.MessageDigest

/** The welcome's steps, in the order they are shown. */
enum class Step { CLIENT_ID, SPOTIFY, OVERLAY, NOTIFICATIONS, BATTERY }

/** What the phone and Spotify say now. `xiaomi`: the battery advice is shown (it cannot be checked). */
data class SetupState(
    val clientId: Boolean,
    val spotify: Boolean,
    val overlay: Boolean,
    val notifications: Boolean,
    val xiaomi: Boolean,
)

/** Without these Spyral cannot play or show its bar; the others are advice. */
private val REQUIRED = setOf(Step.CLIENT_ID, Step.SPOTIFY, Step.OVERLAY)

fun isRequired(step: Step) = step in REQUIRED

/** The steps still to do (the battery one, on Xiaomi, is always shown: Android does not say if it was done). */
fun missing(s: SetupState): List<Step> = buildList {
    if (!s.clientId) add(Step.CLIENT_ID)
    // Without a Client ID there is nothing to ask Spotify for yet.
    if (!s.clientId || !s.spotify) add(Step.SPOTIFY)
    if (!s.overlay) add(Step.OVERLAY)
    if (!s.notifications) add(Step.NOTIFICATIONS)
    if (s.xiaomi) add(Step.BATTERY)
}

fun firstRequired(s: SetupState): Step? = missing(s).firstOrNull(::isRequired)

fun ready(s: SetupState) = firstRequired(s) == null

/** The SHA-1 the Spotify dashboard asks for: pairs of capital hex digits joined by colons. */
fun fingerprint(certificate: ByteArray): String =
    MessageDigest.getInstance("SHA-1").digest(certificate).joinToString(":") { "%02X".format(it) }

/** A Client ID shown short, enough to recognize it: «1a2b…9z0y». */
fun shortId(id: String): String = if (id.length <= 10) id else id.take(4) + "…" + id.takeLast(4)

/**
 * Step 1 stays open (field and dashboard data) without a Client ID, when Spotify refused the sign-in
 * (a mistyped ID or a missing fingerprint is the usual cause) and when «Cambiar Client ID» opened it.
 */
fun clientStepOpen(clientId: Boolean, spotifyRefused: Boolean, fromSettings: Boolean) =
    !clientId || spotifyRefused || fromSettings

private val CLIENT_ID = Regex("^[0-9a-fA-F]{32}$")

/** What is wrong with a typed Client ID, or null when it looks like one (Spotify's are 32 hex characters). */
fun clientIdProblem(id: String): String? =
    if (CLIENT_ID.matches(id.trim())) null else "Un Client ID tiene 32 letras y números (0-9 y a-f). Revisa que esté completo."

/**
 * Spotify's sign-in screen opens over Spyral, so it is asked only when needed: until Spotify said yes once
 * (App Remote's permission), and later only when new songs need their real length and the pass ran out.
 */
fun shouldAskSpotify(clientId: String, allowedBefore: Boolean, hasPass: Boolean, wantsPass: Boolean): Boolean =
    clientId.isNotBlank() && (!allowedBefore || (wantsPass && !hasPass))

/** One step of the dashboard guide: what to do, and the values to copy at that moment (label to value). */
data class GuideStep(val text: String, val copies: List<Pair<String, String>> = emptyList())

const val DASHBOARD_URL = "https://developer.spotify.com/dashboard"

/**
 * How to make the person's own app in Spotify's panel, as the panel looks today (December 2026). The panel
 * is in English, so its buttons and fields are named exactly as it shows them, between «».
 */
fun dashboardGuide(info: WelcomeInfo): List<GuideStep> = listOf(
    GuideStep("Abre el panel de Spotify para desarrolladores e inicia sesión con tu cuenta de Spotify. Es más cómodo en un computador: puedes enviarte estos datos."),
    GuideStep("Toca «Create app». En «App name» escribe Spyral y en «App description» algo como «Mi radio». «Website» puede quedar vacío."),
    GuideStep("En «Redirect URIs» pega esta dirección y toca «Add»:", listOf("Dirección (Redirect URI)" to info.redirect)),
    GuideStep("Marca la casilla «I understand and agree…» y toca «Save». Se abre la página de tu app."),
    GuideStep(
        "Junto a «App details» toca «Edit» y baja hasta «Android packages». Pega el paquete en «Package name" +
            (if (info.sha1 != null) "» y la huella en «Package SHA1 fingerprint»" else "» (la huella no se pudo leer en este teléfono)") +
            ", toca «Add» y luego «Save», al final de la página.",
        listOfNotNull("Paquete (Package name)" to info.packageName, info.sha1?.let { "Huella (Package SHA1 fingerprint)" to it }),
    ),
    GuideStep("Arriba, en «Client ID», copia el código de 32 letras y números y pégalo aquí:"),
)

/** The values for the panel, to send to a computer (WhatsApp, email…). Nothing private: these are public. */
fun setupShareText(info: WelcomeInfo): String = buildString {
    appendLine("Spyral · datos para el panel de Spotify ($DASHBOARD_URL)")
    appendLine("Redirect URIs: ${info.redirect}")
    appendLine("Android packages · Package name: ${info.packageName}")
    info.sha1?.let { appendLine("Android packages · Package SHA1 fingerprint: $it") }
}.trimEnd()
