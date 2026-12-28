package com.muify.app.playback

import androidx.media3.common.util.UnstableApi
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Pins the redirect/auth/range behaviour our streaming data source relies on:
 *  - OkHttp follows 307 redirects (the cloud server may 307 to a presigned S3 URL).
 *  - Cross-host redirects drop `Authorization` (so the Bearer token never reaches S3, which
 *    would reject a request carrying both its presigned query auth and our header).
 *  - Same-host redirects keep `Authorization`.
 *  - The `Range` header survives redirects so seeks keep working directly against S3.
 */
@UnstableApi
class CloudStreamRedirectTest {
    private val servers = mutableListOf<HttpServer>()

    @After
    fun tearDown() {
        servers.forEach { runCatching { it.stop(0) } }
        servers.clear()
    }

    private data class SeenRequest(
        val path: String,
        val authorization: String?,
        val range: String?,
        val acceptEncoding: String?,
    )

    private fun record(exchange: HttpExchange): SeenRequest = SeenRequest(
        path = exchange.requestURI.path,
        authorization = exchange.requestHeaders.getFirst("Authorization"),
        range = exchange.requestHeaders.getFirst("Range"),
        acceptEncoding = exchange.requestHeaders.getFirst("Accept-Encoding"),
    )

    private fun startServer(host: String, handler: (HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress(host, 0), 0)
        server.createContext("/") { exchange ->
            try {
                handler(exchange)
            } finally {
                exchange.close()
            }
        }
        server.start()
        servers += server
        return server
    }

    private fun streamRequest(url: String, token: String, range: String? = "bytes=10-19"): Request {
        val builder = Request.Builder().url(url)
        if (range != null) builder.header("Range", range)
        CloudStreamDataSourceFactory.requestHeaders(token).forEach { (name, value) ->
            builder.header(name, value)
        }
        return builder.build()
    }

    @Test
    fun crossHostRedirectStripsAuthorizationAndPreservesRange() {
        val content = ByteArray(100) { it.toByte() }
        val targetSeen = CopyOnWriteArrayList<SeenRequest>()
        val target = startServer("localhost") { exchange ->
            targetSeen += record(exchange)
            exchange.responseHeaders.add("Content-Type", "audio/mpeg")
            exchange.responseHeaders.add("Accept-Ranges", "bytes")
            exchange.responseHeaders.add("Content-Range", "bytes 10-19/100")
            exchange.sendResponseHeaders(206, 10)
            exchange.responseBody.use { it.write(content, 10, 10) }
        }
        val targetPort = target.address.port

        val redirectSeen = CopyOnWriteArrayList<SeenRequest>()
        val redirect = startServer("127.0.0.1") { exchange ->
            redirectSeen += record(exchange)
            exchange.responseHeaders.add("Location", "http://localhost:$targetPort/v1/tracks/tr-1/audio")
            exchange.sendResponseHeaders(307, -1)
        }

        val client = CloudStreamDataSourceFactory.sharedHttpClient()
        val request = streamRequest(
            "http://127.0.0.1:${redirect.address.port}/v1/tracks/tr-1/audio",
            token = "secret-token",
        )
        client.newCall(request).execute().use { response ->
            assertEquals(206, response.code)
            assertEquals("localhost", response.request.url.host)
            assertEquals(targetPort, response.request.url.port)
            assertArrayEquals(content.copyOfRange(10, 20), response.body!!.bytes())
        }

        assertEquals(1, redirectSeen.size)
        assertEquals("Bearer secret-token", redirectSeen[0].authorization)
        assertEquals("bytes=10-19", redirectSeen[0].range)
        assertEquals("identity", redirectSeen[0].acceptEncoding)

        assertEquals(1, targetSeen.size)
        assertNull("Authorization must be stripped on cross-host redirect", targetSeen[0].authorization)
        assertEquals("bytes=10-19", targetSeen[0].range)
        assertEquals("identity", targetSeen[0].acceptEncoding)
    }

    @Test
    fun sameHostRedirectKeepsAuthorizationAndRange() {
        val content = ByteArray(100) { it.toByte() }
        val seen = CopyOnWriteArrayList<SeenRequest>()
        var port = 0
        val server = startServer("127.0.0.1") { exchange ->
            seen += record(exchange)
            when (exchange.requestURI.path) {
                "/start" -> {
                    exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/final")
                    exchange.sendResponseHeaders(307, -1)
                }
                "/final" -> {
                    exchange.responseHeaders.add("Content-Type", "audio/mpeg")
                    exchange.responseHeaders.add("Content-Range", "bytes 10-19/100")
                    exchange.sendResponseHeaders(206, 10)
                    exchange.responseBody.use { it.write(content, 10, 10) }
                }
                else -> {
                    exchange.sendResponseHeaders(404, -1)
                }
            }
        }
        port = server.address.port

        val client = CloudStreamDataSourceFactory.sharedHttpClient()
        val request = streamRequest(
            "http://127.0.0.1:$port/start",
            token = "secret-token",
        )
        client.newCall(request).execute().use { response ->
            assertEquals(206, response.code)
            assertEquals(port, response.request.url.port)
            assertEquals("/final", response.request.url.encodedPath)
            assertArrayEquals(content.copyOfRange(10, 20), response.body!!.bytes())
        }

        assertEquals(2, seen.size)
        assertEquals("/start", seen[0].path)
        assertEquals("/final", seen[1].path)
        for (requestSeen in seen) {
            assertEquals("Bearer secret-token", requestSeen.authorization)
            assertEquals("bytes=10-19", requestSeen.range)
        }
    }

    @Test
    fun requestHeadersInjectsBearerOnlyForNonBlankToken() {
        assertEquals(
            mapOf(
                "Accept-Encoding" to "identity",
                "Authorization" to "Bearer secret-token",
            ),
            CloudStreamDataSourceFactory.requestHeaders("secret-token"),
        )
        assertEquals(
            mapOf(
                "Accept-Encoding" to "identity",
                "Authorization" to "Bearer trimmed",
            ),
            CloudStreamDataSourceFactory.requestHeaders("  trimmed  "),
        )
        assertEquals(
            mapOf("Accept-Encoding" to "identity"),
            CloudStreamDataSourceFactory.requestHeaders(""),
        )
        assertEquals(
            mapOf("Accept-Encoding" to "identity"),
            CloudStreamDataSourceFactory.requestHeaders("   "),
        )
    }

    @Test
    fun defaultClientFollowsRedirectsAndUsesStreamingTimeouts() {
        val client = CloudStreamDataSourceFactory.sharedHttpClient()
        assertTrue(client.followRedirects)
        assertTrue(client.followSslRedirects)
        assertTrue(client.retryOnConnectionFailure)
        assertEquals(0, client.callTimeoutMillis)
        assertTrue(client.connectTimeoutMillis > 0)
        assertTrue(client.readTimeoutMillis >= 15_000)
    }

    @Test
    fun defaultHttpClientIsSharedAcrossCalls() {
        val first = CloudStreamDataSourceFactory.sharedHttpClient()
        val second = CloudStreamDataSourceFactory.sharedHttpClient()
        assertTrue("expected one shared OkHttpClient", first === second)
    }
}
