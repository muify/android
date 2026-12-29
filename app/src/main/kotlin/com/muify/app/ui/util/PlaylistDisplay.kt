package com.muify.app.ui.util

import com.muify.app.i18n.AppStrings
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist

/**
 * Localized display name for a playlist. App-generated system playlists keep stable English
 * names in persisted data for identity/matching, while the UI shows localized copy.
 */
fun playlistDisplayName(playlist: Playlist, strings: AppStrings): String = when {
    playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST -> strings["playlist.name.liked"]
    playlist.id == MuifyIds.LOCAL_FILES_PLAYLIST -> strings["playlist.name.local_files"]
    playlist.id == MuifyIds.RECENT_PLAYS_PLAYLIST -> strings["playlist.name.recent_plays"]
    playlist.id == MuifyIds.TELEGRAM_PLAYLIST -> strings["playlist.name.telegram"]
    playlist.id == MuifyIds.DOWNLOADS_PLAYLIST -> strings["playlist.name.downloads"]
    playlist.id == MuifyIds.CLOUD_PLAYLIST -> strings["playlist.name.cloud"]
    else -> playlist.name
}

/** Localized description for app-generated system playlists; user descriptions pass through. */
fun playlistDisplayDescription(playlist: Playlist, strings: AppStrings): String = when {
    playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST -> playlist.description
    playlist.id == MuifyIds.RECENT_PLAYS_PLAYLIST -> strings["playlist.desc.recent_plays"]
    playlist.id == MuifyIds.LOCAL_FILES_PLAYLIST -> strings["playlist.desc.local_files"]
    playlist.id == MuifyIds.TELEGRAM_PLAYLIST -> strings["playlist.desc.telegram"]
    playlist.id == MuifyIds.DOWNLOADS_PLAYLIST -> strings["playlist.desc.downloads"]
    playlist.id == MuifyIds.CLOUD_PLAYLIST -> playlist.description
    playlist.name.isBlank() -> strings["common.playlist"]
    else -> playlist.description
}
