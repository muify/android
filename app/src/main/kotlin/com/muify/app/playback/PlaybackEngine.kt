package com.muify.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.muify.app.cloud.CloudPlayback
import com.muify.app.cloud.CloudPlaybackSource
import com.muify.app.data.LibraryRepository
import com.muify.app.debug.Diagnostics
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.RepeatMode
import com.muify.app.model.Track
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class PlayerState(
    val connected: Boolean = false,
    val currentTrackId: String? = null,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = RepeatMode.OFF,
    val contextName: String = "",
    val contextId: String = "",
) {
    val currentEntry: QueueEntry? get() = queue.getOrNull(currentIndex)
    val hasNext: Boolean get() = currentIndex >= 0 && (currentIndex < queue.lastIndex || repeatMode == RepeatMode.ALL)
    val hasPrevious: Boolean get() = queue.isNotEmpty()
    val upcoming: List<QueueEntry> get() = if (currentIndex >= 0) queue.drop(currentIndex + 1) else queue
    val active: Boolean get() = currentEntry != null
}

/**
 * Rapidly changing playback position, kept out of [PlayerState] so the 4 Hz position ticker
 * only invalidates the small progress/seek composables instead of every screen that reads the
 * queue or playback flags.
 */
data class PlaybackPosition(
    val positionMs: Long = 0L,
    val bufferedMs: Long = 0L,
)

/**
 * UI-facing playback controller. Connects to [PlaybackService] with a MediaController and keeps
 * [QueueSnapshot] as the source of truth for queue order, including manual queue items and shuffle.
 *
 * All public methods must be called from the main thread.
 */
class PlaybackEngine(
    private val context: Context,
    private val repository: LibraryRepository,
    private val scope: CoroutineScope,
    private val main: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val shuffler: (List<QueueEntry>) -> List<QueueEntry> = { it.shuffled() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
    streamHttpClient: OkHttpClient? = null,
) {
    private val strings get() = stringsProvider()
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _position = MutableStateFlow(PlaybackPosition())
    val position: StateFlow<PlaybackPosition> = _position.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /**
     * Output pipeline the service should use for the current queue: lossless when the setting is
     * enabled and the queue is uniform, normalized seamless medley otherwise.
     */
    private val _audioMode = MutableStateFlow(PlaybackAudioMode.LOSSLESS)
    val audioMode: StateFlow<PlaybackAudioMode> = _audioMode.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var snapshot = QueueSnapshot()
    private var restoreDone = false
    private var tickerJob: Job? = null
    private var lastPersistAt = 0L
    private var appForeground = false
    // Queue-entry uids whose MediaItem already embeds local cover bytes, and uids whose artwork
    // has been claimed for the current media-item set (embedded, in flight, or not eligible).
    // Both are reset whenever the controller's media items are rebuilt or cleared.
    private val artworkEmbeddedUids = mutableSetOf<String>()
    private val artworkClaimedUids = mutableSetOf<String>()

    // Bounded next-track streaming prefetch into the shared CloudStreamCache. Only runs while
    // playback is active and the next queued entry is a cloud-streamed track; local-only
    // playback never creates or touches the cache.
    private val nextTrackPrefetcher = NextTrackPrefetcher(
        context = context.applicationContext,
        cacheProvider = { CloudStreamCache.get(context.applicationContext) },
        tokenProvider = { repository.data.value.cloud.token },
        scope = scope,
        localAudioProvider = repository::audioFile,
        httpClient = streamHttpClient,
    )
    private var lastPrefetchInputs: PrefetchInputs? = null
    private var lastAudioModeEntries: List<QueueEntry>? = null
    private var lastAudioModeTracks: List<Track>? = null
    private var lastAudioModeLossless: Boolean? = null

    private data class PrefetchInputs(
        val currentUid: String?,
        val currentTrackId: String?,
        val nextUid: String?,
        val nextTrackId: String?,
        val nextTrack: Track?,
        val cloudEnabled: Boolean,
        val cloudBaseUrl: String,
        val cloudToken: String,
        val enabled: Boolean,
    ) {
        // Never include the cloud token in a toString that could reach logs.
        override fun toString(): String =
            "PrefetchInputs(currentUid=$currentUid, currentTrackId=$currentTrackId, " +
                "nextUid=$nextUid, nextTrackId=$nextTrackId, cloudEnabled=$cloudEnabled, enabled=$enabled)"
    }

    private class PlaybackRepoKey(
        val tracks: List<Track>,
        val cloudEnabled: Boolean,
        val cloudBaseUrl: String,
        val cloudToken: String,
        val losslessAudio: Boolean,
    ) {
        override fun equals(other: Any?): Boolean =
            other is PlaybackRepoKey &&
                tracks === other.tracks &&
                cloudEnabled == other.cloudEnabled &&
                cloudBaseUrl == other.cloudBaseUrl &&
                cloudToken == other.cloudToken &&
                losslessAudio == other.losslessAudio

        override fun hashCode(): Int {
            var result = System.identityHashCode(tracks)
            result = 31 * result + cloudEnabled.hashCode()
            result = 31 * result + cloudBaseUrl.hashCode()
            result = 31 * result + cloudToken.hashCode()
            result = 31 * result + losslessAudio.hashCode()
            return result
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        // Narrow to the fields prefetch and audio-mode selection actually depend on so unrelated
        // AppData writes (recent plays, settings, sync watermarks) do not scan the queue on Main.
        scope.launch(main) {
            repository.data
                .map { data ->
                    PlaybackRepoKey(
                        tracks = data.tracks,
                        cloudEnabled = data.cloud.enabled,
                        cloudBaseUrl = data.cloud.baseUrl,
                        cloudToken = data.cloud.token,
                        losslessAudio = data.settings.losslessAudio,
                    )
                }
                .distinctUntilChanged()
                .collect {
                    updateNextPrefetch()
                    refreshAudioMode()
                }
        }
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { onConnected(it) }
                    .onFailure { error ->
                        Log.e(TAG, "Could not connect to PlaybackService", error)
                        _error.value = strings["playback_manager.service_unavailable"]
                    }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    private fun onConnected(controller: MediaController) {
        this.controller = controller
        controller.addListener(playerListener)
        publish()
        scope.launch(main) {
            repository.ready.first { it }
            if (!restoreDone) restore()
            updateTicker()
        }
    }

    private suspend fun restore() {
        if (restoreDone) return
        restoreDone = true
        val saved = repository.loadPlaybackSnapshot()
        if (saved == null) {
            publish()
            return
        }
        val valid = QueueLogic.restore(saved) { trackId -> isPlayable(trackId) }
        if (valid.entries.isEmpty()) {
            snapshot = QueueSnapshot()
            publish()
            return
        }
        snapshot = valid
        applyFullQueue(playWhenReady = false, positionMs = valid.positionMs)
    }

    // ---------------------------------------------------------------------------------------------
    // Transport controls
    // ---------------------------------------------------------------------------------------------

    /**
     * Starts a new context. Manual queue items from the previous context are cleared.
     * Play FAB uses shuffle=false, randomStart=false. Shuffle FAB uses shuffle=true, randomStart=true.
     */
    fun playContext(
        tracks: List<Track>,
        startTrackId: String,
        contextName: String,
        contextId: String,
        shuffle: Boolean = false,
        randomStart: Boolean = false,
    ): Boolean {
        val c = controller ?: return false
        // Always resolve against the library so callers can pass stale Archive/search objects.
        val playable = tracks.map { track -> repository.data.value.track(track.id) ?: track }
            .filter { isPlayable(it) }
        if (playable.isEmpty()) return false
        restoreDone = true
        val start = if (randomStart) playable.random().id else startTrackId
        snapshot = QueueLogic.playContext(
            trackIds = playable.map { it.id },
            startTrackId = start,
            contextName = contextName,
            contextId = contextId,
            shuffle = shuffle,
            repeatMode = snapshot.repeatMode,
            uidFactory = ::newUid,
            shuffler = shuffler,
        )
        _error.value = null
        Diagnostics.log("playback") {
            "playContext name=$contextName id=$contextId shuffle=$shuffle randomStart=$randomStart " +
                "queue=${snapshot.entries.size} start=$start ${Diagnostics.memorySummary()}"
        }
        applyFullQueue(playWhenReady = true, positionMs = 0L)
        return true
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (snapshot.entries.isEmpty()) return
        _error.value = null
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_ENDED || c.playbackState == Player.STATE_IDLE) {
                if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0L)
                c.prepare()
            }
            c.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val c = controller ?: return
        if (snapshot.entries.isEmpty()) return
        val duration = durationFor(c)
        val target = positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
        c.seekTo(target)
        snapshot = snapshot.copy(positionMs = target)
        publish()
        // The controller reports the seek asynchronously; reflect the committed target at once.
        _position.value = PlaybackPosition(
            positionMs = target,
            bufferedMs = _position.value.bufferedMs,
        )
        persist()
    }

    fun skipNext() {
        val c = controller ?: return
        val index = snapshot.currentIndex
        if (index < 0) return
        val next = when {
            index < snapshot.entries.lastIndex -> index + 1
            snapshot.repeatMode == RepeatMode.ALL -> 0
            else -> return
        }
        c.seekTo(next, 0L)
        if (!c.playWhenReady && c.isPlaying.not()) c.play()
    }

    fun skipPrevious() {
        val c = controller ?: return
        val index = snapshot.currentIndex
        if (index < 0) return
        if (c.currentPosition > PREVIOUS_RESTART_THRESHOLD_MS || index == 0) {
            c.seekTo(0L)
        } else {
            c.seekTo(index - 1, 0L)
        }
        if (!c.playWhenReady && c.isPlaying.not()) c.play()
    }

    fun toggleShuffle() {
        if (snapshot.entries.isEmpty()) {
            snapshot = snapshot.copy(shuffle = !snapshot.shuffle)
            publish()
            persist()
            return
        }
        val c = controller ?: return
        val wasPlaying = c.playWhenReady
        val position = c.currentPosition
        snapshot = QueueLogic.toggleShuffle(snapshot, shuffler)
        applyFullQueue(playWhenReady = wasPlaying, positionMs = position)
        persist()
    }

    fun setShuffle(enabled: Boolean) {
        if (snapshot.shuffle == enabled) return
        toggleShuffle()
    }

    fun cycleRepeat() {
        val c = controller ?: return
        val next = QueueLogic.cycleRepeat(snapshot.repeatMode)
        snapshot = snapshot.copy(repeatMode = next)
        c.repeatMode = next
        publish()
        persist()
    }

    // ---------------------------------------------------------------------------------------------
    // Queue mutations
    // ---------------------------------------------------------------------------------------------

    /** Inserts directly after the current track. Returns false when the track isn't playable. */
    fun playNext(track: Track): Boolean {
        val c = controller ?: return false
        if (!isPlayable(track)) return false
        if (snapshot.entries.isEmpty()) {
            return playContext(listOf(track), track.id, strings["playback_manager.context_queue"], "queue", shuffle = false)
        }
        restoreDone = true
        val uid = newUid()
        val updated = QueueLogic.playNext(snapshot, track.id, uid)
        val entry = updated.entry(uid) ?: return false
        val item = buildMediaItem(entry) ?: return false
        val index = updated.entries.indexOfFirst { it.uid == uid }
        snapshot = updated
        if (c.mediaItemCount == 0) {
            applyFullQueue(playWhenReady = true, positionMs = 0L)
        } else {
            c.addMediaItem(index.coerceIn(0, c.mediaItemCount), item)
            publish()
            persist()
        }
        return true
    }

    /** Appends to the bottom of the manual queue, before the remaining context. */
    fun addToQueue(track: Track): Boolean {
        val c = controller ?: return false
        if (!isPlayable(track)) return false
        if (snapshot.entries.isEmpty()) {
            return playContext(listOf(track), track.id, strings["playback_manager.context_queue"], "queue", shuffle = false)
        }
        restoreDone = true
        val uid = newUid()
        val updated = QueueLogic.addToQueue(snapshot, track.id, uid)
        val entry = updated.entry(uid) ?: return false
        val item = buildMediaItem(entry) ?: return false
        val index = updated.entries.indexOfFirst { it.uid == uid }
        snapshot = updated
        if (c.mediaItemCount == 0) {
            applyFullQueue(playWhenReady = true, positionMs = 0L)
        } else {
            c.addMediaItem(index.coerceIn(0, c.mediaItemCount), item)
            publish()
            persist()
        }
        return true
    }

    fun jumpToQueueEntry(uid: String) {
        val c = controller ?: return
        val index = snapshot.entries.indexOfFirst { it.uid == uid }
        if (index < 0) return
        c.seekTo(index, 0L)
        c.play()
        snapshot = snapshot.copy(currentUid = uid, positionMs = 0L)
        publish()
        persist()
    }

    fun removeQueueEntry(uid: String) {
        val c = controller ?: return
        val index = snapshot.entries.indexOfFirst { it.uid == uid }
        if (index < 0) return
        val wasCurrent = snapshot.currentUid == uid
        val wasPlaying = c.playWhenReady
        val updated = QueueLogic.removeEntry(snapshot, uid)
        snapshot = updated
        if (updated.entries.isEmpty()) {
            snapshot = QueueSnapshot()
            resetArtworkTracking()
            c.pause()
            c.clearMediaItems()
            c.stop()
            publish()
            persist()
            return
        }
        if (wasCurrent) {
            applyFullQueue(playWhenReady = wasPlaying, positionMs = 0L)
        } else {
            if (index < c.mediaItemCount) c.removeMediaItem(index)
            publish()
        }
        persist()
    }

    fun moveQueueEntry(fromIndex: Int, toIndex: Int) {
        val c = controller ?: return
        val updated = QueueLogic.moveUpcoming(snapshot, fromIndex, toIndex)
        if (updated.entries == snapshot.entries) return
        snapshot = updated
        if (fromIndex < c.mediaItemCount && toIndex < c.mediaItemCount) {
            c.moveMediaItem(fromIndex, toIndex)
        }
        publish()
        persist()
    }

    /** "Clear" in Queue removes manual entries only; the remaining context keeps playing. */
    fun clearManualQueue() {
        val c = controller ?: return
        val updated = QueueLogic.clearManualQueue(snapshot)
        if (updated.entries == snapshot.entries) return
        val keptUids = updated.entries.map { it.uid }.toSet()
        val oldEntries = snapshot.entries
        snapshot = updated
        for (index in oldEntries.indices.reversed()) {
            val old = oldEntries[index]
            if (old.uid !in keptUids && index < c.mediaItemCount) {
                c.removeMediaItem(index)
            }
        }
        publish()
        persist()
    }

    fun clearUpcoming() {
        val c = controller ?: return
        val oldSize = snapshot.entries.size
        val updated = QueueLogic.clearUpcoming(snapshot)
        snapshot = updated
        while (c.mediaItemCount > updated.entries.size && c.mediaItemCount > 0) {
            c.removeMediaItem(c.mediaItemCount - 1)
        }
        if (oldSize != updated.entries.size) {
            publish()
            persist()
        }
    }

    /** Dismisses the playback session entirely (mini-player swipe down). */
    fun stopAndClear() {
        val c = controller ?: return
        c.pause()
        c.stop()
        c.clearMediaItems()
        snapshot = QueueSnapshot(repeatMode = RepeatMode.OFF)
        resetArtworkTracking()
        _error.value = null
        publish()
        persist()
    }

    fun dismissError() {
        _error.value = null
    }

    /** Persist the latest position (called when the app goes to the background). */
    fun persistNow() {
        persist()
    }

    /**
     * Gates the UI position ticker to the foreground lifecycle. Background playback still
     * advances in ExoPlayer (and the system media session keeps updating itself), but the app
     * stops waking the CPU every 250 ms to publish a position nobody is drawing.
     *
     * Must be called from the main thread.
     */
    fun setAppForeground(foreground: Boolean) {
        if (appForeground == foreground) return
        appForeground = foreground
        Diagnostics.log("playback") {
            "app foreground=$foreground queue=${snapshot.entries.size} current=${snapshot.currentUid.orEmpty()} " +
                Diagnostics.memorySummary()
        }
        if (foreground) {
            controller?.let { c ->
                publish()
                publishPosition(c)
            }
            updateTicker()
        } else {
            stopTicker()
            persist()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------------

    private fun applyFullQueue(playWhenReady: Boolean, positionMs: Long) {
        val c = controller ?: return
        snapshot = sanitizePlayable(snapshot)
        refreshAudioMode()
        val items = snapshot.entries.mapNotNull { buildMediaItem(it) }
        if (items.isEmpty()) {
            snapshot = QueueSnapshot(repeatMode = snapshot.repeatMode)
            resetArtworkTracking()
            c.pause()
            c.clearMediaItems()
            c.stop()
            publish()
            return
        }
        val index = snapshot.currentIndex.coerceIn(0, items.lastIndex)
        resetArtworkTracking()
        c.setShuffleModeEnabled(false)
        c.repeatMode = snapshot.repeatMode
        c.setMediaItems(items, index, positionMs.coerceAtLeast(0L))
        c.prepare()
        if (playWhenReady) c.play() else c.pause()
        publish()
    }

    private fun sanitizePlayable(source: QueueSnapshot): QueueSnapshot {
        val entries = source.entries.filter { isPlayable(it.trackId) }
        if (entries.size == source.entries.size) return source
        val byUid = entries.associateBy { it.uid }
        val base = source.baseOrder.filter { byUid.containsKey(it) }.toMutableList()
        entries.forEach { if (it.uid !in base) base.add(it.uid) }
        val current = source.currentUid?.takeIf { byUid.containsKey(it) } ?: entries.firstOrNull()?.uid
        return source.copy(
            entries = entries,
            baseOrder = base,
            currentUid = current,
            positionMs = if (current == source.currentUid) source.positionMs else 0L,
        )
    }

    private fun buildMediaItem(entry: QueueEntry, artworkBytes: ByteArray? = null): MediaItem? {
        val track = trackFor(entry) ?: return null
        val source = CloudPlayback.resolveSource(
            track,
            repository.audioFile(track),
            repository.data.value.cloud,
        )
        val uri = when (source) {
            is CloudPlaybackSource.Local -> Uri.fromFile(source.file)
            is CloudPlaybackSource.Stream -> Uri.parse(source.url)
            CloudPlaybackSource.Unplayable -> return null
        }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artistLine)
            .setIsPlayable(true)
        if (artworkBytes != null) {
            // Only the current and next-to-play items embed local cover bytes (the system media
            // process can't read app-private file:// URIs). Reading bytes for every queued track
            // caused huge allocations/ANRs on long playlists.
            metadataBuilder.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        } else {
            track.coverUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.let { metadataBuilder.setArtworkUri(Uri.parse(it)) }
        }
        track.albumTitle.takeIf { it.isNotBlank() }?.let { metadataBuilder.setAlbumTitle(it) }
        if (track.trackNumber > 0) metadataBuilder.setTrackNumber(track.trackNumber)
        if (!track.genre.isNullOrBlank()) metadataBuilder.setGenre(track.genre)
        val builder = MediaItem.Builder()
            .setMediaId(entry.uid)
            .setUri(uri)
            .setMediaMetadata(metadataBuilder.build())
        if (source is CloudPlaybackSource.Stream) {
            // Stable per-revision key so CacheDataSource reuses cached bytes across replays and
            // never serves stale audio after the cloud revision changes.
            builder.setCustomCacheKey(source.cacheKey)
        }
        return builder.build()
    }

    /**
     * Keeps local cover bytes embedded in MediaItem metadata ahead of playback.
     *
     * The current item gets its cover when it is still missing (first track, or after the queue
     * is rebuilt), and the next queued item is prefetched off the main thread while it is still
     * upcoming. Doing the small file read and metadata-only `replaceMediaItem` before the
     * boundary means the incoming track already carries complete metadata (lock-screen and
     * notification artwork) when `onMediaItemTransition` fires, and no media-timeline
     * replacement runs at the track change itself. Media3's ProgressiveMediaSource reuses the
     * prepared source because the URI is unchanged.
     *
     * Each uid is claimed once per media-item build (reset by [resetArtworkTracking]); files
     * outside 1..MAX_ARTWORK_BYTES are skipped so a huge image can never stall the queue.
     */
    private fun syncArtwork(index: Int, entry: QueueEntry?) {
        if (entry == null) return
        attachArtwork(entry)
        val entries = snapshot.entries
        val nextEntry = when {
            index + 1 < entries.size -> entries[index + 1]
            // Repeat-all wraps from the last item back to the first.
            snapshot.repeatMode == RepeatMode.ALL && entries.size > 1 -> entries[0]
            else -> return
        }
        if (nextEntry.uid != entry.uid) attachArtwork(nextEntry)
    }

    private fun attachArtwork(entry: QueueEntry) {
        if (entry.uid in artworkClaimedUids) return
        artworkClaimedUids += entry.uid
        val track = trackFor(entry) ?: return
        val coverFile = repository.coverFile(track) ?: return
        val size = runCatching { coverFile.length() }.getOrDefault(0L)
        if (size !in 1..MAX_ARTWORK_BYTES) return
        scope.launch(Dispatchers.IO) {
            val bytes = runCatching { coverFile.readBytes() }.getOrNull() ?: return@launch
            scope.launch(main) {
                val liveController = controller ?: return@launch
                if (entry.uid in artworkEmbeddedUids) return@launch
                val liveEntries = snapshot.entries
                // Re-resolve the uid in the live queue instead of trusting the captured index:
                // the queue may have been reordered, trimmed or rebuilt while the read ran.
                val targetIndex = liveEntries.indexOfFirst { it.uid == entry.uid }
                if (targetIndex < 0) return@launch
                if (targetIndex >= liveController.mediaItemCount) return@launch
                val mediaId = runCatching { liveController.getMediaItemAt(targetIndex).mediaId }
                    .getOrNull()
                if (mediaId != entry.uid) return@launch
                val liveEntry = liveEntries[targetIndex]
                val updated = buildMediaItem(liveEntry, artworkBytes = bytes) ?: return@launch
                val replaced = runCatching {
                    liveController.replaceMediaItem(targetIndex, updated)
                }.isSuccess
                if (replaced) artworkEmbeddedUids += entry.uid
            }
        }
    }

    private fun resetArtworkTracking() {
        artworkEmbeddedUids.clear()
        artworkClaimedUids.clear()
    }

    private fun trackFor(entry: QueueEntry): Track? = repository.data.value.track(entry.trackId)

    private fun isPlayable(track: Track): Boolean {
        val resolved = repository.data.value.track(track.id) ?: track
        return CloudPlayback.resolveSource(
            resolved,
            repository.audioFile(resolved),
            repository.data.value.cloud,
        ) != CloudPlaybackSource.Unplayable
    }

    private fun isPlayable(trackId: String): Boolean = repository.data.value.track(trackId)?.let(::isPlayable) == true

    private fun newUid(): String = "q-" + UUID.randomUUID().toString().replace("-", "").take(10)

    private fun updateTicker() {
        val c = controller
        val shouldTick = appForeground && c != null && snapshot.entries.isNotEmpty() &&
            (c.isPlaying || c.playbackState == Player.STATE_BUFFERING)
        if (shouldTick) startTicker() else stopTicker()
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch(main) {
            try {
                while (isActive) {
                    delay(TICK_MS)
                    val c = controller ?: break
                    if (!appForeground || !(c.isPlaying || c.playbackState == Player.STATE_BUFFERING)) break
                    publishPosition(c)
                    if (c.isPlaying && SystemClock.elapsedRealtime() - lastPersistAt >= POSITION_PERSIST_MS) {
                        persist()
                        val track = snapshot.currentEntry?.let { trackFor(it) }
                        Diagnostics.log("playback") {
                            "heartbeat track=${track?.id.orEmpty()} pos=${c.currentPosition} dur=${c.duration} " +
                                "queue=${snapshot.entries.size} ${Diagnostics.memorySummary()}"
                        }
                    }
                }
            } finally {
                if (tickerJob === coroutineContext[Job]) tickerJob = null
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun durationFor(c: MediaController): Long =
        c.duration.takeIf { it > 0 } ?: snapshot.currentEntry?.let { trackFor(it)?.durationMs } ?: 0L

    private fun publishPosition(c: MediaController) {
        val duration = durationFor(c)
        val rawPosition = c.currentPosition.coerceAtLeast(0L)
        val position = if (duration > 0) rawPosition.coerceAtMost(duration) else rawPosition
        val next = PlaybackPosition(
            positionMs = position,
            bufferedMs = c.bufferedPosition.coerceAtLeast(0L),
        )
        if (_position.value != next) _position.value = next
    }

    /**
     * Keeps the bounded next-track prefetch aligned with the current queue/player/cloud state.
     * Runs from [publish] (which follows every queue mutation, repeat/shuffle, transition and
     * play/pause change) and from the repository data collector. Signature dedupe avoids
     * recomputing or consulting the cache when nothing relevant changed.
     */
    private fun updateNextPrefetch() {
        val c = controller
        if (c == null) {
            lastPrefetchInputs = null
            nextTrackPrefetcher.cancel()
            return
        }
        val data = repository.data.value
        val cloud = data.cloud
        val currentEntry = snapshot.currentEntry
        val nextEntry = nextQueuedEntry(snapshot, snapshot.repeatMode)
        val nextTrack = nextEntry?.let { trackFor(it) }
        val active = currentEntry != null &&
            (c.playWhenReady || c.isPlaying) &&
            c.playbackState != Player.STATE_IDLE &&
            c.playbackState != Player.STATE_ENDED
        val inputs = PrefetchInputs(
            currentUid = currentEntry?.uid,
            currentTrackId = currentEntry?.trackId,
            nextUid = nextEntry?.uid,
            nextTrackId = nextTrack?.id,
            nextTrack = nextTrack,
            cloudEnabled = cloud.enabled,
            cloudBaseUrl = cloud.baseUrl,
            cloudToken = cloud.token,
            enabled = active,
        )
        if (inputs == lastPrefetchInputs) return
        // Only remember the inputs after update() returns, so an unexpected failure never
        // permanently dedupes a target and skips later updates.
        runCatching {
            nextTrackPrefetcher.update(
                nextEntry = nextEntry,
                nextTrack = nextTrack,
                cloud = cloud,
                enabled = active,
                currentTrackId = currentEntry?.trackId,
            )
        }.onSuccess {
            lastPrefetchInputs = inputs
        }.onFailure {
            lastPrefetchInputs = null
        }
    }

    private fun refreshAudioMode() {
        val data = repository.data.value
        val losslessAudio = data.settings.losslessAudio
        val entries = snapshot.entries
        val tracks = data.tracks
        if (lastAudioModeLossless == losslessAudio &&
            lastAudioModeEntries === entries &&
            lastAudioModeTracks === tracks
        ) {
            return
        }
        lastAudioModeLossless = losslessAudio
        lastAudioModeEntries = entries
        lastAudioModeTracks = tracks
        val mode = if (!losslessAudio) {
            PlaybackAudioMode.NORMALIZED_SEAMLESS
        } else {
            // Short-circuit on the first mismatched format instead of allocating a full signature
            // list for every entry on large queues.
            var first: String? = null
            var uniform = true
            for (entry in entries) {
                val track = data.track(entry.trackId) ?: continue
                val sig = PlaybackQueuePolicy.formatSignature(track)
                if (first == null) {
                    first = sig
                } else if (sig != first) {
                    uniform = false
                    break
                }
            }
            if (uniform) PlaybackAudioMode.LOSSLESS else PlaybackAudioMode.NORMALIZED_SEAMLESS
        }
        if (_audioMode.value != mode) _audioMode.value = mode
    }

    private fun publish() {
        refreshAudioMode()
        val c = controller
        if (c == null) {
            _state.value = PlayerState(connected = false)
            if (_position.value != PlaybackPosition()) _position.value = PlaybackPosition()
            stopTicker()
            updateNextPrefetch()
            return
        }
        val currentIndex = snapshot.currentIndex
        val currentEntry = snapshot.entries.getOrNull(currentIndex)
        val track = currentEntry?.let { trackFor(it) }
        val duration = durationFor(c)
        val newState = PlayerState(
            connected = true,
            currentTrackId = track?.id,
            queue = snapshot.entries,
            currentIndex = currentIndex,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            playWhenReady = c.playWhenReady,
            durationMs = duration,
            shuffle = snapshot.shuffle,
            repeatMode = snapshot.repeatMode,
            contextName = snapshot.contextName,
            contextId = snapshot.contextId,
        )
        if (_state.value != newState) _state.value = newState
        if (currentEntry == null) {
            if (_position.value != PlaybackPosition()) _position.value = PlaybackPosition()
        } else {
            publishPosition(c)
        }
        syncArtwork(currentIndex, currentEntry)
        updateTicker()
        updateNextPrefetch()
    }

    private fun persist() {
        val c = controller
        val pos = c?.currentPosition?.coerceAtLeast(0L) ?: snapshot.positionMs
        snapshot = snapshot.copy(positionMs = pos)
        lastPersistAt = SystemClock.elapsedRealtime()
        repository.savePlaybackSnapshot(snapshot)
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            Diagnostics.log("playback") {
                "isPlaying=$isPlaying track=${snapshot.currentEntry?.trackId.orEmpty()} position=${snapshot.positionMs}"
            }
            publish()
            persist()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            publish()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            Diagnostics.log("playback") { "state=$playbackState track=${snapshot.currentEntry?.trackId.orEmpty()}" }
            publish()
            if (playbackState == Player.STATE_ENDED) persist()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val uid = mediaItem?.mediaId
            if (uid != null && snapshot.entries.any { it.uid == uid }) {
                snapshot = snapshot.copy(currentUid = uid, positionMs = 0L)
                persist()
            }
            Diagnostics.log("playback") {
                "track transition reason=$reason uid=${uid.orEmpty()} track=${snapshot.currentEntry?.trackId.orEmpty()} " +
                    "queue=${snapshot.entries.size} ${Diagnostics.memorySummary()}"
            }
            publish()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                snapshot = snapshot.copy(positionMs = newPosition.positionMs.coerceAtLeast(0L))
                persist()
                Diagnostics.log("playback") { "seek position=${newPosition.positionMs}" }
            }
            publish()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (snapshot.repeatMode != repeatMode) {
                snapshot = snapshot.copy(repeatMode = repeatMode)
                persist()
            }
            Diagnostics.log("playback") { "repeatMode=$repeatMode" }
            publish()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            publish()
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback error", error)
            Diagnostics.logThrowable("playback", error, "player error track=${snapshot.currentEntry?.trackId.orEmpty()}")
            _error.value = strings["playback_manager.play_failed"]
            publish()
        }
    }

    companion object {
        private const val TAG = "PlaybackEngine"
        private const val TICK_MS = 250L
        // Queue state is persisted on play/pause, seeks, track changes and backgrounding; the
        // foreground ticker only needs an occasional checkpoint for a sudden process kill.
        private const val POSITION_PERSIST_MS = 30_000L
        private const val PREVIOUS_RESTART_THRESHOLD_MS = 3_000L
        private const val MAX_ARTWORK_BYTES = 2_000_000L
    }
}
