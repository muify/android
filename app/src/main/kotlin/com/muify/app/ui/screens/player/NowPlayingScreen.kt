package com.muify.app.ui.screens.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.RepeatMode
import com.muify.app.ui.LocalOpenSearch
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.ExplicitBadge
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.PlayPauseCircle
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Full-screen Spotify-style Now Playing overlay.
 *
 * The root owns Back handling, the mini player, the bottom navigation, the
 * Queue/Lyrics overlays and sheets; this screen only renders the player and
 * calls back out. Dragging down on the header or artwork (or flicking) collapses
 * the overlay; swiping the artwork sideways skips tracks.
 */
@Composable
fun NowPlayingScreen(
    vm: MuifyViewModel,
    onCollapse: () -> Unit,
    onOpenSource: (String) -> Unit,
    isCovered: Boolean = false,
) {
    val player by vm.player.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val context = LocalContext.current
    val strings = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val track = player.currentTrackId?.let { library.track(it) }
    if (track == null) {
        NothingPlaying(onCollapse = onCollapse)
        return
    }

    // Dynamic backdrop derived from the album art, crossfading on track change (400ms).
    val palette = rememberArtworkPalette(
        coverUrl = track.coverUrl,
        localPath = track.localCoverPath,
        seed = track.albumId ?: track.id,
    )
    // Prewarm the next track's palette while this one plays so its colors are already in
    // CoverArt's palette cache at the transition: the 400ms crossfade then runs between two
    // real palettes instead of flashing the seed fallback first.
    val nextIndex = when {
        player.currentIndex < 0 -> -1
        player.currentIndex + 1 < player.queue.size -> player.currentIndex + 1
        player.repeatMode == RepeatMode.ALL && player.queue.isNotEmpty() -> 0
        else -> -1
    }
    val nextTrack = player.queue.getOrNull(nextIndex)?.let { library.track(it.trackId) }
    if (nextTrack != null && nextTrack.id != track.id) {
        rememberArtworkPalette(
            coverUrl = nextTrack.coverUrl,
            localPath = nextTrack.localCoverPath,
            seed = nextTrack.albumId ?: nextTrack.id,
        )
    }
    val paletteTop by animateColorAsState(
        targetValue = palette.getOrNull(0) ?: MuifyColors.NowPlayingFallback,
        animationSpec = tween(durationMillis = PALETTE_CROSSFADE_MS),
        label = "nowPlayingPaletteTop",
    )
    val paletteMid by animateColorAsState(
        targetValue = palette.getOrNull(1) ?: MuifyColors.Surface,
        animationSpec = tween(durationMillis = PALETTE_CROSSFADE_MS),
        label = "nowPlayingPaletteMid",
    )
    val backgroundBrush = remember(paletteTop, paletteMid) {
        val bridge = lerp(paletteTop, paletteMid, 0.55f)
        Brush.verticalGradient(
            0.00f to paletteTop.copy(alpha = 0.96f),
            0.24f to bridge,
            0.62f to MuifyColors.Base,
            0.72f to MuifyColors.Base,
            1.00f to MuifyColors.Base,
        )
    }
    val scrimBrush = remember {
        Brush.verticalGradient(
            0.00f to Color.Black.copy(alpha = 0.08f),
            0.36f to Color.Transparent,
            0.62f to Color.Black.copy(alpha = 0.16f),
            1.00f to Color.Black.copy(alpha = 0.36f),
        )
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var snapJob by remember { mutableStateOf<Job?>(null) }
    var artDragX by remember { mutableFloatStateOf(0f) }
    var artSnapJob by remember { mutableStateOf<Job?>(null) }
    var showLinks by remember(track.id) { mutableStateOf(false) }
    val latestOnCollapse by rememberUpdatedState(onCollapse)
    val latestHasNext by rememberUpdatedState(player.hasNext)
    val latestOnOpenSource by rememberUpdatedState(onOpenSource)

    LaunchedEffect(track.id) {
        // A track change (auto-advance, swipe skip) invalidates the "Go to" sheet for the old track.
        showLinks = false
        artSnapJob?.cancel()
        artDragX = 0f
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // Full-screen overlay guard. This observer never consumes pointer events, so every
            // gesture/click handled by a child (artwork swipes, header drag, seek, buttons, the
            // title/artist target) behaves exactly as before. Its only effect is on hit testing:
            // because a pointer-input node is now hit anywhere on the overlay, taps on
            // non-interactive spots stop here instead of falling through to the screen beneath
            // (which used to let a tap on the song title start playback from an underlying row).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            }
            .graphicsLayer {
                val h = size.height.coerceAtLeast(1f)
                translationY = dragOffset
                alpha = if (isCovered) 0f else 1f - (dragOffset / h).coerceIn(0f, 1f) * 0.35f
            }
            .background(MuifyColors.Base)
            .background(backgroundBrush)
            .background(scrimBrush),
    ) {
        val screenHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val collapseThresholdPx = screenHeightPx * 0.22f
        val flingThresholdPx = with(density) { 900.dp.toPx() }
        val skipThresholdPx = with(density) { 72.dp.toPx() }

        fun snapBack() {
            snapJob?.cancel()
            if (dragOffset <= 0f) return
            snapJob = scope.launch {
                animate(
                    initialValue = dragOffset,
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 210),
                ) { value, _ ->
                    dragOffset = value
                }
                dragOffset = 0f
            }
        }

        fun snapArtBack() {
            artSnapJob?.cancel()
            if (artDragX == 0f) return
            artSnapJob = scope.launch {
                animate(
                    initialValue = artDragX,
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 180),
                ) { value, _ ->
                    artDragX = value
                }
                artDragX = 0f
            }
        }

        val artworkDragModifier = Modifier.pointerInput(
            track.id,
            skipThresholdPx,
            collapseThresholdPx,
            flingThresholdPx,
            rtl,
        ) {
            detectArtworkSwipes(
                onDragStart = {
                    snapJob?.cancel()
                    artSnapJob?.cancel()
                },
                onHorizontalDrag = { totalDx ->
                    artDragX = totalDx.coerceIn(-skipThresholdPx * 1.5f, skipThresholdPx * 1.5f)
                },
                onVerticalDrag = { deltaY ->
                    dragOffset = (dragOffset + deltaY).coerceAtLeast(0f)
                },
                onHorizontalEnd = { totalDx ->
                    // Swipe direction is measured from the start edge, so RTL mirrors the drag.
                    val forwardDx = if (rtl) -totalDx else totalDx
                    if (forwardDx <= -skipThresholdPx) {
                        artSnapJob?.cancel()
                        artDragX = 0f
                        if (latestHasNext) vm.skipNext()
                    } else if (forwardDx >= skipThresholdPx) {
                        artSnapJob?.cancel()
                        artDragX = 0f
                        vm.skipPrevious()
                    } else {
                        snapArtBack()
                    }
                },
                onVerticalEnd = { velocity ->
                    if (dragOffset >= collapseThresholdPx || velocity >= flingThresholdPx) {
                        snapJob?.cancel()
                        latestOnCollapse()
                    } else {
                        snapBack()
                    }
                },
                onCancel = {
                    snapArtBack()
                    snapBack()
                },
            )
        }

        val collapseDragModifier = Modifier.verticalSwipeDown(
            key = collapseThresholdPx to flingThresholdPx,
            onDragStart = { snapJob?.cancel() },
            onDragDelta = { delta ->
                dragOffset = (dragOffset + delta).coerceAtLeast(0f)
            },
            onDragEnd = { velocity ->
                if (dragOffset >= collapseThresholdPx || velocity >= flingThresholdPx) {
                    snapJob?.cancel()
                    latestOnCollapse()
                } else {
                    snapBack()
                }
            },
            onDragCancel = { snapBack() },
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // -----------------------------------------------------------------
            // Header: collapse, source context, track menu
            // -----------------------------------------------------------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .then(collapseDragModifier)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton48(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = strings["player.collapse_now_playing"],
                    onClick = onCollapse,
                )
                val contextName = player.contextName.ifBlank { strings["nav.library"] }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = strings["player.go_to_source"],
                            onClick = { latestOnOpenSource(player.contextId) },
                        )
                        .semantics { contentDescription = strings["player.go_to_source"] }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = strings["player.playing_from"],
                        style = MuifyType.Overline.copy(
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            letterSpacing = 0.8.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = contextName,
                        style = MuifyType.FeedLabel.copy(
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                LocalOpenSearch.current?.let { openSearch ->
                    IconButton48(
                        icon = Icons.Rounded.Search,
                        contentDescription = strings["common.search"],
                        onClick = { openSearch(null) },
                        iconSize = 22.dp,
                    )
                }
                IconButton48(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = strings["common.more_options"],
                    onClick = { overlays.openTrackMenu(track) },
                )
            }

            // -----------------------------------------------------------------
            // Body: artwork, track info, seek, transport, bottom actions
            // -----------------------------------------------------------------
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val compact = maxHeight < 600.dp
                val infoTopPadding = if (compact) 10.dp else 20.dp
                val seekTopPadding = if (compact) 6.dp else 8.dp
                val transportVerticalPadding = if (compact) 2.dp else 8.dp
                val artworkPadding = if (compact) 4.dp else 8.dp
                val navBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val titleLineHeight = with(density) { 30.sp.toDp() }
                val artistLineHeight = with(density) { 22.sp.toDp() }
                val timeLineHeight = with(density) { 14.sp.toDp() }

                // Height the controls always need (allowing two title lines).
                // The cover takes what's left, also capped at 47% of the body,
                // so short screens shrink the art instead of clipping controls.
                val reservedHeight = infoTopPadding + titleLineHeight * 2f + 2.dp + artistLineHeight +
                    seekTopPadding + 28.dp + 2.dp + timeLineHeight +
                    transportVerticalPadding * 2f + 64.dp +
                    navBottomInset + 8.dp + 48.dp + 2.dp +
                    artworkPadding * 2f
                val heightCap = (maxHeight - reservedHeight).coerceAtLeast(0.dp)
                // 140dp is the design floor, but never force the cover larger
                // than the room left over (landscape / split-screen windows).
                val artFloor = minOf(140.dp, heightCap)
                val specArtSize = minOf(
                    maxWidth - 48.dp,
                    350.dp,
                    maxHeight * 0.47f,
                    heightCap,
                ).coerceAtLeast(artFloor)
                val durationMs = if (player.durationMs > 0L) player.durationMs else track.durationMs
                // Tall screens split their spare room between the gap above the
                // cover and the gap under the transport controls, like Spotify.
                val topSlack = (maxHeight - reservedHeight - specArtSize).coerceAtLeast(0.dp)
                val artworkTopPadding = artworkPadding + topSlack * 0.4f

                Column(modifier = Modifier.fillMaxSize()) {
                    // Swipe surface: the gap below the header, the cover and a
                    // little padding all respond to the dismiss / skip gestures.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(artworkDragModifier)
                            .padding(
                                start = 24.dp,
                                end = 24.dp,
                                top = artworkTopPadding,
                                bottom = artworkPadding,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val artState = TrackVisualState(
                            trackId = track.id,
                            queueIndex = player.currentIndex,
                            queueSize = player.queue.size,
                        )
                        val artSlidePx = with(density) { ARTWORK_SLIDE_DP.dp.roundToPx() }
                        AnimatedContent(
                            targetState = artState,
                            transitionSpec = {
                                // Spec: old art slides 24dp in the skip direction + fades 180ms;
                                // new art slides in from the opposite side + fades 240ms.
                                // Previous track mirrors the direction.
                                val forward = trackChangeDirection(
                                    initialIndex = initialState.queueIndex,
                                    initialQueueSize = initialState.queueSize,
                                    targetIndex = targetState.queueIndex,
                                    targetQueueSize = targetState.queueSize,
                                ) > 0
                                // RTL mirrors the physical slide: forward enters from the left.
                                val slideSign = if (rtl) -1 else 1
                                val enter = fadeIn(
                                    animationSpec = tween(durationMillis = ARTWORK_ENTER_MS),
                                ) + slideInHorizontally(
                                    animationSpec = tween(durationMillis = ARTWORK_ENTER_MS),
                                    initialOffsetX = {
                                        (if (forward) artSlidePx else -artSlidePx) * slideSign
                                    },
                                )
                                val exit = fadeOut(
                                    animationSpec = tween(durationMillis = ARTWORK_EXIT_MS),
                                ) + slideOutHorizontally(
                                    animationSpec = tween(durationMillis = ARTWORK_EXIT_MS),
                                    targetOffsetX = {
                                        (if (forward) -artSlidePx else artSlidePx) * slideSign
                                    },
                                )
                                (enter togetherWith exit).using(SizeTransform(clip = false))
                            },
                            label = "nowPlayingArtwork",
                            contentKey = { it.trackId },
                            modifier = Modifier.graphicsLayer { translationX = artDragX },
                            contentAlignment = Alignment.Center,
                        ) { artTarget ->
                            val artTrack = library.track(artTarget.trackId) ?: track
                            CoverArt(
                                coverUrl = artTrack.coverUrl,
                                localPath = artTrack.localCoverPath,
                                contentDescription = strings.format(
                                    "player.album_art_desc",
                                    artTrack.title,
                                ),
                                modifier = Modifier
                                    .size(specArtSize)
                                    .shadow(
                                        elevation = 24.dp,
                                        shape = RoundedCornerShape(8.dp),
                                        clip = false,
                                        ambientColor = Color.Black,
                                        spotColor = Color.Black,
                                    ),
                                cornerRadius = 8.dp,
                                seed = artTrack.albumId ?: artTrack.id,
                                iconSize = 56.dp,
                            )
                        }
                    }

                    // Title, artist, heart
                    val infoState = TrackVisualState(
                        trackId = track.id,
                        queueIndex = player.currentIndex,
                        queueSize = player.queue.size,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 12.dp, top = infoTopPadding),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // The whole title + artist block is one touch target that opens the
                        // "Go to" album/artist sheet. A clickable wrapper (rather than a modifier
                        // on AnimatedContent) keeps the hit box fixed while the track-change
                        // SizeTransform runs, and — because Compose only blocks touches where a
                        // pointer-input node is hit — it also stops taps on the title/artist from
                        // falling through the full-screen overlay to the screen underneath.
                        val infoInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = infoInteraction,
                                    indication = ripple(color = Color.White),
                                    role = Role.Button,
                                    onClickLabel = strings["player.album_artist_options"],
                                    onClick = { showLinks = true },
                                )
                                .semantics {
                                    contentDescription = strings.format(
                                        "player.album_artist_options_for",
                                        track.title,
                                    )
                                },
                        ) {
                            AnimatedContent(
                                targetState = infoState,
                                transitionSpec = {
                                    // Spec: title/artist crossfade 140ms on track change; container
                                    // resize follows the same beat so the seek row never jumps.
                                    (fadeIn(tween(durationMillis = TRACK_INFO_FADE_MS)) togetherWith
                                        fadeOut(tween(durationMillis = TRACK_INFO_FADE_MS)))
                                        .using(
                                            SizeTransform(
                                                clip = false,
                                                sizeAnimationSpec = { _, _ ->
                                                    tween(TRACK_INFO_FADE_MS)
                                                },
                                            ),
                                        )
                                },
                                label = "nowPlayingTrackInfo",
                                contentKey = { it.trackId },
                                modifier = Modifier.fillMaxWidth(),
                            ) { info ->
                                val infoTrack = library.track(info.trackId) ?: track
                                Column {
                                    Text(
                                        text = infoTrack.title,
                                        style = MuifyType.ScreenTitle,
                                        color = MuifyColors.TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        modifier = Modifier.padding(top = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = infoTrack.artistLine,
                                            style = MuifyType.BodySmall.copy(
                                                fontSize = 16.sp,
                                                lineHeight = 22.sp,
                                            ),
                                            color = MuifyColors.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (infoTrack.explicit) {
                                            Spacer(Modifier.width(6.dp))
                                            ExplicitBadge()
                                        }
                                    }
                                }
                            }
                        }
                        AnimatedContent(
                            targetState = track.id,
                            transitionSpec = {
                                // Heart updates to the incoming track in the same 140ms beat.
                                fadeIn(tween(durationMillis = TRACK_INFO_FADE_MS)) togetherWith
                                    fadeOut(tween(durationMillis = TRACK_INFO_FADE_MS))
                            },
                            label = "nowPlayingHeart",
                            modifier = Modifier.padding(start = 8.dp),
                        ) { heartTrackId ->
                            HeartButton(
                                liked = vm.isLiked(heartTrackId),
                                onClick = { vm.toggleLike(heartTrackId) },
                            )
                        }
                    }

                    // Seek bar + elapsed / remaining times
                    NowPlayingSeekSection(
                        positionState = vm.playbackPosition,
                        durationMs = durationMs,
                        playing = player.isPlaying && !isCovered,
                        // Track identity plus queue position: consecutive duplicate entries still
                        // reset the bar; a queue edit only re-anchors to the real position.
                        trackKey = track.id to player.currentIndex,
                        onSeek = vm::seekTo,
                        visible = !isCovered,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = seekTopPadding),
                    )

                    // Transport controls keep the universal English order and arrow directions
                    // in Persian too: previous on the left, next on the right.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = transportVerticalPadding),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TransportButton(
                            icon = Icons.Rounded.Shuffle,
                            contentDescription = strings["common.shuffle"],
                            onClick = vm::toggleShuffle,
                            enabled = player.queue.isNotEmpty(),
                            active = player.shuffle,
                            showActiveDot = true,
                            iconSize = 24.dp,
                        )
                        TransportButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = strings["player.prev_track"],
                            onClick = vm::skipPrevious,
                            enabled = player.hasPrevious,
                            iconSize = 34.dp,
                        )
                        PlayPauseCircle(
                            size = 64.dp,
                            isPlaying = player.isPlaying,
                            onClick = vm::togglePlayPause,
                            contentDescription = strings[
                                if (player.isPlaying) "common.pause" else "common.play"
                            ],
                        )
                        TransportButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = strings["player.next_track"],
                            onClick = vm::skipNext,
                            enabled = player.hasNext,
                            iconSize = 34.dp,
                        )
                        val repeatOne = player.repeatMode == RepeatMode.ONE
                        TransportButton(
                            icon = if (repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = strings[
                                if (repeatOne) "player.repeat_one" else "player.repeat"
                            ],
                            onClick = vm::cycleRepeat,
                            active = player.repeatMode != RepeatMode.OFF,
                            showActiveDot = true,
                            iconSize = 24.dp,
                        )
                    }
                    }

                    // Absorbs whatever slack the estimated reserve didn't spend
                    // (e.g. a one-line title), keeping the bottom actions docked.
                    Spacer(Modifier.weight(1f))

                    // Share, Lyrics, Queue
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 2.dp)
                            .height(48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton48(
                            icon = Icons.Rounded.Share,
                            contentDescription = strings["player.share_track"],
                            onClick = {
                                if (!shareTrack(context, track, strings)) {
                                    vm.showMessage(strings["player.share_failed"])
                                }
                            },
                        )
                        LyricsPill(onClick = vm::openLyrics)
                        IconButton48(
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = strings["player.open_queue"],
                            onClick = vm::openQueue,
                        )
                    }
                }
            }
        }

        // "Go to" sheet for the current track: album + artist links, opened from the
        // title/artist block above and dismissed on outside tap, Back or track change.
        if (showLinks) {
            NowPlayingLinksSheet(
                track = track,
                library = library,
                onDismiss = { showLinks = false },
                onOpenSource = { contextId ->
                    showLinks = false
                    latestOnOpenSource(contextId)
                },
            )
        }
    }
}

@Composable
private fun NothingPlaying(onCollapse: () -> Unit) {
    val strings = LocalStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        IconButton48(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = strings["player.close_now_playing"],
            onClick = onCollapse,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 4.dp, top = 4.dp),
        )
        Text(
            text = strings["player.nothing_playing"],
            style = MuifyType.BodyMedium,
            color = MuifyColors.TextSecondary,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}
