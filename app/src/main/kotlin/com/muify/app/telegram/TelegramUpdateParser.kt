package com.muify.app.telegram

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses official Telegram Bot API JSON into normalized models. Parsing is tolerant of unknown
 * fields and malformed individual updates, but a failed envelope (ok=false) throws a safe
 * [TelegramApiException] mapped from the Telegram error code and description.
 */
object TelegramUpdateParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseBotInfo(body: String, httpCode: Int = 200, retryAfterHeader: Int? = null): TelegramBotInfo {
        val result = requireResultObject(body, httpCode, retryAfterHeader)
        val id = result.longOrNull("id") ?: throw TelegramErrors.malformed()
        return TelegramBotInfo(
            id = id,
            username = result.stringOrNull("username")?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() },
            firstName = result.stringOrNull("first_name")?.trim().orEmpty(),
            isBot = result.booleanOrNull("is_bot") ?: true,
        )
    }

    fun parseUpdates(body: String, httpCode: Int = 200, retryAfterHeader: Int? = null): List<TelegramUpdate> {
        val root = requireOkRoot(body, httpCode, retryAfterHeader)
        val result = root["result"] as? JsonArray ?: throw TelegramErrors.malformed()
        return result.mapNotNull { element -> (element as? JsonObject)?.let { parseUpdate(it) } }
    }

    fun parseFile(body: String, httpCode: Int = 200, retryAfterHeader: Int? = null): TelegramRemoteFile {
        val result = requireResultObject(body, httpCode, retryAfterHeader)
        return TelegramRemoteFile(
            fileId = result.stringOrNull("file_id").orEmpty(),
            fileUniqueId = result.stringOrNull("file_unique_id").orEmpty(),
            fileSize = result.longOrNull("file_size") ?: 0L,
            filePath = result.stringOrNull("file_path")?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Converts a non-2xx response body into the same mapped exception. Used by file downloads
     * where the body is not JSON on success.
     */
    fun errorFromBody(body: String, httpCode: Int, retryAfterHeader: Int? = null): TelegramApiException =
        try {
            requireOkRoot(body, httpCode, retryAfterHeader)
            TelegramErrors.malformed()
        } catch (error: TelegramApiException) {
            error
        }

    private fun requireResultObject(body: String, httpCode: Int, retryAfterHeader: Int?): JsonObject {
        val root = requireOkRoot(body, httpCode, retryAfterHeader)
        return root["result"] as? JsonObject ?: throw TelegramErrors.malformed()
    }

    private fun requireOkRoot(body: String, httpCode: Int, retryAfterHeader: Int?): JsonObject {
        val parsed = runCatching { json.parseToJsonElement(body) }.getOrNull()
        val root = parsed as? JsonObject
        if (root == null) {
            if (httpCode !in 200..299) throw TelegramErrors.fromTelegram(httpCode, null, retryAfterHeader)
            throw TelegramErrors.malformed()
        }
        val ok = root.booleanOrNull("ok")
        if (ok == true) return root
        val bodyCode = root.longOrNull("error_code")?.toInt()?.takeIf { it > 0 }
        val code = bodyCode ?: httpCode.takeIf { it !in 200..299 && it > 0 }
        val description = root.stringOrNull("description")
        val retryAfter = root.objOrNull("parameters")?.longOrNull("retry_after")?.toInt() ?: retryAfterHeader
        if (code != null) throw TelegramErrors.fromTelegram(code, description, retryAfter)
        throw TelegramErrors.malformed()
    }

    private fun parseUpdate(obj: JsonObject): TelegramUpdate? {
        val updateId = obj.longOrNull("update_id") ?: return null
        val chatMember = obj.objOrNull("my_chat_member")?.let { parseChatMember(it) }
        val channelPost = obj.objOrNull("channel_post")
        val message = if (channelPost != null) {
            parseMessage(channelPost, isChannelPost = true)
        } else {
            obj.objOrNull("message")?.let { parseMessage(it, isChannelPost = false) }
        }
        // Unknown update types are kept with only an id so the sync cursor can move past them.
        return TelegramUpdate(updateId = updateId, chatMember = chatMember, message = message)
    }

    private fun parseChatMember(obj: JsonObject): TelegramChatMemberEvent? {
        val chat = parseChat(obj.objOrNull("chat")) ?: return null
        val date = obj.longOrNull("date") ?: 0L
        val newMember = obj.objOrNull("new_chat_member")
        val oldMember = obj.objOrNull("old_chat_member")
        val status = TelegramChatMemberStatus.from(
            rawStatus = newMember?.stringOrNull("status").orEmpty(),
            isMember = newMember?.booleanOrNull("is_member"),
        )
        val oldStatus = oldMember?.stringOrNull("status")?.let { raw ->
            TelegramChatMemberStatus.from(raw, oldMember.booleanOrNull("is_member"))
        }
        val user = newMember?.objOrNull("user")
        return TelegramChatMemberEvent(
            chat = chat,
            date = date,
            status = status,
            oldStatus = oldStatus,
            memberUserId = user?.longOrNull("id") ?: 0L,
            memberIsBot = user?.booleanOrNull("is_bot") ?: false,
        )
    }

    private fun parseMessage(obj: JsonObject, isChannelPost: Boolean): TelegramMessage? {
        val chat = parseChat(obj.objOrNull("chat")) ?: return null
        val messageId = obj.longOrNull("message_id") ?: return null
        return TelegramMessage(
            chat = chat,
            messageId = messageId,
            date = obj.longOrNull("date") ?: 0L,
            isChannelPost = isChannelPost,
            audio = obj.objOrNull("audio")?.let { parseFileRef(it) },
            document = obj.objOrNull("document")?.let { parseFileRef(it) },
            caption = obj.stringOrNull("caption")?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseFileRef(obj: JsonObject): TelegramFileRef? {
        val fileId = obj.stringOrNull("file_id")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return TelegramFileRef(
            fileId = fileId,
            fileUniqueId = obj.stringOrNull("file_unique_id")?.trim().orEmpty(),
            fileSize = obj.longOrNull("file_size") ?: 0L,
            fileName = obj.stringOrNull("file_name")?.trim()?.takeIf { it.isNotBlank() },
            mimeType = obj.stringOrNull("mime_type")?.trim()?.takeIf { it.isNotBlank() },
            durationSeconds = obj.longOrNull("duration") ?: 0L,
            title = obj.stringOrNull("title")?.trim()?.takeIf { it.isNotBlank() },
            performer = obj.stringOrNull("performer")?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseChat(obj: JsonObject?): TelegramChat? {
        if (obj == null) return null
        val id = obj.longOrNull("id") ?: return null
        val type = obj.stringOrNull("type")?.trim().orEmpty()
        val username = obj.stringOrNull("username")?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        val title = obj.stringOrNull("title")?.trim().orEmpty()
        val firstName = obj.stringOrNull("first_name")?.trim().orEmpty()
        val lastName = obj.stringOrNull("last_name")?.trim().orEmpty()
        val fallback = listOf(firstName, lastName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { username?.let { "@$it" }.orEmpty() }
            .ifBlank { "Telegram chat" }
        return TelegramChat(
            id = id,
            type = type,
            title = title.ifBlank { fallback },
            username = username,
        )
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun JsonObject.longOrNull(key: String): Long? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.content.toLongOrNull()
    }

    private fun JsonObject.booleanOrNull(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.content.toBooleanStrictOrNull()
    }

    private fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject
}
