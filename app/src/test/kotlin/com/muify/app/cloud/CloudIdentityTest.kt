package com.muify.app.cloud

import com.muify.app.model.AppData
import com.muify.app.model.ArtistRef
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudIdentityTest {
    private fun localTrack(
        id: String = "loc-1",
        title: String = "Big Thing",
        artist: String = "No Clear Mind",
        album: String = "Makena",
        durationMs: Long = 330_000L,
        isrc: String? = null,
        audioPath: String? = "audio/loc-1.mp3",
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef("ar-local-ncm", artist)),
        albumId = "album-local",
        albumTitle = album,
        durationMs = durationMs,
        audioPath = audioPath,
        source = SourceKind.IMPORT,
        isrc = isrc,
    )

    private fun cloudTrack(
        id: String = "tr-cloud-1",
        title: String = "Big Thing (2024 Remaster)",
        artist: String = "No Clear Mind",
        albumTitle: String? = "Makena (Deluxe Edition)",
        durationMs: Long = 331_000L,
        isrc: String? = null,
        audioAvailable: Boolean = true,
        audioStatus: String = if (audioAvailable) "available" else "none",
    ) = CloudTrackDto(
        id = id,
        artistId = "ar-cloud-ncm",
        albumId = null,
        albumTitle = albumTitle,
        title = title,
        artists = listOf(artist),
        durationMs = durationMs,
        isrc = isrc,
        audio = CloudTrackAudioDto(
            status = audioStatus,
            streamUrl = if (audioAvailable) "/v1/tracks/$id/audio" else null,
        ),
        updatedAt = 100L,
    )

    @Test
    fun `parses neutral decorations and distinct version tags`() {
        val plain = CloudText.parseTitleVersions("Big Thing (2024 Remaster)")
        assertEquals(TitleVersions("big thing", emptyList()), plain)
        assertEquals(plain, CloudText.parseTitleVersions("Big Thing - 2011 Remaster"))
        assertEquals(plain, CloudText.parseTitleVersions("Big Thing (feat. Guest)"))
        assertEquals(listOf("live"), CloudText.parseTitleVersions("Big Thing (Live)").tags)
        assertEquals(listOf("acoustic"), CloudText.parseTitleVersions("Big Thing (Acoustic)").tags)
        assertEquals(
            listOf("live"),
            CloudText.parseTitleVersions("Song - Remastered 2011 (Live)").tags,
        )
    }

    @Test
    fun `folds artist name variants and unicode lookalikes`() {
        assertEquals(
            CloudText.artistIdentityKeys("No Clear Mind"),
            CloudText.artistIdentityKeys("No Clear Mind (band)"),
        )
        assertEquals(
            CloudText.artistIdentityKeys("The Beatles"),
            CloudText.artistIdentityKeys("Beatles"),
        )
        assertEquals(
            CloudText.artistIdentityKeys("Mötley Crüe"),
            CloudText.artistIdentityKeys("Motley Crue"),
        )
        assertEquals(
            CloudText.artistIdentityKeys("Nо Clear Mind"),
            CloudText.artistIdentityKeys("No Clear Mind"),
        )
        assertTrue(
            CloudText.recordingKeys(listOf("No Clear Mind feat. Guest"), "Big Thing")
                .contains("noclearmind|big thing")
        )
    }

    @Test
    fun `identity score rejects versions, ISRC conflicts and duration mismatches`() {
        assertEquals(
            0,
            CloudText.identityMatchScore(
                localTitle = "Big Thing",
                localArtists = listOf("No Clear Mind"),
                localAlbumTitle = "Makena",
                localDurationMs = 330_000L,
                localIsrc = null,
                cloudTitle = "Big Thing (Live)",
                cloudArtists = listOf("No Clear Mind"),
                cloudAlbumTitle = "Makena",
                cloudDurationMs = 330_000L,
                cloudIsrc = null,
            ),
        )
        assertEquals(
            0,
            CloudText.identityMatchScore(
                localTitle = "Big Thing",
                localArtists = listOf("No Clear Mind"),
                localAlbumTitle = "Makena",
                localDurationMs = 330_000L,
                localIsrc = "QZ4JJ1653119",
                cloudTitle = "Big Thing",
                cloudArtists = listOf("No Clear Mind"),
                cloudAlbumTitle = "Makena",
                cloudDurationMs = 330_000L,
                cloudIsrc = "QZ4JJ1653120",
            ),
        )
        assertEquals(
            0,
            CloudText.identityMatchScore(
                localTitle = "Big Thing",
                localArtists = listOf("No Clear Mind"),
                localAlbumTitle = "Makena",
                localDurationMs = 330_000L,
                localIsrc = null,
                cloudTitle = "Big Thing",
                cloudArtists = listOf("No Clear Mind"),
                cloudAlbumTitle = "Makena",
                cloudDurationMs = 200_000L,
                cloudIsrc = null,
            ),
        )
        assertTrue(
            CloudText.identityMatchScore(
                localTitle = "Big Thing",
                localArtists = listOf("No Clear Mind"),
                localAlbumTitle = "Makena",
                localDurationMs = 330_000L,
                localIsrc = null,
                cloudTitle = "Big Thing (2024 Remaster)",
                cloudArtists = listOf("No Clear Mind"),
                cloudAlbumTitle = "Makena (Deluxe Edition)",
                cloudDurationMs = 331_000L,
                cloudIsrc = null,
            ) > 0,
        )
    }

    @Test
    fun `merge links a remastered deluxe cloud track to the local recording`() {
        val local = localTrack()
        val result = CloudMerge.merge(
            AppData(tracks = listOf(local)),
            CloudCatalog(tracks = listOf(cloudTrack())),
            now = 1_000L,
        )
        val merged = result.appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("audio/loc-1.mp3", merged.audioPath)
        assertEquals("tr-cloud-1", merged.cloudTrackId)
        assertTrue(merged.cloudAudioAvailable)
        assertEquals(0, result.report.tracksAdded)
        assertEquals(1, result.report.tracksUpdated)
    }

    @Test
    fun `merge does not link live versions or mismatched ISRCs`() {
        val live = CloudMerge.merge(
            AppData(tracks = listOf(localTrack())),
            CloudCatalog(tracks = listOf(cloudTrack(id = "tr-live", title = "Big Thing (Live)", albumTitle = "Makena"))),
            now = 1_000L,
        )
        assertEquals(2, live.appData.tracks.size)
        assertEquals(1, live.report.tracksAdded)

        val mismatch = CloudMerge.merge(
            AppData(tracks = listOf(localTrack(isrc = "QZ4JJ1653119"))),
            CloudCatalog(tracks = listOf(cloudTrack(id = "tr-other", isrc = "QZ4JJ1653120", title = "Big Thing", albumTitle = "Makena"))),
            now = 1_000L,
        )
        assertEquals(2, mismatch.appData.tracks.size)
        assertEquals(1, mismatch.report.tracksAdded)
    }

    @Test
    fun `merge collapses duplicate cloud records for one recording and prefers audio`() {
        val local = localTrack()
        val result = CloudMerge.merge(
            AppData(tracks = listOf(local)),
            CloudCatalog(
                tracks = listOf(
                    cloudTrack(
                        id = "tr-noaudio",
                        title = "Big Thing (2017 Remaster)",
                        albumTitle = "Makena",
                        audioAvailable = false,
                    ),
                    cloudTrack(
                        id = "tr-hasaudio",
                        title = "Big Thing - 2024 Remaster",
                        albumTitle = "Makena (Deluxe Edition)",
                        audioAvailable = true,
                    ),
                )
            ),
            now = 1_000L,
        )
        assertEquals(1, result.appData.tracks.size)
        assertEquals(0, result.report.tracksAdded)
        assertEquals("tr-hasaudio", result.appData.tracks.single().cloudTrackId)
        assertTrue(result.appData.tracks.single().cloudAudioAvailable)
    }

    @Test
    fun `merge uses DTO albumTitle fallback when album docs are missing`() {
        val local = localTrack(
            title = "Deep",
            artist = "Anathema",
            album = UNKNOWN_ALBUM,
            durationMs = 200_000L,
        )
        val cloud = CloudTrackDto(
            id = "tr-deep",
            artistId = "ar-anathema",
            albumId = "al-judgement",
            albumTitle = "Judgement",
            title = "Deep",
            artists = listOf("Anathema"),
            durationMs = 201_000L,
            audio = CloudTrackAudioDto(status = "available", streamUrl = "/v1/tracks/tr-deep/audio"),
            updatedAt = 100L,
        )
        val result = CloudMerge.merge(
            AppData(tracks = listOf(local)),
            CloudCatalog(tracks = listOf(cloud)),
            now = 1_000L,
        )
        val merged = result.appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("Judgement", merged.albumTitle)
        assertEquals("tr-deep", merged.cloudTrackId)
        assertFalse(result.report.tracksAdded > 0)
    }
}
