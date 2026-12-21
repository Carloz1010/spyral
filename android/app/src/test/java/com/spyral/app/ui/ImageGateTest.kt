package com.spyral.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGateTest {
    @Test
    fun aLateAnswerForAnOldSongIsNotShown() {
        val gate = ImageGate()
        gate.want("A")
        gate.want("B")
        assertFalse(gate.accept("A"))
        assertTrue(gate.accept("B"))
    }

    @Test
    fun theSameImageIsAskedOnlyOnceWhileWaiting() {
        val gate = ImageGate()
        assertTrue(gate.shouldAsk("A"))
        assertFalse(gate.shouldAsk("A"))
        gate.answered("A", got = true)
        assertTrue(gate.shouldAsk("A"))
    }

    @Test
    fun anImageSpotifyCouldNotGiveIsNotAskedAgainAndAgain() {
        val gate = ImageGate()
        assertTrue(gate.shouldAsk("A"))
        gate.answered("A", got = false)
        assertFalse(gate.shouldAsk("A"))
    }

    @Test
    fun wantingNothingRefusesEveryAnswer() {
        val gate = ImageGate()
        gate.want("A")
        gate.want(null)
        assertFalse(gate.accept("A"))
    }
}
