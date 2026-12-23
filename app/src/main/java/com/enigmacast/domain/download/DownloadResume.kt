package com.enigmacast.domain.download

/**
 * When unfinished IPTV downloads continue. Android 15 (API 35) forbids a dataSync foreground
 * service started from BOOT_COMPLETED (the app crashed at device start-up), so there they wait
 * until EnigmaCast is opened; older versions continue right after boot.
 */
object DownloadResume {
    const val BOOT_DATA_SYNC_BLOCKED_FROM_SDK = 35

    /** Queued or running downloads that should continue (paused ones wait for the user). */
    fun pending(items: List<VodDownload>): Boolean =
        items.any { it.state == VodDownloadState.QUEUED || it.state == VodDownloadState.RUNNING }

    fun startOnBoot(sdk: Int, pending: Boolean): Boolean = pending && sdk < BOOT_DATA_SYNC_BLOCKED_FROM_SDK

    fun startOnAppOpen(pending: Boolean): Boolean = pending
}