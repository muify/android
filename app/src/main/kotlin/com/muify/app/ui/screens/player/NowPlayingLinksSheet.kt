package com.muify.app.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.Album
import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.Track
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.ExplicitBadge
import com.muify.app.ui.components.MuifyDivider
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.components.rememberSeedGradient
import com.muify.app.ui.components.rtlMirror
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.initialsOf

/**
 * Spotify-style "Go to" sheet opened by tapping the track title or artist on Now Playing.
 *
 * Shows a compact track header, then a row that opens the track's album and one row per
 * credited artist. Rows call back through [onOpenSource] with the same `album:<id>` /
 * `artist:<id>` context ids the "PLAYING FROM" header uses, so the root closes Now Playing
 * and navigates. Album/artist ids that don't resolve in the current library are omitted or
 * disabled rather than left as dead buttons.
 */
@Composable
internal fun NowPlayingLinksSheet(
    track: Track,
    library: AppData,
    onDismiss: () -> Unit,
    onOpenSource: (String) -> Unit,
) {
    val albumId = track.albumId?.takeIf { it.isNotBlank() }
    val album = remember(library.albums, track.id, albumId) {
        val albums = library.albums
        albumId?.let { id -> albums.firstOrNull { it.id == id } }
            ?: albums.firstOrNull { track.id in it.trackIds }
    }
    val artists = remember(track.id, track.artists, track.artistLine) {
        track.artists
            .ifEmpty { listOf(ArtistRef(id = "", name = track.artistLine)) }
            .distinctBy { it.id.ifBlank { it.name } }
    }
    val knownArtistIds = remember(library.artists) { library.artists.map { it.id }.toHashSet() }
    val strings = LocalStrings.current

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = strings["player.go_to"], onClose = onDismiss)
            TrackLinksHeader(track = track)
            MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))

            album?.let { resolved ->
                AlbumLinkRow(
                    track = track,
                    album = resolved,
                    onClick = {
                        onDismiss()
                        onOpenSource("album:${resolved.id}")
                    },
                )
            }
            artists.forEachIndexed { index, ref ->
                key(ref.id, index) {
                    ArtistLinkRow(
                        name = ref.name.ifBlank { strings["common.unknown_artist"] },
                        enabled = ref.id.isNotBlank() && ref.id in knownArtistIds,
                        onClick = {
                            onDismiss()
                            onOpenSource("artist:${ref.id}")
                        },
                    )
                }
            }
        }
    }
}

/** Compact context block: current track cover, title and artist line. */
@Composable
private fun TrackLinksHeader(
    track: Track,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverUrl = track.coverUrl,
            localPath = track.localCoverPath,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            cornerRadius = 6.dp,
            seed = track.albumId ?: track.id,
            iconSize = 22.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.explicit) {
                    ExplicitBadge()
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = track.title,
                    style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = track.artistLine,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 64dp row: album cover, "Album" label, title and year, chevron. */
@Composable
private fun AlbumLinkRow(
    track: Track,
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    val title = album.title.ifBlank { track.albumTitle }.ifBlank {
        strings["common.unknown_album"]
    }
    val year = album.year
        ?: track.year
        ?: album.releaseDate?.take(4)?.toIntOrNull()
        ?: track.releaseDate?.take(4)?.toIntOrNull()
    // Album.coverUrl is a local relative path when coverIsLocal; keep a remote fallback.
    val localCover = if (album.coverIsLocal) album.coverUrl else track.localCoverPath
    val remoteCover = if (album.coverIsLocal) {
        track.coverUrl
    } else {
        album.coverUrl?.takeIf { it.isNotBlank() } ?: track.coverUrl
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClickLabel = strings["player.go_to_album"],
                onClick = onClick,
            )
            .semantics {
                contentDescription = strings.format("player.go_to_album_named", title)
            }
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverUrl = remoteCover,
            localPath = localCover,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            cornerRadius = 6.dp,
            seed = track.albumId ?: track.id,
            fallbackIcon = Icons.Rounded.Album,
            iconSize = 20.dp,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings["common.album"],
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (year != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = year.toString(),
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MuifyColors.TextSecondary,
            modifier = Modifier
                .size(20.dp)
                .rtlMirror(),
        )
    }
}

/** 64dp row: circular monogram avatar, "Artist" label, name, chevron (hidden when disabled). */
@Composable
private fun ArtistLinkRow(
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val strings = LocalStrings.current
    val clickModifier = if (enabled) {
        Modifier
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClickLabel = strings["player.go_to_artist"],
                onClick = onClick,
            )
            .semantics {
                contentDescription = strings.format("player.go_to_artist_named", name)
            }
    } else {
        Modifier.semantics { contentDescription = name }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .then(clickModifier)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtistMonogram(name = name)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings["common.artist"],
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = name,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (enabled) {
            Spacer(Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MuifyColors.TextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .rtlMirror(),
            )
        }
    }
}

/** 48dp circular initials avatar, matching the byline monogram style used on detail pages. */
@Composable
private fun ArtistMonogram(
    name: String,
    modifier: Modifier = Modifier,
) {
    val colors = rememberSeedGradient(name)
    val initials = remember(name) { initialsOf(name) }
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(colors.take(2))),
        contentAlignment = Alignment.Center,
    ) {
        if (initials.isNotEmpty()) {
            Text(
                text = initials,
                style = MuifyType.RowTitle.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                ),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = MuifyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
