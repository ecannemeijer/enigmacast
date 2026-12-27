package com.enigmacast.playback

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import com.enigmacast.util.EnigmaLog

/**
 * Tunneled playback (optional, off by default) on a player: on when the setting is on, off for
 * the rest of this player's life once a decoder or output error happened while it was on, so a
 * device that cannot tunnel keeps playing without it.
 */
@OptIn(UnstableApi::class)
class TunnelFallback(private val tag: String) {
    @Volatile var wanted: Boolean = false
    @Volatile var failed: Boolean = false
        private set

    /** Only films and series (VOD); live channels keep tunneling off. */
    @Volatile var vod: Boolean = true

    val active: Boolean get() = wanted && !failed && vod

    fun apply(player: ExoPlayer) {
        val selector = player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector ?: return
        if (selector.parameters.tunnelingEnabled != active) {
            selector.parameters = selector.buildUponParameters().setTunnelingEnabled(active).build()
            EnigmaLog.player("$tag tunneled playback ${if (active) "on" else "off"}")
        }
    }

    /** A playback error while tunneling: switch tunneling off and prepare again. True when handled. */
    fun recover(error: PlaybackException, player: ExoPlayer?): Boolean {
        val exo = player ?: return false
        if (!active) return false
        val rendererError = (error as? ExoPlaybackException)?.type == ExoPlaybackException.TYPE_RENDERER
        val outputError = error.errorCode in OUTPUT_ERRORS
        if (!rendererError && !outputError) return false
        failed = true
        EnigmaLog.player("$tag tunneled playback failed (${error.errorCodeName}): off, retry")
        val position = exo.currentPosition
        apply(exo)
        exo.seekTo(position)
        exo.prepare()
        exo.playWhenReady = true
        return true
    }

    private companion object {
        val OUTPUT_ERRORS = setOf(
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
        )
    }
}