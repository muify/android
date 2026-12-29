package com.muify.app.update

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePersistenceTest {
    @Test
    fun `update info survives serialization for cold-start restore`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val info = UpdateInfo(
            version = "1.2.1",
            tagName = "v1.2.1",
            title = "Muify 1.2.1",
            notes = "Update prompts and fixes",
            releaseUrl = "https://github.com/muify/android/releases/tag/v1.2.1",
            apkName = "muify-universal-v1.2.1.apk",
            apkUrl = "https://github.com/muify/android/releases/download/v1.2.1/muify-universal-v1.2.1.apk",
            apkSizeBytes = 89_000_000L,
            publishedAt = "2026-12-29T00:00:00Z",
        )

        val encoded = json.encodeToString(UpdateInfo.serializer(), info)
        val decoded = json.decodeFromString(UpdateInfo.serializer(), encoded)

        assertEquals(info, decoded)
    }

    @Test
    fun `automatic checks respect the daily interval and failed-attempt backoff`() {
        val now = 1_800_000_000_000L
        val day = UpdateManager.DEFAULT_CHECK_INTERVAL_MS
        val retry = UpdateCheckPolicy.FAILURE_RETRY_INTERVAL_MS

        assertTrue(UpdateCheckPolicy.isAutomaticCheckDue(now, 0L, 0L, day))
        assertFalse(UpdateCheckPolicy.isAutomaticCheckDue(now, now - 1_000L, now - 1_000L, day))
        assertTrue(UpdateCheckPolicy.isAutomaticCheckDue(now, now - day, now - day, day))
        // Failed automatic attempts retry after the shorter backoff instead of a full day.
        assertFalse(UpdateCheckPolicy.isAutomaticCheckDue(now, now - day, now - retry + 1L, day))
        assertTrue(UpdateCheckPolicy.isAutomaticCheckDue(now, now - day, now - retry, day))
        // A clock that moved backwards does not suppress checks forever.
        assertTrue(UpdateCheckPolicy.isAutomaticCheckDue(now, now + 60_000L, now + 60_000L, day))
    }
}
