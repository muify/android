package com.muify.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.muify.app.BuildConfig
import com.muify.app.cloud.AccountDefaults
import com.muify.app.cloud.CloudCatalog
import com.muify.app.cloud.CloudMerge
import com.muify.app.cloud.CloudMergeReport
import com.muify.app.cloud.CloudStatusApplyResult
import com.muify.app.cloud.CloudTokenProvider
import com.muify.app.cloud.CloudTrackStatusDto
import com.muify.app.debug.Diagnostics
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AlbumIdentityMigration
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AppData
import com.muify.app.model.ArtistProfile
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.EnrichmentBundle
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.PlaylistEnrichment
import com.muify.app.model.TrackEnrichment
import com.muify.app.model.Settings
import com.muify.app.model.SyncedFileRecord
import com.muify.app.model.SyncedFolder
import com.muify.app.model.SourceKind
import com.muify.app.model.TelegramSyncState
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.model.normalized
import com.muify.app.model.patched
import com.muify.app.model.stableId
import com.muify.app.playback.QueueSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

data class ImportSummary(
    val tracksAdded: Int = 0,
    val tracksUpdated: Int = 0,
    val playlistsAdded: Int = 0,
    val playlistsUpdated: Int = 0,
    val likedCount: Int = 0,
) {
    val totalTracks: Int get() = tracksAdded + tracksUpdated
}

/**
 * Lightweight companion to library.json for the hot "Recent plays" state. Recording a play used
 * to rewrite (and fsync) the entire multi-MB library JSON once per song; keeping history in its
 * own small file removes that disk/CPU cost while preserving it across launches.
 */
@Serializable
private data class RecentPlaysFile(
    val trackIds: List<String> = emptyList(),
    val updatedAt: Long = 0L,
)

@Serializable
private data class PlaybackPositionFile(
    val currentUid: String? = null,
    val positionMs: Long = 0L,
    val repeatMode: Int = 0,
)

private data class PlaybackQueueKey(
    val entries: List<com.muify.app.playback.QueueEntry>,
    val baseOrder: List<String>,
    val shuffle: Boolean,
    val contextName: String,
    val contextId: String,
) {
    companion object {
        fun from(snapshot: QueueSnapshot) = PlaybackQueueKey(
            entries = snapshot.entries,
            baseOrder = snapshot.baseOrder,
            shuffle = snapshot.shuffle,
            contextName = snapshot.contextName,
            contextId = snapshot.contextId,
        )
    }
}

/**
 * Small sidecar for Telegram and Muify Cloud sync state (tokens, cursors, watermarks, cached
 * stats). Keeping these out of the debounced full-library write means a background sync poll or
 * cursor tick never re-serializes and fsyncs a multi-MB library.json or invalidates UI caches.
 */
@Serializable
internal data class SyncStateFile(
    val telegram: TelegramSyncState = TelegramSyncState(),
    val cloud: CloudArchiveState = CloudArchiveState(),
)

/**
 * Extracts a legacy plaintext `cloud.token` value from an older library.json / sync_state.json
 * document. The token field is transient now, so this is only used once to migrate existing
 * installs into secure storage. Matches only the direct `token` member near the start of the
 * `cloud` object (its historical field order) to stay cheap on multi-MB library files.
 */
internal fun extractLegacyCloudToken(text: String): String? {
    if (text.isEmpty() || !text.contains("\"token\"")) return null
    val match = LEGACY_CLOUD_TOKEN_PATTERN.find(text) ?: return null
    return match.groupValues[1].trim().takeIf { it.isNotEmpty() }
}

private val LEGACY_CLOUD_TOKEN_PATTERN =
    Regex("\"cloud\"\\s*:\\s*\\{[^}]*?\"token\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

/** Serializes the sync-state sidecar (Telegram + cloud cursors, watermarks and token). */
internal fun encodeSyncStateJson(json: Json, data: AppData): String =
    json.encodeToString(
        SyncStateFile.serializer(),
        SyncStateFile(telegram = data.telegram, cloud = data.cloud.migrated()),
    )

/**
 * Applies a saved sync-state sidecar to [data]. Malformed sidecars are ignored so a corrupt small
 * file can never prevent the library from loading; version changes do not reset cloud state.
 * Legacy pending cloud download ids are migrated into [CloudArchiveState.pendingOfflineDownloadIds].
 */
internal fun applySyncStateJson(json: Json, data: AppData, text: String): AppData {
    val saved = decodeSyncStateJson(json, text) ?: return data
    return applyDecodedSyncState(data, saved)
}

private fun decodeSyncStateJson(json: Json, text: String): SyncStateFile? =
    runCatching { json.decodeFromString(SyncStateFile.serializer(), text) }.getOrNull()

private fun applyDecodedSyncState(data: AppData, saved: SyncStateFile): AppData =
    data.copy(telegram = saved.telegram, cloud = saved.cloud.migrated())

/**
 * Single source of truth for the on-device music library.
 *
 * Everything is local: metadata lives in filesDir/library/library.json and audio/covers live in
 * filesDir/audio and filesDir/covers. No account or network access is required to read or mutate.
 */
class LibraryRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val cloudTokens: CloudTokenProvider? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }
    private val libraryDir = File(context.filesDir, "library").apply { mkdirs() }
    private val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val tmpDir = File(context.filesDir, "tmp").apply { mkdirs() }
    private val libraryFile = File(libraryDir, "library.json")
    private val queueFile = File(libraryDir, "playback.json")
    private val playbackPositionFile = File(libraryDir, "playback_position.json")
    private val recentFile = File(libraryDir, "recent.json")
    private val syncStateFile = File(libraryDir, "sync_state.json")
    private val writeMutex = Mutex()
    private val persistLock = Any()
    private var persistJob: Job? = null
    private var firstDirtyAt: Long = 0L
    @Volatile
    private var persistDirty = false
    private var queuePersistJob: Job? = null
    @Volatile
    private var lastPersistedQueueKey: PlaybackQueueKey? = null
    private var recentPersistJob: Job? = null
    private var syncStatePersistJob: Job? = null
    private var initialized = false
    private var legacyLibraryToken: String? = null

    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun audioDir(): File = audioDir
    fun coversDir(): File = coversDir
    fun tmpDir(): File = tmpDir

    /** Resolve a relative audio path stored on a Track. */
    fun audioFile(track: Track): File? = track.audioPath?.takeIf { it.isNotBlank() }?.let { File(context.filesDir, it) }

    /** Resolve a relative cover path stored on a Track. */
    fun coverFile(track: Track): File? = track.localCoverPath?.takeIf { it.isNotBlank() }?.let { File(context.filesDir, it) }?.takeIf { it.exists() }

    fun coverFileForAlbum(albumId: String): File? {
        val candidate = File(coversDir, "$albumId.jpg")
        if (candidate.exists()) return candidate
        val any = _data.value.tracks.firstOrNull { it.albumId == albumId && !it.localCoverPath.isNullOrBlank() }
        return any?.let { File(context.filesDir, it.localCoverPath!!) }?.takeIf { it.exists() }
    }

    fun initialize() {
        if (initialized) return
        initialized = true
        scope.launch(io) {
            val rawLoaded = readLibraryFile()
            val normalizedSettings = rawLoaded.settings.normalized()
            val sanitized = if (normalizedSettings != rawLoaded.settings) {
                rawLoaded.copy(settings = normalizedSettings)
            } else {
                rawLoaded
            }
            val deduped = dedupeLibrary(sanitized)
            var changed = deduped !== rawLoaded
            val loaded = migrateCloudState(deduped)
            if (loaded !== deduped) changed = true
            ensureDirs()
            val withPrunedFiles = pruneMissingFiles(loaded)
            if (withPrunedFiles !== loaded) changed = true
            // Sync metadata and recent-play history live in small sidecars so polling/sync state
            // and per-track play recording never rewrite the whole library. Existing libraries
            // without sidecars keep the values loaded from library.json.
            val syncState = applySyncStateFile(withPrunedFiles)
            // Move any legacy plaintext cloud token out of library.json / sync_state.json into the
            // secure store, then rewrite the files without a token field.
            val legacyToken = syncState.legacyToken ?: legacyLibraryToken
            val legacyTokenMigrated = !legacyToken.isNullOrBlank()
            if (legacyTokenMigrated) cloudTokens?.migrateLegacyManualToken(legacyToken.orEmpty())
            if (syncState.migratedLegacyPending || legacyTokenMigrated) changed = true
            val withSyncState = migrateCloudState(syncState.data)
            if (withSyncState !== syncState.data) changed = true
            val withRecent = applyRecentPlaysFile(withSyncState)
            // One-time canonical album identity migration (old libraries mixed Spotify/local ids).
            val migrated = AlbumIdentityMigration.migrate(withRecent)
            if (migrated !== withRecent) changed = true
            val withEffectiveBase = applyEffectiveCloudToken(migrated)
            // Persist a built-in base-URL migration (e.g. old domain -> api.muify.ir) once.
            if (withEffectiveBase.cloud.baseUrl != migrated.cloud.baseUrl) changed = true
            _data.value = withEffectiveBase
            cloudTokens?.onTokenChanged = { token ->
                updateCloudState { it.copy(token = token) }
            }
            Diagnostics.setEnabled(_data.value.settings.debugLoggingEnabled)
            if (!_data.value.seeded) {
                seedStarterLibrary()
                changed = true
            }
            _ready.value = true
            // Skip the multi-MB JSON rewrite (and fsync) on an unchanged warm start.
            if (changed) flush()
        }
    }

    private fun ensureDirs() {
        libraryDir.mkdirs()
        audioDir.mkdirs()
        coversDir.mkdirs()
        tmpDir.mkdirs()
    }

    private fun readLibraryFile(): AppData {
        ensureDirs()
        legacyLibraryToken = null
        if (!libraryFile.exists()) return AppData()
        return runCatching {
            val text = libraryFile.readText()
            legacyLibraryToken = extractLegacyCloudToken(text)
            json.decodeFromString<AppData>(text)
        }.getOrElse { error ->
            Log.w(TAG, "Could not read library.json; keeping a backup and starting fresh", error)
            runCatching { libraryFile.copyTo(File(libraryDir, "library.corrupt.${clock()}.json"), overwrite = true) }
            AppData()
        }
    }

    /**
     * Self-heals legacy libraries: duplicate track ids (from older duplicate imports) crash
     * Compose lazy lists keyed by track id and multiply rows; duplicate playlist ids are collapsed.
     */
    private fun dedupeLibrary(data: AppData): AppData {
        val tracksById = LinkedHashMap<String, Track>(data.tracks.size)
        var changed = false
        for (track in data.tracks) {
            val existing = tracksById[track.id]
            if (existing == null) {
                tracksById[track.id] = track
            } else {
                changed = true
                tracksById[track.id] = betterDuplicate(existing, track)
            }
        }
        val playlistsById = LinkedHashMap<String, Playlist>(data.playlists.size)
        for (playlist in data.playlists) {
            if (playlistsById.containsKey(playlist.id)) {
                changed = true
                continue
            }
            val uniqueIds = playlist.trackIds.distinct()
            if (uniqueIds.size != playlist.trackIds.size) {
                changed = true
                playlistsById[playlist.id] = playlist.copy(trackIds = uniqueIds)
            } else {
                playlistsById[playlist.id] = playlist
            }
        }
        val recent = data.recentTrackIds.distinct().filter { tracksById.containsKey(it) }.take(MAX_RECENT_PLAYS)
        if (recent.size != data.recentTrackIds.size) changed = true
        if (!changed) return data
        Log.i(TAG, "Self-healed library duplicates: tracks ${data.tracks.size}->${tracksById.size}, playlists ${data.playlists.size}->${playlistsById.size}")
        return data.copy(
            tracks = tracksById.values.toList(),
            playlists = playlistsById.values.toList(),
            recentTrackIds = recent,
        )
    }

    private fun betterDuplicate(a: Track, b: Track): Track {
        fun score(track: Track): Int =
            (if (!track.audioPath.isNullOrBlank()) 4 else 0) +
                (if (!track.localCoverPath.isNullOrBlank()) 2 else 0) +
                (if (track.enrichedAt > 0L) 1 else 0)
        val scoreA = score(a)
        val scoreB = score(b)
        return when {
            scoreB > scoreA -> b
            scoreA > scoreB -> a
            b.addedAt > a.addedAt -> b
            else -> a
        }
    }

    private fun pruneMissingFiles(data: AppData): AppData {
        var changed = false
        val tracks = data.tracks.map { track ->
            if (!track.audioPath.isNullOrBlank() && !File(context.filesDir, track.audioPath).exists()) {
                changed = true
                track.copy(audioPath = null)
            } else if (!track.localCoverPath.isNullOrBlank() && !File(context.filesDir, track.localCoverPath).exists()) {
                changed = true
                track.copy(localCoverPath = null)
            } else {
                track
            }
        }
        return if (changed) data.copy(tracks = tracks) else data
    }

    private suspend fun seedStarterLibrary() {
        try {
            val sampleBytes = context.assets.open("sample_library.json").use { it.readBytes() }
            val parsed = ImportParser.parse(
                "sample_library.json",
                sampleBytes,
                strings = stringsFor(_data.value.settings.language),
            )
            applyImportLocked(parsed, source = SourceKind.SAMPLE, copyAssets = true, seed = true)
        } catch (error: Exception) {
            Log.e(TAG, "Starter library failed to import", error)
        }
        if (BuildConfig.DEBUG) {
            runCatching {
                context.assets.open("spotify_local.json").use { it.readBytes() }
            }.onSuccess { bytes ->
                runCatching {
                    val parsed = ImportParser.parse(
                        "spotify_local.json",
                        bytes,
                        strings = stringsFor(_data.value.settings.language),
                    )
                    applyImportLocked(parsed, source = SourceKind.SPOTIFY, copyAssets = false, seed = false)
                    Log.i(TAG, "Seeded dev Spotify fixture: ${parsed.playlists.size} playlists")
                }.onFailure { Log.w(TAG, "Dev fixture not imported: ${it.message}") }
            }
        }
        mutate { it.copy(seeded = true) }
    }

    // ---------------------------------------------------------------------------------------------
    // Persistence
    // ---------------------------------------------------------------------------------------------

    private fun schedulePersist() {
        synchronized(persistLock) {
            val now = clock()
            if (firstDirtyAt == 0L) firstDirtyAt = now
            persistDirty = true
            val elapsed = (now - firstDirtyAt).coerceAtLeast(0L)
            val waitMs = minOf(PERSIST_DEBOUNCE_MS, (PERSIST_MAX_LATENCY_MS - elapsed).coerceAtLeast(0L))
            persistJob?.cancel()
            persistJob = scope.launch(io) {
                if (waitMs > 0L) delay(waitMs)
                val shouldWrite = synchronized(persistLock) {
                    if (!persistDirty) return@synchronized false
                    persistDirty = false
                    firstDirtyAt = 0L
                    true
                }
                if (shouldWrite) writeData(_data.value)
            }
        }
    }

    /** Schedules an immediate flush if there is a pending debounced library write. */
    fun flushPending() {
        val dirty = synchronized(persistLock) { persistDirty || persistJob?.isActive == true }
        if (dirty) scope.launch(io) { flush() }
    }

    suspend fun flush() = withContext(io) {
        synchronized(persistLock) {
            persistJob?.cancel()
            persistJob = null
            persistDirty = false
            firstDirtyAt = 0L
        }
        // writeData() below writes fresh sidecars for the current snapshot; cancel any earlier
        // debounced sidecar job so an older captured snapshot cannot overwrite them later.
        recentPersistJob?.cancel()
        recentPersistJob = null
        syncStatePersistJob?.cancel()
        syncStatePersistJob = null
        writeData(_data.value)
    }

    /**
     * Cancels any debounced sidecar write and immediately writes sync_state.json for the current
     * snapshot. Used by cloud sync so the watermark is durable before the sync reports success.
     */
    suspend fun flushSyncState(): Unit = withContext(io) {
        syncStatePersistJob?.cancel()
        syncStatePersistJob = null
        writeMutex.withLock {
            runCatching { writeSyncStateFile(_data.value) }
                .onFailure { Log.w(TAG, "Failed to persist sync state", it) }
        }
        Unit
    }

    private data class SyncStateLoad(
        val data: AppData,
        val migratedLegacyPending: Boolean,
        val legacyToken: String? = null,
    )

    private fun applySyncStateFile(data: AppData): SyncStateLoad {
        if (!syncStateFile.exists()) return SyncStateLoad(data, false)
        val text = runCatching { syncStateFile.readText() }.getOrNull() ?: return SyncStateLoad(data, false)
        val legacyToken = extractLegacyCloudToken(text)
        val saved = decodeSyncStateJson(json, text) ?: return SyncStateLoad(data, false, legacyToken)
        return SyncStateLoad(
            data = applyDecodedSyncState(data, saved),
            migratedLegacyPending = saved.cloud.pendingCloudTrackIds.isNotEmpty(),
            legacyToken = legacyToken,
        )
    }

    private fun migrateCloudState(data: AppData): AppData {
        val migrated = data.cloud.migrated()
        return if (migrated == data.cloud) data else data.copy(cloud = migrated)
    }

    /** Mirrors the secure-store effective token into the in-memory (non-serialized) cloud state. */
    private fun applyEffectiveCloudToken(data: AppData): AppData {
        val tokens = cloudTokens ?: return data
        val effective = tokens.effectiveToken.value
        val defaultBase = AccountDefaults.DEFAULT_BASE_URL
        val effectiveBase = defaultBase.ifBlank { data.cloud.baseUrl }
        if (data.cloud.token == effective && data.cloud.baseUrl == effectiveBase) return data
        return data.copy(cloud = data.cloud.copy(token = effective, baseUrl = effectiveBase))
    }

    private fun applyRecentPlaysFile(data: AppData): AppData {
        if (!recentFile.exists()) return data
        val saved = runCatching {
            json.decodeFromString(RecentPlaysFile.serializer(), recentFile.readText())
        }.getOrNull() ?: return data
        val validIds = saved.trackIds
            .filter { data.track(it) != null }
            .distinct()
            .take(MAX_RECENT_PLAYS)
        val updatedAt = saved.updatedAt.takeIf { it > 0L } ?: clock()
        return data.copy(
            recentTrackIds = validIds,
            playlists = upsertRecentPlaylist(data.playlists, validIds, updatedAt),
        )
    }

    private fun upsertRecentPlaylist(
        playlists: List<Playlist>,
        trackIds: List<String>,
        updatedAt: Long,
    ): List<Playlist> {
        val updated = playlists.toMutableList()
        val existingIndex = updated.indexOfFirst { it.id == MuifyIds.RECENT_PLAYS_PLAYLIST }
        if (existingIndex < 0 && trackIds.isEmpty()) return playlists
        val existing = updated.getOrNull(existingIndex)
        val playlist = (existing ?: Playlist(
            id = MuifyIds.RECENT_PLAYS_PLAYLIST,
            name = "Recent plays",
            description = "Up to 100 unique songs you played most recently.",
            owner = "You",
            isEditable = false,
            source = "system",
            createdAt = updatedAt,
        )).copy(trackIds = trackIds, updatedAt = updatedAt)
        if (existingIndex >= 0) {
            updated[existingIndex] = playlist
        } else {
            val likedIndex = updated.indexOfFirst { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }
            updated.add((likedIndex + 1).coerceIn(0, updated.size), playlist)
        }
        return updated
    }

    private fun scheduleRecentPersist(data: AppData = _data.value) {
        val recentPlaylist = data.playlists.firstOrNull { it.id == MuifyIds.RECENT_PLAYS_PLAYLIST }
        val snapshot = RecentPlaysFile(
            trackIds = data.recentTrackIds,
            updatedAt = recentPlaylist?.updatedAt ?: clock(),
        )
        recentPersistJob?.cancel()
        recentPersistJob = scope.launch(io) {
            delay(RECENT_PERSIST_DEBOUNCE_MS)
            writeMutex.withLock {
                runCatching {
                    writeSidecarFile(
                        dest = recentFile,
                        tmpName = "recent.json.tmp",
                        content = json.encodeToString(RecentPlaysFile.serializer(), snapshot),
                    )
                }.onFailure { Log.w(TAG, "Failed to persist recent plays", it) }
            }
        }
    }

    private fun scheduleSyncStatePersist(data: AppData = _data.value) {
        val content = encodeSyncStateJson(json, data)
        syncStatePersistJob?.cancel()
        syncStatePersistJob = scope.launch(io) {
            delay(RECENT_PERSIST_DEBOUNCE_MS)
            writeMutex.withLock {
                runCatching {
                    writeSidecarFile(
                        dest = syncStateFile,
                        tmpName = "sync_state.json.tmp",
                        content = content,
                    )
                }.onFailure { Log.w(TAG, "Failed to persist sync state", it) }
            }
        }
    }

    private suspend fun writeData(data: AppData) {
        writeMutex.withLock {
            runCatching {
                ensureDirs()
                val tmp = File(libraryDir, "library.json.tmp")
                // Stream JSON directly to disk instead of building a huge String + ByteArray
                // (the library can exceed 100 MB of JSON after cloud merges -> OOM).
                FileOutputStream(tmp).use { stream ->
                    json.encodeToStream(AppData.serializer(), data, stream)
                    stream.flush()
                    stream.fd.sync()
                }
                if (!tmp.renameTo(libraryFile)) {
                    libraryFile.delete()
                    if (!tmp.renameTo(libraryFile)) {
                        tmp.copyTo(libraryFile, overwrite = true)
                        tmp.delete()
                    }
                }
            }.onFailure { Log.e(TAG, "Failed to persist library", it) }
            // Keep sidecars in lockstep with any full-library write so a crash cannot leave a
            // stale sidecar overriding newer values from library.json on the next launch.
            runCatching { writeRecentFile(data) }
                .onFailure { Log.w(TAG, "Failed to persist recent plays", it) }
            runCatching { writeSyncStateFile(data) }
                .onFailure { Log.w(TAG, "Failed to persist sync state", it) }
        }
    }

    private fun writeSidecarFile(dest: File, tmpName: String, content: String) {
        ensureDirs()
        val tmp = File(libraryDir, tmpName)
        tmp.writeText(content)
        if (!tmp.renameTo(dest)) {
            dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun writeRecentFile(data: AppData) {
        val playlist = data.playlists.firstOrNull { it.id == MuifyIds.RECENT_PLAYS_PLAYLIST }
        val snapshot = RecentPlaysFile(
            trackIds = data.recentTrackIds,
            updatedAt = playlist?.updatedAt ?: clock(),
        )
        writeSidecarFile(
            dest = recentFile,
            tmpName = "recent.json.tmp",
            content = json.encodeToString(RecentPlaysFile.serializer(), snapshot),
        )
    }

    private fun writeSyncStateFile(data: AppData) {
        writeSidecarFile(
            dest = syncStateFile,
            tmpName = "sync_state.json.tmp",
            content = encodeSyncStateJson(json, data),
        )
    }

    suspend fun loadPlaybackSnapshot(): QueueSnapshot? = withContext(io) {
        if (!queueFile.exists()) return@withContext null
        val snapshot = runCatching {
            json.decodeFromString<QueueSnapshot>(queueFile.readText())
        }.getOrNull() ?: return@withContext null
        lastPersistedQueueKey = PlaybackQueueKey.from(snapshot)
        if (!playbackPositionFile.exists()) return@withContext snapshot
        val position = runCatching {
            json.decodeFromString(PlaybackPositionFile.serializer(), playbackPositionFile.readText())
        }.getOrNull() ?: return@withContext snapshot
        snapshot.copy(
            currentUid = position.currentUid,
            positionMs = position.positionMs,
            repeatMode = position.repeatMode,
        )
    }

    fun savePlaybackSnapshot(snapshot: QueueSnapshot) {
        queuePersistJob?.cancel()
        queuePersistJob = scope.launch(io) {
            delay(RECENT_PERSIST_DEBOUNCE_MS)
            writeMutex.withLock {
                runCatching {
                    ensureDirs()
                    // Split playback persistence so 30s position heartbeats, seeks, and transitions
                    // only rewrite a ~100-byte file instead of re-encoding a multi-MB queue.
                    val queueKey = PlaybackQueueKey.from(snapshot)
                    if (queueKey != lastPersistedQueueKey || !queueFile.exists()) {
                        writeSidecarFile(
                            dest = queueFile,
                            tmpName = "playback.json.tmp",
                            content = json.encodeToString(snapshot),
                        )
                        lastPersistedQueueKey = queueKey
                    }
                    writeSidecarFile(
                        dest = playbackPositionFile,
                        tmpName = "playback_position.json.tmp",
                        content = json.encodeToString(
                            PlaybackPositionFile.serializer(),
                            PlaybackPositionFile(
                                currentUid = snapshot.currentUid,
                                positionMs = snapshot.positionMs,
                                repeatMode = snapshot.repeatMode,
                            ),
                        ),
                    )
                }
            }
        }
    }

    private fun mutate(persist: Boolean = true, block: (AppData) -> AppData) {
        var changed = false
        var recentChanged = false
        var syncStateChanged = false
        val updated = _data.updateAndGet { previous ->
            val next = block(previous)
            if (next !== previous) changed = true
            if (next.recentTrackIds != previous.recentTrackIds ||
                next.playlists.firstOrNull { it.id == MuifyIds.RECENT_PLAYS_PLAYLIST }?.trackIds !=
                previous.playlists.firstOrNull { it.id == MuifyIds.RECENT_PLAYS_PLAYLIST }?.trackIds
            ) {
                recentChanged = true
            }
            if (next.telegram !== previous.telegram || next.cloud !== previous.cloud) {
                syncStateChanged = true
            }
            next
        }
        if (persist && changed) schedulePersist()
        if (recentChanged) scheduleRecentPersist(updated)
        if (syncStateChanged) scheduleSyncStatePersist(updated)
    }

    // ---------------------------------------------------------------------------------------------
    // Import
    // ---------------------------------------------------------------------------------------------

    suspend fun importDocument(uri: Uri): ImportSummary = withContext(io) {
        val strings = stringsFor(_data.value.settings.language)
        val bytes = context.contentResolver.openInputStream(uri)?.use {
            it.readLimited(ImportParser.MAX_IMPORT_BYTES + 1, strings)
        } ?: throw ImportException(strings["data.import.open_failed"])
        val name = queryDisplayName(uri) ?: "backup.json"
        val parsed = ImportParser.parse(name, bytes, strings = strings)
        val source = when {
            parsed.tracks.any { it.source == SourceKind.SPOTIFY } -> SourceKind.SPOTIFY
            else -> SourceKind.IMPORT
        }
        applyImport(parsed, source)
    }

    suspend fun importDocuments(uris: List<Uri>): ImportSummary = withContext(io) {
        if (uris.isEmpty()) return@withContext ImportSummary()
        val strings = stringsFor(_data.value.settings.language)
        val parts = ArrayList<ParsedImport>()
        for (uri in uris) {
            val bytes = context.contentResolver.openInputStream(uri)?.use {
                it.readLimited(ImportParser.MAX_IMPORT_BYTES + 1, strings)
            } ?: throw ImportException(strings["data.import.open_one_failed"])
            val name = queryDisplayName(uri) ?: "backup.json"
            parts += ImportParser.parse(name, bytes, strings = strings)
        }
        val merged = ImportParser.merge(parts, strings)
        val source = if (merged.tracks.any { it.source == SourceKind.SPOTIFY }) SourceKind.SPOTIFY else SourceKind.IMPORT
        applyImport(merged, source)
    }

    suspend fun importTextForTests(text: String, source: String = SourceKind.IMPORT): ImportSummary {
        val strings = stringsFor(_data.value.settings.language)
        val parsed = ImportParser.parse("test.json", text.toByteArray(), strings = strings)
        return applyImport(parsed, source)
    }

    private suspend fun applyImport(parsed: ParsedImport, source: String): ImportSummary =
        withContext(io) {
            val summary = applyImportLocked(parsed, source, copyAssets = false, seed = false)
            schedulePersist()
            summary
        }

    private fun applyImportLocked(
        parsed: ParsedImport,
        source: String,
        copyAssets: Boolean,
        seed: Boolean,
    ): ImportSummary {
        var result: ImportSummary? = null
        // Atomic read-modify-write: concurrent playback/recent/folder-sync updates must not be
        // overwritten by a long-running import that read an older AppData snapshot.
        _data.update { current ->
        val now = clock()
        val existingById = current.tracks.associateBy { it.id }
        val tracksById = current.tracks.associateBy { it.id }.toMutableMap()
        var added = 0
        var updated = 0

        parsed.tracks.forEachIndexed { index, item ->
            val id = item.id ?: stableId("tr", "${item.title}|${item.artists.joinToString()}|${item.album}")
            val old = existingById[id]
            val built = buildTrack(item, id, heightOrder = index, now = now, copyAssets = copyAssets, existing = old, fallbackSource = source)
            if (old == null) {
                tracksById[id] = built
                added++
            } else {
                tracksById[id] = mergeTrack(old, built)
                updated++
            }
        }

        val validIds = tracksById.keys
        val playlists = current.playlists.toMutableList()
        var playlistsAdded = 0
        var playlistsUpdated = 0

        fun ensureLikedPlaylist(): Playlist {
            val existingIndex = playlists.indexOfFirst { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }
            if (existingIndex >= 0) {
                val fixed = playlists[existingIndex].copy(isLiked = true, isEditable = false)
                playlists[existingIndex] = fixed
                return fixed
            }
            val liked = Playlist(
                id = MuifyIds.LIKED_PLAYLIST,
                name = "Liked Songs",
                description = "",
                coverColors = LIKED_GRADIENT,
                createdAt = 0L,
                updatedAt = now,
                pinned = true,
                isLiked = true,
                isEditable = false,
                owner = "You",
                source = "system",
            )
            playlists.add(0, liked)
            return liked
        }

        ensureLikedPlaylist()
        val usedPlaylistIds = playlists.mapTo(HashSet()) { it.id }

        parsed.playlists.forEachIndexed { index, incoming ->
            val trackIds = incoming.trackIds.filter { it in validIds }.distinct()
            val requestedId = incoming.id?.takeIf { it.isNotBlank() && it !in RESERVED_PLAYLIST_IDS }
            val existingIndex = playlists.indexOfFirst { pl ->
                !pl.isLiked && (
                    (requestedId != null && pl.id == requestedId) ||
                        (requestedId == null && pl.name.equals(incoming.name.trim(), ignoreCase = true) && pl.source != "user")
                    )
            }
            if (existingIndex >= 0) {
                val old = playlists[existingIndex]
                playlists[existingIndex] = old.copy(
                    name = incoming.name.trim().ifBlank { old.name },
                    description = incoming.description.ifBlank { old.description },
                    coverUrl = incoming.coverUrl?.takeIf { it.isNotBlank() } ?: old.coverUrl,
                    coverColors = incoming.coverColors ?: old.coverColors,
                    trackIds = trackIds,
                    updatedAt = now - index,
                    pinned = old.pinned || incoming.pinned,
                    owner = incoming.owner.ifBlank { old.owner },
                )
                playlistsUpdated++
            } else {
                val newId = requestedId?.takeIf { it !in usedPlaylistIds }
                    ?: stableId("pl", "${incoming.name}|$index|$source")
                    .takeIf { it !in usedPlaylistIds }
                    ?: "pl-$source-$index-${now}"
                usedPlaylistIds += newId
                playlists.add(
                    Playlist(
                        id = newId,
                        name = incoming.name.trim().ifBlank { "Untitled Playlist" },
                        description = incoming.description.trim(),
                        coverUrl = incoming.coverUrl?.takeIf { it.isNotBlank() },
                        coverColors = incoming.coverColors,
                        trackIds = trackIds,
                        createdAt = now - index,
                        updatedAt = now - index,
                        pinned = incoming.pinned,
                        isEditable = true,
                        owner = incoming.owner.ifBlank { "You" },
                        source = source,
                    ),
                )
                playlistsAdded++
            }
        }

        val likedIndex = playlists.indexOfFirst { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }
        var likedCount = 0
        if (likedIndex >= 0) {
            val likedIds = parsed.liked.filter { it in validIds }.distinct()
            val existing = playlists[likedIndex]
            val merged = if (seed) likedIds + existing.trackIds.filterNot { it in likedIds } else likedIds + existing.trackIds.filterNot { it in likedIds }
            val finalIds = if (seed) parsed.liked.filter { it in validIds }.distinct() else merged.distinct()
            playlists[likedIndex] = existing.copy(trackIds = finalIds, updatedAt = if (finalIds.isNotEmpty()) now else existing.updatedAt)
            likedCount = finalIds.size
        }

        result = ImportSummary(added, updated, playlistsAdded, playlistsUpdated, likedCount)
        current.copy(
            tracks = tracksById.values.toList(),
            playlists = playlists,
            seeded = current.seeded || seed,
        )
        }
        schedulePersist()
        return result ?: ImportSummary(0, 0, 0, 0, 0)
    }

    private fun buildTrack(
        item: MuifyImportTrack,
        id: String,
        heightOrder: Int,
        now: Long,
        copyAssets: Boolean,
        existing: Track?,
        fallbackSource: String,
    ): Track {
        val artists = item.artists.map { it.trim() }.filter { it.isNotBlank() }
            .map { ArtistRef(stableId("ar", it.lowercase()), it) }
            .ifEmpty { existing?.artists ?: listOf(ArtistRef(stableId("ar", "unknown"), "Unknown Artist")) }
        val albumTitle = item.album.trim().ifBlank { existing?.albumTitle ?: UNKNOWN_ALBUM }
        val albumId = AlbumIdentity.canonicalId(albumTitle, artists)

        var audioRel = existing?.audioPath?.takeIf { File(context.filesDir, it).exists() }
        var coverRel = existing?.localCoverPath?.takeIf { File(context.filesDir, it).exists() }
        if (copyAssets) {
            item.audioAsset?.let { asset ->
                val ext = asset.substringAfterLast('.', "mp3")
                copyAsset(asset, "audio/$id.$ext")?.let { audioRel = it }
            }
            item.coverAsset?.let { asset ->
                val ext = asset.substringAfterLast('.', "jpg")
                copyAsset(asset, "covers/$albumId.$ext")?.let { coverRel = it }
            }
        }

        val incomingSource = item.source?.takeIf { it.isNotBlank() } ?: when {
            copyAssets -> SourceKind.SAMPLE
            !item.spotifyUri.isNullOrBlank() || !item.spotifyId.isNullOrBlank() -> SourceKind.SPOTIFY
            else -> fallbackSource
        }
        val finalSource = if (audioRel == null && existing?.audioPath != null) existing.source else incomingSource

        return Track(
            id = id,
            title = item.title.trim().ifBlank { existing?.title ?: "Unknown Track" },
            artists = artists,
            albumId = albumId,
            albumTitle = albumTitle,
            durationMs = item.durationMs.takeIf { it > 0 } ?: existing?.durationMs ?: 0L,
            trackNumber = item.trackNumber.takeIf { it > 0 } ?: existing?.trackNumber ?: 0,
            discNumber = item.discNumber.takeIf { it > 0 } ?: existing?.discNumber ?: 1,
            explicit = item.explicit || (existing?.explicit ?: false),
            coverUrl = item.coverUrl?.takeIf { it.isNotBlank() } ?: existing?.coverUrl,
            localCoverPath = coverRel,
            audioPath = audioRel,
            source = finalSource,
            sourceUrl = item.sourceUrl?.takeIf { it.isNotBlank() } ?: existing?.sourceUrl,
            downloadUrl = item.downloadUrl?.takeIf { it.isNotBlank() } ?: existing?.downloadUrl,
            license = item.license?.takeIf { it.isNotBlank() } ?: existing?.license,
            attribution = item.attribution?.takeIf { it.isNotBlank() } ?: existing?.attribution,
            previewUrl = item.previewUrl?.takeIf { it.isNotBlank() } ?: existing?.previewUrl,
            addedAt = existing?.addedAt?.takeIf { it > 0 } ?: (now - heightOrder),
            year = item.year ?: existing?.year,
            genre = item.genre?.takeIf { it.isNotBlank() } ?: existing?.genre,
            isrc = item.isrc?.takeIf { it.isNotBlank() } ?: existing?.isrc,
            spotifyId = item.spotifyId?.takeIf { it.isNotBlank() } ?: existing?.spotifyId,
        )
    }

    private fun mergeTrack(old: Track, incoming: Track): Track {
        val incomingHasAudio = incoming.audioPath != null
        val mergedArtists = incoming.artists.ifEmpty { old.artists }
        val mergedAlbumTitle = incoming.albumTitle.ifBlank { old.albumTitle }
        return old.copy(
            title = incoming.title.ifBlank { old.title },
            artists = mergedArtists,
            albumId = AlbumIdentity.canonicalId(mergedAlbumTitle, mergedArtists),
            albumTitle = mergedAlbumTitle,
            durationMs = incoming.durationMs.takeIf { it > 0 } ?: old.durationMs,
            trackNumber = incoming.trackNumber.takeIf { it > 0 } ?: old.trackNumber,
            discNumber = incoming.discNumber.takeIf { it > 0 } ?: old.discNumber,
            explicit = old.explicit || incoming.explicit,
            coverUrl = incoming.coverUrl ?: old.coverUrl,
            localCoverPath = incoming.localCoverPath ?: old.localCoverPath,
            audioPath = incoming.audioPath ?: old.audioPath,
            source = if (incomingHasAudio) incoming.source else old.source,
            sourceUrl = incoming.sourceUrl ?: old.sourceUrl,
            downloadUrl = incoming.downloadUrl ?: old.downloadUrl,
            license = incoming.license ?: old.license,
            attribution = incoming.attribution ?: old.attribution,
            previewUrl = incoming.previewUrl ?: old.previewUrl,
            addedAt = old.addedAt.takeIf { it > 0 } ?: incoming.addedAt,
            year = incoming.year ?: old.year,
            genre = incoming.genre ?: old.genre,
            isrc = incoming.isrc ?: old.isrc,
            spotifyId = incoming.spotifyId ?: old.spotifyId,
        )
    }

    private fun copyAsset(assetPath: String, relativeDest: String): String? {
        val dest = File(context.filesDir, relativeDest)
        if (dest.exists() && dest.length() > 0) return relativeDest
        return runCatching {
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, "${dest.name}.part")
            context.assets.open(assetPath).use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            relativeDest
        }.onFailure { Log.e(TAG, "Failed to copy asset $assetPath", it) }.getOrNull()
    }

    // ---------------------------------------------------------------------------------------------
    // Tracks & downloads
    // ---------------------------------------------------------------------------------------------

    /** Adds a track if missing, or returns the existing track (preserving existing audio). */
    fun upsertTrack(track: Track): Track {
        val normalized = AlbumIdentity.canonicalize(track)
        var result = normalized
        mutate { data ->
            var merged: Track? = null
            val updated = ArrayList<Track>(data.tracks.size)
            for (existing in data.tracks) {
                if (existing.id != normalized.id) {
                    updated += existing
                } else if (merged == null) {
                    merged = mergeTrack(existing, normalized)
                    updated += merged!!
                }
                // Any extra duplicate entries for this id are dropped during the upsert.
            }
            if (merged == null) {
                result = normalized
                updated += normalized
            } else {
                result = merged!!
            }
            data.copy(tracks = updated)
        }
        return result
    }

    fun markDownloaded(trackId: String, audioRel: String, coverRel: String? = null) {
        mutate { data ->
            val index = data.tracks.indexOfFirst { it.id == trackId }
            if (index < 0) return@mutate data
            val old = data.tracks[index]
            val updated = old.copy(
                audioPath = audioRel,
                localCoverPath = coverRel ?: old.localCoverPath,
                addedAt = if (old.addedAt > 0) old.addedAt else clock(),
            )
            data.copy(tracks = data.tracks.toMutableList().also { it[index] = updated })
        }
    }

    fun setTrackLocalCover(trackId: String, coverRel: String?) {
        mutate { data ->
            val index = data.tracks.indexOfFirst { it.id == trackId }
            if (index < 0) return@mutate data
            val updated = data.tracks[index].copy(localCoverPath = coverRel)
            data.copy(tracks = data.tracks.toMutableList().also { it[index] = updated })
        }
    }

    /** Deletes the audio file and leaves the metadata in place as not downloaded. */
    fun removeDownload(trackId: String) {
        val track = _data.value.track(trackId) ?: return
        val file = audioFile(track)
        scope.launch(io) { runCatching { file?.delete() } }
        mutate { data ->
            data.copy(tracks = data.tracks.map { if (it.id == trackId) it.copy(audioPath = null) else it })
        }
    }

    /** Removes a local-only track from the library entirely along with its audio file. */
    fun deleteTrack(trackId: String) {
        val track = _data.value.track(trackId) ?: return
        val file = audioFile(track)
        scope.launch(io) { runCatching { file?.delete() } }
        mutate { data ->
            val remainingTracks = data.tracks.filterNot { it.id == trackId }
            val playlists = data.playlists.map { pl ->
                if (trackId in pl.trackIds) pl.copy(trackIds = pl.trackIds.filterNot { it == trackId }, updatedAt = clock()) else pl
            }
            data.copy(
                tracks = remainingTracks,
                playlists = playlists,
                recentTrackIds = data.recentTrackIds.filterNot { it == trackId },
            )
        }
    }

    /**
     * Imports already-copied local files (audio + optional embedded cover). Files that match an
     * existing metadata-only library track are cross-referenced: their audio is attached to that
     * track instead of creating a duplicate, so every playlist containing the song becomes
     * playable and stops showing a download button. Unmatched files become Local Files tracks.
     * The Local Files playlist stays deduplicated.
     */
    fun addImportedLocalTracks(
        imported: List<LocalImport>,
        playlistId: String? = null,
    ): List<Track> {
        if (imported.isEmpty()) return emptyList()
        val now = clock()
        val current = _data.value
        val existingTrackIds = current.tracks.mapTo(HashSet()) { it.id }
        val seenBatchIds = HashSet(existingTrackIds)
        // Deduplicate within the batch as well: selecting the same file several times in one
        // picker result must never create duplicate track ids.
        val fresh = imported.filter { local -> local.id.isNotBlank() && seenBatchIds.add(local.id) }
        if (fresh.isEmpty()) return emptyList()
        val metadataIndex = LocalTrackMatcher.buildIndex(current.tracks)
        val claimedMetadataIds = HashSet<String>()
        val touchedById = LinkedHashMap<String, Track>()
        val mergedExisting = LinkedHashMap<String, Track>()
        val localPlaylistIds = ArrayList<String>()
        val redundantAudioFiles = ArrayList<String>()
        for (local in fresh) {
            // 1. Duplicate within this batch (same song selected twice or several formats/copies).
            val batchMatch = LocalTrackMatcher.findBestInList(local, touchedById.values.toList())
            if (batchMatch != null) {
                redundantAudioFiles += local.audioRelativePath
                localPlaylistIds += batchMatch.id
                continue
            }
            val match = LocalTrackMatcher.findBest(local, metadataIndex)
            if (match != null) {
                if (!match.audioPath.isNullOrBlank()) {
                    // The song is already playable (sample/import/torrent): merge instead of adding
                    // a duplicate library entry, and make sure it is visible in Local Files.
                    redundantAudioFiles += local.audioRelativePath
                    mergedExisting[match.id] = match
                    localPlaylistIds += match.id
                    continue
                }
                if (!claimedMetadataIds.add(match.id)) {
                    // Another selected file already supplied this metadata track; drop the copy.
                    redundantAudioFiles += local.audioRelativePath
                    localPlaylistIds += match.id
                    continue
                }
                val attached = AlbumIdentity.canonicalize(match).copy(
                    localCoverPath = match.localCoverPath ?: local.coverRelativePath,
                    audioPath = local.audioRelativePath,
                    source = local.source,
                    sourceUrl = local.sourceUrl ?: match.sourceUrl,
                    license = local.license ?: match.license,
                    attribution = local.attribution ?: match.attribution,
                    durationMs = match.durationMs.takeIf { it > 0L } ?: local.durationMs,
                    year = match.year ?: local.year,
                    genre = match.genre ?: local.genre,
                    addedAt = match.addedAt.takeIf { it > 0L } ?: now,
                )
                touchedById[attached.id] = attached
                localPlaylistIds += attached.id
            } else {
                val artistName = local.artist.ifBlank { "Unknown Artist" }
                val albumName = local.album.ifBlank { UNKNOWN_ALBUM }
                val newTrack = Track(
                    id = local.id,
                    title = local.title,
                    artists = listOf(ArtistRef(stableId("ar", artistName.lowercase()), artistName)),
                    albumId = AlbumIdentity.canonicalId(albumName, artistName),
                    albumTitle = albumName,
                    durationMs = local.durationMs,
                    trackNumber = local.trackNumber,
                    coverUrl = null,
                    localCoverPath = local.coverRelativePath,
                    audioPath = local.audioRelativePath,
                    source = local.source,
                    sourceUrl = local.sourceUrl,
                    license = local.license,
                    attribution = local.attribution,
                    addedAt = now - touchedById.size,
                    genre = local.genre,
                    year = local.year,
                )
                touchedById[newTrack.id] = newTrack
                localPlaylistIds += newTrack.id
            }
        }
        if (redundantAudioFiles.isNotEmpty()) {
            scope.launch(io) {
                redundantAudioFiles.forEach { rel -> runCatching { File(context.filesDir, rel).delete() } }
            }
        }
        val resultTracks = LinkedHashMap<String, Track>().apply {
            putAll(touchedById)
            putAll(mergedExisting)
        }
        if (touchedById.isEmpty() && mergedExisting.isEmpty()) return emptyList()
        mutate { data ->
            val updatedTracks = ArrayList<Track>(data.tracks.size + touchedById.size)
            for (track in data.tracks) updatedTracks += touchedById[track.id] ?: track
            // Re-check against the latest snapshot inside the atomic update: a concurrent import
            // may have added the same deterministic id meanwhile, which must not duplicate it.
            val latestIds = updatedTracks.mapTo(HashSet()) { it.id }
            for ((id, track) in touchedById) {
                if (latestIds.add(id)) updatedTracks += track
            }
            val playlists = data.playlists.toMutableList()
            val targetId = playlistId ?: MuifyIds.LOCAL_FILES_PLAYLIST
            var idx = playlists.indexOfFirst { it.id == targetId }
            if (idx < 0) {
                playlists.add(
                    Playlist(
                        id = targetId,
                        name = when (targetId) {
                            MuifyIds.DOWNLOADS_PLAYLIST -> "Recently Downloaded"
                            MuifyIds.LOCAL_FILES_PLAYLIST -> "Local Files"
                            MuifyIds.TELEGRAM_PLAYLIST -> "Telegram Files"
                            else -> "Playlist"
                        },
                        description = when (targetId) {
                            MuifyIds.LOCAL_FILES_PLAYLIST -> "Audio imported from this device."
                            MuifyIds.TELEGRAM_PLAYLIST -> "Audio synced from Telegram."
                            else -> "Audio brought into Muify."
                        },
                        trackIds = emptyList(),
                        createdAt = now,
                        updatedAt = now,
                        isEditable = true,
                        owner = "You",
                        source = if (targetId == MuifyIds.TELEGRAM_PLAYLIST) SourceKind.TELEGRAM else "system",
                    ),
                )
                idx = playlists.lastIndex
            } else if (targetId == MuifyIds.TELEGRAM_PLAYLIST) {
                // Keep the Telegram playlist's identity stable, including libraries written
                // before the Telegram branch existed (the target was then named "Playlist").
                val existing = playlists[idx]
                val migrated = existing.copy(
                    name = if (existing.name.isBlank() || existing.name == "Playlist") "Telegram Files" else existing.name,
                    description = existing.description.ifBlank { "Audio synced from Telegram." },
                    source = SourceKind.TELEGRAM,
                )
                if (migrated != existing) playlists[idx] = migrated
            }
            val target = playlists[idx]
            val additions = localPlaylistIds.distinct().filterNot { it in target.trackIds }
            if (additions.isNotEmpty()) {
                playlists[idx] = target.copy(
                    trackIds = additions + target.trackIds,
                    updatedAt = now,
                )
            }
            data.copy(tracks = updatedTracks, playlists = playlists)
        }
        return resultTracks.values.toList()
    }

    /**
     * Attaches an imported audio file to an existing metadata-only track (used when a torrent
     * file was pinned to a track through the exact licensed-source finder).
     */
    fun attachImportedAudio(trackId: String, local: LocalImport): Track? {
        val existing = _data.value.track(trackId) ?: return null
        val now = clock()
        val updated = existing.copy(
            localCoverPath = existing.localCoverPath ?: local.coverRelativePath,
            audioPath = local.audioRelativePath,
            source = local.source,
            sourceUrl = local.sourceUrl ?: existing.sourceUrl,
            downloadUrl = existing.downloadUrl,
            license = local.license ?: existing.license,
            attribution = local.attribution ?: existing.attribution,
            durationMs = existing.durationMs.takeIf { it > 0L } ?: local.durationMs,
            year = existing.year ?: local.year,
            addedAt = existing.addedAt.takeIf { it > 0L } ?: now,
        )
        upsertTrack(updated)
        return updated
    }

    // ---------------------------------------------------------------------------------------------
    // Synced phone folders
    // ---------------------------------------------------------------------------------------------

    fun addSyncedFolder(uri: String, name: String): SyncedFolder {
        val existing = _data.value.syncedFolders.firstOrNull { it.uri == uri }
        val cleanedName = name.trim().ifBlank { "Phone folder" }
        if (existing != null) {
            if (existing.name != cleanedName) {
                val updated = existing.copy(name = cleanedName)
                mutate { data -> data.copy(syncedFolders = data.syncedFolders.map { if (it.id == existing.id) updated else it }) }
                return updated
            }
            return existing
        }
        val folder = SyncedFolder(
            id = "sf-" + UUID.randomUUID().toString().replace("-", "").take(10),
            uri = uri,
            name = cleanedName,
            addedAt = clock(),
        )
        mutate { data -> data.copy(syncedFolders = data.syncedFolders + folder) }
        return folder
    }

    fun removeSyncedFolder(folderId: String) {
        if (_data.value.syncedFolders.none { it.id == folderId }) return
        mutate { data -> data.copy(syncedFolders = data.syncedFolders.filterNot { it.id == folderId }) }
    }

    fun updateSyncedFolder(folder: SyncedFolder) {
        if (_data.value.syncedFolders.none { it.id == folder.id }) return
        mutate { data -> data.copy(syncedFolders = data.syncedFolders.map { if (it.id == folder.id) folder else it }) }
    }

    /** Records an error/status against a folder without touching its file manifest. */
    fun updateFolderSyncResult(folder: SyncedFolder, result: String) {
        if (_data.value.syncedFolders.none { it.id == folder.id }) return
        val updated = folder.copy(lastResult = result)
        mutate { data -> data.copy(syncedFolders = data.syncedFolders.map { if (it.id == folder.id) updated else it }) }
    }

    /**
     * Applies one folder-sync batch atomically: imports/updates tracks, attaches audio to
     * pre-existing metadata tracks without overwriting their metadata, removes sync-owned tracks
     * whose source files vanished, detaches audio from metadata tracks when a synced copy is gone,
     * and keeps Local Files deduplicated.
     */
    fun applyFolderSync(
        folder: SyncedFolder,
        imports: List<LocalImport>,
        removedTrackIds: List<String>,
        detachedTrackIds: List<String> = emptyList(),
        linkedTrackIds: List<String> = emptyList(),
    ): List<Track> {
        val now = clock()
        val filesToDelete = ArrayList<String>()
        val localFilesAdditions = ArrayList<String>(linkedTrackIds)
        val touched = ArrayList<Track>()
        val removedSet = removedTrackIds.toSet()
        val detachedSet = detachedTrackIds.toSet() - removedSet
        mutate { data ->
            val byId = LinkedHashMap<String, Track>(data.tracks.size)
            for (track in data.tracks) byId.putIfAbsent(track.id, track)
            for (trackId in removedSet) {
                val old = byId.remove(trackId) ?: continue
                old.audioPath?.takeIf { it.isNotBlank() }?.let { filesToDelete += it }
                old.localCoverPath?.takeIf { it.startsWith("covers/") }?.let { filesToDelete += it }
            }
            for (trackId in detachedSet) {
                val old = byId[trackId] ?: continue
                old.audioPath?.takeIf { it.isNotBlank() }?.let { filesToDelete += it }
                old.localCoverPath?.takeIf { it.startsWith("covers/") }?.let { filesToDelete += it }
                byId[trackId] = old.copy(audioPath = null, localCoverPath = null)
            }
            imports.forEachIndexed { index, local ->
                val existing = byId[local.id]
                val artistName = local.artist.ifBlank { "Unknown Artist" }
                val albumName = local.album.ifBlank { UNKNOWN_ALBUM }
                if (existing != null) {
                    if (!existing.audioPath.isNullOrBlank() && existing.audioPath != local.audioRelativePath) {
                        filesToDelete += existing.audioPath
                    }
                    val metadataBacked = existing.source != SourceKind.FOLDER
                    val updated = if (metadataBacked) {
                        // A synced file matched an existing metadata-only library track. Keep its
                        // title/artist/album/playlists/source; only supply playable audio + art.
                        localFilesAdditions += existing.id
                        existing.copy(
                            audioPath = local.audioRelativePath,
                            localCoverPath = local.coverRelativePath ?: existing.localCoverPath,
                            durationMs = existing.durationMs.takeIf { it > 0L } ?: local.durationMs,
                            genre = existing.genre ?: local.genre,
                            year = existing.year ?: local.year,
                        )
                    } else {
                        existing.copy(
                            title = local.title,
                            artists = listOf(ArtistRef(stableId("ar", artistName.lowercase()), artistName)),
                            albumId = AlbumIdentity.canonicalId(albumName, artistName),
                            albumTitle = albumName,
                            durationMs = local.durationMs,
                            trackNumber = local.trackNumber,
                            localCoverPath = local.coverRelativePath,
                            audioPath = local.audioRelativePath,
                            source = local.source,
                            sourceUrl = local.sourceUrl,
                            attribution = local.attribution,
                            genre = local.genre ?: existing.genre,
                            year = local.year ?: existing.year,
                        )
                    }
                    byId[local.id] = updated
                    touched += updated
                } else {
                    localFilesAdditions += local.id
                    val created = Track(
                        id = local.id,
                        title = local.title,
                        artists = listOf(ArtistRef(stableId("ar", artistName.lowercase()), artistName)),
                        albumId = AlbumIdentity.canonicalId(albumName, artistName),
                        albumTitle = albumName,
                        durationMs = local.durationMs,
                        trackNumber = local.trackNumber,
                        coverUrl = null,
                        localCoverPath = local.coverRelativePath,
                        audioPath = local.audioRelativePath,
                        source = local.source,
                        sourceUrl = local.sourceUrl,
                        license = local.license,
                        attribution = local.attribution,
                        addedAt = now + (imports.size - index),
                        genre = local.genre,
                        year = local.year,
                    )
                    byId[local.id] = created
                    touched += created
                }
            }
            var playlistsChanged = false
            val localFilesBlocked = removedSet + detachedSet
            val playlists = data.playlists.map { playlist ->
                var ids = playlist.trackIds
                if (removedSet.isNotEmpty()) ids = ids.filterNot { it in removedSet }
                if (playlist.id == MuifyIds.LOCAL_FILES_PLAYLIST) {
                    if (localFilesBlocked.isNotEmpty()) ids = ids.filterNot { it in localFilesBlocked }
                    if (localFilesAdditions.isNotEmpty()) {
                        val additions = localFilesAdditions.distinct().filterNot { it in ids }
                        if (additions.isNotEmpty()) ids = additions + ids
                    }
                }
                if (ids === playlist.trackIds) playlist else {
                    playlistsChanged = true
                    playlist.copy(trackIds = ids, updatedAt = now)
                }
            }.toMutableList()
            if (localFilesAdditions.isNotEmpty() && playlists.none { it.id == MuifyIds.LOCAL_FILES_PLAYLIST }) {
                playlists.add(
                    Playlist(
                        id = MuifyIds.LOCAL_FILES_PLAYLIST,
                        name = "Local Files",
                        description = "Audio imported from this device.",
                        trackIds = localFilesAdditions.distinct(),
                        createdAt = now,
                        updatedAt = now,
                        isEditable = true,
                        owner = "You",
                        source = "system",
                    ),
                )
                playlistsChanged = true
            }
            val folders = if (data.syncedFolders.any { it.id == folder.id }) {
                data.syncedFolders.map { if (it.id == folder.id) folder else it }
            } else {
                data.syncedFolders + folder
            }
            data.copy(
                tracks = byId.values.toList(),
                playlists = if (playlistsChanged) playlists else data.playlists,
                recentTrackIds = if (removedSet.isEmpty()) data.recentTrackIds else data.recentTrackIds.filterNot { it in removedSet },
                syncedFolders = folders,
            )
        }
        if (filesToDelete.isNotEmpty()) {
            scope.launch(io) {
                filesToDelete.distinct().forEach { rel -> runCatching { File(context.filesDir, rel).delete() } }
            }
        }
        return touched
    }

    // ---------------------------------------------------------------------------------------------
    // Playlist mutations
    // ---------------------------------------------------------------------------------------------

    fun createPlaylist(name: String, description: String = "", initialTrackIds: List<String> = emptyList()): String {
        val id = "pl-" + UUID.randomUUID().toString().replace("-", "").take(10)
        val now = clock()
        val valid = initialTrackIds.filter { _data.value.track(it) != null }.distinct()
        val playlist = Playlist(
            id = id,
            name = name.trim().ifBlank { "My Playlist" },
            description = description.trim(),
            trackIds = valid,
            createdAt = now,
            updatedAt = now,
            isEditable = true,
            owner = "You",
            source = "user",
        )
        mutate { it.copy(playlists = listOf(playlist) + it.playlists) }
        return id
    }

    fun updatePlaylist(id: String, name: String? = null, description: String? = null, coverUrl: String? = null) {
        mutate { data ->
            data.copy(
                playlists = data.playlists.map { pl ->
                    if (pl.id != id) pl
                    else pl.copy(
                        name = name?.trim()?.ifBlank { pl.name } ?: pl.name,
                        description = description?.trim() ?: pl.description,
                        coverUrl = coverUrl ?: pl.coverUrl,
                        updatedAt = clock(),
                    )
                },
            )
        }
    }

    fun deletePlaylist(id: String) {
        val pl = _data.value.playlists.firstOrNull { it.id == id } ?: return
        if (pl.isLiked || !pl.isEditable) return
        mutate { data -> data.copy(playlists = data.playlists.filterNot { it.id == id }) }
    }

    fun setPlaylistPinned(id: String, pinned: Boolean) {
        mutate { data ->
            data.copy(
                playlists = data.playlists.map {
                    if (it.id == id && !it.isLiked) it.copy(pinned = pinned) else it
                },
            )
        }
    }

    fun addTracksToPlaylist(playlistId: String, trackIds: List<String>, position: Int? = null) {
        val data = _data.value
        val playlist = data.playlists.firstOrNull { it.id == playlistId } ?: return
        val already = playlist.trackIds.toHashSet()
        // Playlists (and Local Files) are deduplicated: a song appears at most once, even when
        // it is selected in several playlists or added repeatedly.
        val valid = trackIds
            .filter { data.track(it) != null }
            .distinct()
            .filterNot { it in already }
        if (valid.isEmpty()) return
        val now = clock()
        mutate { current ->
            current.copy(
                playlists = current.playlists.map { pl ->
                    if (pl.id != playlistId) pl
                    else {
                        val list = pl.trackIds.toMutableList()
                        val index = (position ?: list.size).coerceIn(0, list.size)
                        list.addAll(index, valid.filterNot { it in list })
                        pl.copy(trackIds = list, updatedAt = now)
                    }
                },
            )
        }
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) = addTracksToPlaylist(playlistId, listOf(trackId))

    /** Removes the occurrence at [index]. Handles duplicates precisely. */
    fun removeTrackAt(playlistId: String, index: Int) {
        mutate { data ->
            data.copy(
                playlists = data.playlists.map { pl ->
                    if (pl.id != playlistId || index !in pl.trackIds.indices) pl
                    else pl.copy(trackIds = pl.trackIds.toMutableList().also { it.removeAt(index) }, updatedAt = clock())
                },
            )
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        mutate { data ->
            data.copy(
                playlists = data.playlists.map { pl ->
                    if (pl.id != playlistId || trackId !in pl.trackIds) pl
                    else pl.copy(trackIds = pl.trackIds.filterNot { it == trackId }, updatedAt = clock())
                },
            )
        }
    }

    fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        mutate { data ->
            data.copy(
                playlists = data.playlists.map { pl ->
                    if (pl.id != playlistId || !pl.isEditable || pl.isLiked || !pl.owner.equals("You", ignoreCase = true)) pl
                    else {
                        val list = pl.trackIds.toMutableList()
                        if (fromIndex !in list.indices) return@map pl
                        val target = toIndex.coerceIn(0, list.lastIndex)
                        if (target == fromIndex) return@map pl
                        val item = list.removeAt(fromIndex)
                        list.add(target, item)
                        pl.copy(trackIds = list, updatedAt = clock())
                    }
                },
            )
        }
    }

    fun toggleLike(trackId: String): Boolean {
        if (_data.value.track(trackId) == null) return false
        val now = clock()
        var nowLiked = false
        mutate { data ->
            val playlists = data.playlists.toMutableList()
            var idx = playlists.indexOfFirst { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }
            if (idx < 0) {
                playlists.add(
                    0,
                    Playlist(
                        id = MuifyIds.LIKED_PLAYLIST,
                        name = "Liked Songs",
                        coverColors = LIKED_GRADIENT,
                        isLiked = true,
                        isEditable = false,
                        pinned = true,
                        updatedAt = now,
                        source = "system",
                    ),
                )
                idx = 0
            }
            val liked = playlists[idx]
            val ids = liked.trackIds.toMutableList()
            if (trackId in ids) {
                ids.removeAll { it == trackId }
                nowLiked = false
            } else {
                ids.add(0, trackId)
                nowLiked = true
            }
            playlists[idx] = liked.copy(trackIds = ids, updatedAt = now, isLiked = true, isEditable = false)
            data.copy(playlists = playlists)
        }
        return nowLiked
    }

    fun setLiked(trackId: String, liked: Boolean) {
        val isLiked = _data.value.likedPlaylist?.trackIds?.contains(trackId) == true
        if (isLiked != liked) toggleLike(trackId)
    }

    // ---------------------------------------------------------------------------------------------
    // History, search, settings
    // ---------------------------------------------------------------------------------------------

    /**
     * Records a play at the front of the unique recent-play history (max 100 songs) and mirrors
     * it into the system "Recent plays" playlist so the list is reachable from Library/Home.
     */
    fun recordPlay(trackId: String) {
        if (_data.value.track(trackId) == null) return
        val now = clock()
        val updated = _data.updateAndGet { data ->
            val next = (listOf(trackId) + data.recentTrackIds.filterNot { it == trackId })
                .filter { data.track(it) != null }
                .distinct()
                .take(MAX_RECENT_PLAYS)
            data.copy(
                recentTrackIds = next,
                playlists = upsertRecentPlaylist(data.playlists, next, now),
            )
        }
        // Persist only the tiny history sidecar; library.json is written on the next full mutation.
        scheduleRecentPersist(updated)
    }

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        mutate { data ->
            val next = (listOf(q) + data.recentSearches.filterNot { it.equals(q, ignoreCase = true) }).take(12)
            data.copy(recentSearches = next)
        }
    }

    fun removeRecentSearch(query: String) {
        mutate { data -> data.copy(recentSearches = data.recentSearches.filterNot { it == query }) }
    }

    fun clearRecentSearches() {
        mutate { it.copy(recentSearches = emptyList()) }
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        mutate { data ->
            // Apply the transform to the latest snapshot and normalize language codes so a partial
            // update (for example toggling Wi-Fi downloads) never drops the language or other fields.
            val nextSettings = data.settings.patched(transform)
            if (nextSettings.debugLoggingEnabled != data.settings.debugLoggingEnabled) {
                Diagnostics.setEnabled(nextSettings.debugLoggingEnabled)
            }
            data.copy(settings = nextSettings)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Telegram sync state
    // ---------------------------------------------------------------------------------------------

    /**
     * Atomically updates Telegram sync state through the same debounced persist path as other
     * library mutations. The token and cursors live only here; tracks and playlists are untouched.
     */
    fun updateTelegramState(transform: (TelegramSyncState) -> TelegramSyncState) {
        // Persisted to the small sync-state sidecar, not the full library JSON.
        mutate(persist = false) { data ->
            val updated = transform(data.telegram)
            if (updated == data.telegram) data else data.copy(telegram = updated)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Muify Cloud archive state
    // ---------------------------------------------------------------------------------------------

    /**
     * Atomically updates the cloud archive settings/state through the same debounced persist path
     * as other library mutations. The token lives only here; tracks and playlists are untouched.
     */
    fun updateCloudState(
        persist: Boolean = false,
        transform: (CloudArchiveState) -> CloudArchiveState,
    ) {
        // Persisted to the small sync-state sidecar; mergeCloudCatalog() still flushes the full
        // library when tracks actually change.
        mutate(persist = persist) { data ->
            val updated = transform(data.cloud.migrated()).migrated()
            val synced = if (cloudTokens != null) {
                updated.copy(token = cloudTokens.effectiveToken.value)
            } else {
                updated
            }
            if (synced == data.cloud) data else data.copy(cloud = synced)
        }
    }

    /**
     * Merges a cloud catalog snapshot into the current library atomically (see [CloudMerge]) and
     * persists immediately. The merge runs against the latest snapshot inside `_data.update`, so
     * concurrent playback history, playlist edits or folder syncs are never overwritten by a
     * stale copy. [transformCloud] can update cloud settings/state in the same atomic write.
     */
    suspend fun mergeCloudCatalog(
        catalog: CloudCatalog,
        transformCloud: ((CloudArchiveState) -> CloudArchiveState)? = null,
    ): CloudMergeReport = withContext(io) {
        val mergeNow = clock()
        var report = CloudMergeReport()
        var changed = false
        _data.update { current ->
            val merged = CloudMerge.merge(current, catalog, mergeNow)
            report = merged.report
            val playlistChanged = merged.appData.playlists !== current.playlists
            val baseCloud = merged.appData.cloud.migrated()
            val transformedCloud = (transformCloud?.invoke(baseCloud) ?: baseCloud).migrated()
            val nextCloud = if (cloudTokens != null) {
                transformedCloud.copy(token = cloudTokens.effectiveToken.value)
            } else {
                transformedCloud
            }
            val cloudChanged = nextCloud != merged.appData.cloud
            changed = merged.report.hasChanges || playlistChanged || cloudChanged
            when {
                !changed -> current
                cloudChanged -> merged.appData.copy(cloud = nextCloud)
                else -> merged.appData
            }
        }
        // A no-op sync (common while polling for requested audio) must not rewrite a large
        // library.json or throw away derived caches on the UI thread.
        if (changed) schedulePersist()
        report
    }

    /**
     * Applies `POST /v1/tracks/status` items to linked cloud tracks without a full manifest sync
     * and schedules persistence when anything changed. A no-op unless the cloud archive is enabled
     * with a saved token.
     */
    suspend fun applyCloudTrackStatuses(
        statuses: List<CloudTrackStatusDto>,
    ): CloudStatusApplyResult = withContext(io) {
        var result = CloudStatusApplyResult(emptyList(), emptyList(), emptyList())
        var changed = false
        _data.update { current ->
            val outcome = CloudMerge.applyCloudStatuses(current, statuses, current.cloud.enabled)
            result = outcome.result
            changed = outcome.data !== current
            outcome.data
        }
        if (changed) schedulePersist()
        result
    }

    /**
     * Links an unlinked local track to a cloud track id returned by `POST /v1/requests`, marks
     * its audio queued and persists immediately. Existing links are left unchanged.
     */
    suspend fun linkCloudTrack(
        localTrackId: String,
        cloudTrackId: String,
        cloudArtistId: String?,
        cloudAlbumId: String?,
        audioStatus: String = "queued",
    ): Track? = withContext(io) {
        var linked: Track? = null
        var changed = false
        val now = clock()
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
                    updatedAt = now,
                )
                linked = updated
                changed = updated != track
                if (changed) current.copy(tracks = current.tracks.toMutableList().also { it[index] = updated })
                else current
            }
        }
        if (changed) schedulePersist()
        linked
    }

    /**
     * Attaches audio downloaded from the Muify Cloud archive to an existing track (setting
     * `source = cloud`, `cloudSource = true` and `cloudAudioAvailable = true`) and persists
     * immediately. Any previous audio file is left on disk untouched.
     */
    /**
     * Adds cloud-track metadata fetched while paging a playlist, without overwriting existing
     * local tracks. Returns the current library track for every requested id (existing or new).
     */
    fun addMissingCloudTracks(tracks: List<Track>): List<Track> {
        if (tracks.isEmpty()) return emptyList()
        val requested = tracks.filter { it.id.isNotBlank() }.distinctBy { it.id }
        if (requested.isEmpty()) return emptyList()
        var changed = false
        val updated = _data.updateAndGet { data ->
            val missing = requested.filter { data.track(it.id) == null }
            if (missing.isEmpty()) {
                data
            } else {
                changed = true
                data.copy(tracks = data.tracks + missing)
            }
        }
        if (changed) schedulePersist()
        return requested.mapNotNull { updated.track(it.id) }
    }

    suspend fun attachCloudAudio(trackId: String, audioRel: String, coverRel: String? = null): Track? =
        withContext(io) {
            var attached: Track? = null
            _data.update { data ->
                val index = data.tracks.indexOfFirst { it.id == trackId }
                if (index < 0) {
                    attached = null
                    data
                } else {
                    val updated = CloudMerge.applyCloudAudio(data.tracks[index], audioRel, coverRel)
                    attached = updated
                    data.copy(tracks = data.tracks.toMutableList().also { it[index] = updated })
                }
            }
            if (attached != null) schedulePersist()
            attached
        }

    /**
     * Ensures a minimal artist profile exists (for artists opened from catalog search or a
     * discography before any of their tracks are in the library). Does not mark the profile as
     * enriched, so the normal enrichment flow still fills bio, image and discography.
     */
    suspend fun ensureArtistProfile(
        artistId: String,
        name: String,
        imageUrl: String? = null,
        genres: List<String> = emptyList(),
    ) = withContext(io) {
        val cleanName = name.trim()
        if (artistId.isBlank() || cleanName.isBlank()) return@withContext
        var changed = false
        _data.update { current ->
            val existing = current.artistProfiles[artistId]
            val cleanGenres = genres.map { it.trim() }.filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }.take(12)
            val next = if (existing == null) {
                ArtistProfile(
                    artistId = artistId,
                    name = cleanName,
                    imageUrl = imageUrl?.takeIf(::isHttpUrl),
                    genres = cleanGenres,
                )
            } else {
                existing.copy(
                    name = existing.name?.takeIf { it.isNotBlank() } ?: cleanName,
                    imageUrl = existing.imageUrl?.takeIf { it.isNotBlank() } ?: imageUrl?.takeIf(::isHttpUrl),
                    genres = if (existing.genres.isEmpty()) cleanGenres else existing.genres,
                )
            }
            if (next == existing) {
                current
            } else {
                changed = true
                current.copy(artistProfiles = current.artistProfiles + (artistId to next))
            }
        }
        if (changed) schedulePersist()
    }

    fun markOpened() {
        updateSettings { it.copy(lastOpenedAt = clock()) }
    }

    fun resetAll() {
        scope.launch(io) {
            runCatching {
                File(context.filesDir, "audio").deleteRecursively()
                File(context.filesDir, "covers").deleteRecursively()
                File(context.filesDir, "tmp").deleteRecursively()
                libraryFile.delete()
                queueFile.delete()
                playbackPositionFile.delete()
                recentFile.delete()
                syncStateFile.delete()
            }
            lastPersistedQueueKey = null
            recentPersistJob?.cancel()
            recentPersistJob = null
            syncStatePersistJob?.cancel()
            syncStatePersistJob = null
            ensureDirs()
            _data.value = AppData(albumIdentityVersion = AlbumIdentityMigration.CURRENT_VERSION)
            seedStarterLibrary()
            _ready.value = true
            flush()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Enrichment (MuEnricher / catalog tracklists)
    // ---------------------------------------------------------------------------------------------

    data class EnrichmentApplyResult(
        val tracksUpdated: Int = 0,
        val albumsUpdated: Int = 0,
        val artistsUpdated: Int = 0,
        val playlistsUpdated: Int = 0,
        val imagesCopied: Int = 0,
    )

    /** Applies a normalized enrichment bundle atomically and schedules persistence if changed. */
    suspend fun applyEnrichment(bundle: EnrichmentBundle, copyAssets: Boolean = false): EnrichmentApplyResult =
        withContext(io) {
            val before = _data.value
            val result = applyEnrichmentLocked(bundle, copyAssets)
            if (_data.value !== before) schedulePersist()
            result
        }

    private fun applyEnrichmentLocked(bundle: EnrichmentBundle, copyAssets: Boolean): EnrichmentApplyResult {
        var imagesCopied = 0
        if (copyAssets) {
            for ((dest, asset) in bundle.assetImages) {
                if (!dest.startsWith("covers/")) continue
                if (copyAsset(asset, dest) != null) imagesCopied++
            }
        }
        var result = EnrichmentApplyResult(imagesCopied = imagesCopied)
        _data.update { current ->
        val now = clock()
        val touched = LinkedHashMap<String, Track>()
        val tracksById = current.tracks.associateBy { it.id }
        val byIsrc = current.tracks.filter { !it.isrc.isNullOrBlank() }.associateBy { it.isrc!!.lowercase() }
        val byMbid = current.tracks.filter { !it.mbid.isNullOrBlank() }.associateBy { it.mbid!! }

        val bundleAlbumIds = HashMap<String, MutableSet<String>>()
        for (enrichment in bundle.trackEnrichments) {
            val target = resolveEnrichmentTarget(enrichment, tracksById, byIsrc, byMbid) ?: continue
            val existing = touched[target.id] ?: tracksById[target.id] ?: continue
            val merged = mergeTrackEnrichment(existing, enrichment, now)
            if (merged != existing) touched[target.id] = merged
            val legacyAlbumId = enrichment.albumId?.trim().orEmpty()
            if (legacyAlbumId.isNotEmpty()) {
                bundleAlbumIds.getOrPut(legacyAlbumId) { LinkedHashSet<String>() }.add(AlbumIdentity.canonicalId(merged))
            }
        }
        val enrichedTracks = if (touched.isEmpty()) current.tracks else current.tracks.map { touched[it.id] ?: it }

        val albumProfiles = current.albumProfiles.toMutableMap()
        val albumProfileKeys = current.albumProfiles.keys
        // Built once for the whole bundle instead of re-canonicalizing every track per profile.
        val profileTargetContext = if (bundle.albumProfiles.isNotEmpty()) {
            AlbumIdentityMigration.targetContext(enrichedTracks)
        } else {
            null
        }
        for (profile in bundle.albumProfiles) {
            if (profile.albumId.isBlank() && profile.title.isNullOrBlank()) continue
            val sanitizedBase = profile.copy(
                albumId = profile.albumId.trim(),
                localCoverPath = profile.localCoverPath?.takeIf { it.isNotBlank() && File(context.filesDir, it).exists() },
                coverUrl = profile.coverUrl?.takeIf(::isHttpUrl),
                sourceUrls = profile.sourceUrls.filterValues(::isHttpUrl),
                enrichedAt = profile.enrichedAt.takeIf { it > 0 } ?: now,
            )
            val targets = AlbumIdentityMigration.resolveProfileTargets(
                profile = sanitizedBase,
                context = profileTargetContext ?: AlbumIdentityMigration.targetContext(enrichedTracks),
                existingProfileKeys = albumProfileKeys,
                extraLegacyAlbumIds = bundleAlbumIds,
            )
            for (target in targets) {
                val sanitized = sanitizedBase.copy(albumId = target)
                val existing = albumProfiles[target]
                val merged = mergeAlbumProfile(existing, sanitized)
                if (merged != existing) albumProfiles[target] = merged
            }
        }

        val artistProfiles = current.artistProfiles.toMutableMap()
        for (profile in bundle.artistProfiles) {
            if (profile.artistId.isBlank()) continue
            val sanitized = profile.copy(
                artistId = profile.artistId.trim(),
                imageUrl = profile.imageUrl?.takeIf(::isHttpUrl),
                bannerUrl = profile.bannerUrl?.takeIf(::isHttpUrl),
                localImagePath = profile.localImagePath?.takeIf { it.isNotBlank() && File(context.filesDir, it).exists() },
                sourceUrls = profile.sourceUrls.filterValues(::isHttpUrl),
                discography = profile.discography
                    .filter { it.title.isNotBlank() }
                    .map { release ->
                        release.copy(
                            coverUrl = release.coverUrl?.takeIf(::isHttpUrl),
                            localCoverPath = release.localCoverPath?.takeIf { it.isNotBlank() && File(context.filesDir, it).exists() },
                        )
                    },
                enrichedAt = profile.enrichedAt.takeIf { it > 0 } ?: now,
            )
            val existing = artistProfiles[sanitized.artistId]
            val merged = mergeArtistProfile(existing, sanitized)
            if (merged != existing) artistProfiles[sanitized.artistId] = merged
        }

        // Materialize complete catalog tracklists as metadata-only tracks and share album-level
        // covers/metadata with every track so rows/now-playing render offline.
        val materializedTracks = AlbumTracklistMaterializer.materialize(enrichedTracks, albumProfiles, now)
        val tracks = materializedTracks.map { baseTrack ->
            val albumId = baseTrack.albumId ?: return@map baseTrack
            val profile = albumProfiles[albumId] ?: return@map baseTrack
            var merged = baseTrack
            if (merged.localCoverPath.isNullOrBlank() && profile.localCoverPath != null) {
                merged = merged.copy(localCoverPath = profile.localCoverPath)
            }
            if (merged.coverUrl.isNullOrBlank() && profile.coverUrl != null) {
                merged = merged.copy(coverUrl = profile.coverUrl)
            }
            if (merged.genres.isEmpty() && profile.genres.isNotEmpty()) merged = merged.copy(genres = profile.genres.take(8))
            if (merged.tags.isEmpty() && profile.tags.isNotEmpty()) merged = merged.copy(tags = profile.tags.take(10))
            if (merged.releaseDate == null && profile.releaseDate != null) merged = merged.copy(releaseDate = profile.releaseDate)
            if (merged.albumType == null && profile.albumType != null) merged = merged.copy(albumType = profile.albumType)
            if (merged.label == null && profile.label != null) merged = merged.copy(label = profile.label)
            if (merged.year == null && profile.year != null) merged = merged.copy(year = profile.year)
            if (merged.enrichedAt == 0L && profile.enrichedAt > 0L) {
                merged = merged.copy(
                    enrichedAt = profile.enrichedAt,
                    enrichmentSources = (merged.enrichmentSources + profile.sources).distinct(),
                    enrichmentConfidence = maxOf(merged.enrichmentConfidence, profile.confidence),
                )
            }
            merged
        }
        val playlistUpdates = bundle.playlistEnrichments.associateBy { it.playlistId }
        val playlists = if (playlistUpdates.isEmpty()) {
            current.playlists
        } else {
            var playlistsChanged = false
            val mapped = current.playlists.map { playlist ->
                val update = playlistUpdates[playlist.id] ?: return@map playlist
                val updatedPlaylist = playlist.copy(
                    coverUrl = update.coverUrl?.takeIf(::isHttpUrl) ?: playlist.coverUrl,
                    description = update.description?.takeIf { it.isNotBlank() } ?: playlist.description,
                )
                if (updatedPlaylist != playlist) playlistsChanged = true
                updatedPlaylist
            }
            if (playlistsChanged) mapped else current.playlists
        }
        val tracksUpdated = tracks.count { track -> tracksById[track.id] != track }
        val albumsUpdated = if (albumProfiles != current.albumProfiles) {
            albumProfiles.keys.count { albumProfiles[it] != current.albumProfiles[it] }
        } else 0
        val artistsUpdated = if (artistProfiles != current.artistProfiles) {
            artistProfiles.keys.count { artistProfiles[it] != current.artistProfiles[it] }
        } else 0
        val playlistsUpdated = if (playlists === current.playlists) {
            0
        } else {
            playlists.zip(current.playlists).count { it.first != it.second }
        }

        result = EnrichmentApplyResult(tracksUpdated, albumsUpdated, artistsUpdated, playlistsUpdated, imagesCopied)
        val updated = current.copy(
            tracks = tracks,
            playlists = playlists,
            artistProfiles = artistProfiles,
            albumProfiles = albumProfiles,
        )
        if (updated == current) current else updated
        }
        return result
    }

    private fun resolveEnrichmentTarget(
        enrichment: TrackEnrichment,
        tracksById: Map<String, Track>,
        byIsrc: Map<String, Track>,
        byMbid: Map<String, Track>,
    ): Track? {
        enrichment.trackId?.takeIf { it.isNotBlank() }?.let { tracksById[it] }?.let { return it }
        enrichment.isrc?.takeIf { it.isNotBlank() }?.let { byIsrc[it.lowercase()] }?.let { return it }
        enrichment.mbid?.takeIf { it.isNotBlank() }?.let { byMbid[it] }?.let { return it }
        val title = enrichment.title?.trim().orEmpty()
        if (title.isBlank()) return null
        val tracks = tracksById.values
        return tracks.firstOrNull { track ->
            track.title.equals(title, ignoreCase = true) &&
                (enrichment.albumTitle.isNullOrBlank() || track.albumTitle.equals(enrichment.albumTitle, ignoreCase = true))
        }
    }

    private fun mergeTrackEnrichment(track: Track, e: TrackEnrichment, now: Long): Track {
        val stamp = e.enrichedAt.takeIf { it > 0 } ?: now
        val localCover = e.localCoverPath?.takeIf { it.isNotBlank() && File(context.filesDir, it).exists() }
        val mergedGenres = (track.genres + e.genres).map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }.take(12)
        val mergedTags = (track.tags + e.tags).map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }.take(16)
        val mergedSources = (track.enrichmentSources + e.sources).map { it.trim() }.filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val mergedArtists = if (track.artists.isEmpty() && !e.artists.isNullOrEmpty()) {
            e.artists.map { it.trim() }.filter { it.isNotBlank() }
                .map { ArtistRef(stableId("ar", it.lowercase()), it) }
        } else {
            track.artists
        }
        val mergedAlbumTitle = e.albumTitle?.takeIf { track.albumTitle.isBlank() && it.isNotBlank() } ?: track.albumTitle
        val merged = track.copy(
            title = e.title?.takeIf { track.title.isBlank() && it.isNotBlank() } ?: track.title,
            artists = mergedArtists,
            albumTitle = mergedAlbumTitle,
            // Enrichment never imports a provider/source album id: always derive the canonical id
            // from the track's final album title + primary artist.
            albumId = AlbumIdentity.canonicalId(mergedAlbumTitle, mergedArtists),
            durationMs = if (track.durationMs > 0) track.durationMs else (e.durationMs ?: 0L).coerceAtLeast(0L),
            trackNumber = if (track.trackNumber > 0) track.trackNumber else (e.trackNumber ?: 0),
            discNumber = if (track.discNumber > 0) track.discNumber else (e.discNumber ?: 1),
            explicit = track.explicit || (e.explicit ?: false),
            isrc = track.isrc?.takeIf { it.isNotBlank() } ?: e.isrc?.takeIf { it.isNotBlank() },
            mbid = track.mbid?.takeIf { it.isNotBlank() } ?: e.mbid?.takeIf { it.isNotBlank() },
            coverUrl = track.coverUrl?.takeIf { it.isNotBlank() } ?: e.coverUrl?.takeIf { it.isNotBlank() && isHttpUrl(it) },
            localCoverPath = localCover ?: track.localCoverPath,
            year = track.year ?: e.year,
            releaseDate = track.releaseDate?.takeIf { it.isNotBlank() } ?: e.releaseDate?.takeIf { it.isNotBlank() },
            albumType = track.albumType?.takeIf { it.isNotBlank() } ?: e.albumType?.takeIf { it.isNotBlank() },
            label = track.label?.takeIf { it.isNotBlank() } ?: e.label?.takeIf { it.isNotBlank() },
            genres = mergedGenres,
            tags = mergedTags,
            enrichedAt = maxOf(track.enrichedAt, stamp),
            enrichmentSources = mergedSources,
            enrichmentConfidence = maxOf(track.enrichmentConfidence, e.confidence.coerceIn(0f, 1f)),
        )
        return merged
    }

    private fun mergeAlbumProfile(old: AlbumProfile?, new: AlbumProfile): AlbumProfile {
        if (old == null) return new
        return old.copy(
            albumId = old.albumId.ifBlank { new.albumId },
            mbid = old.mbid?.takeIf { it.isNotBlank() } ?: new.mbid,
            title = old.title?.takeIf { it.isNotBlank() } ?: new.title,
            artistName = old.artistName?.takeIf { it.isNotBlank() } ?: new.artistName,
            albumType = new.albumType?.takeIf { it.isNotBlank() } ?: old.albumType,
            releaseDate = old.releaseDate?.takeIf { it.isNotBlank() } ?: new.releaseDate,
            year = old.year ?: new.year,
            genres = mergeStrings(old.genres, new.genres, 12),
            tags = mergeStrings(old.tags, new.tags, 16),
            label = old.label?.takeIf { it.isNotBlank() } ?: new.label,
            description = longerText(old.description, new.description),
            coverUrl = old.coverUrl?.takeIf { it.isNotBlank() } ?: new.coverUrl,
            localCoverPath = new.localCoverPath ?: old.localCoverPath,
            trackCount = old.trackCount ?: new.trackCount,
            externalIds = old.externalIds + new.externalIds,
            tracklist = AlbumTracklistMaterializer.mergeTracklists(old.tracklist, new.tracklist),
            tracklistUpdatedAt = maxOf(old.tracklistUpdatedAt, new.tracklistUpdatedAt),
            sourceUrls = old.sourceUrls + new.sourceUrls,
            sources = mergeStrings(old.sources, new.sources, 12),
            confidence = maxOf(old.confidence, new.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(old.enrichedAt, new.enrichedAt),
        )
    }

    private fun mergeArtistProfile(old: ArtistProfile?, new: ArtistProfile): ArtistProfile {
        if (old == null) return new.copy(discography = mergeDiscography(emptyList(), new.discography))
        return old.copy(
            artistId = old.artistId.ifBlank { new.artistId },
            mbid = old.mbid?.takeIf { it.isNotBlank() } ?: new.mbid,
            name = old.name?.takeIf { it.isNotBlank() } ?: new.name,
            sortName = old.sortName?.takeIf { it.isNotBlank() } ?: new.sortName,
            disambiguation = old.disambiguation?.takeIf { it.isNotBlank() } ?: new.disambiguation,
            bio = longerText(old.bio, new.bio),
            shortBio = longerText(old.shortBio, new.shortBio),
            imageUrl = new.imageUrl ?: old.imageUrl,
            localImagePath = new.localImagePath ?: old.localImagePath,
            bannerUrl = new.bannerUrl ?: old.bannerUrl,
            genres = mergeStrings(old.genres, new.genres, 12),
            tags = mergeStrings(old.tags, new.tags, 16),
            country = old.country?.takeIf { it.isNotBlank() } ?: new.country,
            area = old.area?.takeIf { it.isNotBlank() } ?: new.area,
            formedYear = old.formedYear ?: new.formedYear,
            disbandedYear = old.disbandedYear ?: new.disbandedYear,
            members = mergeStrings(old.members, new.members, 40),
            fanCount = old.fanCount ?: new.fanCount,
            discography = mergeDiscography(old.discography, new.discography),
            aliases = mergeStrings(old.aliases, new.aliases, 20),
            sourceUrls = old.sourceUrls + new.sourceUrls,
            sources = mergeStrings(old.sources, new.sources, 12),
            confidence = maxOf(old.confidence, new.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(old.enrichedAt, new.enrichedAt),
        )
    }

    private fun mergeDiscography(
        old: List<DiscographyRelease>,
        new: List<DiscographyRelease>,
    ): List<DiscographyRelease> {
        val merged = LinkedHashMap<String, DiscographyRelease>()
        (old + new).forEach { release ->
            val key = release.mbid?.takeIf { it.isNotBlank() }
                ?: ("${release.title.lowercase().filter { it.isLetterOrDigit() }}|${release.albumType.lowercase()}")
            val prev = merged[key]
            merged[key] = if (prev == null) {
                release
            } else {
                prev.copy(
                    mbid = prev.mbid?.takeIf { it.isNotBlank() } ?: release.mbid,
                    year = prev.year ?: release.year,
                    releaseDate = prev.releaseDate?.takeIf { it.isNotBlank() } ?: release.releaseDate,
                    albumType = prev.albumType.ifBlank { release.albumType },
                    coverUrl = release.coverUrl ?: prev.coverUrl,
                    localCoverPath = release.localCoverPath ?: prev.localCoverPath,
                    trackCount = prev.trackCount ?: release.trackCount,
                    albumId = prev.albumId ?: release.albumId,
                )
            }
        }
        return merged.values.sortedWith(compareBy<DiscographyRelease> { it.year ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
    }

    private fun mergeStrings(a: List<String>, b: List<String>, limit: Int): List<String> =
        (a + b).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(limit)

    private fun longerText(a: String?, b: String?): String? {
        val left = a?.trim().orEmpty()
        val right = b?.trim().orEmpty()
        return when {
            left.isEmpty() -> right.takeIf { it.isNotEmpty() }
            right.isEmpty() -> left
            right.length > left.length -> right
            else -> left
        }
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun InputStream.readLimited(limit: Int, strings: AppStrings): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            total += read
            if (total > limit) throw ImportException(strings["data.import.backup_too_large"])
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    companion object {
        private const val TAG = "LibraryRepository"
        private const val MAX_RECENT_PLAYS = 100
        // Coalesce frequent cloud/enrichment/playlist mutations into a single full-library write,
        // bounded by PERSIST_MAX_LATENCY_MS so continuous activity still flushes periodically.
        private const val PERSIST_DEBOUNCE_MS = 3_000L
        private const val PERSIST_MAX_LATENCY_MS = 15_000L
        private const val RECENT_PERSIST_DEBOUNCE_MS = 500L
        private val RESERVED_PLAYLIST_IDS = setOf(
            MuifyIds.LIKED_PLAYLIST,
            MuifyIds.LOCAL_FILES_PLAYLIST,
            MuifyIds.TELEGRAM_PLAYLIST,
            MuifyIds.DOWNLOADS_PLAYLIST,
            MuifyIds.RECENT_PLAYS_PLAYLIST,
            MuifyIds.CLOUD_PLAYLIST,
        )
        val LIKED_GRADIENT = listOf(0xFF1E3264L, 0xFF4527A0L, 0xFF7A4DD8L)
    }
}
