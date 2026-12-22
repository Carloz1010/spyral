package com.spyral.app.ui

import com.spyral.app.spotify.HttpResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoverStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val uri = "spotify:playlist:37i9dQZF1DX10zKzsJ2jva"
    private var now = 1_000_000_000L
    private var answer: HttpResult? = HttpResult(200, """{"thumbnail_url":"https://i.scdn.co/a"}""", null)
    private var picture: ByteArray? = byteArrayOf(1, 2, 3)
    private val asked = mutableListOf<String>()
    private val downloaded = mutableListOf<String>()

    private fun store() = CoverStore(
        tmp.root,
        text = { asked += it; answer },
        bytes = { downloaded += it; picture },
        wallNow = { now },
    )

    private val hour = 3_600_000L

    @Test
    fun firstRefreshSavesThePicture() {
        val s = store()
        assertEquals(listOf(uri), s.refresh(listOf(uri)))
        assertArrayEquals(byteArrayOf(1, 2, 3), s.file(uri)!!.readBytes())
        assertTrue(asked.single().startsWith("https://open.spotify.com/oembed?url=https%3A%2F%2Fopen.spotify.com%2Fplaylist%2F"))
        assertEquals(listOf("https://i.scdn.co/a"), downloaded)
    }

    @Test
    fun aSavedPictureIsAskedAgainOnlyAfterADay() {
        val s = store()
        s.refresh(listOf(uri))
        now += 23 * hour
        s.refresh(listOf(uri))
        assertEquals(1, asked.size)
        now += 2 * hour
        s.refresh(listOf(uri))
        assertEquals(2, asked.size)
    }

    @Test
    fun withoutAPictureItAsksAgainAfterAMinute() {
        answer = HttpResult(404, "", null)
        val s = store()
        s.refresh(listOf(uri))
        assertNull(s.file(uri))
        now += 30_000
        s.refresh(listOf(uri))
        assertEquals(1, asked.size)
        now += 31_000
        s.refresh(listOf(uri))
        assertEquals(2, asked.size)
    }

    @Test
    fun rateLimitPausesTenMinutesEvenAfterARestart() {
        answer = HttpResult(429, "", null)
        store().refresh(listOf(uri))
        now += 5 * 60_000
        store().refresh(listOf(uri))
        assertEquals(1, asked.size)
        now += 6 * 60_000
        store().refresh(listOf(uri))
        assertEquals(2, asked.size)
    }

    @Test
    fun sameUrlIsNotDownloadedAgain() {
        val s = store()
        s.refresh(listOf(uri))
        now += 25 * hour
        assertEquals(emptyList<String>(), s.refresh(listOf(uri)))
        assertEquals(2, asked.size)
        assertEquals(1, downloaded.size)
    }

    @Test
    fun failuresKeepTheSavedPicture() {
        val s = store()
        s.refresh(listOf(uri))
        answer = null
        now += 25 * hour
        s.refresh(listOf(uri))
        answer = HttpResult(200, "not json", null)
        now += 25 * hour
        s.refresh(listOf(uri))
        answer = HttpResult(200, """{"thumbnail_url":"https://i.scdn.co/b"}""", null)
        picture = null
        now += 25 * hour
        s.refresh(listOf(uri))
        assertArrayEquals(byteArrayOf(1, 2, 3), store().file(uri)!!.readBytes())
    }

    @Test
    fun theSavedPictureSurvivesARestartWithoutAsking() {
        store().refresh(listOf(uri))
        now += hour
        val again = store()
        again.refresh(listOf(uri))
        assertEquals(1, asked.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), again.file(uri)!!.readBytes())
    }

    @Test
    fun thePlaylistNameIsKeptWithThePicture() {
        answer = HttpResult(200, """{"title":"Peaceful Piano","thumbnail_url":"https://i.scdn.co/a"}""", null)
        store().refresh(listOf(uri))
        // Read back after a restart: a station added offline gets its real name from here.
        assertEquals("Peaceful Piano", store().title(uri))
        assertNull(store().title("spotify:playlist:other"))
    }
}
