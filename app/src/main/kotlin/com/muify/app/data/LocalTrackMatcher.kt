package com.muify.app.data

import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.search.MuSearch
import com.muify.app.search.SmartTrackMatcher
import com.muify.app.search.TrackIdentity

/** Title-keyed index of library tracks used to cross-reference imported or synced audio. */
class LocalMetadataIndex internal constructor(
    internal val byTitleKey: Map<String, List<Track>>,
    internal val indexedTracks: List<Track>,
) {
    val isEmpty: Boolean get() = indexedTracks.isEmpty()
}

/**
 * Cross-references an imported local file against existing metadata-only library tracks so a
 * song that came from Spotify/streaming metadata becomes playable from the local file instead of
 * showing a download button in playlists. Strict about artist, version flags and duration; album
 * match breaks ties when several editions exist.
 */
object LocalTrackMatcher {
    private val THE_PREFIX = Regex("^the ")

    fun titleKey(title: String): String = SmartTrackMatcher.titleCoreTokens(title).joinToString(" ")

    fun buildIndex(tracks: List<Track>): LocalMetadataIndex {
        val map = HashMap<String, MutableList<Track>>()
        for (track in tracks) {
            val key = titleKey(track.title)
            if (key.isNotEmpty()) map.getOrPut(key) { ArrayList() }.add(track)
        }
        return LocalMetadataIndex(map, tracks)
    }

    fun findBest(local: LocalImport, index: LocalMetadataIndex): Track? {
        val key = titleKey(local.title)
        val candidates = if (key.isNotEmpty()) index.byTitleKey[key].orEmpty() else emptyList()
        return bestAmong(local, candidates)
    }

    /** Matches against already-accepted imports in the same batch (dedupe within one sync/import). */
    fun findBestInList(local: LocalImport, candidates: List<Track>): Track? {
        val key = titleKey(local.title)
        if (key.isEmpty() || candidates.isEmpty()) return null
        return bestAmong(local, candidates.filter { titleKey(it.title) == key })
    }

    private fun bestAmong(local: LocalImport, candidates: List<Track>): Track? {
        val localAlbum = local.album.trim().takeIf { it.isNotBlank() && !it.equals("Local Files", ignoreCase = true) && !it.equals(UNKNOWN_ALBUM, ignoreCase = true) }
        val localIdentity = TrackIdentity(
            title = local.title,
            artists = listOf(local.artist),
            albumTitle = localAlbum,
            durationMs = local.durationMs,
            trackNumber = local.trackNumber,
            year = local.year,
        )
        var best: Track? = null
        var bestScore = -1
        for (candidate in candidates) {
            val metaIdentity = SmartTrackMatcher.fromTrack(candidate)
            val match = SmartTrackMatcher.match(metaIdentity, localIdentity)
            var score = if (match.pinAllowed) match.score else -1
            if (score < 0) {
                // Metadata-only fixtures sometimes lack duration. Fall back to exact normalized
                // title + artist + compatible version flags + album agreement (when known).
                if (!sameCoreTitleAndArtist(metaIdentity, localIdentity)) continue
                if (localAlbum != null && candidate.albumTitle.isNotBlank() &&
                    SmartTrackMatcher.albumCoreTokens(candidate.albumTitle).joinToString(" ") !=
                    SmartTrackMatcher.albumCoreTokens(localAlbum).joinToString(" ")
                ) continue
                if (metaIdentity.durationMs > 0L && local.durationMs > 0L) continue
                val metaFlags = SmartTrackMatcher.versionFlags(candidate.title, candidate.albumTitle) - SmartTrackMatcher.Flag.STUDIO
                val localFlags = SmartTrackMatcher.versionFlags(local.title, localAlbum) - SmartTrackMatcher.Flag.STUDIO
                if (metaFlags != localFlags) continue
                score = 100
            }
            // Prefer a metadata-only target so the imported audio makes an unplayable song playable.
            if (!candidate.audioPath.isNullOrBlank()) score -= 4
            if (score > bestScore) {
                bestScore = score
                best = candidate
            } else if (score == bestScore && best != null) {
                // Prefer same album edition, then closer duration.
                val albumEqual = localAlbum != null &&
                    SmartTrackMatcher.albumCoreTokens(candidate.albumTitle).joinToString(" ") ==
                    SmartTrackMatcher.albumCoreTokens(localAlbum).joinToString(" ")
                val bestAlbumEqual = localAlbum != null &&
                    SmartTrackMatcher.albumCoreTokens(best.albumTitle).joinToString(" ") ==
                    SmartTrackMatcher.albumCoreTokens(localAlbum).joinToString(" ")
                if (albumEqual && !bestAlbumEqual) best = candidate
            }
        }
        return best
    }

    private fun sameCoreTitleAndArtist(meta: TrackIdentity, local: TrackIdentity): Boolean {
        val metaTitle = SmartTrackMatcher.titleCoreTokens(meta.title).joinToString(" ")
        val localTitle = SmartTrackMatcher.titleCoreTokens(local.title).joinToString(" ")
        if (metaTitle.isBlank() || metaTitle != localTitle) return false
        val metaArtist = meta.artists.firstOrNull()?.let { MuSearch.normalizeText(it).replace(THE_PREFIX, "").replace(" and ", " ").trim() }
        val localArtist = local.artists.firstOrNull()?.let { MuSearch.normalizeText(it).replace(THE_PREFIX, "").replace(" and ", " ").trim() }
        if (metaArtist.isNullOrBlank() || localArtist.isNullOrBlank()) return true
        return metaArtist == localArtist
    }
}
