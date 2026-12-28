package com.muify.app.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Process-wide LRU write-through cache for streamed cloud audio
 * (`cacheDir/cloud-stream-cache`, 512 MiB). Local library files never enter this cache; only
 * cloud HTTP responses fetched through [CloudStreamDataSourceFactory] are stored here, keyed by
 * `cloud:<cloudTrackId>:<revision>` so replays of recently streamed tracks are instant and an
 * updated audio revision gets a fresh key.
 *
 * SimpleCache allows a single open instance per directory per process, hence the singleton.
 */
@UnstableApi
object CloudStreamCache {
    const val MAX_BYTES = 512L * 1024 * 1024
    private const val DIRECTORY_NAME = "cloud-stream-cache"

    @Volatile
    private var instance: SimpleCache? = null

    /**
     * Main-thread detector, injectable so plain JVM tests can exercise the guard without an
     * Android Looper. Production checks the Android main looper.
     */
    @Volatile
    internal var isMainThread: () -> Boolean = {
        val looper = Looper.myLooper()
        looper != null && looper == Looper.getMainLooper()
    }

    /**
     * Returns the process-wide stream cache, creating it on first use. Must run off the main
     * thread: the SimpleCache constructor blocks its caller while the cache directory/index and
     * database are opened. Callers are ExoPlayer's loader thread and the prefetch IO job; the
     * guard runs before the loaded-cache fast path so a main-thread call is always rejected.
     */
    fun get(context: Context): SimpleCache = onBackgroundThread("get") { getOrCreate(context) }

    /**
     * Runs [block] off the main thread. Exposed internally so the guard can be tested without a
     * real Android Context; [get] uses it before any cache directory/database work.
     */
    internal fun <T> onBackgroundThread(operation: String, block: () -> T): T {
        requireBackgroundThread(operation)
        return block()
    }

    private fun getOrCreate(context: Context): SimpleCache {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val appContext = context.applicationContext
            val cache = SimpleCache(
                File(appContext.cacheDir, DIRECTORY_NAME),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(appContext),
            )
            instance = cache
            return cache
        }
    }

    /**
     * Removes every cached stream resource. Must run off the main thread (it touches the cache
     * index); playback keeps running from the network for any evicted resource. The thread guard
     * runs before any cache lookup or directory check. If this process has not loaded the cache
     * yet (for example right after a restart), an existing on-disk cache directory is opened so
     * previously streamed audio is actually cleared.
     */
    fun clear(context: Context) {
        clearWith(
            loaded = { instance },
            cacheDirExists = { hasCacheDir(context) },
            open = { getOrCreate(context) },
        )
    }

    /**
     * Bytes currently held in the stream cache (an O(1) counter read, no disk walk). Must run off
     * the main thread. Returns 0 without opening the cache when no cache directory exists on
     * disk; after a restart with an existing cache directory it opens the cache so the size is
     * accurate instead of reporting 0.
     */
    fun sizeBytes(context: Context): Long = sizeWith(
        loaded = { instance },
        cacheDirExists = { hasCacheDir(context) },
        open = { getOrCreate(context) },
    )

    /**
     * Resolves the cache for [operation] off the main thread: the process-wide [loaded] instance,
     * otherwise [open] an on-disk cache only when [cacheDirExists] reports one exists. All
     * lookups are lazy so the main-thread guard rejects the call before touching the context,
     * directory or cache. Exposed internally so JVM tests can cover the post-restart (unloaded)
     * and no-directory fast paths with fakes.
     */
    internal fun <T> withCache(
        operation: String,
        loaded: () -> Cache?,
        cacheDirExists: () -> Boolean,
        open: () -> Cache,
        block: (Cache?) -> T,
    ): T = onBackgroundThread(operation) {
        val cache = loaded() ?: if (cacheDirExists()) open() else null
        block(cache)
    }

    /** Clears the resolved cache off the main thread; a missing cache is a no-op after the guard. */
    internal fun clearWith(
        loaded: () -> Cache?,
        cacheDirExists: () -> Boolean,
        open: () -> Cache,
    ) {
        withCache("clear", loaded, cacheDirExists, open) { cache ->
            if (cache != null) clearCache(cache)
        }
    }

    /** Reads the resolved cache space off the main thread; a missing cache reports 0. */
    internal fun sizeWith(
        loaded: () -> Cache?,
        cacheDirExists: () -> Boolean,
        open: () -> Cache,
    ): Long = withCache("sizeBytes", loaded, cacheDirExists, open) { cache ->
        if (cache == null) 0L else cacheSizeBytes(cache)
    }

    private fun hasCacheDir(context: Context): Boolean =
        File(context.applicationContext.cacheDir, DIRECTORY_NAME).exists()

    internal fun clearCache(cache: Cache) {
        for (key in cache.keys.toList()) {
            cache.removeResource(key)
        }
    }

    internal fun cacheSizeBytes(cache: Cache): Long = cache.cacheSpace

    private fun requireBackgroundThread(operation: String) {
        check(!isMainThread()) {
            "CloudStreamCache.$operation must not run on the main thread"
        }
    }
}
