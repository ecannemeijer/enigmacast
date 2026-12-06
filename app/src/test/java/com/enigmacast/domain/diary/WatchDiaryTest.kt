package com.enigmacast.domain.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchDiaryTest {
    private val day = 1_800_000_000L

    @Test
    fun recordsTheHourItWasWatched() {
        val start = WatchDiary.dayStart(day)
        val next = WatchDiary.addSeconds(emptyList(), start, "a", "NPO 1", 60, hour = 20)
        val slot = next.single().slots.single()
        assertEquals(20, slot.hour)
        assertEquals(60, slot.seconds)
        val again = WatchDiary.addSeconds(next, start, "a", "NPO 1", 60, hour = 20)
        assertEquals(120, again.single().slots.single().seconds)
    }

    @Test
    fun withoutAnHourTheClockStaysEmpty() {
        val start = WatchDiary.dayStart(day)
        val next = WatchDiary.addSeconds(emptyList(), start, "a", "NPO 1", 60)
        assertTrue(next.single().slots.isEmpty())
    }

    @Test
    fun addsSecondsPerChannel() {
        val start = WatchDiary.dayStart(day)
        val next = WatchDiary.addSeconds(emptyList(), start, "a", "NPO 1", 60)
        assertEquals(60, next.single().channels.single().seconds)
    }

    @Test
    fun summarizesWeekTopChannels() {
        val start = WatchDiary.dayStart(day)
        val days = WatchDiary.addSeconds(emptyList(), start, "a", "One", 100)
        days + WatchDiary.addSeconds(days, start, "b", "Two", 50)
        val summary = WatchDiary.summarize(
            WatchDiary.addSeconds(
                WatchDiary.addSeconds(emptyList(), start, "a", "One", 100),
                start,
                "b",
                "Two",
                50,
            ),
            day + 100,
        )
        assertTrue(summary.weekSeconds >= 150)
        assertEquals("One", summary.topChannels.first().name)
    }
}