package com.muify.app.cloud

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class AccountManagerTest {
    private val baseUrl = "https://cloud.example"

    private class Harness(
        baseUrl: String = "https://cloud.example",
        initialStore: Map<String, String> = emptyMap(),
        pollIntervalMs: Long = 50L,
        private val handler: (Request, String) -> Response,
    ) : AutoCloseable {
        val requests = CopyOnWriteArrayList<Request>()
        val store = FakeSecureTokenStore(initialStore)
        val tokens = CloudTokenProvider(store)
        val browserUrls = CopyOnWriteArrayList<String>()
        var savedBaseUrl: String? = null
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val client = AccountClient(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    handler(request, requestBody(request))
                }
                .build(),
        )
        val manager = AccountManager(
            client = client,
            tokens = tokens,
            scope = scope,
            baseUrlProvider = { savedBaseUrl ?: baseUrl },
            saveBaseUrl = { savedBaseUrl = it },
            browser = BrowserLauncher { url ->
                browserUrls += url
                true
            },
            io = Dispatchers.IO,
            devicePollIntervalMs = pollIntervalMs,
        )

        override fun close() {
            scope.cancel()
        }

        fun bodiesFor(path: String): List<String> = requests
            .filter { it.url.encodedPath == path }
            .map { requestBody(it) }

        companion object {
            fun requestBody(request: Request): String {
                val buffer = Buffer()
                request.body?.writeTo(buffer)
                return buffer.readUtf8()
            }
        }
    }

    private fun response(
        request: Request,
        code: Int,
        body: String,
        retryAfter: String? = null,
    ): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun ok(request: Request, body: String): Response = response(request, 200, body)

    private fun error(request: Request, code: Int, errorCode: String, message: String = ""): Response =
        response(request, code, """{"error":{"code":"$errorCode","message":"$message"}}""")

    private suspend fun awaitState(
        manager: AccountManager,
        timeoutMs: Long = 5_000L,
        predicate: (AccountState) -> Boolean,
    ): AccountState = withTimeout(timeoutMs) {
        manager.state.first { predicate(it) }
    }

    private fun loginSuccessBody(
        token: String = "session-token",
        email: String = "listener@example.com",
        plan: String = "member",
    ): String = """
        {
          "token":"$token",
          "user":{"id":"u1","email":"$email","username":"listener","displayName":"Listener","plan":"$plan","status":"active"},
          "usage":{
            "day":"2026-12-29","resetsInMs":3600000,"plan":"$plan",
            "streams":{"used":4,"limit":${if (plan == "member") "null" else "100"}},
            "downloads":{"used":1,"limit":${if (plan == "member") "null" else "2"}},
            "downloadBytes":1048576,
            "downloadQuotaBytes":${if (plan == "member") "53687091200" else "null"}
          }
        }
    """.trimIndent()

    private val freeAuthBody = """
        {
          "token":"registered-token",
          "user":{"id":"u2","email":null,"username":"newuser","displayName":"newuser","plan":"free"},
          "usage":{"plan":"free","streams":{"used":0,"limit":100},"downloads":{"used":0,"limit":2},"downloadBytes":0}
        }
    """.trimIndent()

    // ---------------------------------------------------------------------------------------------
    // Login / register / captcha
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `login stores session token and restores plan usage then logout clears it`() = runBlocking {
        val harness = Harness { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/login" -> ok(request, loginSuccessBody())
                "/v1/auth/logout" -> ok(request, """{"ok":true}""")
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            var sessionEvent: Boolean? = null
            manager.onSessionChanged = { sessionEvent = it }
            manager.login("listener", "password123")
            val signedIn = awaitState(manager) { it is AccountState.SignedIn } as AccountState.SignedIn
            assertEquals("listener@example.com", signedIn.email)
            assertEquals("listener", signedIn.username)
            assertEquals(AccountPlan.MEMBER, signedIn.plan)
            assertEquals(4, signedIn.usage.streamsUsed)
            assertEquals(1_048_576L, signedIn.usage.downloadBytes)
            assertEquals(53_687_091_200L, signedIn.usage.downloadQuotaBytes)
            assertEquals(true, sessionEvent)

            assertEquals("session-token", harness.tokens.sessionToken())
            assertEquals("session-token", harness.tokens.currentToken())
            assertEquals("session-token", harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            val loginBody = harness.bodiesFor("/v1/auth/login").single()
            assertTrue(loginBody.contains("\"identifier\":\"listener\""))
            assertTrue(loginBody.contains("\"client\":\"android\""))

            manager.logout()
            assertEquals(AccountState.SignedOut, manager.state.value)
            assertEquals(false, sessionEvent)
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertEquals("", harness.tokens.currentToken())
            withTimeout(5_000L) {
                while (harness.requests.none { it.url.encodedPath == "/v1/auth/logout" }) delay(10)
            }
            val logout = harness.requests.first { it.url.encodedPath == "/v1/auth/logout" }
            assertEquals("Bearer session-token", logout.header("Authorization"))
            assertEquals("POST", logout.method)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `login captcha-required fetches a captcha and retries with it`() = runBlocking {
        var loginCalls = 0
        val harness = Harness { request, body ->
            when (request.url.encodedPath) {
                "/v1/auth/login" -> {
                    loginCalls++
                    if (loginCalls == 1) {
                        error(request, 400, "captcha_required", "Captcha required")
                    } else {
                        ok(request, loginSuccessBody())
                    }
                }
                "/v1/auth/captcha" -> ok(request, """{"id":"cap-1","prompt":"7 + 5 = ?"}""")
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.login("listener@example.com", "password123")
            val captcha = awaitState(manager) { it is AccountState.CaptchaRequired } as AccountState.CaptchaRequired
            assertEquals("7 + 5 = ?", captcha.prompt)
            assertEquals("cap-1", captcha.id)
            assertEquals("cap-1", manager.captcha.value?.id)

            manager.login("listener@example.com", "password123", captcha.id, "12")
            val signedIn = awaitState(manager) { it is AccountState.SignedIn } as AccountState.SignedIn
            assertEquals(AccountPlan.MEMBER, signedIn.plan)
            val secondBody = harness.bodiesFor("/v1/auth/login")[1]
            assertTrue(secondBody.contains("\"captchaId\":\"cap-1\""))
            assertTrue(secondBody.contains("\"captchaAnswer\":\"12\""))
            assertNull(manager.captcha.value)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `captcha-invalid refreshes the challenge and shows an inline notice`() = runBlocking {
        var captchaCalls = 0
        val harness = Harness { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/login" -> error(request, 400, "captcha_invalid", "Wrong captcha")
                "/v1/auth/captcha" -> {
                    captchaCalls++
                    ok(
                        request,
                        if (captchaCalls == 1) {
                            """{"id":"cap-1","prompt":"1 + 1 = ?"}"""
                        } else {
                            """{"id":"cap-2","prompt":"2 + 2 = ?"}"""
                        },
                    )
                }
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.login("listener@example.com", "password123", "cap-old", "99")
            val captcha = awaitState(manager) { it is AccountState.CaptchaRequired } as AccountState.CaptchaRequired
            assertEquals("cap-1", captcha.id)
            assertEquals("1 + 1 = ?", captcha.prompt)
            assertEquals(1, captchaCalls)
            assertTrue(manager.notice.value.orEmpty().contains("incorrect", ignoreCase = true))
            assertEquals("", harness.tokens.currentToken())
        } finally {
            harness.close()
        }
    }

    @Test
    fun `register sends captcha and stores the session token`() = runBlocking {
        val harness = Harness { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/register" -> ok(request, freeAuthBody)
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.register(" newuser ", "password123", "cap-7", "9")
            val signedIn = awaitState(manager) { it is AccountState.SignedIn } as AccountState.SignedIn
            assertEquals("", signedIn.email)
            assertEquals("newuser", signedIn.username)
            assertEquals(AccountPlan.FREE, signedIn.plan)
            assertEquals(100, signedIn.usage.streamsLimit)
            assertEquals(2, signedIn.usage.downloadsLimit)
            assertEquals("registered-token", harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            val body = harness.bodiesFor("/v1/auth/register").single()
            assertTrue(body.contains("\"username\":\"newuser\""))
            assertTrue(body.contains("\"captchaId\":\"cap-7\""))
            assertTrue(body.contains("\"captchaAnswer\":\"9\""))
            assertFalse(body.contains("displayName"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun `register validation and username-taken errors stay signed out`() = runBlocking {
        val harness = Harness { request, _ ->
            if (request.url.encodedPath == "/v1/auth/register") {
                error(request, 409, "username_taken", "Username already taken")
            } else {
                error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.register("newuser", "short", "cap-1", "9")
            val validation = manager.state.value as AccountState.Error
            assertTrue(validation.message.contains("at least 8"))
            assertTrue(harness.requests.isEmpty())

            manager.register("newuser", "password123", "cap-1", "9")
            val taken = awaitState(manager) { it is AccountState.Error } as AccountState.Error
            assertTrue(taken.message.contains("taken", ignoreCase = true))
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertEquals("", harness.tokens.currentToken())
        } finally {
            harness.close()
        }
    }

    @Test
    fun `refresh captcha and clear captcha transition cleanly`() = runBlocking {
        val harness = Harness { request, _ ->
            if (request.url.encodedPath == "/v1/auth/captcha") {
                ok(request, """{"id":"cap-3","prompt":"3 + 4 = ?"}""")
            } else {
                error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            assertEquals(AccountState.SignedOut, manager.state.value)
            manager.refreshCaptcha()
            val captcha = awaitState(manager) { it is AccountState.CaptchaRequired } as AccountState.CaptchaRequired
            assertEquals("cap-3", captcha.id)
            assertEquals("3 + 4 = ?", captcha.prompt)
            manager.clearCaptcha()
            assertEquals(AccountState.SignedOut, manager.state.value)
            assertNull(manager.captcha.value)
        } finally {
            harness.close()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Device-link flow
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `device flow opens browser polls every interval and stores approved token`() = runBlocking {
        var pollCalls = 0
        val harness = Harness(pollIntervalMs = 60L) { request, body ->
            when (request.url.encodedPath) {
                "/v1/auth/device/start" -> ok(
                    request,
                    """{"deviceCode":"dev-1","userCode":"ABCD-1234","verificationUrl":"https://cloud.example/account/device","expiresIn":600,"interval":2}""",
                )
                "/v1/auth/device/poll" -> {
                    pollCalls++
                    if (pollCalls == 1) {
                        ok(request, """{"status":"pending"}""")
                    } else {
                        ok(
                            request,
                            """{"status":"approved","token":"device-token","user":{"id":"u3","email":"device@example.com","plan":"member"},"usage":{"plan":"member","streams":{"used":0,"limit":null},"downloads":{"used":0,"limit":null},"downloadBytes":0,"downloadQuotaBytes":53687091200}}""",
                        )
                    }
                }
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.startDeviceFlow()
            val waiting = withTimeout(5_000L) {
                manager.deviceLink.first { it is DeviceLinkState.Waiting } as DeviceLinkState.Waiting
            }
            assertEquals("ABCD-1234", waiting.userCode)
            assertEquals("https://cloud.example/account/device", waiting.verificationUrl)
            assertEquals(listOf("https://cloud.example/account/device"), harness.browserUrls.toList())
            assertTrue(harness.bodiesFor("/v1/auth/device/start").single().contains("\"client\":\"android\""))

            val signedIn = awaitState(manager) { it is AccountState.SignedIn } as AccountState.SignedIn
            assertEquals("device@example.com", signedIn.email)
            assertEquals(AccountPlan.MEMBER, signedIn.plan)
            assertTrue(pollCalls >= 2)
            assertEquals(DeviceLinkState.Idle, manager.deviceLink.value)
            assertEquals("device-token", harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertEquals("device-token", harness.tokens.currentToken())
            assertTrue(harness.bodiesFor("/v1/auth/device/poll").all { it.contains("\"deviceCode\":\"dev-1\"") })
        } finally {
            harness.close()
        }
    }

    @Test
    fun `device flow expires cleanly without storing a token`() = runBlocking {
        val harness = Harness(pollIntervalMs = 30L) { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/device/start" -> ok(
                    request,
                    """{"deviceCode":"dev-2","userCode":"WXYZ-9876","verificationUrl":"https://cloud.example/account/device","expiresIn":600,"interval":1}""",
                )
                "/v1/auth/device/poll" -> ok(request, """{"status":"expired"}""")
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.startDeviceFlow()
            withTimeout(5_000L) { manager.deviceLink.first { it is DeviceLinkState.Waiting } }
            val failed = awaitState(manager) { it is AccountState.Error } as AccountState.Error
            assertTrue(failed.message.contains("expired", ignoreCase = true))
            assertEquals(DeviceLinkState.Idle, manager.deviceLink.value)
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertEquals("", harness.tokens.currentToken())
        } finally {
            harness.close()
        }
    }

    @Test
    fun `device flow can be cancelled`() = runBlocking {
        val harness = Harness(pollIntervalMs = 5_000L) { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/device/start" -> ok(
                    request,
                    """{"deviceCode":"dev-3","userCode":"CODE-0001","verificationUrl":"https://cloud.example/account/device","expiresIn":600,"interval":2}""",
                )
                "/v1/auth/device/poll" -> ok(request, """{"status":"pending"}""")
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.startDeviceFlow()
            withTimeout(5_000L) { manager.deviceLink.first { it is DeviceLinkState.Waiting } }
            manager.cancelDeviceFlow()
            assertEquals(DeviceLinkState.Idle, manager.deviceLink.value)
            assertEquals(AccountState.SignedOut, manager.state.value)
            delay(100)
            assertFalse(manager.state.value is AccountState.SignedIn)
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
        } finally {
            harness.close()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Session restore / refresh
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `restore session calls me and exposes session expired on 401`() = runBlocking {
        val harness = Harness(
            initialStore = mapOf(SecureTokenKeys.ACCOUNT_SESSION to "saved-token"),
        ) { request, _ ->
            if (request.url.encodedPath == "/v1/auth/me") {
                error(request, 401, "unauthorized", "Unauthorized")
            } else {
                error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            // Initial state is signed out until restore starts.
            assertEquals(AccountState.SignedOut, manager.state.value)
            var sessionEvent: Boolean? = null
            manager.onSessionChanged = { sessionEvent = it }
            manager.restoreSession()
            awaitState(manager) { it is AccountState.SessionExpired }
            assertEquals("", harness.tokens.sessionToken())
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertEquals(false, sessionEvent)
            val meRequest = harness.requests.single { it.url.encodedPath == "/v1/auth/me" }
            assertEquals("Bearer saved-token", meRequest.header("Authorization"))
            assertTrue(manager.notice.value.orEmpty().contains("expired", ignoreCase = true))
        } finally {
            harness.close()
        }
    }

    @Test
    fun `restore session loads plan and usage and refreshMe updates them`() = runBlocking {
        var meCalls = 0
        val harness = Harness(
            initialStore = mapOf(SecureTokenKeys.ACCOUNT_SESSION to "saved-token"),
        ) { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/me" -> {
                    meCalls++
                    if (meCalls == 1) {
                        ok(
                            request,
                            """{"kind":"account","plan":"free","user":{"id":"u1","email":"free@example.com","plan":"free"},"usage":{"plan":"free","streams":{"used":5,"limit":100},"downloads":{"used":2,"limit":2},"downloadBytes":1024}}""",
                        )
                    } else {
                        ok(
                            request,
                            """{"kind":"account","plan":"member","user":{"id":"u1","email":"free@example.com","displayName":"Upgraded","plan":"member"},"usage":{"plan":"member","streams":{"used":6,"limit":null},"downloads":{"used":1,"limit":null},"downloadBytes":2048,"downloadQuotaBytes":50000}}""",
                        )
                    }
                }
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            manager.restoreSession()
            val first = awaitState(manager) { it is AccountState.SignedIn } as AccountState.SignedIn
            assertEquals(AccountPlan.FREE, first.plan)
            assertEquals(5, first.usage.streamsUsed)
            assertEquals(100, first.usage.streamsLimit)
            assertEquals("saved-token", harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))

            manager.refreshMe()
            val second = awaitState(manager) {
                it is AccountState.SignedIn && it.plan == AccountPlan.MEMBER
            } as AccountState.SignedIn
            assertEquals("Upgraded", second.user.displayName)
            assertEquals(6, second.usage.streamsUsed)
            assertEquals(50_000L, second.usage.downloadQuotaBytes)
            assertEquals(2, meCalls)
            assertTrue(harness.requests.all { it.header("Authorization") == "Bearer saved-token" })
        } finally {
            harness.close()
        }
    }

    @Test
    fun `refreshMe without a token stays signed out and makes no request`() = runBlocking {
        val harness = Harness { request, _ -> error(request, 500, "unexpected") }
        try {
            val manager = harness.manager
            manager.refreshMe()
            assertEquals(AccountState.SignedOut, manager.state.value)
            assertTrue(harness.requests.isEmpty())
        } finally {
            harness.close()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Server URL configuration
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `setBaseUrl validates https and signs out when the server changes`() = runBlocking {
        val harness = Harness(
            initialStore = mapOf(SecureTokenKeys.ACCOUNT_SESSION to "saved-token"),
        ) { request, _ ->
            when (request.url.encodedPath) {
                "/v1/auth/config" -> ok(
                    request,
                    """{"googleEnabled":true,"minPasswordLength":9}""",
                )
                "/v1/auth/me" -> ok(
                    request,
                    """{"plan":"free","user":{"id":"u1","email":"free@example.com"},"usage":{"plan":"free"}}""",
                )
                else -> error(request, 404, "not_found")
            }
        }
        try {
            val manager = harness.manager
            assertFalse(manager.setBaseUrl("http://cloud.example"))
            assertTrue(manager.notice.value.orEmpty().contains("https", ignoreCase = true))
            assertNull(harness.savedBaseUrl)

            manager.restoreSession()
            awaitState(manager) { it is AccountState.SignedIn }
            val changed = manager.setBaseUrl("https://new.example/")
            assertTrue(changed)
            assertEquals("https://new.example", harness.savedBaseUrl)
            assertEquals(AccountState.SignedOut, manager.state.value)
            assertNull(harness.store.read(SecureTokenKeys.ACCOUNT_SESSION))
            assertTrue(manager.setBaseUrl("http://127.0.0.1:8787"))
            assertEquals("http://127.0.0.1:8787", harness.savedBaseUrl)
        } finally {
            harness.close()
        }
    }
}
