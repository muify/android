package com.muify.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.stringsFor
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.model.stableId
import com.muify.app.sync.FolderContentHasher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class LocalImport(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int = 0,
    val genre: String? = null,
    val year: Int? = null,
    val audioRelativePath: String,
    val coverRelativePath: String? = null,
    val source: String = SourceKind.IMPORT,
    val sourceUrl: String? = null,
    val license: String? = null,
    val attribution: String? = null,
    /** SHA-256 hex of the copied source audio, computed in the same streaming pass. */
    val contentHash: String? = null,
)

data class LocalImportResult(
    val tracks: List<Track> = emptyList(),
    val failedFiles: List<String> = emptyList(),
) {
    val importedCount: Int get() = tracks.size
    val failedCount: Int get() = failedFiles.size
}

/** Optional origin metadata applied to files brought in by a non-picker path (e.g. torrents). */
data class LocalImportSource(
    val source: String = SourceKind.IMPORT,
    val sourceUrl: String? = null,
    val license: String? = null,
    val attribution: String? = null,
    val playlistId: String? = null,
    val attachTrackId: String? = null,
    val fallbackAlbum: String? = null,
    /** When attaching to an existing track, fail instead of creating a new library entry. */
    val strictAttach: Boolean = false,
    /** Expected duration of the target track; a large mismatch rejects the automatic attach. */
    val expectedDurationMs: Long = 0L,
)

/**
 * Copies user-selected or downloaded audio files into private app storage and reads their tags
 * and embedded art. SAF imports need no broad storage permission.
 */
class LocalFileImporter(
    private val context: Context,
    private val repository: LibraryRepository,
    private val stringsProvider: () -> AppStrings = { stringsFor(AppLanguage.EN) },
) {
    private val strings get() = stringsProvider()

    suspend fun importUris(uris: List<Uri>): LocalImportResult = withContext(Dispatchers.IO) {
        val imported = ArrayList<LocalImport>()
        val failed = ArrayList<String>()
        for (uri in uris) {
            val displayName = displayName(uri) ?: strings["data.local_import.audio_file"]
            try {
                val local = importUriOne(uri, displayName)
                if (local == null) failed += displayName else imported += local
            } catch (error: Exception) {
                Log.w(TAG, "Failed to import $displayName", error)
                failed += displayName
            }
        }
        val tracks = if (imported.isEmpty()) emptyList() else repository.addImportedLocalTracks(imported)
        LocalImportResult(tracks = tracks, failedFiles = failed)
    }

    /**
     * Imports audio files that are already on disk inside the app's private storage (for example
     * files completed by the torrent engine). Files are moved into filesDir/audio when possible.
     */
    suspend fun importFiles(files: List<File>, meta: LocalImportSource = LocalImportSource()): LocalImportResult =
        withContext(Dispatchers.IO) {
            val imported = ArrayList<LocalImport>()
            val failed = ArrayList<String>()
            for (file in files) {
                val displayName = file.name
                try {
                    if (!file.isFile || file.length() < 1024L) {
                        failed += displayName
                        continue
                    }
                    val extension = fileExtension(file.name)
                    val local = readAndStore(
                        sourceFile = file,
                        displayName = displayName,
                        extension = extension,
                        meta = meta,
                    )
                    if (local == null) failed += displayName else imported += local
                } catch (error: Exception) {
                    Log.w(TAG, "Failed to import $displayName", error)
                    failed += displayName
                }
            }
            if (imported.isEmpty()) return@withContext LocalImportResult(failedFiles = failed)
            val attachId = meta.attachTrackId
            if (attachId != null) {
                if (imported.size == 1) {
                    val local = imported.first()
                    val durationMismatch = meta.expectedDurationMs > 0L && local.durationMs > 0L &&
                        kotlin.math.abs(local.durationMs - meta.expectedDurationMs) > MAX_ATTACH_DURATION_DIFF_MS
                    if (!durationMismatch) {
                        val attached = repository.attachImportedAudio(attachId, local)
                        if (attached != null) {
                            return@withContext LocalImportResult(tracks = listOf(attached), failedFiles = failed)
                        }
                    }
                    if (meta.strictAttach) {
                        deleteStoredAudio(local)
                        val reason = if (durationMismatch) {
                            strings["data.local_import.fail.duration_mismatch"]
                        } else {
                            strings["data.local_import.fail.target_missing"]
                        }
                        return@withContext LocalImportResult(failedFiles = failed + reason)
                    }
                } else if (meta.strictAttach) {
                    imported.forEach { deleteStoredAudio(it) }
                    return@withContext LocalImportResult(
                        failedFiles = failed + strings["data.local_import.fail.single_file"],
                    )
                }
            }
            val tracks = repository.addImportedLocalTracks(imported, playlistId = meta.playlistId)
            LocalImportResult(tracks = tracks, failedFiles = failed)
        }

    /**
     * Imports one audio document from a synced SAF folder using a deterministic library track id,
     * so modified files update the same track and playlists keep working.
     */
    suspend fun importForFolder(
        uri: Uri,
        displayName: String,
        trackId: String,
        documentUri: String,
        folderName: String,
    ): LocalImport? = withContext(Dispatchers.IO) {
        val tmp = File(repository.tmpDir(), "sync-${UUID.randomUUID()}.part")
        try {
            // Hash while copying so deep verification gets a content hash without a second read.
            val callerContext = coroutineContext
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            val contentHash = input.use { source ->
                FileOutputStream(tmp).use { target ->
                    FolderContentHasher.copyAndHash(source, target) { callerContext.ensureActive() }
                }
            }
            if (tmp.length() < 1024L) return@withContext null
            val extension = extensionFor(uri, displayName)
            readAndStore(
                sourceFile = tmp,
                displayName = displayName,
                extension = extension,
                meta = LocalImportSource(
                    source = SourceKind.FOLDER,
                    sourceUrl = documentUri,
                    attribution = "Synced from “$folderName” on this device",
                    fallbackAlbum = folderName,
                ),
                deleteSourceAfterCopy = true,
                idOverride = trackId,
                contentHash = contentHash,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Failed to import synced file $displayName", error)
            null
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /**
     * Reads tags/duration of a SAF document without copying it, so folder sync can detect
     * duplicates before transferring bytes. Returns null when the provider can't be probed.
     */
    suspend fun probeDocument(uri: Uri, displayName: String, fallbackAlbum: String? = null): LocalImport? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (duration <= 0L) return@withContext null
                val fallbackTitle = displayName.substringBeforeLast('.').replace('_', ' ').replace(WHITESPACE_RUN, " ").trim()
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
                    .ifBlank { fallbackTitle.ifBlank { "Untitled Track" } }
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
                    .ifBlank { "Unknown Artist" }
                val albumFallback = fallbackAlbum?.trim()?.takeIf { it.isNotBlank() } ?: "Local Files"
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                    .ifBlank { albumFallback }
                val trackNumber = LEADING_TRACK_NUMBER.find(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty(),
                )?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()?.takeIf { it.isNotBlank() }
                val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
                LocalImport(
                    id = "",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = duration,
                    trackNumber = trackNumber,
                    genre = genre,
                    year = year,
                    audioRelativePath = "",
                )
            } catch (error: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    private fun importUriOne(uri: Uri, displayName: String): LocalImport? {
        val tmp = File(repository.tmpDir(), "import-${UUID.randomUUID()}.part")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { source -> FileOutputStream(tmp).use { target -> source.copyTo(target) } }
            if (tmp.length() < 1024L) return null
            val extension = extensionFor(uri, displayName)
            return readAndStore(
                sourceFile = tmp,
                displayName = displayName,
                extension = extension,
                meta = LocalImportSource(),
                deleteSourceAfterCopy = true,
            )
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun readAndStore(
        sourceFile: File,
        displayName: String,
        extension: String,
        meta: LocalImportSource,
        deleteSourceAfterCopy: Boolean = false,
        idOverride: String? = null,
        contentHash: String? = null,
    ): LocalImport? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(sourceFile.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (duration <= 0L) return null
            val fallbackTitle = displayName.substringBeforeLast('.').replace('_', ' ').replace(WHITESPACE_RUN, " ").trim()
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
                .ifBlank { fallbackTitle.ifBlank { "Untitled Track" } }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
                .ifBlank { "Unknown Artist" }
            val fallbackAlbum = meta.fallbackAlbum?.trim()?.takeIf { it.isNotBlank() } ?: "Local Files"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                .ifBlank { fallbackAlbum }
            val trackNumber = LEADING_TRACK_NUMBER.find(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty(),
            )?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()?.takeIf { it.isNotBlank() }
            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
            val picture = runCatching { retriever.embeddedPicture }.getOrNull()
            val fileSize = sourceFile.length()
            val id = idOverride?.takeIf { it.isNotBlank() }
                ?: stableId("imp", "$title|$artist|$album|$duration|$fileSize")

            val audioRel = "audio/$id.${extension.ifBlank { "mp3" }}"
            val audioDest = File(context.filesDir, audioRel)
            audioDest.parentFile?.mkdirs()
            var moved = false
            if (!audioDest.exists()) {
                moved = runCatching { sourceFile.renameTo(audioDest) }.getOrDefault(false)
            }
            if (!moved) {
                sourceFile.copyTo(audioDest, overwrite = true)
                if (deleteSourceAfterCopy) runCatching { sourceFile.delete() }
            }
            var coverRel: String? = null
            if (picture != null && picture.isNotEmpty()) {
                coverRel = saveCover(picture, id)
            }
            return LocalImport(
                id = id,
                title = title,
                artist = artist,
                album = album,
                durationMs = duration,
                trackNumber = trackNumber,
                genre = genre,
                year = year,
                audioRelativePath = audioRel,
                coverRelativePath = coverRel,
                source = meta.source,
                sourceUrl = meta.sourceUrl,
                license = meta.license,
                attribution = meta.attribution,
                contentHash = contentHash,
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun deleteStoredAudio(local: LocalImport) {
        runCatching { File(context.filesDir, local.audioRelativePath).delete() }
        local.coverRelativePath?.let { rel -> runCatching { File(context.filesDir, rel).delete() } }
    }

    private fun saveCover(bytes: ByteArray, id: String): String? {
        return runCatching {
            // Decode bounds first: a huge embedded cover must not allocate hundreds of MB before
            // being downscaled to 640 px.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@runCatching null
            val scaled = scaleDown(bitmap, 640)
            val rel = "covers/$id.jpg"
            val dest = File(context.filesDir, rel)
            dest.parentFile?.mkdirs()
            FileOutputStream(dest).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 88, out) }
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            rel
        }.getOrNull()
    }

    private fun scaleDown(bitmap: Bitmap, maxSize: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxSize) return bitmap
        val scale = maxSize.toFloat() / largest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun extensionFor(uri: Uri, displayName: String): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase()
        if (fromName in KNOWN_EXTENSIONS) return fromName
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        return when {
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "m4a"
            mime.contains("ogg") || mime.contains("opus") -> "ogg"
            mime.contains("flac") -> "flac"
            mime.contains("wav") -> "wav"
            mime.contains("webm") -> "webm"
            else -> "mp3"
        }
    }

    private fun fileExtension(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return if (ext in KNOWN_EXTENSIONS) ext else "mp3"
    }

    companion object {
        private const val TAG = "LocalFileImporter"
        private const val MAX_ATTACH_DURATION_DIFF_MS = 10_000L
        private val WHITESPACE_RUN = Regex("\\s+")
        private val LEADING_TRACK_NUMBER = Regex("^\\s*(\\d+)")
        private val KNOWN_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "webm", "m4b")
    }
}
