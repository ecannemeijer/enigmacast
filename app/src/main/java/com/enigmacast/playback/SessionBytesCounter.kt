package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.enigmacast.domain.player.ViewingBytes
import java.util.concurrent.atomic.AtomicLong

/** Counts bytes the player loads for the stream that is on now. */
@OptIn(UnstableApi::class)
class SessionBytesCounter(private val onChange: (Long) -> Unit) : AnalyticsListener {
    private val bytes = AtomicLong()

    override fun onLoadCompleted(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData,
    ) {
        val next = ViewingBytes.add(bytes.get(), loadEventInfo.bytesLoaded)
        bytes.set(next)
        onChange(next)
    }

    fun reset() {
        bytes.set(0)
        onChange(0)
    }
}
