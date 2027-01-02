package com.enigmacast.data.gdrive

import com.enigmacast.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OAuth 2.0 and Drive v3 endpoint configuration.
 * Client credentials are read from local.properties via BuildConfig (never committed).
 * Endpoints are injectable so unit tests can run against a local mock HTTP server.
 */
data class GoogleDriveEndpoints(
    val clientId: String,
    val clientSecret: String,
    val deviceCodeUrl: String = DEFAULT_DEVICE_CODE_URL,
    val tokenUrl: String = DEFAULT_TOKEN_URL,
    val revokeUrl: String = DEFAULT_REVOKE_URL,
    val driveApiBaseUrl: String = DEFAULT_DRIVE_API_BASE_URL,
    val driveUploadBaseUrl: String = DEFAULT_DRIVE_UPLOAD_BASE_URL,
    val scope: String = DEFAULT_SCOPE,
    val syncFileName: String = DEFAULT_SYNC_FILE_NAME,
) {
    val isConfigured: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    companion object {
        const val DEFAULT_DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
        const val DEFAULT_TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val DEFAULT_REVOKE_URL = "https://oauth2.googleapis.com/revoke"
        const val DEFAULT_DRIVE_API_BASE_URL = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_DRIVE_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        const val DEFAULT_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        const val DEFAULT_SYNC_FILE_NAME = "enigmacast-sync-v1.enc"
    }
}

@Singleton
class GoogleDriveConfig @Inject constructor() {
    val endpoints: GoogleDriveEndpoints = GoogleDriveEndpoints(
        clientId = BuildConfig.GOOGLE_TV_CLIENT_ID.trim(),
        clientSecret = BuildConfig.GOOGLE_TV_CLIENT_SECRET.trim(),
    )

    val isConfigured: Boolean get() = endpoints.isConfigured
}
