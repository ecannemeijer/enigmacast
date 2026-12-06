package com.enigmacast.live

import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.domain.diary.WatchDiary
import com.enigmacast.domain.diary.WatchDiaryDay
import com.enigmacast.domain.diary.WatchDiaryStorage
import com.enigmacast.domain.diary.WatchDiarySummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchDiaryBook @Inject constructor(
    private val storage: WatchDiaryStorage,
    private val settingsRepository: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = Mutex()
    private val _days = MutableStateFlow<List<WatchDiaryDay>>(emptyList())
    val days: StateFlow<List<WatchDiaryDay>> = _days.asStateFlow()

    init {
        scope.launch { gate.withLock { _days.value = storage.load() } }
    }

    suspend fun summary(nowSec: Long = System.currentTimeMillis() / 1000): WatchDiarySummary =
        WatchDiary.summarize(_days.value, nowSec)

    suspend fun tick(
        channelKey: String,
        channelName: String,
        nowSec: Long = System.currentTimeMillis() / 1000,
        hour: Int = -1,
    ) {
        if (!settingsRepository.current().watchDiaryEnabled) return
        if (channelKey.isBlank()) return
        gate.withLock {
            val day = WatchDiary.dayStart(nowSec)
            val next = WatchDiary.trim(
                WatchDiary.addSeconds(_days.value, day, channelKey, channelName, WatchDiary.TICK_SEC, hour),
                nowSec,
            )
            _days.value = next
            storage.save(next)
        }
    }
}