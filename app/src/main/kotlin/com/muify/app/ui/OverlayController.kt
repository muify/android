package com.muify.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.muify.app.model.Track

data class TrackMenuTarget(
    val track: Track,
    val playlistId: String? = null,
    val playlistIndex: Int? = null,
)

data class ConfirmDialogState(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val destructive: Boolean = true,
    val onConfirm: () -> Unit,
)

/**
 * App-wide modal state hosted once by the root composable. Screens only request a sheet;
 * they never need to re-implement menus or dialogs.
 */
@Stable
class OverlayController {
    var trackMenu by mutableStateOf<TrackMenuTarget?>(null)
    var playlistMenu by mutableStateOf<String?>(null)
    var addToPlaylistTrackId by mutableStateOf<String?>(null)
    var editPlaylistId by mutableStateOf<String?>(null)
    var createPlaylistOpen by mutableStateOf(false)
    var createPlaylistSeedTrackId by mutableStateOf<String?>(null)
    var profileOpen by mutableStateOf(false)
    var addMusicOpen by mutableStateOf(false)
    var directUrlOpen by mutableStateOf(false)
    var directUrlAttachTrackId by mutableStateOf<String?>(null)
    /** Metadata-pinned licensed-source finder for a specific library track. */
    var findSourceTrackId by mutableStateOf<String?>(null)
    var torrentsOpen by mutableStateOf(false)
    var folderSyncOpen by mutableStateOf(false)
    /** Optional query pre-filled when opening torrent search from a track menu. */
    var torrentsPrefillQuery by mutableStateOf<String?>(null)
    var searchPrefill by mutableStateOf<String?>(null)
    var confirmDialog by mutableStateOf<ConfirmDialogState?>(null)

    fun openTrackMenu(track: Track, playlistId: String? = null, playlistIndex: Int? = null) {
        findSourceTrackId = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        trackMenu = TrackMenuTarget(track, playlistId, playlistIndex)
    }

    fun openPlaylistMenu(playlistId: String) {
        findSourceTrackId = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        playlistMenu = playlistId
    }

    fun openCreatePlaylist(seedTrackId: String? = null) {
        findSourceTrackId = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        createPlaylistSeedTrackId = seedTrackId
        createPlaylistOpen = true
        addToPlaylistTrackId = null
    }

    fun openDirectUrl(attachTrackId: String? = null) {
        findSourceTrackId = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        directUrlAttachTrackId = attachTrackId
        directUrlOpen = true
        addMusicOpen = false
    }

    /** Opens the licensed-source finder exclusively, closing any conflicting sheet state. */
    fun openFindSource(trackId: String) {
        trackMenu = null
        playlistMenu = null
        addToPlaylistTrackId = null
        editPlaylistId = null
        createPlaylistOpen = false
        createPlaylistSeedTrackId = null
        profileOpen = false
        addMusicOpen = false
        directUrlOpen = false
        directUrlAttachTrackId = null
        confirmDialog = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        findSourceTrackId = trackId
    }

    /** Opens the torrent search/download sheet, optionally pre-filling a query. */
    fun openFolderSync() {
        trackMenu = null
        playlistMenu = null
        addToPlaylistTrackId = null
        editPlaylistId = null
        createPlaylistOpen = false
        createPlaylistSeedTrackId = null
        profileOpen = false
        addMusicOpen = false
        directUrlOpen = false
        directUrlAttachTrackId = null
        findSourceTrackId = null
        confirmDialog = null
        torrentsOpen = false
        torrentsPrefillQuery = null
        folderSyncOpen = true
    }

    fun openTorrents(prefillQuery: String? = null) {
        folderSyncOpen = false
        trackMenu = null
        playlistMenu = null
        addToPlaylistTrackId = null
        editPlaylistId = null
        createPlaylistOpen = false
        createPlaylistSeedTrackId = null
        profileOpen = false
        addMusicOpen = false
        directUrlOpen = false
        directUrlAttachTrackId = null
        findSourceTrackId = null
        confirmDialog = null
        torrentsPrefillQuery = prefillQuery?.trim()?.takeIf { it.isNotBlank() }
        torrentsOpen = true
    }

    fun confirm(state: ConfirmDialogState) {
        confirmDialog = state
    }

    fun closeAll() {
        trackMenu = null
        playlistMenu = null
        addToPlaylistTrackId = null
        editPlaylistId = null
        createPlaylistOpen = false
        createPlaylistSeedTrackId = null
        profileOpen = false
        addMusicOpen = false
        directUrlOpen = false
        directUrlAttachTrackId = null
        findSourceTrackId = null
        torrentsOpen = false
        folderSyncOpen = false
        torrentsPrefillQuery = null
        confirmDialog = null
    }
}

val LocalOverlays = staticCompositionLocalOf<OverlayController> {
    error("OverlayController not provided")
}
