package com.muify.app.ui.screens.search

import android.util.Log

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.Album
import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AppData
import com.muify.app.model.Artist
import com.muify.app.model.ArtistRef
import com.muify.app.download.SmartDownloadState
import com.muify.app.model.DownloadTask
import com.muify.app.model.Playlist
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.stableId
import com.muify.app.cloud.CloudSearchAlbumDto
import com.muify.app.cloud.CloudSearchArtistDto
import com.muify.app.cloud.CloudSearchResponseDto
import com.muify.app.cloud.CloudSearchTrackDto
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrack
import com.muify.app.provider.CatalogTrackHit
import com.muify.app.source.ArchiveSearchItem
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.TrackCloudUiState
import com.muify.app.ui.components.BrowseTile
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.CoverCard
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyChipRow
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.PlayFab
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.SectionHeader
import com.muify.app.ui.util.playlistDisplayName
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyRadii
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val FILTER_ALL = "all"
private const val FILTER_SONGS = "songs"
private const val FILTER_ARTISTS = "artists"
private const val FILTER_ALBUMS = "albums"
private const val FILTER_PLAYLISTS = "playlists"
private val FilterIds = listOf(FILTER_ALL, FILTER_SONGS, FILTER_ARTISTS, FILTER_ALBUMS, FILTER_PLAYLISTS)

/** Maps a possibly stale saved filter (e.g. a label saved before localization) to a filter id. */
private fun normalizeFilter(raw: String?): String =
    if (raw != null && raw in FilterIds) raw else FILTER_ALL

/** Localized chip and section label for a filter id. */
private fun filterLabel(filter: String, strings: AppStrings): String = when (filter) {
    FILTER_SONGS -> strings["search.filter.songs"]
    FILTER_ARTISTS -> strings["search.filter.artists"]
    FILTER_ALBUMS -> strings["search.filter.albums"]
    FILTER_PLAYLISTS -> strings["search.filter.playlists"]
    else -> strings["search.filter.all"]
}

private const val SEARCH_CONTEXT_KEY = "search.context_name"
private const val SEARCH_CONTEXT_ID = "search"
private const val DEBOUNCE_MS = 180L
private const val MAX_SONG_ROWS = 5
private const val MAX_ARCHIVE_RESULTS = 8

private val Gutter = 16.dp
private val ShelfGap = 12.dp
private val ShelfCardSize = 140.dp
private val ArchiveCardSize = 152.dp
private val CoverCorner = RoundedCornerShape(8.dp)

private val SearchFieldStyle = MuifyType.Body.copy(
    fontSize = 16.sp,
    color = MuifyColors.TextPrimary,
)

/** Browse tile: [id] is the stable key and search query; the display label is localized. */
private data class BrowseCategory(val id: String, val color: Color)

private val BrowseCategories = listOf(
    BrowseCategory("Pop", Color(0xFFF037A5)),
    BrowseCategory("Hip-Hop", Color(0xFFBA5D07)),
    BrowseCategory("Rock", Color(0xFFE91429)),
    BrowseCategory("Electronic", Color(0xFF0D73EC)),
    BrowseCategory("Chill", Color(0xFF477D95)),
    BrowseCategory("Jazz", Color(0xFF1E3264)),
    BrowseCategory("Classical", Color(0xFF7D4B32)),
    BrowseCategory("Ambient", Color(0xFF477D95)),
    BrowseCategory("Piano", Color(0xFF503750)),
    BrowseCategory("Lo-fi", Color(0xFFAF2896)),
    BrowseCategory("Indie", Color(0xFF608108)),
    BrowseCategory("Focus", Color(0xFF1E3264)),
)

/** Localized label for a [BrowseCategories] id (falls back to the id for unknown values). */
private fun browseCategoryLabel(id: String, strings: AppStrings): String = when (id) {
    "Pop" -> strings["search.browse.pop"]
    "Hip-Hop" -> strings["search.browse.hip_hop"]
    "Rock" -> strings["search.browse.rock"]
    "Electronic" -> strings["search.browse.electronic"]
    "Chill" -> strings["search.browse.chill"]
    "Jazz" -> strings["search.browse.jazz"]
    "Classical" -> strings["search.browse.classical"]
    "Ambient" -> strings["search.browse.ambient"]
    "Piano" -> strings["search.browse.piano"]
    "Lo-fi" -> strings["search.browse.lofi"]
    "Indie" -> strings["search.browse.indie"]
    "Focus" -> strings["search.browse.focus"]
    else -> id
}

private sealed interface ArchiveUiState {
    data object Idle : ArchiveUiState
    data object Loading : ArchiveUiState
    data class Success(val items: List<ArchiveSearchItem>) : ArchiveUiState
    data class Error(val message: String) : ArchiveUiState
}

private sealed interface CloudSearchUiState {
    data object Idle : CloudSearchUiState
    data object Loading : CloudSearchUiState
    data class Success(val result: CloudSearchResponseDto) : CloudSearchUiState
    data class Error(val message: String) : CloudSearchUiState
}

private sealed interface CatalogUiState {
    data object Idle : CatalogUiState
    data object Loading : CatalogUiState
    data class Success(val result: CatalogSearchResult) : CatalogUiState
    data class Error(val message: String) : CatalogUiState
}

/**
 * Spotify-style Search tab: pinned search field + filter chips, instant debounced local
 * matching over the library, and an Internet Archive lookup for remote Creative Commons music.
 */
@Composable
fun SearchScreen(
    vm: MuifyViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
) {
    val overlays = LocalOverlays.current
    val strings = LocalStrings.current
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()

    // Only the playback fields this screen needs; position ticks must not recompose Search.
    val playerState = vm.player.collectAsStateWithLifecycle()
    val currentTrackId by remember { derivedStateOf { playerState.value.currentTrackId } }
    val playerIsPlaying by remember { derivedStateOf { playerState.value.isPlaying } }
    val activeContextId by remember { derivedStateOf { playerState.value.contextId } }

    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    // Resetting the holder when the settled query changes drops stale Archive results instantly.
    val archiveStateHolder = remember(debouncedQuery) { mutableStateOf<ArchiveUiState>(ArchiveUiState.Idle) }
    val archiveState = archiveStateHolder.value
    val cloudStateHolder = remember(debouncedQuery) { mutableStateOf<CloudSearchUiState>(CloudSearchUiState.Idle) }
    val cloudState = cloudStateHolder.value
    val catalogStateHolder = remember(debouncedQuery) { mutableStateOf<CatalogUiState>(CatalogUiState.Idle) }
    val catalogState = catalogStateHolder.value
    var catalogOpening by remember { mutableStateOf<String?>(null) }
    var retryKey by remember { mutableStateOf(0) }

    val idleListState = rememberLazyListState()
    val resultsListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Other screens (e.g. AcquireSheet's "Search Archive") hand us a query through overlays.
    LaunchedEffect(overlays.searchPrefill) {
        val prefill = overlays.searchPrefill
        if (!prefill.isNullOrBlank()) {
            query = prefill
            debouncedQuery = prefill
            filter = FILTER_ALL
            overlays.searchPrefill = null
            scope.launch { resultsListState.scrollToItem(0) }
        }
    }

    // Debounce typing: local matching is instant, Archive queries are rate-limited.
    LaunchedEffect(query) {
        if (query.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(DEBOUNCE_MS)
            debouncedQuery = query
        }
    }

    // Refining a query scrolls back to the top; restoring a saved screen keeps its scroll.
    var lastSettledQuery by rememberSaveable { mutableStateOf(debouncedQuery) }
    LaunchedEffect(debouncedQuery) {
        if (debouncedQuery != lastSettledQuery) {
            lastSettledQuery = debouncedQuery
            resultsListState.scrollToItem(0)
        }
    }

    // Provider-first search: GET /v1/search already merges Cloud Archive + Deezer + iTunes + Internet Archive.
    // Only fall back to direct open-catalog and Internet Archive lookups when the provider is unreachable.
    LaunchedEffect(debouncedQuery, retryKey) {
        val trimmed = debouncedQuery.trim()
        if (trimmed.length < 2) {
            cloudStateHolder.value = CloudSearchUiState.Idle
            catalogStateHolder.value = CatalogUiState.Idle
            archiveStateHolder.value = ArchiveUiState.Idle
            return@LaunchedEffect
        }
        cloudStateHolder.value = CloudSearchUiState.Loading
        catalogStateHolder.value = CatalogUiState.Idle
        archiveStateHolder.value = ArchiveUiState.Idle
        val cloudOutcome = try {
            CloudSearchUiState.Success(vm.searchCloudArchive(trimmed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            CloudSearchUiState.Error(error.message ?: strings["search.cloud_error"])
        }
        cloudStateHolder.value = cloudOutcome
        if (cloudOutcome is CloudSearchUiState.Error) {
            catalogStateHolder.value = CatalogUiState.Loading
            archiveStateHolder.value = ArchiveUiState.Loading
            catalogStateHolder.value = try {
                CatalogUiState.Success(vm.searchCatalog(trimmed))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                CatalogUiState.Error(error.message ?: strings["search.catalog_error"])
            }
            archiveStateHolder.value = try {
                ArchiveUiState.Success(vm.searchArchive(trimmed).take(MAX_ARCHIVE_RESULTS))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                ArchiveUiState.Error(error.message ?: strings["search.archive_error"])
            }
        }
    }

    // Library search scans 10k+ tracks with fuzzy matching; run it off the main thread so typing
    // never blocks the UI (fresh 12,450-track fixtures previously ANR'd on the first letter).
    // Keyed on searchable content only so play-history playlist rewrites don't restart the scan.
    val searchPlaylistMeta = remember(library.playlists) {
        library.playlists.map { Triple(it.id, it.name, it.description) }
    }
    val searchRevision = remember(library.tracks, searchPlaylistMeta) { Any() }
    var results by remember { mutableStateOf(SearchResults()) }
    LaunchedEffect(searchRevision, debouncedQuery) {
        val settled = debouncedQuery
        if (settled.isBlank()) {
            results = SearchResults()
            return@LaunchedEffect
        }
        val startedAt = System.nanoTime()
        results = withContext(Dispatchers.Default) {
            searchLibrary(library, settled) { track -> vm.canPlay(track) }
        }
        Log.d("MuifySearch", "search \"$settled\" took ${(System.nanoTime() - startedAt) / 1_000_000}ms")
    }
    val downloadsByTrack = remember(downloads) { downloads.associateBy { it.trackId } }

    val showResults = query.isNotBlank() && debouncedQuery.isNotBlank()
    val activeQuery = debouncedQuery.trim()

    val recordActiveQuery: () -> Unit = {
        if (activeQuery.length >= 2) vm.addRecentSearch(activeQuery)
    }

    // Starts a fresh search session from recents, browse tiles or an external prefill.
    val startSearch: (String) -> Unit = { raw ->
        val text = raw.trim()
        if (text.isNotEmpty()) {
            query = text
            debouncedQuery = text
            filter = FILTER_ALL
            if (text.length >= 2) vm.addRecentSearch(text)
            scope.launch { resultsListState.scrollToItem(0) }
        }
    }

    // Shared track tap rule: play local/cloud-ready tracks, queue missing cloud audio inline.
    val openTrack: (Track) -> Unit = { track ->
        recordActiveQuery()
        vm.activateTrack(track, results.tracks, strings[SEARCH_CONTEXT_KEY], SEARCH_CONTEXT_ID)
    }

    val playTopResult: (SearchTopResult) -> Unit = { top ->
        recordActiveQuery()
        when (top) {
            is SearchTopResult.TopSong -> {
                vm.activateTrack(
                    track = top.track,
                    contextTracks = results.tracks,
                    contextName = strings[SEARCH_CONTEXT_KEY],
                    contextId = SEARCH_CONTEXT_ID,
                )
            }
            is SearchTopResult.TopArtist -> vm.playArtist(top.artist.id)
            is SearchTopResult.TopAlbum -> vm.playAlbum(top.album.id)
            is SearchTopResult.TopPlaylist -> vm.playPlaylist(top.playlist.id)
        }
    }

    val openTopResult: (SearchTopResult) -> Unit = { top ->
        when (top) {
            is SearchTopResult.TopSong -> openTrack(top.track)
            is SearchTopResult.TopArtist -> {
                recordActiveQuery()
                onOpenArtist(top.artist.id)
            }
            is SearchTopResult.TopAlbum -> {
                recordActiveQuery()
                onOpenAlbum(top.album.id)
            }
            is SearchTopResult.TopPlaylist -> {
                recordActiveQuery()
                onOpenPlaylist(top.playlist.id)
            }
        }
    }

    val openArtist: (Artist) -> Unit = { artist ->
        recordActiveQuery()
        onOpenArtist(artist.id)
    }
    val openAlbum: (Album) -> Unit = { album ->
        recordActiveQuery()
        onOpenAlbum(album.id)
    }
    val openPlaylist: (Playlist) -> Unit = { playlist ->
        recordActiveQuery()
        onOpenPlaylist(playlist.id)
    }
    val openArchiveItem: (ArchiveSearchItem) -> Unit = { item ->
        recordActiveQuery()
        onOpenArchive(item.identifier)
    }
    val openCatalogAlbum: (CatalogAlbum) -> Unit = { album ->
        recordActiveQuery()
        if (catalogOpening == null) {
            catalogOpening = "album:${album.providerId}:${album.providerItemId ?: album.title}"
            scope.launch {
                val id = runCatching { vm.ensureCatalogAlbum(album) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    onOpenAlbum(id)
                } else {
                    vm.showMessage(strings["search.catalog_album_error"])
                }
            }
        }
    }
    val openCatalogArtist: (CatalogArtist) -> Unit = { artist ->
        recordActiveQuery()
        if (catalogOpening == null) {
            catalogOpening = "artist:${artist.providerId}:${artist.providerItemId ?: artist.name}"
            scope.launch {
                val id = runCatching { vm.ensureCatalogArtist(artist) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    onOpenArtist(id)
                } else {
                    vm.showMessage(strings["search.catalog_artist_error"])
                }
            }
        }
    }
    val openCatalogTrack: (CatalogTrackHit) -> Unit = { hit ->
        recordActiveQuery()
        if (catalogOpening == null) {
            catalogOpening = "track:${hit.providerId}:${hit.track.providerId ?: hit.track.title}"
            scope.launch {
                val id = runCatching { vm.materializeCatalogTrack(hit) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    vm.library.value.track(id)?.let { track -> vm.downloadTrackForOffline(track) }
                } else {
                    vm.showMessage(strings["search.catalog_track_error"])
                }
            }
        }
    }
    val openCloudArtist: (CloudSearchArtistDto) -> Unit = openCloudArtist@{ artist ->
        recordActiveQuery()
        if (catalogOpening == null && (artist.id.isNotBlank() || artist.name.isNotBlank())) {
            catalogOpening = "cloud-artist:${artist.id.ifBlank { artist.name }}"
            scope.launch {
                val id = if (artist.id.isNotBlank()) {
                    runCatching { vm.importCloudArtist(artist.id, artist.name) }.getOrNull()
                } else {
                    null
                }
                catalogOpening = null
                if (id != null) {
                    onOpenArtist(id)
                } else {
                    val ext = artist.externalIds
                    val providerId = when {
                        !ext["deezer"].isNullOrBlank() -> "deezer"
                        !ext["itunes"].isNullOrBlank() -> "itunes"
                        !ext["musicbrainz"].isNullOrBlank() -> "musicbrainz"
                        else -> "deezer"
                    }
                    openCatalogArtist(
                        CatalogArtist(
                            providerId = providerId,
                            providerItemId = ext[providerId],
                            name = artist.name,
                            imageUrl = artist.imageUrl,
                        ),
                    )
                }
            }
        }
    }
    val openCloudAlbum: (CloudSearchAlbumDto) -> Unit = openCloudAlbum@{ album ->
        recordActiveQuery()
        val iaId = album.externalIds["archive"]
        if (!album.inArchive && !iaId.isNullOrBlank() && album.externalIds["deezer"].isNullOrBlank() && album.externalIds["itunes"].isNullOrBlank()) {
            onOpenArchive(iaId)
            return@openCloudAlbum
        }
        val artistId = album.artistId
        val albumId = album.resolvedId
        if (catalogOpening == null && !artistId.isNullOrBlank() && albumId.isNotBlank()) {
            catalogOpening = "cloud-album:$albumId"
            scope.launch {
                val id = runCatching { vm.importCloudAlbum(artistId, albumId, album.artistName) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    onOpenAlbum(id)
                } else {
                    val ext = album.externalIds
                    val providerId = when {
                        !ext["deezer"].isNullOrBlank() -> "deezer"
                        !ext["itunes"].isNullOrBlank() -> "itunes"
                        !ext["musicbrainz"].isNullOrBlank() -> "musicbrainz"
                        else -> "deezer"
                    }
                    openCatalogAlbum(
                        CatalogAlbum(
                            providerId = providerId,
                            providerItemId = ext[providerId],
                            title = album.title,
                            artistName = album.artistName,
                            year = album.year,
                            albumType = album.albumType,
                            coverUrl = album.coverUrl,
                            trackCount = album.trackCount.takeIf { it > 0 },
                            genres = album.genres,
                            externalIds = ext,
                        ),
                    )
                }
            }
        }
    }
    val openCloudTrack: (CloudSearchTrackDto) -> Unit = openCloudTrack@{ hit ->
        recordActiveQuery()
        if (!hit.inArchive) {
            val ext = hit.externalIds
            val providerId = when {
                !ext["deezer"].isNullOrBlank() -> "deezer"
                !ext["itunes"].isNullOrBlank() -> "itunes"
                !ext["musicbrainz"].isNullOrBlank() -> "musicbrainz"
                else -> "deezer"
            }
            val providerItemId = ext[providerId]
            openCatalogTrack(
                CatalogTrackHit(
                    providerId = providerId,
                    track = CatalogTrack(
                        title = hit.title,
                        artists = hit.artists,
                        durationMs = hit.durationMs,
                        trackNumber = hit.trackNumber,
                        discNumber = hit.discNumber,
                        isrc = hit.isrc,
                        mbid = ext["musicbrainz"],
                        providerId = providerItemId,
                    ),
                    albumTitle = hit.albumTitle.orEmpty(),
                    albumArtist = hit.artists.firstOrNull().orEmpty(),
                    albumCoverUrl = hit.coverUrl,
                ),
            )
            return@openCloudTrack
        }
        val artistId = hit.artistId
        val trackId = hit.resolvedId
        if (catalogOpening == null && !artistId.isNullOrBlank() && trackId.isNotBlank()) {
            catalogOpening = "cloud-track:$trackId"
            scope.launch {
                val id = runCatching { vm.importCloudTrack(artistId, trackId) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    vm.library.value.track(id)?.let { track -> vm.downloadTrackForOffline(track) }
                } else {
                    vm.showMessage(strings["search.cloud_track_error"])
                }
            }
        }
    }
    val openCatalogAlbumFromHit: (CatalogTrackHit) -> Unit = { hit ->
        openCatalogAlbum(
            CatalogAlbum(
                providerId = hit.providerId,
                providerItemId = hit.albumProviderId,
                title = hit.albumTitle,
                artistName = hit.albumArtist,
                year = hit.year,
                releaseDate = hit.releaseDate,
                albumType = hit.albumType,
                coverUrl = hit.albumCoverUrl,
                externalIds = hit.albumProviderId?.let { id -> mapOf(providerKeyFor(hit.providerId) to id) } ?: emptyMap(),
            ),
        )
    }
    val openPlaylistMenu: (Playlist) -> Unit = { playlist -> overlays.openPlaylistMenu(playlist.id) }
    val openTrackMenu: (Track) -> Unit = { track -> overlays.openTrackMenu(track) }

    val topResult = results.topResult
    val topContextId: String? = when (topResult) {
        is SearchTopResult.TopArtist -> "artist:${topResult.artist.id}"
        is SearchTopResult.TopAlbum -> "album:${topResult.album.id}"
        is SearchTopResult.TopPlaylist ->
            if (topResult.playlist.isLiked) "liked" else "playlist:${topResult.playlist.id}"
        is SearchTopResult.TopSong, null -> null
    }
    val topIsActive = when {
        topResult == null -> false
        topResult is SearchTopResult.TopSong -> currentTrackId == topResult.track.id
        topContextId != null -> activeContextId == topContextId
        else -> false
    }
    val topPlayFabPlaying = topIsActive && playerIsPlaying
    val onTopPlayFabClick: () -> Unit = {
        val top = topResult
        if (top != null) {
            if (topIsActive) vm.togglePlayPause() else playTopResult(top)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base)
            .statusBarsPadding(),
    ) {
        SearchField(
            query = query,
            onQueryChange = { query = it },
            onClear = {
                query = ""
                debouncedQuery = ""
                filter = FILTER_ALL
                focusRequester.requestFocus()
                keyboardController?.show()
            },
            onSearch = {
                debouncedQuery = query
                val trimmed = query.trim()
                if (trimmed.length >= 2) vm.addRecentSearch(trimmed)
                scope.launch { resultsListState.scrollToItem(0) }
                keyboardController?.hide()
            },
            focusRequester = focusRequester,
            onRequestFocus = {
                focusRequester.requestFocus()
                keyboardController?.show()
            },
            modifier = Modifier.padding(horizontal = Gutter, vertical = 8.dp),
        )

        if (showResults) {
            val activeFilter = normalizeFilter(filter)
            // Chips are keyed by stable ids; MuifyChipRow selects by label, so map through the
            // current language's labels and back to the matching id.
            val filterLabels = FilterIds.map { filterLabel(it, strings) }
            MuifyChipRow(
                labels = filterLabels,
                selected = filterLabel(activeFilter, strings),
                onSelectedChange = { selected ->
                    val index = filterLabels.indexOf(selected)
                    filter = if (index >= 0) FilterIds[index] else FILTER_ALL
                    scope.launch { resultsListState.scrollToItem(0) }
                },
                allowDeselect = false,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
            SearchResultsContent(
                results = results,
                filter = activeFilter,
                library = library,
                currentTrackId = currentTrackId,
                playerIsPlaying = playerIsPlaying,
                downloadsByTrack = downloadsByTrack,
                smartByTrack = smartDownloads,
                cloudStateFor = { track -> vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]) },
                cloudProgressFor = { track -> cloudOfflineStates.value[track.id]?.progress },
                cloudRequestFor = { track -> vm.trackCloudRequest(track) },
                archiveState = archiveState,
                cloudSearchState = cloudState,
                catalogState = catalogState,
                catalogOpening = catalogOpening,
                query = activeQuery,
                listState = resultsListState,
                topPlayFabPlaying = topPlayFabPlaying,
                onTopResultClick = openTopResult,
                onTopPlayFabClick = onTopPlayFabClick,
                onOpenTrack = openTrack,
                onTrackMenu = openTrackMenu,
                onDownloadTrack = { track -> vm.downloadTrackForOffline(track) },
                onOpenArtist = openArtist,
                onOpenAlbum = openAlbum,
                onOpenPlaylist = openPlaylist,
                onPlaylistMenu = openPlaylistMenu,
                onOpenArchiveItem = openArchiveItem,
                onOpenCloudAlbum = openCloudAlbum,
                onOpenCloudArtist = openCloudArtist,
                onOpenCloudTrack = openCloudTrack,
                onOpenCatalogAlbum = openCatalogAlbum,
                onOpenCatalogArtist = openCatalogArtist,
                onOpenCatalogTrack = openCatalogTrack,
                onOpenCatalogAlbumFromHit = openCatalogAlbumFromHit,
                onRetryArchive = {
                    archiveStateHolder.value = ArchiveUiState.Loading
                    retryKey += 1
                },
                onRetryCloud = {
                    cloudStateHolder.value = CloudSearchUiState.Loading
                    retryKey += 1
                },
                onRetryCatalog = {
                    catalogStateHolder.value = CatalogUiState.Loading
                    retryKey += 1
                },
                onDiscoverMissingArtists = { names -> vm.queueSearchDiscoveryArtists(names) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        } else {
            SearchIdleContent(
                recentSearches = library.recentSearches,
                listState = idleListState,
                onRecentClick = startSearch,
                onRemoveRecent = { recent -> vm.removeRecentSearch(recent) },
                onClearRecents = { vm.clearRecentSearches() },
                onBrowseClick = startSearch,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search field
// ---------------------------------------------------------------------------------------------

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
    onRequestFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(MuifyRadii.md))
            .background(MuifyColors.Surface)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onRequestFocus,
            )
            .padding(start = 12.dp, end = if (query.isEmpty()) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MuifyColors.TextSecondary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = strings["search.hint"],
                    style = SearchFieldStyle,
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                textStyle = LocalTextStyle.current.merge(SearchFieldStyle),
                singleLine = true,
                cursorBrush = SolidColor(MuifyColors.Green),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        innerTextField()
                    }
                },
            )
        }
        if (query.isNotEmpty()) {
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = strings["search.clear"],
                onClick = onClear,
                tint = MuifyColors.TextSecondary,
                iconSize = 20.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Idle state: recent searches + browse all
// ---------------------------------------------------------------------------------------------

@Composable
private fun SearchIdleContent(
    recentSearches: List<String>,
    listState: LazyListState,
    onRecentClick: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    onBrowseClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        if (recentSearches.isNotEmpty()) {
            item(key = "recent-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Gutter, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings["search.recent.title"],
                        style = MuifyType.RowTitle.copy(fontWeight = FontWeight.Bold),
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    MuifyTextButton(
                        text = strings["search.recent.clear_all"],
                        onClick = onClearRecents,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
            items(
                items = recentSearches,
                key = { recent -> "recent:$recent" },
            ) { recent ->
                RecentSearchRow(
                    query = recent,
                    onClick = { onRecentClick(recent) },
                    onRemove = { onRemoveRecent(recent) },
                )
            }
        }

        item(key = "browse-header") {
            Text(
                text = strings["search.browse.title"],
                style = MuifyType.SectionTitle,
                color = MuifyColors.TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Gutter, end = Gutter, top = 16.dp, bottom = 16.dp)
                    .semantics { heading() },
            )
        }
        itemsIndexed(
            items = BrowseCategories.chunked(2),
            key = { _, row -> "browse:${row.first().id}" },
        ) { _, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Gutter, end = Gutter, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(ShelfGap),
            ) {
                row.forEach { category ->
                    BrowseTile(
                        title = browseCategoryLabel(category.id, strings),
                        color = category.color,
                        onClick = { onBrowseClick(category.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RecentSearchRow(
    query: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(start = Gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.CenterStart) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MuifyColors.TextSecondary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = query,
            style = MuifyType.BodyMedium,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton48(
            icon = Icons.Rounded.Close,
            contentDescription = strings.format("search.recent.remove", query),
            onClick = onRemove,
            tint = MuifyColors.TextSecondary,
            iconSize = 20.dp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Results state
// ---------------------------------------------------------------------------------------------

@Composable
private fun SearchResultsContent(
    results: SearchResults,
    filter: String,
    library: AppData,
    currentTrackId: String?,
    playerIsPlaying: Boolean,
    downloadsByTrack: Map<String, DownloadTask>,
    smartByTrack: Map<String, SmartDownloadState>,
    cloudStateFor: (Track) -> TrackCloudUiState,
    cloudProgressFor: (Track) -> Float?,
    cloudRequestFor: (Track) -> Boolean,
    archiveState: ArchiveUiState,
    cloudSearchState: CloudSearchUiState,
    catalogState: CatalogUiState,
    catalogOpening: String?,
    query: String,
    listState: LazyListState,
    topPlayFabPlaying: Boolean,
    onTopResultClick: (SearchTopResult) -> Unit,
    onTopPlayFabClick: () -> Unit,
    onOpenTrack: (Track) -> Unit,
    onTrackMenu: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit,
    onOpenArchiveItem: (ArchiveSearchItem) -> Unit,
    onOpenCloudAlbum: (CloudSearchAlbumDto) -> Unit,
    onOpenCloudArtist: (CloudSearchArtistDto) -> Unit,
    onOpenCloudTrack: (CloudSearchTrackDto) -> Unit,
    onOpenCatalogAlbum: (CatalogAlbum) -> Unit,
    onOpenCatalogArtist: (CatalogArtist) -> Unit,
    onOpenCatalogTrack: (CatalogTrackHit) -> Unit,
    onOpenCatalogAlbumFromHit: (CatalogTrackHit) -> Unit,
    onRetryArchive: () -> Unit,
    onRetryCloud: () -> Unit,
    onRetryCatalog: () -> Unit,
    onDiscoverMissingArtists: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val cloudResult = (cloudSearchState as? CloudSearchUiState.Success)?.result
    val catalogResult = (catalogState as? CatalogUiState.Success)?.result
    val archiveItems = (archiveState as? ArchiveUiState.Success)?.items.orEmpty()

    val merged = remember(query, results, cloudResult, catalogResult, archiveItems) {
        UnifiedSearchMerger.merge(
            query = query,
            local = results,
            cloud = cloudResult,
            catalog = catalogResult,
            archive = archiveItems,
        )
    }

    LaunchedEffect(merged.missingArchiveArtists) {
        if (merged.missingArchiveArtists.isNotEmpty()) {
            onDiscoverMissingArtists(merged.missingArchiveArtists)
        }
    }

    val anyRemoteLoading =
        cloudSearchState is CloudSearchUiState.Loading ||
            catalogState is CatalogUiState.Loading ||
            archiveState is ArchiveUiState.Loading
    val allRemoteFailed =
        !anyRemoteLoading &&
            cloudSearchState is CloudSearchUiState.Error &&
            catalogState is CatalogUiState.Error &&
            archiveState is ArchiveUiState.Error

    val openUnifiedTrack: (UnifiedTrackItem) -> Unit = { item ->
        when (item) {
            is UnifiedTrackItem.Local -> onOpenTrack(item.track)
            is UnifiedTrackItem.Cloud -> onOpenCloudTrack(item.track)
            is UnifiedTrackItem.Catalog -> onOpenCatalogTrack(item.hit)
        }
    }
    val openUnifiedArtist: (UnifiedArtistItem) -> Unit = { item ->
        when (item) {
            is UnifiedArtistItem.Local -> onOpenArtist(item.artist)
            is UnifiedArtistItem.Cloud -> onOpenCloudArtist(item.artist)
            is UnifiedArtistItem.Catalog -> onOpenCatalogArtist(item.artist)
        }
    }
    val openUnifiedAlbum: (UnifiedAlbumItem) -> Unit = { item ->
        when (item) {
            is UnifiedAlbumItem.Local -> onOpenAlbum(item.album)
            is UnifiedAlbumItem.Cloud -> onOpenCloudAlbum(item.album)
            is UnifiedAlbumItem.Catalog -> onOpenCatalogAlbum(item.album)
            is UnifiedAlbumItem.Archive -> onOpenArchiveItem(item.item)
        }
    }

    if (filter != FILTER_ALL && !anyRemoteLoading) {
        val missingMessage = when (filter) {
            FILTER_SONGS -> if (merged.tracks.isEmpty()) strings["search.no_results.songs"] else null
            FILTER_ARTISTS -> if (merged.artists.isEmpty()) strings["search.no_results.artists"] else null
            FILTER_ALBUMS -> if (merged.albums.isEmpty()) strings["search.no_results.albums"] else null
            FILTER_PLAYLISTS -> if (merged.playlists.isEmpty()) strings["search.no_results.playlists"] else null
            else -> null
        }
        if (missingMessage != null) {
            Box(
                modifier = modifier.padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = missingMessage,
                    style = MuifyType.BodyMedium,
                    color = MuifyColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            return
        }
    }

    val showEmptyState = filter == FILTER_ALL && merged.isEmpty && !anyRemoteLoading

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (anyRemoteLoading || catalogOpening != null) {
            item(key = "unified-status") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Gutter, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MuifyColors.Green,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (catalogOpening != null) strings["search.catalog.opening"] else strings["search.loading"],
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
        }

        val top = merged.topResult
        if (filter == FILTER_ALL && top != null) {
            item(key = "top-result-header") {
                SectionHeader(
                    title = strings["search.section.top_result"],
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                )
            }
            item(key = "top-result-card") {
                UnifiedTopResultCard(
                    top = top,
                    library = library,
                    isPlaying = topPlayFabPlaying && results.topResult != null && topIsLocal(top),
                    onClick = {
                        when (top) {
                            is UnifiedTopItem.TrackTop -> openUnifiedTrack(top.item)
                            is UnifiedTopItem.ArtistTop -> openUnifiedArtist(top.item)
                            is UnifiedTopItem.AlbumTop -> openUnifiedAlbum(top.item)
                            is UnifiedTopItem.PlaylistTop -> onOpenPlaylist(top.playlist)
                        }
                    },
                    onPlayClick = {
                        val localTop = results.topResult
                        if (localTop != null && topIsLocal(top)) {
                            onTopPlayFabClick()
                        } else {
                            when (top) {
                                is UnifiedTopItem.TrackTop -> openUnifiedTrack(top.item)
                                is UnifiedTopItem.ArtistTop -> openUnifiedArtist(top.item)
                                is UnifiedTopItem.AlbumTop -> openUnifiedAlbum(top.item)
                                is UnifiedTopItem.PlaylistTop -> onOpenPlaylist(top.playlist)
                            }
                        }
                    },
                )
            }
        }

        val showSongs = (filter == FILTER_ALL || filter == FILTER_SONGS) && merged.tracks.isNotEmpty()
        if (showSongs) {
            item(key = "songs-header") {
                SectionHeader(
                    title = strings["search.filter.songs"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
            }
            val songSlice = if (filter == FILTER_ALL) merged.tracks.take(MAX_SONG_ROWS) else merged.tracks
            itemsIndexed(
                items = songSlice,
                key = { index, item -> "usong:$index:${item.key}" },
            ) { _, item ->
                when (item) {
                    is UnifiedTrackItem.Local -> {
                        val track = item.track
                        val display = if (track.coverUrl.isNullOrBlank() && !item.coverUrl.isNullOrBlank()) {
                            track.copy(coverUrl = item.coverUrl)
                        } else {
                            track
                        }
                        val isCurrent = currentTrackId == track.id
                        MuifyTrackRow(
                            track = display,
                            onClick = { onOpenTrack(track) },
                            onMoreClick = { onTrackMenu(track) },
                            onDownloadClick = { onDownloadTrack(track) },
                            onLongClick = { onTrackMenu(track) },
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && playerIsPlaying,
                            download = downloadsByTrack[track.id],
                            smartDownload = smartByTrack[track.id],
                            cloudState = cloudStateFor(track),
                            cloudProgress = cloudProgressFor(track),
                            cloudRequest = cloudRequestFor(track),
                        )
                    }
                    is UnifiedTrackItem.Cloud -> {
                        val hit = item.track
                        val display = remember(hit, item.coverUrl) { hit.toDisplayTrack(item.coverUrl) }
                        MuifyTrackRow(
                            track = display,
                            onClick = { onOpenCloudTrack(hit) },
                            onMoreClick = { onOpenCloudTrack(hit) },
                            onLongClick = { onOpenCloudTrack(hit) },
                        )
                    }
                    is UnifiedTrackItem.Catalog -> {
                        val hit = item.hit
                        val display = remember(hit, item.coverUrl) {
                            hit.toDisplayTrack().let { t ->
                                if (t.coverUrl.isNullOrBlank() && !item.coverUrl.isNullOrBlank()) t.copy(coverUrl = item.coverUrl) else t
                            }
                        }
                        MuifyTrackRow(
                            track = display,
                            onClick = { onOpenCatalogTrack(hit) },
                            onMoreClick = { onOpenCatalogAlbumFromHit(hit) },
                            onLongClick = { onOpenCatalogAlbumFromHit(hit) },
                        )
                    }
                }
            }
        }

        val showArtists = (filter == FILTER_ALL || filter == FILTER_ARTISTS) && merged.artists.isNotEmpty()
        if (showArtists) {
            item(key = "artists-header") {
                SectionHeader(
                    title = strings["search.filter.artists"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            if (filter == FILTER_ALL) {
                item(key = "artists-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(merged.artists, key = { it.key }) { item ->
                            UnifiedArtistCard(item = item, size = ShelfCardSize, onClick = { openUnifiedArtist(item) }, strings = strings)
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = merged.artists.chunked(2),
                    key = { _, row -> "artist-row:${row.first().key}" },
                ) { _, row ->
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Gutter, end = Gutter, bottom = 12.dp),
                    ) {
                        val cardSize = minOf(ArchiveCardSize, (maxWidth - ShelfGap) / 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
                            row.forEach { item ->
                                UnifiedArtistCard(item = item, size = cardSize, onClick = { openUnifiedArtist(item) }, strings = strings)
                            }
                        }
                    }
                }
            }
        }

        val showAlbums = (filter == FILTER_ALL || filter == FILTER_ALBUMS) && merged.albums.isNotEmpty()
        if (showAlbums) {
            item(key = "albums-header") {
                SectionHeader(
                    title = strings["search.filter.albums"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            if (filter == FILTER_ALL) {
                item(key = "albums-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(merged.albums, key = { it.key }) { item ->
                            UnifiedAlbumCard(item = item, size = ShelfCardSize, onClick = { openUnifiedAlbum(item) }, strings = strings)
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = merged.albums.chunked(2),
                    key = { _, row -> "album-row:${row.first().key}" },
                ) { _, row ->
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Gutter, end = Gutter, bottom = 12.dp),
                    ) {
                        val cardSize = minOf(ArchiveCardSize, (maxWidth - ShelfGap) / 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
                            row.forEach { item ->
                                UnifiedAlbumCard(item = item, size = cardSize, onClick = { openUnifiedAlbum(item) }, strings = strings)
                            }
                        }
                    }
                }
            }
        }

        if ((filter == FILTER_ALL || filter == FILTER_PLAYLISTS) && merged.playlists.isNotEmpty()) {
            playlistsSection(
                playlists = merged.playlists,
                library = library,
                onOpenPlaylist = onOpenPlaylist,
                onPlaylistMenu = onPlaylistMenu,
                strings = strings,
            )
        }

        if (showEmptyState) {
            if (allRemoteFailed) {
                item(key = "error-state") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Gutter, vertical = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MuifyColors.Warning,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = strings["search.error"],
                            style = MuifyType.BodySmall,
                            color = MuifyColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        MuifyTextButton(
                            text = strings["common.retry"],
                            onClick = {
                                onRetryCloud()
                                onRetryCatalog()
                                onRetryArchive()
                            },
                            color = MuifyColors.Green,
                        )
                    }
                }
            } else {
                item(key = "empty-state") {
                    EmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = strings.format("search.empty.title", query),
                        subtitle = strings["search.empty.subtitle"],
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
        }
    }
}

private fun topIsLocal(top: UnifiedTopItem): Boolean = when (top) {
    is UnifiedTopItem.TrackTop -> top.item is UnifiedTrackItem.Local
    is UnifiedTopItem.ArtistTop -> top.item is UnifiedArtistItem.Local
    is UnifiedTopItem.AlbumTop -> top.item is UnifiedAlbumItem.Local
    is UnifiedTopItem.PlaylistTop -> true
}

@Composable
private fun UnifiedArtistCard(
    item: UnifiedArtistItem,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    strings: AppStrings,
) {
    val name = when (item) {
        is UnifiedArtistItem.Local -> item.artist.name
        is UnifiedArtistItem.Cloud -> item.artist.name
        is UnifiedArtistItem.Catalog -> item.artist.name
    }
    val localPath = (item as? UnifiedArtistItem.Local)?.artist?.takeIf { it.coverIsLocal }?.coverUrl
    val remoteUrl = if (localPath != null) null else item.imageUrl
    CoverCard(
        title = name,
        subtitle = strings["common.artist"],
        onClick = onClick,
        size = size,
        circularArt = true,
        artwork = {
            CoverArt(
                coverUrl = remoteUrl,
                localPath = localPath,
                contentDescription = name,
                modifier = Modifier.fillMaxSize(),
                shape = CircleShape,
                seed = item.key,
                fallbackIcon = Icons.Rounded.Person,
                iconSize = 40.dp,
            )
        },
    )
}

@Composable
private fun UnifiedAlbumCard(
    item: UnifiedAlbumItem,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    strings: AppStrings,
) {
    val title = when (item) {
        is UnifiedAlbumItem.Local -> item.album.title
        is UnifiedAlbumItem.Cloud -> item.album.title
        is UnifiedAlbumItem.Catalog -> item.album.title
        is UnifiedAlbumItem.Archive -> item.item.title
    }
    val artist = when (item) {
        is UnifiedAlbumItem.Local -> item.album.artistLine
        is UnifiedAlbumItem.Cloud -> item.album.artistName
        is UnifiedAlbumItem.Catalog -> item.album.artistName
        is UnifiedAlbumItem.Archive -> item.item.creator
    }
    val subtitle = listOfNotNull(
        artist.takeIf { it.isNotBlank() },
        item.year?.toString(),
    ).joinToString(" • ").ifBlank { strings["common.album"] }
    val localPath = (item as? UnifiedAlbumItem.Local)?.album?.takeIf { it.coverIsLocal }?.coverUrl
    val remoteUrl = if (localPath != null) null else item.coverUrl
    CoverCard(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        size = size,
        artwork = {
            CoverArt(
                coverUrl = remoteUrl,
                localPath = localPath,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 8.dp,
                seed = item.key,
                fallbackIcon = Icons.Rounded.Album,
                iconSize = 36.dp,
            )
        },
    )
}

private fun LazyListScope.playlistsSection(
    playlists: List<Playlist>,
    library: AppData,
    onOpenPlaylist: (Playlist) -> Unit,
    onPlaylistMenu: (Playlist) -> Unit,
    strings: AppStrings,
) {
    item(key = "playlists-header") {
        SectionHeader(
            title = strings["search.filter.playlists"],
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
    }
    item(key = "playlists-shelf") {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(ShelfGap),
        ) {
            items(playlists, key = { playlist -> playlist.id }) { playlist ->
                CoverCard(
                    title = playlistDisplayName(playlist, strings),
                    subtitle = strings.format("search.card.playlist", playlist.owner.ifBlank { strings["common.you"] }),
                    onClick = { onOpenPlaylist(playlist) },
                    onLongClick = { onPlaylistMenu(playlist) },
                    size = ShelfCardSize,
                    artwork = {
                        PlaylistCover(
                            playlist = playlist,
                            tracks = library.tracksFor(playlist),
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 8.dp,
                        )
                    },
                )
            }
        }
    }
}

private fun providerKeyFor(providerId: String): String = when (providerId) {
    "deezer_metadata", "deezer" -> "deezer"
    "itunes_metadata", "itunes" -> "itunes"
    "musicbrainz" -> "musicbrainz"
    else -> providerId
}

private fun CloudSearchTrackDto.toDisplayTrack(resolvedCoverUrl: String?): Track {
    val artistRefs = artists.map { it.trim() }.filter { it.isNotBlank() }
        .map { ArtistRef(stableId("ar", it.lowercase(Locale.ROOT)), it) }
    return Track(
        id = "cloud:$resolvedId",
        title = title,
        artists = artistRefs,
        albumTitle = albumTitle.orEmpty(),
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        coverUrl = resolvedCoverUrl ?: coverUrl,
        source = SourceKind.CLOUD,
        isrc = isrc,
        cloudTrackId = resolvedId,
        cloudArtistId = artistId,
        cloudAlbumId = albumId,
    )
}

private fun CatalogTrackHit.toDisplayTrack(): Track {
    val artistNames = track.artists.map { it.trim() }.filter { it.isNotBlank() }
        .ifEmpty { listOf(albumArtist.trim()).filter { it.isNotBlank() } }
    val artists = artistNames.map { ArtistRef(stableId("ar", it.lowercase(Locale.ROOT)), it) }
    return Track(
        id = "catalog:$providerId:${track.providerId ?: track.title}",
        title = track.title,
        artists = artists,
        albumTitle = albumTitle,
        durationMs = track.durationMs,
        trackNumber = track.trackNumber,
        discNumber = track.discNumber,
        explicit = track.explicit,
        coverUrl = albumCoverUrl,
        source = SourceKind.CATALOG,
        year = year,
        releaseDate = releaseDate,
        albumType = albumType,
        isrc = track.isrc,
        mbid = track.mbid,
    )
}

// ---------------------------------------------------------------------------------------------
// Top result card
// ---------------------------------------------------------------------------------------------

@Composable
private fun UnifiedTopResultCard(
    top: UnifiedTopItem,
    library: AppData,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val (title, label) = when (top) {
        is UnifiedTopItem.TrackTop -> when (val item = top.item) {
            is UnifiedTrackItem.Local -> item.track.title to strings.format("search.card.song", item.track.artistLine)
            is UnifiedTrackItem.Cloud -> item.track.title to strings.format("search.card.song", item.track.artists.joinToString(", "))
            is UnifiedTrackItem.Catalog -> item.hit.track.title to strings.format(
                "search.card.song",
                item.hit.track.artists.joinToString(", ").ifBlank { item.hit.albumArtist },
            )
        }
        is UnifiedTopItem.ArtistTop -> when (val item = top.item) {
            is UnifiedArtistItem.Local -> item.artist.name to strings["common.artist"]
            is UnifiedArtistItem.Cloud -> item.artist.name to strings["common.artist"]
            is UnifiedArtistItem.Catalog -> item.artist.name to strings["common.artist"]
        }
        is UnifiedTopItem.AlbumTop -> when (val item = top.item) {
            is UnifiedAlbumItem.Local -> item.album.title to strings.format("search.card.album", item.album.artistLine)
            is UnifiedAlbumItem.Cloud -> item.album.title to strings.format("search.card.album", item.album.artistName)
            is UnifiedAlbumItem.Catalog -> item.album.title to strings.format("search.card.album", item.album.artistName)
            is UnifiedAlbumItem.Archive -> item.item.title to strings.format("search.card.album", item.item.creator)
        }
        is UnifiedTopItem.PlaylistTop -> playlistDisplayName(top.playlist, strings) to strings.format(
            "search.card.playlist",
            top.playlist.owner.ifBlank { strings["common.you"] },
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter)
            .clip(CoverCorner)
            .background(MuifyColors.Card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val artModifier = Modifier.size(88.dp)
        when (top) {
            is UnifiedTopItem.TrackTop -> {
                val localPath = (top.item as? UnifiedTrackItem.Local)?.track?.localCoverPath
                val remoteUrl = if (localPath != null) null else top.item.coverUrl
                CoverArt(
                    coverUrl = remoteUrl,
                    localPath = localPath,
                    contentDescription = title,
                    modifier = artModifier,
                    cornerRadius = 4.dp,
                    seed = top.item.key,
                    iconSize = 30.dp,
                )
            }
            is UnifiedTopItem.ArtistTop -> {
                val localPath = (top.item as? UnifiedArtistItem.Local)?.artist?.takeIf { it.coverIsLocal }?.coverUrl
                val remoteUrl = if (localPath != null) null else top.item.imageUrl
                CoverArt(
                    coverUrl = remoteUrl,
                    localPath = localPath,
                    contentDescription = title,
                    modifier = artModifier,
                    shape = CircleShape,
                    seed = top.item.key,
                    fallbackIcon = Icons.Rounded.Person,
                    iconSize = 34.dp,
                )
            }
            is UnifiedTopItem.AlbumTop -> {
                val localPath = (top.item as? UnifiedAlbumItem.Local)?.album?.takeIf { it.coverIsLocal }?.coverUrl
                val remoteUrl = if (localPath != null) null else top.item.coverUrl
                CoverArt(
                    coverUrl = remoteUrl,
                    localPath = localPath,
                    contentDescription = title,
                    modifier = artModifier,
                    cornerRadius = 4.dp,
                    seed = top.item.key,
                    fallbackIcon = Icons.Rounded.Album,
                    iconSize = 34.dp,
                )
            }
            is UnifiedTopItem.PlaylistTop -> PlaylistCover(
                playlist = top.playlist,
                tracks = library.tracksFor(top.playlist),
                modifier = artModifier,
                cornerRadius = 4.dp,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MuifyType.ScreenTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        PlayFab(
            size = 48.dp,
            isPlaying = isPlaying,
            onClick = onPlayClick,
            contentDescription = if (isPlaying) {
                strings.format("search.top.pause", title)
            } else {
                strings.format("search.top.play", title)
            },
        )
    }
}
