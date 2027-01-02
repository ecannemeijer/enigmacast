package com.enigmacast.live

import com.enigmacast.data.db.IptvLibraryDao
import com.enigmacast.data.diary.DataStoreVodDiaryStorage
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.domain.diary.VodBackfill
import com.enigmacast.domain.diary.VodDiary
import com.enigmacast.domain.diary.VodNow
import com.enigmacast.domain.diary.VodWatchDay
import com.enigmacast.domain.diary.WatchDiary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Film and series watch time per day, kept 14 days, only while the watch diary (Kijkdagboek) is on. */
@Singleton
class VodDiaryBook @Inject constructor(
    private val storage: DataStoreVodDiaryStorage,
    private val settingsRepository: SettingsRepository,
    private val libraryDao: IptvLibraryDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()
    private val _days = MutableStateFlow<List<VodWatchDay>>(emptyList())
    val days: StateFlow<List<VodWatchDay>> = _days.asStateFlow()
    private var loaded = false

    init {
        scope.launch {
            gate.withLock {
                _days.value = storage.load()
                loaded = true
            }
            runCatching { backfillOnce() }
        }
    }

    private suspend fun backfillOnce() {
        val since = storage.measuringSince(System.currentTimeMillis())
        if (storage.backfillDone()) return
        if (!settingsRepository.current().watchDiaryEnabled) return
        gate.withLock {
            val nowSec = System.currentTimeMillis() / 1000
            val next = VodBackfill.derive(
                resumes = libraryDao.resumes().first(),
                history = libraryDao.histories().first(),
                favorites = libraryDao.favorites().first(),
                recorded = _days.value,
                nowSec = nowSec,
                beforeMs = since,
            )
            _days.value = next
            storage.save(next)
            storage.setBackfillDone()
        }
    }

    /** Adds measured playing time of [item], split across midnight when needed. */
    suspend fun add(item: VodNow, fromSec: Long, seconds: Long) {
        if (seconds <= 0) return
        if (!settingsRepository.current().watchDiaryEnabled) return
        gate.withLock {
            if (!loaded) {
                _days.value = storage.load()
                loaded = true
            }
            var next = _days.value
            var start = fromSec
            var left = seconds
            while (left > 0) {
                val day = WatchDiary.dayStart(start)
                val untilMidnight = day + 86_400 - start
                val chunk = minOf(left, untilMidnight)
                next = VodDiary.addSeconds(next, day, item, chunk)
                start += chunk
                left -= chunk
            }
            next = VodDiary.trim(next, fromSec + seconds)
            _days.value = next
            storage.save(next)
        }
    }

    /** The diary was switched on later: fill in older history then. */
    fun onEnabled() {
        scope.launch { runCatching { backfillOnce() } }
    }
}