package com.muify.app.telegram

import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong

/** Loose BotFather token validation. The token is never echoed back in messages. */
object TelegramToken {
    private val FORMAT = Regex("^\\d{1,20}:[A-Za-z0-9_-]{20,}$")

    fun normalize(raw: String): String? = raw.trim().takeIf { FORMAT.matches(it) }

    fun isValid(raw: String): Boolean = normalize(raw) != null

    fun invalidFormatMessage(raw: String): String =
        if (raw.isBlank()) {
            "Paste your BotFather bot token first."
        } else {
            "That doesn't look like a BotFather token. It should be digits, a colon and the secret (for example 123456789:AA…)."
        }
}

/** Which Telegram attachments count as music and the Bot API download limits. */
object TelegramFilePolicy {
    /**
     * Official Bot API cloud getFile/download limit (20 MB). Larger files are kept pending in
     * [com.muify.app.model.TelegramSyncState.pendingLargeFiles] and retried once a local Bot API
     * server is configured.
     */
    const val MAX_CLOUD_DOWNLOAD_BYTES: Long = 20L * 1024L * 1024L

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "webm", "wma",
    )

    /**
     * message.audio is always accepted. message.document only counts when its mime type starts
     * with audio/ or its file name uses a known audio extension; other documents are ignored.
     */
    fun isAudioDocument(file: TelegramFileRef): Boolean {
        val mime = file.mimeType?.trim()?.lowercase()?.substringBefore(';').orEmpty()
        if (mime.startsWith("audio/")) return true
        return extensionOf(file.fileName) in AUDIO_EXTENSIONS
    }

    fun eligibleAudio(message: TelegramMessage): TelegramFileRef? {
        message.audio?.let { return it }
        val document = message.document ?: return null
        return document.takeIf(::isAudioDocument)
    }

    fun exceedsCloudLimit(fileSize: Long): Boolean = fileSize > MAX_CLOUD_DOWNLOAD_BYTES

    fun extensionOf(name: String?): String =
        name?.trim()?.substringAfterLast('.', "")?.lowercase().orEmpty()
}

/**
 * Bot API server configuration. An empty base URL means the official cloud API (20 MB download
 * limit). A self-hosted local Bot API server (telegram-bot-api) raises the limit to 2 GB and
 * serves files from `<base>/file/bot<token>/<file_path>`.
 */
object TelegramServer {
    /** Local Bot API server getFile/download limit (2000 MB). */
    const val MAX_LOCAL_DOWNLOAD_BYTES: Long = 2_000L * 1024L * 1024L

    /**
     * Normalizes a user-entered server URL. Returns "" for the official cloud API (blank input or
     * the cloud host itself), a canonical `scheme://host[:port][/path]` base URL for a valid local
     * server, or null when the input is not a usable http(s) base URL.
     */
    fun normalizeBaseUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.any { it.isWhitespace() }) return null
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (host.equals("api.telegram.org", ignoreCase = true)) {
            return if (path.isEmpty()) "" else null
        }
        val hostText = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return buildString {
            append(scheme).append("://").append(hostText)
            if (port != -1) append(':').append(port)
            append(path)
        }
    }

    fun isLocal(apiBaseUrl: String): Boolean = apiBaseUrl.isNotBlank()

    fun maxDownloadBytes(apiBaseUrl: String): Long =
        if (isLocal(apiBaseUrl)) MAX_LOCAL_DOWNLOAD_BYTES else TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES

    fun apiBaseUrl(apiBaseUrl: String): String =
        if (isLocal(apiBaseUrl)) apiBaseUrl.trimEnd('/') else TelegramBotClient.API_BASE_URL

    fun fileBaseUrl(apiBaseUrl: String): String =
        if (isLocal(apiBaseUrl)) "${apiBaseUrl.trimEnd('/')}/file" else TelegramBotClient.FILE_BASE_URL
}

/** Message links for track provenance. Private basic groups and DMs have no public link. */
object TelegramLinks {
    fun messageUrl(chat: TelegramChat, messageId: Long): String? {
        if (messageId <= 0L) return null
        val username = chat.username?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        if (username != null) return "https://t.me/$username/$messageId"
        if (chat.id < 0L && (chat.type == "channel" || chat.type == "supergroup")) {
            val raw = chat.id.toString()
            if (raw.startsWith("-100") && raw.length > 4) {
                val internalId = raw.removePrefix("-100")
                if (internalId.all { it.isDigit() } && internalId.any { it != '0' }) {
                    return "https://t.me/c/$internalId/$messageId"
                }
            }
        }
        return null
    }
}

/** Persisted dedupe keys so re-syncs never re-download the same Telegram file. */
object TelegramDedupe {
    fun key(message: TelegramMessage, file: TelegramFileRef): String {
        val unique = file.fileUniqueId.trim()
        if (unique.isNotEmpty()) return unique
        return "chat:${message.chat.id}:message:${message.messageId}"
    }
}

/**
 * Produces a safe local file name for LocalFileImporter, which derives the fallback title and
 * stored extension from the temp file name. Telegram file names are untrusted input.
 */
object TelegramFileNames {
    private const val MAX_NAME_LENGTH = 100
    private val LOCAL_EXTENSIONS = setOf(
        "mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "webm", "m4b", "wma",
    )
    private val MIME_EXTENSIONS = mapOf(
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/m4a" to "m4a",
        "audio/aac" to "aac",
        "audio/flac" to "flac",
        "audio/x-flac" to "flac",
        "audio/ogg" to "ogg",
        "audio/opus" to "ogg",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/webm" to "webm",
        "audio/x-ms-wma" to "wma",
        "audio/wma" to "wma",
    )

    fun safeDisplayName(file: TelegramFileRef, remotePath: String? = null): String {
        val candidate = file.fileName?.trim()?.takeIf { it.isNotEmpty() }
            ?: file.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: remotePath?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
            ?: "telegram-audio"
        val cleaned = candidate
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(CONTROL_OR_RESERVED, " ")
            .replace(WHITESPACE, " ")
            .trim()
            .trim('.')
            .take(MAX_NAME_LENGTH)
            .ifBlank { "telegram-audio" }
        val currentExtension = TelegramFilePolicy.extensionOf(cleaned)
        val normalizedCurrent = when (currentExtension) {
            "oga" -> "ogg"
            else -> currentExtension
        }
        val extension = when {
            normalizedCurrent in LOCAL_EXTENSIONS -> normalizedCurrent
            else -> extensionFromName(remotePath) ?: extensionFromMime(file.mimeType) ?: "mp3"
        }
        val keepsExtension = currentExtension.isNotEmpty() && normalizedCurrent in LOCAL_EXTENSIONS
        val base = if (keepsExtension) cleaned.substringBeforeLast('.', cleaned).trim().trim('.') else cleaned
        return "${base.ifBlank { "telegram-audio" }}.$extension"
    }

    private fun extensionFromName(name: String?): String? {
        val raw = TelegramFilePolicy.extensionOf(name)
        return when (raw) {
            "oga" -> "ogg"
            in LOCAL_EXTENSIONS -> raw
            else -> null
        }
    }

    private fun extensionFromMime(mimeType: String?): String? {
        val mime = mimeType?.trim()?.lowercase()?.substringBefore(';')?.trim() ?: return null
        if (mime.isEmpty()) return null
        MIME_EXTENSIONS[mime]?.let { return it }
        if (!mime.startsWith("audio/")) return null
        return when {
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("flac") -> "flac"
            mime.contains("ogg") || mime.contains("opus") -> "ogg"
            mime.contains("mp4") || mime.contains("m4a") -> "m4a"
            mime.contains("aac") -> "aac"
            mime.contains("wav") -> "wav"
            mime.contains("webm") -> "webm"
            mime.contains("wma") -> "wma"
            else -> null
        }
    }

    private val CONTROL_OR_RESERVED = Regex("[\\p{Cntrl}<>:\"|?*]")
    private val WHITESPACE = Regex("\\s+")
}

/** Maps Telegram error payloads and transport failures to safe, actionable messages. */
object TelegramErrors {
    fun fromTelegram(code: Int, description: String?, retryAfterSeconds: Int? = null): TelegramApiException {
        val clean = description
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(240)
            .orEmpty()
        val lower = clean.lowercase()
        val retry = retryAfterSeconds?.takeIf { it > 0 }
        return when {
            code == 401 || lower.contains("unauthorized") -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.INVALID_TOKEN,
                message = "Telegram rejected this bot token. Copy the token from @BotFather again and check it wasn't revoked.",
            )
            code == 409 && lower.contains("webhook") -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.WEBHOOK_ACTIVE,
                message = "This bot has a webhook set, so getUpdates is blocked. Remove the webhook in @BotFather (or with deleteWebhook) and try again.",
            )
            code == 409 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.POLLING_CONFLICT,
                message = "Another app or script is already polling this bot with getUpdates. Stop it and try again.",
            )
            code == 429 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.RATE_LIMITED,
                retryAfterSeconds = retry,
                message = if (retry != null) {
                    "Telegram is rate limiting requests. Try again in ${retry}s."
                } else {
                    "Telegram is rate limiting requests. Try again in a moment."
                },
            )
            code == 413 || (code == 400 && (lower.contains("too big") || lower.contains("too large"))) -> tooLarge()
            code == 400 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.BAD_REQUEST,
                message = clean.ifBlank { "Telegram couldn't process that request." },
            )
            code == 403 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.BAD_REQUEST,
                message = clean.ifBlank { "Telegram refused that request. Check the bot's permissions in the chat." },
            )
            code == 404 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.BAD_REQUEST,
                message = if (clean.isBlank() || clean.equals("Not Found", ignoreCase = true)) {
                    "Telegram couldn't find that bot or file."
                } else {
                    clean
                },
            )
            code in 500..599 -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.SERVER,
                message = "Telegram is having trouble right now (server error $code). Try again later.",
            )
            else -> TelegramApiException(
                code = code,
                reason = TelegramErrorReason.OTHER,
                message = if (clean.isBlank()) {
                    "Telegram request failed (error $code)."
                } else {
                    "Telegram request failed (error $code): $clean"
                },
            )
        }
    }

    /** Transport failure. Never includes the exception message, which may reference the URL. */
    fun network(error: IOException): TelegramApiException {
        val timedOut = error is SocketTimeoutException || error is InterruptedIOException
        return TelegramApiException(
            code = null,
            reason = TelegramErrorReason.NETWORK,
            message = if (timedOut) {
                "Telegram request timed out. Check your connection and try again."
            } else {
                "Couldn't reach Telegram. Check your internet connection and try again."
            },
        )
    }

    fun tooLarge(): TelegramApiException = TelegramApiException(
        code = 400,
        reason = TelegramErrorReason.TOO_LARGE,
        message = "That file is above the Bot API download limit (20 MB on the cloud API, 2 GB on a local Bot API server).",
    )

    fun malformed(): TelegramApiException = TelegramApiException(
        code = null,
        reason = TelegramErrorReason.MALFORMED,
        message = "Telegram sent a response Muify couldn't read. Try again.",
    )

    fun emptyDownload(): TelegramApiException = TelegramApiException(
        code = null,
        reason = TelegramErrorReason.BAD_REQUEST,
        message = "Telegram returned an empty file, so it was skipped.",
    )
}

/**
 * Cooldown gate for automatic Telegram syncs (startup, resume, foreground poll). Mirrors the
 * folder-sync gate so overlapping triggers cannot stampede getUpdates. Skipped attempts (no
 * token or a sync already running) do not consume the cooldown. Pure Kotlin/JVM testable.
 */
class TelegramAutoSyncGate(
    private val cooldownMs: Long,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val lastAttemptAt = AtomicLong(NO_ATTEMPT)

    fun tryAcquire(hasToken: Boolean, alreadyRunning: Boolean): Boolean {
        if (!hasToken || alreadyRunning) return false
        val now = clock()
        while (true) {
            val previous = lastAttemptAt.get()
            if (previous != NO_ATTEMPT && now - previous < cooldownMs) return false
            if (lastAttemptAt.compareAndSet(previous, now)) return true
        }
    }

    fun reset() {
        lastAttemptAt.set(NO_ATTEMPT)
    }

    private companion object {
        const val NO_ATTEMPT = Long.MIN_VALUE
    }
}
