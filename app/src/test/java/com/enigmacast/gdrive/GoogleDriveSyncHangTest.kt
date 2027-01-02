package com.enigmacast.gdrive

import com.enigmacast.data.gdrive.DriveSyncAbortedException
import com.enigmacast.data.gdrive.DriveSyncControl
import com.enigmacast.data.gdrive.DriveSyncRunner
import com.enigmacast.data.gdrive.ReceiverDumpPaging
import com.enigmacast.domain.gdrive.*
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class GoogleDriveSyncHangTest {
    private class State {
        @Volatile var syncing = false
        val outcomes = ArrayList<DriveSyncOutcome>()
        fun record(o: DriveSyncOutcome) { synchronized(outcomes) { outcomes.add(o) } }
    }

    private val transport = object : DriveBlobTransport {
        var uploaded = false
        override fun downloadEncryptedBlob(): ByteArray? = null
        override fun uploadEncryptedBlob(blob: ByteArray) { uploaded = true }
    }

    private class Migration : MigrationStateStore {
        @Volatile var done = false
        override fun isMigrationDone() = done
        override fun markMigrationDone(itemCount: Int, atMs: Long) { done = true }
        override fun markMigrationPendingOffline() = Unit
    }

    private fun receiver(block: suspend () -> GoogleDriveSnapshot) = object : ReceiverDumpProvider {
        override fun isConfigured() = true
        override suspend fun pullFullSnapshot() = block()
    }

    private suspend fun migrate(m: Migration, r: ReceiverDumpProvider) =
        GoogleDriveSyncCoordinator.runSync(
            syncKey = "ABCDEF-123456",
            transport = transport,
            receiver = r,
            migrationState = m,
            backupSink = object : MigrationBackupSink {
                override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) = Unit
            },
            readLocal = { GoogleDriveSnapshot() },
            applyMergedToLocal = {},
            phase = { DriveSyncControl.phaseNow(it) },
        )

    @Test fun hangingReceiverMigrationTimesOutShowsErrorAndAllowsRetry() = runBlocking {
        val logs = java.util.Collections.synchronizedList(ArrayList<String>())
        val runner = DriveSyncRunner(timeoutMs = 2_000, phaseTimeoutMs = 300, log = { logs.add(it) })
        val state = State()
        val migration = Migration()

        val result = withTimeout(5_000) {
            runner.run({ state.syncing = it }, state::record) {
                migrate(migration, receiver { awaitCancellation() })
            }
        }
        assertTrue(result is DriveSyncOutcome.Failed)
        assertTrue((result as DriveSyncOutcome.Failed).message.contains("reading receiver data"))
        assertFalse(state.syncing)
        assertEquals(result, state.outcomes.single())
        assertFalse(migration.done)
        assertFalse(transport.uploaded)
        assertTrue(logs.any { it.contains("timeout during reading receiver data") })

        // The cancelled worker exits promptly; give it a moment before retrying.
        kotlinx.coroutines.delay(100)
        val retry = runner.run({ state.syncing = it }, state::record) {
            migrate(migration, receiver { GoogleDriveSnapshot() })
        }
        assertTrue(retry is DriveSyncOutcome.Success)
        assertTrue(migration.done)
        assertFalse(state.syncing)
    }

    @Test fun blockingNetworkCallDoesNotKeepSyncingAndCannotContinueAfterTimeout() = runBlocking {
        val release = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val runner = DriveSyncRunner(timeoutMs = 300, phaseTimeoutMs = 5_000)
        val state = State()
        var continued = false
        try {
            val result = withTimeout(5_000) {
                runner.run({ state.syncing = it }, state::record) {
                    DriveSyncControl.phaseNow("uploading to Google Drive")
                    try {
                        // Simulate blocking I/O that ignores coroutine cancellation.
                        while (release.count > 0) {
                            try { release.await(50, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { }
                        }
                        DriveSyncControl.checkpoint()
                        continued = true
                        DriveSyncOutcome.WrongSyncKey
                    } finally {
                        stopped.countDown()
                    }
                }
            }
            assertTrue(result is DriveSyncOutcome.Failed)
            assertFalse(state.syncing)

            val second = runner.run({ state.syncing = it }, state::record) { DriveSyncOutcome.WrongSyncKey }
            assertTrue(second is DriveSyncOutcome.Failed)
            assertFalse(state.syncing)
        } finally {
            release.countDown()
        }
        assertTrue(stopped.await(5, TimeUnit.SECONDS))
        assertFalse(continued)
    }

    @Test fun exceptionAndMemoryErrorResetSyncing(): Unit = runBlocking {
        val runner = DriveSyncRunner()
        val state = State()
        val failed = runner.run({ state.syncing = it }, state::record) { throw IOException("HTTP 500") }
        assertTrue((failed as DriveSyncOutcome.Failed).message.contains("HTTP 500"))
        assertFalse(state.syncing)

        val memory = runner.run({ state.syncing = it }, state::record) { throw OutOfMemoryError("test") }
        assertTrue((memory as DriveSyncOutcome.Failed).message.contains("Not enough memory"))
        assertFalse(state.syncing)

        try {
            runner.run({ state.syncing = it }, { throw IOException("storage failed") }) {
                DriveSyncOutcome.WrongSyncKey
            }
        } finally {
            assertFalse(state.syncing)
        }
    }

    @Test fun cancellationResetsSyncing() = runBlocking {
        val runner = DriveSyncRunner()
        val state = State()
        val entered = CountDownLatch(1)
        val job = launch {
            runner.run({ state.syncing = it }, state::record) {
                entered.countDown()
                awaitCancellation()
            }
        }
        withTimeout(5_000) {
            while (entered.count > 0) kotlinx.coroutines.delay(10)
        }
        assertTrue(state.syncing)
        job.cancelAndJoin()
        assertFalse(state.syncing)
        assertTrue(state.outcomes.single() is DriveSyncOutcome.Failed)
    }

    private fun page(cursor: Int, revs: List<Int>, more: Boolean?): StringReader {
        val changes = revs.joinToString(",") { "{\"rev\":$it,\"entity\":\"history\"}" }
        val m = if (more == null) "" else ",\"more\":$more"
        return StringReader("{\"changes\":[$changes],\"cursor\":$cursor,\"limit\":50$m}")
    }

    @Test fun receiverCursorThatDoesNotAdvanceFailsInsteadOfHangingOrLosingData() = runBlocking {
        var requests = 0
        try {
            withTimeout(5_000) {
                ReceiverDumpPaging.read("p1", open = {
                    requests++
                    page(10, listOf(10), true)
                }) { }
            }
            fail("Expected pagination failure")
        } catch (e: DriveSyncAbortedException) {
            assertTrue(e.message.orEmpty().contains("did not advance"))
        }
        assertEquals(2, requests)
    }

    @Test fun receiverHistoryIsDeliveredBeforeTheNextPageIsRequested() = runBlocking {
        var delivered = 0
        var requests = 0
        val count = ReceiverDumpPaging.read("p1", open = { path ->
            requests++
            if (requests == 1) page(2, listOf(1, 2), true)
            else {
                assertEquals(2, delivered)
                assertTrue(path.contains("cursor=2"))
                page(3, listOf(3), false)
            }
        }) { delivered++ }
        assertEquals(3, count)
        assertEquals(2, requests)
    }

    @Test fun interruptedReceiverPageResumesAfterLastDeliveredChange() = runBlocking {
        val requests = ArrayList<String>()
        val got = ArrayList<String>()
        val count = ReceiverDumpPaging.read("p1", retryDelayMs = 0, open = { path ->
            requests.add(path)
            if (requests.size == 1) StringReader("{\"changes\":[{\"rev\":1},{\"rev\":2},")
            else page(3, listOf(3), false)
        }) { got.add(it) }
        assertEquals(3, count)
        assertTrue(requests[1].contains("cursor=2"))
        assertEquals(3, got.size)
    }
}
