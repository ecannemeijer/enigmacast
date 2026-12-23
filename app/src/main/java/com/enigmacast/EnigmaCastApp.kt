package com.enigmacast

import android.app.Application
import android.os.StrictMode
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

@HiltAndroidApp
class EnigmaCastApp : Application() {
    @javax.inject.Inject lateinit var recordingTunerGuard: com.enigmacast.live.RecordingTunerGuard
    @javax.inject.Inject lateinit var userSync: com.enigmacast.data.enigmasync.UserSyncScheduler
    @javax.inject.Inject lateinit var secrets: com.enigmacast.data.security.SecretStore
    @javax.inject.Inject lateinit var torrentEngine: com.enigmacast.torrent.TorrentEngine

    override fun onCreate() {
        if (BuildConfig.DEBUG) {
            // Debug builds only: disk and network access on the main thread shows up in logcat
            // (tag StrictMode). Log only, never a crash or dialog.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
            )
        }
        // Hotel mode decides the first screen: its small prefs file is read off Main before it is needed.
        Thread({ runCatching { getSharedPreferences(com.enigmacast.data.hotel.HotelStore.FILE, MODE_PRIVATE).all } }, "hotel-preload").start()
        super.onCreate()
        // Automatic frame rate defaults to Start on a TV (until the user chooses).
        com.enigmacast.domain.player.FrameRateDefaults.television = com.enigmacast.playback.DeviceTier.television(this)
        // Media3's DefaultLoadControl warning floods logcat during a stalled start: off in release, throttled in debug.
        com.enigmacast.playback.Media3Logging.install(release = !BuildConfig.DEBUG)
        // Decrypt the stored secrets off Main, before the first screen asks for settings.
        Thread({ runCatching { secrets.preload() } }, "secrets-preload").start()
        // The saved subtitle look, read off Main.
        com.enigmacast.playback.SubtitleStyleStore.init(this)
        recordingTunerGuard.start()
        userSync.start()
        cleanCaches()
        com.enigmacast.data.telemetry.Telemetry.onAppStart(this)
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }

    /**
     * Storage that used to grow without end, cleaned off Main: torrent files left by a crash or a
     * force stop, TMDB answers older than a day (capped at 50 MB), SubSource subtitles older than a
     * week, and the update APK once that version runs.
     */
    private fun cleanCaches() {
        Thread({
            runCatching { torrentEngine.sweepLeftovers("start") }
            val cleanup = com.enigmacast.data.cache.StorageCleanup
            runCatching {
                cleanup.trim(java.io.File(cacheDir, "tmdb"), cleanup.TMDB_MAX_AGE_MS, cleanup.TMDB_MAX_BYTES)
            }
            runCatching {
                cleanup.trim(java.io.File(cacheDir, "subsource"), cleanup.SUBSOURCE_MAX_AGE_MS, null)
            }
            runCatching {
                cleanup.deleteInstalledUpdate(
                    java.io.File(cacheDir, "updates"),
                    BuildConfig.VERSION_CODE.toLong(),
                    apkVersionCode = { apk ->
                        @Suppress("DEPRECATION")
                        packageManager.getPackageArchiveInfo(apk.path, 0)?.longVersionCode
                    },
                )
            }
        }, "cache-cleanup").start()
    }
}
