package com.enigmacast.domain.picture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPatternTest {
    @Test
    fun colourBarsAreTheClassicOrder() {
        assertEquals(
            listOf("white", "yellow", "cyan", "green", "magenta", "red", "blue", "black"),
            TestPattern.colorBars.map { it.name },
        )
    }

    @Test
    fun everySwatchStaysInsideEightBits() {
        (TestPattern.colorBars + TestPattern.greyRamp()).forEach { bar ->
            assertTrue(bar.name, bar.inRange())
        }
    }

    @Test
    fun greyRampRunsFromBlackToWhite() {
        val ramp = TestPattern.greyRamp()
        assertEquals(TestPattern.GREY_STEPS, ramp.size)
        assertTrue(ramp.all { it.isGrey() })
        assertEquals(0, ramp.first().red)
        assertEquals(255, ramp.last().red)
        ramp.zipWithNext().forEach { (a, b) -> assertTrue(b.red > a.red) }
    }

    @Test
    fun colourBarsLeaveRoomForTheGreyRamp() {
        assertTrue(TestPattern.COLOR_FRACTION in 0.5f..0.9f)
    }
}
