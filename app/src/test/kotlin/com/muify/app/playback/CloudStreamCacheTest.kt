package com.muify.app.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.NavigableSet
import java.util.TreeSet

@UnstableApi
class CloudStreamCacheTest {
    private val productionMainThreadCheck = CloudStreamCache.isMainThread

    @Before
    fun runAsBackgroundThread() {
        CloudStreamCache.isMainThread = { false }
    }

    @After
    fun restoreMainThreadCheck() {
        CloudStreamCache.isMainThread = productionMainThreadCheck
    }

    @Test
    fun clearCacheRemovesEveryKey() {
        val cache = FakeCache()
        cache.keys.addAll(listOf("cloud:tr-1:rev1", "cloud:tr-2:rev2"))
        CloudStreamCache.clearCache(cache)
        assertTrue(cache.keys.isEmpty())
        assertEquals(listOf("cloud:tr-1:rev1", "cloud:tr-2:rev2"), cache.removed)
    }

    @Test
    fun clearCacheOnEmptyCacheDoesNothing() {
        val cache = FakeCache()
        CloudStreamCache.clearCache(cache)
        assertTrue(cache.removed.isEmpty())
    }

    @Test
    fun cacheSizeBytesReportsCacheSpace() {
        val cache = FakeCache().apply { space = 4096L }
        assertEquals(4096L, CloudStreamCache.cacheSizeBytes(cache))
    }

    @Test
    fun maxCacheBytesIs512MiB() {
        assertEquals(512L * 1024 * 1024, CloudStreamCache.MAX_BYTES)
    }

    @Test
    fun unloadedCacheWithNoDirectoryReportsZeroWithoutOpeningTheCache() {
        var opened = false
        val size = CloudStreamCache.sizeWith(
            loaded = { null },
            cacheDirExists = { false },
            open = {
                opened = true
                error("cache must not open when no cache directory exists")
            },
        )
        assertEquals(0L, size)
        assertFalse(opened)
    }

    @Test
    fun clearingAnUnloadedCacheWithNoDirectoryIsANoOp() {
        var opened = false
        CloudStreamCache.clearWith(
            loaded = { null },
            cacheDirExists = { false },
            open = {
                opened = true
                error("cache must not open when no cache directory exists")
            },
        )
        assertFalse(opened)
    }

    @Test
    fun loadedCacheIsUsedWithoutDirectoryLookupOrOpening() {
        val cache = FakeCache().apply {
            keys.add("cloud:tr-1:rev1")
            space = 2048L
        }
        var lookedUpDir = false
        val size = CloudStreamCache.sizeWith(
            loaded = { cache },
            cacheDirExists = {
                lookedUpDir = true
                error("loaded cache must be used directly")
            },
            open = { error("loaded cache must be used directly") },
        )
        CloudStreamCache.clearWith(
            loaded = { cache },
            cacheDirExists = {
                lookedUpDir = true
                error("loaded cache must be used directly")
            },
            open = { error("loaded cache must be used directly") },
        )
        assertEquals(2048L, size)
        assertEquals(listOf("cloud:tr-1:rev1"), cache.removed)
        assertFalse(lookedUpDir)
    }

    @Test
    fun existingCacheOnDiskIsOpenedAfterRestartWhenInstanceIsNull() {
        // Fresh process after restart: the process-wide instance is null, but the cache directory
        // from a previous run exists on disk and holds streamed audio.
        val cache = FakeCache().apply {
            keys.addAll(listOf("cloud:tr-1:rev1", "cloud:tr-2:rev2"))
            space = 32_768L
        }
        var openCalls = 0
        val size = CloudStreamCache.sizeWith(
            loaded = { null },
            cacheDirExists = { true },
            open = {
                openCalls++
                cache
            },
        )
        assertEquals(32_768L, size)
        assertEquals(1, openCalls)

        CloudStreamCache.clearWith(
            loaded = { null },
            cacheDirExists = { true },
            open = {
                openCalls++
                cache
            },
        )
        assertEquals(2, openCalls)
        assertEquals(listOf("cloud:tr-1:rev1", "cloud:tr-2:rev2"), cache.removed)
        assertTrue(cache.keys.isEmpty())
    }

    @Test
    fun mainThreadGuardRunsBeforeAnyCacheResolutionWork() {
        CloudStreamCache.isMainThread = { true }
        var loadedCalled = false
        var dirCalled = false
        var opened = false
        assertThrows(IllegalStateException::class.java) {
            CloudStreamCache.clearWith(
                loaded = { loadedCalled = true; null },
                cacheDirExists = { dirCalled = true; true },
                open = { opened = true; FakeCache() },
            )
        }
        assertThrows(IllegalStateException::class.java) {
            CloudStreamCache.sizeWith(
                loaded = { loadedCalled = true; null },
                cacheDirExists = { dirCalled = true; true },
                open = { opened = true; FakeCache() },
            )
        }
        assertFalse(loadedCalled)
        assertFalse(dirCalled)
        assertFalse(opened)
    }

    @Test
    fun getRejectsMainThreadBeforeOpeningTheCache() {
        CloudStreamCache.isMainThread = { true }
        var opened = false
        assertThrows(IllegalStateException::class.java) {
            CloudStreamCache.onBackgroundThread("get") {
                opened = true
                error("cache must not open on the main thread")
            }
        }
        assertFalse(opened)
    }

    @Test
    fun getGuardRunsBlockOnBackgroundThread() {
        var ran = false
        val value = CloudStreamCache.onBackgroundThread("get") {
            ran = true
            42
        }
        assertTrue(ran)
        assertEquals(42, value)
    }

    private class FakeCache : Cache {
        val keys = linkedSetOf<String>()
        val removed = mutableListOf<String>()
        var space = 0L

        override fun getUid(): Long = 1L

        override fun release() = Unit

        override fun addListener(key: String, listener: Cache.Listener): NavigableSet<CacheSpan> =
            TreeSet()

        override fun removeListener(key: String, listener: Cache.Listener) = Unit

        override fun getCachedSpans(key: String): NavigableSet<CacheSpan> = TreeSet()

        override fun getKeys(): Set<String> = keys.toSet()

        override fun getCacheSpace(): Long = space

        override fun startReadWrite(key: String, position: Long, length: Long): CacheSpan =
            throw UnsupportedOperationException()

        override fun startReadWriteNonBlocking(key: String, position: Long, length: Long): CacheSpan? =
            throw UnsupportedOperationException()

        override fun startFile(key: String, position: Long, length: Long): File =
            throw UnsupportedOperationException()

        override fun commitFile(file: File, length: Long) = Unit

        override fun releaseHoleSpan(holeSpan: CacheSpan) = Unit

        override fun removeResource(key: String) {
            removed += key
            keys.remove(key)
        }

        override fun removeSpan(span: CacheSpan) = Unit

        override fun isCached(key: String, position: Long, length: Long): Boolean = false

        override fun getCachedLength(key: String, position: Long, length: Long): Long = 0L

        override fun getCachedBytes(key: String, position: Long, length: Long): Long = 0L

        override fun applyContentMetadataMutations(key: String, mutations: ContentMetadataMutations) =
            Unit

        override fun getContentMetadata(key: String): ContentMetadata = object : ContentMetadata {
            override fun get(name: String, defaultValue: ByteArray?): ByteArray? = defaultValue
            override fun get(name: String, defaultValue: String?): String? = defaultValue
            override fun get(name: String, defaultValue: Long): Long = defaultValue
            override fun contains(name: String): Boolean = false
        }
    }
}
