package com.muify.app.ui.screens.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.MuifyIds
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.LikedSongsCover
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTrackRow
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifySpacing
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatTrackCount
import com.muify.app.ui.util.playlistDisplayDescription
import com.muify.app.ui.util.playlistDisplayName
import kotlinx.coroutines.CancellationException

/**
 * Playlist / Liked Songs detail page. A centred cover hero sits over a palette-tinted wash,
 * followed by Play / Shuffle / Download actions, an optional "Sort" pill for editable
 * playlists, and artwork-grammar track rows.
 *
 * Large playlists load 100 rows at a time: reaching the bottom requests the next 100 through
 * [MuifyViewModel.loadPlaylistPage], which resolves local library tracks first and falls back to
 * Muify Cloud for missing cloud-linked ids. Play/Shuffle and row playback still use the whole
 * playlist as their context.
 *
 * Sort mode: the hero pill flips to "Done"; rows drag vertically by their body (no handle
 * icon), are lifted while dragged, and commit through [MuifyViewModel.movePlaylistTrack] on
 * release. Tapping a row, its long-press menu, and the more button are inert while sorting;
 * Back (top bar or system) exits sort mode.
 *
 * A drag is confined to the currently composed rows: there is no edge auto-scroll yet, since
 * LazyColumn recycles an item once its slot leaves the viewport and would cancel the drag
 * coroutine mid-gesture. For taller playlists, scroll to the target area before dragging (or
 * use the row's TalkBack "Move up" / "Move down" actions); rows consume vertical drags in
 * sort mode, so scrolling still works via the hero, the top bar, or the list edges.
 */
@Composable
fun PlaylistScreen(
    vm: MuifyViewModel,
    playlistId: String,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val cloudOfflineStates = vm.cloudOfflineStates.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val s = LocalStrings.current

    val playlist = remember(library.playlists, playlistId) {
        when (playlistId) {
            "liked", MuifyIds.LIKED_PLAYLIST ->
                library.likedPlaylist ?: library.playlists.firstOrNull { it.id == playlistId }
            else -> library.playlists.firstOrNull { it.id == playlistId }
        }
    }

    if (playlist == null) {
        LaunchedEffect(ready) {
            if (ready) onBack()
        }
        Box(Modifier.fillMaxSize().background(MuifyColors.Base))
        return
    }

    val isLiked = playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST
    val likedTitle = s["playlist.liked_songs"]
    val displayPlaylistName = playlistDisplayName(playlist, s)
    val title = if (isLiked) likedTitle else displayPlaylistName
    val contextName = if (isLiked) likedTitle else displayPlaylistName
    val contextId = if (isLiked) "liked" else "playlist:${playlist.id}"
    val rowPlaylistId = if (isLiked) MuifyIds.LIKED_PLAYLIST else playlist.id
    val ownerLabel = if (playlist.owner.isBlank() || playlist.owner.equals("You", ignoreCase = true)) {
        s["common.you"]
    } else {
        playlist.owner
    }

    val totalTrackCount = playlist.trackIds.size
    var loadedCount by rememberSaveable(playlistId) { mutableIntStateOf(0) }
    val loadedThrough = minOf(loadedCount, totalTrackCount)
    var loadingPage by remember(playlistId) { mutableStateOf(false) }
    var pageError by remember(playlistId) { mutableStateOf(false) }
    var pendingOffset by remember(playlistId) { mutableStateOf<Int?>(null) }
    var lastPageEmpty by remember(playlistId) { mutableStateOf(false) }

    fun requestPage(offset: Int) {
        if (loadingPage || pageError || pendingOffset != null) return
        if (offset < 0 || offset >= totalTrackCount) return
        pendingOffset = offset
    }

    LaunchedEffect(playlistId, pendingOffset) {
        val offset = pendingOffset ?: return@LaunchedEffect
        loadingPage = true
        pageError = false
        val page = try {
            vm.loadPlaylistPage(playlistId, offset, PLAYLIST_PAGE_SIZE)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (pendingOffset == offset) {
            if (page != null) {
                loadedCount = maxOf(loadedCount, page.nextOffset)
                lastPageEmpty = page.tracks.isEmpty()
            } else {
                pageError = true
            }
            loadingPage = false
            pendingOffset = null
        }
    }
    // Opening a playlist immediately loads its first 100 rows; further pages are requested by the
    // footer when the user scrolls to the bottom.
    LaunchedEffect(playlistId, totalTrackCount) {
        if (loadedCount == 0 && totalTrackCount > 0) requestPage(0)
    }

    val playlistSummary = remember(library.tracks, playlist.trackIds) {
        var count = 0
        var duration = 0L
        for (id in playlist.trackIds) {
            val track = library.track(id) ?: continue
            count++
            duration += track.durationMs.coerceAtLeast(0L)
        }
        count to duration
    }
    val allTrackCount = playlistSummary.first
    val totalDurationMs = playlistSummary.second
    val statsText = remember(allTrackCount, totalDurationMs, s) {
        detailTrackStatsLabel(allTrackCount, totalDurationMs, s)
    }
    // Only the pages loaded so far are materialized into Rows; the rest of a 10k+ playlist is
    // never resolved, hashed or laid out until scrolled into view.
    val visibleRows: List<PlaylistRow> = remember(library.tracks, playlist.trackIds, loadedThrough) {
        val rows = ArrayList<PlaylistRow>(loadedThrough)
        for (index in 0 until loadedThrough) {
            val track = library.track(playlist.trackIds[index]) ?: continue
            rows += PlaylistRow(index, track)
        }
        rows
    }
    val hasVisibleRows = visibleRows.isNotEmpty()
    val visibleTracks = remember(visibleRows) { visibleRows.map { it.track } }
    val downloadCandidates = remember(visibleRows, library.tracks) {
        visibleTracks.filter { !vm.hasLocalAudio(it) }
    }
    val downloadsByTrackId = remember(downloads) { downloads.associateBy { it.trackId } }
    // Only playlists the local account owner created/editable can be reordered.
    val canReorder = remember(playlist, isLiked) {
        !isLiked && playlist.isEditable && playlist.owner.equals("You", ignoreCase = true)
    }
    val canSort = canReorder && totalTrackCount > 1
    // Sort mode is a per-playlist view state; leaving the screen drops it with the NavBackStackEntry.
    var sortMode by rememberSaveable(playlistId) { mutableStateOf(false) }
    val sorting = sortMode && canSort
    var dragState by remember(playlistId) { mutableStateOf<PlaylistDragState?>(null) }
    val latestTrackIds by rememberUpdatedState(playlist.trackIds)
    val rowHeightPx = with(LocalDensity.current) { MuifySpacing.row.toPx() }
    val haptics = LocalHapticFeedback.current

    // Sort mode cannot outlive editability or the second track; otherwise there is nothing to reorder.
    LaunchedEffect(canSort) {
        if (!canSort) {
            sortMode = false
            dragState = null
        }
    }
    // A drag remembers its source slot; if the playlist changes underneath it, drop the drag so
    // stale indices never reach movePlaylistTrack.
    LaunchedEffect(playlist.trackIds) {
        val active = dragState ?: return@LaunchedEffect
        if (playlist.trackIds.getOrNull(active.fromIndex) != active.trackId) {
            dragState = null
        }
    }
    BackHandler(enabled = sorting) {
        dragState = null
        sortMode = false
    }

    val artworkPalette = rememberArtworkPalette(
        coverUrl = if (isLiked) null else playlist.coverUrl,
        localPath = null,
        seed = if (isLiked) "liked-songs" else playlist.id.ifBlank { playlist.name },
    )
    val isLocalFilesPlaylist = playlist.id == MuifyIds.LOCAL_FILES_PLAYLIST
    val isTelegramPlaylist = playlist.id == MuifyIds.TELEGRAM_PLAYLIST ||
        playlist.source.equals(SourceKind.TELEGRAM, ignoreCase = true)
    val heroPalette = when {
        isLiked -> LikedHeroPalette
        isLocalFilesPlaylist -> LocalFilesHeroPalette
        isTelegramPlaylist -> TelegramHeroPalette
        else -> artworkPalette
    }

    val contextLoaded = player.currentTrackId != null && player.contextId == contextId
    val contextPlaying = player.isPlaying && player.contextId == contextId
    val shufflingContext = player.shuffle && player.contextId == contextId
    val onDownload: (() -> Unit)? = if (
        loadedThrough >= totalTrackCount && downloadCandidates.size in 1..MAX_SMART_BATCH
    ) {
        val action: () -> Unit = { vm.downloadTracksForOffline(downloadCandidates) }
        action
    } else {
        null
    }
    val onMore: (() -> Unit)? = if (isLiked) {
        null
    } else {
        val action: () -> Unit = { overlays.openPlaylistMenu(playlist.id) }
        action
    }

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    // True when the viewport is at (or one row away from) the bottom, including the paging
    // footer. Re-evaluated from LazyList layout so appending a page clears it until the user
    // scrolls through the new rows; this avoids chaining every remaining page at once.
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            layoutInfo.totalItemsCount > 0 && lastVisible >= layoutInfo.totalItemsCount - 2
        }
    }
    LaunchedEffect(
        shouldLoadMore,
        loadedThrough,
        loadingPage,
        pageError,
        totalTrackCount,
        lastPageEmpty,
        hasVisibleRows,
    ) {
        // If a page resolved no local/cloud tracks at all, stop auto-advancing and let the
        // footer offer an explicit "Load more"; otherwise a missing-heavy playlist could
        // chain through every remaining page in one go.
        val stalledOnEmptyPage = lastPageEmpty && loadedThrough > 0 && !hasVisibleRows
        if (shouldLoadMore && !loadingPage && !pageError && !stalledOnEmptyPage &&
            loadedThrough < totalTrackCount
        ) {
            requestPage(loadedThrough)
        }
    }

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
                            PlaylistCover(
                                playlist = playlist,
                                tracks = visibleTracks,
                                modifier = Modifier.matchParentSize(),
                                cornerRadius = 8.dp,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailOverline(s["playlist.overline"])
                    Spacer(Modifier.height(4.dp))
                    DetailTitle(title)
                    if (isLiked) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = s.format(
                                "playlist.liked_summary",
                                formatTrackCount(allTrackCount, s),
                            ),
                            style = MuifyType.BodySmall,
                            color = MuifyColors.TextSecondary,
                        )
                        Spacer(Modifier.height(8.dp))
                        DetailByline(owner = s["common.you"])
                    } else {
                        val displayDescription = if (isLiked) "" else playlistDisplayDescription(playlist, s)
                        if (displayDescription.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            DetailExpandableDescription(text = displayDescription)
                        }
                        Spacer(Modifier.height(8.dp))
                        DetailByline(owner = ownerLabel)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = statsText,
                            style = DetailMetaStyle,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailActionsRow(
                        isPlaying = contextPlaying,
                        onPlay = {
                            when {
                                contextLoaded -> vm.togglePlayPause()
                                isLiked -> vm.playLiked(shuffled = false)
                                else -> vm.playPlaylist(playlist.id, shuffled = false)
                            }
                        },
                        onShuffle = {
                            if (isLiked) {
                                vm.playLiked(shuffled = true)
                            } else {
                                vm.playPlaylist(playlist.id, shuffled = true)
                            }
                        },
                        shuffleActive = shufflingContext,
                        onDownload = onDownload,
                    )
                    if (canSort) {
                        Spacer(Modifier.height(MuifySpacing.xs))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SortModeButton(
                                sorting = sorting,
                                onToggle = {
                                    dragState = null
                                    sortMode = !sorting
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(MuifySpacing.xxl))
                }
            }

            if (totalTrackCount == 0) {
                item(key = "empty") {
                    PlaylistEmptyBlock(
                        isLiked = isLiked,
                        onOpenSearch = onOpenSearch,
                        onAddMusic = { overlays.addMusicOpen = true },
                    )
                }
            } else {
                if (visibleRows.isNotEmpty()) {
                    itemsIndexed(
                        items = visibleRows,
                        key = { _, row -> "track:${row.playlistIndex}:${row.track.id}" },
                        contentType = { _, _ -> "track" },
                    ) { _, row ->
                    val track = row.track
                    val playlistIndex = row.playlistIndex
                    val dragging = sorting && dragState?.trackId == track.id
                    // Sort mode strips the row's trailing download/more controls so nothing
                    // competes with the reorder gesture and the menu cannot be opened.
                    val emptyTrailing: @Composable () -> Unit = {}
                    MuifyTrackRow(
                        track = track,
                        modifier = Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .then(
                                if (sorting) {
                                    Modifier
                                        .pointerInput(playlistId, track.id) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    val fromIndex = latestTrackIds.indexOf(track.id)
                                                    if (fromIndex >= 0) {
                                                        dragState = PlaylistDragState(track.id, fromIndex)
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val active = dragState
                                                    if (active != null && active.trackId == track.id) {
                                                        active.offsetY += dragAmount.y
                                                    }
                                                },
                                                onDragEnd = {
                                                    val active = dragState
                                                    if (active != null && active.trackId == track.id) {
                                                        dragState = null
                                                        val plan = planPlaylistReorder(
                                                            trackIds = latestTrackIds,
                                                            trackId = active.trackId,
                                                            dragOffsetY = active.offsetY,
                                                            rowHeightPx = rowHeightPx,
                                                        )
                                                        if (plan != null) {
                                                            vm.movePlaylistTrack(playlistId, plan.fromIndex, plan.toIndex)
                                                        }
                                                    }
                                                },
                                                onDragCancel = {
                                                    if (dragState?.trackId == track.id) dragState = null
                                                },
                                            )
                                        }
                                        .semantics {
                                            // Drag gestures are unavailable to TalkBack, so expose
                                            // equivalent one-step moves on the focused row and resolve
                                            // the index from the live playlist when each action runs.
                                            val rowIndex = playlist.trackIds.indexOf(track.id)
                                            customActions = buildList {
                                                if (rowIndex > 0) {
                                                    add(
                                                        CustomAccessibilityAction(s["playlist.move_up"]) {
                                                            val from = latestTrackIds.indexOf(track.id)
                                                            if (from > 0) {
                                                                vm.movePlaylistTrack(playlistId, from, from - 1)
                                                                true
                                                            } else {
                                                                false
                                                            }
                                                        },
                                                    )
                                                }
                                                if (rowIndex in 0 until playlist.trackIds.lastIndex) {
                                                    add(
                                                        CustomAccessibilityAction(s["playlist.move_down"]) {
                                                            val from = latestTrackIds.indexOf(track.id)
                                                            if (from >= 0 && from < latestTrackIds.lastIndex) {
                                                                vm.movePlaylistTrack(playlistId, from, from + 1)
                                                                true
                                                            } else {
                                                                false
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                } else {
                                    Modifier
                                },
                            )
                            .graphicsLayer {
                                val active = dragState
                                val isDragged = dragging && active?.trackId == track.id
                                translationY = if (isDragged) active?.offsetY ?: 0f else 0f
                                shadowElevation = if (isDragged) 18f else 0f
                            },
                        onClick = {
                            if (!sorting) {
                                vm.activateTrack(
                                    track = track,
                                    contextTracks = library.tracksFor(playlist),
                                    contextName = contextName,
                                    contextId = contextId,
                                )
                            }
                        },
                        onMoreClick = {
                            if (!sorting) {
                                overlays.openTrackMenu(
                                    track = track,
                                    playlistId = rowPlaylistId,
                                    playlistIndex = playlistIndex,
                                )
                            }
                        },
                        onLongClick = {
                            if (!sorting) {
                                overlays.openTrackMenu(
                                    track = track,
                                    playlistId = rowPlaylistId,
                                    playlistIndex = playlistIndex,
                                )
                            }
                        },
                        onDownloadClick = {
                            if (!sorting) vm.downloadTrackForOffline(track)
                        },
                        isCurrent = player.currentTrackId == track.id,
                        isPlaying = player.isPlaying,
                        download = downloadsByTrackId[track.id],
                        smartDownload = smartDownloads[track.id],
                        cloudState = vm.trackCloudUiState(track, cloudOfflineStates.value[track.id]),
                        cloudProgress = cloudOfflineStates.value[track.id]?.progress,
                        cloudRequest = vm.trackCloudRequest(track),
                        trailing = if (sorting) emptyTrailing else null,
                        swipeToQueueEnabled = !sorting,
                    )
                    }
                }
                val showPagingFooter = loadedThrough < totalTrackCount || loadingPage || pageError
                if (showPagingFooter) {
                    item(key = "paging-footer") {
                        PlaylistPagingFooter(
                            loading = loadingPage,
                            error = pageError,
                            emptySoFar = visibleRows.isEmpty(),
                            canLoadMore = loadedThrough < totalTrackCount,
                            onRetry = {
                                pageError = false
                                requestPage(loadedThrough)
                            },
                            onLoadMore = { requestPage(loadedThrough) },
                            stalledOnEmptyPage = lastPageEmpty && loadedThrough > 0 && !hasVisibleRows,
                        )
                    }
                } else if (visibleRows.isEmpty()) {
                    item(key = "empty") {
                        PlaylistEmptyBlock(
                            isLiked = isLiked,
                            onOpenSearch = onOpenSearch,
                            onAddMusic = { overlays.addMusicOpen = true },
                        )
                    }
                }
            }
        }

        DetailTopBar(
            title = title,
            scrolled = scrolled,
            onBack = {
                if (sorting) {
                    dragState = null
                    sortMode = false
                } else {
                    onBack()
                }
            },
            onMore = onMore,
            moreContentDescription = s["playlist.options"],
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

/**
 * A playlist row together with its absolute index in [Playlist.trackIds]. Preserving the
 * playlist index keeps context-menu actions (remove/undo) correct across paged loading.
 */
private data class PlaylistRow(val playlistIndex: Int, val track: Track)

@Composable
private fun PlaylistEmptyBlock(
    isLiked: Boolean,
    onOpenSearch: () -> Unit,
    onAddMusic: () -> Unit,
) {
    val s = LocalStrings.current
    if (isLiked) {
        DetailPlaylistEmptyBlock(
            title = s["playlist.liked_empty_title"],
            helper = s["playlist.liked_empty_helper"],
            primaryLabel = s["common.search"],
            onPrimary = onOpenSearch,
        )
    } else {
        DetailPlaylistEmptyBlock(
            title = s["playlist.empty_title"],
            helper = s["playlist.empty_helper"],
            primaryLabel = s["common.search"],
            onPrimary = onOpenSearch,
            secondaryLabel = s["playlist.import_music"],
            onSecondary = onAddMusic,
        )
    }
}

/**
 * Footer status for playlist pagination (spinner or retry). Page requests are driven by the
 * list's bottom-reached layout state so they fire once per scroll position.
 */
@Composable
private fun PlaylistPagingFooter(
    loading: Boolean,
    error: Boolean,
    emptySoFar: Boolean,
    canLoadMore: Boolean,
    stalledOnEmptyPage: Boolean,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val s = LocalStrings.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MuifyColors.Green,
                    strokeWidth = 2.dp,
                )
                if (emptySoFar) {
                    Text(
                        text = s["playlist.loading_tracks"],
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
            error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = s["playlist.load_more_error"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                MuifyPillButton(
                    text = s["common.retry"],
                    onClick = onRetry,
                    filled = true,
                )
            }
            stalledOnEmptyPage -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = s["playlist.last_page_empty"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                MuifyPillButton(
                    text = s["playlist.load_more"],
                    onClick = onLoadMore,
                    filled = true,
                )
            }
            canLoadMore -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MuifyColors.Green,
                    strokeWidth = 2.dp,
                )
                if (emptySoFar) {
                    Text(
                        text = s["playlist.loading_tracks"],
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }
            else -> Unit
        }
    }
}

/**
 * Hero action pill that enters playlist sort mode. It reads as an outlined "Sort" pill next
 * to the action row while browsing and flips to a filled "Done" pill while reordering, so
 * the active mode and its exit are both obvious. TalkBack hears the label plus mode state.
 */
@Composable
private fun SortModeButton(
    sorting: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    MuifyPillButton(
        text = if (sorting) s["common.done"] else s["playlist.sort"],
        onClick = onToggle,
        modifier = modifier.semantics {
            stateDescription = if (sorting) s["playlist.sort_mode_on"] else s["playlist.sort_mode_off"]
        },
        filled = sorting,
        leadingIcon = if (sorting) Icons.Rounded.Check else Icons.Rounded.SwapVert,
    )
}

private const val MAX_SMART_BATCH = 25

/** Hero washes matching the bespoke Local Files / Telegram cover sleeves. */
private val LocalFilesHeroPalette: List<Color> = listOf(
    MuifyColors.LocalFilesCoverStart,
    MuifyColors.Green,
    MuifyColors.Base,
)
private val TelegramHeroPalette: List<Color> = listOf(
    MuifyColors.TelegramCoverStart,
    MuifyColors.Info,
    MuifyColors.Base,
)

/**
 * Tracks the row picked up in playlist sort mode. [offsetY] lives in its own snapshot float
 * so per-frame drag events invalidate only the dragged row's graphics layer, not composition.
 * [fromIndex] is re-checked against the live playlist on every change so external edits can
 * drop the gesture instead of moving a stale slot.
 */
@Stable
private class PlaylistDragState(
    val trackId: String,
    val fromIndex: Int,
) {
    private val offsetState = mutableFloatStateOf(0f)

    var offsetY: Float
        get() = offsetState.floatValue
        set(value) {
            offsetState.floatValue = value
        }
}
