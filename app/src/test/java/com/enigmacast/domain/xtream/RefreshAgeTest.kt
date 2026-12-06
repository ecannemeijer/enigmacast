package com.enigmacast.domain.xtream

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshAgeTest {
    private val now = 1_700_000_000_000L

    @Test fun missingOrFutureStampHasNoAge() {
        assertEquals(RefreshAge.Unit.NONE, RefreshAge.of(0L, now).unit)
        assertEquals(RefreshAge.Unit.NONE, RefreshAge.of(-1L, now).unit)
        assertEquals(RefreshAge.Unit.NONE, RefreshAge.of(now + 1, now).unit)
    }

    @Test fun bucketsFollowTheStoredStamp() {
        assertEquals(RefreshAge.Unit.NOW, RefreshAge.of(now - 30_000L, now).unit)
        assertEquals(RefreshAge.Unit.NOW, RefreshAge.of(now - 59_000L, now).unit)
        val minutes = RefreshAge.of(now - 60_000L, now)
        assertEquals(RefreshAge.Unit.MINUTES, minutes.unit)
        assertEquals(1, minutes.count)
        assertEquals(59, RefreshAge.of(now - 59 * 60_000L, now).count)
        val hours = RefreshAge.of(now - 60 * 60_000L, now)
        assertEquals(RefreshAge.Unit.HOURS, hours.unit)
        assertEquals(1, hours.count)
        assertEquals(23, RefreshAge.of(now - 23 * 60 * 60_000L, now).count)
        val days = RefreshAge.of(now - 24 * 60 * 60_000L, now)
        assertEquals(RefreshAge.Unit.DAYS, days.unit)
        assertEquals(1, days.count)
        assertEquals(3, RefreshAge.of(now - 3 * 24 * 60 * 60_000L, now).count)
    }
}
