package com.muify.app.cloud

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.SourceKind
import com.muify.app.model.stableId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTrackMappingTest {
    private val dto = CloudTrackDto(
        id = "tr-0123456789abcdef",
        artistId = "ar-aaaaaaaaaaaaaaaa",
        albumId = null,
        albumTitle = "Makena",
        title = " In June ",
        artists = listOf("No Clear Mind"),
        durationMs = 210_000L,
        trackNumber = 3,
        discNumber = 1,
        explicit = true,
        isrc = "ABC123",
        audio = CloudTrackAudioDto(status = "available", streamUrl = "/v1/tracks/tr-0123456789abcdef/audio"),
        license = "CC BY 4.0",
        sourceUrl = "https://example.test/track",
        attribution = "Muify Cloud",
        updatedAt = 1_700_000_000_000L,
    )

    @Test
    fun `cloud detail becomes a metadata-only cloud-linked library track`() {
        val track = dto.toLibraryTrack(requestedId = "tr-0123456789abcdef", albumCoverUrl = "https://example.test/cover.jpg")
        assertEquals("tr-0123456789abcdef", track.id)
        assertEquals("In June", track.title)
        assertEquals("No Clear Mind", track.artists.single().name)
        assertEquals(stableId("ar", "no clear mind"), track.artists.single().id)
        assertEquals("Makena", track.albumTitle)
        assertEquals(AlbumIdentity.canonicalId("Makena", "No Clear Mind"), track.albumId)
        assertEquals("https://example.test/cover.jpg", track.coverUrl)
        assertEquals(210_000L, track.durationMs)
        assertEquals(3, track.trackNumber)
        assertTrue(track.explicit)
        assertEquals(SourceKind.CLOUD, track.source)
        assertEquals("tr-0123456789abcdef", track.cloudTrackId)
        assertEquals("ar-aaaaaaaaaaaaaaaa", track.cloudArtistId)
        assertTrue(track.cloudAudioAvailable)
        assertFalse(track.hasAudio)
        assertNull(track.audioPath)
        assertEquals("Muify Cloud", track.attribution)
    }

    @Test
    fun `cloud detail maps audio status and revision fields`() {
        val detailed = CloudTrackDto(
            id = "tr-0123456789abcdef",
            title = "In June",
            audio = CloudTrackAudioDto(
                status = "available",
                streamUrl = "/v1/tracks/tr-0123456789abcdef/audio",
                sha256 = "abc123",
                sizeBytes = 23_870_762L,
                downloadedAt = 1_735_299_000_000L,
                contentType = "audio/flac",
            ),
            updatedAt = 123L,
        )
        val track = detailed.toLibraryTrack()
        assertEquals("available", track.cloudAudioStatus)
        assertTrue(track.cloudAudioAvailable)
        assertEquals("abc123", track.cloudSha256)
        assertEquals(23_870_762L, track.cloudSizeBytes)
        assertEquals(1_735_299_000_000L, track.cloudDownloadedAt)
        assertEquals("audio/flac", track.cloudContentType)
        assertEquals(123L, track.cloudUpdatedAt)
    }

    @Test
    fun `queued cloud detail maps queued status as unavailable`() {
        val queued = CloudTrackDto(
            id = "tr-0123456789abcdef",
            title = "In June",
            audio = CloudTrackAudioDto(status = "queued"),
        )
        val track = queued.toLibraryTrack()
        assertEquals("queued", track.cloudAudioStatus)
        assertFalse(track.cloudAudioAvailable)
    }

    @Test
    fun `missing artists and album metadata get safe placeholders`() {
        val sparse = CloudTrackDto(
            id = "tr-ffffffffffffffff",
            title = "",
            artists = emptyList(),
            albumTitle = null,
        )
        val track = sparse.toLibraryTrack(requestedId = "tr-ffffffffffffffff")
        assertEquals("Unknown Track", track.title)
        assertEquals("Unknown Artist", track.artists.single().name)
        assertEquals("Unknown Album", track.albumTitle)
        assertFalse(track.cloudAudioAvailable)
        assertEquals("tr-ffffffffffffffff", track.cloudTrackId)
    }
}
