package com.muify.app.telegram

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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TelegramBotClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val token = "123456789:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    private fun client(handler: (Request) -> Response): TelegramBotClient {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()
        return TelegramBotClient(http)
    }

    private fun json(request: Request, code: Int, body: String, retryAfter: Int? = null): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
        if (retryAfter != null) builder.addHeader("Retry-After", retryAfter.toString())
        return builder.build()
    }

    private fun requestBody(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private suspend fun expectTelegramError(block: suspend () -> Unit): TelegramApiException {
        try {
            block()
        } catch (error: TelegramApiException) {
            return error
        }
        throw AssertionError("Expected TelegramApiException")
    }

    @Test
    fun `getMe uses the official bot endpoint and parses the bot identity`() = runBlocking {
        var captured: Request? = null
        val bot = client { request ->
            captured = request
            json(request, 200, """{"ok":true,"result":{"id":777,"is_bot":true,"first_name":"Muify","username":"muify_bot"}}""")
        }.getMe(token)
        assertEquals(777L, bot.id)
        assertEquals("muify_bot", bot.username)
        assertEquals("Muify", bot.firstName)
        assertTrue(bot.isBot)
        val request = captured!!
        assertEquals("POST", request.method)
        assertEquals("https://api.telegram.org/bot$token/getMe", request.url.toString())
        assertEquals("{}", requestBody(request))
    }

    @Test
    fun `getUpdates sends offset limits and allowed updates then parses messages`() = runBlocking {
        var capturedUrl = ""
        var payload = ""
        val updates = client { request ->
            capturedUrl = request.url.toString()
            payload = requestBody(request)
            json(
                request,
                200,
                """
                {"ok":true,"result":[{"update_id":21,"message":{
                  "message_id":5,"date":1700000000,
                  "chat":{"id":-1001,"type":"channel","title":"Uploads"},
                  "audio":{"file_id":"F1","file_unique_id":"U1","file_size":2048,"file_name":"a.mp3","mime_type":"audio/mpeg"}
                }}]}
                """.trimIndent(),
            )
        }.getUpdates(token, offset = 21L, limit = 100)
        assertEquals("https://api.telegram.org/bot$token/getUpdates", capturedUrl)
        assertTrue(payload.contains("\"offset\":21"))
        assertTrue(payload.contains("\"limit\":100"))
        assertTrue(payload.contains("\"allowed_updates\":[\"message\",\"channel_post\",\"my_chat_member\"]"))
        assertEquals(1, updates.size)
        assertEquals(21L, updates.single().updateId)
        assertEquals("F1", updates.single().message!!.audio!!.fileId)
        assertEquals("Uploads", updates.single().message!!.chat.title)
    }

    @Test
    fun `first getUpdates omits offset`() = runBlocking {
        var payload = ""
        val updates = client { request ->
            payload = requestBody(request)
            json(request, 200, """{"ok":true,"result":[]}""")
        }.getUpdates(token)
        assertTrue(updates.isEmpty())
        assertFalse(payload.contains("\"offset\""))
        assertTrue(payload.contains("\"allowed_updates\""))
    }

    @Test
    fun `getFile returns the remote path and size`() = runBlocking {
        val remote = client { request ->
            json(request, 200, """{"ok":true,"result":{"file_id":"F1","file_unique_id":"U1","file_size":4096,"file_path":"music/file_1.mp3"}}""")
        }.getFile(token, "F1")
        assertEquals("F1", remote.fileId)
        assertEquals("U1", remote.fileUniqueId)
        assertEquals(4096L, remote.fileSize)
        assertEquals("music/file_1.mp3", remote.filePath)
    }

    @Test
    fun `maps unauthorized webhook rate limit and bad file errors`() = runBlocking {
        val unauthorized = expectTelegramError {
            client { request -> json(request, 401, """{"ok":false,"error_code":401,"description":"Unauthorized"}""") }
                .getMe(token)
        }
        assertEquals(TelegramErrorReason.INVALID_TOKEN, unauthorized.reason)
        assertTrue(unauthorized.message!!.contains("token"))
        assertFalse(unauthorized.message!!.contains(token))

        val webhook = expectTelegramError {
            client { request ->
                json(request, 409, """{"ok":false,"error_code":409,"description":"Conflict: can't use getUpdates method while webhook is active"}""")
            }.getUpdates(token)
        }
        assertEquals(TelegramErrorReason.WEBHOOK_ACTIVE, webhook.reason)
        assertTrue(webhook.message!!.contains("webhook"))

        val limited = expectTelegramError {
            client { request ->
                json(
                    request,
                    429,
                    """{"ok":false,"error_code":429,"description":"Too Many Requests: retry after 7","parameters":{"retry_after":7}}""",
                    retryAfter = 9,
                )
            }.getUpdates(token)
        }
        assertEquals(TelegramErrorReason.RATE_LIMITED, limited.reason)
        assertEquals(7, limited.retryAfterSeconds)
        assertTrue(limited.message!!.contains("7s"))

        val limitedByHeader = expectTelegramError {
            client { request ->
                json(request, 429, """{"ok":false,"error_code":429,"description":"Too Many Requests"}""", retryAfter = 5)
            }.getMe(token)
        }
        assertEquals(TelegramErrorReason.RATE_LIMITED, limitedByHeader.reason)
        assertEquals(5, limitedByHeader.retryAfterSeconds)

        val tooBig = expectTelegramError {
            client { request -> json(request, 400, """{"ok":false,"error_code":400,"description":"Bad Request: file is too big"}""") }
                .getFile(token, "F1")
        }
        assertEquals(TelegramErrorReason.TOO_LARGE, tooBig.reason)

        val malformed = expectTelegramError {
            client { request -> json(request, 200, "not json") }.getMe(token)
        }
        assertEquals(TelegramErrorReason.MALFORMED, malformed.reason)
    }

    @Test
    fun `network failures surface safe messages without the token`() = runBlocking {
        val error = expectTelegramError {
            client { _ -> throw IOException("failed https://api.telegram.org/bot$token/getMe") }.getMe(token)
        }
        assertEquals(TelegramErrorReason.NETWORK, error.reason)
        assertTrue(error.message!!.contains("Couldn't reach Telegram"))
        assertFalse(error.message!!.contains(token))
        assertFalse(error.message!!.contains("api.telegram.org"))
    }

    @Test
    fun `rejects a malformed token before making a request`() = runBlocking {
        var called = false
        val error = expectTelegramError {
            client { _ ->
                called = true
                throw AssertionError("network should not be called")
            }.getMe("not-a-bot-token")
        }
        assertEquals(TelegramErrorReason.INVALID_TOKEN, error.reason)
        assertFalse(called)
        assertFalse(error.message!!.contains("not-a-bot-token"))
    }

    @Test
    fun `downloads file_path through the file endpoint`() = runBlocking {
        var capturedUrl = ""
        var capturedMethod = ""
        val bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val destination = File(tempFolder.root, "out.mp3")
        client { request ->
            capturedUrl = request.url.toString()
            capturedMethod = request.method
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bytes.toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }.downloadFile(token, "music/track_1.mp3", destination)
        assertEquals("https://api.telegram.org/file/bot$token/music/track_1.mp3", capturedUrl)
        assertEquals("GET", capturedMethod)
        assertTrue(destination.exists())
        assertTrue(bytes.contentEquals(destination.readBytes()))
    }

    @Test
    fun `forServer routes API and file requests to a local Bot API server`() = runBlocking {
        val urls = ArrayList<String>()
        val bytes = byteArrayOf(9, 8, 7, 6)
        val destination = File(tempFolder.root, "local.mp3")
        val local = client { request ->
            urls += request.url.toString()
            if (request.url.encodedPath.endsWith("/getMe")) {
                json(request, 200, """{"ok":true,"result":{"id":777,"is_bot":true,"first_name":"Muify","username":"muify_bot"}}""")
            } else {
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
        }.forServer("http://127.0.0.1:8081/")
        assertEquals(777L, local.getMe(token).id)
        local.downloadFile(token, "music/track_1.mp3", destination, TelegramServer.MAX_LOCAL_DOWNLOAD_BYTES)
        assertEquals(
            listOf(
                "http://127.0.0.1:8081/bot$token/getMe",
                "http://127.0.0.1:8081/file/bot$token/music/track_1.mp3",
            ),
            urls,
        )
        assertTrue(bytes.contentEquals(destination.readBytes()))
    }

    @Test
    fun `download enforces the size cap and removes partial files`() = runBlocking {
        val destination = File(tempFolder.root, "big.mp3")
        val oversized = expectTelegramError {
            client { request ->
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ByteArray(64) { it.toByte() }.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }.downloadFile(token, "music/big.mp3", destination, maxBytes = 16L)
        }
        assertEquals(TelegramErrorReason.TOO_LARGE, oversized.reason)
        assertFalse(destination.exists())
    }

    @Test
    fun `download maps server file-too-big errors and rejects invalid paths`() = runBlocking {
        val destination = File(tempFolder.root, "x.mp3")
        val tooBig = expectTelegramError {
            client { request ->
                json(request, 400, """{"ok":false,"error_code":400,"description":"Bad Request: file is too big"}""")
            }.downloadFile(token, "music/x.mp3", destination)
        }
        assertEquals(TelegramErrorReason.TOO_LARGE, tooBig.reason)
        assertFalse(destination.exists())

        var called = false
        val badPath = expectTelegramError {
            client { request ->
                called = true
                json(request, 200, "{}")
            }.downloadFile(token, "../secret.mp3", destination)
        }
        assertEquals(TelegramErrorReason.BAD_REQUEST, badPath.reason)
        assertFalse(called)
    }
}
