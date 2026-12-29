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

/** True when the cloud archive already holds playable audio for [track]. */
fun trackHasCloudAudio(track: Track): Boolean {
    val cloudTrackId = track.cloudTrackId?.trim().orEmpty()
    if (cloudTrackId.isEmpty()) return false
    if (track.cloudAudioAvailable) return true
    return track.cloudAudioStatus.trim().equals("available", ignoreCase = true)
}

/**
 * True when the empty-cloud "Cloud Request" indicator should appear for a song:
 * the cloud archive is connected but does not hold this track yet. Once the archive has it
 * this becomes false and the indicator disappears.
 */
fun trackNeedsCloudRequest(track: Track, cloudEnabled: Boolean): Boolean =
    cloudEnabled && !trackHasCloudAudio(track)

/**
 * True when an album still needs a Cloud Request: the cloud archive is connected and at least
 * one of its tracks is not archived yet. Disappears once the cloud holds the whole album.
 */
fun albumNeedsCloudRequest(tracks: List<Track>, cloudEnabled: Boolean): Boolean =
    cloudEnabled && tracks.any { !trackHasCloudAudio(it) }

/** What tapping a track should do: play (local or cloud stream), queue in cloud, or nothing. */
enum class TrackActivationAction { PLAY, QUEUE_CLOUD, NONE }

/**
 * Tap rule shared by every track list: local files and cloud-ready tracks play in context;
 * any missing track is queued in the cloud archive when cloud is configured (including unlinked
 * catalog tracks, which the server matches/creates from metadata). Tapping never downloads audio
 * to the device.
 */
fun resolveTrackActivation(
    hasLocalFile: Boolean,
    track: Track,
    cloud: CloudArchiveState,
): TrackActivationAction {
    if (hasLocalFile || CloudPlayback.streamUrl(track, cloud) != null) {
        return TrackActivationAction.PLAY
    }
    if (cloud.enabled && cloud.token.isNotBlank()) {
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
 * Groups explicit download targets for the cloud archive API: a single linked track stays `track`,
 * a full album stays `album`, tracks sharing one primary artist become `artist`, and anything
 * mixed uses `track` requests. Unlinked tracks always stay in their own `track` group (even when
 * they share an album) so each response's cloud id can be linked back to the local track.
 */
fun planCloudOfflineDownloads(tracks: List<Track>): List<CloudOfflineDownloadGroup> {
    val distinct = tracks.distinctBy { it.id }
    if (distinct.isEmpty()) return emptyList()
    val linked = distinct.filter { !it.cloudTrackId.isNullOrBlank() }
    val unlinked = distinct.filter { it.cloudTrackId.isNullOrBlank() }
    val groups = ArrayList<CloudOfflineDownloadGroup>(2)
    if (linked.isNotEmpty()) {
        groups += if (linked.size == 1) {
            CloudOfflineDownloadGroup(kind = "track", tracks = linked)
        } else {
            val albumIds = linked
                .mapNotNull { it.albumId?.takeIf { id -> id.isNotBlank() } }
                .distinct()
            if (albumIds.size == 1 && linked.all { it.albumId == albumIds.first() }) {
                val first = linked.first()
                CloudOfflineDownloadGroup(
                    kind = "album",
                    tracks = linked,
                    artistName = first.artists.firstOrNull()?.name.orEmpty(),
                    albumTitle = first.albumTitle,
                )
            } else {
                val artistNames = linked
                    .map { it.artists.firstOrNull()?.name.orEmpty().trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                if (artistNames.size == 1) {
                    CloudOfflineDownloadGroup(
                        kind = "artist",
                        tracks = linked,
                        artistName = artistNames.first(),
                    )
                } else {
                    CloudOfflineDownloadGroup(kind = "track", tracks = linked)
                }
            }
        }
    }
    if (unlinked.isNotEmpty()) {
        groups += CloudOfflineDownloadGroup(kind = "track", tracks = unlinked)
    }
    return groups
}

/** Routing of explicit Download targets between the cloud archive and the smart downloader. */
data class ExplicitOfflineDownloadPlan(
    val cloudGroups: List<CloudOfflineDownloadGroup> = emptyList(),
    val smartTrackIds: List<String> = emptyList(),
)

/**
 * Plans explicit Download targets: when cloud downloads are usable (enabled, token saved, valid
 * base URL) every missing track — linked or unlinked — goes to the cloud archive; otherwise they
 * fall back to the explicit smart downloader so Download is never a silent no-op. Duplicate track
 * ids keep their first occurrence.
 */
fun planExplicitOfflineDownloads(
    tracks: List<Track>,
    cloud: CloudArchiveState,
): ExplicitOfflineDownloadPlan {
    val cloudUsable = cloud.enabled &&
        cloud.token.isNotBlank() &&
        CloudUrls.normalizeBaseUrl(cloud.baseUrl) != null
    val cloudTargets = ArrayList<Track>()
    val smartIds = ArrayList<String>()
    for (track in tracks.distinctBy { it.id }) {
        if (cloudUsable) {
            cloudTargets += track
        } else {
            smartIds += track.id
        }
    }
    return ExplicitOfflineDownloadPlan(
        cloudGroups = if (cloudTargets.isEmpty()) emptyList() else planCloudOfflineDownloads(cloudTargets),
        smartTrackIds = smartIds,
    )
}
