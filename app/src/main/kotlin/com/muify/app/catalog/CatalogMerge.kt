package com.muify.app.catalog

import com.muify.app.model.AlbumIdentity
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrack
import com.muify.app.provider.CatalogTrackHit
import java.util.Locale

/** Pure merge/dedupe rules for open-catalog search results and album tracklists. */
internal object CatalogMerge {
    fun mergeSearchResults(results: List<CatalogSearchResult>, limit: Int): CatalogSearchResult {
        val albums = LinkedHashMap<String, CatalogAlbum>()
        val artists = LinkedHashMap<String, CatalogArtist>()
        val tracks = LinkedHashMap<String, CatalogTrackHit>()
        for (result in results) {
            for (album in result.albums) {
                if (album.title.isBlank()) continue
                val key = "${AlbumIdentity.normalize(album.title)}|${AlbumIdentity.normalize(album.artistName)}"
                val existing = albums[key]
                albums[key] = if (existing == null) album else mergeAlbumMetadata(existing, album)
            }
            for (artist in result.artists) {
                if (artist.name.isBlank()) continue
                val key = AlbumIdentity.normalize(artist.name)
                val existing = artists[key]
                artists[key] = if (existing == null) {
                    artist
                } else {
                    existing.copy(
                        providerItemId = existing.providerItemId ?: artist.providerItemId,
                        imageUrl = existing.imageUrl ?: artist.imageUrl,
                        genres = (existing.genres + artist.genres).distinctBy { it.lowercase(Locale.ROOT) },
                        sourceUrl = existing.sourceUrl ?: artist.sourceUrl,
                    )
                }
            }
            for (hit in result.tracks) {
                if (hit.track.title.isBlank()) continue
                val artist = hit.track.artists.firstOrNull() ?: hit.albumArtist
                val key = "${AlbumIdentity.normalize(hit.track.title)}|${AlbumIdentity.normalize(artist)}"
                val existing = tracks[key]
                tracks[key] = if (existing == null) {
                    hit
                } else {
                    existing.copy(
                        track = existing.track.copy(
                            durationMs = existing.track.durationMs.takeIf { it > 0 } ?: hit.track.durationMs,
                            isrc = existing.track.isrc ?: hit.track.isrc,
                            mbid = existing.track.mbid ?: hit.track.mbid,
                            artists = existing.track.artists.ifEmpty { hit.track.artists },
                        ),
                        albumTitle = existing.albumTitle.ifBlank { hit.albumTitle },
                        albumArtist = existing.albumArtist.ifBlank { hit.albumArtist },
                        albumProviderId = existing.albumProviderId ?: hit.albumProviderId,
                        albumCoverUrl = existing.albumCoverUrl ?: hit.albumCoverUrl,
                        year = existing.year ?: hit.year,
                        releaseDate = existing.releaseDate ?: hit.releaseDate,
                        albumType = existing.albumType ?: hit.albumType,
                    )
                }
            }
        }
        return CatalogSearchResult(
            tracks = tracks.values.take(limit),
            albums = albums.values.take(limit),
            artists = artists.values.take(limit),
        )
    }

    fun mergeAlbums(results: List<CatalogAlbum>): CatalogAlbum {
        val ordered = results.sortedWith(
            compareByDescending<CatalogAlbum> { it.tracks.size }
                .thenBy { providerRank(it.providerId) },
        )
        val base = ordered.first()
        val others = ordered.drop(1)
        val mergedTracks = base.tracks.toMutableList()
        for (other in others) {
            for (track in other.tracks) {
                val index = mergedTracks.indexOfFirst { matchesTrack(it, track) }
                if (index >= 0) {
                    val existing = mergedTracks[index]
                    mergedTracks[index] = existing.copy(
                        artists = existing.artists.ifEmpty { track.artists },
                        durationMs = existing.durationMs.takeIf { it > 0 } ?: track.durationMs,
                        trackNumber = existing.trackNumber.takeIf { it > 0 } ?: track.trackNumber,
                        discNumber = existing.discNumber.takeIf { it > 0 } ?: track.discNumber,
                        explicit = existing.explicit || track.explicit,
                        isrc = existing.isrc?.takeIf { it.isNotBlank() } ?: track.isrc,
                        mbid = existing.mbid?.takeIf { it.isNotBlank() } ?: track.mbid,
                        providerId = existing.providerId ?: track.providerId,
                    )
                }
            }
        }
        val sortedTracks = mergedTracks.sortedWith(
            compareBy<CatalogTrack> { it.discNumber.coerceAtLeast(1) }
                .thenBy { it.trackNumber.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        val externalIds = LinkedHashMap<String, String>()
        val sources = LinkedHashSet<String>()
        val genres = LinkedHashSet<String>()
        val tags = LinkedHashSet<String>()
        for (album in ordered) {
            externalIds.putAll(album.externalIds)
            if (album.providerId.isNotBlank() && !album.providerItemId.isNullOrBlank()) {
                externalIds[providerKey(album.providerId)] = album.providerItemId
            }
            sources += album.sources
            if (album.providerId.isNotBlank()) sources += album.providerId
            genres += album.genres
            tags += album.tags
        }
        return base.copy(
            title = base.title.ifBlank { ordered.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }.orEmpty() },
            artistName = base.artistName.ifBlank { ordered.firstNotNullOfOrNull { it.artistName.takeIf(String::isNotBlank) }.orEmpty() },
            year = base.year ?: ordered.firstNotNullOfOrNull { it.year },
            releaseDate = base.releaseDate?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.releaseDate?.takeIf(String::isNotBlank) },
            albumType = base.albumType?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.albumType?.takeIf(String::isNotBlank) },
            coverUrl = base.coverUrl?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.coverUrl?.takeIf(String::isNotBlank) },
            trackCount = maxOf(sortedTracks.size, ordered.maxOfOrNull { it.trackCount ?: 0 } ?: 0).takeIf { it > 0 },
            label = base.label?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.label?.takeIf(String::isNotBlank) },
            genres = genres.toList(),
            tags = tags.toList(),
            mbid = base.mbid?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.mbid?.takeIf(String::isNotBlank) },
            sourceUrl = base.sourceUrl?.takeIf { it.isNotBlank() }
                ?: ordered.firstNotNullOfOrNull { it.sourceUrl?.takeIf(String::isNotBlank) },
            externalIds = externalIds,
            tracks = sortedTracks,
            sources = sources.toList(),
        )
    }

    fun mergeAlbumMetadata(existing: CatalogAlbum, incoming: CatalogAlbum): CatalogAlbum = existing.copy(
        year = existing.year ?: incoming.year,
        releaseDate = existing.releaseDate?.takeIf { it.isNotBlank() } ?: incoming.releaseDate,
        albumType = existing.albumType?.takeIf { it.isNotBlank() } ?: incoming.albumType,
        coverUrl = existing.coverUrl?.takeIf { it.isNotBlank() } ?: incoming.coverUrl,
        trackCount = existing.trackCount ?: incoming.trackCount,
        label = existing.label?.takeIf { it.isNotBlank() } ?: incoming.label,
        genres = (existing.genres + incoming.genres).distinctBy { it.lowercase(Locale.ROOT) },
        tags = (existing.tags + incoming.tags).distinctBy { it.lowercase(Locale.ROOT) },
        mbid = existing.mbid ?: incoming.mbid,
        sourceUrl = existing.sourceUrl ?: incoming.sourceUrl,
        externalIds = incoming.externalIds + existing.externalIds,
        sources = (existing.sources + incoming.sources).distinct(),
    )

    fun matchesTrack(a: CatalogTrack, b: CatalogTrack): Boolean {
        if (!a.isrc.isNullOrBlank() && !b.isrc.isNullOrBlank() && a.isrc.equals(b.isrc, ignoreCase = true)) return true
        if (!a.mbid.isNullOrBlank() && !b.mbid.isNullOrBlank() && a.mbid == b.mbid) return true
        if (a.trackNumber > 0 && b.trackNumber > 0 &&
            a.discNumber.coerceAtLeast(1) == b.discNumber.coerceAtLeast(1) &&
            a.trackNumber == b.trackNumber
        ) {
            return true
        }
        val titleA = AlbumIdentity.normalize(a.title)
        val titleB = AlbumIdentity.normalize(b.title)
        if (titleA.isNotEmpty() && titleA == titleB) {
            val artistA = AlbumIdentity.normalize(a.artists.firstOrNull())
            val artistB = AlbumIdentity.normalize(b.artists.firstOrNull())
            return artistA.isEmpty() || artistB.isEmpty() || artistA == artistB
        }
        return false
    }

    fun providerKey(providerId: String): String = when (providerId) {
        "deezer_metadata", "deezer" -> "deezer"
        "itunes_metadata", "itunes" -> "itunes"
        "musicbrainz" -> "musicbrainz"
        "wikipedia" -> "wikipedia"
        else -> providerId
    }

    fun providerRank(providerId: String): Int = when (providerKey(providerId)) {
        "deezer" -> 0
        "itunes" -> 1
        "musicbrainz" -> 2
        else -> 3
    }
}
