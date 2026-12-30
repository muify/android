package com.muify.app.cloud

import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncDefaultsTest {
    @Test
    fun `cloud is enabled by default once configured and incremental sync starts from zero`() {
        val cloud = CloudArchiveState()
        assertTrue(cloud.enabled)
        assertEquals(0L, cloud.lastCatalogSyncAt)
        assertEquals("", cloud.token)
        assertEquals(com.muify.app.model.DEFAULT_CLOUD_BASE_URL, cloud.baseUrl)
        assertTrue(cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(cloud.pendingCloudTrackIds.isEmpty())
    }

    @Test
    fun `torrents stay disabled by default while the setting remains available`() {
        val settings = Settings()
        assertFalse(settings.torrentsEnabled)
        assertTrue(settings.copy(torrentsEnabled = true).torrentsEnabled)
    }

    @Test
    fun `debug logging is off by default`() {
        val settings = Settings()
        assertFalse(settings.debugLoggingEnabled)
        assertTrue(settings.copy(debugLoggingEnabled = true).debugLoggingEnabled)
    }
}
