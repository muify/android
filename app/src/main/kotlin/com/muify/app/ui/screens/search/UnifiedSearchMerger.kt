package com.muify.app.ui.screens.search

import com.muify.app.cloud.CloudSearchAlbumDto
import com.muify.app.cloud.CloudSearchArtistDto
import com.muify.app.cloud.CloudSearchResponseDto
import com.muify.app.cloud.CloudSearchTrackDto
import com.muify.app.model.Album
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.Artist
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrackHit
import com.muify.app.search.MuSearch
import com.muify.app.source.ArchiveSearchItem
import java.util.Locale

sealed interface UnifiedTrackItem {
    val key: String
    val score: Double
    val coverUrl: String?

    data class Local(
        override val key: String,
        override val score: Double,
        val track: Track,
        override val coverUrl: String?,
    ) : UnifiedTrackItem

    data class Cloud(
        override val key: String,
        override val score: Double,
        val track: CloudSearchTrackDto,
        override val coverUrl: String?,
    ) : UnifiedTrackItem

    data class Catalog(
        override val key: String,
        override val score: Double,
        val hit: CatalogTrackHit,
        override val coverUrl: String?,
    ) : UnifiedTrackItem
}

sealed interface UnifiedArtistItem {
    val key: String
    val score: Double
    val imageUrl: String?

    data class Local(
        override val key: String,
        override val score: Double,
        val artist: Artist,
        override val imageUrl: String?,
    ) : UnifiedArtistItem

    data class Cloud(
        override val key: String,
        override val score: Double,
        val artist: CloudSearchArtistDto,
        override val imageUrl: String?,
    ) : UnifiedArtistItem

    data class Catalog(
        override val key: String,
        override val score: Double,
        val artist: CatalogArtist,
        override val imageUrl: String?,
    ) : UnifiedArtistItem
}

sealed interface UnifiedAlbumItem {
    val key: String
    val score: Double
    val coverUrl: String?
    val year: Int?

    data class Local(
        override val key: String,
        override val score: Double,
        val album: Album,
        override val coverUrl: String?,
        override val year: Int?,
    ) : UnifiedAlbumItem

    data class Cloud(
        override val key: String,
        override val score: Double,
        val album: CloudSearchAlbumDto,
        override val coverUrl: String?,
        override val year: Int?,
    ) : UnifiedAlbumItem

    data class Catalog(
        override val key: String,
        override val score: Double,
        val album: CatalogAlbum,
        override val coverUrl: String?,
        override val year: Int?,
    ) : UnifiedAlbumItem

    data class Archive(
        override val key: String,
        override val score: Double,
        val item: ArchiveSearchItem,
        override val coverUrl: String?,
        override val year: Int?,
    ) : UnifiedAlbumItem
}

sealed interface UnifiedTopItem {
    data class TrackTop(val item: UnifiedTrackItem) : UnifiedTopItem
    data class ArtistTop(val item: UnifiedArtistItem) : UnifiedTopItem
    data class AlbumTop(val item: UnifiedAlbumItem) : UnifiedTopItem
    data class PlaylistTop(val playlist: Playlist) : UnifiedTopItem
}

data class MergedSearchResults(
    val query: String = "",
    val topResult: UnifiedTopItem? = null,
    val tracks: List<UnifiedTrackItem> = emptyList(),
    val artists: List<UnifiedArtistItem> = emptyList(),
    val albums: List<UnifiedAlbumItem> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val missingArchiveArtists: List<String> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

/**
 * Pure unified search merger matching the Linux desktop and web clients.
 * Deduplicates across local library, Cloud Archive, open catalogs, and Internet Archive
 * with authority order Local > Cloud (inArchive) > External/Catalog > Internet Archive,
 * backfills missing artwork/year from duplicate hits, and collects missing artist names
 * for priority catalogue discovery.
 */
object UnifiedSearchMerger {

    private val GENERIC_ARTISTS = setOf(
        "",
        "unknown",
        "unknown artist",
        "various",
        "various artists",
        "unknown creator",
        "va",
        "none",
        "n a",
    )

    private fun isGenericArtist(name: String?): Boolean {
        val norm = MuSearch.normalizeText(name.orEmpty())
        return norm.isEmpty() || norm in GENERIC_ARTISTS
    }

    private fun artistKey(name: String?): String = MuSearch.normalizeText(name.orEmpty())

    private fun trackKey(title: String, artist: String): String =
        "${MuSearch.normalizeText(title)}|${MuSearch.normalizeText(artist)}"

    private fun albumKey(title: String, artist: String): String {
        val primary = artist.substringBefore(',').trim().ifBlank { artist }
        return AlbumIdentity.canonicalId(title, primary)
            .ifBlank { "${MuSearch.normalizeText(title)}|${MuSearch.normalizeText(primary)}" }
    }

    private fun editDistanceWithin(a: String, b: String, maxDist: Int): Int {
        val la = a.length
        val lb = b.length
        if (kotlin.math.abs(la - lb) > maxDist) return maxDist + 1
        if (a == b) return 0
        var prev2 = IntArray(lb + 1)
        var prev = IntArray(lb + 1) { it }
        var curr = IntArray(lb + 1)
        for (i in 1..la) {
            curr[0] = i
            var rowMin = curr[0]
            val ca = a[i - 1]
            for (j in 1..lb) {
                val cb = b[j - 1]
                val cost = if (ca == cb) 0 else 1
                var value = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    value = minOf(value, prev2[j - 2] + 1)
                }
                curr[j] = value
                if (value < rowMin) rowMin = value
            }
            if (rowMin > maxDist) return maxDist + 1
            val tmp = prev2
            prev2 = prev
            prev = curr
            curr = tmp
        }
        return if (prev[lb] <= maxDist) prev[lb] else maxDist + 1
    }

    fun scoreQuery(rawQuery: String, primaryText: String, secondaryText: String = ""): Double {
        val q = MuSearch.normalizeText(rawQuery)
        if (q.isEmpty()) return 0.0
        val p = MuSearch.normalizeText(primaryText)
        val s = MuSearch.normalizeText(secondaryText)
        val combined = "$p $s".trim()
        val tokens = q.split(' ').filter { it.length >= 2 }

        if (p.isNotEmpty() && p == q) return 120.0
        if (p.isNotEmpty() && p.startsWith(q)) {
            return 96.0 + minOf(8, (q.length.toDouble() / p.length * 8.0).toInt())
        }
        if (p.isNotEmpty() && " $p".contains(" $q")) return 82.0
        if (tokens.size >= 2 && p.isNotEmpty() && tokens.all { p.contains(it) }) return 74.0
        if (tokens.size >= 2 && combined.isNotEmpty() && tokens.all { combined.contains(it) }) return 68.0
        if (p.isNotEmpty() && p.contains(q)) return 62.0
        if (s.isNotEmpty() && s == q) return 58.0
        if (s.isNotEmpty() && s.startsWith(q)) return 52.0
        if (s.isNotEmpty() && " $s".contains(" $q")) return 44.0
        if (s.isNotEmpty() && s.contains(q)) return 36.0

        if (q.length >= 4 && p.isNotEmpty()) {
            val qMax = if (q.length >= 7) 2 else 1
            if (editDistanceWithin(q, p, qMax) <= qMax) return 48.0
            val pWords = p.split(' ').filter { it.length >= 3 }
            if (tokens.isNotEmpty() && pWords.isNotEmpty()) {
                val allClose = tokens.all { tok ->
                    if (combined.contains(tok)) return@all true
                    val maxD = if (tok.length >= 7) 2 else if (tok.length >= 4) 1 else 0
                    if (maxD == 0) false else pWords.any { w -> editDistanceWithin(tok, w, maxD) <= maxD }
                }
                if (allClose) return 38.0
            }
        }
        return 10.0
    }

    private fun trackOriginBonus(item: UnifiedTrackItem): Int = when (item) {
        is UnifiedTrackItem.Local -> when {
            item.track.hasAudio -> 12
            item.track.cloudTrackId != null -> 10
            else -> 8
        }
        is UnifiedTrackItem.Cloud -> when {
            item.track.audioAvailable -> 7
            item.track.inArchive -> 5
            else -> 2
        }
        is UnifiedTrackItem.Catalog -> 1
    }

    private fun artistOriginBonus(item: UnifiedArtistItem): Int = when (item) {
        is UnifiedArtistItem.Local -> 9
        is UnifiedArtistItem.Cloud -> if (item.artist.inArchive) 6 else 2
        is UnifiedArtistItem.Catalog -> 1
    }

    private fun albumOriginBonus(item: UnifiedAlbumItem): Int = when (item) {
        is UnifiedAlbumItem.Local -> 9
        is UnifiedAlbumItem.Cloud -> if (item.album.inArchive) 6 else 2
        is UnifiedAlbumItem.Catalog -> 2
        is UnifiedAlbumItem.Archive -> 1
    }

    fun merge(
        query: String,
        local: SearchResults,
        cloud: CloudSearchResponseDto?,
        catalog: CatalogSearchResult?,
        archive: List<ArchiveSearchItem>,
        maxMissingArtists: Int = 3,
    ): MergedSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return MergedSearchResults()

        val archiveArtistKeys = HashSet<String>()
        val missingCandidates = mutableListOf<Pair<Double, String>>()
        val seenMissing = HashSet<String>()

        fun noteMissing(name: String?, score: Double) {
            val clean = name?.trim().orEmpty()
            if (isGenericArtist(clean)) return
            val key = artistKey(clean)
            if (key.isEmpty() || key in archiveArtistKeys || !seenMissing.add(key)) return
            missingCandidates.add(score to clean)
        }

        cloud?.artists.orEmpty().forEach { artist ->
            if (artist.inArchive) archiveArtistKeys.add(artistKey(artist.name))
        }
        cloud?.albums.orEmpty().forEach { album ->
            if (album.inArchive && !isGenericArtist(album.artistName)) {
                archiveArtistKeys.add(artistKey(album.artistName))
            }
        }

        // ---- Artists ---------------------------------------------------------
        val artistsMap = LinkedHashMap<String, UnifiedArtistItem>()
        fun addArtist(key: String, candidate: UnifiedArtistItem) {
            if (key.isEmpty()) return
            val existing = artistsMap[key]
            if (existing == null) {
                artistsMap[key] = candidate
                return
            }
            if (existing.imageUrl.isNullOrBlank() && !candidate.imageUrl.isNullOrBlank()) {
                artistsMap[key] = when (existing) {
                    is UnifiedArtistItem.Local -> existing.copy(imageUrl = candidate.imageUrl)
                    is UnifiedArtistItem.Cloud -> existing.copy(imageUrl = candidate.imageUrl)
                    is UnifiedArtistItem.Catalog -> existing.copy(imageUrl = candidate.imageUrl)
                }
            }
        }

        local.artists.forEach { artist ->
            addArtist(
                artistKey(artist.name),
                UnifiedArtistItem.Local(
                    key = "local-ar:${artist.id}",
                    score = scoreQuery(trimmed, artist.name),
                    artist = artist,
                    imageUrl = artist.coverUrl,
                ),
            )
        }
        cloud?.artists.orEmpty().forEach { artist ->
            val score = scoreQuery(trimmed, artist.name)
            addArtist(
                artistKey(artist.name),
                UnifiedArtistItem.Cloud(
                    key = "cloud-ar:${artist.id}",
                    score = score,
                    artist = artist,
                    imageUrl = artist.imageUrl,
                ),
            )
            if (!artist.inArchive) noteMissing(artist.name, score + 4.0)
        }
        catalog?.artists.orEmpty().forEach { artist ->
            val score = scoreQuery(trimmed, artist.name, artist.genres.joinToString(" "))
            addArtist(
                artistKey(artist.name),
                UnifiedArtistItem.Catalog(
                    key = "cat-ar:${artist.providerId}:${artist.providerItemId ?: artist.name}",
                    score = score,
                    artist = artist,
                    imageUrl = artist.imageUrl,
                ),
            )
            noteMissing(artist.name, score + 3.0)
        }

        // ---- Albums ----------------------------------------------------------
        val albumsMap = LinkedHashMap<String, UnifiedAlbumItem>()
        val albumCoverByTitleArtist = HashMap<String, String>()
        fun addAlbum(key: String, candidate: UnifiedAlbumItem, title: String, artistName: String) {
            if (key.isEmpty()) return
            val cover = candidate.coverUrl
            if (!cover.isNullOrBlank()) {
                albumCoverByTitleArtist.putIfAbsent(trackKey(title, artistName), cover)
            }
            val existing = albumsMap[key]
            if (existing == null) {
                albumsMap[key] = candidate
                return
            }
            val mergedCover = existing.coverUrl?.takeIf { it.isNotBlank() } ?: candidate.coverUrl
            val mergedYear = existing.year ?: candidate.year
            if (mergedCover != existing.coverUrl || mergedYear != existing.year) {
                albumsMap[key] = when (existing) {
                    is UnifiedAlbumItem.Local -> existing.copy(coverUrl = mergedCover, year = mergedYear)
                    is UnifiedAlbumItem.Cloud -> existing.copy(coverUrl = mergedCover, year = mergedYear)
                    is UnifiedAlbumItem.Catalog -> existing.copy(coverUrl = mergedCover, year = mergedYear)
                    is UnifiedAlbumItem.Archive -> existing.copy(coverUrl = mergedCover, year = mergedYear)
                }
            }
        }

        local.albums.forEach { album ->
            val artistLine = album.artistLine
            addAlbum(
                albumKey(album.title, artistLine),
                UnifiedAlbumItem.Local(
                    key = "local-al:${album.id}",
                    score = scoreQuery(trimmed, album.title, artistLine),
                    album = album,
                    coverUrl = album.coverUrl,
                    year = album.year,
                ),
                album.title,
                artistLine,
            )
        }
        cloud?.albums.orEmpty().forEach { album ->
            val score = scoreQuery(trimmed, album.title, album.artistName)
            addAlbum(
                albumKey(album.title, album.artistName),
                UnifiedAlbumItem.Cloud(
                    key = "cloud-al:${album.resolvedId}",
                    score = score,
                    album = album,
                    coverUrl = album.coverUrl,
                    year = album.year,
                ),
                album.title,
                album.artistName,
            )
            if (!album.inArchive) noteMissing(album.artistName, score + 1.0)
        }
        catalog?.albums.orEmpty().forEach { album ->
            val score = scoreQuery(trimmed, album.title, album.artistName)
            addAlbum(
                albumKey(album.title, album.artistName),
                UnifiedAlbumItem.Catalog(
                    key = "cat-al:${album.providerId}:${album.providerItemId ?: album.title}",
                    score = score,
                    album = album,
                    coverUrl = album.coverUrl,
                    year = album.year,
                ),
                album.title,
                album.artistName,
            )
            noteMissing(album.artistName, score)
        }
        archive.forEach { item ->
            val creator = item.creator.ifBlank { "Unknown Artist" }
            addAlbum(
                albumKey(item.title, creator),
                UnifiedAlbumItem.Archive(
                    key = "ia-al:${item.identifier}",
                    score = scoreQuery(trimmed, item.title, creator),
                    item = item,
                    coverUrl = item.coverUrl,
                    year = item.year,
                ),
                item.title,
                creator,
            )
        }

        // ---- Tracks ----------------------------------------------------------
        val tracksMap = LinkedHashMap<String, UnifiedTrackItem>()
        fun addTrack(key: String, candidate: UnifiedTrackItem) {
            if (key.isEmpty()) return
            val existing = tracksMap[key]
            if (existing == null) {
                tracksMap[key] = candidate
                return
            }
            if (existing.coverUrl.isNullOrBlank() && !candidate.coverUrl.isNullOrBlank()) {
                tracksMap[key] = when (existing) {
                    is UnifiedTrackItem.Local -> existing.copy(coverUrl = candidate.coverUrl)
                    is UnifiedTrackItem.Cloud -> existing.copy(coverUrl = candidate.coverUrl)
                    is UnifiedTrackItem.Catalog -> existing.copy(coverUrl = candidate.coverUrl)
                }
            }
        }

        local.tracks.forEach { track ->
            val primaryArtist = track.artists.firstOrNull()?.name ?: track.artistLine
            val cover = track.coverUrl?.takeIf { it.isNotBlank() }
                ?: albumCoverByTitleArtist[trackKey(track.albumTitle, primaryArtist)]
            addTrack(
                trackKey(track.title, primaryArtist),
                UnifiedTrackItem.Local(
                    key = "local-tr:${track.id}",
                    score = scoreQuery(trimmed, track.title, "${track.artistLine} ${track.albumTitle}"),
                    track = track,
                    coverUrl = cover,
                ),
            )
        }
        cloud?.tracks.orEmpty().forEach { track ->
            val primaryArtist = track.artists.firstOrNull().orEmpty()
            val cover = track.coverUrl?.takeIf { it.isNotBlank() }
                ?: track.albumTitle?.let { albumCoverByTitleArtist[trackKey(it, primaryArtist)] }
            val score = scoreQuery(
                trimmed,
                track.title,
                "${track.artists.joinToString(" ")} ${track.albumTitle.orEmpty()}",
            )
            addTrack(
                trackKey(track.title, primaryArtist),
                UnifiedTrackItem.Cloud(
                    key = "cloud-tr:${track.resolvedId}",
                    score = score,
                    track = track,
                    coverUrl = cover,
                ),
            )
            if (!track.inArchive) noteMissing(primaryArtist, score - 1.0)
        }
        catalog?.tracks.orEmpty().forEach { hit ->
            val primaryArtist = hit.track.artists.firstOrNull() ?: hit.albumArtist
            val cover = hit.albumCoverUrl?.takeIf { it.isNotBlank() }
                ?: albumCoverByTitleArtist[trackKey(hit.albumTitle, primaryArtist)]
            val score = scoreQuery(trimmed, hit.track.title, "$primaryArtist ${hit.albumTitle}")
            addTrack(
                trackKey(hit.track.title, primaryArtist),
                UnifiedTrackItem.Catalog(
                    key = "cat-tr:${hit.providerId}:${hit.track.providerId ?: hit.track.title}",
                    score = score,
                    hit = hit,
                    coverUrl = cover,
                ),
            )
            noteMissing(primaryArtist, score - 2.0)
        }

        val isProviderV2 = (cloud?.schemaVersion ?: 1) >= 2
        val rankedTracks: List<UnifiedTrackItem>
        val rankedArtists: List<UnifiedArtistItem>
        val rankedAlbums: List<UnifiedAlbumItem>

        if (isProviderV2 && cloud != null) {
            fun <T> orderByKeys(keys: List<String>, fullMap: Map<String, T>): List<T> {
                val out = mutableListOf<T>()
                val used = mutableSetOf<String>()
                for (k in keys) {
                    if (k.isBlank() || !used.add(k)) continue
                    fullMap[k]?.let { out.add(it) }
                }
                for ((k, v) in fullMap) {
                    if (k !in used) out.add(v)
                }
                return out
            }
            rankedTracks = orderByKeys(
                cloud.tracks.map { trackKey(it.title, it.artists.firstOrNull().orEmpty()) },
                tracksMap,
            )
            rankedArtists = orderByKeys(
                cloud.artists.map { artistKey(it.name) },
                artistsMap,
            )
            rankedAlbums = orderByKeys(
                cloud.albums.map { albumKey(it.title, it.artistName) },
                albumsMap,
            )
        } else {
            rankedTracks = tracksMap.values.sortedWith(
                compareByDescending<UnifiedTrackItem> { it.score }
                    .thenByDescending { trackOriginBonus(it) }
                    .thenByDescending { !it.coverUrl.isNullOrBlank() },
            )
            rankedArtists = artistsMap.values.sortedWith(
                compareByDescending<UnifiedArtistItem> { it.score }
                    .thenByDescending { artistOriginBonus(it) }
                    .thenByDescending { !it.imageUrl.isNullOrBlank() },
            )
            rankedAlbums = albumsMap.values.sortedWith(
                compareByDescending<UnifiedAlbumItem> { it.score }
                    .thenByDescending { albumOriginBonus(it) }
                    .thenByDescending { !it.coverUrl.isNullOrBlank() },
            )
        }

        val providerTop: UnifiedTopItem? = if (isProviderV2 && cloud?.topResult != null) {
            val top = cloud.topResult
            when (top.kind) {
                "artist" -> {
                    val c = cloud.artists.firstOrNull { it.id == top.id }
                    val item = c?.let { artistsMap[artistKey(it.name)] }
                        ?: rankedArtists.firstOrNull { it is UnifiedArtistItem.Cloud && it.artist.id == top.id }
                    item?.let { UnifiedTopItem.ArtistTop(it) }
                }
                "album" -> {
                    val c = cloud.albums.firstOrNull { it.resolvedId == top.id }
                    val item = c?.let { albumsMap[albumKey(it.title, it.artistName)] }
                        ?: rankedAlbums.firstOrNull { it is UnifiedAlbumItem.Cloud && it.album.resolvedId == top.id }
                    item?.let { UnifiedTopItem.AlbumTop(it) }
                }
                "track" -> {
                    val c = cloud.tracks.firstOrNull { it.resolvedId == top.id }
                    val item = c?.let { tracksMap[trackKey(it.title, it.artists.firstOrNull().orEmpty())] }
                        ?: rankedTracks.firstOrNull { it is UnifiedTrackItem.Cloud && it.track.resolvedId == top.id }
                    item?.let { UnifiedTopItem.TrackTop(it) }
                }
                else -> null
            }
        } else {
            null
        }

        val topCandidates = mutableListOf<Triple<UnifiedTopItem, Double, Int>>()
        rankedTracks.firstOrNull()?.let { item ->
            topCandidates.add(
                Triple(UnifiedTopItem.TrackTop(item), item.score + if (item is UnifiedTrackItem.Local) 6.0 else 0.0, 4),
            )
        }
        rankedArtists.firstOrNull()?.let { item ->
            topCandidates.add(
                Triple(UnifiedTopItem.ArtistTop(item), item.score + if (item is UnifiedArtistItem.Local) 6.0 else 0.0, 3),
            )
        }
        rankedAlbums.firstOrNull()?.let { item ->
            topCandidates.add(
                Triple(UnifiedTopItem.AlbumTop(item), item.score + if (item is UnifiedAlbumItem.Local) 6.0 else 0.0, 2),
            )
        }
        local.playlists.firstOrNull()?.let { playlist ->
            topCandidates.add(
                Triple(
                    UnifiedTopItem.PlaylistTop(playlist),
                    scoreQuery(trimmed, playlist.name, playlist.description) + 4.0,
                    1,
                ),
            )
        }
        val topResult = providerTop ?: topCandidates
            .sortedWith(compareByDescending<Triple<UnifiedTopItem, Double, Int>> { it.second }.thenByDescending { it.third })
            .firstOrNull()?.first

        val missingArtists = missingCandidates
            .sortedWith(compareByDescending<Pair<Double, String>> { it.first }.thenBy { it.second.lowercase(Locale.ROOT) })
            .take(maxMissingArtists)
            .map { it.second }

        return MergedSearchResults(
            query = trimmed,
            topResult = topResult,
            tracks = rankedTracks,
            artists = rankedArtists,
            albums = rankedAlbums,
            playlists = local.playlists,
            missingArchiveArtists = missingArtists,
        )
    }
}
