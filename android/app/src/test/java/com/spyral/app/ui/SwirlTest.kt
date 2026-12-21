package com.spyral.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class SwirlTest {
    @Test
    fun armStartsAtStartRadius() {
        val first = spiralArm(turns = 3.2, start = 4.0, growth = 4.6, phase = 0.5).first()
        assertEquals((4 * cos(0.5)).toFloat(), first.first, 0.001f)
        assertEquals((4 * sin(0.5)).toFloat(), first.second, 0.001f)
    }

    @Test
    fun armEndsAfterTheGivenTurns() {
        val last = spiralArm(turns = 3.2, start = 4.0, growth = 4.6, phase = 0.0).last()
        val expected = 4.0 + 4.6 * 3.2 * 2 * PI
        assertEquals(expected, hypot(last.first.toDouble(), last.second.toDouble()), 4.6 * 0.08)
    }

    @Test
    fun reachIsTheFarthestPointSoTheSmallSpiralFitsItsBox() {
        // The small spiral next to «Sonando» reaches about 14.3 units, not 10: it was cut by its box.
        val arm = spiralArm(2.0, 0.5, 1.1, 0.0)
        val far = arm.maxOf { hypot(it.first.toDouble(), it.second.toDouble()) }
        assertEquals(far.toFloat(), spiralReach(arm), 0.001f)
        assertEquals(0.5 + 1.1 * 2 * 2 * PI, spiralReach(arm).toDouble(), 1.1 * 0.08)
    }

    @Test
    fun redArmIsTheGrayArmTurnedHalfAround() {
        val gray = spiralArm(3.2, 4.0, 4.6, 0.0)
        val red = spiralArm(3.2, 4.0, 4.6, PI)
        assertEquals(gray.size, red.size)
        gray.zip(red).forEach { (g, r) ->
            assertEquals(-g.first, r.first, 0.001f)
            assertEquals(-g.second, r.second, 0.001f)
        }
    }
}
