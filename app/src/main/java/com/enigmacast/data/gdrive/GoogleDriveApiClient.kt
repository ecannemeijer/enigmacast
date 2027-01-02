package com.enigmacast.data.gdrive

import com.enigmacast.domain.gdrive.DriveBlobTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class DriveFileMeta(
    val id: String,
    val name: String = "",
    val modifiedTime: String? = null,
    val size: String? = null,
    val parents: List<String> = emptyList(),
    val trashed: Boolean = false,
)

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFileMeta> = emptyList(),
    val nextPageToken: String? = null,
)

class DriveUnauthorizedException(message: String = "Google Drive token unauthorized") : IOException(message)
class DriveNotFoundException(message: String = "Google Drive file not found") : IOException(message)

/** Minimal OkHttp client for the EnigmaCast folder and encrypted sync files in My Drive (drive.file). */
class GoogleDriveApiClient(
    private val endpoints: GoogleDriveEndpoints,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val api get() = endpoints.driveApiBaseUrl.trimEnd('/')
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    fun findFolders(accessToken: String): List<DriveFileMeta> =
        list(accessToken, FOLDER_NAME, FOLDER_MIME)

    fun findSyncFiles(accessToken: String, fileName: String = endpoints.syncFileName): List<DriveFileMeta> =
        list(accessToken, fileName, FILE_MIME)

    private fun list(accessToken: String, name: String, mime: String): List<DriveFileMeta> {
        val q = "name='${esc(name)}' and mimeType='$mime' and " +
            "appProperties has { key='$MARKER_KEY' and value='$MARKER_VALUE' } and trashed=false"
        val out = ArrayList<DriveFileMeta>()
        var page: String? = null
        val seenPages = HashSet<String>()
        var pageCount = 0
        do {
            DriveSyncControl.checkpoint()
            if (++pageCount > 100) throw IOException("Google Drive returned too many search pages")
            var url = "$api/files?spaces=drive&q=${enc(q)}&fields=${enc("nextPageToken,files(id,name,modifiedTime,size,parents,trashed)")}" +
                "&orderBy=${enc("modifiedTime desc")}&pageSize=100"
            if (!page.isNullOrBlank()) url += "&pageToken=${enc(page)}"
            val request = Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build()
            page = http.newCall(request).execute().use { response ->
                checkStatus(response.code, "list Drive files")
                val result = json.decodeFromString<DriveFileListResponse>(response.body.string())
                out += result.files.filter { !it.trashed }
                result.nextPageToken
            }
            page?.takeIf { it.isNotBlank() }?.let {
                if (!seenPages.add(it)) throw IOException("Google Drive returned a repeated search page")
            }
        } while (!page.isNullOrBlank())
        return out.distinctBy { it.id }.sortedWith(
            compareByDescending<DriveFileMeta> { f ->
                runCatching { Instant.parse(f.modifiedTime).toEpochMilli() }.getOrDefault(0L)
            }.thenBy { it.id },
        )
    }

    fun createFolder(accessToken: String): DriveFileMeta {
        val metadata = buildJsonObject {
            put("name", FOLDER_NAME)
            put("mimeType", FOLDER_MIME)
            put("parents", buildJsonArray { add(JsonPrimitive("root")) })
            put("appProperties", buildJsonObject { put(MARKER_KEY, MARKER_VALUE) })
        }.toString()
        val request = Request.Builder()
            .url("$api/files?fields=${enc("id,name,modifiedTime,parents")}")
            .header("Authorization", "Bearer $accessToken")
            .post(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            checkStatus(response.code, "create Drive folder")
            json.decodeFromString(response.body.string())
        }
    }

    @Throws(IOException::class)
    fun downloadFile(accessToken: String, fileId: String): ByteArray {
        val encodedId = URLEncoder.encode(fileId, "UTF-8")
        val url = "${endpoints.driveApiBaseUrl.trimEnd('/')}/files/$encodedId?alt=media"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            checkStatus(response.code, "download file")
            return response.body.bytes()
        }
    }

    @Throws(IOException::class)
    fun createFile(
        accessToken: String,
        content: ByteArray,
        folderId: String,
        fileName: String = endpoints.syncFileName,
    ): DriveFileMeta {
        val boundary = "enigmacast-${UUID.randomUUID()}"
        val metadata = buildJsonObject {
            put("name", fileName)
            put("mimeType", FILE_MIME)
            put("parents", buildJsonArray { add(JsonPrimitive(folderId)) })
            put("appProperties", buildJsonObject { put(MARKER_KEY, MARKER_VALUE) })
        }.toString()
        val crlf = "\r\n"
        val out = ByteArrayOutputStream()
        fun text(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
        text("--$boundary$crlf")
        text("Content-Type: application/json; charset=UTF-8$crlf$crlf")
        text(metadata)
        text("$crlf--$boundary$crlf")
        text("Content-Type: application/octet-stream$crlf$crlf")
        out.write(content)
        text("$crlf--$boundary--$crlf")

        val url = "${endpoints.driveUploadBaseUrl.trimEnd('/')}/files?uploadType=multipart&fields=${enc("id,name,modifiedTime,size,parents")}"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .post(out.toByteArray().toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            checkStatus(response.code, "create Drive sync file")
            return json.decodeFromString(response.body.string())
        }
    }

    fun trashFile(accessToken: String, fileId: String) {
        val request = Request.Builder()
            .url("$api/files/${enc(fileId)}")
            .header("Authorization", "Bearer $accessToken")
            .patch("{\"trashed\":true}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return
            checkStatus(response.code, "trash duplicate Drive file")
        }
    }

    @Throws(IOException::class)
    fun updateFile(
        accessToken: String,
        fileId: String,
        content: ByteArray,
    ): DriveFileMeta {
        val encodedId = URLEncoder.encode(fileId, "UTF-8")
        val fields = URLEncoder.encode("id,name,modifiedTime,size", "UTF-8")
        val url = "${endpoints.driveUploadBaseUrl.trimEnd('/')}/files/$encodedId?uploadType=media&fields=$fields"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .patch(content.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            checkStatus(response.code, "update Drive sync file")
            val body = response.body.string()
            return json.decodeFromString(body)
        }
    }

    @Throws(IOException::class)
    fun deleteFile(accessToken: String, fileId: String) {
        val encodedId = URLEncoder.encode(fileId, "UTF-8")
        val url = "${endpoints.driveApiBaseUrl.trimEnd('/')}/files/$encodedId"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return
            checkStatus(response.code, "delete Drive sync file")
        }
    }

    private fun checkStatus(code: Int, action: String) {
        when (code) {
            in 200..299 -> return
            401 -> throw DriveUnauthorizedException("$action failed: HTTP 401")
            404 -> throw DriveNotFoundException("$action failed: HTTP 404")
            else -> throw IOException("$action failed: HTTP $code")
        }
    }

    companion object {
        const val FOLDER_NAME = "EnigmaCast"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val FILE_MIME = "application/octet-stream"
        const val MARKER_KEY = "enigmacastSync"
        const val MARKER_VALUE = "1"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(DriveSyncControl.interceptor)
            .build()
    }
}

fun interface DriveTokenRunner {
    fun run(block: (String) -> Any?): Any?
}

/** One sync run. Always searches Drive again, so deleted or trashed items are found and duplicates merged. */
class GoogleDriveFolderTransport(
    private val api: GoogleDriveApiClient,
    private val tokens: DriveTokenRunner,
) : DriveBlobTransport {
    @Suppress("UNCHECKED_CAST")
    private fun <T> auth(block: (String) -> T): T = tokens.run(block) as T

    private data class State(val folders: List<DriveFileMeta>, val files: List<DriveFileMeta>) {
        // The newest active sync file wins, even if another duplicate folder was created later.
        val target: DriveFileMeta? get() = files.firstOrNull()
        val folder: DriveFileMeta?
            get() = target?.let { file -> folders.firstOrNull { it.id in file.parents } } ?: folders.firstOrNull()
    }

    private val downloaded = LinkedHashMap<String, DriveFileMeta>()

    override var needsConsolidation: Boolean = false
        private set

    private fun discover(): State {
        val folders = auth { api.findFolders(it) }
        if (folders.isEmpty()) return State(emptyList(), emptyList())
        val ids = folders.map { it.id }.toSet()
        val files = auth { api.findSyncFiles(it) }.filter { f -> f.parents.any { it in ids } }
        return State(folders, files)
    }

    override fun downloadEncryptedBlob(): ByteArray? = downloadEncryptedBlobs().firstOrNull()

    override fun downloadEncryptedBlobs(): List<ByteArray> {
        downloaded.clear()
        val state = discover()
        val targetId = state.target?.id
        val ordered = state.files
        val blobs = ArrayList<ByteArray>()
        for (file in ordered) {
            try {
                val blob = auth { api.downloadFile(it, file.id) }
                downloaded[file.id] = file
                blobs += blob
            } catch (_: DriveNotFoundException) {
                // Permanently deleted between listing and download.
            }
        }
        needsConsolidation = downloaded.isNotEmpty() &&
            (downloaded.size > 1 || targetId == null || !downloaded.containsKey(targetId))
        return blobs
    }

    override fun uploadEncryptedBlob(blob: ByteArray) {
        val state = discover()
        var folder = state.folder ?: auth { api.createFolder(it) }
        val target = state.target

        // Another TV may have created or changed a file after our download.
        // Fail this run rather than overwrite data that was not merged; the next sync retries.
        if (target != null) {
            val previous = downloaded[target.id]
            if (previous == null) {
                throw IOException("Google Drive sync data changed during synchronization; try again")
            }
        }

        var uploaded: DriveFileMeta? = null
        if (target != null) {
            try {
                uploaded = auth { api.updateFile(it, target.id, blob) }
            } catch (_: DriveNotFoundException) {
                // Deleted after the search; recreate below.
            }
        }
        if (uploaded == null) {
            try {
                uploaded = auth { api.createFile(it, blob, folder.id) }
            } catch (_: DriveNotFoundException) {
                folder = auth { api.createFolder(it) }
                uploaded = auth { api.createFile(it, blob, folder.id) }
            }
        }
        val primaryId = uploaded.id
        // Only trash duplicates whose contents were read and merged in this run.
        // Files created concurrently by another TV remain for the next sync.
        for (duplicate in downloaded.values) {
            if (duplicate.id != primaryId) auth { api.trashFile(it, duplicate.id) }
        }
        needsConsolidation = false
    }
}