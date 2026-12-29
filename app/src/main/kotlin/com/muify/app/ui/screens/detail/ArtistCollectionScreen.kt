package com.muify.app.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Track
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.LikedSongsCover
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType

const val ARTIST_COLLECTION_DOWNLOADED = "downloaded"
const val ARTIST_COLLECTION_LIKED = "liked"

/**
 * Spotify-style list view reached from the Downloaded / Liked bars on an artist page.
 *
 * Mirrors the playlist detail layout: palette-tinted hero with a large cover, overline, title,
 * artist byline, track stats, Play / Shuffle actions, and the artist's track rows. Tapping a
 * bar on the artist page opens this view instead of starting playback.
 */
@Composable
fun ArtistCollectionScreen(
    vm: MuifyViewModel,
    artistId: String,
    kind: String,
    onBack: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val s = LocalStrings.current

    val isLiked = kind == ARTIST_COLLECTION_LIKED
    val profile = library.artistProfiles[artistId]
    val artist = remember(library.tracks, library.artistProfiles, artistId) {
        library.artists.firstOrNull { it.id == artistId }
    }
    val artistName = artist?.name?.takeIf { it.isNotBlank() }
        ?: profile?.name?.takeIf { it.isNotBlank() }
        ?: s["common.unknown_artist"]

    val tracks = remember(library.tracks, library.playlists, artistId, kind) {
        when (kind) {
            ARTIST_COLLECTION_LIKED -> {
                // Preserve the Liked Songs playlist order, exactly like the Liked Songs page.
                val liked = library.likedPlaylist
                liked?.trackIds
                    ?.mapNotNull { id -> library.track(id) }
                    ?.filter { track -> track.artists.any { it.id == artistId } }
                    .orEmpty()
            }
            ARTIST_COLLECTION_DOWNLOADED -> {
                val artistTracks = library.tracks.filter { track ->
                    track.artists.any { it.id == artistId }
                }
                artistDownloadedTracks(artistTracks)
                    .sortedWith(compareByDescending<Track> { it.addedAt }.thenBy { it.title.lowercase() })
            }
            else -> emptyList()
        }
    }

    val title = if (isLiked) s["collection.liked_title"] else s["collection.downloaded_title"]
    val contextName = "$artistName · $title"
    val contextId = "artist:$artistId:$kind"
    val totalDurationMs = remember(tracks) { tracks.sumOf { it.durationMs } }
    val statsText = remember(tracks.size, totalDurationMs, s) {
        detailTrackStatsLabel(tracks.size, totalDurationMs, s)
    }
    val downloadsByTrackId = remember(downloads) { downloads.associateBy { it.trackId } }

    val artistCoverLocal = artist?.coverUrl?.takeIf { artist.coverIsLocal }
    val artistCoverRemote = artist?.coverUrl?.takeIf { !artist.coverIsLocal } ?: profile?.imageUrl
    val palette = rememberArtworkPalette(
        coverUrl = artistCoverRemote,
        localPath = artistCoverLocal,
        seed = artistId,
    )
    val heroPalette = if (isLiked) LikedHeroPalette else palette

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
                DetailHero(palette = heroPalette) {
                    DetailHeroCover {
                        if (isLiked) {
                            LikedSongsCover(
                                modifier = Modifier.matchParentSize(),
                                cornerRadius = 8.dp,
                            )
                        } else {
                            DownloadedCover(modifier = Modifier.matchParentSize())
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailOverline(s["collection.artist_overline"])
                    Spacer(Modifier.height(4.dp))
                    DetailTitle(title)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isLiked) {
                            s.format("collection.liked_subtitle", artistName)
                        } else {
                            s.format("collection.downloaded_subtitle", artistName)
                        },
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    DetailByline(owner = artistName)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = statsText,
                        style = DetailMetaStyle,
                        color = MuifyColors.TextSecondary,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (tracks.isNotEmpty()) {
                        DetailActionsRow(
                            isPlaying = contextPlaying,
                            onPlay = {
                                if (contextLoaded) vm.togglePlayPause()
                                else vm.playCollection(tracks, contextName, contextId, shuffled = false)
                            },
                            onShuffle = { vm.playCollection(tracks, contextName, contextId, shuffled = true) },
                            shuffleActive = shufflingContext,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            if (tracks.isEmpty()) {
                item(key = "empty") {
                    DetailPlaylistEmptyBlock(
                        title = if (isLiked) {
                            s.format("collection.liked_empty_title", artistName)
                        } else {
                            s.format("collection.downloaded_empty_title", artistName)
                        },
                        helper = if (isLiked) {
                            s["collection.liked_empty_helper"]
                        } else {
                            s["collection.downloaded_empty_helper"]
                        },
                        primaryLabel = s["collection.back_to_artist"],
                        onPrimary = onBack,
                    )
                }
            } else {
                itemsIndexed(
                    items = tracks,
                    key = { index, track -> "collection:$kind:$index:${track.id}" },
                    contentType = { _, _ -> "track" },
                ) { _, track ->
                    MuifyTrackRow(
                        track = track,
                        onClick = {
                            vm.activateTrack(
                                track = track,
                                contextTracks = tracks,
                                contextName = contextName,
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
                        cloudRequest = vm.trackCloudRequest(track),
                    )
                }
            }
        }

        DetailTopBar(
            title = title,
            scrolled = scrolled,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

@Composable
private fun DownloadedCover(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(MuifyColors.GreenPressed, MuifyColors.LocalFilesCoverStart),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.DownloadDone,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(96.dp),
        )
    }
}
