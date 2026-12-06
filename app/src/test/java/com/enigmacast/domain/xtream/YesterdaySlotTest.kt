package com.enigmacast.domain.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class YesterdaySlotTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val now = ZonedDateTime.of(2026, 6, 15, 20, 15, 0, 0, zone)
    private val nowSec = now.toEpochSecond()

    private fun epg(title: String, start: ZonedDateTime, hours: Long) =
        XtreamEpg(title, start.toEpochSecond(), start.plusHours(hours).toEpochSecond())

    @Test fun theProgrammeCoveringYesterdayAtThisClock() {
        val yesterday = now.minusDays(1)
        val on = epg("News", yesterday.minusHours(1), 2)
        val before = epg("Early", yesterday.minusHours(4), 1)
        val after = epg("Later", yesterday.plusHours(2), 1)
        assertEquals("News", YesterdaySlot.programme(listOf(before, after, on), nowSec, zone)?.title)
    }

    @Test fun aGapOrAnEmptyListHasNoSlot() {
        assertNull(YesterdaySlot.programme(emptyList(), nowSec, zone))
        val yesterday = now.minusDays(1)
        val missed = epg("Early", yesterday.minusHours(5), 1)
        assertNull(YesterdaySlot.programme(listOf(missed), nowSec, zone))
    }

    @Test fun theLaterStartWinsWhenListingsOverlap() {
        val yesterday = now.minusDays(1)
        val long = epg("Long", yesterday.minusHours(3), 5)
        val later = epg("Update", yesterday.minusMinutes(10), 1)
        assertEquals("Update", YesterdaySlot.programme(listOf(long, later), nowSec, zone)?.title)
    }

    @Test fun theSlotPlaysOnlyThroughTheExistingArchiveWindow() {
        val yesterday = now.minusDays(1)
        val on = epg("News", yesterday.minusHours(1), 2)
        val live = XtreamItem("1", "One", XtreamSection.LIVE, "c", archiveDays = 0)
        val archive = live.copy(archiveDays = 7)
        assertFalse(Catchup.canPlay(live, on, nowSec))
        assertTrue(Catchup.canPlay(archive, on, nowSec))
        assertEquals(on, YesterdaySlot.programme(listOf(on), nowSec, zone))
    }
}
