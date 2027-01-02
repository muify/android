package com.muify.app.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Data source factory for ExoPlayer that streams cloud audio through an authenticated,
 * caching OkHttp pipeline while keeping local files uncached.
 *
 * The returned [DefaultDataSource] routes:
 *  - `http`/`https` -> `CacheDataSource` keyed by each MediaItem's custom cache key, reading
 *    through [CloudStreamCache] and fetching via [OkHttpDataSource] with the current Bearer token;
 *  - `file`/`content`/other local schemes -> the stock local data sources directly, so local
 *    library files are never copied into the stream cache.
 *
 * The token is read through [tokenProvider] every time a data source is created, so token changes
 * apply to the next load without restarting the player. OkHttp keeps default redirect handling:
 * 307/308 responses (e.g. to a presigned S3 URL) are followed, and OkHttp drops the Authorization
 * header on cross-host redirects while preserving `Range`.
 */
@UnstableApi
class CloudStreamDataSourceFactory(
    private val context: Context,
    private val tokenProvider: () -> String,
    private val cacheProvider: () -> SimpleCache,
    private val httpClient: OkHttpClient = sharedHttpClient(),
) : DataSource.Factory {

    override fun createDataSource(): DataSource {
        val upstream = OkHttpDataSource.Factory(httpClient)
            .setDefaultRequestProperties(requestHeaders(tokenProvider()))
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(cacheProvider())
            .setUpstreamDataSourceFactory(upstream)
            // A broken/locked cache (e.g. low disk) must never stop playback; fall back to network.
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultDataSource.Factory(context, cacheDataSourceFactory).createDataSource()
    }

    companion object {
        @Volatile
        private var sharedClient: OkHttpClient? = null

        /**
         * Headers for a stream request: `Accept-Encoding: identity` keeps byte offsets/Range
         * requests aligned with the cache when a proxy would otherwise compress responses;
         * Authorization is sent only when the token is non-blank.
         */
        internal fun requestHeaders(token: String): Map<String, String> {
            val trimmed = token.trim()
            val headers = LinkedHashMap<String, String>(2)
            headers["Accept-Encoding"] = "identity"
            if (trimmed.isNotEmpty()) headers["Authorization"] = "Bearer $trimmed"
            return headers
        }

        /**
         * Derives a streaming client from the app's shared [base] OkHttpClient so API calls and
         * audio streams reuse one connection pool and dispatcher (avoiding duplicate TLS
         * handshakes and idle threads).
         */
        internal fun deriveClient(base: OkHttpClient): OkHttpClient =
            base.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

        /**
         * Fallback process-wide client for callers without a shared app client (e.g. unit tests).
         */
        internal fun sharedHttpClient(): OkHttpClient {
            sharedClient?.let { return it }
            synchronized(this) {
                sharedClient?.let { return it }
                val client = deriveClient(OkHttpClient())
                sharedClient = client
                return client
            }
        }
    }
}
