package com.muify.app.telegram

import com.muify.app.data.LibraryRepository
import com.muify.app.data.LocalFileImporter
import com.muify.app.data.LocalImportSource
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.MuifyIds
import com.muify.app.model.SourceKind
import com.muify.app.model.TelegramPendingFile
import com.muify.app.model.TelegramSyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class TelegramSyncProgress(
    val running: Boolean = false,
    val phase: String = "",
    val message: String = "",
    val chats: Int = 0,
    val found: Int = 0,
    val imported: Int = 0,
    /** Files above the active Bot API limit, kept pending for retry with a local server. */
    val pendingLarge: Int = 0,
    val failed: Int = 0,
    val currentFile: String = "",
    val error: String? = null,
)

/**
 * Downloads music files posted to chats where the user's own Telegram bot is a member and imports
 * them into the Telegram Files playlist. Uses the official Bot API by default, or a self-hosted
 * local Bot API server when one is configured in [TelegramSyncState.apiBaseUrl].
 *
 * A chat's posts are imported only on/after the date the bot joined (from my_chat_member). Chats
 * first seen without a join event fall back to the earliest message date in their first batch.
 * Dedupe keys are persisted so re-syncs never re-download a handled file. Files above the active
 * download limit (20 MB cloud / 2 GB local server) are kept in pendingLargeFiles instead of being
 * skipped, and are retried automatically once a local Bot API server is configured.
 */
class TelegramSyncManager(
    private val repository: LibraryRepository,
    private val localImporter: LocalFileImporter,
    private val client: TelegramBotClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    private val _progress = MutableStateFlow(TelegramSyncProgress())
    val progress: StateFlow<TelegramSyncProgress> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val running = AtomicBoolean(false)
    // Auto sync (startup/resume/poll) announces an unavailable/network failure once per app load.
    private val unavailableAnnounced = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private var syncJob: Job? = null

    // Automatic sync mirrors folder sync: startup, foreground/resume and a foreground poll,
    // debounced and cooldown-gated. Observers/lifecycle callbacks may arrive off the IO thread.
    private val autoSyncGate = TelegramAutoSyncGate(AUTO_SYNC_COOLDOWN_MS, now)
    private val monitorLock = Any()
    @Volatile private var monitoringStarted = false
    @Volatile private var appForeground = false
    @Volatile private var pendingAutoSync = false
    private var autoDebounceJob: Job? = null
    private var autoPollJob: Job? = null

    /**
     * Validates [rawToken] with getMe and saves it only when Telegram accepts it. A different
     * token resets cursors and dedupe state; re-saving the same token keeps them. Emits its own
     * user-facing message; never includes the token in state, progress or messages.
     */
    suspend fun connect(rawToken: String): Boolean {
        if (!TelegramToken.isValid(rawToken)) {
            _messages.tryEmit(TelegramToken.invalidFormatMessage(rawToken, strings))
            return false
        }
        val token = TelegramToken.normalize(rawToken) ?: return false
        if (running.get()) {
            _messages.tryEmit(strings["telegram.wait_for_sync_token"])
            return false
        }
        val startGeneration = generation.get()
        val activeClient = client.forServer(repository.data.value.telegram.apiBaseUrl)
        val bot = try {
            withContext(io) { activeClient.getMe(token) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val message = safeErrorMessage(error)
            if (generation.get() == startGeneration) {
                try {
                    withContext(io) {
                        repository.updateTelegramState { current ->
                            if (generation.get() == startGeneration) current.copy(lastError = message) else current
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // The error message is still shown below.
                }
                if (generation.get() == startGeneration) _messages.tryEmit(message)
            }
            return false
        }
        if (generation.get() != startGeneration || running.get()) {
            if (running.get()) _messages.tryEmit(strings["telegram.wait_for_sync_token"])
            return false
        }
        val connectGeneration = generation.incrementAndGet()
        withContext(io) {
            repository.updateTelegramState { previous ->
                if (generation.get() != connectGeneration) return@updateTelegramState previous
                val sameToken = previous.token == token
                if (sameToken) {
                    previous.copy(
                        botId = bot.id,
                        botUsername = bot.username.orEmpty(),
                        lastError = "",
                    )
                } else {
                    TelegramSyncState(
                        token = token,
                        botId = bot.id,
                        botUsername = bot.username.orEmpty(),
                        apiBaseUrl = previous.apiBaseUrl,
                    )
                }
            }
        }
        val saved = repository.data.value.telegram
        if (generation.get() != connectGeneration || saved.token != token) return false
        // A previously unconfigured app had no poll job; start the sparse foreground backstop
        // now that a token exists (if monitoring has already begun and the app is visible).
        if (appForeground && monitoringStarted) startForegroundPolling()
        _messages.tryEmit(strings.format("telegram.connected_sync", botDisplayName(bot)))
        return true
    }

    /**
     * Saves the Bot API server base URL (blank = official cloud API). A valid local server URL
     * lifts the download limit from 20 MB to 2 GB; when a bot is connected a sync starts right
     * away so pending large files are retried. Emits its own user-facing message.
     */
    fun setServerUrl(rawUrl: String) {
        val normalized = TelegramServer.normalizeBaseUrl(rawUrl)
        if (normalized == null) {
            _messages.tryEmit(strings["telegram.invalid_server_url"])
            return
        }
        if (running.get()) {
            _messages.tryEmit(strings["telegram.wait_for_sync_server"])
            return
        }
        val current = repository.data.value.telegram
        if (current.apiBaseUrl == normalized) {
            _messages.tryEmit(
                if (normalized.isBlank()) {
                    strings["telegram.already_official_api"]
                } else {
                    strings.format("telegram.already_local_api", normalized)
                },
            )
            return
        }
        scope.launch(io) {
            repository.updateTelegramState { state ->
                if (state.apiBaseUrl == normalized) state else state.copy(apiBaseUrl = normalized)
            }
            _messages.tryEmit(
                if (normalized.isBlank()) {
                    strings["telegram.using_official_api"]
                } else {
                    strings.format("telegram.using_local_api", normalized)
                },
            )
            if (repository.data.value.telegram.token.isNotBlank() && !running.get()) {
                syncNow(trigger = "manual")
            }
        }
    }

    /**
     * Starts automatic Telegram syncing for the lifetime of [scope]: a quiet startup sync when a
     * token is saved, a debounced check after returning to the foreground, and a sparse (5 min)
     * foreground poll as a backstop. Automatic runs are silent unless files changed or failed.
     * No poll job exists while no bot is connected, so an unconfigured app has zero Telegram
     * wakeups. Call after the repository is ready; [setAppForeground] records lifecycle state.
     */
    fun startMonitoring() {
        val foregroundNow = synchronized(monitorLock) {
            if (monitoringStarted) return
            monitoringStarted = true
            appForeground
        }
        if (!foregroundNow) return
        if (repository.data.value.telegram.token.isNotBlank()) {
            scheduleAutoSync("startup", AUTO_SYNC_START_DELAY_MS)
            startForegroundPolling()
        }
    }

    /** Gates automatic Telegram checks to the foreground lifecycle, like folder sync. */
    fun setAppForeground(foreground: Boolean) {
        val startNow: Boolean
        synchronized(monitorLock) {
            if (appForeground == foreground) return
            appForeground = foreground
            if (!foreground) {
                autoDebounceJob?.cancel()
                autoDebounceJob = null
                autoPollJob?.cancel()
                autoPollJob = null
                if (monitoringStarted && repository.data.value.telegram.token.isNotBlank()) {
                    pendingAutoSync = true
                }
                startNow = false
            } else {
                startNow = monitoringStarted && repository.data.value.telegram.token.isNotBlank()
            }
        }
        if (startNow) {
            scheduleAutoSync("resume", AUTO_SYNC_DEBOUNCE_MS)
            startForegroundPolling()
        }
    }

    /**
     * One automatic sync attempt. Quiet when no token is set, the app is backgrounded (the check
     * is deferred until the next foreground), a sync is already running, or within the cooldown.
     */
    fun autoSync(trigger: String) {
        val token = repository.data.value.telegram.token
        if (token.isBlank()) {
            pendingAutoSync = false
            return
        }
        if (!appForeground) {
            pendingAutoSync = true
            return
        }
        if (!autoSyncGate.tryAcquire(hasToken = true, alreadyRunning = running.get())) return
        pendingAutoSync = false
        syncNow(trigger)
    }

    private fun scheduleAutoSync(trigger: String, delayMs: Long) {
        synchronized(monitorLock) {
            if (!monitoringStarted || !appForeground) return
            autoDebounceJob?.cancel()
            autoDebounceJob = scope.launch {
                delay(delayMs)
                if (appForeground) {
                    autoSync(trigger)
                } else {
                    pendingAutoSync = true
                }
            }
        }
    }

    private fun startForegroundPolling() {
        synchronized(monitorLock) {
            if (autoPollJob?.isActive == true) return
            if (!monitoringStarted || !appForeground || repository.data.value.telegram.token.isBlank()) return
            autoPollJob = scope.launch {
                while (isActive) {
                    delay(AUTO_SYNC_INTERVAL_MS)
                    if (!appForeground || repository.data.value.telegram.token.isBlank()) break
                    autoSync(if (pendingAutoSync) "resume" else "periodic")
                }
            }
        }
    }

    /** Starts a sync on the IO dispatcher. Overlapping calls are rejected. */
    fun syncNow(trigger: String = "manual") {
        val token = repository.data.value.telegram.token
        val announceAlways = trigger == "manual" || trigger == "connect"
        if (token.isBlank()) {
            if (trigger == "manual") _messages.tryEmit(strings["telegram.connect_bot_first"])
            return
        }
        if (!running.compareAndSet(false, true)) {
            if (announceAlways) _messages.tryEmit(strings["telegram.sync_already_running"])
            return
        }
        val myGeneration = generation.get()
        syncJob = scope.launch(io) {
            var finalProgress: TelegramSyncProgress? = null
            try {
                finalProgress = runSync(myGeneration, token, trigger)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                finalProgress = failSync(myGeneration, token, safeErrorMessage(error), trigger)
            } finally {
                val progress = finalProgress ?: TelegramSyncProgress(running = false)
                _progress.update { current ->
                    if (generation.get() == myGeneration) progress else current
                }
                running.set(false)
            }
        }
    }

    /**
     * Clears the bot token and Telegram cursors. Already imported tracks and the Telegram Files
     * playlist stay in the library. Cancels an in-flight sync; generation guards keep that run
     * from writing state back after disconnecting.
     */
    fun disconnect() {
        val disconnectedToken = repository.data.value.telegram.token
        if (disconnectedToken.isBlank()) {
            _messages.tryEmit(strings["telegram.not_connected"])
            return
        }
        val myGeneration = generation.incrementAndGet()
        syncJob?.cancel()
        syncJob = null
        synchronized(monitorLock) {
            autoDebounceJob?.cancel()
            autoDebounceJob = null
            autoPollJob?.cancel()
            autoPollJob = null
            pendingAutoSync = false
        }
        scope.launch(io) {
            repository.updateTelegramState { current ->
                if (generation.get() == myGeneration && current.token == disconnectedToken) {
                    TelegramSyncState(apiBaseUrl = current.apiBaseUrl)
                } else {
                    current
                }
            }
            if (generation.get() == myGeneration) {
                _progress.value = TelegramSyncProgress()
                _messages.tryEmit(strings["telegram.disconnected"])
            }
        }
    }

    private suspend fun runSync(myGeneration: Long, token: String, trigger: String): TelegramSyncProgress {
        if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
        updateProgress(myGeneration) {
            TelegramSyncProgress(
                running = true,
                phase = strings["telegram.phase.checking_bot"],
                message = strings["telegram.progress.connecting"],
            )
        }
        val serverUrl = repository.data.value.telegram.apiBaseUrl
        val activeClient = client.forServer(serverUrl)
        val maxDownloadBytes = TelegramServer.maxDownloadBytes(serverUrl)
        val localServer = TelegramServer.isLocal(serverUrl)
        var committedState = repository.data.value.telegram
        if (committedState.token != token) throw CancellationException("Telegram connection changed")
        // The token was already validated by getMe when connected (bot id/username persisted).
        // Skipping the redundant getMe on every poll halves the HTTPS/radio work per sync; it is
        // only fetched here when an older saved state lacks the bot identity.
        val bot = if (committedState.botId > 0L) null else activeClient.getMe(token)
        if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
        committedState = repository.data.value.telegram
        if (committedState.token != token) throw CancellationException("Telegram connection changed")
        val botId = bot?.id ?: committedState.botId
        val botUsername = bot?.username?.takeIf { it.isNotBlank() } ?: committedState.botUsername
        var chatsActive = committedState.chats.values.count { it.active }
        var found = 0
        var imported = 0
        var pendingLarge = 0
        var failed = 0
        val errors = ArrayList<String>()
        var batches = 0
        var lastBatchFull = false
        var morePending = false

        // Retry files kept pending from earlier syncs once a local Bot API server is configured.
        if (localServer && committedState.pendingLargeFiles.isNotEmpty()) {
            val pendingSnapshot = committedState.pendingLargeFiles.map { it.toPlannedDownload() }
            val importedKeys = LinkedHashSet<String>()
            for (planned in pendingSnapshot) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
                found++
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = strings["telegram.phase.downloading"],
                        message = strings.format("telegram.progress.retrying", planned.provisionalName),
                        currentFile = planned.provisionalName,
                        chats = chatsActive,
                        found = found,
                        imported = imported,
                        pendingLarge = pendingLarge,
                        failed = failed,
                    )
                }
                val result = downloadAndImport(myGeneration, token, activeClient, planned, maxDownloadBytes)
                when (result.outcome) {
                    DownloadOutcome.IMPORTED -> {
                        imported += result.importedCount
                        importedKeys += planned.dedupeKey
                    }
                    DownloadOutcome.PENDING_LARGE -> pendingLarge++
                    DownloadOutcome.FAILED -> {
                        failed++
                        errors += if (result.errorDetail.isNotBlank()) {
                            strings.format("telegram.error.file_detail", planned.provisionalName, result.errorDetail)
                        } else {
                            planned.provisionalName
                        }
                    }
                }
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = if (result.outcome == DownloadOutcome.IMPORTED) {
                            strings["telegram.phase.importing"]
                        } else {
                            it.phase
                        },
                        message = when (result.outcome) {
                            DownloadOutcome.IMPORTED ->
                                strings.format("telegram.progress.imported", planned.provisionalName)
                            DownloadOutcome.PENDING_LARGE ->
                                strings.format("telegram.progress.pending_over_limit", planned.provisionalName)
                            DownloadOutcome.FAILED ->
                                strings.format("telegram.progress.import_failed", planned.provisionalName)
                        },
                        currentFile = "",
                        chats = chatsActive,
                        found = found,
                        imported = imported,
                        pendingLarge = pendingLarge,
                        failed = failed,
                    )
                }
            }
            if (importedKeys.isNotEmpty()) {
                withContext(io) {
                    repository.updateTelegramState { current ->
                        if (generation.get() != myGeneration || current.token != token) return@updateTelegramState current
                        val processed = LinkedHashSet(current.processedFiles)
                        processed.addAll(importedKeys)
                        val boundedProcessed = if (processed.size > TelegramSyncPlanner.MAX_PROCESSED_KEYS) {
                            processed.toList().takeLast(TelegramSyncPlanner.MAX_PROCESSED_KEYS)
                        } else {
                            processed.toList()
                        }
                        current.copy(
                            processedFiles = boundedProcessed,
                            pendingLargeFiles = current.pendingLargeFiles.filter { it.dedupeKey !in importedKeys },
                            lastError = errors.firstOrNull().orEmpty(),
                        )
                    }
                }
                committedState = repository.data.value.telegram
                if (committedState.token != token || generation.get() != myGeneration) {
                    throw CancellationException("Telegram connection changed")
                }
            }
        }

        while (true) {
            if (batches >= TelegramSyncPlanner.MAX_UPDATE_BATCHES_PER_SYNC) {
                morePending = lastBatchFull
                break
            }
            currentCoroutineContext().ensureActive()
            if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
            updateProgress(myGeneration) {
                it.copy(
                    running = true,
                    phase = if (batches == 0) {
                        strings["telegram.phase.reading_updates"]
                    } else {
                        strings["telegram.phase.reading_more_updates"]
                    },
                    message = if (batches == 0) {
                        strings["telegram.progress.checking_new"]
                    } else {
                        strings["telegram.progress.checking_more"]
                    },
                    chats = chatsActive,
                    found = found,
                    imported = imported,
                    pendingLarge = pendingLarge,
                    failed = failed,
                    currentFile = "",
                )
            }
            val offset = TelegramSyncPlanner.requestOffset(committedState.lastUpdateId)
            val updates = activeClient.getUpdates(
                token = token,
                offset = offset,
                limit = TelegramSyncPlanner.DEFAULT_UPDATE_LIMIT,
            )
            if (updates.isEmpty()) break
            batches++
            lastBatchFull = updates.size >= TelegramSyncPlanner.DEFAULT_UPDATE_LIMIT
            val plan = TelegramSyncPlanner.plan(committedState, updates, botId, maxDownloadBytes)
            if (plan.state.lastUpdateId == committedState.lastUpdateId) break // only already-handled ids
            chatsActive = plan.state.chats.values.count { it.active }
            found += plan.downloads.size + plan.pendingLarge.size
            pendingLarge += plan.pendingLarge.size
            updateProgress(myGeneration) {
                it.copy(
                    running = true,
                    phase = if (plan.downloads.isEmpty()) {
                        strings["telegram.phase.reading_updates"]
                    } else {
                        strings["telegram.phase.downloading"]
                    },
                    message = when {
                        plan.downloads.isNotEmpty() ->
                            strings.plural(
                                plan.downloads.size,
                                "telegram.progress.downloading_files.one",
                                "telegram.progress.downloading_files.many",
                            )
                        plan.pendingLarge.isNotEmpty() ->
                            if (localServer) {
                                strings.plural(
                                    plan.pendingLarge.size,
                                    "telegram.progress.pending_limit_local.one",
                                    "telegram.progress.pending_limit_local.many",
                                )
                            } else {
                                strings.plural(
                                    plan.pendingLarge.size,
                                    "telegram.progress.pending_limit_cloud.one",
                                    "telegram.progress.pending_limit_cloud.many",
                                )
                            }
                        else -> strings["telegram.progress.checking_more"]
                    },
                    chats = chatsActive,
                    found = found,
                    imported = imported,
                    pendingLarge = pendingLarge,
                    failed = failed,
                    currentFile = "",
                )
            }

            val deferredKeys = LinkedHashSet<String>()
            for (planned in plan.downloads) {
                currentCoroutineContext().ensureActive()
                if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
                val provisionalName = planned.provisionalName
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = strings["telegram.phase.downloading"],
                        message = strings.format("telegram.progress.downloading_named", provisionalName),
                        currentFile = provisionalName,
                        chats = chatsActive,
                        found = found,
                        imported = imported,
                        pendingLarge = pendingLarge,
                        failed = failed,
                    )
                }
                val result = downloadAndImport(myGeneration, token, activeClient, planned, maxDownloadBytes)
                when (result.outcome) {
                    DownloadOutcome.IMPORTED -> imported += result.importedCount
                    DownloadOutcome.PENDING_LARGE -> {
                        pendingLarge++
                        deferredKeys += planned.dedupeKey
                    }
                    DownloadOutcome.FAILED -> {
                        failed++
                        errors += if (result.errorDetail.isNotBlank()) {
                            strings.format("telegram.error.file_detail", provisionalName, result.errorDetail)
                        } else {
                            provisionalName
                        }
                    }
                }
                updateProgress(myGeneration) {
                    it.copy(
                        running = true,
                        phase = if (result.outcome == DownloadOutcome.IMPORTED) {
                            strings["telegram.phase.importing"]
                        } else {
                            it.phase
                        },
                        message = when (result.outcome) {
                            DownloadOutcome.IMPORTED ->
                                strings.format("telegram.progress.imported", provisionalName)
                            DownloadOutcome.PENDING_LARGE ->
                                if (localServer) {
                                    strings.format("telegram.progress.pending_over_limit", provisionalName)
                                } else {
                                    strings.format("telegram.progress.kept_over_20mb", provisionalName)
                                }
                            DownloadOutcome.FAILED ->
                                strings.format("telegram.progress.import_failed", provisionalName)
                        },
                        currentFile = "",
                        chats = chatsActive,
                        found = found,
                        imported = imported,
                        pendingLarge = pendingLarge,
                        failed = failed,
                    )
                }
            }

            // Commit the cursor, chats and dedupe keys only after every file in this batch was
            // handled. Files above the active limit move from processed to pendingLargeFiles so
            // they are retried later instead of being lost.
            if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
            withContext(io) {
                repository.updateTelegramState { current ->
                    if (generation.get() != myGeneration || current.token != token) return@updateTelegramState current
                    val processed = LinkedHashSet(plan.state.processedFiles)
                    deferredKeys.forEach { processed.remove(it) }
                    val pendingMap = LinkedHashMap<String, TelegramPendingFile>()
                    for (entry in plan.state.pendingLargeFiles) {
                        if (entry.dedupeKey.isNotBlank()) pendingMap[entry.dedupeKey] = entry
                    }
                    for (planned in plan.downloads) {
                        if (planned.dedupeKey in deferredKeys) {
                            pendingMap.putIfAbsent(planned.dedupeKey, planned.toPendingFile())
                        }
                    }
                    val boundedPending = if (pendingMap.size > TelegramSyncPlanner.MAX_PENDING_LARGE_FILES) {
                        pendingMap.values.toList().takeLast(TelegramSyncPlanner.MAX_PENDING_LARGE_FILES)
                    } else {
                        pendingMap.values.toList()
                    }
                    current.copy(
                        botId = botId,
                        botUsername = botUsername,
                        lastUpdateId = plan.state.lastUpdateId,
                        chats = plan.state.chats,
                        processedFiles = processed.toList(),
                        pendingLargeFiles = boundedPending,
                        lastError = errors.firstOrNull().orEmpty(),
                    )
                }
            }
            committedState = repository.data.value.telegram
            if (committedState.token != token || generation.get() != myGeneration) {
                throw CancellationException("Telegram connection changed")
            }
            chatsActive = committedState.chats.values.count { it.active }
        }

        currentCoroutineContext().ensureActive()
        if (!isCurrent(myGeneration, token)) throw CancellationException("Telegram connection changed")
        val summary = buildSummary(imported, pendingLarge, failed, morePending, localServer)
        val lastError = summarizeErrors(errors)
        val finishedAt = now()
        withContext(io) {
            repository.updateTelegramState { current ->
                if (generation.get() != myGeneration || current.token != token) return@updateTelegramState current
                current.copy(
                    botId = botId,
                    botUsername = botUsername,
                    lastSyncAt = finishedAt,
                    lastSummary = summary,
                    lastError = lastError,
                )
            }
        }
        // A completed run means Telegram is reachable again; a later outage may notify once.
        unavailableAnnounced.set(false)
        val announce = trigger == "manual" || trigger == "connect" || imported > 0 || pendingLarge > 0 || failed > 0
        if (announce && generation.get() == myGeneration) {
            val text = if (lastError.isNotBlank()) {
                strings.format("telegram.summary.with_error", summary, lastError)
            } else {
                summary
            }
            _messages.tryEmit(text)
        }
        return TelegramSyncProgress(
            running = false,
            phase = strings["telegram.phase.done"],
            message = summary,
            chats = chatsActive,
            found = found,
            imported = imported,
            pendingLarge = pendingLarge,
            failed = failed,
            currentFile = "",
            error = lastError.takeIf { it.isNotBlank() },
        )
    }

    private data class DownloadResult(
        val outcome: DownloadOutcome,
        val importedCount: Int = 0,
        val errorDetail: String = "",
    )

    private suspend fun downloadAndImport(
        myGeneration: Long,
        token: String,
        activeClient: TelegramBotClient,
        planned: TelegramPlannedDownload,
        maxDownloadBytes: Long,
    ): DownloadResult {
        val provisionalName = planned.provisionalName
        updateProgress(myGeneration) {
            it.copy(
                running = true,
                phase = strings["telegram.phase.downloading"],
                message = strings.format("telegram.progress.downloading_named", provisionalName),
                currentFile = provisionalName,
            )
        }
        var result = DownloadResult(DownloadOutcome.FAILED)
        val tempDir = File(repository.tmpDir(), "telegram-${UUID.randomUUID()}")
        try {
            val remote = activeClient.getFile(token, planned.file.fileId)
            val remoteSize = maxOf(remote.fileSize, planned.file.fileSize)
            if (remoteSize > maxDownloadBytes) {
                result = DownloadResult(DownloadOutcome.PENDING_LARGE)
            } else {
                val remotePath = remote.filePath?.trim().orEmpty()
                if (remotePath.isBlank()) {
                    result = DownloadResult(DownloadOutcome.FAILED, errorDetail = strings["telegram.error.no_download_path"])
                } else {
                    val safeName = TelegramFileNames.safeDisplayName(planned.file, remotePath)
                    if (!tempDir.exists()) tempDir.mkdirs()
                    val tempFile = File(tempDir, safeName)
                    updateProgress(myGeneration) {
                        it.copy(
                            running = true,
                            phase = strings["telegram.phase.downloading"],
                            message = strings.format("telegram.progress.downloading_named", safeName),
                            currentFile = safeName,
                        )
                    }
                    activeClient.downloadFile(token, remotePath, tempFile, maxDownloadBytes)
                    currentCoroutineContext().ensureActive()
                    updateProgress(myGeneration) {
                        it.copy(
                            running = true,
                            phase = strings["telegram.phase.importing"],
                            message = strings.format("telegram.progress.importing_named", safeName),
                            currentFile = safeName,
                        )
                    }
                    val importResult = localImporter.importFiles(
                        files = listOf(tempFile),
                        meta = LocalImportSource(
                            source = SourceKind.TELEGRAM,
                            sourceUrl = planned.messageLink,
                            attribution = strings.format("telegram.attribution", planned.chatTitle),
                            playlistId = MuifyIds.TELEGRAM_PLAYLIST,
                            fallbackAlbum = "Telegram",
                        ),
                    )
                    result = if (importResult.tracks.isNotEmpty() && importResult.failedFiles.isEmpty()) {
                        DownloadResult(DownloadOutcome.IMPORTED, importedCount = importResult.tracks.size)
                    } else {
                        DownloadResult(DownloadOutcome.FAILED, errorDetail = strings["telegram.error.not_audio"])
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            when {
                error is TelegramApiException && isFatal(error) -> throw error
                error is TelegramApiException && error.reason == TelegramErrorReason.TOO_LARGE -> {
                    result = DownloadResult(DownloadOutcome.PENDING_LARGE)
                }
                else -> {
                    result = DownloadResult(DownloadOutcome.FAILED, errorDetail = fileErrorMessage(error))
                }
            }
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
        return result
    }

    private suspend fun failSync(
        myGeneration: Long,
        token: String,
        message: String,
        trigger: String = "manual",
    ): TelegramSyncProgress {
        if (isCurrent(myGeneration, token)) {
            try {
                withContext(io) {
                    repository.updateTelegramState { current ->
                        if (generation.get() != myGeneration || current.token != token) return@updateTelegramState current
                        current.copy(
                            lastSyncAt = now(),
                            lastSummary = strings["telegram.sync_didnt_finish"],
                            lastError = message,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // The failure is still reported in progress and via messages below.
            }
            val userInitiated = trigger == "manual" || trigger == "connect"
            val firstAutoNotice = if (userInitiated) {
                unavailableAnnounced.set(true)
                true
            } else {
                unavailableAnnounced.compareAndSet(false, true)
            }
            // Silent automatic polls still show the error in the Telegram card; only the first
            // auto failure per app load is surfaced as a snackbar (no repeated "unavailable" spam).
            if (generation.get() == myGeneration && (userInitiated || firstAutoNotice)) {
                _messages.tryEmit(message)
            }
        }
        return TelegramSyncProgress(
            running = false,
            phase = strings["telegram.phase.error"],
            message = strings["telegram.sync_didnt_finish"],
            error = message,
        )
    }

    private fun isCurrent(myGeneration: Long, token: String): Boolean =
        generation.get() == myGeneration && repository.data.value.telegram.token == token

    private fun updateProgress(myGeneration: Long, transform: (TelegramSyncProgress) -> TelegramSyncProgress) {
        _progress.update { current ->
            if (generation.get() == myGeneration) transform(current) else current
        }
    }

    private fun isFatal(error: TelegramApiException): Boolean = when (error.reason) {
        TelegramErrorReason.INVALID_TOKEN,
        TelegramErrorReason.WEBHOOK_ACTIVE,
        TelegramErrorReason.POLLING_CONFLICT,
        TelegramErrorReason.RATE_LIMITED,
        -> true
        else -> false
    }

    private fun botDisplayName(bot: TelegramBotInfo): String {
        val username = bot.username?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        return if (username != null) "@$username" else bot.firstName.trim().ifBlank { strings["telegram.your_bot"] }
    }

    private fun safeErrorMessage(error: Throwable): String = when (error) {
        is TelegramApiException -> error.message?.takeIf { it.isNotBlank() } ?: strings["telegram.error.request_failed_period"]
        else -> strings["telegram.error.sync_failed"]
    }

    private fun fileErrorMessage(error: Throwable): String = when (error) {
        is TelegramApiException -> error.message?.takeIf { it.isNotBlank() } ?: strings["telegram.error.request_failed"]
        else -> strings["telegram.error.download_or_read"]
    }

    private fun buildSummary(
        imported: Int,
        pendingLarge: Int,
        failed: Int,
        morePending: Boolean,
        localServer: Boolean,
    ): String {
        val importedText = if (imported > 0) {
            strings.plural(
                imported,
                "telegram.summary.imported.one",
                "telegram.summary.imported.many",
            )
        } else {
            ""
        }
        val extras = buildList {
            if (pendingLarge > 0) {
                add(
                    if (localServer) {
                        strings.format("telegram.summary.pending_limit_local", pendingLarge)
                    } else {
                        strings.format("telegram.summary.pending_over_20mb", pendingLarge)
                    },
                )
            }
            if (failed > 0) add(strings.format("telegram.summary.failed", failed))
        }
        val head = when {
            importedText.isNotEmpty() && extras.isNotEmpty() ->
                strings.format("telegram.summary.imported_and_extras", importedText, extras.joinToString(" · "))
            importedText.isNotEmpty() ->
                strings.format("telegram.summary.imported_to_playlist", importedText)
            extras.isNotEmpty() -> extras.joinToString(" · ").replaceFirstChar { it.uppercaseChar() }
            else -> strings["telegram.summary.up_to_date"]
        }
        return if (morePending) {
            strings.format("telegram.summary.more_pending", head)
        } else {
            head
        }
    }

    private fun summarizeErrors(errors: List<String>): String {
        val unique = errors.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (unique.isEmpty()) return ""
        val shown = unique.take(3).joinToString(" · ")
        val text = if (unique.size > 3) {
            strings.format("telegram.errors.more", shown, unique.size - 3)
        } else {
            shown
        }
        return text.take(600)
    }

    private enum class DownloadOutcome { IMPORTED, PENDING_LARGE, FAILED }

    private companion object {
        const val AUTO_SYNC_START_DELAY_MS = 1_500L
        const val AUTO_SYNC_DEBOUNCE_MS = 1_200L
        const val AUTO_SYNC_COOLDOWN_MS = 2_500L
        // Resume/startup checks already cover normal use; this backstop is intentionally sparse
        // so a connected bot does not wake the radio every 45 seconds while the app is open.
        const val AUTO_SYNC_INTERVAL_MS = 5 * 60 * 1000L
    }
}
