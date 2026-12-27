package com.muify.app.telegram

import com.muify.app.model.AppData
import com.muify.app.model.TelegramChatState
import com.muify.app.model.TelegramSyncState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramPersistenceTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    @Test
    fun `library json written before telegram support still deserializes`() {
        val legacy = """
            {
              "version": 1,
              "tracks": [],
              "playlists": [],
              "recentSearches": ["northwind"],
              "recentTrackIds": [],
              "settings": {"downloadOverWifiOnly": false, "downloadQuality": "normal"},
              "seeded": true,
              "artistProfiles": {},
              "albumProfiles": {},
              "enrichmentVersion": 1,
              "syncedFolders": []
            }
        """.trimIndent()
        val data = json.decodeFromString<AppData>(legacy)
        assertEquals(TelegramSyncState(), data.telegram)
        assertTrue(data.telegram.token.isEmpty())
        assertEquals(0L, data.telegram.lastUpdateId)
        assertTrue(data.telegram.chats.isEmpty())
        assertTrue(data.telegram.processedFiles.isEmpty())
        assertFalse(data.settings.downloadOverWifiOnly)
        assertEquals("northwind", data.recentSearches.single())
    }

    @Test
    fun `telegram state round trips through library json without losing fields`() {
        val state = TelegramSyncState(
            token = "123456789:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            botId = 777L,
            botUsername = "muify_bot",
            lastUpdateId = 12345L,
            chats = mapOf(
                "-1001234567890" to TelegramChatState(
                    chatId = -1001234567890L,
                    title = "Music Club",
                    type = "supergroup",
                    username = "musicclub",
                    joinedAt = 1_700_000_000L,
                    joinedAtConfirmed = true,
                    active = true,
                    lastMessageDate = 1_700_000_100L,
                ),
                "-1009" to TelegramChatState(
                    chatId = -1009L,
                    title = "Old chat",
                    type = "channel",
                    joinedAt = 1_700_000_000L,
                    joinedAtConfirmed = false,
                    active = false,
                ),
            ),
            processedFiles = listOf("file-unique-1", "chat:-1009:message:4"),
            lastSyncAt = 1_700_000_200_000L,
            lastSummary = "Imported 2 files to Telegram Files",
            lastError = "",
        )
        val original = AppData(telegram = state, seeded = true)
        val encoded = json.encodeToString(original)
        assertTrue(encoded.contains("\"telegram\""))
        assertTrue(encoded.contains(state.token))
        val decoded = json.decodeFromString<AppData>(encoded)
        assertEquals(state, decoded.telegram)
        assertEquals(original, decoded)
        assertEquals("musicclub", decoded.telegram.chats["-1001234567890"]!!.username)
        assertTrue(decoded.telegram.chats["-1001234567890"]!!.active)
        assertFalse(decoded.telegram.chats["-1009"]!!.active)
        assertFalse(decoded.telegram.chats["-1009"]!!.joinedAtConfirmed)
        assertEquals(listOf("file-unique-1", "chat:-1009:message:4"), decoded.telegram.processedFiles)
    }

    @Test
    fun `telegram state defaults are backward compatible when fields are missing`() {
        val partial = """
            {"version":1,"seeded":true,"telegram":{"token":"1:AAAAAAAAAAAAAAAAAAAA","lastUpdateId":9}}
        """.trimIndent()
        val data = json.decodeFromString<AppData>(partial)
        assertEquals("1:AAAAAAAAAAAAAAAAAAAA", data.telegram.token)
        assertEquals(9L, data.telegram.lastUpdateId)
        assertEquals(0L, data.telegram.botId)
        assertEquals(0L, data.telegram.lastSyncAt)
        assertTrue(data.telegram.chats.isEmpty())
        assertTrue(data.telegram.processedFiles.isEmpty())
    }
}
