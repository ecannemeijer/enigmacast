package com.enigmacast.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** A soundbar or AV receiver on HDMI ARC/eARC (a TV), or an HDMI sink that takes surround formats (a box). */
object ExternalAudio {
    fun connected(context: Context, television: Boolean): Boolean = runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
            when {
                device.type == AudioDeviceInfo.TYPE_HDMI_ARC -> true
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && device.type == AudioDeviceInfo.TYPE_HDMI_EARC -> true
                // On a box, HDMI is the TV or an AV receiver: only one that accepts surround formats counts.
                !television && device.type == AudioDeviceInfo.TYPE_HDMI -> device.encodings.any { it in SURROUND }
                else -> false
            }
        }
    }.getOrDefault(false)

    private val SURROUND = setOf(
        android.media.AudioFormat.ENCODING_AC3,
        android.media.AudioFormat.ENCODING_E_AC3,
        android.media.AudioFormat.ENCODING_DTS,
        android.media.AudioFormat.ENCODING_DTS_HD,
        android.media.AudioFormat.ENCODING_DOLBY_TRUEHD,
    )
}