package com.muify.app.cloud

import com.muify.app.data.LocalImportResult
import com.muify.app.data.LocalImportSource
import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class CloudArchiveManagerQueueTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class CountingList<T>(private val items: List<T>) : AbstractList<T>() {
        var iteratorCalls = 0
        var getCalls = 0
        override val size: Int get() = items.size
        override fun get(index: Int): T {
            getCalls++
            return items[index]
        }
        override fun iterator(): Iterator<T> {
            iteratorCalls++
            return items.iterator()
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val wireJson = Json { encodeDefaults = false }

    private val baseUrl = "https://cloud.example"
    private val token = "test-token-abcdef0123456789"
    private val fixedNow = 1_700_000_500_000L

    // ---------------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------------

    private fun cloudTrack(
        id: String = "loc-1",
        cloudTrackId: String? = "tr-1",
        title: String = "Leave No Trace",
        albumTitle: String = "Alternative 4",
        cloudAlbumId: String? = "al-1",
        audioPath: String? = null,
        cloudAudioAvailable: Boolean = false,
        cloudAudioStatus: String = "",
        cloudTrackUpdatedAt: Long = 0L,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-local-anathema", "Anathema")),
        albumId = "album-local",
        albumTitle = albumTitle,
        durationMs = 120_000L,
        trackNumber = 1,
        discNumber = 1,
        audioPath = audioPath,
        source = SourceKind.IMPORT,
        addedAt = 42L,
        cloudTrackId = cloudTrackId,
        cloudAlbumId = cloudAlbumId,
        cloudAudioAvailable = cloudAudioAvailable,
        cloudAudioStatus = cloudAudioStatus,
        cloudUpdatedAt = cloudTrackUpdatedAt,
    )

    private fun catalogTrack(
        id: String = "loc-cat",
        title: String = "Shoot First",
        albumTitle: String = "Tightly Unwound",
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-local-pineapple", "The Pineapple Thief")),
        albumId = "album-local-tightly",
        albumTitle = albumTitle,
        durationMs = 200_000L,
        trackNumber = 1,
        discNumber = 1,
        audioPath = null,
        source = SourceKind.IMPORT,
        addedAt = 42L,
    )

    private fun cloudState(
        pendingStatusTrackIds: List<String> = emptyList(),
        pendingOfflineDownloadIds: List<String> = emptyList(),
        enabled: Boolean = true,
    ) = CloudArchiveState(
        baseUrl = baseUrl,
        token = token,
        enabled = enabled,
        pendingStatusTrackIds = pendingStatusTrackIds,
        pendingOfflineDownloadIds = pendingOfflineDownloadIds,
    )

    private fun availableStatus(
        id: String,
        updatedAt: Long = 500L,
    ) = CloudTrackStatusDto(
        id = id,
        found = true,
        audioStatus = "available",
        audioAvailable = true,
        audioSha256 = "sha-$id",
        audioSizeBytes = 2048L,
        audioContentType = "audio/mpeg",
        audioDownloadedAt = 400L,
        updatedAt = updatedAt,
    )

    private fun failedStatus(
        id: String,
        audioStatus: String = "failed",
        updatedAt: Long = 500L,
    ) = CloudTrackStatusDto(
        id = id,
        found = true,
        audioStatus = audioStatus,
        audioAvailable = false,
        updatedAt = updatedAt,
    )

    private class RecordingImporter : CloudAudioImporter {
        val importedAttachIds = CopyOnWriteArrayList<String>()
        override suspend fun importFiles(files: List<File>, meta: LocalImportSource): LocalImportResult {
            val attachId = meta.attachTrackId ?: return LocalImportResult()
            importedAttachIds += attachId
            val source = files.firstOrNull() ?: return LocalImportResult()
            return LocalImportResult(
                tracks = listOf(
                    Track(
                        id = attachId,
                        title = "Imported $attachId",
                        audioPath = "cloud-${source.nameWithoutExtension}-$attachId.mp3",
                    ),
                ),
            )
        }
    }

    private class GatedImporter : CloudAudioImporter {
        val importedAttachIds = CopyOnWriteArrayList<String>()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        override suspend fun importFiles(files: List<File>, meta: LocalImportSource): LocalImportResult {
            val attachId = meta.attachTrackId ?: return LocalImportResult()
            importedAttachIds += attachId
            started.complete(Unit)
            gate.await()
            val source = files.firstOrNull() ?: return LocalImportResult()
            return LocalImportResult(
                tracks = listOf(
                    Track(
                        id = attachId,
                        title = "Imported $attachId",
                        audioPath = "cloud-${source.nameWithoutExtension}-$attachId.mp3",
                    ),
                ),
            )
        }
    }

    private data class RecordedRequest(val method: String, val path: String, val body: String)

    /**
     * Audio response body that yields one tiny chunk per read so OkHttp's download loop invokes
     * the progress callback once per chunk, exercising progress throttling.
     */
    private class ChunkedResponseBody(
        private val contentType: okhttp3.MediaType,
        private val chunkBytes: Int,
        private val chunkCount: Int,
    ) : ResponseBody() {
        override fun contentType(): okhttp3.MediaType = contentType

        override fun contentLength(): Long = chunkBytes.toLong() * chunkCount

        override fun source(): BufferedSource {
            var remaining = chunkCount
            val chunk = ByteArray(chunkBytes) { 7 }
            val source = object : Source {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (remaining <= 0) return -1L
                    remaining--
                    sink.write(chunk, 0, chunk.size)
                    return chunk.size.toLong()
                }

                override fun timeout(): Timeout = Timeout.NONE

                override fun close() = Unit
            }
            return source.buffer()
        }
    }

    private inner class FakeCloudServer {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        val statusRequests = CopyOnWriteArrayList<List<String>>()
        val audioRequests = CopyOnWriteArrayList<String>()
        val statuses = HashMap<String, CloudTrackStatusDto>()
        var statusUnauthorized = false
        var statusFailuresRemaining = 0
        var requestFailuresRemaining = 0
        var requestTrackIds: List<String> = emptyList()
        var requestTrackId: String? = null
        var requestArtistId: String? = null
        var requestAlbumId: String? = null
        var requestQueued: Int? = null
        var requestAlreadyAvailable: Int = 0
        var requestAudioAvailable: Boolean = false
        val requestTrackIdByTitle = HashMap<String, String>()
        var failAudio = false
        // When > 0, stream the audio endpoint as many small chunks so onProgress fires per chunk.
        var audioStreamChunks = 0
        var audioStreamChunkBytes = 256

        fun client(): CloudArchiveClient {
            val directExecutor = object : AbstractExecutorService() {
                override fun execute(command: Runnable) {
                    command.run()
                }

                override fun shutdown() = Unit
                override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
                override fun isShutdown(): Boolean = false
                override fun isTerminated(): Boolean = false
                override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
            }
            val http = OkHttpClient.Builder()
                .dispatcher(Dispatcher(directExecutor))
                .addInterceptor { chain ->
                    val request = chain.request()
                    val body = Buffer().also { buffer -> request.body?.writeTo(buffer) }.readUtf8()
                    requests += RecordedRequest(request.method, request.url.encodedPath, body)
                    handle(request, body)
                }
                .build()
            return CloudArchiveClient(http)
        }

        private fun handle(request: Request, body: String): Response {
            val path = request.url.encodedPath
            return when {
                path == "/v1/requests" -> {
                    if (requestFailuresRemaining > 0) {
                        requestFailuresRemaining--
                        response(request, 500, """{"error":{"code":"server","message":"temporary"}}""")
                    } else {
                        val dto = json.decodeFromString(CloudDownloadRequestDto.serializer(), body)
                        val trackId = dto.trackId?.trim()?.takeIf { it.isNotEmpty() }
                            ?: requestTrackIdByTitle[dto.title]
                            ?: requestTrackId?.trim()?.takeIf { it.isNotEmpty() }
                        val trackIds = requestTrackIds.ifEmpty { listOfNotNull(trackId) }
                        val result = CloudDownloadRequestResultDto(
                            requestId = "req-1",
                            kind = dto.kind,
                            queued = requestQueued ?: if (trackIds.isEmpty()) 0 else 1,
                            alreadyAvailable = requestAlreadyAvailable,
                            trackIds = trackIds,
                            artistId = requestArtistId,
                            albumId = requestAlbumId,
                            trackId = trackId,
                            audioAvailable = requestAudioAvailable,
                        )
                        response(
                            request,
                            200,
                            wireJson.encodeToString(CloudDownloadRequestResultDto.serializer(), result),
                        )
                    }
                }
                path == "/health" -> response(
                    request,
                    200,
                    """{"status":"ok","db":"ok","version":"test"}""",
                )
                path == "/v1/stats" -> response(request, 200, """{"updatedAt":1}""")
                path == "/v1/tracks/status" -> {
                    val ids = json.parseToJsonElement(body).jsonObject["ids"]?.jsonArray
                        ?.map { it.jsonPrimitive.content }
                        .orEmpty()
                    statusRequests += ids
                    if (statusUnauthorized) {
                        response(request, 401, """{"error":{"code":"unauthorized","message":"bad token"}}""")
                    } else if (statusFailuresRemaining > 0) {
                        statusFailuresRemaining--
                        response(request, 500, """{"error":{"code":"server","message":"temporary"}}""")
                    } else {
                        val items = ids.map { id ->
                            statuses[id] ?: CloudTrackStatusDto(
                                id = id,
                                found = true,
                                audioStatus = "queued",
                                audioAvailable = false,
                            )
                        }
                        val payload = wireJson.encodeToString(
                            CloudTrackStatusResponseDto.serializer(),
                            CloudTrackStatusResponseDto(items = items),
                        )
                        response(request, 200, payload)
                    }
                }
                path.startsWith("/v1/tracks/") && path.endsWith("/audio") -> {
                    val id = request.url.pathSegments.getOrNull(2).orEmpty()
                    audioRequests += id
                    if (failAudio) {
                        response(request, 500, """{"error":{"code":"failed","message":"download failed"}}""")
                    } else {
                        val body = if (audioStreamChunks > 0) {
                            ChunkedResponseBody(
                                contentType = "audio/mpeg".toMediaType(),
                                chunkBytes = audioStreamChunkBytes,
                                chunkCount = audioStreamChunks,
                            )
                        } else {
                            ByteArray(2048) { 7 }.toResponseBody("audio/mpeg".toMediaType())
                        }
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "audio/mpeg")
                            .body(body)
                            .build()
                    }
                }
                else -> response(request, 404, """{"error":{"code":"not_found","message":"not found"}}""")
            }
        }

        private fun response(request: Request, code: Int, body: String): Response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private inner class FakeCloudRepository(
        initial: AppData,
        private val root: File,
    ) : CloudArchiveRepository {
        private val _data = MutableStateFlow(initial)
        override val data: StateFlow<AppData> = _data
        val tmpDir = File(root, "tmp").apply { mkdirs() }
        private val audioRoot = File(root, "audio-files").apply { mkdirs() }
        var statusApplyCalls = 0
        var syncStateFlushes = 0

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
        ): CloudMergeReport = error("mergeCloudCatalog is not used in queue tests")

        override suspend fun applyCloudTrackStatuses(
            statuses: List<CloudTrackStatusDto>,
        ): CloudStatusApplyResult {
            statusApplyCalls++
            var result = CloudStatusApplyResult()
            var changed = false
            _data.update { current ->
                val outcome = CloudMerge.applyCloudStatuses(current, statuses, current.cloud.enabled)
                result = outcome.result
                changed = outcome.data !== current
                outcome.data
            }
            if (changed) flush()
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
            attached?.audioPath?.takeIf { it.isNotBlank() }?.let { rel ->
                File(audioRoot, rel).apply {
                    parentFile?.mkdirs()
                    writeBytes(ByteArray(16) { 3 })
                }
            }
            return attached
        }

        override fun addMissingCloudTracks(tracks: List<Track>): List<Track> = tracks

        override fun audioFile(track: Track): File? =
            track.audioPath?.takeIf { it.isNotBlank() }?.let { File(audioRoot, it) }

        override fun tmpDir(): File = tmpDir

        override suspend fun flush() = flushSyncState()

        override suspend fun flushSyncState() {
            syncStateFlushes++
        }
    }

    private fun makeLocal(repo: FakeCloudRepository, track: Track): Track {
        val file = repo.audioFile(track)
        requireNotNull(file)
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(16) { 1 })
        return track
    }

    private fun TestScope.newManager(
        repo: FakeCloudRepository,
        server: FakeCloudServer,
        importer: CloudAudioImporter,
    ): CloudArchiveManager = CloudArchiveManager(
        repository = repo,
        localImporter = importer,
        client = server.client(),
        scope = backgroundScope,
        io = StandardTestDispatcher(testScheduler),
        now = { fixedNow },
    )

    private fun TestScope.collectMessages(manager: CloudArchiveManager): MutableList<String> {
        val messages = ArrayList<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.messages.collect { messages += it }
        }
        return messages
    }

    // ---------------------------------------------------------------------------------------------
    // Tests
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `requestStreamingQueue optimistically queues the track and posts a track request`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()

        assertTrue(manager.requestStreamingQueue(track))
        assertEquals("pending status set holds the cloud id", listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals("streaming queue must not schedule a device download", emptyList<String>(), repo.data.value.cloud.pendingOfflineDownloadIds)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertEquals("queued", updated.cloudAudioStatus)
        assertFalse(updated.cloudAudioAvailable)
        assertTrue("no offline state for streaming queue", manager.offlineDownloadStates.value.isEmpty())

        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/v1/requests", request.path)
        val body = json.decodeFromString(CloudDownloadRequestDto.serializer(), request.body)
        assertEquals("track", body.kind)
        assertEquals("Leave No Trace", body.title)
        assertEquals("tr-1", body.trackId)
        assertEquals("Anathema", body.artist)
        assertEquals("Alternative 4", body.album)
        assertTrue("no popup messages for queue transitions", messages.isEmpty())
    }

    @Test
    fun `requestStreamingQueue uses returned track ids for the pending status set`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIds = listOf("tr-returned")
        val track = cloudTrack(cloudTrackId = "tr-input")
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        assertEquals(
            listOf("tr-input", "tr-returned"),
            repo.data.value.cloud.pendingStatusTrackIds,
        )
    }

    @Test
    fun `requestStreamingQueue returns false when cloud is disabled or token missing`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(
            AppData(tracks = listOf(track), cloud = cloudState(enabled = false)),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())
        assertFalse(manager.requestStreamingQueue(track))
        val noTokenRepo = FakeCloudRepository(
            AppData(tracks = listOf(track), cloud = cloudState().copy(token = "")),
            tempFolder.root,
        )
        val noTokenManager = newManager(noTokenRepo, server, RecordingImporter())
        assertFalse(noTokenManager.requestStreamingQueue(track))
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `status check makes a streamed track available without downloading device audio`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = availableStatus("tr-1")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)

        advanceTimeBy(15_000)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
        assertEquals("sha-tr-1", updated.cloudSha256)
        assertEquals(2048L, updated.cloudSizeBytes)
        assertEquals(400L, updated.cloudDownloadedAt)
        assertEquals("audio/mpeg", updated.cloudContentType)
        assertEquals(500L, updated.cloudUpdatedAt)
        assertEquals(1, server.statusRequests.size)
        assertEquals(listOf("tr-1"), server.statusRequests.single())
        assertTrue("available stream must not fetch the device file", server.audioRequests.isEmpty())
        assertTrue("no device import", importer.importedAttachIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `offline pending track downloads and attaches once status check reports available`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = availableStatus("tr-1")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)
        val observed = ArrayList<CloudOfflineDownloadState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.offlineDownloadStates.collect { states ->
                states["loc-1"]?.let { observed += it }
            }
        }
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))

        // Synchronous optimistic bookkeeping before any coroutine runs.
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(
            CloudOfflineDownloadState("loc-1", CloudOfflinePhase.QUEUED),
            manager.offlineDownloadStates.value["loc-1"],
        )
        runCurrent()
        assertEquals("queued", repo.data.value.tracks.single().cloudAudioStatus)
        assertEquals("/v1/requests", server.requests.single().path)

        advanceTimeBy(15_000)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
        assertTrue("audio must be attached to the track", !updated.audioPath.isNullOrBlank())
        assertEquals(listOf("loc-1"), importer.importedAttachIds)
        assertEquals(listOf("tr-1"), server.audioRequests)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(
            "progress state must be emitted while downloading",
            observed.any { it.phase == CloudOfflinePhase.DOWNLOADING && it.progress != null },
        )
        assertTrue(
            "queued state must be emitted before downloading",
            observed.any { it.phase == CloudOfflinePhase.QUEUED },
        )
        assertTrue("no popup messages for offline download", messages.isEmpty())
    }

    @Test
    fun `offline download progress emissions are throttled to five percent steps`() = runTest {
        val server = FakeCloudServer()
        server.audioStreamChunkBytes = 256
        server.audioStreamChunks = 100
        val track = cloudTrack(cloudAudioAvailable = true, cloudAudioStatus = "available")
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val emittedProgress = ArrayList<Float>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.offlineDownloadStates.collect { states ->
                states["loc-1"]?.progress?.let { emittedProgress += it }
            }
        }
        runCurrent()

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue("download must complete and attach audio", !updated.audioPath.isNullOrBlank())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue("completion clears the offline state", manager.offlineDownloadStates.value.isEmpty())
        assertTrue("progress must be emitted while downloading", emittedProgress.isNotEmpty())
        assertTrue(
            "100 raw chunk callbacks must be throttled to ~5% steps, got ${emittedProgress.size}",
            emittedProgress.size in 2..22,
        )
        val steps = emittedProgress.zipWithNext { previous, next -> next - previous }
        assertTrue(
            "every emitted progress step must advance by at least ~5%: $emittedProgress",
            steps.all { it >= 0.05f - 1e-4f },
        )
        assertEquals(1f, emittedProgress.last(), 1e-4f)
    }

    @Test
    fun `cloud ready explicit download starts immediately without a queue request`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack(
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
        )
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))

        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(
            CloudOfflinePhase.DOWNLOADING,
            manager.offlineDownloadStates.value["loc-1"]?.phase,
        )
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue(!updated.audioPath.isNullOrBlank())
        assertEquals(listOf("loc-1"), importer.importedAttachIds)
        assertEquals(listOf("tr-1"), server.audioRequests)
        assertTrue("ready audio must not be queued in /v1/requests", server.requests.none { it.path == "/v1/requests" })
        assertTrue(server.statusRequests.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `offline download failure marks the state failed and clears pending`() = runTest {
        val server = FakeCloudServer()
        server.failAudio = true
        val track = cloudTrack(
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
        )
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)
        runCurrent()

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        val state = manager.offlineDownloadStates.value["loc-1"]
        assertEquals(CloudOfflinePhase.FAILED, state?.phase)
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertEquals(null, repo.data.value.tracks.single().audioPath)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `requestOfflineDownload filters local tracks and queues album metadata once`() = runTest {
        val server = FakeCloudServer()
        val first = cloudTrack(
            id = "loc-1",
            cloudTrackId = "tr-1",
            title = "Song One",
            albumTitle = "Alternative 4",
            cloudAlbumId = "al-1",
        )
        val second = cloudTrack(
            id = "loc-2",
            cloudTrackId = "tr-2",
            title = "Song Two",
            albumTitle = "Alternative 4",
            cloudAlbumId = "al-1",
        )
        val local = makeLocal(
            FakeCloudRepository(AppData(tracks = listOf(first)), tempFolder.root),
            cloudTrack(id = "loc-local", cloudTrackId = "tr-local", audioPath = "local.mp3"),
        )
        val repo = FakeCloudRepository(
            AppData(tracks = listOf(first, second, local), cloud = cloudState()),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()

        assertTrue(
            manager.requestOfflineDownload(
                kind = "album",
                tracks = listOf(first, second, local),
                artistName = "Anathema",
                albumTitle = "Alternative 4",
            ),
        )
        assertEquals(listOf("tr-1", "tr-2"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1", "loc-2"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(setOf("loc-1", "loc-2"), manager.offlineDownloadStates.value.keys)
        assertTrue(manager.offlineDownloadStates.value.values.all { it.phase == CloudOfflinePhase.QUEUED })
        runCurrent()

        val request = server.requests.single()
        assertEquals("/v1/requests", request.path)
        val body = json.decodeFromString(CloudDownloadRequestDto.serializer(), request.body)
        assertEquals("album", body.kind)
        assertEquals("Anathema", body.artist)
        assertEquals("Alternative 4", body.album)
        assertEquals("al-1", body.albumId)
        assertEquals("", body.title)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `terminal failed status clears pending and marks offline failed`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = failedStatus("tr-1")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertFalse(updated.cloudAudioAvailable)
        assertEquals("failed", updated.cloudAudioStatus)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(server.audioRequests.isEmpty())
        assertTrue(importer.importedAttachIds.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `terminal failed status clears a stream-queued track without offline state`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = failedStatus("tr-1", audioStatus = "needs_source")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertEquals("needs_source", updated.cloudAudioStatus)
        assertFalse(updated.cloudAudioAvailable)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(server.audioRequests.isEmpty())
    }

    @Test
    fun `status check chunks pending ids into batches of 100`() = runTest {
        val server = FakeCloudServer()
        val ids = (1..150).map { "tr-$it" }
        val repo = FakeCloudRepository(
            AppData(tracks = emptyList(), cloud = cloudState(pendingStatusTrackIds = ids)),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())

        manager.setAppForeground(true)
        runCurrent()

        assertEquals(listOf(100, 50), server.statusRequests.map { it.size })
        assertEquals(ids, repo.data.value.cloud.pendingStatusTrackIds)
        manager.setAppForeground(false)
    }

    @Test
    fun `transient status error keeps pending and retries on the next scheduled tick`() = runTest {
        val server = FakeCloudServer()
        server.statusFailuresRemaining = 1
        server.statuses["tr-1"] = availableStatus("tr-1")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertFalse(repo.data.value.tracks.single().cloudAudioAvailable)

        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(2, server.statusRequests.size)
        assertTrue(repo.data.value.tracks.single().cloudAudioAvailable)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
    }

    @Test
    fun `poller triggered offline download survives backgrounding and completes on manager scope`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = availableStatus("tr-1")
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = GatedImporter()
        val manager = newManager(repo, server, importer)

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        advanceTimeBy(15_000)
        runCurrent()

        // Status check launched the download; it is suspended inside the importer.
        assertTrue(importer.started.isCompleted)
        assertEquals(listOf("loc-1"), importer.importedAttachIds)
        assertEquals(CloudOfflinePhase.DOWNLOADING, manager.offlineDownloadStates.value["loc-1"]?.phase)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertEquals(null, repo.data.value.tracks.single().audioPath)

        // Backgrounding cancels the poller, not the user-requested download.
        manager.setAppForeground(false)
        runCurrent()
        assertFalse(importer.gate.isCompleted)
        assertEquals(CloudOfflinePhase.DOWNLOADING, manager.offlineDownloadStates.value["loc-1"]?.phase)

        importer.gate.complete(Unit)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue("download should finish after backgrounding", !updated.audioPath.isNullOrBlank())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
    }

    @Test
    fun `poller keeps checking other pending ids while an offline download is in flight`() = runTest {
        val server = FakeCloudServer()
        val offlineTrack = cloudTrack(id = "loc-offline", cloudTrackId = "tr-offline")
        val streamTrack = cloudTrack(id = "loc-stream", cloudTrackId = "tr-stream", title = "Stream Me")
        server.statuses["tr-offline"] = availableStatus("tr-offline")
        val repo = FakeCloudRepository(
            AppData(tracks = listOf(offlineTrack, streamTrack), cloud = cloudState()),
            tempFolder.root,
        )
        val importer = GatedImporter()
        val manager = newManager(repo, server, importer)

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(streamTrack))
        runCurrent()
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(offlineTrack)))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertTrue(importer.started.isCompleted)
        assertEquals(listOf("tr-stream"), repo.data.value.cloud.pendingStatusTrackIds)

        // While the download is suspended, the poller keeps ticking for the remaining stream track.
        advanceTimeBy(30_000)
        runCurrent()
        assertEquals(2, server.statusRequests.size)
        assertEquals(listOf("tr-stream"), server.statusRequests.last())

        importer.gate.complete(Unit)
        runCurrent()
        assertTrue(!repo.data.value.tracks.first { it.id == "loc-offline" }.audioPath.isNullOrBlank())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        manager.setAppForeground(false)
    }

    @Test
    fun `repeated explicit download while a ready track is downloading does not start a second download`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack(cloudAudioAvailable = true, cloudAudioStatus = "available")
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = GatedImporter()
        val manager = newManager(repo, server, importer)

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        assertTrue(importer.started.isCompleted)
        assertEquals(listOf("tr-1"), server.audioRequests)

        // Second tap while the first download is suspended in the importer.
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        assertEquals("duplicate tap must not redownload", listOf("tr-1"), server.audioRequests)
        assertEquals(listOf("loc-1"), importer.importedAttachIds)

        importer.gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("loc-1"), importer.importedAttachIds)
        assertTrue(!repo.data.value.tracks.single().audioPath.isNullOrBlank())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
    }

    @Test
    fun `repeated missing track download requests post only one cloud request`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        assertEquals(1, server.requests.count { it.path == "/v1/requests" })
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(CloudOfflinePhase.QUEUED, manager.offlineDownloadStates.value["loc-1"]?.phase)
    }

    @Test
    fun `explicit download for an already stream-queued track queues offline without a duplicate request`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()
        assertEquals(1, server.requests.count { it.path == "/v1/requests" })
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        assertEquals(1, server.requests.count { it.path == "/v1/requests" })
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(CloudOfflinePhase.QUEUED, manager.offlineDownloadStates.value["loc-1"]?.phase)
    }

    @Test
    fun `401 stops polling without throwing and records the auth error`() = runTest {
        val server = FakeCloudServer()
        server.statusUnauthorized = true
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertTrue(repo.data.value.cloud.lastError.isNotBlank())
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)

        advanceTimeBy(3_600_000)
        runCurrent()
        assertEquals("401 must stop the poller", 1, server.statusRequests.size)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `background makes no status requests and foreground resume checks immediately`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        // App is backgrounded (default foreground state).
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()
        advanceTimeBy(600_000)
        runCurrent()
        assertTrue("no status polling while backgrounded", server.statusRequests.isEmpty())
        assertEquals("queue POST still happened", 1, server.requests.count { it.path == "/v1/requests" })

        // Returning to the foreground checks right away.
        manager.setAppForeground(true)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertEquals(listOf("tr-1"), server.statusRequests.single())

        // Going back to the background cancels the next scheduled ticks.
        manager.setAppForeground(false)
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
    }

    @Test
    fun `status check skips scanning the library when no pending offline downloads need mapping`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack(cloudAudioAvailable = false, cloudAudioStatus = "queued")
        val countingTracks = CountingList(listOf(track))
        val repo = FakeCloudRepository(
            AppData(
                tracks = countingTracks,
                cloud = cloudState(pendingStatusTrackIds = listOf("tr-1")),
            ),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())

        manager.setAppForeground(true)
        runCurrent()

        assertEquals(1, server.statusRequests.size)
        assertEquals("status polling must not iterate the whole library", 0, countingTracks.iteratorCalls)
        manager.setAppForeground(false)
    }

    @Test
    fun `found false status is terminal and marks pending offline download failed`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-1"] = CloudTrackStatusDto(id = "tr-1", found = false)
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertFalse(updated.cloudAudioAvailable)
        assertEquals("failed", updated.cloudAudioStatus)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertEquals(1, server.statusRequests.size)

        // Terminal cleanup stops the poller; no further status ticks while foregrounded.
        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `none status is terminal failure for streaming and offline pending tracks`() = runTest {
        val server = FakeCloudServer()
        server.statuses["tr-stream"] = CloudTrackStatusDto(
            id = "tr-stream",
            found = true,
            audioStatus = "none",
            audioAvailable = false,
        )
        server.statuses["tr-offline"] = CloudTrackStatusDto(
            id = "tr-offline",
            found = true,
            audioStatus = "none",
            audioAvailable = false,
        )
        val streamTrack = cloudTrack(id = "loc-stream", cloudTrackId = "tr-stream", title = "Stream Me")
        val offlineTrack = cloudTrack(id = "loc-offline", cloudTrackId = "tr-offline", title = "Download Me")
        val repo = FakeCloudRepository(
            AppData(tracks = listOf(streamTrack, offlineTrack), cloud = cloudState()),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(streamTrack))
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(offlineTrack)))
        runCurrent()

        advanceTimeBy(15_000)
        runCurrent()

        val byId = repo.data.value.tracks.associateBy { it.id }
        assertFalse(byId.getValue("loc-stream").cloudAudioAvailable)
        assertEquals("failed", byId.getValue("loc-stream").cloudAudioStatus)
        assertFalse(byId.getValue("loc-offline").cloudAudioAvailable)
        assertEquals("failed", byId.getValue("loc-offline").cloudAudioStatus)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-offline"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())

        advanceTimeBy(600_000)
        runCurrent()
        assertEquals(1, server.statusRequests.size)
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `failed streaming queue request clears optimistic pending state and stops polling`() = runTest {
        val server = FakeCloudServer()
        server.requestFailuresRemaining = 1
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()
        val flushesBefore = repo.syncStateFlushes

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        assertEquals(1, server.requests.count { it.path == "/v1/requests" })
        val updated = repo.data.value.tracks.single()
        assertFalse(updated.cloudAudioAvailable)
        assertEquals("failed", updated.cloudAudioStatus)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue("failure cleanup must persist state", repo.syncStateFlushes > flushesBefore)

        advanceTimeBy(600_000)
        runCurrent()
        assertTrue("failed request must stop the poller", server.statusRequests.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `failed explicit download request marks affected offline tracks failed and clears pending`() = runTest {
        val server = FakeCloudServer()
        server.requestFailuresRemaining = 1
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()
        val flushesBefore = repo.syncStateFlushes

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertFalse(updated.cloudAudioAvailable)
        assertEquals("failed", updated.cloudAudioStatus)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue("failure cleanup must persist state", repo.syncStateFlushes > flushesBefore)

        advanceTimeBy(600_000)
        runCurrent()
        assertTrue("failed request must stop the poller", server.statusRequests.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `failed album download request marks all affected tracks failed`() = runTest {
        val server = FakeCloudServer()
        server.requestFailuresRemaining = 1
        val first = cloudTrack(id = "loc-1", cloudTrackId = "tr-1", title = "Song One")
        val second = cloudTrack(id = "loc-2", cloudTrackId = "tr-2", title = "Song Two")
        val repo = FakeCloudRepository(
            AppData(tracks = listOf(first, second), cloud = cloudState()),
            tempFolder.root,
        )
        val manager = newManager(repo, server, RecordingImporter())

        manager.setAppForeground(true)
        assertTrue(
            manager.requestOfflineDownload(
                kind = "album",
                tracks = listOf(first, second),
                artistName = "Anathema",
                albumTitle = "Alternative 4",
            ),
        )
        runCurrent()

        val byId = repo.data.value.tracks.associateBy { it.id }
        assertEquals("failed", byId.getValue("loc-1").cloudAudioStatus)
        assertEquals("failed", byId.getValue("loc-2").cloudAudioStatus)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-2"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        manager.setAppForeground(false)
    }

    @Test
    fun `requestStreamingQueue queues and links an unlinked track by metadata`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIdByTitle["Shoot First"] = "tr-shoot"
        server.requestArtistId = "ar-cloud-pineapple"
        server.requestAlbumId = "al-cloud-tightly"
        server.statuses["tr-shoot"] = availableStatus("tr-shoot")
        val track = catalogTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        runCurrent()

        val request = server.requests.single()
        assertEquals("/v1/requests", request.path)
        val body = json.decodeFromString(CloudDownloadRequestDto.serializer(), request.body)
        assertEquals("track", body.kind)
        assertEquals("The Pineapple Thief", body.artist)
        assertEquals("Tightly Unwound", body.album)
        assertEquals("Shoot First", body.title)
        assertNull(body.trackId)
        val linked = repo.data.value.tracks.single()
        assertEquals("tr-shoot", linked.cloudTrackId)
        assertEquals("ar-cloud-pineapple", linked.cloudArtistId)
        assertEquals("al-cloud-tightly", linked.cloudAlbumId)
        assertEquals("queued", linked.cloudAudioStatus)
        assertFalse(linked.cloudAudioAvailable)
        assertEquals(listOf("tr-shoot"), repo.data.value.cloud.pendingStatusTrackIds)
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())

        advanceTimeBy(15_000)
        runCurrent()
        val ready = repo.data.value.tracks.single()
        assertTrue(ready.cloudAudioAvailable)
        assertEquals("available", ready.cloudAudioStatus)
        assertTrue("streaming must not download device audio", server.audioRequests.isEmpty())
        assertTrue(importer.importedAttachIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `requestOfflineDownload queues links and auto-downloads an unlinked track`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIdByTitle["Shoot First"] = "tr-shoot"
        server.requestArtistId = "ar-cloud-pineapple"
        server.requestAlbumId = "al-cloud-tightly"
        server.statuses["tr-shoot"] = availableStatus("tr-shoot")
        val track = catalogTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        val messages = collectMessages(manager)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        assertEquals(listOf("loc-cat"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(
            CloudOfflineDownloadState("loc-cat", CloudOfflinePhase.QUEUED),
            manager.offlineDownloadStates.value["loc-cat"],
        )
        runCurrent()

        val request = server.requests.single()
        assertEquals("/v1/requests", request.path)
        val body = json.decodeFromString(CloudDownloadRequestDto.serializer(), request.body)
        assertEquals("track", body.kind)
        assertEquals("The Pineapple Thief", body.artist)
        assertEquals("Tightly Unwound", body.album)
        assertEquals("Shoot First", body.title)
        assertNull(body.trackId)
        val linked = repo.data.value.tracks.single()
        assertEquals("tr-shoot", linked.cloudTrackId)
        assertEquals("ar-cloud-pineapple", linked.cloudArtistId)
        assertEquals("al-cloud-tightly", linked.cloudAlbumId)
        assertEquals("queued", linked.cloudAudioStatus)
        assertEquals(listOf("tr-shoot"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-cat"), repo.data.value.cloud.pendingOfflineDownloadIds)

        advanceTimeBy(15_000)
        runCurrent()
        val updated = repo.data.value.tracks.single()
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
        assertFalse(updated.audioPath.isNullOrBlank())
        assertEquals(listOf("loc-cat"), importer.importedAttachIds)
        assertEquals(listOf("tr-shoot"), server.audioRequests)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `repeated unlinked download requests post only one cloud request`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIdByTitle["Shoot First"] = "tr-shoot"
        val track = catalogTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())

        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        assertEquals(1, server.requests.count { it.path == "/v1/requests" })
        assertEquals("tr-shoot", repo.data.value.tracks.single().cloudTrackId)
        assertEquals(listOf("loc-cat"), repo.data.value.cloud.pendingOfflineDownloadIds)
    }

    @Test
    fun `failed unlinked download request marks offline failed and clears pending`() = runTest {
        val server = FakeCloudServer()
        server.requestFailuresRemaining = 1
        val track = catalogTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        val failed = repo.data.value.tracks.single()
        assertTrue(failed.cloudTrackId.isNullOrBlank())
        assertEquals(CloudOfflinePhase.FAILED, manager.offlineDownloadStates.value["loc-cat"]?.phase)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        advanceTimeBy(600_000)
        runCurrent()
        assertTrue(server.statusRequests.isEmpty())
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `saveConfig clears pending work and stops polling when the server URL changes`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        val messages = collectMessages(manager)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(CloudOfflinePhase.QUEUED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        val flushesBefore = repo.syncStateFlushes

        val newBaseUrl = "https://cloud2.example"
        val newToken = "new-test-token-9876543210"
        assertTrue(manager.saveConfig(newBaseUrl, newToken, enabled = true))

        assertEquals(newBaseUrl, repo.data.value.cloud.baseUrl)
        assertEquals(newToken, repo.data.value.cloud.token)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())
        assertTrue(repo.syncStateFlushes > flushesBefore)

        advanceTimeBy(600_000)
        runCurrent()
        assertTrue("credential change must stop polling stale ids", server.statusRequests.isEmpty())
        assertTrue(messages.none { it.contains(newToken) || it.contains(token) })
    }

    @Test
    fun `saveConfig clears pending work and stops polling when the token changes`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)

        val newToken = "replacement-token-0123456789"
        assertTrue(manager.saveConfig(baseUrl, newToken, enabled = true))

        assertEquals(baseUrl, repo.data.value.cloud.baseUrl)
        assertEquals(newToken, repo.data.value.cloud.token)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(repo.data.value.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(manager.offlineDownloadStates.value.isEmpty())

        advanceTimeBy(600_000)
        runCurrent()
        assertTrue(server.statusRequests.isEmpty())
    }

    @Test
    fun `saveConfig keeps pending work when server URL and token are unchanged`() = runTest {
        val server = FakeCloudServer()
        val track = cloudTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()

        assertTrue(manager.saveConfig(baseUrl, token, enabled = true))
        assertEquals(listOf("tr-1"), repo.data.value.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), repo.data.value.cloud.pendingOfflineDownloadIds)
        assertEquals(CloudOfflinePhase.QUEUED, manager.offlineDownloadStates.value["loc-1"]?.phase)
        manager.setAppForeground(false)
    }

    @Test
    fun `requestStreamingQueue marks already-archived audio available immediately`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIds = listOf("tr-1")
        server.requestQueued = 0
        server.requestAlreadyAvailable = 1
        server.requestAudioAvailable = true
        val track = cloudTrack(cloudAudioAvailable = false, cloudAudioStatus = "")
            .copy(isrc = "QZ4JJ1653119", durationMs = 330_000L)
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val manager = newManager(repo, server, RecordingImporter())
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestStreamingQueue(track))
        runCurrent()

        val updated = repo.data.value.tracks.single()
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue("no status poll needed for archived audio", server.statusRequests.isEmpty())
        val body = json.decodeFromString(CloudDownloadRequestDto.serializer(), server.requests.single().body)
        assertEquals("QZ4JJ1653119", body.isrc)
        assertEquals(330_000L, body.durationMs)
    }

    @Test
    fun `requestOfflineDownload downloads an unlinked track immediately when audio is archived`() = runTest {
        val server = FakeCloudServer()
        server.requestTrackIdByTitle["Shoot First"] = "tr-shoot"
        server.requestArtistId = "ar-cloud-pineapple"
        server.requestAlbumId = "al-cloud-tightly"
        server.requestTrackIds = listOf("tr-shoot")
        server.requestQueued = 0
        server.requestAlreadyAvailable = 1
        server.requestAudioAvailable = true
        val track = catalogTrack()
        val repo = FakeCloudRepository(AppData(tracks = listOf(track), cloud = cloudState()), tempFolder.root)
        val importer = RecordingImporter()
        val manager = newManager(repo, server, importer)
        runCurrent()

        manager.setAppForeground(true)
        assertTrue(manager.requestOfflineDownload(kind = "track", tracks = listOf(track)))
        runCurrent()
        advanceUntilIdle()

        val linked = repo.data.value.tracks.single()
        assertEquals("tr-shoot", linked.cloudTrackId)
        assertEquals("available", linked.cloudAudioStatus)
        assertTrue(linked.cloudAudioAvailable)
        assertTrue(repo.data.value.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue("archived audio must not wait for status polling", server.statusRequests.isEmpty())
        assertTrue(importer.importedAttachIds.contains("loc-cat"))
        val body = json.decodeFromString(
            CloudDownloadRequestDto.serializer(),
            server.requests.first { it.path == "/v1/requests" }.body,
        )
        assertEquals(200_000L, body.durationMs)
        assertEquals(listOf("The Pineapple Thief"), body.artists)
    }
}
