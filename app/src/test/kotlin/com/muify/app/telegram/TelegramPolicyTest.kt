package com.muify.app.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class TelegramPolicyTest {
    private val validToken = "123456789:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    @Test
    fun `server URL normalization accepts local Bot API servers and rejects invalid input`() {
        assertEquals("", TelegramServer.normalizeBaseUrl(""))
        assertEquals("", TelegramServer.normalizeBaseUrl("   "))
        assertEquals("", TelegramServer.normalizeBaseUrl("https://api.telegram.org"))
        assertEquals("", TelegramServer.normalizeBaseUrl("https://api.telegram.org/"))
        assertEquals("http://192.168.1.10:8081", TelegramServer.normalizeBaseUrl(" http://192.168.1.10:8081/ "))
        assertEquals("https://bot.example.com/telegram", TelegramServer.normalizeBaseUrl("https://bot.example.com/telegram/"))
        assertEquals("http://[::1]:8081", TelegramServer.normalizeBaseUrl("http://[::1]:8081"))

        assertNull(TelegramServer.normalizeBaseUrl("ftp://192.168.1.10:8081"))
        assertNull(TelegramServer.normalizeBaseUrl("192.168.1.10:8081"))
        assertNull(TelegramServer.normalizeBaseUrl("http://user:pass@192.168.1.10:8081"))
        assertNull(TelegramServer.normalizeBaseUrl("http://192.168.1.10:8081?x=1"))
        assertNull(TelegramServer.normalizeBaseUrl("http://192.168.1.10:8081#frag"))
        assertNull(TelegramServer.normalizeBaseUrl("http://192.168.1.10:99999"))
        assertNull(TelegramServer.normalizeBaseUrl("http://"))
        assertNull(TelegramServer.normalizeBaseUrl("http://host with space:8081"))
        assertNull(TelegramServer.normalizeBaseUrl("https://api.telegram.org/file"))

        assertFalse(TelegramServer.isLocal(""))
        assertTrue(TelegramServer.isLocal("http://192.168.1.10:8081"))
        assertEquals(TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES, TelegramServer.maxDownloadBytes(""))
        assertEquals(TelegramServer.MAX_LOCAL_DOWNLOAD_BYTES, TelegramServer.maxDownloadBytes("http://192.168.1.10:8081"))
        assertEquals(TelegramBotClient.API_BASE_URL, TelegramServer.apiBaseUrl(""))
        assertEquals(TelegramBotClient.FILE_BASE_URL, TelegramServer.fileBaseUrl(""))
        assertEquals("http://192.168.1.10:8081", TelegramServer.apiBaseUrl("http://192.168.1.10:8081/"))
        assertEquals("http://192.168.1.10:8081/file", TelegramServer.fileBaseUrl("http://192.168.1.10:8081/"))
    }

    @Test
    fun `token validation accepts BotFather format and trims outer whitespace`() {
        assertEquals(validToken, TelegramToken.normalize(validToken))
        assertEquals(validToken, TelegramToken.normalize("  $validToken\n"))
        assertTrue(TelegramToken.isValid(validToken))
        assertTrue(TelegramToken.isValid("1:${"a".repeat(20)}"))

        assertFalse(TelegramToken.isValid(""))
        assertFalse(TelegramToken.isValid("   "))
        assertFalse(TelegramToken.isValid("123456789"))
        assertFalse(TelegramToken.isValid("abc:$validToken"))
        assertFalse(TelegramToken.isValid("123456789:short"))
        assertFalse(TelegramToken.isValid("123456789:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA!"))
        assertFalse(TelegramToken.isValid("123456789:AAAAAAAAAAAAAAAAAAAAAAAAAAAA AAAAAAA"))
        assertFalse(TelegramToken.isValid("${"1".repeat(21)}:${"a".repeat(20)}"))
        assertFalse(TelegramToken.isValid("$validToken extra"))
    }

    @Test
    fun `token error messages never echo the rejected input`() {
        val secretish = "not-a-real-token-SECRET-VALUE"
        val message = TelegramToken.invalidFormatMessage(secretish)
        assertTrue(message.isNotBlank())
        assertFalse(message.contains(secretish))
        assertFalse(message.contains("SECRET"))
        assertTrue(TelegramToken.invalidFormatMessage("").contains("token"))
    }

    @Test
    fun `audio attachments are accepted and documents only when audio`() {
        val audio = TelegramFileRef(fileId = "a", fileUniqueId = "u", fileName = "track.bin", mimeType = "application/octet-stream")
        val audioMessage = TelegramMessage(chat = TelegramChat(-1, "channel", "C"), messageId = 1, date = 10, audio = audio)
        assertEquals("a", TelegramFilePolicy.eligibleAudio(audioMessage)?.fileId)

        fun doc(fileName: String?, mime: String?): TelegramFileRef =
            TelegramFileRef(fileId = "d", fileUniqueId = "du", fileName = fileName, mimeType = mime)
        fun eligible(fileName: String?, mime: String?): Boolean =
            TelegramFilePolicy.eligibleAudio(
                TelegramMessage(chat = TelegramChat(-1, "channel", "C"), messageId = 2, date = 10, document = doc(fileName, mime)),
            ) != null

        assertTrue(eligible("track.bin", "audio/mpeg"))
        assertTrue(eligible(null, "audio/flac"))
        assertTrue(eligible(null, "AUDIO/OGG; charset=utf-8"))
        assertTrue(eligible(null, "audio/x-ms-wma"))
        listOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "webm", "wma").forEach { ext ->
            assertTrue("expected .$ext to count as audio", eligible("Track.${ext.uppercase()}", "application/octet-stream"))
            assertTrue("expected .$ext to count as audio without mime", eligible("Track.$ext", null))
        }
        assertFalse(eligible("notes.pdf", "application/pdf"))
        assertFalse(eligible("clip.mp4", "video/mp4"))
        assertFalse(eligible("cover.jpg", "image/jpeg"))
        assertFalse(eligible("playlist.m3u", "application/octet-stream"))
        assertFalse(eligible(null, "application/octet-stream"))
        assertFalse(eligible(null, null))
    }

    @Test
    fun `cloud limit is strictly above 20 MB`() {
        assertFalse(TelegramFilePolicy.exceedsCloudLimit(0L))
        assertFalse(TelegramFilePolicy.exceedsCloudLimit(TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES))
        assertTrue(TelegramFilePolicy.exceedsCloudLimit(TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES + 1L))
        assertEquals(20L * 1024L * 1024L, TelegramFilePolicy.MAX_CLOUD_DOWNLOAD_BYTES)
    }

    @Test
    fun `message links cover public channels private supergroups and unsupported chats`() {
        assertEquals(
            "https://t.me/musicclub/42",
            TelegramLinks.messageUrl(TelegramChat(-1001, "supergroup", "Club", "musicclub"), 42),
        )
        assertEquals(
            "https://t.me/musicclub/42",
            TelegramLinks.messageUrl(TelegramChat(-1001, "supergroup", "Club", "@musicclub"), 42),
        )
        assertEquals(
            "https://t.me/c/1234567890/7",
            TelegramLinks.messageUrl(TelegramChat(-1001234567890, "supergroup", "Private"), 7),
        )
        assertEquals(
            "https://t.me/c/1234567890/7",
            TelegramLinks.messageUrl(TelegramChat(-1001234567890, "channel", "Private channel"), 7),
        )
        assertEquals(
            "https://t.me/c/999/3",
            TelegramLinks.messageUrl(TelegramChat(-100999, "channel", "Small"), 3),
        )
        assertNull(TelegramLinks.messageUrl(TelegramChat(-123456789, "group", "Basic group"), 3))
        assertNull(TelegramLinks.messageUrl(TelegramChat(12345, "private", "Alice"), 3))
        assertNull(TelegramLinks.messageUrl(TelegramChat(-1001, "channel", "C", "club"), 0))
    }

    @Test
    fun `dedupe prefers file_unique_id and falls back to chat and message`() {
        val message = TelegramMessage(
            chat = TelegramChat(-1001, "channel", "C"),
            messageId = 55,
            date = 10,
            audio = TelegramFileRef(fileId = "f", fileUniqueId = "UNIQUE-1"),
        )
        assertEquals("UNIQUE-1", TelegramDedupe.key(message, message.audio!!))

        val noUnique = message.copy(
            chat = message.chat.copy(id = -1009),
            audio = message.audio!!.copy(fileUniqueId = "  "),
        )
        assertEquals("chat:-1009:message:55", TelegramDedupe.key(noUnique, noUnique.audio!!))
    }

    @Test
    fun `file names are sanitized and get a usable extension`() {
        fun name(fileName: String?, title: String? = null, mime: String? = null, remote: String? = null): String =
            TelegramFileNames.safeDisplayName(
                TelegramFileRef(fileId = "f", fileUniqueId = "u", fileName = fileName, title = title, mimeType = mime),
                remotePath = remote,
            )

        assertEquals("Artist - Song.flac", name("Artist - Song.FLAC"))
        assertEquals("voice.ogg", name("voice.oga"))
        assertEquals("song.mp3", name("song.MP3"))
        assertEquals("evil.mp3", name("../evil.mp3"))
        assertEquals("song.mp3", name("..\\evil\\song.mp3"))
        assertEquals("weird.mp3", name("weird<>:\"|?*.mp3"))
        assertEquals("song.flac", name("song", mime = "audio/flac"))
        assertEquals("My Song.mp3", name(null, title = "My Song"))
        assertEquals("abc.m4a", name(null, remote = "music/abc.m4a"))
        assertEquals("remote.flac", name(null, remote = "music/remote.flac"))
        assertEquals("telegram-audio.ogg", name(null, mime = "audio/opus"))
        assertEquals("telegram-audio.mp3", name(null, remote = null))
        assertEquals("telegram-audio.wav", name(null, mime = "audio/x-wav"))
        assertFalse(name("bad\u0000name.mp3").contains('\u0000'))
    }

    @Test
    fun `maps telegram error codes to clear reasons and messages`() {
        fun mapped(code: Int, description: String? = null, retryAfter: Int? = null): TelegramApiException =
            TelegramErrors.fromTelegram(code, description, retryAfter)

        assertEquals(TelegramErrorReason.INVALID_TOKEN, mapped(401, "Unauthorized").reason)
        assertTrue(mapped(401, "Unauthorized").message!!.contains("token"))

        val webhook = mapped(409, "Conflict: can't use getUpdates method while webhook is active")
        assertEquals(TelegramErrorReason.WEBHOOK_ACTIVE, webhook.reason)
        assertTrue(webhook.message!!.contains("webhook"))

        val polling = mapped(409, "Conflict: terminated by other getUpdates request")
        assertEquals(TelegramErrorReason.POLLING_CONFLICT, polling.reason)

        val limited = mapped(429, "Too Many Requests: retry after 12", retryAfter = 12)
        assertEquals(TelegramErrorReason.RATE_LIMITED, limited.reason)
        assertEquals(12, limited.retryAfterSeconds)
        assertTrue(limited.message!!.contains("12s"))
        assertTrue(mapped(429).message!!.contains("moment"))

        assertEquals(TelegramErrorReason.TOO_LARGE, mapped(400, "Bad Request: file is too big").reason)
        assertEquals(TelegramErrorReason.TOO_LARGE, mapped(413, "Payload Too Large").reason)
        assertTrue(TelegramErrors.tooLarge().message!!.contains("20 MB"))

        val badRequest = mapped(400, "Bad Request:   chat   not found")
        assertEquals(TelegramErrorReason.BAD_REQUEST, badRequest.reason)
        assertEquals("Bad Request: chat not found", badRequest.message)

        assertEquals(TelegramErrorReason.BAD_REQUEST, mapped(403, "").reason)
        assertTrue(mapped(403, "").message!!.contains("permission"))
        assertEquals(TelegramErrorReason.BAD_REQUEST, mapped(404, "Not Found").reason)
        assertTrue(mapped(404, "Not Found").message!!.contains("find"))

        val server = mapped(502, "Bad Gateway")
        assertEquals(TelegramErrorReason.SERVER, server.reason)
        assertTrue(server.message!!.contains("502"))

        val other = mapped(418, "I'm a teapot")
        assertEquals(TelegramErrorReason.OTHER, other.reason)
        assertTrue(other.message!!.contains("418"))
        assertEquals("Telegram request failed (error 418).", mapped(418).message)
    }

    @Test
    fun `network errors never leak URLs or tokens from exception messages`() {
        val timeout = TelegramErrors.network(SocketTimeoutException("read timed out https://api.telegram.org/bot123:SECRET/getMe"))
        assertEquals(TelegramErrorReason.NETWORK, timeout.reason)
        assertTrue(timeout.message!!.contains("timed out"))
        assertFalse(timeout.message!!.contains("SECRET"))
        assertFalse(timeout.message!!.contains("api.telegram.org"))

        val io = TelegramErrors.network(IOException("Failed to connect to https://api.telegram.org/bot123:SECRET/getMe"))
        assertEquals(TelegramErrorReason.NETWORK, io.reason)
        assertTrue(io.message!!.contains("Couldn't reach Telegram"))
        assertFalse(io.message!!.contains("SECRET"))
        assertFalse(io.message!!.contains("api.telegram.org"))

        val malformed = TelegramErrors.malformed()
        assertEquals(TelegramErrorReason.MALFORMED, malformed.reason)
        assertTrue(malformed.message!!.contains("couldn't read"))
    }
}
