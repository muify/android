package com.muify.app.data

import com.muify.app.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ImportParserTest {
    @Test
    fun `parses muify import bundle`() {
        val json = """
            {
              "format": "muify-import-v1",
              "name": "My Import",
              "tracks": [
                {"id": "sp-1", "title": "One", "artists": ["Artist A"], "album": "Album", "durationMs": 123000, "spotifyUri": "spotify:track:1", "source": "spotify"},
                {"id": "sp-2", "title": "Two", "artists": ["Artist B"], "album": "Album 2", "coverUrl": "https://example.com/art.jpg"}
              ],
              "playlists": [
                {"id": "pl-1", "name": "Mix", "description": "Great", "coverUrl": "https://example.com/cover.jpg", "trackIds": ["sp-1", "sp-2", "missing"]}
              ],
              "liked": ["sp-2", "sp-2", "missing"]
            }
        """.trimIndent()
        val parsed = ImportParser.parse("bundle.json", json.toByteArray())
        assertEquals("My Import", parsed.sourceName)
        assertEquals(2, parsed.tracks.size)
        assertEquals(listOf("sp-1", "sp-2"), parsed.playlists.first().trackIds)
        assertEquals(listOf("sp-2"), parsed.liked)
        assertEquals(SourceKind.SPOTIFY, parsed.tracks.first().source)
    }

    @Test
    fun `parses spotify account export playlist1 and library`() {
        val playlist = """
            {"playlists":[
              {"name":"Road Trip","items":[
                {"addedDate":"2024-01-01","track":{"trackName":"Song A","artistName":"Band A","albumName":"Record A","trackUri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}},
                {"addedDate":"2024-01-01","track":{"trackName":"Song B","artistName":"Band B","albumName":"Record B","trackUri":"spotify:local:abc"}}
              ]},
              {"name":"Empty","items":[]}
            ]}
        """.trimIndent()
        val parsed = ImportParser.parse("Playlist1.json", playlist.toByteArray())
        assertEquals(2, parsed.playlists.size)
        assertEquals("Road Trip", parsed.playlists.first().name)
        assertEquals(2, parsed.playlists.first().trackIds.size)
        assertEquals(2, parsed.tracks.size)
        val first = parsed.tracks.first { it.title == "Song A" }
        assertEquals("sp-4cOdK2wGLETKBW3PvgPWqT", first.id)
        assertEquals(listOf("Band A"), first.artists)
        assertEquals("Record A", first.album)
        assertNotNull(parsed.tracks.firstOrNull { it.title == "Song B" }?.id)

        val library = """
            {"tracks":[
              {"artist":"Band A","album":"Record A","track":"Song A","uri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"},
              {"artist":"Band C","album":"Record C","track":"Song C","uri":"spotify:track:2TpxZ7JUBn3uw46aR7qd6V"}
            ],"albums":[]}
        """.trimIndent()
        val liked = ImportParser.parse("YourLibrary.json", library.toByteArray())
        assertEquals(listOf("sp-4cOdK2wGLETKBW3PvgPWqT", "sp-2TpxZ7JUBn3uw46aR7qd6V"), liked.liked)
        assertEquals(2, liked.tracks.size)
    }

    @Test
    fun `merge enriches raw export with richer metadata and combines liked songs`() {
        val raw = ImportParser.parse(
            "Playlist1.json",
            """
            {"playlists":[{"name":"Mix","items":[{"track":{"trackName":"Song A","artistName":"Band A","albumName":"Record A","trackUri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}}]}]}
            """.trimIndent().toByteArray(),
        )
        val rich = ImportParser.parse(
            "playlists.json",
            """
            {"playlists":[
              {"id":"p1","name":"Mix","owner":{"display_name":"Someone"},"images":[{"url":"https://img/cover.jpg","width":300}],
               "tracks":[{"added_at":"2024-01-01T00:00:00Z","track":{"id":"4cOdK2wGLETKBW3PvgPWqT","name":"Song A","duration_ms":201000,"track_number":3,"disc_number":1,"explicit":true,
                 "artists":[{"id":"a1","name":"Band A"},{"id":"a2","name":"Guest"}],"album":{"id":"al1","name":"Record A","images":[{"url":"https://img/art.jpg","width":640}],"release_date":"2019-05-01"},
                 "external_ids":{"isrc":"USXYZ1234567"},"uri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}}]},
              {"id":"liked","name":"Liked Songs","tracks":[]}
            ]}
            """.trimIndent().toByteArray(),
        )
        val merged = ImportParser.merge(listOf(raw, rich))
        val track = merged.tracks.first { it.title == "Song A" }
        assertEquals(listOf("Band A", "Guest"), track.artists)
        assertEquals(201000L, track.durationMs)
        assertEquals(3, track.trackNumber)
        assertTrue(track.explicit)
        assertEquals("https://img/art.jpg", track.coverUrl)
        assertEquals(2019, track.year)
        assertEquals("USXYZ1234567", track.isrc)
        val playlist = merged.playlists.first { it.name == "Mix" }
        assertEquals("https://img/cover.jpg", playlist.coverUrl)
        assertEquals(1, playlist.trackIds.size)
        // PII from owner is not propagated.
        assertEquals("You", playlist.owner)
    }

    @Test
    fun `rejects unknown json and oversized files`() {
        try {
            ImportParser.parse("x.json", "{\"hello\":\"world\"}".toByteArray())
            fail("Expected ImportException")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("Unrecognized"))
        }
        val huge = ByteArray(ImportParser.MAX_IMPORT_BYTES + 1) { ' '.code.toByte() }
        try {
            ImportParser.parse("huge.json", huge)
            fail("Expected ImportException")
        } catch (e: ImportException) {
            assertTrue(e.message!!.contains("MB"))
        }
    }

    @Test
    fun `deterministic ids for missing spotify ids`() {
        val json = """
            {"playlists":[{"name":"Mix","items":[
              {"track":{"trackName":"Same","artistName":"Artist","albumName":"Album"}}
            ]}]}
        """.trimIndent()
        val a = ImportParser.parse("a.json", json.toByteArray())
        val b = ImportParser.parse("b.json", json.toByteArray())
        assertEquals(a.tracks.first().id, b.tracks.first().id)
        assertFalse(a.tracks.first().id!!.isBlank())
    }
}
