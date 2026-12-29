package com.muify.app.sync

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.documentfile.provider.DocumentFile
import com.muify.app.data.LibraryRepository
import com.muify.app.data.LocalFileImporter
import com.muify.app.data.LocalImport
import com.muify.app.data.LocalMetadataIndex
import com.muify.app.data.LocalTrackMatcher
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.SyncedFileRecord
import com.muify.app.model.SyncedFolder
import com.muify.app.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class FolderSyncProgress(
    val running: Boolean = false,
    val folderId: String? = null,
    val folderName: String = "",
    val scanning: Boolean = false,
    /** True while deep verification is hashing files instead of syncing metadata. */
    val verifying: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentFile: String = "",
)

data class FolderSyncOutcome(
    val folderId: String,
    val folderName: String,
    val added: Int = 0,
    val updated: Int = 0,
    val removed: Int = 0,
    val unchanged: Int = 0,
    val merged: Int = 0,
    val failed: Int = 0,
    val error: String? = null,
    /** Files whose contents were successfully hashed during deep verification. */
    val verified: Int = 0,
    /** Files that couldn't be opened/hashed during deep verification (fell back to metadata). */
    val verifyFailed: Int = 0,
) {
    val changed: Int get() = added + updated + removed
}

/**
 * Mirrors user-chosen phone folders (SAF document trees) into the local library. New files are
 * imported, modified files update the same deterministic track id, and files removed from the
 * folder are removed from Muify. Batches are applied to the repository once per folder.
 *
 * Sync is automatic while the app is alive:
 *  - ContentObservers on each synced tree URI debounce (~1.2 s) into a check when a provider
 *    reports changes;
 *  - the app returning to the foreground schedules a check, and a foreground poll checks every
 *    [AUTO_CHECK_INTERVAL_MS] as a backstop for providers that don't notify;
 *  - checks are cooldown-gated ([AUTO_CHECK_COOLDOWN_MS]) and silent when nothing changed.
 * Automatic checks compare a cheap metadata fingerprint ([FolderSyncPlanner.scanFingerprint]) so
 * unchanged folders never invoke the matcher/planner or write files. Reading every audio byte on
 * each automatic check would transfer the whole library over SAF (time, IO, battery); hashing is
 * reserved for the manual [verifyContents] deep check.
 */
class FolderSyncManager(
    private val context: Context,
    private val repository: LibraryRepository,
    private val localImporter: LocalFileImporter,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    private val _progress = MutableStateFlow(FolderSyncProgress())
    val progress: StateFlow<FolderSyncProgress> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val running = AtomicBoolean(false)
    private val autoCheckGate = FolderAutoCheckGate(AUTO_CHECK_COOLDOWN_MS, now)
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    // Automatic-sync state. Observers, debounce and the foreground poll are driven on the main
    // thread; [autoCheck] and [launchSync] are safe from any thread. Observers stay registered in
    // the background but only set [pendingContentChange], so no scanning happens off-screen.
    @Volatile private var monitoringStarted = false
    @Volatile private var appForeground = false
    @Volatile private var pendingContentChange = false
    @Volatile private var lastCheckAt = 0L
    private var debounceJob: Job? = null
    private var pollJob: Job? = null
    private val folderObservers = HashMap<String, RegisteredObserver>()

    fun syncAll(trigger: String = "manual") {
        launchSync(manual = trigger == "manual") { repository.data.value.syncedFolders }
    }

    fun syncFolder(folderId: String) {
        launchSync(manual = true) {
            listOfNotNull(repository.data.value.syncedFolders.firstOrNull { it.id == folderId })
        }
    }

    /**
     * Manual deep verification: scans metadata, streams SHA-256 over every scanned audio URI and
     * compares it with the stored [SyncedFileRecord.contentHash]. Files whose content changed
     * without a size/mtime change are re-imported. This is deliberately not automatic: hashing
     * the whole library over SAF reads every byte, whereas routine changes are caught by the
     * metadata fingerprint, ContentObserver notifications and the foreground poll.
     */
    fun verifyContents(folderId: String? = null) {
        launchSync(manual = true, deepVerify = true) {
            val folders = repository.data.value.syncedFolders
            if (folderId == null) folders else folders.filter { it.id == folderId }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Automatic change detection
    // ---------------------------------------------------------------------------------------------

    /**
     * Starts automatic folder sync for the lifetime of [scope]:
     *  - registers a ContentObserver on every synced SAF tree URI and follows repository changes
     *    (new folders are observed, removed folders are unregistered). Observers stay registered
     *    in the background so a real folder change queues a check without scanning; they do not
     *    poll and therefore cause no periodic wakeups;
     *  - the UI lifecycle drives [setAppForeground], which schedules a resumed check when there
     *    is a pending change or enough time has passed, and runs the sparse foreground poll.
     */
    fun startMonitoring() {
        if (monitoringStarted) return
        monitoringStarted = true
        scope.launch {
            repository.data
                .map { data -> data.syncedFolders.map { it.id to it.uri } }
                .distinctUntilChanged()
                .collect { folders -> mainHandler.post { applyFolderList(folders) } }
        }
    }

    /** Must run on the main thread. Keeps observers and the backstop poll aligned with folders. */
    private fun applyFolderList(folders: List<Pair<String, String>>) {
        updateFolderObservers(folders)
        if (!appForeground) return
        if (folders.isEmpty()) {
            stopForegroundPolling()
        } else {
            startForegroundPolling()
        }
    }

    /**
     * Tracks whether the app is in the foreground (from the activity lifecycle). Returning to the
     * foreground schedules a debounced, cooldown-gated check when a change was observed or the
     * last check is stale, then starts the periodic poll; backgrounding stops the poll and defers
     * any change until the next resume.
     */
    fun setAppForeground(foreground: Boolean) {
        runOnMain {
            if (appForeground == foreground) return@runOnMain
            appForeground = foreground
            val folders = repository.data.value.syncedFolders.map { it.id to it.uri }
            // Retry observer registration in case folder permissions changed while backgrounded.
            updateFolderObservers(folders)
            if (foreground) {
                if (folders.isNotEmpty()) {
                    val pending = pendingContentChange
                    val stale = now() - lastCheckAt >= AUTO_CHECK_RESUME_MIN_INTERVAL_MS
                    pendingContentChange = false
                    // A quick app switch with no observed change does not need a full SAF walk;
                    // the observer queue, stale check and sparse poll still cover missed providers.
                    if (pending || stale) {
                        scheduleDebouncedCheck(if (pending) "content" else "resume")
                    }
                    startForegroundPolling()
                } else {
                    pendingContentChange = false
                    stopForegroundPolling()
                }
            } else {
                stopForegroundPolling()
                if (debounceJob?.isActive == true) {
                    debounceJob?.cancel()
                    debounceJob = null
                    pendingContentChange = true
                }
            }
        }
    }

    /**
     * One automatic sync attempt (startup, resume, content change or periodic poll). Does nothing
     * (or defers until foreground) without folders, while a sync runs, or within the cooldown.
     * Automatic runs stay silent unless something changed or failed.
     */
    @Suppress("UNUSED_PARAMETER")
    fun autoCheck(trigger: String) {
        if (!appForeground) {
            pendingContentChange = true
            return
        }
        val folders = repository.data.value.syncedFolders
        if (!autoCheckGate.tryAcquire(hasFolders = folders.isNotEmpty(), alreadyRunning = running.get())) return
        launchSync(manual = false) { repository.data.value.syncedFolders }
    }

    /** Coalesces ContentObserver bursts (a batch copy fires many callbacks) into one check. */
    private fun scheduleDebouncedCheck(trigger: String) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(AUTO_CHECK_DEBOUNCE_MS)
            if (appForeground) {
                autoCheck(trigger)
            } else {
                pendingContentChange = true
            }
        }
    }

    private fun startForegroundPolling() {
        stopForegroundPolling()
        pollJob = scope.launch {
            while (isActive && appForeground) {
                // A slow scan keeps [running] set and the overlapping tick is skipped by the gate,
                // so ticks never pile up and no extra backoff is needed.
                delay(AUTO_CHECK_INTERVAL_MS)
                if (!appForeground) break
                if (pendingContentChange) {
                    pendingContentChange = false
                    autoCheck("content")
                } else {
                    autoCheck("periodic")
                }
            }
        }
    }

    private fun stopForegroundPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun onFolderContentChanged() {
        if (!appForeground) {
            pendingContentChange = true
            return
        }
        scheduleDebouncedCheck("content")
    }

    /** Must run on the main thread. Keeps ContentObserver registrations in sync with folders. */
    private fun updateFolderObservers(folders: List<Pair<String, String>>) {
        val desired = folders.toMap()
        val iterator = folderObservers.entries.iterator()
        while (iterator.hasNext()) {
            val (id, registered) = iterator.next()
            if (desired[id] != registered.uri) {
                runCatching { context.contentResolver.unregisterContentObserver(registered.observer) }
                iterator.remove()
            }
        }
        for ((id, uri) in desired) {
            if (id in folderObservers || uri.isBlank()) continue
            val treeUri = runCatching { Uri.parse(uri) }.getOrNull() ?: continue
            val observer = object : ContentObserver(mainHandler) {
                @Suppress("DEPRECATION")
                override fun onChange(selfChange: Boolean) = onFolderContentChanged()

                override fun onChange(selfChange: Boolean, uri: Uri?) = onFolderContentChanged()
            }
            val registered = runCatching {
                context.contentResolver.registerContentObserver(treeUri, true, observer)
            }.isSuccess
            if (registered) folderObservers[id] = RegisteredObserver(uri, observer)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private data class RegisteredObserver(val uri: String, val observer: ContentObserver)

    // ---------------------------------------------------------------------------------------------
    // Sync execution
    // ---------------------------------------------------------------------------------------------

    private fun launchSync(
        manual: Boolean,
        deepVerify: Boolean = false,
        foldersProvider: () -> List<SyncedFolder>,
    ) {
        if (!running.compareAndSet(false, true)) {
            if (manual) {
                _messages.tryEmit(
                    if (deepVerify) {
                        strings["folder.already_running.verify"]
                    } else {
                        strings["folder.already_running.sync"]
                    },
                )
            }
            return
        }
        lastCheckAt = now()
        scope.launch(io) {
            try {
                val folders = foldersProvider()
                if (folders.isEmpty()) {
                    if (manual) _messages.tryEmit(strings["folder.none_synced"])
                    return@launch
                }
                var added = 0
                var updated = 0
                var removed = 0
                var unchanged = 0
                var merged = 0
                var failed = 0
                var verified = 0
                var verifyFailed = 0
                val errors = ArrayList<String>()
                for (folder in folders) {
                    if (!isActive) break
                    val outcome = try {
                        syncOne(folder, manual, deepVerify)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Throwable) {
                        FolderSyncOutcome(
                            folderId = folder.id,
                            folderName = folder.name,
                            error = error.message?.takeIf { it.isNotBlank() } ?: strings["folder.sync.failed"],
                        )
                    }
                    added += outcome.added
                    updated += outcome.updated
                    removed += outcome.removed
                    unchanged += outcome.unchanged
                    merged += outcome.merged
                    failed += outcome.failed
                    verified += outcome.verified
                    verifyFailed += outcome.verifyFailed
                    outcome.error?.let { errors += strings.format("folder.error.named", folder.name, it) }
                }
                val parts = buildList {
                    if (added > 0) add(strings.format("folder.part.added", added))
                    if (updated > 0) add(strings.format("folder.part.updated", updated))
                    if (removed > 0) add(strings.format("folder.part.removed", removed))
                    if (merged > 0) add(strings.format("folder.part.merged", merged))
                    if (failed > 0) add(strings.format("folder.part.failed", failed))
                }
                val summary = if (deepVerify) {
                    val head = if (folders.size == 1) {
                        strings.format("folder.verify.head_single", folders.first().name)
                    } else {
                        strings["folder.verify.head_all"]
                    }
                    val base = if (parts.isEmpty()) {
                        strings.format("folder.summary.up_to_date", head)
                    } else {
                        strings.format(
                            "folder.summary.with_changes",
                            head,
                            parts.joinToString(strings["folder.list_separator"]),
                        )
                    }
                    buildString {
                        append(base)
                        if (verified > 0) {
                            append(
                                strings.plural(
                                    verified,
                                    "folder.summary.files_checked.one",
                                    "folder.summary.files_checked.many",
                                ),
                            )
                        }
                        if (verifyFailed > 0) {
                            append(strings.format("folder.summary.verify_failed", verifyFailed))
                        }
                    }
                } else {
                    val head = if (folders.size == 1) {
                        strings.format("folder.sync.head_single", folders.first().name)
                    } else {
                        strings["folder.sync.head_all"]
                    }
                    if (parts.isEmpty()) {
                        strings.format("folder.summary.up_to_date", head) +
                            if (unchanged > 0) strings.format("folder.summary.unchanged_files", unchanged) else ""
                    } else {
                        strings.format(
                            "folder.summary.with_changes",
                            head,
                            parts.joinToString(strings["folder.list_separator"]),
                        )
                    }
                }
                if (manual || parts.isNotEmpty() || errors.isNotEmpty()) {
                    val withErrors = if (errors.isNotEmpty()) {
                        strings.format(
                            "folder.summary.with_errors",
                            summary,
                            errors.joinToString(strings["folder.errors_separator"]),
                        )
                    } else {
                        summary
                    }
                    _messages.tryEmit(withErrors)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _messages.tryEmit(
                    strings.format(
                        "folder.sync.failed_reason",
                        error.message?.takeIf { it.isNotBlank() } ?: strings["folder.unknown_error"],
                    ),
                )
            } finally {
                _progress.value = FolderSyncProgress()
                running.set(false)
            }
        }
    }

    private data class CanonicalInfo(val trackId: String, val ownedTrack: Boolean, val ownsAudio: Boolean)

    private suspend fun syncOne(folder: SyncedFolder, manual: Boolean, deepVerify: Boolean): FolderSyncOutcome {
        _progress.value = FolderSyncProgress(
            running = true,
            folderId = folder.id,
            folderName = folder.name,
            scanning = true,
        )
        val treeUri = Uri.parse(folder.uri)
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
        if (root == null || !root.exists() || !root.canRead()) {
            val accessLost = strings["folder.access_lost"]
            repository.updateFolderSyncResult(folder, accessLost)
            return FolderSyncOutcome(folderId = folder.id, folderName = folder.name, error = accessLost)
        }

        val scan = scanFolder(root)
        val librarySnapshot = repository.data.value
        val localAudioAvailable = folder.files.mapNotNull { record ->
            val track = librarySnapshot.track(record.trackId) ?: return@mapNotNull null
            val file = repository.audioFile(track) ?: return@mapNotNull null
            record.trackId.takeIf { file.exists() && file.length() > 0L }
        }.toSet()
        val fingerprint = FolderSyncPlanner.scanFingerprint(scan.files)

        // Automatic checks are cheap: when the metadata manifest (URIs, paths, names, sizes and
        // mtimes) matches the last complete scan and every tracked audio file is still present
        // locally, there is nothing to import, remove or repair. Skip the matcher/planner and
        // avoid touching library.json. Manual syncs and deep verification always run in full.
        if (!manual && !deepVerify && !scan.hadErrors &&
            folder.scanFingerprint.isNotEmpty() &&
            folder.scanFingerprint == fingerprint &&
            !isAccessLostResult(folder.lastResult) &&
            folder.files.all { it.trackId in localAudioAvailable }
        ) {
            return FolderSyncOutcome(folderId = folder.id, folderName = folder.name, unchanged = folder.files.size)
        }

        var verified = 0
        var verifyFailed = 0
        var contentHashes: Map<String, String>? = null
        if (deepVerify) {
            val hashes = HashMap<String, String>(scan.files.size)
            for ((index, file) in scan.files.withIndex()) {
                kotlin.coroutines.coroutineContext.ensureActive()
                _progress.value = FolderSyncProgress(
                    running = true,
                    folderId = folder.id,
                    folderName = folder.name,
                    verifying = true,
                    processed = index,
                    total = scan.files.size,
                    currentFile = file.displayName,
                )
                val hash = hashScannedFile(file.documentUri)
                if (hash != null) {
                    hashes[file.documentUri] = hash
                    verified++
                } else {
                    verifyFailed++
                }
            }
            contentHashes = hashes
        }

        // Built lazily only if a new/modified file actually needs duplicate matching; syncs that
        // only remove or refresh records skip the O(library) metadata index entirely.
        var existingIndex: LocalMetadataIndex? = null
        fun existingLibraryIndex(): LocalMetadataIndex =
            existingIndex ?: LocalTrackMatcher.buildIndex(librarySnapshot.tracks).also { existingIndex = it }
        val plan = FolderSyncPlanner.plan(folder, scan.files, localAudioAvailable, contentHashes)
        val actions = if (scan.hadErrors) plan.actions.filterNot { it is FolderSyncAction.Remove } else plan.actions
        val scannedUris = scan.files.mapTo(HashSet()) { it.documentUri }
        val retainedRecords = if (scan.hadErrors) folder.files.filter { it.documentUri !in scannedUris } else emptyList()
        val removals = if (scan.hadErrors) emptyList() else plan.removals

        val recordByUri = HashMap<String, SyncedFileRecord>(scan.files.size)
        val linkedTrackIds = ArrayList<String>()
        val imports = ArrayList<LocalImport>()
        val pendingCandidates = ArrayList<Track>()
        val canonicalByTrack = HashMap<String, CanonicalInfo>()
        var added = 0
        var updated = 0
        var merged = 0
        var failed = 0
        var unchanged = 0

        for (action in actions) {
            when (action) {
                is FolderSyncAction.Keep -> {
                    recordByUri[action.record.documentUri] = action.record
                    unchanged++
                }
                is FolderSyncAction.Remove -> Unit
                is FolderSyncAction.Import -> Unit
            }
        }

        val importActions = actions.filterIsInstance<FolderSyncAction.Import>()
            .sortedWith(
                compareByDescending<FolderSyncAction.Import> { audioQualityRank(it.file.displayName) }
                    .thenByDescending { it.file.sizeBytes },
            )
        val total = scan.files.size
        var handled = 0
        _progress.value = FolderSyncProgress(
            running = true,
            folderId = folder.id,
            folderName = folder.name,
            scanning = false,
            processed = 0,
            total = total,
        )
        for (action in importActions) {
            if (!kotlin.coroutines.coroutineContext.isActive) throw CancellationException("Sync cancelled")
            val file = action.file
            val previous = action.previous
            _progress.value = FolderSyncProgress(
                running = true,
                folderId = folder.id,
                folderName = folder.name,
                scanning = false,
                processed = handled,
                total = total,
                currentFile = file.displayName,
            )
            val uri = Uri.parse(file.documentUri)
            val existingForPrevious = previous?.let { librarySnapshot.track(it.trackId) }

            // Already linked to an existing playable track without owning its audio: never copy
            // or overwrite that track; just refresh the file fingerprint in the manifest.
            if (previous != null && !previous.ownsAudio) {
                if (existingForPrevious != null && hasLocalAudio(existingForPrevious)) {
                    recordByUri[file.documentUri] = previous.copy(
                        relativePath = file.relativePath,
                        sizeBytes = file.sizeBytes,
                        lastModified = file.lastModified,
                        // Keep the stored hash current when deep verification supplied one.
                        contentHash = contentHashes?.get(file.documentUri) ?: previous.contentHash,
                    )
                    unchanged++
                    handled++
                    continue
                }
            }

            // A re-import of a file whose canonical track id is already known (modified file).
            if (previous != null && previous.ownsAudio) {
                val local = localImporter.importForFolder(
                    uri = uri,
                    displayName = file.displayName,
                    trackId = previous.trackId,
                    documentUri = file.documentUri,
                    folderName = folder.name,
                )
                if (local != null) {
                    imports += local
                    recordByUri[file.documentUri] = previous.copy(
                        relativePath = file.relativePath,
                        sizeBytes = file.sizeBytes,
                        lastModified = file.lastModified,
                        importedAt = now(),
                        contentHash = local.contentHash,
                    )
                    val info = CanonicalInfo(previous.trackId, previous.ownedTrack, previous.ownsAudio)
                    if (previous.trackId !in canonicalByTrack) {
                        pendingCandidates += pseudoTrack(previous.trackId, local)
                    }
                    canonicalByTrack[previous.trackId] = info
                    updated++
                } else {
                    failed++
                    recordByUri[file.documentUri] = previous
                }
                handled++
                continue
            }

            // Brand-new file: probe metadata before copying so duplicate copies inside the folder,
            // in other synced folders, or in the existing library merge into one playable track.
            val probe = localImporter.probeDocument(uri, file.displayName, folder.name)
            if (probe != null) {
                val pendingMatch = LocalTrackMatcher.findBestInList(probe, pendingCandidates)
                if (pendingMatch != null) {
                    val info = canonicalByTrack[pendingMatch.id]
                        ?: CanonicalInfo(pendingMatch.id, pendingMatch.id.startsWith("sync-"), true)
                    recordByUri[file.documentUri] = newRecord(file, info.trackId, info.ownedTrack, info.ownsAudio)
                    merged++
                    handled++
                    continue
                }
                val existingMatch = LocalTrackMatcher.findBest(probe, existingLibraryIndex())
                if (existingMatch != null && !existingMatch.audioPath.isNullOrBlank()) {
                    if (hasLocalAudio(existingMatch)) {
                        // Same song is already playable: merge into it and keep it in Local Files.
                        recordByUri[file.documentUri] = newRecord(file, existingMatch.id, ownedTrack = false, ownsAudio = false)
                        linkedTrackIds += existingMatch.id
                        merged++
                        handled++
                        continue
                    }
                }
                if (existingMatch != null) {
                    // Metadata-only library track: supply playable audio without changing its metadata.
                    val local = localImporter.importForFolder(
                        uri = uri,
                        displayName = file.displayName,
                        trackId = existingMatch.id,
                        documentUri = file.documentUri,
                        folderName = folder.name,
                    )
                    if (local != null) {
                        imports += local.copy(id = existingMatch.id)
                        val info = CanonicalInfo(existingMatch.id, ownedTrack = false, ownsAudio = true)
                        canonicalByTrack[existingMatch.id] = info
                        pendingCandidates += pseudoTrack(existingMatch.id, local)
                        recordByUri[file.documentUri] = newRecord(
                            file,
                            existingMatch.id,
                            ownedTrack = false,
                            ownsAudio = true,
                            contentHash = local.contentHash,
                        )
                        added++
                    } else {
                        failed++
                    }
                    handled++
                    continue
                }
            }

            // No match: import as a new sync-owned track (or attach after import if probe failed).
            val local = localImporter.importForFolder(
                uri = uri,
                displayName = file.displayName,
                trackId = action.trackId,
                documentUri = file.documentUri,
                folderName = folder.name,
            )
            if (local == null) {
                failed++
                handled++
                continue
            }
            val latePending = if (probe == null) LocalTrackMatcher.findBestInList(local, pendingCandidates) else null
            if (latePending != null) {
                deleteAudio(local)
                val info = canonicalByTrack[latePending.id]
                    ?: CanonicalInfo(latePending.id, latePending.id.startsWith("sync-"), true)
                recordByUri[file.documentUri] = newRecord(file, info.trackId, info.ownedTrack, info.ownsAudio)
                merged++
                handled++
                continue
            }
            val lateExisting = if (probe == null) LocalTrackMatcher.findBest(local, existingLibraryIndex()) else null
            if (lateExisting != null) {
                if (hasLocalAudio(lateExisting)) {
                    deleteAudio(local)
                    recordByUri[file.documentUri] = newRecord(file, lateExisting.id, ownedTrack = false, ownsAudio = false)
                    linkedTrackIds += lateExisting.id
                    merged++
                } else {
                    imports += local.copy(id = lateExisting.id)
                    val info = CanonicalInfo(lateExisting.id, ownedTrack = false, ownsAudio = true)
                    canonicalByTrack[lateExisting.id] = info
                    pendingCandidates += pseudoTrack(lateExisting.id, local)
                    recordByUri[file.documentUri] = newRecord(
                        file,
                        lateExisting.id,
                        ownedTrack = false,
                        ownsAudio = true,
                        contentHash = local.contentHash,
                    )
                    added++
                }
                handled++
                continue
            }
            imports += local
            val info = CanonicalInfo(local.id, ownedTrack = true, ownsAudio = true)
            canonicalByTrack[local.id] = info
            pendingCandidates += pseudoTrack(local.id, local)
            recordByUri[file.documentUri] = newRecord(
                file,
                local.id,
                ownedTrack = true,
                ownsAudio = true,
                contentHash = local.contentHash,
            )
            added++
            handled++
        }

        val newRecords = ArrayList<SyncedFileRecord>(scan.files.size + retainedRecords.size)
        for (file in scan.files) {
            recordByUri[file.documentUri]?.let { newRecords += it }
        }
        newRecords += retainedRecords

        val finalTrackIds = newRecords.mapTo(HashSet()) { it.trackId }
        val removedTrackIds = ArrayList<String>()
        val detachedTrackIds = ArrayList<String>()
        val effectiveRemovals = removals.filter { it.documentUri !in recordByUri }
        for ((trackId, records) in effectiveRemovals.filter { it.trackId !in finalTrackIds }.groupBy { it.trackId }) {
            if (records.any { it.ownedTrack }) removedTrackIds += trackId
            else if (records.any { it.ownsAudio }) detachedTrackIds += trackId
        }

        val removedFiles = effectiveRemovals.size
        val summaryParts = buildList {
            if (added > 0) add(strings.format("folder.result.added", added))
            if (updated > 0) add(strings.format("folder.result.updated", updated))
            if (removedFiles > 0) add(strings.format("folder.result.removed", removedFiles))
            if (merged > 0) add(strings.format("folder.result.merged", merged))
            if (failed > 0) add(strings.format("folder.result.unreadable", failed))
            if (isNotEmpty()) add(strings.format("folder.result.unchanged", unchanged))
            if (scan.hadErrors) add(strings["folder.result.partial_scan"])
        }
        val lastResult = if (summaryParts.isEmpty()) {
            strings["folder.result.up_to_date"]
        } else {
            summaryParts.joinToString(" · ")
        }
        val updatedFolder = folder.copy(
            files = newRecords,
            lastSyncedAt = now(),
            lastResult = lastResult,
            // A partial scan (capped or unreadable directories) must not replace the fingerprint
            // of the last complete scan, or automatic checks could wrongly treat it as unchanged.
            scanFingerprint = if (scan.hadErrors) folder.scanFingerprint else fingerprint,
        )
        repository.applyFolderSync(updatedFolder, imports, removedTrackIds, detachedTrackIds, linkedTrackIds)
        return FolderSyncOutcome(
            folderId = folder.id,
            folderName = folder.name,
            added = added,
            updated = updated,
            removed = removedFiles,
            unchanged = unchanged,
            merged = merged,
            failed = failed,
            verified = verified,
            verifyFailed = verifyFailed,
        )
    }

    private suspend fun hashScannedFile(documentUri: String): String? {
        val callerContext = kotlin.coroutines.coroutineContext
        return try {
            val input = context.contentResolver.openInputStream(Uri.parse(documentUri)) ?: return null
            input.use { stream ->
                FolderContentHasher.sha256Hex(stream) { callerContext.ensureActive() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unreadable documents are counted as verify failures; the planner falls back to
            // metadata equality for them.
            null
        }
    }

    private fun newRecord(
        file: ScannedAudioFile,
        trackId: String,
        ownedTrack: Boolean,
        ownsAudio: Boolean,
        contentHash: String? = null,
    ) = SyncedFileRecord(
        documentUri = file.documentUri,
        relativePath = file.relativePath,
        trackId = trackId,
        sizeBytes = file.sizeBytes,
        lastModified = file.lastModified,
        importedAt = now(),
        ownedTrack = ownedTrack,
        ownsAudio = ownsAudio,
        contentHash = contentHash,
    )

    private fun pseudoTrack(trackId: String, local: LocalImport): Track = Track(
        id = trackId,
        title = local.title,
        artists = listOf(com.muify.app.model.ArtistRef(com.muify.app.model.stableId("ar", local.artist.lowercase()), local.artist)),
        albumTitle = local.album,
        albumId = null,
        durationMs = local.durationMs,
        trackNumber = local.trackNumber,
        year = local.year,
        audioPath = "pending",
    )

    private fun hasLocalAudio(track: Track): Boolean {
        val file = repository.audioFile(track) ?: return false
        return file.exists() && file.length() > 0L
    }

    /** Checks the current and previously persisted access-lost messages across supported languages. */
    private fun isAccessLostResult(result: String): Boolean =
        result == strings["folder.access_lost"] ||
            result == stringsFor(AppLanguage.EN)["folder.access_lost"] ||
            result == stringsFor(AppLanguage.FA)["folder.access_lost"]

    private fun deleteAudio(local: LocalImport) {
        if (local.audioRelativePath.isNotBlank()) {
            runCatching { java.io.File(context.filesDir, local.audioRelativePath).delete() }
        }
        local.coverRelativePath?.let { rel -> runCatching { java.io.File(context.filesDir, rel).delete() } }
    }

    private fun audioQualityRank(name: String): Int = when (name.substringAfterLast('.', "").lowercase()) {
        "flac" -> 100
        "wav" -> 95
        "m4a", "aac" -> 85
        "mp3" -> 80
        "opus" -> 70
        "ogg", "oga" -> 60
        "webm" -> 40
        else -> 10
    }

    private data class ScanResult(val files: List<ScannedAudioFile>, val hadErrors: Boolean)

    /**
     * Prefer one projected DocumentsContract cursor per directory (5 columns in one provider
     * query) over DocumentFile's per-property getters, which issue a separate ContentResolver
     * IPC for every name/type/size/mtime. Falls back to DocumentFile if a provider rejects the
     * child-documents query.
     */
    private fun scanFolder(root: DocumentFile): ScanResult =
        runCatching { scanFolderWithCursor(root.uri) }.getOrNull() ?: scanFolderWithDocumentFile(root)

    private fun scanFolderWithCursor(treeUri: Uri): ScanResult? {
        val resolver = context.contentResolver
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val files = ArrayList<ScannedAudioFile>()
        val stack = ArrayDeque<Pair<Uri, String>>()
        stack.addLast(treeUri to "")
        var directories = 0
        var hadErrors = false
        while (stack.isNotEmpty()) {
            if (directories >= MAX_DIRECTORIES || files.size >= MAX_FILES) {
                hadErrors = true
                break
            }
            val (directoryUri, prefix) = stack.removeLast()
            directories++
            val documentId = DocumentsContract.getDocumentId(directoryUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(directoryUri, documentId)
            val cursor = resolver.query(childrenUri, projection, null, null, null) ?: return null
            cursor.use { rows ->
                val idColumn = rows.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
                val nameColumn = rows.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
                val mimeColumn = rows.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
                val sizeColumn = rows.getColumnIndexOrThrow(Document.COLUMN_SIZE)
                val modifiedColumn = rows.getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
                while (rows.moveToNext()) {
                    val name = rows.getString(nameColumn) ?: continue
                    if (name.startsWith(".")) continue
                    val childId = rows.getString(idColumn) ?: continue
                    val relative = if (prefix.isEmpty()) name else "$prefix/$name"
                    val mime = rows.getString(mimeColumn)
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(directoryUri, childId)
                    if (mime == Document.MIME_TYPE_DIR) {
                        // Storage-root "Android" contains restricted app dirs and huge caches.
                        if (prefix.isEmpty() && name.equals("Android", ignoreCase = true)) continue
                        stack.addLast(childUri to relative)
                    } else if (FolderSyncPlanner.isAudioFile(name, mime)) {
                        val size = if (rows.isNull(sizeColumn)) 0L else rows.getLong(sizeColumn)
                        if (size > 0L) {
                            val lastModified = if (rows.isNull(modifiedColumn)) 0L else rows.getLong(modifiedColumn)
                            files += ScannedAudioFile(
                                documentUri = childUri.toString(),
                                relativePath = relative,
                                displayName = name,
                                sizeBytes = size,
                                lastModified = lastModified,
                            )
                        }
                    }
                }
            }
        }
        return ScanResult(files, hadErrors)
    }

    private fun scanFolderWithDocumentFile(root: DocumentFile): ScanResult {
        val files = ArrayList<ScannedAudioFile>()
        val stack = ArrayDeque<Pair<DocumentFile, String>>()
        stack.addLast(root to "")
        var directories = 0
        var hadErrors = false
        while (stack.isNotEmpty()) {
            if (directories >= MAX_DIRECTORIES || files.size >= MAX_FILES) {
                hadErrors = true
                break
            }
            val (directory, prefix) = stack.removeLast()
            directories++
            val children = runCatching { directory.listFiles() }.getOrElse {
                hadErrors = true
                emptyArray()
            }
            for (child in children) {
                val name = child.name ?: continue
                if (name.startsWith(".")) continue
                val relative = if (prefix.isEmpty()) name else "$prefix/$name"
                if (child.isDirectory) {
                    // Storage-root "Android" contains restricted app dirs and huge caches.
                    if (prefix.isEmpty() && name.equals("Android", ignoreCase = true)) continue
                    stack.addLast(child to relative)
                } else if (child.isFile && FolderSyncPlanner.isAudioFile(name, child.type)) {
                    val size = child.length()
                    if (size > 0L) {
                        files += ScannedAudioFile(
                            documentUri = child.uri.toString(),
                            relativePath = relative,
                            displayName = name,
                            sizeBytes = size,
                            lastModified = child.lastModified(),
                        )
                    }
                }
            }
        }
        return ScanResult(files, hadErrors)
    }

    companion object {
        private const val MAX_DIRECTORIES = 2_000
        private const val MAX_FILES = 20_000

        /** ContentObserver bursts (a batch copy fires many callbacks) are coalesced for this long. */
        const val AUTO_CHECK_DEBOUNCE_MS = 1_200L

        /** Minimum spacing between automatic checks so startup/resume/observer triggers don't pile up. */
        const val AUTO_CHECK_COOLDOWN_MS = 2_500L

        /** Skip a resume-triggered full scan unless a change was observed or this much time passed. */
        const val AUTO_CHECK_RESUME_MIN_INTERVAL_MS = 60_000L

        /**
         * Foreground backstop for SAF providers that don't deliver ContentObserver updates.
         * ContentObserver notifications, resume and startup checks handle normal changes; this
         * deliberately sparse poll avoids rescanning a large SAF tree every 45 seconds.
         */
        const val AUTO_CHECK_INTERVAL_MS = 15 * 60 * 1000L
    }
}
