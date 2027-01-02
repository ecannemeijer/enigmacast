package com.enigmacast.gdrive

import com.enigmacast.data.gdrive.DriveSyncControl
import com.enigmacast.data.gdrive.DriveSyncRunner
import com.enigmacast.data.gdrive.ReceiverDumpPaging
import com.enigmacast.domain.gdrive.*
import com.enigmacast.domain.sync.SyncPullStream
import java.io.StringReader
import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class GoogleDriveReceiver034Test {
    // Same response shape as EnigmaCastSync 0.3.4: cursor, changes, limit, more.
    private val pages = mapOf(
        0 to "{\"cursor\":2,\"changes\":[{\"rev\":1,\"profile_id\":\"p1\",\"entity\":\"history\",\"record_key\":\"iptv/movie/1\",\"op\":\"upsert\",\"payload\":\"{\\\"source\\\":\\\"iptv\\\",\\\"kind\\\":\\\"movie\\\",\\\"id\\\":\\\"1\\\",\\\"watched\\\":false,\\\"positionMs\\\":1000}\",\"updated_ms\":1001,\"change_id\":\"c1\"},{\"rev\":2,\"profile_id\":\"p1\",\"entity\":\"history\",\"record_key\":\"iptv/movie/1\",\"op\":\"upsert\",\"payload\":\"{\\\"source\\\":\\\"iptv\\\",\\\"kind\\\":\\\"movie\\\",\\\"id\\\":\\\"1\\\",\\\"watched\\\":false,\\\"positionMs\\\":2000}\",\"updated_ms\":1002,\"change_id\":\"c2\"}],\"limit\":2,\"more\":true}",
        2 to "{\"cursor\":4,\"changes\":[{\"rev\":3,\"profile_id\":\"p1\",\"entity\":\"history\",\"record_key\":\"iptv/movie/1\",\"op\":\"upsert\",\"payload\":\"{\\\"source\\\":\\\"iptv\\\",\\\"kind\\\":\\\"movie\\\",\\\"id\\\":\\\"1\\\",\\\"watched\\\":false,\\\"positionMs\\\":3000}\",\"updated_ms\":1003,\"change_id\":\"c3\"},{\"rev\":4,\"profile_id\":\"p1\",\"entity\":\"history\",\"record_key\":\"iptv/movie/4\",\"op\":\"upsert\",\"payload\":\"{\\\"source\\\":\\\"iptv\\\",\\\"kind\\\":\\\"movie\\\",\\\"id\\\":\\\"4\\\",\\\"watched\\\":false,\\\"positionMs\\\":4000}\",\"updated_ms\":1004,\"change_id\":\"c4\"}],\"limit\":2,\"more\":true}",
        4 to "{\"cursor\":5,\"changes\":[{\"rev\":5,\"profile_id\":\"p1\",\"entity\":\"history\",\"record_key\":\"iptv/movie/5\",\"op\":\"upsert\",\"payload\":\"{\\\"source\\\":\\\"iptv\\\",\\\"kind\\\":\\\"movie\\\",\\\"id\\\":\\\"5\\\",\\\"watched\\\":false,\\\"positionMs\\\":5000}\",\"updated_ms\":1005,\"change_id\":\"c5\"}],\"limit\":2,\"more\":false}",
    )

    private fun cursorOf(path: String): Int {
        val query = URLDecoder.decode(path.substringAfter("?"), "UTF-8")
        return query.split("&").first { it.startsWith("cursor=") }.substringAfter("=").toInt()
    }

    @Test fun server034PagesTerminateAndMigrationUploadsToDrive() = runBlocking {
        var uploaded: ByteArray? = null
        val requests = ArrayList<Int>()
        val phases = java.util.Collections.synchronizedList(ArrayList<String?>())
        var migrated = false
        var syncing = false
        val key = GoogleDriveCrypto.generateSyncKey()
        val transport = object : DriveBlobTransport {
            override fun downloadEncryptedBlob(): ByteArray? = uploaded
            override fun uploadEncryptedBlob(blob: ByteArray) { uploaded = blob }
        }
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = true
            override suspend fun pullFullSnapshot(): GoogleDriveSnapshot {
                val histories = LinkedHashMap<String, SyncedHistory>()
                val count = ReceiverDumpPaging.read("p1", open = { path ->
                    val cursor = cursorOf(path)
                    requests.add(cursor)
                    StringReader(pages[cursor] ?: error("Unexpected cursor $cursor"))
                }) { raw ->
                    val o = Json.parseToJsonElement(raw).jsonObject
                    val p = Json.parseToJsonElement(o.getValue("payload").jsonPrimitive.content).jsonObject
                    val id = p.getValue("id").jsonPrimitive.content
                    histories[id] = SyncedHistory(
                        profileId = "p1",
                        source = p.getValue("source").jsonPrimitive.content,
                        kind = p.getValue("kind").jsonPrimitive.content,
                        id = id,
                        positionMs = p.getValue("positionMs").jsonPrimitive.long,
                        updatedMs = o.getValue("updated_ms").jsonPrimitive.long,
                    )
                }
                assertEquals(5, count)
                return GoogleDriveSnapshot(histories = histories.values.toList())
            }
        }
        val result = DriveSyncRunner(onPhase = { phases.add(it) }).run({ syncing = it }, {}) {
            GoogleDriveSyncCoordinator.runSync(
                syncKey = key,
                transport = transport,
                receiver = receiver,
                migrationState = object : MigrationStateStore {
                    override fun isMigrationDone() = migrated
                    override fun markMigrationDone(itemCount: Int, atMs: Long) { migrated = true }
                    override fun markMigrationPendingOffline() = Unit
                },
                backupSink = object : MigrationBackupSink {
                    override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) = Unit
                },
                readLocal = { GoogleDriveSnapshot() },
                applyMergedToLocal = {},
                phase = { DriveSyncControl.phaseNow(it) },
            )
        }

        assertTrue(result.toString(), result is DriveSyncOutcome.Success)
        assertEquals(listOf(0, 2, 4), requests)
        assertTrue(migrated)
        assertFalse(syncing)
        assertNotNull(uploaded)
        val decoded = GoogleDriveSnapshot.decode(String(GoogleDriveCrypto.decrypt(uploaded!!, key), Charsets.UTF_8))
        assertEquals(listOf("1", "4", "5"), decoded.histories.map { it.id }.sorted())
        assertEquals(3000L, decoded.histories.first { it.id == "1" }.positionMs)
        val order = listOf("reading local data", "reading Google Drive", "reading receiver data", "uploading to Google Drive", "applying merged data")
        val indexes = order.map { phases.indexOf(it) }
        assertTrue(phases.toString(), indexes.all { it >= 0 })
        assertEquals(indexes.sorted(), indexes)
        assertNull(phases.last())

        val empty = SyncPullStream.read(StringReader("""{"cursor":5,"changes":[],"limit":2,"more":false}""")) { }
        assertEquals(5, empty.cursor)
        assertEquals(false, empty.more)
        assertEquals(0, empty.received)
    }

    @Test fun repeatedServerPageFailsMigrationAndUploadsNothing() = runBlocking {
        var uploads = 0
        var migrated = false
        var syncing = false
        val transport = object : DriveBlobTransport {
            override fun downloadEncryptedBlob(): ByteArray? = null
            override fun uploadEncryptedBlob(blob: ByteArray) { uploads++ }
        }
        val receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = true
            override suspend fun pullFullSnapshot(): GoogleDriveSnapshot {
                var calls = 0
                ReceiverDumpPaging.read("p1", open = {
                    if (++calls > 3) error("Paging did not stop")
                    StringReader(pages.getValue(0))
                }) { }
                return GoogleDriveSnapshot()
            }
        }
        val result = DriveSyncRunner().run({ syncing = it }, {}) {
            GoogleDriveSyncCoordinator.runSync(
                syncKey = GoogleDriveCrypto.generateSyncKey(),
                transport = transport,
                receiver = receiver,
                migrationState = object : MigrationStateStore {
                    override fun isMigrationDone() = migrated
                    override fun markMigrationDone(itemCount: Int, atMs: Long) { migrated = true }
                    override fun markMigrationPendingOffline() = Unit
                },
                backupSink = object : MigrationBackupSink {
                    override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) = Unit
                },
                readLocal = { GoogleDriveSnapshot() },
                applyMergedToLocal = {},
                phase = { DriveSyncControl.phaseNow(it) },
            )
        }
        assertTrue(result.toString(), result is DriveSyncOutcome.Failed)
        assertTrue((result as DriveSyncOutcome.Failed).message.contains("did not advance"))
        assertEquals(0, uploads)
        assertFalse(migrated)
        assertFalse(syncing)
    }
}
