package com.muify.app.ui.screens.detail

import com.muify.app.model.ArtistRef
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistCollectionBarsTest {
    private fun track(id: String, audioPath: String? = null) = Track(
        id = id,
        title = "Song $id",
        artists = listOf(ArtistRef("ar-1", "Northwind")),
        albumTitle = "Night Tides",
        audioPath = audioPath,
    )

    @Test
    fun `downloaded bar only counts tracks with audio on the device`() {
        val tracks = listOf(
            track("a", audioPath = "audio/a.mp3"),
            track("b", audioPath = null),
            track("c", audioPath = "audio/c.flac"),
            track("d", audioPath = ""),
        )
        val downloaded = artistDownloadedTracks(tracks)
        assertEquals(listOf("a", "c"), downloaded.map { it.id })
    }

    @Test
    fun `liked bar filters by liked playlist ids and handles an empty set`() {
        val tracks = listOf(track("a"), track("b"), track("c"))
        assertEquals(listOf("b"), artistLikedTracks(tracks, setOf("b")).map { it.id })
        assertTrue(artistLikedTracks(tracks, emptySet()).isEmpty())
        assertTrue(artistLikedTracks(emptyList(), setOf("a")).isEmpty())
    }
}
