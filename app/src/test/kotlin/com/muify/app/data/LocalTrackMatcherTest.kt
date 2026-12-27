package com.muify.app.data

import com.muify.app.model.ArtistRef
import com.muify.app.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalTrackMatcherTest {
    private fun metaTrack(
        id: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long = 240_000L,
        audioPath: String? = null,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-" + artist.lowercase(), artist)),
        albumId = "al-$album",
        albumTitle = album,
        durationMs = durationMs,
        audioPath = audioPath,
    )

    private fun local(
        title: String,
        artist: String = "Northwind",
        album: String = "Quiet Pines",
        durationMs: Long = 242_000L,
        id: String = "imp-test",
    ) = LocalImport(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        audioRelativePath = "audio/$id.mp3",
    )

    @Test
    fun matchesMetadataOnlyTrackByTitleArtistDurationAlbum() {
        val metadata = metaTrack("sp-1", "Signal", "Northwind", "Quiet Pines")
        val index = LocalTrackMatcher.buildIndex(listOf(metadata))
        assertEquals(metadata.id, LocalTrackMatcher.findBest(local("Signal"), index)?.id)
    }

    @Test
    fun rejectsWrongArtistDifferentVersionAndDurationMismatch() {
        val metadata = metaTrack("sp-1", "Signal", "Northwind", "Quiet Pines")
        val index = LocalTrackMatcher.buildIndex(listOf(metadata))
        assertNull(LocalTrackMatcher.findBest(local("Signal", artist = "Other Band"), index))
        assertNull(LocalTrackMatcher.findBest(local("Signal (Live)"), index))
        assertNull(LocalTrackMatcher.findBest(local("Signal", durationMs = 320_000L), index))
    }

    @Test
    fun prefersMetadataOnlyTargetOverAlreadyPlayableDuplicate() {
        val playable = metaTrack("sample-1", "Signal", "Northwind", "Quiet Pines", audioPath = "audio/signal.mp3")
        val metadataOnly = metaTrack("sp-1", "Signal", "Northwind", "Quiet Pines")
        val index = LocalTrackMatcher.buildIndex(listOf(playable, metadataOnly))
        assertEquals("sp-1", LocalTrackMatcher.findBest(local("Signal"), index)?.id)
    }

    @Test
    fun matchesMetadataTrackWithoutDurationWhenTitleArtistAlbumAgree() {
        val metadata = metaTrack("sp-old", "Harbor", "Kai Engel", "The Run", durationMs = 0L)
        val index = LocalTrackMatcher.buildIndex(listOf(metadata))
        val match = LocalTrackMatcher.findBest(local("Harbor", artist = "Kai Engel", album = "The Run", durationMs = 200_000L), index)
        assertEquals("sp-old", match?.id)
        assertNull(LocalTrackMatcher.findBest(local("Harbor", artist = "Kai Engel", album = "Other Album", durationMs = 200_000L), index))
    }

    @Test
    fun findsDuplicatesWithinAcceptedBatch() {
        val first = metaTrack("sync-1", "Harbor", "Kai Engel", "The Run", audioPath = "pending")
        val secondCopy = local("Harbor", artist = "Kai Engel", album = "The Run", durationMs = 240_000L, id = "sync-2")
        assertEquals("sync-1", LocalTrackMatcher.findBestInList(secondCopy, listOf(first))?.id)
        assertNull(LocalTrackMatcher.findBestInList(local("Scenery", artist = "Kai Engel", album = "The Run"), listOf(first)))
    }
}
