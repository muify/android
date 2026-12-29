package com.muify.app.i18n

import com.muify.app.cloud.CloudCatalog
import com.muify.app.cloud.CloudMerge
import com.muify.app.data.applySyncStateJson
import com.muify.app.data.encodeSyncStateJson
import com.muify.app.model.AppData
import com.muify.app.model.Playlist
import com.muify.app.model.Settings
import com.muify.app.model.normalized
import com.muify.app.model.patched
import com.muify.app.model.withLanguageFrom
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLocalizationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private fun allSettings(language: String = "en") = Settings(
        language = language,
        downloadOverWifiOnly = false,
        downloadQuality = "very_high",
        gaplessPlayback = false,
        losslessAudio = false,
        normalizeVolume = true,
        autoplaySimilar = true,
        includeRestrictedLicenses = true,
        autoEnrichOnImport = false,
        torrentsEnabled = true,
        lastOpenedAt = 1_700_000_000_123L,
        debugLoggingEnabled = true,
    )

    @Test
    fun `default settings language is Persian`() {
        assertEquals("fa", Settings().language)
        assertEquals("fa", AppData().settings.language)
    }

    @Test
    fun `legacy settings json without language deserializes to Persian`() {
        val legacy = """
            {
              "downloadOverWifiOnly": false,
              "downloadQuality": "normal",
              "losslessAudio": false
            }
        """.trimIndent()
        val decoded = json.decodeFromString<Settings>(legacy)
        assertEquals("fa", decoded.language)
        assertFalse(decoded.downloadOverWifiOnly)
        assertFalse(decoded.losslessAudio)
        assertEquals("normal", decoded.downloadQuality)
        assertTrue(decoded.gaplessPlayback)
    }

    @Test
    fun `legacy library json without language deserializes to Persian`() {
        val legacy = """
            {
              "version": 1,
              "settings": {"downloadOverWifiOnly": false, "torrentsEnabled": true},
              "playlists": [{"id": "pl-1", "name": "Old"}]
            }
        """.trimIndent()
        val decoded = json.decodeFromString<AppData>(legacy)
        assertEquals("fa", decoded.settings.language)
        assertFalse(decoded.settings.downloadOverWifiOnly)
        assertTrue(decoded.settings.torrentsEnabled)
        assertEquals("Old", decoded.playlists.single().name)
    }

    @Test
    fun `unknown or malformed language sanitizes to Persian`() {
        assertEquals("fa", Settings(language = "de").normalized().language)
        assertEquals("fa", Settings(language = "").normalized().language)
        assertEquals("en", Settings(language = "EN-us").normalized().language)
        assertEquals("fa", Settings(language = "fa-IR").normalized().language)
        val malformed = Settings(language = "garble")
        assertEquals("fa", malformed.patched { it.copy(downloadOverWifiOnly = !it.downloadOverWifiOnly) }.language)
    }

    @Test
    fun `language and every other setting survive json save and restore`() {
        val settings = allSettings("en")
        val encoded = json.encodeToString(settings)
        val decoded = json.decodeFromString<Settings>(encoded)
        assertEquals(settings, decoded)
        assertEquals("en", decoded.language)
    }

    @Test
    fun `backup appdata json round trip preserves language and all settings`() {
        val data = AppData(
            settings = allSettings("en"),
            playlists = listOf(Playlist(id = "pl-1", name = "Road trip")),
        )
        val restored = json.decodeFromString<AppData>(json.encodeToString(data))
        assertEquals(allSettings("en"), restored.settings)
        assertEquals("pl-1", restored.playlists.single().id)
    }

    @Test
    fun `partial settings update preserves language and every other field`() {
        val base = allSettings("en")
        val updated = base.patched { it.copy(gaplessPlayback = true) }
        assertEquals("en", updated.language)
        assertEquals(base.copy(gaplessPlayback = true), updated)
        assertEquals(1_700_000_000_123L, updated.lastOpenedAt)
        assertTrue(updated.torrentsEnabled)
        assertEquals("very_high", updated.downloadQuality)
    }

    @Test
    fun `partial update of a Persian library keeps Persian`() {
        val base = allSettings("fa")
        val updated = base.patched { it.copy(debugLoggingEnabled = false) }
        assertEquals("fa", updated.language)
        assertEquals(base.copy(debugLoggingEnabled = false), updated)
    }

    @Test
    fun `withLanguageFrom only changes the language`() {
        val base = allSettings("fa")
        val changed = base.withLanguageFrom(base.copy(language = "en", downloadQuality = "normal"))
        assertEquals("en", changed.language)
        assertEquals(base.copy(language = "en"), changed)
    }

    @Test
    fun `cloud merge keeps settings including language untouched`() {
        val settings = allSettings("en")
        val data = AppData(
            settings = settings,
            playlists = listOf(Playlist(id = "pl-1", name = "Local")),
        )
        val result = CloudMerge.merge(data, CloudCatalog(), now = 42L)
        assertEquals(settings, result.appData.settings)
        assertEquals("en", result.appData.settings.language)
        assertEquals(listOf("pl-1"), result.appData.playlists.map { it.id })
    }

    @Test
    fun `sync state sidecar round trip preserves settings`() {
        val settings = allSettings("en")
        val data = AppData(settings = settings)
        val encoded = encodeSyncStateJson(json, data)
        val applied = applySyncStateJson(json, AppData(settings = settings), encoded)
        assertEquals(settings, applied.settings)
        assertEquals("en", applied.settings.language)
    }
}
