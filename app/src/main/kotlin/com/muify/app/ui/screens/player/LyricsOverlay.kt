package com.muify.app.ui.screens.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.data.LyricLine
import com.muify.app.data.LyricsResult
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Track
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.rememberArtworkPalette
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Full-screen Spotify-style lyrics overlay hosted by the root above Now Playing.
 * Synced lyrics follow playback and seek on tap; plain lyrics are shown as stanzas;
 * instrumental tracks get a dedicated state. The root owns back handling.
 */
@Composable
fun LyricsOverlay(vm: MuifyViewModel, onClose: () -> Unit) {
    val player by vm.player.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val strings = LocalStrings.current
    val currentTrackId by remember { derivedStateOf { player.currentTrackId } }
    val currentTrack = currentTrackId?.let { library.track(it) }

    val seed = currentTrack?.let { it.albumId ?: it.id } ?: "lyrics"
    val palette = rememberArtworkPalette(
        coverUrl = currentTrack?.coverUrl,
        localPath = currentTrack?.localCoverPath,
        seed = seed,
    )
    val background: Brush = remember(palette, currentTrack == null) {
        if (currentTrack == null) {
            SolidColor(MuifyColors.Base)
        } else {
            PlayerOverlayBackdrop.lyrics(palette)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PlayerOverlayTopBar(
                onClose = onClose,
                closeDescription = strings["player.close_lyrics"],
            ) {
                if (currentTrack != null) {
                    TrackHeading(track = currentTrack)
                }
            }
            if (currentTrack == null) {
                Spacer(
                    modifier = Modifier
                        .weight(1f)
                        .navigationBarsPadding(),
                )
            } else {
                LyricsBody(
                    vm = vm,
                    track = currentTrack,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TrackHeading(track: Track) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = track.title,
            style = MuifyType.RowTitle.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            ),
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = track.artistLine,
            style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

private sealed interface LyricsLoadState {
    data object Loading : LyricsLoadState
    data class Ready(val result: LyricsResult) : LyricsLoadState
    data object Unavailable : LyricsLoadState
}

@Composable
private fun LyricsBody(vm: MuifyViewModel, track: Track, modifier: Modifier = Modifier) {
    var retryKey by remember(track.id) { mutableIntStateOf(0) }
    var loadState by remember(track.id) { mutableStateOf<LyricsLoadState>(LyricsLoadState.Loading) }

    LaunchedEffect(track.id, retryKey) {
        loadState = LyricsLoadState.Loading
        val result = try {
            vm.fetchLyrics(track)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        loadState = if (result != null && result.hasContent) {
            LyricsLoadState.Ready(result)
        } else {
            LyricsLoadState.Unavailable
        }
    }

    Box(modifier = modifier) {
        when (val state = loadState) {
            LyricsLoadState.Loading -> LyricsLoading()
            LyricsLoadState.Unavailable -> LyricsUnavailable(onRetry = { retryKey++ })
            is LyricsLoadState.Ready -> {
                val result = state.result
                when {
                    result.synced.isNotEmpty() -> SyncedLyrics(vm = vm, synced = result.synced)
                    result.instrumental -> LyricsInstrumental()
                    result.plain.isNotBlank() -> PlainLyrics(plain = result.plain)
                    else -> LyricsUnavailable(onRetry = { retryKey++ })
                }
            }
        }
    }
}

@Composable
private fun LyricsLoading() {
    val strings = LocalStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = MuifyColors.Green,
                strokeWidth = 3.dp,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = strings["player.lyrics_finding"],
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun LyricsUnavailable(onRetry: () -> Unit) {
    val strings = LocalStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        EmptyState(
            icon = Icons.Rounded.MusicNote,
            title = strings["player.lyrics_unavailable_title"],
            subtitle = strings["player.lyrics_unavailable_subtitle"],
            primaryLabel = strings["common.try_again"],
            onPrimary = onRetry,
        )
    }
}

@Composable
private fun LyricsInstrumental() {
    val strings = LocalStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.60f),
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = strings["player.instrumental"],
                style = MuifyType.SheetTitle.copy(fontSize = 26.sp, lineHeight = 32.sp),
                color = MuifyColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings["player.instrumental_subtitle"],
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun SyncedLyrics(vm: MuifyViewModel, synced: List<LyricLine>) {
    // Kept as a State holder rather than a destructured value: only the derived active line is
    // read during composition, so 4 Hz position ticks never recompose the lyrics list.
    val positionState = vm.playbackPosition.collectAsStateWithLifecycle()
    val activeIndex by remember(synced) {
        derivedStateOf {
            val positionMs = positionState.value.positionMs
            synced.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
        }
    }
    val listState = rememberLazyListState()
    var positionedOnce by remember(synced) { mutableStateOf(false) }

    LaunchedEffect(activeIndex, synced) {
        if (synced.isEmpty()) return@LaunchedEffect
        val target = activeIndex.coerceIn(0, synced.lastIndex)
        // Wait for the first layout pass so the offset is based on the real viewport height;
        // afterwards the flow emits immediately.
        val viewportHeight = snapshotFlow { listState.layoutInfo.viewportSize.height }
            .first { it > 0 }
        // Place the active line around 36-40% of the viewport height.
        val offset = -(viewportHeight * 0.36f).toInt()
        if (!positionedOnce) {
            // Opening mid-song should land on the current line immediately, not scroll through
            // every previous verse; later line changes animate smoothly.
            positionedOnce = true
            val positioned = listState.scrollToLine(target, offset)
            if (!positioned) {
                listState.scrollToLine(target, 0)
            }
        } else {
            val animated = listState.animateScrollToLine(target, offset)
            if (!animated) {
                listState.animateScrollToLine(target, 0)
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(
            items = synced,
            key = { index, line -> index.toString() + "-" + line.timeMs },
        ) { index, line ->
            LyricLineItem(
                text = line.text,
                isActive = index == activeIndex,
                isPast = index < activeIndex,
                seekToMs = line.timeMs.takeIf { it > 0L },
                onSeek = vm::seekTo,
            )
        }
    }
}

@Composable
private fun LyricLineItem(
    text: String,
    isActive: Boolean,
    isPast: Boolean,
    seekToMs: Long?,
    onSeek: (Long) -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.96f,
        animationSpec = tween(durationMillis = 180),
        label = "lyricScale",
    )
    val strings = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isBlank = text.isBlank()
    val color = when {
        isActive -> MuifyColors.TextPrimary
        isPast -> MuifyColors.TextSecondary.copy(alpha = 0.5f)
        else -> MuifyColors.TextSecondary.copy(alpha = 0.8f)
    }
    val interactionSource = remember { MutableInteractionSource() }
    val clickModifier = if (seekToMs != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onClick = { onSeek(seekToMs) },
        )
    } else {
        Modifier
    }
    val interludeModifier = if (isBlank) {
        Modifier.semantics { contentDescription = strings["player.instrumental_interlude"] }
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                // Grow from the start edge of the line: left in LTR, right in RTL.
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
            }
            .then(interludeModifier)
            .then(clickModifier)
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (isBlank) {
            Text(
                text = "♪",
                style = MuifyType.LyricInactive.copy(fontSize = 22.sp, lineHeight = 28.sp),
                color = color,
                modifier = Modifier.clearAndSetSemantics {},
            )
        } else {
            Text(
                text = text,
                style = if (isActive) MuifyType.LyricActive else MuifyType.LyricInactive,
                color = color,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PlainLyrics(plain: String) {
    val strings = LocalStrings.current
    val stanzas = remember(plain) { splitPlainStanzas(plain) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "plain-caption") {
            Text(
                text = strings["player.lyrics_maybe_unsynced"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
            )
        }
        itemsIndexed(
            items = stanzas,
            key = { index, _ -> "plain-$index" },
        ) { _, stanza ->
            Text(
                text = stanza,
                style = MuifyType.LyricInactive.copy(fontSize = 22.sp, lineHeight = 32.sp),
                color = Color.White.copy(alpha = 0.9f),
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Splits un-timed lyrics on blank lines so verses keep their shape; lines within a stanza stay tight. */
private fun splitPlainStanzas(plain: String): List<String> {
    val stanzas = ArrayList<String>()
    val current = ArrayList<String>()
    for (raw in plain.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty()) {
            if (current.isNotEmpty()) {
                stanzas += current.joinToString("\n")
                current.clear()
            }
        } else {
            current += line
        }
    }
    if (current.isNotEmpty()) {
        stanzas += current.joinToString("\n")
    }
    return stanzas
}

private suspend fun LazyListState.animateScrollToLine(index: Int, scrollOffset: Int): Boolean =
    try {
        animateScrollToItem(index = index, scrollOffset = scrollOffset)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

private suspend fun LazyListState.scrollToLine(index: Int, scrollOffset: Int): Boolean =
    try {
        scrollToItem(index = index, scrollOffset = scrollOffset)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }
