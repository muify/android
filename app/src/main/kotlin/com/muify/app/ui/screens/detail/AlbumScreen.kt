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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Album
import com.muify.app.search.MuSearch
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.SectionHeader
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatTrackCount
import java.util.Locale

private val AlbumYearRegex = Regex("(\\d{4})")

/**
 * Album detail page: dynamic-tinted cover hero with a tappable artist link, type overline,
 * genre pills, expandable description, Play / Shuffle / Download actions, numbered track rows
 * in album order, a deduped "More by" shelf, and a licence/label/enrichment footer.
 */
@Composable
fun AlbumScreen(
    vm: MuifyViewModel,
    albumId: String,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit = {},
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val s = LocalStrings.current

    val album = remember(library.tracks, library.albumProfiles, albumId) {
        library.albums.firstOrNull { it.id == albumId }
    }
    val tracks = remember(library.tracks, album) {
        album?.trackIds?.mapNotNull { library.track(it) }.orEmpty()
    }

    if (album == null || tracks.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        Box(Modifier.fillMaxSize().background(MuifyColors.Base))
        return
    }

    // Fetch the complete catalog tracklist on first open (and when stale) so songs not yet in
    // the library appear as metadata-only rows with a download affordance.
    var tracklistLoading by remember(albumId) { mutableStateOf(false) }
    LaunchedEffect(albumId) {
        if (vm.albumNeedsTracklist(albumId)) {
            tracklistLoading = true
            runCatching { vm.ensureAlbumTracklist(albumId) }
            tracklistLoading = false
        }
    }

    val coverUrl = if (album.coverIsLocal) null else album.coverUrl
    val localPath = if (album.coverIsLocal) album.coverUrl else null
    val palette = rememberArtworkPalette(coverUrl = coverUrl, localPath = localPath, seed = album.id)
    val totalDurationMs = remember(tracks) { tracks.sumOf { it.durationMs } }
    val releaseYear = remember(album.year, album.releaseDate) { albumReleaseYear(album) }
    val metaText = remember(releaseYear, tracks.size, totalDurationMs, album.label, s) {
        buildList {
            releaseYear?.let { add(it.toString()) }
            add(detailTrackStatsLabel(tracks.size, totalDurationMs, s))
            album.label?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }.joinToString(" • ")
    }
    val overline = album.albumType?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
        ?: s["album.overline"]
    val metaPills = remember(album.genres, album.tags) {
        albumMetaPills(album.genres, album.tags)
    }
    val descriptionText = remember(album.description) {
        album.description?.trim()?.takeIf { it.isNotEmpty() }
    }
    val labelText = remember(album.label) {
        album.label?.trim()?.takeIf { it.isNotEmpty() }
    }
    val metadataCaption = remember(album.isEnriched, album.enrichmentSources, s) {
        if (album.isEnriched) albumMetadataCaption(album.enrichmentSources, s) else null
    }
    val moreByArtist = remember(library.tracks, library.albumProfiles, album) {
        val artistId = album.primaryArtistId
        if (artistId == null) {
            emptyList()
        } else {
            val currentKey = MuSearch.normalizeText(album.title)
            library.albumsForArtist(artistId)
                .filter { it.id != album.id }
                .filterNot { MuSearch.normalizeText(it.title) == currentKey }
                .distinctBy { MuSearch.normalizeText(it.title) }
        }
    }
    val downloadCandidates = remember(tracks, library.tracks) {
        tracks.filter { !vm.hasLocalAudio(it) }
    }
    val downloadsByTrackId = remember(downloads) { downloads.associateBy { it.trackId } }

    val contextId = "album:${album.id}"
    val contextLoaded = player.currentTrackId != null && player.contextId == contextId
    val contextPlaying = player.isPlaying && player.contextId == contextId
    val shufflingContext = player.shuffle && player.contextId == contextId
    val onDownload: (() -> Unit)? = if (downloadCandidates.size in 1..MAX_SMART_BATCH) {
        val action: () -> Unit = { vm.downloadTracksForOffline(downloadCandidates) }
        action
    } else {
        null
    }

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
                    DetailHeroCover {
                        CoverArt(
                            coverUrl = coverUrl,
                            localPath = localPath,
                            contentDescription = album.title,
                            modifier = Modifier.matchParentSize(),
                            cornerRadius = 8.dp,
                            shape = RoundedCornerShape(8.dp),
                            seed = album.id,
                            fallbackIcon = Icons.Rounded.Album,
                            iconSize = 56.dp,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailOverline(overline)
                    Spacer(Modifier.height(4.dp))
                    DetailTitle(album.title)

                    val artistId = album.primaryArtistId
                    val artistInteraction = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                interactionSource = artistInteraction,
                                indication = ripple(color = Color.White),
                                enabled = artistId != null,
                                role = Role.Button,
                                onClick = { if (artistId != null) onOpenArtist(artistId) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = album.artistLine,
                            style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = MuifyColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Text(
                        text = metaText,
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                    )
                    if (metaPills.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        AlbumMetaPillRow(labels = metaPills)
                    }
                    if (descriptionText != null) {
                        Spacer(Modifier.height(10.dp))
                        AlbumExpandableDescription(text = descriptionText)
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailActionsRow(
                        isPlaying = contextPlaying,
                        onPlay = {
                            if (contextLoaded) vm.togglePlayPause()
                            else vm.playAlbum(album.id, shuffled = false)
                        },
                        onShuffle = { vm.playAlbum(album.id, shuffled = true) },
                        shuffleActive = shufflingContext,
                        onDownload = onDownload,
                        cloudRequest = onDownload != null && downloadCandidates.isNotEmpty() &&
                            vm.albumCloudRequest(downloadCandidates),
                    )
                    if (downloadCandidates.isNotEmpty() && !tracklistLoading) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = s.plural(
                                downloadCandidates.size,
                                "album.download_hint.one",
                                "album.download_hint.many",
                            ),
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            if (tracklistLoading) {
                item(key = "tracklist-loading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MuifyColors.Green,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = s["album.loading_tracklist"],
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                }
            }

            itemsIndexed(
                items = tracks,
                key = { index, track -> "track:$index:${track.id}" },
                contentType = { _, _ -> "track" },
            ) { index, track ->
                MuifyTrackRow(
                    track = track,
                    onClick = {
                        vm.activateTrack(
                            track = track,
                            contextTracks = tracks,
                            contextName = album.title,
                            contextId = contextId,
                        )
                    },
                    onMoreClick = { overlays.openTrackMenu(track) },
                    onDownloadClick = { vm.downloadTrackForOffline(track) },
                    onLongClick = { overlays.openTrackMenu(track) },
                    index = index,
                    indexLabel = (track.trackNumber.takeIf { it > 0 } ?: (index + 1)).toString(),
                    isCurrent = player.currentTrackId == track.id,
                    isPlaying = player.isPlaying,
                    download = downloadsByTrackId[track.id],
                    smartDownload = smartDownloads[track.id],
                    cloudState = vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]),
                    cloudProgress = cloudOfflineStates.value[track.id]?.progress,
                    cloudRequest = vm.trackCloudRequest(track),
                )
            }

            if (moreByArtist.isNotEmpty()) {
                item(key = "more-header") {
                    SectionHeader(
                        title = s.format("album.more_by", album.artistLine),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                item(key = "more") {
                    DetailShelf {
                        items(moreByArtist, key = { it.id }) { other ->
                            DetailAlbumCard(
                                album = other,
                                onClick = { onOpenAlbum(other.id) },
                            )
                        }
                    }
                }
            }

            if (releaseYear != null || labelText != null || metadataCaption != null || album.tracklistComplete) {
                item(key = "footer") {
                    Column(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
                    ) {
                        if (releaseYear != null) {
                            Text(
                                text = "© $releaseYear ${album.artistLine}",
                                style = MuifyType.Caption,
                                color = MuifyColors.TextSecondary,
                            )
                        }
                        if (labelText != null) {
                            if (releaseYear != null) Spacer(Modifier.height(2.dp))
                            Text(
                                text = "℗ $labelText",
                                style = MuifyType.Caption,
                                color = MuifyColors.TextSecondary,
                            )
                        }
                        if (album.tracklistComplete) {
                            if (releaseYear != null || labelText != null) Spacer(Modifier.height(2.dp))
                            Text(
                                text = s.format("album.complete_tracklist", formatTrackCount(tracks.size, s)),
                                style = MuifyType.Caption,
                                color = MuifyColors.TextSecondary,
                            )
                        }
                        if (metadataCaption != null) {
                            if (releaseYear != null || labelText != null || album.tracklistComplete) Spacer(Modifier.height(2.dp))
                            Text(
                                text = metadataCaption,
                                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                                color = MuifyColors.TextSecondary.copy(alpha = 0.78f),
                            )
                        }
                    }
                }
            }
        }

        DetailTopBar(
            title = album.title,
            scrolled = scrolled,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopStart),
            onMore = { vm.refreshAlbum(album.id) },
            moreContentDescription = s["album.refresh_metadata"],
            moreIcon = Icons.Rounded.Refresh,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Meta pills, expandable description, footer caption helpers
// ---------------------------------------------------------------------------------------------

@Composable
private fun AlbumMetaPillRow(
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
private fun AlbumExpandableDescription(
    text: String,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    var expanded by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val canExpand = text.length > 140 || overflows
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MuifyType.BodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = MuifyColors.TextSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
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
                    text = if (expanded) s["detail.less"] else s["detail.more"],
                    style = MuifyType.BodySmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun albumReleaseYear(album: Album): Int? {
    album.year?.takeIf { it > 0 }?.let { return it }
    val date = album.releaseDate?.trim().orEmpty()
    return AlbumYearRegex.find(date)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
}

private fun albumMetaPills(genres: List<String>, tags: List<String>): List<String> =
    (genres + tags)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .take(8)

private fun albumMetadataCaption(sources: List<String>, strings: AppStrings): String {
    val names = sources.map { albumSourceName(it, strings) }.filter { it.isNotBlank() }.distinct()
    return if (names.isEmpty()) {
        strings["album.metadata_enriched"]
    } else {
        strings.format("album.metadata_sources", names.joinToString(", "))
    }
}

private fun albumSourceName(raw: String, strings: AppStrings): String {
    val key = raw.trim().lowercase(Locale.ROOT)
    return when (key) {
        "" -> ""
        "bundled" -> strings["album.source_bundled"]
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

private const val MAX_SMART_BATCH = 25
