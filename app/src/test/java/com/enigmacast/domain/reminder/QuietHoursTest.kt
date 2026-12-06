package com.enigmacast.domain.reminder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {
    @Test
    fun offWhenUnset() {
        assertFalse(QuietHours.blocks(60, QuietHours.OFF, QuietHours.OFF))
        assertFalse(QuietHours.blocks(60, 0, 0))
    }

    @Test
    fun blocksInsideSameDayWindow() {
        assertTrue(QuietHours.blocks(23 * 60, 22 * 60, 24 * 60))
        assertFalse(QuietHours.blocks(12 * 60, 22 * 60, 24 * 60))
    }

    @Test
    fun blocksOvernightWindow() {
        assertTrue(QuietHours.blocks(23 * 60, 22 * 60, 7 * 60))
        assertFalse(QuietHours.blocks(12 * 60, 22 * 60, 7 * 60))
    }
}