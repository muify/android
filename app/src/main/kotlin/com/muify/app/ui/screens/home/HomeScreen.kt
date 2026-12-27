package com.muify.app.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.model.Album
import com.muify.app.model.Artist
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.ui.LocalOpenSearch
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.OverlayController
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.CoverCard
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.FeedCard
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyChipRow
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.QuickAccessTile
import com.muify.app.ui.components.SectionHeader
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.greetingForHour
import java.time.LocalTime
import java.util.Locale

private val Gutter = 16.dp
private val QuickAccessGap = 8.dp
private val PlaylistGridGap = 12.dp
private val FeedCardGap = 12.dp
private val ShelfCardSize = 140.dp
private val SectionTopPadding = 20.dp
private val SectionBottomPadding = 10.dp

private val ProfileGradient = listOf(MuifyColors.GreenBright, MuifyColors.GreenPressed)

// Dark teal-to-green banner for the Internet Archive discover card. Kept local because no
// palette token covers this one-off editorial surface.
private val ArchiveGradientColors = listOf(
    Color(0xFF0A3A40),
    Color(0xFF0E5445),
    Color(0xFF157A40),
)
private val ArchiveBrush = Brush.linearGradient(
    colors = ArchiveGradientColors,
    start = Offset.Zero,
    end = Offset.Infinite,
)

/**
 * Home tab: greeting header, content filter chips, quick-access grid, editorial playlist cards,
 * playlist grid, downloaded album shelves and the Internet Archive discover card.
 */
@Composable
fun HomeScreen(
    vm: MuifyViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenArchive: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
) {
    val overlays = LocalOverlays.current
    val library by vm.library.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    var selectedChip by rememberSaveable { mutableStateOf(CHIP_ALL) }
    val contentChip = normalizeContentChip(selectedChip)

    val expanded = LocalConfiguration.current.screenWidthDp >= TWO_COLUMN_FEED_MIN_WIDTH_DP
    val feedCardSlots = if (expanded) 2 else 1

    val tracks = library.tracks
    val playableTrackIds = remember(tracks) {
        // Tracks without an attached audio path can never be playable, so skip the ViewModel
        // lookup (which scans the library) for metadata-only entries.
        tracks
            .filter { track -> track.hasAudio && vm.isTrackPlayable(track) }
            .mapTo(HashSet()) { track -> track.id }
    }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val recentPlayableTracks = remember(library.recentTrackIds, tracksById, playableTrackIds) {
        library.recentTrackIds.mapNotNull { tracksById[it] }.filter { it.id in playableTrackIds }
    }
    val allAlbums = remember(tracks, library.albumProfiles) { library.albums }
    // Key on the fields buildHomeContent actually reads, not the whole AppData snapshot: sync
    // state / Telegram cursor updates copy AppData but never need to rebuild the Home feed.
    val content = remember(
        library.tracks,
        library.playlists,
        library.recentTrackIds,
        library.artistProfiles,
        library.albumProfiles,
        allAlbums,
        playableTrackIds,
        contentChip,
        feedCardSlots,
    ) {
        buildHomeContent(library, allAlbums, playableTrackIds, contentChip, feedCardSlots)
    }

    // Derived so position ticks every 250ms do not invalidate the feed while playing.
    val activeContextId = if (player.active) player.contextId else null
    val playingContextId = if (player.isPlaying) player.contextId else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        HomeHeader(onProfileClick = { overlays.profileOpen = true })
        MuifyChipRow(
            labels = HOME_CONTENT_CHIPS,
            selected = contentChip,
            onSelectedChange = { chip -> selectedChip = normalizeContentChip(chip) },
            allowDeselect = false,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )

        val emptyLibrary = library.tracks.isEmpty() && library.playlists.isEmpty()
        if (emptyLibrary) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Rounded.LibraryMusic,
                    title = "Your library is empty",
                    subtitle = "Add your own audio files or download Creative Commons music from the Internet Archive.",
                    primaryLabel = "Add music",
                    onPrimary = { overlays.addMusicOpen = true },
                    secondaryLabel = "Search Internet Archive",
                    onSecondary = { onOpenSearch("") },
                )
            }
        } else {
            HomeFeed(
                content = content,
                contentChip = contentChip,
                tracksById = tracksById,
                currentTrackId = player.currentTrackId,
                recentTracks = recentPlayableTracks,
                activeContextId = activeContextId,
                playingContextId = playingContextId,
                expanded = expanded,
                vm = vm,
                overlays = overlays,
                onOpenPlaylist = onOpenPlaylist,
                onOpenAlbum = onOpenAlbum,
                onOpenArtist = onOpenArtist,
                onOpenSearch = onOpenSearch,
                onShowAll = { selectedChip = CHIP_ALL },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomeHeader(onProfileClick: () -> Unit) {
    val greeting = remember { greetingForHour(LocalTime.now().hour) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MuifyColors.Base)
            .statusBarsPadding()
            .height(56.dp)
            // Touch targets are 48dp; these insets put the 32dp avatar and 24dp gear on 16dp gutters.
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val profileInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = profileInteraction,
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onProfileClick,
                )
                .semantics { contentDescription = "Open profile and settings" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(ProfileGradient))
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "M",
                    style = MuifyType.CardTitle.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                    ),
                    color = MuifyColors.Black,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = greeting,
            style = MuifyType.Greeting,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val openSearch = LocalOpenSearch.current
        if (openSearch != null) {
            IconButton48(
                icon = Icons.Rounded.Search,
                contentDescription = "Search",
                onClick = { openSearch(null) },
                iconSize = 23.dp,
            )
        }
        IconButton48(
            icon = Icons.Rounded.Settings,
            contentDescription = "Settings",
            onClick = onProfileClick,
            iconSize = 24.dp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Feed
// ---------------------------------------------------------------------------------------------

@Composable
private fun HomeFeed(
    content: HomeContent,
    contentChip: String,
    tracksById: Map<String, Track>,
    currentTrackId: String?,
    recentTracks: List<Track>,
    activeContextId: String?,
    playingContextId: String?,
    expanded: Boolean,
    vm: MuifyViewModel,
    overlays: OverlayController,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val quickRows = content.quickAccess.chunked(2)
    val playlistRows = content.yourPlaylists.chunked(2)

    // Keyed by chip so switching filters starts the new feed from the top while returning
    // from a detail screen keeps the saved scroll position.
    key(contentChip) {
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            // Quick access: 2 columns x up to 3 rows.
            if (quickRows.isNotEmpty()) {
                itemsIndexed(
                    items = quickRows,
                    key = { _, row -> "quick-row-${row.first().key}" },
                ) { _, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Gutter, end = Gutter, top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(QuickAccessGap),
                    ) {
                        row.forEach { item ->
                            when (item) {
                                is QuickAccessItem.PlaylistItem -> {
                                    val playlist = item.playlist
                                    QuickAccessTile(
                                        title = playlist.name,
                                        onClick = { onOpenPlaylist(playlist.id) },
                                        onLongClick = { overlays.openPlaylistMenu(playlist.id) },
                                        modifier = Modifier.weight(1f),
                                        artwork = {
                                            PlaylistCover(
                                                playlist = playlist,
                                                tracks = tracksFor(playlist, tracksById),
                                                modifier = Modifier.fillMaxSize(),
                                                cornerRadius = 0.dp,
                                            )
                                        },
                                    )
                                }

                                is QuickAccessItem.AlbumItem -> {
                                    val album = item.album
                                    QuickAccessTile(
                                        title = album.title,
                                        onClick = { onOpenAlbum(album.id) },
                                        modifier = Modifier.weight(1f),
                                        artwork = {
                                            AlbumArtwork(
                                                album = album,
                                                modifier = Modifier.fillMaxSize(),
                                                cornerRadius = 0.dp,
                                                iconSize = 20.dp,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            if (content.filteredEmpty) {
                item(key = "filtered-empty") {
                    FilteredEmptyNote(
                        contentChip = contentChip,
                        onShowAll = onShowAll,
                    )
                }
            }

            // Jump back in: up to two editorial playlist cards.
            if (content.jumpBackIn.isNotEmpty()) {
                item(key = "header-jump-back-in") {
                    SectionHeader(
                        title = "Jump back in",
                        modifier = Modifier.padding(top = SectionTopPadding, bottom = SectionBottomPadding),
                    )
                }
                item(key = "jump-back-in-cards") {
                    JumpBackInCards(
                        items = content.jumpBackIn,
                        expanded = expanded,
                        tracksById = tracksById,
                        currentTrackId = currentTrackId,
                        recentTracks = recentTracks,
                        activeContextId = activeContextId,
                        playingContextId = playingContextId,
                        onOpenPlaylist = onOpenPlaylist,
                        onOpenAlbum = onOpenAlbum,
                        onPlayPlaylist = { playlist -> vm.playPlaylist(playlist.id, shuffled = false) },
                        onPlayAlbum = { album -> vm.playAlbum(album.id, shuffled = false) },
                        onPlayTrack = { track ->
                            vm.playTrackInContext(track, recentTracks, "Recent plays", "recent-plays")
                        },
                        onTogglePlayPause = { vm.togglePlayPause() },
                        onOpenPlaylistMenu = { playlistId -> overlays.openPlaylistMenu(playlistId) },
                        onOpenTrackMenu = { track -> overlays.openTrackMenu(track) },
                    )
                }
            }

            // Your playlists: every non-liked playlist in a 2-column grid.
            if (playlistRows.isNotEmpty()) {
                item(key = "header-your-playlists") {
                    SectionHeader(
                        title = "Your playlists",
                        modifier = Modifier.padding(top = SectionTopPadding, bottom = SectionBottomPadding),
                    )
                }
                items(
                    items = playlistRows,
                    key = { row -> "playlists-row-${row.first().id}" },
                ) { row ->
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Gutter, end = Gutter, bottom = 16.dp),
                    ) {
                        val cellSize = (maxWidth - PlaylistGridGap) / 2
                        Row(horizontalArrangement = Arrangement.spacedBy(PlaylistGridGap)) {
                            row.forEach { playlist ->
                                PlaylistGridCard(
                                    playlist = playlist,
                                    tracks = tracksFor(playlist, tracksById),
                                    size = cellSize,
                                    onClick = { onOpenPlaylist(playlist.id) },
                                    onLongClick = { overlays.openPlaylistMenu(playlist.id) },
                                    onMoreClick = { overlays.openPlaylistMenu(playlist.id) },
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.size(cellSize))
                        }
                    }
                }
            }

            // Downloaded albums: horizontal shelf of albums with playable audio.
            if (content.downloadedAlbums.isNotEmpty()) {
                item(key = "header-downloaded-albums") {
                    SectionHeader(
                        title = "Downloaded albums",
                        modifier = Modifier.padding(top = SectionTopPadding, bottom = SectionBottomPadding),
                    )
                }
                item(key = "downloaded-albums-shelf") {
                    AlbumShelf(
                        albums = content.downloadedAlbums,
                        onOpenAlbum = onOpenAlbum,
                    )
                }
            }

            // Internet Archive discover card + genre shortcuts.
            if (content.showArchive) {
                item(key = "archive-discover") {
                    ArchiveDiscoverCard(
                        onOpenSearch = onOpenSearch,
                        modifier = Modifier.padding(start = Gutter, end = Gutter, top = SectionTopPadding),
                    )
                }
            }

            // Recently played: unique playable albums from recent track history.
            if (content.recentAlbums.isNotEmpty()) {
                item(key = "header-recently-played") {
                    SectionHeader(
                        title = "Recently played",
                        modifier = Modifier.padding(top = SectionTopPadding, bottom = SectionBottomPadding),
                    )
                }
                item(key = "recently-played-shelf") {
                    AlbumShelf(
                        albums = content.recentAlbums,
                        onOpenAlbum = onOpenAlbum,
                    )
                }
            }
        }
    }
}

@Composable
private fun JumpBackInCards(
    items: List<JumpBackInItem>,
    expanded: Boolean,
    tracksById: Map<String, Track>,
    currentTrackId: String?,
    recentTracks: List<Track>,
    activeContextId: String?,
    playingContextId: String?,
    onOpenPlaylist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayPlaylist: (Playlist) -> Unit,
    onPlayAlbum: (Album) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenPlaylistMenu: (String) -> Unit,
    onOpenTrackMenu: (Track) -> Unit,
) {
    @Composable
    fun RenderItem(item: JumpBackInItem, modifier: Modifier) {
        when (item) {
            is JumpBackInItem.PlaylistItem -> {
                val playlist = item.playlist
                val contextId = "playlist:${playlist.id}"
                HomeFeedCard(
                    playlist = playlist,
                    tracks = tracksFor(playlist, tracksById),
                    isCurrentContext = activeContextId == contextId,
                    isPlaying = playingContextId == contextId,
                    onClick = { onOpenPlaylist(playlist.id) },
                    onPlay = { onPlayPlaylist(playlist) },
                    onTogglePlayPause = onTogglePlayPause,
                    onMore = { onOpenPlaylistMenu(playlist.id) },
                    modifier = modifier,
                )
            }
            is JumpBackInItem.AlbumItem -> {
                val album = item.album
                val contextId = "album:${album.id}"
                FeedCard(
                    artwork = {
                        CoverArt(
                            coverUrl = if (album.coverIsLocal) null else album.coverUrl,
                            localPath = if (album.coverIsLocal) album.coverUrl else null,
                            contentDescription = album.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 0.dp,
                            seed = album.id,
                            fallbackIcon = Icons.Rounded.Album,
                            iconSize = 44.dp,
                        )
                    },
                    title = "Album • ${album.artistLine}",
                    subtitle = album.title,
                    isPlaying = playingContextId == contextId,
                    onClick = { onOpenAlbum(album.id) },
                    onPlayPause = {
                        if (activeContextId == contextId) onTogglePlayPause() else onPlayAlbum(album)
                    },
                    onMore = null,
                    modifier = modifier,
                )
            }
            is JumpBackInItem.TrackItem -> {
                val track = item.track
                val isCurrent = activeContextId == "recent-plays" && currentTrackId == track.id
                FeedCard(
                    artwork = {
                        CoverArt(
                            coverUrl = track.coverUrl,
                            localPath = track.localCoverPath,
                            contentDescription = track.albumTitle.ifBlank { track.title },
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 0.dp,
                            seed = track.albumId ?: track.id,
                        )
                    },
                    title = "Song • ${track.artistLine}",
                    subtitle = track.title,
                    isPlaying = playingContextId == "recent-plays" && currentTrackId == track.id,
                    onClick = { onPlayTrack(track) },
                    onPlayPause = { if (isCurrent) onTogglePlayPause() else onPlayTrack(track) },
                    onMore = { onOpenTrackMenu(track) },
                    modifier = modifier,
                )
            }
        }
    }

    if (expanded) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(FeedCardGap),
        ) {
            for (slot in 0 until 2) {
                val item = items.getOrNull(slot)
                if (item == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    RenderItem(item, Modifier.weight(1f))
                }
            }
        }
    } else {
        items.firstOrNull()?.let { item ->
            RenderItem(item, Modifier.padding(horizontal = Gutter))
        }
    }
}

@Composable
private fun HomeFeedCard(
    playlist: Playlist,
    tracks: List<Track>,
    isCurrentContext: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FeedCard(
        artwork = {
            PlaylistCover(
                playlist = playlist,
                tracks = tracks,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 0.dp,
            )
        },
        title = "Playlist • ${playlist.owner.ifBlank { "You" }}",
        subtitle = playlist.name,
        isPlaying = isPlaying,
        onClick = onClick,
        // Pause/resume when this playlist is already loaded; otherwise start it from the top.
        onPlayPause = { if (isCurrentContext) onTogglePlayPause() else onPlay() },
        onMore = onMore,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------------------------
// Playlist grid card
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistGridCard(
    playlist: Playlist,
    tracks: List<Track>,
    size: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardInteraction = remember { MutableInteractionSource() }
    val moreInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(size)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                interactionSource = cardInteraction,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(bottom = 4.dp),
    ) {
        Box(modifier = Modifier.size(size)) {
            PlaylistCover(
                playlist = playlist,
                tracks = tracks,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 8.dp,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = moreInteraction,
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = onMoreClick,
                    )
                    .semantics { contentDescription = "More options for ${playlist.name}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MuifyColors.OverlayPill)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = null,
                        tint = MuifyColors.TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MuifyType.CardTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Playlist • ${playlist.owner.ifBlank { "You" }}",
            style = MuifyType.CardSubtitle,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Album shelves
// ---------------------------------------------------------------------------------------------

@Composable
private fun AlbumShelf(
    albums: List<Album>,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Gutter),
        horizontalArrangement = Arrangement.spacedBy(FeedCardGap),
    ) {
        items(albums, key = { album -> album.id }) { album ->
            CoverCard(
                title = album.title,
                subtitle = "Album • ${album.artistLine}",
                onClick = { onOpenAlbum(album.id) },
                size = ShelfCardSize,
                artwork = {
                    AlbumArtwork(
                        album = album,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 8.dp,
                        iconSize = 36.dp,
                    )
                },
            )
        }
    }
}

@Composable
private fun AlbumArtwork(
    album: Album,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    iconSize: Dp = 36.dp,
) {
    CoverArt(
        coverUrl = if (album.coverIsLocal) null else album.coverUrl,
        localPath = if (album.coverIsLocal) album.coverUrl else null,
        contentDescription = null,
        modifier = modifier,
        cornerRadius = cornerRadius,
        seed = album.id,
        fallbackIcon = Icons.Rounded.Album,
        iconSize = iconSize,
    )
}

// ---------------------------------------------------------------------------------------------
// Internet Archive discover card
// ---------------------------------------------------------------------------------------------

@Composable
private fun ArchiveDiscoverCard(
    onOpenSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ArchiveBrush)
            .padding(top = Gutter, bottom = 6.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = Gutter)) {
            Text(
                text = "FREE & CREATIVE COMMONS",
                style = MuifyType.Overline,
                color = MuifyColors.GreenBright,
                maxLines = 1,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Find something new",
                style = MuifyType.SectionTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Download full-length music from the Internet Archive.",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextPrimary.copy(alpha = 0.84f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            MuifyPillButton(
                text = "Search the Archive",
                onClick = { onOpenSearch("") },
                leadingIcon = Icons.Rounded.Search,
            )
        }
        Spacer(Modifier.height(4.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Gutter),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ARCHIVE_GENRES, key = { genre -> genre }) { genre ->
                ArchiveGenrePill(
                    label = genre,
                    onClick = { onOpenSearch(genre) },
                )
            }
        }
    }
}

@Composable
private fun ArchiveGenrePill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(32.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MuifyType.Chip,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Empty filter note
// ---------------------------------------------------------------------------------------------

@Composable
private fun FilteredEmptyNote(
    contentChip: String,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val musicChip = contentChip == CHIP_MUSIC
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = if (musicChip) Icons.Rounded.MusicNote else Icons.Rounded.LibraryMusic,
            contentDescription = null,
            tint = MuifyColors.TextSecondary.copy(alpha = 0.8f),
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (musicChip) "Nothing downloaded to play yet." else "No playlists to show yet.",
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        MuifyTextButton(
            text = "Show all",
            onClick = onShowAll,
            color = MuifyColors.TextPrimary,
        )
    }
}
