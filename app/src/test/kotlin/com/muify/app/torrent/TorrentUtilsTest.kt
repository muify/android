package com.muify.app.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentUtilsTest {
    private val hexHash = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun audioFilesAreDetectedByExtension() {
        assertTrue(TorrentUtils.isAudioFile("album/track.mp3"))
        assertTrue(TorrentUtils.isAudioFile("TRACK.FLAC"))
        assertTrue(TorrentUtils.isAudioFile("bonus.ogg"))
        assertTrue(TorrentUtils.isAudioFile("voice.m4a"))
        assertFalse(TorrentUtils.isAudioFile("cover.jpg"))
        assertFalse(TorrentUtils.isAudioFile("album/notes.txt"))
        assertFalse(TorrentUtils.isAudioFile("._track.mp3"))
        assertFalse(TorrentUtils.isAudioFile("archive/mp3"))
    }

    @Test
    fun magnetInfoHashAcceptsHexAndBase32() {
        val hexMagnet = "magnet:?xt=urn:btih:" + hexHash + "&dn=Example"
        assertEquals(hexHash, TorrentUtils.extractMagnetInfoHash(hexMagnet))
        assertEquals(hexHash, TorrentUtils.extractMagnetInfoHash("MAGNET:?XT=urn:btih:" + hexHash.uppercase()))
        val base32 = "AERUKZ4JVPG66AJDIVTYTK6N54ASGRLH"
        assertEquals(hexHash, TorrentUtils.extractMagnetInfoHash("magnet:?xt=urn:btih:" + base32 + "&tr=udp://tracker"))
        assertTrue(TorrentUtils.isValidMagnet(hexMagnet))
    }

    @Test
    fun magnetRejectsUnsupportedOrMalformedLinks() {
        assertNull(TorrentUtils.extractMagnetInfoHash("magnet:?xt=urn:btih:not-a-hash"))
        assertNull(TorrentUtils.extractMagnetInfoHash("magnet:?xt=urn:sha1:" + hexHash))
        assertNull(TorrentUtils.extractMagnetInfoHash("https://example.com/file.torrent"))
        assertNull(TorrentUtils.extractMagnetInfoHash("magnet:?xt=urn:btih:" + "0".repeat(32)))
    }

    @Test
    fun magnetDisplayNameUsesDnOrShortHash() {
        val named = "magnet:?xt=urn:btih:" + hexHash + "&dn=My%20Release%2B2026"
        assertEquals("My Release+2026", TorrentUtils.magnetDisplayName(named))
        val unnamed = "magnet:?xt=urn:btih:" + hexHash
        assertTrue(TorrentUtils.magnetDisplayName(unnamed).contains("0123456789ab"))
    }

    @Test
    fun defaultSelectionPrefersOneFormatPerTrack() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "release/01 - Song.mp3" to 100L,
                "release/01 - Song.ogg" to 200L,
                "release/01 - Song.flac" to 300L,
                "release/02 - Other.ogg" to 150L,
                "release/02 - Other.mp3" to 90L,
                "release/cover.jpg" to 50L,
            ),
        )
        assertEquals(setOf(2, 4), TorrentUtils.defaultSelection(files))
    }

    @Test
    fun defaultSelectionIncludesOnlyAudio() {
        val files = TorrentUtils.toFileEntries(
            listOf("release/01.mp3" to 100L, "release/cover.jpg" to 50L, "release/02.flac" to 200L, "info.nfo" to 10L),
        )
        assertEquals(setOf(0, 2), TorrentUtils.defaultSelection(files))
        assertEquals(2, files.count { it.audio })
        assertEquals("02.flac", files[2].displayName)
    }

    @Test
    fun preferredSelectionPinsNamedFileAndFallsBackToAllAudio() {
        val files = TorrentUtils.toFileEntries(
            listOf(
                "album/01-first.mp3" to 100L,
                "album/02-second.mp3" to 120L,
                "album/notes.txt" to 10L,
            ),
        )
        assertEquals(setOf(1), TorrentUtils.preferredSelection(files, "02-second.mp3"))
        assertEquals(setOf(0, 1), TorrentUtils.preferredSelection(files, "missing.mp3"))
        assertEquals(setOf(0, 1), TorrentUtils.preferredSelection(files, null))
    }

    @Test
    fun preferredSelectionDecodesUrlEncodedFileName() {
        val files = TorrentUtils.toFileEntries(
            listOf("My Song.mp3" to 100L, "Other.mp3" to 120L),
        )
        assertEquals(setOf(0), TorrentUtils.preferredSelection(files, "My%20Song.mp3"))
        assertTrue(TorrentUtils.isTorrentUrl("https://archive.org/download/x/x_archive.torrent"))
        assertFalse(TorrentUtils.isTorrentUrl("magnet:?xt=urn:btih:" + hexHash))
        assertEquals(
            "https://archive.org/download/sh_precipice/sh_precipice_archive.torrent",
            TorrentUtils.archiveTorrentUrl("sh_precipice"),
        )
    }
}
