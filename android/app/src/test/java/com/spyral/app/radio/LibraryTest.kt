package com.spyral.app.radio

import com.spyral.app.spotify.HttpResult
import com.spyral.app.spotify.WebApi
import com.spyral.app.store.CachedStation
import com.spyral.app.store.StationConfig
import com.spyral.app.store.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val day = 24 * 60 * 60 * 1000L
    private var wall = 10 * day
    private val a = StationConfig("A", "spotify:playlist:a")
    private val b = StationConfig("B", "spotify:playlist:b")

    private val catalogCalls = mutableListOf<String>()
    private val askedIds = mutableListOf<String>()
    private var webAnswer: (List<String>) -> HttpResult? = { ids -> ok(ids) }
    private var catalogs: Map<String, List<CatalogItem>?> = emptyMap()

    private fun item(n: String) = CatalogItem("spotify:track:$n", "Song $n", "Artist $n")

    private fun ok(ids: List<String>) = HttpResult(
        200,
        """{"tracks":[${ids.joinToString(",") { """{"id":"$it","duration_ms":100000}""" }}]}""",
        null,
    )

    private val store by lazy { Store(tmp.root) { """{"stations":[]}""" } }

    private fun library() = Library(
        store,
        { uri -> catalogCalls += uri; catalogs[uri] },
        WebApi { url, _ ->
            val ids = url.substringAfter("ids=").split(",")
            askedIds += ids
            webAnswer(ids)
        },
    ) { wall }

    @Test
    fun onlyUnknownDurationsAreFetched() {
        store.saveDurations(mapOf("spotify:track:1" to 90_000L))
        catalogs = mapOf(a.uri to listOf(item("1"), item("2"), item("3")))
        assertEquals(Refresh.Done, library().refresh(listOf(a), "tok", force = false))
        assertEquals(listOf("2", "3"), askedIds)
        val tracks = library().cached(a.uri)
        assertEquals(listOf(90_000L, 100_000L, 100_000L), tracks.map { it.durationMs })
    }

    @Test
    fun freshStationsAreSkippedUnlessForced() {
        store.saveCache(mapOf(a.uri to CachedStation(listOf(Track("spotify:track:1", "x", "y", 1000, 0)), wall - 23 * 60 * 60 * 1000L)))
        catalogs = mapOf(a.uri to listOf(item("1")))
        library().refresh(listOf(a), "tok", force = false)
        assertTrue(catalogCalls.isEmpty())
        library().refresh(listOf(a), "tok", force = true)
        assertEquals(listOf(a.uri), catalogCalls)
    }

    @Test
    fun rateLimitStopsAskingButStationsStillGetEstimates() {
        catalogs = mapOf(a.uri to listOf(item("1")), b.uri to listOf(item("2")))
        webAnswer = { HttpResult(429, "{}", 30) }
        val lib = library()
        assertEquals(Refresh.RateLimited(wall + 30_000), lib.refresh(listOf(a, b), "tok", force = false))
        assertEquals(listOf(a.uri, b.uri), catalogCalls)
        assertEquals(listOf("1"), askedIds)
        assertEquals(listOf(Track("spotify:track:2", "Song 2", "Artist 2", ESTIMATED_MS, 0, estimated = true)), lib.cached(b.uri))

        wall += 10_000
        assertEquals(Refresh.RateLimited(wall + 20_000), lib.refresh(listOf(a, b), "tok", force = true))
        assertEquals(listOf("1"), askedIds)

        wall += 21_000
        webAnswer = { ids -> ok(ids) }
        assertEquals(Refresh.Done, lib.refresh(listOf(a, b), "tok", force = true))
        assertEquals(listOf(100_000L, 100_000L), (lib.cached(a.uri) + lib.cached(b.uri)).map { it.durationMs })
        assertTrue((lib.cached(a.uri) + lib.cached(b.uri)).none { it.estimated })
    }

    @Test
    fun unreachableStationKeepsCacheOrIsUnavailable() {
        val old = listOf(Track("spotify:track:9", "Old", "Old", 50_000, 0))
        store.saveCache(mapOf(a.uri to CachedStation(old, wall - 2 * day)))
        catalogs = mapOf(a.uri to null, b.uri to null)
        val lib = library()
        assertEquals(Refresh.Done, lib.refresh(listOf(a, b), "tok", force = false))
        assertEquals(old, lib.cached(a.uri))
        assertTrue(lib.cached(b.uri).isEmpty())
    }

    @Test
    fun unauthorizedStillSavesTheStationWithEstimates() {
        store.saveDurations(mapOf("spotify:track:9" to 50_000L))
        catalogs = mapOf(a.uri to listOf(item("9"), item("1")))
        webAnswer = { HttpResult(401, "{}", null) }
        assertEquals(Refresh.Unauthorized, library().refresh(listOf(a), "tok", force = false))
        assertEquals(listOf(50_000L to false, ESTIMATED_MS to true), library().cached(a.uri).map { it.durationMs to it.estimated })
    }

    @Test
    fun aSongKeepsTheCoverSpotifyListed() {
        catalogs = mapOf(a.uri to listOf(CatalogItem("spotify:track:1", "Song 1", "Artist 1", imageId = "spotify:image:x")))
        library().refresh(listOf(a), "tok", force = false)
        assertEquals("spotify:image:x", library().cached(a.uri).single().imageId)
    }

    @Test
    fun playlistIndexFollowsCatalogOrder() {
        catalogs = mapOf(a.uri to listOf(CatalogItem("spotify:episode:e", "Ep", "Show"), item("1"), item("2")))
        library().refresh(listOf(a), "tok", force = false)
        val tracks = library().cached(a.uri)
        assertEquals(listOf("spotify:track:1" to 1, "spotify:track:2" to 2), tracks.map { it.uri to it.playlistIndex })
    }

    @Test
    fun noTokenUsesEstimatesAndReadsAgainLater() {
        store.saveDurations(mapOf("spotify:track:1" to 90_000L))
        catalogs = mapOf(a.uri to listOf(item("1"), item("2")))
        library().refresh(listOf(a), null, force = false)
        assertTrue(askedIds.isEmpty())
        assertEquals(listOf(90_000L, ESTIMATED_MS), library().cached(a.uri).map { it.durationMs })
        // Not complete: it is read again after 6 hours, not after a whole day (and not on every opening).
        catalogCalls.clear()
        wall += 5 * 60 * 60 * 1000L
        library().refresh(listOf(a), "tok", force = false)
        assertTrue(catalogCalls.isEmpty())
        wall += 2 * 60 * 60 * 1000L
        library().refresh(listOf(a), "tok", force = false)
        assertEquals(listOf(a.uri), catalogCalls)
        assertEquals(listOf(90_000L, 100_000L), library().cached(a.uri).map { it.durationMs })
    }

    @Test
    fun learnedDurationReplacesTheEstimate() {
        catalogs = mapOf(a.uri to listOf(item("1"), item("2")))
        library().refresh(listOf(a), null, force = false)
        val lib = library()
        lib.learn("spotify:track:2", 123_000)
        assertEquals(listOf(ESTIMATED_MS to true, 123_000L to false), library().cached(a.uri).map { it.durationMs to it.estimated })
        assertEquals(123_000L, store.durations()["spotify:track:2"])
    }

    @Test
    fun rateLimitSurvivesARestart() {
        catalogs = mapOf(a.uri to listOf(item("1")))
        webAnswer = { HttpResult(429, "{}", 3_600) }
        library().refresh(listOf(a), "tok", force = false)
        wall += 60_000
        val afterRestart = library()
        askedIds.clear()
        assertEquals(Refresh.RateLimited(wall - 60_000 + 3_600_000), afterRestart.refresh(listOf(a), "tok", force = true))
        assertTrue(askedIds.isEmpty())
    }

    @Test
    fun unplayableSongsAreLeftOutButKeepTheirPlace() {
        catalogs = mapOf(a.uri to listOf(item("1"), CatalogItem("spotify:track:2", "Gone", "x", playable = false), item("3")))
        library().refresh(listOf(a), "tok", force = false)
        assertEquals(listOf("spotify:track:1" to 0, "spotify:track:3" to 2), library().cached(a.uri).map { it.uri to it.playlistIndex })
    }

    @Test
    fun anEmptyAnswerDoesNotEraseAGoodStation() {
        val old = listOf(Track("spotify:track:9", "Old", "Old", 50_000, 0))
        store.saveCache(mapOf(a.uri to CachedStation(old, wall - 2 * day)))
        catalogs = mapOf(a.uri to emptyList())
        library().refresh(listOf(a), "tok", force = false)
        assertEquals(old, library().cached(a.uri))
    }

    private fun cached(estimated: Boolean) =
        CachedStation(listOf(Track("spotify:track:x", "X", "Y", 1000, 0, estimated = estimated)), 0)

    @Test
    fun spyralWantsThePassOnlyForSongsWithoutTheirRealLength() {
        val known = mapOf(a.uri to cached(estimated = false), b.uri to cached(estimated = false))
        assertEquals(false, wantsWebPass(listOf(a.uri, b.uri), known, now = day, waitUntil = 0))
        val guessed = known + (b.uri to cached(estimated = true))
        assertEquals(true, wantsWebPass(listOf(a.uri, b.uri), guessed, now = day, waitUntil = 0))
        // A station never read (or unreadable) waits for its first reading: the pass would not help it.
        assertEquals(false, wantsWebPass(listOf(a.uri, "spotify:playlist:new"), known, now = day, waitUntil = 0))
        // A removed station's guesses do not count.
        assertEquals(false, wantsWebPass(listOf(a.uri), guessed, now = day, waitUntil = 0))
    }

    @Test
    fun whileSpotifyAsksToWaitThePassIsNotWanted() {
        val guessed = mapOf(a.uri to cached(estimated = true))
        assertEquals(false, wantsWebPass(listOf(a.uri), guessed, now = day, waitUntil = day + 1))
        assertEquals(true, wantsWebPass(listOf(a.uri), guessed, now = day, waitUntil = day))
    }

    @Test
    fun thePassIsWantedOnlyWhenTheStationIsReadAgain() {
        // Read a moment ago: opening Spyral does not read it, so Spotify's screen would open for nothing.
        val guessed = mapOf(a.uri to cached(estimated = true))
        assertEquals(false, wantsWebPass(listOf(a.uri), guessed, now = day - 1, waitUntil = 0))
        assertEquals(true, wantsWebPass(listOf(a.uri), guessed, now = day, waitUntil = 0))
    }

    @Test
    fun lengthsThatArrivedBeforeSpotifyAskedToWaitAreKept() {
        catalogs = mapOf(a.uri to (1..51).map { item("$it") })
        var asked = 0
        val web = WebApi { _, _ ->
            asked++
            if (asked == 1) HttpResult(200, """{"tracks":[{"id":"1","duration_ms":5000}]}""", null) else HttpResult(429, "", 30)
        }
        val lib = Library(store, Catalog { catalogs[it] }, web) { wall }
        assertEquals(Refresh.RateLimited(wall + 30_000), lib.refresh(listOf(a), "tok", force = true))
        assertEquals(5000L, lib.cached(a.uri).first().durationMs)
        assertEquals(false, lib.cached(a.uri).first().estimated)
    }
}
