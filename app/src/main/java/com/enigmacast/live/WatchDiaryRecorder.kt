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
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val hold = owner.hold.value.owner
                if (hold == null) continue
                if (hold == PlaybackOwner.Owner.RADIO || hold == PlaybackOwner.Owner.TRAILER) continue
                book.tick(label.key.value, label.name.value, hour = java.time.LocalTime.now().hour)
            }
        }
    }

    companion object {
        const val TICK_MS = 60_000L
    }
}