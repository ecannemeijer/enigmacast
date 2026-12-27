package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider

/** About 1 s of decoded PCM in the AudioTrack (Media3's default can be as low as 250-500 ms). */
@OptIn(UnstableApi::class)
object PcmBuffers {
    fun provider(): DefaultAudioTrackBufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
        .setMinPcmBufferDurationUs(1_000_000)
        .setMaxPcmBufferDurationUs(1_500_000)
        .setTargetPcmBufferDurationUs(1_000_000)
        .build()
}
