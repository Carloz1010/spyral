package com.spyral.app.ui

/**
 * Which song picture a place on screen is waiting for: a late answer for an older song is not shown,
 * the same picture is asked only once while waiting, and one Spotify could not give is not asked again.
 */
class ImageGate {
    private var wanted: String? = null
    private val asking = mutableSetOf<String>()
    private val refused = mutableSetOf<String>()

    fun want(id: String?) {
        wanted = id
    }

    fun shouldAsk(id: String): Boolean = id !in refused && asking.add(id)

    fun answered(id: String, got: Boolean) {
        asking.remove(id)
        if (!got) refused += id
    }

    fun accept(id: String): Boolean = id == wanted
}
