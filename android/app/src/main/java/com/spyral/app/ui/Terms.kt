package com.spyral.app.ui

private val DATE_LINE = Regex("^Última actualización:\\s*(.+?)\\s*$", RegexOption.MULTILINE)

/**
 * The agreement's version: its «Última actualización:» date. A new date asks the person to accept again.
 * Without a date line the text itself is the version, so a broken file still asks instead of skipping.
 */
fun termsVersion(text: String): String {
    val shown = shownTerms(text)
    return DATE_LINE.find(shown)?.groupValues?.get(1) ?: "texto ${shown.hashCode()}"
}

fun mustAccept(accepted: String?, current: String): Boolean = accepted != current

/** The text as shown: without the byte order mark the PC installer needs, and with plain line ends. */
fun shownTerms(text: String): String = text.removePrefix("\uFEFF").replace("\r\n", "\n").trim()
