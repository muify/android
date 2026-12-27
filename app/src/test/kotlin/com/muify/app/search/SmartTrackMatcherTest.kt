package com.muify.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTrackMatcherTest {
    private val target = TrackIdentity(
        title = "Signal Part 2",
        artists = listOf("Northwind"),
        albumTitle = "Northern Skies",
        durationMs = 333_480,
        year = 2012,
        trackNumber = 7,
    )

    @Test
    fun `exact metadata match is pinned`() {
        val candidate = target.copy(durationMs = 333_100, trackNumber = 7)
        val result = SmartTrackMatcher.match(target, candidate)
        assertEquals(MatchVerdict.EXACT, result.verdict)
        assertTrue(result.pinAllowed)
        assertTrue(result.score >= 170)
        assertTrue(result.reasons.any { it.contains("title exact") })
        assertTrue(result.reasons.any { it.contains("artist match") })
    }

    @Test
    fun `same recording on a different album is still pinned when artist and duration agree`() {
        val candidate = target.copy(albumTitle = "Greatest Hits", year = 2015, trackNumber = 3, durationMs = 333_900)
        val result = SmartTrackMatcher.match(target, candidate)
        assertTrue(result.pinAllowed)
        assertTrue(result.verdict == MatchVerdict.EXACT || result.verdict == MatchVerdict.STRONG)
    }

    @Test
    fun `a different artist is rejected`() {
        val candidate = target.copy(artists = listOf("Northwind Tribute Band"))
        val result = SmartTrackMatcher.match(target, candidate)
        assertEquals(MatchVerdict.REJECT, result.verdict)
        assertFalse(result.pinAllowed)
    }

    @Test
    fun `live and acoustic versions never match the studio track`() {
        val live = target.copy(title = "Signal Part 2 (Live)", durationMs = 340_000)
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(target, live).verdict)
        val liveAlbum = target.copy(albumTitle = "Live & Acoustic", durationMs = 333_480)
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(target, liveAlbum).verdict)
        val acoustic = target.copy(title = "Signal Part 2 - Acoustic", durationMs = 333_480)
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(target, acoustic).verdict)
    }

    @Test
    fun `remastered and original masters do not cross-match`() {
        val remasterTarget = TrackIdentity(
            title = "Signal - Remastered",
            artists = listOf("Northwind"),
            albumTitle = "Quiet Pines (Remastered)",
            durationMs = 293_293,
            year = 1999,
        )
        val original = TrackIdentity(
            title = "Signal",
            artists = listOf("Northwind"),
            albumTitle = "Quiet Pines",
            durationMs = 293_293,
            year = 1999,
        )
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(remasterTarget, original).verdict)
        val remaster = TrackIdentity(
            title = "Signal (Remastered)",
            artists = listOf("Northwind"),
            albumTitle = "Quiet Pines (Remastered)",
            durationMs = 293_000,
            year = 1999,
        )
        val result = SmartTrackMatcher.match(remasterTarget, remaster)
        assertTrue(result.pinAllowed)
        assertEquals(MatchVerdict.EXACT, result.verdict)
    }

    @Test
    fun `pt and part normalize while part numbers stay distinct`() {
        val pt = target.copy(title = "Signal, Pt. 2")
        val part = target.copy(title = "Signal Part 2")
        assertTrue(SmartTrackMatcher.match(pt, part).pinAllowed)
        val partOne = target.copy(title = "Signal Part 1")
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(target, partOne).verdict)
        val ptOne = target.copy(title = "Signal, Pt. 1")
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(pt, ptOne).verdict)
    }

    @Test
    fun `isrc decides exact identity and conflicts reject`() {
        val withIsrc = target.copy(isrc = "GBAAA1200001")
        val same = target.copy(title = "Signal Part 2 (Live)", isrc = "gbaaa-1200001", durationMs = 500_000)
        val exact = SmartTrackMatcher.match(withIsrc, same)
        assertEquals(MatchVerdict.EXACT, exact.verdict)
        assertTrue(exact.pinAllowed)
        val different = target.copy(title = "Signal Part 2", isrc = "GBAAA1200002")
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(withIsrc, different).verdict)
    }

    @Test
    fun `duration mismatch rejects and missing duration cannot pin`() {
        val wrongLength = target.copy(durationMs = 240_000)
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(target, wrongLength).verdict)
        val unknownLength = target.copy(durationMs = 0)
        val result = SmartTrackMatcher.match(target, unknownLength)
        assertEquals(MatchVerdict.POSSIBLE, result.verdict)
        assertFalse(result.pinAllowed)
        assertTrue(result.reasons.any { it.contains("duration unknown") })
    }

    @Test
    fun `unknown artist or various artists cannot be pinned`() {
        val noArtist = target.copy(artists = listOf("Various Artists"))
        val result = SmartTrackMatcher.match(target, noArtist)
        assertEquals(MatchVerdict.POSSIBLE, result.verdict)
        assertFalse(result.pinAllowed)
        val blankArtist = target.copy(artists = emptyList())
        assertFalse(SmartTrackMatcher.match(target, blankArtist).pinAllowed)
    }

    @Test
    fun `explicit and clean versions are kept apart only when candidate declares clean`() {
        val explicit = target.copy(explicit = true)
        val clean = target.copy(explicit = false)
        assertEquals(MatchVerdict.REJECT, SmartTrackMatcher.match(explicit, clean).verdict)
        val undeclared = target.copy(explicit = null)
        assertTrue(SmartTrackMatcher.match(explicit, undeclared).pinAllowed)
    }

    @Test
    fun `edition suffix is ignored but version identity is preserved`() {
        val deluxe = TrackIdentity(
            title = "Signal Part 2",
            artists = listOf("Northwind"),
            albumTitle = "Northern Skies (Deluxe Edition)",
            durationMs = 333_480,
            year = 2012,
            trackNumber = 7,
        )
        assertTrue(SmartTrackMatcher.match(target, deluxe).pinAllowed)
    }

    @Test
    fun `fuzzy title still needs artist duration and version agreement`() {
        val typo = target.copy(title = "Signl Part 2", durationMs = 333_000)
        val result = SmartTrackMatcher.match(target, typo)
        assertTrue(result.pinAllowed)
        assertTrue(result.verdict == MatchVerdict.STRONG || result.verdict == MatchVerdict.EXACT)
    }

    @Test
    fun `rank filters rejects and puts the strongest candidate first`() {
        val candidates = listOf(
            target.copy(artists = listOf("Wrong Artist")),
            target.copy(title = "Signal Part 2 (Live)", durationMs = 340_000),
            target.copy(durationMs = 333_200),
            target.copy(albumTitle = "Greatest Hits", durationMs = 333_600, year = 2015),
        )
        val ranked = SmartTrackMatcher.rank(target, candidates) { it }
        assertEquals(2, ranked.size)
        assertTrue(ranked.all { it.match.isMatch })
        assertEquals("Northern Skies", ranked.first().value.albumTitle)
        assertTrue(ranked.first().match.score >= ranked.last().match.score)
    }

    @Test
    fun `scrap heap fixture example pins on basic metadata`() {
        val scrap = TrackIdentity(
            title = "Check This Out",
            artists = listOf("Scrap Heap"),
            albumTitle = "Scrap Heap - Fixture",
            durationMs = 48_000,
            year = 2006,
        )
        val candidate = TrackIdentity(
            title = "Check This Out",
            artists = listOf("Scrap Heap"),
            albumTitle = "Scrap Heap - Fixture",
            durationMs = 48_000,
            year = 2006,
            trackNumber = 2,
        )
        val result = SmartTrackMatcher.match(scrap, candidate)
        assertEquals(MatchVerdict.EXACT, result.verdict)
        assertTrue(result.pinAllowed)
        assertTrue(result.score >= 180)
    }
}
