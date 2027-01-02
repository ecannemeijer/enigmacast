package com.enigmacast.gdrive

import com.enigmacast.data.gdrive.DriveTokenRunner
import com.enigmacast.data.gdrive.DriveUnauthorizedException
import com.enigmacast.data.gdrive.GoogleDriveApiClient
import com.enigmacast.data.gdrive.GoogleDriveEndpoints
import com.enigmacast.data.gdrive.GoogleDriveFolderTransport
import com.enigmacast.domain.gdrive.DriveSyncOutcome
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.GoogleDriveSyncCoordinator
import com.enigmacast.domain.gdrive.MigrationBackupSink
import com.enigmacast.domain.gdrive.MigrationStateStore
import com.enigmacast.domain.gdrive.ReceiverDumpProvider
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleDriveApiClientTest {
    private class Item(
        val id: String,
        val name: String,
        val mime: String,
        val parent: String,
        val marker: String?,
        var content: ByteArray = ByteArray(0),
        var modified: Long = 0L,
        var trashed: Boolean = false,
    )

    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var api: GoogleDriveApiClient
    private val items = LinkedHashMap<String, Item>()
    private var sequence = 0
    private var writes = 0
    private var rejectOnce = false
    private var deleteBeforeUpdate: String? = null
    private var deleteFolderBeforeCreate = false
    private val key = "ABCD-EFGH-JKLM-NPQR"

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        base = "http://127.0.0.1:${server.address.port}"
        api = newClient()
        server.createContext("/") { ex ->
            try {
                handle(ex)
            } catch (e: Throwable) {
                send(ex, 500, e.toString().toByteArray())
            } finally {
                ex.close()
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun newClient() = GoogleDriveApiClient(
        GoogleDriveEndpoints(
            clientId = "id",
            clientSecret = "sec",
            driveApiBaseUrl = "$base/drive/v3",
            driveUploadBaseUrl = "$base/upload/drive/v3",
        ),
    )

    private fun transport(client: GoogleDriveApiClient = api) =
        GoogleDriveFolderTransport(client, DriveTokenRunner { block -> block("valid-token") })

    private fun add(
        name: String,
        mime: String,
        parent: String,
        marker: String? = "1",
        content: ByteArray = ByteArray(0),
    ): Item {
        sequence++
        val item = Item("id-$sequence", name, mime, parent, marker, content, 1_700_000_000L + sequence)
        items[item.id] = item
        return item
    }

    private fun folder(marker: String? = "1") =
        add(GoogleDriveApiClient.FOLDER_NAME, GoogleDriveApiClient.FOLDER_MIME, "root", marker)

    private fun file(folder: Item, content: ByteArray) =
        add("enigmacast-sync-v1.enc", GoogleDriveApiClient.FILE_MIME, folder.id, "1", content)

    private fun active(item: Item): Boolean =
        !item.trashed && (items[item.parent]?.let { active(it) } ?: true)

    private fun folders() = items.values.filter { it.mime == GoogleDriveApiClient.FOLDER_MIME && active(it) }
    private fun files() = items.values.filter { it.mime == GoogleDriveApiClient.FILE_MIME && active(it) }

    private fun meta(item: Item): JsonObject = buildJsonObject {
        put("id", item.id)
        put("name", item.name)
        put("modifiedTime", Instant.ofEpochSecond(item.modified).toString())
        put("parents", buildJsonArray { add(JsonPrimitive(item.parent)) })
        put("trashed", !active(item))
    }

    private fun send(ex: HttpExchange, code: Int, body: ByteArray = ByteArray(0)) {
        if (body.isEmpty()) {
            ex.sendResponseHeaders(code, -1)
        } else {
            ex.sendResponseHeaders(code, body.size.toLong())
            ex.responseBody.write(body)
        }
    }

    private fun sendJson(ex: HttpExchange, body: JsonObject) = send(ex, 200, body.toString().toByteArray())

    private fun query(ex: HttpExchange): Map<String, String> =
        ex.requestURI.rawQuery.orEmpty().split("&").filter { it.isNotEmpty() }.associate {
            val parts = it.split("=", limit = 2)
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        }

    private fun create(metadata: JsonObject, content: ByteArray): Item {
        fun str(name: String) = metadata[name]?.jsonPrimitive?.content.orEmpty()
        val parent = metadata["parents"]!!.jsonArray.single().jsonPrimitive.content
        val marker = metadata["appProperties"]?.let {
            if (it is JsonNull) null else it.jsonObject["enigmacastSync"]?.jsonPrimitive?.content
        }
        return add(str("name"), str("mimeType"), parent, marker, content)
    }

    private fun handle(ex: HttpExchange) {
        if (ex.requestHeaders.getFirst("Authorization") != "Bearer valid-token") {
            send(ex, 401)
            return
        }
        val path = ex.requestURI.path
        val q = query(ex)
        val method = ex.requestMethod
        val body = ex.requestBody.readBytes()

        if (method == "GET" && path == "/drive/v3/files") {
            val search = q["q"].orEmpty()
            if (q["spaces"] != "drive" ||
                !search.contains("appProperties has { key='enigmacastSync' and value='1' }") ||
                !search.contains("trashed=false")
            ) {
                send(ex, 400)
                return
            }
            val name = Regex("(?:^| )name='([^']*)'").find(search)!!.groupValues[1]
            val mime = Regex("mimeType='([^']*)'").find(search)!!.groupValues[1]
            val matches = items.values.filter { it.name == name && it.mime == mime && it.marker == "1" && active(it) }
            // Serve one item per page to verify pagination.
            val offset = q["pageToken"]?.toInt() ?: 0
            sendJson(
                ex,
                buildJsonObject {
                    put("files", buildJsonArray { matches.drop(offset).take(1).forEach { add(meta(it)) } })
                    if (offset + 1 < matches.size) put("nextPageToken", (offset + 1).toString())
                },
            )
            return
        }

        if (method == "POST" && path == "/drive/v3/files") {
            writes++
            val created = create(Json.parseToJsonElement(String(body, Charsets.UTF_8)).jsonObject, ByteArray(0))
            sendJson(ex, meta(created))
            return
        }

        if (method == "POST" && path == "/upload/drive/v3/files") {
            val raw = String(body, Charsets.ISO_8859_1)
            val jsonStart = raw.indexOf("{")
            val jsonEnd = raw.indexOf("\r\n--", jsonStart)
            val metadata = Json.parseToJsonElement(
                String(raw.substring(jsonStart, jsonEnd).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8),
            ).jsonObject
            val parent = metadata["parents"]!!.jsonArray.single().jsonPrimitive.content
            if (deleteFolderBeforeCreate) {
                deleteFolderBeforeCreate = false
                items.remove(parent)
                send(ex, 404)
                return
            }
            val parentItem = items[parent]
            if (parentItem == null) {
                send(ex, 404)
                return
            }
            val type = "Content-Type: application/octet-stream\r\n\r\n"
            val start = raw.indexOf(type) + type.length
            val end = raw.lastIndexOf("\r\n--enigmacast-")
            writes++
            val created = create(metadata, raw.substring(start, end).toByteArray(Charsets.ISO_8859_1))
            sendJson(ex, meta(created))
            return
        }

        val id = path.substringAfterLast('/')
        val item = items[id]
        if (item == null) {
            send(ex, 404)
            return
        }
        when {
            method == "GET" && q["alt"] == "media" -> {
                if (rejectOnce) {
                    rejectOnce = false
                    send(ex, 401)
                } else {
                    send(ex, 200, item.content)
                }
            }
            method == "PATCH" && path.startsWith("/upload/drive/v3/files/") -> {
                if (deleteBeforeUpdate == id) {
                    deleteBeforeUpdate = null
                    items.remove(id)
                    send(ex, 404)
                    return
                }
                writes++
                item.content = body
                sequence++
                item.modified = 1_700_000_000L + sequence
                sendJson(ex, meta(item))
            }
            method == "PATCH" && path.startsWith("/drive/v3/files/") -> {
                val metadata = Json.parseToJsonElement(String(body, Charsets.UTF_8)).jsonObject
                item.trashed = metadata["trashed"]!!.jsonPrimitive.content == "true"
                writes++
                sendJson(ex, meta(item))
            }
            method == "DELETE" -> {
                items.remove(id)
                send(ex, 204)
            }
            else -> send(ex, 400)
        }
    }

    private fun snapshot(vararg ids: String): GoogleDriveSnapshot = GoogleDriveSnapshot(
        favorites = ids.map { id ->
            SyncedFavorite("p1", "vod", "m", id, "Film $id", addedMs = 1_700_000_000_000L)
        },
    )

    private fun encrypt(vararg ids: String, syncKey: String = key): ByteArray =
        GoogleDriveCrypto.encrypt(GoogleDriveSnapshot.encode(snapshot(*ids)).toByteArray(), syncKey)

    private fun decrypt(item: Item): List<String> =
        GoogleDriveSnapshot.decode(String(GoogleDriveCrypto.decrypt(item.content, key), Charsets.UTF_8))
            .favorites.map { it.id }.sorted()

    private suspend fun sync(
        vararg localIds: String,
        client: GoogleDriveApiClient = api,
        syncKey: String = key,
        onLocal: (List<String>) -> Unit = {},
    ): DriveSyncOutcome = GoogleDriveSyncCoordinator.runSync(
        syncKey = syncKey,
        transport = transport(client),
        receiver = object : ReceiverDumpProvider {
            override fun isConfigured() = false
            override suspend fun pullFullSnapshot() = GoogleDriveSnapshot()
        },
        migrationState = object : MigrationStateStore {
            override fun isMigrationDone() = true
            override fun markMigrationDone(itemCount: Int, atMs: Long) = Unit
            override fun markMigrationPendingOffline() = Unit
        },
        backupSink = object : MigrationBackupSink {
            override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) = Unit
        },
        readLocal = { snapshot(*localIds) },
        applyMergedToLocal = { merged -> onLocal(merged.favorites.map { it.id }.sorted()) },
        nowMs = { 1_700_000_100_000L },
    )

    @Test
    fun createFindDownloadAndUpdateInMyDriveFolder() {
        val unrelated = folder(marker = null)
        assertNull(transport().downloadEncryptedBlob())
        val v1 = byteArrayOf(0, 1, 2, 3, 10, 13, 127, -1)
        transport().apply {
            assertEquals(emptyList<ByteArray>(), downloadEncryptedBlobs())
            uploadEncryptedBlob(v1)
        }
        val createdFolder = api.findFolders("valid-token").single()
        assertNotEquals(unrelated.id, createdFolder.id)
        assertEquals("EnigmaCast", items[createdFolder.id]!!.name)
        assertEquals("root", items[createdFolder.id]!!.parent)
        assertEquals("1", items[createdFolder.id]!!.marker)
        val created = api.findSyncFiles("valid-token").single()
        assertEquals(listOf(createdFolder.id), created.parents)
        assertEquals("1", items[created.id]!!.marker)
        assertArrayEquals(v1, api.downloadFile("valid-token", created.id))

        val v2 = byteArrayOf(9, 8, 7, 6, 5)
        transport().apply {
            assertArrayEquals(v1, downloadEncryptedBlob())
            uploadEncryptedBlob(v2)
        }
        assertEquals(created.id, api.findSyncFiles("valid-token").single().id)
        assertArrayEquals(v2, api.downloadFile("valid-token", created.id))
    }

    @Test
    fun secondTvWithSameClientFindsAndSharesExistingData() = runTest {
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        var secondLocal = emptyList<String>()
        assertTrue(sync("b", client = newClient(), onLocal = { secondLocal = it }) is DriveSyncOutcome.Success)
        assertEquals(listOf("a", "b"), secondLocal)
        var firstLocal = emptyList<String>()
        assertTrue(sync("a", onLocal = { firstLocal = it }) is DriveSyncOutcome.Success)
        assertEquals(listOf("a", "b"), firstLocal)
        assertEquals(1, folders().size)
        assertEquals(1, files().size)
        assertEquals(listOf("a", "b"), decrypt(files().single()))
    }

    @Test
    fun trashedAndDeletedFilesAreRecreatedInSameFolder() = runTest {
        sync("a")
        val originalFolder = folders().single()
        val first = files().single()
        first.trashed = true
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        val second = files().single()
        assertNotEquals(first.id, second.id)
        assertEquals(originalFolder.id, second.parent)

        items.remove(second.id)
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        assertNotEquals(second.id, files().single().id)
        assertEquals(listOf("a"), decrypt(files().single()))
        assertEquals(1, folders().size)
    }

    @Test
    fun trashedAndDeletedFoldersAreRecreated() = runTest {
        sync("a")
        val first = folders().single()
        first.trashed = true
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        val second = folders().single()
        assertNotEquals(first.id, second.id)
        assertEquals(second.id, files().single().parent)

        val secondFile = files().single()
        items.remove(second.id)
        items.remove(secondFile.id)
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        assertNotEquals(second.id, folders().single().id)
        assertEquals(folders().single().id, files().single().parent)
        assertEquals(listOf("a"), decrypt(files().single()))
    }

    @Test
    fun deletionBetweenDownloadAndUploadRecreatesFileAndFolder() = runTest {
        sync("a")
        deleteBeforeUpdate = files().single().id
        assertTrue(sync("a", "b") is DriveSyncOutcome.Success)
        assertEquals(listOf("a", "b"), decrypt(files().single()))

        files().forEach { items.remove(it.id) }
        deleteFolderBeforeCreate = true
        assertTrue(sync("a") is DriveSyncOutcome.Success)
        assertEquals(folders().single().id, files().single().parent)
        assertEquals(listOf("a"), decrypt(files().single()))
    }

    @Test
    fun duplicateFilesMergeIntoNewestModifiedFile() = runTest {
        val f = folder()
        val newerContent = encrypt("new")
        val older = file(f, encrypt("old"))
        val newest = file(f, newerContent)
        val middle = file(f, encrypt("middle"))
        newest.modified = middle.modified + 100

        val outcome = sync("local") as DriveSyncOutcome.Success
        assertTrue(outcome.uploaded)
        assertEquals(newest.id, files().single().id)
        assertEquals(listOf("local", "middle", "new", "old"), decrypt(newest))
        assertTrue(older.trashed)
        assertTrue(middle.trashed)

        val before = writes
        sync("local", "middle", "new", "old")
        assertEquals(before, writes)
    }

    @Test
    fun duplicateFoldersConsolidateWithoutLocalChanges() = runTest {
        val olderFolder = folder()
        val newerFolder = folder()
        val older = file(olderFolder, encrypt("old"))
        val newest = file(olderFolder, encrypt("new"))
        newerFolder.modified = newest.modified + 100
        val duplicate = file(newerFolder, encrypt("other"))
        newest.modified = duplicate.modified + 100

        var local = emptyList<String>()
        val outcome = sync(onLocal = { local = it }) as DriveSyncOutcome.Success
        assertEquals(listOf("new", "old", "other"), local)
        assertTrue(outcome.uploaded)
        assertEquals(newest.id, files().single().id)
        assertEquals(listOf("new", "old", "other"), decrypt(newest))
        assertTrue(older.trashed)
        assertTrue(duplicate.trashed)
        assertFalse(newest.trashed)
    }

    @Test
    fun wrongKeyOnAnyDuplicateLeavesAllFilesUntouched() = runTest {
        val f = folder()
        val bad = file(f, encrypt("other", syncKey = "2345-6789-ABCD-EFGH"))
        val good = file(f, encrypt("good"))
        assertEquals(DriveSyncOutcome.WrongSyncKey, sync("local"))
        assertEquals(0, writes)
        assertFalse(bad.trashed)
        assertFalse(good.trashed)
    }

    @Test
    fun unauthorizedTokenThrows() {
        try {
            api.findSyncFiles("expired-token")
            throw AssertionError("Expected unauthorized exception")
        } catch (_: DriveUnauthorizedException) {
            // Expected.
        }
    }
}
