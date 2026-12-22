package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StationPicturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val files = mutableMapOf<String, File>()
    private val decoded = mutableListOf<String>()

    private fun pictures(max: Int = 48) = StationPictures({ files[it] }, { f -> decoded += f.name; "picture of ${f.name}" }, max)

    private fun cover(uri: String): File = tmp.newFile(uri.substringAfterLast(':') + ".img").also { files[uri] = it }

    @Test
    fun decodesOncePerFileDate() {
        val f = cover("spotify:playlist:a")
        f.setLastModified(1_000_000)
        val p = pictures()
        assertEquals("picture of a.img", p.get("spotify:playlist:a"))
        p.get("spotify:playlist:a")
        assertEquals(1, decoded.size)
        f.setLastModified(2_000_000)
        p.get("spotify:playlist:a")
        assertEquals(2, decoded.size)
    }

    @Test
    fun aMissingFileIsNull() {
        assertNull(pictures().get("spotify:playlist:none"))
        assertEquals(0, decoded.size)
    }

    @Test
    fun keepsAtMostMaxPictures() {
        listOf("a", "b", "c").forEach { cover("spotify:playlist:$it") }
        val p = pictures(max = 2)
        listOf("a", "b", "c").forEach { p.get("spotify:playlist:$it") }
        p.get("spotify:playlist:a")
        assertEquals(listOf("a.img", "b.img", "c.img", "a.img"), decoded)
    }

    @Test
    fun clearForgetsEverything() {
        cover("spotify:playlist:a")
        val p = pictures()
        p.get("spotify:playlist:a")
        p.clear()
        p.get("spotify:playlist:a")
        assertEquals(2, decoded.size)
    }

    @Test
    fun picturesDecodedElsewhereAreUsedWithoutDecodingAgain() {
        val f = cover("spotify:playlist:a")
        f.setLastModified(1_000_000)
        cover("spotify:playlist:b").setLastModified(1_000_000)
        val p = pictures()
        // The background thread decodes what is still missing; the screen then only reads the result.
        val todo = p.missing(listOf("spotify:playlist:a", "spotify:playlist:b", "spotify:playlist:none"))
        assertEquals(listOf("spotify:playlist:a", "spotify:playlist:b"), todo.map { it.uri })
        val ready = todo.map { it to p.decodeOff(it) }
        decoded.clear()
        ready.forEach { (job, picture) -> p.put(job, picture) }
        assertEquals("picture of a.img", p.get("spotify:playlist:a"))
        assertEquals(0, decoded.size)
        assertEquals(emptyList<Any>(), p.missing(listOf("spotify:playlist:a", "spotify:playlist:b")))
        // A file that changed meanwhile is decoded again, not shown old.
        f.setLastModified(2_000_000)
        assertEquals(listOf("spotify:playlist:a"), p.missing(listOf("spotify:playlist:a")).map { it.uri })
    }
}
