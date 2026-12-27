package com.muify.app.provider

import com.muify.app.model.AlbumProfile
import com.muify.app.model.ArtistProfile
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.TrackEnrichment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.math.abs

/**
 * Deezer public API metadata + artwork provider (keyless). **Metadata and artwork URLs only**:
 * the `preview` field and any audio URL are never read, stored or fetched.
 *
 * Verified endpoints / fields (Dec 2026), base `https://api.deezer.com`:
 * - `/search/track?q=...&limit=8` → `data[].{id,title,duration(s),explicit_lyrics,isrc,artist.name,album.{id,title,cover_xl,cover_big,cover_medium}}`
 * - `/track/{id}` → `release_date`, `track_position`, `disk_number`, `isrc`, `album.{release_date,cover_xl}`
 * - `/search/album?q=...&limit=5` → `data[].{id,title,artist.name,cover_xl,nb_tracks,record_type}`
 * - `/album/{id}` → `title,artist.name,release_date,label,nb_tracks,record_type,genres.data[].name,tracks.data,cover_xl`
 * - `/search/artist?q=...&limit=5` → `data[].{id,name,picture_xl,nb_fan,nb_album,link}`
 *
 * Deezer signals failures as HTTP 200 `{ "error": { "type", "message", "code" } }`; [deezerJson]
 * treats any such payload as null. Requests are paced at >= 180 ms via [ProviderHttp].
 */
class DeezerMetadataProvider(
    client: OkHttpClient,
    io: CoroutineDispatcher = Dispatchers.IO,
) : MetadataProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.DEEZER_METADATA

    private val http = ProviderHttp(client, io, minIntervalMs = MIN_INTERVAL_MS)

    override suspend fun enrichTrack(query: TrackQuery): TrackEnrichment? = safeProviderCall {
        enrichTrackInternal(query)
    }

    override suspend fun enrichAlbum(query: AlbumQuery): AlbumProfile? = safeProviderCall {
        enrichAlbumInternal(query)
    }

    override suspend fun enrichArtist(query: ArtistQuery): ArtistProfile? = safeProviderCall {
        enrichArtistInternal(query)
    }

    override suspend fun searchCatalog(query: String, limit: Int): CatalogSearchResult = safeProviderCall {
        searchCatalogInternal(query, limit)
    } ?: CatalogSearchResult()

    override suspend fun fetchAlbumTracklist(album: CatalogAlbum): CatalogAlbum? = safeProviderCall {
        fetchAlbumTracklistInternal(album)
    }

    override suspend fun fetchArtistCatalog(artist: CatalogArtist): CatalogArtist? = safeProviderCall {
        fetchArtistCatalogInternal(artist)
    }

    override suspend fun healthCheck(): ProviderHealth {
        val started = System.nanoTime()
        return try {
            val root = deezerJson(dzUrl("search/artist", listOf("q" to "Kai Engel", "limit" to "1")))
            val latency = (System.nanoTime() - started) / 1_000_000L
            val first = root?.arr("data")?.objects().orEmpty().firstOrNull()
            if (first != null) {
                ProviderHealth(true, "Deezer responded for ${first.str("name") ?: "Kai Engel"}.", latency)
            } else {
                ProviderHealth(false, "Deezer search returned no artist (offline or rate-limited).", latency)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ProviderHealth(false, e.message ?: "Deezer health check failed.", (System.nanoTime() - started) / 1_000_000L)
        }
    }

    // --------------------------------------------------------------------------------------------
    // Track enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichTrackInternal(query: TrackQuery): TrackEnrichment? {
        val title = query.title.trim()
        if (title.isEmpty()) return null
        val artist = query.artists.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val term = listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" ")
        val search = deezerJson(dzUrl("search/track", listOf("q" to term, "limit" to "8"))) ?: return null
        val candidates = search.arr("data")?.objects().orEmpty().mapNotNull { parseDzTrack(it) }
        val cand = pickTrack(candidates, query)?.value ?: return null

        // The search hit lacks release date and track/disc positions; one cheap lookup fills them.
        val detail = deezerJson(dzUrl("track/${cand.id}"))
        val detailAlbum = detail?.obj("album")
        val effectiveTitle = detail?.str("title") ?: cand.title
        val effectiveArtist = detail?.obj("artist")?.str("name") ?: cand.artistName
        val durationSec = detail?.int("duration")?.takeIf { it > 0 } ?: cand.durationSec
        val durationMs = durationSec.takeIf { it > 0 }?.times(1000L)
        val isrc = (detail?.str("isrc") ?: cand.isrc)?.takeIf { it.isNotBlank() }
        val explicit = detail?.bool("explicit_lyrics") ?: cand.explicit
        val releaseDate = normalizeIsoDate(
            detail?.str("release_date") ?: detailAlbum?.str("release_date") ?: cand.releaseDate,
        )
        val trackNumber = detail?.int("track_position")?.takeIf { it > 0 }
        val discNumber = detail?.int("disk_number")?.takeIf { it > 0 }
        val albumTitle = (detailAlbum?.str("title") ?: cand.albumTitle)?.takeIf { it.isNotBlank() }
        val coverUrl = listOfNotNull(
            detailAlbum?.str("cover_xl"),
            detailAlbum?.str("cover_big"),
            cand.coverXl,
            cand.coverBig,
            cand.coverMedium,
        ).firstOrNull()

        val titleScore = maxOf(
            TextMatch.titleScore(query.title, cand.title),
            TextMatch.titleScore(query.title, effectiveTitle),
        )
        val artistScore = maxOf(
            TextMatch.artistScore(query.artists, listOfNotNull(cand.artistName)),
            TextMatch.artistScore(query.artists, listOfNotNull(effectiveArtist)),
        )
        val durationOk = TextMatch.durationWithin(query.durationMs, durationMs ?: 0L, TRACK_DURATION_TOLERANCE_MS)
        val clean = TextMatch.versionPenalty(
            listOf(effectiveTitle, albumTitle),
            "${query.title} ${query.albumTitle}".trim(),
        ) >= 0.999
        val strong = titleScore >= 0.95 && artistScore >= 0.85 && durationOk && clean

        return TrackEnrichment(
            trackId = query.trackId,
            albumTitle = albumTitle,
            durationMs = durationMs,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = parseYear(releaseDate),
            releaseDate = releaseDate,
            explicit = explicit,
            isrc = isrc,
            genres = emptyList(),
            coverUrl = coverUrl,
            sources = listOf("deezer"),
            confidence = if (strong) 0.8f else 0.65f,
        )
    }

    private fun pickTrack(candidates: List<DzTrack>, query: TrackQuery): DzPick<DzTrack>? {
        if (candidates.isEmpty()) return null
        val hasArtist = query.artists.any { it.isNotBlank() }
        val queryText = "${query.title} ${query.albumTitle}".trim()
        val scored = candidates.map { cand ->
            val titleScore = TextMatch.titleScore(query.title, cand.title)
            val artistScore = TextMatch.artistScore(query.artists, listOfNotNull(cand.artistName))
            val durationMs = cand.durationSec * 1000L
            val durationScore = TextMatch.durationScore(query.durationMs, durationMs, TRACK_DURATION_TOLERANCE_MS)
            val penalty = TextMatch.versionPenalty(listOf(cand.title, cand.albumTitle), queryText)
            val albumBonus = if (query.albumTitle.isNotBlank() &&
                TextMatch.titleScore(query.albumTitle, cand.albumTitle) >= 0.85
            ) {
                0.18
            } else {
                0.0
            }
            val total = (titleScore * 2.0 + artistScore * 1.0 + durationScore * 1.5 + albumBonus) * penalty
            val diff = if (query.durationMs > 0L && durationMs > 0L) abs(query.durationMs - durationMs) else Long.MAX_VALUE
            DzPick(cand, titleScore, artistScore, penalty >= 0.999, total, diff)
        }.sortedWith(
            compareByDescending<DzPick<DzTrack>> { it.total }.thenBy { it.durationDiff },
        )
        val top = scored.first()
        val ok = top.titleScore >= 0.6 && (!hasArtist || top.artistScore >= 0.55)
        return if (ok) top else null
    }

    // --------------------------------------------------------------------------------------------
    // Album enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichAlbumInternal(query: AlbumQuery): AlbumProfile? {
        val title = query.title.trim()
        if (title.isEmpty()) return null
        val artist = query.artistName.trim()
        val term = listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" ")
        val search = deezerJson(dzUrl("search/album", listOf("q" to term, "limit" to "5"))) ?: return null
        val candidates = search.arr("data")?.objects().orEmpty().mapNotNull { parseDzAlbum(it) }
        val cand = pickAlbum(candidates, query)?.value ?: return null

        // Fall back gracefully to the search hit if the album lookup fails.
        val detail = deezerJson(dzUrl("album/${cand.id}"))
        val finalTitle = detail?.str("title") ?: cand.title
        val artistName = detail?.obj("artist")?.str("name") ?: cand.artistName
        val releaseDate = normalizeIsoDate(detail?.str("release_date"))
        val genres = dedupeNames(
            detail?.obj("genres")?.objects("data").orEmpty().mapNotNull { it.str("name") },
            MAX_GENRES,
        )
        val label = detail?.str("label")
        val coverUrl = listOfNotNull(
            detail?.str("cover_xl"),
            detail?.str("cover_big"),
            cand.coverXl,
            cand.coverBig,
            cand.coverMedium,
        ).firstOrNull()
        val trackCount = detail?.int("nb_tracks")?.takeIf { it > 0 }
            ?: detail?.obj("tracks")?.arr("data")?.size?.takeIf { it > 0 }
            ?: cand.nbTracks?.takeIf { it > 0 }
        val recordType = detail?.str("record_type") ?: cand.recordType
        val link = detail?.str("link") ?: cand.link ?: "https://www.deezer.com/album/${cand.id}"

        return AlbumProfile(
            albumId = query.albumId,
            title = finalTitle,
            artistName = artistName,
            albumType = mapRecordType(recordType),
            releaseDate = releaseDate,
            year = parseYear(releaseDate),
            genres = genres,
            label = label,
            coverUrl = coverUrl,
            trackCount = trackCount,
            externalIds = mapOf("deezer" to cand.id.toString()),
            sourceUrls = mapOf("deezer" to link),
            sources = listOf("deezer"),
            confidence = 0.8f,
        )
    }

    private fun pickAlbum(candidates: List<DzAlbum>, query: AlbumQuery): DzPick<DzAlbum>? {
        if (candidates.isEmpty()) return null
        val hasArtist = query.artistName.isNotBlank()
        val queryText = "${query.title} ${query.artistName}".trim()
        val scored = candidates.map { cand ->
            val titleScore = TextMatch.titleScore(query.title, cand.title)
            val artistScore = TextMatch.artistScore(listOf(query.artistName), listOfNotNull(cand.artistName))
            val penalty = TextMatch.versionPenalty(listOf(cand.title, cand.recordType), queryText)
            val countBonus = if (query.trackCount != null && query.trackCount > 0 && cand.nbTracks == query.trackCount) 0.08 else 0.0
            val total = (titleScore * 2.0 + artistScore + countBonus) * penalty
            DzPick(cand, titleScore, artistScore, penalty >= 0.999, total, Long.MAX_VALUE)
        }.sortedByDescending { it.total }
        val top = scored.first()
        val ok = top.titleScore >= 0.6 && (!hasArtist || top.artistScore >= 0.55)
        return if (ok) top else null
    }

    private fun mapRecordType(raw: String?): String? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "album" -> "Album"
        "ep" -> "EP"
        "single" -> "Single"
        "compile", "compilation" -> "Compilation"
        else -> null
    }

    // --------------------------------------------------------------------------------------------
    // Artist enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichArtistInternal(query: ArtistQuery): ArtistProfile? {
        val name = query.name.trim()
        if (name.isEmpty()) return null
        val search = deezerJson(dzUrl("search/artist", listOf("q" to name, "limit" to "5"))) ?: return null
        val candidates = search.arr("data")?.objects().orEmpty().mapNotNull { parseDzArtist(it) }
        val exact = candidates.filter { TextMatch.sameName(it.name, name) }
        val chosen = exact.firstOrNull { it.name.trim().equals(name, ignoreCase = true) } ?: exact.firstOrNull() ?: return null
        val discography = deezerJson(dzUrl("artist/${chosen.id}/albums", listOf("limit" to "100")))
            ?.arr("data")?.objects().orEmpty()
            .mapNotNull { obj ->
                val id = obj.long("id") ?: return@mapNotNull null
                val title = obj.str("title") ?: return@mapNotNull null
                val releaseDate = normalizeIsoDate(obj.str("release_date"))
                DiscographyRelease(
                    title = title,
                    mbid = null,
                    year = parseYear(releaseDate),
                    releaseDate = releaseDate,
                    albumType = mapRecordType(obj.str("record_type")) ?: "Other",
                    coverUrl = obj.str("cover_xl") ?: obj.str("cover_big") ?: obj.str("cover_medium"),
                    trackCount = obj.int("nb_tracks")?.takeIf { it > 0 },
                    albumId = null,
                )
            }
            .distinctBy { "${it.title.lowercase(Locale.ROOT)}|${it.albumType.lowercase(Locale.ROOT)}" }
            .take(100)
        return ArtistProfile(
            artistId = query.artistId,
            name = chosen.name,
            imageUrl = chosen.pictureXl ?: chosen.pictureBig,
            fanCount = chosen.fanCount,
            discography = discography,
            sourceUrls = mapOf("deezer" to (chosen.link ?: "https://www.deezer.com/artist/${chosen.id}")),
            sources = listOf("deezer"),
            confidence = 0.8f,
        )
    }

    // --------------------------------------------------------------------------------------------
    // Catalog search + complete album tracklists
    // --------------------------------------------------------------------------------------------

    private suspend fun searchCatalogInternal(query: String, limit: Int): CatalogSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return CatalogSearchResult()
        val n = limit.coerceIn(1, 20).toString()
        val albums = deezerJson(dzUrl("search/album", listOf("q" to q, "limit" to n)))
            ?.arr("data")?.objects().orEmpty()
            .mapNotNull { parseDzAlbum(it) }
            .map { it.toCatalogAlbum() }
        val artists = deezerJson(dzUrl("search/artist", listOf("q" to q, "limit" to n)))
            ?.arr("data")?.objects().orEmpty()
            .mapNotNull { parseDzArtist(it) }
            .map { it.toCatalogArtist() }
        val tracks = deezerJson(dzUrl("search/track", listOf("q" to q, "limit" to n)))
            ?.arr("data")?.objects().orEmpty()
            .mapNotNull { parseDzTrack(it) }
            .map { it.toCatalogHit() }
        return CatalogSearchResult(tracks = tracks, albums = albums, artists = artists)
    }

    private suspend fun fetchAlbumTracklistInternal(album: CatalogAlbum): CatalogAlbum? {
        val title = album.title.trim()
        if (title.isEmpty()) return null
        var dzId = album.providerItemId?.toLongOrNull() ?: album.externalIds["deezer"]?.toLongOrNull()
        if (dzId == null) {
            val artist = album.artistName.trim()
            val term = listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" ")
            val search = deezerJson(dzUrl("search/album", listOf("q" to term, "limit" to "5"))) ?: return null
            val candidates = search.arr("data")?.objects().orEmpty().mapNotNull { parseDzAlbum(it) }
            val picked = pickAlbum(
                candidates,
                AlbumQuery(albumId = "", title = title, artistName = artist, year = album.year, trackCount = album.trackCount),
            )?.value ?: return null
            dzId = picked.id
        }
        val detail = deezerJson(dzUrl("album/$dzId"))
        val trackObjects = ArrayList<JsonObject>()
        val seenIds = HashSet<Long>()
        fun addTracks(objects: List<JsonObject>) {
            for (obj in objects) {
                val id = obj.long("id")
                if (id != null && !seenIds.add(id)) continue
                trackObjects += obj
            }
        }
        addTracks(detail?.obj("tracks")?.arr("data")?.objects().orEmpty())
        val total = detail?.int("nb_tracks") ?: detail?.obj("tracks")?.int("total") ?: trackObjects.size
        if (trackObjects.size < total) {
            var index = 0
            val pageSize = 100
            while (trackObjects.size < total && index < 500) {
                val page = deezerJson(
                    dzUrl("album/$dzId/tracks", listOf("limit" to pageSize.toString(), "index" to index.toString())),
                ) ?: break
                val data = page.arr("data")?.objects().orEmpty()
                if (data.isEmpty()) break
                addTracks(data)
                index += data.size
                if (data.size < pageSize) break
            }
        }
        val tracks = trackObjects.mapIndexedNotNull { index, obj ->
            val parsed = parseDzTrack(obj) ?: return@mapIndexedNotNull null
            CatalogTrack(
                title = parsed.title,
                artists = listOfNotNull(parsed.artistName?.takeIf { it.isNotBlank() }),
                durationMs = parsed.durationSec.takeIf { it > 0 }?.times(1000L) ?: 0L,
                trackNumber = obj.int("track_position")?.takeIf { it > 0 } ?: (index + 1),
                discNumber = obj.int("disk_number")?.takeIf { it > 0 } ?: 1,
                explicit = parsed.explicit ?: false,
                isrc = parsed.isrc?.takeIf { it.isNotBlank() },
                providerId = parsed.id.toString(),
            )
        }
        val finalTitle = detail?.str("title") ?: album.title
        val artistName = detail?.obj("artist")?.str("name") ?: album.artistName
        val releaseDate = normalizeIsoDate(detail?.str("release_date"))
        val genres = dedupeNames(
            detail?.obj("genres")?.objects("data").orEmpty().mapNotNull { it.str("name") },
            MAX_GENRES,
        )
        val coverUrl = listOfNotNull(
            detail?.str("cover_xl"),
            detail?.str("cover_big"),
            album.coverUrl,
        ).firstOrNull()
        val recordType = detail?.str("record_type") ?: album.albumType
        val link = detail?.str("link") ?: "https://www.deezer.com/album/$dzId"
        val count = maxOf(tracks.size, detail?.int("nb_tracks") ?: 0).takeIf { it > 0 }
        return CatalogAlbum(
            providerId = descriptor.id,
            providerItemId = dzId.toString(),
            title = finalTitle,
            artistName = artistName.orEmpty(),
            year = parseYear(releaseDate) ?: album.year,
            releaseDate = releaseDate,
            albumType = mapRecordType(recordType) ?: album.albumType,
            coverUrl = coverUrl,
            trackCount = count,
            label = detail?.str("label"),
            genres = genres,
            mbid = album.mbid,
            sourceUrl = link,
            externalIds = mapOf("deezer" to dzId.toString()),
            tracks = tracks,
            sources = listOf("deezer"),
        )
    }

    private suspend fun fetchArtistCatalogInternal(artist: CatalogArtist): CatalogArtist? {
        val name = artist.name.trim()
        if (name.isEmpty()) return null
        val dzId = artist.providerItemId?.toLongOrNull()
        if (dzId != null) {
            val detail = deezerJson(dzUrl("artist/$dzId"))
            if (detail != null) {
                return CatalogArtist(
                    providerId = descriptor.id,
                    providerItemId = dzId.toString(),
                    name = detail.str("name") ?: name,
                    imageUrl = detail.str("picture_xl") ?: detail.str("picture_big") ?: artist.imageUrl,
                    sourceUrl = detail.str("link") ?: "https://www.deezer.com/artist/$dzId",
                )
            }
        }
        val search = deezerJson(dzUrl("search/artist", listOf("q" to name, "limit" to "5"))) ?: return null
        val candidates = search.arr("data")?.objects().orEmpty().mapNotNull { parseDzArtist(it) }
        val chosen = candidates.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
            ?: candidates.firstOrNull { TextMatch.sameName(it.name, name) }
            ?: return null
        return CatalogArtist(
            providerId = descriptor.id,
            providerItemId = chosen.id.toString(),
            name = chosen.name,
            imageUrl = chosen.pictureXl ?: chosen.pictureBig,
            sourceUrl = chosen.link ?: "https://www.deezer.com/artist/${chosen.id}",
        )
    }

    private fun DzAlbum.toCatalogAlbum(): CatalogAlbum = CatalogAlbum(
        providerId = descriptor.id,
        providerItemId = id.toString(),
        title = title,
        artistName = artistName.orEmpty(),
        albumType = mapRecordType(recordType),
        coverUrl = coverXl ?: coverBig ?: coverMedium,
        trackCount = nbTracks,
        sourceUrl = link ?: "https://www.deezer.com/album/$id",
        externalIds = mapOf("deezer" to id.toString()),
        sources = listOf("deezer"),
    )

    private fun DzArtist.toCatalogArtist(): CatalogArtist = CatalogArtist(
        providerId = descriptor.id,
        providerItemId = id.toString(),
        name = name,
        imageUrl = pictureXl ?: pictureBig,
        sourceUrl = link ?: "https://www.deezer.com/artist/$id",
    )

    private fun DzTrack.toCatalogHit(): CatalogTrackHit = CatalogTrackHit(
        providerId = descriptor.id,
        track = CatalogTrack(
            title = title,
            artists = listOfNotNull(artistName?.takeIf { it.isNotBlank() }),
            durationMs = durationSec.takeIf { it > 0 }?.times(1000L) ?: 0L,
            explicit = explicit ?: false,
            isrc = isrc?.takeIf { it.isNotBlank() },
            providerId = id.toString(),
        ),
        albumTitle = albumTitle.orEmpty(),
        albumArtist = artistName.orEmpty(),
        albumProviderId = albumId?.toString(),
        albumCoverUrl = coverXl ?: coverBig ?: coverMedium,
        year = parseYear(releaseDate),
        releaseDate = releaseDate,
    )

    // --------------------------------------------------------------------------------------------
    // URL building + parsing
    // --------------------------------------------------------------------------------------------

    private fun dzUrl(path: String, params: List<Pair<String, String>> = emptyList()): String {
        val builder = API_BASE.toHttpUrl().newBuilder()
        for (segment in path.split('/')) {
            if (segment.isNotEmpty()) builder.addPathSegment(segment)
        }
        for ((key, value) in params) builder.addQueryParameter(key, value)
        return builder.build().toString()
    }

    /** GETs JSON and treats Deezer's HTTP-200 error envelopes as failures. */
    private suspend fun deezerJson(url: String): JsonObject? {
        val root = http.getJson(url)?.asObj() ?: return null
        if (root.obj("error") != null || root.str("error") != null) return null
        return root
    }

    private fun parseDzTrack(obj: JsonObject): DzTrack? {
        val id = obj.long("id")?.takeIf { it > 0 } ?: return null
        val title = obj.str("title") ?: return null
        val album = obj.obj("album")
        return DzTrack(
            id = id,
            title = title,
            durationSec = obj.int("duration") ?: 0,
            explicit = obj.bool("explicit_lyrics"),
            isrc = obj.str("isrc"),
            artistName = obj.obj("artist")?.str("name"),
            albumId = album?.long("id"),
            albumTitle = album?.str("title"),
            releaseDate = obj.str("release_date") ?: album?.str("release_date"),
            coverXl = album?.str("cover_xl"),
            coverBig = album?.str("cover_big"),
            coverMedium = album?.str("cover_medium"),
        )
    }

    private fun parseDzAlbum(obj: JsonObject): DzAlbum? {
        val id = obj.long("id")?.takeIf { it > 0 } ?: return null
        val title = obj.str("title") ?: return null
        return DzAlbum(
            id = id,
            title = title,
            artistName = obj.obj("artist")?.str("name"),
            coverXl = obj.str("cover_xl"),
            coverBig = obj.str("cover_big"),
            coverMedium = obj.str("cover_medium"),
            nbTracks = obj.int("nb_tracks")?.takeIf { it > 0 },
            recordType = obj.str("record_type"),
            link = obj.str("link"),
        )
    }

    private fun parseDzArtist(obj: JsonObject): DzArtist? {
        val id = obj.long("id")?.takeIf { it > 0 } ?: return null
        val name = obj.str("name") ?: return null
        return DzArtist(
            id = id,
            name = name,
            pictureXl = obj.str("picture_xl"),
            pictureBig = obj.str("picture_big"),
            fanCount = obj.long("nb_fan")?.takeIf { it >= 0 },
            albumCount = obj.int("nb_album"),
            link = obj.str("link"),
        )
    }

    // --------------------------------------------------------------------------------------------
    // Internal models
    // --------------------------------------------------------------------------------------------

    private data class DzPick<T>(
        val value: T,
        val titleScore: Double,
        val artistScore: Double,
        val cleanVersion: Boolean,
        val total: Double,
        val durationDiff: Long,
    )

    private data class DzTrack(
        val id: Long,
        val title: String,
        val durationSec: Int,
        val explicit: Boolean?,
        val isrc: String?,
        val artistName: String?,
        val albumId: Long?,
        val albumTitle: String?,
        val releaseDate: String?,
        val coverXl: String?,
        val coverBig: String?,
        val coverMedium: String?,
    )

    private data class DzAlbum(
        val id: Long,
        val title: String,
        val artistName: String?,
        val coverXl: String?,
        val coverBig: String?,
        val coverMedium: String?,
        val nbTracks: Int?,
        val recordType: String?,
        val link: String?,
    )

    private data class DzArtist(
        val id: Long,
        val name: String,
        val pictureXl: String?,
        val pictureBig: String?,
        val fanCount: Long?,
        val albumCount: Int?,
        val link: String?,
    )

    private companion object {
        const val API_BASE = "https://api.deezer.com"
        const val MIN_INTERVAL_MS = 180L
        const val TRACK_DURATION_TOLERANCE_MS = 8_000L
        const val MAX_GENRES = 12
    }
}
