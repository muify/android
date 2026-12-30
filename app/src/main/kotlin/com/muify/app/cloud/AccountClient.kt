package com.muify.app.cloud

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// ------------------------------------------------------------------------------------------------
// Wire DTOs (kotlinx.serialization; every field defaulted so partial/older server responses parse)
// ------------------------------------------------------------------------------------------------

/** Decodes nullable whole-number JSON decimals (for example `1700000000000.0`) into Long?. */
internal object FlexibleNullableLongSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("muify.FlexibleNullableLong", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeLong(value)
        }
    }

    override fun deserialize(decoder: Decoder): Long? {
        val jsonDecoder = decoder as? JsonDecoder
        if (jsonDecoder != null) {
            val element = jsonDecoder.decodeJsonElement()
            if (element is JsonNull) return null
            val raw = (element as? JsonPrimitive)?.contentOrNull ?: return null
            raw.toLongOrNull()?.let { return it }
            raw.toDoubleOrNull()?.let { value ->
                if (value.isFinite()) return value.toLong()
            }
            return null
        }
        return runCatching { decoder.decodeLong() }.getOrNull()
    }
}

@Serializable
data class AccountUserDto(
    @SerialName("_id") val objectId: String = "",
    val id: String = "",
    val email: String = "",
    val username: String = "",
    val displayName: String? = null,
    val plan: String? = null,
    val status: String? = null,
    @Serializable(with = FlexibleLongSerializer::class) val createdAt: Long = 0L,
    @Serializable(with = FlexibleLongSerializer::class) val updatedAt: Long = 0L,
) {
    val userId: String get() = id.ifBlank { objectId }

    val effectiveDisplayName: String get() = displayName?.trim().orEmpty()

    val effectiveUsername: String get() = username.trim()

    val isSuspended: Boolean get() = status.equals("suspended", ignoreCase = true)
}

@Serializable
data class AccountUsageCountsDto(
    val used: Int = 0,
    val limit: Int? = null,
)

@Serializable
data class AccountUsageDto(
    val day: String = "",
    @Serializable(with = FlexibleLongSerializer::class) val resetsInMs: Long = 0L,
    val plan: String? = null,
    val streams: AccountUsageCountsDto = AccountUsageCountsDto(),
    val downloads: AccountUsageCountsDto = AccountUsageCountsDto(),
    @Serializable(with = FlexibleLongSerializer::class) val downloadBytes: Long = 0L,
    @Serializable(with = FlexibleNullableLongSerializer::class) val downloadQuotaBytes: Long? = null,
) {
    val streamsUsed: Int get() = streams.used
    val streamsLimit: Int? get() = streams.limit
    val downloadsUsed: Int get() = downloads.used
    val downloadsLimit: Int? get() = downloads.limit
}

@Serializable
data class AccountSessionDto(
    val id: String = "",
    val kind: String? = null,
    val client: String? = null,
    val label: String? = null,
    @Serializable(with = FlexibleLongSerializer::class) val createdAt: Long = 0L,
    @Serializable(with = FlexibleLongSerializer::class) val lastSeenAt: Long = 0L,
    @Serializable(with = FlexibleLongSerializer::class) val lastUsedAt: Long = 0L,
    val current: Boolean = false,
)

@Serializable
data class AccountConfigDto(
    val googleEnabled: Boolean = false,
    val googleClientId: String = "",
    val captchaRequired: Boolean = false,
    val minPasswordLength: Int = 8,
    val clientCookieAuth: Boolean = true,
) {
    val effectiveMinPasswordLength: Int get() = minPasswordLength.coerceAtLeast(1)
}

@Serializable
data class AccountCaptchaDto(
    val id: String = "",
    val prompt: String = "",
)

@Serializable
data class AccountAuthResponseDto(
    val token: String = "",
    val user: AccountUserDto = AccountUserDto(),
    val usage: AccountUsageDto = AccountUsageDto(),
    val plan: String? = null,
    val csrfToken: String? = null,
    val session: AccountSessionDto? = null,
)

@Serializable
data class AccountMeResponseDto(
    val kind: String = "account",
    val plan: String? = null,
    val user: AccountUserDto = AccountUserDto(),
    val usage: AccountUsageDto = AccountUsageDto(),
    val sessions: List<AccountSessionDto> = emptyList(),
    val csrfToken: String? = null,
)

@Serializable
data class AccountLogoutResponseDto(
    val ok: Boolean = true,
)

@Serializable
data class AccountDeviceStartResponseDto(
    val deviceCode: String = "",
    val userCode: String = "",
    val verificationUrl: String = "",
    val expiresIn: Long = 600L,
    val interval: Long = 2L,
)

@Serializable
data class AccountDevicePollResponseDto(
    val status: String = "",
    val token: String? = null,
    val user: AccountUserDto = AccountUserDto(),
    val usage: AccountUsageDto = AccountUsageDto(),
    val plan: String? = null,
    val csrfToken: String? = null,
    val session: AccountSessionDto? = null,
)

@Serializable
private data class AccountRegisterRequestDto(
    val username: String,
    val password: String,
    val captchaId: String,
    val captchaAnswer: String,
    val client: String = "android",
    val label: String? = null,
)

@Serializable
private data class AccountLoginRequestDto(
    val identifier: String,
    val password: String,
    val captchaId: String? = null,
    val captchaAnswer: String? = null,
    val client: String = "android",
    val label: String? = null,
)

@Serializable
private data class AccountDeviceStartRequestDto(
    val client: String = "android",
    val label: String? = null,
)

@Serializable
private data class AccountDevicePollRequestDto(
    val deviceCode: String,
)

@Serializable
private data class AccountErrorBody(
    val code: String? = null,
    val message: String? = null,
)

@Serializable
private data class AccountErrorEnvelope(
    val error: AccountErrorBody? = null,
)

/** User-facing account API failure. Messages never contain a bearer token or password. */
class AccountApiException(
    val statusCode: Int?,
    val errorCode: String? = null,
    message: String,
    val retryAfterSeconds: Long? = null,
) : Exception(message) {
    /** True for a 401 that means the stored session is no longer valid (not wrong credentials). */
    val isSessionExpired: Boolean
        get() = statusCode == 401 && errorCode != "invalid_credentials"
}

/** URL rules for account credentials: always https, except loopback http for local dev. */
object AccountUrls {
    /**
     * Normalizes a user-entered cloud server base URL and enforces https for anything that
     * receives credentials. Plain http is accepted only for loopback hosts (localhost,
     * 127.0.0.0/8, ::1 and the Android emulator host alias 10.0.2.2).
     */
    fun normalizeBaseUrl(raw: String?): String? {
        val normalized = CloudUrls.normalizeBaseUrl(raw) ?: return null
        val parsed = normalized.toHttpUrlOrNull() ?: return null
        if (parsed.scheme == "https") return normalized
        if (parsed.scheme == "http" && isLoopbackHost(parsed.host)) return normalized
        return null
    }

    fun isLoopbackHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().trim('[', ']')
        return host == "localhost" ||
            host.endsWith(".localhost") ||
            host == "127.0.0.1" ||
            host.startsWith("127.") ||
            host == "::1" ||
            host == "0:0:0:0:0:0:0:1" ||
            host == "10.0.2.2"
    }

    /** Normalizes [raw] or throws a user-facing [AccountApiException]. */
    fun requireBaseUrl(raw: String?): String {
        normalizeBaseUrl(raw)?.let { return it }
        val looksLikePlainHttp = raw?.trim()?.startsWith("http://", ignoreCase = true) == true
        throw AccountApiException(
            statusCode = null,
            errorCode = if (looksLikePlainHttp) "insecure_url" else "invalid_url",
            message = if (looksLikePlainHttp) {
                "Cloud accounts require an https:// server URL. HTTP is only allowed for localhost development."
            } else {
                "Enter a valid cloud server URL, for example https://cloud.example.com."
            },
        )
    }
}

/**
 * Thin OkHttp + kotlinx.serialization client for the Muify Cloud account API (`/v1/auth/...`, see provider/docs/AUTH_API.md). Bearer tokens are sent only in the Authorization header and
 * never logged or embedded in exception messages.
 */
class AccountClient(
    private val httpClient: OkHttpClient,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** `GET /v1/auth/config` — public auth capabilities. */
    suspend fun config(baseUrl: String): AccountConfigDto {
        val request = Request.Builder()
            .url(buildUrl(baseUrl, listOf("v1", "auth", "config")))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        return requestJson(request, AccountConfigDto.serializer())
    }

    /** `GET /v1/auth/captcha` — single-use human-check question. */
    suspend fun captcha(baseUrl: String): AccountCaptchaDto {
        val request = Request.Builder()
            .url(buildUrl(baseUrl, listOf("v1", "auth", "captcha")))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        return requestJson(request, AccountCaptchaDto.serializer())
    }

    /** `POST /v1/auth/register` — native client returns `{token, user, usage, csrfToken, session}`. */
    suspend fun register(
        baseUrl: String,
        username: String,
        password: String,
        captchaId: String,
        captchaAnswer: String,
        client: String = "android",
        label: String? = null,
    ): AccountAuthResponseDto {
        val payload = json.encodeToString(
            AccountRegisterRequestDto.serializer(),
            AccountRegisterRequestDto(
                username = username.trim(),
                password = password,
                captchaId = captchaId,
                captchaAnswer = captchaAnswer,
                client = client,
                label = label?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        val request = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "register")), null)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, AccountAuthResponseDto.serializer())
    }

    /** `POST /v1/auth/login` — `identifier` accepts a username or legacy email. */
    suspend fun login(
        baseUrl: String,
        identifier: String,
        password: String,
        captchaId: String? = null,
        captchaAnswer: String? = null,
        client: String = "android",
        label: String? = null,
    ): AccountAuthResponseDto {
        val payload = json.encodeToString(
            AccountLoginRequestDto.serializer(),
            AccountLoginRequestDto(
                identifier = identifier.trim(),
                password = password,
                captchaId = captchaId?.trim()?.takeIf { it.isNotEmpty() },
                captchaAnswer = captchaAnswer?.trim()?.takeIf { it.isNotEmpty() },
                client = client,
                label = label?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        val request = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "login")), null)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, AccountAuthResponseDto.serializer())
    }

    /** `POST /v1/auth/logout` — revokes the bearer session on the server. */
    suspend fun logout(
        baseUrl: String,
        token: String,
        csrfToken: String? = null,
    ): AccountLogoutResponseDto {
        val builder = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "logout")), token)
        if (!csrfToken.isNullOrBlank()) builder.header("X-Muify-CSRF", csrfToken)
        val request = builder
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, AccountLogoutResponseDto.serializer())
    }

    /** `GET /v1/auth/me` — current plan, usage and sessions for the bearer token. */
    suspend fun me(baseUrl: String, token: String): AccountMeResponseDto {
        val request = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "me")), token)
            .get()
            .build()
        return requestJson(request, AccountMeResponseDto.serializer())
    }

    /** `POST /v1/auth/device/start` — begins a browser-approved device-link sign-in. */
    suspend fun deviceStart(
        baseUrl: String,
        client: String = "android",
        label: String? = null,
    ): AccountDeviceStartResponseDto {
        val payload = json.encodeToString(
            AccountDeviceStartRequestDto.serializer(),
            AccountDeviceStartRequestDto(
                client = client,
                label = label?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        val request = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "device", "start")), null)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, AccountDeviceStartResponseDto.serializer())
    }

    /** `POST /v1/auth/device/poll` — pending | approved (+token/user/usage) | expired. */
    suspend fun devicePoll(
        baseUrl: String,
        deviceCode: String,
    ): AccountDevicePollResponseDto {
        val payload = json.encodeToString(
            AccountDevicePollRequestDto.serializer(),
            AccountDevicePollRequestDto(deviceCode = deviceCode),
        )
        val request = authRequestBuilder(buildUrl(baseUrl, listOf("v1", "auth", "device", "poll")), null)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return requestJson(request, AccountDevicePollResponseDto.serializer())
    }

    private fun buildUrl(baseUrl: String, path: List<String>): HttpUrl {
        val normalized = AccountUrls.requireBaseUrl(baseUrl)
        val base = normalized.toHttpUrlOrNull() ?: throw AccountApiException(
            statusCode = null,
            errorCode = "invalid_url",
            message = "Enter a valid cloud server URL, for example https://cloud.example.com.",
        )
        val builder = base.newBuilder()
        for (segment in path) builder.addPathSegment(segment)
        return builder.build()
    }

    private fun authRequestBuilder(url: HttpUrl, token: String?): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer ${token.trim()}")
        return builder
    }

    private suspend fun <T> requestJson(
        request: Request,
        deserializer: kotlinx.serialization.DeserializationStrategy<T>,
    ): T {
        val raw = executeRaw(request)
        if (raw.code !in 200..299) throw errorFrom(raw)
        return try {
            json.decodeFromString(deserializer, raw.body)
        } catch (error: Exception) {
            throw AccountApiException(
                statusCode = raw.code,
                errorCode = "bad_response",
                message = "Muify Cloud sent an unexpected response.",
            )
        }
    }

    private suspend fun executeRaw(request: Request): RawResponse = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isActive) return
                continuation.resumeWithException(networkError())
            }

            override fun onResponse(call: Call, response: Response) {
                val raw = runCatching {
                    response.use { res ->
                        RawResponse(
                            code = res.code,
                            body = res.body?.string().orEmpty(),
                            retryAfterSeconds = res.header("Retry-After")?.trim()?.toLongOrNull(),
                        )
                    }
                }
                if (!continuation.isActive) return
                raw.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = {
                        continuation.resumeWithException(
                            AccountApiException(null, "network", "Couldn't read the Muify Cloud response."),
                        )
                    },
                )
            }
        })
    }

    private fun errorFrom(raw: RawResponse): AccountApiException {
        val envelope = runCatching { json.decodeFromString<AccountErrorEnvelope>(raw.body) }.getOrNull()
        val serverCode = envelope?.error?.code?.trim()?.takeIf { it.isNotEmpty() }
        val serverMessage = envelope?.error?.message?.trim().orEmpty()
        val code = raw.code
        val retryAfter = raw.retryAfterSeconds
        val message = when (serverCode) {
            "username_taken" -> "That username is already taken. Try another one."
            "invalid_username" -> "Username must be 3-32 characters using letters, numbers, or . _ -."
            "email_taken" -> "An account with this email already exists. Sign in instead."
            "invalid_email" -> "Enter a valid email address."
            "weak_password" -> serverMessage.ifBlank { "Choose a stronger password." }
            "captcha_invalid" -> "That captcha answer was incorrect. Try again."
            "captcha_required" -> serverMessage.ifBlank { "Complete the captcha to continue." }
            "invalid_credentials" -> "Incorrect username or password."
            "account_suspended" -> "This account is suspended."
            "unauthorized" -> "Your session has expired. Sign in again."
            "google_unavailable" -> "Google sign-in isn't available right now."
            "device_expired", "expired" -> "This sign-in code has expired. Start again for a new code."
            "rate_limited", "daily_stream_limit", "daily_download_limit", "daily_request_limit", "server_busy" ->
                rateLimitMessage(retryAfter, serverMessage)
            else -> when (code) {
                400, 422 -> serverMessage.ifBlank { "The request couldn't be completed." }
                401 -> "Your session has expired. Sign in again."
                403 -> serverMessage.ifBlank { "This account can't do that right now." }
                404 -> serverMessage.ifBlank { "The requested account resource wasn't found." }
                409 -> serverMessage.ifBlank { "That account already exists." }
                429 -> rateLimitMessage(retryAfter, serverMessage)
                in 500..599 -> "Muify Cloud had a problem (HTTP $code). Try again later."
                else -> serverMessage.ifBlank { "Muify Cloud request failed (HTTP $code)." }
            }
        }
        return AccountApiException(code, serverCode, message, retryAfter)
    }

    private fun rateLimitMessage(retryAfterSeconds: Long?, serverMessage: String): String {
        if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            return "Too many attempts. Try again in ${retryAfterSeconds}s."
        }
        return if (serverMessage.contains("limit", ignoreCase = true) || serverMessage.isNotBlank()) {
            serverMessage.ifBlank { "Too many attempts. Wait a moment and try again." }
        } else {
            "Too many attempts. Wait a moment and try again."
        }
    }

    private fun networkError(): AccountApiException = AccountApiException(
        statusCode = null,
        errorCode = "network",
        message = "Couldn't reach Muify Cloud. Check the server URL and your connection.",
    )

    private data class RawResponse(
        val code: Int,
        val body: String,
        val retryAfterSeconds: Long? = null,
    )

    companion object {
        private const val USER_AGENT = "Muify/1.2 (Android; cloud account)"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
