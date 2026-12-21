package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseTest {
    private class Pending(val delayMs: Long, val action: () -> Unit) { var cancelled = false }

    private val pending = mutableListOf<Pending>()
    private val tuned = mutableListOf<Int>()

    private fun browse(count: Int = 5) = Browse(
        count = count,
        schedule = { delay, action -> Pending(delay, action).also { pending += it }.let { p -> { p.cancelled = true } } },
        tune = { tuned += it },
    )

    private fun fire() {
        val due = pending.filter { !it.cancelled }
        pending.clear()
        due.forEach { it.action() }
    }

    @Test
    fun rapidStepsTuneOnlyTheLastStation() {
        val b = browse()
        b.open(current = 0, last = null)
        repeat(3) { b.step(+1, current = 0, live = true) }
        assertEquals(1, pending.count { !it.cancelled })
        assertEquals(Browse.LIVE_WAIT_MS, pending.single { !it.cancelled }.delayMs)
        fire()
        assertEquals(listOf(3), tuned)
    }

    @Test
    fun stepsWrapAroundBothWays() {
        val b = browse(count = 4)
        b.open(current = 0, last = null)
        b.step(-1, current = 0, live = false)
        assertEquals(3, b.center)
        b.step(+1, current = 0, live = false)
        b.step(+1, current = 0, live = false)
        assertEquals(1, b.center)
    }

    @Test
    fun comingBackToTheSoundingStationCancelsTheTune() {
        val b = browse()
        b.open(current = 0, last = null)
        b.step(+1, current = 0, live = true)
        b.step(-1, current = 0, live = true)
        fire()
        assertEquals(emptyList<Int>(), tuned)
    }

    @Test
    fun withoutLiveTuningStepsNeverTune() {
        val b = browse()
        b.open(current = 0, last = null)
        repeat(3) { b.step(+1, current = 0, live = false) }
        fire()
        assertEquals(emptyList<Int>(), tuned)
    }

    @Test
    fun choosingACoverTunesAtOnce() {
        val b = browse()
        b.open(current = 0, last = null)
        b.choose(2, current = 0)
        assertEquals(listOf(2), tuned)
        assertEquals(2, b.center)
    }

    @Test
    fun choosingTheSoundingStationDoesNothing() {
        val b = browse()
        b.open(current = 0, last = null)
        b.choose(0, current = 0)
        assertEquals(emptyList<Int>(), tuned)
    }

    @Test
    fun choosingCancelsAPendingLiveTune() {
        val b = browse()
        b.open(current = 0, last = null)
        b.step(+1, current = 0, live = true)
        b.choose(3, current = 0)
        fire()
        assertEquals(listOf(3), tuned)
    }

    @Test
    fun openCentersOnCurrentThenLastThenFirst() {
        val b = browse()
        b.open(1, 2)
        assertEquals(1, b.center)
        b.open(null, 2)
        assertEquals(2, b.center)
        b.open(null, null)
        assertEquals(0, b.center)
    }

    @Test
    fun liveTuningWaitsSixTenthsOfASecond() {
        // Chosen by the user on the phone (2026-12-21): 0.4 s tuned stations they were only passing by.
        val b = browse()
        b.open(current = 0, last = null)
        b.step(+1, current = 0, live = true)
        assertEquals(600L, pending.single().delayMs)
    }
}
