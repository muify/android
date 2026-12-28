package com.muify.app.playback

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.SimpleCache
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.RepeatMode
import com.muify.app.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class NextTrackPrefetcherTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun cloudTrack(
        id: String = "t2",
        cloudTrackId: String? = "tr-0123456789abcdef",
        available: Boolean = true,
        sha: String? = "sha-$id",
        size: Long = 1_000_000L,
    ) = Track(
        id = id,
        title = "Track $id",
        cloudTrackId = cloudTrackId,
        cloudAudioAvailable = available,
        cloudSha256 = sha,
        cloudSizeBytes = size,
        cloudDownloadedAt = 1_700_000_000_000L,
    )

    private fun cloud(
        baseUrl: String = "https://cloud.example.com",
        token: String = "secret-token",
        enabled: Boolean = true,
    ) = CloudArchiveState(baseUrl = baseUrl, token = token, enabled = enabled)

    private fun entry(uid: String, trackId: String) = QueueEntry(uid = uid, trackId = trackId)

    private fun snapshot(
        entries: List<QueueEntry>,
        currentUid: String? = entries.firstOrNull()?.uid,
        repeatMode: Int = RepeatMode.OFF,
    ) = QueueSnapshot(entries = entries, baseOrder = entries.map { it.uid }, currentUid = currentUid, repeatMode = repeatMode)

    private fun TestScope.newPrefetcher(
        runner: suspend (PrefetchPlan) -> Unit,
        cached: (String, Long) -> Long = { _, _ -> 0L },
        localAudio: (Track) -> File? = { null },
        cacheProvider: () -> SimpleCache = { throw AssertionError("cache must not be created") },
        token: () -> String = { "secret-token" },
    ) = NextTrackPrefetcher(
        context = null,
        cacheProvider = cacheProvider,
        tokenProvider = token,
        io = StandardTestDispatcher(testScheduler),
        scope = backgroundScope,
        cachedBytesLookup = cached,
        localAudioProvider = localAudio,
        prefetchRunner = runner,
    )

    // ---------------------------------------------------------------------------------------------
    // nextQueuedEntry
    // ---------------------------------------------------------------------------------------------

    @Test
    fun nextQueuedEntryReturnsSequentialNext() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"), entry("q3", "t3"))
        val next = nextQueuedEntry(snapshot(entries, currentUid = "q1"), RepeatMode.OFF)
        assertEquals("q2", next?.uid)
        assertEquals("t2", next?.trackId)
    }

    @Test
    fun nextQueuedEntryReturnsNullAtEndWithRepeatOff() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"))
        assertNull(nextQueuedEntry(snapshot(entries, currentUid = "q2"), RepeatMode.OFF))
    }

    @Test
    fun nextQueuedEntryWrapsLastToFirstWithRepeatAll() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"))
        val next = nextQueuedEntry(snapshot(entries, currentUid = "q2", repeatMode = RepeatMode.ALL), RepeatMode.ALL)
        assertEquals("q1", next?.uid)
    }

    @Test
    fun nextQueuedEntryUsesArgumentRepeatModeOverSnapshot() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"))
        val snap = snapshot(entries, currentUid = "q2", repeatMode = RepeatMode.OFF)
        assertEquals("q1", nextQueuedEntry(snap, RepeatMode.ALL)?.uid)
        val withNext = snapshot(entries, currentUid = "q1", repeatMode = RepeatMode.ALL)
        assertEquals("q2", nextQueuedEntry(withNext, RepeatMode.ALL)?.uid)
    }

    @Test
    fun nextQueuedEntryReturnsNullForRepeatOne() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"))
        assertNull(nextQueuedEntry(snapshot(entries, currentUid = "q1"), RepeatMode.ONE))
        assertNull(nextQueuedEntry(snapshot(entries, currentUid = "q2"), RepeatMode.ONE))
    }

    @Test
    fun nextQueuedEntryReturnsNullForEmptyQueue() {
        assertNull(nextQueuedEntry(QueueSnapshot(), RepeatMode.OFF))
        assertNull(nextQueuedEntry(QueueSnapshot(), RepeatMode.ALL))
    }

    @Test
    fun nextQueuedEntryReturnsNullWhenCurrentMissingOrUnknown() {
        val entries = listOf(entry("q1", "t1"), entry("q2", "t2"))
        assertNull(nextQueuedEntry(QueueSnapshot(entries = entries, currentUid = null), RepeatMode.OFF))
        assertNull(nextQueuedEntry(QueueSnapshot(entries = entries, currentUid = "missing"), RepeatMode.ALL))
    }

    @Test
    fun nextQueuedEntryRespectsShuffledEntriesOrder() {
        // Shuffled order: b, c, a with current c -> next is a.
        val entries = listOf(entry("qb", "tb"), entry("qc", "tc"), entry("qa", "ta"))
        val snap = QueueSnapshot(entries = entries, baseOrder = listOf("qa", "qb", "qc"), currentUid = "qc", shuffle = true)
        assertEquals("qa", nextQueuedEntry(snap, RepeatMode.OFF)?.uid)
        assertEquals("qb", nextQueuedEntry(snap.copy(currentUid = "qa"), RepeatMode.ALL)?.uid)
    }

    // ---------------------------------------------------------------------------------------------
    // planPrefetch
    // ---------------------------------------------------------------------------------------------

    @Test
    fun planPrefetchReturnsPlanForEligibleStreamTrack() {
        val track = cloudTrack(id = "t2", cloudTrackId = "tr-0123456789abcdef", sha = "abc123", size = 10L * 1024 * 1024)
        var cacheCalls = 0
        val plan = planPrefetch(
            track = track,
            cloud = cloud(),
            currentTrackId = "t1",
            hasLocalAudio = false,
            cachedBytes = { _, _ ->
                cacheCalls++
                0L
            },
        )
        assertNotNull(plan)
        assertEquals("t2", plan!!.trackId)
        assertEquals("https://cloud.example.com/v1/tracks/tr-0123456789abcdef/audio", plan.url)
        assertEquals("cloud:tr-0123456789abcdef:abc123", plan.cacheKey)
        assertEquals(PREFETCH_TARGET_BYTES, plan.targetBytes)
        assertEquals(1, cacheCalls)
    }

    @Test
    fun planPrefetchCapsTargetAtFourMebibytes() {
        assertEquals(4L * 1024 * 1024, PREFETCH_TARGET_BYTES)
        val huge = cloudTrack(size = 50L * 1024 * 1024)
        val unknown = cloudTrack(sha = null, size = 0L)
        val hugePlan = planPrefetch(huge, cloud(), "t1", false) { _, _ -> 0L }
        val unknownPlan = planPrefetch(unknown, cloud(), "t1", false) { _, _ -> 0L }
        assertEquals(PREFETCH_TARGET_BYTES, hugePlan?.targetBytes)
        assertEquals(PREFETCH_TARGET_BYTES, unknownPlan?.targetBytes)
    }

    @Test
    fun planPrefetchUsesKnownSmallerSizeAsTarget() {
        val small = cloudTrack(size = 1234L)
        val plan = planPrefetch(small, cloud(), "t1", false) { _, _ -> 0L }
        assertEquals(1234L, plan?.targetBytes)
    }

    @Test
    fun planPrefetchConsultsCacheWithCacheKeyAndTargetLength() {
        val track = cloudTrack(size = 5000L)
        var seenKey: String? = null
        var seenLength = -1L
        planPrefetch(track, cloud(), "t1", false) { key, length ->
            seenKey = key
            seenLength = length
            0L
        }
        assertEquals("cloud:tr-0123456789abcdef:sha-t2", seenKey)
        assertEquals(5000L, seenLength)
    }

    @Test
    fun planPrefetchSkipsWhenNextTrackIsCurrent() {
        val track = cloudTrack(id = "t2")
        var cacheCalls = 0
        val plan = planPrefetch(track, cloud(), currentTrackId = "t2", hasLocalAudio = false) { _, _ ->
            cacheCalls++
            0L
        }
        assertNull(plan)
        assertEquals(0, cacheCalls)
    }

    @Test
    fun planPrefetchSkipsLocalTrackWithoutConsultingCache() {
        val track = cloudTrack()
        var cacheCalls = 0
        val plan = planPrefetch(track, cloud(), "t1", hasLocalAudio = true) { _, _ ->
            cacheCalls++
            0L
        }
        assertNull(plan)
        assertEquals(0, cacheCalls)
    }

    @Test
    fun planPrefetchSkipsWhenCloudDisabledOrTokenBlankOrBaseUrlInvalid() {
        val track = cloudTrack()
        var cacheCalls = 0
        val cached: (String, Long) -> Long = { _, _ ->
            cacheCalls++
            0L
        }
        assertNull(planPrefetch(track, cloud(enabled = false), "t1", false, cached))
        assertNull(planPrefetch(track, cloud(token = "   "), "t1", false, cached))
        assertNull(planPrefetch(track, cloud(baseUrl = "not a url"), "t1", false, cached))
        assertEquals(0, cacheCalls)
    }

    @Test
    fun planPrefetchSkipsUnplayableTrackWithoutConsultingCache() {
        var cacheCalls = 0
        val cached: (String, Long) -> Long = { _, _ ->
            cacheCalls++
            0L
        }
        assertNull(planPrefetch(cloudTrack(available = false), cloud(), "t1", false, cached))
        assertNull(planPrefetch(cloudTrack(cloudTrackId = null), cloud(), "t1", false, cached))
        assertNull(planPrefetch(cloudTrack(cloudTrackId = "bad/id"), cloud(), "t1", false, cached))
        assertNull(planPrefetch(cloudTrack(cloudTrackId = "   "), cloud(), "t1", false, cached))
        assertEquals(0, cacheCalls)
    }

    @Test
    fun planPrefetchSkipsWhenCachedBytesReachTarget() {
        val track = cloudTrack(size = 5000L)
        val exact = planPrefetch(track, cloud(), "t1", false) { _, _ -> 5000L }
        val more = planPrefetch(track, cloud(), "t1", false) { _, _ -> 5001L }
        assertNull(exact)
        assertNull(more)
    }

    @Test
    fun planPrefetchReturnsPlanWhenCachedBytesBelowTarget() {
        val track = cloudTrack(size = 5000L)
        val plan = planPrefetch(track, cloud(), "t1", false) { _, _ -> 4999L }
        assertEquals(5000L, plan?.targetBytes)
    }

    @Test
    fun planPrefetchAllowsUnknownCurrentTrackId() {
        val plan = planPrefetch(cloudTrack(), cloud(), currentTrackId = null, hasLocalAudio = false) { _, _ -> 0L }
        assertNotNull(plan)
    }

    // ---------------------------------------------------------------------------------------------
    // NextTrackPrefetcher lifecycle
    // ---------------------------------------------------------------------------------------------

    @Test
    fun updateStartsSinglePrefetchForEligibleNextTrack() = runTest {
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = newPrefetcher({ plan -> started += plan })
        prefetcher.update(entry("q2", "t2"), cloudTrack(size = 10L * 1024 * 1024), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started.size)
        assertEquals("t2", started[0].trackId)
        assertEquals(PREFETCH_TARGET_BYTES, started[0].targetBytes)
    }

    @Test
    fun repeatedUpdatesForSameTargetDedupeWhileRunningAndAfterCompletion() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = newPrefetcher({ plan ->
            started += plan
            gate.await()
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(), cloud(), enabled = true, currentTrackId = "t1")
        prefetcher.update(entry("q2", "t2"), cloudTrack(), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started.size)
        gate.complete(Unit)
        runCurrent()
        prefetcher.update(entry("q2", "t2"), cloudTrack(), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started.size)
    }

    @Test
    fun targetChangeCancelsRunningPrefetchAndStartsNewTarget() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        var cancelled: String? = null
        val prefetcher = newPrefetcher({ plan ->
            started += plan.trackId
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled = plan.trackId
                throw e
            }
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t2"), started)
        prefetcher.update(entry("q3", "t3"), cloudTrack(id = "t3"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals("t2", cancelled)
        assertEquals(listOf("t2", "t3"), started)
        prefetcher.cancel()
        runCurrent()
        assertEquals("t3", cancelled)
    }

    @Test
    fun disablingCancelsRunningPrefetchAndPreventsRestartUntilEnabled() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        var cancelled: String? = null
        val prefetcher = newPrefetcher({ plan ->
            started += plan.trackId
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled = plan.trackId
                throw e
            }
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = false, currentTrackId = "t1")
        runCurrent()
        assertEquals("t2", cancelled)
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = false, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started.size)
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(2, started.size)
    }

    @Test
    fun noPrefetchWhenPausedOrNoNextEntryOrTrackMissing() = runTest {
        val started = mutableListOf<PrefetchPlan>()
        var cacheCalls = 0
        val prefetcher = newPrefetcher({ plan -> started += plan }, cached = { _, _ ->
            cacheCalls++
            0L
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(), cloud(), enabled = false, currentTrackId = "t1")
        prefetcher.update(null, null, cloud(), enabled = true, currentTrackId = "t1")
        prefetcher.update(entry("q2", "t2"), null, cloud(), enabled = true, currentTrackId = "t1")
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t9"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertTrue(started.isEmpty())
        assertEquals(0, cacheCalls)
    }

    @Test
    fun cancelsWhenNextTrackBecomesCurrentOrIneligible() = runTest {
        val gate = CompletableDeferred<Unit>()
        var started = 0
        var cancelled = 0
        val prefetcher = newPrefetcher({ _ ->
            started++
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled++
                throw e
            }
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started)
        // Next track equals the current track (e.g. single-item repeat ALL wrap).
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t2")
        runCurrent()
        assertEquals(1, cancelled)
        // Cloud token removed -> becomes ineligible -> no new prefetch.
        prefetcher.update(entry("q3", "t3"), cloudTrack(id = "t3"), cloud(token = ""), enabled = true, currentTrackId = "t2")
        runCurrent()
        assertEquals(1, started)
    }

    @Test
    fun localOnlyPlaybackNeverTouchesCache() = runTest {
        val localFile = File(tempFolder.root, "audio.mp3").apply { writeBytes(ByteArray(16) { 1 }) }
        var cacheProviderCalls = 0
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = NextTrackPrefetcher(
            context = null,
            cacheProvider = {
                cacheProviderCalls++
                throw AssertionError("cache must not be created for local playback")
            },
            tokenProvider = { "secret-token" },
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            localAudioProvider = { localFile },
            prefetchRunner = { plan -> started += plan },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertTrue(started.isEmpty())
        assertEquals(0, cacheProviderCalls)
    }

    @Test
    fun emptyLocalFileStillQualifiesForStreamingPrefetch() = runTest {
        val emptyFile = File(tempFolder.root, "empty.mp3").apply { writeBytes(ByteArray(0)) }
        var cacheLookup = 0
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = NextTrackPrefetcher(
            context = null,
            cacheProvider = { throw AssertionError("must not be called when cachedBytesLookup injected") },
            tokenProvider = { "secret-token" },
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            cachedBytesLookup = { _, _ ->
                cacheLookup++
                0L
            },
            localAudioProvider = { emptyFile },
            prefetchRunner = { plan -> started += plan },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, started.size)
        assertEquals(1, cacheLookup)
    }

    @Test
    fun unstreamableNextTrackNeverTouchesCacheProvider() = runTest {
        var cacheProviderCalls = 0
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = NextTrackPrefetcher(
            context = null,
            cacheProvider = {
                cacheProviderCalls++
                throw AssertionError("cache must not be created for unplayable next track")
            },
            tokenProvider = { "secret-token" },
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            prefetchRunner = { plan -> started += plan },
        )
        prefetcher.update(
            entry("q2", "t2"),
            cloudTrack(id = "t2", available = false),
            cloud(),
            enabled = true,
            currentTrackId = "t1",
        )
        runCurrent()
        assertTrue(started.isEmpty())
        assertEquals(0, cacheProviderCalls)
    }

    @Test
    fun skipsPrefetchWhenTrackAlreadyCached() = runTest {
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = newPrefetcher({ plan -> started += plan }, cached = { _, length -> length })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertTrue(started.isEmpty())
    }

    @Test
    fun swallowsRunnerErrorsAndAllowsLaterTarget() = runTest {
        val started = mutableListOf<String>()
        val prefetcher = newPrefetcher({ plan ->
            started += plan.trackId
            if (plan.trackId == "t2") throw IllegalStateException("network down token=secret-token")
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t2"), started)
        prefetcher.update(entry("q3", "t3"), cloudTrack(id = "t3"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t2", "t3"), started)
    }

    @Test
    fun updateDefersLocalAudioAndCacheChecksToIo() = runTest {
        var duringUpdate = true
        var localCalls = 0
        var cacheCalls = 0
        var lookupSawUpdate = true
        var runnerSawUpdate = true
        val prefetcher = newPrefetcher(
            runner = { _ -> runnerSawUpdate = duringUpdate },
            cached = { _, _ ->
                cacheCalls++
                lookupSawUpdate = duringUpdate
                0L
            },
            localAudio = {
                localCalls++
                null
            },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        // Planning on the caller (main) thread must not touch the filesystem or cache.
        assertEquals(0, localCalls)
        assertEquals(0, cacheCalls)
        duringUpdate = false
        runCurrent()
        assertEquals(1, localCalls)
        assertEquals(1, cacheCalls)
        assertFalse(lookupSawUpdate)
        assertFalse(runnerSawUpdate)
    }

    @Test
    fun cachedCheckRunsOnIoAndSkipsRunnerWhenAlreadyCached() = runTest {
        var cacheCalls = 0
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = newPrefetcher(
            runner = { plan -> started += plan },
            cached = { _, length ->
                cacheCalls++
                length
            },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        assertEquals(0, cacheCalls)
        runCurrent()
        assertEquals(1, cacheCalls)
        assertTrue(started.isEmpty())
        // Same target stays deduped after the cached-skip completed.
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(1, cacheCalls)
    }

    @Test
    fun cacheCreationFailureOnIoIsSwallowed() = runTest {
        var cacheProviderCalls = 0
        val started = mutableListOf<PrefetchPlan>()
        val prefetcher = NextTrackPrefetcher(
            context = null,
            cacheProvider = {
                cacheProviderCalls++
                throw IllegalStateException("Another SimpleCache instance uses the folder")
            },
            tokenProvider = { "secret-token" },
            io = StandardTestDispatcher(testScheduler),
            scope = backgroundScope,
            prefetchRunner = { plan -> started += plan },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        // The cache provider is never consulted on the calling thread.
        assertEquals(0, cacheProviderCalls)
        runCurrent()
        assertEquals(1, cacheProviderCalls)
        assertTrue(started.isEmpty())
    }

    @Test
    fun cacheLookupFailureIsSwallowedAndLaterTargetStillPrefetches() = runTest {
        val started = mutableListOf<String>()
        var failCache = true
        val prefetcher = newPrefetcher(
            runner = { plan -> started += plan.trackId },
            cached = { _, _ ->
                if (failCache) throw IllegalStateException("cache corrupted")
                0L
            },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertTrue(started.isEmpty())
        failCache = false
        prefetcher.update(entry("q3", "t3"), cloudTrack(id = "t3"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t3"), started)
    }

    @Test
    fun localAudioProviderFailureIsSwallowedOnIo() = runTest {
        val started = mutableListOf<String>()
        var shouldFail = true
        val prefetcher = newPrefetcher(
            runner = { plan -> started += plan.trackId },
            localAudio = {
                if (shouldFail) throw SecurityException("storage unavailable")
                null
            },
        )
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertTrue(started.isEmpty())
        shouldFail = false
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t2"), started)
    }

    @Test
    fun cancelAllowsSameTargetToStartAgain() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<String>()
        val prefetcher = newPrefetcher({ plan ->
            started += plan.trackId
            gate.await()
        })
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        prefetcher.cancel()
        runCurrent()
        prefetcher.update(entry("q2", "t2"), cloudTrack(id = "t2"), cloud(), enabled = true, currentTrackId = "t1")
        runCurrent()
        assertEquals(listOf("t2", "t2"), started)
        assertFalse(gate.isCompleted)
    }

    // ---------------------------------------------------------------------------------------------
    // Bounded reader (used by the default prefetch runner)
    // ---------------------------------------------------------------------------------------------

    @Test
    fun prefetchChunkSizeIs64KiB() {
        assertEquals(64 * 1024, PREFETCH_CHUNK_BYTES)
    }

    @Test
    fun readBoundedStopsAtTargetReadingInChunks() = runTest {
        var maxRequested = 0
        var reads = 0
        val source = FakeDataSource { _, _, count ->
            reads++
            maxRequested = maxOf(maxRequested, count)
            count
        }
        val copied = readBounded(source, PREFETCH_TARGET_BYTES)
        assertEquals(PREFETCH_TARGET_BYTES, copied)
        assertEquals(PREFETCH_CHUNK_BYTES, maxRequested)
        assertEquals((PREFETCH_TARGET_BYTES / PREFETCH_CHUNK_BYTES).toInt(), reads)
    }

    @Test
    fun readBoundedStopsAtEofBeforeTarget() = runTest {
        var remainingBytes = 1000
        var reads = 0
        val source = FakeDataSource { _, _, count ->
            reads++
            val n = minOf(count, remainingBytes)
            remainingBytes -= n
            if (n == 0) -1 else n
        }
        val copied = readBounded(source, PREFETCH_TARGET_BYTES)
        assertEquals(1000L, copied)
        assertTrue(reads >= 1)
        assertTrue(remainingBytes == 0)
    }

    @Test
    fun readBoundedIsCooperativelyCancellable() = runTest {
        var reads = 0
        lateinit var job: Job
        val source = FakeDataSource { _, _, count ->
            reads++
            job.cancel()
            minOf(count, 1024)
        }
        job = launch(StandardTestDispatcher(testScheduler)) {
            readBounded(source, PREFETCH_TARGET_BYTES)
        }
        runCurrent()
        assertTrue(job.isCancelled)
        assertEquals(1, reads)
    }

    private class FakeDataSource(
        private val onRead: (ByteArray, Int, Int) -> Int,
    ) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long = 0L

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = onRead(buffer, offset, length)

        override fun getUri(): Uri? = null

        override fun close() = Unit

        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
    }
}
