package com.enigmacast.domain.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentProfilesTest {
    private val gib = 1L shl 30

    @Test fun tclLikeTvGetsLight() {
        val tv = DeviceResources(lowRam = false, memoryClassMb = 192, totalMemBytes = (2.8 * gib).toLong(), cores = 4)
        assertEquals(TorrentProfiles.LIGHT, TorrentProfiles.choose(tv))
    }

    @Test fun strongDeviceKeepsStrong() {
        val box = DeviceResources(lowRam = false, memoryClassMb = 512, totalMemBytes = 8 * gib, cores = 8)
        assertEquals(TorrentProfiles.STRONG, TorrentProfiles.choose(box))
    }

    @Test fun lowRamFlagAloneMeansLight() {
        assertEquals(TorrentProfiles.LIGHT, TorrentProfiles.choose(DeviceResources(true, 512, 8 * gib, 8)))
    }

    @Test fun unknownValuesDoNotForceLight() {
        assertEquals(TorrentProfiles.STRONG, TorrentProfiles.choose(DeviceResources(false, 0, 0, 0)))
    }

    @Test fun lightProfileIsWithinAgreedRange() {
        val l = TorrentProfiles.LIGHT
        assertTrue(l.connections in 50..70)
        assertTrue(l.connectionSpeed in 20..30)
        assertTrue(l.diskThreads in 2..4)
        assertEquals(3, l.requestQueueTime)
        assertTrue(l.maxOutRequestQueue < TorrentProfiles.STRONG.maxOutRequestQueue / 2)
    }
}