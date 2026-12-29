package com.muify.app.ui.screens.library

import android.util.Log

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Album
import com.muify.app.model.Artist
import com.muify.app.model.DownloadTask
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyChipRow
import com.muify.app.ui.components.MuifyDivider
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.PlayFab
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.SectionHeader
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.screens.search.SearchResults
import com.muify.app.ui.screens.search.searchLibrary
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatCount
import com.muify.app.ui.util.formatTrackCount
import com.muify.app.ui.util.playlistDisplayName

private const val FILTER_PLAYLISTS = "playlists"
private const val FILTER_ARTISTS = "artists"
private const val FILTER_ALBUMS = "albums"
private const val FILTER_DOWNLOADED = "downloaded"
private val LIBRARY_FILTERS = listOf(FILTER_PLAYLISTS, FILTER_ARTISTS, FILTER_ALBUMS, FILTER_DOWNLOADED)

private const val SORT_RECENTS = "recents"
private const val SORT_RECENTLY_ADDED = "recently_added"
private const val SORT_ALPHABETICAL = "alphabetical"
private const val SORT_CREATOR = "creator"
private val SORT_OPTIONS = listOf(SORT_RECENTS, SORT_RECENTLY_ADDED, SORT_ALPHABETICAL, SORT_CREATOR)

private const val VIEW_LIST = "list"
private const val VIEW_GRID = "grid"

private val LibrarySubtitleStyle = MuifyType.RowSubtitle.copy(fontSize = 13.sp, lineHeight = 17.sp)

private fun filterLabel(filter: String, strings: AppStrings): String = when (filter) {
    FILTER_ARTISTS -> strings["library.filter.artists"]
    FILTER_ALBUMS -> strings["library.filter.albums"]
    FILTER_DOWNLOADED -> strings["library.filter.downloaded"]
    else -> strings["library.filter.playlists"]
}

private fun sortLabel(option: String, strings: AppStrings): String = when (option) {
    SORT_RECENTLY_ADDED -> strings["library.sort.recently_added"]
    SORT_ALPHABETICAL -> strings["library.sort.alphabetical"]
    SORT_CREATOR -> strings["library.sort.creator"]
    else -> strings["library.sort.recents"]
}

/**
 * "Your Library" tab: Playlists / Artists / Albums / Downloaded filters, inline library
 * search, sort & filter bottom sheet, and list/grid presentations. Root owns bottom nav,
 * mini-player and global sheets, so this screen only renders its own content plus the
 * lightweight sort/filter sheet.
 */
@Composable
fun LibraryScreen(
    vm: MuifyViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val focusManager = LocalFocusManager.current
    val s = LocalStrings.current
    val libraryContextName = s["nav.library"]
    val downloadedContextName = s["library.filter.downloaded"]
    val filterLabels = remember(s) { LIBRARY_FILTERS.map { filterLabel(it, s) } }

    var filter by rememberSaveable { mutableStateOf(FILTER_PLAYLISTS) }
    var sortOption by rememberSaveable { mutableStateOf(SORT_RECENTS) }
    var viewMode by rememberSaveable { mutableStateOf(VIEW_LIST) }
    var downloadedOnly by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSortSheet by rememberSaveable { mutableStateOf(false) }

    val playlistTracks: Map<String, List<Track>> = remember(library.playlists, library.tracks) {
        library.playlists.associate { playlist -> playlist.id to library.tracksFor(playlist) }
    }
    val allArtists: List<Artist> = remember(library.tracks, library.artistProfiles) { library.artists }
    val allAlbums: List<Album> = remember(library.tracks, library.albumProfiles) { library.albums }
    val artistTracks: Map<String, List<Track>> = remember(library.tracks) {
        val map = HashMap<String, MutableList<Track>>()
        library.tracks.forEach { track ->
            track.artists.forEach { ref ->
                map.getOrPut(ref.id) { mutableListOf() }.add(track)
            }
        }
        map
    }
    val downloadsByTrack: Map<String, DownloadTask> = remember(downloads) {
        val map = HashMap<String, DownloadTask>()
        downloads.forEach { task -> if (!map.containsKey(task.trackId)) map[task.trackId] = task }
        map
    }

    // Derived, filtered and sorted content ------------------------------------
    val visiblePlaylists: List<Playlist> = remember(library.playlists, playlistTracks, sortOption, downloadedOnly, query, s.language) {
        val needle = query.trim()
        library.playlists
            .filter { playlist ->
                val matchesQuery = needle.isEmpty() ||
                    playlist.name.contains(needle, ignoreCase = true) ||
                    playlistDisplayName(playlist, s).contains(needle, ignoreCase = true)
                val matchesDownloaded = !downloadedOnly ||
                    playlistTracks[playlist.id].orEmpty().any { track -> vm.hasLocalAudio(track) }
                matchesQuery && matchesDownloaded
            }
            .sortedWith(playlistComparator(sortOption))
    }

    val visibleArtists: List<Artist> = remember(allArtists, artistTracks, sortOption, downloadedOnly, query) {
        val needle = query.trim()
        val comparator: Comparator<Artist> = when (sortOption) {
            SORT_ALPHABETICAL, SORT_CREATOR -> compareBy<Artist> { it.name.lowercase() }.thenBy { it.id }
            else -> compareByDescending<Artist> { it.firstAddedAt }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        }
        allArtists
            .filter { artist ->
                val matchesQuery = needle.isEmpty() || artist.name.contains(needle, ignoreCase = true)
                val matchesDownloaded = !downloadedOnly ||
                    artistTracks[artist.id].orEmpty().any { track -> vm.hasLocalAudio(track) }
                matchesQuery && matchesDownloaded
            }
            .sortedWith(comparator)
    }

    val visibleAlbums: List<Album> = remember(allAlbums, library.tracks, sortOption, downloadedOnly, query) {
        val needle = query.trim()
        val trackById = library.tracks.associateBy { it.id }
        val comparator: Comparator<Album> = when (sortOption) {
            SORT_ALPHABETICAL -> compareBy<Album> { it.title.lowercase() }.thenBy { it.id }
            SORT_CREATOR -> compareBy<Album> { it.artistLine.lowercase() }
                .thenBy { it.title.lowercase() }
                .thenBy { it.id }
            else -> compareByDescending<Album> { it.firstAddedAt }
                .thenBy { it.title.lowercase() }
                .thenBy { it.id }
        }
        allAlbums
            .filter { album ->
                val matchesQuery = needle.isEmpty() ||
                    album.title.contains(needle, ignoreCase = true) ||
                    album.artistLine.contains(needle, ignoreCase = true)
                val matchesDownloaded = !downloadedOnly || album.trackIds.any { trackId ->
                    val track = trackById[trackId]
                    track != null && vm.hasLocalAudio(track)
                }
                matchesQuery && matchesDownloaded
            }
            .sortedWith(comparator)
    }

    val allDownloaded: List<Track> = remember(library.tracks) {
        library.tracks.filter { track -> vm.hasLocalAudio(track) }
    }
    val visibleDownloaded: List<Track> = remember(allDownloaded, sortOption, query) {
        val needle = query.trim()
        val comparator: Comparator<Track> = when (sortOption) {
            SORT_ALPHABETICAL -> compareBy<Track> { it.title.lowercase() }.thenBy { it.artistLine.lowercase() }
            SORT_CREATOR -> compareBy<Track> { it.artistLine.lowercase() }.thenBy { it.title.lowercase() }
            else -> compareByDescending<Track> { it.addedAt }.thenBy { it.title.lowercase() }
        }
        allDownloaded
            .filter { track ->
                needle.isEmpty() ||
                    track.title.contains(needle, ignoreCase = true) ||
                    track.artistLine.contains(needle, ignoreCase = true) ||
                    track.albumTitle.contains(needle, ignoreCase = true)
            }
            .sortedWith(comparator)
    }

    // Library search is strictly local: one unified query across songs, albums, artists and
    // playlists stored in this library (no Internet Archive/remote results). Computed off the
    // main thread with a short debounce so 12k-track libraries stay responsive.
    var localSearchResults by remember { mutableStateOf(SearchResults()) }
    var localSearching by remember { mutableStateOf(false) }
    // Keyed on the local searchable content, not the whole AppData snapshot: playback history
    // updates rewrite `library.playlists` (Recent plays) every track change and would otherwise
    // restart the 12k-track scan mid-query.
    val localPlaylistMeta = remember(library.playlists) {
        library.playlists.map { Triple(it.id, it.name, it.description) }
    }
    val localSearchRevision = remember(library.tracks, localPlaylistMeta) { Any() }
    LaunchedEffect(localSearchRevision, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            localSearchResults = SearchResults()
            localSearching = false
            return@LaunchedEffect
        }
        localSearching = true
        delay(200)
        val startedAt = System.nanoTime()
        val computed = withContext(Dispatchers.Default) {
            searchLibrary(library, needle) { track -> vm.canPlay(track) }
        }
        Log.d("MuifySearch", "library search \"$needle\" took ${(System.nanoTime() - startedAt) / 1_000_000}ms")
        localSearchResults = computed
        localSearching = false
    }

    // A system Liked Songs shell alone does not count as a real library.
    val libraryEmpty = library.tracks.isEmpty() && library.playlists.none { !it.isLiked }

    val showAllFilters: () -> Unit = {
        query = ""
        downloadedOnly = false
        searching = false
        focusManager.clearFocus()
    }

    val listState = rememberLazyListState()
    LaunchedEffect(filter, viewMode, sortOption, downloadedOnly, query) {
        listState.scrollToItem(0)
    }

    Box(modifier = Modifier.fillMaxSize().background(MuifyColors.Base)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MuifyColors.Base)
                .statusBarsPadding(),
        ) {
            if (searching) {
                LibrarySearchHeader(
                    query = query,
                    onQueryChange = { query = it },
                    onClose = {
                        query = ""
                        searching = false
                        focusManager.clearFocus()
                    },
                )
            } else {
                LibraryHeader(
                    onSearch = { searching = true },
                    onCreatePlaylist = { overlays.openCreatePlaylist() },
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MuifyChipRow(
                    labels = filterLabels,
                    selected = filterLabel(filter, s),
                    onSelectedChange = { label ->
                        filter = LIBRARY_FILTERS.getOrNull(filterLabels.indexOf(label)) ?: FILTER_PLAYLISTS
                    },
                    modifier = Modifier.weight(1f),
                    allowDeselect = false,
                )
                IconButton48(
                    icon = Icons.Rounded.Tune,
                    contentDescription = s["library.sort_filter_cd"],
                    onClick = { showSortSheet = true },
                )
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (query.isNotBlank()) {
                    val results = localSearchResults
                    if (localSearching && results.isEmpty) {
                        item(key = "lib-search-loading") {
                            Text(
                                text = s["library.searching"],
                                style = MuifyType.BodySmall,
                                color = MuifyColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                            )
                        }
                    } else if (results.isEmpty) {
                        item(key = "lib-search-empty") {
                            LibraryMessageBlock(
                                title = s["library.search.no_matches"],
                                message = s.format("library.search.no_matches_message", query.trim()),
                                actionLabel = s["library.clear_search"],
                                onAction = { query = "" },
                            )
                        }
                    }
                    if (results.tracks.isNotEmpty()) {
                        item(key = "lib-search-songs-header") {
                            SectionHeader(
                                title = s["library.search.songs_header"],
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        itemsIndexed(
                            items = results.tracks.take(80),
                            key = { index, track -> "lib-search-song:$index:${track.id}" },
                        ) { _, track ->
                            MuifyTrackRow(
                                track = track,
                                onClick = {
                                    vm.activateTrack(
                                        track = track,
                                        contextTracks = results.tracks,
                                        contextName = libraryContextName,
                                        contextId = "library-search",
                                    )
                                },
                                onMoreClick = { overlays.openTrackMenu(track, playlistId = null) },
                                onDownloadClick = { vm.downloadTrackForOffline(track) },
                                onLongClick = { overlays.openTrackMenu(track, playlistId = null) },
                                isCurrent = player.currentTrackId == track.id,
                                isPlaying = player.currentTrackId == track.id && player.isPlaying,
                                download = downloadsByTrack[track.id],
                                smartDownload = smartDownloads[track.id],
                                cloudState = vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]),
                                cloudProgress = cloudOfflineStates.value[track.id]?.progress,
                                cloudRequest = vm.trackCloudRequest(track),
                            )
                        }
                    }
                    if (results.albums.isNotEmpty()) {
                        item(key = "lib-search-albums-header") {
                            SectionHeader(
                                title = s["library.search.albums_header"],
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        items(results.albums.take(20), key = { album -> "lib-search-album:${album.id}" }) { album ->
                            AlbumListRow(album = album, onClick = { onOpenAlbum(album.id) })
                        }
                    }
                    if (results.artists.isNotEmpty()) {
                        item(key = "lib-search-artists-header") {
                            SectionHeader(
                                title = s["library.search.artists_header"],
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        items(results.artists.take(20), key = { artist -> "lib-search-artist:${artist.id}" }) { artist ->
                            ArtistListRow(artist = artist, onClick = { onOpenArtist(artist.id) })
                        }
                    }
                    if (results.playlists.isNotEmpty()) {
                        item(key = "lib-search-playlists-header") {
                            SectionHeader(
                                title = s["library.search.playlists_header"],
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            )
                        }
                        items(results.playlists.take(20), key = { playlist -> "lib-search-playlist:${playlist.id}" }) { playlist ->
                            PlaylistListRow(
                                playlist = playlist,
                                tracks = playlistTracks[playlist.id].orEmpty(),
                                onOpen = { onOpenPlaylist(playlist.id) },
                                onMore = { overlays.openPlaylistMenu(playlist.id) },
                            )
                        }
                    }
                } else when {
                    filter == FILTER_DOWNLOADED -> {
                        when {
                            allDownloaded.isEmpty() -> {
                                item(key = "downloads-empty") {
                                    EmptyState(
                                        icon = Icons.Rounded.DownloadForOffline,
                                        title = s["library.downloads.empty_title"],
                                        subtitle = s["library.downloads.empty_subtitle"],
                                        primaryLabel = s["library.downloads.search_archive"],
                                        onPrimary = onOpenSearch,
                                        secondaryLabel = s["library.add_music"],
                                        onSecondary = { overlays.addMusicOpen = true },
                                    )
                                }
                            }

                            visibleDownloaded.isEmpty() -> {
                                item(key = "downloads-no-results") {
                                    LibraryMessageBlock(
                                        title = s["library.no_results"],
                                        message = s["library.downloads.no_results_message"],
                                        actionLabel = s["library.clear_search"],
                                        onAction = { query = "" },
                                    )
                                }
                            }

                            else -> {
                                item(key = "downloads-header") {
                                    DownloadedHeader(
                                        shownCount = visibleDownloaded.size,
                                        totalCount = allDownloaded.size,
                                        filtering = query.isNotBlank(),
                                        onPlay = {
                                            vm.playCollection(
                                                tracks = visibleDownloaded,
                                                contextName = downloadedContextName,
                                                contextId = "downloaded",
                                                shuffled = false,
                                            )
                                        },
                                        onShuffle = {
                                            vm.playCollection(
                                                tracks = visibleDownloaded,
                                                contextName = downloadedContextName,
                                                contextId = "downloaded",
                                                shuffled = true,
                                            )
                                        },
                                    )
                                }
                                itemsIndexed(visibleDownloaded, key = { index, track -> "downloaded-$index:${track.id}" }) { _, track ->
                                    val isCurrent = player.currentTrackId == track.id
                                    MuifyTrackRow(
                                        track = track,
                                        onClick = {
                                            vm.activateTrack(
                                                track = track,
                                                contextTracks = visibleDownloaded,
                                                contextName = downloadedContextName,
                                                contextId = "downloaded",
                                            )
                                        },
                                        onMoreClick = { overlays.openTrackMenu(track, playlistId = null) },
                                        onDownloadClick = { vm.downloadTrackForOffline(track) },
                                        onLongClick = { overlays.openTrackMenu(track, playlistId = null) },
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && player.isPlaying,
                                        download = downloadsByTrack[track.id],
                                        smartDownload = smartDownloads[track.id],
                                        cloudState = vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]),
                                        cloudProgress = cloudOfflineStates.value[track.id]?.progress,
                                        cloudRequest = vm.trackCloudRequest(track),
                                    )
                                }
                            }
                        }
                    }

                    libraryEmpty -> {
                        item(key = "library-empty") {
                            EmptyState(
                                icon = Icons.Rounded.LibraryMusic,
                                title = s["library.empty_title"],
                                subtitle = s["library.empty_subtitle"],
                                primaryLabel = s["library.create_playlist"],
                                onPrimary = { overlays.openCreatePlaylist() },
                                secondaryLabel = s["library.add_music"],
                                onSecondary = { overlays.addMusicOpen = true },
                            )
                        }
                    }

                    viewMode == VIEW_GRID -> {
                        when (filter) {
                            FILTER_ARTISTS -> {
                                if (visibleArtists.isEmpty()) {
                                    item(key = "artists-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_ARTISTS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(
                                        items = visibleArtists.chunked(2),
                                        key = { row -> row.joinToString("|") { "artist-${it.id}" } },
                                    ) { row ->
                                        LibraryGridRow {
                                            row.forEach { artist ->
                                                ArtistGridTile(
                                                    artist = artist,
                                                    onClick = { onOpenArtist(artist.id) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            if (row.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            FILTER_ALBUMS -> {
                                if (visibleAlbums.isEmpty()) {
                                    item(key = "albums-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_ALBUMS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(
                                        items = visibleAlbums.chunked(2),
                                        key = { row -> row.joinToString("|") { "album-${it.id}" } },
                                    ) { row ->
                                        LibraryGridRow {
                                            row.forEach { album ->
                                                AlbumGridTile(
                                                    album = album,
                                                    onClick = { onOpenAlbum(album.id) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            if (row.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                if (visiblePlaylists.isEmpty()) {
                                    item(key = "playlists-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_PLAYLISTS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(
                                        items = visiblePlaylists.chunked(2),
                                        key = { row -> row.joinToString("|") { "playlist-${it.id}" } },
                                    ) { row ->
                                        LibraryGridRow {
                                            row.forEach { playlist ->
                                                PlaylistGridTile(
                                                    playlist = playlist,
                                                    tracks = playlistTracks[playlist.id].orEmpty(),
                                                    onOpen = { onOpenPlaylist(playlist.id) },
                                                    onMore = { overlays.openPlaylistMenu(playlist.id) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            if (row.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        when (filter) {
                            FILTER_ARTISTS -> {
                                if (visibleArtists.isEmpty()) {
                                    item(key = "artists-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_ARTISTS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(visibleArtists, key = { artist -> "artist-${artist.id}" }) { artist ->
                                        ArtistListRow(
                                            artist = artist,
                                            onClick = { onOpenArtist(artist.id) },
                                        )
                                    }
                                }
                            }

                            FILTER_ALBUMS -> {
                                if (visibleAlbums.isEmpty()) {
                                    item(key = "albums-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_ALBUMS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(visibleAlbums, key = { album -> "album-${album.id}" }) { album ->
                                        AlbumListRow(
                                            album = album,
                                            onClick = { onOpenAlbum(album.id) },
                                        )
                                    }
                                }
                            }

                            else -> {
                                if (visiblePlaylists.isEmpty()) {
                                    item(key = "playlists-filter-empty") {
                                        LibraryFilterEmpty(
                                            tab = FILTER_PLAYLISTS,
                                            query = query,
                                            downloadedOnly = downloadedOnly,
                                            onClearSearch = { query = "" },
                                            onShowAll = showAllFilters,
                                        )
                                    }
                                } else {
                                    items(visiblePlaylists, key = { playlist -> "playlist-${playlist.id}" }) { playlist ->
                                        PlaylistListRow(
                                            playlist = playlist,
                                            tracks = playlistTracks[playlist.id].orEmpty(),
                                            onOpen = { onOpenPlaylist(playlist.id) },
                                            onMore = { overlays.openPlaylistMenu(playlist.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showSortSheet) {
            LibrarySortSheet(
                sortOption = sortOption,
                onSortChange = { sortOption = it },
                downloadedOnly = downloadedOnly,
                onDownloadedOnlyChange = { downloadedOnly = it },
                viewMode = viewMode,
                onViewModeChange = { viewMode = it },
                onClose = { showSortSheet = false },
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------------------------

@Composable
private fun LibraryHeader(
    onSearch: () -> Unit,
    onCreatePlaylist: () -> Unit,
) {
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = s["nav.library"],
            style = MuifyType.ScreenTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        IconButton48(
            icon = Icons.Rounded.Search,
            contentDescription = s["library.search_cd"],
            onClick = onSearch,
        )
        IconButton48(
            icon = Icons.Rounded.Add,
            contentDescription = s["library.create_playlist"],
            onClick = onCreatePlaylist,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LibrarySearchHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val s = LocalStrings.current
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton48(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = s["library.close_search"],
            onClick = onClose,
        )
        Spacer(Modifier.width(4.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = LocalTextStyle.current.merge(
                MuifyType.BodyMedium.copy(
                    fontWeight = FontWeight.Normal,
                    color = MuifyColors.TextPrimary,
                ),
            ),
            cursorBrush = SolidColor(MuifyColors.Green),
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .focusRequester(focusRequester),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MuifyColors.Surface)
                        .padding(start = 12.dp, end = if (query.isEmpty()) 12.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = s["library.search_placeholder"],
                                style = MuifyType.BodyMedium.copy(
                                    fontWeight = FontWeight.Normal,
                                    color = MuifyColors.TextSecondary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = Color.White),
                                    role = Role.Button,
                                    onClick = { onQueryChange("") },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = s["library.clear_search"],
                                tint = MuifyColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// List rows
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistListRow(
    playlist: Playlist,
    tracks: List<Track>,
    onOpen: () -> Unit,
    onMore: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onOpen,
                onLongClick = onMore,
            )
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(
            playlist = playlist,
            tracks = tracks,
            modifier = Modifier.size(48.dp),
            cornerRadius = 4.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playlist.pinned) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = s["library.pinned"],
                        tint = MuifyColors.Green,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(13.dp),
                    )
                }
                Text(
                    text = playlistDisplayName(playlist, s),
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = playlistSubtitle(playlist, s),
                style = LibrarySubtitleStyle,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        IconButton48(
            icon = Icons.Rounded.MoreHoriz,
            contentDescription = s.format("library.more_options_for", playlistDisplayName(playlist, s)),
            onClick = onMore,
            iconSize = 22.dp,
        )
    }
}

@Composable
private fun ArtistListRow(
    artist: Artist,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverUrl = if (artist.coverIsLocal) null else artist.coverUrl,
            localPath = if (artist.coverIsLocal) artist.coverUrl else null,
            contentDescription = artist.name,
            modifier = Modifier.size(48.dp),
            shape = CircleShape,
            seed = artist.id,
            fallbackIcon = Icons.Rounded.Person,
            iconSize = 22.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = artistSubtitle(artist, s),
                style = LibrarySubtitleStyle,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AlbumListRow(
    album: Album,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverUrl = if (album.coverIsLocal) null else album.coverUrl,
            localPath = if (album.coverIsLocal) album.coverUrl else null,
            contentDescription = album.title,
            modifier = Modifier.size(48.dp),
            cornerRadius = 4.dp,
            seed = album.id,
            fallbackIcon = Icons.Rounded.Album,
            iconSize = 22.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = albumSubtitle(album, s),
                style = LibrarySubtitleStyle,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Downloaded header
// ---------------------------------------------------------------------------------------------

@Composable
private fun DownloadedHeader(
    shownCount: Int,
    totalCount: Int,
    filtering: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    val s = LocalStrings.current
    val label = when {
        shownCount == 0 -> s["library.downloads.none"]
        filtering && shownCount != totalCount ->
            s.format(
                "library.downloads.filtered_count",
                formatCount(shownCount.toLong()),
                formatCount(totalCount.toLong()),
            )
        else -> s.plural(shownCount.toLong(), "library.downloads.count.one", "library.downloads.count.many")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        IconButton48(
            icon = Icons.Rounded.Shuffle,
            contentDescription = s["library.downloads.shuffle_cd"],
            onClick = onShuffle,
            iconSize = 22.dp,
        )
        Spacer(Modifier.width(4.dp))
        PlayFab(
            size = 48.dp,
            onClick = onPlay,
            contentDescription = s["library.downloads.play_cd"],
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Grid tiles
// ---------------------------------------------------------------------------------------------

@Composable
private fun LibraryGridRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistGridTile(
    playlist: Playlist,
    tracks: List<Track>,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onOpen,
                onLongClick = onMore,
            )
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            PlaylistCover(
                playlist = playlist,
                tracks = tracks,
                modifier = Modifier.matchParentSize(),
                cornerRadius = 8.dp,
            )
            // 48dp hit area with the small translucent pill drawn inside it.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = onMore,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MuifyColors.OverlayPill),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = s.format("library.more_options_for", playlistDisplayName(playlist, s)),
                        tint = MuifyColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            if (playlist.pinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = s["library.pinned"],
                    tint = MuifyColors.Green,
                    modifier = Modifier
                        .padding(top = 2.dp, end = 4.dp)
                        .size(12.dp),
                )
            }
            Text(
                text = playlistDisplayName(playlist, s),
                style = MuifyType.CardTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = playlistSubtitle(playlist, s),
            style = MuifyType.CardSubtitle,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ArtistGridTile(
    artist: Artist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CoverArt(
            coverUrl = if (artist.coverIsLocal) null else artist.coverUrl,
            localPath = if (artist.coverIsLocal) artist.coverUrl else null,
            contentDescription = artist.name,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = CircleShape,
            seed = artist.id,
            fallbackIcon = Icons.Rounded.Person,
            iconSize = 32.dp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MuifyType.CardTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = artistSubtitle(artist, s),
            style = MuifyType.CardSubtitle,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AlbumGridTile(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val s = LocalStrings.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(bottom = 4.dp),
    ) {
        CoverArt(
            coverUrl = if (album.coverIsLocal) null else album.coverUrl,
            localPath = if (album.coverIsLocal) album.coverUrl else null,
            contentDescription = album.title,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            cornerRadius = 8.dp,
            seed = album.id,
            fallbackIcon = Icons.Rounded.Album,
            iconSize = 32.dp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MuifyType.CardTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = albumSubtitle(album, s),
            style = MuifyType.CardSubtitle,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Empty / message blocks
// ---------------------------------------------------------------------------------------------

@Composable
private fun LibraryMessageBlock(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MuifyType.SheetTitle,
            color = MuifyColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            MuifyTextButton(
                text = actionLabel,
                onClick = onAction,
            )
        }
    }
}

@Composable
private fun LibraryFilterEmpty(
    tab: String,
    query: String,
    downloadedOnly: Boolean,
    onClearSearch: () -> Unit,
    onShowAll: () -> Unit,
) {
    val s = LocalStrings.current
    if (query.isNotBlank()) {
        LibraryMessageBlock(
            title = s["library.no_results"],
            message = s["library.filter.no_results_message"],
            actionLabel = s["library.clear_search"],
            onAction = onClearSearch,
        )
    } else {
        val message = when {
            downloadedOnly -> s["library.filter.downloaded_only_empty"]
            tab == FILTER_ARTISTS -> s["library.filter.artists_empty"]
            tab == FILTER_ALBUMS -> s["library.filter.albums_empty"]
            else -> s["library.filter.playlists_empty"]
        }
        LibraryMessageBlock(
            title = s["common.nothing_here"],
            message = message,
            actionLabel = if (downloadedOnly) s["library.show_all"] else null,
            onAction = if (downloadedOnly) onShowAll else null,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Sort & filter sheet
// ---------------------------------------------------------------------------------------------

@Composable
private fun LibrarySortSheet(
    sortOption: String,
    onSortChange: (String) -> Unit,
    downloadedOnly: Boolean,
    onDownloadedOnlyChange: (Boolean) -> Unit,
    viewMode: String,
    onViewModeChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    MuifySheet(onDismissRequest = onClose) {
        SheetHeader(title = s["library.sort_filter"], onClose = onClose)
        SheetSectionLabel(s["library.sort_by"])
        SORT_OPTIONS.forEach { option ->
            SortOptionRow(
                label = sortLabel(option, s),
                selected = sortOption == option,
                onClick = { onSortChange(option) },
            )
        }
        MuifyDivider(modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        DownloadedOnlyRow(
            checked = downloadedOnly,
            onCheckedChange = onDownloadedOnlyChange,
        )
        SheetSectionLabel(s["library.view"])
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ViewModePill(
                label = s["library.view_list"],
                icon = Icons.AutoMirrored.Rounded.ViewList,
                selected = viewMode == VIEW_LIST,
                onClick = { onViewModeChange(VIEW_LIST) },
                modifier = Modifier.weight(1f),
            )
            ViewModePill(
                label = s["library.view_grid"],
                icon = Icons.Rounded.GridView,
                selected = viewMode == VIEW_GRID,
                onClick = { onViewModeChange(VIEW_GRID) },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text = text,
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun SortOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MuifyColors.Green,
                unselectedColor = MuifyColors.TextSecondary,
                disabledSelectedColor = MuifyColors.Green,
                disabledUnselectedColor = MuifyColors.TextSecondary,
            ),
        )
    }
}

@Composable
private fun DownloadedOnlyRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = s["library.downloaded_only"],
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MuifyColors.Black,
                checkedTrackColor = MuifyColors.Green,
                checkedBorderColor = MuifyColors.Green,
                uncheckedThumbColor = MuifyColors.TextSecondary,
                uncheckedTrackColor = MuifyColors.SurfaceHigh,
                uncheckedBorderColor = MuifyColors.TextSecondary,
            ),
        )
    }
}

@Composable
private fun ViewModePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = if (selected) MuifyColors.TextPrimary else MuifyColors.Tile,
        animationSpec = tween(durationMillis = 150),
        label = "viewModeContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MuifyColors.TextInverse else MuifyColors.TextPrimary,
        animationSpec = tween(durationMillis = 150),
        label = "viewModeContent",
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = if (selected) Color.Black else Color.White),
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MuifyType.Chip.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pure helpers
// ---------------------------------------------------------------------------------------------

private fun playlistComparator(sort: String): Comparator<Playlist> {
    val base: Comparator<Playlist> = when (sort) {
        SORT_RECENTLY_ADDED -> compareByDescending<Playlist> { it.createdAt }
        SORT_ALPHABETICAL -> compareBy<Playlist> { it.name.lowercase() }
        SORT_CREATOR -> compareBy<Playlist> { it.owner.lowercase() }.thenBy { it.name.lowercase() }
        else -> compareByDescending<Playlist> { it.updatedAt }
    }
    return compareByDescending<Playlist> { it.pinned }
        .thenByDescending { playlist -> if (playlist.pinned) playlist.isLiked else false }
        .then(base)
        .thenBy { it.name.lowercase() }
        .thenBy { it.id }
}

private fun displayOwner(owner: String, strings: AppStrings): String =
    if (owner.isBlank() || owner.equals("You", ignoreCase = true)) {
        strings["common.you"]
    } else {
        owner
    }

private fun playlistSubtitle(playlist: Playlist, strings: AppStrings): String =
    if (playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST) {
        strings.format("detail.playlist_by", strings["common.you"])
    } else {
        strings.format("detail.playlist_by", displayOwner(playlist.owner, strings))
    }

private fun artistSubtitle(artist: Artist, strings: AppStrings): String =
    if (artist.trackCount > 0) {
        strings.format("library.artist_with_tracks", formatTrackCount(artist.trackCount, strings))
    } else {
        strings["common.artist"]
    }

private fun albumSubtitle(album: Album, strings: AppStrings): String {
    val year = album.year
    return if (year != null && year > 0) {
        strings.format("library.album_subtitle_year", album.artistLine, year)
    } else {
        strings.format("library.album_subtitle", album.artistLine)
    }
}
