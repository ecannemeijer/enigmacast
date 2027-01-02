package com.enigmacast.data.gdrive

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class DeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String,
    @SerialName("expires_in") val expiresInSec: Int = 1800,
    @SerialName("interval") val intervalSec: Int = 5,
)

data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSec: Long,
    val tokenType: String = "Bearer",
    val scope: String? = null,
)

sealed interface TokenPollResult {
    data class Authorized(val tokens: OAuthTokens) : TokenPollResult
    data object Pending : TokenPollResult
    data object SlowDown : TokenPollResult
    data object AccessDenied : TokenPollResult
    data object Expired : TokenPollResult
    data class Error(val code: String, val description: String) : TokenPollResult
}

@Serializable
private data class TokenWireResponse(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("scope") val scope: String? = null,
    @SerialName("error") val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
)

/**
 * Plain OkHttp client for Google's OAuth 2.0 flow for TVs and Limited-Input Devices:
 * https://developers.google.com/identity/protocols/oauth2/limited-input-device
 */
class GoogleOAuthDeviceClient(
    private val endpoints: GoogleDriveEndpoints,
    private val http: OkHttpClient = defaultHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Throws(IOException::class)
    fun requestDeviceCode(): DeviceCodeResponse {
        require(endpoints.isConfigured) { "Google OAuth client is not configured" }
        val form = FormBody.Builder()
            .add("client_id", endpoints.clientId)
            .add("scope", endpoints.scope)
            .build()
        val request = Request.Builder()
            .url(endpoints.deviceCodeUrl)
            .post(form)
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("Device code request failed (${response.code}): ${extractError(body)}")
            }
            return json.decodeFromString(body)
        }
    }

    @Throws(IOException::class)
    fun pollToken(deviceCode: String): TokenPollResult {
        require(endpoints.isConfigured) { "Google OAuth client is not configured" }
        val form = FormBody.Builder()
            .add("client_id", endpoints.clientId)
            .add("client_secret", endpoints.clientSecret)
            .add("device_code", deviceCode)
            .add("grant_type", GRANT_TYPE_DEVICE_CODE)
            .build()
        val request = Request.Builder()
            .url(endpoints.tokenUrl)
            .post(form)
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body.string()
            val wire = runCatching { json.decodeFromString<TokenWireResponse>(body) }.getOrNull()
            if (response.isSuccessful && wire?.accessToken != null) {
                return TokenPollResult.Authorized(
                    OAuthTokens(
                        accessToken = wire.accessToken,
                        refreshToken = wire.refreshToken,
                        expiresInSec = wire.expiresIn ?: 3600L,
                        tokenType = wire.tokenType ?: "Bearer",
                        scope = wire.scope ?: endpoints.scope,
                    ),
                )
            }
            return when (wire?.error) {
                "authorization_pending" -> TokenPollResult.Pending
                "slow_down" -> TokenPollResult.SlowDown
                "access_denied" -> TokenPollResult.AccessDenied
                "expired_token" -> TokenPollResult.Expired
                null -> TokenPollResult.Error("http_${response.code}", body.take(120))
                else -> TokenPollResult.Error(wire.error, wire.errorDescription.orEmpty())
            }
        }
    }

    /**
     * Polls Google's token endpoint until authorized, denied, expired, or fatal error.
     * Respects [DeviceCodeResponse.intervalSec], increases the interval by +5 s on slow_down,
     * and stops cleanly once [expiresAtMs] is reached.
     */
    suspend fun pollUntilComplete(
        deviceCode: String,
        initialIntervalSec: Int,
        expiresAtMs: Long,
        nowMs: () -> Long = { System.currentTimeMillis() },
        sleepMs: suspend (Long) -> Unit = { delay(it) },
    ): TokenPollResult {
        var intervalSec = initialIntervalSec.coerceAtLeast(1)
        while (true) {
            val remainingMs = expiresAtMs - nowMs()
            if (remainingMs <= 0L) return TokenPollResult.Expired
            val waitMs = minOf(intervalSec * 1000L, remainingMs)
            sleepMs(waitMs)
            if (nowMs() >= expiresAtMs) return TokenPollResult.Expired
            when (val result = pollToken(deviceCode)) {
                TokenPollResult.Pending -> continue
                TokenPollResult.SlowDown -> {
                    intervalSec += SLOW_DOWN_INCREMENT_SEC
                    continue
                }
                else -> return result
            }
        }
    }

    @Throws(IOException::class)
    fun refreshAccessToken(refreshToken: String): OAuthTokens {
        require(endpoints.isConfigured) { "Google OAuth client is not configured" }
        val form = FormBody.Builder()
            .add("client_id", endpoints.clientId)
            .add("client_secret", endpoints.clientSecret)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build()
        val request = Request.Builder()
            .url(endpoints.tokenUrl)
            .post(form)
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body.string()
            val wire = runCatching { json.decodeFromString<TokenWireResponse>(body) }.getOrNull()
            if (!response.isSuccessful || wire?.accessToken == null) {
                val err = wire?.error ?: "http_${response.code}"
                throw OAuthRefreshException(err, wire?.errorDescription.orEmpty())
            }
            return OAuthTokens(
                accessToken = wire.accessToken,
                refreshToken = wire.refreshToken ?: refreshToken,
                expiresInSec = wire.expiresIn ?: 3600L,
                tokenType = wire.tokenType ?: "Bearer",
                scope = wire.scope,
            )
        }
    }

    /** Best-effort token revocation on sign-out. */
    fun revokeToken(token: String): Boolean {
        if (token.isBlank()) return true
        val form = FormBody.Builder().add("token", token).build()
        val request = Request.Builder().url(endpoints.revokeUrl).post(form).build()
        return runCatching {
            http.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun extractError(body: String): String {
        val wire = runCatching { json.decodeFromString<TokenWireResponse>(body) }.getOrNull()
        return wire?.error?.let { code ->
            val desc = wire.errorDescription.orEmpty()
            if (desc.isBlank()) code else "$code: $desc"
        } ?: body.take(120)
    }

    companion object {
        const val GRANT_TYPE_DEVICE_CODE = "urn:ietf:params:oauth:grant-type:device_code"
        const val SLOW_DOWN_INCREMENT_SEC = 5

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .addInterceptor(DriveSyncControl.interceptor)
            .build()
    }
}

class OAuthRefreshException(
    val errorCode: String,
    val errorDescription: String,
) : IOException("OAuth token refresh failed: $errorCode $errorDescription".trim())
