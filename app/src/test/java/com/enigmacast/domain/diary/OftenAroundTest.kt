package com.enigmacast.domain.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OftenAroundTest {
    private fun day(epoch: Long, vararg slots: WatchDiarySlot) = WatchDiaryDay(epoch, slots = slots.toList())

    @Test
    fun offOrEmptyShowsNothing() {
        val days = listOf(
            day(0, WatchDiarySlot(20, "a", "One", 600)),
            day(86_400, WatchDiarySlot(20, "a", "One", 600)),
        )
        assertTrue(OftenAround.suggestions(false, days, 20).isEmpty())
        assertTrue(OftenAround.suggestions(true, emptyList(), 20).isEmpty())
    }

    @Test
    fun oneEveningIsNotOften() {
        val days = listOf(day(0, WatchDiarySlot(20, "a", "One", 600)))
        assertTrue(OftenAround.suggestions(true, days, 20).isEmpty())
    }

    @Test
    fun theSameHourOnTwoDaysIsASuggestion() {
        val days = listOf(
            day(0, WatchDiarySlot(20, "a", "One", 200), WatchDiarySlot(21, "b", "Two", 50)),
            day(86_400, WatchDiarySlot(19, "a", "One", 200)),
        )
        val found = OftenAround.suggestions(true, days, 20)
        assertEquals("One", found.single().name)
        assertEquals(2, found.single().days)
    }

    @Test
    fun aDifferentHourStaysHidden() {
        val days = listOf(
            day(0, WatchDiarySlot(8, "a", "Morning", 500)),
            day(86_400, WatchDiarySlot(8, "a", "Morning", 500)),
        )
        assertTrue(OftenAround.suggestions(true, days, 21).isEmpty())
    }

    @Test
    fun diarySecondsWithoutAClockStayHidden() {
        val days = listOf(WatchDiaryDay(0, channels = listOf(WatchDiaryChannel("a", "One", 9_000))))
        assertTrue(OftenAround.suggestions(true, days, 20).isEmpty())
    }
}
