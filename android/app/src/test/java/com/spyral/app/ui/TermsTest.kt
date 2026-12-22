package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TermsTest {
    @Test
    fun theVersionIsTheLastUpdateDate() {
        val text = "\uFEFFSPYRAL: ACUERDO\r\nÚltima actualización: 21 de diciembre de 2026\r\n\r\nSpyral es..."
        assertEquals("21 de diciembre de 2026", termsVersion(text))
    }

    @Test
    fun aTextWithoutADateStillHasAVersionThatFollowsTheText() {
        // Losing the date line must never stop Spyral from asking: the text itself becomes the version.
        val one = termsVersion("SPYRAL\nsin fecha")
        assertTrue(one != null && one != termsVersion("SPYRAL\nsin fecha, cambiado"))
        assertEquals(one, termsVersion("\uFEFFSPYRAL\r\nsin fecha"))
    }

    @Test
    fun theRepositoryAgreementHasAVersion() {
        // The file the PC installer shows is the one the app shows: it must keep its date line.
        assertTrue(termsVersion(File("../../src-tauri/terms.txt").readText()) != null)
    }

    @Test
    fun aNewerAgreementIsAskedAgain() {
        assertTrue(mustAccept(accepted = null, current = "21 de diciembre de 2026"))
        assertTrue(mustAccept(accepted = "14 de diciembre de 2026", current = "21 de diciembre de 2026"))
        assertFalse(mustAccept(accepted = "21 de diciembre de 2026", current = "21 de diciembre de 2026"))
    }

    @Test
    fun theShownTextLosesTheByteOrderMark() {
        assertEquals("SPYRAL", shownTerms("\uFEFFSPYRAL\r\n"))
    }
}
