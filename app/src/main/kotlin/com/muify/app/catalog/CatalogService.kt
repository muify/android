package com.muify.app.catalog

import com.muify.app.data.LibraryRepository
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AlbumTrackEntry
import com.muify.app.model.ArtistProfile
import com.muify.app.model.ArtistRef
import com.muify.app.model.CatalogTrackIds
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.EnrichmentBundle
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.model.UNKNOWN_ARTIST
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.stableId
import com.muify.app.provider.ArtistQuery
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrack
import com.muify.app.provider.CatalogTrackHit
import com.muify.app.provider.MetadataProvider
import com.muify.app.provider.MuProviderRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * Keyless catalog layer over the metadata providers (Deezer, iTunes, MusicBrainz, Wikipedia).
 *
 * - [search] merges remote artist/album/song results for the Search screen.
 * - [ensureAlbum] / [ensureCatalogAlbum] fetch a complete album tracklist and persist it as an
 *   [AlbumProfile]; [LibraryRepository.applyEnrichment] materializes missing songs as
 *   metadata-only tracks so the album page always lists every song.
 * - [ensureArtist] / [ensureCatalogArtist] enrich an artist profile (bio, image, discography)
 *   even when the artist has no tracks in the library yet.
 * - [materializeCatalogTrack] adds a single remote search hit as a metadata-only library track so
 *   the existing smart-download / manual sourcing flows can find audio for it.
 *
 * Spotify's Web API has no unauthenticated open catalog endpoint (it requires OAuth client
 * credentials, which must never be embedded in an APK), so Muify uses these keyless catalogs.
 */
class CatalogService(
    private val repository: LibraryRepository,
    private val registry: MuProviderRegistry,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    private val providerOrder = listOf("deezer_metadata", "itunes_metadata", "musicbrainz", "wikipedia")

    private fun orderedProviders(): List<MetadataProvider> {
        val known = providerOrder.mapNotNull { id -> registry.metadata.firstOrNull { it.descriptor.id == id } }
        val rest = registry.metadata.filter { provider -> known.none { it.descriptor.id == provider.descriptor.id } }
        return known + rest
    }

    // ---------------------------------------------------------------------------------------------
    // Search
    // ---------------------------------------------------------------------------------------------

    suspend fun search(query: String, limit: Int = 8): CatalogSearchResult = withContext(io) {
        val q = query.trim()
        if (q.length < 2) return@withContext CatalogSearchResult()
        val perProvider = coroutineScope {
            orderedProviders().map { provider ->
                async {
                    withTimeoutOrNull(SEARCH_PROVIDER_TIMEOUT_MS) {
                        runCatching { provider.searchCatalog(q, limit) }.getOrNull() ?: CatalogSearchResult()
                    } ?: CatalogSearchResult()
                }
            }.awaitAll()
        }
        CatalogMerge.mergeSearchResults(perProvider, limit.coerceIn(1, 20))
    }

    // ---------------------------------------------------------------------------------------------
    // Albums
    // ---------------------------------------------------------------------------------------------

    /** True when the album has no fresh complete tracklist yet. */
    fun albumNeedsTracklist(albumId: String): Boolean {
        val data = repository.data.value
        val album = data.albums.firstOrNull { it.id == albumId } ?: return false
        val profile = data.albumProfiles[albumId]
        if (profile == null || profile.tracklist.isEmpty()) return true
        if (isStale(profile.tracklistUpdatedAt)) return true
        return album.trackIds.size < profile.tracklist.size
    }

    /**
     * Ensures an existing library album has a complete, fresh tracklist. Returns the album id
     * (or null when the album does not exist). Network failures keep the existing album intact.
     */
    suspend fun ensureAlbum(albumId: String, force: Boolean = false): String? = withContext(io) {
        val data = repository.data.value
        val album = data.albums.firstOrNull { it.id == albumId } ?: return@withContext null
        val profile = data.albumProfiles[albumId]
        if (!force && !albumNeedsTracklist(albumId)) return@withContext albumId
        val ref = CatalogAlbum(
            title = profile?.title?.takeIf { it.isNotBlank() } ?: album.title,
            artistName = profile?.artistName?.takeIf { it.isNotBlank() } ?: album.artistLine,
            year = album.year ?: profile?.year,
            releaseDate = album.releaseDate ?: profile?.releaseDate,
            albumType = album.albumType ?: profile?.albumType,
            coverUrl = album.coverUrl ?: profile?.coverUrl,
            trackCount = profile?.trackCount ?: album.trackCount,
            label = album.label ?: profile?.label,
            genres = album.genres,
            tags = album.tags,
            mbid = album.mbid ?: profile?.mbid,
            externalIds = profile?.externalIds.orEmpty(),
            sources = profile?.sources.orEmpty(),
        )
        val fetched = fetchMergedAlbum(ref)
        if (fetched == null || fetched.tracks.isEmpty()) return@withContext albumId
        applyAlbumProfile(album.id, fetched, profile)
        album.id
    }

    /**
     * Opens a catalog album (from search or an artist discography): fetches its complete
     * tracklist, materializes missing songs as metadata-only tracks and returns the library
     * album id. Returns null when no provider could supply a tracklist.
     */
    suspend fun ensureCatalogAlbum(catalogAlbum: CatalogAlbum, force: Boolean = false): String? = withContext(io) {
        val title = catalogAlbum.title.trim()
        if (title.isEmpty()) return@withContext null
        val primaryArtist = catalogAlbum.artistName.substringBefore(',').trim()
        val canonicalId = AlbumIdentity.canonicalId(
            title,
            primaryArtist.takeIf { it.isNotBlank() } ?: catalogAlbum.artistName,
        )
        val data = repository.data.value
        val existing = data.albums.firstOrNull { it.id == canonicalId }
            ?: data.albums.firstOrNull { album ->
                AlbumIdentity.normalize(album.title) == AlbumIdentity.normalize(title) &&
                    AlbumIdentity.normalize(album.artistLine.substringBefore(',')) ==
                    AlbumIdentity.normalize(primaryArtist)
            }
        if (!force && existing != null && !albumNeedsTracklist(existing.id)) {
            return@withContext existing.id
        }
        val externalIds = catalogAlbum.externalIds + buildMap {
            if (catalogAlbum.providerId.isNotBlank() && !catalogAlbum.providerItemId.isNullOrBlank()) {
                put(CatalogMerge.providerKey(catalogAlbum.providerId), catalogAlbum.providerItemId)
            }
        }
        val ref = catalogAlbum.copy(
            artistName = primaryArtist.ifBlank { catalogAlbum.artistName },
            externalIds = externalIds,
        )
        val fetched = fetchMergedAlbum(ref) ?: return@withContext existing?.id
        if (fetched.tracks.isEmpty()) return@withContext existing?.id
        val targetId = existing?.id ?: canonicalId
        applyAlbumProfile(targetId, fetched, existing?.let { data.albumProfiles[it.id] })
        targetId
    }

    private suspend fun fetchMergedAlbum(ref: CatalogAlbum): CatalogAlbum? {
        val results = coroutineScope {
            orderedProviders().map { provider ->
                async {
                    val key = CatalogMerge.providerKey(provider.descriptor.id)
                    val providerRef = ref.copy(
                        providerId = provider.descriptor.id,
                        providerItemId = ref.externalIds[key]
                            ?: ref.providerItemId?.takeIf { ref.providerId == provider.descriptor.id }
                            ?: if (provider.descriptor.id == "musicbrainz") ref.mbid else null,
                    )
                    withTimeoutOrNull(ALBUM_PROVIDER_TIMEOUT_MS) {
                        runCatching { provider.fetchAlbumTracklist(providerRef) }.getOrNull()
                    }
                }
            }.awaitAll()
        }.filterNotNull().filter { it.tracks.isNotEmpty() }
        if (results.isEmpty()) return null
        return CatalogMerge.mergeAlbums(results)
    }


    private suspend fun applyAlbumProfile(targetId: String, fetched: CatalogAlbum, existingProfile: AlbumProfile?) {
        val primaryArtist = fetched.artistName.substringBefore(',').trim()
            .ifBlank { existingProfile?.artistName?.substringBefore(',')?.trim().orEmpty() }
        val entries = fetched.tracks.map { track ->
            AlbumTrackEntry(
                title = track.title.trim(),
                artists = track.artists.map { it.trim() }.filter { it.isNotBlank() },
                durationMs = track.durationMs.coerceAtLeast(0L),
                trackNumber = track.trackNumber.coerceAtLeast(0),
                discNumber = track.discNumber.coerceAtLeast(1),
                explicit = track.explicit,
                isrc = track.isrc?.takeIf { it.isNotBlank() },
                mbid = track.mbid?.takeIf { it.isNotBlank() },
                providerId = track.providerId?.takeIf { it.isNotBlank() },
            )
        }.filter { it.title.isNotBlank() }
        if (entries.isEmpty()) return
        val sourceUrls = LinkedHashMap<String, String>()
        sourceUrls.putAll(existingProfile?.sourceUrls.orEmpty())
        fetched.sourceUrl?.takeIf { it.isNotBlank() }?.let { url ->
            sourceUrls[CatalogMerge.providerKey(fetched.providerId).ifBlank { "catalog" }] = url
        }
        val sources = (existingProfile?.sources.orEmpty() + fetched.sources + fetched.providerId)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
        val profile = AlbumProfile(
            albumId = targetId,
            mbid = fetched.mbid?.takeIf { it.isNotBlank() } ?: existingProfile?.mbid,
            title = fetched.title.trim().ifBlank { existingProfile?.title },
            artistName = primaryArtist.takeIf { it.isNotBlank() } ?: existingProfile?.artistName,
            albumType = fetched.albumType?.takeIf { it.isNotBlank() } ?: existingProfile?.albumType,
            releaseDate = fetched.releaseDate?.takeIf { it.isNotBlank() } ?: existingProfile?.releaseDate,
            year = fetched.year ?: existingProfile?.year,
            genres = fetched.genres.ifEmpty { existingProfile?.genres.orEmpty() },
            tags = fetched.tags.ifEmpty { existingProfile?.tags.orEmpty() },
            label = fetched.label?.takeIf { it.isNotBlank() } ?: existingProfile?.label,
            description = existingProfile?.description,
            coverUrl = fetched.coverUrl?.takeIf { it.isNotBlank() } ?: existingProfile?.coverUrl,
            localCoverPath = existingProfile?.localCoverPath,
            trackCount = maxOf(entries.size, fetched.trackCount ?: 0).takeIf { it > 0 },
            externalIds = existingProfile?.externalIds.orEmpty() + fetched.externalIds,
            tracklist = entries,
            tracklistUpdatedAt = now(),
            sourceUrls = sourceUrls,
            sources = sources,
            confidence = maxOf(existingProfile?.confidence ?: 0f, 0.85f),
            enrichedAt = now(),
        )
        repository.applyEnrichment(EnrichmentBundle(albumProfiles = listOf(profile)), copyAssets = false)
    }

    // ---------------------------------------------------------------------------------------------
    // Artists
    // ---------------------------------------------------------------------------------------------

    fun artistNeedsEnrichment(artistId: String): Boolean {
        val profile = repository.data.value.artistProfiles[artistId] ?: return true
        if (profile.enrichedAt <= 0L) return true
        if (isStale(profile.enrichedAt)) return true
        return profile.discography.isEmpty() && profile.bio.isNullOrBlank()
    }

    suspend fun ensureArtist(
        artistId: String,
        name: String,
        mbidHint: String? = null,
        force: Boolean = false,
    ): String? = withContext(io) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return@withContext null
        val data = repository.data.value
        val existing = data.artistProfiles[artistId]
        if (!force && !artistNeedsEnrichment(artistId)) return@withContext artistId
        val knownAlbums = data.albumsForArtist(artistId).map { it.title }.distinct()
        val query = ArtistQuery(
            artistId = artistId,
            name = cleanName,
            knownAlbumTitles = knownAlbums,
            mbidHint = mbidHint?.takeIf { it.isNotBlank() } ?: existing?.mbid,
        )
        val results = coroutineScope {
            orderedProviders().map { provider ->
                async {
                    withTimeoutOrNull(ARTIST_PROVIDER_TIMEOUT_MS) {
                        runCatching { provider.enrichArtist(query) }.getOrNull()
                    }
                }
            }.awaitAll()
        }.filterNotNull()
        val merged = results.fold<ArtistProfile, ArtistProfile?>(null) { acc, profile -> mergeArtistProfile(acc, profile) }
        if (merged == null) {
            repository.ensureArtistProfile(artistId, cleanName)
            return@withContext artistId
        }
        val profile = merged.copy(
            artistId = artistId,
            name = merged.name?.takeIf { it.isNotBlank() } ?: existing?.name ?: cleanName,
            enrichedAt = now(),
            sources = (merged.sources + results.flatMap { it.sources })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) },
            confidence = maxOf(merged.confidence, 0.8f).coerceIn(0f, 1f),
        )
        repository.applyEnrichment(EnrichmentBundle(artistProfiles = listOf(profile)), copyAssets = false)
        artistId
    }

    suspend fun ensureCatalogArtist(catalogArtist: CatalogArtist): String? = withContext(io) {
        val name = catalogArtist.name.trim()
        if (name.isEmpty()) return@withContext null
        val artistId = stableId("ar", name.lowercase(Locale.ROOT))
        repository.ensureArtistProfile(artistId, name, catalogArtist.imageUrl, catalogArtist.genres)
        val mbidHint = if (catalogArtist.providerId == "musicbrainz") catalogArtist.providerItemId else null
        ensureArtist(artistId, name, mbidHint = mbidHint, force = false)
        artistId
    }

    private fun mergeArtistProfile(old: ArtistProfile?, new: ArtistProfile): ArtistProfile {
        if (old == null) return new.copy(discography = mergeDiscography(emptyList(), new.discography))
        return old.copy(
            artistId = old.artistId.ifBlank { new.artistId },
            mbid = old.mbid?.takeIf { it.isNotBlank() } ?: new.mbid,
            name = old.name?.takeIf { it.isNotBlank() } ?: new.name,
            sortName = old.sortName?.takeIf { it.isNotBlank() } ?: new.sortName,
            disambiguation = old.disambiguation?.takeIf { it.isNotBlank() } ?: new.disambiguation,
            bio = longerText(old.bio, new.bio),
            shortBio = longerText(old.shortBio, new.shortBio),
            imageUrl = old.imageUrl?.takeIf { it.isNotBlank() } ?: new.imageUrl,
            localImagePath = new.localImagePath ?: old.localImagePath,
            bannerUrl = new.bannerUrl ?: old.bannerUrl,
            genres = mergeStrings(old.genres, new.genres, 12),
            tags = mergeStrings(old.tags, new.tags, 16),
            country = old.country?.takeIf { it.isNotBlank() } ?: new.country,
            area = old.area?.takeIf { it.isNotBlank() } ?: new.area,
            formedYear = old.formedYear ?: new.formedYear,
            disbandedYear = old.disbandedYear ?: new.disbandedYear,
            members = mergeStrings(old.members, new.members, 40),
            fanCount = old.fanCount ?: new.fanCount,
            discography = mergeDiscography(old.discography, new.discography),
            aliases = mergeStrings(old.aliases, new.aliases, 20),
            sourceUrls = old.sourceUrls + new.sourceUrls,
            sources = mergeStrings(old.sources, new.sources, 12),
            confidence = maxOf(old.confidence, new.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(old.enrichedAt, new.enrichedAt),
        )
    }

    private fun mergeDiscography(old: List<DiscographyRelease>, new: List<DiscographyRelease>): List<DiscographyRelease> {
        val merged = LinkedHashMap<String, DiscographyRelease>()
        (old + new).forEach { release ->
            if (release.title.isBlank()) return@forEach
            val key = release.mbid?.takeIf { it.isNotBlank() }
                ?: ("${release.title.lowercase().filter { it.isLetterOrDigit() }}|${release.albumType.lowercase()}")
            val previous = merged[key]
            merged[key] = if (previous == null) {
                release
            } else {
                previous.copy(
                    mbid = previous.mbid?.takeIf { it.isNotBlank() } ?: release.mbid,
                    year = previous.year ?: release.year,
                    releaseDate = previous.releaseDate?.takeIf { it.isNotBlank() } ?: release.releaseDate,
                    albumType = previous.albumType.ifBlank { release.albumType },
                    coverUrl = previous.coverUrl ?: release.coverUrl,
                    localCoverPath = previous.localCoverPath ?: release.localCoverPath,
                    trackCount = previous.trackCount ?: release.trackCount,
                    albumId = previous.albumId ?: release.albumId,
                )
            }
        }
        return merged.values.sortedWith(
            compareBy<DiscographyRelease> { it.year ?: Int.MAX_VALUE }.thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Single catalog track
    // ---------------------------------------------------------------------------------------------

    suspend fun materializeCatalogTrack(hit: CatalogTrackHit): String? = withContext(io) {
        val title = hit.track.title.trim()
        if (title.isEmpty()) return@withContext null
        val albumTitle = hit.albumTitle.trim().ifBlank { UNKNOWN_ALBUM }
        val artistNames = hit.track.artists.map { it.trim() }.filter { it.isNotBlank() }
            .ifEmpty { listOf(hit.albumArtist.trim()).filter { it.isNotBlank() } }
            .ifEmpty { listOf(UNKNOWN_ARTIST) }
        val artists = artistNames.map { ArtistRef(stableId("ar", it.lowercase(Locale.ROOT)), it) }
        val albumId = AlbumIdentity.canonicalId(albumTitle, artists)
        val data = repository.data.value
        val existing = data.tracks.firstOrNull { track ->
            track.albumId == albumId && CatalogMerge.matchesTrack(track.toCatalogTrack(), hit.track)
        } ?: data.tracks.firstOrNull { track ->
            (!hit.track.isrc.isNullOrBlank() && track.isrc.equals(hit.track.isrc, ignoreCase = true)) ||
                (!hit.track.mbid.isNullOrBlank() && track.mbid == hit.track.mbid)
        }
        if (existing != null) {
            val merged = existing.copy(
                durationMs = existing.durationMs.takeIf { it > 0 } ?: hit.track.durationMs,
                trackNumber = existing.trackNumber.takeIf { it > 0 } ?: hit.track.trackNumber,
                discNumber = existing.discNumber.takeIf { it > 0 } ?: hit.track.discNumber,
                explicit = existing.explicit || hit.track.explicit,
                isrc = existing.isrc?.takeIf { it.isNotBlank() } ?: hit.track.isrc,
                mbid = existing.mbid?.takeIf { it.isNotBlank() } ?: hit.track.mbid,
                coverUrl = existing.coverUrl?.takeIf { it.isNotBlank() } ?: hit.albumCoverUrl,
                year = existing.year ?: hit.year,
                releaseDate = existing.releaseDate?.takeIf { it.isNotBlank() } ?: hit.releaseDate,
                albumType = existing.albumType?.takeIf { it.isNotBlank() } ?: hit.albumType,
                enrichedAt = maxOf(existing.enrichedAt, now()),
                enrichmentSources = (existing.enrichmentSources + hit.providerId)
                    .filter { it.isNotBlank() }
                    .distinct(),
            )
            repository.upsertTrack(merged)
            return@withContext existing.id
        }
        val track = Track(
            id = CatalogTrackIds.trackId(albumId, hit.track.discNumber, hit.track.trackNumber, title),
            title = title,
            artists = artists,
            albumId = albumId,
            albumTitle = albumTitle,
            durationMs = hit.track.durationMs.coerceAtLeast(0L),
            trackNumber = hit.track.trackNumber.coerceAtLeast(0),
            discNumber = hit.track.discNumber.coerceAtLeast(1),
            explicit = hit.track.explicit,
            coverUrl = hit.albumCoverUrl,
            audioPath = null,
            source = SourceKind.CATALOG,
            year = hit.year,
            releaseDate = hit.releaseDate,
            albumType = hit.albumType,
            isrc = hit.track.isrc?.takeIf { it.isNotBlank() },
            mbid = hit.track.mbid?.takeIf { it.isNotBlank() },
            addedAt = now(),
            enrichedAt = now(),
            enrichmentSources = listOfNotNull(hit.providerId.takeIf { it.isNotBlank() }),
        )
        repository.upsertTrack(track)
        track.id
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun Track.toCatalogTrack(): CatalogTrack = CatalogTrack(
        title = title,
        artists = artists.map { it.name },
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        explicit = explicit,
        isrc = isrc,
        mbid = mbid,
    )

    private fun isStale(timestamp: Long): Boolean =
        timestamp <= 0L || now() - timestamp > FRESH_MS

    private fun mergeStrings(a: List<String>, b: List<String>, limit: Int): List<String> =
        (a + b).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }.take(limit)

    private fun longerText(a: String?, b: String?): String? {
        val left = a?.trim().orEmpty()
        val right = b?.trim().orEmpty()
        return when {
            left.isEmpty() -> right.takeIf { it.isNotEmpty() }
            right.isEmpty() -> left
            right.length > left.length -> right
            else -> left
        }
    }

    private companion object {
        const val FRESH_MS = 7L * 24L * 60L * 60L * 1000L
        const val SEARCH_PROVIDER_TIMEOUT_MS = 4_000L
        const val ALBUM_PROVIDER_TIMEOUT_MS = 8_000L
        const val ARTIST_PROVIDER_TIMEOUT_MS = 8_000L
    }
}
