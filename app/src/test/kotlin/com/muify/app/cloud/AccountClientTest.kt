package com.muify.app.cloud

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AccountClientTest {
    private val baseUrl = "https://cloud.example"

    private fun client(handler: (Request) -> Response): Pair<AccountClient, MutableList<Request>> {
        val requests = ArrayList<Request>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request
                handler(request)
            }
            .build()
        return AccountClient(http) to requests
    }

    private fun json(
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

    private fun requestBody(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private suspend fun expectApiError(block: suspend () -> Unit): AccountApiException {
        try {
            block()
        } catch (error: AccountApiException) {
            return error
        }
        throw AssertionError("Expected AccountApiException")
    }

    // ---------------------------------------------------------------------------------------------
    // URL rules
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `normalizeBaseUrl requires https and allows loopback http for dev`() {
        assertEquals("https://cloud.example", AccountUrls.normalizeBaseUrl("https://cloud.example/"))
        assertEquals("https://host.example/prefix", AccountUrls.normalizeBaseUrl("https://host.example/prefix///"))
        assertEquals("http://localhost:8787", AccountUrls.normalizeBaseUrl("http://localhost:8787/"))
        assertEquals("http://127.0.0.1:8787", AccountUrls.normalizeBaseUrl("http://127.0.0.1:8787"))
        assertEquals("http://[::1]:8787", AccountUrls.normalizeBaseUrl("http://[::1]:8787"))
        assertEquals("http://10.0.2.2:8787", AccountUrls.normalizeBaseUrl("http://10.0.2.2:8787"))
        assertNull(AccountUrls.normalizeBaseUrl("http://cloud.example"))
        assertNull(AccountUrls.normalizeBaseUrl("http://192.168.1.5:8787"))
        assertNull(AccountUrls.normalizeBaseUrl("ftp://cloud.example"))
        assertNull(AccountUrls.normalizeBaseUrl("https://user:pass@cloud.example"))
        assertNull(AccountUrls.normalizeBaseUrl(""))
        assertNull(AccountUrls.normalizeBaseUrl("not a url"))
    }

    @Test
    fun `requireBaseUrl maps insecure and invalid urls`() {
        assertEquals("https://cloud.example", AccountUrls.requireBaseUrl("https://cloud.example/"))
        val insecure = runCatching { AccountUrls.requireBaseUrl("http://cloud.example") }.exceptionOrNull()
        assertTrue(insecure is AccountApiException)
        assertEquals("insecure_url", (insecure as AccountApiException).errorCode)
        assertTrue(insecure.message!!.contains("https", ignoreCase = true))
        val invalid = runCatching { AccountUrls.requireBaseUrl("") }.exceptionOrNull() as AccountApiException
        assertEquals("invalid_url", invalid.errorCode)
    }

    @Test
    fun `credentials are rejected for non-loopback http before any network call`() = runBlocking {
        val (api, requests) = client { error("no request expected") }
        val error = expectApiError { api.login("http://cloud.example", "a@b.co", "password1") }
        assertEquals("insecure_url", error.errorCode)
        assertNull(error.statusCode)
        assertTrue(requests.isEmpty())
    }

    // ---------------------------------------------------------------------------------------------
    // Endpoints
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `config parses auth capabilities without a bearer token`() = runBlocking {
        val (api, requests) = client { request ->
            json(
                request,
                200,
                """{"googleEnabled":true,"googleClientId":"gid","captchaRequired":false,"minPasswordLength":10,"clientCookieAuth":true}""",
            )
        }
        val config = api.config("$baseUrl/")
        assertEquals("https://cloud.example/v1/auth/config", requests.single().url.toString())
        assertEquals("GET", requests.single().method)
        assertNull(requests.single().header("Authorization"))
        assertTrue(config.googleEnabled)
        assertEquals("gid", config.googleClientId)
        assertFalse(config.captchaRequired)
        assertEquals(10, config.minPasswordLength)
        assertEquals(10, config.effectiveMinPasswordLength)
        assertTrue(config.clientCookieAuth)
    }

    @Test
    fun `captcha parses id and prompt`() = runBlocking {
        val (api, requests) = client { request ->
            json(request, 200, """{"id":"cap-1","prompt":"7 + 5 = ?"}""")
        }
        val captcha = api.captcha(baseUrl)
        assertEquals("https://cloud.example/v1/auth/captcha", requests.single().url.toString())
        assertEquals("cap-1", captcha.id)
        assertEquals("7 + 5 = ?", captcha.prompt)
    }

    @Test
    fun `login posts native credentials and parses user usage and token`() = runBlocking {
        val body = """
            {
              "token": "session-token-1",
              "csrfToken": "csrf",
              "session": {"id":"sess-1","client":"android","label":"Muify Android","current":true},
              "user": {"_id":"user-1","email":"listener@example.com","username":"listener","displayName":"Reza","plan":"member","status":"active"},
              "usage": {
                "day":"2026-12-29","resetsInMs":3600000,"plan":"member",
                "streams":{"used":7,"limit":null},
                "downloads":{"used":1,"limit":null},
                "downloadBytes":1048576,"downloadQuotaBytes":53687091200
              }
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val result = api.login(baseUrl, " listener ", "hunter22", client = "android", label = "Pixel")
        val request = requests.single()
        assertEquals("https://cloud.example/v1/auth/login", request.url.toString())
        assertEquals("POST", request.method)
        assertNull(request.header("Authorization"))
        val sent = requestBody(request)
        assertTrue(sent.contains("\"identifier\":\"listener\""))
        assertTrue(sent.contains("\"password\":\"hunter22\""))
        assertTrue(sent.contains("\"client\":\"android\""))
        assertTrue(sent.contains("\"label\":\"Pixel\""))
        assertFalse(sent.contains("captchaId"))

        assertEquals("session-token-1", result.token)
        assertEquals("user-1", result.user.userId)
        assertEquals("listener@example.com", result.user.email)
        assertEquals("listener", result.user.username)
        assertEquals("Reza", result.user.displayName)
        assertEquals("member", result.user.plan)
        assertEquals("member", result.usage.plan)
        assertEquals(7, result.usage.streamsUsed)
        assertNull(result.usage.streamsLimit)
        assertEquals(1, result.usage.downloadsUsed)
        assertNull(result.usage.downloadsLimit)
        assertEquals(1_048_576L, result.usage.downloadBytes)
        assertEquals(53_687_091_200L, result.usage.downloadQuotaBytes)
        assertEquals("sess-1", result.session?.id)
        assertEquals("csrf", result.csrfToken)
    }

    @Test
    fun `login sends captcha fields when supplied and free limits parse`() = runBlocking {
        val body = """
            {
              "token": "t",
              "user": {"id":"u1","email":"free@example.com","plan":"free"},
              "usage": {"day":"2026-12-29","plan":"free","streams":{"used":2,"limit":100},"downloads":{"used":1,"limit":2},"downloadBytes":0,"downloadQuotaBytes":null}
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val result = api.login(baseUrl, "free@example.com", "password1", captchaId = "cap-9", captchaAnswer = "12")
        val sent = requestBody(requests.single())
        assertTrue(sent.contains("\"captchaId\":\"cap-9\""))
        assertTrue(sent.contains("\"captchaAnswer\":\"12\""))
        assertEquals(2, result.usage.streamsUsed)
        assertEquals(100, result.usage.streamsLimit)
        assertEquals(1, result.usage.downloadsUsed)
        assertEquals(2, result.usage.downloadsLimit)
        assertNull(result.usage.downloadQuotaBytes)
    }

    @Test
    fun `register posts username and captcha fields`() = runBlocking {
        val body = """
            {
              "token":"reg-token",
              "user":{"id":"u2","email":null,"username":"newuser","displayName":"newuser","plan":"free"},
              "usage":{"day":"2026-12-29","plan":"free","streams":{"used":0,"limit":100},"downloads":{"used":0,"limit":2},"downloadBytes":0}
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val result = api.register(
            baseUrl = baseUrl,
            username = " newuser ",
            password = "password123",
            captchaId = "cap-2",
            captchaAnswer = "9",
        )
        val request = requests.single()
        assertEquals("https://cloud.example/v1/auth/register", request.url.toString())
        assertEquals("POST", request.method)
        val sent = requestBody(request)
        assertTrue(sent.contains("\"username\":\"newuser\""))
        assertTrue(sent.contains("\"captchaId\":\"cap-2\""))
        assertTrue(sent.contains("\"captchaAnswer\":\"9\""))
        assertFalse(sent.contains("displayName"))
        assertFalse(sent.contains("\"email\""))
        assertTrue(sent.contains("\"client\":\"android\""))
        assertEquals("reg-token", result.token)
        assertEquals("newuser", result.user.username)
    }

    @Test
    fun `me sends bearer token and parses sessions and plan`() = runBlocking {
        val body = """
            {
              "kind":"account","plan":"member","csrfToken":"csrf-1",
              "user":{"id":"u1","email":"member@example.com","displayName":"Member","plan":"member","status":"active"},
              "usage":{"day":"2026-12-29","resetsInMs":7200000,"plan":"member","streams":{"used":9,"limit":null},"downloads":{"used":3,"limit":null},"downloadBytes":"2048","downloadQuotaBytes":"50000"},
              "sessions":[{"id":"s1","client":"android","label":"Phone","current":true}]
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val me = api.me(baseUrl, "bearer-123")
        val request = requests.single()
        assertEquals("https://cloud.example/v1/auth/me", request.url.toString())
        assertEquals("GET", request.method)
        assertEquals("Bearer bearer-123", request.header("Authorization"))
        assertEquals("member", me.plan)
        assertEquals("member@example.com", me.user.email)
        assertEquals(9, me.usage.streamsUsed)
        assertEquals(2048L, me.usage.downloadBytes)
        assertEquals(50_000L, me.usage.downloadQuotaBytes)
        assertEquals(1, me.sessions.size)
        assertEquals("s1", me.sessions.single().id)
    }

    @Test
    fun `logout posts with bearer token and parses ok`() = runBlocking {
        val (api, requests) = client { request -> json(request, 200, """{"ok":true}""") }
        val result = api.logout(baseUrl, "bearer-xyz", csrfToken = "csrf")
        val request = requests.single()
        assertEquals("https://cloud.example/v1/auth/logout", request.url.toString())
        assertEquals("POST", request.method)
        assertEquals("Bearer bearer-xyz", request.header("Authorization"))
        assertEquals("csrf", request.header("X-Muify-CSRF"))
        assertTrue(result.ok)
    }

    @Test
    fun `device start and poll parse pending approved and expired payloads`() = runBlocking {
        var pollStatus = "pending"
        val (api, requests) = client { request ->
            when (request.url.encodedPath) {
                "/v1/auth/device/start" -> json(
                    request,
                    200,
                    """{"deviceCode":"dev-1","userCode":"ABCD-1234","verificationUrl":"https://cloud.example/account/device","expiresIn":600,"interval":2}""",
                )
                "/v1/auth/device/poll" -> when (pollStatus) {
                    "pending" -> json(request, 200, """{"status":"pending"}""")
                    "approved" -> json(
                        request,
                        200,
                        """{"status":"approved","token":"device-token","user":{"id":"u3","email":"device@example.com"},"usage":{"plan":"free","streams":{"used":0,"limit":100},"downloads":{"used":0,"limit":2}}}""",
                    )
                    else -> json(request, 200, """{"status":"expired"}""")
                }
                else -> error("unexpected ${request.url}")
            }
        }
        val start = api.deviceStart(baseUrl, client = "android", label = "Phone")
        assertEquals("dev-1", start.deviceCode)
        assertEquals("ABCD-1234", start.userCode)
        assertEquals("https://cloud.example/account/device", start.verificationUrl)
        assertEquals(600L, start.expiresIn)
        assertEquals(2L, start.interval)
        assertTrue(requestBody(requests[0]).contains("\"client\":\"android\""))

        val pending = api.devicePoll(baseUrl, "dev-1")
        assertEquals("pending", pending.status)
        assertTrue(requestBody(requests[1]).contains("\"deviceCode\":\"dev-1\""))

        pollStatus = "approved"
        val approved = api.devicePoll(baseUrl, "dev-1")
        assertEquals("approved", approved.status)
        assertEquals("device-token", approved.token)
        assertEquals("device@example.com", approved.user.email)
        assertEquals(100, approved.usage.streamsLimit)

        pollStatus = "expired"
        val expired = api.devicePoll(baseUrl, "dev-1")
        assertEquals("expired", expired.status)
        assertNull(expired.token)
    }

    // ---------------------------------------------------------------------------------------------
    // Error mapping
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `error mapping covers auth statuses and codes`() = runBlocking {
        suspend fun errorFor(code: Int, body: String, retryAfter: String? = null): AccountApiException {
            val (api, _) = client { request -> json(request, code, body, retryAfter) }
            return expectApiError { api.login(baseUrl, "listener", "password1") }
        }

        val taken = errorFor(409, """{"error":{"code":"email_taken","message":"taken"}}""")
        assertEquals(409, taken.statusCode)
        assertEquals("email_taken", taken.errorCode)
        assertTrue(taken.message!!.contains("already exists"))
        val usernameTaken = errorFor(409, """{"error":{"code":"username_taken","message":"taken"}}""")
        assertEquals("username_taken", usernameTaken.errorCode)
        assertTrue(usernameTaken.message!!.contains("username", ignoreCase = true))
        val invalidUsername = errorFor(400, """{"error":{"code":"invalid_username","message":"bad"}}""")
        assertTrue(invalidUsername.message!!.contains("Username", ignoreCase = true))

        val invalidEmail = errorFor(400, """{"error":{"code":"invalid_email","message":"bad"}}""")
        assertTrue(invalidEmail.message!!.contains("valid email"))
        val weak = errorFor(400, """{"error":{"code":"weak_password","message":"Password too short"}}""")
        assertEquals("Password too short", weak.message)
        val captchaInvalid = errorFor(400, """{"error":{"code":"captcha_invalid"}}""")
        assertEquals("captcha_invalid", captchaInvalid.errorCode)
        assertTrue(captchaInvalid.message!!.contains("captcha", ignoreCase = true))
        val captchaRequired = errorFor(400, """{"error":{"code":"captcha_required"}}""")
        assertEquals("captcha_required", captchaRequired.errorCode)

        val badCreds = errorFor(401, """{"error":{"code":"invalid_credentials"}}""")
        assertEquals("invalid_credentials", badCreds.errorCode)
        assertFalse(badCreds.isSessionExpired)
        assertTrue(badCreds.message!!.contains("Incorrect", ignoreCase = true))

        val unauthorized = errorFor(401, """{"error":{"code":"unauthorized"}}""")
        assertTrue(unauthorized.isSessionExpired)
        assertTrue(unauthorized.message!!.contains("expired", ignoreCase = true))

        val suspended = errorFor(403, """{"error":{"code":"account_suspended","message":"Suspended"}}""")
        assertEquals("account_suspended", suspended.errorCode)
        assertTrue(suspended.message!!.contains("suspended", ignoreCase = true))

        val limited = errorFor(429, """{"error":{"code":"rate_limited","message":"Rate limit exceeded"}}""", retryAfter = "12")
        assertEquals(429, limited.statusCode)
        assertEquals("rate_limited", limited.errorCode)
        assertEquals(12L, limited.retryAfterSeconds)
        assertTrue(limited.message!!.contains("12"))

        val busy = errorFor(503, """{"error":{"code":"google_unavailable"}}""")
        assertTrue(busy.message!!.contains("Google", ignoreCase = true))

        val serverError = errorFor(500, """{"error":{"code":"internal","message":"boom"}}""")
        assertTrue(serverError.message!!.contains("HTTP 500"))
    }

    @Test
    fun `network failures and malformed responses map to safe errors`() = runBlocking {
        val (networkApi, _) = client { throw IOException("connection reset") }
        val network = expectApiError { networkApi.config(baseUrl) }
        assertNull(network.statusCode)
        assertEquals("network", network.errorCode)
        assertTrue(network.message!!.contains("Couldn't reach", ignoreCase = true))

        val (badApi, _) = client { request -> json(request, 200, "not json") }
        val bad = expectApiError { badApi.config(baseUrl) }
        assertEquals("bad_response", bad.errorCode)
        assertNotNull(bad.message)
    }
}
