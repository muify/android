package com.muify.app.ui.screens.home

import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeJumpBackInTest {
    private fun track(id: String, title: String, album: String, addedAt: Long) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-1", "Kai Engel")),
        albumId = "al-${album.lowercase()}",
        albumTitle = album,
        durationMs = 180_000L,
        audioPath = "audio/$id.mp3",
        addedAt = addedAt,
    )

    private val first = track("t1", "Harbor", "The Run", 100L)
    private val second = track("t2", "Scenery", "The Run", 200L)
    private val playlist = Playlist(id = "pl-open-road", name = "Open Road", trackIds = listOf("t1"), pinned = true, owner = "You")

    @Test
    fun wideFeedLeadsWithLatestPlayedSongThenAlbum() {
        val library = AppData(tracks = listOf(first, second), playlists = listOf(playlist), recentTrackIds = listOf("t2", "t1"))
        val content = buildHomeContent(library, library.albums, setOf("t1", "t2"), CHIP_ALL, feedCardSlots = 2)
        assertEquals(2, content.jumpBackIn.size)
        assertEquals(JumpBackInItem.TrackItem(second), content.jumpBackIn[0])
        assertEquals(JumpBackInItem.AlbumItem(library.albums.first { it.id == "al-the run" }), content.jumpBackIn[1])
    }

    @Test
    fun phoneFeedShowsLatestPlayedSongAndFallsBackToPlaylistWithoutHistory() {
        val library = AppData(tracks = listOf(first, second), playlists = listOf(playlist), recentTrackIds = listOf("t1"))
        val phone = buildHomeContent(library, library.albums, setOf("t1", "t2"), CHIP_ALL, feedCardSlots = 1)
        assertEquals(listOf(JumpBackInItem.TrackItem(first)), phone.jumpBackIn)

        val fresh = buildHomeContent(library.copy(recentTrackIds = emptyList()), library.albums, setOf("t1", "t2"), CHIP_ALL, feedCardSlots = 1)
        assertEquals(JumpBackInItem.PlaylistItem(playlist), fresh.jumpBackIn.single())
    }

    @Test
    fun playlistsChipStaysPlaylistsOnly() {
        val library = AppData(tracks = listOf(first, second), playlists = listOf(playlist), recentTrackIds = listOf("t2"))
        val content = buildHomeContent(library, library.albums, setOf("t1", "t2"), CHIP_PLAYLISTS, feedCardSlots = 2)
        assertTrue(content.jumpBackIn.all { it is JumpBackInItem.PlaylistItem })
    }
}
