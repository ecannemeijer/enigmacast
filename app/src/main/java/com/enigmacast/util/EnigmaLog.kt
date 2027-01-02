package com.enigmacast.util

import timber.log.Timber

object DebugFlags {
    @Volatile
    var verbose: Boolean = false
}

object EnigmaLog {
    fun network(message: String) {
        if (DebugFlags.verbose) Timber.tag("EnigmaNetwork").i(message)
    }

    fun networkError(message: String) {
        Timber.tag("EnigmaNetwork").w(message)
    }

    fun remote(message: String) {
        Timber.tag("EnigmaRemote").i(message)
    }

    fun osd(message: String) {
        Timber.tag("EnigmaOsd").i(message)
    }

    /** Subtitle changes and player re-prepares (always on: capture with `adb logcat -s EcSubs`). */
    fun subs(message: String) {
        Timber.tag("EcSubs").i(message)
    }

    /** Automatic frame rate (display mode switches): `adb logcat -s EcAfr`. */
    fun afr(message: String) {
        Timber.tag("EcAfr").i(message)
    }

    /** Automatic torrent stream selection (always on: `adb logcat -s EcSmartStream`). No links or addon details. */
    fun smart(message: String) {
        Timber.tag("EcSmartStream").i(message)
    }

    fun player(message: String) {
        Timber.tag("EnigmaPlayer").i(message)
    }

    /**
     * IPTV channels borrowing the satellite guide: counts only, never names or addresses. Always
     * on (also in release builds, which plant no Timber tree): `adb logcat -s EcSatEpg`.
     */
    fun satEpg(message: String) {
        runCatching { android.util.Log.i("EcSatEpg", message) }
    }

    /** Google Drive sync phases; always on, including release builds. Never pass keys, tokens or user data. */
    fun gdrive(message: String) {
        runCatching { android.util.Log.i("EcGoogleDrive", message) }
    }

    fun service(message: String) {
        Timber.tag("EnigmaService").i(message)
    }

    fun connection(message: String) {
        Timber.tag("EnigmaConnection").i(message)
    }

    /** OSD channel info: endpoints used, what was trusted for our stream, CA state changes. */
    fun osdInfo(message: String) {
        Timber.tag("EnigmaOsdInfo").i(message)
    }

    /** Autodetect: interfaces, subnet, scan timing, each hit and every `/api/about` answer. */
    fun discovery(message: String) {
        Timber.tag("EnigmaDiscovery").i(message)
    }

    fun discoveryError(message: String) {
        Timber.tag("EnigmaDiscovery").w(message)
    }

    /** [url] with any `user:password@` and password-like query values masked. */
    fun sanitizeUrl(url: String): String {
        return url.replace(Regex("://[^/@\\s]+@"), "://***@")
            // The same inside an encoded service reference (`sRef=…https%253a%252f%252fuser%253apass%2540host…`).
            .replace(ENCODED_USERINFO, "$1***$2")
            .replace(Regex("(?i)([?&](?:password|pass|pwd|token)=)[^&#\\s]*"), "$1***")
    }

    private val ENCODED_USERINFO = Regex(
        "(?i)(%(?:25)?3a(?:%(?:25)?2f|/){2})(?:(?!%(?:25)?2f)[^/\\s&?#@])+?(@|%(?:25)?40)",
    )
}
