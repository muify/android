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

    // Internet Archive lookup, keyed on the settled query and an explicit retry counter.
    LaunchedEffect(debouncedQuery, retryKey) {
        val trimmed = debouncedQuery.trim()
        if (trimmed.length < 2) {
            archiveStateHolder.value = ArchiveUiState.Idle
            return@LaunchedEffect
        }
        archiveStateHolder.value = ArchiveUiState.Loading
        archiveStateHolder.value = try {
            ArchiveUiState.Success(vm.searchArchive(trimmed).take(MAX_ARCHIVE_RESULTS))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            ArchiveUiState.Error(error.message ?: strings["search.archive_error"])
        }
    }

    // Public Muify Cloud Archive metadata lookup (always available to members).
    LaunchedEffect(debouncedQuery, retryKey) {
        val trimmed = debouncedQuery.trim()
        if (trimmed.length < 2) {
            cloudStateHolder.value = CloudSearchUiState.Idle
            return@LaunchedEffect
        }
        cloudStateHolder.value = CloudSearchUiState.Loading
        cloudStateHolder.value = try {
            CloudSearchUiState.Success(vm.searchCloudArchive(trimmed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            CloudSearchUiState.Error(error.message ?: strings["search.cloud_error"])
        }
    }

    // Open catalog lookup (Deezer / iTunes / MusicBrainz) for complete remote search results.
    LaunchedEffect(debouncedQuery, retryKey) {
        val trimmed = debouncedQuery.trim()
        if (trimmed.length < 2) {
            catalogStateHolder.value = CatalogUiState.Idle
            return@LaunchedEffect
        }
        catalogStateHolder.value = CatalogUiState.Loading
        catalogStateHolder.value = try {
            CatalogUiState.Success(vm.searchCatalog(trimmed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            CatalogUiState.Error(error.message ?: strings["search.catalog_error"])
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
    val openCloudArtist: (CloudSearchArtistDto) -> Unit = { artist ->
        recordActiveQuery()
        if (catalogOpening == null && artist.id.isNotBlank()) {
            catalogOpening = "cloud-artist:${artist.id}"
            scope.launch {
                val id = runCatching { vm.importCloudArtist(artist.id) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    onOpenArtist(id)
                } else {
                    vm.showMessage(strings["search.cloud_artist_error"])
                }
            }
        }
    }
    val openCloudAlbum: (CloudSearchAlbumDto) -> Unit = { album ->
        recordActiveQuery()
        val artistId = album.artistId
        val albumId = album.resolvedId
        if (catalogOpening == null && !artistId.isNullOrBlank() && albumId.isNotBlank()) {
            catalogOpening = "cloud-album:$albumId"
            scope.launch {
                val id = runCatching { vm.importCloudAlbum(artistId, albumId) }.getOrNull()
                catalogOpening = null
                if (id != null) {
                    onOpenAlbum(id)
                } else {
                    vm.showMessage(strings["search.cloud_album_error"])
                }
            }
        }
    }
    val openCloudTrack: (CloudSearchTrackDto) -> Unit = { hit ->
        recordActiveQuery()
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
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val cloudResult = (cloudSearchState as? CloudSearchUiState.Success)?.result
    val cloudAlbums = remember(cloudResult, library.albumProfiles) {
        cloudResult?.albums.orEmpty().filterNot { album ->
            val aid = album.resolvedId
            library.albumProfiles.values.any { it.cloudAlbumId == aid }
        }
    }
    val cloudArtists = remember(cloudResult, library.artistProfiles) {
        cloudResult?.artists.orEmpty().filterNot { artist ->
            library.artistProfiles.values.any { it.cloudArtistId == artist.id }
        }
    }
    val cloudTracks = remember(cloudResult, library.tracks) {
        cloudResult?.tracks.orEmpty().filterNot { track ->
            val tid = track.resolvedId
            library.tracks.any { it.cloudTrackId == tid }
        }
    }
    val cloudLoading = cloudSearchState is CloudSearchUiState.Loading
    val catalogResult = (catalogState as? CatalogUiState.Success)?.result
    val catalogAlbums = remember(catalogResult, library.albums) {
        catalogResult?.albums.orEmpty().filterNot { album ->
            val primary = album.artistName.substringBefore(',').trim().ifBlank { album.artistName }
            val id = AlbumIdentity.canonicalId(album.title, primary)
            library.albums.any { it.id == id }
        }
    }
    val catalogArtists = remember(catalogResult, library.artists, library.artistProfiles) {
        catalogResult?.artists.orEmpty().filterNot { artist ->
            val id = stableId("ar", artist.name.trim().lowercase(Locale.ROOT))
            library.artists.any { it.id == id } || library.artistProfiles.containsKey(id)
        }
    }
    val catalogTracks = remember(catalogResult, library.tracks) {
        catalogResult?.tracks.orEmpty().filterNot { hit ->
            val title = AlbumIdentity.normalize(hit.track.title)
            val artist = AlbumIdentity.normalize(hit.track.artists.firstOrNull() ?: hit.albumArtist)
            library.tracks.any { track ->
                AlbumIdentity.normalize(track.title) == title &&
                    AlbumIdentity.normalize(track.artists.firstOrNull()?.name) == artist
            }
        }
    }
    val catalogLoading = catalogState is CatalogUiState.Loading
    if (filter != FILTER_ALL) {
        val missingMessage = when (filter) {
            FILTER_SONGS -> if (results.tracks.isEmpty() && cloudTracks.isEmpty() && catalogTracks.isEmpty() && !cloudLoading && !catalogLoading) {
                strings["search.no_results.songs"]
            } else {
                null
            }
            FILTER_ARTISTS -> if (results.artists.isEmpty() && cloudArtists.isEmpty() && catalogArtists.isEmpty() && !cloudLoading && !catalogLoading) {
                strings["search.no_results.artists"]
            } else {
                null
            }
            FILTER_ALBUMS -> if (results.albums.isEmpty() && cloudAlbums.isEmpty() && catalogAlbums.isEmpty() && !cloudLoading && !catalogLoading) {
                strings["search.no_results.albums"]
            } else {
                null
            }
            FILTER_PLAYLISTS -> if (results.playlists.isEmpty()) {
                strings["search.no_results.playlists"]
            } else {
                null
            }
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

    val archiveReadyEmpty = when (val archive = archiveState) {
        ArchiveUiState.Idle -> true
        is ArchiveUiState.Success -> archive.items.isEmpty()
        else -> false
    }
    val cloudReadyEmpty = when (cloudSearchState) {
        CloudSearchUiState.Idle -> true
        is CloudSearchUiState.Success -> cloudAlbums.isEmpty() && cloudArtists.isEmpty() && cloudTracks.isEmpty()
        else -> false
    }
    val catalogReadyEmpty = when (catalogState) {
        CatalogUiState.Idle -> true
        is CatalogUiState.Success -> catalogAlbums.isEmpty() && catalogArtists.isEmpty() && catalogTracks.isEmpty()
        else -> false
    }
    val showEmptyState = filter == FILTER_ALL && results.isEmpty && archiveReadyEmpty && cloudReadyEmpty && catalogReadyEmpty

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        val top = results.topResult
        if (filter == FILTER_ALL && top != null) {
            topResultSection(
                top = top,
                library = library,
                isPlaying = topPlayFabPlaying,
                onClick = { onTopResultClick(top) },
                onPlayClick = onTopPlayFabClick,
                strings = strings,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_SONGS) && results.tracks.isNotEmpty()) {
            songsSection(
                tracks = results.tracks,
                currentTrackId = currentTrackId,
                playerIsPlaying = playerIsPlaying,
                downloadsByTrack = downloadsByTrack,
                smartByTrack = smartByTrack,
                cloudStateFor = cloudStateFor,
                cloudProgressFor = cloudProgressFor,
                cloudRequestFor = cloudRequestFor,
                onOpenTrack = onOpenTrack,
                onTrackMenu = onTrackMenu,
                onDownloadTrack = onDownloadTrack,
                strings = strings,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_ARTISTS) && results.artists.isNotEmpty()) {
            artistsSection(
                artists = results.artists,
                onOpenArtist = onOpenArtist,
                strings = strings,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_ALBUMS) && results.albums.isNotEmpty()) {
            albumsSection(
                albums = results.albums,
                onOpenAlbum = onOpenAlbum,
                strings = strings,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_PLAYLISTS) && results.playlists.isNotEmpty()) {
            playlistsSection(
                playlists = results.playlists,
                library = library,
                onOpenPlaylist = onOpenPlaylist,
                onPlaylistMenu = onPlaylistMenu,
                strings = strings,
            )
        }

        if (filter == FILTER_ALL || filter == FILTER_SONGS || filter == FILTER_ARTISTS || filter == FILTER_ALBUMS) {
            cloudArchiveSection(
                cloudState = cloudSearchState,
                cloudAlbums = cloudAlbums,
                cloudArtists = cloudArtists,
                cloudTracks = cloudTracks,
                filter = filter,
                catalogOpening = catalogOpening,
                onOpenCloudAlbum = onOpenCloudAlbum,
                onOpenCloudArtist = onOpenCloudArtist,
                onOpenCloudTrack = onOpenCloudTrack,
                onRetryCloud = onRetryCloud,
                strings = strings,
            )
        }

        if (filter == FILTER_ALL || filter == FILTER_SONGS || filter == FILTER_ARTISTS || filter == FILTER_ALBUMS) {
            catalogSection(
                catalogState = catalogState,
                catalogAlbums = catalogAlbums,
                catalogArtists = catalogArtists,
                catalogTracks = catalogTracks,
                filter = filter,
                catalogOpening = catalogOpening,
                onOpenCatalogAlbum = onOpenCatalogAlbum,
                onOpenCatalogArtist = onOpenCatalogArtist,
                onOpenCatalogTrack = onOpenCatalogTrack,
                onOpenCatalogAlbumFromHit = onOpenCatalogAlbumFromHit,
                onRetryCatalog = onRetryCatalog,
                strings = strings,
            )
        }

        if (filter == FILTER_ALL) {
            archiveSection(
                archiveState = archiveState,
                onOpenArchiveItem = onOpenArchiveItem,
                onRetryArchive = onRetryArchive,
                strings = strings,
            )
        }

        if (showEmptyState) {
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

private fun LazyListScope.topResultSection(
    top: SearchTopResult,
    library: AppData,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    strings: AppStrings,
) {
    item(key = "top-result-header") {
        SectionHeader(
            title = strings["search.section.top_result"],
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
    }
    item(key = "top-result-card") {
        TopResultCard(
            top = top,
            library = library,
            isPlaying = isPlaying,
            onClick = onClick,
            onPlayClick = onPlayClick,
        )
    }
}

private fun LazyListScope.songsSection(
    tracks: List<Track>,
    currentTrackId: String?,
    playerIsPlaying: Boolean,
    downloadsByTrack: Map<String, DownloadTask>,
    smartByTrack: Map<String, SmartDownloadState>,
    cloudStateFor: (Track) -> TrackCloudUiState,
    cloudProgressFor: (Track) -> Float?,
    cloudRequestFor: (Track) -> Boolean,
    onOpenTrack: (Track) -> Unit,
    onTrackMenu: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
    strings: AppStrings,
) {
    item(key = "songs-header") {
        SectionHeader(
            title = strings["search.filter.songs"],
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
    }
    itemsIndexed(
        items = tracks.take(MAX_SONG_ROWS),
        key = { index, track -> "song:$index:${track.id}" },
    ) { _, track ->
        val isCurrent = currentTrackId == track.id
        MuifyTrackRow(
            track = track,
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
}

private fun LazyListScope.artistsSection(
    artists: List<Artist>,
    onOpenArtist: (Artist) -> Unit,
    strings: AppStrings,
) {
    item(key = "artists-header") {
        SectionHeader(
            title = strings["search.filter.artists"],
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
    }
    item(key = "artists-shelf") {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(ShelfGap),
        ) {
            items(artists, key = { artist -> artist.id }) { artist ->
                CoverCard(
                    title = artist.name,
                    subtitle = strings["common.artist"],
                    onClick = { onOpenArtist(artist) },
                    size = ShelfCardSize,
                    circularArt = true,
                    artwork = {
                        CoverArt(
                            coverUrl = if (artist.coverIsLocal) null else artist.coverUrl,
                            localPath = if (artist.coverIsLocal) artist.coverUrl else null,
                            contentDescription = artist.name,
                            modifier = Modifier.fillMaxSize(),
                            shape = CircleShape,
                            seed = artist.id,
                            fallbackIcon = Icons.Rounded.Person,
                            iconSize = 40.dp,
                        )
                    },
                )
            }
        }
    }
}

private fun LazyListScope.albumsSection(
    albums: List<Album>,
    onOpenAlbum: (Album) -> Unit,
    strings: AppStrings,
) {
    item(key = "albums-header") {
        SectionHeader(
            title = strings["search.filter.albums"],
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
    }
    item(key = "albums-shelf") {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(ShelfGap),
        ) {
            items(albums, key = { album -> album.id }) { album ->
                CoverCard(
                    title = album.title,
                    subtitle = strings.format("search.card.album", album.artistLine),
                    onClick = { onOpenAlbum(album) },
                    size = ShelfCardSize,
                    artwork = {
                        CoverArt(
                            coverUrl = if (album.coverIsLocal) null else album.coverUrl,
                            localPath = if (album.coverIsLocal) album.coverUrl else null,
                            contentDescription = album.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 8.dp,
                            seed = album.id,
                            fallbackIcon = Icons.Rounded.Album,
                            iconSize = 36.dp,
                        )
                    },
                )
            }
        }
    }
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

private fun LazyListScope.cloudArchiveSection(
    cloudState: CloudSearchUiState,
    cloudAlbums: List<CloudSearchAlbumDto>,
    cloudArtists: List<CloudSearchArtistDto>,
    cloudTracks: List<CloudSearchTrackDto>,
    filter: String,
    catalogOpening: String?,
    onOpenCloudAlbum: (CloudSearchAlbumDto) -> Unit,
    onOpenCloudArtist: (CloudSearchArtistDto) -> Unit,
    onOpenCloudTrack: (CloudSearchTrackDto) -> Unit,
    onRetryCloud: () -> Unit,
    strings: AppStrings,
) {
    when (cloudState) {
        CloudSearchUiState.Idle -> Unit
        CloudSearchUiState.Loading -> {
            item(key = "cloud-header") {
                SectionHeader(
                    title = strings["search.section.cloud"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "cloud-loading") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Gutter, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MuifyColors.Green,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = strings["search.cloud.loading"],
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
        }
        is CloudSearchUiState.Error -> {
            item(key = "cloud-header") {
                SectionHeader(
                    title = strings["search.section.cloud"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
            }
            item(key = "cloud-error") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Gutter, end = 8.dp, bottom = 8.dp),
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
                        text = cloudState.message.ifBlank { strings["search.cloud_error"] },
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    MuifyTextButton(
                        text = strings["common.retry"],
                        onClick = onRetryCloud,
                        color = MuifyColors.Green,
                    )
                }
            }
        }
        is CloudSearchUiState.Success -> {
            val showTracks = (filter == FILTER_ALL || filter == FILTER_SONGS) && cloudTracks.isNotEmpty()
            val showAlbums = (filter == FILTER_ALL || filter == FILTER_ALBUMS) && cloudAlbums.isNotEmpty()
            val showArtists = (filter == FILTER_ALL || filter == FILTER_ARTISTS) && cloudArtists.isNotEmpty()
            if (!showTracks && !showAlbums && !showArtists) return
            if (catalogOpening?.startsWith("cloud-") == true) {
                item(key = "cloud-opening") { CatalogOpeningRow() }
            }
            if (showTracks) {
                item(key = "cloud-songs-header") {
                    SectionHeader(
                        title = strings["search.section.cloud_songs"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(
                    items = cloudTracks.take(MAX_SONG_ROWS),
                    key = { index, hit -> "cloud-song:$index:${hit.resolvedId}" },
                ) { _, hit ->
                    val display = remember(hit) {
                        val artistRefs = hit.artists.map { it.trim() }.filter { it.isNotBlank() }
                            .map { ArtistRef(stableId("ar", it.lowercase(Locale.ROOT)), it) }
                        Track(
                            id = "cloud:${hit.resolvedId}",
                            title = hit.title,
                            artists = artistRefs,
                            albumTitle = hit.albumTitle.orEmpty(),
                            durationMs = hit.durationMs,
                            trackNumber = hit.trackNumber,
                            discNumber = hit.discNumber,
                            source = SourceKind.CLOUD,
                            isrc = hit.isrc,
                            cloudTrackId = hit.resolvedId,
                            cloudArtistId = hit.artistId,
                            cloudAlbumId = hit.albumId,
                        )
                    }
                    MuifyTrackRow(
                        track = display,
                        onClick = { onOpenCloudTrack(hit) },
                        onMoreClick = { onOpenCloudTrack(hit) },
                        onLongClick = { onOpenCloudTrack(hit) },
                    )
                }
            }
            if (showAlbums) {
                item(key = "cloud-albums-header") {
                    SectionHeader(
                        title = strings["search.section.cloud_albums"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                item(key = "cloud-albums-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(
                            items = cloudAlbums,
                            key = { album -> "cloud-album:${album.resolvedId}" },
                        ) { album ->
                            CoverCard(
                                title = album.title,
                                subtitle = listOfNotNull(
                                    strings["common.album"],
                                    album.artistName.takeIf { it.isNotBlank() },
                                    album.year?.toString(),
                                ).joinToString(" • "),
                                onClick = { onOpenCloudAlbum(album) },
                                size = ShelfCardSize,
                                artwork = {
                                    CoverArt(
                                        coverUrl = album.coverUrl,
                                        contentDescription = album.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 8.dp,
                                        seed = album.resolvedId.ifBlank { album.title },
                                        fallbackIcon = Icons.Rounded.Album,
                                        iconSize = 36.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            if (showArtists) {
                item(key = "cloud-artists-header") {
                    SectionHeader(
                        title = strings["search.section.cloud_artists"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                item(key = "cloud-artists-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(
                            items = cloudArtists,
                            key = { artist -> "cloud-artist:${artist.id}" },
                        ) { artist ->
                            CoverCard(
                                title = artist.name,
                                subtitle = strings["common.artist"],
                                onClick = { onOpenCloudArtist(artist) },
                                size = ShelfCardSize,
                                circularArt = true,
                                artwork = {
                                    CoverArt(
                                        coverUrl = artist.imageUrl,
                                        contentDescription = artist.name,
                                        modifier = Modifier.fillMaxSize(),
                                        shape = CircleShape,
                                        seed = artist.id.ifBlank { artist.name },
                                        fallbackIcon = Icons.Rounded.Person,
                                        iconSize = 40.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.catalogSection(
    catalogState: CatalogUiState,
    catalogAlbums: List<CatalogAlbum>,
    catalogArtists: List<CatalogArtist>,
    catalogTracks: List<CatalogTrackHit>,
    filter: String,
    catalogOpening: String?,
    onOpenCatalogAlbum: (CatalogAlbum) -> Unit,
    onOpenCatalogArtist: (CatalogArtist) -> Unit,
    onOpenCatalogTrack: (CatalogTrackHit) -> Unit,
    onOpenCatalogAlbumFromHit: (CatalogTrackHit) -> Unit,
    onRetryCatalog: () -> Unit,
    strings: AppStrings,
) {
    when (catalogState) {
        CatalogUiState.Idle -> Unit
        CatalogUiState.Loading -> {
            item(key = "catalog-header") {
                SectionHeader(
                    title = strings["search.section.catalog"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "catalog-loading") { CatalogLoadingRow() }
        }
        is CatalogUiState.Error -> {
            item(key = "catalog-header") {
                SectionHeader(
                    title = strings["search.section.catalog"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
            }
            item(key = "catalog-error") { CatalogErrorRow(onRetry = onRetryCatalog) }
        }
        is CatalogUiState.Success -> {
            val showAlbums = (filter == FILTER_ALL || filter == FILTER_ALBUMS) && catalogAlbums.isNotEmpty()
            val showArtists = (filter == FILTER_ALL || filter == FILTER_ARTISTS) && catalogArtists.isNotEmpty()
            val showTracks = (filter == FILTER_ALL || filter == FILTER_SONGS) && catalogTracks.isNotEmpty()
            if (!showAlbums && !showArtists && !showTracks && catalogOpening == null) return
            if (catalogOpening != null) {
                item(key = "catalog-opening") { CatalogOpeningRow() }
            }
            if (showTracks) {
                item(key = "catalog-songs-header") {
                    SectionHeader(
                        title = strings["search.section.catalog_songs"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(
                    items = catalogTracks.take(MAX_SONG_ROWS),
                    key = { index, hit -> "catalog-song:$index:${hit.providerId}:${hit.track.providerId ?: hit.track.title}" },
                ) { _, hit ->
                    val display = remember(hit) { hit.toDisplayTrack() }
                    MuifyTrackRow(
                        track = display,
                        onClick = { onOpenCatalogTrack(hit) },
                        onMoreClick = { onOpenCatalogAlbumFromHit(hit) },
                        onLongClick = { onOpenCatalogAlbumFromHit(hit) },
                    )
                }
            }
            if (showAlbums) {
                item(key = "catalog-albums-header") {
                    SectionHeader(
                        title = strings["search.section.catalog_albums"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                item(key = "catalog-albums-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(
                            items = catalogAlbums,
                            key = { album -> "cat-album:${album.providerId}:${album.providerItemId ?: album.title}" },
                        ) { album ->
                            CoverCard(
                                title = album.title,
                                subtitle = listOfNotNull(
                                    strings["common.album"],
                                    album.artistName.takeIf { it.isNotBlank() },
                                    album.year?.toString(),
                                ).joinToString(" • "),
                                onClick = { onOpenCatalogAlbum(album) },
                                size = ShelfCardSize,
                                artwork = {
                                    CoverArt(
                                        coverUrl = album.coverUrl,
                                        contentDescription = album.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 8.dp,
                                        seed = album.providerItemId ?: album.title,
                                        fallbackIcon = Icons.Rounded.Album,
                                        iconSize = 36.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            if (showArtists) {
                item(key = "catalog-artists-header") {
                    SectionHeader(
                        title = strings["search.section.catalog_artists"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                item(key = "catalog-artists-shelf") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = Gutter),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                    ) {
                        items(
                            items = catalogArtists,
                            key = { artist -> "cat-artist:${artist.providerId}:${artist.providerItemId ?: artist.name}" },
                        ) { artist ->
                            CoverCard(
                                title = artist.name,
                                subtitle = strings["common.artist"],
                                onClick = { onOpenCatalogArtist(artist) },
                                size = ShelfCardSize,
                                circularArt = true,
                                artwork = {
                                    CoverArt(
                                        coverUrl = artist.imageUrl,
                                        contentDescription = artist.name,
                                        modifier = Modifier.fillMaxSize(),
                                        shape = CircleShape,
                                        seed = artist.providerItemId ?: artist.name,
                                        fallbackIcon = Icons.Rounded.Person,
                                        iconSize = 40.dp,
                                    )
                                },
                            )
                        }
                    }
                }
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

private fun LazyListScope.archiveSection(
    archiveState: ArchiveUiState,
    onOpenArchiveItem: (ArchiveSearchItem) -> Unit,
    onRetryArchive: () -> Unit,
    strings: AppStrings,
) {
    when (archiveState) {
        ArchiveUiState.Idle -> Unit
        ArchiveUiState.Loading -> {
            item(key = "archive-header") {
                SectionHeader(
                    title = strings["search.section.archive"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "archive-loading") { ArchiveLoadingRow() }
        }
        is ArchiveUiState.Error -> {
            item(key = "archive-header") {
                SectionHeader(
                    title = strings["search.section.archive"],
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
            }
            item(key = "archive-error") { ArchiveErrorRow(onRetry = onRetryArchive) }
        }
        is ArchiveUiState.Success -> {
            val archiveItems = archiveState.items
            if (archiveItems.isNotEmpty()) {
                item(key = "archive-header") {
                    SectionHeader(
                        title = strings["search.section.archive"],
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(
                    items = archiveItems.chunked(2),
                    key = { _, row -> "archive-row:${row.first().identifier}" },
                ) { _, row ->
                    ArchiveGridRow(row = row, onOpenArchive = onOpenArchiveItem)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Top result card
// ---------------------------------------------------------------------------------------------

@Composable
private fun TopResultCard(
    top: SearchTopResult,
    library: AppData,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val text = topResultText(top, strings)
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
        TopResultArtwork(
            top = top,
            library = library,
            modifier = Modifier.size(88.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text.title,
                style = MuifyType.ScreenTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = text.label,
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
                strings.format("search.top.pause", text.title)
            } else {
                strings.format("search.top.play", text.title)
            },
        )
    }
}

private data class TopResultText(val title: String, val label: String)

private fun topResultText(
    top: SearchTopResult,
    strings: AppStrings = stringsFor(AppLanguage.DEFAULT),
): TopResultText = when (top) {
    is SearchTopResult.TopSong -> TopResultText(
        title = top.track.title,
        label = strings.format("search.card.song", top.track.artistLine),
    )
    is SearchTopResult.TopArtist -> TopResultText(
        title = top.artist.name,
        label = strings["common.artist"],
    )
    is SearchTopResult.TopAlbum -> TopResultText(
        title = top.album.title,
        label = strings.format("search.card.album", top.album.artistLine),
    )
    is SearchTopResult.TopPlaylist -> TopResultText(
        title = playlistDisplayName(top.playlist, strings),
        label = strings.format("search.card.playlist", top.playlist.owner.ifBlank { strings["common.you"] }),
    )
}

@Composable
private fun TopResultArtwork(
    top: SearchTopResult,
    library: AppData,
    modifier: Modifier = Modifier,
) {
    when (top) {
        is SearchTopResult.TopSong -> CoverArt(
            coverUrl = top.track.coverUrl,
            localPath = top.track.localCoverPath,
            contentDescription = top.track.title,
            modifier = modifier,
            cornerRadius = 4.dp,
            seed = top.track.albumId ?: top.track.id,
            iconSize = 30.dp,
        )
        is SearchTopResult.TopArtist -> CoverArt(
            coverUrl = if (top.artist.coverIsLocal) null else top.artist.coverUrl,
            localPath = if (top.artist.coverIsLocal) top.artist.coverUrl else null,
            contentDescription = top.artist.name,
            modifier = modifier,
            shape = CircleShape,
            seed = top.artist.id,
            fallbackIcon = Icons.Rounded.Person,
            iconSize = 34.dp,
        )
        is SearchTopResult.TopAlbum -> CoverArt(
            coverUrl = if (top.album.coverIsLocal) null else top.album.coverUrl,
            localPath = if (top.album.coverIsLocal) top.album.coverUrl else null,
            contentDescription = top.album.title,
            modifier = modifier,
            cornerRadius = 4.dp,
            seed = top.album.id,
            fallbackIcon = Icons.Rounded.Album,
            iconSize = 34.dp,
        )
        is SearchTopResult.TopPlaylist -> PlaylistCover(
            playlist = top.playlist,
            tracks = library.tracksFor(top.playlist),
            modifier = modifier,
            cornerRadius = 4.dp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Internet Archive results
// ---------------------------------------------------------------------------------------------

@Composable
private fun CatalogLoadingRow() {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = MuifyColors.Green,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = strings["search.catalog.loading"],
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun CatalogOpeningRow() {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = MuifyColors.Green,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = strings["search.catalog.opening"],
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun CatalogErrorRow(onRetry: () -> Unit) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Gutter, end = 8.dp, bottom = 8.dp),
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
            text = strings["search.catalog_error"],
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        MuifyTextButton(
            text = strings["common.retry"],
            onClick = onRetry,
            color = MuifyColors.Green,
        )
    }
}

@Composable
private fun ArchiveLoadingRow() {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = MuifyColors.Green,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = strings["search.archive.loading"],
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun ArchiveErrorRow(onRetry: () -> Unit) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Gutter, end = 8.dp, bottom = 8.dp),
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
            text = strings["search.archive_error"],
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        MuifyTextButton(
            text = strings["common.retry"],
            onClick = onRetry,
            color = MuifyColors.Green,
        )
    }
}

@Composable
private fun ArchiveGridRow(
    row: List<ArchiveSearchItem>,
    onOpenArchive: (ArchiveSearchItem) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Gutter, end = Gutter, bottom = 8.dp),
    ) {
        val cardSize = minOf(ArchiveCardSize, (maxWidth - ShelfGap) / 2)
        Row(horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
            row.forEach { item ->
                CoverCard(
                    title = item.title,
                    subtitle = "${item.creator} • ${item.licenseLabel}",
                    onClick = { onOpenArchive(item) },
                    size = cardSize,
                    artwork = {
                        CoverArt(
                            coverUrl = item.coverUrl,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 8.dp,
                            seed = item.identifier,
                            iconSize = cardSize * 0.28f,
                        )
                    },
                )
            }
        }
    }
}
