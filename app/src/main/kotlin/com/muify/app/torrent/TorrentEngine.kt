package com.muify.app.torrent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.muify.app.data.LibraryRepository
import com.muify.app.data.LocalFileImporter
import com.muify.app.data.LocalImportSource
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.SourceKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.LibTorrent
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.alert
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * BitTorrent engine for licensed / user-supplied content. Powered by libtorrent4j.
 *
 * Only audio files are selected by default; non-audio files are ignored so they are never
 * downloaded. Completed audio files are imported into Local Files (or attached to a pinned
 * library track) through [LocalFileImporter]. The engine never searches torrent indexes:
 * callers must supply a .torrent file, an Internet Archive torrent URL, or a magnet URI after
 * confirming they have the rights to the content.
 */
class TorrentEngine(
    private val context: Context,
    private val repository: LibraryRepository,
    private val localImporter: LocalFileImporter,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    private val _tasks = MutableStateFlow<List<TorrentTask>>(emptyList())
    val tasks: StateFlow<List<TorrentTask>> = _tasks.asStateFlow()

    private val rootDir = File(context.filesDir, "torrents")
    private val stateFile = File(rootDir, "tasks.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val persistLock = Any()
    private val engineMutex = Mutex()
    private val pollLock = Any()
    private var pollJob: Job? = null
    private var sessionManager: SessionManager? = null
    private val completing = ConcurrentHashMap.newKeySet<String>()
    private val metadataStartedAt = ConcurrentHashMap<String, Long>()
    private data class StallState(val doneBytes: Long, val sinceMs: Long)
    private val stallStates = ConcurrentHashMap<String, StallState>()
    private val appliedSelections = ConcurrentHashMap<String, Set<Int>>()
    @Volatile
    private var appForeground = true
    @Volatile
    private var lastPollLogAt = 0L

    /** Updates lifecycle visibility so background polling slows down and skips rate/peer churn. */
    fun setAppForeground(foreground: Boolean) {
        appForeground = foreground
    }

    init {
        restoreState()
    }

    // ---------------------------------------------------------------------------------------------
    // Inspection and adding
    // ---------------------------------------------------------------------------------------------

    /** Parses a .torrent's metadata without starting a download. Runs off the main thread. */
    suspend fun inspect(torrentBytes: ByteArray): TorrentPreview = withContext(io) {
        ensureNative()
        if (torrentBytes.isEmpty()) throw IllegalArgumentException(strings["torrent_manager.error.empty_torrent"])
        if (torrentBytes.size > MAX_TORRENT_BYTES) {
            throw IllegalArgumentException(strings["torrent_manager.error.torrent_too_large"])
        }
        val info = try {
            TorrentInfo(torrentBytes)
        } catch (error: Throwable) {
            throw IllegalArgumentException(strings["torrent_manager.error.invalid_torrent"], error)
        }
        if (!info.isValid()) throw IllegalArgumentException(strings["torrent_manager.error.invalid_torrent"])
        if (!info.hasV1()) throw IllegalArgumentException(strings["torrent_manager.error.v2_unsupported"])
        val storage = info.files()
        val pairs = ArrayList<Pair<String, Long>>(storage.numFiles())
        for (index in 0 until storage.numFiles()) {
            pairs += storage.filePath(index) to storage.fileSize(index)
        }
        val files = TorrentUtils.toFileEntries(pairs)
        if (files.isEmpty()) throw IllegalArgumentException(strings["torrent_manager.error.torrent_no_files"])
        val magnet = runCatching { info.makeMagnetUri() }.getOrNull().orEmpty().takeIf { it.isNotBlank() }
        TorrentPreview(
            sourceKind = TorrentSourceKind.TORRENT_FILE,
            name = info.name()?.takeIf { it.isNotBlank() } ?: "Torrent",
            infoHash = info.infoHash().toHex(),
            totalBytes = info.totalSize(),
            files = files,
            magnetUri = magnet,
            suggestedOrigin = strings["torrent_manager.origin.torrent_file"],
        )
    }

    /**
     * Adds and starts a torrent task. For metadata-less magnet previews the download starts by
     * fetching metadata and selects every audio file once the file list arrives.
     */
    suspend fun addTorrent(
        preview: TorrentPreview,
        torrentBytes: ByteArray? = null,
        selectedFileIndices: Set<Int>? = null,
        originLabel: String = preview.suggestedOrigin,
        licenseLabel: String = preview.licenseLabel,
        licenseUrl: String? = preview.licenseUrl,
        sourcePageUrl: String? = preview.sourcePageUrl,
        attribution: String? = preview.attribution,
        attachTrackId: String? = preview.attachTrackId,
        targetMatch: TorrentFileTarget? = null,
        allowSingleFileFallback: Boolean = true,
        sourceKindOverride: TorrentSourceKind? = null,
    ): TorrentTask = withContext(io) {
        ensureNative()
        if (repository.data.value.settings.downloadOverWifiOnly && !isOnUnmeteredNetwork()) {
            throw IOException(strings["torrent_manager.error.wifi_only"])
        }
        val sourceKind = sourceKindOverride ?: preview.sourceKind
        val id = "tor-" + UUID.randomUUID().toString().replace("-", "").take(12)
        val magnet = preview.magnetUri?.takeIf { TorrentUtils.isValidMagnet(it) }
        if (sourceKind == TorrentSourceKind.MAGNET) {
            if (magnet == null) throw IllegalArgumentException(strings["torrent_manager.error.bad_magnet"])
        } else if (torrentBytes == null || torrentBytes.isEmpty()) {
            throw IllegalArgumentException(strings["torrent_manager.error.missing_torrent_data"])
        }
        val saveDirName = "dl-$id"
        val hasMetadata = preview.metadataAvailable
        val smartTarget = targetMatch?.takeIf { it.title.isNotBlank() }
        val selected = if (hasMetadata) {
            val audioIndices = preview.audioFiles.map { it.index }.toSet()
            val candidate = if (smartTarget != null) {
                val index = SmartTorrentMatcher.selectBestAudioFile(preview.files, smartTarget, allowSingleFileFallback)
                    ?: throw IllegalArgumentException(
                        strings.format("torrent_manager.error.no_matching_audio", smartTarget.title),
                    )
                setOf(index).filter { it in audioIndices }.toSet()
            } else {
                (selectedFileIndices ?: TorrentUtils.defaultSelection(preview.files))
                    .filter { it in audioIndices }
                    .toSet()
            }
            if (candidate.isEmpty()) throw IllegalArgumentException(strings["torrent_manager.error.select_audio"])
            candidate
        } else {
            emptySet()
        }
        val selectedBytes = preview.files.filter { it.index in selected }.sumOf { it.sizeBytes }
        if (hasMetadata) ensureFreeSpace(selectedBytes)
        val task = TorrentTask(
            id = id,
            name = preview.name.ifBlank { "Torrent" },
            infoHash = preview.infoHash,
            sourceKind = sourceKind.name,
            sourceUri = if (sourceKind == TorrentSourceKind.MAGNET) magnet.orEmpty() else preview.sourceUri,
            originLabel = originLabel.ifBlank { strings["torrent_manager.origin.default"] },
            licenseLabel = licenseLabel.trim(),
            licenseUrl = licenseUrl?.trim()?.takeIf { it.isNotBlank() },
            sourcePageUrl = sourcePageUrl?.trim()?.takeIf { it.isNotBlank() },
            attribution = attribution?.trim()?.takeIf { it.isNotBlank() },
            attachTrackId = attachTrackId?.takeIf { it.isNotBlank() },
            targetMatchTitle = smartTarget?.title,
            targetMatchArtist = smartTarget?.artist,
            targetMatchAlbum = smartTarget?.albumTitle,
            targetMatchTrackNumber = smartTarget?.trackNumber ?: 0,
            targetMatchDurationMs = smartTarget?.durationMs ?: 0L,
            targetAllowSingleFile = allowSingleFileFallback,
            saveDirName = saveDirName,
            status = if (hasMetadata) TorrentTaskStatus.CHECKING else TorrentTaskStatus.FETCHING_METADATA,
            totalBytes = selectedBytes,
            files = preview.files,
            selectedFileIndices = selected,
            metadataReady = hasMetadata,
            addedAt = now(),
        )
        engineMutex.withLock {
            rootDir.mkdirs()
            if (torrentBytes != null && sourceKind != TorrentSourceKind.MAGNET) {
                writeTorrentFile(id, torrentBytes)
            }
            File(rootDir, saveDirName).mkdirs()
            _tasks.update { list -> list + task }
            persistStateLocked()
            try {
                addToSessionLocked(task)
            } catch (error: Throwable) {
                markFailedLocked(id, friendlyAddError(error))
                throw error
            }
            if (!hasMetadata) metadataStartedAt[id] = now()
        }
        TorrentService.ensureRunning(context)
        ensurePolling()
        _tasks.value.first { it.id == id }
    }

    /** Applies a new audio-file selection to an existing task. Returns the updated task. */
    suspend fun setSelectedFiles(taskId: String, selected: Set<Int>): TorrentTask = withContext(io) {
        engineMutex.withLock {
            val task = _tasks.value.firstOrNull { it.id == taskId }
                ?: throw IllegalArgumentException(strings["torrent_manager.error.task_gone"])
            if (task.isImportingOrDone()) throw IllegalStateException(strings["torrent_manager.error.files_locked_state"])
            if (task.isSmartTarget) throw IllegalStateException(strings["torrent_manager.error.files_locked_auto"])
            if (!task.metadataReady) throw IllegalStateException(strings["torrent_manager.error.files_not_ready"])
            val audioIndices = task.audioFiles.map { it.index }.toSet()
            val clean = selected.filter { it in audioIndices }.toSet()
            if (clean.isEmpty()) throw IllegalArgumentException(strings["torrent_manager.error.select_audio"])
            val total = task.files.filter { it.index in clean }.sumOf { it.sizeBytes }
            ensureFreeSpace(total)
            val updated = task.copy(
                selectedFileIndices = clean,
                totalBytes = total,
                downloadedBytes = 0L,
                progress = 0f,
            )
            _tasks.update { list -> list.map { if (it.id == taskId) updated else it } }
            persistStateLocked()
            appliedSelections.remove(taskId)
            val handle = runCatching { sessionManager?.find(Sha1Hash.parseHex(task.infoHash)) }.getOrNull()
            if (handle != null && handle.isValid()) {
                applyPriorities(handle, taskId, updated.files.size, clean)
            }
            updated
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Task control
    // ---------------------------------------------------------------------------------------------

    suspend fun pauseTask(taskId: String) = withContext(io) {
        engineMutex.withLock {
            val task = _tasks.value.firstOrNull { it.id == taskId } ?: return@withLock
            if (!task.isActive) return@withLock
            runCatching { handleFor(task)?.pause() }
            updateTask(taskId) { it.copy(status = TorrentTaskStatus.PAUSED, downloadRate = 0L, uploadRate = 0L) }
            persistStateLocked()
        }
    }

    /**
     * Pauses every active torrent task in one engine lock. Completed, failed, cancelled and
     * already-paused tasks are left untouched. Returns how many tasks were paused.
     */
    suspend fun pauseAllActive(): Int = withContext(io) {
        engineMutex.withLock {
            var paused = 0
            for (task in _tasks.value) {
                if (!task.isActive) continue
                runCatching { handleFor(task)?.pause() }
                updateTask(task.id) {
                    it.copy(
                        status = TorrentTaskStatus.PAUSED,
                        downloadRate = 0L,
                        uploadRate = 0L,
                        numPeers = 0,
                        numSeeds = 0,
                    )
                }
                paused++
            }
            if (paused > 0) persistStateLocked()
            paused
        }
    }

    /**
     * Resumes every PAUSED torrent task. Failures (e.g. Wi-Fi-only guard) are handled per task
     * so one bad task can't abort the batch; [startExistingTaskLocked] marks add failures as
     * FAILED while a Wi-Fi-only guard leaves the task PAUSED. Returns how many tasks resumed.
     */
    suspend fun resumeAllPaused(): Int = withContext(io) {
        var resumed = 0
        engineMutex.withLock {
            val pausedIds = _tasks.value.filter { it.status == TorrentTaskStatus.PAUSED }.map { it.id }
            for (taskId in pausedIds) {
                val task = _tasks.value.firstOrNull { it.id == taskId } ?: continue
                if (task.status != TorrentTaskStatus.PAUSED) continue
                try {
                    startExistingTaskLocked(task)
                    resumed++
                } catch (error: Throwable) {
                    Log.w(TAG, "Couldn't resume torrent $taskId", error)
                }
            }
            if (resumed > 0) persistStateLocked()
        }
        if (resumed > 0) {
            TorrentService.ensureRunning(context)
            ensurePolling()
        }
        resumed
    }

    /**
     * Stops every active torrent task (plus PAUSED tasks unless [includePaused] is false):
     * pauses and removes each libtorrent handle, clears metadata timers, marks the task
     * CANCELLED and keeps downloaded files for a manual Retry, like [cancelTask].
     * COMPLETED/FAILED/CANCELLED tasks are untouched. Returns how many tasks were stopped.
     */
    suspend fun stopAllActive(includePaused: Boolean = true): Int = withContext(io) {
        engineMutex.withLock {
            var stopped = 0
            val targets = _tasks.value.filter {
                it.isActive || (includePaused && it.status == TorrentTaskStatus.PAUSED)
            }
            for (task in targets) {
                runCatching {
                    val handle = handleFor(task)
                    handle?.pause()
                    if (handle != null) sessionManager?.remove(handle)
                }
                metadataStartedAt.remove(task.id)
                appliedSelections.remove(task.id)
                updateTask(task.id) {
                    it.copy(
                        status = TorrentTaskStatus.CANCELLED,
                        downloadRate = 0L,
                        uploadRate = 0L,
                        numPeers = 0,
                        numSeeds = 0,
                    )
                }
                stopped++
            }
            if (stopped > 0) persistStateLocked()
            stopped
        }
    }

    suspend fun resumeTask(taskId: String) = withContext(io) {
        engineMutex.withLock {
            val task = _tasks.value.firstOrNull { it.id == taskId } ?: return@withLock
            if (task.status != TorrentTaskStatus.PAUSED) return@withLock
            startExistingTaskLocked(task)
        }
        TorrentService.ensureRunning(context)
        ensurePolling()
    }

    suspend fun retryTask(taskId: String) = withContext(io) {
        engineMutex.withLock {
            val task = _tasks.value.firstOrNull { it.id == taskId } ?: return@withLock
            if (task.isActive) return@withLock
            if (task.status == TorrentTaskStatus.COMPLETED) return@withLock
            startExistingTaskLocked(task)
        }
        TorrentService.ensureRunning(context)
        ensurePolling()
    }

    fun cancelTask(taskId: String) {
        scope.launch(io) {
            engineMutex.withLock {
                val task = _tasks.value.firstOrNull { it.id == taskId } ?: return@withLock
                if (!task.isActive) return@withLock
                runCatching {
                    val handle = handleFor(task)
                    handle?.pause()
                    if (handle != null) sessionManager?.remove(handle)
                }
                metadataStartedAt.remove(taskId)
                stallStates.remove(taskId)
                appliedSelections.remove(taskId)
                updateTask(taskId) {
                    it.copy(
                        status = TorrentTaskStatus.CANCELLED,
                        downloadRate = 0L,
                        uploadRate = 0L,
                        numPeers = 0,
                        numSeeds = 0,
                    )
                }
                persistStateLocked()
            }
        }
    }

    fun removeTask(taskId: String) {
        scope.launch(io) {
            engineMutex.withLock {
                val task = _tasks.value.firstOrNull { it.id == taskId } ?: return@withLock
                runCatching {
                    val handle = handleFor(task)
                    if (handle != null) sessionManager?.remove(handle)
                }
                _tasks.update { list -> list.filterNot { it.id == taskId } }
                metadataStartedAt.remove(taskId)
                stallStates.remove(taskId)
                appliedSelections.remove(taskId)
                runCatching { File(rootDir, task.saveDirName).deleteRecursively() }
                runCatching { torrentFile(task.id).delete() }
                persistStateLocked()
            }
        }
    }

    fun clearFinishedTasks() {
        scope.launch(io) {
            engineMutex.withLock {
                val finished = _tasks.value.filter { !it.isActive && it.status != TorrentTaskStatus.PAUSED }
                finished.forEach { task ->
                    runCatching { File(rootDir, task.saveDirName).deleteRecursively() }
                    runCatching { torrentFile(task.id).delete() }
                }
                val finishedIds = finished.map { it.id }.toSet()
                finishedIds.forEach { appliedSelections.remove(it) }
                _tasks.update { list -> list.filterNot { it.id in finishedIds } }
                persistStateLocked()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Session and polling
    // ---------------------------------------------------------------------------------------------

    /** Quick check used by the provider registry; loads the native library if needed. */
    fun isNativeAvailable(): Boolean = runCatching { ensureNative(); true }.getOrDefault(false)

    private fun ensureNative() {
        try {
            if (nativeVersion == null) {
                nativeVersion = LibTorrent.version()
                Log.i(TAG, "libtorrent4j ${LibTorrent.libtorrent4jVersion()} (libtorrent $nativeVersion) loaded")
            }
        } catch (error: Throwable) {
            Log.e(TAG, "libtorrent4j native library unavailable", error)
            throw IllegalStateException(strings["torrent_manager.error.engine_unavailable"], error)
        }
    }

    private fun ensureSession(): SessionManager {
        ensureNative()
        sessionManager?.let { if (it.isRunning) return it }
        val manager = SessionManager()
        val params = SessionParams()
        val settings = params.settings
        settings.setEnableDht(true)
        settings.setEnableLsd(false)
        settings.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
        settings.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        settings.setBoolean(settings_pack.bool_types.ban_web_seeds.swigValue(), false)
        settings.connectionsLimit(MOBILE_CONNECTIONS_LIMIT)
        settings.activeDownloads(MOBILE_ACTIVE_DOWNLOADS)
        settings.activeSeeds(0)
        settings.activeLimit(MOBILE_ACTIVE_LIMIT)
        settings.setInteger(settings_pack.int_types.tick_interval.swigValue(), MOBILE_TICK_INTERVAL_MS)
        settings.setString(settings_pack.string_types.listen_interfaces.swigValue(), "0.0.0.0:6881")
        params.setSettings(settings)
        manager.start(params)
        // SessionManager.start() resets alert_mask to almost all categories (including piece/block
        // progress). Narrow it afterwards so libtorrent's alert loop only wakes for events we need.
        val alertMask = alert.status_notification
            .or_(alert.error_notification)
            .or_(alert.storage_notification)
            .to_int()
        runCatching {
            manager.applySettings(
                SettingsPack().setInteger(settings_pack.int_types.alert_mask.swigValue(), alertMask),
            )
        }.onFailure { Log.w(TAG, "Couldn't narrow libtorrent alert mask", it) }
        sessionManager = manager
        Log.i(TAG, "BitTorrent session started")
        return manager
    }

    private suspend fun addToSessionLocked(task: TorrentTask) {
        val manager = ensureSession()
        val saveDir = saveDir(task).apply { mkdirs() }
        if (task.sourceKind == TorrentSourceKind.MAGNET.name) {
            manager.download(task.sourceUri, saveDir, torrent_flags_t())
            metadataStartedAt[task.id] = now()
        } else {
            val bytes = runCatching { torrentFile(task.id).readBytes() }.getOrNull()
                ?: throw IllegalStateException(strings["torrent_manager.error.saved_torrent_missing"])
            val info = TorrentInfo(bytes)
            if (!info.isValid()) throw IllegalStateException(strings["torrent_manager.error.saved_torrent_invalid"])
            val priorities = buildPriorities(info.numFiles(), task.selectedFileIndices)
            val locators = TorrentBencode.locators(bytes)
            val params = AddTorrentParams()
            params.setTorrentInfo(info)
            params.setSavePath(saveDir.absolutePath)
            info.name()?.takeIf { it.isNotBlank() }?.let { params.setName(it) }
            if (locators.trackers.isNotEmpty()) params.setTrackers(locators.trackers)
            if (locators.urlSeeds.isNotEmpty()) params.setUrlSeeds(locators.urlSeeds)
            if (priorities.isNotEmpty()) params.filePriorities(priorities)
            manager.swig().async_add_torrent(params.swig())
            Log.i(
                TAG,
                "Added ${info.name()} with ${locators.trackers.size} trackers and ${locators.urlSeeds.size} web seeds",
            )
            metadataStartedAt.remove(task.id)
        }
    }

    private suspend fun startExistingTaskLocked(task: TorrentTask) {
        if (repository.data.value.settings.downloadOverWifiOnly && !isOnUnmeteredNetwork()) {
            throw IOException(strings["torrent_manager.error.wifi_only"])
        }
        runCatching {
            val handle = handleFor(task)
            if (handle != null) {
                handle.pause()
                sessionManager?.remove(handle)
            }
        }
        appliedSelections.remove(task.id)
        stallStates.remove(task.id)
        val reset = task.copy(
            status = if (task.metadataReady) TorrentTaskStatus.CHECKING else TorrentTaskStatus.FETCHING_METADATA,
            error = null,
            downloadRate = 0L,
            uploadRate = 0L,
            numPeers = 0,
            numSeeds = 0,
        )
        _tasks.update { list -> list.map { if (it.id == task.id) reset else it } }
        try {
            addToSessionLocked(reset)
        } catch (error: Throwable) {
            markFailedLocked(task.id, friendlyAddError(error))
            throw error
        }
        persistStateLocked()
    }

    private fun ensurePolling() {
        synchronized(pollLock) {
            if (pollJob?.isActive == true) return
            startPollingLocked()
        }
    }

    /** Caller must hold [pollLock]. Restarting inside finally closes the add/exit race. */
    private fun startPollingLocked() {
        pollJob = scope.launch(io) {
            try {
                while (isActive) {
                    val active = _tasks.value.filter { it.isActive }
                    if (active.isEmpty()) break
                    try {
                        pollActive(active)
                    } catch (error: Throwable) {
                        Log.w(TAG, "Torrent poll failed", error)
                    }
                    delay(if (appForeground) POLL_INTERVAL_FOREGROUND_MS else POLL_INTERVAL_BACKGROUND_MS)
                }
            } finally {
                var restart = false
                synchronized(pollLock) {
                    pollJob = null
                    restart = _tasks.value.any { it.isActive }
                }
                if (restart) {
                    ensurePolling()
                } else {
                    // No active work: release libtorrent's DHT/peer threads and listening socket.
                    // Paused tasks are re-added from their .torrent/magnet when resumed.
                    stopSessionIfIdle()
                }
            }
        }
    }

    /** Stops the native session once nothing is downloading, preventing idle DHT/network wakeups. */
    private suspend fun stopSessionIfIdle() {
        engineMutex.withLock {
            if (_tasks.value.any { it.isActive }) return@withLock
            val manager = sessionManager ?: return@withLock
            sessionManager = null
            runCatching { manager.stop() }
                .onFailure { Log.w(TAG, "Couldn't stop BitTorrent session", it) }
            Log.i(TAG, "BitTorrent session stopped (no active tasks)")
        }
    }

    private suspend fun pollActive(active: List<TorrentTask>) {
        val manager = sessionManager ?: return
        for (snapshot in active) {
            val taskId = snapshot.id
            val task = _tasks.value.firstOrNull { it.id == taskId } ?: continue
            if (!task.isActive) continue
            val handle = runCatching { manager.find(Sha1Hash.parseHex(task.infoHash)) }.getOrNull()
            if (handle == null || !handle.isValid()) {
                val started = metadataStartedAt[taskId]
                if (!task.metadataReady && started != null && now() - started > METADATA_TIMEOUT_MS) {
                    markFailedAndRemoveHandle(taskId, strings["torrent_manager.error.metadata_timeout"])
                }
                continue
            }
            val status = runCatching { handle.status() }.getOrNull() ?: continue
            val nowMs = now()
            if (nowMs - lastPollLogAt > 30_000L && Log.isLoggable(TAG, Log.DEBUG)) {
                lastPollLogAt = nowMs
                val sm = sessionManager
                sm?.postSessionStats()
                Log.d(
                    TAG,
                    "task=${task.id} state=${status.state()} meta=${status.hasMetadata()} activeMs=${status.activeDuration()} " +
                        "peers=${status.numPeers()} seeds=${status.numSeeds()} wanted=${status.totalWanted()} done=${status.totalWantedDone()} " +
                        "progress=${status.progress()} err=${status.errorCode()?.message} dhtRunning=${sm?.isDhtRunning()} " +
                        "dhtNodes=${sm?.stats()?.dhtNodes()} listen=${sm?.listenEndpoints()} firewall=${sm?.isFirewalled()}",
                )
            }
            val error = status.errorCode()
            if (error != null && error.isError) {
                markFailedAndRemoveHandle(taskId, friendlyTorrentError(error.message))
                continue
            }
            if (!status.hasMetadata()) {
                val started = metadataStartedAt.getOrPut(taskId) { nowMs }
                if (nowMs - started > METADATA_TIMEOUT_MS) {
                    metadataStartedAt.remove(taskId)
                    stallStates.remove(taskId)
                    markFailedAndRemoveHandle(taskId, strings["torrent_manager.error.metadata_timeout"])
                    continue
                }
                if (task.status != TorrentTaskStatus.FETCHING_METADATA) {
                    updateTask(taskId) { it.copy(status = TorrentTaskStatus.FETCHING_METADATA) }
                }
                continue
            }

            var current = task
            if (current.metadataReady) {
                applyPriorities(handle, taskId, current.files.size, current.selectedFileIndices)
            }
            if (!current.metadataReady) {
                val info = runCatching { handle.torrentFile() }.getOrNull()
                if (info == null || !info.isValid()) continue
                val storage = info.files()
                val pairs = ArrayList<Pair<String, Long>>(storage.numFiles())
                for (i in 0 until storage.numFiles()) pairs += storage.filePath(i) to storage.fileSize(i)
                val entries = TorrentUtils.toFileEntries(pairs)
                val smartTarget = current.targetFileTarget()
                val selected = if (smartTarget != null) {
                    val index = SmartTorrentMatcher.selectBestAudioFile(entries, smartTarget, current.targetAllowSingleFile)
                    if (index == null) {
                        markFailedAndRemoveHandle(
                            taskId,
                            strings.format("torrent_manager.error.no_matching_audio", smartTarget.title),
                        )
                        continue
                    }
                    setOf(index)
                } else if (current.sourceKind == TorrentSourceKind.MAGNET.name) {
                    TorrentUtils.defaultSelection(entries)
                } else {
                    current.selectedFileIndices.filter { idx -> entries.any { it.index == idx && it.audio } }.toSet()
                }
                if (selected.isEmpty()) {
                    markFailedAndRemoveHandle(taskId, strings["torrent_manager.error.no_audio_files"])
                    continue
                }
                val total = entries.filter { it.index in selected }.sumOf { it.sizeBytes }
                if (usableSpaceBytes() < total + MIN_FREE_MARGIN_BYTES) {
                    markFailedAndRemoveHandle(taskId, strings["torrent_manager.error.not_enough_space_retry"])
                    continue
                }
                applyPriorities(handle, taskId, entries.size, selected)
                val name = info.name()?.takeIf { it.isNotBlank() && it != current.infoHash } ?: current.name
                updateTaskIfActive(taskId) {
                    it.copy(
                        name = name,
                        files = entries,
                        selectedFileIndices = selected,
                        metadataReady = true,
                        totalBytes = total,
                        status = TorrentTaskStatus.DOWNLOADING,
                    )
                }
                persistState()
                current = _tasks.value.firstOrNull { it.id == taskId } ?: current
            }

            val state = status.state()
            if (status.isFinished || state == TorrentStatus.State.FINISHED || state == TorrentStatus.State.SEEDING) {
                beginImport(taskId)
                continue
            }
            val wanted = status.totalWanted().takeIf { it > 0L } ?: current.totalBytes
            val done = status.totalWantedDone().takeIf { it > 0L } ?: status.totalDone()
            val progress = if (wanted > 0L) (done.toDouble() / wanted.toDouble()).toFloat().coerceIn(0f, 1f) else status.progress().coerceIn(0f, 1f)
            val nextStatus = when (state) {
                TorrentStatus.State.CHECKING_FILES, TorrentStatus.State.CHECKING_RESUME_DATA -> TorrentTaskStatus.CHECKING
                TorrentStatus.State.DOWNLOADING_METADATA -> TorrentTaskStatus.FETCHING_METADATA
                else -> TorrentTaskStatus.DOWNLOADING
            }
            val statusChanged = nextStatus != current.status
            val peers = status.numPeers().coerceAtLeast(0)
            val seeds = status.numSeeds().coerceAtLeast(0)
            if (nextStatus == TorrentTaskStatus.DOWNLOADING) {
                val prevStall = stallStates[taskId]
                if (prevStall == null || done > prevStall.doneBytes || peers > 0) {
                    stallStates[taskId] = StallState(done, nowMs)
                } else if (nowMs - prevStall.sinceMs > STALL_TIMEOUT_MS) {
                    // Pause stalled torrents with zero peers so stopSessionIfIdle() shuts down
                    // libtorrent and TorrentService instead of draining battery indefinitely.
                    stallStates.remove(taskId)
                    runCatching { handle.pause() }
                    updateTask(taskId) {
                        it.copy(
                            status = TorrentTaskStatus.PAUSED,
                            downloadRate = 0L,
                            uploadRate = 0L,
                            numPeers = 0,
                            numSeeds = 0,
                            error = "Stalled (no peers)",
                        )
                    }
                    persistState()
                    continue
                }
            } else {
                stallStates.remove(taskId)
            }
            val progressChanged = (progress * 100f).toInt() != (current.progress * 100f).toInt()
            val publishRates = appForeground || statusChanged || progressChanged ||
                current.totalBytes != (if (wanted > 0L) wanted else current.totalBytes)
            if (publishRates) {
                updateTaskIfActive(taskId) {
                    it.copy(
                        status = nextStatus,
                        progress = progress,
                        downloadedBytes = done,
                        totalBytes = if (wanted > 0L) wanted else it.totalBytes,
                        downloadRate = status.downloadRate().toLong().coerceAtLeast(0L),
                        uploadRate = status.uploadRate().toLong().coerceAtLeast(0L),
                        numPeers = peers,
                        numSeeds = seeds,
                        error = null,
                    )
                }
            }
            if (statusChanged || nextStatus == TorrentTaskStatus.PAUSED) persistState()
        }
    }

    private fun beginImport(taskId: String) {
        val snapshot = _tasks.value.firstOrNull { it.id == taskId } ?: return
        if (!snapshot.isActive) return
        if (snapshot.status == TorrentTaskStatus.IMPORTING || snapshot.status == TorrentTaskStatus.COMPLETED) return
        if (!completing.add(taskId)) return
        updateTaskIfActive(taskId) {
            it.copy(
                status = TorrentTaskStatus.IMPORTING,
                progress = 1f,
                downloadedBytes = it.totalBytes,
                downloadRate = 0L,
                uploadRate = 0L,
                numPeers = 0,
                numSeeds = 0,
                error = null,
            )
        }
        if (_tasks.value.firstOrNull { it.id == taskId }?.status != TorrentTaskStatus.IMPORTING) {
            completing.remove(taskId)
            return
        }
        persistState()
        scope.launch(io) { completeImport(taskId) }
    }

    private suspend fun completeImport(taskId: String) {
        try {
            val snapshot = _tasks.value.firstOrNull { it.id == taskId } ?: return
            if (snapshot.status != TorrentTaskStatus.IMPORTING) return
            runCatching {
                val handle = handleFor(snapshot)
                if (handle != null) {
                    handle.pause()
                    sessionManager?.remove(handle)
                    delay(250)
                }
            }
            val selected = snapshot.selectedAudioFiles
            if (selected.isEmpty()) {
                finishImport(taskId, TorrentTaskStatus.FAILED, error = strings["torrent_manager.error.no_audio_selected"])
                return
            }
            val saveDir = saveDir(snapshot)
            val located = selected.mapNotNull { entry ->
                val file = safeResolve(saveDir, entry.path)
                if (file != null && file.isFile && file.length() > 0L) entry to file else null
            }
            val missing = selected.filter { entry -> located.none { it.first.index == entry.index } }
            if (located.isEmpty()) {
                finishImport(
                    taskId,
                    TorrentTaskStatus.FAILED,
                    error = strings["torrent_manager.error.files_missing_on_disk"],
                )
                return
            }
            val meta = LocalImportSource(
                source = SourceKind.TORRENT,
                sourceUrl = snapshot.sourcePageUrl ?: snapshot.sourceUri.takeIf { it.startsWith("http", ignoreCase = true) },
                license = snapshot.licenseLabel.takeIf { it.isNotBlank() } ?: snapshot.licenseUrl,
                attribution = snapshot.attribution,
                attachTrackId = snapshot.attachTrackId?.takeIf { selected.size == 1 },
                fallbackAlbum = snapshot.name.takeIf { it.isNotBlank() },
                strictAttach = snapshot.attachTrackId != null,
                expectedDurationMs = snapshot.targetMatchDurationMs,
            )
            val result = localImporter.importFiles(located.map { it.second }, meta)
            val failedNames = result.failedFiles + missing.map { it.displayName }
            val importedCount = result.importedCount
            val failureDetail = failedNames.firstOrNull().orEmpty()
            val error = when {
                failedNames.isNotEmpty() && importedCount > 0 ->
                    strings.format(
                        "torrent_manager.import.partial",
                        importedCount,
                        selected.size,
                        failedNames.size,
                    )
                failedNames.isNotEmpty() && isImportFailure(failureDetail, "data.local_import.fail.duration_mismatch", "duration mismatch") ->
                    strings["torrent_manager.import.duration_mismatch"]
                failedNames.isNotEmpty() && isImportFailure(failureDetail, "data.local_import.fail.target_missing", "target track missing") ->
                    strings["torrent_manager.import.target_missing"]
                failedNames.isNotEmpty() && isImportFailure(failureDetail, "data.local_import.fail.single_file", "exactly one") ->
                    strings["torrent_manager.import.expected_one"]
                failedNames.isNotEmpty() ->
                    strings["torrent_manager.import.unreadable"]
                else -> null
            }
            val status = if (importedCount > 0 || failedNames.isEmpty()) TorrentTaskStatus.COMPLETED else TorrentTaskStatus.FAILED
            finishImport(
                taskId = taskId,
                status = status,
                importedTrackIds = result.tracks.map { it.id },
                importedCount = importedCount,
                failedFiles = failedNames,
                error = error,
            )
            if (status == TorrentTaskStatus.COMPLETED && failedNames.isEmpty()) {
                runCatching { saveDir.deleteRecursively() }
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Torrent import failed for $taskId", error)
            finishImport(
                taskId,
                TorrentTaskStatus.FAILED,
                error = error.message?.takeIf { it.isNotBlank() } ?: strings["torrent_manager.import.failed_generic"],
            )
        } finally {
            completing.remove(taskId)
        }
    }

    private suspend fun finishImport(
        taskId: String,
        status: TorrentTaskStatus,
        importedTrackIds: List<String> = emptyList(),
        importedCount: Int = 0,
        failedFiles: List<String> = emptyList(),
        error: String? = null,
    ) {
        engineMutex.withLock {
            _tasks.update { list ->
                list.map { task ->
                    if (task.id == taskId && task.status == TorrentTaskStatus.IMPORTING) {
                        task.copy(
                            status = status,
                            progress = if (status == TorrentTaskStatus.COMPLETED) 1f else task.progress,
                            downloadedBytes = if (status == TorrentTaskStatus.COMPLETED) task.totalBytes else task.downloadedBytes,
                            importedTrackIds = importedTrackIds,
                            importedCount = importedCount,
                            failedFiles = failedFiles,
                            error = error,
                            completedAt = if (status == TorrentTaskStatus.COMPLETED) now() else task.completedAt,
                            downloadRate = 0L,
                            uploadRate = 0L,
                            numPeers = 0,
                            numSeeds = 0,
                        )
                    } else {
                        task
                    }
                }
            }
            persistStateLocked()
        }
    }

    private fun markFailedAndRemoveHandle(taskId: String, message: String) {
        val task = _tasks.value.firstOrNull { it.id == taskId } ?: return
        runCatching {
            val handle = handleFor(task)
            if (handle != null) {
                handle.pause()
                sessionManager?.remove(handle)
            }
        }
        markFailed(taskId, message)
    }

    private suspend fun markFailedLocked(taskId: String, message: String) {
        updateTask(taskId) {
            it.copy(
                status = TorrentTaskStatus.FAILED,
                error = message,
                downloadRate = 0L,
                uploadRate = 0L,
                numPeers = 0,
                numSeeds = 0,
            )
        }
        persistStateLocked()
    }

    private fun markFailed(taskId: String, message: String) {
        updateTask(taskId) {
            it.copy(
                status = TorrentTaskStatus.FAILED,
                error = message,
                downloadRate = 0L,
                uploadRate = 0L,
                numPeers = 0,
                numSeeds = 0,
            )
        }
        persistState()
    }

    private fun handleFor(task: TorrentTask) = runCatching {
        if (task.infoHash.isBlank()) null else sessionManager?.find(Sha1Hash.parseHex(task.infoHash))
    }.getOrNull()

    private fun applyPriorities(handle: org.libtorrent4j.TorrentHandle, taskId: String, fileCount: Int, selected: Set<Int>) {
        if (fileCount <= 0 || selected.isEmpty()) return
        if (appliedSelections[taskId] == selected) return
        val applied = runCatching { handle.prioritizeFiles(buildPriorities(fileCount, selected)) }.isSuccess
        if (applied) appliedSelections[taskId] = selected
    }

    private fun buildPriorities(fileCount: Int, selected: Set<Int>): Array<Priority> {
        if (fileCount <= 0) return emptyArray()
        val priorities = Priority.array(Priority.IGNORE, fileCount)
        for (index in selected) {
            if (index in priorities.indices) priorities[index] = Priority.DEFAULT
        }
        return priorities
    }

    private fun saveDir(task: TorrentTask): File = File(rootDir, task.saveDirName)
    private fun torrentFile(taskId: String): File = File(rootDir, "$taskId.torrent")

    private fun writeTorrentFile(taskId: String, bytes: ByteArray) {
        rootDir.mkdirs()
        val dest = torrentFile(taskId)
        val tmp = File(rootDir, "$taskId.torrent.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun safeResolve(root: File, relativePath: String): File? {
        if (relativePath.isBlank() || relativePath.startsWith("/")) return null
        return runCatching {
            val canonicalRoot = root.canonicalFile
            val target = File(canonicalRoot, relativePath).canonicalFile
            if (target.path == canonicalRoot.path) return null
            if (target.path.startsWith(canonicalRoot.path + File.separator)) target else null
        }.getOrNull()
    }

    private fun ensureFreeSpace(requiredBytes: Long) {
        val free = usableSpaceBytes()
        if (free < requiredBytes + MIN_FREE_MARGIN_BYTES) {
            throw IOException(strings["torrent_manager.error.not_enough_space"])
        }
    }

    private fun usableSpaceBytes(): Long = runCatching { context.filesDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

    private fun isOnUnmeteredNetwork(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = manager.activeNetwork ?: return true
        val capabilities = manager.getNetworkCapabilities(network) ?: return true
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun TorrentTask.isImportingOrDone(): Boolean =
        status == TorrentTaskStatus.IMPORTING || status == TorrentTaskStatus.COMPLETED

    private fun updateTask(taskId: String, transform: (TorrentTask) -> TorrentTask) {
        _tasks.update { list ->
            var changed = false
            val next = list.map { task ->
                if (task.id != taskId) return@map task
                val updated = transform(task)
                if (updated != task) changed = true
                updated
            }
            if (changed) next else list
        }
    }

    /** Updates a task only while it is still active, so PAUSED/CANCELLED can never be overwritten. */
    private fun updateTaskIfActive(taskId: String, transform: (TorrentTask) -> TorrentTask) {
        _tasks.update { list ->
            var changed = false
            val next = list.map { task ->
                if (task.id != taskId || !task.isActive) return@map task
                val updated = transform(task)
                if (updated != task) changed = true
                updated
            }
            if (changed) next else list
        }
    }

    private fun friendlyAddError(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.isNotBlank() && (message.contains("storage", true) || message.contains("torrent", true) || message.contains("magnet", true)) -> message
            message.isNotBlank() -> message
            else -> strings["torrent_manager.error.start_failed"]
        }
    }

    private fun friendlyTorrentError(raw: String?): String {
        val message = raw.orEmpty()
        return when {
            message.contains("No space left", ignoreCase = true) || message.contains("ENOSPC", ignoreCase = true) ->
                strings["torrent_manager.error.storage_filled"]
            message.contains("Permission denied", ignoreCase = true) ->
                strings["torrent_manager.error.write_failed"]
            message.isNotBlank() -> strings.format("torrent_manager.error.torrent_error", message)
            else -> strings["torrent_manager.error.download_failed"]
        }
    }

    /** Matches a LocalFileImporter failure reason in the current language or its English sentinel. */
    private fun isImportFailure(detail: String, key: String, englishMarker: String): Boolean =
        detail.contains(englishMarker, ignoreCase = true) || detail.contains(strings[key], ignoreCase = true)

    // ---------------------------------------------------------------------------------------------
    // Persistence
    // ---------------------------------------------------------------------------------------------

    private fun restoreState() {
        runCatching {
            if (!stateFile.isFile) return
            val stored = json.decodeFromString<List<TorrentTask>>(stateFile.readText())
            val restored = stored.map { task ->
                when (task.status) {
                    TorrentTaskStatus.FETCHING_METADATA,
                    TorrentTaskStatus.CHECKING,
                    TorrentTaskStatus.DOWNLOADING,
                    TorrentTaskStatus.IMPORTING,
                    -> task.copy(
                        status = TorrentTaskStatus.PAUSED,
                        downloadRate = 0L,
                        uploadRate = 0L,
                        numPeers = 0,
                        numSeeds = 0,
                        error = null,
                    )
                    else -> task
                }
            }
            _tasks.value = restored
            if (restored != stored) persistState()
        }.onFailure { error -> Log.w(TAG, "Couldn't restore torrent tasks", error) }
    }

    private fun persistState() {
        synchronized(persistLock) { persistStateLocked() }
    }

    /** Caller must hold [persistLock] or [engineMutex]; writes atomically via tmp + fsync + rename. */
    private fun persistStateLocked() {
        synchronized(persistLock) {
            runCatching {
                rootDir.mkdirs()
                val tmp = File(rootDir, "tasks.json.tmp")
                val payload = json.encodeToString(_tasks.value)
                FileOutputStream(tmp).use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                if (stateFile.exists()) stateFile.delete()
                if (!tmp.renameTo(stateFile)) {
                    tmp.copyTo(stateFile, overwrite = true)
                    tmp.delete()
                }
            }.onFailure { error -> Log.w(TAG, "Couldn't persist torrent tasks", error) }
        }
    }

    companion object {
        private const val TAG = "TorrentEngine"
        private const val MAX_TORRENT_BYTES = 5 * 1024 * 1024
        private const val MIN_FREE_MARGIN_BYTES = 20L * 1024 * 1024
        // 1 Hz in foreground for responsive progress; 5 Hz backoff (5 s) when backgrounded.
        private const val POLL_INTERVAL_FOREGROUND_MS = 1_000L
        private const val POLL_INTERVAL_BACKGROUND_MS = 5_000L
        private const val METADATA_TIMEOUT_MS = 3 * 60 * 1000L
        private const val STALL_TIMEOUT_MS = 10 * 60 * 1000L
        private const val MOBILE_CONNECTIONS_LIMIT = 50
        private const val MOBILE_ACTIVE_DOWNLOADS = 2
        private const val MOBILE_ACTIVE_LIMIT = 4
        private const val MOBILE_TICK_INTERVAL_MS = 1_000
        @Volatile
        private var nativeVersion: String? = null
    }
}
