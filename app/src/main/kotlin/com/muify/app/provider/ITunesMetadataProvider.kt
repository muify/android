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
 * iTunes Search API metadata + artwork fallback provider (keyless). **Metadata and artwork URLs
 * only**: `previewUrl` is never read, stored or fetched. Responses are gzip-encoded
 * `text/javascript`; OkHttp decompresses transparently.
 *
 * Verified endpoints / fields (Dec 2026), base `https://itunes.apple.com/search` (always `country=US`):
 * - `entity=song&media=music` → `results[]` with `kind=="song"`, `trackName`, `artistName`,
 *   `collectionName`, `trackTimeMillis`, `trackNumber`, `discNumber`, `trackExplicitness`,
 *   `releaseDate`, `primaryGenreName`, `artworkUrl100` (`.../100x100bb.jpg`).
 * - `entity=album&media=music` → `results[]` `wrapperType=="collection"`, `collectionName`,
 *   `artistName`, `collectionType`, `releaseDate`, `trackCount`, `primaryGenreName`, `artworkUrl100`.
 * - `entity=musicArtist&media=music` → `results[]` `artistName`, `primaryGenreName`, `artistLinkUrl`.
 *   (`entity=artist` is rejected by Apple with HTTP 400; `musicArtist` is required.)
 *
 * Artwork URLs rewrite the `100x100bb` token to `600x600bb`. Requests are paced at >= 1.1 s
 * (Apple guidance is ~20 calls/min) via [ProviderHttp].
 */
class ITunesMetadataProvider(
    client: OkHttpClient,
    io: CoroutineDispatcher = Dispatchers.IO,
) : MetadataProvider {
    override val descriptor: ProviderDescriptor = ProviderCatalog.ITUNES_METADATA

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
            val url = itunesUrl(
                listOf(
                    "term" to "Kai Engel",
                    "media" to "music",
                    "entity" to "musicArtist",
                    "limit" to "1",
                    "country" to "US",
                ),
            )
            val results = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
            val latency = (System.nanoTime() - started) / 1_000_000L
            if (results.isNotEmpty()) {
                ProviderHealth(true, "iTunes Search responded for ${results.first().str("artistName") ?: "Kai Engel"}.", latency)
            } else {
                ProviderHealth(false, "iTunes Search returned no results (offline or rate-limited).", latency)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ProviderHealth(false, e.message ?: "iTunes health check failed.", (System.nanoTime() - started) / 1_000_000L)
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
        val url = itunesUrl(
            listOf(
                "term" to term,
                "media" to "music",
                "entity" to "song",
                "limit" to "8",
                "country" to "US",
            ),
        )
        val results = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
        val candidates = results.mapNotNull { parseSong(it) }
        val pick = pickSong(candidates, query) ?: return null
        val cand = pick.value
        val strong = pick.titleScore >= 0.95 && pick.artistScore >= 0.85 &&
            TextMatch.durationWithin(query.durationMs, cand.durationMs, TRACK_DURATION_TOLERANCE_MS) &&
            pick.cleanVersion
        return TrackEnrichment(
            trackId = query.trackId,
            albumTitle = cand.collectionName,
            durationMs = cand.durationMs.takeIf { it > 0L },
            trackNumber = cand.trackNumber,
            discNumber = cand.discNumber,
            year = parseYear(cand.releaseDate),
            releaseDate = cand.releaseDate,
            explicit = cand.explicit,
            genres = listOfNotNull(cand.genre?.takeIf { it.isNotBlank() }),
            coverUrl = cand.artworkUrl,
            sources = listOf("itunes"),
            confidence = if (strong) 0.8f else 0.65f,
        )
    }

    private fun pickSong(candidates: List<ItunesSong>, query: TrackQuery): ItunesPick<ItunesSong>? {
        if (candidates.isEmpty()) return null
        val hasArtist = query.artists.any { it.isNotBlank() }
        val queryText = "${query.title} ${query.albumTitle}".trim()
        val scored = candidates.map { cand ->
            val titleScore = TextMatch.titleScore(query.title, cand.title)
            val artistScore = TextMatch.artistScore(query.artists, listOfNotNull(cand.artistName))
            val durationScore = TextMatch.durationScore(query.durationMs, cand.durationMs, TRACK_DURATION_TOLERANCE_MS)
            val penalty = TextMatch.versionPenalty(listOf(cand.title, cand.collectionName), queryText)
            val albumBonus = if (query.albumTitle.isNotBlank() &&
                TextMatch.titleScore(query.albumTitle, cand.collectionName) >= 0.85
            ) {
                0.18
            } else {
                0.0
            }
            val total = (titleScore * 2.0 + artistScore * 1.0 + durationScore * 1.25 + albumBonus) * penalty
            val diff = if (query.durationMs > 0L && cand.durationMs > 0L) abs(query.durationMs - cand.durationMs) else Long.MAX_VALUE
            ItunesPick(cand, titleScore, artistScore, penalty >= 0.999, total, diff)
        }.sortedWith(
            compareByDescending<ItunesPick<ItunesSong>> { it.total }.thenBy { it.durationDiff },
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
        val url = itunesUrl(
            listOf(
                "term" to term,
                "media" to "music",
                "entity" to "album",
                "limit" to "5",
                "country" to "US",
            ),
        )
        val results = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
        val candidates = results.mapNotNull { parseAlbum(it) }
        val cand = pickAlbum(candidates, query)?.value ?: return null
        return AlbumProfile(
            albumId = query.albumId,
            title = cand.title,
            artistName = cand.artistName,
            albumType = mapCollectionType(cand.collectionType),
            releaseDate = cand.releaseDate,
            year = parseYear(cand.releaseDate),
            genres = listOfNotNull(cand.genre?.takeIf { it.isNotBlank() }),
            coverUrl = cand.artworkUrl,
            trackCount = cand.trackCount,
            externalIds = cand.collectionId?.let { mapOf("itunes" to it.toString()) } ?: emptyMap(),
            sourceUrls = cand.viewUrl?.let { mapOf("itunes" to it) } ?: emptyMap(),
            sources = listOf("itunes"),
            confidence = 0.75f,
        )
    }

    private fun pickAlbum(candidates: List<ItunesAlbum>, query: AlbumQuery): ItunesPick<ItunesAlbum>? {
        if (candidates.isEmpty()) return null
        val hasArtist = query.artistName.isNotBlank()
        val queryText = "${query.title} ${query.artistName}".trim()
        val scored = candidates.map { cand ->
            val titleScore = TextMatch.titleScore(query.title, cand.title)
            val artistScore = TextMatch.artistScore(listOf(query.artistName), listOfNotNull(cand.artistName))
            val penalty = TextMatch.versionPenalty(listOf(cand.title, cand.collectionType), queryText)
            val yearBonus = if (query.year != null && parseYear(cand.releaseDate) == query.year) 0.1 else 0.0
            val total = (titleScore * 2.0 + artistScore + yearBonus) * penalty
            ItunesPick(cand, titleScore, artistScore, penalty >= 0.999, total, Long.MAX_VALUE)
        }.sortedByDescending { it.total }
        val top = scored.first()
        val ok = top.titleScore >= 0.6 && (!hasArtist || top.artistScore >= 0.55)
        return if (ok) top else null
    }

    private fun mapCollectionType(raw: String?): String? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "album" -> "Album"
        "ep" -> "EP"
        "single" -> "Single"
        "compilation" -> "Compilation"
        "live" -> "Live"
        else -> null
    }

    // --------------------------------------------------------------------------------------------
    // Artist enrichment
    // --------------------------------------------------------------------------------------------

    private suspend fun enrichArtistInternal(query: ArtistQuery): ArtistProfile? {
        val name = query.name.trim()
        if (name.isEmpty()) return null
        val url = itunesUrl(
            listOf(
                "term" to name,
                "media" to "music",
                "entity" to "musicArtist",
                "limit" to "5",
                "country" to "US",
            ),
        )
        val results = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
        val candidates = results.mapNotNull { parseArtist(it) }
        val chosen = candidates.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
            ?: candidates.firstOrNull { TextMatch.sameName(it.name, name) }
            ?: return null
        val discography = chosen.artistId?.let { artistId ->
            val url = lookupUrl(
                listOf(
                    "id" to artistId.toString(),
                    "entity" to "album",
                    "limit" to "200",
                    "country" to "US",
                ),
            )
            http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
                .mapNotNull { parseAlbum(it) }
                .map { album ->
                    DiscographyRelease(
                        title = album.title,
                        mbid = null,
                        year = parseYear(album.releaseDate),
                        releaseDate = album.releaseDate,
                        albumType = mapCollectionType(album.collectionType) ?: "Other",
                        coverUrl = album.artworkUrl,
                        trackCount = album.trackCount,
                        albumId = null,
                    )
                }
                .distinctBy { "${it.title.lowercase(Locale.ROOT)}|${it.albumType.lowercase(Locale.ROOT)}" }
                .take(100)
        }.orEmpty()
        return ArtistProfile(
            artistId = query.artistId,
            name = chosen.name,
            genres = listOfNotNull(chosen.genre?.takeIf { it.isNotBlank() }),
            discography = discography,
            sourceUrls = chosen.linkUrl?.let { mapOf("itunes" to it) } ?: emptyMap(),
            sources = listOf("itunes"),
            confidence = 0.7f,
        )
    }

    // --------------------------------------------------------------------------------------------
    // Catalog search + complete album tracklists
    // --------------------------------------------------------------------------------------------

    private suspend fun searchCatalogInternal(query: String, limit: Int): CatalogSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return CatalogSearchResult()
        val n = limit.coerceIn(1, 20).toString()
        suspend fun search(entity: String): List<JsonObject> {
            val url = itunesUrl(
                listOf(
                    "term" to q,
                    "media" to "music",
                    "entity" to entity,
                    "limit" to n,
                    "country" to "US",
                ),
            )
            return http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
        }
        val albums = search("album").mapNotNull { parseAlbum(it) }.map { it.toCatalogAlbum() }
        val artists = search("musicArtist").mapNotNull { parseArtist(it) }.map { it.toCatalogArtist() }
        val tracks = search("song").mapNotNull { parseSong(it) }.map { it.toCatalogHit() }
        return CatalogSearchResult(tracks = tracks, albums = albums, artists = artists)
    }

    private suspend fun fetchAlbumTracklistInternal(album: CatalogAlbum): CatalogAlbum? {
        val title = album.title.trim()
        if (title.isEmpty()) return null
        var collectionId = album.providerItemId?.toLongOrNull() ?: album.externalIds["itunes"]?.toLongOrNull()
        if (collectionId == null) {
            val artist = album.artistName.trim()
            val term = listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" ")
            val url = itunesUrl(
                listOf(
                    "term" to term,
                    "media" to "music",
                    "entity" to "album",
                    "limit" to "5",
                    "country" to "US",
                ),
            )
            val candidates = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
                .mapNotNull { parseAlbum(it) }
            val picked = pickAlbum(
                candidates,
                AlbumQuery(albumId = "", title = title, artistName = artist, year = album.year, trackCount = album.trackCount),
            )?.value ?: return null
            collectionId = picked.collectionId ?: return null
        }
        val lookup = lookupUrl(
            listOf(
                "id" to collectionId.toString(),
                "entity" to "song",
                "limit" to "200",
                "country" to "US",
            ),
        )
        val results = http.getJson(lookup)?.asObj()?.arr("results")?.objects().orEmpty()
        val collection = results.mapNotNull { parseAlbum(it) }.firstOrNull()
        val songs = results.mapNotNull { parseSong(it) }
            .sortedWith(compareBy<ItunesSong> { it.discNumber ?: 1 }.thenBy { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title.lowercase(Locale.ROOT) })
        if (songs.isEmpty()) return null
        val tracks = songs.mapIndexed { index, song ->
            CatalogTrack(
                title = song.title,
                artists = listOfNotNull(song.artistName?.takeIf { it.isNotBlank() }),
                durationMs = song.durationMs.takeIf { it > 0 } ?: 0L,
                trackNumber = song.trackNumber?.takeIf { it > 0 } ?: (index + 1),
                discNumber = song.discNumber?.takeIf { it > 0 } ?: 1,
                explicit = song.explicit ?: false,
                providerId = song.trackId?.toString(),
            )
        }
        val finalTitle = collection?.title ?: album.title
        val artistName = collection?.artistName ?: album.artistName
        val releaseDate = collection?.releaseDate ?: album.releaseDate
        val coverUrl = collection?.artworkUrl ?: album.coverUrl
        return CatalogAlbum(
            providerId = descriptor.id,
            providerItemId = collectionId.toString(),
            title = finalTitle,
            artistName = artistName.orEmpty(),
            year = parseYear(releaseDate) ?: album.year,
            releaseDate = releaseDate,
            albumType = mapCollectionType(collection?.collectionType) ?: album.albumType,
            coverUrl = coverUrl,
            trackCount = maxOf(tracks.size, collection?.trackCount ?: 0).takeIf { it > 0 },
            genres = listOfNotNull(collection?.genre?.takeIf { it.isNotBlank() }),
            mbid = album.mbid,
            sourceUrl = collection?.viewUrl ?: album.sourceUrl,
            externalIds = mapOf("itunes" to collectionId.toString()),
            tracks = tracks,
            sources = listOf("itunes"),
        )
    }

    private suspend fun fetchArtistCatalogInternal(artist: CatalogArtist): CatalogArtist? {
        val name = artist.name.trim()
        if (name.isEmpty()) return null
        val url = itunesUrl(
            listOf(
                "term" to name,
                "media" to "music",
                "entity" to "musicArtist",
                "limit" to "5",
                "country" to "US",
            ),
        )
        val candidates = http.getJson(url)?.asObj()?.arr("results")?.objects().orEmpty()
            .mapNotNull { parseArtist(it) }
        val chosen = candidates.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }
            ?: candidates.firstOrNull { TextMatch.sameName(it.name, name) }
            ?: return null
        return CatalogArtist(
            providerId = descriptor.id,
            providerItemId = (artist.providerItemId?.toLongOrNull() ?: chosen.artistId)?.toString(),
            name = chosen.name,
            genres = listOfNotNull(chosen.genre?.takeIf { it.isNotBlank() }),
            sourceUrl = chosen.linkUrl,
        )
    }

    private fun ItunesAlbum.toCatalogAlbum(): CatalogAlbum = CatalogAlbum(
        providerId = descriptor.id,
        providerItemId = collectionId?.toString(),
        title = title,
        artistName = artistName.orEmpty(),
        year = parseYear(releaseDate),
        releaseDate = releaseDate,
        albumType = mapCollectionType(collectionType),
        coverUrl = artworkUrl,
        trackCount = trackCount,
        genres = listOfNotNull(genre?.takeIf { it.isNotBlank() }),
        sourceUrl = viewUrl,
        externalIds = collectionId?.let { mapOf("itunes" to it.toString()) } ?: emptyMap(),
        sources = listOf("itunes"),
    )

    private fun ItunesArtist.toCatalogArtist(): CatalogArtist = CatalogArtist(
        providerId = descriptor.id,
        providerItemId = artistId?.toString(),
        name = name,
        genres = listOfNotNull(genre?.takeIf { it.isNotBlank() }),
        sourceUrl = linkUrl,
    )

    private fun ItunesSong.toCatalogHit(): CatalogTrackHit = CatalogTrackHit(
        providerId = descriptor.id,
        track = CatalogTrack(
            title = title,
            artists = listOfNotNull(artistName?.takeIf { it.isNotBlank() }),
            durationMs = durationMs.takeIf { it > 0 } ?: 0L,
            trackNumber = trackNumber ?: 0,
            discNumber = discNumber ?: 1,
            explicit = explicit ?: false,
            providerId = trackId?.toString(),
        ),
        albumTitle = collectionName.orEmpty(),
        albumArtist = artistName.orEmpty(),
        albumProviderId = collectionId?.toString(),
        albumCoverUrl = artworkUrl,
        year = parseYear(releaseDate),
        releaseDate = releaseDate,
    )

    // --------------------------------------------------------------------------------------------
    // URL building + parsing
    // --------------------------------------------------------------------------------------------

    private fun itunesUrl(params: List<Pair<String, String>>): String {
        val builder = SEARCH_ENDPOINT.toHttpUrl().newBuilder()
        for ((key, value) in params) builder.addQueryParameter(key, value)
        return builder.build().toString()
    }

    private fun lookupUrl(params: List<Pair<String, String>>): String {
        val builder = LOOKUP_ENDPOINT.toHttpUrl().newBuilder()
        for ((key, value) in params) builder.addQueryParameter(key, value)
        return builder.build().toString()
    }

    private fun parseSong(obj: JsonObject): ItunesSong? {
        if (obj.str("kind")?.equals("song", ignoreCase = true) != true) return null
        val title = obj.str("trackName") ?: return null
        return ItunesSong(
            trackId = obj.long("trackId"),
            title = title,
            artistName = obj.str("artistName"),
            collectionId = obj.long("collectionId"),
            collectionName = obj.str("collectionName"),
            durationMs = obj.long("trackTimeMillis") ?: 0L,
            trackNumber = obj.int("trackNumber")?.takeIf { it > 0 },
            discNumber = obj.int("discNumber")?.takeIf { it > 0 },
            explicit = obj.str("trackExplicitness")?.let { it.equals("explicit", ignoreCase = true) },
            releaseDate = normalizeIsoDate(obj.str("releaseDate")),
            genre = obj.str("primaryGenreName"),
            artworkUrl = artwork600(obj),
        )
    }

    private fun parseAlbum(obj: JsonObject): ItunesAlbum? {
        val wrapper = obj.str("wrapperType")
        if (wrapper != null && !wrapper.equals("collection", ignoreCase = true)) return null
        val title = obj.str("collectionName") ?: return null
        return ItunesAlbum(
            collectionId = obj.long("collectionId"),
            title = title,
            artistName = obj.str("artistName"),
            collectionType = obj.str("collectionType"),
            releaseDate = normalizeIsoDate(obj.str("releaseDate")),
            genre = obj.str("primaryGenreName"),
            artworkUrl = artwork600(obj),
            trackCount = obj.int("trackCount")?.takeIf { it > 0 },
            viewUrl = obj.str("collectionViewUrl"),
        )
    }

    private fun parseArtist(obj: JsonObject): ItunesArtist? {
        val wrapper = obj.str("wrapperType")
        if (wrapper != null && !wrapper.equals("artist", ignoreCase = true)) return null
        val name = obj.str("artistName") ?: return null
        return ItunesArtist(
            artistId = obj.long("artistId"),
            name = name,
            genre = obj.str("primaryGenreName"),
            linkUrl = obj.str("artistLinkUrl"),
        )
    }

    /** Rewrites the iTunes `100x100bb` artwork token to the 600px grid artwork. */
    private fun artwork600(obj: JsonObject): String? {
        obj.str("artworkUrl100")?.let { return it.replace("100x100bb", "600x600bb") }
        return obj.str("artworkUrl60")?.replace("60x60bb", "600x600bb")
    }

    // --------------------------------------------------------------------------------------------
    // Internal models
    // --------------------------------------------------------------------------------------------

    private data class ItunesPick<T>(
        val value: T,
        val titleScore: Double,
        val artistScore: Double,
        val cleanVersion: Boolean,
        val total: Double,
        val durationDiff: Long,
    )

    private data class ItunesSong(
        val trackId: Long?,
        val title: String,
        val artistName: String?,
        val collectionId: Long?,
        val collectionName: String?,
        val durationMs: Long,
        val trackNumber: Int?,
        val discNumber: Int?,
        val explicit: Boolean?,
        val releaseDate: String?,
        val genre: String?,
        val artworkUrl: String?,
    )

    private data class ItunesAlbum(
        val collectionId: Long?,
        val title: String,
        val artistName: String?,
        val collectionType: String?,
        val releaseDate: String?,
        val genre: String?,
        val artworkUrl: String?,
        val trackCount: Int?,
        val viewUrl: String?,
    )

    private data class ItunesArtist(
        val artistId: Long?,
        val name: String,
        val genre: String?,
        val linkUrl: String?,
    )

    private companion object {
        const val SEARCH_ENDPOINT = "https://itunes.apple.com/search"
        const val LOOKUP_ENDPOINT = "https://itunes.apple.com/lookup"
        const val MIN_INTERVAL_MS = 1100L
        const val TRACK_DURATION_TOLERANCE_MS = 10_000L
    }
}
