package com.muify.app.download

import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.torrent.TorrentTask

/** Bulk queue actions shared by the HTTP download queue, torrents and smart downloads. */
enum class BulkDownloadAction { PAUSE, RESUME, STOP }

internal const val SMART_DOWNLOAD_PAUSED_MESSAGE = "Paused — tap Resume all to continue"

/** Non-spinning paused representation of a smart download state, preserving labels/progress. */
internal fun SmartDownloadState.asPaused(): SmartDownloadState =
    copy(phase = SmartDownloadPhase.PAUSED, message = SMART_DOWNLOAD_PAUSED_MESSAGE)

/**
 * Pure status policy for bulk HTTP queue controls. Kept free of Android types so the
 * pause / resume / stop eligibility rules can be unit tested directly.
 */
object DownloadBatchPolicy {
    fun canPause(status: DownloadStatus): Boolean =
        status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING

    fun canResume(status: DownloadStatus): Boolean = status == DownloadStatus.PAUSED

    fun canStop(status: DownloadStatus, includePaused: Boolean = true): Boolean =
        canPause(status) || (includePaused && status == DownloadStatus.PAUSED)

    fun pausableIds(tasks: List<DownloadTask>): List<String> =
        tasks.filter { canPause(it.status) }.map { it.trackId }

    fun resumableIds(tasks: List<DownloadTask>): List<String> =
        tasks.filter { canResume(it.status) }.map { it.trackId }

    fun stoppableIds(tasks: List<DownloadTask>, includePaused: Boolean = true): List<String> =
        tasks.filter { canStop(it.status, includePaused) }.map { it.trackId }

    /**
     * Status a task should move to for [action], or null when the action does not apply.
     * COMPLETED / FAILED / CANCELLED are never touched by bulk controls.
     */
    fun targetStatus(
        current: DownloadStatus,
        action: BulkDownloadAction,
        includePaused: Boolean = true,
    ): DownloadStatus? = when (action) {
        BulkDownloadAction.PAUSE -> if (canPause(current)) DownloadStatus.PAUSED else null
        BulkDownloadAction.RESUME -> if (canResume(current)) DownloadStatus.QUEUED else null
        BulkDownloadAction.STOP -> if (canStop(current, includePaused)) DownloadStatus.CANCELLED else null
    }
}

/**
 * Derived enabled-state and counts for the Downloads "queue controls" card. Counts include
 * HTTP/official downloads, torrent tasks and smart-download sessions so the bulk buttons stay
 * enabled whenever any kind of download can be paused, resumed or stopped.
 */
data class DownloadControlsState(
    val httpActive: Int = 0,
    val httpPaused: Int = 0,
    val torrentActive: Int = 0,
    val torrentPaused: Int = 0,
    val smartActive: Int = 0,
    val smartPaused: Int = 0,
) {
    val activeCount: Int get() = httpActive + torrentActive + smartActive
    val pausedCount: Int get() = httpPaused + torrentPaused + smartPaused
    val hasAny: Boolean get() = activeCount > 0 || pausedCount > 0

    val canPauseAll: Boolean get() = activeCount > 0
    val canResumeAll: Boolean get() = pausedCount > 0
    val canStopAll: Boolean get() = hasAny

    companion object {
        fun from(
            downloads: List<DownloadTask>,
            torrents: List<TorrentTask>,
            smartStates: Collection<SmartDownloadState>,
        ): DownloadControlsState = DownloadControlsState(
            httpActive = downloads.count { it.isActive },
            httpPaused = downloads.count { it.isPaused },
            torrentActive = torrents.count { it.isActive },
            torrentPaused = torrents.count { it.status == com.muify.app.torrent.TorrentTaskStatus.PAUSED },
            smartActive = smartStates.count { it.isActive },
            smartPaused = smartStates.count { it.phase == SmartDownloadPhase.PAUSED },
        )
    }
}
