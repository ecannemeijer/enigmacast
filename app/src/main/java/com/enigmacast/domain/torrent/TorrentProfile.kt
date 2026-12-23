package com.enigmacast.domain.torrent

/**
 * How hard the torrent engine may work. A streaming swarm costs CPU in libtorrent's network,
 * disk and hash threads; on a TV chip with four slow cores that competes with the video decoder
 * and the audio thread (dropped frames, audio drifting out of sync).
 */
data class TorrentProfile(
    val name: String,
    val connections: Int,
    /** New connection attempts per second. */
    val connectionSpeed: Int,
    val connectBoost: Int,
    val diskThreads: Int,
    val hashThreads: Int,
    /** Outstanding requests per peer cover this many seconds of its rate. */
    val requestQueueTime: Int,
    val maxOutRequestQueue: Int,
    val maxInRequestQueue: Int,
    val unchokeSlots: Int,
    val alertQueue: Int,
)

/** The device's memory and CPU, as Android reports them. */
data class DeviceResources(
    val lowRam: Boolean,
    /** ActivityManager.memoryClass (normal heap limit, MB). */
    val memoryClassMb: Int,
    /** ActivityManager.MemoryInfo.totalMem; 0 when unknown. */
    val totalMemBytes: Long,
    val cores: Int,
)

object TorrentProfiles {
    /** Many peers fast, deep queues: phones, Shield-class boxes and other capable devices. */
    val STRONG = TorrentProfile(
        name = "strong",
        connections = 200,
        connectionSpeed = 100,
        connectBoost = 40,
        diskThreads = 8,
        hashThreads = 2,
        requestQueueTime = 4,
        maxOutRequestQueue = 1500,
        maxInRequestQueue = 2000,
        unchokeSlots = 20,
        alertQueue = 10_000,
    )

    /** Enough peers for a 4K stream, far less work per second: TVs and low-memory boxes. */
    val LIGHT = TorrentProfile(
        name = "light",
        connections = 60,
        connectionSpeed = 25,
        connectBoost = 20,
        diskThreads = 3,
        hashThreads = 1,
        requestQueueTime = 3,
        maxOutRequestQueue = 400,
        maxInRequestQueue = 500,
        unchokeSlots = 8,
        alertQueue = 4_000,
    )

    private const val GB = 1024L * 1024 * 1024

    /** Below this much RAM the light profile is used (a "3 GB" device reports about 2.7–2.9 GiB). */
    const val LIGHT_TOTAL_MEM_BYTES = 3L * GB + GB / 2

    /** Heap limit of devices with 2 GB or less. */
    const val LIGHT_MEMORY_CLASS_MB = 192

    /** Four cores or fewer: the usual TV SoC (quad Cortex-A53/A55). */
    const val LIGHT_CORES = 4

    fun isLight(device: DeviceResources): Boolean =
        device.lowRam ||
            (device.memoryClassMb in 1..LIGHT_MEMORY_CLASS_MB) ||
            (device.totalMemBytes in 1 until LIGHT_TOTAL_MEM_BYTES) ||
            (device.cores in 1..LIGHT_CORES)

    fun choose(device: DeviceResources): TorrentProfile = if (isLight(device)) LIGHT else STRONG
}