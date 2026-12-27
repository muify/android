package com.muify.app.search

import com.muify.app.model.AlbumProfile
import com.muify.app.model.AppData
import com.muify.app.model.ArtistProfile
import com.muify.app.model.ArtistRef
import com.muify.app.model.DiscographyRelease
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.Track
import com.muify.app.model.stableId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Priority mock-up search tests: Northwind artist, "Starter Mix" playlist and Liked Songs, plus
 * the single-action exact+smart ranking rules.
 */
class MuSearchTest {
    private val northwindId = stableId("ar", "northwind")
    private val cedarFallsId = stableId("ar", "cedar falls")

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String,
        albumId: String,
        durationMs: Long = 240_000,
        genres: List<String> = emptyList(),
        year: Int? = 2014,
        isrc: String? = null,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef(stableId("ar", artist.lowercase()), artist)),
        albumId = albumId,
        albumTitle = album,
        durationMs = durationMs,
        coverUrl = "https://example.invalid/$albumId.jpg",
        source = "spotify",
        year = year,
        genres = genres,
        enrichedAt = 1L,
    )

    private fun fixture(): AppData {
        val tracks = listOf(
            track("t-signal2", "Signal Part 2", "Northwind", "Northern Skies", "al-northern", genres = listOf("progressive rock", "art rock"), year = 2012),
            track("t-signal1", "Signal Part 1", "Northwind", "Northern Skies", "al-northern", genres = listOf("progressive rock"), year = 2012),
            track("t-farlights", "Far Lights", "Northwind", "Far Lights", "al-farlights", genres = listOf("art rock", "ambient"), year = 2014),
            track("t-title-song", "Northwind", "Northwind", "Far Lights", "al-farlights", year = 2014),
            track("t-sky", "Calm Before", "Northwind", "Northern Skies", "al-northern", year = 2012),
            track("t-cedar", "Pine Shadow", "Cedar Falls", "Quiet Pines", "al-quiet", genres = listOf("progressive death metal"), year = 2005),
            track("t-cedar-2", "Forest Reverie", "Cedar Falls", "Quiet Pines", "al-quiet", genres = listOf("progressive death metal"), year = 2005),
            track("t-other", "Still Water", "Harbor Lights", "Night Tides", "al-tides", year = 1996),
            // Duplicate editions of the same album (different album ids) should collapse in results.
            track("t-sky-edition", "Lightning Song", "Northwind", "Northern Skies", "al-northern-dup", year = 2012),
            // Persian normalization example.
            track("t-persian", "سلام دنیا", "خواننده نمونه", "آلبوم نمونه", "al-persian", year = 2020),
        )
        val liked = Playlist(
            id = MuifyIds.LIKED_PLAYLIST,
            name = "Liked Songs",
            isLiked = true,
            isEditable = false,
            pinned = true,
            trackIds = listOf("t-signal2", "t-farlights", "t-cedar", "t-other"),
        )
        val starterMix = Playlist(
            id = "sp-pl-mix",
            name = "Starter Mix",
            description = "A cheerful mix of starter tracks for any mood.",
            trackIds = listOf("t-signal2", "t-title-song", "t-cedar", "t-cedar-2", "t-other"),
            owner = "You",
        )
        return AppData(
            tracks = tracks,
            playlists = listOf(liked, starterMix),
            artistProfiles = mapOf(
                northwindId to ArtistProfile(
                    artistId = northwindId,
                    mbid = "mbid-northwind",
                    name = "Northwind",
                    bio = "Northwind are a fictional rock band from Portland, formed in 1990.",
                    shortBio = "Fictional rock band from Portland, formed in 1990.",
                    imageUrl = "https://example.invalid/northwind.jpg",
                    genres = listOf("post-rock", "progressive rock", "alternative rock"),
                    tags = listOf("post-rock", "atmospheric"),
                    area = "Portland",
                    country = "US",
                    formedYear = 1990,
                    disbandedYear = 2020,
                    members = listOf("Alex Reed", "Sam Carter", "Jordan Lee"),
                    discography = listOf(
                        DiscographyRelease(title = "Northern Skies", mbid = "rg-northern", year = 2012, albumType = "Album"),
                        DiscographyRelease(title = "Far Lights", mbid = "rg-farlights", year = 2014, albumType = "Album"),
                    ),
                    aliases = listOf("Northwind (band)"),
                    enrichedAt = 1L,
                    sources = listOf("musicbrainz", "wikipedia", "deezer"),
                ),
                cedarFallsId to ArtistProfile(artistId = cedarFallsId, name = "Cedar Falls", genres = listOf("progressive death metal"), enrichedAt = 1L),
            ),
            albumProfiles = mapOf(
                "al-northern" to AlbumProfile(
                    albumId = "al-northern",
                    title = "Northern Skies",
                    artistName = "Northwind",
                    albumType = "Album",
                    year = 2012,
                    genres = listOf("progressive rock"),
                    label = "North Records",
                    description = "A lush progressive rock record.",
                    enrichedAt = 1L,
                ),
            ),
        )
    }

    @Test
    fun `exact search puts the artist first and merges all categories`() {
        val result = MuSearch.search(fixture(), "Northwind", isPlayable = { true })
        val top = result.topResult
        assertTrue(top is TopSearchResult.ArtistTop)
        top as TopSearchResult.ArtistTop
        assertEquals("Northwind", top.artist.name)
        assertEquals(MatchKind.EXACT, top.kind)
        assertEquals("Northwind", result.artists.first().value.name)
        assertTrue("Northwind albums should appear", result.albums.any { it.value.title == "Northern Skies" })
        assertTrue("Northwind songs should appear", result.tracks.any { it.value.title == "Signal Part 2" })
        // A song literally named "Northwind" exists but the exact artist name still wins the top card.
        assertTrue(result.tracks.any { it.value.title == "Northwind" })
    }

    @Test
    fun `a typo still finds the artist in the same single action`() {
        val result = MuSearch.search(fixture(), "northwnd", isPlayable = { true })
        val top = result.topResult
        assertTrue("Expected smart match for typo, was $top", top is TopSearchResult.ArtistTop)
        top as TopSearchResult.ArtistTop
        assertEquals("Northwind", top.artist.name)
        assertEquals(MatchKind.SMART, top.kind)
        assertTrue(result.tracks.any { it.value.title.startsWith("Signal") })
        assertFalse(result.isEmpty)
    }

    @Test
    fun `starter mix resolves the playlist exactly and with typos`() {
        for (query in listOf("Starter Mix", "starter mix", "startermix")) {
            val result = MuSearch.search(fixture(), query, isPlayable = { true })
            val top = result.topResult
            assertTrue("query=$query expected playlist top, was $top", top is TopSearchResult.PlaylistTop)
            top as TopSearchResult.PlaylistTop
            assertEquals("Starter Mix", top.playlist.name)
            assertEquals(MatchKind.EXACT, top.kind)
        }
        val typo = MuSearch.search(fixture(), "starter mxi", isPlayable = { true })
        assertTrue(typo.topResult is TopSearchResult.PlaylistTop)
        assertEquals(MatchKind.SMART, typo.topResult!!.kind)
        assertTrue(typo.playlists.any { it.value.name == "Starter Mix" })
    }

    @Test
    fun `track title query picks the track and tolerates typos`() {
        val exact = MuSearch.search(fixture(), "Signal Part 2", isPlayable = { true })
        assertTrue(exact.topResult is TopSearchResult.TrackTop)
        assertEquals("Signal Part 2", (exact.topResult as TopSearchResult.TrackTop).track.title)
        val typo = MuSearch.search(fixture(), "signl part 2", isPlayable = { true })
        assertTrue("Expected smart track match, was ${typo.topResult}", typo.topResult is TopSearchResult.TrackTop)
        assertEquals("Signal Part 2", (typo.topResult as TopSearchResult.TrackTop).track.title)
        assertEquals(MatchKind.SMART, typo.topResult!!.kind)
    }

    @Test
    fun `album query picks the album and deduplicates editions`() {
        val result = MuSearch.search(fixture(), "Northern Skies", isPlayable = { true })
        assertTrue(result.topResult is TopSearchResult.AlbumTop)
        val northernAlbums = result.albums.filter { it.value.title == "Northern Skies" }
        assertEquals("Duplicate editions must collapse", 1, northernAlbums.size)
        assertEquals(MatchKind.EXACT, northernAlbums.first().kind)
    }

    @Test
    fun `cross-field smart match combines artist and album words`() {
        val result = MuSearch.search(fixture(), "northwind northern", isPlayable = { true })
        assertFalse(result.isEmpty)
        assertTrue(result.tracks.any { it.value.title == "Signal Part 2" })
        assertTrue(result.albums.any { it.value.title == "Northern Skies" })
        assertTrue(result.tracks.first { it.value.title == "Signal Part 2" }.reasons.isNotEmpty())
    }

    @Test
    fun `enriched genres area and label are searchable`() {
        assertTrue(MuSearch.search(fixture(), "post-rock", isPlayable = { true }).artists.any { it.value.name == "Northwind" })
        assertTrue(MuSearch.search(fixture(), "Portland", isPlayable = { true }).artists.any { it.value.name == "Northwind" })
        assertTrue(MuSearch.search(fixture(), "North Records", isPlayable = { true }).albums.any { it.value.title == "Northern Skies" })
        assertTrue(MuSearch.search(fixture(), "1990", isPlayable = { true }).artists.any { it.value.name == "Northwind" })
    }

    @Test
    fun `liked songs is found and searched`() {
        val result = MuSearch.search(fixture(), "liked songs", isPlayable = { true })
        assertTrue(result.topResult is TopSearchResult.PlaylistTop)
        assertEquals("Liked Songs", (result.topResult as TopSearchResult.PlaylistTop).playlist.name)
        assertTrue(result.playlists.any { it.value.name == "Liked Songs" })
    }

    @Test
    fun `persian and arabic variants and diacritics normalize`() {
        val persian = MuSearch.search(fixture(), "سلام دنيا", isPlayable = { true })
        assertTrue("Arabic yeh should match Persian yeh", persian.tracks.any { it.value.title == "سلام دنیا" })
        assertTrue(persian.tracks.any { it.value.artists.any { a -> a.name.contains("خواننده") } } || persian.artists.any { it.value.name.contains("خواننده") })
        assertEquals("cafe", MuSearch.normalizeText("  Café  "))
        assertEquals("سلام دنیا", MuSearch.normalizeText("سلام دنيا"))
        assertTrue(MuSearch.search(fixture(), "cafe", isPlayable = { true }).isEmpty)
    }

    @Test
    fun `isrc exact lookup wins`() {
        val data = fixture()
        val withIsrc = data.copy(tracks = data.tracks.map { if (it.id == "t-farlights") it.copy(isrc = "USXYZ1400001") else it })
        val result = MuSearch.search(withIsrc, "usxyz1400001", isPlayable = { true })
        assertTrue(result.tracks.any { it.value.id == "t-farlights" && it.kind == MatchKind.EXACT })
    }

    @Test
    fun `empty and blank queries return empty results`() {
        assertTrue(MuSearch.search(fixture(), "", isPlayable = { true }).isEmpty)
        assertTrue(MuSearch.search(fixture(), "   /  ", isPlayable = { true }).isEmpty)
        assertTrue(MuSearch.search(fixture(), "zzzz-nothing-zzzz", isPlayable = { true }).isEmpty)
    }

    @Test
    fun `playable boost breaks ties without hiding metadata-only matches`() {
        val data = fixture()
        val result = MuSearch.search(data, "Signal", isPlayable = { it.id == "t-signal1" })
        assertEquals(2, result.tracks.count { it.value.title.startsWith("Signal") })
        assertEquals("t-signal1", result.tracks.first { it.value.title.startsWith("Signal") }.value.id)
    }

    @Test
    fun `exact artist beats a fuzzy title match`() {
        val result = MuSearch.search(fixture(), "Northwind", isPlayable = { true })
        val top = result.topResult
        assertNotNull(top)
        assertTrue(top is TopSearchResult.ArtistTop)
        assertEquals(MatchKind.EXACT, top!!.kind)
        assertTrue(result.tracks.first().score <= top.score + 1.0)
    }
}
