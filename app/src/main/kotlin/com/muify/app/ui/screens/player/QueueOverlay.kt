package com.muify.app.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.AppData
import com.muify.app.model.Track
import com.muify.app.playback.QueueEntry
import com.muify.app.playback.QueueOrigin
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.EqualizerBars
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Spotify-style Queue overlay. Hosted full-screen by the root above Now Playing:
 * the root owns back handling, the mini-player and the bottom chrome.
 */
@Composable
fun QueueOverlay(vm: MuifyViewModel, onClose: () -> Unit) {
    val player by vm.player.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val strings = LocalStrings.current

    // Structural fields only: the 250ms position tick must not recompose the queue.
    val queue by remember { derivedStateOf { player.queue } }
    val currentIndex by remember { derivedStateOf { player.currentIndex } }
    val currentTrackId by remember { derivedStateOf { player.currentTrackId } }
    val isPlaying by remember { derivedStateOf { player.isPlaying } }
    val contextName by remember { derivedStateOf { player.contextName } }

    val currentTrack = currentTrackId?.let { library.track(it) }
    val palette = rememberArtworkPalette(
        coverUrl = currentTrack?.coverUrl,
        localPath = currentTrack?.localCoverPath,
        seed = currentTrack?.let { it.albumId ?: it.id } ?: "queue",
    )
    val background = remember(palette) { PlayerOverlayBackdrop.queue(palette) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PlayerOverlayTopBar(
                onClose = onClose,
                closeDescription = strings["player.close_queue"],
            ) {
                Text(
                    text = strings["player.queue"],
                    style = MuifyType.RowTitle.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                    ),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            if (queue.isEmpty() || currentTrack == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = strings["player.queue_empty_title"],
                        subtitle = strings["player.queue_empty_subtitle"],
                        primaryLabel = strings["player.browse"],
                        onPrimary = onClose,
                    )
                }
            } else {
                QueueList(
                    vm = vm,
                    library = library,
                    queue = queue,
                    currentIndex = currentIndex,
                    currentTrack = currentTrack,
                    isPlaying = isPlaying,
                    contextName = contextName,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun QueueList(
    vm: MuifyViewModel,
    library: AppData,
    queue: List<QueueEntry>,
    currentIndex: Int,
    currentTrack: Track,
    isPlaying: Boolean,
    contextName: String,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val upcoming = remember(queue, currentIndex) {
        if (currentIndex >= 0) queue.drop(currentIndex + 1) else queue
    }
    val manualEntries = remember(upcoming) {
        upcoming.filter { it.origin != QueueOrigin.CONTEXT }
    }
    val contextEntries = remember(upcoming) {
        upcoming.filter { it.origin == QueueOrigin.CONTEXT }
    }
    val indexByUid = remember(queue) {
        val map = HashMap<String, Int>(queue.size * 2)
        queue.forEachIndexed { index, entry -> map[entry.uid] = index }
        map
    }

    // Manual (Play next / Add to queue) entries form a contiguous block right after the
    // current entry; these bounds keep drag reordering inside that block.
    val queueLastIndex = queue.lastIndex.coerceAtLeast(0)
    val firstManualIndex = (currentIndex + 1).coerceIn(0, queueLastIndex)
    val lastManualIndex = (firstManualIndex + manualEntries.size - 1)
        .coerceIn(firstManualIndex, queueLastIndex)

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
    ) {
        item(key = "queue-now-playing-header", contentType = "header") {
            QueueSectionTitle(
                title = strings["player.now_playing"],
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
        }
        item(key = "queue-now-playing-${currentTrack.id}", contentType = "current") {
            NowPlayingQueueRow(track = currentTrack, isPlaying = isPlaying)
        }
        if (manualEntries.isNotEmpty()) {
            item(key = "queue-manual-header", contentType = "header") {
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QueueSectionTitle(
                        title = strings["player.next_in_queue"],
                        modifier = Modifier.weight(1f),
                    )
                    MuifyTextButton(
                        text = strings["common.clear"],
                        onClick = vm::clearManualQueue,
                        color = MuifyColors.TextPrimary,
                    )
                }
            }
            itemsIndexed(
                items = manualEntries,
                key = { _, entry -> "queue-manual-${entry.uid}" },
                contentType = { _, _ -> "manual" },
            ) { position, entry ->
                val track = library.track(entry.trackId) ?: return@itemsIndexed
                val rawIndex = indexByUid[entry.uid] ?: -1
                val absoluteIndex = if (rawIndex in firstManualIndex..lastManualIndex) {
                    rawIndex
                } else {
                    (firstManualIndex + position).coerceIn(firstManualIndex, lastManualIndex)
                }
                ManualQueueRow(
                    entry = entry,
                    track = track,
                    absoluteIndex = absoluteIndex,
                    minIndex = firstManualIndex,
                    maxIndex = lastManualIndex,
                    queueSize = queue.size,
                    onMove = vm::moveQueueEntry,
                    onClick = { vm.jumpToQueueEntry(entry.uid) },
                    onRemove = { vm.removeFromQueue(entry.uid) },
                )
            }
        }
        if (contextEntries.isNotEmpty()) {
            val contextTitle = if (contextName.isBlank()) {
                strings["player.next_from_library"]
            } else {
                strings.format("player.next_from", contextName)
            }
            item(key = "queue-context-header", contentType = "header") {
                Spacer(Modifier.height(24.dp))
                QueueSectionTitle(
                    title = contextTitle,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            itemsIndexed(
                items = contextEntries,
                key = { _, entry -> "queue-context-${entry.uid}" },
                contentType = { _, _ -> "context" },
            ) { _, entry ->
                val track = library.track(entry.trackId) ?: return@itemsIndexed
                ContextQueueRow(
                    track = track,
                    onClick = { vm.jumpToQueueEntry(entry.uid) },
                    onRemove = { vm.removeFromQueue(entry.uid) },
                )
            }
        }
        if (manualEntries.isEmpty() && contextEntries.isEmpty()) {
            item(key = "queue-end", contentType = "footer") {
                Text(
                    text = strings["player.end_of_queue"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                )
            }
        }
    }
}

@Composable
private fun QueueSectionTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MuifyType.RowTitle.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp),
        color = MuifyColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun NowPlayingQueueRow(track: Track, isPlaying: Boolean) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QueueTrackCover(track = track)
        Spacer(Modifier.width(12.dp))
        QueueRowText(
            track = track,
            modifier = Modifier.weight(1f),
            titleColor = MuifyColors.Green,
            titleWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(24.dp)
                .semantics {
                    contentDescription = strings[
                        if (isPlaying) "player.now_playing" else "common.paused"
                    ]
                },
            contentAlignment = Alignment.Center,
        ) {
            EqualizerBars(
                playing = isPlaying,
                modifier = Modifier.size(width = 18.dp, height = 16.dp),
                tint = MuifyColors.Green,
                barCount = 4,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualQueueRow(
    entry: QueueEntry,
    track: Track,
    absoluteIndex: Int,
    minIndex: Int,
    maxIndex: Int,
    queueSize: Int,
    onMove: (from: Int, to: Int) -> Unit,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val latestOnRemove by rememberUpdatedState(onRemove)
    val strings = LocalStrings.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                latestOnRemove()
                true
            } else {
                false
            }
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.4f },
    )

    // Drag callbacks outlive many recompositions (queue size stays constant while reordering),
    // so read the latest indices/callbacks through state instead of capturing stale values.
    val latestIndexState = rememberUpdatedState(absoluteIndex)
    val latestMinState = rememberUpdatedState(minIndex)
    val latestMaxState = rememberUpdatedState(maxIndex)
    val latestOnMoveState = rememberUpdatedState(onMove)

    val haptics = LocalHapticFeedback.current
    val liftedShape = remember { RoundedCornerShape(6.dp) }
    var dragOffsetY by remember(entry.uid) { mutableFloatStateOf(0f) }
    var dragging by remember(entry.uid) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f),
    ) {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = { SwipeDeleteBackground(state = dismissState) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .graphicsLayer {
                        // Row pitch used for snapping is 60dp (56dp row + breathing room).
                        val minOffsetPx = (minIndex - absoluteIndex) * 60.dp.toPx()
                        val maxOffsetPx = (maxIndex - absoluteIndex) * 60.dp.toPx()
                        translationY = if (dragging) {
                            dragOffsetY.coerceIn(minOffsetPx, maxOffsetPx)
                        } else {
                            0f
                        }
                        if (dragging) {
                            shadowElevation = 10.dp.toPx()
                            shape = liftedShape
                            clip = false
                        }
                    }
                    .clip(if (dragging) liftedShape else RectangleShape)
                    .background(if (dragging) MuifyColors.Surface else Color.Transparent),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = Color.White),
                            role = Role.Button,
                            onClick = onClick,
                        )
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(strings["player.remove_from_queue"]) {
                                    latestOnRemove()
                                    true
                                },
                            )
                        }
                        .padding(end = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QueueTrackCover(track = track)
                    Spacer(Modifier.width(12.dp))
                    QueueRowText(track = track, modifier = Modifier.weight(1f))
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(48.dp)
                        .semantics {
                            contentDescription = strings["player.reorder"]
                            customActions = buildList {
                                if (absoluteIndex > minIndex) {
                                    add(
                                        CustomAccessibilityAction(strings["player.move_up"]) {
                                            latestOnMoveState.value(absoluteIndex, absoluteIndex - 1)
                                            true
                                        },
                                    )
                                }
                                if (absoluteIndex < maxIndex) {
                                    add(
                                        CustomAccessibilityAction(strings["player.move_down"]) {
                                            latestOnMoveState.value(absoluteIndex, absoluteIndex + 1)
                                            true
                                        },
                                    )
                                }
                            }
                        }
                        .pointerInput(entry.uid, queueSize) {
                            // A queue change restarts this loop; drop any half-finished drag.
                            dragging = false
                            dragOffsetY = 0f
                            val rowHeightPx = 60.dp.toPx()
                            detectDragGestures(
                                onDragStart = {
                                    dragging = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragEnd = {
                                    val from = latestIndexState.value
                                    val min = latestMinState.value
                                    val max = latestMaxState.value
                                    val minOffset = (min - from) * rowHeightPx
                                    val maxOffset = (max - from) * rowHeightPx
                                    val clampedOffset = dragOffsetY.coerceIn(minOffset, maxOffset)
                                    val deltaRows = (clampedOffset / rowHeightPx).roundToInt()
                                    val to = (from + deltaRows).coerceIn(min, max)
                                    dragOffsetY = 0f
                                    dragging = false
                                    if (to != from) {
                                        latestOnMoveState.value(from, to)
                                    }
                                },
                                onDragCancel = {
                                    dragOffsetY = 0f
                                    dragging = false
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = MuifyColors.TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextQueueRow(
    track: Track,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val latestOnRemove by rememberUpdatedState(onRemove)
    val strings = LocalStrings.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                latestOnRemove()
                true
            } else {
                false
            }
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.4f },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = { SwipeDeleteBackground(state = dismissState) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onClick,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QueueTrackCover(track = track)
            Spacer(Modifier.width(12.dp))
            QueueRowText(track = track, modifier = Modifier.weight(1f))
            // Visible, accessible alternative to swiping the row away.
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = strings["player.remove_from_queue"],
                onClick = onRemove,
                iconSize = 20.dp,
                tint = MuifyColors.TextSecondary,
            )
        }
    }
}

/**
 * Red delete panel revealed behind a row as it is swiped toward the end. The strip width
 * tracks the live swipe offset so an idle row stays fully transparent on the gradient.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeDeleteBackground(state: SwipeToDismissBoxState) {
    val density = LocalDensity.current
    val revealedWidth by remember(state, density) {
        derivedStateOf {
            // Swipe offset sign depends on layout direction, so the revealed strip is |offset|.
            val offsetPx = runCatching { abs(state.requireOffset()) }.getOrDefault(0f)
            with(density) { offsetPx.coerceAtLeast(0f).toDp() }
        }
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        if (revealedWidth > 0.dp) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(revealedWidth)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MuifyColors.Error),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (revealedWidth > 8.dp) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .padding(end = 13.dp)
                            .size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueTrackCover(track: Track) {
    CoverArt(
        coverUrl = track.coverUrl,
        localPath = track.localCoverPath,
        contentDescription = track.albumTitle.ifBlank { track.title },
        modifier = Modifier.size(48.dp),
        cornerRadius = 4.dp,
        seed = track.albumId ?: track.id,
    )
}

@Composable
private fun QueueRowText(
    track: Track,
    modifier: Modifier = Modifier,
    titleColor: Color = MuifyColors.TextPrimary,
    titleWeight: FontWeight = FontWeight.Medium,
) {
    Column(modifier = modifier) {
        Text(
            text = track.title,
            style = MuifyType.RowTitle.copy(fontWeight = titleWeight, fontSize = 16.sp),
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = track.artistLine,
            style = MuifyType.RowSubtitle.copy(fontSize = 14.sp),
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
