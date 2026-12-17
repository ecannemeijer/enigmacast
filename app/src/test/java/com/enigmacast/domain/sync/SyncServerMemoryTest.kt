package com.enigmacast.domain.sync

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncServerMemoryTest {
    @Test
    fun olderServerWithoutMemoryGivesNothing() {
        assertNull(SyncServerMemory.of(null, null))
        assertNull(SyncServerMemory.of(100, null))
        assertNull(SyncServerMemory.of(null, 100))
        assertNull(SyncServerMemory.of(10, 0))
        assertNull(SyncServerMemory.of(-1, 100))
    }

    @Test
    fun availableIsCappedAtTotal() {
        assertEquals(SyncServerMemory(100, 100), SyncServerMemory.of(200, 100))
    }

    @Test
    fun formatsMegabytesAndGigabytes() {
        assertEquals("184 MB", SyncServerMemory.format(187_904L * 1024, Locale.US))
        assertEquals("495 MB", SyncServerMemory.format(506_472L * 1024, Locale.US))
        assertEquals("1.5 GB", SyncServerMemory.format(1536L * 1024 * 1024, Locale.US))
        assertEquals("0 MB", SyncServerMemory.format(0, Locale.US))
    }

    @Test
    fun percentFree() {
        assertEquals(37, SyncServerMemory(187_904L * 1024, 506_472L * 1024).percentFree)
    }
}
