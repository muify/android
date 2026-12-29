package com.muify.app.ui.screens.home

import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.Album
import com.muify.app.model.AppData
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.Track

/** Content filter chips pinned under the greeting. Values are stable ids; labels are localized. */
internal const val CHIP_ALL = "all"
internal const val CHIP_MUSIC = "music"
internal const val CHIP_PLAYLISTS = "playlists"
internal val HOME_CONTENT_CHIPS = listOf(CHIP_ALL, CHIP_MUSIC, CHIP_PLAYLISTS)

/** Localized display label for a content filter chip id. */
internal fun contentChipLabel(
    chip: String,
    strings: AppStrings = stringsFor(AppLanguage.DEFAULT),
): String = when (chip) {
    CHIP_MUSIC -> strings["home.chip.music"]
    CHIP_PLAYLISTS -> strings["home.chip.playlists"]
    else -> strings["home.chip.all"]
}

/** Genre shortcuts on the Internet Archive discover card; each opens Search prefilled. */
internal val ARCHIVE_GENRES = listOf(
    "Jazz",
    "Ambient",
    "Electronic",
    "Classical",
    "Piano",
    "Lo-fi",
    "Folk",
    "Rock",
)

/**
 * Localized display label for an [ARCHIVE_GENRES] entry. The genre value itself stays the
 * English search query so Internet Archive lookups keep matching.
 */
internal fun archiveGenreLabel(
    genre: String,
    strings: AppStrings = stringsFor(AppLanguage.DEFAULT),
): String = when (genre) {
    "Jazz" -> strings["home.genre.jazz"]
    "Ambient" -> strings["home.genre.ambient"]
    "Electronic" -> strings["home.genre.electronic"]
    "Classical" -> strings["home.genre.classical"]
    "Piano" -> strings["home.genre.piano"]
    "Lo-fi" -> strings["home.genre.lofi"]
    "Folk" -> strings["home.genre.folk"]
    "Rock" -> strings["home.genre.rock"]
    else -> genre
}

internal const val QUICK_ACCESS_SLOTS = 6
internal const val DOWNLOADED_ALBUMS_LIMIT = 10
internal const val RECENT_ALBUMS_LIMIT = 10

/** At or above this window width the "Jump back in" shelf shows two cards side by side. */
internal const val TWO_COLUMN_FEED_MIN_WIDTH_DP = 600

/** One tile in the 2x3 quick-access grid. */
internal sealed interface QuickAccessItem {
    val key: String

    data class PlaylistItem(val playlist: Playlist) : QuickAccessItem {
        override val key: String get() = "playlist:${playlist.id}"
    }

    data class AlbumItem(val album: Album) : QuickAccessItem {
        override val key: String get() = "album:${album.id}"
    }
}

/** One "Jump back in" card: latest played song, its album, or a playlist fallback. */
internal sealed interface JumpBackInItem {
    val key: String

    data class PlaylistItem(val playlist: Playlist) : JumpBackInItem {
        override val key: String get() = "playlist:${playlist.id}"
    }

    data class AlbumItem(val album: Album) : JumpBackInItem {
        override val key: String get() = "album:${album.id}"
    }

    data class TrackItem(val track: Track) : JumpBackInItem {
        override val key: String get() = "track:${track.id}"
    }
}

/** Everything the home feed renders, derived once from the library and the active chip. */
internal data class HomeContent(
    val quickAccess: List<QuickAccessItem> = emptyList(),
    val jumpBackIn: List<JumpBackInItem> = emptyList(),
    val yourPlaylists: List<Playlist> = emptyList(),
    val downloadedAlbums: List<Album> = emptyList(),
    val recentAlbums: List<Album> = emptyList(),
    val showArchive: Boolean = true,
    val filteredEmpty: Boolean = false,
)

internal fun isLikedPlaylist(playlist: Playlist): Boolean =
    playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST

internal fun normalizeContentChip(chip: String?): String =
    if (chip != null && chip in HOME_CONTENT_CHIPS) chip else CHIP_ALL

internal fun playlistHasPlayable(playlist: Playlist, playableTrackIds: Set<String>): Boolean =
    playlist.trackIds.any { it in playableTrackIds }

/** Albums (from [albums], already newest-first) with at least one playable track. */
internal fun playableAlbums(albums: List<Album>, playableTrackIds: Set<String>): List<Album> =
    albums.filter { album -> album.trackIds.any { it in playableTrackIds } }

/** Non-liked playlists ordered pinned first, then most recently updated. */
internal fun homePlaylists(playlists: List<Playlist>): List<Playlist> =
    playlists
        .filterNot(::isLikedPlaylist)
        .sortedWith(
            compareByDescending<Playlist> { it.pinned }
                .thenByDescending { it.updatedAt },
        )

/** Resolves a playlist's tracks using a prebuilt id map (avoids rebuilding the map per card). */
internal fun tracksFor(playlist: Playlist, tracksById: Map<String, Track>): List<Track> =
    playlist.trackIds.mapNotNull(tracksById::get)

/**
 * Unique albums from the recent-play history, in most-recent order. Only albums that still
 * have playable audio are returned so every card opens something that can actually play.
 */
internal fun recentlyPlayedAlbums(
    library: AppData,
    playableAlbumList: List<Album>,
    limit: Int = RECENT_ALBUMS_LIMIT,
): List<Album> {
    if (library.recentTrackIds.isEmpty() || playableAlbumList.isEmpty() || limit <= 0) return emptyList()
    val albumByTrack = HashMap<String, Album>()
    for (album in playableAlbumList) {
        for (trackId in album.trackIds) albumByTrack[trackId] = album
    }
    val seen = LinkedHashMap<String, Album>()
    for (trackId in library.recentTrackIds) {
        val album = albumByTrack[trackId] ?: continue
        if (album.id !in seen) {
            seen[album.id] = album
            if (seen.size >= limit) break
        }
    }
    return seen.values.toList()
}

/**
 * Builds the home feed for [chip] ([CHIP_ALL], [CHIP_MUSIC] or [CHIP_PLAYLISTS]):
 *  - [CHIP_ALL]: full feed.
 *  - [CHIP_MUSIC]: only playlists/albums that contain playable audio (metadata-only shelves
 *    hidden, except the quick-access grid falls back to playlists when nothing is downloaded
 *    yet so it never renders empty).
 *  - [CHIP_PLAYLISTS]: playlists only; album shelves and the Archive card are hidden.
 *
 * The quick-access grid always leads with Liked Songs, then pinned/recent playlists and
 * playable albums fill the remaining slots.
 *
 * [albums] is the library's album list (newest first), passed in so callers can cache it across
 * library updates that only touch playlists or recents. [feedCardSlots] caps how many
 * "Jump back in" cards are returned (1 on phones, 2 on wide screens).
 */
internal fun buildHomeContent(
    library: AppData,
    albums: List<Album>,
    playableTrackIds: Set<String>,
    chip: String,
    feedCardSlots: Int,
): HomeContent {
    val mode = normalizeContentChip(chip)
    val musicOnly = mode == CHIP_MUSIC
    val playlistsOnly = mode == CHIP_PLAYLISTS

    val liked = library.likedPlaylist
    val userPlaylists = homePlaylists(library.playlists)
    val albumsWithAudio = playableAlbums(albums, playableTrackIds)

    val quickAccess = buildList {
        val usedKeys = HashSet<String>()
        fun addItem(item: QuickAccessItem) {
            if (size >= QUICK_ACCESS_SLOTS) return
            if (usedKeys.add(item.key)) add(item)
        }

        // 1. Liked Songs.
        if (liked != null && (!musicOnly || playlistHasPlayable(liked, playableTrackIds))) {
            addItem(QuickAccessItem.PlaylistItem(liked))
        }

        // Remaining slots: pinned/recent non-liked playlists, then playable albums, falling
        // back to the remaining playlists under Music when nothing playable exists yet.
        if (size < QUICK_ACCESS_SLOTS) {
            val remainingPlaylists = userPlaylists
            val playlistPool: List<Playlist> = if (musicOnly) {
                val playable = remainingPlaylists.filter { playlistHasPlayable(it, playableTrackIds) }
                when {
                    playable.isNotEmpty() -> playable
                    // Nothing playable at all: still show the user's playlists so the grid
                    // is not empty under the Music chip.
                    isEmpty() -> remainingPlaylists
                    else -> emptyList()
                }
            } else {
                remainingPlaylists
            }
            playlistPool.forEach { playlist ->
                addItem(QuickAccessItem.PlaylistItem(playlist))
            }
            if (!playlistsOnly && size < QUICK_ACCESS_SLOTS) {
                albumsWithAudio.forEach { album ->
                    addItem(QuickAccessItem.AlbumItem(album))
                }
            }
        }
    }

    val jumpPool = if (musicOnly) {
        userPlaylists.filter { playlistHasPlayable(it, playableTrackIds) }
    } else {
        userPlaylists
    }
    // "Jump back in" leads with the latest played song and its album (newest first), then fills
    // remaining slots with playlists. The Playlists chip stays playlists-only.
    val jumpBackIn: List<JumpBackInItem> = run {
        val slots = feedCardSlots.coerceAtLeast(0)
        if (slots == 0) return@run emptyList()
        if (playlistsOnly) return@run jumpPool.take(slots).map { JumpBackInItem.PlaylistItem(it) }
        val albumByTrack = HashMap<String, Album>()
        for (album in albumsWithAudio) {
            for (trackId in album.trackIds) albumByTrack.putIfAbsent(trackId, album)
        }
        val combined = ArrayList<JumpBackInItem>(slots)
        val seenKeys = HashSet<String>()
        fun offer(item: JumpBackInItem) {
            if (combined.size < slots && seenKeys.add(item.key)) combined += item
        }
        for (trackId in library.recentTrackIds) {
            if (combined.size >= slots) break
            if (trackId !in playableTrackIds) continue
            val track = library.track(trackId) ?: continue
            offer(JumpBackInItem.TrackItem(track))
            albumByTrack[trackId]?.let { offer(JumpBackInItem.AlbumItem(it)) }
        }
        for (playlist in jumpPool) {
            if (combined.size >= slots) break
            offer(JumpBackInItem.PlaylistItem(playlist))
        }
        combined.take(slots)
    }

    val yourPlaylists = if (musicOnly) {
        userPlaylists.filter { playlistHasPlayable(it, playableTrackIds) }
    } else {
        userPlaylists
    }

    val downloadedAlbums = if (playlistsOnly) emptyList() else albumsWithAudio.take(DOWNLOADED_ALBUMS_LIMIT)
    val recentAlbums = if (playlistsOnly) {
        emptyList()
    } else {
        val downloadedIds = downloadedAlbums.mapTo(HashSet()) { it.id }
        recentlyPlayedAlbums(
            library = library,
            playableAlbumList = albumsWithAudio,
            limit = RECENT_ALBUMS_LIMIT + downloadedIds.size,
        ).filterNot { it.id in downloadedIds }.take(RECENT_ALBUMS_LIMIT)
    }

    val showArchive = !playlistsOnly

    val filteredEmpty = mode != CHIP_ALL &&
        quickAccess.isEmpty() &&
        jumpBackIn.isEmpty() &&
        yourPlaylists.isEmpty() &&
        downloadedAlbums.isEmpty() &&
        recentAlbums.isEmpty()

    return HomeContent(
        quickAccess = quickAccess,
        jumpBackIn = jumpBackIn,
        yourPlaylists = yourPlaylists,
        downloadedAlbums = downloadedAlbums,
        recentAlbums = recentAlbums,
        showArchive = showArchive,
        filteredEmpty = filteredEmpty,
    )
}
