package com.spyral.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Station covers read from the phone, shared by the edge bar and Spyral's screen: each file is decoded
 * once per file date, and at most `max` pictures are kept (the least recently used goes first).
 * Main thread only.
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
