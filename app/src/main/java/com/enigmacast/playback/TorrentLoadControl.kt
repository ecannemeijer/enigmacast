package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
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
    /** Estimated bits/s from the torrent's file size and the duration (ms); 0 when unknown. */
    private val estimatedBitrate: (durationMs: Long) -> Long = { 0L },
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    durations.minMs, durations.minMs, durations.maxMs, durations.maxMs,
    durations.playbackMs, durations.playbackMs, durations.rebufferMs, durations.rebufferMs,
    C.LENGTH_UNSET,
    false, false,
    0, false,
) {
    enum class BitrateSource(val label: String) { FORMAT("format"), ESTIMATE("estimate"), UNKNOWN("unknown") }

    data class Bitrate(val bps: Long, val source: BitrateSource)

    @Volatile var targetBytes: Int = baseTargetBytes
        private set

    private class Selection(
        val playerId: PlayerId,
        val parameters: LoadControl.Parameters,
        val groups: TrackGroupArray,
        val tracks: Array<out ExoTrackSelection?>,
    )

    private var pending: Selection? = null
    private var lastSource = BitrateSource.UNKNOWN

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) {
        super.onTracksSelected(parameters, trackGroups, trackSelections)
        // The duration may reach the player after the first track selection.
        pending = if (lastSource == BitrateSource.UNKNOWN) {
            Selection(parameters.playerId, parameters, trackGroups, trackSelections)
        } else null
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val waiting = pending
        if (waiting != null && waiting.playerId == parameters.playerId &&
            waiting.parameters.mediaPeriodId == parameters.mediaPeriodId
        ) {
            val estimate = estimate(parameters)
            if (estimate > 0) {
                pending = null
                super.onTracksSelected(parameters, waiting.groups, waiting.tracks)
            }
        }
        return super.shouldContinueLoading(parameters)
    }

    override fun onStopped(playerId: PlayerId) {
        if (pending?.playerId == playerId) pending = null
        super.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        if (pending?.playerId == playerId) pending = null
        super.onReleased(playerId)
    }

    private fun estimate(parameters: LoadControl.Parameters): Long =
        runCatching { estimatedBitrate(durationMs(parameters)) }.getOrDefault(0L)

    private fun durationMs(parameters: LoadControl.Parameters): Long {
        val timeline: Timeline? = parameters.timeline
        val id = parameters.mediaPeriodId
        if (timeline == null || id == null) return 0L
        val index = timeline.getIndexOfPeriod(id.periodUid)
        if (index == C.INDEX_UNSET) return 0L
        val us = timeline.getPeriod(index, Timeline.Period()).durationUs
        return if (us == C.TIME_UNSET || us <= 0) 0L else us / 1000
    }

    override fun calculateTargetBufferBytes(parameters: LoadControl.Parameters, trackSelections: Array<out ExoTrackSelection?>): Int {
        var formatBitrate = 0L
        for (s in trackSelections) {
            if (s == null) continue
            val b = s.selectedFormat.bitrate
            if (b > 0) formatBitrate += b
        }
        val chosen = resolve(formatBitrate) { estimate(parameters) }
        lastSource = chosen.source
        val next = BufferPolicy.torrentTargetBytes(Runtime.getRuntime().maxMemory(), lowRam, chosen.bps, availMem())
        targetBytes = next
        // Also in release builds: the test APK is a release build. No file names or links.
        runCatching {
            android.util.Log.i(
                "EnigmaPlayer",
                "torrent buffer cap ${next / (1 shl 20)} MB for ${chosen.bps / 1000} kbit/s (bitrate source: ${chosen.source.label})",
            )
        }
        return next
    }

    companion object {
        /** The format's bitrate when known; otherwise the estimate (MKV does not report a bitrate). */
        fun resolve(formatBitrate: Long, estimate: () -> Long): Bitrate {
            if (formatBitrate > 0) return Bitrate(formatBitrate, BitrateSource.FORMAT)
            val estimated = estimate()
            return if (estimated > 0) Bitrate(estimated, BitrateSource.ESTIMATE)
            else Bitrate(0L, BitrateSource.UNKNOWN)
        }
    }
}
