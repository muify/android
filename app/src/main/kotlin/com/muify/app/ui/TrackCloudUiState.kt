package com.muify.app.ui

import com.muify.app.cloud.CloudOfflineDownloadState
import com.muify.app.cloud.CloudOfflinePhase
import com.muify.app.cloud.CloudPlayback
import com.muify.app.cloud.CloudUrls
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import java.util.Locale

/**
 * Per-row cloud/offline state shown as a non-interactive status icon in track rows.
 * Derived purely from local file presence, the cloud archive configuration, the track's
 * cloud link/status and any explicit offline download state.
 */
enum class TrackCloudUiState {
    LOCAL_DOWNLOADED,
    OFFLINE_DOWNLOADING,
    OFFLINE_QUEUED,
    CLOUD_READY,
    CLOUD_ACQUIRING,
    CLOUD_QUEUED,
    CLOUD_FAILED,
    UNAVAILABLE,
}

/**
 * Resolves the row state in strict precedence order:
 * local file -> offline download downloading/queued -> cloud ready -> cloud acquiring ->
 * cloud queued -> cloud failed -> unavailable. An offline `FAILED` state falls through to the
 * cloud state so the row shows the actual cloud readiness/failure.
 */
fun resolveTrackCloudUiState(
    hasLocalFile: Boolean,
    cloudEnabled: Boolean,
    track: Track,
    offline: CloudOfflineDownloadState?,
): TrackCloudUiState {
    if (hasLocalFile) return TrackCloudUiState.LOCAL_DOWNLOADED
    if (offline != null) {
        when (offline.phase) {
            CloudOfflinePhase.DOWNLOADING -> return TrackCloudUiState.OFFLINE_DOWNLOADING
            CloudOfflinePhase.QUEUED -> return TrackCloudUiState.OFFLINE_QUEUED
            CloudOfflinePhase.FAILED -> Unit
        }
    }
    val cloudTrackId = track.cloudTrackId?.trim().orEmpty()
    if (!cloudEnabled || cloudTrackId.isEmpty()) return TrackCloudUiState.UNAVAILABLE
    if (track.cloudAudioAvailable) return TrackCloudUiState.CLOUD_READY
    return when (track.cloudAudioStatus.trim().lowercase(Locale.ROOT)) {
        "downloading" -> TrackCloudUiState.CLOUD_ACQUIRING
        "queued" -> TrackCloudUiState.CLOUD_QUEUED
        "failed", "needs_source" -> TrackCloudUiState.CLOUD_FAILED
        else -> TrackCloudUiState.UNAVAILABLE
    }
}

/** What tapping a track should do: play (local or cloud stream), queue in cloud, or nothing. */
enum class TrackActivationAction { PLAY, QUEUE_CLOUD, NONE }

/**
 * Tap rule shared by every track list: local files and cloud-ready tracks play in context,
 * cloud-linked tracks whose audio is missing are queued in the cloud archive, and everything
 * else is unavailable. Tapping never downloads audio to the device.
 */
fun resolveTrackActivation(
    hasLocalFile: Boolean,
    track: Track,
    cloud: CloudArchiveState,
): TrackActivationAction {
    if (hasLocalFile || CloudPlayback.streamUrl(track, cloud) != null) {
        return TrackActivationAction.PLAY
    }
    if (cloud.enabled && cloud.token.isNotBlank() && !track.cloudTrackId.isNullOrBlank()) {
        return TrackActivationAction.QUEUE_CLOUD
    }
    return TrackActivationAction.NONE
}

/** One `/v1/requests` batch for explicit offline downloads of cloud-linked tracks. */
data class CloudOfflineDownloadGroup(
    val kind: String,
    val tracks: List<Track>,
    val artistName: String = "",
    val albumTitle: String = "",
)

/**
 * Groups explicit download targets for the cloud archive API: a single track stays `track`,
 * a full album stays `album`, tracks sharing one primary artist become `artist`, and anything
 * mixed uses `track` requests. Non-cloud-linked tracks and duplicate ids are ignored.
 */
fun planCloudOfflineDownloads(tracks: List<Track>): List<CloudOfflineDownloadGroup> {
    val linked = tracks
        .filter { !it.cloudTrackId.isNullOrBlank() }
        .distinctBy { it.id }
    if (linked.isEmpty()) return emptyList()
    if (linked.size == 1) return listOf(CloudOfflineDownloadGroup(kind = "track", tracks = linked))
    val albumIds = linked
        .mapNotNull { it.albumId?.takeIf { id -> id.isNotBlank() } }
        .distinct()
    if (albumIds.size == 1 && linked.all { it.albumId == albumIds.first() }) {
        val first = linked.first()
        return listOf(
            CloudOfflineDownloadGroup(
                kind = "album",
                tracks = linked,
                artistName = first.artists.firstOrNull()?.name.orEmpty(),
                albumTitle = first.albumTitle,
            ),
        )
    }
    val artistNames = linked
        .map { it.artists.firstOrNull()?.name.orEmpty().trim() }
        .filter { it.isNotBlank() }
        .distinct()
    if (artistNames.size == 1) {
        return listOf(
            CloudOfflineDownloadGroup(
                kind = "artist",
                tracks = linked,
                artistName = artistNames.first(),
            ),
        )
    }
    return listOf(CloudOfflineDownloadGroup(kind = "track", tracks = linked))
}

/** Routing of explicit Download targets between the cloud archive and the smart downloader. */
data class ExplicitOfflineDownloadPlan(
    val cloudGroups: List<CloudOfflineDownloadGroup> = emptyList(),
    val smartTrackIds: List<String> = emptyList(),
)

/**
 * Plans explicit Download targets: cloud-linked missing tracks go to the cloud archive only when
 * cloud downloads are usable (enabled, token saved, valid base URL); otherwise — and for every
 * non-cloud track — they fall back to the explicit smart downloader so Download is never a
 * silent no-op. Duplicate track ids keep their first occurrence.
 */
fun planExplicitOfflineDownloads(
    tracks: List<Track>,
    cloud: CloudArchiveState,
): ExplicitOfflineDownloadPlan {
    val cloudUsable = cloud.enabled &&
        cloud.token.isNotBlank() &&
        CloudUrls.normalizeBaseUrl(cloud.baseUrl) != null
    val cloudLinked = ArrayList<Track>()
    val smartIds = ArrayList<String>()
    for (track in tracks.distinctBy { it.id }) {
        if (cloudUsable && !track.cloudTrackId.isNullOrBlank()) {
            cloudLinked += track
        } else {
            smartIds += track.id
        }
    }
    return ExplicitOfflineDownloadPlan(
        cloudGroups = if (cloudLinked.isEmpty()) emptyList() else planCloudOfflineDownloads(cloudLinked),
        smartTrackIds = smartIds,
    )
}
