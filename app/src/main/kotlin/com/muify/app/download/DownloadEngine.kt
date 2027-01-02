package com.muify.app.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.muify.app.data.LibraryRepository
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.model.Track
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private data class DownloadResult(
    val audioRel: String,
    val coverRel: String?,
    val bytes: Long,
)

/** Thrown inside the worker when a task was paused, cancelled or superseded mid-transfer. */
private class DownloadAbortedException : IOException("Download stopped")

/**
 * Sequential-ish (2 workers) download queue for full-length audio files.
 * Writes to filesDir/tmp first, verifies, then atomically moves into filesDir/audio.
 * Partial files are kept on failure and resumed with HTTP Range on retry/pause/resume.
 *
 * Bulk controls: [pauseAll] parks queued/running tasks as PAUSED (keeping `.part` bytes),
 * [resumeAllPaused] re-queues them in deterministic task order, and [stopAll] cancels active
 * (and by default paused) tasks while leaving COMPLETED/FAILED/CANCELLED untouched.
 */
class DownloadEngine(
    private val context: Context,
    private val repository: LibraryRepository,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val taskTracks = ConcurrentHashMap<String, Track>()
    private val taskUrls = ConcurrentHashMap<String, String>()
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val lastProgressAt = ConcurrentHashMap<String, Long>()

    /** Guards [pending], [queuedOrActive], [workers], [attemptTokens] and task status transitions. */
    private val stateLock = Any()
    private val pending = ArrayDeque<String>()
    private val queuedOrActive = HashSet<String>()
    private var workers = 0
    private val attemptTokens = HashMap<String, Long>()
    private var nextToken = 0L

    fun enqueue(track: Track, url: String, sourceLabel: String) {
        if (track.id.isBlank() || url.isBlank()) return
        val existingAudio = track.audioPath?.let { File(context.filesDir, it) }
        if (existingAudio != null && existingAudio.exists() && existingAudio.length() > 0) return
        synchronized(stateLock) {
            val existingTask = _tasks.value.firstOrNull { it.trackId == track.id }
            if (existingTask?.isActive == true) return
            taskTracks[track.id] = track
            taskUrls[track.id] = url
            lastProgressAt.remove(track.id)
            val fresh = DownloadTask(
                id = track.id,
                trackId = track.id,
                title = track.title,
                artist = track.artistLine,
                album = track.albumTitle,
                sourceLabel = sourceLabel,
                status = DownloadStatus.QUEUED,
            )
            _tasks.update { list -> list.filterNot { it.trackId == track.id } + fresh }
            attemptTokens.remove(track.id)
            pending.remove(track.id)
            pending.addLast(track.id)
            queuedOrActive.add(track.id)
        }
        maybeStartWorkers()
        DownloadService.ensureRunning(context)
    }

    fun enqueueAll(entries: List<Pair<Track, String>>, sourceLabel: String) {
        entries.forEach { (track, url) -> enqueue(track, url, sourceLabel) }
    }

    fun cancel(trackId: String) {
        val calls = ArrayList<Call>()
        synchronized(stateLock) { stopTaskLocked(trackId, includePaused = true, calls) }
        calls.forEach { it.cancel() }
    }

    /** Pauses one queued/running task, keeping its partial `.part` file for [resume]. */
    fun pause(trackId: String): Boolean {
        var call: Call? = null
        val paused = synchronized(stateLock) {
            val task = currentTaskLocked(trackId) ?: return false
            if (!task.isActive) return false
            updateTaskLocked(trackId) { it.copy(status = DownloadStatus.PAUSED, error = null) }
            pending.remove(trackId)
            queuedOrActive.remove(trackId)
            call = activeCalls.remove(trackId)
            true
        }
        if (!paused) return false
        call?.cancel()
        return true
    }

    /** Pauses every QUEUED/RUNNING task. Returns how many were paused. */
    fun pauseAll(): Int {
        val calls = ArrayList<Call>()
        val count = synchronized(stateLock) {
            var paused = 0
            for (task in _tasks.value) {
                if (!task.isActive) continue
                val trackId = task.trackId
                updateTaskLocked(trackId) { it.copy(status = DownloadStatus.PAUSED, error = null) }
                pending.remove(trackId)
                queuedOrActive.remove(trackId)
                activeCalls.remove(trackId)?.let { calls += it }
                paused++
            }
            paused
        }
        calls.forEach { it.cancel() }
        return count
    }

    /** Re-queues one PAUSED task and resumes from its partial file. */
    fun resume(trackId: String): Boolean {
        val resumed = synchronized(stateLock) {
            val task = currentTaskLocked(trackId) ?: return false
            if (task.status != DownloadStatus.PAUSED) return false
            updateTaskLocked(trackId) { it.copy(status = DownloadStatus.QUEUED, error = null) }
            attemptTokens.remove(trackId)
            pending.remove(trackId)
            pending.addLast(trackId)
            queuedOrActive.add(trackId)
            true
        }
        if (!resumed) return false
        maybeStartWorkers()
        DownloadService.ensureRunning(context)
        return true
    }

    /** Re-queues every PAUSED task in deterministic list order. Returns how many were queued. */
    fun resumeAllPaused(): Int {
        val count = synchronized(stateLock) {
            var resumed = 0
            for (task in _tasks.value.filter { it.status == DownloadStatus.PAUSED }) {
                val trackId = task.trackId
                updateTaskLocked(trackId) { it.copy(status = DownloadStatus.QUEUED, error = null) }
                attemptTokens.remove(trackId)
                pending.remove(trackId)
                pending.addLast(trackId)
                queuedOrActive.add(trackId)
                resumed++
            }
            resumed
        }
        if (count > 0) {
            maybeStartWorkers()
            DownloadService.ensureRunning(context)
        }
        return count
    }

    /**
     * Cancels every active task (plus PAUSED tasks unless [includePaused] is false), keeping
     * partial files for a manual retry. COMPLETED/FAILED/CANCELLED tasks are untouched.
     */
    fun stopAll(includePaused: Boolean = true): Int {
        val calls = ArrayList<Call>()
        val count = synchronized(stateLock) {
            var stopped = 0
            for (task in _tasks.value) {
                if (stopTaskLocked(task.trackId, includePaused, calls)) stopped++
            }
            stopped
        }
        calls.forEach { it.cancel() }
        return count
    }

    fun cancelAllActive(): Int = stopAll(includePaused = false)

    fun retry(trackId: String) {
        val task = _tasks.value.firstOrNull { it.trackId == trackId } ?: return
        if (task.isActive || task.status == DownloadStatus.PAUSED) return
        val track = taskTracks[trackId] ?: repository.data.value.track(trackId) ?: return
        val url = taskUrls[trackId] ?: track.sourceUrl?.takeIf { it.isNotBlank() } ?: return
        enqueue(track, url, task.sourceLabel)
    }

    fun retryAllFailed() {
        _tasks.value.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }
            .forEach { retry(it.trackId) }
    }

    fun removeTask(trackId: String) {
        val calls = ArrayList<Call>()
        synchronized(stateLock) {
            val task = currentTaskLocked(trackId) ?: return
            if (task.isActive || task.status == DownloadStatus.PAUSED) {
                updateTaskLocked(trackId) { it.copy(status = DownloadStatus.CANCELLED, error = null) }
            }
            pending.remove(trackId)
            queuedOrActive.remove(trackId)
            attemptTokens.remove(trackId)
            activeCalls.remove(trackId)?.let { calls += it }
            _tasks.update { list -> list.filterNot { it.trackId == trackId } }
            taskTracks.remove(trackId)
            taskUrls.remove(trackId)
            lastProgressAt.remove(trackId)
        }
        calls.forEach { it.cancel() }
    }

    fun clearFinished() {
        val keep = { task: DownloadTask -> task.isActive || task.status == DownloadStatus.PAUSED }
        val finished = synchronized(stateLock) {
            val finishedIds = _tasks.value.filterNot(keep).map { it.trackId }.toSet()
            _tasks.update { list -> list.filter(keep) }
            finishedIds
        }
        finished.forEach { id ->
            taskTracks.remove(id)
            taskUrls.remove(id)
            lastProgressAt.remove(id)
        }
    }

    /**
     * Deletes partial `.part` files in the download temp directory that are older than
     * [maxAgeMillis] and do not belong to an active or paused download. Safe to call at any time;
     * files for queued/running/paused downloads and recently touched partials are preserved so
     * resumable downloads keep working. Returns the number of files removed.
     */
    fun cleanupStaleParts(maxAgeMillis: Long = 7L * 24 * 3600 * 1000): Int {
        val dir = repository.tmpDir()
        val cutoff = now() - maxAgeMillis.coerceAtLeast(0L)
        val activeNames = HashSet<String>()
        val activeTrackIds = _tasks.value
            .filter { it.isActive || it.status == DownloadStatus.PAUSED }
            .map { it.trackId }
            .toMutableSet()
        activeTrackIds += activeCalls.keys
        for (trackId in activeTrackIds) {
            activeNames += "${safeFileId(trackId)}$PART_EXTENSION"
            val track = taskTracks[trackId] ?: repository.data.value.track(trackId)
            val coverSeed = track?.albumId ?: trackId
            activeNames += "cover-${safeFileId(coverSeed)}$PART_EXTENSION"
        }
        return runCatching {
            dir.listFiles()?.count { file ->
                file.isFile &&
                    file.name.endsWith(PART_EXTENSION) &&
                    file.name !in activeNames &&
                    file.lastModified() < cutoff &&
                    runCatching { file.delete() }.getOrDefault(false)
            } ?: 0
        }.getOrDefault(0)
    }

    private fun maybeStartWorkers() {
        var toStart = 0
        synchronized(stateLock) {
            while (workers < MAX_WORKERS && pending.isNotEmpty()) {
                workers++
                toStart++
            }
        }
        repeat(toStart) {
            scope.launch(io) { workerLoop() }
        }
    }

    private suspend fun workerLoop() {
        try {
            while (true) {
                val trackId = synchronized(stateLock) { pending.removeFirstOrNull() } ?: break
                val token: Long
                synchronized(stateLock) {
                    val task = currentTaskLocked(trackId)
                    if (task?.status != DownloadStatus.QUEUED) {
                        // Stale entry: paused/cancelled/removed, or another worker already started it.
                        if (task == null || task.status != DownloadStatus.RUNNING) {
                            queuedOrActive.remove(trackId)
                        }
                        continue
                    }
                    token = ++nextToken
                    attemptTokens[trackId] = token
                    updateTaskLocked(trackId) {
                        it.copy(
                            status = DownloadStatus.RUNNING,
                            bytesDownloaded = 0L,
                            totalBytes = -1L,
                            error = null,
                        )
                    }
                }
                val track = taskTracks[trackId]
                val url = taskUrls[trackId]
                if (track == null || url == null) {
                    failAttemptIfCurrent(trackId, token, strings["download_manager.info_lost"])
                    continue
                }
                try {
                    val result = performDownload(track, trackId, url, token)
                    val shouldImport: Boolean
                    synchronized(stateLock) {
                        val task = currentTaskLocked(trackId)
                        shouldImport = when {
                            task == null || attemptTokens[trackId] != token -> false
                            task.status == DownloadStatus.CANCELLED -> {
                                finishLocked(trackId, DownloadStatus.CANCELLED, null)
                                false
                            }
                            // RUNNING, or a PAUSE that landed after the bytes were already
                            // moved into audio/: prefer completing so no file is orphaned.
                            else -> true
                        }
                    }
                    if (shouldImport) {
                        val finalTrack = track.copy(
                            audioPath = result.audioRel,
                            localCoverPath = result.coverRel ?: track.localCoverPath,
                            addedAt = track.addedAt.takeIf { it > 0 } ?: now(),
                        )
                        repository.upsertTrack(finalTrack)
                        synchronized(stateLock) {
                            val task = currentTaskLocked(trackId)
                            if (task != null && attemptTokens[trackId] == token) {
                                if (task.status != DownloadStatus.CANCELLED) {
                                    updateTaskLocked(trackId) {
                                        it.copy(
                                            status = DownloadStatus.COMPLETED,
                                            bytesDownloaded = result.bytes,
                                            totalBytes = result.bytes,
                                            error = null,
                                        )
                                    }
                                }
                                attemptTokens.remove(trackId)
                                queuedOrActive.remove(trackId)
                            }
                        }
                    }
                } catch (error: Throwable) {
                    handleWorkerFailure(trackId, token, error)
                }
            }
        } finally {
            var shouldStart = false
            synchronized(stateLock) {
                workers--
                shouldStart = pending.isNotEmpty() && workers < MAX_WORKERS
            }
            if (shouldStart) maybeStartWorkers()
        }
    }

    private fun handleWorkerFailure(trackId: String, token: Long, error: Throwable) {
        val failedMessage: String? = if (error !is DownloadAbortedException) {
            Log.w(TAG, "Download failed for $trackId", error)
            friendlyError(error)
        } else {
            null
        }
        synchronized(stateLock) {
            val task = currentTaskLocked(trackId) ?: return
            if (attemptTokens[trackId] != token) return
            when (task.status) {
                DownloadStatus.CANCELLED -> finishLocked(trackId, DownloadStatus.CANCELLED, null)
                DownloadStatus.PAUSED -> Unit // Stay paused with partial bytes kept for resume.
                DownloadStatus.RUNNING -> {
                    if (error is DownloadAbortedException) {
                        // Defensive: an abort always follows a pause/cancel, so keep it paused.
                        updateTaskLocked(trackId) { it.copy(status = DownloadStatus.PAUSED, error = null) }
                        attemptTokens.remove(trackId)
                        queuedOrActive.remove(trackId)
                    } else {
                        finishLocked(trackId, DownloadStatus.FAILED, failedMessage)
                    }
                }
                else -> Unit
            }
        }
    }

    private fun failAttemptIfCurrent(trackId: String, token: Long, message: String) {
        synchronized(stateLock) {
            val task = currentTaskLocked(trackId) ?: return
            if (attemptTokens[trackId] != token) return
            if (task.status == DownloadStatus.RUNNING) {
                finishLocked(trackId, DownloadStatus.FAILED, message)
            }
        }
    }

    private fun finishLocked(trackId: String, status: DownloadStatus, error: String?) {
        updateTaskLocked(trackId) { it.copy(status = status, error = error) }
        attemptTokens.remove(trackId)
        queuedOrActive.remove(trackId)
    }

    private fun stopTaskLocked(trackId: String, includePaused: Boolean, calls: MutableList<Call>): Boolean {
        val task = currentTaskLocked(trackId) ?: return false
        if (!(task.isActive || (includePaused && task.status == DownloadStatus.PAUSED))) return false
        updateTaskLocked(trackId) { it.copy(status = DownloadStatus.CANCELLED, error = null) }
        pending.remove(trackId)
        queuedOrActive.remove(trackId)
        attemptTokens.remove(trackId)
        activeCalls.remove(trackId)?.let { calls += it }
        return true
    }

    private fun currentTaskLocked(trackId: String): DownloadTask? =
        _tasks.value.firstOrNull { it.trackId == trackId }

    private fun updateTaskLocked(trackId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> list.map { if (it.trackId == trackId) transform(it) else it } }
    }

    private fun isAttemptRunning(trackId: String, token: Long): Boolean = synchronized(stateLock) {
        attemptTokens[trackId] == token && currentTaskLocked(trackId)?.status == DownloadStatus.RUNNING
    }

    private fun updateProgressIfRunning(trackId: String, token: Long, bytes: Long, total: Long) {
        synchronized(stateLock) {
            if (attemptTokens[trackId] != token) return
            val task = currentTaskLocked(trackId) ?: return
            if (task.status != DownloadStatus.RUNNING) return
            updateTaskLocked(trackId) { it.copy(bytesDownloaded = bytes, totalBytes = total) }
        }
    }

    private fun performDownload(track: Track, trackId: String, url: String, token: Long): DownloadResult {
        if (repository.data.value.settings.downloadOverWifiOnly && !isOnUnmeteredNetwork()) {
            throw IOException(strings["download_manager.wifi_only"])
        }
        if (usableSpaceBytes() < MIN_FREE_START_BYTES) {
            throw IOException(strings["download_manager.no_storage"])
        }
        val safeId = safeFileId(trackId)
        val tmp = File(repository.tmpDir(), "$safeId$PART_EXTENSION")
        var lastError: IOException? = null
        for (attempt in 0..1) {
            if (!isAttemptRunning(trackId, token)) throw DownloadAbortedException()
            val offset = if (tmp.exists()) tmp.length() else 0L
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", InternetArchiveSourceUserAgent)
                .header("Accept", "audio/*,application/octet-stream,*/*")
            if (offset > 0) builder.header("Range", "bytes=$offset-")
            val call = client.newCall(builder.build())
            activeCalls[trackId] = call
            try {
                if (!isAttemptRunning(trackId, token)) {
                    call.cancel()
                    throw DownloadAbortedException()
                }
                call.execute().use { response ->
                    if (!isAttemptRunning(trackId, token)) throw DownloadAbortedException()
                    if (response.code == 416 && offset > 0) {
                        tmp.delete()
                        if (attempt == 0) return@use
                    }
                    if (!response.isSuccessful) {
                        throw IOException(strings.format("download_manager.http_error", response.code))
                    }
                    val body = response.body ?: throw IOException(strings["download_manager.empty_response"])
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.contains("text/html") || contentType.contains("application/json") || contentType.contains("text/plain")) {
                        throw IOException(strings["download_manager.not_audio"])
                    }
                    val append = response.code == 206 && offset > 0
                    val startOffset = if (append) offset else 0L
                    val contentLength = body.contentLength()
                    val total = when {
                        contentLength >= 0 && append -> offset + contentLength
                        contentLength >= 0 -> contentLength
                        else -> -1L
                    }
                    var written = startOffset
                    updateProgressIfRunning(trackId, token, written, total)
                    body.byteStream().use { input ->
                        FileOutputStream(tmp, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var nextSpaceCheckAt = written + SPACE_CHECK_INTERVAL_BYTES
                            var readsSinceCancelCheck = 0
                            while (true) {
                                // Check lock + task status every ~512 KiB instead of every 64 KiB read;
                                // cancelling the OkHttp call still interrupts input.read() immediately.
                                if (readsSinceCancelCheck == 0 && !isAttemptRunning(trackId, token)) {
                                    throw DownloadAbortedException()
                                }
                                readsSinceCancelCheck = (readsSinceCancelCheck + 1) and 7
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                if (written >= nextSpaceCheckAt) {
                                    nextSpaceCheckAt = written + SPACE_CHECK_INTERVAL_BYTES
                                    if (usableSpaceBytes() < MIN_FREE_DURING_BYTES) {
                                        throw IOException(strings["download_manager.storage_filled"])
                                    }
                                }
                                val nowNanos = System.nanoTime()
                                val last = lastProgressAt[trackId] ?: 0L
                                if (nowNanos - last > PROGRESS_UPDATE_INTERVAL_NANOS) {
                                    lastProgressAt[trackId] = nowNanos
                                    updateProgressIfRunning(trackId, token, written, total)
                                }
                            }
                            output.fd.sync()
                        }
                    }
                    if (total > 0 && written < total) {
                        throw IOException(strings["download_manager.connection_dropped"])
                    }
                    if (!isAttemptRunning(trackId, token)) throw DownloadAbortedException()
                    if (written < MIN_AUDIO_BYTES) {
                        tmp.delete()
                        throw IOException(strings["download_manager.too_small"])
                    }
                    val extension = audioExtension(url, contentType)
                    val dest = File(repository.audioDir(), "$safeId.$extension")
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                    val audioRel = "audio/${dest.name}"
                    val coverRel = downloadCover(track)
                    updateProgressIfRunning(trackId, token, written, written)
                    return DownloadResult(audioRel, coverRel, written)
                }
            } catch (aborted: DownloadAbortedException) {
                throw aborted
            } catch (error: IOException) {
                if (!isAttemptRunning(trackId, token)) throw DownloadAbortedException()
                lastError = error
                val message = error.message.orEmpty()
                if (message == "Cancelled" || message == "Canceled") throw DownloadAbortedException()
                val storageMessage = storageFailureMessage(message)
                if (storageMessage != null) {
                    // Keep the partial .part file so retry can resume once space is freed.
                    throw if (storageMessage == message) error else IOException(storageMessage, error)
                }
                if (attempt == 1) throw error
            } finally {
                activeCalls.remove(trackId, call)
            }
        }
        throw lastError ?: IOException(strings["download_manager.failed"])
    }

    private fun usableSpaceBytes(): Long =
        runCatching { context.filesDir.usableSpace }.getOrDefault(Long.MAX_VALUE)

    private fun safeFileId(raw: String): String = raw.replace(UNSAFE_FILE_CHARS, "_")

    private fun storageFailureMessage(message: String): String? {
        val noStorage = strings["download_manager.no_storage"]
        val storageFilled = strings["download_manager.storage_filled"]
        return when {
            message.contains("Not enough free storage", ignoreCase = true) || message == noStorage ->
                noStorage
            message.contains("Storage filled up", ignoreCase = true) ||
                message.contains("ENOSPC", ignoreCase = true) ||
                message.contains("No space left", ignoreCase = true) ||
                message == storageFilled ->
                storageFilled
            else -> null
        }
    }

    private fun audioExtension(url: String, contentType: String): String {
        val path = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty()
        val fromUrl = path.substringAfterLast('.', "").lowercase()
        if (fromUrl in AUDIO_EXTENSIONS) return fromUrl
        return when {
            contentType.contains("mpeg") || contentType.contains("mp3") -> "mp3"
            contentType.contains("mp4") || contentType.contains("m4a") || contentType.contains("aac") -> "m4a"
            contentType.contains("ogg") || contentType.contains("opus") -> "ogg"
            contentType.contains("flac") -> "flac"
            contentType.contains("wav") -> "wav"
            contentType.contains("webm") -> "webm"
            else -> "mp3"
        }
    }

    private fun downloadCover(track: Track): String? {
        val url = track.coverUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return null
        val name = safeFileId(track.albumId ?: track.id)
        val tmp = File(repository.tmpDir(), "cover-$name$PART_EXTENSION")
        val dest = File(repository.coversDir(), "$name.jpg")
        if (dest.exists() && dest.length() > 1000) return "covers/${dest.name}"
        return runCatching {
            val request = Request.Builder().url(url).header("User-Agent", InternetArchiveSourceUserAgent).build()
            val call = client.newCall(request)
            call.execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                val type = response.header("Content-Type").orEmpty().lowercase()
                if (type.startsWith("text/") || type.contains("json")) return@use null
                if (body.contentLength() > MAX_COVER_BYTES) return@use null
                body.byteStream().use { input -> FileOutputStream(tmp).use { output -> input.copyTo(output) } }
                if (tmp.length() < 200) {
                    tmp.delete()
                    return@use null
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                "covers/${dest.name}"
            }
        }.getOrNull()
    }

    private fun isOnUnmeteredNetwork(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = manager.activeNetwork ?: return true
        val capabilities = manager.getNetworkCapabilities(network) ?: return true
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun friendlyError(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("storage", ignoreCase = true) -> message
            message.contains("ENOSPC", ignoreCase = true) || message.contains("No space left", ignoreCase = true) ->
                strings["download_manager.storage_filled"]
            message.contains("timeout", ignoreCase = true) -> strings["download_manager.timed_out"]
            message.contains("resolve", ignoreCase = true) || message.contains("Failed to connect", ignoreCase = true) ->
                strings["download_manager.offline"]
            message.contains("HTTP 404") || message.contains("HTTP 410") -> strings["download_manager.unavailable"]
            message.isNotBlank() -> message
            else -> strings["download_manager.failed_generic"]
        }
    }

    companion object {
        private const val TAG = "DownloadEngine"
        private const val MAX_WORKERS = 2
        private const val MIN_AUDIO_BYTES = 16 * 1024L
        private const val MAX_COVER_BYTES = 6L * 1024 * 1024
        private const val MIN_FREE_START_BYTES = 80L * 1024 * 1024
        private const val MIN_FREE_DURING_BYTES = 20L * 1024 * 1024
        private const val SPACE_CHECK_INTERVAL_BYTES = 4L * 1024 * 1024
        // UI/notification progress does not need 8 Hz StateFlow churn per worker; final progress
        // and status transitions are still emitted immediately.
        private const val PROGRESS_UPDATE_INTERVAL_NANOS = 1_000_000_000L
        private const val PART_EXTENSION = ".part"
        private val UNSAFE_FILE_CHARS = Regex("[^A-Za-z0-9._-]")
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "webm")
        private const val InternetArchiveSourceUserAgent = "Muify/0.1 (Android; local music player)"
    }
}
