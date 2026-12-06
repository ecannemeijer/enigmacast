package com.enigmacast.domain.diary

interface WatchDiaryStorage {
    suspend fun load(): List<WatchDiaryDay>
    suspend fun save(days: List<WatchDiaryDay>)
}