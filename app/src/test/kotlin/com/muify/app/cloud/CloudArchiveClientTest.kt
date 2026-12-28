package com.muify.app.cloud

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CloudArchiveClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val token = "test-token-abcdef0123456789"
    private val baseUrl = "https://cloud.example"

    private fun client(handler: (Request) -> Response): Pair<CloudArchiveClient, MutableList<Request>> {
        val requests = ArrayList<Request>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request
                handler(request)
            }
            .build()
        return CloudArchiveClient(http) to requests
    }

    private fun json(request: Request, code: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code in 200..299) "OK" else "Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private suspend fun expectApiError(block: suspend () -> Unit): CloudApiException {
        try {
            block()
        } catch (error: CloudApiException) {
            return error
        }
        throw AssertionError("Expected CloudApiException")
    }

    // ---------------------------------------------------------------------------------------------
    // URL handling
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `normalizeBaseUrl trims slashes and rejects invalid values`() {
        assertEquals("https://cloud.example", CloudUrls.normalizeBaseUrl("https://cloud.example/"))
        assertEquals("https://cloud.example", CloudUrls.normalizeBaseUrl("  https://cloud.example/// "))
        assertEquals("https://host.example/prefix", CloudUrls.normalizeBaseUrl("https://host.example/prefix/"))
        assertEquals("http://192.168.1.5:8787", CloudUrls.normalizeBaseUrl("http://192.168.1.5:8787"))
        assertEquals("https://host.example", CloudUrls.normalizeBaseUrl("https://host.example?x=1#frag"))
        assertNull(CloudUrls.normalizeBaseUrl(""))
        assertNull(CloudUrls.normalizeBaseUrl("   "))
        assertNull(CloudUrls.normalizeBaseUrl("not a url"))
        assertNull(CloudUrls.normalizeBaseUrl("ftp://host.example"))
        assertNull(CloudUrls.normalizeBaseUrl("https://user:pass@host.example"))
    }

    // ---------------------------------------------------------------------------------------------
    // JSON endpoints
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `health parses status without sending a bearer token`() = runBlocking {
        val (api, requests) = client { request ->
            json(request, 200, """{"status":"ok","db":"ok","version":"0.1.0"}""")
        }
        val health = api.health("$baseUrl/")
        assertEquals("ok", health.status)
        assertEquals("ok", health.db)
        assertEquals("0.1.0", health.version)
        val request = requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://cloud.example/health", request.url.toString())
        assertNull(request.header("Authorization"))
    }

    @Test
    fun `stats sends the bearer token and maps every section into the snapshot`() = runBlocking {
        val body = """
            {
              "updatedAt": 1700000000000,
              "artists": {"total": 12, "followed": 3, "saved": 4, "metadataDone": 9, "metadataPending": 2,
                          "metadataError": 1, "verified": 5, "autoVerified": 3, "needsReview": 1, "unverified": 3},
              "albums": {"total": 30},
              "tracks": {"total": 300, "withAudio": 120, "queued": 5, "downloading": 2, "failed": 3,
                         "needsSource": 40, "noAudio": 130},
              "audio": {"bytes": 123456789},
              "archive": {"completionPercent": 42.5, "metadataPercent": 80.0},
              "jobs": {"queued": 5, "running": 2, "done": 120, "failed": 3, "needsSource": 40}
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val stats = api.stats(baseUrl, token)
        val request = requests.single()
        assertEquals("https://cloud.example/v1/stats", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        assertEquals(request.header("Authorization"), "Bearer $token")

        val snap = stats.toSnapshot()
        assertEquals(1_700_000_000_000L, snap.updatedAt)
        assertEquals(12, snap.artistsTotal)
        assertEquals(9, snap.artistsMetadataDone)
        assertEquals(30, snap.albumsTotal)
        assertEquals(300, snap.tracksTotal)
        assertEquals(120, snap.tracksWithAudio)
        assertEquals(5, snap.tracksQueued)
        assertEquals(2, snap.tracksDownloading)
        assertEquals(3, snap.tracksFailed)
        assertEquals(40, snap.tracksNeedsSource)
        assertEquals(130, snap.tracksNoAudio)
        assertEquals(123_456_789L, snap.audioBytes)
        assertEquals(42.5, snap.completionPercent, 0.0001)
        assertEquals(80.0, snap.metadataPercent, 0.0001)
        assertEquals(5, snap.jobsQueued)
        assertEquals(2, snap.jobsRunning)
        assertEquals(120, snap.jobsDone)
        assertEquals(3, snap.jobsFailed)
        assertEquals(40, snap.jobsNeedsSource)
        assertEquals(40.0, snap.audioPercent, 0.0001)
        assertFalse(snap.isEmpty)
    }

    @Test
    fun `stats tolerates missing sections and integer percentages`() = runBlocking {
        val (api, _) = client { request ->
            json(request, 200, """{"updatedAt":5,"tracks":{"total":4,"withAudio":1},"archive":{"completionPercent":0,"metadataPercent":50}}""")
        }
        val snap = api.stats(baseUrl, token).toSnapshot()
        assertEquals(0, snap.artistsTotal)
        assertEquals(1, snap.tracksWithAudio)
        assertEquals(0.0, snap.completionPercent, 0.0001)
        assertEquals(50.0, snap.metadataPercent, 0.0001)
        assertEquals(25.0, snap.audioPercent, 0.0001)
    }

    @Test
    fun `archive tracks sends pagination params and parses items with stream URLs`() = runBlocking {
        val body = """
            {
              "items": [
                {"_id":"tr-0123456789abcdef","artistId":"ar-aaaaaaaaaaaaaaaa","albumId":"al-bbbbbbbbbbbbbbbb",
                 "title":"Leave No Trace","artists":["Anathema"],"durationMs":300000,"trackNumber":1,
                 "discNumber":1,"explicit":false,"isrc":"GBAAA0000001",
                 "audio":{"status":"available","provider":"internet_archive","sizeBytes":5000000,
                          "contentType":"audio/mpeg","bitrateKbps":192,"streamUrl":"/v1/tracks/tr-0123456789abcdef/audio"},
                 "license":"CC BY 4.0","updatedAt":1700000000123},
                {"_id":"tr-ffffffffffffffff","artistId":"ar-aaaaaaaaaaaaaaaa","albumId":"al-bbbbbbbbbbbbbbbb",
                 "title":"Empty","artists":["Anathema"],"durationMs":250000,"audio":{"status":"needs_source"},
                 "updatedAt":1700000000456}
              ],
              "nextCursor": "1700000000456:tr-ffffffffffffffff",
              "serverTime": 1700000100000
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val page = api.archiveTracks(baseUrl, token, since = 0L, limit = 200, cursor = null)
        val request = requests.single()
        assertEquals("https://cloud.example/v1/archive/tracks?limit=200", request.url.toString())
        assertEquals("200", request.url.queryParameter("limit"))
        assertNull(request.url.queryParameter("since"))
        assertNull(request.url.queryParameter("cursor"))
        assertEquals("Bearer $token", request.header("Authorization"))

        assertEquals("1700000000456:tr-ffffffffffffffff", page.nextCursor)
        assertEquals(1_700_000_100_000L, page.serverTime)
        assertEquals(2, page.items.size)
        val first = page.items[0]
        assertEquals("tr-0123456789abcdef", first.id)
        assertEquals("Leave No Trace", first.title)
        assertEquals(listOf("Anathema"), first.artists)
        assertEquals(300_000L, first.durationMs)
        assertEquals("GBAAA0000001", first.isrc)
        assertEquals("available", first.audioStatus)
        assertTrue(first.hasCloudAudio)
        assertEquals("/v1/tracks/tr-0123456789abcdef/audio", first.audio?.streamUrl)
        assertEquals("CC BY 4.0", first.license)
        assertEquals(1_700_000_000_123L, first.updatedAt)
        val second = page.items[1]
        assertEquals("needs_source", second.audioStatus)
        assertFalse(second.hasCloudAudio)
    }

    @Test
    fun `track detail parses album title, attribution and audio availability`() = runBlocking {
        val body = """
            {"_id":"tr-0123456789abcdef","artistId":"ar-aaaaaaaaaaaaaaaa","albumId":"al-bbbbbbbbbbbbbbbb",
             "albumTitle":"Makena","title":"In June","artists":["No Clear Mind"],"durationMs":210000,
             "trackNumber":3,"discNumber":1,"explicit":true,"isrc":"ABC123",
             "audio":{"status":"available","streamUrl":"/v1/tracks/tr-0123456789abcdef/audio"},
             "license":"CC BY 4.0","attribution":"Muify Cloud archive","updatedAt":1700000000123}
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val dto = api.track(baseUrl, token, "tr-0123456789abcdef")
        val request = requests.single()
        assertEquals("https://cloud.example/v1/tracks/tr-0123456789abcdef", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        assertEquals("Makena", dto.albumTitle)
        assertEquals("Muify Cloud archive", dto.attribution)
        assertEquals("In June", dto.title)
        assertTrue(dto.hasCloudAudio)
    }

    @Test
    fun `archive pages pass since and cursor as query parameters`() = runBlocking {
        val (api, requests) = client { request ->
            json(
                request,
                200,
                """{"items":[{"_id":"ar-1111111111111111","name":"Anathema","genres":["doom metal"],
                    "stats":{"trackCount":3},"updatedAt":77}],"nextCursor":null,"serverTime":99}""",
            )
        }
        val page = api.archiveArtists(baseUrl, token, since = 1_000L, limit = 50, cursor = "abc:def")
        val request = requests.single()
        assertEquals(
            "https://cloud.example/v1/archive/artists?since=1000&limit=50&cursor=abc%3Adef",
            request.url.toString(),
        )
        assertEquals("1000", request.url.queryParameter("since"))
        assertEquals("50", request.url.queryParameter("limit"))
        assertEquals("abc:def", request.url.queryParameter("cursor"))
        val artist = page.items.single()
        assertEquals("ar-1111111111111111", artist.id)
        assertEquals("Anathema", artist.name)
        assertEquals(listOf("doom metal"), artist.genres)
        assertEquals(3, artist.stats?.trackCount)
        assertNull(page.nextCursor)
    }

    @Test
    fun `archive albums parses album docs`() = runBlocking {
        val (api, requests) = client { request ->
            json(
                request,
                200,
                """{"items":[{"_id":"al-2222222222222222","artistId":"ar-1111111111111111","title":"Alternative 4",
                    "releaseDate":"1998-05-21","year":1998,"albumType":"album","coverUrl":"https://img/c.jpg",
                    "trackCount":10,"label":"Peaceville","genres":["doom metal"],"updatedAt":55}],
                    "nextCursor":"55:al-2222222222222222","serverTime":56}""",
            )
        }
        val page = api.archiveAlbums(baseUrl, token)
        assertEquals("https://cloud.example/v1/archive/albums?limit=200", requests.single().url.toString())
        val album = page.items.single()
        assertEquals("al-2222222222222222", album.id)
        assertEquals("Alternative 4", album.title)
        assertEquals(1998, album.year)
        assertEquals("https://img/c.jpg", album.coverUrl)
        assertEquals(10, album.trackCount)
        assertEquals("55:al-2222222222222222", page.nextCursor)
    }

    @Test
    fun `archive manifests parse whole-number decimals for long numeric fields`() = runBlocking {
        val bodies = mapOf(
            "/v1/archive/artists" to """{"items":[{"_id":"ar-1","name":"Auri","updatedAt":1798485351222.0,
                "stats":{"albumCount":1,"trackCount":2,"audioAvailable":0,"audioQueued":0,
                "audioMissing":2,"audioFailed":0}}],"nextCursor":null,"serverTime":1798490751714.0}""",
            "/v1/archive/albums" to """{"items":[{"_id":"al-1","artistId":"ar-1","title":"Auri",
                "updatedAt":55.0}],"nextCursor":null,"serverTime":56.0}""",
            "/v1/archive/tracks" to """{"items":[{"_id":"tr-1","artistId":"ar-1","albumId":"al-1",
                "title":"The Space Between","artists":["Auri"],"durationMs":210000.0,"updatedAt":500.0,
                "audio":{"status":"available","sizeBytes":2048.0,
                "streamUrl":"/v1/tracks/tr-1/audio"}}],"nextCursor":null,"serverTime":501.0}""",
        )
        val (api, _) = client { request -> json(request, 200, bodies.getValue(request.url.encodedPath)) }
        val artists = api.archiveArtists(baseUrl, token)
        assertEquals(1_798_485_351_222L, artists.items.single().updatedAt)
        assertEquals(1_798_490_751_714L, artists.serverTime)
        val albums = api.archiveAlbums(baseUrl, token)
        assertEquals(55L, albums.items.single().updatedAt)
        assertEquals(56L, albums.serverTime)
        val tracks = api.archiveTracks(baseUrl, token)
        val track = tracks.items.single()
        assertEquals(210_000L, track.durationMs)
        assertEquals(500L, track.updatedAt)
        assertEquals(2048L, track.audio?.sizeBytes)
        assertEquals(501L, tracks.serverTime)
    }

    @Test
    fun `enqueue posts to the artist enqueue endpoint`() = runBlocking {
        val (api, requests) = client { request ->
            json(request, 200, """{"queued":4,"alreadyQueued":2,"alreadyAvailable":10,"total":16}""")
        }
        val result = api.enqueueArtist(baseUrl, token, "ar-0123456789abcdef")
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://cloud.example/v1/artists/ar-0123456789abcdef/enqueue", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        assertEquals(4, result.queued)
        assertEquals(2, result.alreadyQueued)
        assertEquals(10, result.alreadyAvailable)
        assertEquals(16, result.total)
    }

    @Test
    fun `importSpotify posts artist names and parses the queued total`() = runBlocking {
        val (api, requests) = client { request ->
            json(request, 200, """{"created":1,"updated":2,"total":3}""")
        }
        val result = api.importSpotify(baseUrl, token, playlist = listOf("Anathema", "Opeth"), requested = true)
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://cloud.example/v1/import/spotify", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        val buffer = okio.Buffer()
        request.body!!.writeTo(buffer)
        val body = buffer.readUtf8()
        assertTrue(body.contains("\"playlist\":[\"Anathema\",\"Opeth\"]"))
        assertTrue(body.contains("\"followed\":[]"))
        assertTrue(body.contains("\"saved\":[]"))
        assertTrue(body.contains("\"requested\":true"))
        assertEquals(1, result.created)
        assertEquals(2, result.updated)
        assertEquals(3, result.total)
    }

    @Test
    fun `requestDownload posts the priority request and parses the result`() = runBlocking {
        val (api, requests) = client { request ->
            json(
                request,
                200,
                """{"requestId":"req-1","kind":"track","queued":1,"alreadyQueued":0,"alreadyAvailable":0,
                    "trackIds":["tr-1"],"artistId":"ar-1","albumId":"al-1","trackId":"tr-1"}""",
            )
        }
        val result = api.requestDownload(
            baseUrl,
            token,
            "track",
            artist = "Anathema",
            album = "Judgement",
            title = "Deep",
            trackId = "tr-1",
        )
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://cloud.example/v1/requests", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        val buffer = okio.Buffer()
        request.body!!.writeTo(buffer)
        val body = buffer.readUtf8()
        assertTrue(body.contains("\"kind\":\"track\""))
        assertTrue(body.contains("\"artist\":\"Anathema\""))
        assertTrue(body.contains("\"album\":\"Judgement\""))
        assertTrue(body.contains("\"title\":\"Deep\""))
        assertTrue(body.contains("\"trackId\":\"tr-1\""))
        assertEquals("req-1", result.requestId)
        assertEquals(1, result.queued)
        assertEquals(listOf("tr-1"), result.trackIds)
    }

    // ---------------------------------------------------------------------------------------------
    // Batch track status
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `fetchTrackStatuses posts the id batch and parses found and unknown items`() = runBlocking {
        val body = """
            {
              "items": [
                {"id":"tr-0123456789abcdef","found":true,"audioStatus":"available","audioAvailable":true,
                 "streamUrl":"/v1/tracks/tr-0123456789abcdef/audio",
                 "audioSha256":"a1b2c3d4e5f60718293a4b5c6d7e8f901a2b3c4d5e6f708192a3b4c5d6e7f8091",
                 "audioSizeBytes":23870762,"audioContentType":"audio/flac",
                 "audioDownloadedAt":1735299000000,"updatedAt":1735300000000},
                {"id":"tr-ffffffffffffffff","found":false}
              ],
              "serverTime": 1735300000000
            }
        """.trimIndent()
        val (api, requests) = client { request -> json(request, 200, body) }
        val response = api.fetchTrackStatuses(
            baseUrl,
            token,
            listOf("tr-0123456789abcdef", "tr-ffffffffffffffff"),
        )
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://cloud.example/v1/tracks/status", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
        assertEquals("application/json; charset=utf-8", request.body?.contentType().toString())
        val buffer = okio.Buffer()
        request.body!!.writeTo(buffer)
        assertEquals("""{"ids":["tr-0123456789abcdef","tr-ffffffffffffffff"]}""", buffer.readUtf8())

        assertEquals(1_735_300_000_000L, response.serverTime)
        assertEquals(2, response.items.size)
        val found = response.items[0]
        assertEquals("tr-0123456789abcdef", found.id)
        assertTrue(found.found)
        assertEquals("available", found.audioStatus)
        assertTrue(found.audioAvailable)
        assertEquals("/v1/tracks/tr-0123456789abcdef/audio", found.streamUrl)
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f901a2b3c4d5e6f708192a3b4c5d6e7f8091", found.audioSha256)
        assertEquals(23_870_762L, found.audioSizeBytes)
        assertEquals("audio/flac", found.audioContentType)
        assertEquals(1_735_299_000_000L, found.audioDownloadedAt)
        assertEquals(1_735_300_000_000L, found.updatedAt)

        val missing = response.items[1]
        assertEquals("tr-ffffffffffffffff", missing.id)
        assertFalse(missing.found)
        assertEquals("none", missing.audioStatus)
        assertFalse(missing.audioAvailable)
        assertNull(missing.streamUrl)
        assertNull(missing.audioSha256)
        assertEquals(0L, missing.audioSizeBytes)
        assertNull(missing.audioContentType)
        assertNull(missing.audioDownloadedAt)
        assertEquals(0L, missing.updatedAt)
    }

    @Test
    fun `fetchTrackStatuses parses unavailable audio with nullable revision fields`() = runBlocking {
        val body = """
            {"items":[
              {"id":"tr-aaaaaaaaaaaaaaaa","found":true,"audioStatus":"queued","audioAvailable":false,
               "streamUrl":null,"audioSha256":null,"audioSizeBytes":0,"audioContentType":null,
               "audioDownloadedAt":null,"updatedAt":1735300000123}
            ],"serverTime":1735300000456}
        """.trimIndent()
        val (api, _) = client { request -> json(request, 200, body) }
        val item = api.fetchTrackStatuses(baseUrl, token, listOf("tr-aaaaaaaaaaaaaaaa")).items.single()
        assertTrue(item.found)
        assertEquals("queued", item.audioStatus)
        assertFalse(item.audioAvailable)
        assertNull(item.streamUrl)
        assertNull(item.audioSha256)
        assertEquals(0L, item.audioSizeBytes)
        assertNull(item.audioContentType)
        assertNull(item.audioDownloadedAt)
        assertEquals(1_735_300_000_123L, item.updatedAt)
    }

    @Test
    fun `fetchTrackStatuses maps 401 and 500 to CloudApiException without leaking the token`() = runBlocking {
        val (unauthorizedApi, _) = client { request ->
            json(request, 401, """{"error":{"code":"unauthorized","message":"invalid token"}}""")
        }
        val unauthorized = expectApiError {
            unauthorizedApi.fetchTrackStatuses(baseUrl, token, listOf("tr-1"))
        }
        assertEquals(401, unauthorized.statusCode)
        assertEquals("unauthorized", unauthorized.errorCode)
        assertTrue(unauthorized.message!!.contains("token", ignoreCase = true))
        assertFalse(unauthorized.message!!.contains(token))

        val (serverErrorApi, _) = client { request ->
            json(request, 500, """{"error":{"code":"internal","message":"boom"}}""")
        }
        val serverError = expectApiError {
            serverErrorApi.fetchTrackStatuses(baseUrl, token, listOf("tr-1"))
        }
        assertEquals(500, serverError.statusCode)
        assertEquals("internal", serverError.errorCode)
        assertTrue(serverError.message!!.contains("HTTP 500"))
        assertFalse(serverError.message!!.contains(token))
    }

    // ---------------------------------------------------------------------------------------------
    // Errors
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `rejected token maps to a clean error without leaking the token`() = runBlocking {
        val (api, _) = client { request ->
            json(request, 401, """{"error":{"code":"unauthorized","message":"invalid token"}}""")
        }
        val error = expectApiError { api.stats(baseUrl, token) }
        assertEquals(401, error.statusCode)
        assertEquals("unauthorized", error.errorCode)
        assertTrue(error.message!!.contains("token", ignoreCase = true))
        assertFalse(error.message!!.contains(token))
    }

    @Test
    fun `server errors map to user-facing messages`() = runBlocking {
        val (api, _) = client { request ->
            json(request, 500, """{"error":{"code":"internal","message":"boom"}}""")
        }
        val error = expectApiError { api.stats(baseUrl, token) }
        assertEquals(500, error.statusCode)
        assertTrue(error.message!!.contains("HTTP 500"))
    }

    @Test
    fun `malformed json and invalid base URLs fail cleanly`() = runBlocking {
        val (api, _) = client { request -> json(request, 200, "<html>not json</html>") }
        val jsonError = expectApiError { api.stats(baseUrl, token) }
        assertEquals("bad_response", jsonError.errorCode)
        val urlError = expectApiError { api.stats("not a url", token) }
        assertEquals("invalid_url", urlError.errorCode)
    }

    // ---------------------------------------------------------------------------------------------
    // Audio download
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `downloadTrackAudio streams bytes to disk and reports content type`() = runBlocking {
        val bytes = ByteArray(4096) { it.toByte() }
        val (api, requests) = client { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "audio/mpeg")
                .body(bytes.toResponseBody("audio/mpeg".toMediaType()))
                .build()
        }
        val dest = File(tempFolder.root, "nested/audio.part")
        val download = api.downloadTrackAudio(baseUrl, token, "tr-0123456789abcdef", dest)
        assertEquals(4096L, download.bytesWritten)
        assertEquals("audio/mpeg", download.contentType)
        assertEquals(4096, dest.length())
        assertTrue(dest.readBytes().contentEquals(bytes))
        val request = requests.single()
        assertEquals("https://cloud.example/v1/tracks/tr-0123456789abcdef/audio", request.url.toString())
        assertEquals("Bearer $token", request.header("Authorization"))
    }

    @Test
    fun `downloadTrackAudio reports byte progress while streaming`() = runBlocking {
        val bytes = ByteArray(64 * 1024) { (it % 251).toByte() }
        val (api, _) = client { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "audio/mpeg")
                .body(bytes.toResponseBody("audio/mpeg".toMediaType()))
                .build()
        }
        val events = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, Long>>()
        val dest = File(tempFolder.root, "progress.part")
        api.downloadTrackAudio(
            baseUrl,
            token,
            "tr-0123456789abcdef",
            dest,
            onProgress = { downloaded, total -> events += downloaded to total },
        )
        assertEquals(bytes.size.toLong(), dest.length())
        assertTrue(events.isNotEmpty())
        assertEquals(0L to bytes.size.toLong(), events.first())
        assertEquals(bytes.size.toLong() to bytes.size.toLong(), events.last())
        assertTrue(events.zipWithNext().all { (a, b) -> b.first >= a.first })
    }

    @Test
    fun `downloadTrackAudio 404 deletes the partial file and reports unavailable audio`() = runBlocking {
        val (api, _) = client { request ->
            json(request, 404, """{"error":{"code":"not_found","message":"no audio"}}""")
        }
        val dest = File(tempFolder.root, "audio.part")
        val error = expectApiError { api.downloadTrackAudio(baseUrl, token, "tr-0123456789abcdef", dest) }
        assertEquals(404, error.statusCode)
        assertTrue(error.message!!.contains("isn't available", ignoreCase = true))
        assertFalse(dest.exists())
    }

    @Test
    fun `downloadTrackAudio rejects files above the size cap and deletes them`() = runBlocking {
        val bytes = ByteArray(2048) { 1 }
        val (api, _) = client { request ->
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "audio/mpeg")
                .body(bytes.toResponseBody("audio/mpeg".toMediaType()))
                .build()
        }
        val dest = File(tempFolder.root, "too-big.part")
        val error = expectApiError {
            api.downloadTrackAudio(baseUrl, token, "tr-0123456789abcdef", dest, maxBytes = 1024)
        }
        assertEquals("too_large", error.errorCode)
        assertFalse(dest.exists())
    }

    @Test
    fun `network failure maps to a friendly error and removes the file`() = runBlocking {
        val http = OkHttpClient.Builder()
            .addInterceptor { throw java.io.IOException("connection reset") }
            .build()
        val api = CloudArchiveClient(http)
        val dest = File(tempFolder.root, "network.part")
        val error = expectApiError { api.downloadTrackAudio(baseUrl, token, "tr-x", dest) }
        assertEquals("network", error.errorCode)
        assertNull(error.statusCode)
        assertFalse(dest.exists())
        assertNotNull(error.message)
    }
}
