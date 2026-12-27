package com.muify.app.provider

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogProvidersTest {
    private fun client(handler: (Request) -> String): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val body = handler(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    @Test
    fun `deezer search returns albums artists and tracks`() = runBlocking {
        val http = client { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/search/album") ->
                    """{"data":[{"id":42,"title":"Glass Harbor","artist":{"name":"Juniper Vale"},"cover_xl":"https://img/42.jpg","nb_tracks":6,"record_type":"album","link":"https://www.deezer.com/album/42"}]}"""
                path.endsWith("/search/artist") ->
                    """{"data":[{"id":7,"name":"Juniper Vale","picture_xl":"https://img/a.jpg","nb_fan":10,"nb_album":3,"link":"https://www.deezer.com/artist/7"}]}"""
                path.endsWith("/search/track") ->
                    """{"data":[{"id":100,"title":"First Light","duration":210,"explicit_lyrics":false,"isrc":"ISRC1","artist":{"name":"Juniper Vale"},"album":{"id":42,"title":"Glass Harbor","cover_xl":"https://img/42.jpg"}}]}"""
                else -> error("Unexpected URL ${request.url}")
            }
        }
        val result = DeezerMetadataProvider(http).searchCatalog("Juniper Vale Glass Harbor", limit = 5)
        val album = result.albums.single()
        assertEquals("Glass Harbor", album.title)
        assertEquals("Juniper Vale", album.artistName)
        assertEquals("42", album.providerItemId)
        assertEquals("42", album.externalIds["deezer"])
        assertEquals(6, album.trackCount)
        assertEquals("Album", album.albumType)
        val artist = result.artists.single()
        assertEquals("Juniper Vale", artist.name)
        assertEquals("7", artist.providerItemId)
        val hit = result.tracks.single()
        assertEquals("First Light", hit.track.title)
        assertEquals(210_000L, hit.track.durationMs)
        assertEquals("ISRC1", hit.track.isrc)
        assertEquals("42", hit.albumProviderId)
        assertEquals("Glass Harbor", hit.albumTitle)
    }

    @Test
    fun `deezer album tracklist paginates and keeps complete track order`() = runBlocking {
        val http = client { request ->
            val url = request.url.toString()
            when {
                url.contains("/album/42/tracks") ->
                    """{"data":[{"id":100,"title":"First Light","duration":210,"artist":{"name":"Juniper Vale"},"track_position":1,"disk_number":1,"isrc":"ISRC1"},{"id":101,"title":"Lamplight","duration":200,"artist":{"name":"Juniper Vale"},"track_position":2,"disk_number":1},{"id":102,"title":"Long Way","duration":190,"artist":{"name":"Juniper Vale"},"track_position":3,"disk_number":1}]}"""
                url.contains("/album/42") ->
                    """{"id":42,"title":"Glass Harbor","artist":{"name":"Juniper Vale"},"release_date":"2016-05-01","label":"Label","record_type":"album","nb_tracks":3,"cover_xl":"https://img/42.jpg","link":"https://www.deezer.com/album/42","genres":{"data":[{"name":"Post-Rock"}]},"tracks":{"data":[{"id":100,"title":"First Light","duration":210,"artist":{"name":"Juniper Vale"},"track_position":1,"disk_number":1,"isrc":"ISRC1"},{"id":101,"title":"Lamplight","duration":200,"artist":{"name":"Juniper Vale"},"track_position":2,"disk_number":1}]}}"""
                else -> error("Unexpected URL $url")
            }
        }
        val album = DeezerMetadataProvider(http).fetchAlbumTracklist(
            CatalogAlbum(providerId = "deezer_metadata", providerItemId = "42", title = "Glass Harbor", artistName = "Juniper Vale"),
        )
        assertNotNull(album)
        album!!
        assertEquals(3, album.tracks.size)
        assertEquals(listOf("First Light", "Lamplight", "Long Way"), album.tracks.map { it.title })
        assertEquals(listOf(1, 2, 3), album.tracks.map { it.trackNumber })
        assertEquals(210_000L, album.tracks.first().durationMs)
        assertEquals("ISRC1", album.tracks.first().isrc)
        assertEquals("Label", album.label)
        assertEquals(2016, album.year)
        assertEquals("Album", album.albumType)
        assertEquals(listOf("Post-Rock"), album.genres)
        assertEquals("https://img/42.jpg", album.coverUrl)
        assertEquals("42", album.externalIds["deezer"])
        assertEquals(3, album.trackCount)
    }

    @Test
    fun `itunes lookup returns the complete album tracklist`() = runBlocking {
        val http = client { request ->
            val url = request.url.toString()
            check(url.contains("/lookup?id=99&entity=song")) { "Unexpected URL $url" }
            """{"resultCount":3,"results":[
                {"wrapperType":"collection","collectionId":99,"collectionName":"Glass Harbor","artistName":"Juniper Vale","collectionType":"Album","releaseDate":"2016-05-01T07:00:00Z","primaryGenreName":"Rock","artworkUrl100":"https://img/100x100bb.jpg","trackCount":2,"collectionViewUrl":"https://music.apple.com/album/99"},
                {"wrapperType":"track","kind":"song","trackId":1,"trackName":"Lamplight","artistName":"Juniper Vale","collectionId":99,"collectionName":"Glass Harbor","trackTimeMillis":200000,"trackNumber":2,"discNumber":1,"trackExplicitness":"notExplicit","releaseDate":"2016-05-01T07:00:00Z","primaryGenreName":"Rock","artworkUrl100":"https://img/100x100bb.jpg"},
                {"wrapperType":"track","kind":"song","trackId":2,"trackName":"First Light","artistName":"Juniper Vale","collectionId":99,"collectionName":"Glass Harbor","trackTimeMillis":210000,"trackNumber":1,"discNumber":1,"trackExplicitness":"explicit","releaseDate":"2016-05-01T07:00:00Z","primaryGenreName":"Rock","artworkUrl100":"https://img/100x100bb.jpg"}
            ]}"""
        }
        val album = ITunesMetadataProvider(http).fetchAlbumTracklist(
            CatalogAlbum(providerId = "itunes_metadata", providerItemId = "99", title = "Glass Harbor", artistName = "Juniper Vale"),
        )
        assertNotNull(album)
        album!!
        assertEquals(listOf("First Light", "Lamplight"), album.tracks.map { it.title })
        assertEquals(listOf(1, 2), album.tracks.map { it.trackNumber })
        assertEquals(210_000L, album.tracks.first().durationMs)
        assertTrue(album.tracks.first().explicit)
        assertEquals("Album", album.albumType)
        assertEquals(2016, album.year)
        assertEquals("https://img/600x600bb.jpg", album.coverUrl)
        assertEquals("99", album.externalIds["itunes"])
        assertEquals(2, album.trackCount)
    }

    @Test
    fun `musicbrainz release lookup returns the complete tracklist`() = runBlocking {
        val mbid = "11111111-1111-1111-1111-111111111111"
        val http = client { request ->
            val url = request.url.toString()
            when {
                url.contains("/release-group/$mbid") ->
                    """{"id":"$mbid","title":"Glass Harbor","primary-type":"Album","first-release-date":"2016-05-01","artist-credit":[{"name":"Juniper Vale"}],"genres":[{"name":"Post-Rock"}]}"""
                url.contains("/release?release-group=$mbid") ->
                    """{"releases":[{"id":"rel-1","title":"Glass Harbor","date":"2016-05-01","status":"Official","label-info":[{"label":{"name":"Label"}}],"media":[{"position":1,"track-count":2}]}]}"""
                url.contains("/release/rel-1") ->
                    """{"id":"rel-1","title":"Glass Harbor","date":"2016-05-01","status":"Official","label-info":[{"label":{"name":"Label"}}],"release-group":{"id":"$mbid","title":"Glass Harbor","primary-type":"Album","first-release-date":"2016-05-01","artist-credit":[{"name":"Juniper Vale"}]},"media":[{"position":1,"tracks":[{"number":"1","title":"First Light","length":210000,"recording":{"id":"rec-1","title":"First Light","length":210000,"isrcs":["ISRC1"],"artist-credit":[{"name":"Juniper Vale"}]}},{"number":"2","title":"Lamplight","length":200000,"recording":{"id":"rec-2","title":"Lamplight","length":200000,"artist-credit":[{"name":"Juniper Vale"}]}}]}]}"""
                else -> error("Unexpected URL $url")
            }
        }
        val album = MusicBrainzProvider(http).fetchAlbumTracklist(
            CatalogAlbum(providerId = "musicbrainz", providerItemId = mbid, title = "Glass Harbor", artistName = "Juniper Vale", mbid = mbid),
        )
        assertNotNull(album)
        album!!
        assertEquals(2, album.tracks.size)
        assertEquals(listOf("First Light", "Lamplight"), album.tracks.map { it.title })
        assertEquals(listOf(1, 2), album.tracks.map { it.trackNumber })
        assertEquals(210_000L, album.tracks.first().durationMs)
        assertEquals("ISRC1", album.tracks.first().isrc)
        assertEquals("rec-1", album.tracks.first().mbid)
        assertEquals("Label", album.label)
        assertEquals("Post-Rock", album.genres.single())
        assertEquals(mbid, album.externalIds["musicbrainz"])
        assertEquals("https://coverartarchive.org/release-group/$mbid/front-500", album.coverUrl)
    }
}
