package com.muify.app.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.model.Album
import com.muify.app.model.Artist
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.MuifyIds
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ARTIST
import com.muify.app.search.MuSearch
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.CoverCard
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.SectionHeader
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatCount
import com.muify.app.ui.util.formatTrackCount
import java.util.Locale

private const val DiscographyLimit = 40
private val YearRegex = Regex("(\\d{4})")
private val ParentheticalRegex = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
private val EditionKeywordRegex = Regex(
    "remaster|deluxe|edition|anniversary|bonus|expanded|special|reissue|collector|original album classics|tour|mono|stereo|explicit|clean",
    RegexOption.IGNORE_CASE,
)
private val DashEditionSuffixRegex = Regex(
    "\\s[-–—]\\s*(remaster(?:ed)?|deluxe|expanded|anniversary|bonus|special|tour|reissue)(?:\\s+(?:edition|version))?\\s*$",
    RegexOption.IGNORE_CASE,
)
private val WhitespaceRegex = Regex("\\s+")

private val GenreStyleWords = setOf(
    "rock", "metal", "pop", "punk", "jazz", "blues", "folk", "electronic", "classical",
    "country", "soul", "funk", "reggae", "ambient", "house", "techno", "trance", "dance",
    "rap", "indie", "alternative", "gothic", "industrial", "experimental", "hardcore", "emo",
    "ska", "swing", "latin", "disco", "gospel",
)

private val CountryLevelAreaNames = setOf(
    "united kingdom", "great britain", "england", "scotland", "wales", "northern ireland",
)

private data class DiscographyEntry(
    val release: DiscographyRelease,
    val localAlbum: Album?,
)

/**
 * Artist hub: circular artist profile image over a palette-tinted hero, genre pills, metadata
 * and provenance, Play / Shuffle actions, a Popular top-five track list that can expand in
 * place, an About section with bio + members + Wikipedia link, full discography, and Appears on.
 */
@Composable
fun ArtistScreen(
    vm: MuifyViewModel,
    artistId: String,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenSearch: (String) -> Unit = {},
    onOpenCollection: (String) -> Unit = {},
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current

    val artist = remember(library.tracks, library.artistProfiles, artistId) {
        library.artists.firstOrNull { it.id == artistId } ?: library.artistProfiles[artistId]?.let { profile ->
            Artist(
                id = artistId,
                name = profile.name?.takeIf { it.isNotBlank() } ?: UNKNOWN_ARTIST,
                coverUrl = profile.localImagePath?.takeIf { it.isNotBlank() } ?: profile.imageUrl,
                coverIsLocal = !profile.localImagePath.isNullOrBlank(),
                mbid = profile.mbid,
                sortName = profile.sortName,
                disambiguation = profile.disambiguation,
                bio = profile.bio,
                shortBio = profile.shortBio,
                imageUrl = profile.imageUrl,
                genres = profile.genres,
                tags = profile.tags,
                country = profile.country,
                area = profile.area,
                formedYear = profile.formedYear,
                disbandedYear = profile.disbandedYear,
                members = profile.members,
                fanCount = profile.fanCount,
                discography = profile.discography,
                aliases = profile.aliases,
                enrichedAt = profile.enrichedAt,
                enrichmentSources = profile.sources,
                sourceUrls = profile.sourceUrls,
            )
        }
    }
    val artistTracks = remember(library.tracks, artistId) {
        library.tracks.filter { track -> track.artists.any { it.id == artistId } }
    }

    if (artist == null) {
        LaunchedEffect(Unit) { onBack() }
        Box(Modifier.fillMaxSize().background(MuifyColors.Base))
        return
    }

    // Keep artist metadata and discography complete/up-to-date from open catalogs.
    LaunchedEffect(artistId) {
        if (vm.artistNeedsEnrichment(artistId)) {
            runCatching { vm.ensureArtistComplete(artistId, artist.name) }
        }
    }

    // Playable tracks first, then most recently added; stable title tiebreak.
    val sortedTracks = remember(artistTracks, library.cloud) {
        val playableIds = artistTracks
            .asSequence()
            .filter { vm.canPlay(it) }
            .map { it.id }
            .toSet()
        artistTracks.sortedWith(
            compareByDescending<Track> { it.id in playableIds }
                .thenByDescending { it.addedAt }
                .thenBy { it.title.lowercase() },
        )
    }
    var showAll by remember(artistId) { mutableStateOf(false) }
    val visibleTracks = if (showAll) sortedTracks else sortedTracks.take(5)
    val downloadCandidates = remember(sortedTracks, library.tracks) {
        sortedTracks.filter { !vm.hasLocalAudio(it) }
    }
    val onSmartDownload: (() -> Unit)? = if (downloadCandidates.size in 1..MAX_SMART_BATCH) {
        { vm.downloadTracksForOffline(downloadCandidates) }
    } else {
        null
    }
    val downloadedTracks = remember(sortedTracks) { artistDownloadedTracks(sortedTracks) }
    val likedTracks = remember(sortedTracks, library.playlists) {
        val likedIds = library.likedPlaylist?.trackIds?.toSet() ?: emptySet()
        artistLikedTracks(sortedTracks, likedIds)
    }

    val localAlbums = remember(library.tracks, library.albumProfiles, artistId) { library.albumsForArtist(artistId) }
    val discographyEntries = remember(artist, localAlbums) {
        if (artist.discography.isEmpty()) {
            emptyList()
        } else {
            artist.discography
                .sortedWith(
                    compareBy<DiscographyRelease> { discographyTypeRank(it.albumType) }
                        .thenByDescending { releaseYearOf(it) ?: Int.MIN_VALUE }
                        .thenBy { it.title.lowercase(Locale.ROOT) },
                )
                .take(DiscographyLimit)
                .map { release -> DiscographyEntry(release, findLocalAlbumForRelease(localAlbums, release, artist)) }
        }
    }
    var pendingRelease by remember(artistId) { mutableStateOf<DiscographyEntry?>(null) }
    var releaseLoading by remember(artistId) { mutableStateOf(false) }
    var releaseError by remember(artistId) { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingRelease) {
        val entry = pendingRelease ?: return@LaunchedEffect
        releaseLoading = true
        releaseError = null
        val albumId = runCatching { vm.ensureCatalogAlbumFromRelease(artist.name, entry.release) }.getOrNull()
        releaseLoading = false
        if (albumId != null) {
            pendingRelease = null
            onOpenAlbum(albumId)
        } else {
            releaseError = "Couldn't load the complete tracklist. Check your connection and try again."
        }
    }

    val appearsOn = remember(library.playlists, artistTracks) {
        val trackIds = artistTracks.mapTo(HashSet()) { it.id }
        library.playlists
            .filter { playlist ->
                !playlist.isLiked &&
                    playlist.id != MuifyIds.LIKED_PLAYLIST &&
                    playlist.trackIds.any { it in trackIds }
            }
            .take(10)
    }

    val coverUrl = if (artist.coverIsLocal) null else artist.coverUrl
    val localPath = if (artist.coverIsLocal) artist.coverUrl else null
    val palette = rememberArtworkPalette(coverUrl = coverUrl, localPath = localPath, seed = artist.id)
    val downloadsByTrackId = remember(downloads) { downloads.associateBy { it.trackId } }

    val metaPills = remember(artist.genres, artist.tags) { buildMetaPills(artist.genres, artist.tags) }
    val metaLine = remember(
        artist.country,
        artist.area,
        artist.formedYear,
        artist.disbandedYear,
        artist.fanCount,
        artist.genres,
    ) {
        artistMetadataLine(artist)
    }
    val enrichmentCaption = remember(artist.enrichedAt, artist.enrichmentSources) {
        if (artist.enrichedAt > 0L) artistMetadataCaption(artist.enrichmentSources) else null
    }
    val bioText = remember(artist.bio, artist.shortBio) {
        artist.bio?.trim()?.takeIf { it.isNotEmpty() }
            ?: artist.shortBio?.trim()?.takeIf { it.isNotEmpty() }
    }
    val wikiUrl = remember(artist.sourceUrls) { artistWikipediaUrl(artist.sourceUrls) }
    val formedLine = remember(artist.formedYear, artist.disbandedYear) {
        artistFormedLine(artist.formedYear, artist.disbandedYear)
    }
    val hasAbout = bioText != null || artist.members.isNotEmpty() || formedLine != null || wikiUrl != null

    val contextId = "artist:${artist.id}"
    val contextLoaded = player.currentTrackId != null && player.contextId == contextId
    val contextPlaying = player.isPlaying && player.contextId == contextId
    val shufflingContext = player.shuffle && player.contextId == contextId

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Box(Modifier.fillMaxSize().background(MuifyColors.Base)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "hero") {
                DetailHero(palette = palette) {
                    DetailHeroCover(size = 200.dp, shape = CircleShape) {
                        CoverArt(
                            coverUrl = coverUrl,
                            localPath = localPath,
                            contentDescription = artist.name,
                            modifier = Modifier.matchParentSize(),
                            shape = CircleShape,
                            seed = artist.id,
                            fallbackIcon = Icons.Rounded.Person,
                            iconSize = 60.dp,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailOverline("ARTIST")
                    Spacer(Modifier.height(4.dp))
                    DetailTitle(artist.name, style = MuifyType.Display)
                    Spacer(Modifier.height(6.dp))
                    val libraryLine = when {
                        artist.trackCount > 0 ->
                            "${formatTrackCount(artist.trackCount)} • ${detailAlbumCountLabel(artist.albumCount)} • In your library"
                        artist.discography.isNotEmpty() ->
                            "${artist.discography.size} ${if (artist.discography.size == 1) "release" else "releases"} • Catalog"
                        else -> "Artist profile"
                    }
                    Text(
                        text = libraryLine,
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                    )
                    if (!metaLine.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = metaLine,
                            style = DetailMetaStyle,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                    if (metaPills.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        ArtistMetaPillRow(labels = metaPills)
                    }
                    if (!enrichmentCaption.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = enrichmentCaption,
                            style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                            color = MuifyColors.TextSecondary.copy(alpha = 0.78f),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (sortedTracks.isNotEmpty()) {
                        DetailActionsRow(
                            isPlaying = contextPlaying,
                            onPlay = {
                                if (contextLoaded) vm.togglePlayPause()
                                else vm.playArtist(artist.id, shuffled = false)
                            },
                            onShuffle = { vm.playArtist(artist.id, shuffled = true) },
                            shuffleActive = shufflingContext,
                            onDownload = onSmartDownload,
                            downloadContentDescription = "Download best matches",
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            item(key = "artist-bars") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ArtistCollectionBar(
                        title = "Downloaded",
                        subtitle = if (downloadedTracks.isEmpty()) {
                            "No downloaded tracks yet"
                        } else {
                            "${formatTrackCount(downloadedTracks.size)} on this device"
                        },
                        icon = Icons.Rounded.DownloadDone,
                        tint = MuifyColors.Green,
                        iconBackground = MuifyColors.GreenTint,
                        onClick = { onOpenCollection(ARTIST_COLLECTION_DOWNLOADED) },
                    )
                    ArtistCollectionBar(
                        title = "Liked",
                        subtitle = if (likedTracks.isEmpty()) {
                            "No liked songs by ${artist.name} yet"
                        } else {
                            "${formatTrackCount(likedTracks.size)} liked"
                        },
                        icon = Icons.Rounded.Favorite,
                        tint = MuifyColors.TextPrimary,
                        iconBackground = MuifyColors.LikedStart.copy(alpha = 0.55f),
                        onClick = { onOpenCollection(ARTIST_COLLECTION_LIKED) },
                    )
                }
            }

            if (sortedTracks.isNotEmpty()) {
                item(key = "popular-header") {
                    SectionHeader(
                        title = "Popular",
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                itemsIndexed(
                    items = visibleTracks,
                    key = { index, track -> "popular:$index:${track.id}" },
                    contentType = { _, _ -> "track" },
                ) { _, track ->
                    MuifyTrackRow(
                        track = track,
                        onClick = {
                            vm.activateTrack(
                                track = track,
                                contextTracks = sortedTracks,
                                contextName = artist.name,
                                contextId = contextId,
                            )
                        },
                        onMoreClick = { overlays.openTrackMenu(track) },
                        onDownloadClick = { vm.downloadTrackForOffline(track) },
                        onLongClick = { overlays.openTrackMenu(track) },
                        isCurrent = player.currentTrackId == track.id,
                        isPlaying = player.isPlaying,
                        download = downloadsByTrackId[track.id],
                        smartDownload = smartDownloads[track.id],
                        cloudState = vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]),
                        cloudProgress = cloudOfflineStates.value[track.id]?.progress,
                    )
                }
                if (sortedTracks.size > 5) {
                    item(key = "popular-toggle") {
                        MuifyTextButton(
                            text = if (showAll) "Show less" else "Show all ${formatTrackCount(sortedTracks.size)}",
                            onClick = { showAll = !showAll },
                            color = MuifyColors.TextSecondary,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            } else {
                item(key = "no-library-tracks") {
                    Text(
                        text = "No tracks in your library yet — open a release below to see its complete tracklist.",
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            if (hasAbout) {
                item(key = "about-header") {
                    SectionHeader(
                        title = "About",
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                    )
                }
                item(key = "about") {
                    val showFormedLine = bioText == null && formedLine != null
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp),
                    ) {
                        if (bioText != null) {
                            ArtistExpandableBio(text = bioText)
                        }
                        if (artist.members.isNotEmpty()) {
                            if (bioText != null) Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Members: ${artist.members.joinToString(", ")}",
                                style = DetailMetaStyle,
                                color = MuifyColors.TextSecondary,
                            )
                        }
                        if (showFormedLine) {
                            if (artist.members.isNotEmpty()) Spacer(Modifier.height(4.dp))
                            Text(
                                text = formedLine.orEmpty(),
                                style = DetailMetaStyle,
                                color = MuifyColors.TextSecondary,
                            )
                        }
                        if (wikiUrl != null) {
                            if (bioText != null || artist.members.isNotEmpty() || showFormedLine) {
                                Spacer(Modifier.height(4.dp))
                            }
                            ArtistWikipediaLink(url = wikiUrl)
                        }
                    }
                }
            }

            if (discographyEntries.isNotEmpty()) {
                item(key = "discography-header") {
                    SectionHeader(
                        title = "Discography",
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
                item(key = "discography") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            items = discographyEntries,
                            key = { index, entry ->
                                "disc:${entry.release.mbid ?: entry.release.title}:$index"
                            },
                        ) { _, entry ->
                            val release = entry.release
                            val localAlbum = entry.localAlbum
                            val (artCoverUrl, artLocalPath) = remember(entry) {
                                discographyArtwork(release, localAlbum)
                            }
                            val typeLabel = formatReleaseType(release.albumType)
                            val year = releaseYearOf(release)
                            val subtitle = if (year != null) "$typeLabel • $year" else typeLabel
                            val openEntry: () -> Unit = {
                                if (localAlbum != null) {
                                    onOpenAlbum(localAlbum.id)
                                } else {
                                    pendingRelease = entry
                                }
                            }
                            CoverCard(
                                title = release.title,
                                subtitle = subtitle,
                                onClick = openEntry,
                                onLongClick = openEntry,
                                size = 140.dp,
                                artwork = {
                                    CoverArt(
                                        coverUrl = artCoverUrl,
                                        localPath = artLocalPath,
                                        contentDescription = release.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 8.dp,
                                        seed = release.mbid ?: localAlbum?.id ?: release.title,
                                        fallbackIcon = Icons.Rounded.Album,
                                        iconSize = 32.dp,
                                    )
                                },
                            )
                        }
                    }
                }
            } else if (localAlbums.isNotEmpty()) {
                item(key = "discography-header") {
                    SectionHeader(
                        title = "Discography",
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
                item(key = "discography") {
                    DetailShelf {
                        items(localAlbums, key = { it.id }) { album ->
                            DetailAlbumCard(
                                album = album,
                                onClick = { onOpenAlbum(album.id) },
                            )
                        }
                    }
                }
            }

            if (appearsOn.isNotEmpty()) {
                item(key = "appears-on-header") {
                    SectionHeader(
                        title = "Appears on",
                        modifier = Modifier.padding(top = 20.dp),
                    )
                }
                item(key = "appears-on") {
                    DetailShelf {
                        items(appearsOn, key = { it.id }) { playlist ->
                            val playlistTracks = remember(playlist, library.tracks) {
                                library.tracksFor(playlist)
                            }
                            DetailPlaylistCard(
                                playlist = playlist,
                                tracks = playlistTracks,
                                onClick = { onOpenPlaylist(playlist.id) },
                            )
                        }
                    }
                }
            }
        }

        DetailTopBar(
            title = artist.name,
            scrolled = scrolled,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopStart),
            onMore = { vm.refreshArtist(artist.id, artist.name) },
            moreContentDescription = "Refresh artist metadata",
            moreIcon = Icons.Rounded.Refresh,
        )
    }

    pendingRelease?.let { entry ->
        val release = entry.release
        val localAlbum = entry.localAlbum
        val (sheetCoverUrl, sheetLocalPath) = remember(entry) { discographyArtwork(release, localAlbum) }
        val typeLabel = formatReleaseType(release.albumType)
        val year = releaseYearOf(release)
        val typeYear = listOfNotNull(typeLabel, year?.toString()).joinToString(" • ")
        val closeSheet = {
            pendingRelease = null
            releaseLoading = false
            releaseError = null
        }
        MuifySheet(onDismissRequest = closeSheet) {
            SheetHeader(
                title = if (releaseLoading) "Loading album" else "Complete tracklist",
                onClose = closeSheet,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    coverUrl = sheetCoverUrl,
                    localPath = sheetLocalPath,
                    contentDescription = release.title,
                    modifier = Modifier.size(72.dp),
                    cornerRadius = 8.dp,
                    seed = release.mbid ?: localAlbum?.id ?: release.title,
                    fallbackIcon = Icons.Rounded.Album,
                    iconSize = 28.dp,
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = release.title,
                        style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = MuifyColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = artist.name,
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = typeYear,
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (releaseLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MuifyColors.Green,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Fetching the complete tracklist from open catalogs…",
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            } else {
                Text(
                    text = releaseError
                        ?: "This release isn't in your library yet. Muify will open its complete tracklist so you can source any missing songs.",
                    style = MuifyType.BodySmall,
                    color = if (releaseError != null) MuifyColors.Error else MuifyColors.TextSecondary,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                )
                Box(
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp),
                ) {
                    MuifyPillButton(
                        text = "Search Internet Archive",
                        onClick = {
                            closeSheet()
                            onOpenSearch(artist.name + " " + release.title)
                        },
                        leadingIcon = Icons.Rounded.Search,
                    )
                }
            }
            Box(modifier = Modifier.padding(start = 16.dp, top = 4.dp)) {
                MuifyTextButton(
                    text = "Close",
                    onClick = closeSheet,
                    color = MuifyColors.TextSecondary,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Hero meta pills, About, and discography
// ---------------------------------------------------------------------------------------------

@Composable
private fun ArtistMetaPillRow(
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(labels, key = { it.lowercase(Locale.ROOT) }) { label ->
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(MuifyColors.Surface)
                    .padding(horizontal = 12.dp),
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
}

@Composable
private fun ArtistExpandableBio(
    text: String,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val canExpand = text.length > 240 || overflows
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MuifyType.BodySmall.copy(fontSize = 14.sp, lineHeight = 21.sp),
            color = MuifyColors.TextSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 5,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!expanded && layout.hasVisualOverflow && !overflows) overflows = true
            },
        )
        if (canExpand) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = { expanded = !expanded },
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = if (expanded) "…less" else "…more",
                    style = MuifyType.BodySmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ArtistWikipediaLink(
    url: String,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = { runCatching { uriHandler.openUri(url) } },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = "Read on Wikipedia",
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
            color = MuifyColors.Green,
            maxLines = 1,
        )
    }
}

private fun buildMetaPills(genres: List<String>, tags: List<String>): List<String> =
    (genres + tags)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(8)

private fun artistMetadataLine(artist: Artist): String? {
    val parts = ArrayList<String>()
    val origin = artistOriginLabel(artist.country, artist.area, artist.genres)
    if (!origin.isNullOrBlank()) parts += origin
    artist.formedYear?.takeIf { it > 0 }?.let { parts += "Formed $it" }
    artist.disbandedYear?.takeIf { it > 0 }?.let { parts += "Disbanded $it" }
    val area = artist.area?.trim()?.takeIf { it.isNotEmpty() }
    if (area != null && !isRedundantArea(area, artist.country)) parts += area
    artist.fanCount?.takeIf { it > 0 }?.let { parts += "${formatCount(it)} fans" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun artistFormedLine(formedYear: Int?, disbandedYear: Int?): String? {
    val parts = ArrayList<String>()
    formedYear?.takeIf { it > 0 }?.let { parts += "Formed $it" }
    disbandedYear?.takeIf { it > 0 }?.let { parts += "Disbanded $it" }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun artistOriginLabel(country: String?, area: String?, genres: List<String>): String? {
    val originWord = originAdjective(country, allowRawFallback = true) ?: originAdjective(area)
    val genreWord = genreNoun(genres)
    return when {
        originWord != null && genreWord != null -> "$originWord $genreWord band"
        originWord != null -> "$originWord band"
        genreWord != null -> "$genreWord band"
        else -> null
    }
}

private fun originAdjective(raw: String?, allowRawFallback: Boolean = false): String? {
    val original = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (val key = MuSearch.normalizeText(original)) {
        "gb", "uk", "united kingdom", "great britain", "britain" -> "British"
        "england" -> "English"
        "scotland" -> "Scottish"
        "wales" -> "Welsh"
        "northern ireland" -> "Northern Irish"
        "ireland" -> "Irish"
        "us", "usa", "united states", "united states of america", "america" -> "American"
        "canada" -> "Canadian"
        "australia" -> "Australian"
        "new zealand" -> "New Zealand"
        "germany" -> "German"
        "france" -> "French"
        "italy" -> "Italian"
        "spain" -> "Spanish"
        "portugal" -> "Portuguese"
        "netherlands", "the netherlands" -> "Dutch"
        "belgium" -> "Belgian"
        "sweden" -> "Swedish"
        "norway" -> "Norwegian"
        "denmark" -> "Danish"
        "finland" -> "Finnish"
        "iceland" -> "Icelandic"
        "poland" -> "Polish"
        "russia" -> "Russian"
        "ukraine" -> "Ukrainian"
        "japan" -> "Japanese"
        "china" -> "Chinese"
        "south korea", "korea" -> "Korean"
        "brazil" -> "Brazilian"
        "mexico" -> "Mexican"
        "argentina" -> "Argentine"
        "india" -> "Indian"
        "israel" -> "Israeli"
        "turkey" -> "Turkish"
        "greece" -> "Greek"
        "switzerland" -> "Swiss"
        "austria" -> "Austrian"
        "czech republic", "czechia" -> "Czech"
        "hungary" -> "Hungarian"
        "romania" -> "Romanian"
        "bulgaria" -> "Bulgarian"
        "croatia" -> "Croatian"
        "serbia" -> "Serbian"
        "slovenia" -> "Slovenian"
        "slovakia" -> "Slovak"
        "estonia" -> "Estonian"
        "latvia" -> "Latvian"
        "lithuania" -> "Lithuanian"
        "south africa" -> "South African"
        "nigeria" -> "Nigerian"
        "egypt" -> "Egyptian"
        "lebanon" -> "Lebanese"
        "iran" -> "Iranian"
        "taiwan" -> "Taiwanese"
        "hong kong" -> "Hong Kong"
        "singapore" -> "Singaporean"
        "thailand" -> "Thai"
        "indonesia" -> "Indonesian"
        "philippines" -> "Filipino"
        "malaysia" -> "Malaysian"
        "vietnam" -> "Vietnamese"
        "colombia" -> "Colombian"
        "chile" -> "Chilean"
        "peru" -> "Peruvian"
        "venezuela" -> "Venezuelan"
        "cuba" -> "Cuban"
        else -> original.takeIf { allowRawFallback && key.length > 2 }
    }
}

private fun genreNoun(genres: List<String>): String? {
    val first = genres.asSequence()
        .map { MuSearch.normalizeText(it) }
        .firstOrNull { it.isNotEmpty() } ?: return null
    val tokens = first.split(WhitespaceRegex).filter { it.isNotEmpty() }
    val style = tokens.lastOrNull { it in GenreStyleWords } ?: tokens.lastOrNull()
    return style?.takeIf { it.isNotBlank() }
}

private fun isRedundantArea(area: String, country: String?): Boolean {
    val areaKey = MuSearch.normalizeText(area)
    val countryKey = MuSearch.normalizeText(country.orEmpty())
    if (areaKey.isNotEmpty() && areaKey == countryKey) return true
    val areaAdj = originAdjective(area)
    val countryAdj = originAdjective(country, allowRawFallback = true)
    if (areaAdj != null && areaAdj == countryAdj) return true
    return areaKey in CountryLevelAreaNames && (countryAdj != null || country.isNullOrBlank())
}

private fun artistMetadataCaption(sources: List<String>): String {
    val names = sources.map(::artistSourceName).filter { it.isNotBlank() }.distinct()
    return if (names.isEmpty()) "Metadata: enriched" else "Metadata: ${names.joinToString(", ")}"
}

private fun artistSourceName(raw: String): String {
    val key = raw.trim().lowercase(Locale.ROOT)
    return when (key) {
        "" -> ""
        "bundled" -> "bundled profile"
        "musicbrainz" -> "MusicBrainz"
        "wikipedia" -> "Wikipedia"
        "wikidata" -> "Wikidata"
        "deezer", "deezer_metadata" -> "Deezer"
        "itunes", "itunes_metadata" -> "iTunes"
        "cover_art_archive" -> "Cover Art Archive"
        "wikimedia_commons" -> "Wikimedia Commons"
        "lrclib" -> "LRCLIB"
        "internet_archive" -> "Internet Archive"
        "acousticbrainz" -> "AcousticBrainz"
        "theaudiodb" -> "TheAudioDB"
        else -> raw.trim()
            .split('_', '-', ' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString() }
            }
    }
}

private fun artistWikipediaUrl(sourceUrls: Map<String, String>): String? {
    fun valid(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        return url.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }
    sourceUrls.entries.firstOrNull { (key, value) ->
        valid(value) != null && (key.equals("wikipedia", ignoreCase = true) || key.contains("wikipedia", ignoreCase = true))
    }?.let { return valid(it.value) }
    val fallback = sourceUrls.values.firstOrNull { value ->
        val url = valid(value)
        url != null && url.contains("wikipedia.org", ignoreCase = true)
    }
    return valid(fallback)
}

private fun normalizeDiscographyKey(raw: String): String {
    var text = ParentheticalRegex.replace(raw) { match ->
        if (EditionKeywordRegex.containsMatchIn(match.value)) " " else match.value
    }
    text = DashEditionSuffixRegex.replace(text, " ")
    return MuSearch.normalizeText(text)
}

private fun discographyTypeRank(albumType: String): Int {
    val type = albumType.trim().lowercase(Locale.ROOT)
    return when {
        type.isEmpty() || type == "album" || type == "studio album" -> 0
        type == "ep" || type.endsWith(" ep") || type == "extended play" -> 1
        type == "single" || type.endsWith(" single") -> 2
        type.contains("live") -> 3
        type.contains("compilation") -> 4
        type.contains("album") -> 0
        else -> 5
    }
}

private fun formatReleaseType(albumType: String): String {
    val type = albumType.trim()
    if (type.isEmpty()) return "Album"
    return when (type.lowercase(Locale.ROOT)) {
        "ep", "e.p." -> "EP"
        else -> type.split(WhitespaceRegex)
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString() }
            }
    }
}

private fun releaseYearOf(release: DiscographyRelease): Int? {
    release.year?.takeIf { it > 0 }?.let { return it }
    val date = release.releaseDate?.trim().orEmpty()
    return YearRegex.find(date)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
}

private fun findLocalAlbumForRelease(
    localAlbums: List<Album>,
    release: DiscographyRelease,
    artist: Artist,
): Album? {
    release.albumId?.trim()?.takeIf { it.isNotEmpty() }?.let { albumId ->
        localAlbums.firstOrNull { it.id == albumId }?.let { return it }
    }
    val releaseKey = normalizeDiscographyKey(release.title)
    if (releaseKey.isEmpty()) return null
    val rawReleaseKey = MuSearch.normalizeText(release.title)
    val artistKey = MuSearch.normalizeText(artist.name)
    return localAlbums.firstOrNull { album ->
        val titleMatches = normalizeDiscographyKey(album.title) == releaseKey ||
            MuSearch.normalizeText(album.title) == rawReleaseKey
        val artistMatches = album.artistIds.contains(artist.id) ||
            (artistKey.isNotEmpty() && album.artistNames.any { MuSearch.normalizeText(it) == artistKey })
        titleMatches && artistMatches
    }
}

private fun discographyArtwork(release: DiscographyRelease, localAlbum: Album?): Pair<String?, String?> {
    val releaseLocal = release.localCoverPath?.trim()?.takeIf { it.isNotEmpty() }
    if (releaseLocal != null) return null to releaseLocal
    val releaseRemote = release.coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (releaseRemote != null) return releaseRemote to null
    val album = localAlbum ?: return null to null
    val albumCover = album.coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null to null
    return if (album.coverIsLocal) null to albumCover else albumCover to null
}

private const val MAX_SMART_BATCH = 25


// ---------------------------------------------------------------------------------------------
// Downloaded / Liked artist bars
// ---------------------------------------------------------------------------------------------

/** Tracks by this artist that already have audio on the device. */
internal fun artistDownloadedTracks(tracks: List<Track>): List<Track> =
    tracks.filter { it.hasAudio }

/** Tracks by this artist that are in the user's Liked Songs playlist. */
internal fun artistLikedTracks(tracks: List<Track>, likedIds: Set<String>): List<Track> =
    if (likedIds.isEmpty()) emptyList() else tracks.filter { it.id in likedIds }

@Composable
private fun ArtistCollectionBar(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    iconBackground: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MuifyColors.Tile)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClickLabel = "Open $title",
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(iconBackground),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = MuifyColors.TextSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}
