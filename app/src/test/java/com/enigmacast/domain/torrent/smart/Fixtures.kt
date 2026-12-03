package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.TorrentStream

/** Synthetic streams only (made-up release names and hashes). */
internal object Fixtures {
    private var n = 0
    fun hash(i: Int): String = i.toString(16).padStart(40, 'a')

    fun stream(
        title: String,
        seeders: Int? = 50,
        sizeGb: Double? = 2.0,
        name: String = "Test addon",
        url: String? = null,
        hash: String? = null,
        fileIdx: Int? = 0,
        filename: String? = null,
    ): TorrentStream = TorrentStream(
        name = name,
        title = title,
        infoHash = if (url != null) null else (hash ?: hash(++n)),
        fileIdx = fileIdx,
        url = url,
        trackers = emptyList(),
        seeders = seeders,
        sizeBytes = sizeGb?.let { (it * (1L shl 30)).toLong() },
        resolution = 0,
        filename = filename,
    )

    val probedDevice = DeviceCapabilities(
        h264 = true, h264TenBit = false, hevc = true, hevcTenBit = true, av1 = false, vp9 = true,
        dolbyVision = false, hdrDisplay = true,
        maxHeight = mapOf(VideoCodec.H264 to 1080, VideoCodec.HEVC to 2160, VideoCodec.VP9 to 2160),
        displayHeight = 2160, probed = true,
    )
}
