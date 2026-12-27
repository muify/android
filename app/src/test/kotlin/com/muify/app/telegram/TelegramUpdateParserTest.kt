package com.muify.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramUpdateParserTest {
    @Test
    fun `parses audio message updates with chat and file metadata`() {
        val updates = TelegramUpdateParser.parseUpdates(
            """
            {"ok":true,"result":[{"update_id":101,"message":{
              "message_id":7,"date":1700000100,
              "chat":{"id":-1001234567890,"type":"supergroup","title":"Music Club","username":"musicclub"},
              "caption":"new track",
              "audio":{"file_id":"AUDIO1","file_unique_id":"UNIQ1","file_size":1234567,"duration":213,
                "title":"Song","performer":"Artist","file_name":"Artist - Song.mp3","mime_type":"audio/mpeg"}
            }}]}
            """.trimIndent(),
        )
        assertEquals(1, updates.size)
        val update = updates.single()
        assertEquals(101L, update.updateId)
        assertNull(update.chatMember)
        assertNotNull(update.message)
        val message = update.message!!
        assertEquals(7L, message.messageId)
        assertEquals(1700000100L, message.date)
        assertFalse(message.isChannelPost)
        assertEquals("new track", message.caption)
        assertEquals(-1001234567890L, message.chat.id)
        assertEquals("supergroup", message.chat.type)
        assertEquals("Music Club", message.chat.title)
        assertEquals("musicclub", message.chat.username)
        assertNotNull(message.audio)
        val audio = message.audio!!
        assertEquals("AUDIO1", audio.fileId)
        assertEquals("UNIQ1", audio.fileUniqueId)
        assertEquals(1234567L, audio.fileSize)
        assertEquals(213L, audio.durationSeconds)
        assertEquals("Song", audio.title)
        assertEquals("Artist", audio.performer)
        assertEquals("Artist - Song.mp3", audio.fileName)
        assertEquals("audio/mpeg", audio.mimeType)
        assertEquals("AUDIO1", TelegramFilePolicy.eligibleAudio(message)?.fileId)
        assertEquals("https://t.me/musicclub/7", TelegramLinks.messageUrl(message.chat, message.messageId))
        assertEquals("UNIQ1", TelegramDedupe.key(message, audio))
    }

    @Test
    fun `accepts audio documents and rejects non-audio documents`() {
        val updates = TelegramUpdateParser.parseUpdates(
            """
            {"ok":true,"result":[
              {"update_id":1,"message":{"message_id":1,"date":1700000000,
                "chat":{"id":-1001,"type":"channel","title":"Uploads"},
                "document":{"file_id":"DOC1","file_unique_id":"DU1","file_size":1000,"file_name":"Track.FLAC","mime_type":"audio/flac"}}},
              {"update_id":2,"message":{"message_id":2,"date":1700000001,
                "chat":{"id":-1001,"type":"channel","title":"Uploads"},
                "document":{"file_id":"PDF1","file_unique_id":"PU1","file_size":500,"file_name":"notes.pdf","mime_type":"application/pdf"}}},
              {"update_id":3,"message":{"message_id":3,"date":1700000002,
                "chat":{"id":-1001,"type":"channel","title":"Uploads"},
                "document":{"file_id":"OGG1","file_unique_id":"OU1","file_size":900,"file_name":"voice.ogg"}}}
            ]}
            """.trimIndent(),
        )
        assertEquals(3, updates.size)
        val audioDoc = updates[0].message!!
        val nonAudioDoc = updates[1].message!!
        val extOnlyDoc = updates[2].message!!
        assertEquals("DOC1", TelegramFilePolicy.eligibleAudio(audioDoc)?.fileId)
        assertNull(TelegramFilePolicy.eligibleAudio(nonAudioDoc))
        assertEquals("OGG1", TelegramFilePolicy.eligibleAudio(extOnlyDoc)?.fileId)
        assertEquals("PDF1", nonAudioDoc.document?.fileId)
    }

    @Test
    fun `parses channel_post updates and builds private channel links`() {
        val updates = TelegramUpdateParser.parseUpdates(
            """
            {"ok":true,"result":[{"update_id":55,"channel_post":{
              "message_id":42,"date":1700000200,
              "chat":{"id":-1001234567890,"type":"channel","title":"Private Channel"},
              "audio":{"file_id":"A1","file_unique_id":"U1","file_size":2048,"duration":120,"mime_type":"audio/mpeg"}
            }}]}
            """.trimIndent(),
        )
        val message = updates.single().message!!
        assertTrue(message.isChannelPost)
        assertEquals("Private Channel", message.chat.title)
        assertNull(message.chat.username)
        assertEquals("https://t.me/c/1234567890/42", TelegramLinks.messageUrl(message.chat, message.messageId))
    }

    @Test
    fun `parses my_chat_member join and leave events`() {
        val updates = TelegramUpdateParser.parseUpdates(
            """
            {"ok":true,"result":[
              {"update_id":1,"my_chat_member":{
                "chat":{"id":-100555,"type":"channel","title":"Archive"},
                "from":{"id":99,"is_bot":false,"first_name":"Owner"},
                "date":1700000000,
                "old_chat_member":{"status":"left","user":{"id":777,"is_bot":true,"first_name":"Muify"}},
                "new_chat_member":{"status":"administrator","user":{"id":777,"is_bot":true,"first_name":"Muify"}}
              }},
              {"update_id":2,"my_chat_member":{
                "chat":{"id":-100555,"type":"channel","title":"Archive"},
                "date":1700000500,
                "old_chat_member":{"status":"administrator","user":{"id":777,"is_bot":true}},
                "new_chat_member":{"status":"left","user":{"id":777,"is_bot":true}}
              }}
            ]}
            """.trimIndent(),
        )
        assertEquals(2, updates.size)
        val join = updates[0].chatMember!!
        assertEquals(-100555L, join.chat.id)
        assertEquals("Archive", join.chat.title)
        assertEquals(1700000000L, join.date)
        assertEquals(TelegramChatMemberStatus.JOINED, join.status)
        assertEquals(TelegramChatMemberStatus.LEFT, join.oldStatus)
        assertEquals(777L, join.memberUserId)
        assertTrue(join.memberIsBot)
        assertNull(updates[0].message)

        val leave = updates[1].chatMember!!
        assertEquals(TelegramChatMemberStatus.LEFT, leave.status)
        assertEquals(TelegramChatMemberStatus.JOINED, leave.oldStatus)
        assertEquals(777L, leave.memberUserId)
        assertTrue(leave.memberIsBot)
    }

    @Test
    fun `restricted member status depends on is_member flag`() {
        fun parse(isMember: Boolean): TelegramChatMemberStatus {
            val updates = TelegramUpdateParser.parseUpdates(
                """
                {"ok":true,"result":[{"update_id":1,"my_chat_member":{
                  "chat":{"id":-100,"type":"group","title":"G"},
                  "date":10,
                  "new_chat_member":{"status":"restricted","is_member":$isMember,"user":{"id":5,"is_bot":true}}
                }}]}
                """.trimIndent(),
            )
            return updates.single().chatMember!!.status
        }
        assertEquals(TelegramChatMemberStatus.JOINED, parse(true))
        assertEquals(TelegramChatMemberStatus.LEFT, parse(false))
    }

    @Test
    fun `keeps unknown update types so the cursor can advance past them`() {
        val updates = TelegramUpdateParser.parseUpdates(
            """{"ok":true,"result":[{"update_id":9,"edited_message":{"message_id":1}}]}""",
        )
        assertEquals(1, updates.size)
        assertEquals(9L, updates.single().updateId)
        assertNull(updates.single().message)
        assertNull(updates.single().chatMember)
    }

    @Test
    fun `parses getMe and getFile results`() {
        val bot = TelegramUpdateParser.parseBotInfo(
            """{"ok":true,"result":{"id":777,"is_bot":true,"first_name":"Muify","username":"muify_bot"}}""",
        )
        assertEquals(777L, bot.id)
        assertEquals("muify_bot", bot.username)
        assertEquals("Muify", bot.firstName)
        assertTrue(bot.isBot)

        val file = TelegramUpdateParser.parseFile(
            """{"ok":true,"result":{"file_id":"A","file_unique_id":"U","file_size":123,"file_path":"music/file_1.mp3"}}""",
        )
        assertEquals("A", file.fileId)
        assertEquals("U", file.fileUniqueId)
        assertEquals(123L, file.fileSize)
        assertEquals("music/file_1.mp3", file.filePath)
    }

    @Test
    fun `maps telegram API errors to safe exceptions`() {
        fun errorFor(json: String, httpCode: Int = 400): TelegramApiException {
            try {
                TelegramUpdateParser.parseUpdates(json, httpCode = httpCode)
            } catch (error: TelegramApiException) {
                return error
            }
            throw AssertionError("Expected TelegramApiException")
        }

        val unauthorized = errorFor("""{"ok":false,"error_code":401,"description":"Unauthorized"}""", 401)
        assertEquals(TelegramErrorReason.INVALID_TOKEN, unauthorized.reason)
        assertTrue(unauthorized.message!!.contains("token"))

        val webhook = errorFor(
            """{"ok":false,"error_code":409,"description":"Conflict: can't use getUpdates method while webhook is active; use deleteWebhook to delete the webhook first"}""",
            409,
        )
        assertEquals(TelegramErrorReason.WEBHOOK_ACTIVE, webhook.reason)
        assertTrue(webhook.message!!.contains("webhook"))

        val polling = errorFor(
            """{"ok":false,"error_code":409,"description":"Conflict: terminated by other getUpdates request; make sure that only one bot instance is running"}""",
            409,
        )
        assertEquals(TelegramErrorReason.POLLING_CONFLICT, polling.reason)

        val rateLimited = errorFor(
            """{"ok":false,"error_code":429,"description":"Too Many Requests: retry after 7","parameters":{"retry_after":7}}""",
            429,
        )
        assertEquals(TelegramErrorReason.RATE_LIMITED, rateLimited.reason)
        assertEquals(7, rateLimited.retryAfterSeconds)
        assertTrue(rateLimited.message!!.contains("7s"))

        val tooBig = try {
            TelegramUpdateParser.parseFile(
                """{"ok":false,"error_code":400,"description":"Bad Request: file is too big"}""",
                httpCode = 400,
            )
            throw AssertionError("Expected TelegramApiException")
        } catch (error: TelegramApiException) {
            error
        }
        assertEquals(TelegramErrorReason.TOO_LARGE, tooBig.reason)
        assertTrue(tooBig.message!!.contains("20 MB"))

        val malformed = errorFor("not json", httpCode = 200)
        assertEquals(TelegramErrorReason.MALFORMED, malformed.reason)

        val nonJsonUnauthorized = errorFor("<html>Unauthorized</html>", httpCode = 401)
        assertEquals(TelegramErrorReason.INVALID_TOKEN, nonJsonUnauthorized.reason)
    }
}
