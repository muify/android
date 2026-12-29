package com.muify.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Track
import com.muify.app.model.formatDuration
import com.muify.app.source.ArchiveItem
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CircleOutlineButton
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.EqualizerBars
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.PlayFab
import com.muify.app.ui.components.ScreenTopBar
import com.muify.app.ui.components.rememberSeedGradient
import com.muify.app.ui.components.rtlMirror
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.CancellationException

private const val DescriptionCollapsedLines = 4

private enum class ArchiveDownloadVisual { REMOTE, DOWNLOADING, DONE }

/**
 * Internet Archive release page, styled like a Spotify album: dynamic seed-gradient hero with
 * cover, overline, title, creator, meta + licence badge, expandable description, source link,
 * Play / Shuffle / Download actions, and a track list whose rows mirror download state and
 * start / play / cancel / retry in place.
 */
@Composable
fun ArchiveScreen(
    vm: MuifyViewModel,
    identifier: String,
    onBack: () -> Unit,
) {
    val strings = LocalStrings.current
    var retryKey by remember(identifier) { mutableIntStateOf(0) }
    var loadState by remember(identifier) { mutableStateOf<ArchiveLoadState>(ArchiveLoadState.Loading) }

    LaunchedEffect(identifier, retryKey) {
        loadState = ArchiveLoadState.Loading
        loadState = try {
            ArchiveLoadState.Success(vm.fetchArchiveItem(identifier))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ArchiveLoadState.Error(archiveErrorMessage(error, strings))
        }
    }

    when (val current = loadState) {
        ArchiveLoadState.Loading -> ArchiveLoading(onBack = onBack)
        is ArchiveLoadState.Error -> ArchiveErrorState(
            message = current.message,
            onBack = onBack,
            onRetry = {
                loadState = ArchiveLoadState.Loading
                retryKey += 1
            },
        )
        is ArchiveLoadState.Success -> {
            val item = current.item
            if (item.tracks.isEmpty()) {
                ArchiveNoTracksState(onBack = onBack)
            } else {
                ArchiveContent(vm = vm, item = item, onBack = onBack)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Loading / error / empty states
// ---------------------------------------------------------------------------------------------

@Composable
private fun ArchiveLoading(onBack: () -> Unit) {
    val strings = LocalStrings.current
    Box(Modifier.fillMaxSize().background(MuifyColors.Base)) {
        IconButton48(
            icon = Icons.AutoMirrored.Rounded.ArrowBackIos,
            contentDescription = strings["common.back"],
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 8.dp, top = 4.dp),
            iconSize = 20.dp,
        )
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = MuifyColors.Green,
                strokeWidth = 3.dp,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = strings["archive.loading"],
                style = MuifyType.Body,
                color = MuifyColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ArchiveErrorState(
    message: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    val strings = LocalStrings.current
    Column(Modifier.fillMaxSize().background(MuifyColors.Base)) {
        ScreenTopBar(title = "", onBack = onBack)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            EmptyState(
                icon = Icons.Rounded.ErrorOutline,
                title = strings["archive.error.title"],
                subtitle = message,
                primaryLabel = strings["common.retry"],
                onPrimary = onRetry,
                secondaryLabel = strings["common.back"],
                onSecondary = onBack,
            )
        }
    }
}

@Composable
private fun ArchiveNoTracksState(onBack: () -> Unit) {
    val strings = LocalStrings.current
    Column(Modifier.fillMaxSize().background(MuifyColors.Base)) {
        ScreenTopBar(title = "", onBack = onBack)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            EmptyState(
                icon = Icons.Rounded.MusicNote,
                title = strings["archive.empty.title"],
                subtitle = strings["archive.empty.subtitle"],
                secondaryLabel = strings["common.back"],
                onSecondary = onBack,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Loaded release
// ---------------------------------------------------------------------------------------------

@Composable
private fun ArchiveContent(
    vm: MuifyViewModel,
    item: ArchiveItem,
    onBack: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val uriHandler = LocalUriHandler.current
    val strings = LocalStrings.current

    val tracks = item.tracks
    val coverUrl = remember(item.coverUrl) { item.coverUrl.takeIf { it.isNotBlank() } }
    val heroPalette = rememberSeedGradient(item.identifier)

    // Library changes when a download lands, so re-resolve playability whenever it updates.
    val playableIds = remember(library, tracks) {
        archivePlayableIds(tracks) { trackId -> vm.hasLocalAudio(trackId) }
    }
    val tasksByTrack = remember(downloads) { downloads.associateBy { it.trackId } }
    val progress = remember(tracks, tasksByTrack, playableIds) {
        archiveDownloadProgress(tracks, tasksByTrack, playableIds)
    }

    val playableCount = playableIds.size
    val hasPlayable = playableCount > 0
    val allDownloaded = playableCount >= tracks.size
    val hasDownloadable = progress.hasPending

    val archiveContextId = remember(item.identifier) { "archive:${item.identifier}" }
    val contextLoaded = player.currentTrackId != null && player.contextId == archiveContextId
    val contextPlaying = player.isPlaying && player.contextId == archiveContextId
    val shufflingContext = player.shuffle && player.contextId == archiveContextId

    val downloadVisual = when {
        progress.isActive -> ArchiveDownloadVisual.DOWNLOADING
        allDownloaded -> ArchiveDownloadVisual.DONE
        else -> ArchiveDownloadVisual.REMOTE
    }

    val onOpenSource: () -> Unit = {
        if (isWebUrl(item.pageUrl)) {
            runCatching { uriHandler.openUri(item.pageUrl) }
                .onFailure { vm.showMessage(strings["archive.open_source_failed"]) }
        }
    }

    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Box(Modifier.fillMaxSize().background(MuifyColors.Base)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "hero", contentType = "hero") {
                ArchiveHero(
                    item = item,
                    coverUrl = coverUrl,
                    palette = heroPalette,
                    isPlaying = contextPlaying,
                    shuffleActive = shufflingContext,
                    shuffleEnabled = hasPlayable,
                    downloadVisual = downloadVisual,
                    downloadEnabled = hasDownloadable,
                    onPlay = {
                        if (contextLoaded) vm.togglePlayPause() else vm.playArchiveItem(item)
                    },
                    onShuffle = {
                        vm.playCollection(tracks, item.title, archiveContextId, shuffled = true)
                    },
                    onDownload = { vm.enqueueAlbumDownload(item) },
                    onOpenSource = onOpenSource,
                )
            }

            if (progress.isActive) {
                item(key = "download-progress", contentType = "progress") {
                    ArchiveDownloadBanner(
                        progress = progress,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
            }

            itemsIndexed(
                items = tracks,
                key = { index, track -> "track:$index:${track.id}" },
                contentType = { _, _ -> "track" },
            ) { _, track ->
                val playable = track.id in playableIds
                val rowState = archiveRowState(isPlayable = playable, task = tasksByTrack[track.id])
                val isCurrent = player.currentTrackId == track.id
                ArchiveTrackRow(
                    track = track,
                    coverUrl = coverUrl,
                    seed = item.identifier,
                    rowState = rowState,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && player.isPlaying,
                    onPrimaryClick = {
                        when (rowState.status) {
                            ArchiveRowStatus.PLAYABLE -> vm.playArchiveItem(item, track.id)
                            ArchiveRowStatus.FAILED -> vm.retryDownload(track.id)
                            ArchiveRowStatus.REMOTE -> vm.downloadTrack(track)
                            ArchiveRowStatus.DOWNLOADING -> Unit
                        }
                    },
                    onLongClick = if (playable) {
                        { overlays.openTrackMenu(library.track(track.id) ?: track) }
                    } else {
                        null
                    },
                    onDownloadClick = { vm.downloadTrack(track) },
                    onCancelClick = { vm.cancelDownload(track.id) },
                    onRetryClick = { vm.retryDownload(track.id) },
                )
            }

            item(key = "footer", contentType = "footer") {
                ArchiveFooter(
                    item = item,
                    playableCount = playableCount,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp),
                )
            }
        }

        DetailTopBar(
            title = item.title,
            scrolled = scrolled,
            onBack = onBack,
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}

@Composable
private fun ArchiveHero(
    item: ArchiveItem,
    coverUrl: String?,
    palette: List<Color>,
    isPlaying: Boolean,
    shuffleActive: Boolean,
    shuffleEnabled: Boolean,
    downloadVisual: ArchiveDownloadVisual,
    downloadEnabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
    onOpenSource: () -> Unit,
) {
    val strings = LocalStrings.current
    val description = remember(item.description) { item.description.trim() }
    DetailHero(palette = palette) {
        DetailHeroCover {
            CoverArt(
                coverUrl = coverUrl,
                contentDescription = strings.format("archive.cover_description", item.title),
                modifier = Modifier.matchParentSize(),
                cornerRadius = 8.dp,
                shape = RoundedCornerShape(8.dp),
                seed = item.identifier,
                fallbackIcon = Icons.Rounded.Album,
                iconSize = 56.dp,
            )
        }
        Spacer(Modifier.height(16.dp))
        DetailOverline("INTERNET ARCHIVE")
        Spacer(Modifier.height(4.dp))
        DetailTitle(item.title)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.creator,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ArchiveMetaRow(item = item)
        if (description.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            ArchiveDescription(identifier = item.identifier, text = description)
        }
        if (isWebUrl(item.pageUrl)) {
            Spacer(Modifier.height(4.dp))
            SourcePageLink(onClick = onOpenSource)
        }
        Spacer(Modifier.height(16.dp))
        ArchiveActionsRow(
            isPlaying = isPlaying,
            shuffleActive = shuffleActive,
            shuffleEnabled = shuffleEnabled,
            downloadVisual = downloadVisual,
            downloadEnabled = downloadEnabled,
            onPlay = onPlay,
            onShuffle = onShuffle,
            onDownload = onDownload,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveMetaRow(item: ArchiveItem) {
    val strings = LocalStrings.current
    val meta = remember(item.year, item.tracks, strings) { archiveMetaLine(item.year, item.tracks, strings) }
    val license = item.licenseLabel.trim().ifEmpty { strings["archive.license_unspecified"] }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (meta.isNotBlank()) {
            Box(
                modifier = Modifier.heightIn(min = 24.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = meta,
                    style = DetailMetaStyle,
                    color = MuifyColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LicenseBadge(label = license)
    }
}

@Composable
private fun LicenseBadge(label: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MuifyColors.WhiteOverlay12)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArchiveDescription(
    identifier: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(identifier) { mutableStateOf(false) }
    var overflows by remember(identifier, text) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else DescriptionCollapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!expanded) {
                    val hasOverflow = layout.hasVisualOverflow
                    if (hasOverflow != overflows) overflows = hasOverflow
                }
            },
        )
        if (overflows || expanded) {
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
                    text = if (expanded) strings["detail.less"] else strings["detail.more"],
                    style = MuifyType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SourcePageLink(onClick: () -> Unit) {
    val strings = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = strings["archive.view_source"],
            style = MuifyType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Rounded.OpenInNew,
            contentDescription = null,
            tint = MuifyColors.TextPrimary,
            modifier = Modifier
                .size(16.dp)
                .rtlMirror(),
        )
    }
}

@Composable
private fun ArchiveActionsRow(
    isPlaying: Boolean,
    shuffleActive: Boolean,
    shuffleEnabled: Boolean,
    downloadVisual: ArchiveDownloadVisual,
    downloadEnabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PlayFab(
            size = 56.dp,
            isPlaying = isPlaying,
            onClick = onPlay,
            contentDescription = strings[if (isPlaying) "archive.pause_release" else "archive.play_release"],
        )
        CircleOutlineButton(
            icon = Icons.Rounded.Shuffle,
            contentDescription = strings["archive.shuffle_release"],
            onClick = onShuffle,
            enabled = shuffleEnabled,
            active = shuffleActive,
            showActiveDot = shuffleActive,
        )
        CircleOutlineButton(
            icon = when (downloadVisual) {
                ArchiveDownloadVisual.DONE -> Icons.Rounded.DownloadDone
                else -> Icons.Rounded.DownloadForOffline
            },
            contentDescription = strings[
                when (downloadVisual) {
                    ArchiveDownloadVisual.DONE -> "archive.all_downloaded"
                    ArchiveDownloadVisual.DOWNLOADING -> "archive.downloading_release"
                    ArchiveDownloadVisual.REMOTE -> "archive.download_release"
                },
            ],
            onClick = onDownload,
            enabled = downloadEnabled,
            active = downloadVisual != ArchiveDownloadVisual.REMOTE,
        )
    }
}

@Composable
private fun ArchiveDownloadBanner(
    progress: ArchiveDownloadProgress,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudDownload,
                contentDescription = null,
                tint = MuifyColors.Green,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = progress.label(strings),
                style = DetailMetaStyle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val percent = progress.percent
            if (percent != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.format("archive.download.percent", percent),
                    style = MuifyType.Time,
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        ArchiveLinearProgress(
            fraction = progress.fraction,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ArchiveLinearProgress(
    fraction: Float?,
    modifier: Modifier = Modifier,
) {
    val barModifier = modifier
        .fillMaxWidth()
        .height(4.dp)
        .clip(RoundedCornerShape(2.dp))
    if (fraction == null) {
        LinearProgressIndicator(
            modifier = barModifier,
            color = MuifyColors.Green,
            trackColor = MuifyColors.ProgressTrack,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    } else {
        val clamped = fraction.coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { clamped },
            modifier = barModifier,
            color = MuifyColors.Green,
            trackColor = MuifyColors.ProgressTrack,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Track rows
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArchiveTrackRow(
    track: Track,
    coverUrl: String?,
    seed: String,
    rowState: ArchiveRowState,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPrimaryClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    val rowModifier = modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .then(
            when {
                rowState.status == ArchiveRowStatus.DOWNLOADING -> Modifier
                onLongClick != null -> Modifier.combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onPrimaryClick,
                    onLongClick = onLongClick,
                )
                else -> Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onPrimaryClick,
                )
            },
        )
        .then(
            if (isCurrent) {
                Modifier.semantics {
                    stateDescription = strings[if (isPlaying) "archive.now_playing" else "common.paused"]
                }
            } else {
                Modifier
            },
        )
        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(48.dp)) {
            CoverArt(
                coverUrl = coverUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                cornerRadius = 4.dp,
                seed = seed,
                iconSize = 20.dp,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(2.dp)
                        .size(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    EqualizerBars(
                        playing = isPlaying,
                        modifier = Modifier.size(width = 15.dp, height = 13.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MuifyType.RowTitle,
                color = if (isCurrent) MuifyColors.Green else MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = track.artistLine,
                style = MuifyType.RowSubtitle,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val failure = rowState.failureMessage(strings)
            if (failure != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = failure,
                    style = MuifyType.Caption,
                    color = MuifyColors.Warning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        ArchiveTrackTrailing(
            track = track,
            rowState = rowState,
            onDownloadClick = onDownloadClick,
            onCancelClick = onCancelClick,
            onRetryClick = onRetryClick,
        )
    }
}

@Composable
private fun ArchiveTrackTrailing(
    track: Track,
    rowState: ArchiveRowState,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onRetryClick: () -> Unit,
) {
    val strings = LocalStrings.current
    val durationLabel = if (track.durationMs > 0L) formatDuration(track.durationMs) else null
    when (rowState.status) {
        ArchiveRowStatus.PLAYABLE -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (durationLabel != null) {
                    Text(
                        text = durationLabel,
                        style = MuifyType.Time,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = strings["common.downloaded"],
                        tint = MuifyColors.Green,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        ArchiveRowStatus.DOWNLOADING -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (durationLabel != null) {
                    Text(
                        text = durationLabel,
                        style = MuifyType.Time,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                ArchiveRowSpinner(progress = rowState.progress, trackTitle = track.title)
                Spacer(Modifier.width(2.dp))
                IconButton48(
                    icon = Icons.Rounded.Close,
                    contentDescription = strings.format("archive.cancel_download", track.title),
                    onClick = onCancelClick,
                    tint = MuifyColors.TextSecondary,
                    iconSize = 18.dp,
                )
            }
        }

        ArchiveRowStatus.FAILED -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MuifyColors.Warning,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton48(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = strings.format("archive.retry_download", track.title),
                    onClick = onRetryClick,
                    iconSize = 20.dp,
                )
            }
        }

        ArchiveRowStatus.REMOTE -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (durationLabel != null) {
                    Text(
                        text = durationLabel,
                        style = MuifyType.Time,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
                IconButton48(
                    icon = Icons.Rounded.Download,
                    contentDescription = strings.format("archive.download_track", track.title),
                    onClick = onDownloadClick,
                    iconSize = 22.dp,
                )
            }
        }
    }
}

@Composable
private fun ArchiveRowSpinner(
    progress: Float?,
    trackTitle: String,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val spinnerModifier = modifier
        .size(20.dp)
        .semantics { contentDescription = strings.format("archive.downloading_track", trackTitle) }
    if (progress != null) {
        CircularProgressIndicator(
            progress = { progress },
            modifier = spinnerModifier,
            color = MuifyColors.Green,
            strokeWidth = 2.dp,
            trackColor = MuifyColors.ProgressTrack,
        )
    } else {
        CircularProgressIndicator(
            modifier = spinnerModifier,
            color = MuifyColors.Green,
            strokeWidth = 2.dp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Footer
// ---------------------------------------------------------------------------------------------

@Composable
private fun ArchiveFooter(
    item: ArchiveItem,
    playableCount: Int,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val trackCount = item.tracks.size
    val allDownloaded = trackCount > 0 && playableCount >= trackCount
    Column(modifier = modifier.fillMaxWidth()) {
        when {
            allDownloaded -> {
                FooterSummaryRow(text = strings["archive.footer.all_on_device"])
                Spacer(Modifier.height(12.dp))
            }
            playableCount > 0 -> {
                FooterSummaryRow(text = strings.format("archive.footer.partial", playableCount, trackCount))
                Spacer(Modifier.height(12.dp))
            }
        }
        if (item.truncated) {
            Text(
                text = strings.format("archive.footer.truncated", trackCount),
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            text = archiveAttributionNotice(item.pageUrl, strings),
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
    }
}

@Composable
private fun FooterSummaryRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MuifyColors.Green,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = DetailMetaStyle.copy(fontWeight = FontWeight.Medium),
            color = MuifyColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
