package com.enigmacast.data.diary

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.enigmacast.data.openwebif.openWebifJson
import com.enigmacast.domain.diary.WatchDiaryDay
import com.enigmacast.domain.diary.WatchDiaryStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class DataStoreWatchDiaryStorage(context: Context) : WatchDiaryStorage {
    private val dataStore = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("enigmacast_watch_diary") },
    )
    private val key = stringPreferencesKey("days_json")

    override suspend fun load(): List<WatchDiaryDay> {
        val raw = dataStore.data.first()[key] ?: return emptyList()
        return withContext(Dispatchers.Default) {
            runCatching { openWebifJson.decodeFromString<List<WatchDiaryDay>>(raw) }.getOrDefault(emptyList())
        }
    }

    override suspend fun save(days: List<WatchDiaryDay>) {
        val text = withContext(Dispatchers.Default) { openWebifJson.encodeToString(days) }
        dataStore.edit { it[key] = text }
    }
}