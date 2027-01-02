package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import com.enigmacast.playback.TorrentLoadControl.BitrateSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class TorrentLoadControlTest {
    private val mb = 1L shl 20
    private val gb = 1L shl 30

    private fun tracks(vararg bitrates: Int): Array<ExoTrackSelection?> = bitrates.map { bitrate ->
        val b = Format.Builder().setSampleMimeType("video/avc")
        if (bitrate > 0) b.setAverageBitrate(bitrate)
        val format = b.build()
        java.lang.reflect.Proxy.newProxyInstance(
            ExoTrackSelection::class.java.classLoader,
            arrayOf(ExoTrackSelection::class.java),
        ) { _, method, _ ->
            if (method.name == "getSelectedFormat") format
            else when (method.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Long.TYPE -> 0L
                java.lang.Integer.TYPE -> 0
                else -> null
            }
        } as ExoTrackSelection
    }.toTypedArray()

    private fun params(durationUs: Long = 7_200_000_000L): LoadControl.Parameters {
        val uid = Any()
        val timeline: Timeline = if (durationUs > 0) {
            SinglePeriodTimeline(durationUs, true, false, false, null, androidx.media3.common.MediaItem.EMPTY)
        } else Timeline.EMPTY
        val period = if (timeline.isEmpty) Any() else timeline.getUidOfPeriod(0)
        return LoadControl.Parameters(
            PlayerId.UNSET, timeline, MediaSource.MediaPeriodId(if (period == uid) uid else period),
            0L, 0L, 1f, true, false, C.TIME_UNSET, C.TIME_UNSET,
        )
    }

    private fun control(
        lowRam: Boolean = false,
        avail: Long = 2 * gb,
        estimate: (Long) -> Long,
    ) = TorrentLoadControl(
        lowRam = lowRam,
        availMem = { avail },
        baseTargetBytes = BufferPolicy.torrentTargetBytes(Runtime.getRuntime().maxMemory(), lowRam),
        durations = BufferPolicy.TORRENT,
        estimatedBitrate = estimate,
    )

    private fun expected(bitrate: Long, lowRam: Boolean = false, avail: Long = 2 * gb) =
        BufferPolicy.torrentTargetBytes(Runtime.getRuntime().maxMemory(), lowRam, bitrate, avail)

    // Use the public player lifecycle, as ExoPlayer does.
    private fun TorrentLoadControl.selectTracks(parameters: LoadControl.Parameters, selections: Array<out ExoTrackSelection?>): Int {
        onPrepared(PlayerId.UNSET)
        onTracksSelected(parameters, TrackGroupArray(), selections)
        return targetBytes
    }

    @Test fun knownFormatBitrateWinsWithoutAskingForEstimate() {
        val c = control { error("estimate should not be used") }
        assertEquals(expected(20_000_000L + 640_000L), c.selectTracks(params(), tracks(20_000_000, 640_000)))
        assertEquals(
            TorrentLoadControl.Bitrate(20_000_000L, BitrateSource.FORMAT),
            TorrentLoadControl.resolve(20_000_000L) { 40_000_000L },
        )
    }

    @Test fun unknownFormatBitrateUsesFileSizeAndDuration() {
        val fileSize = 9_000_000_000L
        var seen = 0L
        val c = control { duration ->
            seen = duration
            if (duration > 0) fileSize * 1000 / duration * 8 else 0L
        }
        val result = c.selectTracks(params(), tracks(0, 0))
        assertEquals(7_200_000L, seen)
        assertEquals(expected(10_000_000L), result)
        assertEquals(result, c.targetBytes)
    }

    @Test fun fallbackAppliesOnlyWhenUnknown() {
        assertEquals(BitrateSource.ESTIMATE, TorrentLoadControl.resolve(-1L) { 12_000_000L }.source)
        assertEquals(12_000_000L, TorrentLoadControl.resolve(0L) { 12_000_000L }.bps)
        assertEquals(
            TorrentLoadControl.Bitrate(0L, BitrateSource.UNKNOWN),
            TorrentLoadControl.resolve(0L) { 0L },
        )
        assertEquals(BitrateSource.UNKNOWN, TorrentLoadControl.resolve(0L) { -5L }.source)
    }

    @Test fun noBitrateAndNoEstimateKeepsPlainCap() {
        val c = control { 0L }
        assertEquals(expected(0L), c.selectTracks(params(0L), tracks(0)))
        val failing = control { error("unavailable") }
        assertEquals(expected(0L), failing.selectTracks(params(), tracks(0)))
    }

    @Test fun estimatedBitrateKeepsAllMemoryCaps() {
        val huge = 200_000_000L
        val c = control { huge }
        assertEquals(expected(huge), c.selectTracks(params(), tracks(0)))
        val heap = Runtime.getRuntime().maxMemory()
        val base = BufferPolicy.torrentTargetBytes(heap, false)
        assertTrue(c.targetBytes >= base)
        assertTrue(c.targetBytes <= maxOf(base.toLong(), minOf((heap * 0.40).toLong(), 256 * mb)))

        val low = control(lowRam = true) { huge }
        assertEquals(BufferPolicy.torrentTargetBytes(heap, true), low.selectTracks(params(), tracks(0)))

        val scarce = control(avail = 100 * mb) { huge }
        assertEquals(base, scarce.selectTracks(params(), tracks(0)))

        fun target(heapMb: Long, avail: Long, bits: Long = huge, lowRam: Boolean = false): Int {
            val chosen = TorrentLoadControl.resolve(0L) { bits }
            return BufferPolicy.torrentTargetBytes(heapMb * mb, lowRam, chosen.bps, avail)
        }
        assertEquals((512 * mb * 0.40).toInt(), target(512, 2 * gb))
        assertEquals((256 * mb).toInt(), target(2048, 4 * gb))
        assertEquals((700 * mb * 0.25).toInt(), target(512, 700 * mb))
        assertEquals(BufferPolicy.torrentTargetBytes(512 * mb, false), target(512, 2 * gb, bits = 1_000_000L))
        assertEquals(BufferPolicy.torrentTargetBytes(192 * mb, true), target(192, 2 * gb, lowRam = true))
    }

    @Test fun estimateArrivingAfterTrackSelectionUpdatesBuffer() {
        var estimate = 0L
        val c = control { estimate }
        val p = params()
        val t = tracks(0)
        c.onPrepared(PlayerId.UNSET)
        c.onTracksSelected(p, TrackGroupArray(), t)
        assertEquals(expected(0L), c.targetBytes)
        estimate = 40_000_000L
        c.shouldContinueLoading(p)
        assertEquals(expected(40_000_000L), c.targetBytes)
        c.onReleased(PlayerId.UNSET)
    }
}
