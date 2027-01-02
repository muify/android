package com.muify.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.SimpleCache
import com.muify.app.cloud.CloudPlayback
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.RepeatMode
import com.muify.app.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

/** Upper bound of streamed bytes prefetched for the next queued track (4 MiB). */
const val PREFETCH_TARGET_BYTES: Long = 4L * 1024 * 1024

/** Read buffer used by the default prefetch loop (64 KiB). */
const val PREFETCH_CHUNK_BYTES: Int = 64 * 1024

/** What to prefetch for the next queued track: its stream URL, cache key and byte cap. */
data class PrefetchPlan(
    val trackId: String,
    val url: String,
    val cacheKey: String,
    val targetBytes: Long,
)

/**
 * Pure selection of the entry that will play after the current one, given the queue order as
 * stored in [QueueSnapshot.entries] (already shuffled when shuffle is on).
 *
 * Repeat ONE replays the current item, so there is nothing to prefetch. Repeat ALL wraps from the
 * last entry back to the first. Every other end-of-queue case returns null.
 */
fun nextQueuedEntry(snapshot: QueueSnapshot, repeatMode: Int): QueueEntry? {
    val entries = snapshot.entries
    if (entries.isEmpty()) return null
    val index = snapshot.currentIndex
    if (index < 0) return null
    if (repeatMode == RepeatMode.ONE) return null
    if (index + 1 < entries.size) return entries[index + 1]
    if (repeatMode == RepeatMode.ALL) return entries.first()
    return null
}

/**
 * Pure, cache-free candidate planner: resolves the stream URL, cache key and byte target for a
 * next track without touching the cache or the filesystem. Returns null for the current track or
 * any track that cannot be streamed from the cloud. Used by [NextTrackPrefetcher.update] on the
 * main thread; local-file and cached-bytes checks happen later on the IO dispatcher.
 */
internal fun planPrefetchCandidate(
    track: Track,
    cloud: CloudArchiveState,
    currentTrackId: String? = null,
): PrefetchPlan? {
    if (currentTrackId != null && track.id == currentTrackId) return null
    val url = CloudPlayback.streamUrl(track, cloud) ?: return null
    val cacheKey = CloudPlayback.cacheKey(track) ?: return null
    val knownSize = track.cloudSizeBytes
    val targetBytes = if (knownSize > 0L) minOf(PREFETCH_TARGET_BYTES, knownSize) else PREFETCH_TARGET_BYTES
    return PrefetchPlan(
        trackId = track.id,
        url = url,
        cacheKey = cacheKey,
        targetBytes = targetBytes,
    )
}

/**
 * Pure eligibility/target planner for next-track streaming prefetch.
 *
 * Every eligibility gate runs before [cachedBytes] is consulted, so local-only, paused (handled by
 * caller), unlinked or unplayable tracks never create or open the stream cache. The target is
 * capped at [PREFETCH_TARGET_BYTES] and reduced to the known cloud file size when smaller; an
 * already-cached prefix at or above the target skips the prefetch entirely.
 */
fun planPrefetch(
    track: Track,
    cloud: CloudArchiveState,
    currentTrackId: String? = null,
    hasLocalAudio: Boolean = false,
    cachedBytes: (cacheKey: String, length: Long) -> Long = { _, _ -> 0L },
): PrefetchPlan? {
    if (currentTrackId != null && track.id == currentTrackId) return null
    if (hasLocalAudio) return null
    val plan = planPrefetchCandidate(track, cloud, currentTrackId) ?: return null
    if (cachedBytes(plan.cacheKey, plan.targetBytes) >= plan.targetBytes) return null
    return plan
}

/**
 * Reads at most [targetBytes] from [dataSource] in [PREFETCH_CHUNK_BYTES] chunks, cooperatively
 * checking for cancellation before each chunk so a superseded/stopped prefetch stops promptly.
 * Stops early on end of input. Returns the number of bytes read.
 */
internal suspend fun readBounded(dataSource: DataSource, targetBytes: Long): Long {
    if (targetBytes <= 0L) return 0L
    val buffer = ByteArray(PREFETCH_CHUNK_BYTES)
    var total = 0L
    while (total < targetBytes) {
        currentCoroutineContext().ensureActive()
        val wanted = minOf(buffer.size.toLong(), targetBytes - total).toInt()
        val read = dataSource.read(buffer, 0, wanted)
        if (read <= 0) break
        total += read
    }
    return total
}

/**
 * Warms the [CloudStreamCache] with a bounded prefix of the next queued cloud track while the
 * current one is playing, so the handoff on track change starts from cached bytes instead of a
 * cold network download.
 *
 * The data source is the same [CloudStreamDataSourceFactory] stack ExoPlayer plays through and
 * the [DataSpec] uses the same cache key as the track's MediaItem, so the existing CacheDataSource
 * serves the prefetched prefix on turn without re-downloading it.
 *
 * CPU/battery bounds: at most one in-flight job, one shared OkHttp client (from the factory), no
 * timers or polling, 64 KiB read buffer, and at most [PREFETCH_TARGET_BYTES] per next track. The
 * job only runs while the caller reports playback enabled, is deduped by cache key, cancelled on
 * target change/pause/stop, and swallows all errors (best effort; playback is never affected).
 */
@UnstableApi
class NextTrackPrefetcher internal constructor(
    private val context: Context?,
    private val cacheProvider: () -> SimpleCache,
    private val tokenProvider: () -> String,
    private val io: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val cachedBytesLookup: (String, Long) -> Long,
    private val localAudioProvider: (Track) -> File?,
    private val prefetchRunner: (suspend (PrefetchPlan) -> Unit)?,
    private val httpClient: OkHttpClient? = null,
) {
    constructor(
        context: Context?,
        cacheProvider: () -> SimpleCache,
        tokenProvider: () -> String,
        io: CoroutineDispatcher = Dispatchers.IO,
        scope: CoroutineScope,
        cachedBytes: (SimpleCache, String, Long) -> Long = { cache, key, length ->
            cache.getCachedBytes(key, 0, length)
        },
        localAudioProvider: (Track) -> File? = { null },
        prefetchRunner: (suspend (PrefetchPlan) -> Unit)? = null,
        httpClient: OkHttpClient? = null,
    ) : this(
        context = context,
        cacheProvider = cacheProvider,
        tokenProvider = tokenProvider,
        io = io,
        scope = scope,
        cachedBytesLookup = { key, length -> cachedBytes(cacheProvider(), key, length) },
        localAudioProvider = localAudioProvider,
        prefetchRunner = prefetchRunner,
        httpClient = httpClient,
    )

    private val lock = Any()
    private var activeJob: Job? = null
    private var activePlan: PrefetchPlan? = null
    private var activeToken: Any? = null
    private var completedKey: String? = null

    @Volatile
    private var streamFactory: CloudStreamDataSourceFactory? = null

    /**
     * Re-evaluates the prefetch target. Call on the main thread whenever the next queue entry,
     * current track, cloud state, repeat/shuffle or playback-enabled state changes.
     *
     * Only pure, cache-free planning runs on the caller's (main) thread. Local-file existence and
     * cached-byte checks, including any lazy [CloudStreamCache] creation through [cacheProvider],
     * run inside the IO job so the main thread never touches SimpleCache or the filesystem.
     *
     * Disabled, missing or mismatched inputs cancel any in-flight prefetch. A plan for the cache
     * key currently being fetched or already completed this session is a no-op; a different target
     * cancels the running job and starts the new one. All failures are swallowed: prefetch is
     * best-effort and must never throw into playback/publish paths.
     */
    fun update(
        nextEntry: QueueEntry?,
        nextTrack: Track?,
        cloud: CloudArchiveState,
        enabled: Boolean,
        currentTrackId: String? = null,
    ) {
        if (!enabled || nextEntry == null || nextTrack == null || nextEntry.trackId != nextTrack.id) {
            cancel()
            return
        }
        val plan = runCatching {
            planPrefetchCandidate(track = nextTrack, cloud = cloud, currentTrackId = currentTrackId)
        }.getOrNull()
        if (plan == null) {
            cancel()
            return
        }
        val started = runCatching { startPrefetch(plan, nextTrack) }
        if (started.isFailure) cancel()
    }

    private fun startPrefetch(plan: PrefetchPlan, track: Track) {
        synchronized(lock) {
            if (activePlan?.cacheKey == plan.cacheKey && activeJob?.isActive == true) return
            if (completedKey == plan.cacheKey) return
            activeJob?.cancel()
            val token = Any()
            activeToken = token
            activePlan = plan
            completedKey = null
            val job = scope.launch(io) {
                var success = false
                try {
                    currentCoroutineContext().ensureActive()
                    val localFile = localAudioProvider(track)
                    if (localFile != null && localFile.isFile && localFile.length() > 0L) {
                        // Local files always win over streaming; leave the cache untouched.
                        return@launch
                    }
                    val cached = cachedBytesLookup(plan.cacheKey, plan.targetBytes)
                    currentCoroutineContext().ensureActive()
                    if (cached >= plan.targetBytes) {
                        success = true
                        return@launch
                    }
                    runPrefetch(plan)
                    success = true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort: cache/filesystem/network errors must never affect playback.
                } finally {
                    synchronized(lock) {
                        if (activeToken === token) {
                            activeToken = null
                            activePlan = null
                            activeJob = null
                            if (success) completedKey = plan.cacheKey
                        }
                    }
                }
            }
            if (activeToken === token) activeJob = job
        }
    }

    /** Cancels any in-flight prefetch and forgets completion so a later update can restart. */
    fun cancel() {
        synchronized(lock) {
            activeJob?.cancel()
            activeJob = null
            activePlan = null
            activeToken = null
            completedKey = null
        }
    }

    private suspend fun runPrefetch(plan: PrefetchPlan) {
        val injected = prefetchRunner
        if (injected != null) {
            injected(plan)
            return
        }
        val dataSource = streamFactory().createDataSource()
        try {
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(plan.url))
                .setKey(plan.cacheKey)
                .setPosition(0L)
                .setLength(plan.targetBytes)
                .build()
            dataSource.open(spec)
            readBounded(dataSource, plan.targetBytes)
        } finally {
            runCatching { dataSource.close() }
        }
    }

    private fun streamFactory(): CloudStreamDataSourceFactory {
        streamFactory?.let { return it }
        synchronized(this) {
            streamFactory?.let { return it }
            val appContext = requireNotNull(context) { "Context required for default cloud prefetch" }
            val client = httpClient ?: CloudStreamDataSourceFactory.sharedHttpClient()
            return CloudStreamDataSourceFactory(appContext, tokenProvider, cacheProvider, client)
                .also { streamFactory = it }
        }
    }
}
