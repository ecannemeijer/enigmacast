package com.enigmacast.data.gdrive

import android.content.Context
import com.enigmacast.data.security.SecretStore
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores Google Drive OAuth tokens and the E2E sync key in [SecretStore] (Android Keystore
 * AES-256-GCM), and non-sensitive sync/migration status in private SharedPreferences.
 */
@Singleton
class GoogleDriveAuthStore @Inject constructor(
    @ApplicationContext context: Context,
    private val secrets: SecretStore,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val hasTokens: Boolean
        get() = !secrets.read(KEY_REFRESH_TOKEN).isNullOrBlank() || !secrets.read(KEY_ACCESS_TOKEN).isNullOrBlank()

    val isConnected: Boolean
        get() = hasTokens && hasRequiredScope(prefs.getString(PREF_SCOPE, null))

    /** Tokens from an older version, or a grant without drive.file, must be replaced by signing in again. */
    val needsRelink: Boolean
        get() = hasTokens && !hasRequiredScope(prefs.getString(PREF_SCOPE, null))

    fun accessToken(): String? = secrets.read(KEY_ACCESS_TOKEN)
    fun refreshToken(): String? = secrets.read(KEY_REFRESH_TOKEN)
    fun expiresAtMs(): Long = prefs.getLong(PREF_EXPIRES_AT, 0L)

    fun saveAuthorization(tokens: OAuthTokens, nowMs: Long = System.currentTimeMillis()) {
        require(hasRequiredScope(tokens.scope)) { "Google Drive permission was not granted" }
        // A new sign-in must never reuse the refresh token or file id of an older grant.
        // Keep the sync key and migration state: local data is uploaded again by the next sync.
        secrets.write(KEY_REFRESH_TOKEN, null)
        saveRemoteFileId(null)
        prefs.edit().remove(PREF_LAST_ERROR).apply()
        saveTokens(tokens, nowMs)
    }

    fun saveTokens(tokens: OAuthTokens, nowMs: Long = System.currentTimeMillis()) {
        secrets.write(KEY_ACCESS_TOKEN, tokens.accessToken)
        if (!tokens.refreshToken.isNullOrBlank()) {
            secrets.write(KEY_REFRESH_TOKEN, tokens.refreshToken)
        }
        val expiresAt = nowMs + tokens.expiresInSec * 1000L
        val editor = prefs.edit().putLong(PREF_EXPIRES_AT, expiresAt)
        if (tokens.scope != null) editor.putString(PREF_SCOPE, tokens.scope)
        editor.apply()
    }

    fun syncKey(): String? = secrets.read(KEY_SYNC_KEY)?.takeIf { it.isNotBlank() }

    /** Returns the existing sync key or generates and saves a fresh 16-char Crockford key. */
    fun ensureSyncKey(): String {
        syncKey()?.let { return it }
        val generated = GoogleDriveCrypto.generateSyncKey()
        secrets.write(KEY_SYNC_KEY, generated)
        return generated
    }

    fun saveSyncKey(key: String) {
        secrets.write(KEY_SYNC_KEY, key.trim())
    }

    fun remoteFileId(): String? = prefs.getString(PREF_FILE_ID, null)?.takeIf { it.isNotBlank() }

    fun saveRemoteFileId(fileId: String?) {
        prefs.edit().apply {
            if (fileId.isNullOrBlank()) remove(PREF_FILE_ID) else putString(PREF_FILE_ID, fileId)
        }.apply()
    }

    fun lastSyncMs(): Long = prefs.getLong(PREF_LAST_SYNC_MS, 0L)
    fun lastSyncError(): String? = prefs.getString(PREF_LAST_ERROR, null)?.takeIf { it.isNotBlank() }
    fun wrongKeyError(): Boolean = prefs.getBoolean(PREF_WRONG_KEY, false)

    fun saveSyncResult(atMs: Long, error: String? = null, wrongKey: Boolean = false) {
        prefs.edit()
            .apply {
                if (error == null) putLong(PREF_LAST_SYNC_MS, atMs)
                if (error.isNullOrBlank()) remove(PREF_LAST_ERROR) else putString(PREF_LAST_ERROR, error)
                putBoolean(PREF_WRONG_KEY, wrongKey)
            }
            .apply()
    }

    private val sourceLock = Any()
    @Volatile private var cachedSource: com.enigmacast.domain.gdrive.SyncSource? = null
    @Volatile private var sourceGeneration = 0L
    private val receiverOperations = ArrayList<ReceiverLease>()

    /** Resolved once on upgrade and persisted, so later changes cannot switch the source by themselves. */
    fun syncSource(): com.enigmacast.domain.gdrive.SyncSource {
        cachedSource?.let { return it }
        synchronized(sourceLock) {
            cachedSource?.let { return it }
            val source = com.enigmacast.domain.gdrive.SyncSourceMachine.resolve(
                prefs.getString("active_sync_source", null),
                driveLinked = isConnected,
                migrationDone = isMigrationDone(),
            )
            prefs.edit().putString("active_sync_source", source.name).commit()
            cachedSource = source
            return source
        }
    }

    fun transitionSource(event: com.enigmacast.domain.gdrive.SyncSourceEvent) {
        val calls: List<okhttp3.Call>
        synchronized(sourceLock) {
            val current = syncSource()
            val next = com.enigmacast.domain.gdrive.SyncSourceMachine.next(current, event)
            val editor = prefs.edit().putString("active_sync_source", next.name)
            if (next != current) {
                // Each switch between sources must transfer the latest data without loss.
                editor.putBoolean(PREF_MIGRATION_DONE, false)
                    .putBoolean(PREF_MIGRATION_OFFLINE, false)
                    .remove(PREF_MIGRATION_COUNT)
                sourceGeneration++
            }
            editor.commit()
            cachedSource = next
            calls = if (next != current) receiverOperations.flatMap { it.calls }.toList() else emptyList()
        }
        calls.forEach { runCatching { it.cancel() } }
    }

    class ReceiverLease internal constructor(internal val generation: Long) {
        internal val calls = ArrayList<okhttp3.Call>()
    }

    fun beginReceiverSync(): ReceiverLease? = synchronized(sourceLock) {
        if (syncSource() != com.enigmacast.domain.gdrive.SyncSource.RECEIVER) return null
        val lease = ReceiverLease(sourceGeneration)
        receiverOperations.add(lease)
        lease
    }

    fun receiverLeaseValid(lease: ReceiverLease): Boolean =
        cachedSource == com.enigmacast.domain.gdrive.SyncSource.RECEIVER && lease.generation == sourceGeneration

    fun endReceiverSync(lease: ReceiverLease) {
        synchronized(sourceLock) { receiverOperations.remove(lease) }
    }

    fun receiverSyncRunning(): Boolean = synchronized(sourceLock) { receiverOperations.isNotEmpty() }

    fun trackReceiverCall(lease: ReceiverLease, call: okhttp3.Call) {
        synchronized(sourceLock) {
            if (!receiverLeaseValid(lease)) throw java.io.IOException("Receiver synchronization is not active")
            lease.calls.clear()
            lease.calls.add(call)
        }
    }

    fun isMigrationDone(): Boolean = prefs.getBoolean(PREF_MIGRATION_DONE, false)
    fun migrationItemCount(): Int = prefs.getInt(PREF_MIGRATION_COUNT, 0)
    fun isMigrationPendingOffline(): Boolean = prefs.getBoolean(PREF_MIGRATION_OFFLINE, false)

    fun markMigrationDone(itemCount: Int, atMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putBoolean(PREF_MIGRATION_DONE, true)
            .putInt(PREF_MIGRATION_COUNT, itemCount)
            .putLong(PREF_MIGRATION_AT, atMs)
            .putBoolean(PREF_MIGRATION_OFFLINE, false)
            .apply()
    }

    fun markMigrationPendingOffline() {
        prefs.edit()
            .putBoolean(PREF_MIGRATION_DONE, false)
            .putBoolean(PREF_MIGRATION_OFFLINE, true)
            .apply()
    }

    fun returnResult(): String? = prefs.getString("return_result", null)
    fun returnedItems(): Int = prefs.getInt("return_items", 0)

    fun saveReturnResult(outcome: com.enigmacast.domain.gdrive.DriveDisconnectOutcome?) {
        val editor = prefs.edit()
        when (outcome) {
            is com.enigmacast.domain.gdrive.DriveDisconnectOutcome.Disconnected -> {
                if (outcome.returnedItems != null) {
                    editor.putString("return_result", "returned").putInt("return_items", outcome.returnedItems)
                } else if (outcome.forced) {
                    editor.putString("return_result", "forced")
                } else {
                    editor.remove("return_result").remove("return_items")
                }
            }
            is com.enigmacast.domain.gdrive.DriveDisconnectOutcome.NeedsConfirmation ->
                editor.putString("return_result", "waiting")
            is com.enigmacast.domain.gdrive.DriveDisconnectOutcome.Failed ->
                editor.putString("return_result", "failed")
            null -> editor.remove("return_result").remove("return_items")
        }
        editor.apply()
    }

    fun clearConnection() {
        secrets.write(KEY_ACCESS_TOKEN, null)
        secrets.write(KEY_REFRESH_TOKEN, null)
        prefs.edit()
            .remove(PREF_SCOPE)
            .remove(PREF_EXPIRES_AT)
            .remove(PREF_FILE_ID)
            .remove(PREF_LAST_ERROR)
            .remove(PREF_WRONG_KEY)
            .remove(PREF_MIGRATION_DONE)
            .remove(PREF_MIGRATION_COUNT)
            .remove(PREF_MIGRATION_AT)
            .remove(PREF_MIGRATION_OFFLINE)
            .apply()
    }

    internal companion object {
        fun hasRequiredScope(scope: String?): Boolean =
            scope.orEmpty().split(" ", "\t", "\n", "\r").contains(GoogleDriveEndpoints.DEFAULT_SCOPE)

        private const val PREF_SCOPE = "oauth_scope"

        const val PREFS = "gdrive_sync"
        const val KEY_ACCESS_TOKEN = "gdrive:access_token"
        const val KEY_REFRESH_TOKEN = "gdrive:refresh_token"
        const val KEY_SYNC_KEY = "gdrive:sync_key"

        const val PREF_EXPIRES_AT = "expires_at_ms"
        const val PREF_FILE_ID = "remote_file_id"
        const val PREF_LAST_SYNC_MS = "last_sync_ms"
        const val PREF_LAST_ERROR = "last_sync_error"
        const val PREF_WRONG_KEY = "wrong_key"
        const val PREF_MIGRATION_DONE = "migration_done"
        const val PREF_MIGRATION_COUNT = "migration_count"
        const val PREF_MIGRATION_AT = "migration_at_ms"
        const val PREF_MIGRATION_OFFLINE = "migration_pending_offline"
    }
}
