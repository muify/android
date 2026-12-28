package com.muify.app.cloud

import com.muify.app.data.LibraryRepository
import com.muify.app.data.LocalFileImporter
import com.muify.app.data.LocalImportResult
import com.muify.app.data.LocalImportSource
import com.muify.app.model.AppData
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Result of applying a batch of `POST /v1/tracks/status` items to the library.
 *
 * [updatedLocalTrackIds]: local ids of linked tracks whose cloud fields changed.
 * [availableCloudIds]: cloud ids of found items whose audio is available.
 * [terminalCloudIds]: cloud ids resolved as terminal failures (`found=false`, `failed`,
 * `needs_source`, or `none` for a pending request).
 */
data class CloudStatusApplyResult(
    val updatedLocalTrackIds: List<String> = emptyList(),
    val availableCloudIds: List<String> = emptyList(),
    val terminalCloudIds: List<String> = emptyList(),
)

/**
 * Repository surface used by [CloudArchiveManager]. [LibraryRepository] is adapted through
 * [LibraryCloudArchiveRepository], and JVM unit tests provide an in-memory fake.
 */
interface CloudArchiveRepository {
    val data: StateFlow<AppData>

    fun updateCloudState(
        persist: Boolean = false,
        transform: (CloudArchiveState) -> CloudArchiveState,
    )

    suspend fun mergeCloudCatalog(
        catalog: CloudCatalog,
        transformCloud: ((CloudArchiveState) -> CloudArchiveState)? = null,
    ): CloudMergeReport

    /**
     * Applies track status items to linked library tracks without a full manifest sync, persists
     * when anything changed, and classifies the payload's available/terminal cloud ids. A no-op
     * unless the cloud archive is enabled with a saved token.
     */
    suspend fun applyCloudTrackStatuses(statuses: List<CloudTrackStatusDto>): CloudStatusApplyResult

    /**
     * Links an unlinked local track to a cloud track id returned by `POST /v1/requests`, marks it
     * queued, persists immediately and returns the updated track (or null when the track vanished).
     */
    suspend fun linkCloudTrack(
        localTrackId: String,
        cloudTrackId: String,
        cloudArtistId: String?,
        cloudAlbumId: String?,
        audioStatus: String = "queued",
    ): Track?

    suspend fun attachCloudAudio(trackId: String, audioRel: String, coverRel: String? = null): Track?

    fun addMissingCloudTracks(tracks: List<Track>): List<Track>

    fun audioFile(track: Track): File?

    fun tmpDir(): File

    suspend fun flush()

    /** Persists the sync-state sidecar immediately (cancel any pending debounced write). */
    suspend fun flushSyncState()
}

/** Imports downloaded cloud audio into the local library. */
interface CloudAudioImporter {
    suspend fun importFiles(files: List<File>, meta: LocalImportSource): LocalImportResult
}

/** Adapts the app's [LibraryRepository] to [CloudArchiveRepository]. */
class LibraryCloudArchiveRepository(
    private val delegate: LibraryRepository,
) : CloudArchiveRepository {
    override val data: StateFlow<AppData> get() = delegate.data

    override fun updateCloudState(
        persist: Boolean,
        transform: (CloudArchiveState) -> CloudArchiveState,
    ) = delegate.updateCloudState(persist, transform)

    override suspend fun mergeCloudCatalog(
        catalog: CloudCatalog,
        transformCloud: ((CloudArchiveState) -> CloudArchiveState)?,
    ): CloudMergeReport = delegate.mergeCloudCatalog(catalog, transformCloud)

    override suspend fun applyCloudTrackStatuses(
        statuses: List<CloudTrackStatusDto>,
    ): CloudStatusApplyResult = delegate.applyCloudTrackStatuses(statuses)

    override suspend fun linkCloudTrack(
        localTrackId: String,
        cloudTrackId: String,
        cloudArtistId: String?,
        cloudAlbumId: String?,
        audioStatus: String,
    ): Track? = delegate.linkCloudTrack(
        localTrackId = localTrackId,
        cloudTrackId = cloudTrackId,
        cloudArtistId = cloudArtistId,
        cloudAlbumId = cloudAlbumId,
        audioStatus = audioStatus,
    )

    override suspend fun attachCloudAudio(
        trackId: String,
        audioRel: String,
        coverRel: String?,
    ): Track? = delegate.attachCloudAudio(trackId, audioRel, coverRel)

    override fun addMissingCloudTracks(tracks: List<Track>): List<Track> =
        delegate.addMissingCloudTracks(tracks)

    override fun audioFile(track: Track): File? = delegate.audioFile(track)

    override fun tmpDir(): File = delegate.tmpDir()

    override suspend fun flush() = delegate.flush()

    override suspend fun flushSyncState(): Unit = delegate.flushSyncState()
}

/** Adapts the app's [LocalFileImporter] to [CloudAudioImporter]. */
class LibraryCloudAudioImporter(
    private val delegate: LocalFileImporter,
) : CloudAudioImporter {
    override suspend fun importFiles(files: List<File>, meta: LocalImportSource): LocalImportResult =
        delegate.importFiles(files, meta)
}
