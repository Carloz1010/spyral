package com.spyral.app.store

import com.spyral.app.radio.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** The repository's own stations.json, the same file the app bundles. */
    private val bundled = File("../../stations.json").readText()

    private fun store() = Store(tmp.root) { bundled }

    @Test
    fun bundledStationsWhenNoOwnFile() {
        val stations = store().stations()
        assertEquals(11, stations.size)
        assertEquals(StationConfig("Baila Reggaeton", "spotify:playlist:37i9dQZF1DWY7IeIP1cdjF"), stations[0])
    }

    @Test
    fun ownStationsReplaceBundled() {
        File(tmp.root, "stations.json").writeText(
            """{"stations":[{"name":"Mía","uri":"spotify:playlist:abc"}]}""",
        )
        assertEquals(listOf(StationConfig("Mía", "spotify:playlist:abc")), store().stations())
    }

    @Test
    fun savedStationsAreOwnAndResetGoesBackToTheOriginals() {
        val s = store()
        assertFalse(s.ownStations())
        s.saveStations(listOf(StationConfig("Mía \"1\"", "spotify:playlist:abc")))
        assertTrue(s.ownStations())
        assertEquals(listOf(StationConfig("Mía \"1\"", "spotify:playlist:abc")), store().stations())
        s.resetStations()
        assertFalse(s.ownStations())
        assertEquals(11, store().stations().size)
    }

    @Test
    fun theBarSideIsSavedAndStartsOnTheRight() {
        val s = store()
        assertFalse(s.settings().barLeft)
        s.saveSettings(s.settings().copy(barLeft = true, clientId = "x"))
        assertTrue(store().settings().barLeft)
        assertEquals("x", store().settings().clientId)
    }

    @Test
    fun theAcceptedAgreementIsRememberedWithTheOtherSettings() {
        val s = store()
        assertNull(s.settings().acceptedTerms)
        s.saveSettings(s.settings().copy(clientId = "x", acceptedTerms = "21 de diciembre de 2026"))
        assertEquals("21 de diciembre de 2026", store().settings().acceptedTerms)
        assertEquals("x", store().settings().clientId)
    }

    @Test
    fun spotifysYesIsRemembered() {
        val s = store()
        assertEquals(false, s.settings().spotifyAllowed)
        s.saveSettings(s.settings().copy(spotifyAllowed = true))
        assertEquals(true, store().settings().spotifyAllowed)
    }

    @Test
    fun corruptFilesGiveDefaults() {
        for (name in listOf("stations.json", "playlists.json", "durations.json", "station.txt", "settings.json")) {
            File(tmp.root, name).writeText("{{ not json")
        }
        val s = store()
        assertEquals(11, s.stations().size)
        assertTrue(s.cache().isEmpty())
        assertTrue(s.durations().isEmpty())
        assertEquals(Settings(), s.settings())
        // station.txt is plain text: garbage that is not a playlist URI counts as no station.
        assertNull(s.lastStation())
    }

    @Test
    fun aSongKeepsItsCoverIdAcrossSaves() {
        val track = Track("spotify:track:1", "Uno", "Alguien", 200_000, 0, imageId = "spotify:image:ab12")
        store().saveCache(mapOf("spotify:playlist:p" to CachedStation(listOf(track), 42)))
        assertEquals("spotify:image:ab12", store().cache()["spotify:playlist:p"]?.tracks?.single()?.imageId)
    }

    @Test
    fun oldSavedSongsWithoutCoverStillLoad() {
        val track = Track("spotify:track:1", "Uno", "Alguien", 200_000, 0)
        store().saveCache(mapOf("spotify:playlist:p" to CachedStation(listOf(track), 42)))
        val got = store().cache()["spotify:playlist:p"]?.tracks?.single()
        assertEquals(track, got)
        assertEquals(null, got?.imageId)
    }

    @Test
    fun everythingRoundTrips() {
        val s = store()
        val track = Track("spotify:track:1", "Uno", "Alguien", 200_000, 3, estimated = true)
        s.saveCache(mapOf("spotify:playlist:p" to CachedStation(listOf(track), 42)))
        s.saveDurations(mapOf("spotify:track:1" to 200_000L))
        s.saveLastStation("spotify:playlist:p")
        s.saveSettings(Settings(clientId = "abc", liveTuning = false))

        val again = store()
        assertEquals(CachedStation(listOf(track), 42), again.cache()["spotify:playlist:p"])
        assertEquals(mapOf("spotify:track:1" to 200_000L), again.durations())
        assertEquals("spotify:playlist:p", again.lastStation())
        assertEquals(Settings(clientId = "abc", liveTuning = false), again.settings())

        again.saveLastStation(null)
        assertNull(store().lastStation())
    }

    @Test
    fun barPositionSurvivesARestart() {
        store().saveBarY(700)
        assertEquals(700, store().barY())
    }

    @Test
    fun missingOrBadBarFileGivesNull() {
        assertNull(store().barY())
        File(tmp.root, "bar.txt").writeText("x")
        assertNull(store().barY())
    }
}
