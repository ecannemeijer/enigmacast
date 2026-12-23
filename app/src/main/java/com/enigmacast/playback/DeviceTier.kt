package com.enigmacast.playback

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import com.enigmacast.domain.torrent.DeviceResources
import com.enigmacast.domain.torrent.TorrentProfile
import com.enigmacast.domain.torrent.TorrentProfiles

/** This device's memory and CPU (read once), and what follows from them. */
object DeviceTier {
    @Volatile
    private var cached: DeviceResources? = null

    fun resources(context: Context): DeviceResources = cached ?: read(context.applicationContext).also { cached = it }

    private fun read(context: Context): DeviceResources {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        val total = runCatching { am?.getMemoryInfo(info); info.totalMem }.getOrDefault(0L)
        return DeviceResources(
            lowRam = am?.isLowRamDevice == true,
            memoryClassMb = am?.memoryClass ?: 0,
            totalMemBytes = total,
            cores = Runtime.getRuntime().availableProcessors(),
        )
    }

    fun torrentProfile(context: Context): TorrentProfile = TorrentProfiles.choose(resources(context))

    /** An Android TV / Google TV device (leanback or television feature). */
    fun television(context: Context): Boolean {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) || pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
    }
}