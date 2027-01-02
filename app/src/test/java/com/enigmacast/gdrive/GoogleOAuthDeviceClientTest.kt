package com.enigmacast.gdrive

import com.enigmacast.data.gdrive.GoogleDriveEndpoints
import com.enigmacast.data.gdrive.GoogleOAuthDeviceClient
import com.enigmacast.data.gdrive.TokenPollResult
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GoogleOAuthDeviceClientTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private lateinit var client: GoogleOAuthDeviceClient

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        client = GoogleOAuthDeviceClient(
            GoogleDriveEndpoints(
                clientId = "test-client-id.apps.googleusercontent.com",
                clientSecret = "test-client-secret",
                deviceCodeUrl = "$baseUrl/device/code",
                tokenUrl = "$baseUrl/token",
                revokeUrl = "$baseUrl/revoke",
            ),
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun deviceFlowRespectsIntervalSlowDownAndAuthorizes() = runTest {
        var receivedScope = ""
        server.createContext("/device/code") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            receivedScope = body
            val resp = """{"device_code":"dev-123","user_code":"ABCD-EFGH","verification_url":"https://www.google.com/device","expires_in":1800,"interval":5}"""
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val pollCount = AtomicInteger(0)
        server.createContext("/token") { ex ->
            val reqBody = ex.requestBody.bufferedReader().readText()
            assertTrue(reqBody.contains("client_secret=test-client-secret"))
            val (code, resp) = when (pollCount.incrementAndGet()) {
                1 -> 428 to """{"error":"authorization_pending"}"""
                2 -> 400 to """{"error":"slow_down"}"""
                else -> 200 to """{"access_token":"acc-xyz","refresh_token":"ref-999","expires_in":3600,"token_type":"Bearer"}"""
            }
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val device = client.requestDeviceCode()
        assertEquals("dev-123", device.deviceCode)
        assertEquals("ABCD-EFGH", device.userCode)
        assertEquals("https://www.google.com/device", device.verificationUrl)
        assertTrue(java.net.URLDecoder.decode(receivedScope, "UTF-8").split("&").contains("scope=https://www.googleapis.com/auth/drive.file"))
        assertEquals(false, receivedScope.contains("drive.appdata"))

        val sleptMs = ArrayList<Long>()
        var fakeNow = 10_000L
        val result = client.pollUntilComplete(
            deviceCode = device.deviceCode,
            initialIntervalSec = device.intervalSec,
            expiresAtMs = fakeNow + 600_000L,
            nowMs = { fakeNow },
            sleepMs = { ms -> sleptMs += ms; fakeNow += ms },
        )

        assertTrue(result is TokenPollResult.Authorized)
        val tokens = (result as TokenPollResult.Authorized).tokens
        assertEquals("acc-xyz", tokens.accessToken)
        assertEquals("ref-999", tokens.refreshToken)
        // Interval: 5s -> pending (5s) -> slow_down (+5s => 10s) -> authorized!
        assertEquals(listOf(5_000L, 5_000L, 10_000L), sleptMs)
    }

    @Test
    fun deviceFlowHandlesAccessDeniedAndRefresh() = runTest {
        server.createContext("/token") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val (code, resp) = if (body.contains("grant_type=refresh_token")) {
                200 to """{"access_token":"acc-new","expires_in":3600,"token_type":"Bearer"}"""
            } else {
                403 to """{"error":"access_denied"}"""
            }
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        var now = 0L
        val denied = client.pollUntilComplete(
            deviceCode = "dev-deny",
            initialIntervalSec = 1,
            expiresAtMs = 60_000L,
            nowMs = { now },
            sleepMs = { now += it },
        )
        assertEquals(TokenPollResult.AccessDenied, denied)

        val refreshed = client.refreshAccessToken("ref-keep")
        assertEquals("acc-new", refreshed.accessToken)
        assertEquals("ref-keep", refreshed.refreshToken)
    }
    @Test
    fun grantedScopeIsRecordedAndOldOrMissingScopeRequiresRelink() {
        var scope = "https://www.googleapis.com/auth/drive.appdata"
        server.createContext("/token") { ex ->
            val resp = "{\"access_token\":\"acc\",\"refresh_token\":\"ref\",\"expires_in\":3600,\"scope\":\"$scope\"}"
            val bytes = resp.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val old = (client.pollToken("dev") as TokenPollResult.Authorized).tokens
        assertEquals(scope, old.scope)
        assertEquals(false, com.enigmacast.data.gdrive.GoogleDriveAuthStore.hasRequiredScope(old.scope))
        assertEquals(false, com.enigmacast.data.gdrive.GoogleDriveAuthStore.hasRequiredScope(null))
        assertEquals(false, com.enigmacast.data.gdrive.GoogleDriveAuthStore.hasRequiredScope(""))

        scope = "openid https://www.googleapis.com/auth/drive.file"
        val current = (client.pollToken("dev") as TokenPollResult.Authorized).tokens
        assertEquals(scope, current.scope)
        assertTrue(com.enigmacast.data.gdrive.GoogleDriveAuthStore.hasRequiredScope(current.scope))

        scope = "https://www.googleapis.com/auth/drive.appdata"
        val refreshed = client.refreshAccessToken("ref")
        assertEquals(false, com.enigmacast.data.gdrive.GoogleDriveAuthStore.hasRequiredScope(refreshed.scope))
    }
}
