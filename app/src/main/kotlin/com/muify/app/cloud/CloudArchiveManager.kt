package com.muify.app.cloud

import com.muify.app.data.LocalImportSource
import com.muify.app.debug.Diagnostics
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Hook used by the smart downloader to try cloud audio before the legal/torrent pipeline. */
interface CloudAudioFetcher {
    suspend fun downloadCloudAudioForTrack(
        track: Track,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): Boolean
}

data class CloudArchiveProgress(
    val running: Boolean = false,
    val phase: String = "",
    val message: String = "",
    val artistsFetched: Int = 0,
    val albumsFetched: Int = 0,
    val tracksFetched: Int = 0,
    val tracksAdded: Int = 0,
    val tracksUpdated: Int = 0,
    /** Cloud tracks with available audio that need a local download this sync. */
    val audioTotal: Int = 0,
    val audioDownloaded: Int = 0,
    val audioFailed: Int = 0,
    /** Bytes downloaded / total bytes of the cloud audio file currently transferring. */
    val audioBytesDownloaded: Long = 0L,
    val audioBytesTotal: Long = 0L,
    val currentTrack: String = "",
    val error: String? = null,
)

/**
 * Syncs the user's Muify Cloud archive into the local library and downloads available cloud audio.
 *
 * A sync fetches `/v1/stats`, paginates `/v1/archive/{artists,albums,tracks}`, merges the result
 * through [CloudMerge] (cloud wins on conflicts, local-only data and playlists are never touched)
 * and, when cloud downloads are enabled, streams `/v1/tracks/{id}/audio` for cloud tracks that are
 * missing locally through [CloudAudioImporter]. Local audio files are never deleted.
 */
class CloudArchiveManager(
    private val repository: CloudArchiveRepository,
    private val localImporter: CloudAudioImporter,
    private val client: CloudArchiveClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
) : CloudAudioFetcher {
    private val _progress = MutableStateFlow(CloudArchiveProgress())
    val progress: StateFlow<CloudArchiveProgress> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val running = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private var syncJob: Job? = null

    // Artist names from search/library additions, posted as one debounced /v1/import/spotify batch.
    private val queueLock = Any()
    private val pendingQueueArtists = LinkedHashSet<String>()
    private var queueJob: Job? = null
    private var requestFollowUpJob: Job? = null

    // Automatic sync is intentionally light: one quiet sync on startup and one on returning to the
    // foreground (debounced and cooldown-gated), only while cloud downloads are enabled.
    private val monitorLock = Any()
    @Volatile private var monitoringStarted = false
    @Volatile private var appForeground = false
    private var autoSyncJob: Job? = null

    /**
     * Checks `GET /health` and `GET /v1/stats` with [rawUrl] and [rawToken]. Emits a user-facing
     * message on failure; never persists anything.
     */
    suspend fun testConnection(rawUrl: String, rawToken: String): Boolean {
        val baseUrl = CloudUrls.normalizeBaseUrl(rawUrl)
        if (baseUrl == null) {
            _messages.tryEmit(INVALID_URL_MESSAGE)
            return false
        }
        val token = rawToken.trim()
        if (token.isBlank()) {
            _messages.tryEmit(TOKEN_REQUIRED_MESSAGE)
            return false
        }
        return try {
            withContext(io) {
                client.health(baseUrl)
                client.stats(baseUrl, token)
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            _messages.tryEmit(safeErrorMessage(error))
            false
        }
    }

    /**
     * Validates the URL/token against `/health` + `/v1/stats` and saves the settings only when the
     * server accepts them. A blank [rawToken] keeps the saved token (so the URL/enabled flag can be
     * changed without retyping it). Emits its own user-facing message.
     */
    suspend fun saveConfig(rawUrl: String, rawToken: String, enabled: Boolean): Boolean {
        val baseUrl = CloudUrls.normalizeBaseUrl(rawUrl)
        if (baseUrl == null) {
            _messages.tryEmit(INVALID_URL_MESSAGE)
            return false
        }
        if (running.get()) {
            _messages.tryEmit("Wait for the current cloud sync to finish before changing settings.")
            return false
        }
        val typedToken = rawToken.trim()
        val activeToken = typedToken.ifBlank { repository.data.value.cloud.token }
        if (activeToken.isBlank()) {
            _messages.tryEmit(TOKEN_REQUIRED_MESSAGE)
            return false
        }
        val snapshot = try {
            withContext(io) {
                client.health(baseUrl)
                client.stats(baseUrl, activeToken).toSnapshot()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val message = safeErrorMessage(error)
            withContext(io) {
                repository.updateCloudState { state -> state.copy(lastError = message) }
            }
            _messages.tryEmit(message)
            return false
        }
        if (running.get()) {
            _messages.tryEmit("Wait for the current cloud sync to finish before changing settings.")
            return false
        }
        withContext(io) {
            repository.updateCloudState { current ->
                current.copy(
                    baseUrl = baseUrl,
                    token = activeToken,
                    enabled = enabled,
                    lastError = "",
                    lastStats = snapshot,
                )
            }
            repository.flush()
        }
        _messages.tryEmit(
            when {
                typedToken.isNotEmpty() && enabled -> "Cloud archive connected — downloads enabled."
                typedToken.isNotEmpty() -> "Cloud archive connected. Tap Sync now to merge the archive."
                enabled -> "Cloud archive settings saved — downloads enabled."
                else -> "Cloud archive settings saved."
            },
        )
        return true
    }

    /** Toggles "use cloud for missing downloads". Requires a saved token. */
    fun setEnabled(enabled: Boolean) {
        val current = repository.data.value.cloud
        if (enabled && current.token.isBlank()) {
            _messages.tryEmit("Save your cloud archive token first.")
            return
        }
        if (current.enabled == enabled) return
        scope.launch(io) {
            repository.updateCloudState { state ->
                if (state.token == current.token) state.copy(enabled = enabled) else state
            }
        }
        _messages.tryEmit(
            if (enabled) {
                "Cloud downloads enabled — missing tracks try Muify Cloud first."
            } else {
                "Cloud downloads disabled — synced songs stay in your library."
            },
        )
    }

    /**
     * Clears the cloud token and disables cloud downloads. Synced tracks, downloaded cloud audio,
     * metadata and playlists stay in the library. Cancels an in-flight sync; generation guards keep
     * that run from writing state back after disconnecting.
     */
    fun disconnect() {
        val current = repository.data.value.cloud
        if (current.token.isBlank()) {
            _messages.tryEmit("No cloud archive is connected")
            return
        }
        val myGeneration = generation.incrementAndGet()
        syncJob?.cancel()
        syncJob = null
        scope.launch(io) {
            repository.updateCloudState { state ->
                if (generation.get() == myGeneration) {
                    CloudArchiveState(baseUrl = state.baseUrl, enabled = false, lastStats = state.lastStats)
                } else {
                    state
                }
            }
            if (generation.get() == myGeneration) {
                _progress.value = CloudArchiveProgress()
                _messages.tryEmit("Cloud archive disconnected — synced songs stay in your library")
            }
        }
    }

    /** Starts automatic cloud sync checks for the lifetime of [scope]. */
    fun startMonitoring() {
        val foregroundNow = synchronized(monitorLock) {
            if (monitoringStarted) return
            monitoringStarted = true
            appForeground
        }
        if (foregroundNow) scheduleAutoSync("startup", AUTO_SYNC_START_DELAY_MS)
    }

    /** Records the foreground lifecycle; a resume triggers a debounced, cooldown-gated check. */
    fun setAppForeground(foreground: Boolean) {
        val startNow = synchronized(monitorLock) {
            if (appForeground == foreground) return
            appForeground = foreground
            if (foreground) {
                monitoringStarted
            } else {
                autoSyncJob?.cancel()
                autoSyncJob = null
                requestFollowUpJob?.cancel()
                requestFollowUpJob = null
                false
            }
        }
        if (startNow) {
            scheduleAutoSync("resume", AUTO_SYNC_DEBOUNCE_MS)
            // A follow-up requested just before backgrounding resumes once the app is visible;
            // network syncs never wake the radio in the background.
            if (repository.data.value.cloud.pendingCloudTrackIds.isNotEmpty()) {
                scheduleRequestFollowUp()
            }
        }
    }

    private fun scheduleAutoSync(trigger: String, delayMs: Long) {
        synchronized(monitorLock) {
            if (!monitoringStarted || !appForeground) return
            if (autoSyncJob?.isActive == true) return
            autoSyncJob = scope.launch {
                delay(delayMs)
                autoSync(trigger)
            }
        }
    }

    /** One quiet automatic sync attempt (enabled + connected + foreground + outside cooldown). */
    fun autoSync(trigger: String) {
        if (!appForeground) return
        val state = repository.data.value.cloud
        if (state.token.isBlank() || !state.enabled) return
        if (running.get()) return
        val last = state.lastSyncAt
        if (last > 0L && now() - last < AUTO_SYNC_COOLDOWN_MS) return
        syncNow(trigger)
    }

    /**
     * Starts a cloud sync on the IO dispatcher. Overlapping calls are rejected. Returns the
     * started job (or null when the sync could not start) so tests can await completion.
     */
    fun syncNow(trigger: String = "manual"): Job? {
        val state = repository.data.value.cloud
        val announceAlways = trigger == "manual" || trigger == "connect"
        if (state.token.isBlank()) {
            if (trigger == "manual") _messages.tryEmit("Connect your cloud archive first.")
            return null
        }
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl)
        if (baseUrl == null) {
            if (announceAlways) _messages.tryEmit(INVALID_URL_MESSAGE)
            return null
        }
        if (!running.compareAndSet(false, true)) {
            if (announceAlways) _messages.tryEmit("Cloud archive sync is already running")
            return null
        }
        val myGeneration = generation.get()
        val token = state.token
        val job = scope.launch(io) {
            var finalProgress: CloudArchiveProgress? = null
            try {
                finalProgress = runSync(myGeneration, token, baseUrl, trigger)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Diagnostics.logThrowable("cloud-sync", error, "sync failed trigger=$trigger")
                finalProgress = failSync(myGeneration, token, safeErrorMessage(error))
            } finally {
                val progress = finalProgress ?: CloudArchiveProgress(running = false)
                _progress.update { current ->
                    if (generation.get() == myGeneration && repository.data.value.cloud.token == token) progress else current
                }
                running.set(false)
            }
        }
        syncJob = job
        return job
    }

    /**
     * Resolves cloud-shaped track ids (for example `tr-...` from the Cloud Archive playlist or
     * a synced backup) that are missing from the local library by fetching
     * `GET /v1/tracks/{id}`. Fetched metadata-only tracks are added to the library so paged
     * playlist rows stay interactive and can download their cloud audio. Local-only ids and
     * network failures are skipped; at most [CLOUD_TRACK_FETCH_PARALLELISM] requests run at once.
     */
    suspend fun resolveTracks(ids: Collection<String>): Map<String, Track> = withContext(io) {
        val requested = ids
            .map { it.trim() }
            .filter { it.startsWith(CLOUD_TRACK_ID_PREFIX, ignoreCase = true) }
            .distinct()
        if (requested.isEmpty()) return@withContext emptyMap()
        val state = repository.data.value.cloud
        if (state.token.isBlank()) return@withContext emptyMap()
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl) ?: return@withContext emptyMap()
        val token = state.token
        val albumProfiles = repository.data.value.albumProfiles
        val localAlbumIdByCloudId = albumProfiles.values.mapNotNull { profile ->
            profile.cloudAlbumId?.takeIf { it.isNotBlank() }?.let { it to profile.albumId }
        }.toMap()
        val fetched = coroutineScope {
            val gate = Semaphore(CLOUD_TRACK_FETCH_PARALLELISM)
            requested.map { id ->
                async {
                    gate.withPermit {
                        val dto = try {
                            client.track(baseUrl, token, id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            null
                        } ?: return@withPermit null
                        if (dto.id.isBlank() && dto.title.isBlank()) return@withPermit null
                        val mapped = dto.toLibraryTrack(requestedId = id)
                        // Prefer the local album id (matched by cloud id, then canonical
                        // title/artist) so fetched tracks group with existing local albums.
                        val canonicalAlbumId = AlbumIdentity.canonicalId(
                            mapped.albumTitle,
                            mapped.artists.firstOrNull()?.name,
                        )
                        val localAlbumId = dto.albumId?.takeIf { it.isNotBlank() }?.let { localAlbumIdByCloudId[it] }
                            ?: albumProfiles[canonicalAlbumId]?.albumId
                            ?: canonicalAlbumId
                        val coverUrl = mapped.coverUrl
                            ?: albumProfiles[localAlbumId]?.coverUrl
                            ?: albumProfiles[canonicalAlbumId]?.coverUrl
                        id to mapped.copy(albumId = localAlbumId, coverUrl = coverUrl)
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (fetched.isEmpty()) return@withContext emptyMap()
        if (repository.data.value.cloud.token != token) return@withContext emptyMap()
        val stored = repository.addMissingCloudTracks(fetched.map { it.second }).associateBy { it.id }
        fetched.mapNotNull { (id, cloudTrack) ->
            (stored[id] ?: cloudTrack).let { id to it }
        }.toMap()
    }

    /**
     * Downloads `/v1/tracks/{cloudTrackId}/audio` for [track] and attaches it via
     * [LocalFileImporter] (cloud source wins). Returns false when cloud downloads are disabled,
     * the track has no cloud audio, or the download/import fails so callers can fall back.
     */
    override suspend fun downloadCloudAudioForTrack(
        track: Track,
        onProgress: ((Long, Long) -> Unit)?,
    ): Boolean {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) return false
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl) ?: return false
        if (track.cloudTrackId.isNullOrBlank() || !track.cloudAudioAvailable) return false
        val latest = repository.data.value.track(track.id) ?: track
        if (isPlayable(latest)) return true
        val ok = try {
            withContext(io) { downloadAndAttach(latest, baseUrl, state.token, generation.get(), onProgress) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
        if (ok) removePendingCloudTracks(listOf(latest.id))
        return ok
    }

    /** `POST /v1/artists/{id}/enqueue`: asks the cloud server to fetch that artist's missing audio. */
    suspend fun enqueueArtist(artistId: String): Int {
        val state = repository.data.value.cloud
        if (state.token.isBlank()) {
            _messages.tryEmit("Connect your cloud archive first.")
            return 0
        }
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl)
        if (baseUrl == null) {
            _messages.tryEmit(INVALID_URL_MESSAGE)
            return 0
        }
        if (artistId.isBlank()) return 0
        return try {
            val result = withContext(io) { client.enqueueArtist(baseUrl, state.token, artistId) }
            _messages.tryEmit(
                "Queued ${result.queued} ${if (result.queued == 1) "track" else "tracks"} for audio download on the cloud server",
            )
            result.queued
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            _messages.tryEmit(safeErrorMessage(error))
            0
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Sync pipeline
    // ---------------------------------------------------------------------------------------------

    private fun addPendingCloudTracks(trackIds: Collection<String>) {
        val cleaned = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return
        scope.launch(io) {
            repository.updateCloudState { state ->
                if (state.token.isBlank()) state
                else state.copy(pendingCloudTrackIds = (state.pendingCloudTrackIds + cleaned).distinct())
            }
        }
    }

    private fun removePendingCloudTracks(trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        val remove = trackIds.toSet()
        scope.launch(io) {
            repository.updateCloudState { state ->
                val remaining = state.pendingCloudTrackIds.filterNot { it in remove }
                if (remaining == state.pendingCloudTrackIds) state else state.copy(pendingCloudTrackIds = remaining)
            }
        }
    }

    /**
     * Requests a top-priority cloud download for the tracks behind a song/album/artist download
     * button. Local track ids are remembered so the next sync only fetches the cloud audio the
     * user asked for (never the whole archive).
     */
    fun requestCloudDownload(
        kind: String,
        tracks: Collection<Track>,
        artistName: String = "",
        albumTitle: String = "",
    ): Boolean {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) return false
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl) ?: return false
        val usable = tracks.filter { it.id.isNotBlank() }
        if (usable.isEmpty()) return false
        addPendingCloudTracks(usable.map { it.id })
        val first = usable.first()
        val normalizedKind = kind.lowercase()
        val artist = artistName.ifBlank { first.artists.firstOrNull()?.name.orEmpty() }
        val album = albumTitle.ifBlank {
            first.albumTitle.takeUnless {
                it.isBlank() || it.equals(UNKNOWN_ALBUM, ignoreCase = true) || it.equals("unknown", ignoreCase = true)
            }.orEmpty()
        }
        val token = state.token
        val myGeneration = generation.get()
        scope.launch {
            try {
                val result = withContext(io) {
                    client.requestDownload(
                        baseUrl = baseUrl,
                        token = token,
                        kind = normalizedKind,
                        artist = artist,
                        album = album,
                        title = if (normalizedKind == "track") first.title else "",
                        artistId = if (normalizedKind == "artist") first.cloudArtistId else null,
                        albumId = if (normalizedKind == "album") first.cloudAlbumId else null,
                        trackId = if (normalizedKind == "track") first.cloudTrackId else null,
                    )
                }
                if (generation.get() == myGeneration) {
                    _messages.tryEmit(requestMessage(normalizedKind, first, artist, album, result))
                }
                scheduleRequestFollowUp()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _messages.tryEmit("Couldn't queue the download in Muify Cloud: ${safeErrorMessage(error)}")
            }
        }
        return true
    }

    /**
     * After a download request, quietly re-sync on a shrinking schedule (15s, 30s, 60s, 2m, 5m)
     * so requested audio lands quickly (instead of waiting for the next 10-minute automatic
     * sync) without a full archive pull every 15 seconds. Follow-ups run only while foregrounded
     * and stop as soon as no requested tracks remain pending.
     */
    private fun scheduleRequestFollowUp() {
        synchronized(monitorLock) {
            if (!appForeground) return
            if (requestFollowUpJob?.isActive == true) return
            val state = repository.data.value.cloud
            if (state.token.isBlank() || state.pendingCloudTrackIds.isEmpty()) return
            requestFollowUpJob = scope.launch {
                for (delayMs in REQUEST_FOLLOW_UP_DELAYS_MS) {
                    delay(delayMs)
                    if (!appForeground) return@launch
                    val latest = repository.data.value.cloud
                    if (latest.token.isBlank() || latest.pendingCloudTrackIds.isEmpty()) return@launch
                    if (running.get()) continue
                    syncNow(trigger = "request-follow-up")
                }
            }
        }
    }

    private fun requestMessage(
        kind: String,
        track: Track,
        artist: String,
        album: String,
        result: CloudDownloadRequestResultDto,
    ): String = when {
        result.queued > 0 && kind == "track" ->
            "Queued “${track.title}” at the top of the Muify Cloud download queue"
        result.queued > 0 && kind == "album" ->
            "Queued “$album” for cloud download (${result.queued} ${if (result.queued == 1) "track" else "tracks"})"
        result.queued > 0 ->
            "Queued “$artist” for cloud download (${result.queued} ${if (result.queued == 1) "track" else "tracks"})"
        result.alreadyQueued > 0 -> "Already queued in Muify Cloud — it downloads to this phone when ready"
        result.alreadyAvailable > 0 -> "Available in Muify Cloud — downloading now"
        else -> "Sent the download request to Muify Cloud"
    }

    /** Queues the artists of [tracks] in the cloud provider archive queue. */
    fun queueArtistsForTracks(tracks: Collection<Track>) {
        queueArtists(tracks.flatMap { track -> track.artists.map { it.name } })
    }

    /**
     * Queue [names] in the cloud provider archive queue. Calls are batched (1.5 s debounce) and
     * sent as `POST /v1/import/spotify`; existing artists are idempotent on the server, new ones
     * become pending artists that the worker crawls and queues for audio download.
     */
    fun queueArtists(names: Collection<String>) {
        val cleaned = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return
        if (repository.data.value.cloud.token.isBlank()) return
        synchronized(queueLock) {
            pendingQueueArtists.addAll(cleaned)
            if (queueJob?.isActive == true) return
            queueJob = scope.launch {
                delay(QUEUE_DEBOUNCE_MS)
                val batch = synchronized(queueLock) {
                    val copy = pendingQueueArtists.toList()
                    pendingQueueArtists.clear()
                    copy
                }
                val latest = repository.data.value.cloud
                val baseUrl = CloudUrls.normalizeBaseUrl(latest.baseUrl) ?: return@launch
                if (latest.token.isBlank() || batch.isEmpty()) return@launch
                try {
                    val result = withContext(io) {
                        client.importSpotify(baseUrl, latest.token, playlist = batch, requested = true)
                    }
                    if (result.total > 0) {
                        _messages.tryEmit(
                            "Queued ${result.total} ${if (result.total == 1) "artist" else "artists"} in the cloud archive",
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    synchronized(queueLock) { pendingQueueArtists.addAll(batch) }
                    _messages.tryEmit("Couldn't queue artists in the cloud archive: ${safeErrorMessage(error)}")
                }
            }
        }
    }

    private suspend fun runSync(
        myGeneration: Long,
        token: String,
        baseUrl: String,
        trigger: String,
    ): CloudArchiveProgress {
        if (!isCurrent(myGeneration, token)) throw CancellationException("Cloud connection changed")
        updateProgress(myGeneration) {
            CloudArchiveProgress(running = true, phase = "Checking", message = "Checking the cloud archive…")
        }
        val stats = client.stats(baseUrl, token)
        val snapshot = stats.toSnapshot()
        withContext(io) {
            // In-memory only: mergeCloudCatalog()/end-of-sync persistence will write this along
            // with the rest of the sync result, avoiding an extra whole-library rewrite here.
            repository.updateCloudState(persist = false) { current ->
                if (generation.get() == myGeneration && current.token == token) current.copy(lastStats = snapshot) else current
            }
        }

        val since = repository.data.value.cloud.lastCatalogSyncAt.coerceAtLeast(0L)
        Diagnostics.log(
            "cloud-sync",
            "manifest start trigger=$trigger since=$since statsTracks=${snapshot.tracksTotal} " +
                "statsWithAudio=${snapshot.tracksWithAudio} ${Diagnostics.memorySummary()}",
        )
        var latestServerTime = 0L
        val onServerTime: (Long) -> Unit = { value ->
            if (value > latestServerTime) latestServerTime = value
        }
        // Only merge cloud entries that match the phone's own library (where cloud wins on
        // conflicts) or that the user explicitly requested. The whole archive is never copied
        // into the phone library, keeping sync fast and memory small enough for big archives.
        val libraryBefore = repository.data.value.tracks
        val localCloudTrackIds = HashSet<String>()
        val localIsrcs = HashSet<String>()
        val localTrackIdentities = HashSet<String>()
        val localArtistKeys = HashSet<String>()
        val localAlbumKeys = HashSet<String>()
        for (track in libraryBefore) {
            track.cloudTrackId?.takeIf { it.isNotBlank() }?.let { localCloudTrackIds += it }
            track.isrc?.trim()?.takeIf { it.isNotEmpty() }?.let { localIsrcs += it.uppercase(Locale.ROOT) }
            val titleNorm = CloudText.normalize(track.title)
            if (titleNorm.isNotEmpty()) {
                for (ref in track.artists) {
                    if (ref.name.isNotBlank()) {
                        localTrackIdentities += CloudText.normalize(ref.name) + "|" + titleNorm
                    }
                }
            }
            for (ref in track.artists) {
                if (ref.name.isNotBlank()) localArtistKeys += CloudMerge.artistKey(ref.name)
            }
            val primaryArtist = track.artists.firstOrNull { it.name.isNotBlank() }?.name
            if (!primaryArtist.isNullOrBlank()) {
                localAlbumKeys += CloudMerge.albumKey(primaryArtist, track.albumTitle)
            }
        }
        for (profile in repository.data.value.artistProfiles.values) {
            profile.name?.takeIf { it.isNotBlank() }?.let { localArtistKeys += CloudMerge.artistKey(it) }
        }
        for (profile in repository.data.value.albumProfiles.values) {
            val title = profile.title
            val artist = profile.artistName
            if (!title.isNullOrBlank() && !artist.isNullOrBlank()) {
                localAlbumKeys += CloudMerge.albumKey(artist, title)
            }
        }
        val localCloudAlbumIds = repository.data.value.albumProfiles.values
            .mapNotNull { it.cloudAlbumId?.takeIf { id -> id.isNotBlank() } }
            .toSet()
        val localCloudArtistIds = repository.data.value.artistProfiles.values
            .mapNotNull { it.cloudArtistId?.takeIf { id -> id.isNotBlank() } }
            .toSet()

        var artistsFetched = 0
        var albumsFetched = 0
        var tracksFetched = 0
        // Artists are tiny (hundreds of docs) and give us the artistId -> name map used for
        // matching albums and tracks; albums and tracks pull incrementally since the watermark.
        val allArtists = fetchAll(
            myGeneration = myGeneration,
            onServerTime = onServerTime,
            onProgress = { count ->
                artistsFetched = count
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = "Reading artists",
                        message = "Reading cloud artists… ($count)",
                        artistsFetched = count,
                    )
                }
            },
        ) { cursor -> client.archiveArtists(baseUrl, token, since = 0L, limit = PAGE_LIMIT, cursor = cursor) }
        val cloudArtistNames = HashMap<String, String>()
        for (artist in allArtists) {
            if (artist.id.isNotBlank() && artist.name.isNotBlank()) cloudArtistNames[artist.id] = artist.name.trim()
        }
        val allAlbums = fetchAll(
            myGeneration = myGeneration,
            onServerTime = onServerTime,
            onProgress = { count ->
                albumsFetched = count
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = "Reading albums",
                        message = "Reading cloud albums… ($count)",
                        artistsFetched = artistsFetched,
                        albumsFetched = count,
                    )
                }
            },
        ) { cursor -> client.archiveAlbums(baseUrl, token, since = since, limit = PAGE_LIMIT, cursor = cursor) }

        fun cloudTrackRelevant(cloud: CloudTrackDto): Boolean {
            if (cloud.id.isNotBlank() && cloud.id in localCloudTrackIds) return true
            val isrc = cloud.isrc?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
            if (isrc != null && isrc in localIsrcs) return true
            val titleNorm = CloudText.normalize(cloud.title)
            if (titleNorm.isEmpty()) return false
            val names = cloud.artists.map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOfNotNull(cloudArtistNames[cloud.artistId]?.takeIf { it.isNotBlank() }) }
            return names.any { name -> (CloudText.normalize(name) + "|" + titleNorm) in localTrackIdentities }
        }

        val tracks = fetchAll(
            myGeneration = myGeneration,
            onServerTime = onServerTime,
            onProgress = { count ->
                tracksFetched = count
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = "Reading tracks",
                        message = "Reading cloud tracks matching your library… ($count)",
                        artistsFetched = artistsFetched,
                        albumsFetched = albumsFetched,
                        tracksFetched = count,
                    )
                }
            },
            filter = { pageTracks -> pageTracks.filter(::cloudTrackRelevant) },
        ) { cursor -> client.archiveTracks(baseUrl, token, since = since, limit = PAGE_LIMIT, cursor = cursor) }

        val relevantAlbumIds = tracks.mapNotNull { it.albumId?.takeIf { id -> id.isNotBlank() } }.toSet()
        val albums = allAlbums.filter { album ->
            if (album.id in localCloudAlbumIds || album.id in relevantAlbumIds) return@filter true
            val artistName = cloudArtistNames[album.artistId]
            artistName != null && CloudMerge.albumKey(artistName, album.title) in localAlbumKeys
        }
        val referencedArtistIds = (tracks.map { it.artistId } + albums.map { it.artistId })
            .filter { it.isNotBlank() }
            .toSet()
        val artists = allArtists.filter { artist ->
            artist.id in localCloudArtistIds ||
                artist.id in referencedArtistIds ||
                CloudMerge.artistKey(artist.name) in localArtistKeys
        }
        Diagnostics.log(
            "cloud-sync",
            "manifest fetched artists=${allArtists.size} albums=${allAlbums.size} " +
                "tracksMerged=${tracks.size} albumsMerged=${albums.size} latestServerTime=$latestServerTime",
        )

        currentCoroutineContext().ensureActive()
        if (!isCurrent(myGeneration, token)) throw CancellationException("Cloud connection changed")

        updateProgress(myGeneration) {
            it.copy(
                running = true,
                phase = "Merging",
                message = if (tracks.isEmpty()) {
                    "No cloud changes match your library…"
                } else {
                    "Merging ${tracks.size} matching cloud ${if (tracks.size == 1) "track" else "tracks"} into your library…"
                },
            )
        }
        val report = repository.mergeCloudCatalog(CloudCatalog(artists, albums, tracks))
        Diagnostics.log(
            "cloud-sync",
            "merged tracksAdded=${report.tracksAdded} tracksUpdated=${report.tracksUpdated} " +
                "artistsAdded=${report.artistsAdded} artistsUpdated=${report.artistsUpdated} " +
                "albumsAdded=${report.albumsAdded} albumsUpdated=${report.albumsUpdated} linked=${report.cloudTracksLinked}",
        )
        updateProgress(myGeneration) {
            it.copy(
                running = true,
                phase = "Merged",
                message = mergeMessage(report),
                tracksAdded = report.tracksAdded,
                tracksUpdated = report.tracksUpdated,
            )
        }

        val audioErrors = ArrayList<String>()
        var audioDownloaded = 0
        var audioFailed = 0
        val downloadedTrackIds = LinkedHashSet<String>()
        val stateNow = repository.data.value.cloud
        val audioEnabled = stateNow.token == token && stateNow.enabled
        val libraryTracks = repository.data.value.tracks
        val libraryIds = libraryTracks.mapTo(HashSet()) { it.id }
        // Only tracks the user explicitly asked to download (download buttons) are fetched;
        // the rest of the archive stays metadata-only on the phone.
        val requestedIds = stateNow.pendingCloudTrackIds.filter { it in libraryIds }.toSet()
        val missingCloudAudio = libraryTracks.filter {
            it.id in requestedIds && !it.cloudTrackId.isNullOrBlank() && it.cloudAudioAvailable && !isPlayable(it)
        }
        val audioTotal = if (audioEnabled) missingCloudAudio.size.coerceAtMost(MAX_AUDIO_DOWNLOADS_PER_SYNC) else 0

        if (audioEnabled && audioTotal > 0) {
            // Newest cloud changes first; at most MAX_AUDIO_DOWNLOADS_PER_SYNC tracks per sync.
            val candidates = missingCloudAudio
                .sortedWith(compareByDescending<Track> { it.cloudUpdatedAt }.thenByDescending { it.addedAt })
                .take(audioTotal)
            updateProgress(myGeneration) {
                it.copy(
                    running = true,
                    phase = "Downloading audio",
                    message = "Downloading $audioTotal cloud ${if (audioTotal == 1) "track" else "tracks"}…",
                    audioTotal = audioTotal,
                    audioDownloaded = 0,
                    audioFailed = 0,
                )
            }
            for (track in candidates) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent(myGeneration, token)) throw CancellationException("Cloud connection changed")
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = "Downloading audio",
                        message = "Downloading “${track.title}”…",
                        currentTrack = track.title,
                        audioTotal = audioTotal,
                        audioDownloaded = audioDownloaded,
                        audioFailed = audioFailed,
                        audioBytesDownloaded = 0L,
                        audioBytesTotal = 0L,
                    )
                }
                var failureReason = ""
                var lastPercent = -1
                val onBytes: (Long, Long) -> Unit = { downloaded, total ->
                    val percent = if (total > 0L) {
                        ((downloaded.coerceAtLeast(0L) * 100L) / total).toInt().coerceIn(0, 100)
                    } else {
                        -1
                    }
                    if (percent != lastPercent) {
                        lastPercent = percent
                        updateProgress(myGeneration) {
                            it.copy(
                                running = true,
                                phase = "Downloading audio",
                                message = if (percent >= 0) {
                                    "Downloading “${track.title}”… $percent%"
                                } else {
                                    "Downloading “${track.title}”…"
                                },
                                currentTrack = track.title,
                                audioTotal = audioTotal,
                                audioDownloaded = audioDownloaded,
                                audioFailed = audioFailed,
                                audioBytesDownloaded = downloaded.coerceAtLeast(0L),
                                audioBytesTotal = total.coerceAtLeast(0L),
                            )
                        }
                    }
                }
                val ok = try {
                    downloadAndAttach(track, baseUrl, token, myGeneration, onBytes)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    failureReason = safeErrorMessage(error)
                    false
                }
                if (ok) {
                    audioDownloaded++
                    downloadedTrackIds += track.id
                } else {
                    audioFailed++
                    audioErrors += if (failureReason.isNotBlank()) "“${track.title}”: $failureReason" else "“${track.title}”: cloud audio couldn't be added"
                }
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = "Downloading audio",
                        message = if (ok) "Added “${track.title}” from cloud" else "Couldn't add “${track.title}” from cloud",
                        currentTrack = "",
                        audioTotal = audioTotal,
                        audioDownloaded = audioDownloaded,
                        audioFailed = audioFailed,
                        audioBytesDownloaded = 0L,
                        audioBytesTotal = 0L,
                    )
                }
            }
        }

        currentCoroutineContext().ensureActive()
        if (!isCurrent(myGeneration, token)) throw CancellationException("Cloud connection changed")
        val audioSkipped = !audioEnabled && requestedIds.isNotEmpty()
        Diagnostics.log("cloud-sync", "audio total=$audioTotal downloaded=$audioDownloaded failed=$audioFailed")
        val summary = buildSummary(report, audioTotal, audioDownloaded, audioFailed, audioSkipped, missingCloudAudio.size)
        val lastError = summarizeErrors(audioErrors)
        val finishedAt = now()
        val linked = repository.data.value.tracks.count { !it.cloudTrackId.isNullOrBlank() }
        val playableNow = repository.data.value.tracks.filter { isPlayable(it) }.mapTo(HashSet()) { it.id }
        val remainingPending = (stateNow.pendingCloudTrackIds + downloadedTrackIds)
            .filter { it in libraryIds && it !in playableNow && it !in downloadedTrackIds }
            .distinct()
        var savedWatermark = repository.data.value.cloud.lastCatalogSyncAt
        withContext(io) {
            repository.updateCloudState { current ->
                if (generation.get() != myGeneration || current.token != token) return@updateCloudState current
                val nextCatalogSync = if (latestServerTime > 0L) {
                    (latestServerTime - INCREMENTAL_OVERLAP_MS).coerceAtLeast(0L)
                } else {
                    current.lastCatalogSyncAt
                }
                savedWatermark = nextCatalogSync
                current.copy(
                    lastSyncAt = finishedAt,
                    lastCatalogSyncAt = nextCatalogSync,
                    lastSummary = summary,
                    lastError = lastError,
                    cloudTracksImported = linked,
                    pendingCloudTrackIds = remainingPending,
                )
            }
            // Persist the watermark immediately instead of waiting for the debounced sidecar
            // write, so a process kill right after sync cannot restart the next sync from 0.
            repository.flushSyncState()
        }
        Diagnostics.log(
            "cloud-sync",
            "done watermark=$savedWatermark lastSyncAt=$finishedAt summary=$summary error=$lastError",
        )
        val announce = trigger == "manual" || trigger == "connect" ||
            report.tracksAdded > 0 || report.tracksUpdated > 0 || audioDownloaded > 0 || audioFailed > 0
        if (announce && generation.get() == myGeneration) {
            val suffix = if (lastError.isNotBlank()) " · $lastError" else ""
            _messages.tryEmit("$summary$suffix")
        }
        return CloudArchiveProgress(
            running = false,
            phase = "Done",
            message = summary,
            artistsFetched = artists.size,
            albumsFetched = albums.size,
            tracksFetched = tracks.size,
            tracksAdded = report.tracksAdded,
            tracksUpdated = report.tracksUpdated,
            audioTotal = audioTotal,
            audioDownloaded = audioDownloaded,
            audioFailed = audioFailed,
            currentTrack = "",
            error = lastError.takeIf { it.isNotBlank() },
        )
    }

    private suspend fun <T> fetchAll(
        myGeneration: Long,
        onProgress: (Int) -> Unit,
        onServerTime: (Long) -> Unit = {},
        filter: (List<T>) -> List<T> = { it },
        fetch: suspend (cursor: String?) -> CloudPage<T>,
    ): List<T> {
        val items = ArrayList<T>()
        val seenCursors = HashSet<String>()
        var cursor: String? = null
        var pages = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = fetch(cursor)
            if (page.serverTime > 0L) onServerTime(page.serverTime)
            items += filter(page.items)
            pages++
            onProgress(items.size)
            val next = page.nextCursor?.takeIf { it.isNotBlank() } ?: return items
            // Never report an incomplete manifest as success: advancing the watermark after a
            // truncated fetch would permanently skip every page that was not read.
            if (pages >= MAX_PAGES_PER_COLLECTION) {
                throw CloudApiException(
                    statusCode = null,
                    errorCode = "incomplete_manifest",
                    message = "The cloud archive manifest is too large to finish in one sync. Try again.",
                )
            }
            if (page.items.isEmpty() || next == cursor || !seenCursors.add(next)) {
                throw CloudApiException(
                    statusCode = null,
                    errorCode = "incomplete_manifest",
                    message = "The cloud archive sent an incomplete manifest. Try again.",
                )
            }
            cursor = next
        }
    }

    /**
     * Downloads one cloud track's audio to a temp file and imports it with `attachTrackId` so it
     * attaches to the existing library track (never creating a duplicate entry or deleting local
     * audio). Verifies the importer could read a positive duration, then marks the track as cloud
     * sourced.
     */
    private suspend fun downloadAndAttach(
        track: Track,
        baseUrl: String,
        token: String,
        myGeneration: Long,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): Boolean {
        val cloudTrackId = track.cloudTrackId?.takeIf { it.isNotBlank() } ?: return false
        val tempDir = File(repository.tmpDir(), "cloud-${UUID.randomUUID()}")
        try {
            if (!tempDir.exists() && !tempDir.mkdirs()) return false
            val rawFile = File(tempDir, "audio.part")
            val download = client.downloadTrackAudio(baseUrl, token, cloudTrackId, rawFile, onProgress = onProgress)
            currentCoroutineContext().ensureActive()
            if (download.bytesWritten <= 0L) return false
            if (generation.get() != myGeneration) return false
            if (repository.data.value.cloud.token != token) return false
            val extension = extensionForContentType(download.contentType)
            val audioFile = File(tempDir, "cloud-$cloudTrackId.$extension")
            if (!rawFile.renameTo(audioFile)) {
                rawFile.copyTo(audioFile, overwrite = true)
                rawFile.delete()
            }
            val importResult = localImporter.importFiles(
                files = listOf(audioFile),
                meta = LocalImportSource(
                    source = SourceKind.CLOUD,
                    attribution = "Muify Cloud archive",
                    attachTrackId = track.id,
                    strictAttach = true,
                    expectedDurationMs = 0L,
                ),
            )
            val attached = importResult.tracks.firstOrNull() ?: return false
            val audioRel = attached.audioPath?.takeIf { it.isNotBlank() } ?: return false
            val updated = repository.attachCloudAudio(track.id, audioRel, attached.localCoverPath) ?: return false
            return !updated.audioPath.isNullOrBlank()
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun failSync(myGeneration: Long, token: String, message: String): CloudArchiveProgress {
        if (isCurrent(myGeneration, token)) {
            Diagnostics.log(
                "cloud-sync",
                "failed message=$message keepingWatermark=${repository.data.value.cloud.lastCatalogSyncAt}",
            )
            try {
                withContext(io) {
                    repository.updateCloudState { current ->
                        if (generation.get() != myGeneration || current.token != token) return@updateCloudState current
                        current.copy(
                            lastSyncAt = now(),
                            lastSummary = "Cloud sync didn't finish",
                            lastError = message,
                        )
                    }
                    repository.flushSyncState()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // The failure is still reported in progress and via messages below.
            }
            if (generation.get() == myGeneration) _messages.tryEmit(message)
        }
        return CloudArchiveProgress(
            running = false,
            phase = "Error",
            message = "Cloud sync didn't finish",
            error = message,
        )
    }

    private fun isCurrent(myGeneration: Long, token: String): Boolean =
        generation.get() == myGeneration && repository.data.value.cloud.token == token

    private fun updateProgress(myGeneration: Long, transform: (CloudArchiveProgress) -> CloudArchiveProgress) {
        _progress.update { current ->
            if (generation.get() == myGeneration) transform(current) else current
        }
    }

    private fun isPlayable(track: Track): Boolean {
        val file = repository.audioFile(track) ?: return false
        return file.exists() && file.length() > 0L
    }

    private fun extensionForContentType(contentType: String): String {
        val type = contentType.lowercase()
        return when {
            type.contains("mpeg") || type.contains("mp3") -> "mp3"
            type.contains("mp4") || type.contains("m4a") || type.contains("aac") -> "m4a"
            type.contains("ogg") || type.contains("opus") -> "ogg"
            type.contains("flac") -> "flac"
            type.contains("wav") -> "wav"
            type.contains("webm") -> "webm"
            else -> "mp3"
        }
    }

    private fun mergeMessage(report: CloudMergeReport): String {
        val parts = ArrayList<String>()
        if (report.tracksAdded > 0) parts += "${report.tracksAdded} ${if (report.tracksAdded == 1) "track" else "tracks"} added"
        if (report.tracksUpdated > 0) parts += "${report.tracksUpdated} updated"
        if (report.artistsAdded > 0) parts += "${report.artistsAdded} ${if (report.artistsAdded == 1) "artist" else "artists"} added"
        if (report.artistsUpdated > 0) parts += "${report.artistsUpdated} ${if (report.artistsUpdated == 1) "artist" else "artists"} updated"
        if (report.albumsAdded > 0) parts += "${report.albumsAdded} ${if (report.albumsAdded == 1) "album" else "albums"} added"
        if (report.albumsUpdated > 0) parts += "${report.albumsUpdated} ${if (report.albumsUpdated == 1) "album" else "albums"} updated"
        return if (parts.isEmpty()) "Cloud archive up to date — nothing new to merge" else "Merged cloud archive: ${parts.joinToString(", ")}"
    }

    private fun buildSummary(
        report: CloudMergeReport,
        audioTotal: Int,
        audioDownloaded: Int,
        audioFailed: Int,
        audioSkipped: Boolean,
        missingCloudAudio: Int,
    ): String {
        val parts = ArrayList<String>()
        if (report.hasChanges) {
            val change = ArrayList<String>()
            if (report.tracksAdded > 0) change += "+${report.tracksAdded} ${if (report.tracksAdded == 1) "track" else "tracks"}"
            if (report.tracksUpdated > 0) change += "${report.tracksUpdated} updated"
            if (report.artistsAdded > 0) change += "${report.artistsAdded} ${if (report.artistsAdded == 1) "artist" else "artists"}"
            if (report.artistsUpdated > 0) change += "${report.artistsUpdated} ${if (report.artistsUpdated == 1) "artist" else "artists"} updated"
            if (report.albumsAdded > 0) change += "${report.albumsAdded} ${if (report.albumsAdded == 1) "album" else "albums"}"
            if (report.albumsUpdated > 0) change += "${report.albumsUpdated} ${if (report.albumsUpdated == 1) "album" else "albums"} updated"
            parts += "Cloud archive merged: ${change.joinToString(", ")}"
        } else {
            parts += "Cloud archive up to date"
        }
        if (audioTotal > 0 || audioDownloaded > 0 || audioFailed > 0) {
            parts += "downloaded $audioDownloaded of $audioTotal cloud ${if (audioTotal == 1) "track" else "tracks"}"
            if (audioFailed > 0) parts += "$audioFailed ${if (audioFailed == 1) "failure" else "failures"}"
        }
        if (audioSkipped) {
            parts += "$missingCloudAudio cloud ${if (missingCloudAudio == 1) "track has" else "tracks have"} audio — enable cloud downloads to fetch"
        }
        if (report.cloudTracksLinked > 0 && missingCloudAudio > MAX_AUDIO_DOWNLOADS_PER_SYNC) {
            parts += "more cloud audio available — sync again"
        }
        return parts.joinToString(" · ")
    }

    private fun summarizeErrors(errors: List<String>): String {
        val unique = errors.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (unique.isEmpty()) return ""
        val shown = unique.take(3).joinToString(" · ")
        val text = if (unique.size > 3) "$shown · +${unique.size - 3} more" else shown
        return text.take(600)
    }

    private fun safeErrorMessage(error: Throwable): String = when (error) {
        is CloudApiException -> error.message?.takeIf { it.isNotBlank() } ?: "Cloud request failed."
        else -> "Cloud archive sync failed. Check the server URL and your connection."
    }

    companion object {
        // Full archive sync: 500 items/page × 500 pages = up to 250k items per collection,
        // covering the current catalogue (585 artists, ~34k albums, ~160k tracks).
        internal const val PAGE_LIMIT = CloudArchiveClient.MAX_PAGE_LIMIT
        internal const val MAX_PAGES_PER_COLLECTION = 500
        private const val MAX_AUDIO_DOWNLOADS_PER_SYNC = 25
        private const val CLOUD_TRACK_ID_PREFIX = "tr-"
        private const val CLOUD_TRACK_FETCH_PARALLELISM = 4
        /** Overlap subtracted from the server watermark so mid-sync updates are re-fetched. */
        internal const val INCREMENTAL_OVERLAP_MS = 60_000L
        private const val QUEUE_DEBOUNCE_MS = 1_500L
        private val REQUEST_FOLLOW_UP_DELAYS_MS = longArrayOf(15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
        private const val AUTO_SYNC_START_DELAY_MS = 2_000L
        private const val AUTO_SYNC_DEBOUNCE_MS = 1_200L
        private const val AUTO_SYNC_COOLDOWN_MS = 10 * 60 * 1000L
        private const val INVALID_URL_MESSAGE = "Enter a valid cloud server URL, for example https://muify.example.com."
        private const val TOKEN_REQUIRED_MESSAGE = "Enter your cloud archive token first."
    }
}
