package com.spyral.app.ui

import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.spotify.Problem
import com.spyral.app.store.StationConfig

/**
 * Where the edge bar sits, in pixels from the top: the saved height, kept inside the screen (after a
 * rotation the saved height may be off-screen). Without a saved height it goes to the middle.
 */
fun clampBarY(y: Int?, screenHeight: Int, barHeight: Int): Int {
    val max = (screenHeight - barHeight).coerceAtLeast(0)
    return (y ?: (max / 2)).coerceIn(0, max)
}

/** Centers of the neighbor and outer covers, measured from the middle of the reel; null where a cover would be cut. */
data class ReelSpots(val neighbor: Float?, val outer: Float?)

/**
 * Where the covers go so none is cut at the reel's edge (Spotify's pictures are never cropped): the gaps
 * shrink down to `minGap`, and the covers that still do not fit are not shown.
 */
fun reelSpots(halfWidth: Float, big: Float, mid: Float, small: Float, maxGap: Float, minGap: Float): ReelSpots {
    val gap = ((halfWidth - big / 2 - mid - small) / 2).coerceAtMost(maxGap)
    if (gap >= minGap) return ReelSpots(big / 2 + gap + mid / 2, big / 2 + gap + mid + gap + small / 2)
    val near = (halfWidth - big / 2 - mid).coerceAtMost(maxGap)
    return ReelSpots(if (near >= minGap) big / 2 + near + mid / 2 else null, null)
}

/** What the bar shows before Spotify first answers (it can take a minute without internet), so it never sits dead. */
fun connectingSnapshot(stations: List<StationConfig>, online: Boolean) = Snapshot(
    stations = stations,
    available = stations.map { true },
    current = null,
    mode = Mode.OFF,
    playing = null,
    liked = null,
    problem = if (online) Problem.LOST else Problem.OFFLINE,
)

/** How far a finger moved toward the middle of the screen from the bar's edge (negative = toward the edge). */
fun inward(downX: Float, x: Float, left: Boolean): Float = if (left) x - downX else downX - x

/** Where the menu starts its short slide: just outside its own edge. */
fun slideFrom(distance: Float, left: Boolean): Float = if (left) -distance else distance
