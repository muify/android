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
