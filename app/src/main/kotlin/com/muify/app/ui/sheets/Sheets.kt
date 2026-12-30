package com.muify.app.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.BuildConfig
import com.muify.app.cloud.AccountState
import com.muify.app.cloud.displayLabel
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.ui.ConfirmDialogState
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.StorageSummary
import com.muify.app.ui.TrackMenuTarget
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.ExplicitBadge
import com.muify.app.ui.components.MuifyBrandMark
import com.muify.app.ui.components.MuifyDivider
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.PlaylistCover
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.components.SheetRow
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes
import com.muify.app.ui.util.formatCount
import com.muify.app.ui.util.formatTrackCount
import com.muify.app.ui.util.playlistDisplayName
import com.muify.app.ui.util.relativeTime

/** Fallback used if a library somehow has no Liked Songs playlist row yet. */
private fun fallbackLikedPlaylist(strings: AppStrings): Playlist = Playlist(
    id = MuifyIds.LIKED_PLAYLIST,
    name = strings["sheet.liked_songs"],
    isLiked = true,
    isEditable = false,
    pinned = true,
    source = "system",
)

// ---------------------------------------------------------------------------------------------
// Track context menu
// ---------------------------------------------------------------------------------------------

@Composable
fun TrackMenuSheet(
    target: TrackMenuTarget,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenInPlaylist: (String) -> Unit,
    onSearchArchive: (String) -> Unit,
    onImportFiles: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val overlays = LocalOverlays.current
    val library by vm.library.collectAsStateWithLifecycle()
    val track = library.track(target.track.id) ?: target.track
    var showInfo by remember(track.id) { mutableStateOf(false) }

    val playable = vm.canPlay(track)
    val localAudio = vm.hasLocalAudio(track)
    val hasAudio = track.hasAudio
    val isLiked = library.likedPlaylist?.trackIds?.contains(track.id) == true

    val contextPlaylistId = target.playlistId
    val targetPlaylist = contextPlaylistId?.let { id -> library.playlists.firstOrNull { it.id == id } }
    val inLikedContext = contextPlaylistId == MuifyIds.LIKED_PLAYLIST || targetPlaylist?.isLiked == true
    val canGoPlaylist = contextPlaylistId != null && !inLikedContext && targetPlaylist != null
    val canRemoveFromPlaylist = contextPlaylistId != null && target.playlistIndex != null && !inLikedContext

    val albumId = track.albumId
    val albumExists = albumId != null && library.tracks.any { it.albumId == albumId }
    val artistId = track.primaryArtist?.id
    val artistExists = artistId != null && library.tracks.any { item -> item.artists.any { it.id == artistId } }

    val canRemoveDownload = hasAudio && (track.source == SourceKind.ARCHIVE || track.source == SourceKind.DIRECT)
    val canDeleteLocal = hasAudio && track.source == SourceKind.IMPORT
    val hasManageSection = canRemoveFromPlaylist || canRemoveDownload || canDeleteLocal
    val torrentPrefill = buildString {
        track.artists.firstOrNull()?.name?.trim()?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        append(track.title.trim())
    }.trim()

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            // Track header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverArt(
                    coverUrl = track.coverUrl,
                    localPath = track.localCoverPath,
                    contentDescription = track.albumTitle.ifBlank { track.title },
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 4.dp,
                    seed = track.albumId ?: track.id,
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
                            maxLines = 1,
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
                    if (!localAudio) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings["sheet.track.not_on_device"],
                            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 15.sp),
                            color = MuifyColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Playback (manual sourcing for missing tracks lives at the bottom of this menu)
            if (playable) {
                SheetRow(
                    icon = Icons.Rounded.PlayArrow,
                    label = strings["sheet.track.play_next"],
                    onClick = {
                        vm.playNext(track)
                        onDismiss()
                    },
                )
                SheetRow(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = strings["sheet.track.add_to_queue"],
                    onClick = {
                        vm.addToQueue(track)
                        onDismiss()
                    },
                )
            }
            if (!localAudio) {
                SheetRow(
                    icon = Icons.Rounded.Download,
                    label = strings["common.download"],
                    subtitle = if (!track.cloudTrackId.isNullOrBlank()) {
                        strings["sheet.track.download_cloud_hint"]
                    } else {
                        strings["sheet.track.download_device_hint"]
                    },
                    onClick = {
                        vm.downloadTrackForOffline(track)
                        onDismiss()
                    },
                )
            }
            SheetRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = strings["sheet.action.add_to_playlist"],
                onClick = {
                    onDismiss()
                    overlays.addToPlaylistTrackId = track.id
                },
            )
            if (isLiked) {
                SheetRow(
                    icon = Icons.Rounded.FavoriteBorder,
                    label = strings["sheet.track.remove_from_liked"],
                    onClick = {
                        vm.toggleLike(track.id)
                        onDismiss()
                    },
                )
            } else {
                SheetRow(
                    icon = Icons.Rounded.Favorite,
                    label = strings["sheet.track.add_to_liked"],
                    onClick = {
                        vm.toggleLike(track.id)
                        onDismiss()
                    },
                )
            }

            // Navigation
            if (canGoPlaylist && contextPlaylistId != null) {
                SheetRow(
                    icon = Icons.Rounded.LibraryMusic,
                    label = strings["sheet.track.go_to_playlist"],
                    onClick = {
                        onDismiss()
                        onOpenInPlaylist(contextPlaylistId)
                    },
                )
            }
            if (albumExists && albumId != null) {
                SheetRow(
                    icon = Icons.Rounded.Album,
                    label = strings["sheet.track.go_to_album"],
                    onClick = {
                        onDismiss()
                        onOpenAlbum(albumId)
                    },
                )
            }
            if (artistExists && artistId != null) {
                SheetRow(
                    icon = Icons.Rounded.Person,
                    label = strings["sheet.track.go_to_artist"],
                    onClick = {
                        onDismiss()
                        onOpenArtist(artistId)
                    },
                )
            }

            // Playlist / download management
            if (hasManageSection) {
                MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))
                val playlistId = target.playlistId
                val playlistIndex = target.playlistIndex
                if (canRemoveFromPlaylist && playlistId != null && playlistIndex != null) {
                    SheetRow(
                        icon = Icons.Rounded.Delete,
                        label = strings["sheet.track.remove_from_playlist"],
                        onClick = {
                            vm.removeFromPlaylist(playlistId, playlistIndex)
                            onDismiss()
                        },
                    )
                }
                if (canRemoveDownload) {
                    SheetRow(
                        icon = Icons.Rounded.DownloadDone,
                        label = strings["sheet.track.remove_download"],
                        onClick = {
                            vm.removeDownload(track.id)
                            onDismiss()
                        },
                    )
                }
                if (canDeleteLocal) {
                    SheetRow(
                        icon = Icons.Rounded.Delete,
                        label = strings["sheet.track.delete_from_device"],
                        destructive = true,
                        onClick = {
                            overlays.confirm(
                                ConfirmDialogState(
                                    title = strings["sheet.track.delete_title"],
                                    message = strings.format("sheet.track.delete_message", track.title),
                                    confirmLabel = strings["common.delete"],
                                    destructive = true,
                                ) { vm.deleteTrack(track.id) },
                            )
                            onDismiss()
                        },
                    )
                }
            }

            MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Manual sourcing options: the download button itself runs the one-tap smart resolver.
            if (!playable) {
                Text(
                    text = strings["sheet.track.source_manually"],
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                )
                SheetRow(
                    icon = Icons.Rounded.Search,
                    label = strings["sheet.track.find_source"],
                    subtitle = strings["sheet.track.find_source_subtitle"],
                    onClick = {
                        onDismiss()
                        overlays.openFindSource(track.id)
                    },
                )
                if (library.settings.torrentsEnabled) {
                    SheetRow(
                        icon = Icons.Rounded.TravelExplore,
                        label = strings["sheet.track.search_torrents"],
                        subtitle = strings.format("sheet.track.search_torrents_subtitle", track.title),
                        onClick = {
                            onDismiss()
                            overlays.openTorrents(prefillQuery = torrentPrefill)
                        },
                    )
                }
                SheetRow(
                    icon = Icons.Rounded.Search,
                    label = strings["sheet.action.search_archive"],
                    subtitle = strings.format(
                        "sheet.track.search_archive_subtitle",
                        track.title,
                        track.artistLine,
                    ),
                    onClick = {
                        onDismiss()
                        onSearchArchive("${track.title} ${track.artistLine}".trim())
                    },
                )
                SheetRow(
                    icon = Icons.Rounded.Link,
                    label = strings["sheet.track.attach_from_link"],
                    subtitle = strings["sheet.track.attach_from_link_subtitle"],
                    onClick = {
                        onDismiss()
                        overlays.openDirectUrl(track.id)
                    },
                )
                SheetRow(
                    icon = Icons.Rounded.FolderOpen,
                    label = strings["sheet.action.import_files"],
                    subtitle = strings["sheet.track.import_files_subtitle"],
                    onClick = {
                        onDismiss()
                        onImportFiles()
                    },
                )
                MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))
            } else {
                SheetRow(
                    icon = Icons.Rounded.Search,
                    label = strings["sheet.track.find_source"],
                    subtitle = strings["sheet.track.find_source_subtitle"],
                    onClick = {
                        onDismiss()
                        overlays.openFindSource(track.id)
                    },
                )
            }
            SheetRow(
                icon = Icons.Rounded.Refresh,
                label = strings["sheet.track.refresh_metadata"],
                subtitle = strings["sheet.track.refresh_metadata_subtitle"],
                onClick = {
                    vm.enrichTrack(track.id, force = true)
                    onDismiss()
                },
            )
            SheetRow(
                icon = Icons.Rounded.Share,
                label = strings["common.share"],
                onClick = {
                    shareText(
                        context,
                        strings.format("sheet.track.share_text", track.title, track.artistLine),
                    )
                    onDismiss()
                },
            )
            SheetRow(
                icon = Icons.Rounded.Info,
                label = if (showInfo) strings["sheet.track.hide_info"] else strings["sheet.track.show_info"],
                onClick = { showInfo = !showInfo },
            )
            if (showInfo) {
                TrackInfoBlock(track = track, playable = localAudio)
            }
        }
    }
}

@Composable
private fun TrackInfoBlock(
    track: Track,
    playable: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = LocalStrings.current
    val uriHandler = LocalUriHandler.current
    val listSeparator = strings["sheet.info.list_separator"]
    val sourcePage = track.sourceUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
    val enrichedRows = buildList {
        track.mbid?.takeIf { it.isNotBlank() }?.let { add(strings["sheet.info.musicbrainz_id"] to it.trim()) }
        track.isrc?.takeIf { it.isNotBlank() }?.let { add(strings["sheet.info.isrc"] to it.trim()) }
        val genreText = track.genres.filter { it.isNotBlank() }.joinToString(listSeparator)
        if (genreText.isNotBlank()) add(strings["sheet.info.genres"] to genreText)
        val tagText = track.tags.filter { it.isNotBlank() }.joinToString(listSeparator)
        if (tagText.isNotBlank()) add(strings["sheet.info.tags"] to tagText)
        track.label?.takeIf { it.isNotBlank() }?.let { add(strings["sheet.info.label"] to it.trim()) }
        track.releaseDate?.takeIf { it.isNotBlank() }?.let { add(strings["sheet.info.release_date"] to it.trim()) }
        track.albumType?.takeIf { it.isNotBlank() }?.let { add(strings["sheet.info.album_type"] to it.trim()) }
        if (track.enrichmentSources.isNotEmpty()) {
            val sources = track.enrichmentSources
                .mapNotNull { raw ->
                    raw.trim().takeIf { it.isNotEmpty() }?.let { metadataSourceName(it, strings) }
                }
                .filter { it.isNotBlank() }
                .distinct()
            if (sources.isNotEmpty()) add(strings["sheet.info.metadata_sources"] to sources.joinToString(listSeparator))
        }
        if (track.enrichedAt > 0L) {
            add(strings["sheet.info.last_enriched"] to relativeTime(track.enrichedAt, strings = strings))
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        TrackInfoLine(
            label = strings["sheet.info.on_device"],
            value = if (playable) strings["sheet.info.yes"] else strings["sheet.info.no"],
        )
        TrackInfoLine(
            label = strings["sheet.info.duration"],
            value = if (track.durationMs > 0L) track.durationLabel else "—",
        )
        TrackInfoLine(label = strings["sheet.info.source"], value = sourceLabel(track, strings))
        TrackInfoLine(
            label = strings["sheet.info.licence"],
            value = track.license?.takeIf { it.isNotBlank() } ?: strings["sheet.info.not_specified"],
        )
        TrackInfoLine(
            label = strings["sheet.info.attribution"],
            value = track.attribution?.takeIf { it.isNotBlank() } ?: "—",
        )
        TrackInfoLine(
            label = strings["sheet.info.source_page"],
            value = sourcePage ?: "—",
            onClick = sourcePage?.let { url ->
                {
                    runCatching { uriHandler.openUri(url) }
                    Unit
                }
            },
            trailingIcon = if (sourcePage != null) Icons.AutoMirrored.Rounded.OpenInNew else null,
            trailingIconContentDescription = strings["sheet.info.open_source_page"],
        )
        if (enrichedRows.isNotEmpty()) {
            MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))
            enrichedRows.forEach { (label, value) ->
                TrackInfoLine(label = label, value = value)
            }
        }
    }
}

@Composable
private fun TrackInfoLine(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    trailingIconContentDescription: String? = null,
) {
    val interactive = onClick != null
    val rowModifier = modifier
        .fillMaxWidth()
        .then(
            if (onClick != null) {
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onClick)
                    .heightIn(min = 48.dp)
                    .padding(vertical = 6.dp)
            } else {
                Modifier.padding(vertical = 5.dp)
            },
        )
    Row(
        modifier = rowModifier,
        verticalAlignment = if (interactive) Alignment.CenterVertically else Alignment.Top,
    ) {
        Text(
            text = label,
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.TextSecondary,
            modifier = Modifier.width(92.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = MuifyColors.TextPrimary,
            maxLines = if (interactive) 1 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingIcon != null) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = trailingIcon,
                contentDescription = trailingIconContentDescription,
                tint = MuifyColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun sourceLabel(track: Track, strings: AppStrings): String = when (track.source) {
    SourceKind.ARCHIVE -> strings["sheet.info.source_archive"]
    SourceKind.DIRECT -> strings["sheet.info.source_direct"]
    SourceKind.IMPORT -> strings["sheet.info.source_import"]
    SourceKind.SAMPLE -> strings["sheet.info.source_sample"]
    SourceKind.SPOTIFY -> strings["sheet.info.source_spotify"]
    SourceKind.CATALOG -> strings["sheet.info.source_catalog"]
    SourceKind.CLOUD -> strings["sheet.info.source_cloud"]
    SourceKind.PREVIEW -> strings["sheet.info.source_preview"]
    else -> track.source.ifBlank { strings["sheet.info.unknown_source"] }
}

/** Maps stored enrichment source ids (provider ids or short bundle names) to readable names. */
private fun metadataSourceName(source: String, strings: AppStrings): String {
    val key = source.trim().lowercase()
    return when (key) {
        "musicbrainz" -> "MusicBrainz"
        "cover_art_archive", "coverartarchive", "caa" -> "Cover Art Archive"
        "deezer", "deezer_metadata" -> "Deezer"
        "itunes", "itunes_metadata" -> "iTunes"
        "wikipedia" -> "Wikipedia"
        "wikidata" -> "Wikidata"
        "wikimedia_commons", "wikimedia" -> "Wikimedia Commons"
        "lrclib" -> "LRCLIB"
        "bundled" -> strings["sheet.info.meta_bundled"]
        "spotify_export", "spotify" -> strings["sheet.info.meta_spotify_export"]
        "internet_archive" -> strings["sheet.info.source_archive"]
        "acousticbrainz" -> "AcousticBrainz"
        "local", "file_tags", "tags" -> strings["sheet.info.meta_file_tags"]
        "theaudiodb" -> "TheAudioDB"
        "discogs" -> "Discogs"
        "last_fm", "lastfm" -> "Last.fm"
        "fanart_tv" -> "Fanart.tv"
        else -> key
            .split('_', '-', ' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                when (part) {
                    "itunes" -> "iTunes"
                    "lrclib" -> "LRCLIB"
                    else -> part.replaceFirstChar { it.uppercase() }
                }
            }
            .ifBlank { source.trim() }
    }
}

// ---------------------------------------------------------------------------------------------
// Add to playlist
// ---------------------------------------------------------------------------------------------

@Composable
fun AddToPlaylistSheet(
    trackId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onCreateNew: (String) -> Unit,
) {
    val strings = LocalStrings.current
    val library by vm.library.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var query by remember(trackId) { mutableStateOf("") }
    val justAdded = remember(trackId) { mutableStateListOf<String>() }

    val likedTitle = strings["sheet.liked_songs"]
    val likedPlaylist = library.likedPlaylist ?: fallbackLikedPlaylist(strings)
    val isLikedNow = library.likedPlaylist?.trackIds?.contains(trackId) == true
    val regularPlaylists = remember(library.playlists) {
        library.playlistsSorted.filterNot { it.isLiked || it.id == MuifyIds.LIKED_PLAYLIST }
    }
    val tracksById = remember(library.tracks) { library.tracks.associateBy { it.id } }
    val trimmedQuery = query.trim()
    val showLiked = trimmedQuery.isEmpty() ||
        likedPlaylist.name.contains(trimmedQuery, ignoreCase = true) ||
        likedTitle.contains(trimmedQuery, ignoreCase = true)
    val visiblePlaylists = if (trimmedQuery.isEmpty()) {
        regularPlaylists
    } else {
        regularPlaylists.filter { it.name.contains(trimmedQuery, ignoreCase = true) }
    }

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
        ) {
            SheetHeader(title = strings["sheet.action.add_to_playlist"], onClose = onDismiss)
            if (regularPlaylists.isNotEmpty()) {
                MuifyTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = strings["sheet.add_to_playlist.search_placeholder"],
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                NewPlaylistRow(onClick = { onCreateNew(trackId) })
                if (showLiked) {
                    PlaylistPickerRow(
                        playlist = likedPlaylist,
                        title = likedTitle,
                        coverTracks = likedPlaylist.trackIds.mapNotNull { tracksById[it] },
                        subtitle = strings.format(
                            "sheet.add_to_playlist.playlist_subtitle",
                            formatTrackCount(likedPlaylist.trackIds.size, strings),
                        ),
                        onClick = { if (!isLikedNow) vm.toggleLike(trackId) },
                        trailing = {
                            if (isLikedNow) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = strings["sheet.add_to_playlist.added_liked"],
                                    tint = MuifyColors.Green,
                                    modifier = Modifier.size(22.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AddCircle,
                                    contentDescription = null,
                                    tint = MuifyColors.TextSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        },
                    )
                }
                visiblePlaylists.forEach { playlist ->
                    val added = playlist.id in justAdded
                    PlaylistPickerRow(
                        playlist = playlist,
                        coverTracks = playlist.trackIds.mapNotNull { tracksById[it] },
                        subtitle = strings.format(
                            "sheet.add_to_playlist.playlist_subtitle",
                            formatTrackCount(playlist.trackIds.size, strings),
                        ),
                        onClick = {
                            if (!added) {
                                vm.addToPlaylist(playlist.id, trackId)
                                justAdded.add(playlist.id)
                            }
                        },
                        trailing = {
                            if (added) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = strings.format(
                                        "sheet.add_to_playlist.added_to",
                                        playlistDisplayName(playlist, strings),
                                    ),
                                    tint = MuifyColors.Green,
                                    modifier = Modifier.size(22.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AddCircle,
                                    contentDescription = null,
                                    tint = MuifyColors.TextSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        },
                    )
                }
                if (trimmedQuery.isNotEmpty() && !showLiked && visiblePlaylists.isEmpty()) {
                    Text(
                        text = strings.format("sheet.add_to_playlist.no_matches", trimmedQuery),
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NewPlaylistRow(onClick: () -> Unit) {
    val strings = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MuifyColors.Tile)
                .border(width = 1.dp, color = MuifyColors.WhiteOverlay16, shape = RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = MuifyColors.TextPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = strings["sheet.playlist.new"],
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PlaylistPickerRow(
    playlist: Playlist,
    coverTracks: List<Track>,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
    title: String? = null,
) {
    val strings = LocalStrings.current
    val resolvedTitle = title ?: playlistDisplayName(playlist, strings)
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(
            playlist = playlist,
            tracks = coverTracks,
            modifier = Modifier.size(48.dp),
            cornerRadius = 4.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = resolvedTitle,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

// ---------------------------------------------------------------------------------------------
// Create playlist
// ---------------------------------------------------------------------------------------------

@Composable
fun CreatePlaylistSheet(
    seedTrackId: String?,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit = {},
) {
    val strings = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        if (!submitting) {
            val cleanName = name.trim()
            if (cleanName.isNotEmpty()) {
                submitting = true
                val id = vm.createPlaylist(cleanName, description.trim())
                if (seedTrackId != null) vm.addToPlaylist(id, seedTrackId)
                onDismiss()
                onCreated(id)
            }
        }
    }

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(
                title = if (seedTrackId != null) {
                    strings["sheet.action.add_to_playlist"]
                } else {
                    strings["sheet.playlist.new"]
                },
                onClose = onDismiss,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CoverArt(
                    coverUrl = null,
                    localPath = null,
                    contentDescription = null,
                    modifier = Modifier.size(96.dp),
                    cornerRadius = 8.dp,
                    seed = name.trim().ifBlank { "new-playlist" },
                    fallbackIcon = Icons.Rounded.MusicNote,
                    iconSize = 36.dp,
                )
                Spacer(Modifier.height(16.dp))
                MuifyTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = strings["sheet.playlist.name_placeholder"],
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                MuifyTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = strings["sheet.playlist.description_placeholder"],
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MuifyTextButton(text = strings["common.cancel"], onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    MuifyPillButton(
                        text = strings["sheet.playlist.create"],
                        onClick = submit,
                        enabled = name.isNotBlank() && !submitting,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Edit playlist
// ---------------------------------------------------------------------------------------------

@Composable
fun EditPlaylistSheet(
    playlistId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val library by vm.library.collectAsStateWithLifecycle()
    val playlist = library.playlists.firstOrNull { it.id == playlistId }
    if (playlist == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var name by remember(playlist.id) { mutableStateOf(playlist.name) }
    var description by remember(playlist.id) { mutableStateOf(playlist.description) }
    var saving by remember(playlist.id) { mutableStateOf(false) }
    val coverTracks = remember(playlist.trackIds, library.tracks) { library.tracksFor(playlist) }

    val save: () -> Unit = {
        if (!saving) {
            val cleanName = name.trim()
            if (cleanName.isNotEmpty()) {
                saving = true
                vm.updatePlaylist(playlist.id, cleanName, description.trim())
                onDismiss()
            }
        }
    }

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = strings["sheet.playlist.edit_details"], onClose = onDismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlaylistCover(
                    playlist = playlist,
                    tracks = coverTracks,
                    modifier = Modifier.size(96.dp),
                    cornerRadius = 8.dp,
                )
                Spacer(Modifier.height(16.dp))
                MuifyTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = strings["sheet.playlist.name_placeholder"],
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                MuifyTextField(
                    value = description,
                    onValueChange = { description = it },
                    placeholder = strings["sheet.playlist.description_placeholder"],
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MuifyTextButton(text = strings["common.cancel"], onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    MuifyPillButton(
                        text = strings["common.save"],
                        onClick = save,
                        enabled = name.isNotBlank() && !saving,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Playlist overflow menu
// ---------------------------------------------------------------------------------------------

@Composable
fun EntityMenuSheet(
    playlistId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onOpenEdit: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val overlays = LocalOverlays.current
    val library by vm.library.collectAsStateWithLifecycle()
    val playlist = library.playlists.firstOrNull { it.id == playlistId }
    if (playlist == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val editable = playlist.isEditable && !playlist.isLiked && playlist.id != MuifyIds.LIKED_PLAYLIST
    val tracks = remember(playlist.trackIds, library.tracks) { library.tracksFor(playlist) }
    val downloadableTracks = remember(tracks) {
        tracks.filter { !vm.hasLocalAudio(it) }
    }
    val isPinned = playlist.pinned

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCover(
                    playlist = playlist,
                    tracks = tracks,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = 4.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playlistDisplayName(playlist, strings),
                        style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.format(
                            "sheet.add_to_playlist.playlist_subtitle",
                            formatTrackCount(playlist.trackIds.size, strings),
                        ),
                        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            if (editable) {
                SheetRow(
                    icon = Icons.Rounded.Edit,
                    label = strings["sheet.playlist.edit_details"],
                    onClick = {
                        onDismiss()
                        onOpenEdit()
                    },
                )
                SheetRow(
                    icon = Icons.Rounded.PushPin,
                    label = if (isPinned) strings["sheet.playlist.unpin"] else strings["sheet.playlist.pin"],
                    onClick = {
                        vm.setPinned(playlist.id, !isPinned)
                        onDismiss()
                    },
                )
                if (downloadableTracks.isNotEmpty()) {
                    SheetRow(
                        icon = Icons.Rounded.Download,
                        label = strings["sheet.playlist.download_all"],
                        subtitle = strings.plural(
                            downloadableTracks.size,
                            "sheet.playlist.not_on_device_one",
                            "sheet.playlist.not_on_device_many",
                        ),
                        onClick = {
                            vm.downloadTracksForOffline(downloadableTracks)
                            onDismiss()
                        },
                    )
                }
            }
            SheetRow(
                icon = Icons.Rounded.Share,
                label = strings["common.share"],
                onClick = {
                    shareText(
                        context,
                        strings.format(
                            "sheet.playlist.share_text",
                            playlistDisplayName(playlist, strings),
                            playlist.trackIds.size,
                        ),
                    )
                    onDismiss()
                },
            )
            if (editable) {
                MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))
                SheetRow(
                    icon = Icons.Rounded.Delete,
                    label = strings["sheet.playlist.delete"],
                    destructive = true,
                    onClick = {
                        overlays.confirm(
                            ConfirmDialogState(
                                title = strings["sheet.playlist.delete_title"],
                                message = strings.format("sheet.playlist.delete_message", playlistDisplayName(playlist, strings)),
                                confirmLabel = strings["common.delete"],
                                destructive = true,
                            ) { vm.deletePlaylist(playlist.id) },
                        )
                        onDismiss()
                    },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Profile
// ---------------------------------------------------------------------------------------------

@Composable
fun ProfileSheet(
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val strings = LocalStrings.current
    val overlays = LocalOverlays.current
    val library by vm.library.collectAsStateWithLifecycle()
    val accountState by vm.accountState.collectAsStateWithLifecycle()
    var summary by remember { mutableStateOf<StorageSummary?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        summary = runCatching { vm.storageSummary() }.getOrNull()
    }
    val signedIn = accountState as? AccountState.SignedIn
    val identityTitle = signedIn?.let { state ->
        val username = state.username.ifBlank { state.user.username }.trim()
        val handle = if (username.isNotBlank()) "@$username" else state.email.ifBlank { state.user.email }.trim()
        state.user.effectiveDisplayName.ifBlank {
            handle.ifBlank { strings["sheet.profile.cloud_account"] }
        }
    } ?: strings["sheet.profile.local_listener"]
    val identitySubtitle = when {
        signedIn == null -> strings["sheet.profile.local_subtitle"]
        else -> buildString {
            val username = signedIn.username.ifBlank { signedIn.user.username }.trim()
            val handle = if (username.isNotBlank()) "@$username" else signedIn.email.ifBlank { signedIn.user.email }.trim()
            if (handle.isNotBlank() && handle != identityTitle) append(handle)
            if (isNotEmpty()) append(" · ")
            append(
                strings.format(
                    "sheet.profile.account_with_plan",
                    signedIn.plan.displayLabel(strings),
                ),
            )
        }
    }

    val totalTracks = summary?.totalTracks ?: library.tracks.size
    val downloadedTracks = summary?.downloadedTracks ?: library.tracks.count { it.hasAudio }
    val stats = buildList {
        add(
            strings.format(
                if (totalTracks == 1) "sheet.profile.stats_tracks_one" else "sheet.profile.stats_tracks_many",
                formatCount(totalTracks.toLong()),
            ),
        )
        add(strings.format("sheet.profile.stats_downloaded", formatCount(downloadedTracks.toLong())))
        summary?.takeIf { it.totalBytes > 0L }?.let {
            add(strings.format("sheet.profile.stats_on_device", formatBytes(it.totalBytes)))
        }
    }.joinToString(" • ")
    val avatarBrush = remember {
        Brush.linearGradient(
            colors = listOf(MuifyColors.GreenBright, MuifyColors.GreenPressed),
            start = Offset.Zero,
            end = Offset.Infinite,
        )
    }

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(avatarBrush),
                    contentAlignment = Alignment.Center,
                ) {
                    MuifyBrandMark(size = 38.dp)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = identityTitle,
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = identitySubtitle,
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.TextSecondary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stats,
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(20.dp))
            SheetRow(
                icon = Icons.Rounded.Person,
                label = if (signedIn != null) {
                    strings["sheet.profile.cloud_account"]
                } else {
                    strings["sheet.profile.sign_in"]
                },
                subtitle = if (signedIn != null) {
                    strings.format(
                        "sheet.profile.account_subtitle",
                        signedIn.plan.displayLabel(strings),
                    )
                } else {
                    strings["sheet.profile.sign_in_subtitle"]
                },
                onClick = {
                    onDismiss()
                    onOpenAccount()
                },
            )
            SheetRow(
                icon = Icons.Rounded.Settings,
                label = strings["sheet.profile.settings_privacy"],
                onClick = {
                    onDismiss()
                    onOpenSettings()
                },
            )
            SheetRow(
                icon = Icons.Rounded.DownloadDone,
                label = strings["sheet.profile.downloads"],
                onClick = {
                    onDismiss()
                    onOpenDownloads()
                },
            )
            SheetRow(
                icon = Icons.Rounded.TravelExplore,
                label = strings["sheet.profile.sources"],
                onClick = {
                    onDismiss()
                    onOpenSources()
                },
            )
            SheetRow(
                icon = Icons.Rounded.AddCircle,
                label = strings["sheet.add_music.title"],
                onClick = {
                    onDismiss()
                    overlays.addMusicOpen = true
                },
            )
            MuifyDivider(modifier = Modifier.padding(vertical = 4.dp))
            SheetRow(
                icon = Icons.Rounded.Info,
                label = strings["sheet.profile.about"],
                subtitle = strings.format("sheet.profile.about_subtitle", BuildConfig.VERSION_NAME),
                onClick = { showAbout = !showAbout },
            )
            if (showAbout) {
                Text(
                    text = strings["sheet.profile.about_body"],
                    style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Add music
// ---------------------------------------------------------------------------------------------

@Composable
fun AddMusicSheet(
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onImportFiles: () -> Unit,
    onImportBackup: () -> Unit,
    onAddUrl: () -> Unit,
    onSearchArchive: () -> Unit,
    torrentsEnabled: Boolean = false,
    onAddTorrent: () -> Unit = {},
    onSyncFolders: () -> Unit = {},
) {
    val strings = LocalStrings.current
    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = strings["sheet.add_music.title"], onClose = onDismiss)
            Text(
                text = strings["sheet.add_music.intro"],
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(16.dp))
            SheetRow(
                icon = Icons.Rounded.Search,
                label = strings["sheet.action.search_archive"],
                subtitle = strings["sheet.add_music.archive_subtitle"],
                onClick = onSearchArchive,
            )
            SheetRow(
                icon = Icons.Rounded.FolderOpen,
                label = strings["sheet.action.import_files"],
                subtitle = strings["sheet.add_music.import_subtitle"],
                onClick = onImportFiles,
            )
            SheetRow(
                icon = Icons.Rounded.Sync,
                label = strings["sheet.add_music.sync_folders"],
                subtitle = strings["sheet.add_music.sync_folders_subtitle"],
                onClick = onSyncFolders,
            )
            SheetRow(
                icon = Icons.Rounded.UploadFile,
                label = strings["sheet.add_music.import_spotify"],
                subtitle = strings["sheet.add_music.import_spotify_subtitle"],
                onClick = onImportBackup,
            )
            SheetRow(
                icon = Icons.Rounded.Link,
                label = strings["sheet.action.add_from_link"],
                subtitle = strings["sheet.add_music.add_from_link_subtitle"],
                onClick = onAddUrl,
            )
            if (torrentsEnabled) {
                SheetRow(
                    icon = Icons.Rounded.Download,
                    label = strings["sheet.add_music.torrents"],
                    subtitle = strings["sheet.add_music.torrents_subtitle"],
                    onClick = onAddTorrent,
                )
            }
            Text(
                text = strings["sheet.add_music.footer"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Direct URL
// ---------------------------------------------------------------------------------------------

@Composable
fun DirectUrlSheet(
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val overlays = LocalOverlays.current
    val library by vm.library.collectAsStateWithLifecycle()
    val attachTrack = overlays.directUrlAttachTrackId?.let { library.track(it) }

    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var attested by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val attestInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(attachTrack?.id) {
        if (attachTrack != null) {
            title = attachTrack.title
            artist = attachTrack.artistLine
            album = attachTrack.albumTitle
        }
    }

    val submit: () -> Unit = {
        if (!submitting && url.isNotBlank() && attested) {
            submitting = true
            val result = vm.downloadDirectUrl(
                url = url.trim(),
                title = if (attachTrack != null) attachTrack.title else title.trim(),
                artist = if (attachTrack != null) attachTrack.artistLine else artist.trim(),
                album = if (attachTrack != null) attachTrack.albumTitle else album.trim(),
                attachTrackId = attachTrack?.id,
            )
            error = result
            if (result == null) {
                onDismiss()
            } else {
                submitting = false
            }
        }
    }

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(
                title = if (attachTrack != null) {
                    strings["sheet.direct_url.title_attach"]
                } else {
                    strings["sheet.action.add_from_link"]
                },
                onClose = onDismiss,
            )
            if (attachTrack != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(
                        coverUrl = attachTrack.coverUrl,
                        localPath = attachTrack.localCoverPath,
                        contentDescription = attachTrack.albumTitle.ifBlank { attachTrack.title },
                        modifier = Modifier.size(48.dp),
                        cornerRadius = 4.dp,
                        seed = attachTrack.albumId ?: attachTrack.id,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = attachTrack.title,
                            style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = MuifyColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = attachTrack.artistLine,
                            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                            color = MuifyColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings["sheet.direct_url.attach_note"],
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MuifyTextField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = strings["sheet.direct_url.title_placeholder"],
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    MuifyTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        placeholder = strings["sheet.direct_url.artist_placeholder"],
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                    )
                    MuifyTextField(
                        value = album,
                        onValueChange = { album = it },
                        placeholder = strings["sheet.direct_url.album_placeholder"],
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = strings["sheet.direct_url.audio_link"],
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            MuifyTextField(
                value = url,
                onValueChange = {
                    url = it
                    if (error != null) error = null
                },
                placeholder = "https://example.com/track.mp3",
                modifier = Modifier.padding(horizontal = 16.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = attested,
                        interactionSource = attestInteraction,
                        indication = ripple(color = Color.White),
                        role = Role.Checkbox,
                        onValueChange = {
                            attested = it
                            if (error != null) error = null
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (attested) MuifyColors.Green else Color.Transparent)
                        .border(
                            width = 2.dp,
                            color = if (attested) MuifyColors.Green else Color.White.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(4.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (attested) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MuifyColors.Black,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = strings["sheet.direct_url.rights"],
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
            if (error != null) {
                Text(
                    text = error.orEmpty(),
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                MuifyPillButton(
                    text = strings["common.download"],
                    onClick = submit,
                    enabled = url.isNotBlank() && attested && !submitting,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = strings["sheet.direct_url.footer"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Confirm dialog
// ---------------------------------------------------------------------------------------------

@Composable
fun ConfirmDialog(
    state: ConfirmDialogState,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val confirmLabel = state.confirmLabel.ifBlank { strings["common.confirm"] }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MuifyColors.Surface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 400.dp)
                .fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = state.title,
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = state.message,
                    style = MuifyType.BodySmall.copy(lineHeight = 20.sp),
                    color = MuifyColors.TextSecondary,
                )
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MuifyTextButton(text = strings["common.cancel"], onClick = onDismiss)
                    Spacer(Modifier.width(8.dp))
                    if (state.destructive) {
                        MuifyTextButton(
                            text = confirmLabel,
                            onClick = {
                                state.onConfirm()
                                onDismiss()
                            },
                            color = MuifyColors.Error,
                        )
                    } else {
                        MuifyPillButton(
                            text = confirmLabel,
                            onClick = {
                                state.onConfirm()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}
