package com.muify.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class AppDataDerivedCacheTest {
    private fun track(id: String, title: String, album: String): Track = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-1", "Artist")),
        albumId = "al-$album",
        albumTitle = album,
    )

    @Test
    fun `copy that keeps tracks and profiles reuses indexes`() {
        val tracks = listOf(track("t1", "One", "First"), track("t2", "Two", "First"))
        val first = AppData(tracks = tracks)
        val firstAlbums = first.albums
        val firstArtists = first.artists

        val copied = first.copy(settings = first.settings.copy(downloadOverWifiOnly = false))

        assertSame(firstAlbums, copied.albums)
        assertSame(firstArtists, copied.artists)
        assertEquals("One", copied.track("t1")?.title)
        assertEquals("Two", copied.track("t2")?.title)
    }

    @Test
    fun `indexes are rebuilt when tracks actually change`() {
        val tracks = listOf(track("t1", "One", "First"))
        val first = AppData(tracks = tracks)
        val firstAlbums = first.albums

        val updated = first.copy(tracks = tracks + track("t2", "Two", "Second"))

        assertNotSame(firstAlbums, updated.albums)
        assertEquals(2, updated.albums.size)
        assertEquals("Two", updated.track("t2")?.title)
    }
}
