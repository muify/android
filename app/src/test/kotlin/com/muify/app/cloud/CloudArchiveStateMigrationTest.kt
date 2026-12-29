package com.muify.app.cloud

import com.muify.app.data.applySyncStateJson
import com.muify.app.data.encodeSyncStateJson
import com.muify.app.data.extractLegacyCloudToken
import com.muify.app.model.AppData
import com.muify.app.model.CloudArchiveState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudArchiveStateMigrationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    @Test
    fun `legacy pendingCloudTrackIds in sync state json migrates into pendingOfflineDownloadIds`() {
        val legacy = """
            {
              "cloud": {
                "baseUrl": "https://cloud.example",
                "token": "test-token",
                "enabled": true,
                "pendingCloudTrackIds": ["t-1"]
              }
            }
        """.trimIndent()
        val applied = applySyncStateJson(json, AppData(), legacy)
        assertEquals(listOf("t-1"), applied.cloud.pendingOfflineDownloadIds)
        assertTrue(applied.cloud.pendingCloudTrackIds.isEmpty())
        assertTrue(applied.cloud.pendingStatusTrackIds.isEmpty())
        assertEquals("https://cloud.example", applied.cloud.baseUrl)
        // Legacy plaintext token is no longer decoded into state; it is migrated to secure storage.
        assertEquals("", applied.cloud.token)
        assertEquals("test-token", extractLegacyCloudToken(legacy))
    }

    @Test
    fun `legacy pending ids decoded from library json migrate idempotently`() {
        val legacy = """
            {
              "version": 1,
              "tracks": [
                {"id":"tr-1","title":"Old Song","audioPath":"audio/old.mp3","source":"import"}
              ],
              "cloud": {"pendingCloudTrackIds": ["t-1"]}
            }
        """.trimIndent()
        val decoded = json.decodeFromString<AppData>(legacy)
        assertEquals(listOf("t-1"), decoded.cloud.pendingCloudTrackIds)
        val migrated = decoded.copy(cloud = decoded.cloud.migrated())
        assertEquals(listOf("t-1"), migrated.cloud.pendingOfflineDownloadIds)
        assertTrue(migrated.cloud.pendingCloudTrackIds.isEmpty())
        assertEquals(migrated.cloud, migrated.cloud.migrated())

        val track = migrated.tracks.single()
        assertEquals("", track.cloudAudioStatus)
        assertNull(track.cloudSha256)
        assertEquals(0L, track.cloudSizeBytes)
        assertEquals(0L, track.cloudDownloadedAt)
        assertNull(track.cloudContentType)
    }

    @Test
    fun `migration merges existing offline ids and deduplicates`() {
        val legacy = CloudArchiveState(
            pendingOfflineDownloadIds = listOf("t-2", "t-3"),
            pendingCloudTrackIds = listOf("t-1", "t-2", "t-1"),
        )
        val migrated = legacy.migrated()
        assertEquals(listOf("t-2", "t-3", "t-1"), migrated.pendingOfflineDownloadIds)
        assertTrue(migrated.pendingCloudTrackIds.isEmpty())
        assertEquals(migrated, migrated.migrated())
    }

    @Test
    fun `encoding sync state persists the legacy pending field empty`() {
        val legacy = CloudArchiveState(
            token = "test-token",
            pendingCloudTrackIds = listOf("t-1"),
        )
        val encoded = encodeSyncStateJson(json, AppData(cloud = legacy))
        assertTrue(!encoded.contains("test-token"))
        val cloudJson = json.parseToJsonElement(encoded).jsonObject.getValue("cloud").jsonObject
        assertTrue(!cloudJson.containsKey("token"))
        assertTrue(cloudJson.getValue("pendingCloudTrackIds").jsonArray.isEmpty())
        assertEquals(
            listOf("t-1"),
            cloudJson.getValue("pendingOfflineDownloadIds").jsonArray.map { it.jsonPrimitive.content },
        )
        assertTrue(cloudJson.getValue("pendingStatusTrackIds").jsonArray.isEmpty())
    }
}
