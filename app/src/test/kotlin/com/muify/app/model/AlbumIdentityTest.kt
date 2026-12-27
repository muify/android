package com.muify.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AlbumIdentityTest {
    @Test
    fun `glass harbor local and spotify ids normalize to the same canonical id`() {
        val canonical = AlbumIdentity.canonicalId("Glass Harbor", "Juniper Vale")
        // Matches the historical local/folder-sync stableId("al", "$albumName|$artistName").
        assertEquals("al-cba01e855f6a7632", canonical)
        assertEquals(stableId("al", "Glass Harbor|Juniper Vale"), canonical)

        // Case, surrounding/internal whitespace and Unicode compatibility forms unify.
        assertEquals(canonical, AlbumIdentity.canonicalId("  GLASS HARBOR  ", " juniper   vale "))
        assertEquals(canonical, AlbumIdentity.canonicalId("Glass Harbor\u00A0", "Juniper\u3000Vale"))
        val decomposed = "Café"
        val composed = "Caf\u00E9"
        assertEquals(
            AlbumIdentity.canonicalId(composed, "Artist"),
            AlbumIdentity.canonicalId(decomposed, "Artist"),
        )
    }

    @Test
    fun `editions different artists and primary artist rule stay distinct`() {
        val base = AlbumIdentity.canonicalId("Glass Harbor", "Juniper Vale")
        // Meaningful edition words must not be stripped.
        assertNotEquals(base, AlbumIdentity.canonicalId("Glass Harbor (Deluxe)", "Juniper Vale"))
        assertNotEquals(base, AlbumIdentity.canonicalId("Glass Harbor EP", "Juniper Vale"))
        assertNotEquals(base, AlbumIdentity.canonicalId("Glass Harbor (Remastered)", "Juniper Vale"))
        // Different primary artists are different albums.
        assertNotEquals(base, AlbumIdentity.canonicalId("Glass Harbor", "Another Artist"))
        // Only the first credited artist defines the identity; feature credits do not split.
        assertEquals(
            base,
            AlbumIdentity.canonicalId("Glass Harbor", listOf(ArtistRef("ar-1", "Juniper Vale"), ArtistRef("ar-2", "Guest Singer"))),
        )
        assertEquals(
            base,
            AlbumIdentity.canonicalId("Glass Harbor", listOf(ArtistRef("ar-1", "Juniper Vale"), ArtistRef("ar-2", "Guest"))),
        )
    }

    @Test
    fun `blank album and artist fall back to unknown constants`() {
        val unknown = AlbumIdentity.canonicalId(UNKNOWN_ALBUM, UNKNOWN_ARTIST)
        assertEquals(unknown, AlbumIdentity.canonicalId("", ""))
        assertEquals(unknown, AlbumIdentity.canonicalId("   ", null))
        assertEquals(unknown, AlbumIdentity.canonicalId("", emptyList<ArtistRef>()))
        assertEquals(
            AlbumIdentity.canonicalId("Glass Harbor", "Juniper Vale"),
            AlbumIdentity.canonicalId("Glass Harbor", listOf(ArtistRef("ar-blank", "   "), ArtistRef("ar-real", "Juniper Vale"))),
        )
    }

    @Test
    fun `canonicalize rewrites source ids and is stable once canonical`() {
        val spotifyTrack = Track(
            id = "sp-1",
            title = "First Light",
            artists = listOf(ArtistRef(stableId("ar", "juniper vale"), "Juniper Vale")),
            albumId = "al-0ST1K7ITJyyGR7JHrDfhUT",
            albumTitle = "Glass Harbor",
        )
        val canonical = AlbumIdentity.canonicalize(spotifyTrack)
        assertEquals("al-cba01e855f6a7632", canonical.albumId)
        assertEquals(spotifyTrack.id, canonical.id)
        assertEquals(spotifyTrack.title, canonical.title)
        assertEquals(spotifyTrack.albumTitle, canonical.albumTitle)
        assertSame(canonical, AlbumIdentity.canonicalize(canonical))
    }
}
