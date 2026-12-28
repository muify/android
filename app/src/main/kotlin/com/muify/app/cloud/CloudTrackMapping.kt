package com.muify.app.cloud

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.ArtistRef
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.model.UNKNOWN_ARTIST
import com.muify.app.model.stableId
import java.util.Locale

/**
 * Converts a cloud track detail (`GET /v1/tracks/{id}`) into a metadata-only local track used
 * when a playlist page references a cloud track that is not currently present in the local
 * library. Cloud audio stays downloadable through [Track.cloudTrackId] / [Track.cloudAudioAvailable].
 */
internal fun CloudTrackDto.toLibraryTrack(
    requestedId: String? = null,
    albumCoverUrl: String? = null,
): Track {
    val resolvedId = requestedId?.takeIf { it.isNotBlank() } ?: id
    val artistNames = artists
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .ifEmpty { listOf(UNKNOWN_ARTIST) }
    val artistRefs = artistNames.map { name ->
        ArtistRef(stableId("ar", name.lowercase(Locale.ROOT)), name)
    }
    val resolvedAlbumTitle = albumTitle?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_ALBUM
    val resolvedAlbumId = albumId?.takeIf { it.isNotBlank() }
        ?: AlbumIdentity.canonicalId(resolvedAlbumTitle, artistNames.first())
    return Track(
        id = resolvedId,
        title = title.trim().ifBlank { "Unknown Track" },
        artists = artistRefs,
        albumId = resolvedAlbumId,
        albumTitle = resolvedAlbumTitle,
        durationMs = durationMs.coerceAtLeast(0L),
        trackNumber = trackNumber.coerceAtLeast(0),
        discNumber = discNumber.takeIf { it > 0 } ?: 1,
        explicit = explicit,
        coverUrl = albumCoverUrl?.takeIf { it.isNotBlank() },
        audioPath = null,
        source = SourceKind.CLOUD,
        sourceUrl = sourceUrl?.takeIf { it.isNotBlank() },
        license = license?.takeIf { it.isNotBlank() },
        attribution = attribution?.takeIf { it.isNotBlank() } ?: "Muify Cloud archive",
        isrc = isrc?.trim()?.takeIf { it.isNotEmpty() },
        cloudTrackId = id.takeIf { it.isNotBlank() } ?: resolvedId.takeIf { it.isNotBlank() },
        cloudArtistId = artistId.takeIf { it.isNotBlank() },
        cloudAlbumId = albumId?.takeIf { it.isNotBlank() },
        cloudAudioAvailable = hasCloudAudio,
        cloudAudioStatus = audioStatus,
        cloudSha256 = audio?.sha256?.takeIf { it.isNotBlank() },
        cloudSizeBytes = audio?.sizeBytes?.coerceAtLeast(0L) ?: 0L,
        cloudDownloadedAt = audio?.downloadedAt?.coerceAtLeast(0L) ?: 0L,
        cloudContentType = audio?.contentType?.takeIf { it.isNotBlank() },
        cloudUpdatedAt = updatedAt,
        cloudSource = false,
    )
}
