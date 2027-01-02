package com.muify.app.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muify.app.i18n.LocalStrings
import com.muify.app.download.SmartDownloadPhase
import com.muify.app.download.SmartDownloadState
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.formatDuration
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.LocalTrackQueue
import com.muify.app.ui.TrackCloudUiState
import com.muify.app.ui.TrackQueueSwipe
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyRadii
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MuifyTrackRow(
    track: Track,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDownloadClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    index: Int? = null,
    indexLabel: String? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    download: DownloadTask? = null,
    smartDownload: SmartDownloadState? = null,
    cloudState: TrackCloudUiState? = null,
    cloudProgress: Float? = null,
    cloudRequest: Boolean = false,
    showArtist: Boolean = true,
    dragHandle: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    swipeToQueueEnabled: Boolean = true,
) {
    val overlays = if (onLongClick == null) LocalOverlays.current else null
    val strings = LocalStrings.current
    val rtlSign = if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    val addToQueueLabel = strings["track_row.add_to_queue"]
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedLongClick: () -> Unit = onLongClick ?: { overlays?.openTrackMenu(track) }

    // Swipe-right-to-queue state: positive offsets slide the row right and expose the affordance.
    val addToQueue = LocalTrackQueue.current
    val latestAddToQueue by rememberUpdatedState(addToQueue)
    val latestTrack by rememberUpdatedState(track)
    val haptics = LocalHapticFeedback.current
    val swipeScope = rememberCoroutineScope()
    // A plain float state lets the restricted pointer-input scope update the drag offset
    // directly; the reset tween runs in swipeScope (cancelled when a new drag starts).
    val swipeOffset = remember { mutableFloatStateOf(0f) }
    val swipeResetJob = remember { mutableStateOf<Job?>(null) }
    val resetSwipe: () -> Unit = remember(swipeScope) {
        {
            swipeResetJob.value?.cancel()
            swipeResetJob.value = swipeScope.launch {
                animate(
                    initialValue = swipeOffset.floatValue,
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 180),
                ) { value, _ ->
                    swipeOffset.floatValue = value
                }
                swipeOffset.floatValue = 0f
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clipToBounds(),
    ) {
        TrackQueueSwipeReveal(
            offsetPx = { swipeOffset.floatValue },
            modifier = Modifier.matchParentSize(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .graphicsLayer { translationX = swipeOffset.floatValue * rtlSign }
                .pointerInput(swipeToQueueEnabled, rtlSign) {
                    if (swipeToQueueEnabled) {
                        detectTrackQueueSwipe(
                            directionSign = rtlSign,
                            onDrag = { offsetPx ->
                                swipeResetJob.value?.cancel()
                                swipeOffset.floatValue = offsetPx
                            },
                            onCommit = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestAddToQueue(latestTrack)
                            },
                            onReset = resetSwipe,
                        )
                    }
                }
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = resolvedLongClick,
                )
                .semantics {
                    // Swiping is gesture-only; expose the same action to accessibility services.
                    if (swipeToQueueEnabled) {
                        customActions = listOf(
                            CustomAccessibilityAction(addToQueueLabel) {
                                latestAddToQueue(latestTrack)
                                true
                            },
                        )
                    }
                }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Leading: index / equalizer, or 48dp cover art with a current-track overlay.
            if (index != null) {
                Box(
                    modifier = Modifier.width(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCurrent) {
                        EqualizerBars(
                            playing = isPlaying,
                            modifier = Modifier.size(width = 15.dp, height = 14.dp),
                        )
                    } else {
                        Text(
                            text = indexLabel
                                ?: track.trackNumber.takeIf { it > 0 }?.toString()
                                ?: (index + 1).toString(),
                            style = MuifyType.BodySmall,
                            color = MuifyColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.size(48.dp)) {
                    CoverArt(
                        coverUrl = track.coverUrl,
                        localPath = track.localCoverPath,
                        contentDescription = track.albumTitle,
                        modifier = Modifier.matchParentSize(),
                        cornerRadius = 4.dp,
                        seed = track.albumId ?: track.id,
                    )
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(2.dp)
                                .size(28.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.66f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            EqualizerBars(
                                playing = isPlaying,
                                modifier = Modifier.size(width = 15.dp, height = 13.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (track.explicit) {
                        ExplicitBadge()
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = track.title,
                        style = MuifyType.RowTitle,
                        color = if (isCurrent) MuifyColors.Green else MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showArtist) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.artistLine,
                        style = MuifyType.RowSubtitle,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            if (trailing != null) {
                trailing()
            } else {
                TrackRowTrailing(
                    track = track,
                    download = download,
                    smartDownload = smartDownload,
                    cloudState = cloudState,
                    cloudProgress = cloudProgress,
                    cloudRequest = cloudRequest,
                    onMoreClick = onMoreClick,
                    onDownloadClick = onDownloadClick,
                    dragHandle = dragHandle,
                )
            }
        }
    }
}

/**
 * Horizontal drag detector for the add-to-queue swipe.
 *
 * Locks to the dominant axis at touch slop so vertical list scrolling is never captured,
 * consumes movement once horizontal so the row's [combinedClickable] tap is cancelled, and
 * never commits when the pointer stream was consumed by another gesture or cancelled (a
 * platform cancel arrives as a consumed up event). [onReset] runs whenever the row had been
 * dragged, including cancellation.
 */
private suspend fun PointerInputScope.detectTrackQueueSwipe(
    directionSign: Float = 1f,
    onDrag: (offsetPx: Float) -> Unit,
    onCommit: () -> Unit,
    onReset: () -> Unit,
) {
    val touchSlop = viewConfiguration.touchSlop
    val maxRevealPx = TrackQueueSwipe.MaxRevealWidth.toPx()
    val commitDistancePx = TrackQueueSwipe.CommitDistance.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pointerId = down.id
        var totalX = 0f
        var totalY = 0f
        var axis = TrackQueueSwipe.Axis.None
        var releaseOffsetPx: Float? = null

        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) {
                    // A consumed up is a cancelled gesture, never a release.
                    if (axis == TrackQueueSwipe.Axis.Horizontal && !change.isConsumed) {
                        totalX += (change.positionChange().x * directionSign)
                        releaseOffsetPx = TrackQueueSwipe.clampOffset(totalX, maxRevealPx)
                        change.consume()
                    }
                    break
                }
                if (axis == TrackQueueSwipe.Axis.Horizontal) {
                    if (change.isConsumed) break
                    totalX += (change.positionChange().x * directionSign)
                    change.consume()
                    onDrag(TrackQueueSwipe.clampOffset(totalX, maxRevealPx))
                    continue
                }
                if (axis == TrackQueueSwipe.Axis.Vertical) break
                // Still undecided: a consumed move means another recognizer (e.g. list scroll) won.
                if (change.isConsumed) break
                totalX += (change.positionChange().x * directionSign)
                totalY += change.positionChange().y
                when (TrackQueueSwipe.decideAxis(totalX, totalY, touchSlop)) {
                    TrackQueueSwipe.Axis.Horizontal -> {
                        axis = TrackQueueSwipe.Axis.Horizontal
                        change.consume()
                        onDrag(TrackQueueSwipe.clampOffset(totalX, maxRevealPx))
                    }
                    TrackQueueSwipe.Axis.Vertical -> {
                        axis = TrackQueueSwipe.Axis.Vertical
                        break
                    }
                    TrackQueueSwipe.Axis.None -> Unit
                }
            }
        } finally {
            if (axis == TrackQueueSwipe.Axis.Horizontal) {
                try {
                    val offset = releaseOffsetPx
                    if (offset != null && TrackQueueSwipe.shouldCommit(offset, commitDistancePx)) {
                        onCommit()
                    }
                } finally {
                    onReset()
                }
            }
        }
    }
}

/**
 * Green queue affordance tucked behind a track row and revealed as the row slides right.
 * The tinted tile is only as wide as the exposed area; the icon and label stay anchored to
 * the row start and are clipped like a curtain while the swipe is still opening.
 */
@Composable
private fun TrackQueueSwipeReveal(
    offsetPx: () -> Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val maxRevealPx = with(density) { TrackQueueSwipe.MaxRevealWidth.toPx() }
    val revealedWidth = with(density) {
        TrackQueueSwipe.clampOffset(offsetPx(), maxRevealPx).toDp()
    }

    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        if (revealedWidth > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(revealedWidth)
                    .clip(RoundedCornerShape(MuifyRadii.md))
                    .background(MuifyColors.GreenTint)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, true)
                        .padding(start = 14.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = MuifyColors.Green,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = LocalStrings.current["track_row.queue"],
                        style = MuifyType.Chip,
                        color = MuifyColors.Green,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackRowTrailing(
    track: Track,
    download: DownloadTask?,
    smartDownload: SmartDownloadState?,
    cloudState: TrackCloudUiState?,
    cloudProgress: Float?,
    cloudRequest: Boolean,
    onMoreClick: () -> Unit,
    onDownloadClick: (() -> Unit)?,
    dragHandle: (@Composable () -> Unit)?,
) {
    val strings = LocalStrings.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        val smartActive = smartDownload != null && smartDownload.isActive
        val smartFailed = smartDownload?.phase == SmartDownloadPhase.FAILED
        val active = !smartActive && download != null && download.isActive
        val failed = !smartActive && !smartFailed && download != null && download.status == DownloadStatus.FAILED
        val needsAudio = !track.hasAudio
        val remoteDone = track.hasAudio &&
            (track.source == SourceKind.ARCHIVE || track.source == SourceKind.DIRECT)
        val fallbackStatus = cloudState == null || cloudState == TrackCloudUiState.UNAVAILABLE
        val cloudHasIcon = when (cloudState) {
            TrackCloudUiState.LOCAL_DOWNLOADED,
            TrackCloudUiState.OFFLINE_DOWNLOADING,
            TrackCloudUiState.OFFLINE_QUEUED,
            TrackCloudUiState.CLOUD_READY,
            TrackCloudUiState.CLOUD_ACQUIRING,
            TrackCloudUiState.CLOUD_QUEUED,
            TrackCloudUiState.CLOUD_FAILED,
            -> true
            TrackCloudUiState.UNAVAILABLE, null -> needsAudio || remoteDone
        }
        val hasStatus = smartActive || smartFailed || active || failed || cloudHasIcon

        if (smartActive) {
            val progress = smartDownload?.progress
            val label = smartDownload?.message?.takeIf { it.isNotBlank() } ?: strings["track_row.finding_best_audio"]
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                if (progress != null) {
                    CircularProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.size(20.dp),
                        color = MuifyColors.Green,
                        strokeWidth = 2.dp,
                        trackColor = MuifyColors.ProgressTrack,
                    )
                } else {
                    // Static icon avoids running an infinite 60fps spinner per pending row.
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MuifyColors.Green,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else if (active) {
            val progress = download?.progress
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = strings["track_row.downloading"] },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    download?.status == DownloadStatus.QUEUED -> Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MuifyColors.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    progress != null -> CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(18.dp),
                        color = MuifyColors.Green,
                        strokeWidth = 2.dp,
                        trackColor = MuifyColors.ProgressTrack,
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        tint = MuifyColors.Green,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else if (smartFailed || failed) {
            // Status only: failures are retried explicitly from the download screen or menu.
            TrackStatusIcon(
                icon = Icons.Rounded.WarningAmber,
                contentDescription = strings["track_row.download_failed"],
                tint = MuifyColors.Warning,
                iconSize = 18.dp,
            )
        } else {
            when (cloudState) {
                TrackCloudUiState.LOCAL_DOWNLOADED -> TrackStatusIcon(
                    icon = Icons.Rounded.DownloadDone,
                    contentDescription = strings["track_row.downloaded"],
                    tint = MuifyColors.Green,
                    iconSize = 16.dp,
                )
                TrackCloudUiState.OFFLINE_DOWNLOADING -> TrackStatusSpinner(
                    contentDescription = strings["track_row.downloading_for_offline"],
                    size = 18.dp,
                    progress = cloudProgress?.coerceIn(0f, 1f),
                )
                TrackCloudUiState.OFFLINE_QUEUED -> TrackStatusIcon(
                    icon = Icons.Rounded.CloudDownload,
                    contentDescription = strings["track_row.queued_for_download"],
                    tint = MuifyColors.TextSecondary,
                    iconSize = 18.dp,
                )
                TrackCloudUiState.CLOUD_READY -> TrackStatusIcon(
                    icon = Icons.Rounded.Cloud,
                    contentDescription = strings["track_row.streams_from_cloud"],
                    tint = MuifyColors.Green,
                    iconSize = 18.dp,
                )
                TrackCloudUiState.CLOUD_ACQUIRING -> TrackStatusSpinner(
                    contentDescription = strings["track_row.getting_audio_from_cloud"],
                    size = 16.dp,
                )
                TrackCloudUiState.CLOUD_QUEUED -> TrackStatusIcon(
                    icon = Icons.Rounded.Schedule,
                    contentDescription = strings["track_row.queued_in_cloud"],
                    tint = MuifyColors.TextSecondary,
                    iconSize = 18.dp,
                )
                TrackCloudUiState.CLOUD_FAILED -> TrackStatusIcon(
                    icon = Icons.Rounded.WarningAmber,
                    contentDescription = strings["track_row.unavailable_in_cloud"],
                    tint = MuifyColors.Warning,
                    iconSize = 18.dp,
                )
                TrackCloudUiState.UNAVAILABLE, null -> {
                    if (fallbackStatus && needsAudio) {
                        TrackStatusIcon(
                            icon = Icons.Rounded.CloudDownload,
                            contentDescription = strings["track_row.needs_download"],
                            tint = MuifyColors.TextSecondary,
                            iconSize = 18.dp,
                        )
                    } else if (fallbackStatus && remoteDone) {
                        TrackStatusIcon(
                            icon = Icons.Rounded.DownloadDone,
                            contentDescription = strings["track_row.downloaded"],
                            tint = MuifyColors.Green,
                            iconSize = 16.dp,
                        )
                    }
                }
            }
        }

        if (track.durationMs > 0L) {
            if (hasStatus) Spacer(Modifier.width(4.dp))
            Text(
                text = formatDuration(track.durationMs),
                style = MuifyType.Time,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }

        val downloadClick = onDownloadClick
        if (!track.hasAudio &&
            downloadClick != null &&
            !smartActive &&
            !active &&
            cloudState != TrackCloudUiState.OFFLINE_QUEUED &&
            cloudState != TrackCloudUiState.OFFLINE_DOWNLOADING
        ) {
            IconButton48(
                icon = Icons.Rounded.Download,
                contentDescription = strings.format("track_row.download_to_device", track.title),
                onClick = downloadClick,
                tint = MuifyColors.TextSecondary,
                iconSize = 20.dp,
            )
        }

        dragHandle?.invoke()
        IconButton48(
            icon = Icons.Rounded.MoreHoriz,
            contentDescription = strings.format("track_row.more_options_for", track.title),
            onClick = onMoreClick,
            iconSize = 22.dp,
        )
    }
}

/** Non-interactive row status icon (cloud/offline/download state). */
@Composable
private fun TrackStatusIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
) {
    Box(
        modifier = Modifier.size(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** Non-interactive row progress indicator with an accessibility description. */
@Composable
private fun TrackStatusSpinner(
    contentDescription: String,
    size: Dp,
    progress: Float? = null,
) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (progress != null) {
            // Determinate progress: updates only when the download manager publishes a new 5% step.
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(size),
                color = MuifyColors.Green,
                strokeWidth = 2.dp,
                trackColor = MuifyColors.ProgressTrack,
            )
        } else {
            // Static icon when progress is unknown: indeterminate spinners run an infinite 60fps
            // animation for every visible queued/acquiring row.
            Icon(
                imageVector = Icons.Rounded.CloudDownload,
                contentDescription = null,
                tint = MuifyColors.Green,
                modifier = Modifier.size(size),
            )
        }
    }
}
