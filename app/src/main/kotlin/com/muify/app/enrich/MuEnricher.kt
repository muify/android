package com.muify.app.enrich

import android.content.Context
import android.util.Log
import com.muify.app.data.LibraryRepository
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.Album
import com.muify.app.model.AlbumProfile
import com.muify.app.model.ArtistProfile
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.EnrichmentBundle
import com.muify.app.model.Track
import com.muify.app.model.TrackEnrichment
import com.muify.app.provider.AlbumQuery
import com.muify.app.provider.ArtistQuery
import com.muify.app.provider.MuProviderRegistry
import com.muify.app.provider.TrackQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

data class EnrichmentSummary(
    val requested: Int = 0,
    val tracksEnriched: Int = 0,
    val tracksUpdated: Int = 0,
    val albumsEnriched: Int = 0,
    val albumsUpdated: Int = 0,
    val artistsEnriched: Int = 0,
    val artistsUpdated: Int = 0,
    val imagesCached: Int = 0,
    val failures: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
    val note: String = "",
)

data class EnrichmentProgress(
    val running: Boolean = false,
    val phase: String = "",
    val currentLabel: String = "",
    val processed: Int = 0,
    val total: Int = 0,
    val summary: EnrichmentSummary? = null,
)

/**
 * MuEnricher: fills track, album and artist metadata by consulting the registered public
 * metadata providers in provider order, merging partial answers, caching artwork locally and
 * persisting one normalized EnrichmentBundle atomically.
 *
 * Missing metadata can be enriched on demand (library, playlist, album, artist or single track)
 * and is triggered automatically for new imports/downloads when auto-enrich is enabled.
 */
class MuEnricher(
    private val context: Context,
    private val repository: LibraryRepository,
    private val registry: MuProviderRegistry,
    client: OkHttpClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    private val _progress = MutableStateFlow(EnrichmentProgress())
    val progress: StateFlow<EnrichmentProgress> = _progress.asStateFlow()

    private val imageCache = MuImageCache(context, client, io)
    private val mutex = Mutex()
    private var activeJob: Job? = null

    private sealed interface Request {
        data class Tracks(val ids: List<String>, val force: Boolean = false, val includeRelated: Boolean = true) : Request
        data class Artist(val id: String, val force: Boolean = false) : Request
        data class Album(val id: String, val force: Boolean = false) : Request
        data class Playlist(val id: String, val force: Boolean = false) : Request
        data class Missing(val force: Boolean = false) : Request
    }

    private class Batch {
        val tracks = LinkedHashMap<String, TrackEnrichment>()
        val albums = LinkedHashMap<String, AlbumProfile>()
        val artists = LinkedHashMap<String, ArtistProfile>()
        val failures = ArrayList<String>()
        var tracksRequested = 0
        var albumsRequested = 0
        var artistsRequested = 0
        var imagesCached = 0
        val touchedAlbums = LinkedHashSet<String>()
        val touchedArtists = LinkedHashSet<String>()

        val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()
    }

    private class RunState(
        var processed: Int = 0,
        var total: Int = 0,
        val batch: Batch = Batch(),
    )

    fun enrichTrack(trackId: String, force: Boolean = false) = launch(Request.Tracks(listOf(trackId), force = force, includeRelated = true))
    fun enrichTracks(
        trackIds: List<String>,
        force: Boolean = false,
        includeRelated: Boolean = true,
    ) = launch(Request.Tracks(trackIds, force = force, includeRelated = includeRelated))
    fun enrichArtist(artistId: String, force: Boolean = false) = launch(Request.Artist(artistId, force))
    fun enrichAlbum(albumId: String, force: Boolean = false) = launch(Request.Album(albumId, force))
    fun enrichPlaylist(playlistId: String, force: Boolean = false) = launch(Request.Playlist(playlistId, force))
    fun enrichLibraryMissing(force: Boolean = false) = launch(Request.Missing(force))

    fun cancel() {
        activeJob?.cancel()
    }

    private fun launch(request: Request) {
        scope.launch(io) {
            mutex.withLock {
                activeJob = coroutineContext[Job]
                try {
                    execute(request)
                } catch (cancelled: CancellationException) {
                    _progress.update { it.copy(running = false, phase = strings["enrich.phase.cancelled"]) }
                    throw cancelled
                } catch (error: Throwable) {
                    Log.e(TAG, "Enrichment failed", error)
                    _progress.update {
                        it.copy(
                            running = false,
                            phase = strings["enrich.phase.failed"],
                            summary = EnrichmentSummary(
                                failures = listOf(error.message ?: strings["enrich.error.failed"]),
                            ),
                        )
                    }
                } finally {
                    activeJob = null
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Request planning
    // ---------------------------------------------------------------------------------------------

    private suspend fun execute(request: Request) {
        val startedAt = now()
        val data = repository.data.value
        val state = RunState()
        val batch = state.batch
        _progress.value = EnrichmentProgress(running = true, phase = strings["enrich.phase.planning"])

        when (request) {
            is Request.Tracks -> {
                val tracks = request.ids.mapNotNull { data.track(it) }.filter { request.force || trackNeedsEnrichment(it) }
                state.total += tracks.size
                if (tracks.isNotEmpty()) {
                    state.batch.tracksRequested = tracks.size
                    enrichTrackList(tracks, request.force, state)
                    if (request.includeRelated) {
                        enrichRelated(tracks.flatMap { t -> t.artists.map { it.id } }, tracks.mapNotNull { it.albumId }, request.force, cacheImages = true, state = state)
                    }
                }
            }

            is Request.Artist -> {
                val artist = data.artists.firstOrNull { it.id == request.id }
                if (artist != null) {
                    state.total += 1
                    enrichArtistInternal(artist.id, artist.name, force = request.force, cacheImage = true, state = state)
                    val albums = data.albumsForArtist(artist.id).filter { request.force || albumNeedsEnrichment(it) }
                    state.total += albums.size
                    enrichAlbumInternal(albums, force = request.force, cacheImages = true, state = state)
                }
            }

            is Request.Album -> {
                val album = data.albums.firstOrNull { it.id == request.id }
                if (album != null) {
                    state.total += 1
                    enrichAlbumInternal(listOf(album), force = request.force, cacheImages = true, state = state)
                    val tracks = album.trackIds.mapNotNull { data.track(it) }.filter { request.force || trackNeedsEnrichment(it) }
                    state.total += tracks.size
                    if (tracks.isNotEmpty()) {
                        state.batch.tracksRequested += tracks.size
                        enrichTrackList(tracks, request.force, state)
                    }
                    val artistId = album.primaryArtistId
                    val artist = artistId?.let { id -> data.artists.firstOrNull { it.id == id } }
                    if (artist != null && (request.force || artistNeedsEnrichment(artist.id))) {
                        state.total += 1
                        enrichArtistInternal(artist.id, artist.name, force = request.force, cacheImage = true, state = state)
                    }
                }
            }

            is Request.Playlist -> {
                val playlist = data.playlists.firstOrNull { it.id == request.id }
                if (playlist != null) {
                    val tracks = data.tracksFor(playlist).filter { request.force || trackNeedsEnrichment(it) }
                    state.total += tracks.size
                    if (tracks.isNotEmpty()) {
                        state.batch.tracksRequested = tracks.size
                        enrichTrackList(tracks, request.force, state)
                        enrichRelated(tracks.flatMap { t -> t.artists.map { it.id } }, tracks.mapNotNull { it.albumId }, request.force, cacheImages = true, state = state)
                    }
                }
            }

            is Request.Missing -> {
                val likedIds = data.likedPlaylist?.trackIds?.toHashSet() ?: emptySet()
                val likedMissing = data.tracks.filter { it.id in likedIds && trackNeedsEnrichment(it) }
                val restMissing = data.tracks.filter { it.id !in likedIds && trackNeedsEnrichment(it) }
                val selected = (likedMissing + restMissing).distinctBy { it.id }
                state.total += selected.size
                state.batch.tracksRequested = selected.size
                enrichTrackList(selected, request.force, state)
            }
        }

        setProgress(phase = strings["enrich.phase.saving"], state = state)
        val applied = if (batch.isEmpty) {
            null
        } else {
            repository.applyEnrichment(
                EnrichmentBundle(
                    generatedAt = now(),
                    trackEnrichments = batch.tracks.values.toList(),
                    albumProfiles = batch.albums.values.toList(),
                    artistProfiles = batch.artists.values.toList(),
                ),
                copyAssets = false,
            )
        }
        val summary = EnrichmentSummary(
            requested = state.total,
            tracksEnriched = batch.tracks.size,
            tracksUpdated = applied?.tracksUpdated ?: 0,
            albumsEnriched = batch.albums.size,
            albumsUpdated = applied?.albumsUpdated ?: 0,
            artistsEnriched = batch.artists.size,
            artistsUpdated = applied?.artistsUpdated ?: 0,
            imagesCached = batch.imagesCached,
            failures = batch.failures.distinct().take(12),
            elapsedMs = (now() - startedAt).coerceAtLeast(0L),
            note = if (state.total == 0) strings["enrich.note.already_enriched"] else "",
        )
        _progress.value = EnrichmentProgress(
            running = false,
            phase = strings["enrich.phase.done"],
            processed = state.total,
            total = state.total,
            summary = summary,
        )
        Log.i(TAG, "Enrichment finished: $summary")
    }

    // ---------------------------------------------------------------------------------------------
    // Core enrichment flows
    // ---------------------------------------------------------------------------------------------

    private suspend fun enrichTrackList(tracks: List<Track>, force: Boolean, state: RunState) {
        for (track in tracks) {
            setProgress(phase = strings["enrich.phase.tracks"], currentLabel = track.title, state = state)
            val query = TrackQuery(
                trackId = track.id,
                title = track.title,
                artists = track.artists.map { it.name },
                albumTitle = track.albumTitle,
                durationMs = track.durationMs,
                isrc = track.isrc,
                mbid = track.mbid,
            )
            var merged: TrackEnrichment? = null
            for (provider in registry.metadata) {
                val result = runCatching { provider.enrichTrack(query) }
                    .onFailure { Log.w(TAG, "${provider.descriptor.id} enrichTrack failed", it) }
                    .getOrNull() ?: continue
                val normalized = result.copy(
                    trackId = track.id,
                    sources = (result.sources + provider.descriptor.id).distinct(),
                    enrichedAt = result.enrichedAt.takeIf { it > 0 } ?: now(),
                    confidence = result.confidence.coerceIn(0f, 1f),
                )
                merged = mergeTrackEnrichment(merged, normalized)
            }
            if (merged != null) {
                val stored = merged.copy(trackId = track.id, enrichedAt = now())
                state.batch.tracks[track.id] = mergeTrackEnrichment(state.batch.tracks[track.id], stored)
            } else {
                state.batch.failures += strings.format("enrich.failure.track", track.artistLine, track.title)
            }
            state.processed++
        }
    }

    private suspend fun enrichRelated(
        artistIds: List<String>,
        albumIds: List<String>,
        force: Boolean,
        cacheImages: Boolean,
        state: RunState,
    ) {
        val data = repository.data.value
        val albumsById = data.albums.associateBy { it.id }
        val albums = albumIds.distinct().mapNotNull { albumsById[it] }
            .filter { album -> state.batch.albums[album.id] == null || force }
            .filter { album -> force || albumNeedsEnrichment(album) }
        if (albums.isNotEmpty()) {
            state.total += albums.size
            enrichAlbumInternal(albums, force, cacheImages, state)
        }
        val artistsById = data.artists.associateBy { it.id }
        val artists = artistIds.distinct().mapNotNull { artistsById[it] }
            .filter { artist -> state.batch.artists[artist.id] == null || force }
            .filter { artist -> force || artistNeedsEnrichment(artist.id) }
        if (artists.isNotEmpty()) {
            state.total += artists.size
            for (artist in artists) {
                enrichArtistInternal(artist.id, artist.name, force, cacheImages, state)
            }
        }
    }

    private suspend fun enrichAlbumInternal(
        albums: List<Album>,
        force: Boolean,
        cacheImages: Boolean,
        state: RunState,
    ) {
        for (album in albums) {
            setProgress(phase = strings["enrich.phase.albums"], currentLabel = album.title, state = state)
            val query = AlbumQuery(
                albumId = album.id,
                title = album.title,
                artistName = album.artistLine,
                year = album.year,
                trackCount = album.trackCount,
            )
            var merged: AlbumProfile? = null
            for (provider in registry.metadata) {
                val result = runCatching { provider.enrichAlbum(query) }
                    .onFailure { Log.w(TAG, "${provider.descriptor.id} enrichAlbum failed", it) }
                    .getOrNull() ?: continue
                val normalized = result.copy(
                    albumId = album.id,
                    sources = (result.sources + provider.descriptor.id).distinct(),
                    enrichedAt = result.enrichedAt.takeIf { it > 0 } ?: now(),
                    confidence = result.confidence.coerceIn(0f, 1f),
                )
                merged = mergeAlbumProfile(merged, normalized)
            }
            if (merged != null) {
                var profile = merged.copy(albumId = album.id, enrichedAt = now())
                if (cacheImages && profile.localCoverPath.isNullOrBlank() && !profile.coverUrl.isNullOrBlank()) {
                    val dest = "covers/${safeFilePart(album.id)}.jpg"
                    val cached = imageCache.cache(profile.coverUrl!!, dest)
                    if (cached != null) {
                        profile = profile.copy(localCoverPath = cached)
                        state.batch.imagesCached++
                    }
                }
                val mergedIntoBatch = mergeAlbumProfile(state.batch.albums[album.id], profile)
                state.batch.albums[album.id] = mergedIntoBatch
                state.batch.touchedAlbums += album.id
            } else {
                state.batch.failures += strings.format("enrich.failure.album", album.artistLine, album.title)
            }
            state.processed++
        }
    }

    private suspend fun enrichArtistInternal(
        artistId: String,
        name: String,
        force: Boolean,
        cacheImage: Boolean,
        state: RunState,
    ) {
        val data = repository.data.value
        val knownAlbums = data.albumsForArtist(artistId).map { it.title }.distinct()
        val existing = state.batch.artists[artistId] ?: data.artistProfiles[artistId]
        setProgress(phase = strings["enrich.phase.artists"], currentLabel = name, state = state)
        val query = ArtistQuery(
            artistId = artistId,
            name = name,
            knownAlbumTitles = knownAlbums,
            mbidHint = existing?.mbid,
        )
        var merged: ArtistProfile? = null
        for (provider in registry.metadata) {
            val result = runCatching { provider.enrichArtist(query) }
                .onFailure { Log.w(TAG, "${provider.descriptor.id} enrichArtist failed", it) }
                .getOrNull() ?: continue
            val normalized = result.copy(
                artistId = artistId,
                sources = (result.sources + provider.descriptor.id).distinct(),
                enrichedAt = result.enrichedAt.takeIf { it > 0 } ?: now(),
                confidence = result.confidence.coerceIn(0f, 1f),
            )
            merged = mergeArtistProfile(merged, normalized)
        }
        if (merged != null) {
            var profile = merged.copy(
                artistId = artistId,
                name = merged.name?.takeIf { it.isNotBlank() } ?: existing?.name ?: name,
                enrichedAt = now(),
            )
            if (cacheImage && profile.localImagePath.isNullOrBlank() && !profile.imageUrl.isNullOrBlank()) {
                val dest = "covers/artists/${safeFilePart(artistId)}.jpg"
                val cached = imageCache.cache(profile.imageUrl!!, dest)
                if (cached != null) {
                    profile = profile.copy(localImagePath = cached)
                    state.batch.imagesCached++
                }
            }
            state.batch.artists[artistId] = mergeArtistProfile(existing, profile)
            state.batch.touchedArtists += artistId
        } else {
            state.batch.failures += strings.format("enrich.failure.artist", name)
        }
        state.processed++
    }

    // ---------------------------------------------------------------------------------------------
    // Need heuristics
    // ---------------------------------------------------------------------------------------------

    private fun coreMissing(track: Track): Boolean =
        track.durationMs <= 0L || (track.coverUrl.isNullOrBlank() && track.localCoverPath.isNullOrBlank())

    private fun trackNeedsEnrichment(track: Track): Boolean =
        track.enrichedAt == 0L || coreMissing(track)

    private fun albumNeedsEnrichment(album: Album): Boolean {
        val profile = repository.data.value.albumProfiles[album.id]
        return profile == null || profile.enrichedAt == 0L ||
            (profile.localCoverPath.isNullOrBlank() && profile.coverUrl.isNullOrBlank() && album.coverUrl.isNullOrBlank())
    }

    private fun artistNeedsEnrichment(artistId: String): Boolean {
        val profile = repository.data.value.artistProfiles[artistId] ?: return true
        return profile.enrichedAt == 0L || profile.bio.isNullOrBlank() || profile.discography.isEmpty() ||
            (profile.imageUrl.isNullOrBlank() && profile.localImagePath.isNullOrBlank())
    }

    private fun setProgress(phase: String, currentLabel: String = "", state: RunState) {
        _progress.update {
            it.copy(
                running = true,
                phase = phase,
                currentLabel = currentLabel.ifBlank { it.currentLabel },
                processed = state.processed,
                total = maxOf(state.total, state.processed),
            )
        }
    }

    private fun safeFilePart(id: String): String = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    // ---------------------------------------------------------------------------------------------
    // Merge helpers
    // ---------------------------------------------------------------------------------------------

    private fun mergeTrackEnrichment(a: TrackEnrichment?, b: TrackEnrichment): TrackEnrichment {
        if (a == null) return b
        return a.copy(
            trackId = a.trackId ?: b.trackId,
            title = a.title?.takeIf { it.isNotBlank() } ?: b.title,
            artists = a.artists?.takeIf { it.isNotEmpty() } ?: b.artists,
            albumTitle = a.albumTitle?.takeIf { it.isNotBlank() } ?: b.albumTitle,
            albumId = a.albumId?.takeIf { it.isNotBlank() } ?: b.albumId,
            durationMs = a.durationMs?.takeIf { it > 0 } ?: b.durationMs,
            trackNumber = a.trackNumber?.takeIf { it > 0 } ?: b.trackNumber,
            discNumber = a.discNumber?.takeIf { it > 0 } ?: b.discNumber,
            year = a.year ?: b.year,
            releaseDate = a.releaseDate?.takeIf { it.isNotBlank() } ?: b.releaseDate,
            albumType = a.albumType?.takeIf { it.isNotBlank() } ?: b.albumType,
            explicit = a.explicit ?: b.explicit,
            isrc = a.isrc?.takeIf { it.isNotBlank() } ?: b.isrc,
            mbid = a.mbid?.takeIf { it.isNotBlank() } ?: b.mbid,
            genres = mergeStrings(a.genres, b.genres, 12),
            tags = mergeStrings(a.tags, b.tags, 16),
            label = a.label?.takeIf { it.isNotBlank() } ?: b.label,
            coverUrl = a.coverUrl?.takeIf { it.isNotBlank() } ?: b.coverUrl,
            localCoverPath = a.localCoverPath ?: b.localCoverPath,
            sources = mergeStrings(a.sources, b.sources, 12),
            confidence = maxOf(a.confidence, b.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(a.enrichedAt, b.enrichedAt),
        )
    }

    private fun mergeAlbumProfile(old: AlbumProfile?, new: AlbumProfile): AlbumProfile {
        if (old == null) return new
        return old.copy(
            albumId = old.albumId.ifBlank { new.albumId },
            mbid = old.mbid?.takeIf { it.isNotBlank() } ?: new.mbid,
            title = old.title?.takeIf { it.isNotBlank() } ?: new.title,
            artistName = old.artistName?.takeIf { it.isNotBlank() } ?: new.artistName,
            albumType = old.albumType?.takeIf { it.isNotBlank() } ?: new.albumType,
            releaseDate = old.releaseDate?.takeIf { it.isNotBlank() } ?: new.releaseDate,
            year = old.year ?: new.year,
            genres = mergeStrings(old.genres, new.genres, 12),
            tags = mergeStrings(old.tags, new.tags, 16),
            label = old.label?.takeIf { it.isNotBlank() } ?: new.label,
            description = longerText(old.description, new.description),
            coverUrl = old.coverUrl?.takeIf { it.isNotBlank() } ?: new.coverUrl,
            localCoverPath = new.localCoverPath ?: old.localCoverPath,
            trackCount = old.trackCount ?: new.trackCount,
            externalIds = old.externalIds + new.externalIds,
            tracklist = if (new.tracklist.isNotEmpty()) new.tracklist else old.tracklist,
            tracklistUpdatedAt = maxOf(old.tracklistUpdatedAt, new.tracklistUpdatedAt),
            sourceUrls = old.sourceUrls + new.sourceUrls,
            sources = mergeStrings(old.sources, new.sources, 12),
            confidence = maxOf(old.confidence, new.confidence).coerceIn(0f, 1f),
            enrichedAt = maxOf(old.enrichedAt, new.enrichedAt),
        )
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
        return merged.values.sortedWith(compareBy<DiscographyRelease> { it.year ?: Int.MAX_VALUE }.thenBy { it.title.lowercase() })
    }

    private fun mergeStrings(a: List<String>, b: List<String>, limit: Int): List<String> =
        (a + b).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(limit)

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

    companion object {
        private const val TAG = "MuEnricher"
    }
}
