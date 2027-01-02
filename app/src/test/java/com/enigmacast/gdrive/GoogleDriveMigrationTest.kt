package com.enigmacast.gdrive

import com.enigmacast.domain.gdrive.DriveBlobTransport
import com.enigmacast.domain.gdrive.DriveSyncOutcome
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.GoogleDriveSyncCoordinator
import com.enigmacast.domain.gdrive.MigrationBackupSink
import com.enigmacast.domain.gdrive.MigrationStateStore
import com.enigmacast.domain.gdrive.ReceiverDumpProvider
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.enigmacast.domain.gdrive.SyncedProfile
import com.enigmacast.domain.gdrive.SyncedResume
import com.enigmacast.domain.gdrive.SyncedTombstone
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveMigrationTest {

    private class FakeTransport(var blob: ByteArray? = null) : DriveBlobTransport {
        var uploadCount = 0
        override fun downloadEncryptedBlob(): ByteArray? = blob
        override fun uploadEncryptedBlob(blob: ByteArray) {
            this.blob = blob
            uploadCount++
        }
    }

    private class FakeMigrationState(var done: Boolean = false) : MigrationStateStore {
        var migratedCount = 0
        var pendingOffline = false
        override fun isMigrationDone(): Boolean = done
        override fun markMigrationDone(itemCount: Int, atMs: Long) {
            done = true
            migratedCount = itemCount
            pendingOffline = false
        }
        override fun markMigrationPendingOffline() {
            done = false
            pendingOffline = true
        }
    }

    private class FakeBackupSink : MigrationBackupSink {
        var saved: GoogleDriveSnapshot? = null
        override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) {
            saved = snapshot
        }
    }

    @Test
    fun migratesReceiverDataWhenDriveIsEmptyAndIsIdempotent() = runTest {
        val key = GoogleDriveCrypto.generateSyncKey()
        val transport = FakeTransport(null)
        val migState = FakeMigrationState(false)
        val backup = FakeBackupSink()

        var local = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "Enrico", updatedMs = 100L)),
            favorites = listOf(SyncedFavorite("p1", "vod", "m", "local-1", "Local Film", addedMs = 100L)),
        )
        val receiverSnap = GoogleDriveSnapshot(
            profiles = listOf(
                SyncedProfile("p1", "Enrico", updatedMs = 100L),
                SyncedProfile("p2", "Partner", updatedMs = 150L),
            ),
            favorites = listOf(
                SyncedFavorite("p1", "vod", "m", "rx-1", "Receiver Film", addedMs = 200L),
            ),
            resumes = listOf(
                SyncedResume("p2", "vod", "m", "rx-2", positionMs = 12_000L, durationMs = 90_000L, updatedMs = 250L, title = "Series"),
            ),
        )
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = true
            override suspend fun pullFullSnapshot() = receiverSnap
        }

        val outcome = GoogleDriveSyncCoordinator.runSync(
            syncKey = key,
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { local },
            applyMergedToLocal = { local = it },
        )

        assertTrue(outcome is DriveSyncOutcome.Success)
        val success = outcome as DriveSyncOutcome.Success
        assertTrue(success.migratedFromReceiver)
        assertEquals(receiverSnap.itemCount(), success.migratedItemCount)
        assertTrue(migState.done)
        assertNotNull(backup.saved)
        assertEquals(1, transport.uploadCount)
        // Both local and receiver favorites preserved
        assertEquals(listOf("local-1", "rx-1"), local.favorites.map { it.id }.sorted())
        assertEquals(2, local.profiles.size)

        // Idempotent re-run: forcing migration again yields identical items, zero duplicates
        migState.done = false
        val rerun = GoogleDriveSyncCoordinator.runSync(
            syncKey = key,
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { local },
            applyMergedToLocal = { local = it },
        )
        assertTrue(rerun is DriveSyncOutcome.Success)
        assertEquals(listOf("local-1", "rx-1"), local.favorites.map { it.id }.sorted())
        assertEquals(2, local.profiles.size)
    }

    @Test
    fun migratesWhenBothReceiverAndDriveHaveDataWithoutDeletionsOrLoss() = runTest {
        val key = "ABCD-EFGH-JKLM-NPQR"
        val existingDrive = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "Enrico Drive", updatedMs = 300L)),
            favorites = listOf(
                SyncedFavorite("p1", "vod", "m", "shared", "Drive Newer Title", addedMs = 400L),
                SyncedFavorite("p1", "vod", "m", "drive-only", "Drive Only", addedMs = 350L),
            ),
            // Even if Drive had a tombstone for rx-only, migration must NOT lose receiver items!
            favoriteTombstones = listOf(SyncedTombstone("p1", "vod:m:rx-only", deletedMs = 999L)),
        )
        val encryptedDrive = GoogleDriveCrypto.encrypt(GoogleDriveSnapshot.encode(existingDrive).toByteArray(), key)
        val transport = FakeTransport(encryptedDrive)
        val migState = FakeMigrationState(false)
        val backup = FakeBackupSink()

        var local = GoogleDriveSnapshot(
            favorites = listOf(SyncedFavorite("p1", "vod", "m", "local-only", "Local Only", addedMs = 100L)),
        )
        val receiverSnap = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "Enrico Old", updatedMs = 200L)),
            favorites = listOf(
                SyncedFavorite("p1", "vod", "m", "shared", "Receiver Older Title", addedMs = 250L),
                SyncedFavorite("p1", "vod", "m", "rx-only", "Receiver Only", addedMs = 260L),
            ),
        )
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = true
            override suspend fun pullFullSnapshot() = receiverSnap
        }

        val outcome = GoogleDriveSyncCoordinator.runSync(
            syncKey = key,
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { local },
            applyMergedToLocal = { local = it },
        )

        assertTrue(outcome is DriveSyncOutcome.Success)
        assertTrue(migState.done)
        // Union of all 4 favorites, zero loss!
        assertEquals(listOf("drive-only", "local-only", "rx-only", "shared"), local.favorites.map { it.id }.sorted())
        // Newest timestamp wins for shared item & profile
        assertEquals("Drive Newer Title", local.favorites.first { it.id == "shared" }.title)
        assertEquals("Enrico Drive", local.profiles.first { it.uuid == "p1" }.name)
    }

    @Test
    fun receiverOfflineDefersMigrationAndRetriesWhenBackOnline() = runTest {
        val key = GoogleDriveCrypto.generateSyncKey()
        val transport = FakeTransport(null)
        val migState = FakeMigrationState(false)
        val backup = FakeBackupSink()
        var local = GoogleDriveSnapshot(
            favorites = listOf(SyncedFavorite("p1", "vod", "m", "local-1", "Local", addedMs = 100L)),
        )
        var online = false
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = true
            override suspend fun pullFullSnapshot(): GoogleDriveSnapshot {
                if (!online) throw IOException("Connection timed out")
                return GoogleDriveSnapshot(
                    favorites = listOf(SyncedFavorite("p1", "vod", "m", "rx-1", "From Receiver", addedMs = 200L)),
                )
            }
        }

        // Attempt 1: receiver offline
        val first = GoogleDriveSyncCoordinator.runSync(
            syncKey = key,
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { local },
            applyMergedToLocal = { local = it },
        )
        assertEquals(DriveSyncOutcome.MigrationPendingReceiverOffline, first)
        assertFalse(migState.done)
        assertTrue(migState.pendingOffline)
        assertNotNull(backup.saved)
        assertEquals(0, transport.uploadCount)

        // Attempt 2: receiver comes back online -> retries and completes!
        online = true
        val second = GoogleDriveSyncCoordinator.runSync(
            syncKey = key,
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { local },
            applyMergedToLocal = { local = it },
        )
        assertTrue(second is DriveSyncOutcome.Success)
        assertTrue(migState.done)
        assertFalse(migState.pendingOffline)
        assertEquals(1, transport.uploadCount)
        assertEquals(listOf("local-1", "rx-1"), local.favorites.map { it.id }.sorted())
    }

    @Test
    fun wrongSyncKeyAbortsWithoutOverwritingRemoteDrive() = runTest {
        val originalBlob = GoogleDriveCrypto.encrypt(
            GoogleDriveSnapshot.encode(GoogleDriveSnapshot()).toByteArray(),
            "ABCD-EFGH-JKLM-NPQR",
        )
        val transport = FakeTransport(originalBlob)
        val migState = FakeMigrationState(true)
        val backup = FakeBackupSink()
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = false
            override suspend fun pullFullSnapshot() = GoogleDriveSnapshot()
        }

        val outcome = GoogleDriveSyncCoordinator.runSync(
            syncKey = "2345-6789-ABCD-EFGH",
            transport = transport,
            receiver = receiver,
            migrationState = migState,
            backupSink = backup,
            readLocal = { GoogleDriveSnapshot() },
            applyMergedToLocal = {},
        )
        assertEquals(DriveSyncOutcome.WrongSyncKey, outcome)
        assertEquals(0, transport.uploadCount)
    }
}
