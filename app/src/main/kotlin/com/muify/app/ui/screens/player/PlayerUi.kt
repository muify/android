package com.muify.app.ui.screens.player

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Track
import com.muify.app.model.formatDuration
import com.muify.app.playback.PlaybackPosition
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Gesture helpers
// ---------------------------------------------------------------------------

/**
 * Downward drag detector used by Now Playing's swipe-to-collapse surface.
 *
 * Built on [detectVerticalDragGestures], which waits for touch slop before it
 * starts consuming pointers, so taps on buttons and clickable rows underneath
 * keep working. Reports a smoothed downward velocity when the drag ends so a
 * quick flick dismisses even if the distance threshold wasn't reached.
 */
internal fun Modifier.verticalSwipeDown(
    key: Any? = Unit,
    onDragStart: () -> Unit = {},
    onDragDelta: (deltaY: Float) -> Unit,
    onDragEnd: (velocityY: Float) -> Unit,
    onDragCancel: () -> Unit = {},
): Modifier = pointerInput(key) {
    var lastTime = 0L
    var velocityY = 0f
    detectVerticalDragGestures(
        onDragStart = {
            lastTime = 0L
            velocityY = 0f
            onDragStart()
        },
        onDragEnd = {
            val recent = lastTime != 0L && (SystemClock.uptimeMillis() - lastTime) <= 140L
            onDragEnd(if (recent) velocityY else 0f)
        },
        onDragCancel = onDragCancel,
        onVerticalDrag = { change, dragAmount ->
            change.consume()
            val now = change.uptimeMillis
            if (lastTime != 0L) {
                val dt = now - lastTime
                if (dt > 0L) {
                    val instant = dragAmount * 1000f / dt.toFloat()
                    velocityY = velocityY * 0.35f + instant * 0.65f
                }
            }
            lastTime = now
            onDragDelta(dragAmount)
        },
    )
}

/**
 * Combined horizontal / vertical swipe recognizer for the Now Playing artwork.
 *
 * Both axes are resolved once at touch slop, so a diagonal drag can never both
 * shift the artwork and pull the whole screen down. Nothing is consumed before
 * slop is crossed; callers update their own drag state through the callbacks.
 */
internal suspend fun PointerInputScope.detectArtworkSwipes(
    onDragStart: () -> Unit,
    onHorizontalDrag: (totalDx: Float) -> Unit,
    onVerticalDrag: (deltaY: Float) -> Unit,
    onHorizontalEnd: (totalDx: Float) -> Unit,
    onVerticalEnd: (velocityY: Float) -> Unit,
    onCancel: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pointerId = down.id
        val touchSlop = viewConfiguration.touchSlop
        var totalX = 0f
        var totalY = 0f
        var dragging = false
        var horizontal = false
        var released = false
        var finished = false
        var lastTime = down.uptimeMillis
        var velocityY = 0f
        try {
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
                        horizontal = abs(totalX) > abs(totalY)
                        lastTime = change.uptimeMillis
                        velocityY = 0f
                        onDragStart()
                        change.consume()
                    }
                } else {
                    val dt = change.uptimeMillis - lastTime
                    if (dt > 0L) {
                        val instant = dy * 1000f / dt.toFloat()
                        velocityY = velocityY * 0.35f + instant * 0.65f
                    }
                    lastTime = change.uptimeMillis
                    totalX += dx
                    totalY += dy
                    change.consume()
                    if (horizontal) {
                        onHorizontalDrag(totalX)
                    } else {
                        onVerticalDrag(dy)
                    }
                }
            }
            finished = true
        } finally {
            if (!finished) onCancel()
        }
        if (dragging) {
            if (!released) {
                onCancel()
            } else if (horizontal) {
                onHorizontalEnd(totalX)
            } else {
                val recent = (SystemClock.uptimeMillis() - lastTime) <= 140L
                onVerticalEnd(if (recent) velocityY else 0f)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Transport controls
// ---------------------------------------------------------------------------

/**
 * 48dp icon button used in the Now Playing transport row. Active controls turn
 * green (with an optional dot underneath, as Spotify does for shuffle/repeat)
 * and disabled controls drop to 30% opacity.
 */
@Composable
internal fun TransportButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    showActiveDot: Boolean = false,
    iconSize: Dp = 24.dp,
    mirrorInRtl: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = tween(durationMillis = 110),
        label = "transportPressScale",
    )
    val tint = if (active) MuifyColors.Green else MuifyColors.TextPrimary
    Box(
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.3f
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = if (active) MuifyColors.Green else Color.White),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer { scaleX = if (mirrorInRtl && rtl) -1f else 1f },
        )
        if (active && showActiveDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(MuifyColors.Green),
            )
        }
    }
}

/**
 * Heart toggle for the track info row. Pops once with a small spring when the
 * liked state changes; the first composition stays still.
 */
@Composable
internal fun HeartButton(
    liked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(liked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (liked) {
            scale.animateTo(1.22f, animationSpec = tween(durationMillis = 110))
        } else {
            scale.animateTo(0.88f, animationSpec = tween(durationMillis = 80))
        }
        scale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = strings[
                if (liked) "player.like_remove" else "player.like_add"
            ],
            tint = if (liked) MuifyColors.Green else MuifyColors.TextPrimary,
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}

// ---------------------------------------------------------------------------
// Track-change motion
// ---------------------------------------------------------------------------

/**
 * Snapshot passed to track-change AnimatedContent blocks. The queue index/size only pick the
 * slide direction; [trackId] is used as the contentKey so queue edits that keep the same track
 * (reorder, append) never replay the transition.
 */
internal data class TrackVisualState(
    val trackId: String,
    val queueIndex: Int,
    val queueSize: Int,
)

// Motion tokens for the track-change transition.
internal const val TRACK_INFO_FADE_MS = 140
internal const val ARTWORK_EXIT_MS = 180
internal const val ARTWORK_ENTER_MS = 240
internal const val PALETTE_CROSSFADE_MS = 400
internal const val ARTWORK_SLIDE_DP = 24
internal const val MINI_ARTWORK_EXIT_MS = 170
internal const val MINI_ARTWORK_ENTER_MS = 220
internal const val MINI_ARTWORK_SLIDE_DP = 12

/**
 * +1 when the change moves forward in the queue (next / repeat-all wrap from last to first) and
 * -1 when it moves back; a reorder or new context falls back to a forward slide.
 */
internal fun trackChangeDirection(
    initialIndex: Int,
    initialQueueSize: Int,
    targetIndex: Int,
    targetQueueSize: Int,
): Int {
    if (initialIndex == targetIndex) return 1
    if (initialIndex == 0 && targetQueueSize > 1 && targetIndex == targetQueueSize - 1) return -1
    if (initialQueueSize > 1 && initialIndex == initialQueueSize - 1 && targetIndex == 0) return 1
    return if (targetIndex > initialIndex) 1 else -1
}

private object UnanchoredTrackKey

// PlaybackEngine publishes a new position every 250ms.
private const val SEEK_TICK_MS = 250
private const val SEEK_SNAP_BACKWARD_MS = 400f
private const val SEEK_SNAP_FORWARD_MS = 1_000f

/**
 * Playback position that advances linearly between the player's 250ms position ticks instead of
 * stair-stepping. Snaps immediately on pause, on track change and on large jumps (seek or track
 * reset). While [scrubbing] is true the caller owns the visual position and the animation holds.
 *
 * Returned as the [Animatable] itself so callers can read `.value` inside a draw lambda (redraw
 * only) instead of reading it during composition (which would recompose at 60fps).
 */
@Composable
private fun rememberSmoothedPosition(
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    trackKey: Any?,
    scrubbing: Boolean,
): Animatable<Float, AnimationVector1D> {
    val shown = remember { Animatable(0f) }
    val safeDuration = durationMs.coerceAtLeast(0L)
    var anchoredKey by remember { mutableStateOf<Any?>(UnanchoredTrackKey) }

    LaunchedEffect(trackKey, positionMs, playing, safeDuration, scrubbing) {
        val target = positionMs.coerceIn(0L, safeDuration).toFloat()
        val trackChanged = trackKey != anchoredKey
        anchoredKey = trackKey
        if (scrubbing) return@LaunchedEffect
        if (!playing) {
            shown.snapTo(target)
            return@LaunchedEffect
        }
        val current = shown.value
        if (trackChanged ||
            target < current - SEEK_SNAP_BACKWARD_MS ||
            target > current + SEEK_SNAP_FORWARD_MS
        ) {
            shown.snapTo(target)
        }
        // Aim one tick ahead so the next poll lands where this animation ends; a late poll is
        // absorbed smoothly at slightly above 1x rather than jumping.
        val end = (target + SEEK_TICK_MS).coerceAtMost(safeDuration.toFloat())
        if (end > shown.value) {
            shown.animateTo(
                targetValue = end,
                animationSpec = tween(durationMillis = SEEK_TICK_MS, easing = LinearEasing),
            )
        }
    }
    return shown
}

// ---------------------------------------------------------------------------
// Seek bar
// ---------------------------------------------------------------------------

/**
 * Spotify-style seek bar: a thin 4dp track with a buffered lane, a white played
 * fill, and a 12dp thumb that appears while scrubbing. The whole 28dp-tall band
 * is touchable; tapping or dragging scrubs locally and the seek is committed to
 * the player once the finger lifts. Between player ticks the fill and time
 * labels interpolate smoothly; the fill is drawn without recomposing, and the
 * time labels update at most once per second.
 */
@Composable
internal fun NowPlayingSeekSection(
    positionState: StateFlow<PlaybackPosition>,
    durationMs: Long,
    playing: Boolean,
    trackKey: Any?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val position by positionState.collectAsStateWithLifecycle()
    val safeDuration = durationMs.coerceAtLeast(0L)
    val latestOnSeek by rememberUpdatedState(onSeek)
    val strings = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    // A track change can cancel the pointer coroutine mid-scrub; never leave
    // the UI stuck in the dragging state.
    LaunchedEffect(safeDuration, trackKey) { dragging = false }

    val shown = rememberSmoothedPosition(
        positionMs = position.positionMs,
        durationMs = safeDuration,
        playing = playing,
        trackKey = trackKey,
        scrubbing = dragging,
    )
    // Seconds-resolution label state: derived from the 60fps smoothing value but only invalidates
    // composition when the displayed second changes (and during scrubbing when the drag second
    // changes). The Canvas below reads `shown.value` directly in its draw phase.
    val labelPositionMs by remember(safeDuration) {
        derivedStateOf {
            val raw = if (dragging) {
                dragFraction * safeDuration.toFloat()
            } else {
                shown.value
            }
            ((raw.toLong() / 1000L) * 1000L).coerceIn(0L, safeDuration)
        }
    }
    val accessibilityFraction = if (safeDuration > 0L) {
        (labelPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (safeDuration > 0L) {
        (position.bufferedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(safeDuration, rtl) {
                    if (safeDuration <= 0L) return@pointerInput
                    val duration = safeDuration
                    // Progress is measured from the start edge: left in LTR, right in RTL.
                    fun fractionAt(x: Float, width: Float): Float {
                        val raw = (x / width).coerceIn(0f, 1f)
                        return if (rtl) 1f - raw else raw
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val width = this@pointerInput.size.width.toFloat()
                        if (width <= 0f) return@awaitEachGesture
                        down.consume()
                        var targetFraction = fractionAt(down.position.x, width)
                        dragFraction = targetFraction
                        dragging = true
                        var completed = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                targetFraction = fractionAt(change.position.x, width)
                                dragFraction = targetFraction
                                change.consume()
                                completed = true
                                break
                            }
                            targetFraction = fractionAt(change.position.x, width)
                            dragFraction = targetFraction
                            change.consume()
                        }
                        if (completed) {
                            latestOnSeek((targetFraction * duration.toFloat()).toLong().coerceIn(0L, duration))
                        }
                        dragging = false
                    }
                }
                .semantics {
                    contentDescription = strings["player.seek_bar"]
                    progressBarRangeInfo = ProgressBarRangeInfo(accessibilityFraction, 0f..1f)
                    setProgress { target ->
                        val targetMs = (target.coerceIn(0f, 1f) * safeDuration.toFloat()).toLong()
                            .coerceIn(0L, safeDuration)
                        latestOnSeek(targetMs)
                        true
                    }
                },
        ) {
            val trackHeight = 4.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            val centerY = size.height / 2f
            val top = centerY - trackHeight / 2f
            val thumbRadius = 6.dp.toPx()
            val fullWidth = size.width
            val visualPositionMs = if (dragging) {
                (dragFraction * safeDuration.toFloat()).toLong()
            } else {
                shown.value.toLong()
            }
            val fraction = if (safeDuration > 0L) {
                (visualPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

            drawRoundRect(
                color = MuifyColors.ProgressTrack,
                topLeft = Offset(0f, top),
                size = Size(fullWidth, trackHeight),
                cornerRadius = radius,
            )
            if (bufferedFraction > 0f) {
                val bufferedWidth = fullWidth * bufferedFraction
                drawRoundRect(
                    color = MuifyColors.ProgressBuffered,
                    topLeft = Offset(if (rtl) fullWidth - bufferedWidth else 0f, top),
                    size = Size(bufferedWidth, trackHeight),
                    cornerRadius = radius,
                )
            }
            // Played fill grows from the start edge: left in LTR, right in RTL.
            val rawFillWidth = fullWidth * fraction
            val rawThumbX = if (rtl) fullWidth - rawFillWidth else rawFillWidth
            val thumbX = rawThumbX.coerceIn(thumbRadius, (fullWidth - thumbRadius).coerceAtLeast(thumbRadius))
            val fillWidth = (if (dragging) {
                if (rtl) fullWidth - thumbX else thumbX
            } else {
                rawFillWidth
            }).coerceIn(0f, fullWidth)
            if (fillWidth > 0f) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(if (rtl) fullWidth - fillWidth else 0f, top),
                    size = Size(fillWidth, trackHeight),
                    cornerRadius = radius,
                )
            }
            if (dragging) {
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(thumbX, centerY),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(labelPositionMs),
                style = MuifyType.Time,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
            )
            Text(
                text = "-" + formatDuration((safeDuration - labelPositionMs).coerceAtLeast(0L)),
                style = MuifyType.Time,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Bottom row helpers
// ---------------------------------------------------------------------------

/** Outlined capsule button that opens the Lyrics overlay (48dp touch target). */
@Composable
internal fun LyricsPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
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
                .border(width = 1.dp, color = MuifyColors.WhiteOverlay20, shape = CircleShape)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = strings["player.lyrics"],
                style = MuifyType.FeedLabel,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

/** Opens the system share chooser with the "Listening to ..." blurb. */
internal fun shareTrack(context: Context, track: Track, strings: AppStrings): Boolean = runCatching {
    val text = strings.format("player.share_text", track.title, track.artistLine)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, strings["player.share_track"]))
}.isSuccess
