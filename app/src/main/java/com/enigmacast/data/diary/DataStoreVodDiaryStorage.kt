package com.enigmacast.data.diary

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.enigmacast.data.openwebif.openWebifJson
import com.enigmacast.domain.diary.VodWatchDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Films and series watch time, beside the channel diary. Local to this device. */
class DataStoreVodDiaryStorage(context: Context) {
    private val dataStore = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("enigmacast_vod_diary") },
    )
    private val key = stringPreferencesKey("days_json")
    private val sinceKey = longPreferencesKey("measuring_since_ms")
    private val backfillKey = booleanPreferencesKey("backfill_done")

    suspend fun load(): List<VodWatchDay> {
        val raw = dataStore.data.first()[key] ?: return emptyList()
        return withContext(Dispatchers.Default) {
            runCatching { openWebifJson.decodeFromString<List<VodWatchDay>>(raw) }.getOrDefault(emptyList())
        }
    }

    suspend fun save(days: List<VodWatchDay>) {
        val text = withContext(Dispatchers.Default) { openWebifJson.encodeToString(days) }
        dataStore.edit { it[key] = text }
    }

    /** When this version first ran: history saved before that is backfilled, later plays are measured. */
    suspend fun measuringSince(nowMs: Long): Long {
        val cur = dataStore.data.first()[sinceKey]
        if (cur != null) return cur
        dataStore.edit { it[sinceKey] = nowMs }
        return nowMs
    }

    suspend fun backfillDone(): Boolean = dataStore.data.first()[backfillKey] ?: false

    suspend fun setBackfillDone() {
        dataStore.edit { it[backfillKey] = true }
    }
}