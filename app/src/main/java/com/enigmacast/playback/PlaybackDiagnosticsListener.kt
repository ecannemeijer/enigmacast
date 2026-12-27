package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.enigmacast.util.EnigmaLog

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
    @Volatile var audioUnderruns: Int = 0
        private set
    /** Output encoding of the AudioTrack (ENCODING_PCM_16BIT, ENCODING_AC3, …), -1 unknown. */
    @Volatile var outputEncoding: Int = -1
        private set
    @Volatile var outputBufferBytes: Int = 0
        private set
    @Volatile var tunneled: Boolean = false
        private set

    /** Encoded audio goes to HDMI as is (no decoder runs for it). */
    val passthrough: Boolean get() = outputEncoding > 0 && outputEncoding != android.media.AudioFormat.ENCODING_PCM_16BIT &&
        outputEncoding != android.media.AudioFormat.ENCODING_PCM_FLOAT

    fun outputLabel(): String = when (outputEncoding) {
        -1 -> "?"
        android.media.AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
        android.media.AudioFormat.ENCODING_PCM_FLOAT -> "PCM float"
        android.media.AudioFormat.ENCODING_AC3 -> "AC3 passthrough"
        android.media.AudioFormat.ENCODING_E_AC3 -> "E-AC3 passthrough"
        android.media.AudioFormat.ENCODING_E_AC3_JOC -> "E-AC3 JOC passthrough"
        android.media.AudioFormat.ENCODING_DTS -> "DTS passthrough"
        android.media.AudioFormat.ENCODING_DTS_HD -> "DTS-HD passthrough"
        android.media.AudioFormat.ENCODING_DOLBY_TRUEHD -> "TrueHD passthrough"
        else -> "encoding $outputEncoding"
    } + if (outputBufferBytes > 0) " ${outputBufferBytes / 1024} KB" else ""

    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
        audioUnderruns++
        EnigmaLog.player("torrent audio underrun #$audioUnderruns (buffer $bufferSize bytes / $bufferSizeMs ms, $elapsedSinceLastFeedMs ms since last feed, output ${outputLabel()})")
    }

    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
        outputEncoding = audioTrackConfig.encoding
        outputBufferBytes = audioTrackConfig.bufferSize
        tunneled = audioTrackConfig.tunneling
        EnigmaLog.player("torrent audio output ${outputLabel()}, ${audioTrackConfig.sampleRate} Hz, tunneling ${audioTrackConfig.tunneling}, offload ${audioTrackConfig.offload}")
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        this.droppedFrames += droppedFrames
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
        EnigmaLog.player("torrent audio decoder $decoderName")
    }

    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        onAudioFormat(format.sampleMimeType)
    }

    fun reset() {
        droppedFrames = 0
        videoDecoder = null
        audioDecoder = null
        audioUnderruns = 0
        outputEncoding = -1
        outputBufferBytes = 0
        tunneled = false
    }
}