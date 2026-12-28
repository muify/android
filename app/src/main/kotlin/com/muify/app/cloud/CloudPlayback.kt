package com.muify.app.cloud

import com.muify.app.model.CloudArchiveState
import com.muify.app.model.Track
import java.io.File

/** Resolved playback source for a queue item: an on-device file, a cloud stream, or nothing. */
sealed interface CloudPlaybackSource {
    data class Local(val file: File) : CloudPlaybackSource
    data class Stream(val url: String, val cacheKey: String) : CloudPlaybackSource
    data object Unplayable : CloudPlaybackSource
}

/**
 * Pure resolution rules for streaming cloud archive audio.
 *
 * A track is streamable only when the cloud archive is enabled with a saved token, the base URL is
 * a valid http(s) URL, the track is linked to a safe cloud track id, and the server has reported
 * its audio as available. Local files always win over streaming.
 */
object CloudPlayback {
    private val SAFE_TRACK_ID = Regex("^[A-Za-z0-9_-]+$")
    private val SAFE_STREAM_PATH = Regex("^/v1(/[A-Za-z0-9_-]+)+$")

    /**
     * Absolute stream URL for [track], or null when it cannot be streamed from the cloud archive.
     * Uses the default authenticated endpoint `/v1/tracks/<cloudTrackId>/audio`.
     */
    fun streamUrl(track: Track, cloud: CloudArchiveState): String? {
        if (!cloud.enabled) return null
        if (cloud.token.isBlank()) return null
        val baseUrl = CloudUrls.normalizeBaseUrl(cloud.baseUrl) ?: return null
        if (!track.cloudAudioAvailable) return null
        val trackId = track.cloudTrackId?.trim().orEmpty()
        if (!SAFE_TRACK_ID.matches(trackId)) return null
        return baseUrl + streamPathFor(trackId, storedPath = null)
    }

    fun isStreamable(track: Track, cloud: CloudArchiveState): Boolean = streamUrl(track, cloud) != null

    /**
     * Safe stream path for a track. [storedPath] (when a manifest later carries one) is honored
     * only when it is a plain, safe `/v1/...` path; anything else falls back to the default
     * `/v1/tracks/<cloudTrackId>/audio` endpoint.
     */
    internal fun streamPathFor(trackId: String, storedPath: String? = null): String {
        val stored = storedPath?.trim().orEmpty()
        if (SAFE_STREAM_PATH.matches(stored)) return stored
        return "/v1/tracks/$trackId/audio"
    }

    /**
     * Audio-scoped cache revision: the manifest/status sha256 when present, otherwise the
     * downloaded timestamp and byte size. Keeps cache keys unique when the audio is replaced.
     */
    fun revision(track: Track): String {
        val sha = track.cloudSha256?.trim().orEmpty()
        return if (sha.isNotEmpty()) sha else "${track.cloudDownloadedAt}:${track.cloudSizeBytes}"
    }

    /** Cache key `cloud:<cloudTrackId>:<revision>` for stream items, or null without a cloud id. */
    fun cacheKey(track: Track): String? {
        val id = track.cloudTrackId?.trim().orEmpty()
        if (id.isEmpty()) return null
        return "cloud:$id:${revision(track)}"
    }

    /**
     * Resolves what should play for [track]: an existing non-empty local file, else a cloud
     * stream URL + cache key, else [CloudPlaybackSource.Unplayable].
     */
    fun resolveSource(
        track: Track,
        localFile: File?,
        cloud: CloudArchiveState,
    ): CloudPlaybackSource {
        if (localFile != null && localFile.isFile && localFile.length() > 0L) {
            return CloudPlaybackSource.Local(localFile)
        }
        val url = streamUrl(track, cloud) ?: return CloudPlaybackSource.Unplayable
        val key = cacheKey(track) ?: return CloudPlaybackSource.Unplayable
        return CloudPlaybackSource.Stream(url, key)
    }
}
