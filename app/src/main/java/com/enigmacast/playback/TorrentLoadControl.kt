package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Torrent load control whose byte cap follows the stream's bitrate: a high-bitrate film may hold
 * more bytes (see [BufferPolicy.torrentTargetBytes]), so the 30-60 s buffer is not cut short by
 * the byte cap. Never below the plain torrent cap; low-RAM devices keep the plain cap.
 */
@OptIn(UnstableApi::class)
class TorrentLoadControl(
    private val lowRam: Boolean,
    private val availMem: () -> Long,
    private val baseTargetBytes: Int,
    durations: BufferPolicy.LiveDurations,
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    durations.minMs, durations.minMs, durations.maxMs, durations.maxMs,
    durations.playbackMs, durations.playbackMs, durations.rebufferMs, durations.rebufferMs,
    C.LENGTH_UNSET,
    false, false,
    0, false,
) {
    @Volatile var targetBytes: Int = baseTargetBytes
        private set

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) {
        super.onTracksSelected(parameters, trackGroups, trackSelections)
    }

    override fun calculateTargetBufferBytes(parameters: LoadControl.Parameters, trackSelections: Array<out ExoTrackSelection?>): Int {
        var bitrate = 0L
        for (s in trackSelections) {
            if (s == null) continue
            val b = s.selectedFormat.bitrate
            if (b > 0) bitrate += b
        }
        val next = BufferPolicy.torrentTargetBytes(Runtime.getRuntime().maxMemory(), lowRam, bitrate, availMem())
        if (next != targetBytes) {
            targetBytes = next
            com.enigmacast.util.EnigmaLog.player("torrent buffer cap ${next / (1 shl 20)} MB for ${bitrate / 1000} kbit/s")
        }
        return next
    }
}
