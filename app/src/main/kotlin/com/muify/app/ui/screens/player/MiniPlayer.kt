package com.muify.app.ui.screens.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Track
import com.muify.app.playback.PlaybackPosition
import com.muify.app.playback.PlayerState
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Snapshot of what the mini-player shows for one track. The queue fields only choose the
 * transition direction; [trackId] is the AnimatedContent contentKey so same-track recompositions
 * (likes, playback progress, queue edits) never replay the change animation.
 */
private data class MiniTrackVisual(
    val trackId: String,
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val localCoverPath: String?,
    val seed: String,
    val queueIndex: Int,
    val queueSize: Int,
)

/**
 * Compact 56dp player docked above the bottom navigation.
 *
 * Tapping the body expands Now Playing; the trailing play/pause button stays a
 * separate target so it never expands the overlay. The whole body also handles
 * swipe left/right to skip and swipe down to dismiss.
 */
@Composable
fun MiniPlayer(
    state: PlayerState,
    currentTrack: Track?,
    positionState: StateFlow<PlaybackPosition>,
    onTogglePlay: () -> Unit,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (currentTrack == null) return

    val strings = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = RoundedCornerShape(8.dp)
    val seed = currentTrack.albumId ?: currentTrack.id
    val palette = rememberArtworkPalette(
        coverUrl = currentTrack.coverUrl,
        localPath = currentTrack.localCoverPath,
        seed = seed,
    )
    val tintedStart = remember(palette) {
        val dominant = palette.getOrNull(0) ?: MuifyColors.Surface
        lerp(Color.Black, dominant, 0.68f)
    }
    val gradientStart by animateColorAsState(
        targetValue = tintedStart,
        animationSpec = tween(durationMillis = PALETTE_CROSSFADE_MS),
        label = "miniPlayerGradientStart",
    )
    val gradientBrush = remember(gradientStart) {
        Brush.linearGradient(
            colors = listOf(gradientStart, MuifyColors.Surface),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }

    val progressDurationMs = state.durationMs.takeIf { it > 0L } ?: currentTrack.durationMs

    val density = LocalDensity.current
    val skipThresholdPx = with(density) { 48.dp.toPx() }
    val dismissThresholdPx = with(density) { 28.dp.toPx() }
    val flingThresholdPx = with(density) { 650.dp.toPx() }

    val latestOnExpand by rememberUpdatedState(onExpand)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)

    val visual = MiniTrackVisual(
        trackId = currentTrack.id,
        title = currentTrack.title.ifBlank { strings["common.unknown_track"] },
        artist = currentTrack.artistLine,
        coverUrl = currentTrack.coverUrl,
        localCoverPath = currentTrack.localCoverPath,
        seed = seed,
        queueIndex = state.currentIndex,
        queueSize = state.queue.size,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .shadow(
                elevation = 6.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black,
                spotColor = Color.Black,
            )
            .clip(shape)
            .background(gradientBrush)
            .semantics {
                contentDescription = strings["player.now_playing"]
                role = Role.Button
                onClick(label = strings["player.expand_player"]) {
                    onExpand()
                    true
                }
            }
            .pointerInput(skipThresholdPx, dismissThresholdPx, rtl) {
                detectMiniPlayerGestures(
                    skipThresholdPx = skipThresholdPx,
                    dismissThresholdPx = dismissThresholdPx,
                    flingThresholdPx = flingThresholdPx,
                    rtl = rtl,
                    onExpand = { latestOnExpand() },
                    onSkipNext = { latestOnSkipNext() },
                    onSkipPrevious = { latestOnSkipPrevious() },
                    onDismiss = { latestOnDismiss() },
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val artSlidePx = with(density) { MINI_ARTWORK_SLIDE_DP.dp.roundToPx() }
            AnimatedContent(
                targetState = visual,
                transitionSpec = {
                    // Same direction language as Now Playing, scaled to the 40dp thumb:
                    // old art fades/slides out in the skip direction, new art enters opposite.
                    val forward = trackChangeDirection(
                        initialIndex = initialState.queueIndex,
                        initialQueueSize = initialState.queueSize,
                        targetIndex = targetState.queueIndex,
                        targetQueueSize = targetState.queueSize,
                    ) > 0
                    // RTL mirrors the physical slide: forward enters from the left.
                    val slideSign = if (rtl) -1 else 1
                    val enter = fadeIn(tween(MINI_ARTWORK_ENTER_MS)) + slideInHorizontally(
                        animationSpec = tween(MINI_ARTWORK_ENTER_MS),
                        initialOffsetX = {
                            (if (forward) artSlidePx else -artSlidePx) * slideSign
                        },
                    )
                    val exit = fadeOut(tween(MINI_ARTWORK_EXIT_MS)) + slideOutHorizontally(
                        animationSpec = tween(MINI_ARTWORK_EXIT_MS),
                        targetOffsetX = {
                            (if (forward) -artSlidePx else artSlidePx) * slideSign
                        },
                    )
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                },
                label = "miniPlayerArtwork",
                contentKey = { it.trackId },
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center,
            ) { art ->
                CoverArt(
                    coverUrl = art.coverUrl,
                    localPath = art.localCoverPath,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    cornerRadius = 4.dp,
                    seed = art.seed,
                    iconSize = 20.dp,
                )
            }
            Spacer(Modifier.width(10.dp))
            AnimatedContent(
                targetState = visual,
                transitionSpec = {
                    // Title/artist crossfade 140ms, matching Now Playing.
                    (fadeIn(tween(TRACK_INFO_FADE_MS)) togetherWith
                        fadeOut(tween(TRACK_INFO_FADE_MS))).using(
                        SizeTransform(
                            clip = false,
                            sizeAnimationSpec = { _, _ -> tween(TRACK_INFO_FADE_MS) },
                        ),
                    )
                },
                label = "miniPlayerTrackInfo",
                contentKey = { it.trackId },
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) { info ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = info.title,
                        style = MuifyType.FeedLabel.copy(
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = info.artist,
                        style = MuifyType.Caption.copy(
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.1.sp,
                        ),
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Transport buttons keep the universal English order (previous, play, next)
            // and the original arrow directions in Persian too.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiniSkipButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = strings["player.prev_track"],
                        onClick = onSkipPrevious,
                    )
                    MiniPlayButton(
                        isPlaying = state.isPlaying,
                        isBuffering = state.isBuffering,
                        onClick = onTogglePlay,
                    )
                    MiniSkipButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = strings["player.next_track"],
                        onClick = onSkipNext,
                    )
                }
            }
        }
        // Thin white progress lane pinned to the rounded bottom edge. It reads the 4 Hz position
        // stream inside the draw phase only: the 2dp lane does not need 60fps interpolation and
        // must never recompose the mini player or its host screen.
        MiniProgressLane(
            positionState = positionState,
            durationMs = progressDurationMs,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MiniProgressLane(
    positionState: StateFlow<PlaybackPosition>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val position = positionState.collectAsStateWithLifecycle()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        modifier = modifier
            .height(2.dp)
            // Own render layer so 4 Hz ticks only re-record this lane, not the shadowed mini player.
            .graphicsLayer {}
            .background(MuifyColors.WhiteOverlay20),
    ) {
        val fraction = if (durationMs > 0L) {
            (position.value.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        if (fraction > 0f) {
            val playedWidth = size.width * fraction
            // Progress grows from the start edge: left in LTR, right in RTL.
            drawRect(
                color = MuifyColors.TextPrimary,
                topLeft = Offset(if (rtl) size.width - playedWidth else 0f, 0f),
                size = Size(playedWidth, size.height),
            )
        }
    }
}

@Composable
private fun MiniSkipButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MuifyColors.TextPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun MiniPlayButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    val description = when {
        isBuffering -> strings["player.buffering"]
        isPlaying -> strings["common.pause"]
        else -> strings["common.play"]
    }
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MuifyColors.Green,
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = MuifyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/**
 * Single-pointer tap + swipe recognizer for the mini player.
 *
 * The down must be unconsumed so taps that land on the play/pause button are
 * left to that button's own clickable. Movement is only consumed once it passes
 * touch slop; a release that never crossed slop is treated as a tap that
 * expands Now Playing.
 */
private suspend fun PointerInputScope.detectMiniPlayerGestures(
    skipThresholdPx: Float,
    dismissThresholdPx: Float,
    flingThresholdPx: Float,
    rtl: Boolean,
    onExpand: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onDismiss: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        val pointerId = down.id
        val touchSlop = viewConfiguration.touchSlop
        var totalX = 0f
        var totalY = 0f
        var dragging = false
        var horizontal = false
        var vertical = false
        var released = false
        var lastEventTime = down.uptimeMillis
        var velocityY = 0f

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
            if (!change.pressed) {
                released = true
                break
            }
            val dx = change.positionChange().x
            val dy = change.positionChange().y
            if (!dragging) {
                totalX += dx
                totalY += dy
                if (abs(totalX) > touchSlop || abs(totalY) > touchSlop) {
                    dragging = true
                    horizontal = abs(totalX) >= abs(totalY)
                    vertical = !horizontal
                    lastEventTime = change.uptimeMillis
                    velocityY = 0f
                    change.consume()
                }
            } else {
                val dt = change.uptimeMillis - lastEventTime
                if (dt > 0L) {
                    val instant = dy * 1000f / dt.toFloat()
                    velocityY = velocityY * 0.4f + instant * 0.6f
                }
                lastEventTime = change.uptimeMillis
                totalX += dx
                totalY += dy
                change.consume()
            }
        }

        if (dragging) {
            val recent = (SystemClock.uptimeMillis() - lastEventTime) <= 140L
            if (horizontal) {
                // Swipe direction is measured from the start edge, so RTL mirrors the drag.
                val forwardDx = if (rtl) -totalX else totalX
                if (forwardDx <= -skipThresholdPx) {
                    onSkipNext()
                } else if (forwardDx >= skipThresholdPx) {
                    onSkipPrevious()
                }
            } else if (vertical) {
                val fastDismiss = recent && velocityY >= flingThresholdPx
                if (totalY >= dismissThresholdPx || fastDismiss) {
                    onDismiss()
                }
            }
        } else if (released) {
            onExpand()
        }
    }
}
