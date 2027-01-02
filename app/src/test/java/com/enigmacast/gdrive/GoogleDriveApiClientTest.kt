package com.enigmacast.gdrive

import com.enigmacast.data.gdrive.DriveUnauthorizedException
import com.enigmacast.data.gdrive.GoogleDriveApiClient
import com.enigmacast.data.gdrive.GoogleDriveEndpoints
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleDriveApiClientTest {

    private lateinit var server: HttpServer
    private lateinit var api: GoogleDriveApiClient
    private var storedBytes: ByteArray = ByteArray(0)
    private var lastCreateRaw: String = ""

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        api = GoogleDriveApiClient(
            GoogleDriveEndpoints(
                clientId = "id",
                clientSecret = "sec",
                driveApiBaseUrl = "$base/drive/v3",
                driveUploadBaseUrl = "$base/upload/drive/v3",
            ),
        )

        server.createContext("/drive/v3/files") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer valid-token") {
                ex.sendResponseHeaders(401, -1)
                ex.close()
                return@createContext
            }
            val path = ex.requestURI.path
            val query = ex.requestURI.query.orEmpty()
            if (path == "/drive/v3/files" && query.contains("spaces=appDataFolder")) {
                val resp = if (storedBytes.isEmpty()) {
                    """{"files":[]}"""
                } else {
                    """{"files":[{"id":"file-42","name":"enigmacast-sync-v1.enc"}]}"""
                }
                val b = resp.toByteArray()
                ex.sendResponseHeaders(200, b.size.toLong())
                ex.responseBody.use { it.write(b) }
            } else if (path == "/drive/v3/files/file-42" && query.contains("alt=media")) {
                ex.sendResponseHeaders(200, storedBytes.size.toLong())
                ex.responseBody.use { it.write(storedBytes) }
            } else {
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
        }

        server.createContext("/upload/drive/v3/files") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer valid-token") {
                ex.sendResponseHeaders(401, -1)
                ex.close()
                return@createContext
            }
            val bodyBytes = ex.requestBody.readBytes()
            if (ex.requestMethod == "POST") {
                lastCreateRaw = String(bodyBytes, Charsets.UTF_8)
                // Extract binary part after second blank line
                val marker = "Content-Type: application/octet-stream\r\n\r\n".toByteArray()
                val start = indexOf(bodyBytes, marker) + marker.size
                val endMarker = "\r\n--".toByteArray()
                val end = indexOf(bodyBytes, endMarker, start)
                storedBytes = bodyBytes.copyOfRange(start, end)
            } else if (ex.requestMethod == "PATCH") {
                storedBytes = bodyBytes
            }
            val resp = """{"id":"file-42","name":"enigmacast-sync-v1.enc"}""".toByteArray()
            ex.sendResponseHeaders(200, resp.size.toLong())
            ex.responseBody.use { it.write(resp) }
        }
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun createFindDownloadAndUpdateInAppDataFolder() {
        val v1 = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val created = api.createFile("valid-token", v1)
        assertEquals("file-42", created.id)
        assertTrue(lastCreateRaw.contains(""""parents":["appDataFolder"]"""))

        val found = api.findSyncFile("valid-token")
        assertNotNull(found)
        assertEquals("file-42", found?.id)

        val downloaded1 = api.downloadFile("valid-token", "file-42")
        assertArrayEquals(v1, downloaded1)

        val v2 = byteArrayOf(9, 8, 7, 6, 5)
        api.updateFile("valid-token", "file-42", v2)
        val downloaded2 = api.downloadFile("valid-token", "file-42")
        assertArrayEquals(v2, downloaded2)
    }

    @Test(expected = DriveUnauthorizedException::class)
    fun unauthorizedTokenThrows() {
        api.findSyncFile("expired-token")
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray, from: Int = 0): Int {
        outer@ for (i in from..(data.size - pattern.size)) {
            for (j in pattern.indices) {
                if (data[i + j] != pattern[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
