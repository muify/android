package com.muify.app.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object SearchRoute

@Serializable
data object LibraryRoute

@Serializable
data class PlaylistRoute(val playlistId: String)

@Serializable
data class AlbumRoute(val albumId: String)

@Serializable
data class ArtistRoute(val artistId: String)

/** Artist-scoped list view opened from the Downloaded / Liked bars ("downloaded" | "liked"). */
@Serializable
data class ArtistCollectionRoute(val artistId: String, val kind: String)

@Serializable
data class ArchiveRoute(val identifier: String)

/** Scrolls straight to the Software updates section when set on [SettingsRoute]. */
const val SETTINGS_SECTION_UPDATES = "updates"

/** Settings screen, optionally opened at a named [section] such as [SETTINGS_SECTION_UPDATES]. */
@Serializable
data class SettingsRoute(val section: String? = null)

@Serializable
data object AccountRoute

@Serializable
data object SourcesRoute

@Serializable
data object DownloadsRoute
