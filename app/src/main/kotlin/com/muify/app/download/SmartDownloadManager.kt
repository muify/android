package com.muify.app.download

import com.muify.app.cloud.CloudAudioFetcher
import com.muify.app.data.LibraryRepository
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.DownloadStatus
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.search.SmartTrackMatcher
import com.muify.app.torrent.SmartCandidateRanker
import com.muify.app.torrent.SmartSourceCandidate
import com.muify.app.torrent.SmartTorrentMatcher
import com.muify.app.torrent.TorrentEngine
import com.muify.app.torrent.TorrentFileTarget
import com.muify.app.torrent.TorrentPreview
import com.muify.app.torrent.TorrentSearchAggregator
import com.muify.app.torrent.TorrentSearchHit
import com.muify.app.torrent.TorrentSourceKind
import com.muify.app.torrent.TorrentTask
import com.muify.app.torrent.TorrentTaskStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

enum class SmartDownloadPhase { QUEUED, SEARCHING, DOWNLOADING, PAUSED, FAILED }

data class SmartDownloadState(
    val trackId: String,
    val phase: SmartDownloadPhase,
    val message: String,
    val sourceLabel: String = "",
    val qualityLabel: String = "",
    val progress: Float? = null,
) {
    val isActive: Boolean
        get() = phase == SmartDownloadPhase.QUEUED || phase == SmartDownloadPhase.SEARCHING || phase == SmartDownloadPhase.DOWNLOADING

    val isPaused: Boolean
        get() = phase == SmartDownloadPhase.PAUSED
}

/**
 * One-tap smart downloader. For a missing library track it checks the known direct URL, the
 * licensed Internet Archive resolver and the public music torrent indexes concurrently, ranks
 * every strong match (Hi-Res/lossless first), and silently downloads the single best result.
 * Failed torrent/HTTP candidates automatically fall through to the next ranked candidate. Manual
 * source choices live in the track's 3-dot menu instead of interrupting this flow.
 *
 * Bulk controls coordinate both engines and this manager's own queue:
 * - [pauseAll] parks pending/resolving sessions and pauses active HTTP + torrent tasks.
 * - [resumeAll] unparks smart sessions/queue and resumes paused HTTP + torrent tasks.
 * - [stopAll] invalidates in-flight resolutions (generation token), clears smart state, and stops
 *   active + paused HTTP/torrent tasks so a later request starts cleanly.
 */
class SmartDownloadManager(
    private val repository: LibraryRepository,
    private val legalResolver: LegalSourceResolver,
    private val torrentSearch: TorrentSearchAggregator,
    private val downloads: DownloadEngine,
    private val torrents: TorrentEngine,
    private val scope: CoroutineScope,
    private val now: () -> Long = { System.currentTimeMillis() },
    /**
     * Optional Muify Cloud hook: when cloud downloads are enabled and the track has cloud audio,
     * it is tried before the legal Internet Archive / torrent pipeline. Null in tests/offline.
     */
    private val cloudAudio: CloudAudioFetcher? = null,
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()
    private val _states = MutableStateFlow<Map<String, SmartDownloadState>>(emptyMap())
    val states: StateFlow<Map<String, SmartDownloadState>> = _states.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private enum class ActiveKind { HTTP, TORRENT }

    private enum class HttpStartOutcome { STARTED, PAUSED, STOPPED }

    private class Session(val trackId: String) {
        var candidates: List<SmartSourceCandidate> = emptyList()
        var index: Int = -1
        var activeKind: ActiveKind? = null
        var activeId: String? = null
        var metadataDeadline: Long = 0L
        var lastFailure: String? = null
        var resolving: Boolean = false
        var resolved: Boolean = false
        var launching: Boolean = false
        var parked: Boolean = false
        var pendingFailure: String? = null
        var startToken: Long = 0L

        /** Undo the last index increment so a paused-before-start candidate is retried on resume. */
        fun rollbackCandidate() {
            index = (index - 1).coerceAtLeast(-1)
        }
    }

    private val lock = Any()
    private val sessions = LinkedHashMap<String, Session>()
    private val pending = ArrayDeque<String>()
    private val handledTorrentIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var paused = false
    private var generation = 0L
    private var heartbeatJob: Job? = null

    private data class TorrentSnapshotKey(
        val id: String,
        val status: TorrentTaskStatus,
        val metadataReady: Boolean,
        val progressPercent: Int,
        val hasTotal: Boolean,
        val error: String?,
        val selectedAudioCount: Int,
    )

    init {
        scope.launch {
            downloads.tasks.collect { tasks -> onDownloadTasks(tasks) }
        }
        scope.launch {
            // Ignore rate/peer-only updates from TorrentEngine so SmartDownloadManager does not
            // recompute file lists and quality labels every second during downloads.
            torrents.tasks
                .distinctUntilChanged { old, new -> torrentKey(old) == torrentKey(new) }
                .collect { tasks -> onTorrentTasks(tasks) }
        }
    }

    private fun torrentKey(tasks: List<TorrentTask>): List<TorrentSnapshotKey> =
        tasks.map { task ->
            TorrentSnapshotKey(
                id = task.id,
                status = task.status,
                metadataReady = task.metadataReady,
                progressPercent = (task.progress * 100f).toInt().coerceIn(0, 100),
                hasTotal = task.totalBytes > 0L,
                error = task.error,
                selectedAudioCount = task.selectedFileIndices.size,
            )
        }

    /**
     * Deadline-driven watchdog for smart torrent metadata timeouts. Sleeps until the earliest
     * pending deadline (capped at [SMART_TORRENT_WATCHDOG_MS]) instead of waking every 2 seconds.
     */
    private fun ensureHeartbeat() {
        synchronized(lock) {
            if (heartbeatJob?.isActive == true || !hasActiveTorrentSessionsLocked()) return
            heartbeatJob = scope.launch {
                try {
                    while (true) {
                        val waitMs = synchronized(lock) { nextDeadlineWaitMsLocked() } ?: break
                        delay(waitMs)
                        val active = synchronized(lock) { hasActiveTorrentSessionsLocked() }
                        if (!active) break
                        onTorrentTasks(torrents.tasks.value)
                    }
                } finally {
                    val current = coroutineContext[Job]
                    synchronized(lock) { if (heartbeatJob === current) heartbeatJob = null }
                }
            }
        }
    }

    private fun nextDeadlineWaitMsLocked(): Long? {
        if (paused) return null
        val activeSessions = sessions.values.filter { it.activeKind == ActiveKind.TORRENT && !it.parked }
        if (activeSessions.isEmpty()) return null
        val earliest = activeSessions.mapNotNull { it.metadataDeadline.takeIf { d -> d > 0L } }.minOrNull()
        return if (earliest != null) {
            (earliest - now()).coerceIn(500L, SMART_TORRENT_WATCHDOG_MS)
        } else {
            SMART_TORRENT_WATCHDOG_MS
        }
    }

    private fun cancelHeartbeat() {
        synchronized(lock) {
            heartbeatJob?.cancel()
            heartbeatJob = null
        }
    }

    private fun hasActiveTorrentSessionsLocked(): Boolean =
        !paused && sessions.values.any { it.activeKind == ActiveKind.TORRENT && !it.parked }

    /** Queues one track for smart resolution. Ignored while already queued/active. */
    fun request(trackId: String) {
        val track = repository.data.value.track(trackId)
        if (track == null) return
        if (isPlayable(track)) {
            _messages.tryEmit(strings["smart.already_on_device"])
            return
        }
        val shouldPump: Boolean
        synchronized(lock) {
            if (sessions.containsKey(trackId) || pending.contains(trackId)) return
            pending.addLast(trackId)
            val held = paused
            updateState(
                SmartDownloadState(
                    trackId = trackId,
                    phase = if (held) SmartDownloadPhase.PAUSED else SmartDownloadPhase.QUEUED,
                    message = if (held) strings["smart.paused"] else strings["smart.waiting"],
                ),
            )
            shouldPump = !held
        }
        if (shouldPump) pumpQueue()
    }

    fun requestAll(trackIds: List<String>) {
        trackIds.forEach { id -> request(id) }
    }

    /** True for torrent tasks started by the smart downloader (used to avoid duplicate messages). */
    fun handlesTorrent(taskId: String): Boolean =
        taskId in handledTorrentIds || synchronized(lock) {
            sessions.values.any { it.activeKind == ActiveKind.TORRENT && it.activeId == taskId }
        }

    // ---------------------------------------------------------------------------------------------
    // Bulk controls
    // ---------------------------------------------------------------------------------------------

    /**
     * Pauses all smart work plus every active HTTP and torrent task. Returns the total number of
     * tasks/queue items paused (engine tasks + smart pending/resolving sessions).
     */
    suspend fun pauseAll(): Int {
        var smartOnly = 0
        synchronized(lock) {
            paused = true
            for (trackId in pending) {
                updateState(pausedStateFor(trackId))
                smartOnly++
            }
            for (session in sessions.values) {
                session.metadataDeadline = 0L
                if (session.activeKind == null) smartOnly++
                updateState(pausedStateFor(session.trackId))
            }
        }
        cancelHeartbeat()
        val httpPaused = downloads.pauseAll()
        val torrentPaused = torrents.pauseAllActive()
        // Catch any HTTP task that a racing smart start enqueued just after pauseAll's snapshot.
        val extraHttp = reconcilePausedHttpSessions()
        return httpPaused + torrentPaused + extraHttp + smartOnly
    }

    /**
     * Resumes paused HTTP + torrent tasks and unparks smart sessions/pending queue.
     * Returns the total number of resumed tasks/sessions (attempted).
     */
    suspend fun resumeAll(): Int {
        val pendingToRestore = ArrayList<String>()
        val restartIds = ArrayList<String>()
        var resolvingCount = 0
        var continuingCount = 0
        val wasPaused: Boolean
        synchronized(lock) {
            wasPaused = paused
            paused = false
            if (wasPaused) {
                for (session in sessions.values) {
                    when (session.activeKind) {
                        ActiveKind.HTTP -> session.metadataDeadline = now() + SMART_START_TIMEOUT_MS
                        ActiveKind.TORRENT -> session.metadataDeadline = now() + SMART_METADATA_TIMEOUT_MS
                        null -> when {
                            session.resolving -> {
                                resolvingCount++
                                if (_states.value[session.trackId]?.phase == SmartDownloadPhase.PAUSED) {
                                    updateState(
                                        SmartDownloadState(
                                            trackId = session.trackId,
                                            phase = SmartDownloadPhase.SEARCHING,
                                            message = strings["smart.finding"],
                                        ),
                                    )
                                }
                            }
                            session.launching -> continuingCount++
                            else -> {
                                session.parked = false
                                restartIds += session.trackId
                            }
                        }
                    }
                }
                for (trackId in pending) {
                    pendingToRestore += trackId
                    updateState(
                        SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.QUEUED,
                            message = strings["smart.waiting"],
                        ),
                    )
                }
            }
        }
        val httpResumed = downloads.resumeAllPaused()
        val torrentResumed = torrents.resumeAllPaused()
        var restarted = 0
        for (trackId in restartIds) {
            var shouldStart = false
            var needsResolve = false
            var failureMessage: String? = null
            var target: Session? = null
            synchronized(lock) {
                val session = sessions[trackId]
                if (session != null && !paused && !session.resolving && session.activeKind == null && !session.launching) {
                    target = session
                    session.parked = false
                    val pendingFailure = session.pendingFailure
                    if (pendingFailure != null) {
                        session.pendingFailure = null
                        failureMessage = pendingFailure
                    } else if (!session.resolved) {
                        needsResolve = true
                    } else {
                        shouldStart = true
                    }
                }
            }
            val session = target
            if (session != null && failureMessage != null) {
                restarted++
                failSession(trackId, failureMessage.orEmpty(), session)
            } else if (session != null && shouldStart) {
                restarted++
                startNextCandidate(trackId, session)
            } else if (needsResolve) {
                restarted++
                scope.launch { resolveAndStart(trackId, session) }
            }
        }
        if (wasPaused) pumpQueue()
        ensureHeartbeat()
        val smartResumed = pendingToRestore.size + resolvingCount + continuingCount + restarted
        return httpResumed + torrentResumed + smartResumed
    }

    /**
     * Stops all smart work and every active/paused HTTP + torrent task. In-flight candidate
     * resolutions are invalidated so they cannot start downloads or write state afterwards.
     * A later [request] works normally. Returns the total number stopped.
     */
    suspend fun stopAll(): Int {
        val smartCleared: Int
        synchronized(lock) {
            generation++
            paused = false
            smartCleared = pending.size + sessions.values.count { it.activeKind == null }
            pending.clear()
            sessions.clear()
            handledTorrentIds.clear()
            _states.value = emptyMap()
            heartbeatJob?.cancel()
            heartbeatJob = null
        }
        val httpStopped = downloads.stopAll(includePaused = true)
        val torrentStopped = torrents.stopAllActive(includePaused = true)
        return httpStopped + torrentStopped + smartCleared
    }

    private fun reconcilePausedHttpSessions(): Int {
        val sessionIds = synchronized(lock) {
            sessions.values.filter { it.activeKind == ActiveKind.HTTP }.map { it.trackId }
        }
        if (sessionIds.isEmpty()) return 0
        val tasks = downloads.tasks.value
        var extra = 0
        for (trackId in sessionIds) {
            val task = tasks.firstOrNull { it.trackId == trackId }
            if (task != null && task.isActive && downloads.pause(trackId)) {
                extra++
                synchronized(lock) {
                    val session = sessions[trackId]
                    if (session != null && session.activeKind == ActiveKind.HTTP) {
                        session.metadataDeadline = 0L
                        updateState(pausedStateFor(trackId))
                    }
                }
            }
        }
        return extra
    }

    // ---------------------------------------------------------------------------------------------
    // Queue pumping and resolution
    // ---------------------------------------------------------------------------------------------

    private fun pumpQueue(): Int {
        val toStart = ArrayList<Pair<String, Session>>()
        synchronized(lock) {
            if (paused) return 0
            while (sessions.size < MAX_ACTIVE_SESSIONS && pending.isNotEmpty()) {
                val trackId = pending.removeFirst()
                val track = repository.data.value.track(trackId)
                if (track == null || isPlayable(track)) {
                    _states.update { it - trackId }
                    continue
                }
                val session = Session(trackId)
                sessions[trackId] = session
                toStart += trackId to session
            }
        }
        toStart.forEach { (trackId, session) ->
            scope.launch { resolveAndStart(trackId, session) }
        }
        return toStart.size
    }

    private suspend fun resolveAndStart(trackId: String, expected: Session? = null) {
        var activeSession: Session? = null
        var myGeneration = 0L
        synchronized(lock) {
            val current = sessions[trackId] ?: return
            if (expected != null && current !== expected) return
            activeSession = current
            myGeneration = generation
            if (paused) {
                current.parked = true
                updateState(pausedStateFor(trackId))
                return
            }
            current.resolving = true
            current.parked = false
            updateState(
                SmartDownloadState(
                    trackId = trackId,
                    phase = SmartDownloadPhase.SEARCHING,
                    message = strings["smart.finding"],
                ),
            )
        }
        val session = activeSession ?: return
        try {
            val track = repository.data.value.track(trackId)
            if (track == null || isPlayable(track)) {
                finishSession(trackId, session)
                return
            }
            if (tryCloudAudio(trackId, session, track)) return
            val candidates = resolveCandidates(track)
            var outcome = 0 // 0 continue, 1 parked, 2 gone, 3 empty failure
            synchronized(lock) {
                if (sessions[trackId] !== session || generation != myGeneration) {
                    outcome = 2
                } else {
                    session.resolving = false
                    session.resolved = true
                    session.candidates = candidates
                    session.index = -1
                    if (paused) {
                        session.parked = true
                        session.pendingFailure = if (candidates.isEmpty()) noMatchMessage(trackId) else null
                        updateState(pausedStateFor(trackId))
                        outcome = 1
                    } else if (candidates.isEmpty()) {
                        outcome = 3
                    }
                }
            }
            when (outcome) {
                1, 2 -> return
                3 -> {
                    failSession(trackId, noMatchMessage(trackId), session)
                    return
                }
            }
            synchronized(lock) {
                if (sessions[trackId] === session && !paused && _states.value[trackId]?.phase == SmartDownloadPhase.PAUSED) {
                    updateState(
                        SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.SEARCHING,
                            message = strings["smart.finding"],
                        ),
                    )
                }
            }
            startNextCandidate(trackId, session)
        } catch (cancelled: CancellationException) {
            finishSession(trackId, session)
            throw cancelled
        } catch (error: Throwable) {
            val title = repository.data.value.track(trackId)?.title ?: strings["smart.this_track"]
            val reason = error.message?.takeIf { it.isNotBlank() } ?: strings["smart.sources_unavailable"]
            val message = strings.format("smart.failed_for_track", title, reason)
            var shouldFail = false
            synchronized(lock) {
                if (sessions[trackId] === session && generation == myGeneration) {
                    session.resolving = false
                    if (paused) {
                        session.parked = true
                        session.pendingFailure = message
                        updateState(pausedStateFor(trackId))
                    } else {
                        shouldFail = true
                    }
                }
            }
            if (shouldFail) failSession(trackId, message, session)
        }
    }

    private fun noMatchMessage(trackId: String): String {
        val title = repository.data.value.track(trackId)?.title ?: strings["smart.this_track"]
        return strings.format("smart.no_match", title)
    }

    /**
     * Tries the Muify Cloud archive first when the user enabled cloud downloads and this track
     * carries cloud audio. Returns true when the session was completed (or removed) so the
     * regular pipeline must not run; false falls through to Internet Archive / torrents.
     */
    private suspend fun tryCloudAudio(trackId: String, session: Session, track: Track): Boolean {
        val fetcher = cloudAudio ?: return false
        val cloud = repository.data.value.cloud
        if (!cloud.enabled || cloud.token.isBlank()) return false
        if (track.cloudTrackId.isNullOrBlank() || !track.cloudAudioAvailable) return false
        val canTry = synchronized(lock) {
            sessions[trackId] === session && !paused
        }
        if (!canTry) return false
        updateStateIfSession(
            session,
            SmartDownloadState(
                trackId = trackId,
                phase = SmartDownloadPhase.DOWNLOADING,
                message = strings["smart.cloud.downloading"],
                sourceLabel = strings["smart.source.cloud"],
                progress = null,
            ),
        )
        var lastPercent = -1
        val onCloudProgress: (Long, Long) -> Unit = { downloadedBytes, totalBytes ->
            if (totalBytes > 0L) {
                val percent = ((downloadedBytes.coerceAtLeast(0L) * 100L) / totalBytes).toInt().coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    val allowed = synchronized(lock) { sessions[trackId] === session && !paused }
                    if (allowed) {
                        updateStateIfSession(
                            session,
                            SmartDownloadState(
                                trackId = trackId,
                                phase = SmartDownloadPhase.DOWNLOADING,
                                message = strings.format("smart.cloud.downloading_percent", percent),
                                sourceLabel = strings["smart.source.cloud"],
                                progress = percent / 100f,
                            ),
                        )
                    }
                }
            }
        }
        val downloaded = try {
            fetcher.downloadCloudAudioForTrack(track, onCloudProgress)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
        val latest = repository.data.value.track(trackId)
        if (latest == null) {
            finishSession(trackId, session)
            return true
        }
        if (downloaded && isPlayable(latest)) {
            completeSession(trackId, strings.format("smart.downloaded_with_label", latest.title, strings["smart.source.cloud"]), session)
            return true
        }
        val pausedNow = synchronized(lock) { paused && sessions[trackId] === session }
        if (pausedNow) {
            updateStateIfSession(session, pausedStateFor(trackId))
        } else {
            updateStateIfSession(
                session,
                SmartDownloadState(
                    trackId = trackId,
                    phase = SmartDownloadPhase.SEARCHING,
                    message = strings["smart.finding"],
                ),
            )
        }
        return false
    }

    private suspend fun resolveCandidates(track: Track): List<SmartSourceCandidate> = coroutineScope {
        val explicitUrl = track.downloadUrl?.takeIf { it.isNotBlank() }
            ?: track.sourceUrl?.takeIf { track.source == SourceKind.DIRECT && it.isNotBlank() }
        val direct = explicitUrl?.let { url ->
            val label = if (track.source == SourceKind.ARCHIVE) strings["smart.source.archive"] else strings["smart.source.direct"]
            SmartSourceCandidate.Direct(track = track.copy(downloadUrl = url), url = url, providerLabel = label)
        }
        val archiveAsync = async {
            // Automatic best-match download considers every explicitly licensed Internet Archive
            // item (CC BY/BY-SA/CC0/PD as well as NC/ND for personal listening), matching the
            // user-directed all-sources behavior. Manual sheets keep the permissive-only filter.
            // Bounded so slow IA search/metadata can never hold up the whole one-tap download.
            withTimeoutOrNull(ARCHIVE_RESOLVE_TIMEOUT_MS) {
                runCatching { legalResolver.findMatches(track, limit = 4, permissiveOnly = false) }.getOrDefault(emptyList())
            } ?: emptyList()
        }
        val torrentAsync = async {
            runCatching { searchTorrents(track) }.getOrDefault(emptyList())
        }
        val archiveCandidates = archiveAsync.await()
            .filter { it.pinAllowed }
            .mapNotNull { match -> archiveCandidate(track, match) }
        val torrentCandidates = SmartTorrentMatcher.rank(
            track,
            torrentAsync.await().distinctBy { it.infoHash.lowercase() },
        ).take(MAX_TORRENT_CANDIDATES).map { (hit, match) -> SmartSourceCandidate.Torrent(hit, match) }
        SmartCandidateRanker.rank(listOfNotNull(direct) + archiveCandidates + torrentCandidates)
    }

    private suspend fun searchTorrents(track: Track): List<TorrentSearchHit> {
        // Torrents stay disabled by default on the phone; cloud/legal sources still run.
        if (!repository.data.value.settings.torrentsEnabled) return emptyList()
        val artist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        val title = track.title.trim()
        val albumRaw = track.albumTitle.trim()
        val album = SmartTrackMatcher.albumCoreTokens(albumRaw).joinToString(" ").ifBlank { albumRaw }
        val queries = buildList {
            if (artist.isNotBlank() && title.isNotBlank()) add("$artist $title") else if (title.isNotBlank()) add(title)
            if (artist.isNotBlank() && album.isNotBlank() &&
                !album.equals("unknown album", ignoreCase = true) &&
                !album.equals("unknown", ignoreCase = true) &&
                !album.equals(title, ignoreCase = true)
            ) {
                add("$artist $album")
            }
        }.distinctBy { it.lowercase() }.take(2)
        if (queries.isEmpty()) return emptyList()
        return coroutineScope {
            queries.map { query ->
                async {
                    runCatching { torrentSearch.search(query, limit = 40).hits }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }
    }

    private fun archiveCandidate(track: Track, match: LegalSourceMatch): SmartSourceCandidate.Archive? {
        val archiveTrack = match.archiveTrack
        val url = archiveTrack.downloadUrl?.takeIf { it.isNotBlank() } ?: return null
        val attached = track.copy(
            downloadUrl = url,
            source = SourceKind.ARCHIVE,
            sourceUrl = archiveTrack.sourceUrl,
            license = archiveTrack.license,
            attribution = archiveTrack.attribution,
            coverUrl = track.coverUrl ?: archiveTrack.coverUrl,
            year = track.year ?: archiveTrack.year,
        )
        return SmartSourceCandidate.Archive(
            attachedTrack = attached,
            url = url,
            matchScore = match.match.score,
            confidence = match.match.confidence,
            matchSummary = match.match.reasons.joinToString(" · "),
        )
    }

    private fun startNextCandidate(trackId: String, expected: Session? = null) {
        var failureMessage: String? = null
        var chosen: SmartSourceCandidate? = null
        var startToken = 0L
        var session: Session? = null
        synchronized(lock) {
            val current = sessions[trackId] ?: return
            if (expected != null && current !== expected) return
            session = current
            if (paused) {
                current.parked = true
                updateState(pausedStateFor(trackId))
                return
            }
            if (current.launching) return
            val pendingFailure = current.pendingFailure
            if (pendingFailure != null) {
                current.pendingFailure = null
                current.parked = false
                failureMessage = pendingFailure
                return@synchronized
            }
            val nextIndex = current.index + 1
            val next = current.candidates.getOrNull(nextIndex)
            if (next == null) {
                val title = repository.data.value.track(trackId)?.title ?: strings["smart.this_track"]
                failureMessage = current.lastFailure?.let { reason ->
                    strings.format("smart.auto_failed_detail", title, reason)
                } ?: strings.format("smart.auto_failed", title)
                current.parked = false
            } else {
                current.index = nextIndex
                current.activeKind = null
                current.activeId = null
                current.metadataDeadline = 0L
                current.launching = true
                current.parked = false
                startToken = ++current.startToken
                chosen = next
            }
        }
        val activeSession = session
        if (failureMessage != null && activeSession != null) {
            failSession(trackId, failureMessage.orEmpty(), activeSession)
            return
        }
        val candidate = chosen ?: return
        if (activeSession == null) return
        val token = startToken
        scope.launch {
            try {
                when (candidate) {
                    is SmartSourceCandidate.Direct, is SmartSourceCandidate.Archive -> startHttp(trackId, activeSession, candidate, token)
                    is SmartSourceCandidate.Torrent -> startTorrent(trackId, activeSession, candidate, token)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val reason = error.message?.takeIf { it.isNotBlank() } ?: strings["smart.reason.start_failed"]
                var retryNext = false
                synchronized(lock) {
                    if (sessions[trackId] !== activeSession || activeSession.startToken != token) return@launch
                    if (activeSession.activeKind == ActiveKind.HTTP) return@launch
                    if (activeSession.activeKind == ActiveKind.TORRENT && activeSession.activeId != null) return@launch
                    activeSession.launching = false
                    activeSession.lastFailure = reason
                    activeSession.activeKind = null
                    activeSession.activeId = null
                    if (paused) {
                        activeSession.parked = true
                    } else {
                        retryNext = true
                    }
                }
                if (retryNext) startNextCandidate(trackId, activeSession)
            }
        }
    }

    private suspend fun startHttp(
        trackId: String,
        session: Session,
        candidate: SmartSourceCandidate,
        token: Long,
    ) {
        val track = when (candidate) {
            is SmartSourceCandidate.Direct -> candidate.track
            is SmartSourceCandidate.Archive -> candidate.attachedTrack
            is SmartSourceCandidate.Torrent -> return
        }
        val url = when (candidate) {
            is SmartSourceCandidate.Direct -> candidate.url
            is SmartSourceCandidate.Archive -> candidate.url
            is SmartSourceCandidate.Torrent -> return
        }
        val label = candidate.sourceLabel
        val quality = candidate.qualityLabel
        val accepted = synchronized(lock) {
            if (sessions[trackId] !== session || session.startToken != token) return
            if (paused) {
                session.launching = false
                session.parked = true
                session.rollbackCandidate()
                updateState(pausedStateFor(trackId))
                false
            } else {
                session.activeKind = ActiveKind.HTTP
                session.activeId = trackId
                session.metadataDeadline = now() + SMART_START_TIMEOUT_MS
                session.launching = false
                true
            }
        }
        if (!accepted) return
        downloads.enqueue(track, url, label)
        // Post-enqueue checks catch a pause or Stop all racing with the enqueue above.
        val outcome = synchronized(lock) {
            when {
                sessions[trackId] !== session || session.startToken != token -> HttpStartOutcome.STOPPED
                paused -> {
                    session.metadataDeadline = 0L
                    HttpStartOutcome.PAUSED
                }
                else -> HttpStartOutcome.STARTED
            }
        }
        when (outcome) {
            HttpStartOutcome.STOPPED -> {
                // Remove the stray task unless a newer smart session already owns this track.
                val ownsNewSession = synchronized(lock) {
                    val current = sessions[trackId]
                    current != null && current !== session
                }
                if (!ownsNewSession) downloads.removeTask(trackId)
            }
            HttpStartOutcome.PAUSED -> {
                downloads.pause(trackId)
                synchronized(lock) {
                    if (sessions[trackId] === session) updateState(pausedStateFor(trackId))
                }
            }
            HttpStartOutcome.STARTED -> {
                synchronized(lock) {
                    if (sessions[trackId] === session && session.startToken == token) {
                        updateState(
                            SmartDownloadState(
                                trackId = trackId,
                                phase = SmartDownloadPhase.DOWNLOADING,
                                message = strings.format("smart.downloading_from", label),
                                sourceLabel = label,
                                qualityLabel = quality,
                                progress = 0f,
                            ),
                        )
                    }
                }
            }
        }
    }

    private suspend fun startTorrent(
        trackId: String,
        session: Session,
        candidate: SmartSourceCandidate.Torrent,
        token: Long,
    ) {
        val track = repository.data.value.track(trackId)
        if (track == null) {
            synchronized(lock) {
                if (sessions[trackId] === session && session.startToken == token) session.launching = false
            }
            return
        }
        val hit = candidate.hit
        val magnet = hit.magnetUri?.takeIf { it.isNotBlank() }
        if (magnet == null) {
            // No magnet (rare): fall through to the next ranked candidate.
            synchronized(lock) {
                if (sessions[trackId] !== session || session.startToken != token) return
                session.launching = false
                session.lastFailure = strings["smart.reason.no_magnet"]
                session.activeKind = null
                session.activeId = null
            }
            startNextCandidate(trackId, session)
            return
        }
        val preview = TorrentPreview(
            sourceKind = TorrentSourceKind.MAGNET,
            name = hit.title.take(160),
            infoHash = hit.infoHash.lowercase(),
            magnetUri = magnet,
            sourceUri = magnet,
            suggestedOrigin = hit.providerName,
            sourcePageUrl = hit.sourceUrl,
        )
        val sourceLabel = listOf(hit.providerName, candidate.qualityLabel).filter { it.isNotBlank() }.joinToString(" · ")
        val accepted = synchronized(lock) {
            if (sessions[trackId] !== session || session.startToken != token) return
            if (paused) {
                session.launching = false
                session.parked = true
                session.rollbackCandidate()
                updateState(pausedStateFor(trackId))
                false
            } else {
                session.activeKind = ActiveKind.TORRENT
                session.activeId = null
                session.metadataDeadline = now() + SMART_METADATA_TIMEOUT_MS
                session.launching = false
                true
            }
        }
        if (!accepted) return
        synchronized(lock) {
            if (sessions[trackId] === session && !paused) {
                updateState(
                    SmartDownloadState(
                        trackId = trackId,
                        phase = SmartDownloadPhase.DOWNLOADING,
                        message = strings["smart.finding_torrent"],
                        sourceLabel = hit.providerName,
                        qualityLabel = candidate.qualityLabel,
                        progress = null,
                    ),
                )
            }
        }
        val task = torrents.addTorrent(
            preview = preview,
            selectedFileIndices = null,
            originLabel = hit.providerName,
            sourcePageUrl = hit.sourceUrl,
            attribution = hit.providerName,
            attachTrackId = trackId,
            targetMatch = TorrentFileTarget.fromTrack(track),
            allowSingleFileFallback = candidate.match.titleMatched,
        )
        handledTorrentIds += task.id
        var stopped = false
        var pausedNow = false
        synchronized(lock) {
            if (sessions[trackId] !== session || session.startToken != token) {
                stopped = true
            } else {
                session.activeId = task.id
                session.metadataDeadline = if (task.metadataReady) 0L else now() + SMART_METADATA_TIMEOUT_MS
                if (paused) {
                    pausedNow = true
                    session.metadataDeadline = 0L
                }
            }
        }
        if (stopped) {
            // Stop all (or a replacement session) won the race while addTorrent was in flight.
            handledTorrentIds.remove(task.id)
            runCatching { torrents.cancelTask(task.id) }
            runCatching { torrents.removeTask(task.id) }
            return
        }
        if (pausedNow) {
            runCatching { torrents.pauseTask(task.id) }
            synchronized(lock) {
                if (sessions[trackId] === session) updateState(pausedStateFor(trackId))
            }
            return
        }
        synchronized(lock) {
            if (sessions[trackId] === session) {
                updateState(
                    SmartDownloadState(
                        trackId = trackId,
                        phase = SmartDownloadPhase.DOWNLOADING,
                        message = if (task.metadataReady) strings["smart.downloading_best"] else strings["smart.finding_torrent"],
                        sourceLabel = hit.providerName,
                        qualityLabel = candidate.qualityLabel,
                        progress = null,
                    ),
                )
            }
        }
        // The task may already have advanced before the observer attached to this emission.
        onTorrentTasks(torrents.tasks.value)
    }

    // ---------------------------------------------------------------------------------------------
    // Observers
    // ---------------------------------------------------------------------------------------------

    private fun onDownloadTasks(tasks: List<com.muify.app.model.DownloadTask>) {
        val snapshot = synchronized(lock) { sessions.values.toList() }
        for (session in snapshot) {
            if (session.activeKind != ActiveKind.HTTP) continue
            val trackId = session.trackId
            val task = tasks.firstOrNull { it.trackId == trackId } ?: continue
            val prev = _states.value[trackId]
            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    if (session.metadataDeadline > 0L && task.status == DownloadStatus.QUEUED && now() > session.metadataDeadline) {
                        // Never started (e.g. Wi-Fi-only guard). Fall through to the next candidate.
                        scope.launch { runCatching { downloads.removeTask(trackId) } }
                        failActive(trackId, ActiveKind.HTTP, trackId, task.error ?: strings["smart.reason.didnt_start"])
                        continue
                    }
                    if (task.status == DownloadStatus.RUNNING) {
                        synchronized(lock) { if (sessions[trackId] === session) session.metadataDeadline = 0L }
                    }
                    updateStateIfSession(
                        session,
                        SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.DOWNLOADING,
                            message = strings.format("smart.downloading_from", prev?.sourceLabel ?: strings["smart.source.generic"]),
                            sourceLabel = prev?.sourceLabel.orEmpty(),
                            qualityLabel = prev?.qualityLabel.orEmpty(),
                            progress = task.progress,
                        ),
                    )
                }
                DownloadStatus.PAUSED -> {
                    synchronized(lock) {
                        if (sessions[trackId] === session) session.metadataDeadline = 0L
                    }
                    updateStateIfSession(
                        session,
                        (prev?.asPausedLocalized() ?: SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.PAUSED,
                            message = strings["smart.paused"],
                        )).copy(
                            sourceLabel = prev?.sourceLabel.orEmpty(),
                            qualityLabel = prev?.qualityLabel.orEmpty(),
                            progress = prev?.progress ?: task.progress,
                        ),
                    )
                }
                DownloadStatus.COMPLETED -> {
                    val title = repository.data.value.track(trackId)?.title ?: strings["smart.track_generic"]
                    val label = listOf(prev?.sourceLabel.orEmpty(), prev?.qualityLabel.orEmpty())
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    val message = if (label.isNotBlank()) {
                        strings.format("smart.downloaded_with_label", title, label)
                    } else {
                        strings.format("smart.downloaded", title)
                    }
                    completeSession(trackId, message, session)
                }
                DownloadStatus.FAILED -> {
                    val reason = task.error?.takeIf { it.isNotBlank() } ?: strings["smart.reason.download_failed"]
                    failActive(trackId, ActiveKind.HTTP, trackId, reason)
                    scope.launch { runCatching { downloads.removeTask(trackId) } }
                }
                DownloadStatus.CANCELLED -> {
                    val removed = synchronized(lock) {
                        if (sessions[trackId] === session) {
                            sessions.remove(trackId)
                            _states.update { it - trackId }
                            true
                        } else {
                            false
                        }
                    }
                    if (removed) pumpQueue()
                }
            }
        }
    }

    private fun onTorrentTasks(tasks: List<TorrentTask>) {
        ensureHeartbeat()
        val snapshot = synchronized(lock) { sessions.values.toList() }
        for (session in snapshot) {
            if (session.activeKind != ActiveKind.TORRENT) continue
            val taskId = session.activeId ?: continue
            val trackId = session.trackId
            val task = tasks.firstOrNull { it.id == taskId }
            if (task == null) {
                // Removed by the user from the torrent sheet.
                synchronized(lock) {
                    if (sessions[trackId] === session) {
                        session.activeKind = null
                        session.activeId = null
                    }
                }
                finishSession(trackId, session)
                continue
            }
            val prev = _states.value[trackId]
            when (task.status) {
                TorrentTaskStatus.FETCHING_METADATA, TorrentTaskStatus.CHECKING,
                TorrentTaskStatus.DOWNLOADING, TorrentTaskStatus.IMPORTING,
                -> {
                    if (!task.metadataReady && session.metadataDeadline > 0L && now() > session.metadataDeadline) {
                        val cleared = clearActive(trackId, ActiveKind.TORRENT, taskId)
                        session.lastFailure = strings["smart.reason.torrent_timeout"]
                        scope.launch { runCatching { torrents.cancelTask(taskId); torrents.removeTask(taskId) } }
                        if (cleared) startNextCandidate(trackId, session)
                        continue
                    }
                    if (task.metadataReady && session.metadataDeadline > 0L) {
                        synchronized(lock) { session.metadataDeadline = 0L }
                    }
                    val message = when {
                        task.status == TorrentTaskStatus.IMPORTING -> strings["smart.adding_to_library"]
                        !task.metadataReady || task.status == TorrentTaskStatus.FETCHING_METADATA -> strings["smart.finding_torrent"]
                        task.status == TorrentTaskStatus.CHECKING -> strings["smart.checking_torrent"]
                        else -> strings["smart.downloading_best"]
                    }
                    val actualQuality = task.selectedAudioFiles.singleOrNull()
                        ?.let { SmartCandidateRanker.fileQualityLabel(it.path) }
                        ?: prev?.qualityLabel.orEmpty()
                    updateStateIfSession(
                        session,
                        SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.DOWNLOADING,
                            message = message,
                            sourceLabel = prev?.sourceLabel ?: task.originLabel,
                            qualityLabel = actualQuality,
                            progress = if (task.metadataReady && task.totalBytes > 0L) task.progress else null,
                        ),
                    )
                }
                TorrentTaskStatus.COMPLETED -> {
                    val title = repository.data.value.track(trackId)?.title ?: task.targetMatchTitle ?: strings["smart.track_generic"]
                    val actualQuality = task.selectedAudioFiles.singleOrNull()
                        ?.let { SmartCandidateRanker.fileQualityLabel(it.path) }
                        ?: prev?.qualityLabel.orEmpty()
                    val label = listOf(prev?.sourceLabel ?: task.originLabel, actualQuality)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    val message = if (label.isNotBlank()) {
                        strings.format("smart.downloaded_with_label", title, label)
                    } else {
                        strings.format("smart.downloaded", title)
                    }
                    completeSession(trackId, message, session)
                }
                TorrentTaskStatus.FAILED -> {
                    val reason = task.error?.takeIf { it.isNotBlank() } ?: strings["smart.reason.torrent_failed"]
                    val cleared = clearActive(trackId, ActiveKind.TORRENT, taskId)
                    session.lastFailure = reason
                    scope.launch { runCatching { torrents.removeTask(taskId) } }
                    if (cleared) startNextCandidate(trackId, session)
                }
                TorrentTaskStatus.CANCELLED -> {
                    finishSession(trackId, session)
                }
                TorrentTaskStatus.PAUSED -> {
                    synchronized(lock) {
                        if (sessions[trackId] === session) session.metadataDeadline = 0L
                    }
                    updateStateIfSession(
                        session,
                        (prev?.asPausedLocalized() ?: SmartDownloadState(
                            trackId = trackId,
                            phase = SmartDownloadPhase.PAUSED,
                            message = strings["smart.paused"],
                        )).copy(
                            sourceLabel = prev?.sourceLabel ?: task.originLabel,
                            qualityLabel = prev?.qualityLabel.orEmpty(),
                            progress = prev?.progress ?: task.progress.takeIf { it > 0f },
                        ),
                    )
                }
            }
        }
    }

    private fun clearActive(trackId: String, kind: ActiveKind, activeId: String): Boolean = synchronized(lock) {
        val session = sessions[trackId] ?: return false
        if (session.activeKind != kind || session.activeId != activeId) return false
        session.activeKind = null
        session.activeId = null
        session.metadataDeadline = 0L
        true
    }

    private fun failActive(trackId: String, kind: ActiveKind, activeId: String, reason: String) {
        val session = synchronized(lock) { sessions[trackId] } ?: return
        val cleared = clearActive(trackId, kind, activeId)
        synchronized(lock) { session.lastFailure = reason }
        if (cleared) startNextCandidate(trackId, session)
    }

    private fun completeSession(trackId: String, message: String, expected: Session? = null) {
        val removed = synchronized(lock) {
            val current = sessions[trackId]
            if (current == null || (expected != null && current !== expected)) return
            sessions.remove(trackId)
            _states.update { it - trackId }
            true
        }
        if (!removed) return
        _messages.tryEmit(message)
        pumpQueue()
    }

    private fun finishSession(trackId: String, expected: Session? = null) {
        val removed = synchronized(lock) {
            val current = sessions[trackId]
            if (current == null || (expected != null && current !== expected)) return
            sessions.remove(trackId)
            _states.update { it - trackId }
            true
        }
        if (!removed) return
        pumpQueue()
    }

    private fun failSession(trackId: String, message: String, expected: Session? = null) {
        val removed = synchronized(lock) {
            val current = sessions[trackId]
            if (current == null || (expected != null && current !== expected)) return
            sessions.remove(trackId)
            updateState(
                SmartDownloadState(
                    trackId = trackId,
                    phase = SmartDownloadPhase.FAILED,
                    message = message,
                ),
            )
            true
        }
        if (!removed) return
        _messages.tryEmit(message)
        pumpQueue()
    }

    private fun updateState(state: SmartDownloadState) {
        _states.update { current ->
            if (current[state.trackId] == state) current else current + (state.trackId to state)
        }
    }

    private fun updateStateIfSession(session: Session, state: SmartDownloadState) {
        synchronized(lock) {
            if (sessions[session.trackId] !== session) return
            updateState(state)
        }
    }

    private fun SmartDownloadState.asPausedLocalized(): SmartDownloadState =
        asPaused().copy(message = strings["smart.paused"])

    private fun pausedStateFor(trackId: String): SmartDownloadState =
        _states.value[trackId]?.asPausedLocalized() ?: SmartDownloadState(
            trackId = trackId,
            phase = SmartDownloadPhase.PAUSED,
            message = strings["smart.paused"],
        )

    private fun isPlayable(track: Track): Boolean {
        val file = repository.audioFile(track) ?: return false
        return file.exists() && file.length() > 0L
    }

    companion object {
        private const val MAX_ACTIVE_SESSIONS = 2
        private const val MAX_TORRENT_CANDIDATES = 4
        private const val SMART_METADATA_TIMEOUT_MS = 30_000L
        private const val SMART_START_TIMEOUT_MS = 60_000L
        private const val ARCHIVE_RESOLVE_TIMEOUT_MS = 10_000L
        private const val SMART_TORRENT_WATCHDOG_MS = 10_000L
    }
}
