package com.enigmacast.live

import com.enigmacast.playback.PlaybackChannelLabel
import com.enigmacast.playback.PlaybackOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchDiaryRecorder @Inject constructor(
    private val owner: PlaybackOwner,
    private val label: PlaybackChannelLabel,
    private val book: WatchDiaryBook,
    private val vodSignal: com.enigmacast.playback.VodPlaybackSignal,
    private val vodBook: VodDiaryBook,
    private val settingsRepository: com.enigmacast.data.settings.SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val hold = owner.hold.value.owner
                if (hold == null) continue
                if (hold == PlaybackOwner.Owner.RADIO || hold == PlaybackOwner.Owner.TRAILER) continue
                // A film or episode is not the last live channel: its time is counted separately.
                if (hold == PlaybackOwner.Owner.TORRENT || hold == PlaybackOwner.Owner.CINEMA) continue
                if (vodSignal.state.value.item != null) continue
                book.tick(label.key.value, label.name.value, hour = java.time.LocalTime.now().hour)
            }
        }
        scope.launch {
            settingsRepository.settings.collect { if (it.watchDiaryEnabled) vodBook.onEnabled() }
        }
        // Films and series: every second, add the time that really played since the last check.
        // Paused or buffering time is not playing, and a seek does not change playing time.
        scope.launch {
            var lastItem: com.enigmacast.domain.diary.VodNow? = null
            var lastAt = android.os.SystemClock.elapsedRealtime()
            var carryMs = 0L
            var pendingSec = 0L
            var pendingFrom = 0L
            var pendingItem: com.enigmacast.domain.diary.VodNow? = null
            var sinceSave = 0
            while (isActive) {
                delay(VOD_SAMPLE_MS)
                val nowAt = android.os.SystemClock.elapsedRealtime()
                val delta = (nowAt - lastAt).coerceIn(0L, 5_000L)
                lastAt = nowAt
                val s = vodSignal.state.value
                val hold = owner.hold.value.owner
                val held = hold == PlaybackOwner.Owner.IPTV || hold == PlaybackOwner.Owner.TORRENT
                val item = s.item?.takeIf { held && s.playing }
                val counted = lastItem
                if (counted != null && delta > 0) {
                    carryMs += delta
                    val secs = carryMs / 1000
                    carryMs -= secs * 1000
                    if (secs > 0) {
                        if (pendingItem?.key != counted.key) {
                            pendingItem?.let { if (pendingSec > 0) vodBook.add(it, pendingFrom, pendingSec) }
                            pendingItem = counted
                            pendingSec = 0
                            pendingFrom = System.currentTimeMillis() / 1000 - secs
                        }
                        pendingSec += secs
                    }
                }
                if (item?.key != lastItem?.key) carryMs = 0L
                lastItem = item
                sinceSave++
                val ended = item == null || item.key != pendingItem?.key
                if (pendingSec > 0 && (ended || sinceSave >= VOD_SAVE_SEC)) {
                    pendingItem?.let { vodBook.add(it, pendingFrom, pendingSec) }
                    pendingSec = 0
                    pendingItem = if (ended) null else pendingItem
                    pendingFrom = System.currentTimeMillis() / 1000
                    sinceSave = 0
                }
            }
        }
    }

    companion object {
        const val TICK_MS = 60_000L
        const val VOD_SAMPLE_MS = 1_000L
        const val VOD_SAVE_SEC = 30
    }
}