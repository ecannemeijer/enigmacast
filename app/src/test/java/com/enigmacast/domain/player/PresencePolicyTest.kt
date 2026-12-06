package com.enigmacast.domain.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresencePolicyTest {
    private val start = 1_000_000_000L

    @Test
    fun offAndUnknownValuesNeverAsk() {
        assertEquals(PresencePolicy.OFF, PresencePolicy.sanitize(0))
        assertEquals(PresencePolicy.OFF, PresencePolicy.sanitize(15))
        assertEquals(PresencePolicy.OFF, PresencePolicy.sanitize(-90))
        assertFalse(PresencePolicy.due(0, start, start, start + 5 * 3_600_000L))
        assertFalse(PresencePolicy.due(15, start, start, start + 5 * 3_600_000L))
    }

    @Test
    fun nothingPlayingNeverAsks() {
        assertFalse(PresencePolicy.due(90, 0L, start, start + 3 * 3_600_000L))
    }

    @Test
    fun asksOnceTheQuietStretchReachesTheWindow() {
        val window = 90 * 60_000L
        assertFalse(PresencePolicy.due(90, start, start, start + window - 1))
        assertTrue(PresencePolicy.due(90, start, start, start + window))
    }

    @Test
    fun aKeyDuringPlaybackResetsTheStretch() {
        val key = start + 80 * 60_000L
        val window = 90 * 60_000L
        assertFalse(PresencePolicy.due(90, start, key, key + window - 1))
        assertTrue(PresencePolicy.due(90, start, key, key + window))
    }

    @Test
    fun aKeyFromBeforePlaybackDoesNotCount() {
        val oldKey = start - 10 * 60_000L
        assertFalse(PresencePolicy.due(90, start, oldKey, start + 90 * 60_000L - 1))
        assertTrue(PresencePolicy.due(90, start, oldKey, start + 90 * 60_000L))
    }
}
