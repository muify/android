package com.muify.app.cloud

import com.muify.app.data.LocalImportSource
import com.muify.app.debug.Diagnostics
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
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

/** Phase of an explicit offline (device) download for a cloud-linked track. */
enum class CloudOfflinePhase { QUEUED, DOWNLOADING, FAILED }

/**
 * UI-visible state of an explicit offline download, keyed by local track id in
 * [CloudArchiveManager.offlineDownloadStates]. [progress] is a 0..1 fraction while downloading
 * when the server reports a content length, and null when unknown.
 */
data class CloudOfflineDownloadState(
    val trackId: String,
    val phase: CloudOfflinePhase,
    val progress: Float? = null,
)

data class CloudArchiveProgress(
    val running: Boolean = false,
    val phase: String = "",
    val message: String = "",
    val artistsFetched: Int = 0,
    val albumsFetched: Int = 0,
    val tracksFetched: Int = 0,
    val tracksAdded: Int = 0,
    val tracksUpdated: Int = 0,
    /**
     * Legacy audio counters kept for existing settings UI. Sync is catalog-only now, so these
     * stay at 0; offline downloads report progress through [CloudArchiveManager.offlineDownloadStates].
     */
    val audioTotal: Int = 0,
    val audioDownloaded: Int = 0,
    val audioFailed: Int = 0,
    val audioBytesDownloaded: Long = 0L,
    val audioBytesTotal: Long = 0L,
    val currentTrack: String = "",
    val error: String? = null,
)

/**
 * Syncs the user's Muify Cloud archive metadata into the local library and orchestrates cloud
 * queueing/offline downloads and foreground status polling.
 *
 * A sync fetches `/v1/stats`, paginates `/v1/archive/{artists,albums,tracks}` and merges the
 * result through [CloudMerge] (cloud wins on conflicts, local-only data and playlists are never
 * touched). Sync is catalog-only: it never downloads cloud audio. Explicit downloads and stream
 * queues are driven by [requestOfflineDownload] / [requestStreamingQueue], and a foreground
 * [CloudTrackPoller] applies `POST /v1/tracks/status` updates via
 * [CloudArchiveRepository.applyCloudTrackStatuses]. Local audio files are never deleted.
 */
class CloudArchiveManager(
    private val repository: CloudArchiveRepository,
    private val localImporter: CloudAudioImporter,
    private val client: CloudArchiveClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val tokens: CloudTokenProvider? = null,
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) : CloudAudioFetcher {
    private val strings get() = stringsProvider()

    private val _progress = MutableStateFlow(CloudArchiveProgress())
    val progress: StateFlow<CloudArchiveProgress> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _offlineDownloadStates = MutableStateFlow<Map<String, CloudOfflineDownloadState>>(emptyMap())
    val offlineDownloadStates: StateFlow<Map<String, CloudOfflineDownloadState>> = _offlineDownloadStates.asStateFlow()

    // Local track ids with an offline download currently running on [scope]. Guards against
    // duplicate downloads/imports and keeps check-triggered downloads off the poller job.
    private val offlineDownloadsLock = Any()
    private val inFlightOfflineDownloads = HashSet<String>()

    // Unlinked tracks have no cloud id until `/v1/requests` returns one. These in-flight sets stop
    // repeated taps from posting duplicate requests before that response arrives.
    private val unlinkedRequestLock = Any()
    private val inFlightUnlinkedStreaming = HashSet<String>()
    private val inFlightUnlinkedOffline = HashSet<String>()

    private val running = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private var syncJob: Job? = null

    // Artist names from search/library additions, posted as one debounced /v1/import/spotify batch.
    private val queueLock = Any()
    private val pendingQueueArtists = LinkedHashSet<String>()
    private val discoveredSearchArtists = HashSet<String>()
    private var queueJob: Job? = null

    // Automatic sync is intentionally light: one quiet sync on startup and one on returning to the
    // foreground (debounced and cooldown-gated), only while cloud downloads are enabled.
    private val monitorLock = Any()
    @Volatile private var monitoringStarted = false
    @Volatile private var appForeground = false
    private var autoSyncJob: Job? = null
    private val poller = CloudTrackPoller(scope) { performStatusCheck() }

    /**
     * Checks `GET /health` and `GET /v1/stats` with [rawUrl] and [rawToken]. Emits a user-facing
     * message on failure; never persists anything.
     */
    suspend fun testConnection(rawUrl: String, rawToken: String): Boolean {
        val baseUrl = CloudUrls.normalizeBaseUrl(rawUrl)
        if (baseUrl == null) {
            _messages.tryEmit(strings["cloud_manager.invalid_url"])
            return false
        }
        val token = rawToken.trim()
        if (token.isBlank()) {
            _messages.tryEmit(strings["cloud_manager.token_required"])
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
            _messages.tryEmit(strings["cloud_manager.invalid_url"])
            return false
        }
        if (running.get()) {
            _messages.tryEmit(strings["cloud_manager.wait_for_sync"])
            return false
        }
        val typedToken = rawToken.trim()
        val activeToken = when {
            typedToken.isNotEmpty() -> typedToken
            tokens != null -> tokens.currentToken()
            else -> repository.data.value.cloud.token
        }
        if (activeToken.isBlank()) {
            _messages.tryEmit(strings["cloud_manager.token_required"])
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
            _messages.tryEmit(strings["cloud_manager.wait_for_sync"])
            return false
        }
        // The manual API key lives in secure storage; the effective cloud token prefers the
        // signed-in account session when one exists.
        if (tokens != null && typedToken.isNotEmpty()) {
            tokens.setManualToken(typedToken)
        }
        val effectiveToken = tokens?.currentToken() ?: activeToken
        var credentialsChanged = false
        withContext(io) {
            repository.updateCloudState { current ->
                val changed = CloudUrls.normalizeBaseUrl(current.baseUrl) != baseUrl ||
                    current.token != effectiveToken
                credentialsChanged = changed
                current.copy(
                    baseUrl = baseUrl,
                    token = effectiveToken,
                    enabled = enabled,
                    lastError = "",
                    lastStats = snapshot,
                    pendingStatusTrackIds = if (changed) emptyList() else current.pendingStatusTrackIds,
                    pendingOfflineDownloadIds = if (changed) emptyList() else current.pendingOfflineDownloadIds,
                )
            }
            repository.flush()
        }
        if (credentialsChanged) {
            // Pending ids belong to the previous server/token; polling them would 404 forever.
            _offlineDownloadStates.value = emptyMap()
            poller.cancel()
            refreshPoller()
        }
        _messages.tryEmit(
            when {
                typedToken.isNotEmpty() && enabled -> strings["cloud_manager.connected_downloads_enabled"]
                typedToken.isNotEmpty() -> strings["cloud_manager.connected_sync_hint"]
                enabled -> strings["cloud_manager.settings_saved_enabled"]
                else -> strings["cloud_manager.settings_saved"]
            },
        )
        return true
    }

    /** Toggles "use cloud for missing downloads". Requires a saved token. */
    fun setEnabled(enabled: Boolean) {
        val current = repository.data.value.cloud
        if (enabled && current.token.isBlank()) {
            _messages.tryEmit(strings["cloud_manager.save_token_first"])
            return
        }
        if (current.enabled == enabled) return
        if (!enabled) poller.cancel()
        scope.launch(io) {
            repository.updateCloudState { state ->
                if (state.token == current.token) state.copy(enabled = enabled) else state
            }
            if (enabled) refreshPoller()
        }
        _messages.tryEmit(
            if (enabled) {
                strings["cloud_manager.downloads_enabled"]
            } else {
                strings["cloud_manager.downloads_disabled"]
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
        if (current.token.isBlank() && tokens?.currentManualToken().isNullOrBlank()) {
            _messages.tryEmit(strings["cloud_manager.not_connected"])
            return
        }
        tokens?.clearManualToken()
        val myGeneration = generation.incrementAndGet()
        syncJob?.cancel()
        syncJob = null
        poller.cancel()
        _offlineDownloadStates.value = emptyMap()
        scope.launch(io) {
            repository.updateCloudState { state ->
                if (generation.get() == myGeneration) {
                    CloudArchiveState(
                        baseUrl = state.baseUrl,
                        token = tokens?.currentToken().orEmpty(),
                        enabled = false,
                        lastStats = state.lastStats,
                    )
                } else {
                    state
                }
            }
            if (generation.get() == myGeneration) {
                _progress.value = CloudArchiveProgress()
                _messages.tryEmit(strings["cloud_manager.disconnected"])
            }
        }
    }

    /** Starts automatic cloud sync checks and the pending-track poller for the lifetime of [scope]. */
    fun startMonitoring() {
        val foregroundNow = synchronized(monitorLock) {
            if (monitoringStarted) return
            monitoringStarted = true
            appForeground
        }
        if (foregroundNow) scheduleAutoSync("startup", AUTO_SYNC_START_DELAY_MS)
        refreshPoller(immediate = true, resetSchedule = true)
    }

    /**
     * Records the foreground lifecycle. A resume triggers a debounced, cooldown-gated sync and an
     * immediate pending-status check when work is pending; backgrounding cancels the poller.
     */
    fun setAppForeground(foreground: Boolean) {
        val startNow = synchronized(monitorLock) {
            if (appForeground == foreground) return
            appForeground = foreground
            if (foreground) {
                monitoringStarted
            } else {
                autoSyncJob?.cancel()
                autoSyncJob = null
                false
            }
        }
        if (!foreground) {
            poller.cancel()
            return
        }
        if (startNow) scheduleAutoSync("resume", AUTO_SYNC_DEBOUNCE_MS)
        refreshPoller(immediate = true, resetSchedule = true)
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
            if (trigger == "manual") _messages.tryEmit(strings["cloud_manager.connect_first"])
            return null
        }
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl)
        if (baseUrl == null) {
            if (announceAlways) _messages.tryEmit(strings["cloud_manager.invalid_url"])
            return null
        }
        if (!running.compareAndSet(false, true)) {
            if (announceAlways) _messages.tryEmit(strings["cloud_manager.sync_already_running"])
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
     * Reconciles the local library with the cloud archive after a Spotify backup restore or
     * import, so restored tracks link to already-archived audio (including naming variants)
     * without waiting for the periodic auto-sync.
     */
    fun requestSyncAfterImport() {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) return
        syncNow(trigger = "import")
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
        return ok
    }

    /** `POST /v1/artists/{id}/enqueue`: asks the cloud server to fetch that artist's missing audio. */
    suspend fun enqueueArtist(artistId: String): Int {
        val state = repository.data.value.cloud
        if (state.token.isBlank()) {
            _messages.tryEmit(strings["cloud_manager.connect_first"])
            return 0
        }
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl)
        if (baseUrl == null) {
            _messages.tryEmit(strings["cloud_manager.invalid_url"])
            return 0
        }
        if (artistId.isBlank()) return 0
        return try {
            val result = withContext(io) { client.enqueueArtist(baseUrl, state.token, artistId) }
            _messages.tryEmit(
                strings.plural(
                    result.queued,
                    "cloud_manager.queued_tracks.one",
                    "cloud_manager.queued_tracks.many",
                ),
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
    // Queue / offline download orchestration + foreground status polling
    // ---------------------------------------------------------------------------------------------

    /**
     * Queue a track for streaming in the cloud archive. Linked tracks are optimistically marked
     * `queued`; unlinked tracks are requested by metadata and linked to the returned cloud id.
     * Posts a top-priority `track` request to `/v1/requests` and resets the foreground status
     * poller. Never downloads a device file and never emits a popup message — the inline track
     * icon reflects the state.
     */
    fun requestStreamingQueue(track: Track): Boolean {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) return false
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl) ?: return false
        val latest = repository.data.value.track(track.id) ?: track
        val cloudTrackId = latest.cloudTrackId?.trim().orEmpty()
        val unlinked = cloudTrackId.isEmpty()
        if (unlinked && !claimUnlinkedRequest(inFlightUnlinkedStreaming, latest.id)) return true
        val token = state.token
        val myGeneration = generation.get()
        if (!unlinked) {
            addPendingStatusCloudIds(listOf(cloudTrackId))
            refreshPoller(resetSchedule = true)
        }
        scope.launch {
            try {
                if (!unlinked) withContext(io) { applyOptimisticQueued(listOf(cloudTrackId)) }
                val result = withContext(io) {
                    client.requestDownload(
                        baseUrl = baseUrl,
                        token = token,
                        kind = "track",
                        artist = latest.artists.firstOrNull()?.name.orEmpty(),
                        album = albumName(latest.albumTitle),
                        title = latest.title,
                        trackId = cloudTrackId.takeIf { it.isNotEmpty() },
                        isrc = latest.isrc,
                        durationMs = latest.durationMs,
                        artists = latest.artists.map { it.name },
                    )
                }
                if (generation.get() == myGeneration && repository.data.value.cloud.token == token) {
                    val availableNow = requestAudioAvailable(result)
                    val returned = returnedCloudIds(result)
                    if (availableNow) {
                        val availableIds = returned.toMutableList()
                        if (unlinked) {
                            linkUnlinkedTrack(latest.id, result)?.let { availableIds += it }
                        } else if (cloudTrackId.isNotEmpty()) {
                            availableIds += cloudTrackId
                        }
                        applyAvailableNow(availableIds)
                    } else {
                        if (unlinked) {
                            val linkedId = linkUnlinkedTrack(latest.id, result)
                            if (linkedId != null) {
                                withContext(io) { applyOptimisticQueued(listOf(linkedId)) }
                            }
                        }
                        if (returned.isNotEmpty() && addPendingStatusCloudIds(returned)) {
                            refreshPoller(resetSchedule = true)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (!unlinked && generation.get() == myGeneration && repository.data.value.cloud.token == token) {
                    try {
                        failQueuedRequests(
                            cloudIds = listOf(cloudTrackId),
                            offlineLocalIds = emptyList(),
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Best-effort cleanup; pending state is also reset on config changes/disconnect.
                    }
                }
            } finally {
                if (unlinked) releaseUnlinkedRequests(inFlightUnlinkedStreaming, listOf(latest.id))
            }
        }
        return true
    }

    /**
     * Explicit Download action for one or more tracks: starts a device download immediately for
     * cloud-ready tracks, and queues missing cloud audio (optimistic `queued` + pending status +
     * pending offline download) so the poller downloads it once available. Unlinked tracks are
     * requested individually by metadata and linked to the returned cloud id. Local tracks are
     * ignored. Never emits popup messages.
     */
    fun requestOfflineDownload(
        kind: String,
        tracks: Collection<Track>,
        artistName: String = "",
        albumTitle: String = "",
    ): Boolean {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) return false
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl) ?: return false
        // Use the latest library snapshot when available so stale callers cannot re-classify an
        // already-downloaded/available track as missing.
        val latestById = repository.data.value.tracks.associateBy { it.id }
        val usable = tracks
            .mapNotNull { input ->
                if (input.id.isBlank()) null else (latestById[input.id] ?: input)
            }
            .filter { !isPlayable(it) }
            .distinctBy { it.id }
        if (usable.isEmpty()) return false
        val (ready, missing) = usable.partition {
            it.cloudAudioAvailable && !it.cloudTrackId.isNullOrBlank()
        }
        val token = state.token
        val myGeneration = generation.get()
        val normalizedKind = kind.trim().lowercase(Locale.ROOT).ifBlank { "track" }

        val pendingStatusBefore = state.pendingStatusTrackIds.map { it.trim() }.toSet()
        val linkedNew = ArrayList<Track>()
        val unlinkedNew = ArrayList<Track>()
        for (track in missing) {
            val cloudId = track.cloudTrackId?.trim().orEmpty()
            if (cloudId.isEmpty()) {
                if (claimUnlinkedRequest(inFlightUnlinkedOffline, track.id)) unlinkedNew += track
            } else if (cloudId !in pendingStatusBefore) {
                linkedNew += track
            }
        }
        val newMissing = linkedNew + unlinkedNew
        val newMissingLinkedCloudIds = linkedNew.map { it.cloudTrackId.orEmpty().trim() }.filter { it.isNotEmpty() }

        addPendingOfflineIds(usable.map { it.id })
        if (ready.isNotEmpty()) {
            _offlineDownloadStates.update { current ->
                current + ready.associate { track ->
                    val existing = current[track.id]
                    track.id to if (existing?.phase == CloudOfflinePhase.DOWNLOADING) {
                        existing
                    } else {
                        CloudOfflineDownloadState(track.id, CloudOfflinePhase.DOWNLOADING)
                    }
                }
            }
        }
        if (missing.isNotEmpty()) {
            _offlineDownloadStates.update { current ->
                current + missing.associate { track ->
                    val existing = current[track.id]
                    track.id to if (existing?.phase == CloudOfflinePhase.QUEUED || existing?.phase == CloudOfflinePhase.DOWNLOADING) {
                        existing
                    } else {
                        CloudOfflineDownloadState(track.id, CloudOfflinePhase.QUEUED)
                    }
                }
            }
            if (newMissingLinkedCloudIds.isNotEmpty()) addPendingStatusCloudIds(newMissingLinkedCloudIds)
            // Only tracks whose cloud status was not already pending (or whose unlinked request is
            // not already in flight) are posted again; repeated taps must not duplicate requests.
            if (newMissing.isNotEmpty()) {
                scope.launch {
                    val returnedIds = ArrayList<String>()
                    val failedLocalIds = LinkedHashSet<String>()
                    val availableNowCloudIds = LinkedHashSet<String>()
                    val availableNowLocalIds = LinkedHashSet<String>()
                    try {
                        if (newMissingLinkedCloudIds.isNotEmpty()) {
                            withContext(io) { applyOptimisticQueued(newMissingLinkedCloudIds) }
                        }
                        if (linkedNew.isNotEmpty()) {
                            if (normalizedKind == "track") {
                                val outcome = postTrackRequests(
                                    tracks = linkedNew,
                                    baseUrl = baseUrl,
                                    token = token,
                                    artistName = artistName,
                                    albumTitle = albumTitle,
                                )
                                for ((track, result) in outcome.succeeded) {
                                    val ids = returnedCloudIds(result)
                                    returnedIds += ids
                                    if (requestAudioAvailable(result)) {
                                        availableNowCloudIds += ids
                                        availableNowLocalIds += track.id
                                    }
                                }
                                failedLocalIds += outcome.failedLocalIds
                            } else {
                                val result = postBulkRequest(
                                    kind = normalizedKind,
                                    tracks = linkedNew,
                                    baseUrl = baseUrl,
                                    token = token,
                                    artistName = artistName,
                                    albumTitle = albumTitle,
                                )
                                if (result == null) failedLocalIds += linkedNew.map { it.id }
                            }
                        }
                        if (unlinkedNew.isNotEmpty()) {
                            val outcome = postTrackRequests(
                                tracks = unlinkedNew,
                                baseUrl = baseUrl,
                                token = token,
                            )
                            for ((track, result) in outcome.succeeded) {
                                val linkedId = linkUnlinkedTrack(track.id, result)
                                if (linkedId == null) {
                                    failedLocalIds += track.id
                                } else {
                                    returnedIds += returnedCloudIds(result)
                                    returnedIds += linkedId
                                    if (requestAudioAvailable(result)) {
                                        availableNowCloudIds += returnedCloudIds(result)
                                        availableNowCloudIds += linkedId
                                        availableNowLocalIds += track.id
                                    }
                                }
                            }
                            failedLocalIds += outcome.failedLocalIds
                        }
                        if (generation.get() == myGeneration && repository.data.value.cloud.token == token) {
                            if (availableNowCloudIds.isNotEmpty()) {
                                applyAvailableNow(availableNowCloudIds)
                            }
                            val availableSet = availableNowCloudIds.map { it.trim() }.toSet()
                            val uniqueReturned = returnedIds
                                .map { it.trim() }
                                .filter { it.isNotEmpty() && it !in availableSet }
                                .distinct()
                            if (uniqueReturned.isNotEmpty()) {
                                withContext(io) { applyOptimisticQueued(uniqueReturned) }
                                if (addPendingStatusCloudIds(uniqueReturned)) {
                                    refreshPoller(resetSchedule = true)
                                }
                            }
                            for (localId in availableNowLocalIds) {
                                repository.data.value.track(localId)?.let { availableTrack ->
                                    launchOfflineDownload(availableTrack)
                                }
                            }
                            if (failedLocalIds.isNotEmpty()) {
                                val failed = failedLocalIds.toList()
                                val failedCloudIds = failed.mapNotNull { localId ->
                                    repository.data.value.track(localId)?.cloudTrackId?.trim()?.takeIf { it.isNotEmpty() }
                                }
                                failQueuedRequests(
                                    cloudIds = failedCloudIds,
                                    offlineLocalIds = failed,
                                )
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        if (generation.get() == myGeneration && repository.data.value.cloud.token == token) {
                            try {
                                val failedLocalIdsFallback = newMissing.map { it.id }
                                val failedCloudIds = failedLocalIdsFallback.mapNotNull { localId ->
                                    repository.data.value.track(localId)?.cloudTrackId?.trim()?.takeIf { it.isNotEmpty() }
                                }
                                failQueuedRequests(
                                    cloudIds = failedCloudIds,
                                    offlineLocalIds = failedLocalIdsFallback,
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                                // Best-effort cleanup.
                            }
                        }
                    } finally {
                        releaseUnlinkedRequests(inFlightUnlinkedOffline, unlinkedNew.map { it.id })
                    }
                }
            }
        }
        for (track in ready) launchOfflineDownload(track)
        refreshPoller(resetSchedule = true)
        return true
    }

    /**
     * Compatibility entry point for pre-streaming download buttons. Treats explicit downloads as
     * offline downloads (queue missing cloud audio, download once available).
     */
    fun requestCloudDownload(
        kind: String,
        tracks: Collection<Track>,
        artistName: String = "",
        albumTitle: String = "",
    ): Boolean = requestOfflineDownload(kind, tracks, artistName, albumTitle)

    private fun refreshPoller(immediate: Boolean = false, resetSchedule: Boolean = false) {
        val state = repository.data.value.cloud
        val hasPending = state.enabled &&
            state.token.isNotBlank() &&
            state.pendingStatusTrackIds.any { it.isNotBlank() }
        poller.update(
            isForeground = appForeground,
            hasPending = hasPending,
            immediate = immediate,
            resetSchedule = resetSchedule,
        )
    }

    /**
     * One `POST /v1/tracks/status` polling tick (chunked to 100 ids per call): applies statuses
     * to the library, triggers offline downloads for available tracks that were queued for
     * download, clears terminal ids from both pending sets, persists state and refreshes the
     * poller. On 401 polling stops without throwing; transient errors keep pending for the next
     * scheduled tick.
     */
    private suspend fun performStatusCheck() {
        val state = repository.data.value.cloud
        if (!state.enabled || state.token.isBlank()) {
            refreshPoller()
            return
        }
        val baseUrl = CloudUrls.normalizeBaseUrl(state.baseUrl)
        if (baseUrl == null) {
            refreshPoller()
            return
        }
        val token = state.token
        val myGeneration = generation.get()
        val pendingCloudIds = state.pendingStatusTrackIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (pendingCloudIds.isEmpty()) {
            refreshPoller()
            return
        }
        val statuses = ArrayList<CloudTrackStatusDto>()
        try {
            withContext(io) {
                for (chunk in pendingCloudIds.chunked(STATUS_BATCH_SIZE)) {
                    val response = client.fetchTrackStatuses(baseUrl, token, chunk)
                    statuses += response.items
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: CloudApiException) {
            if (error.statusCode == 401) {
                try {
                    withContext(io) {
                        repository.updateCloudState { current ->
                            if (current.token == token) current.copy(lastError = safeErrorMessage(error)) else current
                        }
                        repository.flushSyncState()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // Still stop polling even if the error state couldn't be persisted.
                } finally {
                    poller.cancel()
                }
                return
            }
            // Transient failure: keep pending and let the next scheduled tick retry.
            return
        } catch (_: Throwable) {
            return
        }
        if (generation.get() != myGeneration || repository.data.value.cloud.token != token) return

        val applied = try {
            withContext(io) { repository.applyCloudTrackStatuses(statuses) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return
        }
        val availableCloudIds = applied.availableCloudIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val terminalCloudIds = applied.terminalCloudIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        val offlinePendingNow = repository.data.value.cloud.pendingOfflineDownloadIds.toSet()
        val offlineRemoved = HashSet<String>()
        if (offlinePendingNow.isNotEmpty() && (availableCloudIds.isNotEmpty() || terminalCloudIds.isNotEmpty())) {
            // Only resolve the local tracks that actually have a pending offline download via the
            // cached id index, instead of scanning the whole library on every status tick.
            val data = repository.data.value
            val pendingTracks = ArrayList<Track>(offlinePendingNow.size)
            for (localId in offlinePendingNow) {
                data.track(localId)?.let { pendingTracks += it }
            }
            for (track in pendingTracks) {
                val cloudId = track.cloudTrackId?.trim().orEmpty()
                if (cloudId in availableCloudIds) {
                    // Launched on the manager scope (not awaited in this poller job) so backgrounding
                    // or a poller reset never cancels a user-requested download, and other pending
                    // status ids keep polling while audio transfers.
                    launchOfflineDownload(track)
                }
            }
            for (track in pendingTracks) {
                val cloudId = track.cloudTrackId?.trim().orEmpty()
                if (cloudId in terminalCloudIds) {
                    offlineRemoved += track.id
                    setOfflineState(track.id, CloudOfflinePhase.FAILED, null)
                }
            }
        }

        val resolvedStatusIds = availableCloudIds + terminalCloudIds
        withContext(io) {
            var changed = false
            repository.updateCloudState { current ->
                val nextStatus = current.pendingStatusTrackIds.filterNot { it.trim() in resolvedStatusIds }
                val nextOffline = current.pendingOfflineDownloadIds.filterNot { it in offlineRemoved }
                if (nextStatus == current.pendingStatusTrackIds && nextOffline == current.pendingOfflineDownloadIds) {
                    current
                } else {
                    changed = true
                    current.copy(
                        pendingStatusTrackIds = nextStatus.distinct(),
                        pendingOfflineDownloadIds = nextOffline.distinct(),
                    )
                }
            }
            if (changed) repository.flushSyncState()
        }
        refreshPoller()
    }

    private suspend fun applyOptimisticQueued(cloudIds: Collection<String>) {
        val statuses = cloudIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { id ->
                CloudTrackStatusDto(
                    id = id,
                    found = true,
                    audioStatus = "queued",
                    audioAvailable = false,
                )
            }
        if (statuses.isEmpty()) return
        try {
            repository.applyCloudTrackStatuses(statuses)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Optimistic hint only; the status poller is the source of truth.
        }
    }

    /**
     * Rolls back optimistic state for requests whose `POST /v1/requests` call failed: removes the
     * optimistically added pending cloud ids and offline local ids, marks linked cloud tracks and
     * offline downloads `FAILED` (so rows stop showing a stuck queued state), persists the queue
     * state and stops the poller when nothing is pending. Never emits popup messages.
     */
    private suspend fun failQueuedRequests(
        cloudIds: Collection<String>,
        offlineLocalIds: Collection<String>,
    ) {
        val cleanedCloud = cloudIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val cleanedOffline = offlineLocalIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanedCloud.isEmpty() && cleanedOffline.isEmpty()) return
        if (cleanedCloud.isNotEmpty()) {
            val failedStatuses = cleanedCloud.map { id ->
                CloudTrackStatusDto(
                    id = id,
                    found = true,
                    audioStatus = "failed",
                    audioAvailable = false,
                )
            }
            try {
                repository.applyCloudTrackStatuses(failedStatuses)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Pending cleanup below is still required if the track update could not be applied.
            }
        }
        for (localId in cleanedOffline) {
            setOfflineState(localId, CloudOfflinePhase.FAILED, null)
        }
        withContext(io) {
            var changed = false
            repository.updateCloudState { current ->
                val nextStatus = current.pendingStatusTrackIds.filterNot { it.trim() in cleanedCloud }
                val nextOffline = current.pendingOfflineDownloadIds.filterNot { it in cleanedOffline }
                if (nextStatus == current.pendingStatusTrackIds && nextOffline == current.pendingOfflineDownloadIds) {
                    current
                } else {
                    changed = true
                    current.copy(
                        pendingStatusTrackIds = nextStatus.distinct(),
                        pendingOfflineDownloadIds = nextOffline.distinct(),
                    )
                }
            }
            if (changed) repository.flushSyncState()
        }
        refreshPoller()
    }

    private fun addPendingStatusCloudIds(cloudIds: Collection<String>): Boolean {
        val cleaned = cloudIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return false
        var added = false
        repository.updateCloudState { state ->
            if (state.token.isBlank()) {
                state
            } else {
                val merged = (state.pendingStatusTrackIds + cleaned).distinct()
                if (merged == state.pendingStatusTrackIds) {
                    state
                } else {
                    added = true
                    state.copy(pendingStatusTrackIds = merged)
                }
            }
        }
        return added
    }

    private fun addPendingOfflineIds(trackIds: Collection<String>) {
        val cleaned = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleaned.isEmpty()) return
        repository.updateCloudState { state ->
            if (state.token.isBlank()) {
                state
            } else {
                val merged = (state.pendingOfflineDownloadIds + cleaned).distinct()
                if (merged == state.pendingOfflineDownloadIds) state
                else state.copy(pendingOfflineDownloadIds = merged)
            }
        }
    }

    private suspend fun removePendingOfflineIds(trackIds: Collection<String>) {
        val remove = trackIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (remove.isEmpty()) return
        withContext(io) {
            var changed = false
            repository.updateCloudState { current ->
                val remaining = current.pendingOfflineDownloadIds.filterNot { it in remove }
                if (remaining == current.pendingOfflineDownloadIds) {
                    current
                } else {
                    changed = true
                    current.copy(pendingOfflineDownloadIds = remaining)
                }
            }
            if (changed) repository.flushSyncState()
        }
    }

    /**
     * Starts an offline download on the manager [scope] unless the same local track is already
     * downloading. Completion clears the offline state and removes the pending offline id.
     */
    private fun launchOfflineDownload(track: Track) {
        if (!claimOfflineDownload(track.id)) return
        setOfflineState(track.id, CloudOfflinePhase.DOWNLOADING, null)
        scope.launch {
            try {
                downloadOfflineWithProgress(track)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                setOfflineState(track.id, CloudOfflinePhase.FAILED, null)
                removePendingOfflineIds(listOf(track.id))
            } finally {
                releaseOfflineDownload(track.id)
            }
        }
    }

    private fun claimOfflineDownload(trackId: String): Boolean = synchronized(offlineDownloadsLock) {
        if (trackId in inFlightOfflineDownloads) {
            false
        } else {
            inFlightOfflineDownloads += trackId
            true
        }
    }

    private fun releaseOfflineDownload(trackId: String) {
        synchronized(offlineDownloadsLock) {
            inFlightOfflineDownloads -= trackId
        }
    }

    private suspend fun downloadOfflineWithProgress(track: Track): Boolean {
        var lastEmittedProgress = 0f
        var emittedKnownProgress = false
        val ok = try {
            downloadCloudAudioForTrack(track) { downloaded, total ->
                if (total > 0L) {
                    val progress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    // The DOWNLOADING phase was already published (indeterminate) when the
                    // download started. Publish determinate progress only when it advances by at
                    // least 5% so screens observing offlineDownloadStates recompose at most ~20
                    // times per track instead of once per network chunk.
                    if (!emittedKnownProgress ||
                        progress - lastEmittedProgress >= OFFLINE_PROGRESS_STEP - 1e-4f
                    ) {
                        emittedKnownProgress = true
                        lastEmittedProgress = progress
                        setOfflineState(track.id, CloudOfflinePhase.DOWNLOADING, progress)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
        if (ok) {
            clearOfflineState(track.id)
        } else {
            setOfflineState(track.id, CloudOfflinePhase.FAILED, null)
        }
        removePendingOfflineIds(listOf(track.id))
        return ok
    }

    private fun setOfflineState(trackId: String, phase: CloudOfflinePhase, progress: Float? = null) {
        _offlineDownloadStates.update { current ->
            val next = CloudOfflineDownloadState(trackId, phase, progress)
            if (current[trackId] == next) current else current + (trackId to next)
        }
    }

    private fun clearOfflineState(trackId: String) {
        _offlineDownloadStates.update { current ->
            if (trackId in current) current - trackId else current
        }
    }

    private fun albumName(albumTitle: String): String = albumTitle.trim().takeUnless {
        it.isBlank() || it.equals(UNKNOWN_ALBUM, ignoreCase = true) || it.equals("unknown", ignoreCase = true)
    }.orEmpty()

    private fun claimUnlinkedRequest(set: HashSet<String>, localTrackId: String): Boolean =
        synchronized(unlinkedRequestLock) { set.add(localTrackId) }

    private fun releaseUnlinkedRequests(set: HashSet<String>, localTrackIds: Collection<String>) {
        if (localTrackIds.isEmpty()) return
        synchronized(unlinkedRequestLock) { localTrackIds.forEach { set.remove(it) } }
    }

    private fun returnedCloudIds(result: CloudDownloadRequestResultDto): List<String> {
        val ids = ArrayList<String>()
        result.trackId?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it !in ids) ids += it }
        for (raw in result.trackIds) {
            val id = raw.trim()
            if (id.isNotEmpty() && id !in ids) ids += id
        }
        return ids
    }

    /** True when the server already holds playable audio for this request result. */
    private fun requestAudioAvailable(result: CloudDownloadRequestResultDto): Boolean =
        result.audioAvailable ||
            (result.kind == "track" && result.alreadyAvailable > 0 && result.queued == 0 && result.alreadyQueued == 0)

    /**
     * Marks cloud ids available immediately (from an `alreadyAvailable` request response), drops
     * them from the pending status poller and persists — no waiting for the next 15 s poll.
     */
    private suspend fun applyAvailableNow(cloudIds: Collection<String>) {
        val ids = cloudIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) return
        val statuses = ids.map { id ->
            CloudTrackStatusDto(
                id = id,
                found = true,
                audioStatus = "available",
                audioAvailable = true,
                streamUrl = "/v1/tracks/$id/audio",
            )
        }
        try {
            repository.applyCloudTrackStatuses(statuses)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // The link itself still reflects availability; the next status poll can reconcile.
        }
        withContext(io) {
            var changed = false
            repository.updateCloudState { current ->
                val next = current.pendingStatusTrackIds.filterNot { it.trim() in ids }
                if (next == current.pendingStatusTrackIds) {
                    current
                } else {
                    changed = true
                    current.copy(pendingStatusTrackIds = next.distinct())
                }
            }
            if (changed) repository.flushSyncState()
        }
        refreshPoller()
    }

    private suspend fun linkUnlinkedTrack(
        localTrackId: String,
        result: CloudDownloadRequestResultDto,
    ): String? {
        val current = repository.data.value.track(localTrackId) ?: return null
        if (!current.cloudTrackId.isNullOrBlank()) {
            return current.cloudTrackId.trim().takeIf { it.isNotEmpty() }
        }
        val cloudId = result.trackId?.trim()?.takeIf { it.isNotEmpty() }
            ?: result.trackIds.firstOrNull { it.isNotBlank() }?.trim()
            ?: return null
        val available = requestAudioAvailable(result)
        val linked = repository.linkCloudTrack(
            localTrackId = localTrackId,
            cloudTrackId = cloudId,
            cloudArtistId = result.artistId,
            cloudAlbumId = result.albumId,
            audioStatus = if (available) "available" else "queued",
        ) ?: return null
        return linked.cloudTrackId?.trim()?.takeIf { it.isNotEmpty() }
    }

    private data class TrackRequestsOutcome(
        val succeeded: List<Pair<Track, CloudDownloadRequestResultDto>> = emptyList(),
        val failedLocalIds: Set<String> = emptySet(),
    )

    /**
     * Posts per-track `/v1/requests` calls and keeps going after one failure.
     */
    private suspend fun postTrackRequests(
        tracks: List<Track>,
        baseUrl: String,
        token: String,
        artistName: String = "",
        albumTitle: String = "",
    ): TrackRequestsOutcome {
        val succeeded = ArrayList<Pair<Track, CloudDownloadRequestResultDto>>()
        val failed = LinkedHashSet<String>()
        for (track in tracks) {
            try {
                val result = withContext(io) {
                    client.requestDownload(
                        baseUrl = baseUrl,
                        token = token,
                        kind = "track",
                        artist = artistName.ifBlank { track.artists.firstOrNull()?.name.orEmpty() },
                        album = albumTitle.ifBlank { albumName(track.albumTitle) },
                        title = track.title,
                        trackId = track.cloudTrackId?.trim()?.takeIf { it.isNotEmpty() },
                        isrc = track.isrc,
                        durationMs = track.durationMs,
                        artists = track.artists.map { it.name },
                    )
                }
                succeeded += track to result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                failed += track.id
            }
        }
        return TrackRequestsOutcome(succeeded, failed)
    }

    /**
     * Posts one album/artist `/v1/requests` call for linked tracks; returns null on failure.
     */
    private suspend fun postBulkRequest(
        kind: String,
        tracks: List<Track>,
        baseUrl: String,
        token: String,
        artistName: String,
        albumTitle: String,
    ): CloudDownloadRequestResultDto? {
        val first = tracks.firstOrNull() ?: return null
        return try {
            withContext(io) {
                client.requestDownload(
                    baseUrl = baseUrl,
                    token = token,
                    kind = kind,
                    artist = artistName.ifBlank { first.artists.firstOrNull()?.name.orEmpty() },
                    album = albumTitle.ifBlank { albumName(first.albumTitle) },
                    title = "",
                    artistId = if (kind == "artist") first.cloudArtistId else null,
                    albumId = if (kind == "album") first.cloudAlbumId else null,
                    trackId = null,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Sync pipeline
    // ---------------------------------------------------------------------------------------------

    /** Queues newly discovered search artists for top-priority metadata fill (once per session). */
    fun queueSearchDiscoveryArtists(names: Collection<String>) {
        val token = activeTokenOrNull() ?: return
        val baseUrl = publicBaseUrl()
        val batch = synchronized(queueLock) {
            val fresh = mutableListOf<String>()
            for (raw in names) {
                val clean = raw.trim()
                val key = clean.lowercase()
                if (clean.isEmpty() || !discoveredSearchArtists.add(key)) continue
                fresh.add(clean)
                if (fresh.size >= 5) break
            }
            fresh
        }
        if (batch.isEmpty()) return
        scope.launch {
            try {
                withContext(io) {
                    client.discoverArtists(baseUrl, token, batch)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Silent background enrichment: never disturb the user with search queue errors.
            }
        }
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
                            strings.plural(
                                result.total,
                                "cloud_manager.queued_artists.one",
                                "cloud_manager.queued_artists.many",
                            ),
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    synchronized(queueLock) { pendingQueueArtists.addAll(batch) }
                    _messages.tryEmit(
                        strings.format("cloud_manager.queue_artists_failed", safeErrorMessage(error)),
                    )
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
            CloudArchiveProgress(
                running = true,
                phase = strings["cloud_manager.phase.checking"],
                message = strings["cloud_manager.progress.checking"],
            )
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
        val localRecordingDurations = HashMap<String, MutableList<Long>>()
        val localArtistKeys = HashSet<String>()
        val localAlbumKeys = HashSet<String>()
        for (track in libraryBefore) {
            track.cloudTrackId?.takeIf { it.isNotBlank() }?.let { localCloudTrackIds += it }
            track.isrc?.trim()?.takeIf { it.isNotEmpty() }?.let {
                localIsrcs += it.uppercase(Locale.ROOT)
                CloudText.normalizeIsrc(it)?.let { normalized -> localIsrcs += normalized }
            }
            val titleNorm = CloudText.normalize(track.title)
            if (titleNorm.isNotEmpty()) {
                for (ref in track.artists) {
                    if (ref.name.isNotBlank()) {
                        localTrackIdentities += CloudText.normalize(ref.name) + "|" + titleNorm
                    }
                }
            }
            val localArtistNames = track.artists.map { it.name }.filter { it.isNotBlank() }
            for (recordingKey in CloudText.recordingKeys(localArtistNames, track.title)) {
                localRecordingDurations.getOrPut(recordingKey) { ArrayList() }.add(track.durationMs)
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
                        phase = strings["cloud_manager.phase.reading_artists"],
                        message = strings.format("cloud_manager.progress.reading_artists", count),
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
                        phase = strings["cloud_manager.phase.reading_albums"],
                        message = strings.format("cloud_manager.progress.reading_albums", count),
                        artistsFetched = artistsFetched,
                        albumsFetched = count,
                    )
                }
            },
        ) { cursor -> client.archiveAlbums(baseUrl, token, since = since, limit = PAGE_LIMIT, cursor = cursor) }

        fun cloudTrackRelevant(cloud: CloudTrackDto): Boolean {
            if (cloud.id.isNotBlank() && cloud.id in localCloudTrackIds) return true
            val isrc = CloudText.normalizeIsrc(cloud.isrc)
            if (isrc != null && isrc in localIsrcs) return true
            val titleNorm = CloudText.normalize(cloud.title)
            val names = cloud.artists.map { it.trim() }.filter { it.isNotEmpty() }
                .ifEmpty { listOfNotNull(cloudArtistNames[cloud.artistId]?.takeIf { it.isNotBlank() }) }
            if (titleNorm.isNotEmpty() &&
                names.any { name -> (CloudText.normalize(name) + "|" + titleNorm) in localTrackIdentities }
            ) {
                return true
            }
            // Naming-variant tolerant relevance: remaster/feat/edition/artist folding with a
            // duration guard, so restored or variant-named local tracks still link to archive audio.
            return CloudText.recordingKeys(names, cloud.title).any { key ->
                localRecordingDurations[key]?.any { duration ->
                    CloudText.durationCompatible(duration, cloud.durationMs)
                } == true
            }
        }

        val tracks = fetchAll(
            myGeneration = myGeneration,
            onServerTime = onServerTime,
            onProgress = { count ->
                tracksFetched = count
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = strings["cloud_manager.phase.reading_tracks"],
                        message = strings.format("cloud_manager.progress.reading_tracks", count),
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
                phase = strings["cloud_manager.phase.merging"],
                message = if (tracks.isEmpty()) {
                    strings["cloud_manager.progress.no_changes"]
                } else {
                    strings.plural(
                        tracks.size,
                        "cloud_manager.progress.merging.one",
                        "cloud_manager.progress.merging.many",
                    )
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
                phase = strings["cloud_manager.phase.merged"],
                message = mergeMessage(report),
                tracksAdded = report.tracksAdded,
                tracksUpdated = report.tracksUpdated,
            )
        }

        currentCoroutineContext().ensureActive()
        if (!isCurrent(myGeneration, token)) throw CancellationException("Cloud connection changed")
        // Sync is catalog-only: media acquisition and device downloads are driven exclusively by
        // the foreground status poller / explicit offline download actions.
        val summary = buildSummary(report)
        val finishedAt = now()
        val linked = repository.data.value.tracks.count { !it.cloudTrackId.isNullOrBlank() }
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
                    lastError = "",
                    cloudTracksImported = linked,
                )
            }
            // Persist the watermark immediately instead of waiting for the debounced sidecar
            // write, so a process kill right after sync cannot restart the next sync from 0.
            repository.flushSyncState()
        }
        Diagnostics.log(
            "cloud-sync",
            "done watermark=$savedWatermark lastSyncAt=$finishedAt summary=$summary",
        )
        val announce = trigger == "manual" || trigger == "connect" ||
            report.tracksAdded > 0 || report.tracksUpdated > 0
        if (announce && generation.get() == myGeneration) {
            _messages.tryEmit(summary)
        }
        return CloudArchiveProgress(
            running = false,
            phase = strings["cloud_manager.phase.done"],
            message = summary,
            artistsFetched = artists.size,
            albumsFetched = albums.size,
            tracksFetched = tracks.size,
            tracksAdded = report.tracksAdded,
            tracksUpdated = report.tracksUpdated,
            currentTrack = "",
            error = null,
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
                    message = strings["cloud_manager.manifest_too_large"],
                )
            }
            if (page.items.isEmpty() || next == cursor || !seenCursors.add(next)) {
                throw CloudApiException(
                    statusCode = null,
                    errorCode = "incomplete_manifest",
                    message = strings["cloud_manager.manifest_incomplete"],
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
                    attribution = strings["cloud_manager.attribution"],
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
                            lastSummary = strings["cloud_manager.sync_didnt_finish"],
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
            phase = strings["cloud_manager.phase.error"],
            message = strings["cloud_manager.sync_didnt_finish"],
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
        if (report.tracksAdded > 0) {
            parts += strings.plural(
                report.tracksAdded,
                "cloud_manager.merge.tracks_added.one",
                "cloud_manager.merge.tracks_added.many",
            )
        }
        if (report.tracksUpdated > 0) {
            parts += strings.format("cloud_manager.merge.tracks_updated", report.tracksUpdated)
        }
        if (report.artistsAdded > 0) {
            parts += strings.plural(
                report.artistsAdded,
                "cloud_manager.merge.artists_added.one",
                "cloud_manager.merge.artists_added.many",
            )
        }
        if (report.artistsUpdated > 0) {
            parts += strings.plural(
                report.artistsUpdated,
                "cloud_manager.merge.artists_updated.one",
                "cloud_manager.merge.artists_updated.many",
            )
        }
        if (report.albumsAdded > 0) {
            parts += strings.plural(
                report.albumsAdded,
                "cloud_manager.merge.albums_added.one",
                "cloud_manager.merge.albums_added.many",
            )
        }
        if (report.albumsUpdated > 0) {
            parts += strings.plural(
                report.albumsUpdated,
                "cloud_manager.merge.albums_updated.one",
                "cloud_manager.merge.albums_updated.many",
            )
        }
        return if (parts.isEmpty()) {
            strings["cloud_manager.merge.nothing_new"]
        } else {
            strings.format(
                "cloud_manager.merge.merged",
                parts.joinToString(strings["cloud_manager.list_separator"]),
            )
        }
    }

    private fun buildSummary(report: CloudMergeReport): String {
        val parts = ArrayList<String>()
        if (report.hasChanges) {
            val change = ArrayList<String>()
            if (report.tracksAdded > 0) {
                change += strings.plural(
                    report.tracksAdded,
                    "cloud_manager.summary.tracks_added.one",
                    "cloud_manager.summary.tracks_added.many",
                )
            }
            if (report.tracksUpdated > 0) {
                change += strings.format("cloud_manager.summary.tracks_updated", report.tracksUpdated)
            }
            if (report.artistsAdded > 0) {
                change += strings.plural(
                    report.artistsAdded,
                    "cloud_manager.summary.artists_added.one",
                    "cloud_manager.summary.artists_added.many",
                )
            }
            if (report.artistsUpdated > 0) {
                change += strings.plural(
                    report.artistsUpdated,
                    "cloud_manager.summary.artists_updated.one",
                    "cloud_manager.summary.artists_updated.many",
                )
            }
            if (report.albumsAdded > 0) {
                change += strings.plural(
                    report.albumsAdded,
                    "cloud_manager.summary.albums_added.one",
                    "cloud_manager.summary.albums_added.many",
                )
            }
            if (report.albumsUpdated > 0) {
                change += strings.plural(
                    report.albumsUpdated,
                    "cloud_manager.summary.albums_updated.one",
                    "cloud_manager.summary.albums_updated.many",
                )
            }
            parts += strings.format(
                "cloud_manager.summary.merged",
                change.joinToString(strings["cloud_manager.list_separator"]),
            )
        } else {
            parts += strings["cloud_manager.summary.up_to_date"]
        }
        return parts.joinToString(" · ")
    }

    /**
     * Public metadata search against `GET /v1/search`. Always available to members even when
     * initial cloud sync configuration has not completed yet.
     */
    suspend fun searchCatalog(query: String, limit: Int = 10): CloudSearchResponseDto {
        val trimmed = query.replace(Regex("\\s+"), " ").trim().take(80)
        if (trimmed.length < 2) return CloudSearchResponseDto()
        val baseUrl = publicBaseUrl()
        val token = activeTokenOrNull()
        return try {
            withContext(io) {
                client.search(baseUrl = baseUrl, query = trimmed, type = "all", limit = limit, token = token)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: CloudApiException) {
            // Search is public metadata: retry anonymously if a stale token ever yields 401.
            if (error.statusCode == 401 && !token.isNullOrBlank()) {
                withContext(io) {
                    client.search(baseUrl = baseUrl, query = trimmed, type = "all", limit = limit, token = null)
                }
            } else {
                throw error
            }
        }
    }

    /** Imports one cloud artist (and its albums/tracks metadata) into the local library. */
    suspend fun importCloudArtist(artistId: String, artistName: String? = null): String? {
        val id = artistId.trim()
        if (id.isEmpty()) return null
        val (detail, tracks) = fetchArtistMetadataWithFallback(id, artistName)
        val resolvedId = detail.artist.id.ifBlank { id }
        val name = detail.artist.name.trim().ifBlank { artistName?.trim().orEmpty() }
        if (name.isEmpty()) return null
        return mergeCloudMetadata(
            artists = listOf(detail.artist.copy(id = resolvedId, name = name)),
            albums = detail.albums,
            tracks = tracks,
        ).let { merged ->
            merged.artistProfiles.entries.firstOrNull { it.value.cloudArtistId == resolvedId }?.key
                ?: merged.artistProfiles.entries.firstOrNull { it.value.cloudArtistId == id }?.key
                ?: merged.artists.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
        }
    }

    /** Imports one cloud album (with its artist and tracks metadata) into the local library. */
    suspend fun importCloudAlbum(
        artistId: String,
        albumId: String,
        artistName: String? = null,
    ): String? {
        val aId = artistId.trim()
        val alId = albumId.trim()
        if (aId.isEmpty() || alId.isEmpty()) return null
        val (detail, tracks) = fetchArtistMetadataWithFallback(aId, artistName)
        val resolvedArtistId = detail.artist.id.ifBlank { aId }
        val album = detail.albums.firstOrNull { it.id == alId } ?: return null
        val albumTracks = tracks.filter { it.albumId == alId }
        val merged = mergeCloudMetadata(
            artists = listOf(detail.artist.copy(id = resolvedArtistId)),
            albums = listOf(album),
            tracks = albumTracks,
        )
        return merged.albumProfiles.entries.firstOrNull { it.value.cloudAlbumId == alId }?.key
            ?: merged.albums.firstOrNull { it.title.equals(album.title, ignoreCase = true) }?.id
    }

    /** Imports one cloud track (with its artist/album metadata) into the local library. */
    suspend fun importCloudTrack(artistId: String, trackId: String): String? {
        val aId = artistId.trim()
        val tId = trackId.trim()
        if (aId.isEmpty() || tId.isEmpty()) return null
        val (detail, tracks) = fetchArtistMetadataWithFallback(aId)
        val track = tracks.firstOrNull { it.id == tId } ?: return null
        val album = track.albumId?.let { id -> detail.albums.firstOrNull { it.id == id } }
        val merged = mergeCloudMetadata(
            artists = listOf(detail.artist.copy(id = detail.artist.id.ifBlank { aId })),
            albums = listOfNotNull(album),
            tracks = listOf(track),
        )
        return merged.tracks.firstOrNull { it.cloudTrackId == tId }?.id
    }

    private fun publicBaseUrl(): String =
        CloudUrls.normalizeBaseUrl(repository.data.value.cloud.baseUrl) ?: AccountDefaults.DEFAULT_BASE_URL

    private fun activeTokenOrNull(): String? =
        (tokens?.currentToken() ?: repository.data.value.cloud.token).trim().takeIf { it.isNotEmpty() }

    private suspend fun fetchArtistMetadataWithFallback(
        artistId: String,
        artistName: String? = null,
    ): Pair<CloudArtistDetailResponseDto, List<CloudTrackDto>> {
        val baseUrl = publicBaseUrl()
        val token = activeTokenOrNull()
        suspend fun fetchWith(tok: String?): Pair<CloudArtistDetailResponseDto, List<CloudTrackDto>> =
            withContext(io) {
                val detail = client.artistDetail(
                    baseUrl = baseUrl,
                    artistId = artistId,
                    name = artistName,
                    token = tok,
                )
                val resolvedId = detail.artist.id.ifBlank { artistId }
                val allTracks = mutableListOf<CloudTrackDto>()
                var offset = 0
                var pages = 0
                while (pages < 20) {
                    val page = runCatching {
                        client.artistTracks(
                            baseUrl = baseUrl,
                            artistId = resolvedId,
                            limit = CloudArchiveClient.MAX_PAGE_LIMIT,
                            offset = offset,
                            token = tok,
                        )
                    }.getOrNull() ?: break
                    allTracks.addAll(page.items)
                    pages += 1
                    offset += page.items.size
                    if (page.items.size < CloudArchiveClient.MAX_PAGE_LIMIT || (page.total > 0 && offset >= page.total)) {
                        break
                    }
                }
                detail to allTracks
            }
        return try {
            fetchWith(token)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: CloudApiException) {
            if (error.statusCode == 401 && !token.isNullOrBlank()) fetchWith(null) else throw error
        }
    }

    private suspend fun mergeCloudMetadata(
        artists: List<CloudArtistDto>,
        albums: List<CloudAlbumDto>,
        tracks: List<CloudTrackDto>,
    ): com.muify.app.model.AppData = withContext(io) {
        val catalog = CloudCatalog(artists = artists, albums = albums, tracks = tracks)
        repository.mergeCloudCatalog(catalog)
        repository.flush()
        repository.data.value
    }

    private fun safeErrorMessage(error: Throwable): String = when (error) {
        is CloudApiException -> when (error.errorCode) {
            "daily_stream_limit" -> strings["account.error.daily_stream_limit"]
            "daily_download_limit" -> strings["account.error.daily_download_limit"]
            "daily_request_limit" -> strings["account.error.daily_request_limit"]
            "download_quota_exceeded" -> strings["account.error.download_quota"]
            "plan_required" -> strings["account.error.plan_required"]
            else -> error.message?.takeIf { it.isNotBlank() } ?: strings["cloud_manager.request_failed"]
        }
        else -> strings["cloud_manager.sync_failed_check"]
    }

    companion object {
        // Full archive sync: 500 items/page × 500 pages = up to 250k items per collection,
        // covering the current catalogue (585 artists, ~34k albums, ~160k tracks).
        internal const val PAGE_LIMIT = CloudArchiveClient.MAX_PAGE_LIMIT
        internal const val MAX_PAGES_PER_COLLECTION = 500
        private const val STATUS_BATCH_SIZE = 100
        /** Minimum progress increment (5%) between offline-download state emissions. */
        private const val OFFLINE_PROGRESS_STEP = 0.05f
        private const val CLOUD_TRACK_ID_PREFIX = "tr-"
        private const val CLOUD_TRACK_FETCH_PARALLELISM = 4
        /** Overlap subtracted from the server watermark so mid-sync updates are re-fetched. */
        internal const val INCREMENTAL_OVERLAP_MS = 60_000L
        private const val QUEUE_DEBOUNCE_MS = 1_500L
        private const val AUTO_SYNC_START_DELAY_MS = 2_000L
        private const val AUTO_SYNC_DEBOUNCE_MS = 1_200L
        private const val AUTO_SYNC_COOLDOWN_MS = 10 * 60 * 1000L
    }
}
