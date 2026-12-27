package com.muify.app.sync

import com.muify.app.model.SyncedFileRecord
import com.muify.app.model.SyncedFolder
import com.muify.app.model.stableId
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/** A readable audio document discovered inside a user-chosen SAF tree. Pure snapshot data. */
data class ScannedAudioFile(
    val documentUri: String,
    val relativePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
)

sealed interface FolderSyncAction {
    data class Keep(val record: SyncedFileRecord) : FolderSyncAction
    data class Import(
        val previous: SyncedFileRecord?,
        val file: ScannedAudioFile,
        val trackId: String,
    ) : FolderSyncAction
    data class Remove(val record: SyncedFileRecord) : FolderSyncAction
}

data class FolderSyncPlan(val actions: List<FolderSyncAction>) {
    val removals: List<SyncedFileRecord>
        get() = actions.filterIsInstance<FolderSyncAction.Remove>().map { it.record }
}

/**
 * Pure diffing between the persisted sync manifest and a fresh scan. Deterministic track ids mean
 * modified files keep their library identity and playlists/history stay intact.
 */
object FolderSyncPlanner {
    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "webm", "m4b")

    fun isAudioFile(name: String, mimeType: String?): Boolean {
        if (name.startsWith(".") || name.startsWith("._")) return false
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension in AUDIO_EXTENSIONS) return true
        val mime = mimeType.orEmpty().lowercase()
        return mime.startsWith("audio/") && !mime.contains("mpegurl")
    }

    fun trackIdFor(folderId: String, relativePath: String): String =
        stableId("sync", "$folderId|$relativePath")

    /**
     * Cheap change-detection key for a folder scan: SHA-256 over per-file digests of
     * (relativePath, displayName, sizeBytes, lastModified, documentUri), sorted so scan order
     * doesn't matter.
     *
     * Automatic checks compare this instead of hashing audio bytes: reading every file over SAF
     * on each check would transfer the whole library (GBs, battery). Names, sizes and modification
     * times catch real-world adds, removes, renames and edits, and SAF providers also notify via
     * ContentObserver. Silent in-place edits that keep size and mtime are caught by deep
     * verification, which streams SHA-256 over the file contents ([FolderContentHasher]).
     */
    fun scanFingerprint(files: List<ScannedAudioFile>): String {
        // Digest each entry first so concatenation cannot be ambiguous even when names contain
        // unusual characters; sorting the fixed-length digests makes the result order-independent.
        val entries = files.map { file ->
            FolderContentHasher.sha256Hex(
                "${file.relativePath}\u0000${file.displayName}\u0000${file.sizeBytes}\u0000${file.lastModified}\u0000${file.documentUri}",
            )
        }.sorted()
        return FolderContentHasher.sha256Hex(entries.joinToString(""))
    }

    /**
     * @param localAudioAvailable track ids whose copied audio still exists locally. An unchanged
     *   record whose local copy vanished is scheduled for re-import rather than skipped.
     * @param contentHashes optional SHA-256 hex per document URI from deep verification. When
     *   supplied, a metadata-unchanged file is still re-imported if its computed hash differs from
     *   the record's stored [SyncedFileRecord.contentHash]; a null stored hash is filled in; a
     *   missing computed hash (unreadable file) falls back to metadata equality. Null preserves
     *   the metadata-only behavior used by routine automatic checks.
     */
    fun plan(
        folder: SyncedFolder,
        scanned: List<ScannedAudioFile>,
        localAudioAvailable: Set<String>,
        contentHashes: Map<String, String>? = null,
    ): FolderSyncPlan {
        val oldByUri = folder.files.associateBy { it.documentUri }
        val scannedUris = HashSet<String>()
        val actions = ArrayList<FolderSyncAction>(scanned.size + folder.files.size)
        for (file in scanned) {
            if (!scannedUris.add(file.documentUri)) continue
            val previous = oldByUri[file.documentUri]
            val metadataUnchanged = previous != null &&
                previous.sizeBytes == file.sizeBytes &&
                previous.lastModified == file.lastModified
            if (metadataUnchanged && previous.trackId in localAudioAvailable) {
                val computedHash = contentHashes?.get(file.documentUri)
                when {
                    computedHash == null -> actions += FolderSyncAction.Keep(previous)
                    previous.contentHash == null ->
                        actions += FolderSyncAction.Keep(previous.copy(contentHash = computedHash))
                    previous.contentHash.equals(computedHash, ignoreCase = true) ->
                        actions += FolderSyncAction.Keep(previous)
                    else -> actions += FolderSyncAction.Import(
                        previous = previous,
                        file = file,
                        trackId = previous.trackId,
                    )
                }
            } else {
                val trackId = previous?.trackId ?: trackIdFor(folder.id, file.relativePath)
                actions += FolderSyncAction.Import(previous = previous, file = file, trackId = trackId)
            }
        }
        for (record in folder.files) {
            if (record.documentUri !in scannedUris) actions += FolderSyncAction.Remove(record)
        }
        return FolderSyncPlan(actions)
    }
}

/**
 * SHA-256 helpers shared by folder-sync imports and deep content verification. Streaming helpers
 * read fixed-size chunks so large audio files are never buffered in memory.
 */
object FolderContentHasher {
    private const val CHUNK_SIZE = 64 * 1024

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** Streams [input] through SHA-256; [onChunk] runs per chunk (e.g. for cancellation checks). */
    fun sha256Hex(input: InputStream, onChunk: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(CHUNK_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            onChunk()
            digest.update(buffer, 0, read)
        }
        return hex(digest.digest())
    }

    /** Copies [input] to [output] in one pass and returns the SHA-256 of the bytes copied. */
    fun copyAndHash(input: InputStream, output: OutputStream, onChunk: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(CHUNK_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            onChunk()
            digest.update(buffer, 0, read)
            output.write(buffer, 0, read)
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}

/**
 * Cooldown gate for automatic folder checks so overlapping triggers (startup, resume,
 * ContentObserver notifications and the foreground poll) don't stampede. Pure Kotlin so the
 * trigger policy is unit-testable without Android framework types.
 */
class FolderAutoCheckGate(
    private val cooldownMs: Long,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val lastAttemptAt = AtomicLong(NO_ATTEMPT)

    /**
     * Returns true and records an attempt when folders exist, no sync is already running and the
     * cooldown has elapsed. Skipped attempts don't consume the cooldown.
     */
    fun tryAcquire(hasFolders: Boolean, alreadyRunning: Boolean): Boolean {
        if (!hasFolders || alreadyRunning) return false
        val now = clock()
        while (true) {
            val previous = lastAttemptAt.get()
            if (previous != NO_ATTEMPT && now - previous < cooldownMs) return false
            if (lastAttemptAt.compareAndSet(previous, now)) return true
        }
    }

    private companion object {
        const val NO_ATTEMPT = Long.MIN_VALUE
    }
}
