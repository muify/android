package com.muify.app.cloud

import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CloudPlaybackTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun track(
        id: String = "local-1",
        cloudTrackId: String? = "tr-0123456789abcdef",
        available: Boolean = true,
        sha256: String? = "abc123",
        sizeBytes: Long = 1234L,
        downloadedAt: Long = 1_700_000_000_000L,
    ) = Track(
        id = id,
        title = "Song",
        cloudTrackId = cloudTrackId,
        cloudAudioAvailable = available,
        cloudSha256 = sha256,
        cloudSizeBytes = sizeBytes,
        cloudDownloadedAt = downloadedAt,
    )

    private fun cloud(
        baseUrl: String = "https://cloud.example.com",
        token: String = "secret-token",
        enabled: Boolean = true,
    ) = CloudArchiveState(baseUrl = baseUrl, token = token, enabled = enabled)

    // ---------------------------------------------------------------------------------------------
    // streamUrl / isStreamable
    // ---------------------------------------------------------------------------------------------

    @Test
    fun streamUrlBuildsDefaultAudioPath() {
        val url = CloudPlayback.streamUrl(track(), cloud())
        assertEquals(
            "https://cloud.example.com/v1/tracks/tr-0123456789abcdef/audio",
            url,
        )
        assertTrue(CloudPlayback.isStreamable(track(), cloud()))
    }

    @Test
    fun streamUrlNormalizesBaseUrl() {
        assertEquals(
            "https://cloud.example.com/muify/v1/tracks/tr-0123456789abcdef/audio",
            CloudPlayback.streamUrl(
                track(),
                cloud(baseUrl = "  https://cloud.example.com/muify/  "),
            ),
        )
        assertEquals(
            "https://cloud.example.com/v1/tracks/tr-0123456789abcdef/audio",
            CloudPlayback.streamUrl(
                track(),
                cloud(baseUrl = "https://cloud.example.com/?ignored=1#fragment"),
            ),
        )
        assertEquals(
            "http://127.0.0.1:8080/v1/tracks/tr-0123456789abcdef/audio",
            CloudPlayback.streamUrl(track(), cloud(baseUrl = "http://127.0.0.1:8080")),
        )
    }

    @Test
    fun streamUrlGatesOnCloudEnabled() {
        assertNull(CloudPlayback.streamUrl(track(), cloud(enabled = false)))
        assertFalse(CloudPlayback.isStreamable(track(), cloud(enabled = false)))
    }

    @Test
    fun streamUrlGatesOnToken() {
        assertNull(CloudPlayback.streamUrl(track(), cloud(token = "")))
        assertNull(CloudPlayback.streamUrl(track(), cloud(token = "   ")))
        assertFalse(CloudPlayback.isStreamable(track(), cloud(token = "")))
    }

    @Test
    fun streamUrlGatesOnBaseUrl() {
        assertNull(CloudPlayback.streamUrl(track(), cloud(baseUrl = "")))
        assertNull(CloudPlayback.streamUrl(track(), cloud(baseUrl = "not a url")))
        assertNull(CloudPlayback.streamUrl(track(), cloud(baseUrl = "ftp://cloud.example.com")))
        assertNull(
            CloudPlayback.streamUrl(
                track(),
                cloud(baseUrl = "https://user:pass@cloud.example.com"),
            ),
        )
    }

    @Test
    fun streamUrlGatesOnCloudTrackId() {
        assertNull(CloudPlayback.streamUrl(track(cloudTrackId = null), cloud()))
        assertNull(CloudPlayback.streamUrl(track(cloudTrackId = ""), cloud()))
        assertNull(CloudPlayback.streamUrl(track(cloudTrackId = "   "), cloud()))
        assertFalse(CloudPlayback.isStreamable(track(cloudTrackId = null), cloud()))
    }

    @Test
    fun streamUrlRejectsUnsafeCloudTrackIds() {
        val unsafeIds = listOf(
            "tr-1/../../admin",
            "tr-1?x=1",
            "tr-1#fragment",
            "tr 1",
            "tr-1%2F2",
            "../tr-1",
            "tr-1/audio",
        )
        for (id in unsafeIds) {
            val t = track(cloudTrackId = id)
            assertNull("expected null for unsafe id '$id'", CloudPlayback.streamUrl(t, cloud()))
            assertFalse(CloudPlayback.isStreamable(t, cloud()))
        }
    }

    @Test
    fun streamUrlGatesOnCloudAudioAvailable() {
        assertNull(CloudPlayback.streamUrl(track(available = false), cloud()))
        assertFalse(CloudPlayback.isStreamable(track(available = false), cloud()))
    }

    @Test
    fun streamPathForUsesSafeStoredV1PathAndFallsBackOtherwise() {
        // No stored path -> default track audio path.
        assertEquals("/v1/tracks/tr-abc/audio", CloudPlayback.streamPathFor("tr-abc"))
        assertEquals(
            "/v1/tracks/tr-abc/audio",
            CloudPlayback.streamPathFor("tr-abc", "/v1/tracks/tr-abc/audio"),
        )
        assertEquals(
            "/v1/streams/tr-abc",
            CloudPlayback.streamPathFor("tr-abc", "/v1/streams/tr-abc"),
        )
        val unsafePaths = listOf(
            "",
            "   ",
            "/v2/tracks/tr-abc/audio",
            "https://evil.example/v1/tracks/tr-abc/audio",
            "/v1/../etc/passwd",
            "/v1/tracks/tr abc/audio",
            "/v1/tracks/%2e%2e/audio",
            "/v1//tracks/tr-abc/audio",
            "/v1/tracks/tr-abc/audio?token=leak",
            "/v1/",
            "v1/tracks/tr-abc/audio",
        )
        for (path in unsafePaths) {
            assertEquals(
                "expected fallback for stored path '$path'",
                "/v1/tracks/tr-abc/audio",
                CloudPlayback.streamPathFor("tr-abc", path),
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // revision / cacheKey
    // ---------------------------------------------------------------------------------------------

    @Test
    fun revisionPrefersSha256() {
        assertEquals("deadbeef", CloudPlayback.revision(track(sha256 = "deadbeef")))
    }

    @Test
    fun revisionFallsBackWhenSha256Blank() {
        val expected = "1700000000000:1234"
        assertEquals(expected, CloudPlayback.revision(track(sha256 = null)))
        assertEquals(expected, CloudPlayback.revision(track(sha256 = "")))
        assertEquals(expected, CloudPlayback.revision(track(sha256 = "   ")))
        assertEquals(
            "0:0",
            CloudPlayback.revision(track(sha256 = null, downloadedAt = 0L, sizeBytes = 0L)),
        )
    }

    @Test
    fun cacheKeyUsesCloudIdAndRevision() {
        assertEquals(
            "cloud:tr-0123456789abcdef:deadbeef",
            CloudPlayback.cacheKey(track(sha256 = "deadbeef")),
        )
        assertEquals(
            "cloud:tr-0123456789abcdef:1700000000000:1234",
            CloudPlayback.cacheKey(track(sha256 = null)),
        )
    }

    @Test
    fun cacheKeyNullWithoutCloudTrackId() {
        assertNull(CloudPlayback.cacheKey(track(cloudTrackId = null)))
        assertNull(CloudPlayback.cacheKey(track(cloudTrackId = "")))
        assertNull(CloudPlayback.cacheKey(track(cloudTrackId = "  ")))
    }

    @Test
    fun cacheKeyIsStableAcrossEquivalentTrackInstances() {
        // Rebuilt Track objects (queue rebuild, app restart) must produce the same cache key so
        // CacheDataSource serves already-streamed audio without downloading it again.
        val original = track(sha256 = "deadbeef")
        val rebuilt = track(sha256 = "deadbeef").copy(id = original.id, title = original.title)
        assertEquals(CloudPlayback.cacheKey(original), CloudPlayback.cacheKey(rebuilt))

        val first = CloudPlayback.resolveSource(original, null, cloud())
        val second = CloudPlayback.resolveSource(rebuilt, null, cloud())
        assertEquals(first, second)
        assertTrue(first is CloudPlaybackSource.Stream)
        assertEquals(CloudPlayback.cacheKey(original), (first as CloudPlaybackSource.Stream).cacheKey)
    }

    @Test
    fun cacheKeyChangesWhenAudioRevisionChanges() {
        val base = track(sha256 = "deadbeef")
        val newSha = track(sha256 = "feedface")
        val newSize = track(sha256 = null, sizeBytes = 9999L)
        val newDownloadedAt = track(sha256 = null, downloadedAt = 1_700_000_111_111L)
        val keys = listOf(
            CloudPlayback.cacheKey(base),
            CloudPlayback.cacheKey(newSha),
            CloudPlayback.cacheKey(newSize),
            CloudPlayback.cacheKey(newDownloadedAt),
        )
        assertEquals(4, keys.toSet().size)
    }

    // ---------------------------------------------------------------------------------------------
    // resolveSource: local file wins over streaming
    // ---------------------------------------------------------------------------------------------

    @Test
    fun localFileWinsOverCloudStream() {
        val local = tempFolder.newFile("song.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val source = CloudPlayback.resolveSource(track(), local, cloud())
        assertEquals(CloudPlaybackSource.Local(local), source)
    }

    @Test
    fun localFileWinsEvenWhenCloudDisabled() {
        val local = tempFolder.newFile("song.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val source = CloudPlayback.resolveSource(track(), local, cloud(enabled = false))
        assertEquals(CloudPlaybackSource.Local(local), source)
    }

    @Test
    fun missingLocalFileUsesStreamUrlAndCacheKey() {
        val missing = File(tempFolder.root, "missing.mp3")
        val source = CloudPlayback.resolveSource(track(), missing, cloud())
        assertEquals(
            CloudPlaybackSource.Stream(
                url = "https://cloud.example.com/v1/tracks/tr-0123456789abcdef/audio",
                cacheKey = "cloud:tr-0123456789abcdef:abc123",
            ),
            source,
        )
    }

    @Test
    fun emptyLocalFileFallsBackToStream() {
        val empty = tempFolder.newFile("empty.mp3")
        val source = CloudPlayback.resolveSource(track(), empty, cloud())
        assertTrue(source is CloudPlaybackSource.Stream)
    }

    @Test
    fun emptyLocalFileWithoutCloudIsUnplayable() {
        val empty = tempFolder.newFile("empty.mp3")
        val source = CloudPlayback.resolveSource(track(), empty, cloud(enabled = false))
        assertEquals(CloudPlaybackSource.Unplayable, source)
    }

    @Test
    fun noLocalFileAndNotStreamableIsUnplayable() {
        assertEquals(
            CloudPlaybackSource.Unplayable,
            CloudPlayback.resolveSource(track(cloudTrackId = null), null, cloud()),
        )
        assertEquals(
            CloudPlaybackSource.Unplayable,
            CloudPlayback.resolveSource(track(available = false), null, cloud()),
        )
        assertEquals(
            CloudPlaybackSource.Unplayable,
            CloudPlayback.resolveSource(track(), null, cloud(token = "")),
        )
    }
}
