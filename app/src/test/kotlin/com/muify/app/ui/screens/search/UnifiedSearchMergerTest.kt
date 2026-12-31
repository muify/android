package com.muify.app.ui.screens.search

import com.muify.app.cloud.CloudSearchAlbumDto
import com.muify.app.cloud.CloudSearchArtistDto
import com.muify.app.cloud.CloudSearchResponseDto
import com.muify.app.cloud.CloudSearchTopResultDto
import com.muify.app.cloud.CloudSearchTrackDto
import com.muify.app.model.ArtistRef
import com.muify.app.model.Track
import com.muify.app.provider.CatalogAlbum
import com.muify.app.provider.CatalogArtist
import com.muify.app.provider.CatalogSearchResult
import com.muify.app.provider.CatalogTrack
import com.muify.app.provider.CatalogTrackHit
import com.muify.app.source.ArchiveSearchItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedSearchMergerTest {

    @Test
    fun `merges deduplicates backfills artwork and collects missing artists`() {
        val localTrack = Track(
            id = "t1",
            title = "Distant Satellites",
            artists = listOf(ArtistRef("ar1", "Anathema")),
            albumTitle = "Distant Satellites",
            coverUrl = null,
        )
        val merged = UnifiedSearchMerger.merge(
            query = "distant satellites",
            local = SearchResults(tracks = listOf(localTrack)),
            cloud = CloudSearchResponseDto(
                query = "distant satellites",
                artists = listOf(
                    CloudSearchArtistDto(id = "ar-a", name = "Anathema", imageUrl = null, inArchive = true),
                    CloudSearchArtistDto(id = "ar-v", name = "Valen", imageUrl = "https://cdn.example/v.jpg", inArchive = false),
                ),
                albums = listOf(
                    CloudSearchAlbumDto(
                        id = "al-ds",
                        artistId = "ar-a",
                        artistName = "Anathema",
                        title = "Distant Satellites",
                        year = 2014,
                        coverUrl = "https://cdn.example/ds.jpg",
                        inArchive = true,
                    ),
                ),
                tracks = listOf(
                    CloudSearchTrackDto(
                        id = "tr-ds",
                        artistId = "ar-a",
                        albumId = "al-ds",
                        albumTitle = "Distant Satellites",
                        title = "Distant Satellites",
                        artists = listOf("Anathema"),
                        coverUrl = "https://cdn.example/ds-track.jpg",
                        inArchive = true,
                    ),
                ),
            ),
            catalog = CatalogSearchResult(
                artists = listOf(
                    CatalogArtist(providerId = "deezer", name = "Anathema", imageUrl = "https://cdn.example/a.jpg"),
                    CatalogArtist(providerId = "itunes", name = "Elixir 9"),
                ),
                albums = listOf(
                    CatalogAlbum(providerId = "itunes", title = "Distant Satellites", artistName = "Anathema", coverUrl = "https://cdn.example/itunes.jpg"),
                ),
                tracks = listOf(
                    CatalogTrackHit(
                        providerId = "itunes",
                        track = CatalogTrack(title = "Distant Satellites", artists = listOf("Elixir 9"), durationMs = 149_000L),
                        albumTitle = "Inching At Lightspeed",
                        albumArtist = "Elixir 9",
                        albumCoverUrl = "https://cdn.example/ial.jpg",
                    ),
                ),
            ),
            archive = listOf(
                ArchiveSearchItem(
                    identifier = "distant-sat-cc",
                    title = "Distant Satellites Acoustic",
                    creator = "Indie Crew",
                    year = 2019,
                    licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
                    licenseLabel = "CC BY",
                    coverUrl = "https://archive.org/services/img/distant-sat-cc",
                    downloads = 120,
                    pageUrl = "https://archive.org/details/distant-sat-cc",
                ),
            ),
        )

        val anathemaSongs = merged.tracks.filter {
            it is UnifiedTrackItem.Local && it.track.title == "Distant Satellites"
        }
        assertEquals(1, anathemaSongs.size)
        assertEquals("https://cdn.example/ds.jpg", anathemaSongs.first().coverUrl)

        val anathemaArtists = merged.artists.filter {
            val name = when (it) {
                is UnifiedArtistItem.Local -> it.artist.name
                is UnifiedArtistItem.Cloud -> it.artist.name
                is UnifiedArtistItem.Catalog -> it.artist.name
            }
            name.equals("Anathema", ignoreCase = true)
        }
        assertEquals(1, anathemaArtists.size)
        assertEquals("https://cdn.example/a.jpg", anathemaArtists.first().imageUrl)

        assertTrue(merged.albums.any { it is UnifiedAlbumItem.Archive && it.item.identifier == "distant-sat-cc" })
        assertTrue(merged.missingArchiveArtists.contains("Valen"))
        assertTrue(merged.missingArchiveArtists.contains("Elixir 9"))
        assertFalse(merged.missingArchiveArtists.contains("Anathema"))
        assertTrue(merged.topResult is UnifiedTopItem.TrackTop)
    }

    @Test
    fun `preserves provider ordering and honors topResult when schemaVersion is 2`() {
        val merged = UnifiedSearchMerger.merge(
            query = "test",
            local = SearchResults(),
            cloud = CloudSearchResponseDto(
                schemaVersion = 2,
                query = "test",
                topResult = CloudSearchTopResultDto(kind = "album", id = "al-2"),
                artists = listOf(
                    CloudSearchArtistDto(id = "ar-b", name = "Beta", inArchive = true),
                    CloudSearchArtistDto(id = "ar-a", name = "Test", inArchive = true),
                ),
                albums = listOf(
                    CloudSearchAlbumDto(id = "al-2", artistId = "ar-a", artistName = "Test", title = "Record Two", inArchive = true),
                    CloudSearchAlbumDto(id = "al-1", artistId = "ar-a", artistName = "Test", title = "Test Album", inArchive = true),
                ),
            ),
            catalog = null,
            archive = emptyList(),
        )
        assertEquals(
            listOf("Beta", "Test"),
            merged.artists.map { (it as UnifiedArtistItem.Cloud).artist.name },
        )
        assertEquals(
            listOf("Record Two", "Test Album"),
            merged.albums.map { (it as UnifiedAlbumItem.Cloud).album.title },
        )
        assertTrue(merged.topResult is UnifiedTopItem.AlbumTop)
        val topAlbum = (merged.topResult as UnifiedTopItem.AlbumTop).item as UnifiedAlbumItem.Cloud
        assertEquals("al-2", topAlbum.album.resolvedId)
    }

    @Test
    fun `scores exact above prefix tokens and typo`() {
        val exact = UnifiedSearchMerger.scoreQuery("distant satellites", "Distant Satellites")
        val prefix = UnifiedSearchMerger.scoreQuery("distant satellites", "Distant Satellites (Live)")
        val tokens = UnifiedSearchMerger.scoreQuery("satellites distant", "Distant Satellites")
        val fuzzy = UnifiedSearchMerger.scoreQuery("distant satelites", "Distant Satellites")
        assertTrue(exact > prefix)
        assertTrue(prefix > tokens)
        assertTrue(tokens > fuzzy)
    }
}
