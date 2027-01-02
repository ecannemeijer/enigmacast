package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/** Load controls with a byte target that fits this device's heap (see [BufferPolicy]). */
@OptIn(UnstableApi::class)
object PlayerBuffers {
    fun targetBytes(kind: BufferPolicy.Kind): Int = BufferPolicy.targetBytes(Runtime.getRuntime().maxMemory(), kind)

    /** IPTV / Torrent films and series: Media3's buffer times, bytes capped to the heap. */
    fun vod(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setTargetBufferBytes(targetBytes(BufferPolicy.Kind.VOD))
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    /**
     * Torrent films and series: 30–60 s of read-ahead, playback after 5 s and 10 s after a stall,
     * bytes capped to a larger share of the heap (the IPTV share on a low-RAM device).
     */
    fun torrent(context: android.content.Context, estimatedBitrate: (durationMs: Long) -> Long = { 0L }): DefaultLoadControl {
        val lowRam = DeviceTier.resources(context).lowRam
        val d = BufferPolicy.TORRENT
        // Byte cap follows the bitrate (high-bitrate films keep more seconds), within memory limits.
        return TorrentLoadControl(
            lowRam = lowRam,
            availMem = {
                val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val info = android.app.ActivityManager.MemoryInfo()
                runCatching { am?.getMemoryInfo(info); info.availMem }.getOrDefault(0L)
            },
            baseTargetBytes = BufferPolicy.torrentTargetBytes(Runtime.getRuntime().maxMemory(), lowRam),
            durations = d,
            estimatedBitrate = estimatedBitrate,
        )
    }

    /** The picture-in-picture inset: a small live stream next to the main player. */
    fun inset(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setTargetBufferBytes(targetBytes(BufferPolicy.Kind.LIVE))
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
}
