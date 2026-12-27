package com.muify.app.data

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AlbumTrackEntry
import com.muify.app.model.ArtistRef
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.stableId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTracklistMaterializerTest {
    private val artist = "Juniper Vale"
    private val albumTitle = "Glass Harbor"
    private val albumId = AlbumIdentity.canonicalId(albumTitle, artist)

    private fun artistRef(name: String = artist) = ArtistRef(stableId("ar", name.lowercase()), name)

    private fun existingTrack(
        id: String,
        title: String,
        trackNumber: Int,
        audioPath: String? = "audio/$id.mp3",
        durationMs: Long = 0L,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(artistRef()),
        albumId = albumId,
        albumTitle = albumTitle,
        durationMs = durationMs,
        trackNumber = trackNumber,
        audioPath = audioPath,
        source = SourceKind.FOLDER,
    )

    private fun entry(
        title: String,
        trackNumber: Int,
        durationMs: Long = 200_000L,
        isrc: String? = null,
        mbid: String? = null,
        discNumber: Int = 1,
    ) = AlbumTrackEntry(
        title = title,
        artists = listOf(artist),
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        isrc = isrc,
        mbid = mbid,
    )

    private fun profile(entries: List<AlbumTrackEntry>) = AlbumProfile(
        albumId = albumId,
        title = albumTitle,
        artistName = artist,
        year = 2016,
        albumType = "Album",
        coverUrl = "https://img.example/glass harbor.jpg",
        genres = listOf("post-rock"),
        sources = listOf("deezer"),
        confidence = 0.85f,
        enrichedAt = 500L,
        tracklist = entries,
        tracklistUpdatedAt = 500L,
    )

    @Test
    fun `missing album songs become metadata-only catalog tracks while owned audio is preserved`() {
        val base = listOf(
            existingTrack("t1", "First Light", 1, durationMs = 210_000L),
            existingTrack("t2", "Lamplight", 2),
            existingTrack("t3", "Long Way", 3),
            existingTrack("t4", "Salt Road", 4),
        )
        val entries = listOf(
            entry("First Light", 1, durationMs = 999_000L, isrc = "ISRC1"),
            entry("Lamplight", 2, mbid = "mb-2"),
            entry("Long Way", 3),
            entry("Salt Road", 4),
            entry("Cobalt", 5, durationMs = 240_000L, isrc = "ISRC5"),
            entry("Glass Harbor", 6, durationMs = 180_000L, mbid = "mb-6"),
        )
        val profiles = mutableMapOf(albumId to profile(entries))

        val result = AlbumTracklistMaterializer.materialize(base, profiles, now = 1_000L)

        assertEquals(6, result.size)
        // Owned tracks keep their ids and audio; missing metadata is filled without overwriting.
        val inJune = result.first { it.id == "t1" }
        assertEquals("audio/t1.mp3", inJune.audioPath)
        assertEquals(210_000L, inJune.durationMs)
        assertEquals("ISRC1", inJune.isrc)
        assertEquals("https://img.example/glass harbor.jpg", inJune.coverUrl)
        assertEquals("t2", result.first { it.title == "Lamplight" }.id)
        assertEquals("mb-2", result.first { it.title == "Lamplight" }.mbid)

        // Missing songs are materialized as metadata-only catalog tracks in the same album.
        val starless = result.first { it.title == "Cobalt" }
        assertNull(starless.audioPath)
        assertEquals(SourceKind.CATALOG, starless.source)
        assertEquals(albumId, starless.albumId)
        assertEquals(5, starless.trackNumber)
        assertEquals(240_000L, starless.durationMs)
        assertEquals("ISRC5", starless.isrc)
        assertEquals(artist, starless.artists.single().name)
        assertEquals("https://img.example/glass harbor.jpg", starless.coverUrl)
        assertEquals(listOf("deezer"), starless.enrichmentSources)
        assertEquals("mb-6", result.first { it.title == "Glass Harbor" }.mbid)
        assertEquals(6, profiles[albumId]?.trackCount)
    }

    @Test
    fun `materialization is idempotent and does not duplicate tracks`() {
        val base = listOf(existingTrack("t1", "First Light", 1))
        val entries = listOf(entry("First Light", 1), entry("Lamplight", 2), entry("Long Way", 3))
        val profiles = mutableMapOf(albumId to profile(entries))
        val first = AlbumTracklistMaterializer.materialize(base, profiles, now = 1_000L)
        assertEquals(3, first.size)

        val second = AlbumTracklistMaterializer.materialize(first, profiles, now = 2_000L)
        assertEquals(3, second.size)
        assertEquals(first.map { it.id }.toSet(), second.map { it.id }.toSet())
        assertEquals("audio/t1.mp3", second.first { it.id == "t1" }.audioPath)
        assertTrue(second.filter { it.id != "t1" }.all { it.audioPath == null && it.source == SourceKind.CATALOG })
    }

    @Test
    fun `existing track without a number is matched by title and receives catalog metadata`() {
        val base = listOf(
            existingTrack("unnumbered", "  cobalt ", trackNumber = 0, durationMs = 0L),
        )
        val entries = listOf(entry("Cobalt", 5, durationMs = 240_000L, isrc = "ISRC5"))
        val profiles = mutableMapOf(albumId to profile(entries))

        val result = AlbumTracklistMaterializer.materialize(base, profiles, now = 1_000L)

        assertEquals(1, result.size)
        val track = result.single()
        assertEquals("unnumbered", track.id)
        assertEquals(5, track.trackNumber)
        assertEquals(240_000L, track.durationMs)
        assertEquals("ISRC5", track.isrc)
        assertEquals("audio/unnumbered.mp3", track.audioPath)
    }

    @Test
    fun `multi-disc entries keep their disc and track positions`() {
        val entries = listOf(
            entry("Disc One Opener", 1, discNumber = 1),
            entry("Disc Two Opener", 1, discNumber = 2),
        )
        val profiles = mutableMapOf(albumId to profile(entries))
        val result = AlbumTracklistMaterializer.materialize(emptyList(), profiles, now = 1_000L)
        assertEquals(2, result.size)
        assertEquals(setOf(1, 2), result.map { it.discNumber }.toSet())
        assertTrue(result.all { it.trackNumber == 1 })
        assertEquals(2, result.map { it.id }.distinct().size)
    }

    @Test
    fun `mergeTracklists prefers the fresh list and fills missing fields from the old one`() {
        val old = listOf(
            AlbumTrackEntry(title = "Song", trackNumber = 1, durationMs = 123_000L, isrc = "OLD-ISRC", artists = listOf("A")),
            AlbumTrackEntry(title = "Removed Bonus", trackNumber = 2),
        )
        val fresh = listOf(
            AlbumTrackEntry(title = "Song", trackNumber = 1, durationMs = 0L, artists = emptyList()),
            AlbumTrackEntry(title = "New Song", trackNumber = 2),
        )
        val merged = AlbumTracklistMaterializer.mergeTracklists(old, fresh)
        assertEquals(2, merged.size)
        assertEquals(listOf("Song", "New Song"), merged.map { it.title })
        assertEquals(123_000L, merged.first().durationMs)
        assertEquals("OLD-ISRC", merged.first().isrc)
        assertEquals(listOf("A"), merged.first().artists)
        assertEquals(old, AlbumTracklistMaterializer.mergeTracklists(old, emptyList()))
    }
}
