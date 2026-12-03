package com.enigmacast.domain.torrent.smart

/**
 * What this device can decode and show, from MediaCodecList and the display
 * ([com.enigmacast.data.torrent.DeviceCodecProbe]). [UNKNOWN] (tests, a failed probe) rejects nothing.
 */
data class DeviceCapabilities(
    val h264: Boolean = true,
    val h264TenBit: Boolean = true,
    val hevc: Boolean = true,
    val hevcTenBit: Boolean = true,
    val av1: Boolean = true,
    val vp9: Boolean = true,
    val mpeg4: Boolean = true,
    val mpeg2: Boolean = true,
    val dolbyVision: Boolean = true,
    /** The display accepts HDR10 / HLG (else HDR is tone-mapped or shown washed out). */
    val hdrDisplay: Boolean = true,
    /** Highest video height a decoder of each codec accepts (0 = not decodable). */
    val maxHeight: Map<VideoCodec, Int> = emptyMap(),
    /** Tallest display mode; 0 when unknown. */
    val displayHeight: Int = 0,
    /** FFmpeg audio decoding is bundled, so DTS / TrueHD / E-AC3 play even without passthrough. */
    val softwareAudio: Boolean = true,
    val probed: Boolean = false,
) {
    fun decodes(codec: VideoCodec, tenBit: Boolean): Boolean = when (codec) {
        VideoCodec.H264 -> h264 && (!tenBit || h264TenBit)
        VideoCodec.HEVC -> hevc && (!tenBit || hevcTenBit)
        VideoCodec.AV1 -> av1
        VideoCodec.VP9 -> vp9
        VideoCodec.MPEG4 -> mpeg4
        VideoCodec.MPEG2 -> mpeg2
    }

    /** Height limit for [codec]; with no probe data any height is accepted. */
    fun maxHeightFor(codec: VideoCodec?): Int {
        if (!probed) return Int.MAX_VALUE
        if (codec == null) return maxHeight.values.maxOrNull()?.takeIf { it > 0 } ?: Int.MAX_VALUE
        return maxHeight[codec]?.takeIf { it > 0 } ?: Int.MAX_VALUE
    }

    /** The resolution "Automatic" aims for: 2160 when a decoder and the display handle it, else 1080. */
    fun bestResolution(): Int {
        if (!probed) return 2160
        val decode = maxHeight.values.maxOrNull() ?: 1080
        val show = if (displayHeight > 0) displayHeight else 1080
        return if (decode >= 2160 && show >= 2160) 2160 else 1080
    }

    fun supportedCodecs(): List<VideoCodec> = listOf(VideoCodec.H264, VideoCodec.HEVC, VideoCodec.AV1, VideoCodec.VP9).filter { decodes(it, false) }

    companion object {
        val UNKNOWN = DeviceCapabilities()
    }
}
