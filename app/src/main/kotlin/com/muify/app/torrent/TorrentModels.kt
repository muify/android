package com.muify.app.torrent

import kotlinx.serialization.Serializable

/** Where a torrent task came from: a search provider, a magnet link, or a .torrent file/URL. */
enum class TorrentSourceKind { MAGNET, TORRENT_FILE, TORRENT_URL }

enum class TorrentTaskStatus {
    FETCHING_METADATA,
    CHECKING,
    DOWNLOADING,
    PAUSED,
    IMPORTING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
data class TorrentFileEntry(
    val index: Int,
    val path: String,
    val sizeBytes: Long,
    val audio: Boolean,
) {
    val displayName: String get() = path.substringAfterLast('/').ifBlank { path }
}

@Serializable
data class TorrentTask(
    val id: String,
    val name: String,
    val infoHash: String = "",
    val sourceKind: String = TorrentSourceKind.MAGNET.name,
    /** Magnet URI for magnet tasks; original page/feed URL for URL tasks; empty for picked files. */
    val sourceUri: String = "",
    val originLabel: String = "Torrent",
    val licenseLabel: String = "",
    val licenseUrl: String? = null,
    val sourcePageUrl: String? = null,
    val attribution: String? = null,
    /** When set and exactly one audio file is selected, imports attach to this existing library track. */
    val attachTrackId: String? = null,
    /** Smart-download target: when set, only the matching audio file inside this torrent is selected. */
    val targetMatchTitle: String? = null,
    val targetMatchArtist: String? = null,
    val targetMatchAlbum: String? = null,
    val targetMatchTrackNumber: Int = 0,
    val targetMatchDurationMs: Long = 0L,
    val targetAllowSingleFile: Boolean = true,
    /** Directory name under filesDir/torrents that holds the downloaded files. */
    val saveDirName: String,
    val status: TorrentTaskStatus = TorrentTaskStatus.FETCHING_METADATA,
    val progress: Float = 0f,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val downloadRate: Long = 0L,
    val uploadRate: Long = 0L,
    val numPeers: Int = 0,
    val numSeeds: Int = 0,
    val error: String? = null,
    val files: List<TorrentFileEntry> = emptyList(),
    val selectedFileIndices: Set<Int> = emptySet(),
    val metadataReady: Boolean = false,
    val importedTrackIds: List<String> = emptyList(),
    val importedCount: Int = 0,
    val failedFiles: List<String> = emptyList(),
    val addedAt: Long = 0L,
    val completedAt: Long = 0L,
) {
    val isActive: Boolean
        get() = status == TorrentTaskStatus.FETCHING_METADATA ||
            status == TorrentTaskStatus.CHECKING ||
            status == TorrentTaskStatus.DOWNLOADING ||
            status == TorrentTaskStatus.IMPORTING

    val selectedAudioFiles: List<TorrentFileEntry>
        get() = files.filter { it.index in selectedFileIndices && it.audio }

    val selectedBytes: Long
        get() = selectedAudioFiles.sumOf { it.sizeBytes }

    val audioFiles: List<TorrentFileEntry>
        get() = files.filter { it.audio }

    val skippedSelectionCount: Int
        get() = selectedAudioFiles.size - importedCount - failedFiles.size

    val isSmartTarget: Boolean get() = !targetMatchTitle.isNullOrBlank()

    fun targetFileTarget(): TorrentFileTarget? {
        val title = targetMatchTitle?.takeIf { it.isNotBlank() } ?: return null
        return TorrentFileTarget(
            title = title,
            artist = targetMatchArtist.orEmpty(),
            albumTitle = targetMatchAlbum.orEmpty(),
            trackNumber = targetMatchTrackNumber,
            durationMs = targetMatchDurationMs,
        )
    }
}

/** Preview shown before a user confirms a torrent download. */
data class TorrentPreview(
    val sourceKind: TorrentSourceKind,
    val name: String,
    val infoHash: String,
    val totalBytes: Long = 0L,
    val files: List<TorrentFileEntry> = emptyList(),
    val magnetUri: String? = null,
    val sourceUri: String = "",
    val suggestedOrigin: String = "Torrent",
    val licenseLabel: String = "",
    val licenseUrl: String? = null,
    val sourcePageUrl: String? = null,
    val attribution: String? = null,
    val attachTrackId: String? = null,
) {
    val audioFiles: List<TorrentFileEntry> get() = files.filter { it.audio }
    val metadataAvailable: Boolean get() = files.isNotEmpty()
}
