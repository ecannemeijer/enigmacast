package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * Collects what the playback info panel shows that the player does not keep itself: dropped
 * frames since the stream started and the names of the decoders in use. Cheap: a few fields set
 * from events, read about once a second only while the panel is on.
 */
@OptIn(UnstableApi::class)
class PlaybackDiagnosticsListener(
    /** The sound format of a new audio track (for the passthrough hint). */
    private val onAudioFormat: (String?) -> Unit = {},
) : AnalyticsListener {
    @Volatile var droppedFrames: Long = 0
        private set
    @Volatile var videoDecoder: String? = null
        private set
    @Volatile var audioDecoder: String? = null
        private set

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        this.droppedFrames += droppedFrames
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
    }

    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        onAudioFormat(format.sampleMimeType)
    }

    fun reset() {
        droppedFrames = 0
        videoDecoder = null
        audioDecoder = null
    }
}