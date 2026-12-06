package com.enigmacast.domain.films

import com.enigmacast.domain.films.FilmTestData.film
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class EveningFitTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val evening = ZonedDateTime.of(2026, 1, 15, 19, 0, 0, 0, zone)
    private val nowMs = evening.toInstant().toEpochMilli()
    private val nowSec = nowMs / 1000

    @Test
    fun offAndUnknownValuesStayOff() {
        assertEquals(EveningFit.OFF, EveningFit.sanitize(0))
        assertEquals(EveningFit.OFF, EveningFit.sanitize(999))
        assertEquals(EveningFit.OFF, EveningFit.sanitize(-30))
        assertNull(EveningFit.deadlineSec(nowMs, zone, 0))
        assertEquals("", EveningFit.clockLabel(0))
    }

    @Test
    fun deadlineIsTonightUntilTheClockPasses() {
        val at23 = ZonedDateTime.of(2026, 1, 15, 23, 0, 0, 0, zone).toEpochSecond()
        assertEquals(at23, EveningFit.deadlineSec(nowMs, zone, 23 * 60))
        assertEquals("23:00", EveningFit.clockLabel(23 * 60))
        val past = ZonedDateTime.of(2026, 1, 15, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertNull(EveningFit.deadlineSec(past, zone, 23 * 60))
    }

    @Test
    fun afterMidnightIsStillThisSitting() {
        val halfPast = ZonedDateTime.of(2026, 1, 16, 0, 30, 0, 0, zone).toEpochSecond()
        assertEquals(halfPast, EveningFit.deadlineSec(nowMs, zone, 24 * 60 + 30))
        assertEquals("00:30", EveningFit.clockLabel(24 * 60 + 30))
        val justBefore = ZonedDateTime.of(2026, 1, 16, 0, 10, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(halfPast, EveningFit.deadlineSec(justBefore, zone, 24 * 60 + 30))
    }

    @Test
    fun morningAfterTheClockHidesTheRow() {
        val breakfast = ZonedDateTime.of(2026, 1, 16, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertNull(EveningFit.deadlineSec(breakfast, zone, 24 * 60 + 30))
    }

    @Test
    fun noonStillShowsAnEveningClock() {
        val noon = ZonedDateTime.of(2026, 1, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val at23 = ZonedDateTime.of(2026, 1, 15, 23, 0, 0, 0, zone).toEpochSecond()
        assertEquals(at23, EveningFit.deadlineSec(noon, zone, 23 * 60))
    }

    @Test
    fun onlyProgrammesThatFinishInTimeAreKept() {
        val deadline = EveningFit.deadlineSec(nowMs, zone, 23 * 60)!!
        val finishes = film(1, 8.0, 2000, begin = nowSec + 30 * 60, minutes = 90)
        val tooLong = film(2, 9.0, 2000, begin = nowSec + 30 * 60, minutes = 240)
        val ended = film(3, 8.0, 2000, begin = nowSec - 3 * 3600, minutes = 60)
        val plan = EveningFit.plan(listOf(finishes, tooLong, ended), nowSec, deadline)
        assertEquals(listOf(1), plan?.fits?.map { it.movie.id })
        assertTrue((plan?.spareMin?.get(finishes.key) ?: -1) > 0)
    }

    @Test
    fun theEarlierClockWinsAndAnIdleTimerChangesNothing() {
        val at23 = EveningFit.deadlineSec(nowMs, zone, 23 * 60)!!
        assertEquals(at23, EveningFit.sitting(at23, 0L, nowMs)?.deadlineSec)
        assertEquals(false, EveningFit.sitting(at23, 0L, nowMs)?.limitedBySleep)
        assertNull(EveningFit.sitting(null, 0L, nowMs))
        assertNull(EveningFit.sitting(null, nowMs - 1_000L, nowMs))
    }

    @Test
    fun aRunningSleepTimerPullsTheRowForward() {
        val at23 = EveningFit.deadlineSec(nowMs, zone, 23 * 60)!!
        val timerMs = nowMs + 90 * 60_000L
        val sitting = EveningFit.sitting(at23, timerMs, nowMs)
        assertEquals(timerMs / 1000, sitting?.deadlineSec)
        assertEquals(true, sitting?.limitedBySleep)
        val onlyTimer = EveningFit.sitting(null, timerMs, nowMs)
        assertEquals(timerMs / 1000, onlyTimer?.deadlineSec)
        assertEquals(true, onlyTimer?.limitedBySleep)
    }

    @Test
    fun aLaterTimerLeavesTheWindDownClock() {
        val at23 = EveningFit.deadlineSec(nowMs, zone, 23 * 60)!!
        val timerMs = nowMs + 6 * 3_600_000L
        val sitting = EveningFit.sitting(at23, timerMs, nowMs)
        assertEquals(at23, sitting?.deadlineSec)
        assertEquals(false, sitting?.limitedBySleep)
        assertNull(EveningFit.sitting(null, nowMs + 13 * 3_600_000L, nowMs))
    }

    @Test
    fun endingOnTheClockFitsAndOneSecondLaterDoesNot() {
        val deadline = nowSec + 2 * 3600
        assertEquals(false, EveningFit.endsAfter(deadline, deadline))
        assertEquals(true, EveningFit.endsAfter(deadline + 1, deadline))
        assertEquals(false, EveningFit.endsAfter(deadline + 1, null))
    }

    @Test
    fun aProgrammeThatEndsOnTheDeadlineStillFits() {
        val deadline = nowSec + 2 * 3600
        val exact = film(1, 7.0, 500, begin = nowSec, minutes = 120)
        assertEquals(listOf(1), EveningFit.plan(listOf(exact), nowSec, deadline)?.fits?.map { it.movie.id })
        assertEquals(0, EveningFit.plan(listOf(exact), nowSec, deadline)?.spareMin?.get(exact.key))
    }

    @Test
    fun doubleBillPrefersTheBetterPairThatSitsClose() {
        val deadline = nowSec + 6 * 3600
        val first = film(1, 8.0, 4000, begin = nowSec + 10 * 60, minutes = 90)
        val second = film(2, 7.5, 4000, begin = first.event.endEpochSec + 10 * 60, minutes = 90)
        val far = film(3, 9.5, 4000, begin = first.event.endEpochSec + 3 * 3600, minutes = 90)
        val sameFilmLater = film(1, 8.0, 4000, begin = first.event.endEpochSec + 15 * 60, minutes = 80)
        val plan = EveningFit.plan(listOf(first, second, far, sameFilmLater), nowSec, deadline)
        assertEquals(1, plan?.doubleBill?.first?.movie?.id)
        assertEquals(2, plan?.doubleBill?.second?.movie?.id)
        assertEquals(10, plan?.doubleBill?.gapMin)
    }

    @Test
    fun twoEpisodesOfOneSeriesCanBeADoubleBill() {
        val deadline = nowSec + 4 * 3600
        val first = film(7, 8.0, 1000, begin = nowSec + 600, minutes = 45).let { it.copy(movie = it.movie.copy(isSeries = true)) }
        val second = film(7, 8.0, 1000, begin = first.event.endEpochSec + 5 * 60, minutes = 45).let { it.copy(movie = it.movie.copy(isSeries = true)) }
        val bill = EveningFit.doubleBill(listOf(first, second), deadline)
        assertEquals(first.key, bill?.first?.key)
        assertEquals(second.key, bill?.second?.key)
    }

    @Test
    fun offDoesNotInsertARow() {
        val rows = listOf(HomeRow(RowKind.TONIGHT, listOf(film(1, 7.0, 100, begin = nowSec + 3600))))
        assertEquals(rows, EveningFit.place(rows, emptyList()))
        assertNull(EveningFit.plan(rows[0].films, nowSec, null))
    }

    @Test
    fun theRowSitsAfterTonight() {
        val tonight = film(1, 7.0, 100, begin = nowSec + 3600)
        val fits = film(2, 8.0, 100, begin = nowSec + 600, minutes = 50)
        val rows = listOf(
            HomeRow(RowKind.NOW, listOf(film(3, 6.0, 100, begin = nowSec - 600, minutes = 90))),
            HomeRow(RowKind.TONIGHT, listOf(tonight)),
            HomeRow(RowKind.TOP_RATED, listOf(tonight, fits)),
        )
        val placed = EveningFit.place(rows, listOf(fits))
        assertEquals(listOf(RowKind.NOW, RowKind.TONIGHT, RowKind.FITS, RowKind.TOP_RATED), placed.map { it.kind })
        assertEquals(listOf(2), placed[2].films.map { it.movie.id })
    }

    @Test
    fun continueWatchingNeedsTwoTitlesInsideTheClock() {
        val deadline = nowSec + 90 * 60
        val one = EveningFit.VodRemainder("a", "Dune", 40 * 60)
        assertNull(EveningFit.vodBill(listOf(one), nowSec, deadline))
        assertNull(EveningFit.vodBill(listOf(one, EveningFit.VodRemainder("b", "Alien", 80 * 60)), nowSec, deadline))
        assertNull(EveningFit.vodBill(listOf(one, EveningFit.VodRemainder("b", "Alien", 20 * 60)), nowSec, null))
        val bill = EveningFit.vodBill(
            listOf(one, EveningFit.VodRemainder("b", "Alien", 30 * 60)),
            nowSec,
            deadline,
        )
        assertEquals("Dune", bill?.firstTitle)
        assertEquals("Alien", bill?.secondTitle)
        assertEquals(20, bill?.spareMin)
    }

    @Test
    fun theTighterContinueWatchingPairWinsAndTwoEpisodesAreAllowed() {
        val deadline = nowSec + 100 * 60
        val loose = listOf(
            EveningFit.VodRemainder("a", "Short", 10 * 60),
            EveningFit.VodRemainder("b", "Also short", 10 * 60),
            EveningFit.VodRemainder("c", "Pilot", 45 * 60, seriesKey = "show"),
            EveningFit.VodRemainder("d", "Next", 50 * 60, seriesKey = "show"),
        )
        val bill = EveningFit.vodBill(loose, nowSec, deadline)
        assertEquals("Pilot", bill?.firstTitle)
        assertEquals("Next", bill?.secondTitle)
        assertEquals(5, bill?.spareMin)
    }

    @Test
    fun aWatchedResumeIsNotAContinueWatchingTitle() {
        assertNull(
            EveningFit.remainder("k", "m", "Done", null, null, 0, 0, positionMs = 95 * 60_000, durationMs = 100 * 60_000),
        )
        val left = EveningFit.remainder("k", "e", "Ep", "Show", "s1", 1, 2, positionMs = 10 * 60_000, durationMs = 40 * 60_000)
        assertEquals("Show S1E2", left?.title)
        assertEquals(30 * 60, left?.remainingSec?.toInt())
        assertEquals("s1", left?.seriesKey)
        assertNull(EveningFit.remainder("k", "s", "Fav", null, null, 0, 0, 1, 1))
    }

    @Test
    fun theContinueWatchingLineUsesTheWindDownRowWhenItExists() {
        assertEquals(2, EveningFit.vodCaptionAt(listOf(RowKind.NOW, RowKind.TONIGHT, RowKind.FITS)))
        assertEquals(1, EveningFit.vodCaptionAt(listOf(RowKind.NOW, RowKind.TONIGHT)))
        assertEquals(0, EveningFit.vodCaptionAt(listOf(RowKind.NOW)))
        assertEquals(-1, EveningFit.vodCaptionAt(listOf(RowKind.TOP_RATED)))
    }
}
