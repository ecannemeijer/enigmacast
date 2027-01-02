package com.enigmacast.domain.gdrive

import java.io.IOException

sealed interface DriveSyncOutcome {
    data class Success(
        val appliedRemoteItems: Int,
        val uploaded: Boolean,
        val migratedFromReceiver: Boolean = false,
        val migratedItemCount: Int = 0,
    ) : DriveSyncOutcome

    data object MigrationPendingReceiverOffline : DriveSyncOutcome
    data object WrongSyncKey : DriveSyncOutcome
    data class Failed(val message: String) : DriveSyncOutcome
}

interface DriveBlobTransport {
    @Throws(IOException::class)
    fun downloadEncryptedBlob(): ByteArray?

    /** All copies, primary first. Duplicates are merged before uploading. */
    @Throws(IOException::class)
    fun downloadEncryptedBlobs(): List<ByteArray> = listOfNotNull(downloadEncryptedBlob())

    val needsConsolidation: Boolean get() = false

    @Throws(IOException::class)
    fun uploadEncryptedBlob(blob: ByteArray)
}

interface MigrationBackupSink {
    fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot)
}

interface MigrationStateStore {
    fun isMigrationDone(): Boolean
    fun markMigrationDone(itemCount: Int, atMs: Long)
    fun markMigrationPendingOffline()
}

interface ReceiverDumpProvider {
    fun isConfigured(): Boolean

    @Throws(IOException::class)
    suspend fun pullFullSnapshot(): GoogleDriveSnapshot
}

/**
 * Pure, unit-testable orchestrator for Google Drive sync and one-time (idempotent)
 * Enigma2 receiver -> Google Drive migration.
 */
object GoogleDriveSyncCoordinator {

    suspend fun runSync(
        syncKey: String,
        transport: DriveBlobTransport,
        receiver: ReceiverDumpProvider,
        migrationState: MigrationStateStore,
        backupSink: MigrationBackupSink,
        readLocal: suspend () -> GoogleDriveSnapshot,
        applyMergedToLocal: suspend (GoogleDriveSnapshot) -> Unit,
        nowMs: () -> Long = { System.currentTimeMillis() },
        phase: suspend (String) -> Unit = {},
    ): DriveSyncOutcome {
        phase("reading local data")
        val local = readLocal()
        phase("reading Google Drive")

        // Step 1: Read and decrypt any existing Drive file first (never overwrite on wrong key).
        val remoteBlobs = try {
            transport.downloadEncryptedBlobs()
        } catch (e: IOException) {
            return DriveSyncOutcome.Failed(e.message ?: "Google Drive download failed")
        }
        val consolidate = transport.needsConsolidation || remoteBlobs.size > 1

        phase("decrypting Google Drive data")
        var remoteSnapshot: GoogleDriveSnapshot? = null
        try {
            for (remoteBlob in remoteBlobs) {
                val plain = GoogleDriveCrypto.decrypt(remoteBlob, syncKey)
                val decoded = GoogleDriveSnapshot.decode(String(plain, Charsets.UTF_8))
                val primary = remoteSnapshot
                // Pass the newer primary as local so duplicate merging keeps the same conflict rules.
                remoteSnapshot = if (primary == null) decoded else GoogleDriveMerge.merge(primary, decoded, nowMs()).merged
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: WrongSyncKeyException) {
            return DriveSyncOutcome.WrongSyncKey
        } catch (e: Exception) {
            return DriveSyncOutcome.Failed(e.message ?: "Corrupt Google Drive sync archive")
        }

        // Step 2: If receiver sync is configured and migration hasn't completed yet, migrate first.
        if (receiver.isConfigured() && !migrationState.isMigrationDone()) {
            phase("saving pre-migration backup")
            runCatching { backupSink.savePreMigrationBackup(local) }
            phase("reading receiver data")
            val receiverSnapshot = try {
                receiver.pullFullSnapshot()
            } catch (e: com.enigmacast.data.gdrive.DriveSyncAbortedException) {
                return DriveSyncOutcome.Failed("reading receiver data: ${e.message}")
            } catch (_: IOException) {
                migrationState.markMigrationPendingOffline()
                return DriveSyncOutcome.MigrationPendingReceiverOffline
            }

            phase("merging receiver data")
            val merge = GoogleDriveMerge.mergeForMigration(
                local = local,
                receiver = receiverSnapshot,
                remoteDrive = remoteSnapshot,
                nowMs = nowMs(),
            )
            phase("encrypting data")
            val encrypted = GoogleDriveCrypto.encrypt(
                GoogleDriveSnapshot.encode(merge.merged).toByteArray(Charsets.UTF_8),
                syncKey,
            )
            phase("uploading to Google Drive")
            try {
                transport.uploadEncryptedBlob(encrypted)
            } catch (e: IOException) {
                return DriveSyncOutcome.Failed(e.message ?: "Google Drive upload failed")
            }
            phase("applying merged data")
            if (merge.localNeedsApply) {
                applyMergedToLocal(merge.merged)
            }
            phase("finishing migration")
            val count = receiverSnapshot.itemCount()
            migrationState.markMigrationDone(count, nowMs())
            return DriveSyncOutcome.Success(
                appliedRemoteItems = merge.remoteAppliedCount,
                uploaded = true,
                migratedFromReceiver = true,
                migratedItemCount = count,
            )
        }

        // Step 3: Regular bidirectional LWW merge with Google Drive.
        phase("merging data")
        val merge = GoogleDriveMerge.merge(local, remoteSnapshot, nowMs())
        if (merge.localNeedsApply) {
            phase("applying merged data")
            applyMergedToLocal(merge.merged)
        }
        var uploaded = false
        if (merge.remoteNeedsUpload || consolidate) {
            phase("encrypting data")
            val encrypted = GoogleDriveCrypto.encrypt(
                GoogleDriveSnapshot.encode(merge.merged).toByteArray(Charsets.UTF_8),
                syncKey,
            )
            phase("uploading to Google Drive")
            try {
                transport.uploadEncryptedBlob(encrypted)
                uploaded = true
            } catch (e: IOException) {
                return DriveSyncOutcome.Failed(e.message ?: "Google Drive upload failed")
            }
        }
        phase("finishing sync")
        return DriveSyncOutcome.Success(
            appliedRemoteItems = merge.remoteAppliedCount,
            uploaded = uploaded,
        )
    }
}
