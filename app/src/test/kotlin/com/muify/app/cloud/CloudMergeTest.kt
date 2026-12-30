package com.muify.app.cloud

import com.muify.app.model.AlbumIdentity
import com.muify.app.model.AlbumProfile
import com.muify.app.model.AppData
import com.muify.app.model.ArtistProfile
import com.muify.app.model.ArtistRef
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.Settings
import com.muify.app.model.SourceKind
import com.muify.app.model.SyncedFolder
import com.muify.app.model.TelegramSyncState
import com.muify.app.model.Track
import com.muify.app.model.stableId
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudMergeTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val anathemaCloudArtistId = "ar-1111111111111111"
    private val alt4CloudAlbumId = "al-2222222222222222"
    private val leaveNoTraceCloudTrackId = "tr-3333333333333333"

    private fun cloudArtist(
        id: String,
        name: String,
        bio: String? = null,
        imageUrl: String? = null,
        genres: List<String> = emptyList(),
        updatedAt: Long = 100L,
    ) = CloudArtistDto(
        id = id,
        name = name,
        bio = bio,
        imageUrl = imageUrl,
        genres = genres,
        updatedAt = updatedAt,
    )

    private fun cloudAlbum(
        id: String,
        artistId: String,
        title: String,
        year: Int? = null,
        coverUrl: String? = null,
        genres: List<String> = emptyList(),
        trackCount: Int = 0,
        updatedAt: Long = 200L,
    ) = CloudAlbumDto(
        id = id,
        artistId = artistId,
        title = title,
        year = year,
        coverUrl = coverUrl,
        genres = genres,
        trackCount = trackCount,
        updatedAt = updatedAt,
    )

    private fun cloudTrack(
        id: String,
        artistId: String,
        albumId: String?,
        title: String,
        artists: List<String>,
        durationMs: Long = 0L,
        trackNumber: Int = 0,
        discNumber: Int = 1,
        isrc: String? = null,
        audioAvailable: Boolean = false,
        audioStatus: String? = null,
        audioSha256: String? = null,
        audioSizeBytes: Long = 0L,
        audioDownloadedAt: Long? = null,
        audioContentType: String? = null,
        updatedAt: Long = 300L,
    ) = CloudTrackDto(
        id = id,
        artistId = artistId,
        albumId = albumId,
        title = title,
        artists = artists,
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        isrc = isrc,
        audio = CloudTrackAudioDto(
            status = audioStatus ?: if (audioAvailable) "available" else "none",
            streamUrl = if (audioAvailable) "/v1/tracks/$id/audio" else null,
            sha256 = audioSha256,
            sizeBytes = audioSizeBytes,
            downloadedAt = audioDownloadedAt,
            contentType = audioContentType,
        ),
        updatedAt = updatedAt,
    )

    private fun localTrack(
        id: String = "loc-1",
        title: String = "Leave No Trace",
        artistName: String = "Anathema",
        artistId: String = "ar-local-anathema",
        albumTitle: String = "Alternative 4",
        audioPath: String? = "audio/loc-1.mp3",
        localCoverPath: String? = "covers/loc-1.jpg",
        isrc: String? = null,
        source: String = SourceKind.IMPORT,
    ) = Track(
        id = id,
        title = title,
        artists = listOf(ArtistRef(artistId, artistName)),
        albumId = AlbumIdentity.canonicalId(albumTitle, artistName),
        albumTitle = albumTitle,
        durationMs = 120_000L,
        trackNumber = 1,
        discNumber = 1,
        coverUrl = null,
        localCoverPath = localCoverPath,
        audioPath = audioPath,
        source = source,
        addedAt = 42L,
        isrc = isrc,
    )

    // ---------------------------------------------------------------------------------------------
    // Normalization
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `normalize matches the cloud server's normalize_text rules`() {
        assertEquals("sigur ros and friends", CloudText.normalize("Sigur Rós & Friends!"))
        assertEquals("sigur ros and friends", CloudText.normalize("  SIGUR RÓS &  friends "))
        assertEquals("ac dc", CloudText.normalize("  AC/DC  "))
        assertEquals("beyonce halo live", CloudText.normalize("Beyoncé — Halo (Live)"))
        assertEquals("motorhead", CloudText.normalize("Motörhead"))
        assertEquals("die arzte", CloudText.normalize("Die Ärzte"))
        assertEquals("guns n roses", CloudText.normalize("Guns N' Roses"))
        assertEquals("", CloudText.normalize(""))
        assertEquals("", CloudText.normalize(null))
    }

    // ---------------------------------------------------------------------------------------------
    // Cloud precedence on conflicts
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `conflicting cloud track overrides local metadata but keeps local audio and cover files`() {
        val local = localTrack(title = "leave no trace")
        val localAlbumId = local.albumId!!
        val data = AppData(tracks = listOf(local))
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "ANATHEMA", bio = "UK band", imageUrl = "https://img/anathema.jpg", genres = listOf("doom metal"))),
            albums = listOf(
                cloudAlbum(
                    alt4CloudAlbumId,
                    anathemaCloudArtistId,
                    "Alternative 4",
                    year = 1998,
                    coverUrl = "https://img/alt4.jpg",
                    genres = listOf("doom metal", "gothic metal"),
                    trackCount = 10,
                ),
            ),
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("ANATHEMA"),
                    durationMs = 300_000L,
                    trackNumber = 3,
                    discNumber = 2,
                    isrc = "GBAAA0000001",
                    audioAvailable = true,
                ),
            ),
        )

        val result = CloudMerge.merge(data, catalog, now = 1_000L)
        val merged = result.appData.tracks.single()

        assertEquals("loc-1", merged.id)
        assertEquals("Leave No Trace", merged.title)
        assertEquals(listOf("ANATHEMA"), merged.artists.map { it.name })
        assertEquals("ar-local-anathema", merged.artists.single().id)
        assertEquals("Alternative 4", merged.albumTitle)
        assertEquals(localAlbumId, merged.albumId)
        assertEquals(300_000L, merged.durationMs)
        assertEquals(3, merged.trackNumber)
        assertEquals(2, merged.discNumber)
        assertEquals(1998, merged.year)
        assertEquals("doom metal", merged.genre)
        assertEquals(listOf("doom metal", "gothic metal"), merged.genres)
        assertEquals("GBAAA0000001", merged.isrc)
        assertEquals("https://img/alt4.jpg", merged.coverUrl)
        assertEquals(leaveNoTraceCloudTrackId, merged.cloudTrackId)
        assertEquals(anathemaCloudArtistId, merged.cloudArtistId)
        assertEquals(alt4CloudAlbumId, merged.cloudAlbumId)
        assertTrue(merged.cloudAudioAvailable)
        assertEquals(300L, merged.cloudUpdatedAt)

        // Local audio and cover files stay untouched and playable.
        assertEquals("audio/loc-1.mp3", merged.audioPath)
        assertEquals("covers/loc-1.jpg", merged.localCoverPath)
        assertEquals(SourceKind.IMPORT, merged.source)
        assertFalse(merged.cloudSource)

        val albumProfile = result.appData.albumProfiles[localAlbumId]
        assertNotNull(albumProfile)
        assertEquals(alt4CloudAlbumId, albumProfile!!.cloudAlbumId)
        assertEquals(1998, albumProfile.year)
        assertEquals("https://img/alt4.jpg", albumProfile.coverUrl)
        assertEquals(10, albumProfile.trackCount)
        assertNull("local cover path stays local", albumProfile.localCoverPath)

        val artistProfile = result.appData.artistProfiles["ar-local-anathema"]
        assertNotNull(artistProfile)
        assertEquals(anathemaCloudArtistId, artistProfile!!.cloudArtistId)
        assertEquals("UK band", artistProfile.bio)
        assertEquals("https://img/anathema.jpg", artistProfile.imageUrl)
        assertEquals(listOf("doom metal"), artistProfile.genres)

        assertEquals(0, result.report.tracksAdded)
        assertEquals(1, result.report.tracksUpdated)
        assertEquals(1, result.report.artistsUpdated)
        assertEquals(1, result.report.albumsUpdated)
        assertTrue(result.report.conflictsResolvedCloudWins >= 3)
        assertEquals(0, result.report.localOnlyTracksKept)
    }

    @Test
    fun `non-conflicting local album cover and local enrichment fields are preserved on update`() {
        val local = localTrack()
        val localAlbumId = local.albumId!!
        val existingProfile = AlbumProfile(
            albumId = localAlbumId,
            title = "Alternative 4",
            artistName = "Anathema",
            localCoverPath = "covers/custom.jpg",
            description = "Local note",
            enrichedAt = 77L,
            cloudAlbumId = null,
        )
        val data = AppData(tracks = listOf(local), albumProfiles = mapOf(localAlbumId to existingProfile))
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998, trackCount = 10)),
        )
        val result = CloudMerge.merge(data, catalog, now = 5L)
        val profile = result.appData.albumProfiles[localAlbumId]!!
        assertEquals("covers/custom.jpg", profile.localCoverPath)
        assertEquals("Local note", profile.description)
        assertEquals(77L, profile.enrichedAt)
        assertEquals(1998, profile.year)
        assertEquals(alt4CloudAlbumId, profile.cloudAlbumId)
    }

    @Test
    fun `matches a local track by ISRC even when titles differ`() {
        val local = localTrack(title = "Old Title", isrc = "us-smx-12-34567")
        val data = AppData(tracks = listOf(local))
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    null,
                    "New Title",
                    listOf("Anathema"),
                    isrc = "US-SMX-12-34567",
                ),
            ),
        )
        val result = CloudMerge.merge(data, catalog, now = 1_000L)
        val merged = result.appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("New Title", merged.title)
        assertEquals("US-SMX-12-34567", merged.isrc)
        assertEquals(leaveNoTraceCloudTrackId, merged.cloudTrackId)
        assertEquals("audio/loc-1.mp3", merged.audioPath)
        assertEquals(0, result.report.tracksAdded)
        assertEquals(1, result.report.tracksUpdated)
    }

    @Test
    fun `matches a local track already linked by cloud id even if names changed`() {
        val local = localTrack(title = "Local Name").copy(cloudTrackId = leaveNoTraceCloudTrackId)
        val data = AppData(tracks = listOf(local))
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    null,
                    "Cloud Name",
                    listOf("Anathema"),
                ),
            ),
        )
        val result = CloudMerge.merge(data, catalog, now = 1_000L)
        val merged = result.appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("Cloud Name", merged.title)
        assertEquals(0, result.report.tracksAdded)
        assertEquals(1, result.report.tracksUpdated)
    }

    // ---------------------------------------------------------------------------------------------
    // Local-only data and user state are never lost
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `local-only tracks artists albums and profiles stay exactly as they were`() {
        val matched = localTrack()
        val localOnlyTrack = Track(
            id = "local-only-1",
            title = "My Own Recording",
            artists = listOf(ArtistRef("ar-me", "Local Band")),
            albumId = AlbumIdentity.canonicalId("Home Demos", "Local Band"),
            albumTitle = "Home Demos",
            durationMs = 123_000L,
            audioPath = "audio/local-only-1.mp3",
            localCoverPath = "covers/local-only-1.jpg",
            source = SourceKind.IMPORT,
            addedAt = 7L,
        )
        val localOnlyAlbumId = localOnlyTrack.albumId!!
        val localOnlyAlbumProfile = AlbumProfile(
            albumId = localOnlyAlbumId,
            title = "Home Demos",
            artistName = "Local Band",
            localCoverPath = "covers/home.jpg",
            genres = listOf("lo-fi"),
        )
        val localOnlyArtistProfile = ArtistProfile(
            artistId = "ar-me",
            name = "Local Band",
            bio = "Recorded in a bedroom",
        )
        val data = AppData(
            tracks = listOf(matched, localOnlyTrack),
            albumProfiles = mapOf(localOnlyAlbumId to localOnlyAlbumProfile),
            artistProfiles = mapOf("ar-me" to localOnlyArtistProfile),
        )
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998)),
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("Anathema"),
                    durationMs = 300_000L,
                    audioAvailable = true,
                ),
            ),
        )

        val result = CloudMerge.merge(data, catalog, now = 1_000L)
        val kept = result.appData.track("local-only-1")
        assertNotNull(kept)
        assertEquals(localOnlyTrack, kept)
        assertEquals(localOnlyAlbumProfile, result.appData.albumProfiles[localOnlyAlbumId])
        assertEquals(localOnlyArtistProfile, result.appData.artistProfiles["ar-me"])
        assertTrue(result.report.localOnlyTracksKept >= 1)
        assertTrue(result.report.localOnlyArtistsKept >= 1)
        assertTrue(result.report.localOnlyAlbumsKept >= 1)
        assertEquals(listOf("local-only-1", "loc-1").size, result.appData.tracks.size)
    }

    @Test
    fun `playlists liked songs recent plays folders telegram and settings stay intact`() {
        val local = localTrack()
        val userPlaylist = Playlist(
            id = "pl-user-1",
            name = "Road trip",
            trackIds = listOf("loc-1"),
            createdAt = 5L,
            updatedAt = 6L,
            pinned = true,
        )
        val liked = Playlist(
            id = MuifyIds.LIKED_PLAYLIST,
            name = "Liked Songs",
            trackIds = listOf("loc-1"),
            isLiked = true,
            isEditable = false,
            source = "system",
        )
        val folders = listOf(SyncedFolder(id = "sf-1", uri = "content://tree/x", name = "Music", files = emptyList()))
        val telegram = TelegramSyncState(token = "123:abc", botUsername = "my_bot", lastUpdateId = 9L)
        val settings = Settings(downloadOverWifiOnly = false, includeRestrictedLicenses = true)
        val data = AppData(
            tracks = listOf(local),
            playlists = listOf(userPlaylist, liked),
            recentTrackIds = listOf("loc-1"),
            recentSearches = listOf("anathema"),
            settings = settings,
            syncedFolders = folders,
            telegram = telegram,
        )
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998)),
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("Anathema"),
                    durationMs = 300_000L,
                    audioAvailable = true,
                ),
                cloudTrack(
                    "tr-4444444444444444",
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Empty",
                    listOf("Anathema"),
                    durationMs = 250_000L,
                    trackNumber = 2,
                ),
            ),
        )

        val result = CloudMerge.merge(data, catalog, now = 1_000L)
        val merged = result.appData
        // Every original playlist is untouched and the local track id still resolves.
        assertEquals(userPlaylist, merged.playlists.first { it.id == "pl-user-1" })
        assertEquals(liked, merged.playlists.first { it.id == MuifyIds.LIKED_PLAYLIST })
        assertEquals(listOf("loc-1"), merged.playlists.first { it.id == MuifyIds.LIKED_PLAYLIST }.trackIds)
        assertNotNull(merged.track("loc-1"))
        assertEquals(listOf("loc-1"), merged.playlists.first { it.id == "pl-user-1" }.trackIds)
        // The generated system playlist lists both cloud-linked tracks without touching user playlists.
        val cloudPlaylist = merged.playlists.first { it.id == MuifyIds.CLOUD_PLAYLIST }
        assertEquals("Cloud Archive", cloudPlaylist.name)
        assertFalse(cloudPlaylist.isEditable)
        assertEquals(listOf("loc-1", "tr-4444444444444444"), cloudPlaylist.trackIds)
        assertEquals(listOf("loc-1"), merged.recentTrackIds)
        assertEquals(listOf("anathema"), merged.recentSearches)
        assertEquals(settings, merged.settings)
        assertEquals(folders, merged.syncedFolders)
        assertEquals(telegram, merged.telegram)
    }

    // ---------------------------------------------------------------------------------------------
    // Adding new cloud entities
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `adds new cloud artists albums and tracks with cloud ids linked`() {
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema", bio = "UK band", imageUrl = "https://img/a.jpg", genres = listOf("doom metal"))),
            albums = listOf(
                cloudAlbum(
                    alt4CloudAlbumId,
                    anathemaCloudArtistId,
                    "Judgement",
                    year = 1999,
                    coverUrl = "https://img/judgement.jpg",
                    genres = listOf("doom metal"),
                    trackCount = 1,
                ),
            ),
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Deep",
                    listOf("Anathema"),
                    durationMs = 274_000L,
                    trackNumber = 1,
                    discNumber = 1,
                    isrc = "GBAAA9999999",
                    audioAvailable = true,
                ),
            ),
        )
        val result = CloudMerge.merge(AppData(), catalog, now = 5_000L)
        val merged = result.appData
        val track = merged.tracks.single()
        val artistId = stableId("ar", "anathema")
        val expectedAlbumId = AlbumIdentity.canonicalId("Judgement", "Anathema")

        assertEquals(leaveNoTraceCloudTrackId, track.id)
        assertEquals("Deep", track.title)
        assertEquals(listOf(ArtistRef(artistId, "Anathema")), track.artists)
        assertEquals("Judgement", track.albumTitle)
        assertEquals(expectedAlbumId, track.albumId)
        assertEquals(274_000L, track.durationMs)
        assertEquals(1, track.trackNumber)
        assertEquals(1999, track.year)
        assertEquals("doom metal", track.genre)
        assertEquals("https://img/judgement.jpg", track.coverUrl)
        assertEquals("GBAAA9999999", track.isrc)
        assertNull(track.audioPath)
        assertTrue(track.cloudAudioAvailable)
        assertEquals(leaveNoTraceCloudTrackId, track.cloudTrackId)
        assertEquals(anathemaCloudArtistId, track.cloudArtistId)
        assertEquals(alt4CloudAlbumId, track.cloudAlbumId)
        assertEquals(5_000L, track.addedAt)
        assertEquals(SourceKind.CLOUD, track.source)
        assertFalse(track.cloudSource)

        val artistProfile = merged.artistProfiles[artistId]!!
        assertEquals("Anathema", artistProfile.name)
        assertEquals(anathemaCloudArtistId, artistProfile.cloudArtistId)
        assertEquals("UK band", artistProfile.bio)

        val albumProfile = merged.albumProfiles[expectedAlbumId]!!
        assertEquals("Judgement", albumProfile.title)
        assertEquals("Anathema", albumProfile.artistName)
        assertEquals(alt4CloudAlbumId, albumProfile.cloudAlbumId)
        assertEquals(1999, albumProfile.year)
        assertEquals(listOf("doom metal"), albumProfile.genres)

        val cloudPlaylist = merged.playlists.single { it.id == MuifyIds.CLOUD_PLAYLIST }
        assertEquals(listOf(track.id), cloudPlaylist.trackIds)

        assertEquals(1, result.report.artistsAdded)
        assertEquals(1, result.report.albumsAdded)
        assertEquals(1, result.report.tracksAdded)
        assertEquals(1, result.report.cloudTracksLinked)
    }

    @Test
    fun `merging the same catalog twice is idempotent and keeps playlist order`() {
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998)),
            tracks = listOf(
                cloudTrack(leaveNoTraceCloudTrackId, anathemaCloudArtistId, alt4CloudAlbumId, "Leave No Trace", listOf("Anathema"), durationMs = 300_000L, audioAvailable = true),
                cloudTrack("tr-5555555555555555", anathemaCloudArtistId, alt4CloudAlbumId, "Fragile Dreams", listOf("Anathema"), durationMs = 330_000L),
            ),
        )
        val first = CloudMerge.merge(AppData(), catalog, now = 1_000L)
        assertEquals(2, first.report.tracksAdded)
        val second = CloudMerge.merge(first.appData, catalog, now = 2_000L)
        assertEquals(0, second.report.tracksAdded)
        assertEquals(0, second.report.tracksUpdated)
        assertEquals(0, second.report.artistsAdded)
        assertEquals(0, second.report.albumsAdded)
        assertEquals(2, second.report.tracksUnchanged)
        assertEquals(1, second.report.artistsUnchanged)
        assertEquals(1, second.report.albumsUnchanged)
        assertEquals(first.appData.tracks, second.appData.tracks)
        assertEquals(first.appData.playlists, second.appData.playlists)
        assertEquals(first.appData.artistProfiles, second.appData.artistProfiles)
        assertEquals(first.appData.albumProfiles, second.appData.albumProfiles)
        assertEquals(
            listOf(leaveNoTraceCloudTrackId, "tr-5555555555555555"),
            second.appData.playlists.single { it.id == MuifyIds.CLOUD_PLAYLIST }.trackIds,
        )
    }

    @Test
    fun `incremental sync with only changed cloud tracks keeps previously linked tracks and playlist`() {
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998)),
            tracks = listOf(
                cloudTrack(leaveNoTraceCloudTrackId, anathemaCloudArtistId, alt4CloudAlbumId, "Leave No Trace", listOf("Anathema"), audioAvailable = true),
                cloudTrack("tr-5555555555555555", anathemaCloudArtistId, alt4CloudAlbumId, "Fragile Dreams", listOf("Anathema")),
            ),
        )
        val first = CloudMerge.merge(AppData(), catalog, now = 1_000L)
        // A later incremental pull carries only the one track that changed on the server.
        val delta = CloudCatalog(
            tracks = listOf(
                cloudTrack("tr-5555555555555555", anathemaCloudArtistId, alt4CloudAlbumId, "Fragile Dreams (Remastered)", listOf("Anathema"), updatedAt = 9_000L),
            ),
        )
        val second = CloudMerge.merge(first.appData, delta, now = 2_000L)
        assertTrue(second.report.tracksUpdated >= 1)
        val merged = second.appData
        assertEquals(2, merged.tracks.size)
        assertEquals(
            setOf(leaveNoTraceCloudTrackId, "tr-5555555555555555"),
            merged.tracks.mapNotNull { it.cloudTrackId }.toSet(),
        )
        assertEquals("Fragile Dreams (Remastered)", merged.tracks.single { it.cloudTrackId == "tr-5555555555555555" }.title)
        assertEquals("Leave No Trace", merged.tracks.single { it.cloudTrackId == leaveNoTraceCloudTrackId }.title)
        assertEquals(
            setOf(leaveNoTraceCloudTrackId, "tr-5555555555555555"),
            merged.playlists.single { it.id == MuifyIds.CLOUD_PLAYLIST }.trackIds.toSet(),
        )
    }

    @Test
    fun `empty cloud catalog leaves the whole library untouched`() {
        val local = localTrack()
        val playlist = Playlist(id = "pl-1", name = "Mine", trackIds = listOf("loc-1"))
        val data = AppData(
            tracks = listOf(local),
            playlists = listOf(playlist),
            recentTrackIds = listOf("loc-1"),
            settings = Settings(gaplessPlayback = false),
        )
        val result = CloudMerge.merge(data, CloudCatalog(), now = 1_000L)
        assertEquals(local, result.appData.tracks.single())
        assertEquals(listOf(playlist), result.appData.playlists)
        assertEquals(listOf("loc-1"), result.appData.recentTrackIds)
        assertEquals(data.settings, result.appData.settings)
        assertEquals(0, result.report.tracksAdded)
        assertEquals(0, result.report.tracksUpdated)
        assertEquals(1, result.report.localOnlyTracksKept)
        assertEquals(1, result.report.localOnlyAlbumsKept)
        assertEquals(1, result.report.localOnlyArtistsKept)
        assertEquals(0, result.report.cloudTracksLinked)
    }

    // ---------------------------------------------------------------------------------------------
    // Cloud audio attach
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `applyCloudAudio makes cloud audio and source win while keeping local cover`() {
        val local = localTrack()
        val attached = CloudMerge.applyCloudAudio(local, "audio/cloud-1.mp3", "covers/embedded.jpg")
        assertEquals("audio/cloud-1.mp3", attached.audioPath)
        assertEquals(SourceKind.CLOUD, attached.source)
        assertTrue(attached.cloudSource)
        assertTrue(attached.cloudAudioAvailable)
        assertEquals("covers/loc-1.jpg", attached.localCoverPath)

        val noCover = CloudMerge.applyCloudAudio(local.copy(localCoverPath = null), "audio/cloud-2.mp3", "covers/embedded.jpg")
        assertEquals("covers/embedded.jpg", noCover.localCoverPath)
    }

    @Test
    fun `re-merging after cloud audio was attached keeps the cloud audio and source`() {
        val local = localTrack()
        val withCloudAudio = CloudMerge.applyCloudAudio(local, "audio/cloud-1.mp3")
        val data = AppData(tracks = listOf(withCloudAudio))
        val catalog = CloudCatalog(
            artists = listOf(cloudArtist(anathemaCloudArtistId, "Anathema")),
            albums = listOf(cloudAlbum(alt4CloudAlbumId, anathemaCloudArtistId, "Alternative 4", year = 1998)),
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("Anathema"),
                    durationMs = 300_000L,
                    audioAvailable = false,
                ),
            ),
        )
        val merged = CloudMerge.merge(data, catalog, now = 9L).appData.tracks.single()
        assertEquals("audio/cloud-1.mp3", merged.audioPath)
        assertEquals(SourceKind.CLOUD, merged.source)
        assertTrue(merged.cloudSource)
        assertEquals(300_000L, merged.durationMs)
        assertFalse("cloud audio availability reflects the latest cloud status", merged.cloudAudioAvailable)
    }

    // ---------------------------------------------------------------------------------------------
    // Cloud audio status and revision fields
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `merging a queued new cloud track sets status queued and audio unavailable`() {
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("Anathema"),
                    audioStatus = "queued",
                    audioAvailable = false,
                    updatedAt = 777L,
                ),
            ),
        )
        val merged = CloudMerge.merge(AppData(), catalog, now = 1_000L).appData.tracks.single()
        assertEquals("queued", merged.cloudAudioStatus)
        assertFalse(merged.cloudAudioAvailable)
        assertNull(merged.cloudSha256)
        assertEquals(0L, merged.cloudSizeBytes)
        assertEquals(0L, merged.cloudDownloadedAt)
        assertNull(merged.cloudContentType)
        assertEquals(777L, merged.cloudUpdatedAt)
    }

    @Test
    fun `merging a queued cloud track clears previous availability on an existing track`() {
        val local = localTrack().copy(
            cloudTrackId = leaveNoTraceCloudTrackId,
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
            cloudSha256 = "old-sha",
            cloudSizeBytes = 1_234L,
            cloudDownloadedAt = 50L,
            cloudContentType = "audio/mpeg",
            cloudUpdatedAt = 300L,
        )
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    null,
                    "Leave No Trace",
                    listOf("Anathema"),
                    audioStatus = "queued",
                    audioAvailable = false,
                    updatedAt = 900L,
                ),
            ),
        )
        val merged = CloudMerge.merge(AppData(tracks = listOf(local)), catalog, now = 1_000L)
            .appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("queued", merged.cloudAudioStatus)
        assertFalse(merged.cloudAudioAvailable)
        assertNull(merged.cloudSha256)
        assertEquals(0L, merged.cloudSizeBytes)
        assertEquals(0L, merged.cloudDownloadedAt)
        assertNull(merged.cloudContentType)
        assertEquals(900L, merged.cloudUpdatedAt)
        assertEquals("audio/loc-1.mp3", merged.audioPath)
    }

    @Test
    fun `merging an available cloud track maps audio revision fields onto a new track`() {
        val sha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    alt4CloudAlbumId,
                    "Leave No Trace",
                    listOf("Anathema"),
                    audioAvailable = true,
                    audioSha256 = sha,
                    audioSizeBytes = 23_870_762L,
                    audioDownloadedAt = 1_735_299_000_000L,
                    audioContentType = "audio/flac",
                    updatedAt = 450L,
                ),
            ),
        )
        val merged = CloudMerge.merge(AppData(), catalog, now = 1_000L).appData.tracks.single()
        assertEquals("available", merged.cloudAudioStatus)
        assertTrue(merged.cloudAudioAvailable)
        assertEquals(sha, merged.cloudSha256)
        assertEquals(23_870_762L, merged.cloudSizeBytes)
        assertEquals(1_735_299_000_000L, merged.cloudDownloadedAt)
        assertEquals("audio/flac", merged.cloudContentType)
        assertEquals(450L, merged.cloudUpdatedAt)
    }

    @Test
    fun `merging an available cloud track maps audio revision fields onto an existing track`() {
        val sha = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
        val local = localTrack().copy(cloudTrackId = leaveNoTraceCloudTrackId)
        val catalog = CloudCatalog(
            tracks = listOf(
                cloudTrack(
                    leaveNoTraceCloudTrackId,
                    anathemaCloudArtistId,
                    null,
                    "Leave No Trace",
                    listOf("Anathema"),
                    audioAvailable = true,
                    audioSha256 = sha,
                    audioSizeBytes = 4_194_304L,
                    audioDownloadedAt = 1_735_299_111_000L,
                    audioContentType = "audio/mp4",
                    updatedAt = 451L,
                ),
            ),
        )
        val merged = CloudMerge.merge(AppData(tracks = listOf(local)), catalog, now = 1_000L)
            .appData.tracks.single()
        assertEquals("loc-1", merged.id)
        assertEquals("available", merged.cloudAudioStatus)
        assertTrue(merged.cloudAudioAvailable)
        assertEquals(sha, merged.cloudSha256)
        assertEquals(4_194_304L, merged.cloudSizeBytes)
        assertEquals(1_735_299_111_000L, merged.cloudDownloadedAt)
        assertEquals("audio/mp4", merged.cloudContentType)
        assertEquals(451L, merged.cloudUpdatedAt)
        assertEquals("audio/loc-1.mp3", merged.audioPath)
    }

    // ---------------------------------------------------------------------------------------------
    // Persistence backward compatibility
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `libraries written before cloud support still deserialize with defaults`() {
        val legacy = """
            {
              "version": 1,
              "tracks": [
                {"id":"tr-1","title":"Old Song","audioPath":"audio/old.mp3","source":"import"}
              ],
              "playlists": [],
              "settings": {"downloadOverWifiOnly": false},
              "seeded": true
            }
        """.trimIndent()
        val data = json.decodeFromString<AppData>(legacy)
        assertEquals(CloudArchiveState(), data.cloud)
        assertEquals(com.muify.app.model.DEFAULT_CLOUD_BASE_URL, data.cloud.baseUrl)
        assertEquals("", data.cloud.token)
        assertTrue(data.cloud.enabled)
        assertEquals(0L, data.cloud.lastCatalogSyncAt)
        assertTrue(data.cloud.lastStats.isEmpty)
        assertTrue(data.cloud.pendingStatusTrackIds.isEmpty())
        assertTrue(data.cloud.pendingOfflineDownloadIds.isEmpty())
        assertTrue(data.cloud.pendingCloudTrackIds.isEmpty())
        val track = data.tracks.single()
        assertNull(track.cloudTrackId)
        assertFalse(track.cloudAudioAvailable)
        assertFalse(track.cloudSource)
        assertEquals(0L, track.cloudUpdatedAt)
        assertEquals("", track.cloudAudioStatus)
        assertNull(track.cloudSha256)
        assertEquals(0L, track.cloudSizeBytes)
        assertEquals(0L, track.cloudDownloadedAt)
        assertNull(track.cloudContentType)
        assertNotNull(track.audioPath)
    }

    @Test
    fun `cloud state and track cloud fields round trip through library json`() {
        val cloud = CloudArchiveState(
            baseUrl = "https://cloud.example",
            token = "secret-token-value",
            enabled = true,
            lastSyncAt = 1_700_000_000_000L,
            lastSummary = "Cloud archive merged: +2 tracks",
            lastError = "",
            lastStats = com.muify.app.model.CloudStatsSnapshot(
                updatedAt = 1_700_000_000L,
                artistsTotal = 3,
                albumsTotal = 4,
                tracksTotal = 10,
                tracksWithAudio = 4,
                audioBytes = 123_456_789L,
                completionPercent = 40.0,
                metadataPercent = 75.0,
            ),
            cloudTracksImported = 10,
            pendingStatusTrackIds = listOf("tr-queued"),
            pendingOfflineDownloadIds = listOf("loc-1"),
        )
        val track = localTrack().copy(
            cloudTrackId = leaveNoTraceCloudTrackId,
            cloudArtistId = anathemaCloudArtistId,
            cloudAlbumId = alt4CloudAlbumId,
            cloudAudioAvailable = true,
            cloudUpdatedAt = 300L,
            cloudSource = true,
            cloudAudioStatus = "available",
            cloudSha256 = "abc123",
            cloudSizeBytes = 4_096L,
            cloudDownloadedAt = 1_700_000_000_000L,
            cloudContentType = "audio/flac",
        )
        val original = AppData(tracks = listOf(track), cloud = cloud, seeded = true)
        val encoded = json.encodeToString(original)
        assertTrue(encoded.contains("\"cloud\""))
        // The bearer token must never be serialized into library.json.
        assertFalse(encoded.contains("secret-token-value"))
        val decoded = json.decodeFromString<AppData>(encoded)
        assertEquals(original.copy(cloud = cloud.copy(token = "")), decoded)
        assertEquals(cloud.copy(token = ""), decoded.cloud)
        assertEquals("", decoded.cloud.token)
        assertEquals(40.0, decoded.cloud.lastStats.audioPercent, 0.001)
        assertEquals(listOf("tr-queued"), decoded.cloud.pendingStatusTrackIds)
        assertEquals(listOf("loc-1"), decoded.cloud.pendingOfflineDownloadIds)
        val decodedTrack = decoded.tracks.single()
        assertEquals(leaveNoTraceCloudTrackId, decodedTrack.cloudTrackId)
        assertTrue(decodedTrack.cloudSource)
        assertEquals("available", decodedTrack.cloudAudioStatus)
        assertEquals("abc123", decodedTrack.cloudSha256)
        assertEquals(4_096L, decodedTrack.cloudSizeBytes)
        assertEquals(1_700_000_000_000L, decodedTrack.cloudDownloadedAt)
        assertEquals("audio/flac", decodedTrack.cloudContentType)
    }

    // ---------------------------------------------------------------------------------------------
    // Status apply (POST /v1/tracks/status)
    // ---------------------------------------------------------------------------------------------

    private fun linkedTrack(
        id: String = "loc-1",
        cloudTrackId: String? = leaveNoTraceCloudTrackId,
        cloudAudioStatus: String = "queued",
        cloudAudioAvailable: Boolean = false,
        cloudUpdatedAt: Long = 100L,
    ) = localTrack(id = id).copy(
        cloudTrackId = cloudTrackId,
        cloudAudioStatus = cloudAudioStatus,
        cloudAudioAvailable = cloudAudioAvailable,
        cloudUpdatedAt = cloudUpdatedAt,
    )

    @Test
    fun `applyCloudStatus available flips availability and stores revision fields`() {
        val track = linkedTrack()
        val status = CloudTrackStatusDto(
            id = leaveNoTraceCloudTrackId,
            found = true,
            audioStatus = "available",
            audioAvailable = true,
            streamUrl = "/v1/tracks/$leaveNoTraceCloudTrackId/audio",
            audioSha256 = "deadbeef",
            audioSizeBytes = 4_194_304L,
            audioContentType = "audio/flac",
            audioDownloadedAt = 1_735_299_111_000L,
            updatedAt = 900L,
        )
        val updated = CloudMerge.applyCloudStatus(track, status, cloudEnabled = true)
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
        assertEquals(900L, updated.cloudUpdatedAt)
        assertEquals("deadbeef", updated.cloudSha256)
        assertEquals(4_194_304L, updated.cloudSizeBytes)
        assertEquals(1_735_299_111_000L, updated.cloudDownloadedAt)
        assertEquals("audio/flac", updated.cloudContentType)
        // Only the cloud fields change; unrelated metadata and local audio are preserved.
        assertEquals(
            track.copy(
                cloudAudioAvailable = true,
                cloudAudioStatus = "available",
                cloudUpdatedAt = 900L,
                cloudSha256 = "deadbeef",
                cloudSizeBytes = 4_194_304L,
                cloudDownloadedAt = 1_735_299_111_000L,
                cloudContentType = "audio/flac",
            ),
            updated,
        )
    }

    @Test
    fun `applyCloudStatus available status implies availability even when flag is false`() {
        val track = linkedTrack()
        val status = CloudTrackStatusDto(
            id = leaveNoTraceCloudTrackId,
            found = true,
            audioStatus = "available",
            audioAvailable = false,
            updatedAt = 500L,
        )
        val updated = CloudMerge.applyCloudStatus(track, status, cloudEnabled = true)
        assertTrue(updated.cloudAudioAvailable)
        assertEquals("available", updated.cloudAudioStatus)
    }

    @Test
    fun `applyCloudStatus queued downloading and failed keep track unavailable`() {
        for (audioStatus in listOf("queued", "downloading", "failed", "needs_source")) {
            val track = linkedTrack(cloudAudioAvailable = true, cloudAudioStatus = "available")
            val status = CloudTrackStatusDto(
                id = leaveNoTraceCloudTrackId,
                found = true,
                audioStatus = audioStatus,
                audioAvailable = false,
                updatedAt = 700L,
            )
            val updated = CloudMerge.applyCloudStatus(track, status, cloudEnabled = true)
            assertFalse("$audioStatus must not be available", updated.cloudAudioAvailable)
            assertEquals(audioStatus, updated.cloudAudioStatus)
            assertEquals(700L, updated.cloudUpdatedAt)
        }
    }

    @Test
    fun `applyCloudStatus treats none and found false as failed terminal states`() {
        val track = linkedTrack(
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
        ).copy(
            cloudSha256 = "oldsha",
            cloudSizeBytes = 999L,
            cloudDownloadedAt = 123L,
            cloudContentType = "audio/flac",
        )
        val none = CloudMerge.applyCloudStatus(
            track,
            CloudTrackStatusDto(
                id = leaveNoTraceCloudTrackId,
                found = true,
                audioStatus = "none",
                audioAvailable = false,
                updatedAt = 700L,
            ),
            cloudEnabled = true,
        )
        assertFalse(none.cloudAudioAvailable)
        assertEquals("failed", none.cloudAudioStatus)
        assertEquals(700L, none.cloudUpdatedAt)
        assertNull(none.cloudSha256)
        assertEquals(0L, none.cloudSizeBytes)
        assertEquals(0L, none.cloudDownloadedAt)
        assertNull(none.cloudContentType)

        val notFound = CloudMerge.applyCloudStatus(
            track,
            CloudTrackStatusDto(
                id = leaveNoTraceCloudTrackId,
                found = false,
                audioStatus = "none",
                audioAvailable = false,
                updatedAt = 800L,
            ),
            cloudEnabled = true,
        )
        assertFalse(notFound.cloudAudioAvailable)
        assertEquals("failed", notFound.cloudAudioStatus)
        assertEquals(800L, notFound.cloudUpdatedAt)
        assertNull(notFound.cloudSha256)
        assertEquals(0L, notFound.cloudSizeBytes)
        assertEquals(0L, notFound.cloudDownloadedAt)
        assertNull(notFound.cloudContentType)
    }

    @Test
    fun `applyCloudStatus ignores unlinked disabled and mismatched statuses`() {
        val status = CloudTrackStatusDto(
            id = leaveNoTraceCloudTrackId,
            found = true,
            audioStatus = "available",
            audioAvailable = true,
            audioSha256 = "deadbeef",
            audioSizeBytes = 123L,
            updatedAt = 900L,
        )
        val unlinked = linkedTrack(cloudTrackId = null)
        assertSame(unlinked, CloudMerge.applyCloudStatus(unlinked, status, cloudEnabled = true))
        val blankLink = linkedTrack(cloudTrackId = "  ")
        assertSame(blankLink, CloudMerge.applyCloudStatus(blankLink, status, cloudEnabled = true))
        val linked = linkedTrack()
        assertSame(linked, CloudMerge.applyCloudStatus(linked, status, cloudEnabled = false))
        assertSame(
            linked,
            CloudMerge.applyCloudStatus(linked, status.copy(id = "tr-other"), cloudEnabled = true),
        )
    }

    @Test
    fun `applyCloudStatus keeps newer local cloudUpdatedAt and returns same track when unchanged`() {
        val track = linkedTrack(cloudUpdatedAt = 2_000L, cloudAudioStatus = "queued", cloudAudioAvailable = false)
        val older = CloudTrackStatusDto(
            id = leaveNoTraceCloudTrackId,
            found = true,
            audioStatus = "queued",
            audioAvailable = false,
            updatedAt = 1_000L,
        )
        val updated = CloudMerge.applyCloudStatus(track, older, cloudEnabled = true)
        assertEquals(2_000L, updated.cloudUpdatedAt)
        assertSame(track, updated)
    }

    @Test
    fun `applyCloudStatus clears revision fields for unavailable status payloads`() {
        val track = linkedTrack(
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
        ).copy(
            cloudSha256 = "oldsha",
            cloudSizeBytes = 999L,
            cloudDownloadedAt = 123L,
            cloudContentType = "audio/flac",
        )
        val status = CloudTrackStatusDto(
            id = leaveNoTraceCloudTrackId,
            found = true,
            audioStatus = "failed",
            audioAvailable = false,
            audioSha256 = null,
            audioSizeBytes = 0L,
            audioContentType = null,
            audioDownloadedAt = null,
            updatedAt = 1_500L,
        )
        val updated = CloudMerge.applyCloudStatus(track, status, cloudEnabled = true)
        assertFalse(updated.cloudAudioAvailable)
        assertEquals("failed", updated.cloudAudioStatus)
        assertNull(updated.cloudSha256)
        assertEquals(0L, updated.cloudSizeBytes)
        assertEquals(0L, updated.cloudDownloadedAt)
        assertNull(updated.cloudContentType)
        assertEquals(1_500L, updated.cloudUpdatedAt)
    }

    @Test
    fun `linkCloudTrack links an unlinked track as queued and leaves existing links untouched`() {
        val unlinked = linkedTrack(cloudTrackId = null)
        val linked = CloudMerge.linkCloudTrack(
            track = unlinked,
            cloudTrackId = " tr-new ",
            cloudArtistId = "ar-cloud",
            cloudAlbumId = "al-cloud",
            audioStatus = "queued",
            updatedAt = 1_500L,
        )
        assertEquals("tr-new", linked.cloudTrackId)
        assertEquals("ar-cloud", linked.cloudArtistId)
        assertEquals("al-cloud", linked.cloudAlbumId)
        assertEquals("queued", linked.cloudAudioStatus)
        assertFalse(linked.cloudAudioAvailable)
        assertEquals(1_500L, linked.cloudUpdatedAt)

        val existing = linkedTrack(
            cloudTrackId = "tr-existing",
            cloudAudioAvailable = true,
            cloudAudioStatus = "available",
        )
        assertSame(
            existing,
            CloudMerge.linkCloudTrack(existing, "tr-other", null, null, "queued", 9_999L),
        )
    }
}
