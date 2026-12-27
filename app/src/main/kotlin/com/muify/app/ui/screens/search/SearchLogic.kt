package com.muify.app.ui.screens.search

import com.muify.app.model.Album
import com.muify.app.model.AppData
import com.muify.app.model.Artist
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.search.MuSearch
import com.muify.app.search.TopSearchResult

/** The best local match shown in the "Top result" card. */
sealed interface SearchTopResult {
    val relevance: Int

    data class TopSong(val track: Track, override val relevance: Int) : SearchTopResult
    data class TopArtist(val artist: Artist, override val relevance: Int) : SearchTopResult
    data class TopAlbum(val album: Album, override val relevance: Int) : SearchTopResult
    data class TopPlaylist(val playlist: Playlist, override val relevance: Int) : SearchTopResult
}

/** Locally matched library items, already ordered for display. */
data class SearchResults(
    val topResult: SearchTopResult? = null,
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

/** Lowercased, diacritic-free, whitespace-collapsed comparison key (MuSearch normalization). */
fun normalizeSearchText(raw: String): String = MuSearch.normalizeText(raw)

/**
 * Single-action search adapter used by SearchScreen. Exact and smart matches are produced and
 * merged by [MuSearch] in one pass; there is no separate exact/smart toggle.
 */
fun searchLibrary(
    data: AppData,
    rawQuery: String,
    isPlayable: (Track) -> Boolean = { it.hasAudio },
): SearchResults {
    val result = MuSearch.search(data, rawQuery, isPlayable)
    val top: SearchTopResult? = when (val topResult = result.topResult) {
        is TopSearchResult.TrackTop -> SearchTopResult.TopSong(topResult.track, topResult.score.toInt())
        is TopSearchResult.ArtistTop -> SearchTopResult.TopArtist(topResult.artist, topResult.score.toInt())
        is TopSearchResult.AlbumTop -> SearchTopResult.TopAlbum(topResult.album, topResult.score.toInt())
        is TopSearchResult.PlaylistTop -> SearchTopResult.TopPlaylist(topResult.playlist, topResult.score.toInt())
        null -> null
    }
    return SearchResults(
        topResult = top,
        tracks = result.tracks.map { it.value },
        artists = result.artists.map { it.value },
        albums = result.albums.map { it.value },
        playlists = result.playlists.map { it.value },
    )
}
