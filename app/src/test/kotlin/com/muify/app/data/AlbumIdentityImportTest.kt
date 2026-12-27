package com.muify.app.data

import com.muify.app.model.AlbumIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumIdentityImportTest {
    private val glassHarborId = AlbumIdentity.canonicalId("Glass Harbor", "Juniper Vale")

    @Test
    fun `all spotify import shapes assign the canonical album id`() {
        assertEquals("al-cba01e855f6a7632", glassHarborId)

        val bundle = ImportParser.parse(
            "bundle.json",
            """
            {"format":"muify-import-v1","name":"x","tracks":[
              {"id":"sp-1","title":"First Light","artists":["Juniper Vale"],"album":"  GLASS HARBOR  ","albumId":"al-0ST1K7ITJyyGR7JHrDfhUT","source":"spotify"}
            ]}
            """.trimIndent().toByteArray(),
        )
        assertEquals(glassHarborId, bundle.tracks.single().albumId)

        val account = ImportParser.parse(
            "Playlist1.json",
            """
            {"playlists":[{"name":"Mix","items":[
              {"track":{"trackName":"First Light","artistName":"Juniper Vale","albumName":"Glass Harbor","trackUri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}}
            ]}]}
            """.trimIndent().toByteArray(),
        )
        assertEquals(glassHarborId, account.tracks.single().albumId)

        val library = ImportParser.parse(
            "YourLibrary.json",
            """
            {"tracks":[
              {"artist":"Juniper Vale","album":"Glass Harbor","track":"First Light","uri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}
            ],"albums":[]}
            """.trimIndent().toByteArray(),
        )
        assertEquals(glassHarborId, library.tracks.single().albumId)

        val rich = ImportParser.parse(
            "playlists.json",
            """
            {"playlists":[
              {"id":"p1","name":"Mix","tracks":[{"added_at":"2024-01-01T00:00:00Z","track":{
                "id":"4cOdK2wGLETKBW3PvgPWqT","name":"First Light","artists":[{"id":"a1","name":"Juniper Vale"}],
                "album":{"id":"spotifyAlbumId","name":" Glass Harbor ","release_date":"2016-01-01"},
                "uri":"spotify:track:4cOdK2wGLETKBW3PvgPWqT"}}]}
            ]}
            """.trimIndent().toByteArray(),
        )
        assertEquals(glassHarborId, rich.tracks.single().albumId)
    }
}
