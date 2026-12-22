package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeTest {
    private val all = SetupState(clientId = true, spotify = true, overlay = true, notifications = true, xiaomi = false)

    @Test
    fun everythingDoneIsReadyAndMissesNothing() {
        assertTrue(ready(all))
        assertEquals(emptyList<Step>(), missing(all))
    }

    @Test
    fun theStepsComeInTheWelcomeOrder() {
        val none = SetupState(clientId = false, spotify = false, overlay = false, notifications = false, xiaomi = true)
        assertEquals(listOf(Step.CLIENT_ID, Step.SPOTIFY, Step.OVERLAY, Step.NOTIFICATIONS, Step.BATTERY), missing(none))
        assertFalse(ready(none))
    }

    @Test
    fun notificationsAndBatteryAreAdviceOnly() {
        val s = all.copy(notifications = false, xiaomi = true)
        assertTrue(ready(s))
        assertEquals(listOf(Step.NOTIFICATIONS, Step.BATTERY), missing(s))
    }

    @Test
    fun theBarPermissionIsRequired() {
        assertFalse(ready(all.copy(overlay = false)))
        assertEquals(Step.OVERLAY, firstRequired(all.copy(overlay = false)))
    }

    @Test
    fun spotifyIsNotDoneBeforeThereIsAClientId() {
        // Review: a first run showed «Permiso de Spotify ✓» with nothing to ask permission for.
        assertEquals(listOf(Step.CLIENT_ID, Step.SPOTIFY), missing(all.copy(clientId = false)).take(2))
    }

    @Test
    fun theClientIdStepStaysOpenWhenSpotifyRefused() {
        // Review: a mistyped Client ID showed step 1 as «Listo.» with no way to change it.
        assertTrue(clientStepOpen(clientId = true, spotifyRefused = true, fromSettings = false))
        assertTrue(clientStepOpen(clientId = true, spotifyRefused = false, fromSettings = true))
        assertTrue(clientStepOpen(clientId = false, spotifyRefused = false, fromSettings = false))
        assertFalse(clientStepOpen(clientId = true, spotifyRefused = false, fromSettings = false))
    }

    @Test
    fun aClientIdMustBe32HexCharacters() {
        assertEquals(null, clientIdProblem(" 0123456789abcdefABCDEF0123456789 "))
        assertEquals("Un Client ID tiene 32 letras y números (0-9 y a-f). Revisa que esté completo.", clientIdProblem("0123"))
        assertEquals("Un Client ID tiene 32 letras y números (0-9 y a-f). Revisa que esté completo.", clientIdProblem("0123456789abcdef0123456789abcdef0123"))
        assertEquals("Un Client ID tiene 32 letras y números (0-9 y a-f). Revisa que esté completo.", clientIdProblem("0123456789abcdefghij456789abcdef"))
    }

    @Test
    fun fingerprintIsSha1InPairsWithColons() {
        // SHA-1 of "abc" is a9993e364706816aba3e25717850c26c9cd0d89d.
        assertEquals(
            "A9:99:3E:36:47:06:81:6A:BA:3E:25:71:78:50:C2:6C:9C:D0:D8:9D",
            fingerprint("abc".toByteArray()),
        )
    }

    @Test
    fun aClientIdIsShownShortened() {
        assertEquals("1a2b…9z0y", shortId("1a2b3c4d5e6f7g8h9z0y"))
        assertEquals("abc", shortId("abc"))
    }

    @Test
    fun spotifysScreenOpensOnlyWhenSpyralNeedsIt() {
        // The first time (or after a refusal or a new Client ID) Spotify must say yes once.
        assertTrue(shouldAskSpotify(clientId = "id", allowedBefore = false, hasPass = false, wantsPass = false))
        // Allowed before, nothing new to look up: no Spotify screen when Spyral opens.
        assertFalse(shouldAskSpotify(clientId = "id", allowedBefore = true, hasPass = false, wantsPass = false))
        // New songs need their real length, and the hour-long pass is gone.
        assertTrue(shouldAskSpotify(clientId = "id", allowedBefore = true, hasPass = false, wantsPass = true))
        assertFalse(shouldAskSpotify(clientId = "id", allowedBefore = true, hasPass = true, wantsPass = true))
        assertFalse(shouldAskSpotify(clientId = "", allowedBefore = false, hasPass = false, wantsPass = true))
    }

    private val info = WelcomeInfo("com.spyral.app", "23:BE:FE:B1", "spyral://callback", "", null)

    @Test
    fun theGuideFollowsSpotifysPanelWordForWord() {
        // The panel is in English: each step names its buttons and fields exactly as Spotify shows them.
        val text = dashboardGuide(info).joinToString("\n") { it.text }
        var from = 0
        for (word in listOf("Create app", "App name", "App description", "Redirect URIs", "Add", "I understand and agree",
            "Save", "Edit", "Android packages", "Package name", "Package SHA1 fingerprint", "Add", "Save", "Client ID")) {
            val at = text.indexOf("«$word", from)
            assertTrue("«$word» after $from", at >= 0)
            from = at + 1
        }
    }

    @Test
    fun eachValueIsOfferedWhereThePanelAsksForIt() {
        val guide = dashboardGuide(info)
        val redirect = guide.indexOfFirst { step -> step.copies.any { it.second == "spyral://callback" } }
        val packages = guide.indexOfFirst { step -> step.copies.map { it.second } == listOf("com.spyral.app", "23:BE:FE:B1") }
        assertTrue(guide[redirect].text.contains("Redirect URIs"))
        assertTrue(guide[packages].text.contains("Android packages"))
    }

    @Test
    fun withoutAFingerprintThePackageStepSaysSo() {
        val step = dashboardGuide(info.copy(sha1 = null)).first { it.text.contains("Android packages") }
        assertEquals(listOf("com.spyral.app"), step.copies.map { it.second })
    }

    @Test
    fun theSharedTextCarriesEveryValueForTheComputer() {
        val text = setupShareText(info)
        for (v in listOf("https://developer.spotify.com/dashboard", "spyral://callback", "com.spyral.app", "23:BE:FE:B1")) {
            assertTrue(v, text.contains(v))
        }
    }
}
