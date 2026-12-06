package com.enigmacast.domain.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgeGateTest {
    @Test fun offAndUnknownLimitsStayOff() {
        assertEquals(AgeGate.OFF, AgeGate.sanitize(0))
        assertEquals(AgeGate.OFF, AgeGate.sanitize(7))
        assertEquals(AgeGate.OFF, AgeGate.sanitize(-1))
        assertEquals(12, AgeGate.sanitize(12))
    }

    @Test fun blankAndUnknownCertificationsAreNotAnAge() {
        assertNull(AgeGate.minimumAge(""))
        assertNull(AgeGate.minimumAge("   "))
        assertNull(AgeGate.minimumAge("NR"))
        assertNull(AgeGate.minimumAge("Not Rated"))
        assertNull(AgeGate.minimumAge("Season 2"))
        assertFalse(AgeGate.aboveLimit("NR", 12))
        assertFalse(AgeGate.aboveLimit("", 6))
    }

    @Test fun namedAndNumericCertificates() {
        assertEquals(0, AgeGate.minimumAge("AL"))
        assertEquals(0, AgeGate.minimumAge("G"))
        assertEquals(0, AgeGate.minimumAge("U"))
        assertEquals(0, AgeGate.minimumAge("TP"))
        assertEquals(6, AgeGate.minimumAge("PG"))
        assertEquals(6, AgeGate.minimumAge("6"))
        assertEquals(12, AgeGate.minimumAge("12A"))
        assertEquals(13, AgeGate.minimumAge("PG-13"))
        assertEquals(14, AgeGate.minimumAge("TV-14"))
        assertEquals(16, AgeGate.minimumAge("16"))
        assertEquals(17, AgeGate.minimumAge("R"))
        assertEquals(17, AgeGate.minimumAge("TV-MA"))
        assertEquals(18, AgeGate.minimumAge("18+"))
        assertEquals(18, AgeGate.minimumAge("NC-17"))
        assertEquals(12, AgeGate.minimumAge("-12"))
        assertEquals(7, AgeGate.minimumAge("7+"))
        assertEquals(13, AgeGate.minimumAge("13A"))
    }

    @Test fun limitBlocksOnlyOlderRatings() {
        assertFalse(AgeGate.aboveLimit("12", 12))
        assertFalse(AgeGate.aboveLimit("PG", 12))
        assertFalse(AgeGate.aboveLimit("6", 12))
        assertTrue(AgeGate.aboveLimit("PG-13", 12))
        assertTrue(AgeGate.aboveLimit("16", 12))
        assertTrue(AgeGate.aboveLimit("R", 12))
        assertTrue(AgeGate.aboveLimit("18", 16))
        assertFalse(AgeGate.aboveLimit("16", 16))
        assertFalse(AgeGate.aboveLimit("18", AgeGate.OFF))
        assertFalse(AgeGate.aboveLimit("18", 99))
    }

    @Test fun pinIsAskedOnlyWithALimitAPinAndNoHotel() {
        assertFalse(AgeGate.asksPin("18", AgeGate.OFF, hotel = false, hasPin = true))
        assertFalse(AgeGate.asksPin("18", 12, hotel = true, hasPin = true))
        assertFalse(AgeGate.asksPin("18", 12, hotel = false, hasPin = false))
        assertFalse(AgeGate.asksPin("12", 12, hotel = false, hasPin = true))
        assertFalse(AgeGate.asksPin("", 12, hotel = false, hasPin = true))
        assertTrue(AgeGate.asksPin("16", 12, hotel = false, hasPin = true))
        assertTrue(AgeGate.asksPin("pg-13", 12, hotel = false, hasPin = true))
    }

    @Test fun ageLimitStaysOnTheProfileWhenTheNameChanges() {
        val state = ProfileRules.ensureDefault(ProfileState(), "Me")
        val limited = ProfileRules.setAgeLimit(state, state.active.id, 12)
        assertEquals(12, limited.active.ageLimit)
        val renamed = ProfileRules.edit(limited, limited.active.id, "Alex", 2)
        assertEquals(12, renamed.active.ageLimit)
        assertEquals("Alex", renamed.active.name)
        assertEquals(AgeGate.OFF, ProfileRules.setAgeLimit(limited, limited.active.id, 7).active.ageLimit)
    }
}
