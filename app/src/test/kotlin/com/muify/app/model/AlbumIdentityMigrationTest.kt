package com.muify.app.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumIdentityMigrationTest {
    private val spotifyGlassHarborId = "al-0ST1K7ITJyyGR7JHrDfhUT"
    private val canonicalGlassHarborId = "al-cba01e855f6a7632"

    private fun track(
        id: String,
        title: String,
        album: String = "Glass Harbor",
        artist: String = "Juniper Vale",
        albumId: String? = spotifyGlassHarborId,
        trackNumber: Int = 0,
        year: Int? = 2016,
    ) = Track(
        id = id,
        title = title,
        artists = if (artist.isBlank()) emptyList() else listOf(ArtistRef(stableId("ar", artist.trim().lowercase()), artist)),
        albumId = albumId,
        albumTitle = album,
        durationMs = 240_000L,
        trackNumber = trackNumber,
        year = year,
    )

    private fun glassHarborTracks(): List<Track> = listOf(
        track("sp-m1", "First Light", albumId = spotifyGlassHarborId, trackNumber = 1),
        track("sp-m2", "Lamplight", albumId = spotifyGlassHarborId, trackNumber = 2),
        track("sp-m3", "Long Way", albumId = spotifyGlassHarborId, trackNumber = 3),
        track("sp-m4", "Salt Road", album = "  GLASS HARBOR  ", artist = " juniper  vale ", albumId = spotifyGlassHarborId, trackNumber = 4),
        track("local-star", "Cobalt", albumId = canonicalGlassHarborId, trackNumber = 6),
    )

    private fun glassHarborProfiles(): Map<String, AlbumProfile> = mapOf(
        spotifyGlassHarborId to AlbumProfile(
            albumId = spotifyGlassHarborId,
            mbid = "mb-1",
            title = "Glass Harbor",
            artistName = "Juniper Vale",
            year = 2015,
            genres = listOf("post-rock"),
            tags = listOf("instrumental"),
            label = "Old Label",
            description = "short",
            coverUrl = "https://img.example/old.jpg",
            localCoverPath = "covers/old.jpg",
            sources = listOf("musicbrainz"),
            confidence = 0.7f,
            enrichedAt = 100L,
        ),
        canonicalGlassHarborId to AlbumProfile(
            albumId = canonicalGlassHarborId,
            title = "Glass Harbor",
            artistName = "Juniper Vale",
            albumType = "Album",
            year = 2016,
            genres = listOf("ambient"),
            tags = listOf("dream pop"),
            description = "a much longer description",
            coverUrl = "https://img.example/local.jpg",
            localCoverPath = "covers/local.jpg",
            sources = listOf("deezer"),
            confidence = 0.8f,
            enrichedAt = 200L,
        ),
    )

    @Test
    fun `glass harbor tracks from spotify metadata and local import collapse into one album`() {
        val (migrated, profiles) = AlbumIdentityMigration.canonicalize(glassHarborTracks(), emptyMap())
        assertTrue(profiles.isEmpty())
        assertEquals(5, migrated.size)
        assertTrue(migrated.all { it.albumId == canonicalGlassHarborId })
        // Track ids and metadata are preserved; only albumId changes.
        assertEquals(listOf("sp-m1", "sp-m2", "sp-m3", "sp-m4", "local-star"), migrated.map { it.id })
        assertEquals("Cobalt", migrated.last().title)

        val albums = AppData(tracks = migrated).albums
        assertEquals(1, albums.size)
        val album = albums.single()
        assertEquals(canonicalGlassHarborId, album.id)
        assertEquals("Glass Harbor", album.title)
        assertEquals(5, album.trackCount)
        assertEquals(5, album.trackIds.size)
        assertEquals(listOf("Juniper Vale"), album.artistNames)
        assertEquals(0, album.trackIds.indexOf("sp-m1"))
    }

    @Test
    fun `different albums artists and editions stay separate while unknown albums fall back`() {
        val tracks = listOf(
            track("a1", "One", album = "Glass Harbor", artist = "Juniper Vale", albumId = "old-1"),
            track("a2", "Two", album = "Glass Harbor", artist = "Other Band", albumId = "old-2"),
            track("a3", "Three", album = "Glass Harbor (Deluxe)", artist = "Juniper Vale", albumId = "old-3"),
            track("a4", "Four", album = "Glass Harbor EP", artist = "Juniper Vale", albumId = "old-4"),
            track("u1", "Unknown One", album = "", artist = "Solo", albumId = "old-5"),
            track("u2", "Unknown Two", album = "   ", artist = "Solo", albumId = null),
        )
        val (migrated, _) = AlbumIdentityMigration.canonicalize(tracks, emptyMap())
        val unknownId = AlbumIdentity.canonicalId("", "Solo")
        assertEquals(AlbumIdentity.canonicalId("Glass Harbor", "Juniper Vale"), migrated[0].albumId)
        assertEquals(AlbumIdentity.canonicalId("Glass Harbor", "Other Band"), migrated[1].albumId)
        assertEquals(AlbumIdentity.canonicalId("Glass Harbor (Deluxe)", "Juniper Vale"), migrated[2].albumId)
        assertEquals(AlbumIdentity.canonicalId("Glass Harbor EP", "Juniper Vale"), migrated[3].albumId)
        assertEquals(unknownId, migrated[4].albumId)
        assertEquals(unknownId, migrated[5].albumId)
        assertEquals(4, migrated.take(4).mapNotNull { it.albumId }.distinct().size)

        val albums = AppData(tracks = migrated).albums
        assertEquals(5, albums.size)
        assertEquals(2, albums.first { it.id == unknownId }.trackCount)
        assertEquals(1, albums.first { it.id == AlbumIdentity.canonicalId("Glass Harbor (Deluxe)", "Juniper Vale") }.trackCount)
        assertEquals(1, albums.first { it.id == AlbumIdentity.canonicalId("Glass Harbor EP", "Juniper Vale") }.trackCount)
    }

    @Test
    fun `album profiles under old ids are remapped and merged without losing fields`() {
        val (tracks, profiles) = AlbumIdentityMigration.canonicalize(glassHarborTracks(), glassHarborProfiles())
        assertTrue(tracks.all { it.albumId == canonicalGlassHarborId })
        assertEquals(setOf(canonicalGlassHarborId), profiles.keys)
        assertFalse(spotifyGlassHarborId in profiles)

        val merged = profiles.getValue(canonicalGlassHarborId)
        assertEquals(canonicalGlassHarborId, merged.albumId)
        assertEquals("mb-1", merged.mbid)
        assertEquals("Glass Harbor", merged.title)
        assertEquals("Juniper Vale", merged.artistName)
        assertEquals("Album", merged.albumType)
        assertEquals(2016, merged.year)
        assertEquals(listOf("ambient", "post-rock"), merged.genres)
        assertEquals(listOf("dream pop", "instrumental"), merged.tags)
        assertEquals("Old Label", merged.label)
        assertEquals("a much longer description", merged.description)
        assertEquals("https://img.example/local.jpg", merged.coverUrl)
        assertEquals("covers/local.jpg", merged.localCoverPath)
        assertEquals(listOf("deezer", "musicbrainz"), merged.sources)
        assertEquals(0.8f, merged.confidence, 0.0001f)
        assertEquals(200L, merged.enrichedAt)

        val album = AppData(tracks = tracks, albumProfiles = profiles).albums.single()
        assertEquals("mb-1", album.mbid)
        assertEquals("covers/local.jpg", album.coverUrl)
        assertTrue(album.coverIsLocal)
        assertEquals(2016, album.year)
        assertEquals("Old Label", album.label)
    }

    @Test
    fun `merge prefers existing local cover and keeps non blank values and remote fallback`() {
        val existing = AlbumProfile(
            albumId = "al-target",
            title = "Title",
            year = 2016,
            label = "Keep",
            coverUrl = "https://img.example/remote.jpg",
        )
        val incoming = AlbumProfile(
            albumId = "al-old",
            title = "Other Title",
            label = "Ignore",
            year = 2015,
            mbid = "mb-2",
            genres = listOf("post-rock"),
            description = "short",
            localCoverPath = "covers/fallback.jpg",
            sources = listOf("itunes"),
        )
        val merged = AlbumIdentityMigration.mergeProfiles(existing, incoming, "al-target")
        assertEquals("al-target", merged.albumId)
        assertEquals("Title", merged.title)
        assertEquals("Keep", merged.label)
        assertEquals(2016, merged.year)
        assertEquals("mb-2", merged.mbid)
        assertEquals("https://img.example/remote.jpg", merged.coverUrl)
        assertEquals("covers/fallback.jpg", merged.localCoverPath)
        assertEquals("short", merged.description)
        assertEquals(listOf("post-rock"), merged.genres)
        assertEquals(listOf("itunes"), merged.sources)
    }

    @Test
    fun `unreferenced profiles resolve by title and artist and multi artist albums match`() {
        val unreferencedOld = "al-legacy-unreferenced"
        val profiles = mapOf(
            unreferencedOld to AlbumProfile(
                albumId = unreferencedOld,
                title = "Glass Harbor",
                artistName = "Juniper Vale",
                year = 2016,
            ),
        )
        val (_, remapped) = AlbumIdentityMigration.canonicalize(glassHarborTracks(), profiles)
        assertEquals(setOf(canonicalGlassHarborId), remapped.keys)
        assertEquals(canonicalGlassHarborId, remapped.getValue(canonicalGlassHarborId).albumId)

        val collabTrack = Track(
            id = "c1",
            title = "Song",
            artists = listOf(ArtistRef("ar-main", "Main Artist"), ArtistRef("ar-guest", "Guest")),
            albumId = "old-collab",
            albumTitle = "Collab Album",
        )
        val collabOld = "old-collab-profile"
        val (collabTracks, collabProfiles) = AlbumIdentityMigration.canonicalize(
            listOf(collabTrack),
            mapOf(collabOld to AlbumProfile(albumId = collabOld, title = "Collab Album", artistName = "Main Artist, Guest", year = 2020)),
        )
        val collabCanonical = AlbumIdentity.canonicalId("Collab Album", "Main Artist")
        assertEquals(collabCanonical, collabTracks.single().albumId)
        assertEquals(setOf(collabCanonical), collabProfiles.keys)
        assertEquals(2020, collabProfiles.getValue(collabCanonical).year)
    }

    @Test
    fun `enrichment bundle profile targets resolve via legacy ids and title artist`() {
        val canonicalTracks = glassHarborTracks().map { AlbumIdentity.canonicalize(it) }

        val onlyLegacyId = AlbumProfile(albumId = spotifyGlassHarborId)
        assertEquals(
            setOf(canonicalGlassHarborId),
            AlbumIdentityMigration.resolveProfileTargets(
                profile = onlyLegacyId,
                tracks = canonicalTracks,
                extraLegacyAlbumIds = mapOf(spotifyGlassHarborId to listOf(canonicalGlassHarborId)),
            ),
        )

        val byTitle = AlbumProfile(albumId = "al-unknown-legacy", title = "Glass Harbor", artistName = "Juniper Vale")
        assertEquals(
            setOf(canonicalGlassHarborId),
            AlbumIdentityMigration.resolveProfileTargets(byTitle, canonicalTracks),
        )

        val blankId = AlbumProfile(albumId = "", title = "Glass Harbor", artistName = "Juniper Vale")
        assertEquals(
            setOf(canonicalGlassHarborId),
            AlbumIdentityMigration.resolveProfileTargets(blankId, canonicalTracks),
        )

        val orphan = AlbumProfile(albumId = "al-orphan")
        assertEquals(
            setOf("al-orphan"),
            AlbumIdentityMigration.resolveProfileTargets(orphan, canonicalTracks),
        )
    }

    @Test
    fun `migration is idempotent and uses the persisted version marker`() {
        val original = AppData(tracks = glassHarborTracks(), albumProfiles = glassHarborProfiles())
        assertEquals(0, original.albumIdentityVersion)

        val migrated = AlbumIdentityMigration.migrate(original)
        assertEquals(AlbumIdentityMigration.CURRENT_VERSION, migrated.albumIdentityVersion)
        assertTrue(migrated.tracks.all { it.albumId == canonicalGlassHarborId })
        assertEquals(setOf(canonicalGlassHarborId), migrated.albumProfiles.keys)

        // Marker short-circuits subsequent loads without recomputing.
        assertSame(migrated, AlbumIdentityMigration.migrate(migrated))
        // Even re-running the pure canonicalizer is a no-op returning the same collections.
        val (tracksAgain, profilesAgain) = AlbumIdentityMigration.canonicalize(migrated.tracks, migrated.albumProfiles)
        assertSame(migrated.tracks, tracksAgain)
        assertSame(migrated.albumProfiles, profilesAgain)

        // Old library.json without the marker field still deserializes and then migrates.
        val legacy = Json { ignoreUnknownKeys = true }.decodeFromString<AppData>(
            """{"version":1,"tracks":[],"seeded":true}""",
        )
        assertEquals(0, legacy.albumIdentityVersion)
        assertEquals(AlbumIdentityMigration.CURRENT_VERSION, AlbumIdentityMigration.migrate(legacy).albumIdentityVersion)
    }
}
