package com.muify.app.ui.screens.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Album
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.ui.LocalOpenSearch
import com.muify.app.ui.components.CircleOutlineButton
import com.muify.app.ui.components.CloudRequestBadge
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.CoverCard
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.PlayFab
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.rememberSeedGradient
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatLongDuration
import com.muify.app.ui.util.formatTrackCount
import com.muify.app.ui.util.initialsOf
import com.muify.app.ui.util.playlistDisplayName

// ---------------------------------------------------------------------------------------------
// Shared tokens & label helpers
// ---------------------------------------------------------------------------------------------

/** 13sp secondary text used for playlist, album and artist meta lines. */
internal val DetailMetaStyle: TextStyle = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)

/** Violet-to-blue hero wash for the Liked Songs system playlist. */
internal val LikedHeroPalette: List<Color> = listOf(MuifyColors.LikedStart, MuifyColors.LikedEnd, MuifyColors.Base)

/** Vertical hero wash: palette top fading through a softer tint into the #121212 canvas. */
internal fun detailHeroBrush(palette: List<Color>): Brush {
    val top = palette.firstOrNull() ?: MuifyColors.Tile
    return Brush.verticalGradient(
        0f to top.copy(alpha = 0.85f),
        0.55f to top.copy(alpha = 0.65f),
        1f to MuifyColors.Base,
    )
}

/** "42 songs, 2 hr 34 min" — duration is omitted when no track carries one. */
internal fun detailTrackStatsLabel(
    trackCount: Int,
    totalDurationMs: Long,
    strings: AppStrings,
): String =
    if (totalDurationMs > 0L) {
        "${formatTrackCount(trackCount, strings)}, ${formatLongDuration(totalDurationMs, strings)}"
    } else {
        formatTrackCount(trackCount, strings)
    }

/** "2024 • 12 songs, 44 min" (year omitted when unknown). */
internal fun detailAlbumMetaLabel(
    year: Int?,
    trackCount: Int,
    totalDurationMs: Long,
    strings: AppStrings,
): String {
    val counts = detailTrackStatsLabel(trackCount, totalDurationMs, strings)
    return if (year != null && year > 0) "$year • $counts" else counts
}

/** "Album • 2024" for album cover cards. */
internal fun detailAlbumCardSubtitle(album: Album, strings: AppStrings): String =
    if (album.year != null && album.year > 0) {
        strings.format("detail.album_with_year", album.year)
    } else {
        strings["common.album"]
    }

/** "1 album" / "3 albums". */
internal fun detailAlbumCountLabel(albumCount: Int, strings: AppStrings): String =
    strings.plural(albumCount.coerceAtLeast(0).toLong(), "common.count.album.one", "common.count.album.many")

// ---------------------------------------------------------------------------------------------
// Collapsing pinned top bar
// ---------------------------------------------------------------------------------------------

/**
 * Transparent top bar pinned over the hero. Once the hero scrolls away it turns solid and
 * fades in a single-line condensed title. Back is always available.
 */
@Composable
internal fun DetailTopBar(
    title: String,
    scrolled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onMore: (() -> Unit)? = null,
    moreContentDescription: String? = null,
    moreIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.MoreHoriz,
) {
    val strings = LocalStrings.current
    val barColor by animateColorAsState(
        targetValue = if (scrolled) MuifyColors.Base else Color.Transparent,
        animationSpec = tween(durationMillis = 200),
        label = "detailTopBarColor",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(barColor)
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 8.dp),
    ) {
        IconButton48(
            icon = Icons.AutoMirrored.Rounded.ArrowBackIos,
            contentDescription = strings["common.back"],
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .background(Color.Black.copy(alpha = 0.35f), CircleShape),
            iconSize = 20.dp,
        )
        AnimatedVisibility(
            visible = scrolled,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = 120)),
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 56.dp),
        ) {
            Text(
                text = title,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val openSearch = LocalOpenSearch.current
        if (onMore != null || openSearch != null) {
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (openSearch != null) {
                    IconButton48(
                        icon = Icons.Rounded.Search,
                        contentDescription = strings["common.search"],
                        onClick = { openSearch(null) },
                        iconSize = 22.dp,
                    )
                }
                if (onMore != null) {
                    IconButton48(
                        icon = moreIcon,
                        contentDescription = moreContentDescription ?: strings["common.more_options"],
                        onClick = onMore,
                        iconSize = 24.dp,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Hero building blocks
// ---------------------------------------------------------------------------------------------

/**
 * Full-bleed gradient hero. Clears the status bar and the 56dp top bar, then adds the 24dp
 * top gap used by every detail page. Callers supply cover, title block, actions and spacer.
 */
@Composable
internal fun DetailHero(
    palette: List<Color>,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(detailHeroBrush(palette))
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 56.dp + 24.dp),
        content = content,
    )
}

/**
 * Centred square cover frame (220dp, shrinking to `width - 96dp` on narrow screens) with an
 * 8dp radius and a soft shadow. [content] draws edge-to-edge inside the frame.
 */
@Composable
internal fun DetailHeroCover(
    modifier: Modifier = Modifier,
    size: Dp = 220.dp,
    shape: Shape = RoundedCornerShape(8.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val coverSize = maxOf(80.dp, minOf(size, maxWidth - 96.dp))
        Box(
            modifier = Modifier
                .size(coverSize)
                .shadow(
                    elevation = 14.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black,
                    spotColor = Color.Black,
                ),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(shape),
                content = content,
            )
        }
    }
}

@Composable
internal fun DetailOverline(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun DetailTitle(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MuifyType.HeroTitle,
) {
    Text(
        text = text,
        style = style,
        color = MuifyColors.TextPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * Playlist description clamped to [collapsedMaxLines] with a "…more" / "…less" toggle.
 * The toggle appears when the copy is longer than 100 characters or actually overflows.
 */
@Composable
internal fun DetailExpandableDescription(
    text: String,
    modifier: Modifier = Modifier,
    collapsedMaxLines: Int = 3,
) {
    if (text.isBlank()) return
    val strings = LocalStrings.current
    var expanded by remember(text) { mutableStateOf(false) }
    var overflows by remember(text) { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val canExpand = text.length > 100 || overflows

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!expanded && layout.hasVisualOverflow && !overflows) {
                    overflows = true
                }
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
                    text = if (expanded) strings["detail.less"] else strings["detail.more"],
                    style = MuifyType.BodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 20dp gradient avatar followed by "Made by {owner}" (13sp SemiBold white). */
@Composable
internal fun DetailByline(owner: String, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val name = owner.ifBlank { strings["common.you"] }
    val avatarColors = rememberSeedGradient(name)
    val initials = remember(name) { initialsOf(name).ifBlank { strings["common.you"].firstOrNull()?.uppercase() ?: "Y" } }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(avatarColors.take(2))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                style = MuifyType.Overline.copy(
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    letterSpacing = 0.sp,
                ),
                color = Color.White,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = strings.format("detail.made_by", name),
            style = DetailMetaStyle.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/**
 * 56dp action row: green play/pause FAB, outlined shuffle circle, and an optional outlined
 * download circle. Circles sit 16dp apart.
 */
@Composable
internal fun DetailActionsRow(
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    shuffleActive: Boolean = false,
    onDownload: (() -> Unit)? = null,
    downloadContentDescription: String? = null,
    cloudRequest: Boolean = false,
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
        )
        CircleOutlineButton(
            icon = Icons.Rounded.Shuffle,
            contentDescription = strings["common.shuffle"],
            onClick = onShuffle,
            active = shuffleActive,
            showActiveDot = shuffleActive,
        )
        if (onDownload != null) {
            CircleOutlineButton(
                icon = Icons.Rounded.DownloadForOffline,
                contentDescription = downloadContentDescription ?: strings["detail.download_all"],
                onClick = onDownload,
            )
        }
        if (cloudRequest) {
            CloudRequestBadge(showLabel = true)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shelves & cards
// ---------------------------------------------------------------------------------------------

/** Horizontal shelf of 140dp cover cards with 16dp gutters and 12dp gaps. */
@Composable
internal fun DetailShelf(
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Album shelf card; honours the album's local-cover flag. */
@Composable
internal fun DetailAlbumCard(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val coverUrl = if (album.coverIsLocal) null else album.coverUrl
    val localPath = if (album.coverIsLocal) album.coverUrl else null
    CoverCard(
        title = album.title,
        subtitle = detailAlbumCardSubtitle(album, strings),
        onClick = onClick,
        modifier = modifier,
        size = 140.dp,
    ) {
        CoverArt(
            coverUrl = coverUrl,
            localPath = localPath,
            contentDescription = album.title,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 8.dp,
            seed = album.id,
            fallbackIcon = Icons.Rounded.Album,
            iconSize = 32.dp,
        )
    }
}

/** Playlist shelf card ("Playlist • owner"). */
@Composable
internal fun DetailPlaylistCard(
    playlist: Playlist,
    tracks: List<Track>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    CoverCard(
        title = playlistDisplayName(playlist, strings),
        subtitle = strings.format("detail.playlist_by", playlist.owner.ifBlank { strings["common.you"] }),
        onClick = onClick,
        modifier = modifier,
        size = 140.dp,
    ) {
        PlaylistCover(
            playlist = playlist,
            tracks = tracks,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 8.dp,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Empty state block
// ---------------------------------------------------------------------------------------------

/** Left-aligned empty-playlist block rendered below the hero actions. */
@Composable
internal fun DetailPlaylistEmptyBlock(
    title: String,
    helper: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            text = title,
            style = MuifyType.SheetTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = helper,
            style = MuifyType.BodySmall,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(20.dp))
        MuifyPillButton(
            text = primaryLabel,
            onClick = onPrimary,
        )
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            MuifyTextButton(
                text = secondaryLabel,
                onClick = onSecondary,
            )
        }
    }
}
