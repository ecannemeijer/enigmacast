package com.enigmacast.gdrive

import com.enigmacast.domain.gdrive.DriveDisconnectOutcome
import com.enigmacast.domain.gdrive.DriveDisconnectReason
import com.enigmacast.domain.gdrive.DriveSyncOutcome
import com.enigmacast.domain.gdrive.GoogleDriveReturnSync
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.ReceiverReturnSource
import com.enigmacast.domain.gdrive.ReceiverReturnWriter
import com.enigmacast.domain.gdrive.SyncedAudioBoost
import com.enigmacast.domain.gdrive.SyncedDocument
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.enigmacast.domain.gdrive.SyncedHistory
import com.enigmacast.domain.gdrive.SyncedPlaylist
import com.enigmacast.domain.gdrive.SyncedProfile
import com.enigmacast.domain.gdrive.SyncedProvider
import com.enigmacast.domain.gdrive.SyncedProviders
import com.enigmacast.domain.gdrive.SyncedResume
import com.enigmacast.domain.gdrive.SyncedTombstone
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveReturnSyncTest {
    private val events = ArrayList<String>()
    private var connected = true
    private var local = GoogleDriveSnapshot()
    private var backup: GoogleDriveSnapshot? = null
    private var driveResult: DriveSyncOutcome = DriveSyncOutcome.Success(0, true)

    private inner class Receiver(var state: GoogleDriveSnapshot = GoogleDriveSnapshot()) : ReceiverReturnSource {
        var configured = true
        var pullFails = false
        var pushFails = false
        var pushed: GoogleDriveSnapshot? = null
        override fun isConfigured() = configured
        override suspend fun pullFullSnapshot(): GoogleDriveSnapshot {
            events += "pull"
            if (pullFails) throw IOException("offline")
            return state
        }
        override suspend fun pushMergedSnapshot(merged: GoogleDriveSnapshot, receiver: GoogleDriveSnapshot) {
            events += "push"
            if (pushFails) throw IOException("offline")
            pushed = merged
        }
    }

    private fun fav(id: String, title: String = id, at: Long = 100L) =
        SyncedFavorite("p1", "vod", "m", id, title, addedMs = at)

    private suspend fun run(receiver: Receiver, force: Boolean = false) = GoogleDriveReturnSync.run(
        receiver = receiver,
        finalDriveSync = {
            events += "drive"
            driveResult
        },
        readLocal = { local },
        saveBackup = { events += "backup"; backup = it },
        applyLocal = { events += "local"; local = it },
        disconnect = { events += "disconnect"; connected = false },
        force = force,
        nowMs = { 10_000L },
    )

    @Test
    fun finalDriveSyncThenMergeBackupAndPushBeforeDisconnect() = runTest {
        local = GoogleDriveSnapshot(
            favorites = listOf(fav("shared", "From Drive", 300), fav("drive"), fav("keep", "Restored", 500)),
            favoriteTombstones = listOf(SyncedTombstone("p1", "vod/m/deleted-on-drive", 400)),
        )
        val receiver = Receiver(
            GoogleDriveSnapshot(
                favorites = listOf(
                    fav("shared", "Old receiver", 200),
                    fav("receiver"),
                    fav("deleted-on-drive", at = 100),
                    fav("deleted-on-receiver", at = 100).copy(id = "receiver-unaffected"),
                ).filter { it.id != "receiver-unaffected" },
                favoriteTombstones = listOf(
                    SyncedTombstone("p1", "vod:m:keep", 200),
                    SyncedTombstone("p1", "vod/m/drive", 50),
                ),
            ),
        )

        val result = run(receiver)
        assertEquals(listOf("drive", "pull", "backup", "local", "push", "disconnect"), events)
        val pushed = receiver.pushed!!
        assertEquals(listOf("drive", "keep", "receiver", "shared"), pushed.favorites.map { it.id }.sorted())
        assertEquals("From Drive", pushed.favorites.single { it.id == "shared" }.title)
        assertTrue(pushed.favoriteTombstones.any { it.recordKey == "vod/m/deleted-on-drive" })
        assertFalse(pushed.favoriteTombstones.any { it.recordKey.contains("keep") })
        assertEquals(pushed, backup)
        assertEquals(DriveDisconnectOutcome.Disconnected(pushed.itemCount()), result)
        assertFalse(connected)
    }

    @Test
    fun newerReceiverItemsAndDeletionsWin() = runTest {
        local = GoogleDriveSnapshot(
            favorites = listOf(fav("shared", "Local", 100), fav("remove", at = 100)),
            resumes = listOf(SyncedResume("p1", "vod", "m", "r", positionMs = 10, durationMs = 100, updatedMs = 100, title = "R")),
        )
        val receiver = Receiver(
            GoogleDriveSnapshot(
                favorites = listOf(fav("shared", "Receiver", 200)),
                favoriteTombstones = listOf(SyncedTombstone("p1", "vod/m/remove", 300)),
                resumes = listOf(SyncedResume("p1", "vod", "m", "r", positionMs = 20, durationMs = 100, updatedMs = 200, title = "R")),
            ),
        )
        run(receiver)
        assertEquals(listOf("shared"), receiver.pushed!!.favorites.map { it.id })
        assertEquals("Receiver", receiver.pushed!!.favorites.single().title)
        assertEquals(20L, receiver.pushed!!.resumes.single().positionMs)
        assertEquals("vod/m/remove", receiver.pushed!!.favoriteTombstones.single().recordKey)
    }

    @Test
    fun unreachableReceiverKeepsDriveLinkedUntilRetryOrExplicitConfirmation() = runTest {
        local = GoogleDriveSnapshot(favorites = listOf(fav("a")))
        val receiver = Receiver().apply { pullFails = true }
        val first = run(receiver) as DriveDisconnectOutcome.NeedsConfirmation
        assertEquals(DriveDisconnectReason.ReceiverUnavailable, first.reason)
        assertTrue(connected)
        assertNull(receiver.pushed)

        receiver.pullFails = false
        receiver.pushFails = true
        val second = run(receiver) as DriveDisconnectOutcome.NeedsConfirmation
        assertEquals(DriveDisconnectReason.ReceiverUnavailable, second.reason)
        assertTrue(connected)
        assertEquals(local, backup)

        receiver.pushFails = false
        assertTrue(run(receiver) is DriveDisconnectOutcome.Disconnected)
        assertFalse(connected)
    }

    @Test
    fun confirmedForcedDisconnectKeepsLocalBackup() = runTest {
        local = GoogleDriveSnapshot(favorites = listOf(fav("a")))
        val receiver = Receiver().apply { pullFails = true }
        run(receiver)
        assertTrue(connected)
        val result = run(receiver, force = true)
        assertEquals(DriveDisconnectOutcome.Disconnected(forced = true), result)
        assertEquals(local, backup)
        assertFalse(connected)
    }

    @Test
    fun failedFinalDriveSyncDoesNotDisconnectOrPush() = runTest {
        driveResult = DriveSyncOutcome.WrongSyncKey
        val receiver = Receiver()
        val result = run(receiver) as DriveDisconnectOutcome.NeedsConfirmation
        assertEquals(DriveDisconnectReason.DriveSyncFailed, result.reason)
        assertEquals(listOf("drive"), events)
        assertTrue(connected)
    }

    @Test
    fun backupFailurePreventsPushAndDisconnect() = runTest {
        val receiver = Receiver()
        val result = GoogleDriveReturnSync.run(
            receiver = receiver,
            finalDriveSync = { DriveSyncOutcome.Success(0, false) },
            readLocal = { local },
            saveBackup = { throw IOException("disk full") },
            applyLocal = {},
            disconnect = { connected = false },
        )
        assertTrue(result is DriveDisconnectOutcome.Failed)
        assertTrue(connected)
        assertNull(receiver.pushed)
    }

    @Test
    fun noReceiverRetainsSimpleDisconnect() = runTest {
        val receiver = Receiver().apply { configured = false }
        assertEquals(DriveDisconnectOutcome.Disconnected(), run(receiver))
        assertEquals(listOf("disconnect"), events)
    }

    @Test
    fun providersFromBothSidesAreRetained() = runTest {
        local = GoogleDriveSnapshot(providers = SyncedProviders(listOf(SyncedProvider("a", "A")), updatedMs = 300))
        val receiver = Receiver(GoogleDriveSnapshot(providers = SyncedProviders(listOf(SyncedProvider("b", "B")), updatedMs = 200)))
        run(receiver)
        assertEquals(listOf("a", "b"), receiver.pushed!!.providers!!.providers.map { it.id })
    }

    @Test
    fun writerSendsAllChangedDataAndSkipsUnchangedRecords() {
        val requests = ArrayList<Pair<String, String>>()
        val writer = ReceiverReturnWriter { path, body ->
            requests += path to body
            if (path == "/api/v1/sync/push") {
                val n = Json.parseToJsonElement(body).jsonObject["changes"]!!.jsonArray.size
                "{\"results\":[" + List(n) { "\"accept\"" }.joinToString(",") + "]}"
            } else {
                "{\"result\":\"accept\"}"
            }
        }
        val unchanged = fav("unchanged")
        val deleted = fav("deleted")
        val receiver = GoogleDriveSnapshot(favorites = listOf(unchanged, deleted))
        val merged = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "One", updatedMs = 100)),
            settings = mapOf("p1" to SyncedDocument("{\"setting\":true}", 100)),
            favorites = listOf(unchanged, fav("new")),
            favoriteTombstones = listOf(SyncedTombstone("p1", "vod:m:deleted", 200)),
            resumes = listOf(SyncedResume("p1", "vod", "m", "r", positionMs = 1, durationMs = 2, updatedMs = 100, title = "R")),
            histories = listOf(SyncedHistory("p1", "vod", "m", "h", updatedMs = 100)),
            audioBoosts = listOf(SyncedAudioBoost("p1", "ch", 2, 100)),
            playlist = SyncedPlaylist(kind = "M3U", m3uUrl = "http://example.invalid/list", updatedMs = 100),
            providers = SyncedProviders(listOf(SyncedProvider("a", "A")), updatedMs = 100),
            torrent = SyncedDocument("{\"source\":\"torrent\",\"kind\":\"settings\",\"id\":\"device\"}", 100),
        )
        writer.write(merged, receiver)

        assertEquals("/api/v1/profiles", requests.first().first)
        val changes = requests.filter { it.first == "/api/v1/sync/push" }
            .flatMap { Json.parseToJsonElement(it.second).jsonObject["changes"]!!.jsonArray }
            .map { it.jsonObject }
        assertEquals(
            setOf("settings", "favorite", "progress", "history", "audio_boost", "torrent"),
            changes.map { it["entity"]!!.jsonPrimitive.content }.toSet(),
        )
        assertFalse(changes.any { it["key"]!!.jsonPrimitive.content == "vod/m/unchanged" })
        val deletion = changes.single { it["op"]!!.jsonPrimitive.content == "delete" }
        assertEquals("vod/m/deleted", deletion["key"]!!.jsonPrimitive.content)
        assertEquals("200", deletion["updatedMs"]!!.jsonPrimitive.content)
        assertTrue(requests.any { it.first == "/api/v1/playlists" })
        assertTrue(requests.any { it.first == "/api/v1/iptv/providers" })
    }

    @Test(expected = IOException::class)
    fun writerRejectsUnacceptedChanges() {
        val writer = ReceiverReturnWriter { _, _ -> "{\"results\":[\"reject\"]}" }
        writer.write(GoogleDriveSnapshot(favorites = listOf(fav("a"))), GoogleDriveSnapshot())
    }
}
