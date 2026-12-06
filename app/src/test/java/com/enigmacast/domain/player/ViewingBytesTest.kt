package com.enigmacast.domain.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewingBytesTest {
    @Test
    fun addsOnlyRealChunks() {
        assertEquals(100L, ViewingBytes.add(40L, 60L))
        assertEquals(40L, ViewingBytes.add(40L, 0L))
        assertEquals(40L, ViewingBytes.add(40L, -5L))
        assertEquals(0L, ViewingBytes.add(-8L, 0L))
    }

    @Test
    fun aNewAddressStartsANewCount() {
        assertEquals(0L, ViewingBytes.rolled("http://a", "http://b", 500L))
        assertEquals(0L, ViewingBytes.rolled(null, "http://a", 500L))
        assertEquals(500L, ViewingBytes.rolled("http://a", "http://a", 500L))
    }

    @Test
    fun formatsLocally() {
        assertEquals("0 B", ViewingBytes.format(0))
        assertEquals("512 B", ViewingBytes.format(512))
        assertEquals("1.0 KB", ViewingBytes.format(1024))
        assertEquals("1.5 KB", ViewingBytes.format(1536))
        assertEquals("10 KB", ViewingBytes.format(10 * 1024L))
        assertEquals("1.5 MB", ViewingBytes.format((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", ViewingBytes.format(2L * 1024 * 1024 * 1024))
    }
}
