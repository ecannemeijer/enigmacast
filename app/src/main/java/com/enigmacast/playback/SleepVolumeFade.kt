package com.enigmacast.playback

import android.content.Context
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Lowers device media volume in the last two minutes of [AppSleepTimer] (not the radio timer). */
@Singleton
class SleepVolumeFade @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sleepTimer: AppSleepTimer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var savedVolume: Int = -1

    init {
        scope.launch {
            sleepTimer.endsAtMs.collect { if (it <= 0L) restore() }
        }
        scope.launch {
            while (isActive) {
                tick()
                delay(TICK_MS)
            }
        }
    }

    private fun tick() {
        val endsAt = sleepTimer.endsAtMs.value
        if (endsAt <= 0L) {
            restore()
            return
        }
        val left = endsAt - System.currentTimeMillis()
        if (left > FADE_MS) {
            restore()
            return
        }
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (savedVolume < 0) savedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val fraction = (left.toFloat() / FADE_MS).coerceIn(0f, 1f)
        val target = (max * fraction).toInt().coerceIn(0, max)
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private fun restore() {
        if (savedVolume < 0) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume.coerceAtMost(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
        savedVolume = -1
    }

    companion object {
        const val FADE_MS = 120_000L
        private const val TICK_MS = 5_000L
    }
}