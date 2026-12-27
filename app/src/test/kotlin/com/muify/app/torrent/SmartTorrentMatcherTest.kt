package com.muify.app.torrent

import com.muify.app.model.ArtistRef
import com.muify.app.model.Track
import com.muify.app.model.stableId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTorrentMatcherTest {
    private fun track(
        title: String,
        artist: String = "Northwind",
        album: String = "Northern Skies",
        trackNumber: Int = 0,
    ): Track = Track(
        id = stableId("t", "$title|$artist|$album"),
        title = title,
        artists = listOf(ArtistRef(stableId("ar", artist.lowercase()), artist)),
        albumId = stableId("al", "$album|$artist"),
        albumTitle = album,
        durationMs = 300_000L,
        trackNumber = trackNumber,
    )

    private fun hit(
        title: String,
        seeders: Int? = 10,
        quality: TorrentQuality = TorrentQualityClassifier.classify(title),
        hash: String = "a".repeat(40),
        provider: String = "Knaben",
    ): TorrentSearchHit = TorrentSearchHit(
        id = "knaben:$hash",
        providerId = "knaben",
        providerName = provider,
        title = title,
        infoHash = hash,
        magnetUri = "magnet:?xt=urn:btih:$hash",
        seeders = seeders,
        quality = quality,
    )

    @Test
    fun albumReleaseMatchesTargetTrackByArtistAndAlbum() {
        val target = track(title = "Signal Part 2", album = "Northern Skies")
        val result = SmartTorrentMatcher.assessRelease(
            target,
            hit("Northwind - Northern Skies (2017) [FLAC 24-96]"),
        )
        assertTrue(result.accepted)
        assertTrue(result.albumMatched)
        assertFalse(result.titleMatched)
        assertEquals(TorrentQuality.HI_RES, result.quality)
        assertTrue(result.score > 700)
    }

    @Test
    fun singleTrackReleaseMatchesByTitleAndArtist() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        val result = SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - Harbor [FLAC]"))
        assertTrue(result.accepted)
        assertTrue(result.titleMatched)
        assertTrue(result.artistMatched)
        assertEquals(TorrentQuality.LOSSLESS, result.quality)
    }

    @Test
    fun wrongArtistIsRejectedEvenWhenSongTitleMatches() {
        val target = track(title = "Northwind", artist = "Northwind", album = "Far Lights")
        val result = SmartTorrentMatcher.assessRelease(target, hit("Desecravity - Northwind (2019) FLAC"))
        assertFalse(result.accepted)
        assertTrue(result.reasons.any { it.contains("artist", ignoreCase = true) })
    }

    @Test
    fun liveAcousticRemixAndTributeReleasesAreRejected() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        for (title in listOf(
            "Kai Engel - Harbor (Live) [FLAC]",
            "Kai Engel - Harbor Acoustic Version [FLAC]",
            "Kai Engel - Harbor (Remix) [FLAC]",
            "Kai Engel - Harbor (Demo) [FLAC]",
            "Kai Engel Tribute Band - The Run [FLAC]",
        )) {
            val result = SmartTorrentMatcher.assessRelease(target, hit(title))
            assertFalse("should reject: $title", result.accepted)
        }
    }

    @Test
    fun remasteredReleaseNeedsMatchingAlbumEdition() {
        val original = track(title = "Signal", album = "Quiet Pines")
        val remastered = track(title = "Signal", album = "Quiet Pines (Remastered)")
        val release = hit("Northwind - Quiet Pines (Remastered) [Flac 16-44]")
        assertFalse(SmartTorrentMatcher.assessRelease(original, release).accepted)
        val accepted = SmartTorrentMatcher.assessRelease(remastered, release)
        assertTrue(accepted.accepted)
        assertTrue(accepted.albumMatched)
    }

    @Test
    fun deadTorrentsAndNonMusicAreRejected() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        assertFalse(SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - Harbor [FLAC]", seeders = 0)).accepted)
        assertFalse(SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - Harbor [FLAC] Downloader.exe")).accepted)
        assertFalse(SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - The Run 1080p x264")).accepted)
    }

    @Test
    fun discographyMatchesArtistButNotGenericAlbum() {
        val target = track(title = "Signal", album = "Northern Skies")
        val discography = SmartTorrentMatcher.assessRelease(target, hit("Northwind Discography [FLAC]"))
        assertTrue(discography.accepted)
        assertTrue(discography.collectionMatched)

        val generic = track(title = "Signal", album = "Greatest Hits")
        assertFalse(SmartTorrentMatcher.assessRelease(generic, hit("Northwind - Greatest Hits [FLAC]")).accepted)
    }

    @Test
    fun unknownArtistNeedsTitleEvidenceNotAlbumOnly() {
        val target = track(title = "Harbor", artist = "Unknown Artist", album = "The Run")
        assertFalse(SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - The Run [FLAC]")).accepted)
        val titleOnly = SmartTorrentMatcher.assessRelease(target, hit("Kai Engel - Harbor [FLAC]"))
        assertTrue(titleOnly.accepted)
        assertTrue(titleOnly.titleMatched)
    }

    @Test
    fun qualityAndSeedersRankHiResAheadOfMp3() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        val lossless = hit("Kai Engel - Harbor [FLAC 24-96]", seeders = 2, quality = TorrentQuality.HI_RES, hash = "b".repeat(40))
        val mp3 = hit("Kai Engel - Harbor MP3 320", seeders = 300, quality = TorrentQuality.MP3, hash = "c".repeat(40))
        val ranked = SmartTorrentMatcher.rank(target, listOf(mp3, lossless))
        assertEquals(2, ranked.size)
        assertEquals(lossless.infoHash, ranked.first().first.infoHash)
    }

    @Test
    fun shorterTitlesDoNotMatchLongerDifferentTitles() {
        val one = track(title = "One", artist = "Metallica", album = "Load")
        assertFalse(SmartTorrentMatcher.assessRelease(one, hit("Metallica - One More Time [FLAC]")).titleMatched)
        val oneAlbum = track(title = "One", artist = "Metallica", album = "One More Time")
        val albumRelease = SmartTorrentMatcher.assessRelease(oneAlbum, hit("Metallica - One More Time [FLAC]"))
        assertTrue(albumRelease.accepted)
        assertTrue(albumRelease.albumMatched)

        val weather = track(title = "Weather", artist = "Artist", album = "Other Album")
        assertFalse(SmartTorrentMatcher.assessRelease(weather, hit("Artist - Northern Skies [FLAC]")).accepted)
        val weatherAlbum = track(title = "Track", artist = "Artist", album = "Weather")
        assertFalse(SmartTorrentMatcher.assessRelease(weatherAlbum, hit("Artist - Northern Skies [FLAC]")).accepted)
    }

    @Test
    fun repriseAndNumberedSequelsAreRejected() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        for (title in listOf(
            "Kai Engel - Harbor Part 2 [FLAC]",
            "Kai Engel - Harbor (Reprise) [FLAC]",
            "Kai Engel - Harbor (Slowed + Reverb) [FLAC]",
            "Kai Engel - Harbor (feat. Guest) [FLAC]",
        )) {
            val result = SmartTorrentMatcher.assessRelease(target, hit(title))
            if (title.contains("feat. Guest")) {
                assertTrue("feat credits should still match title", result.titleMatched)
            } else {
                assertFalse("should reject: $title", result.titleMatched)
                assertFalse("should reject: $title", result.accepted)
            }
        }
    }

    @Test
    fun fileSelectionRejectsSequelAndAlternateFileNames() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "01 - Harbor Part 2.flac" to 20_000_000L,
                "02 - Harbor (Reprise).flac" to 20_000_000L,
                "03 - Other.flac" to 20_000_000L,
            ),
        )
        assertNull(SmartTorrentMatcher.selectBestAudioFile(files, TorrentFileTarget("Harbor"), allowSingleFileFallback = false))
        val singleRejected = TorrentUtils.toFileEntries(listOf("01 - Harbor (Live).flac" to 20_000_000L))
        assertNull(SmartTorrentMatcher.selectBestAudioFile(singleRejected, TorrentFileTarget("Harbor"), allowSingleFileFallback = true))
    }

    @Test
    fun fileSelectionPicksMatchingTrackAmongAlbumFiles() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "Northwind - Northern Skies/01 - Signal Part 2.flac" to 30_000_000L,
                "Northwind - Northern Skies/02 - Signal Part 1.flac" to 28_000_000L,
                "Northwind - Northern Skies/03 - Northern Skies.flac" to 31_000_000L,
                "Northwind - Northern Skies/cover.jpg" to 200_000L,
            ),
        )
        val target = TorrentFileTarget(title = "Signal Part 2", artist = "Northwind", albumTitle = "Northern Skies", trackNumber = 1)
        assertEquals(0, SmartTorrentMatcher.selectBestAudioFile(files, target, allowSingleFileFallback = false))
        val springfield = TorrentFileTarget(title = "Signal Part 1", artist = "Northwind", trackNumber = 2)
        assertEquals(1, SmartTorrentMatcher.selectBestAudioFile(files, springfield, allowSingleFileFallback = false))
    }

    @Test
    fun fileSelectionHandlesArtistPrefixesAndPrefersLosslessDuplicate() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "Kai Engel - The Run - 01 - Harbor.mp3" to 8_000_000L,
                "Kai Engel - The Run - 01 - Harbor.flac" to 30_000_000L,
                "Kai Engel - The Run - 02 - Scenery.flac" to 31_000_000L,
            ),
        )
        val target = TorrentFileTarget(title = "Harbor", artist = "Kai Engel", albumTitle = "The Run", trackNumber = 1)
        assertEquals(1, SmartTorrentMatcher.selectBestAudioFile(files, target, allowSingleFileFallback = false))
    }

    @Test
    fun fileSelectionRejectsLiveFileForStudioTrackAndRespectsNumbers() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "01 - Harbor (Live).flac" to 30_000_000L,
                "02 - Song (Part 1).flac" to 20_000_000L,
            ),
        )
        assertNull(SmartTorrentMatcher.selectBestAudioFile(files, TorrentFileTarget("Harbor"), allowSingleFileFallback = false))
        assertNull(SmartTorrentMatcher.selectBestAudioFile(files, TorrentFileTarget("Song (Part 2)"), allowSingleFileFallback = false))
        assertEquals(1, SmartTorrentMatcher.selectBestAudioFile(files, TorrentFileTarget("Song (Part 1)"), allowSingleFileFallback = false))
    }

    @Test
    fun singleFileFallbackOnlyWhenReleaseTitleMatched() {
        val files = TorrentUtils.toFileEntries(listOf("01 - unknown_name.flac" to 20_000_000L, "cover.jpg" to 100_000L))
        val target = TorrentFileTarget(title = "Harbor")
        assertEquals(0, SmartTorrentMatcher.selectBestAudioFile(files, target, allowSingleFileFallback = true))
        assertNull(SmartTorrentMatcher.selectBestAudioFile(files, target, allowSingleFileFallback = false))
    }

    @Test
    fun candidateRankerPutsLosslessStrongTorrentBeforeMp3ArchiveButArchiveBeforeLossy() {
        val target = track(title = "Harbor", artist = "Kai Engel", album = "The Run")
        val archiveTrack = target.copy(audioPath = "audio/x.mp3", source = "archive")
        val archive = SmartSourceCandidate.Archive(
            attachedTrack = archiveTrack,
            url = "https://archive.org/download/item/harbor.mp3",
            matchScore = 180,
            confidence = 0.9f,
            matchSummary = "title exact · artist match",
        )
        val losslessHit = hit("Kai Engel - Harbor [FLAC 24-96]", seeders = 3, quality = TorrentQuality.HI_RES, hash = "d".repeat(40))
        val lossless = SmartSourceCandidate.Torrent(losslessHit, SmartTorrentMatcher.assessRelease(target, losslessHit))
        val rankedLosslessFirst = SmartCandidateRanker.rank(listOf(archive, lossless))
        assertTrue(rankedLosslessFirst.first() is SmartSourceCandidate.Torrent)

        val mp3Hit = hit("Kai Engel - Harbor MP3 320", seeders = 10, quality = TorrentQuality.MP3, hash = "e".repeat(40))
        val mp3 = SmartSourceCandidate.Torrent(mp3Hit, SmartTorrentMatcher.assessRelease(target, mp3Hit))
        val rankedArchiveFirst = SmartCandidateRanker.rank(listOf(mp3, archive))
        assertTrue(rankedArchiveFirst.first() is SmartSourceCandidate.Archive)

        val unknownHealth = hit("Kai Engel - Harbor [FLAC 24-96]", seeders = null, quality = TorrentQuality.HI_RES, hash = "f".repeat(40), provider = "BT4G")
        val unknownTorrent = SmartSourceCandidate.Torrent(unknownHealth, SmartTorrentMatcher.assessRelease(target, unknownHealth))
        val rankedKnownArchive = SmartCandidateRanker.rank(listOf(unknownTorrent, archive))
        assertTrue(rankedKnownArchive.first() is SmartSourceCandidate.Archive)

        val direct = SmartSourceCandidate.Direct(track = target.copy(downloadUrl = "https://example.com/harbor.mp3"), url = "https://example.com/harbor.mp3")
        assertTrue(SmartCandidateRanker.rank(listOf(direct, lossless)).first() is SmartSourceCandidate.Direct)
        assertEquals(1, SmartCandidateRanker.rank(listOf(lossless, lossless)).size)
    }
}
