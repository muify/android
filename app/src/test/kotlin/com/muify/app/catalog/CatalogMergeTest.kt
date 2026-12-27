package com.muify.app.catalog

import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrack
import com.muify.app.provider.CatalogTrackHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogMergeTest {
    private fun track(
        title: String,
        number: Int,
        durationMs: Long = 0L,
        isrc: String? = null,
        mbid: String? = null,
        disc: Int = 1,
    ) = CatalogTrack(
        title = title,
        artists = listOf("Juniper Vale"),
        durationMs = durationMs,
        trackNumber = number,
        discNumber = disc,
        isrc = isrc,
        mbid = mbid,
    )

    @Test
    fun `mergeAlbums picks the longest tracklist and fills missing fields from other providers`() {
        val deezer = CatalogAlbum(
            providerId = "deezer_metadata",
            providerItemId = "42",
            title = "Glass Harbor",
            artistName = "Juniper Vale",
            year = 2016,
            coverUrl = "https://img.example/deezer.jpg",
            genres = listOf("post-rock"),
            externalIds = mapOf("deezer" to "42"),
            tracks = listOf(
                track("First Light", 1, durationMs = 210_000L),
                track("Lamplight", 2),
                track("Long Way", 3),
            ),
            sources = listOf("deezer"),
        )
        val musicBrainz = CatalogAlbum(
            providerId = "musicbrainz",
            providerItemId = "mb-rg",
            title = "Glass Harbor",
            artistName = "Juniper Vale",
            year = 2015,
            label = "Label X",
            mbid = "mb-rg",
            externalIds = mapOf("musicbrainz" to "mb-rg"),
            tracks = listOf(
                track("First Light", 1, isrc = "ISRC1"),
                track("Lamplight", 2, mbid = "mb-2"),
                track("Long Way", 3),
                track("Cobalt", 4, durationMs = 240_000L),
                track("Glass Harbor", 5),
            ),
            sources = listOf("musicbrainz", "cover_art_archive"),
        )

        val merged = CatalogMerge.mergeAlbums(listOf(deezer, musicBrainz))

        assertEquals(5, merged.tracks.size)
        assertEquals("Glass Harbor", merged.title)
        assertEquals(2015, merged.year)
        assertEquals("Label X", merged.label)
        assertEquals("https://img.example/deezer.jpg", merged.coverUrl)
        assertEquals("mb-rg", merged.mbid)
        assertEquals("42", merged.externalIds["deezer"])
        assertEquals("mb-rg", merged.externalIds["musicbrainz"])
        assertTrue(merged.genres.contains("post-rock"))
        assertTrue(merged.sources.containsAll(listOf("deezer", "musicbrainz")))
        assertEquals(5, merged.trackCount)
        assertEquals(listOf("First Light", "Lamplight", "Long Way", "Cobalt", "Glass Harbor"), merged.tracks.map { it.title })
        assertEquals("ISRC1", merged.tracks[0].isrc)
        assertEquals(210_000L, merged.tracks[0].durationMs)
        assertEquals("mb-2", merged.tracks[1].mbid)
        assertEquals(240_000L, merged.tracks[3].durationMs)
    }

    @Test
    fun `mergeAlbums does not add unmatched bonus tracks from a shorter edition`() {
        val base = CatalogAlbum(
            providerId = "deezer_metadata",
            providerItemId = "1",
            title = "Album",
            artistName = "Artist",
            tracks = listOf(track("One", 1), track("Two", 2), track("Three", 3)),
        )
        val other = CatalogAlbum(
            providerId = "itunes_metadata",
            providerItemId = "2",
            title = "Album",
            artistName = "Artist",
            tracks = listOf(track("One", 1), track("Two", 2), track("Bonus", 4)),
        )
        val merged = CatalogMerge.mergeAlbums(listOf(base, other))
        assertEquals(listOf("One", "Two", "Three"), merged.tracks.map { it.title })
    }

    @Test
    fun `mergeSearchResults dedupes normalized albums artists and tracks`() {
        val deezer = CatalogSearchResult(
            albums = listOf(
                CatalogAlbum(
                    providerId = "deezer_metadata",
                    providerItemId = "1",
                    title = "Glass Harbor",
                    artistName = "Juniper Vale",
                    coverUrl = "https://img.example/1.jpg",
                    externalIds = mapOf("deezer" to "1"),
                ),
            ),
            artists = listOf(CatalogArtist(providerId = "deezer_metadata", providerItemId = "7", name = "Juniper Vale")),
            tracks = listOf(
                CatalogTrackHit(
                    providerId = "deezer_metadata",
                    track = CatalogTrack(title = "First Light", artists = listOf("Juniper Vale"), durationMs = 210_000L),
                    albumTitle = "Glass Harbor",
                    albumArtist = "Juniper Vale",
                ),
            ),
        )
        val musicBrainz = CatalogSearchResult(
            albums = listOf(
                CatalogAlbum(
                    providerId = "musicbrainz",
                    providerItemId = "mb",
                    title = "  GLASS HARBOR ",
                    artistName = "juniper vale",
                    year = 2016,
                    mbid = "mb",
                    externalIds = mapOf("musicbrainz" to "mb"),
                ),
            ),
            artists = listOf(
                CatalogArtist(
                    providerId = "musicbrainz",
                    providerItemId = "mb-artist",
                    name = "Juniper Vale",
                    imageUrl = "https://img.example/artist.jpg",
                ),
            ),
            tracks = listOf(
                CatalogTrackHit(
                    providerId = "musicbrainz",
                    track = CatalogTrack(title = "first light", artists = listOf("Juniper Vale"), isrc = "ISRC1", mbid = "mb-rec"),
                    albumTitle = "Glass Harbor",
                    albumArtist = "Juniper Vale",
                ),
            ),
        )

        val merged = CatalogMerge.mergeSearchResults(listOf(deezer, musicBrainz), limit = 8)

        assertEquals(1, merged.albums.size)
        val album = merged.albums.single()
        assertEquals("Glass Harbor", album.title)
        assertEquals("https://img.example/1.jpg", album.coverUrl)
        assertEquals(2016, album.year)
        assertEquals("mb", album.mbid)
        assertEquals("1", album.externalIds["deezer"])
        assertEquals("mb", album.externalIds["musicbrainz"])

        assertEquals(1, merged.artists.size)
        assertEquals("https://img.example/artist.jpg", merged.artists.single().imageUrl)

        assertEquals(1, merged.tracks.size)
        val hit = merged.tracks.single()
        assertEquals(210_000L, hit.track.durationMs)
        assertEquals("ISRC1", hit.track.isrc)
        assertEquals("mb-rec", hit.track.mbid)
    }

    @Test
    fun `matchesTrack uses isrc mbid position and normalized title with artist`() {
        assertTrue(CatalogMerge.matchesTrack(track("A", 1, isrc = "x"), track("B", 2, isrc = "X")))
        assertTrue(CatalogMerge.matchesTrack(track("A", 1, mbid = "m"), track("B", 2, mbid = "m")))
        assertTrue(CatalogMerge.matchesTrack(track("A", 3), track("B", 3)))
        assertTrue(CatalogMerge.matchesTrack(track("First  Light", 0), track("First Light", 0)))
        assertFalse(CatalogMerge.matchesTrack(track("A", 1), track("B", 2)))
        assertFalse(
            CatalogMerge.matchesTrack(
                track("A", 0).copy(artists = listOf("Artist One")),
                track("A", 0).copy(artists = listOf("Artist Two")),
            ),
        )
    }
}
