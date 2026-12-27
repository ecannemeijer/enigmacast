package com.enigmacast.playback

import com.enigmacast.playback.BufferPolicy.MB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferPolicyTest {
    @Test
    fun aQuarterOfTheHeapForFilmsWithinBounds() {
        assertEquals(64 * MB, BufferPolicy.targetBytes(256L * MB, BufferPolicy.Kind.VOD))
        assertEquals(128 * MB, BufferPolicy.targetBytes(512L * MB, BufferPolicy.Kind.VOD))
        assertEquals(32 * MB, BufferPolicy.targetBytes(96L * MB, BufferPolicy.Kind.VOD))
        assertEquals(160 * MB, BufferPolicy.targetBytes(2048L * MB, BufferPolicy.Kind.VOD))
    }

    @Test
    fun liveKeepsLessAndNeverFillsTheHeap() {
        assertEquals(16 * MB, BufferPolicy.targetBytes(128L * MB, BufferPolicy.Kind.LIVE))
        assertEquals(64 * MB, BufferPolicy.targetBytes(1024L * MB, BufferPolicy.Kind.LIVE))
        for (heap in listOf(128L, 192L, 256L, 384L, 512L)) {
            val bytes = heap * MB
            assertTrue(BufferPolicy.targetBytes(bytes, BufferPolicy.Kind.LIVE) + BufferPolicy.targetBytes(bytes, BufferPolicy.Kind.VOD) <= bytes / 2)
        }
    }

    @Test
    fun anUnknownHeapUsesASafeDefault() {
        assertEquals(64 * MB, BufferPolicy.targetBytes(Long.MAX_VALUE, BufferPolicy.Kind.VOD))
        assertEquals(64 * MB, BufferPolicy.targetBytes(0, BufferPolicy.Kind.VOD))
    }

    @Test
    fun starvedOnlyAfterTheWholeWait() {
        val s = StarvedBuffer(5_000)
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 0))
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 4_999))
        assertTrue(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 5_000))
        // Fired once; the next answer needs another full wait.
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 5_500))
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 9_000))
        assertTrue(s.update(buffering = true, loading = false, bufferedMs = 100, nowMs = 10_500))
    }

    @Test
    fun loadingOrBufferedOrPlayingIsNotStarved() {
        val s = StarvedBuffer(1_000)
        s.update(true, false, 0, 0)
        // A torrent read that waits for pieces is still loading: never cut off.
        assertFalse(s.update(buffering = true, loading = true, bufferedMs = 0, nowMs = 2_000))
        s.update(true, false, 0, 3_000)
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 800, nowMs = 5_000))
        s.update(true, false, 0, 6_000)
        assertFalse(s.update(buffering = false, loading = false, bufferedMs = 0, nowMs = 8_000))
        s.update(true, false, 0, 9_000)
        s.reset()
        assertFalse(s.update(buffering = true, loading = false, bufferedMs = 0, nowMs = 9_500))
    }

    @Test
    fun quickStartOnlyShortensTheFirstStartOfTheStableBuffer() {
        val custom = BufferPolicy.LiveDurations(1_500, 5_000, 500, 1_000)
        assertEquals(BufferPolicy.LiveDurations(2_000, 15_000, 350, 2_000), BufferPolicy.live(lowLatency = false, fastStart = true, custom = custom))
        assertEquals(BufferPolicy.LiveDurations(2_000, 15_000, 2_000, 2_000), BufferPolicy.live(lowLatency = false, fastStart = false, custom = custom))
        assertEquals(custom, BufferPolicy.live(lowLatency = true, fastStart = true, custom = custom))
    }

    @Test
    fun liveBufferValuesStayInTheOrderMedia3Needs() {
        val odd = BufferPolicy.LiveDurations(minMs = 1_000, maxMs = 400, playbackMs = 3_000, rebufferMs = 0)
        assertEquals(BufferPolicy.LiveDurations(1_000, 1_000, 1_000, 250), BufferPolicy.live(lowLatency = true, fastStart = false, custom = odd))
    }

    @Test
    fun torrentBuffersAreLongerThanVod() {
        val d = BufferPolicy.TORRENT
        assertEquals(5_000, d.playbackMs)
        assertEquals(10_000, d.rebufferMs)
        assertEquals(30_000, d.minMs)
        assert(d.maxMs >= d.minMs)
    }

    @Test
    fun torrentByteCapGrowsOnlyWithMemory() {
        val mb = 1L shl 20
        // 2 GB TV, 192 MB heap, low RAM: same as VOD, no larger.
        assertEquals(BufferPolicy.targetBytes(192 * mb, BufferPolicy.Kind.VOD), BufferPolicy.torrentTargetBytes(192 * mb, lowRam = true))
        // 256 MB heap: 30 %, more than VOD's.
        val big = BufferPolicy.torrentTargetBytes(256 * mb, lowRam = false)
        assert(big > BufferPolicy.targetBytes(256 * mb, BufferPolicy.Kind.VOD))
        // Never above 192 MB, never more than 30 % of the heap.
        assertEquals((192 * mb).toInt(), BufferPolicy.torrentTargetBytes(2048 * mb, lowRam = false))
        assert(BufferPolicy.torrentTargetBytes(128 * mb, lowRam = false) <= (128 * mb * 0.30).toInt())
    }

    @Test
    fun torrentByteCapGrowsWithBitrateWithinMemoryLimits() {
        val mb = 1L shl 20
        val gb = 1L shl 30
        val base = BufferPolicy.torrentTargetBytes(256 * mb, lowRam = false)
        // Unknown bitrate: plain cap.
        assertEquals(base, BufferPolicy.torrentTargetBytes(256 * mb, false, 0, 2 * gb))
        // Low bitrate: not below the plain cap.
        assertEquals(base, BufferPolicy.torrentTargetBytes(256 * mb, false, 4_000_000, 2 * gb))
        // 40 Mbit/s: 60 s is 300 MB, limited to 40 % of a 256 MB heap.
        assertEquals((256 * mb * 0.40).toInt(), BufferPolicy.torrentTargetBytes(256 * mb, false, 40_000_000, 2 * gb))
        // 512 MB heap, 80 Mbit/s, plenty free: grows to 40 % of the heap.
        assertEquals((512 * mb * 0.40).toInt(), BufferPolicy.torrentTargetBytes(512 * mb, false, 80_000_000, 2 * gb))
        // Little free memory: no growth, but never below the plain cap.
        assertEquals(BufferPolicy.torrentTargetBytes(512 * mb, false), BufferPolicy.torrentTargetBytes(512 * mb, false, 80_000_000, 400 * mb))
        // Low-RAM device: VOD cap regardless of bitrate.
        assertEquals(BufferPolicy.torrentTargetBytes(192 * mb, true), BufferPolicy.torrentTargetBytes(192 * mb, true, 80_000_000, 2 * gb))
    }
}
