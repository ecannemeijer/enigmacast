package com.enigmacast.domain.player

import java.util.Locale

/** What the playback info panel shows, refreshed about once a second while it is on. */
data class PlaybackDiagnostics(
    val downloadBps: Int = 0,
    val peers: Int = 0,
    val seeds: Int = 0,
    /** Media the player holds in memory, ms. */
    val playerBufferMs: Long = 0,
    /** Downloaded and verified ahead of the playing position, ms (torrent data). */
    val aheadMs: Long = 0,
    val droppedFrames: Long = 0,
    val videoDecoder: String? = null,
    val videoMime: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val audioDecoder: String? = null,
    val audioMime: String? = null,
    val channels: Int = 0,
    /** Torrent engine profile name ("light" / "strong"). */
    val engine: String = "",
    val audioUnderruns: Int = 0,
    /** AudioTrack output, e.g. "PCM 16-bit" or "DTS passthrough". */
    val audioOutput: String = "",
    val passthrough: Boolean = false,
    val tunneled: Boolean = false,
) {
    companion object {
        fun speed(bps: Int): String = when {
            bps >= 1 shl 20 -> String.format(Locale.ROOT, "%.1f MB/s", bps / (1 shl 20).toDouble())
            else -> "${bps / 1024} KB/s"
        }

        fun seconds(ms: Long): String = String.format(Locale.ROOT, "%.1f s", ms.coerceAtLeast(0) / 1000.0)

        /** "HEVC" for video/hevc, "E-AC3" for audio/eac3, … */
        fun codec(mime: String?): String = when (val m = mime?.lowercase()) {
            null, "" -> "?"
            "video/hevc" -> "HEVC"
            "video/avc" -> "H.264"
            "video/av01" -> "AV1"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/dolby-vision" -> "Dolby Vision"
            "video/mpeg2" -> "MPEG-2"
            "audio/mp4a-latm" -> "AAC"
            "audio/ac3" -> "AC3"
            "audio/eac3" -> "E-AC3"
            "audio/eac3-joc" -> "E-AC3 Atmos"
            "audio/true-hd" -> "TrueHD"
            "audio/vnd.dts" -> "DTS"
            "audio/vnd.dts.hd" -> "DTS-HD"
            "audio/opus" -> "Opus"
            "audio/mpeg" -> "MP3"
            "audio/flac" -> "FLAC"
            else -> m.substringAfter('/').uppercase(Locale.ROOT)
        }

        /** "HEVC 3840×2160 @ 23.976" */
        fun video(d: PlaybackDiagnostics): String = buildString {
            append(codec(d.videoMime))
            if (d.width > 0 && d.height > 0) append(" ${d.width}×${d.height}")
            if (d.fps > 0f) append(" @ ").append(String.format(Locale.ROOT, "%.3f", d.fps).trimEnd('0').trimEnd('.'))
        }

        /** "E-AC3 6 ch" */
        fun audio(d: PlaybackDiagnostics): String = codec(d.audioMime) + if (d.channels > 0) " ${d.channels} ch" else ""

        fun hz(rate: Float): String = if (rate <= 0f) "?" else String.format(Locale.ROOT, "%.2f Hz", rate)
    }
}