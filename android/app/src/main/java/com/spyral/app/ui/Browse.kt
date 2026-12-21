package com.spyral.app.ui

/**
 * Moving through the stations in the edge bar's menu, like the arrows on the PC strip.
 * With live tuning, resting [LIVE_WAIT_MS] on a station tunes it; passing quickly loads nothing.
 * `schedule` runs `action` after `delayMs` and returns a function that cancels it.
 */
class Browse(
    private val count: Int,
    private val schedule: (delayMs: Long, action: () -> Unit) -> () -> Unit,
    private val tune: (Int) -> Unit,
) {
    /** The station in the middle of the covers. */
    var center: Int = 0
        private set

    private var cancelPending: (() -> Unit)? = null

    /** The menu opens on the sounding station, else the last one heard, else the first. */
    fun open(current: Int?, last: Int?) {
        cancel()
        center = wrap(current ?: last ?: 0)
    }

    fun step(delta: Int, current: Int?, live: Boolean) {
        cancel()
        center = wrap(center + delta)
        if (live && center != current) {
            val target = center
            cancelPending = schedule(LIVE_WAIT_MS) {
                cancelPending = null
                tune(target)
            }
        }
    }

    /** A tapped cover tunes at once; the sounding station stays as it is. */
    fun choose(index: Int, current: Int?) {
        cancel()
        center = wrap(index)
        if (center != current) tune(center)
    }

    private fun cancel() {
        cancelPending?.invoke()
        cancelPending = null
    }

    private fun wrap(i: Int) = if (count <= 0) 0 else Math.floorMod(i, count)

    companion object {
        /** How long to rest on a station before it sounds (0.6 s on the phone, chosen by the user; the PC uses 0.4 s). */
        const val LIVE_WAIT_MS = 600L
    }
}
