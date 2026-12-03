package com.enigmacast.data.torrent

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.Display
import com.enigmacast.domain.torrent.smart.DeviceCapabilities
import com.enigmacast.domain.torrent.smart.StreamHistory
import com.enigmacast.domain.torrent.smart.StreamHistoryState
import com.enigmacast.domain.torrent.smart.VideoCodec
import com.enigmacast.util.EnigmaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the device decodes (MediaCodecList) and shows (display HDR types and modes), probed
 * once. Call [capabilities] off the main thread the first time.
 */
@Singleton
class DeviceCodecProbe @Inject constructor(@ApplicationContext private val context: Context) {
    @Volatile private var cached: DeviceCapabilities? = null

    fun capabilities(): DeviceCapabilities = cached ?: probe().also { cached = it }

    private fun probe(): DeviceCapabilities = runCatching {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        fun find(mime: String) = decoders.mapNotNull { info ->
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) null
            else runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
        }
        fun height(caps: List<MediaCodecInfo.CodecCapabilities>): Int = caps.maxOfOrNull { c ->
            val v = c.videoCapabilities ?: return@maxOfOrNull 0
            when {
                v.isSizeSupported(3840, 2160) -> 2160
                v.isSizeSupported(1920, 1080) -> 1080
                v.isSizeSupported(1280, 720) -> 720
                else -> 480
            }
        } ?: 0
        val avc = find("video/avc")
        val hevc = find("video/hevc")
        val av1 = find("video/av01")
        val vp9 = find("video/x-vnd.on2.vp9")
        val mpeg4 = find("video/mp4v-es")
        val mpeg2 = find("video/mpeg2")
        val dv = find("video/dolby-vision")
        val avc10 = avc.any { c -> c.profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10 } }
        val hevc10 = hevc.any { c -> c.profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 } }
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        val hdrTypes = runCatching { display?.hdrCapabilities?.supportedHdrTypes }.getOrNull() ?: IntArray(0)
        val displayHeight = runCatching { display?.supportedModes?.maxOfOrNull { maxOf(it.physicalHeight, it.physicalWidth * 9 / 16) } }.getOrNull() ?: 0
        DeviceCapabilities(
            h264 = avc.isNotEmpty(),
            h264TenBit = avc10,
            hevc = hevc.isNotEmpty(),
            hevcTenBit = hevc10,
            av1 = av1.isNotEmpty(),
            vp9 = vp9.isNotEmpty(),
            mpeg4 = mpeg4.isNotEmpty(),
            mpeg2 = mpeg2.isNotEmpty(),
            dolbyVision = dv.isNotEmpty() && hdrTypes.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION),
            hdrDisplay = hdrTypes.any { it == Display.HdrCapabilities.HDR_TYPE_HDR10 || it == Display.HdrCapabilities.HDR_TYPE_HLG },
            maxHeight = mapOf(
                VideoCodec.H264 to height(avc), VideoCodec.HEVC to height(hevc), VideoCodec.AV1 to height(av1),
                VideoCodec.VP9 to height(vp9), VideoCodec.MPEG4 to height(mpeg4), VideoCodec.MPEG2 to height(mpeg2),
            ),
            displayHeight = displayHeight,
            probed = true,
        )
    }.onSuccess {
        EnigmaLog.smart(
            "device: h264 ${it.h264}(10bit ${it.h264TenBit}) hevc ${it.hevc}(10bit ${it.hevcTenBit}) av1 ${it.av1} vp9 ${it.vp9} " +
                "dv ${it.dolbyVision} hdr ${it.hdrDisplay} max ${it.maxHeight.entries.joinToString { e -> "${e.key}=${e.value}" }} display ${it.displayHeight}",
        )
    }.getOrElse {
        EnigmaLog.smart("device probe failed: ${it.javaClass.simpleName}")
        DeviceCapabilities.UNKNOWN
    }

    /** Wi-Fi or Ethernet (not mobile data), for Wi-Fi-only torrent streaming. */
    fun unmeteredNetwork(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)
}

/** Playback results per stream and temporary exclusions ([StreamHistory]), private to the app. */
@Singleton
class StreamHistoryStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("torrent_stream_history", Context.MODE_PRIVATE)
    @Volatile private var state: StreamHistoryState? = null

    @Synchronized fun current(): StreamHistoryState = state ?: StreamHistory.decode(prefs.getString(KEY, null)).also { state = it }

    @Synchronized fun update(transform: (StreamHistoryState) -> StreamHistoryState) {
        val next = transform(current())
        state = next
        prefs.edit().putString(KEY, StreamHistory.encode(next)).apply()
    }

    private companion object { const val KEY = "state" }
}
