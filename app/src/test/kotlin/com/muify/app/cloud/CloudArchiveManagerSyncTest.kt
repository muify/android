package com.muify.app.cloud

import com.muify.app.data.LocalImportResult
import com.muify.app.data.LocalImportSource
import com.muify.app.data.applySyncStateJson
import com.muify.app.data.encodeSyncStateJson
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.CloudStatsSnapshot
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Fix coverage for incremental cloud-archive sync:
 *  - first sync uses since=0 and saves the server watermark minus overlap,
 *  - a second sync (after reloading the saved sidecar) sends since=<watermark> in a few pages,
 *  - a failed merge keeps the previous watermark,
 *  - audio download failures are collected instead of aborting the sync,
 *  - the Cloud Archive playlist cap matches the 250k Linux fix.
 */
class CloudArchiveManagerSyncTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val wireJson = Json { encodeDefaults = false }

    private val baseUrl = "https://cloud.example"
    private val token = "test-token-abcdef0123456789"
    private val fixedNow = 1_700_000_500_000L
    private val firstMaxServerTime = 1_700_000_100_000L
    private val secondMaxServerTime = 1_700_000_200_000L

    private val artistId = "ar-1111111111111111"
    private val albumId = "al-2222222222222222"
    private val trackId = "tr-3333333333333333"
    private val secondTrackId = "tr-4444444444444444"

    private val noopImporter = object : CloudAudioImporter {
        override suspend fun importFiles(files: List<File>, meta: LocalImportSource): LocalImportResult =
            LocalImportResult()
    }

    // ---------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------

    private fun cloudState(
        lastCatalogSyncAt: Long = 0L,
        pendingStatusTrackIds: List<String> = emptyList(),
        pendingOfflineDownloadIds: List<String> = emptyList(),
    ) = CloudArchiveState(
        baseUrl = baseUrl,
        token = token,
        enabled = true,
        lastCatalogSyncAt = lastCatalogSyncAt,
        pendingStatusTrackIds = pendingStatusTrackIds,
        pendingOfflineDownloadIds = pendingOfflineDownloadIds,
    )

    private fun localTrack(
        id: String = "loc-1",
        title: String = "Leave No Trace",
        audioPath: String? = "audio/loc-1.mp3",
        cloudTrackId: String? = null,
        cloudAudioAvailable: Boolean = false,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-local-anathema", "Anathema")),
        albumId = AlbumIdentity.canonicalId("Alternative 4", "Anathema"),
        albumTitle = "Alternative 4",
        durationMs = 120_000L,
        trackNumber = 1,
        discNumber = 1,
        coverUrl = null,
        localCoverPath = null,
        audioPath = audioPath,
        source = SourceKind.IMPORT,
        addedAt = 42L,
        cloudTrackId = cloudTrackId,
        cloudAudioAvailable = cloudAudioAvailable,
    )

    private fun cloudArtist() = CloudArtistDto(
        id = artistId,
        name = "Anathema",
        updatedAt = 100L,
    )

    private fun cloudAlbum() = CloudAlbumDto(
        id = albumId,
        artistId = artistId,
        title = "Alternative 4",
        year = 1998,
        updatedAt = 200L,
    )

    private fun cloudTrack(id: String, title: String, withAudio: Boolean = false) = CloudTrackDto(
        id = id,
        artistId = artistId,
        albumId = albumId,
        title = title,
        artists = listOf("Anathema"),
        durationMs = 180_000L,
        trackNumber = 1,
        discNumber = 1,
        audio = CloudTrackAudioDto(
            status = if (withAudio) "available" else "none",
            streamUrl = if (withAudio) "/v1/tracks/$id/audio" else null,
        ),
        updatedAt = 300L,
    )

    private fun <T> pageJson(
        serializer: KSerializer<T>,
        items: List<T>,
        serverTime: Long,
        nextCursor: String? = null,
    ): String = wireJson.encodeToString(
        CloudPage.serializer(serializer),
        CloudPage(items = items, nextCursor = nextCursor, serverTime = serverTime),
    )

    private fun response(request: Request, code: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    /**
     * Fake archive server. The first (since-less) tracks request returns two pages of items with
     * increasing serverTime; incremental (since>0) requests return one empty page each. Artists
     * are always returned in full (`since=0`), mirroring the real API.
     */
    private inner class FakeCloudServer {
        val requests = CopyOnWriteArrayList<Request>()

        private val statsJson = wireJson.encodeToString(
            CloudStatsDto.serializer(),
            CloudStatsDto(
                updatedAt = 1L,
                artists = CloudArtistsStatsDto(total = 1),
                albums = CloudAlbumsStatsDto(total = 1),
                tracks = CloudTracksStatsDto(total = 2),
            ),
        )

        fun client(): CloudArchiveClient {
            val http = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    val url = request.url
                    val since = url.queryParameter("since")
                    val cursor = url.queryParameter("cursor")
                    val body = when (url.encodedPath) {
                        "/v1/stats" -> statsJson
                        "/v1/archive/artists" -> pageJson(
                            CloudArtistDto.serializer(),
                            listOf(cloudArtist()),
                            serverTime = firstMaxServerTime - 3_000L,
                        )
                        "/v1/archive/albums" -> if (since == null) {
                            pageJson(
                                CloudAlbumDto.serializer(),
                                listOf(cloudAlbum()),
                                serverTime = firstMaxServerTime - 2_000L,
                            )
                        } else {
                            pageJson(
                                CloudAlbumDto.serializer(),
                                emptyList(),
                                serverTime = secondMaxServerTime,
                            )
                        }
                        "/v1/archive/tracks" -> when {
                            since != null -> pageJson(
                                CloudTrackDto.serializer(),
                                emptyList(),
                                serverTime = secondMaxServerTime,
                            )
                            cursor == null -> pageJson(
                                CloudTrackDto.serializer(),
                                listOf(cloudTrack(trackId, "Leave No Trace", withAudio = true)),
                                serverTime = firstMaxServerTime - 1_000L,
                                nextCursor = "page-2",
                            )
                            else -> pageJson(
                                CloudTrackDto.serializer(),
                                listOf(cloudTrack(secondTrackId, "Fragile Dreams")),
                                serverTime = firstMaxServerTime,
                            )
                        }
                        else -> if (url.encodedPath.startsWith("/v1/tracks/") && url.encodedPath.endsWith("/audio")) {
                            """{"error":{"code":"failed","message":"download failed"}}"""
                        } else {
                            """{"error":{"code":"not_found","message":"not found"}}"""
                        }
                    }
                    val code = if (url.encodedPath.startsWith("/v1/") && url.encodedPath.endsWith("/audio")) 500 else 200
                    response(request, code, body)
                }
                .build()
            return CloudArchiveClient(http)
        }
    }

    /** In-memory [CloudArchiveRepository] backed by a real sync-state sidecar file. */
    private inner class FakeCloudRepository(
        initial: AppData,
        private val root: File,
        private val json: Json,
    ) : CloudArchiveRepository {
        private val _data = MutableStateFlow(initial)
        override val data: StateFlow<AppData> = _data
        val syncStateFile = File(root, "sync_state.json")
        val tmpDir = File(root, "tmp").apply { mkdirs() }
        var mergeCalls = 0
        var failMerge = false
        var syncStateFlushes = 0
        var statusApplyFlushes = 0

        override fun updateCloudState(
            persist: Boolean,
            transform: (CloudArchiveState) -> CloudArchiveState,
        ) {
            _data.update { data ->
                val updated = transform(data.cloud)
                if (updated == data.cloud) data else data.copy(cloud = updated)
            }
        }

        override suspend fun mergeCloudCatalog(
            catalog: CloudCatalog,
            transformCloud: ((CloudArchiveState) -> CloudArchiveState)?,
        ): CloudMergeReport {
            mergeCalls++
            if (failMerge) throw IllegalStateException("Invalid playlist track list.")
            var report = CloudMergeReport()
            _data.update { current ->
                val merged = CloudMerge.merge(current, catalog, fixedNow)
                report = merged.report
                val nextCloud = transformCloud?.invoke(merged.appData.cloud)
                if (nextCloud != null) merged.appData.copy(cloud = nextCloud) else merged.appData
            }
            return report
        }

        override suspend fun applyCloudTrackStatuses(
            statuses: List<CloudTrackStatusDto>,
        ): CloudStatusApplyResult {
            var result = CloudStatusApplyResult(emptyList(), emptyList(), emptyList())
            var changed = false
            _data.update { current ->
                val outcome = CloudMerge.applyCloudStatuses(current, statuses, current.cloud.enabled)
                result = outcome.result
                changed = outcome.data !== current
                outcome.data
            }
            if (changed) {
                statusApplyFlushes++
                flush()
            }
            return result
        }

        override suspend fun linkCloudTrack(
            localTrackId: String,
            cloudTrackId: String,
            cloudArtistId: String?,
            cloudAlbumId: String?,
            audioStatus: String,
        ): Track? {
            var linked: Track? = null
            var changed = false
            _data.update { current ->
                val index = current.tracks.indexOfFirst { it.id == localTrackId }
                if (index < 0) {
                    linked = null
                    current
                } else {
                    val track = current.tracks[index]
                    val updated = CloudMerge.linkCloudTrack(
                        track = track,
                        cloudTrackId = cloudTrackId,
                        cloudArtistId = cloudArtistId,
                        cloudAlbumId = cloudAlbumId,
                        audioStatus = audioStatus,
                        updatedAt = fixedNow,
                    )
                    linked = updated
                    changed = updated != track
                    if (changed) current.copy(tracks = current.tracks.toMutableList().also { it[index] = updated })
                    else current
                }
            }
            if (changed) flush()
            return linked
        }

        override suspend fun attachCloudAudio(
            trackId: String,
            audioRel: String,
            coverRel: String?,
        ): Track? {
            var attached: Track? = null
            _data.update { current ->
                val index = current.tracks.indexOfFirst { it.id == trackId }
                if (index < 0) {
                    current
                } else {
                    val updated = CloudMerge.applyCloudAudio(current.tracks[index], audioRel, coverRel)
                    attached = updated
                    current.copy(tracks = current.tracks.toMutableList().also { it[index] = updated })
                }
            }
            return attached
        }

        override fun addMissingCloudTracks(tracks: List<Track>): List<Track> {
            val existing = _data.value.tracks.associateBy { it.id }
            return tracks.map { track ->
                existing[track.id] ?: run {
                    _data.update { it.copy(tracks = it.tracks + track) }
                    track
                }
            }
        }

        override fun audioFile(track: Track): File? = null

        override fun tmpDir(): File = tmpDir

        override suspend fun flush() = flushSyncState()

        override suspend fun flushSyncState() {
            syncStateFlushes++
            syncStateFile.writeText(encodeSyncStateJson(json, _data.value))
        }

        /** Simulates an app restart: reload cloud state from the persisted sidecar. */
        fun reloadFromSyncStateFile() {
            val text = syncStateFile.readText()
            _data.update { applySyncStateJson(json, it, text) }
        }
    }

    private fun runSync(repo: FakeCloudRepository, server: FakeCloudServer, now: Long = fixedNow): Pair<CloudArchiveManager, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = CloudArchiveManager(
            repository = repo,
            localImporter = noopImporter,
            client = server.client(),
            scope = scope,
            io = Dispatchers.Default,
            now = { now },
        )
        val job = manager.syncNow("manual")
        assertNotNull("sync should start", job)
        runBlocking { withTimeout(10_000) { job!!.join() } }
        return manager to scope
    }

    // ---------------------------------------------------------------------------------------------
    // Tests
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `first sync saves watermark and second sync requests since with few pages`() {
        val server = FakeCloudServer()
        val repo = FakeCloudRepository(
            initial = AppData(
                tracks = listOf(
                    localTrack(),
                    localTrack(id = "loc-2", title = "Fragile Dreams"),
                ),
                cloud = cloudState(lastCatalogSyncAt = 0L),
            ),
            root = tempFolder.root,
            json = json,
        )
        val (firstManager, scope) = runSync(repo, server)
        try {
            assertTrue("first sync must finish", !firstManager.progress.value.running)
            val firstRequests = server.requests.toList()
            val firstTracks = firstRequests.filter { it.url.encodedPath == "/v1/archive/tracks" }
            val firstAlbums = firstRequests.filter { it.url.encodedPath == "/v1/archive/albums" }
            val firstArtists = firstRequests.filter { it.url.encodedPath == "/v1/archive/artists" }

            assertEquals("first sync should fetch the two track pages", 2, firstTracks.size)
            assertNull("first sync starts at since=0 (omitted)", firstTracks.first().url.queryParameter("since"))
            assertEquals("500", firstTracks.first().url.queryParameter("limit"))
            assertNull(firstTracks.first().url.queryParameter("cursor"))
            assertEquals("page-2", firstTracks[1].url.queryParameter("cursor"))
            assertEquals(1, firstAlbums.size)
            assertNull(firstAlbums.single().url.queryParameter("since"))
            assertEquals("500", firstAlbums.single().url.queryParameter("limit"))
            assertEquals(1, firstArtists.size)
            assertNull(firstArtists.single().url.queryParameter("since"))

            val firstCloud = repo.data.value.cloud
            assertEquals(fixedNow, firstCloud.lastSyncAt)
            assertEquals(
                firstMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS,
                firstCloud.lastCatalogSyncAt,
            )
            assertEquals(1, repo.mergeCalls)
            assertEquals("", firstCloud.lastError)
            assertTrue(firstCloud.lastSummary.startsWith("Cloud archive merged"))
            assertEquals(baseUrl, firstCloud.baseUrl)
            assertEquals(token, firstCloud.token)
            assertTrue(repo.syncStateFlushes >= 1)
            assertTrue("sync-state sidecar must be written", repo.syncStateFile.exists())
            assertTrue(repo.data.value.tracks.any { it.cloudTrackId == trackId })
            assertTrue(repo.data.value.tracks.any { it.cloudTrackId == secondTrackId })

            // Reload the persisted sidecar as a fresh launch would, then run sync #2.
            // The bearer token is transient and never serialized; the secure store re-supplies it.
            val runtimeToken = firstCloud.token
            repo.reloadFromSyncStateFile()
            assertFalse(repo.syncStateFile.readText().contains(token))
            assertEquals(firstCloud.copy(token = ""), repo.data.value.cloud)
            assertEquals("", repo.data.value.cloud.token)
            // Secure storage re-supplies the bearer token on a real launch.
            repo.updateCloudState { it.copy(token = runtimeToken) }

            server.requests.clear()
            repo.mergeCalls = 0
            val secondNow = fixedNow + 60_000L
            val (_, secondScope) = runSync(repo, server, now = secondNow)
            try {
                val secondRequests = server.requests.toList()
                val expectedSince = (firstMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS).toString()
                val secondArtists = secondRequests.filter { it.url.encodedPath == "/v1/archive/artists" }
                val secondAlbums = secondRequests.filter { it.url.encodedPath == "/v1/archive/albums" }
                val secondTracks = secondRequests.filter { it.url.encodedPath == "/v1/archive/tracks" }

                assertEquals(1, secondArtists.size)
                assertNull(secondArtists.single().url.queryParameter("since"))
                assertEquals(1, secondAlbums.size)
                assertEquals(expectedSince, secondAlbums.single().url.queryParameter("since"))
                assertEquals(1, secondTracks.size)
                assertEquals(expectedSince, secondTracks.single().url.queryParameter("since"))
                assertEquals("500", secondTracks.single().url.queryParameter("limit"))
                assertNull(secondTracks.single().url.queryParameter("cursor"))
                assertTrue(
                    "second sync should complete in a few archive requests",
                    secondRequests.count { it.url.encodedPath.startsWith("/v1/archive/") } <= 5,
                )
                assertEquals(1, repo.mergeCalls)

                val secondCloud = repo.data.value.cloud
                assertEquals(secondNow, secondCloud.lastSyncAt)
                assertEquals(
                    secondMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS,
                    secondCloud.lastCatalogSyncAt,
                )
                assertEquals("", secondCloud.lastError)
            } finally {
                secondScope.cancel()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `failed merge keeps the previous watermark`() {
        val previousWatermark = firstMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS
        val server = FakeCloudServer()
        val repo = FakeCloudRepository(
            initial = AppData(
                tracks = listOf(localTrack()),
                cloud = cloudState(lastCatalogSyncAt = previousWatermark),
            ),
            root = tempFolder.root,
            json = json,
        )
        repo.failMerge = true
        val (manager, scope) = runSync(repo, server)
        try {
            val cloud = repo.data.value.cloud
            assertEquals(previousWatermark, cloud.lastCatalogSyncAt)
            assertEquals("Cloud sync didn't finish", cloud.lastSummary)
            assertTrue("a failed merge must surface an error", cloud.lastError.isNotBlank())
            assertEquals(1, repo.mergeCalls)
            assertTrue(repo.syncStateFlushes >= 1)
            assertNotNull("failed sync must report the error in progress", manager.progress.value.error)

            repo.reloadFromSyncStateFile()
            assertEquals(previousWatermark, repo.data.value.cloud.lastCatalogSyncAt)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `sync is catalog-only and never downloads cloud audio or touches pending sets`() {
        val pending = localTrack(
            audioPath = null,
            cloudTrackId = trackId,
            cloudAudioAvailable = true,
        )
        val server = FakeCloudServer()
        val repo = FakeCloudRepository(
            initial = AppData(
                tracks = listOf(pending),
                cloud = cloudState(
                    lastCatalogSyncAt = 0L,
                    pendingStatusTrackIds = listOf(trackId),
                    pendingOfflineDownloadIds = listOf(pending.id),
                ),
            ),
            root = tempFolder.root,
            json = json,
        )
        val (manager, scope) = runSync(repo, server)
        try {
            val cloud = repo.data.value.cloud
            assertEquals(
                firstMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS,
                cloud.lastCatalogSyncAt,
            )
            assertEquals(fixedNow, cloud.lastSyncAt)
            assertEquals("", cloud.lastError)
            assertEquals("sync must leave pending status ids to the poller", listOf(trackId), cloud.pendingStatusTrackIds)
            assertEquals(
                "sync must leave pending offline ids to the poller",
                listOf(pending.id),
                cloud.pendingOfflineDownloadIds,
            )
            assertTrue(
                "sync must not download cloud audio",
                server.requests.none { it.url.encodedPath.endsWith("/audio") },
            )
            assertTrue(
                "sync must not post download requests",
                server.requests.none { it.url.encodedPath == "/v1/requests" },
            )
            assertEquals(0, manager.progress.value.audioTotal)
            assertEquals(0, manager.progress.value.audioDownloaded)
            assertEquals(0, manager.progress.value.audioFailed)
            assertFalse("summary must not mention audio downloads", cloud.lastSummary.contains("downloaded"))
            assertEquals(null, repo.data.value.tracks.single().audioPath)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `cloud state survives sync state file save and reload`() {
        val saved = CloudArchiveState(
            baseUrl = baseUrl,
            token = token,
            enabled = true,
            lastSyncAt = fixedNow,
            lastCatalogSyncAt = firstMaxServerTime - CloudArchiveManager.INCREMENTAL_OVERLAP_MS,
            lastSummary = "Cloud archive up to date",
            lastError = "",
            lastStats = CloudStatsSnapshot(updatedAt = 1L, artistsTotal = 2, albumsTotal = 3, tracksTotal = 4),
            cloudTracksImported = 2,
            pendingStatusTrackIds = listOf("tr-queued"),
            pendingOfflineDownloadIds = listOf("loc-1"),
        )
        val original = AppData(tracks = listOf(localTrack()), cloud = saved)
        val file = tempFolder.newFile("sync_state.json")
        file.writeText(encodeSyncStateJson(json, original))

        val restarted = applySyncStateJson(json, AppData(tracks = listOf(localTrack())), file.readText())
        // Token is transient and stripped from serialized state; everything else round-trips.
        assertEquals(saved.copy(token = ""), restarted.cloud)
        assertFalse(file.readText().contains(token))
        assertEquals(1, restarted.tracks.size)
    }

    @Test
    fun `cloud archive playlist respects the 250k Linux limit`() {
        assertTrue(CloudMerge.MAX_CLOUD_PLAYLIST_TRACKS >= 250_000)
        val ids = (1..5).map { "tr-$it" }
        assertEquals(listOf("tr-1", "tr-2", "tr-3"), CloudMerge.capCloudPlaylistTrackIds(ids, limit = 3))
        assertEquals(ids, CloudMerge.capCloudPlaylistTrackIds(ids, limit = 5))
        assertTrue(CloudMerge.capCloudPlaylistTrackIds(ids, limit = 0).isEmpty())
    }
}
