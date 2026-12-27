package com.muify.app.telegram

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val TELEGRAM_ALLOWED_UPDATES = listOf("message", "channel_post", "my_chat_member")

/**
 * Minimal Telegram Bot API client (https://api.telegram.org/bot<TOKEN>/METHOD, or a self-hosted
 * local Bot API server) built on the app's shared OkHttpClient. The token is only placed in the
 * request URL; it is never logged and never included in exception messages.
 */
class TelegramBotClient(
    private val httpClient: OkHttpClient,
    private val apiBaseUrl: String = API_BASE_URL,
    private val fileBaseUrl: String = FILE_BASE_URL,
) {
    /** Returns a client bound to [apiBaseUrl] (empty = official cloud API). */
    fun forServer(apiBaseUrl: String): TelegramBotClient {
        val api = TelegramServer.apiBaseUrl(apiBaseUrl)
        val file = TelegramServer.fileBaseUrl(apiBaseUrl)
        if (api == this.apiBaseUrl && file == this.fileBaseUrl) return this
        return TelegramBotClient(httpClient, api, file)
    }

    suspend fun getMe(token: String): TelegramBotInfo {
        val request = jsonRequest(token, "getMe", buildJsonObject {})
        val raw = executeJson(request)
        return TelegramUpdateParser.parseBotInfo(raw.body, raw.code, raw.retryAfter)
    }

    suspend fun getUpdates(
        token: String,
        offset: Long? = null,
        limit: Int = TelegramSyncPlanner.DEFAULT_UPDATE_LIMIT,
        timeoutSeconds: Int = 0,
        allowedUpdates: List<String> = TELEGRAM_ALLOWED_UPDATES,
    ): List<TelegramUpdate> {
        val requestOffset = offset?.takeIf { it > 0L }
        val payload = buildJsonObject {
            if (requestOffset != null) put("offset", JsonPrimitive(requestOffset))
            put("limit", JsonPrimitive(limit.coerceIn(1, 100)))
            put("timeout", JsonPrimitive(timeoutSeconds.coerceIn(0, 50)))
            put("allowed_updates", JsonArray(allowedUpdates.map { JsonPrimitive(it) }))
        }
        val raw = executeJson(jsonRequest(token, "getUpdates", payload))
        return TelegramUpdateParser.parseUpdates(raw.body, raw.code, raw.retryAfter)
    }

    suspend fun getFile(token: String, fileId: String): TelegramRemoteFile {
        val payload = buildJsonObject { put("file_id", JsonPrimitive(fileId)) }
        val raw = executeJson(jsonRequest(token, "getFile", payload))
        return TelegramUpdateParser.parseFile(raw.body, raw.code, raw.retryAfter)
    }

    /**
     * Streams a getFile result into [destination], enforcing the Bot API cloud size cap while
     * reading. The destination is deleted on failure or cancellation.
     */
    suspend fun downloadFile(
        token: String,
        filePath: String,
        destination: File,
        maxBytes: Long = TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES,
    ) {
        val request = downloadRequest(token, filePath)
        suspendCancellableCoroutine<Unit> { continuation ->
            val call = httpClient.newCall(request)
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    destination.delete()
                    if (!continuation.isActive) return
                    continuation.resumeWithException(TelegramErrors.network(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use { res ->
                            if (!res.isSuccessful) {
                                val body = res.body?.string().orEmpty()
                                throw TelegramUpdateParser.errorFromBody(
                                    body = body,
                                    httpCode = res.code,
                                    retryAfterHeader = res.header("Retry-After")?.toIntOrNull(),
                                )
                            }
                            val body = res.body ?: throw TelegramErrors.malformed()
                            if (body.contentLength() > maxBytes) throw TelegramErrors.tooLarge()
                            destination.parentFile?.mkdirs()
                            var total = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(destination).use { output ->
                                    val buffer = ByteArray(32 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        total += read.toLong()
                                        if (total > maxBytes) throw TelegramErrors.tooLarge()
                                        output.write(buffer, 0, read)
                                    }
                                }
                            }
                            if (total <= 0L) throw TelegramErrors.emptyDownload()
                            Unit
                        }
                    }
                    if (!continuation.isActive) {
                        destination.delete()
                        return
                    }
                    result.fold(
                        onSuccess = { continuation.resume(Unit) },
                        onFailure = { error ->
                            destination.delete()
                            val mapped = when (error) {
                                is TelegramApiException -> error
                                is IOException -> TelegramErrors.network(error)
                                else -> TelegramErrors.malformed()
                            }
                            continuation.resumeWithException(mapped)
                        },
                    )
                }
            })
        }
    }

    private fun jsonRequest(token: String, method: String, payload: JsonObject): Request {
        val normalized = TelegramToken.normalize(token) ?: throw TelegramApiException(
            code = null,
            reason = TelegramErrorReason.INVALID_TOKEN,
            message = TelegramToken.invalidFormatMessage(token),
        )
        val url = "$apiBaseUrl/bot$normalized/$method".toHttpUrlOrNull()
            ?: throw TelegramApiException(
                code = null,
                reason = TelegramErrorReason.OTHER,
                message = "Couldn't build the Telegram request.",
            )
        return Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun downloadRequest(token: String, filePath: String): Request {
        val normalized = TelegramToken.normalize(token) ?: throw TelegramApiException(
            code = null,
            reason = TelegramErrorReason.INVALID_TOKEN,
            message = TelegramToken.invalidFormatMessage(token),
        )
        val segments = filePath.trim().split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) {
            throw TelegramApiException(
                code = null,
                reason = TelegramErrorReason.BAD_REQUEST,
                message = "Telegram returned an invalid file path.",
            )
        }
        val base = fileBaseUrl.toHttpUrlOrNull() ?: throw TelegramApiException(
            code = null,
            reason = TelegramErrorReason.OTHER,
            message = "Couldn't build the Telegram download request.",
        )
        val url = base.newBuilder()
            .addPathSegment("bot$normalized")
            .apply { segments.forEach { addPathSegment(it) } }
            .build()
        return Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
    }

    private suspend fun executeJson(request: Request): RawResponse = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isActive) return
                continuation.resumeWithException(TelegramErrors.network(e))
            }

            override fun onResponse(call: Call, response: Response) {
                val raw = runCatching {
                    response.use { res ->
                        RawResponse(
                            code = res.code,
                            body = res.body?.string().orEmpty(),
                            retryAfter = res.header("Retry-After")?.toIntOrNull(),
                        )
                    }
                }
                if (!continuation.isActive) return
                raw.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { error ->
                        val mapped = if (error is IOException) TelegramErrors.network(error) else TelegramErrors.malformed()
                        continuation.resumeWithException(mapped)
                    },
                )
            }
        })
    }

    private data class RawResponse(
        val code: Int,
        val body: String,
        val retryAfter: Int?,
    )

    companion object {
        const val API_BASE_URL = "https://api.telegram.org"
        const val FILE_BASE_URL = "https://api.telegram.org/file"
        private const val USER_AGENT = "Muify/0.1 (Android; local music player)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
