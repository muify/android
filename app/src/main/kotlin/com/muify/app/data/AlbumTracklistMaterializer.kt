package com.muify.app.data

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AlbumTrackEntry
import com.muify.app.model.ArtistRef
import com.muify.app.model.CatalogTrackIds
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.model.UNKNOWN_ARTIST
import com.muify.app.model.stableId

/**
 * Pure materialization rules for complete catalog album tracklists.
 *
 * Existing library tracks are matched by ISRC, MusicBrainz id, disc/track position or normalized
 * title and enriched in place (audio is never touched). Missing entries become metadata-only
 * [SourceKind.CATALOG] tracks with deterministic ids, so opening an album always lists every
 * song and the existing smart-download / manual sourcing flows can acquire the missing audio.
 */
object AlbumTracklistMaterializer {
    fun materialize(
        baseTracks: List<Track>,
        albumProfiles: MutableMap<String, AlbumProfile>,
        now: Long,
    ): List<Track> {
        if (albumProfiles.values.none { it.tracklist.isNotEmpty() }) return baseTracks
        val tracks = baseTracks.toMutableList()
        val indexById = HashMap<String, Int>(tracks.size * 2)
        val indicesByAlbum = HashMap<String, MutableList<Int>>()
        tracks.forEachIndexed { index, track ->
            indexById[track.id] = index
            track.albumId?.let { albumId -> indicesByAlbum.getOrPut(albumId) { ArrayList() }.add(index) }
        }
        val profileUpdates = HashMap<String, AlbumProfile>()
        for ((albumId, profile) in albumProfiles) {
            if (profile.tracklist.isEmpty()) continue
            val albumIndices = indicesByAlbum.getOrPut(albumId) { ArrayList() }
            val claimed = HashSet<Int>()
            val stamp = profile.enrichedAt.takeIf { it > 0 } ?: now
            for (entry in profile.tracklist) {
                if (entry.title.isBlank()) continue
                val matchIndex = findTracklistMatch(tracks, albumIndices, claimed, entry)
                if (matchIndex != null) {
                    claimed += matchIndex
                    val existing = tracks[matchIndex]
                    val merged = mergeTracklistEntry(existing, entry, profile, albumId, stamp)
                    if (merged != existing) tracks[matchIndex] = merged
                } else {
                    val newId = CatalogTrackIds.trackId(albumId, entry.discNumber, entry.trackNumber, entry.title)
                    val existingIndex = indexById[newId]
                    if (existingIndex != null) {
                        val existing = tracks[existingIndex]
                        val merged = mergeTracklistEntry(existing, entry, profile, albumId, stamp)
                        if (merged != existing) tracks[existingIndex] = merged
                        claimed += existingIndex
                    } else {
                        val created = createCatalogTrack(newId, entry, profile, albumId, stamp, now)
                        tracks += created
                        val newIndex = tracks.lastIndex
                        indexById[newId] = newIndex
                        albumIndices += newIndex
                        indicesByAlbum[albumId] = albumIndices
                        claimed += newIndex
                    }
                }
            }
            val completeCount = maxOf(profile.trackCount ?: 0, profile.tracklist.size)
            if (profile.trackCount != completeCount) {
                profileUpdates[albumId] = profile.copy(trackCount = completeCount)
            }
        }
        for ((id, profile) in profileUpdates) albumProfiles[id] = profile
        return tracks
    }

    /** Prefers a freshly fetched tracklist, filling missing fields from the previous one. */
    fun mergeTracklists(old: List<AlbumTrackEntry>, new: List<AlbumTrackEntry>): List<AlbumTrackEntry> {
        if (new.isEmpty()) return old
        if (old.isEmpty()) return new
        val oldByKey = old.associateBy { entryKey(it) }
        return new.map { entry ->
            val previous = oldByKey[entryKey(entry)] ?: return@map entry
            entry.copy(
                artists = entry.artists.ifEmpty { previous.artists },
                durationMs = entry.durationMs.takeIf { it > 0 } ?: previous.durationMs,
                isrc = entry.isrc?.takeIf { it.isNotBlank() } ?: previous.isrc,
                mbid = entry.mbid?.takeIf { it.isNotBlank() } ?: previous.mbid,
                providerId = entry.providerId?.takeIf { it.isNotBlank() } ?: previous.providerId,
            )
        }
    }

    private fun entryKey(entry: AlbumTrackEntry): String =
        "${entry.discNumber.coerceAtLeast(1)}|${entry.trackNumber}|${AlbumIdentity.normalize(entry.title)}"

    private fun findTracklistMatch(
        tracks: List<Track>,
        albumIndices: List<Int>,
        claimed: Set<Int>,
        entry: AlbumTrackEntry,
    ): Int? {
        val candidates = albumIndices.filter { it !in claimed }
        if (candidates.isEmpty()) return null
        if (!entry.isrc.isNullOrBlank()) {
            candidates.firstOrNull { tracks[it].isrc.equals(entry.isrc, ignoreCase = true) }?.let { return it }
        }
        if (!entry.mbid.isNullOrBlank()) {
            candidates.firstOrNull { tracks[it].mbid == entry.mbid }?.let { return it }
        }
        if (entry.trackNumber > 0) {
            candidates.firstOrNull { index ->
                val track = tracks[index]
                track.trackNumber == entry.trackNumber &&
                    track.discNumber.coerceAtLeast(1) == entry.discNumber.coerceAtLeast(1)
            }?.let { return it }
        }
        val titleNorm = AlbumIdentity.normalize(entry.title)
        if (titleNorm.isNotEmpty()) {
            candidates.firstOrNull { index ->
                val track = tracks[index]
                AlbumIdentity.normalize(track.title) == titleNorm &&
                    (entry.artists.isEmpty() || track.artists.isEmpty() ||
                        AlbumIdentity.normalize(track.artists.first().name) == AlbumIdentity.normalize(entry.artists.first()))
            }?.let { return it }
        }
        return null
    }

    private fun mergeTracklistEntry(
        track: Track,
        entry: AlbumTrackEntry,
        profile: AlbumProfile,
        albumId: String,
        stamp: Long,
    ): Track {
        val entryArtists = entry.artists.map { it.trim() }.filter { it.isNotBlank() }
            .map { ArtistRef(stableId("ar", it.lowercase()), it) }
        val artists = track.artists.ifEmpty { entryArtists }
        val albumTitle = track.albumTitle.ifBlank { profile.title?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM }
        val sources = (track.enrichmentSources + profile.sources)
            .map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        return track.copy(
            artists = artists,
            albumId = albumId,
            albumTitle = albumTitle,
            durationMs = if (track.durationMs > 0) track.durationMs else entry.durationMs.coerceAtLeast(0L),
            trackNumber = if (track.trackNumber > 0) track.trackNumber else entry.trackNumber.coerceAtLeast(0),
            discNumber = if (track.discNumber > 1) track.discNumber else entry.discNumber.coerceAtLeast(1),
            explicit = track.explicit || entry.explicit,
            isrc = track.isrc?.takeIf { it.isNotBlank() } ?: entry.isrc?.takeIf { it.isNotBlank() },
            mbid = track.mbid?.takeIf { it.isNotBlank() } ?: entry.mbid?.takeIf { it.isNotBlank() },
            coverUrl = track.coverUrl?.takeIf { it.isNotBlank() } ?: profile.coverUrl?.takeIf { it.isNotBlank() },
            localCoverPath = track.localCoverPath?.takeIf { it.isNotBlank() } ?: profile.localCoverPath?.takeIf { it.isNotBlank() },
            year = track.year ?: profile.year,
            releaseDate = track.releaseDate?.takeIf { it.isNotBlank() } ?: profile.releaseDate?.takeIf { it.isNotBlank() },
            albumType = track.albumType?.takeIf { it.isNotBlank() } ?: profile.albumType?.takeIf { it.isNotBlank() },
            label = track.label?.takeIf { it.isNotBlank() } ?: profile.label?.takeIf { it.isNotBlank() },
            genres = if (track.genres.isEmpty()) profile.genres.take(8) else track.genres,
            tags = if (track.tags.isEmpty()) profile.tags.take(10) else track.tags,
            enrichedAt = maxOf(track.enrichedAt, stamp),
            enrichmentSources = sources,
            enrichmentConfidence = maxOf(track.enrichmentConfidence, profile.confidence.coerceIn(0f, 1f)),
        )
    }

    private fun createCatalogTrack(
        id: String,
        entry: AlbumTrackEntry,
        profile: AlbumProfile,
        albumId: String,
        stamp: Long,
        now: Long,
    ): Track {
        val artistNames = entry.artists.map { it.trim() }.filter { it.isNotBlank() }
            .ifEmpty { listOfNotNull(profile.artistName?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }) }
            .ifEmpty { listOf(UNKNOWN_ARTIST) }
        val artists = artistNames.map { ArtistRef(stableId("ar", it.lowercase()), it) }
        return Track(
            id = id,
            title = entry.title.trim(),
            artists = artists,
            albumId = albumId,
            albumTitle = profile.title?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM,
            durationMs = entry.durationMs.coerceAtLeast(0L),
            trackNumber = entry.trackNumber.coerceAtLeast(0),
            discNumber = entry.discNumber.coerceAtLeast(1),
            explicit = entry.explicit,
            coverUrl = profile.coverUrl?.takeIf { it.isNotBlank() },
            localCoverPath = profile.localCoverPath?.takeIf { it.isNotBlank() },
            audioPath = null,
            source = SourceKind.CATALOG,
            addedAt = now,
            year = profile.year,
            releaseDate = profile.releaseDate?.takeIf { it.isNotBlank() },
            albumType = profile.albumType?.takeIf { it.isNotBlank() },
            label = profile.label?.takeIf { it.isNotBlank() },
            isrc = entry.isrc?.takeIf { it.isNotBlank() },
            mbid = entry.mbid?.takeIf { it.isNotBlank() },
            genres = profile.genres.take(8),
            tags = profile.tags.take(10),
            enrichedAt = stamp,
            enrichmentSources = profile.sources,
            enrichmentConfidence = profile.confidence.coerceIn(0f, 1f),
        )
    }
}
