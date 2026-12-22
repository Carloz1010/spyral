package com.spyral.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Station covers read from the phone, shared by the edge bar and Spyral's screen: each file is decoded
 * once per file date, and at most `max` pictures are kept (the least recently used goes first).
 * Main thread only, except `decodeOff`: the service decodes what is `missing` on its own thread and
 * `put`s the results, so the screen and the bar never decode while they draw.
 */
class StationPictures<T>(
    private val file: (String) -> File?,
    private val decode: (File) -> T?,
    private val max: Int = 48,
) {
    private val kept = object : LinkedHashMap<String, Pair<Long, T?>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, T?>>) = size > max
    }

    fun get(uri: String): T? {
        val f = file(uri) ?: return null
        val date = f.lastModified()
        kept[uri]?.let { (d, picture) -> if (d == date) return picture }
        return decode(f).also { kept[uri] = date to it }
    }

    fun clear() = kept.clear()

    /** A picture to decode away from the main thread: the file as it was dated when asked. */
    class Job(val uri: String, val file: File, val date: Long)

    /** The stations of `uris` whose picture is not decoded yet (or changed on the phone). Main thread. */
    fun missing(uris: List<String>): List<Job> = uris.mapNotNull { uri ->
        val f = file(uri) ?: return@mapNotNull null
        val date = f.lastModified()
        if (kept[uri]?.first == date) null else Job(uri, f, date)
    }

    /** Decodes a job's picture; any thread. */
    fun decodeOff(job: Job): T? = decode(job.file)

    /** Keeps a picture decoded elsewhere. Main thread. */
    fun put(job: Job, picture: T?) {
        kept[job.uri] = job.date to picture
    }
}

/** Reads a picture no bigger than needed (a 640 px cover shown at about 90 dp). */
fun decodeSampled(f: File, target: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
    BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (_: RuntimeException) {
    null
}
