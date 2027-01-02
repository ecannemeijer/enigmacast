package com.enigmacast.data.gdrive

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
)

@Serializable
private data class DriveFileListResponse(
    val files: List<DriveFileMeta> = emptyList(),
)

class DriveUnauthorizedException(message: String = "Google Drive token unauthorized") : IOException(message)
class DriveNotFoundException(message: String = "Google Drive file not found") : IOException(message)

/**
 * Minimal OkHttp client for Google Drive v3 appDataFolder operations:
 * list, download (alt=media), multipart create, PATCH update, and delete.
 */
class GoogleDriveApiClient(
    private val endpoints: GoogleDriveEndpoints,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Throws(IOException::class)
    fun findSyncFile(accessToken: String, fileName: String = endpoints.syncFileName): DriveFileMeta? {
        val safeName = fileName.replace("'", "\\'")
        val q = URLEncoder.encode("name='$safeName' and trashed=false", "UTF-8")
        val fields = URLEncoder.encode("files(id,name,modifiedTime,size)", "UTF-8")
        val orderBy = URLEncoder.encode("modifiedTime desc", "UTF-8")
        val url = "${endpoints.driveApiBaseUrl.trimEnd('/')}/files?spaces=appDataFolder&q=$q&fields=$fields&orderBy=$orderBy&pageSize=5"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            checkStatus(response.code, "list appDataFolder")
            val body = response.body.string()
            val list = json.decodeFromString<DriveFileListResponse>(body)
            return list.files.firstOrNull()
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
        fileName: String = endpoints.syncFileName,
    ): DriveFileMeta {
        val boundary = "enigmacast-${UUID.randomUUID()}"
        val metadata = """{"name":"${fileName.replace("\"", "\\\"")}","parents":["appDataFolder"]}"""
        val out = ByteArrayOutputStream()
        out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(metadata.toByteArray(Charsets.UTF_8))
        out.write("\r\n--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(content)
        out.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

        val fields = URLEncoder.encode("id,name,modifiedTime,size", "UTF-8")
        val url = "${endpoints.driveUploadBaseUrl.trimEnd('/')}/files?uploadType=multipart&fields=$fields"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .post(out.toByteArray().toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            checkStatus(response.code, "create appDataFolder file")
            val body = response.body.string()
            return json.decodeFromString(body)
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
            checkStatus(response.code, "update appDataFolder file")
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
            checkStatus(response.code, "delete appDataFolder file")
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
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
