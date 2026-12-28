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
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyRadii
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val FILTER_ALL = "All"
private const val FILTER_SONGS = "Songs"
private const val FILTER_ARTISTS = "Artists"
private const val FILTER_ALBUMS = "Albums"
private const val FILTER_PLAYLISTS = "Playlists"
private val FilterLabels = listOf(FILTER_ALL, FILTER_SONGS, FILTER_ARTISTS, FILTER_ALBUMS, FILTER_PLAYLISTS)

private const val SEARCH_CONTEXT_NAME = "Search results"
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

private data class BrowseCategory(val label: String, val color: Color)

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

private sealed interface ArchiveUiState {
    data object Idle : ArchiveUiState
    data object Loading : ArchiveUiState
    data class Success(val items: List<ArchiveSearchItem>) : ArchiveUiState
    data class Error(val message: String) : ArchiveUiState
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
            ArchiveUiState.Error(error.message ?: "Couldn't load Internet Archive results")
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
            CatalogUiState.Error(error.message ?: "Couldn't load catalog results")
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
        vm.activateTrack(track, results.tracks, SEARCH_CONTEXT_NAME, SEARCH_CONTEXT_ID)
    }

    val playTopResult: (SearchTopResult) -> Unit = { top ->
        recordActiveQuery()
        when (top) {
            is SearchTopResult.TopSong -> {
                vm.activateTrack(
                    track = top.track,
                    contextTracks = results.tracks,
                    contextName = SEARCH_CONTEXT_NAME,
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
                    vm.showMessage("Couldn't load that album's tracklist. Try again.")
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
                    vm.showMessage("Couldn't load that artist. Try again.")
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
                    vm.showMessage("Couldn't add that track. Try again.")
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
            MuifyChipRow(
                labels = FilterLabels,
                selected = filter,
                onSelectedChange = { selected ->
                    filter = selected ?: FILTER_ALL
                    scope.launch { resultsListState.scrollToItem(0) }
                },
                allowDeselect = false,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
            )
            SearchResultsContent(
                results = results,
                filter = filter,
                library = library,
                currentTrackId = currentTrackId,
                playerIsPlaying = playerIsPlaying,
                downloadsByTrack = downloadsByTrack,
                smartByTrack = smartDownloads,
                cloudStateFor = { track -> vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]) },
                cloudProgressFor = { track -> cloudOfflineStates.value[track.id]?.progress },
                archiveState = archiveState,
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
                onOpenCatalogAlbum = openCatalogAlbum,
                onOpenCatalogArtist = openCatalogArtist,
                onOpenCatalogTrack = openCatalogTrack,
                onOpenCatalogAlbumFromHit = openCatalogAlbumFromHit,
                onRetryArchive = {
                    archiveStateHolder.value = ArchiveUiState.Loading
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
                    text = "What do you want to play?",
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
                textStyle = SearchFieldStyle,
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
                contentDescription = "Clear search",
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
                        text = "Recent searches",
                        style = MuifyType.RowTitle.copy(fontWeight = FontWeight.Bold),
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                    MuifyTextButton(
                        text = "Clear all",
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
                text = "Browse all",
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
            key = { _, row -> "browse:${row.first().label}" },
        ) { _, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Gutter, end = Gutter, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(ShelfGap),
            ) {
                row.forEach { category ->
                    BrowseTile(
                        title = category.label,
                        color = category.color,
                        onClick = { onBrowseClick(category.label) },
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
            contentDescription = "Remove $query from recent searches",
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
    archiveState: ArchiveUiState,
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
    onOpenCatalogAlbum: (CatalogAlbum) -> Unit,
    onOpenCatalogArtist: (CatalogArtist) -> Unit,
    onOpenCatalogTrack: (CatalogTrackHit) -> Unit,
    onOpenCatalogAlbumFromHit: (CatalogTrackHit) -> Unit,
    onRetryArchive: () -> Unit,
    onRetryCatalog: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        val missing = when (filter) {
            FILTER_SONGS -> if (results.tracks.isEmpty() && catalogTracks.isEmpty() && !catalogLoading) FILTER_SONGS else null
            FILTER_ARTISTS -> if (results.artists.isEmpty() && catalogArtists.isEmpty() && !catalogLoading) FILTER_ARTISTS else null
            FILTER_ALBUMS -> if (results.albums.isEmpty() && catalogAlbums.isEmpty() && !catalogLoading) FILTER_ALBUMS else null
            FILTER_PLAYLISTS -> if (results.playlists.isEmpty()) FILTER_PLAYLISTS else null
            else -> null
        }
        if (missing != null) {
            Box(
                modifier = modifier.padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No $missing found",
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
    val catalogReadyEmpty = when (catalogState) {
        CatalogUiState.Idle -> true
        is CatalogUiState.Success -> catalogAlbums.isEmpty() && catalogArtists.isEmpty() && catalogTracks.isEmpty()
        else -> false
    }
    val showEmptyState = filter == FILTER_ALL && results.isEmpty && archiveReadyEmpty && catalogReadyEmpty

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
                onOpenTrack = onOpenTrack,
                onTrackMenu = onTrackMenu,
                onDownloadTrack = onDownloadTrack,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_ARTISTS) && results.artists.isNotEmpty()) {
            artistsSection(
                artists = results.artists,
                onOpenArtist = onOpenArtist,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_ALBUMS) && results.albums.isNotEmpty()) {
            albumsSection(
                albums = results.albums,
                onOpenAlbum = onOpenAlbum,
            )
        }

        if ((filter == FILTER_ALL || filter == FILTER_PLAYLISTS) && results.playlists.isNotEmpty()) {
            playlistsSection(
                playlists = results.playlists,
                library = library,
                onOpenPlaylist = onOpenPlaylist,
                onPlaylistMenu = onPlaylistMenu,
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
            )
        }

        if (filter == FILTER_ALL) {
            archiveSection(
                archiveState = archiveState,
                onOpenArchiveItem = onOpenArchiveItem,
                onRetryArchive = onRetryArchive,
            )
        }

        if (showEmptyState) {
            item(key = "empty-state") {
                EmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = "No results found for “$query”",
                    subtitle = "Please check your spelling or try different keywords.",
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
) {
    item(key = "top-result-header") {
        SectionHeader(
            title = "Top result",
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
    onOpenTrack: (Track) -> Unit,
    onTrackMenu: (Track) -> Unit,
    onDownloadTrack: (Track) -> Unit,
) {
    item(key = "songs-header") {
        SectionHeader(
            title = "Songs",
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
        )
    }
}

private fun LazyListScope.artistsSection(
    artists: List<Artist>,
    onOpenArtist: (Artist) -> Unit,
) {
    item(key = "artists-header") {
        SectionHeader(
            title = "Artists",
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
                    subtitle = "Artist",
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
) {
    item(key = "albums-header") {
        SectionHeader(
            title = "Albums",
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
                    subtitle = "Album • ${album.artistLine}",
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
) {
    item(key = "playlists-header") {
        SectionHeader(
            title = "Playlists",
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
                    title = playlist.name,
                    subtitle = "Playlist • ${playlist.owner.ifBlank { "You" }}",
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
) {
    when (catalogState) {
        CatalogUiState.Idle -> Unit
        CatalogUiState.Loading -> {
            item(key = "catalog-header") {
                SectionHeader(
                    title = "From the catalog",
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "catalog-loading") { CatalogLoadingRow() }
        }
        is CatalogUiState.Error -> {
            item(key = "catalog-header") {
                SectionHeader(
                    title = "From the catalog",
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
                        title = "Songs from the catalog",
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
                        title = "Albums from the catalog",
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
                                    "Album",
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
                        title = "Artists from the catalog",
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
                                subtitle = "Artist",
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
) {
    when (archiveState) {
        ArchiveUiState.Idle -> Unit
        ArchiveUiState.Loading -> {
            item(key = "archive-header") {
                SectionHeader(
                    title = "From the Internet Archive",
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "archive-loading") { ArchiveLoadingRow() }
        }
        is ArchiveUiState.Error -> {
            item(key = "archive-header") {
                SectionHeader(
                    title = "From the Internet Archive",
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
                        title = "From the Internet Archive",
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
    val text = topResultText(top)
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
            contentDescription = if (isPlaying) "Pause ${text.title}" else "Play ${text.title}",
        )
    }
}

private data class TopResultText(val title: String, val label: String)

private fun topResultText(top: SearchTopResult): TopResultText = when (top) {
    is SearchTopResult.TopSong -> TopResultText(
        title = top.track.title,
        label = "Song • ${top.track.artistLine}",
    )
    is SearchTopResult.TopArtist -> TopResultText(
        title = top.artist.name,
        label = "Artist",
    )
    is SearchTopResult.TopAlbum -> TopResultText(
        title = top.album.title,
        label = "Album • ${top.album.artistLine}",
    )
    is SearchTopResult.TopPlaylist -> TopResultText(
        title = top.playlist.name,
        label = "Playlist • ${top.playlist.owner.ifBlank { "You" }}",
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
            text = "Searching open catalogs…",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun CatalogOpeningRow() {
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
            text = "Loading complete details…",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun CatalogErrorRow(onRetry: () -> Unit) {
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
            text = "Couldn't load catalog results",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        MuifyTextButton(
            text = "Retry",
            onClick = onRetry,
            color = MuifyColors.Green,
        )
    }
}

@Composable
private fun ArchiveLoadingRow() {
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
            text = "Searching the Internet Archive…",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun ArchiveErrorRow(onRetry: () -> Unit) {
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
            text = "Couldn't load Internet Archive results",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        MuifyTextButton(
            text = "Retry",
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
