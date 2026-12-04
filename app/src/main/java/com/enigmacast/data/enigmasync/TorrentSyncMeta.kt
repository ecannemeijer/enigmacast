package com.enigmacast.data.enigmasync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Local revision of the device-wide torrent document. */
@Singleton
class TorrentSyncMeta @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True while a server copy is being written locally, so that write is not uploaded again. */
    @Volatile var applying: Boolean = false

    /** Encoded document just applied from the server. The same local read is not an edit. */
    @Volatile var quietFingerprint: String? = null

    fun revision(): ProfileRevision? {
        val changeId = prefs.getString(KEY_ID, null) ?: return null
        return ProfileRevision(prefs.getLong(KEY_MS, 0L), changeId, prefs.getBoolean(KEY_DIRTY, false))
    }

    fun markDirty(now: Long = System.currentTimeMillis()): ProfileRevision {
        val changeId = "$now-${java.util.UUID.randomUUID()}"
        prefs.edit().putLong(KEY_MS, now).putString(KEY_ID, changeId).putBoolean(KEY_DIRTY, true).apply()
        return ProfileRevision(now, changeId, true)
    }

    fun accept(updatedMs: Long, changeId: String) {
        prefs.edit().putLong(KEY_MS, updatedMs).putString(KEY_ID, changeId).putBoolean(KEY_DIRTY, false).apply()
    }

    fun clearDirty() {
        prefs.edit().putBoolean(KEY_DIRTY, false).apply()
    }

    private companion object {
        const val PREFS = "torrent_sync_meta"
        const val KEY_MS = "ms"
        const val KEY_ID = "id"
        const val KEY_DIRTY = "dirty"
    }
}
