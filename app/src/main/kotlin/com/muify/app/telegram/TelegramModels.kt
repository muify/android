package com.muify.app.telegram

/** Normalized Telegram data kept free of Android types so parsing and planning are JVM-testable. */

data class TelegramBotInfo(
    val id: Long,
    val username: String? = null,
    val firstName: String = "",
    val isBot: Boolean = true,
)

data class TelegramChat(
    val id: Long,
    val type: String = "",
    val title: String = "",
    val username: String? = null,
)

/** Audio or document attachment on a Telegram message. */
data class TelegramFileRef(
    val fileId: String,
    val fileUniqueId: String = "",
    val fileSize: Long = 0L,
    val fileName: String? = null,
    val mimeType: String? = null,
    val durationSeconds: Long = 0L,
    val title: String? = null,
    val performer: String? = null,
)

/** Result of getFile: a short-lived file_path used for the download URL. */
data class TelegramRemoteFile(
    val fileId: String = "",
    val fileUniqueId: String = "",
    val fileSize: Long = 0L,
    val filePath: String? = null,
)

data class TelegramMessage(
    val chat: TelegramChat,
    val messageId: Long,
    /** Unix seconds. */
    val date: Long,
    val isChannelPost: Boolean = false,
    val audio: TelegramFileRef? = null,
    val document: TelegramFileRef? = null,
    val caption: String? = null,
)

enum class TelegramChatMemberStatus {
    JOINED,
    LEFT,
    OTHER;

    companion object {
        fun from(rawStatus: String, isMember: Boolean? = null): TelegramChatMemberStatus = when (rawStatus.trim().lowercase()) {
            "creator", "administrator", "member" -> JOINED
            "restricted" -> if (isMember == true) JOINED else LEFT
            "left", "kicked" -> LEFT
            else -> OTHER
        }
    }
}

data class TelegramChatMemberEvent(
    val chat: TelegramChat,
    /** Unix seconds of the membership change. */
    val date: Long,
    val status: TelegramChatMemberStatus,
    val oldStatus: TelegramChatMemberStatus? = null,
    val memberUserId: Long = 0L,
    val memberIsBot: Boolean = false,
)

/** One getUpdates entry: a bot membership change, a message, a channel post, or an update we skip. */
data class TelegramUpdate(
    val updateId: Long,
    val chatMember: TelegramChatMemberEvent? = null,
    val message: TelegramMessage? = null,
)

enum class TelegramErrorReason {
    INVALID_TOKEN,
    WEBHOOK_ACTIVE,
    POLLING_CONFLICT,
    RATE_LIMITED,
    TOO_LARGE,
    BAD_REQUEST,
    SERVER,
    NETWORK,
    MALFORMED,
    OTHER,
}

/**
 * User-facing Telegram failure. Messages are deliberately constructed by Muify and never contain
 * the bot token or a URL that embeds it.
 */
class TelegramApiException(
    val code: Int? = null,
    val reason: TelegramErrorReason = TelegramErrorReason.OTHER,
    val retryAfterSeconds: Int? = null,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
