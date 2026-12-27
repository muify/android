package com.muify.app.download

import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.torrent.TorrentTask
import com.muify.app.torrent.TorrentTaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadBatchPolicyTest {
    private fun task(trackId: String, status: DownloadStatus) = DownloadTask(
        id = trackId,
        trackId = trackId,
        title = "Title $trackId",
        artist = "Artist",
        album = "Album",
        sourceLabel = "Direct",
        status = status,
    )

    private fun torrent(id: String, status: TorrentTaskStatus) = TorrentTask(
        id = id,
        name = "Torrent $id",
        saveDirName = "dl-$id",
        status = status,
    )

    private fun smart(
        trackId: String,
        phase: SmartDownloadPhase,
        message: String = "msg",
        sourceLabel: String = "Archive",
        qualityLabel: String = "FLAC",
        progress: Float? = 0.5f,
    ) = SmartDownloadState(
        trackId = trackId,
        phase = phase,
        message = message,
        sourceLabel = sourceLabel,
        qualityLabel = qualityLabel,
        progress = progress,
    )

    @Test
    fun targetStatusMapsPauseResumeStop() {
        assertEquals(DownloadStatus.PAUSED, DownloadBatchPolicy.targetStatus(DownloadStatus.QUEUED, BulkDownloadAction.PAUSE))
        assertEquals(DownloadStatus.PAUSED, DownloadBatchPolicy.targetStatus(DownloadStatus.RUNNING, BulkDownloadAction.PAUSE))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.PAUSED, BulkDownloadAction.PAUSE))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.COMPLETED, BulkDownloadAction.PAUSE))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.FAILED, BulkDownloadAction.PAUSE))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.CANCELLED, BulkDownloadAction.PAUSE))

        assertEquals(DownloadStatus.QUEUED, DownloadBatchPolicy.targetStatus(DownloadStatus.PAUSED, BulkDownloadAction.RESUME))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.RUNNING, BulkDownloadAction.RESUME))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.COMPLETED, BulkDownloadAction.RESUME))

        assertEquals(DownloadStatus.CANCELLED, DownloadBatchPolicy.targetStatus(DownloadStatus.QUEUED, BulkDownloadAction.STOP))
        assertEquals(DownloadStatus.CANCELLED, DownloadBatchPolicy.targetStatus(DownloadStatus.RUNNING, BulkDownloadAction.STOP))
        assertEquals(DownloadStatus.CANCELLED, DownloadBatchPolicy.targetStatus(DownloadStatus.PAUSED, BulkDownloadAction.STOP))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.PAUSED, BulkDownloadAction.STOP, includePaused = false))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.COMPLETED, BulkDownloadAction.STOP))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.FAILED, BulkDownloadAction.STOP))
        assertNull(DownloadBatchPolicy.targetStatus(DownloadStatus.CANCELLED, BulkDownloadAction.STOP))
    }

    @Test
    fun batchIdsRespectStatusEligibility() {
        val tasks = listOf(
            task("queued", DownloadStatus.QUEUED),
            task("running", DownloadStatus.RUNNING),
            task("paused", DownloadStatus.PAUSED),
            task("completed", DownloadStatus.COMPLETED),
            task("failed", DownloadStatus.FAILED),
            task("cancelled", DownloadStatus.CANCELLED),
        )
        assertEquals(listOf("queued", "running"), DownloadBatchPolicy.pausableIds(tasks))
        assertEquals(listOf("paused"), DownloadBatchPolicy.resumableIds(tasks))
        assertEquals(
            listOf("queued", "running", "paused"),
            DownloadBatchPolicy.stoppableIds(tasks),
        )
        assertEquals(
            listOf("queued", "running"),
            DownloadBatchPolicy.stoppableIds(tasks, includePaused = false),
        )
    }

    @Test
    fun pausedTaskIsNeitherActiveNorFailed() {
        val paused = task("paused", DownloadStatus.PAUSED)
        assertFalse(paused.isActive)
        assertTrue(paused.isPaused)
        assertTrue(task("active", DownloadStatus.RUNNING).isActive)
        assertFalse(task("active", DownloadStatus.RUNNING).isPaused)
    }

    @Test
    fun controlsStateCountsSmartActiveAndPausedSeparately() {
        val downloads = listOf(
            task("http-queued", DownloadStatus.QUEUED),
            task("http-running", DownloadStatus.RUNNING),
            task("http-paused", DownloadStatus.PAUSED),
            task("http-completed", DownloadStatus.COMPLETED),
            task("http-failed", DownloadStatus.FAILED),
        )
        val torrents = listOf(
            torrent("tor-active", TorrentTaskStatus.DOWNLOADING),
            torrent("tor-checking", TorrentTaskStatus.CHECKING),
            torrent("tor-paused", TorrentTaskStatus.PAUSED),
            torrent("tor-completed", TorrentTaskStatus.COMPLETED),
            torrent("tor-cancelled", TorrentTaskStatus.CANCELLED),
        )
        val smart = listOf(
            smart("smart-queued", SmartDownloadPhase.QUEUED),
            smart("smart-searching", SmartDownloadPhase.SEARCHING),
            smart("smart-downloading", SmartDownloadPhase.DOWNLOADING),
            smart("smart-paused", SmartDownloadPhase.PAUSED),
            smart("smart-failed", SmartDownloadPhase.FAILED),
        )
        val state = DownloadControlsState.from(downloads, torrents, smart)
        assertEquals(2, state.httpActive)
        assertEquals(1, state.httpPaused)
        assertEquals(2, state.torrentActive)
        assertEquals(1, state.torrentPaused)
        assertEquals(3, state.smartActive)
        assertEquals(1, state.smartPaused)
        assertEquals(7, state.activeCount)
        assertEquals(3, state.pausedCount)
        assertTrue(state.canPauseAll)
        assertTrue(state.canResumeAll)
        assertTrue(state.canStopAll)
    }

    @Test
    fun controlsStateDisabledWhenIdleAndResumeOnlyWhenPaused() {
        val idle = DownloadControlsState.from(emptyList(), emptyList(), emptyList())
        assertFalse(idle.canPauseAll)
        assertFalse(idle.canResumeAll)
        assertFalse(idle.canStopAll)
        assertFalse(idle.hasAny)

        val pausedOnly = DownloadControlsState.from(
            downloads = listOf(task("paused", DownloadStatus.PAUSED)),
            torrents = emptyList(),
            smartStates = emptyList(),
        )
        assertFalse(pausedOnly.canPauseAll)
        assertTrue(pausedOnly.canResumeAll)
        assertTrue(pausedOnly.canStopAll)
        assertEquals(1, pausedOnly.pausedCount)
    }

    @Test
    fun smartPausedStateIsInactiveAndPreservesDetails() {
        val active = smart("t1", SmartDownloadPhase.DOWNLOADING, message = "Downloading…", progress = 0.42f)
        assertTrue(active.isActive)
        assertFalse(active.isPaused)

        val paused = active.asPaused()
        assertEquals(SmartDownloadPhase.PAUSED, paused.phase)
        assertEquals(SMART_DOWNLOAD_PAUSED_MESSAGE, paused.message)
        assertFalse(paused.isActive)
        assertTrue(paused.isPaused)
        assertEquals("t1", paused.trackId)
        assertEquals("Archive", paused.sourceLabel)
        assertEquals("FLAC", paused.qualityLabel)
        assertEquals(0.42f, paused.progress)
    }
}
