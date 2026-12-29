package com.muify.app.ui.screens.detail

import com.muify.app.i18n.AppStrings
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.model.Track
import com.muify.app.source.ArchiveItem
import com.muify.app.ui.util.formatLongDuration
import kotlin.math.roundToInt

/**
 * Pure state helpers for [ArchiveScreen]. Kept free of Android and Compose imports so the
 * loading, row-state and download-progress rules stay easy to reason about and test.
 */

/** What the release page is currently showing: fetching, loaded, or a retryable failure. */
internal sealed interface ArchiveLoadState {
    data object Loading : ArchiveLoadState
    data class Success(val item: ArchiveItem) : ArchiveLoadState
    data class Error(val message: String) : ArchiveLoadState
}

/** Trailing state of one archive track row. */
internal enum class ArchiveRowStatus { PLAYABLE, DOWNLOADING, FAILED, REMOTE }

internal data class ArchiveRowState(
    val status: ArchiveRowStatus,
    val task: DownloadTask? = null,
) {
    /** Fraction 0..1 when the active task reports a total size; null for an unknown total. */
    val progress: Float? get() = if (status == ArchiveRowStatus.DOWNLOADING) task?.progress else null

    /** Clean, single-paragraph failure copy shown under the artist line for FAILED rows. */
    fun failureMessage(strings: AppStrings): String? =
        if (status == ArchiveRowStatus.FAILED) archiveFailureMessage(task?.error, strings) else null
}

/**
 * Download batch state for one release. Counts are derived from the release's own tracks so
 * unrelated downloads in the global queue never leak into the banner or rows.
 */
internal data class ArchiveDownloadProgress(
    val activeCount: Int,
    val runningCount: Int,
    val completedCount: Int,
    val downloadableCount: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
) {
    /** True while at least one track from this release is queued or running. */
    val isActive: Boolean get() = activeCount > 0

    /** Tracks that still need downloading: have a download URL and no local audio yet. */
    val pendingCount: Int get() = (downloadableCount - completedCount).coerceAtLeast(0)

    val hasPending: Boolean get() = pendingCount > 0

    /**
     * Byte-weighted progress across the active tasks, or null while any active task is still
     * queued / has not reported its size. Requiring every active total keeps the bar from
     * jumping between partial sums as workers pick up the next queued tracks mid-batch.
     */
    val fraction: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }

    /** Rounded 0..100 percentage for the banner, or null when the size is still unknown. */
    val percent: Int? get() = fraction?.let { (it * 100f).roundToInt().coerceIn(0, 100) }

    /**
     * "X" in "Downloading X of N…": tracks already on device plus those currently running,
     * floored to 1 while a batch is queued so the banner never reads "Downloading 0 of N…".
     */
    val currentCount: Int
        get() = when {
            downloadableCount <= 0 -> 0
            !isActive -> completedCount.coerceAtMost(downloadableCount)
            else -> (completedCount + runningCount).coerceIn(1, downloadableCount)
        }

    /** Localized banner copy: "Downloading X of N…". */
    fun label(strings: AppStrings): String =
        strings.format("archive.download.progress", currentCount, downloadableCount)
}

/** Ids of [tracks] that currently have playable local audio. */
internal fun archivePlayableIds(
    tracks: List<Track>,
    isPlayable: (String) -> Boolean,
): Set<String> {
    if (tracks.isEmpty()) return emptySet()
    val playable = HashSet<String>(tracks.size)
    for (track in tracks) {
        if (isPlayable(track.id)) playable.add(track.id)
    }
    return playable
}

/**
 * Local audio always wins (a completed task may linger in the downloads list), then an active
 * task, then a failed task; everything else is still remote.
 */
internal fun archiveRowState(isPlayable: Boolean, task: DownloadTask?): ArchiveRowState = when {
    isPlayable -> ArchiveRowState(ArchiveRowStatus.PLAYABLE)
    task != null && task.isActive -> ArchiveRowState(ArchiveRowStatus.DOWNLOADING, task)
    task != null && task.status == DownloadStatus.FAILED -> ArchiveRowState(ArchiveRowStatus.FAILED, task)
    else -> ArchiveRowState(ArchiveRowStatus.REMOTE)
}

internal fun archiveDownloadProgress(
    tracks: List<Track>,
    tasksByTrack: Map<String, DownloadTask>,
    playableIds: Set<String>,
): ArchiveDownloadProgress {
    val active = tracks.mapNotNull { tasksByTrack[it.id] }.filter { it.isActive }
    val totalsKnown = active.isNotEmpty() && active.all { it.totalBytes > 0L }
    val totalBytes = if (totalsKnown) active.sumOf { it.totalBytes } else 0L
    val downloadedBytes = if (totalsKnown) {
        active.sumOf { task -> task.bytesDownloaded.coerceIn(0L, task.totalBytes) }
    } else {
        0L
    }
    val completed = tracks.count { it.id in playableIds }
    val downloadable = tracks.count { it.id in playableIds || !it.downloadUrl.isNullOrBlank() }
    return ArchiveDownloadProgress(
        activeCount = active.size,
        runningCount = active.count { it.status == DownloadStatus.RUNNING },
        completedCount = completed,
        downloadableCount = downloadable,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
    )
}

/** Total runtime across a release; missing/negative durations contribute nothing. */
internal fun archiveTotalDurationMs(tracks: List<Track>): Long =
    tracks.sumOf { it.durationMs.coerceAtLeast(0L) }

internal fun archiveTrackCountLabel(count: Int, strings: AppStrings): String =
    strings.plural(count.coerceAtLeast(0).toLong(), "common.count.track.one", "common.count.track.many")

/** "2024 • 12 tracks • 44 min" — year and duration are omitted when unknown. */
internal fun archiveMetaLine(year: Int?, tracks: List<Track>, strings: AppStrings): String = buildList {
    if (year != null && year > 0) add(year.toString())
    add(archiveTrackCountLabel(tracks.size, strings))
    val totalMs = archiveTotalDurationMs(tracks)
    if (totalMs > 0L) add(formatLongDuration(totalMs, strings))
}.joinToString(" • ")

/** Footer provenance copy; the uploader supplies the licence, so the source page is the check. */
internal fun archiveAttributionNotice(pageUrl: String, strings: AppStrings): String =
    strings.format("archive.attribution", pageUrl)

/** Compact failure copy for a row, with a usable fallback when the engine gave no message. */
internal fun archiveFailureMessage(error: String?, strings: AppStrings): String {
    val cleaned = error?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    return cleaned.ifEmpty { strings["archive.failure_fallback"] }
}

/** User-facing message for a failed [ArchiveItem] fetch. */
internal fun archiveErrorMessage(error: Throwable?, strings: AppStrings): String {
    val cleaned = error?.message?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    return cleaned.ifEmpty { strings["archive.error.fallback"] }
}

/** Only plain http(s) links with a host are safe to hand to the system browser. */
internal fun isWebUrl(url: String?): Boolean {
    val trimmed = url?.trim().orEmpty()
    val remainder = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
        trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
        else -> return false
    }
    return remainder.isNotBlank() && remainder.first() != '/'
}
