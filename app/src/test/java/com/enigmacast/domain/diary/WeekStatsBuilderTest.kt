package com.enigmacast.domain.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekStatsBuilderTest {
    private val day = 86_400L
    private val today = WatchDiary.dayStart(1_800_000_000L)
    private val now = today + 20 * 3600
    private val sat = "1:0:1:1234:3E8:1:C00000:0:0:0"
    private val sat2 = "1:0:19:283D:3FB:1:C00000:0:0:0"

    private fun diary(vararg entries: Triple<Int, String, Long>): List<WatchDiaryDay> {
        var days = emptyList<WatchDiaryDay>()
        for ((back, key, seconds) in entries) {
            days = WatchDiary.addSeconds(days, today - back * day, key, "Ch " + key.takeLast(3), seconds)
        }
        return days
    }

    @Test
    fun splitsSatelliteAndIptvByKey() {
        assertEquals(WeekSource.SATELLITE, WeekStatsBuilder.sourceOf(sat))
        assertEquals(WeekSource.IPTV, WeekStatsBuilder.sourceOf("12345"))
        assertEquals(WeekSource.IPTV, WeekStatsBuilder.sourceOf("m3u-abc"))
    }

    @Test
    fun sevenDayBarsEndTodayAndSumThisWeek() {
        val stats = WeekStatsBuilder.build(diary(Triple(0, sat, 600), Triple(2, "10", 300), Triple(6, sat, 120), Triple(7, sat, 900)), now)
        assertEquals(7, stats.days.size)
        assertEquals(today, stats.days.last().dayEpochSec)
        assertTrue(stats.days.last().today)
        assertEquals(today - 6 * day, stats.days.first().dayEpochSec)
        assertEquals(120L, stats.days.first().seconds)
        assertEquals(1020L, stats.thisWeekSeconds)
        assertEquals(900L, stats.lastWeekSeconds)
        assertEquals(3, stats.activeDays)
    }

    @Test
    fun lastWeekIgnoresOlderDays() {
        val stats = WeekStatsBuilder.build(diary(Triple(13, sat, 60), Triple(14, sat, 600)), now)
        assertEquals(60L, stats.lastWeekSeconds)
        assertFalse(stats.hasThisWeek)
        assertTrue(stats.hasAnything)
    }

    @Test
    fun changePercentComparesWithLastWeek() {
        val stats = WeekStatsBuilder.build(diary(Triple(0, sat, 1500), Triple(8, sat, 1000)), now)
        assertEquals(50, stats.changePercent)
        val none = WeekStatsBuilder.build(diary(Triple(0, sat, 1500)), now)
        assertNull(none.changePercent)
    }

    @Test
    fun topChannelsAndSources() {
        val stats = WeekStatsBuilder.build(
            diary(Triple(0, sat, 100), Triple(1, sat, 200), Triple(0, "10", 500), Triple(3, sat2, 50), Triple(9, "11", 9999)),
            now,
        )
        assertEquals(listOf("10", sat, sat2), stats.topChannels.map { it.key })
        assertEquals(300L, stats.topChannels[1].seconds)
        assertEquals(WeekSource.IPTV, stats.topChannels[0].source)
        assertEquals(350L, stats.satelliteSeconds)
        assertEquals(500L, stats.iptvSeconds)
        assertEquals(3, stats.distinctChannels)
    }

    @Test
    fun streakCountsBackFromTodayOrYesterday() {
        val a = WeekStatsBuilder.build(diary(Triple(0, sat, 60), Triple(1, sat, 60), Triple(2, sat, 60), Triple(4, sat, 60)), now)
        assertEquals(3, a.streakDays)
        val b = WeekStatsBuilder.build(diary(Triple(1, sat, 60), Triple(2, sat, 60)), now)
        assertEquals(2, b.streakDays)
        val c = WeekStatsBuilder.build(diary(Triple(3, sat, 60)), now)
        assertEquals(0, c.streakDays)
    }

    @Test
    fun busiestDayAndDayParts() {
        var days = diary(Triple(0, sat, 60), Triple(2, sat, 600))
        days = WatchDiary.addSeconds(days, today, sat, "A", 60, hour = 21)
        days = WatchDiary.addSeconds(days, today - 2 * day, sat, "A", 600, hour = 8)
        days = WatchDiary.addSeconds(days, today - 9 * day, sat, "A", 600, hour = 14)
        val stats = WeekStatsBuilder.build(days, now)
        assertEquals(today - 2 * day, stats.busiestDayEpochSec)
        assertEquals(1200L, stats.busiestDaySeconds)
        assertEquals(600L, stats.dayParts[DayPart.MORNING.ordinal])
        assertEquals(60L, stats.dayParts[DayPart.EVENING.ordinal])
        assertEquals(0L, stats.dayParts[DayPart.AFTERNOON.ordinal])
        assertTrue(stats.hasDayParts)
    }

    @Test
    fun emptyDiaryIsEmpty() {
        val stats = WeekStatsBuilder.build(emptyList(), now)
        assertFalse(stats.hasAnything)
        assertEquals(7, stats.days.size)
        assertTrue(stats.topChannels.isEmpty())
        assertNull(stats.busiestDayEpochSec)
    }
}
