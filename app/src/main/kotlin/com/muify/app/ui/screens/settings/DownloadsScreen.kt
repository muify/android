package com.muify.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.download.DownloadControlsState
import com.muify.app.model.DownloadStatus
import com.muify.app.model.DownloadTask
import com.muify.app.torrent.TorrentTaskStatus
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.StorageSummary
import com.muify.app.ui.components.EmptyState
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.ScreenTopBar
import com.muify.app.ui.components.rememberSeedGradient
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val LOW_STORAGE_WARN_BYTES = 256L * 1024 * 1024

private data class DeviceStorageInfo(
    val freeBytes: Long,
    val totalBytes: Long,
) {
    val isAvailable: Boolean get() = totalBytes > 0L && freeBytes >= 0L
}

@Composable
fun DownloadsScreen(
    vm: MuifyViewModel,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    val smartDownloads by vm.smartDownloadStates.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val context = LocalContext.current

    var summary by remember { mutableStateOf<StorageSummary?>(null) }
    var deviceStorage by remember { mutableStateOf<DeviceStorageInfo?>(null) }
    val completedCount = downloads.count { it.status == DownloadStatus.COMPLETED }
    // Keyed on track/completion changes rather than every progress tick so storage is not rescanned constantly.
    LaunchedEffect(library.tracks, completedCount, importing) {
        summary = vm.storageSummary()
    }
    // Only re-read free space when a task enters/leaves a status, not on every 1 Hz progress tick.
    val downloadStatusKey = remember(downloads) { downloads.map { it.trackId to it.status } }
    LaunchedEffect(library.tracks, downloadStatusKey, importing) {
        val filesDir = context.filesDir
        deviceStorage = withContext(Dispatchers.IO) {
            DeviceStorageInfo(
                freeBytes = runCatching { filesDir.usableSpace }.getOrDefault(0L),
                totalBytes = runCatching { filesDir.totalSpace }.getOrDefault(0L),
            )
        }
    }

    val activeTasks = downloads.filter { it.isActive }
    val pausedTasks = downloads.filter { it.status == DownloadStatus.PAUSED }
    val failedTasks = downloads.filter {
        it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
    }
    val completedTasks = downloads.filter { it.status == DownloadStatus.COMPLETED }
    val hasAnyTask = activeTasks.isNotEmpty() || pausedTasks.isNotEmpty() ||
        failedTasks.isNotEmpty() || completedTasks.isNotEmpty()
    val queueControls = DownloadControlsState.from(downloads, torrents, smartDownloads.values)
    val playableTracks = remember(library.tracks) { library.tracks.filter { vm.isTrackPlayable(it) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        ScreenTopBar(title = "Downloads", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        ) {
            item(key = "queue-controls") {
                DownloadsQueueControlsCard(
                    controls = queueControls,
                    onPauseAll = { vm.pauseAllDownloads() },
                    onResumeAll = { vm.resumeAllDownloads() },
                    onStopAll = { vm.stopAllDownloads() },
                )
                Spacer(Modifier.height(12.dp))
            }

            item(key = "storage") {
                DownloadsStorageCard(
                    summary = summary,
                    deviceStorage = deviceStorage,
                    onAddMusic = { overlays.addMusicOpen = true },
                    onFindMusic = onOpenSearch,
                )
            }

            item(key = "torrents") {
                DownloadsTorrentsCard(
                    active = torrents.count { it.isActive },
                    paused = torrents.count { it.status == TorrentTaskStatus.PAUSED },
                    completed = torrents.count { it.status == TorrentTaskStatus.COMPLETED },
                    total = torrents.size,
                    onOpen = { overlays.openTorrents() },
                )
            }

            if (!hasAnyTask) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Rounded.DownloadForOffline,
                        title = "No downloads yet",
                        subtitle = "Download Creative Commons music from the Internet Archive or add your own files. Downloads stay private on this device.",
                        primaryLabel = "Find music",
                        onPrimary = onOpenSearch,
                        secondaryLabel = "Add music",
                        onSecondary = { overlays.addMusicOpen = true },
                    )
                }
            }

            if (activeTasks.isNotEmpty()) {
                item(key = "active-label") { SectionLabel("DOWNLOADING") }
                items(items = activeTasks, key = { "active-${it.trackId}" }) { task ->
                    ActiveDownloadRow(
                        task = task,
                        onCancel = { vm.cancelDownload(task.trackId) },
                    )
                }
            }

            if (pausedTasks.isNotEmpty()) {
                item(key = "paused-header") {
                    SectionHeaderRow(
                        label = "PAUSED",
                        actionLabel = "Resume all",
                        onAction = { vm.resumeAllDownloads() },
                    )
                }
                items(items = pausedTasks, key = { "paused-${it.trackId}" }) { task ->
                    PausedDownloadRow(
                        task = task,
                        onResume = { vm.resumeDownload(task.trackId) },
                        onRemove = { vm.removeDownloadTask(task.trackId) },
                    )
                }
            }

            if (failedTasks.isNotEmpty()) {
                item(key = "failed-header") {
                    SectionHeaderRow(
                        label = "FAILED",
                        actionLabel = "Retry all",
                        onAction = { vm.retryAllFailedDownloads() },
                    )
                }
                items(items = failedTasks, key = { "failed-${it.trackId}" }) { task ->
                    FailedDownloadRow(
                        task = task,
                        onRetry = { vm.retryDownload(task.trackId) },
                        onDismiss = { vm.removeDownloadTask(task.trackId) },
                    )
                }
            }

            if (completedTasks.isNotEmpty()) {
                item(key = "completed-header") {
                    SectionHeaderRow(
                        label = "RECENTLY DOWNLOADED",
                        actionLabel = "Clear",
                        onAction = { vm.clearFinishedDownloads() },
                    )
                }
                items(items = completedTasks, key = { "completed-${it.trackId}" }) { task ->
                    val track = library.track(task.trackId)
                    val playOnDevice: (() -> Unit)? = if (track != null) {
                        {
                            if (vm.isTrackPlayable(track)) {
                                vm.playTrackInContext(
                                    track = track,
                                    contextTracks = playableTracks,
                                    contextName = "Downloads",
                                    contextId = "downloaded",
                                )
                            } else {
                                vm.smartDownloadTrack(track.id)
                            }
                        }
                    } else {
                        null
                    }
                    CompletedDownloadRow(
                        task = task,
                        onClick = playOnDevice,
                        onRemove = { vm.removeDownloadTask(task.trackId) },
                    )
                }
            }

            item(key = "footer") {
                Text(
                    text = "Downloads run while Muify is open. Pause all keeps partial HTTP and torrent files and pauses smart downloads; Resume all continues paused work. Stop all cancels active and paused downloads — finished and failed items stay listed until removed.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsQueueControlsCard(
    controls: DownloadControlsState,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onStopAll: () -> Unit,
) {
    SettingsCard {
        Text(
            text = "DOWNLOAD QUEUE",
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        val summary = when {
            controls.activeCount > 0 && controls.pausedCount > 0 ->
                "${controls.activeCount} active • ${controls.pausedCount} paused"
            controls.activeCount > 0 -> "${controls.activeCount} active"
            controls.pausedCount > 0 -> "${controls.pausedCount} paused"
            else -> "Nothing downloading"
        }
        Text(
            text = summary,
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Pause all keeps partial files and pauses HTTP, torrent and smart downloads. Resume all continues them. Stop all cancels active and paused downloads.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = "Pause all",
                onClick = onPauseAll,
                enabled = controls.canPauseAll,
                filled = false,
            )
            if (controls.canResumeAll) {
                MuifyPillButton(
                    text = "Resume all",
                    onClick = onResumeAll,
                    enabled = true,
                )
            }
            MuifyTextButton(
                text = "Stop all",
                onClick = onStopAll,
                enabled = controls.canStopAll,
                color = MuifyColors.Error,
            )
        }
    }
}

@Composable
private fun DownloadsStorageCard(
    summary: StorageSummary?,
    deviceStorage: DeviceStorageInfo?,
    onAddMusic: () -> Unit,
    onFindMusic: () -> Unit,
) {
    SettingsCard {
        Text(
            text = "ON THIS DEVICE",
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        if (summary == null) {
            Text(
                text = "Reading storage…",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        } else {
            Row {
                Text(
                    text = formatBytes(summary.totalBytes),
                    style = MuifyType.Display,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = " used",
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .alignByBaseline()
                        .padding(start = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${summary.downloadedTracks} of ${summary.totalTracks} tracks downloaded · Audio ${formatBytes(summary.audioBytes)} · Artwork ${formatBytes(summary.coverBytes)}",
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
        }
        val storage = deviceStorage
        if (storage != null && storage.isAvailable) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${formatBytes(storage.freeBytes)} free of ${formatBytes(storage.totalBytes)} on this device",
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
            if (storage.freeBytes < LOW_STORAGE_WARN_BYTES) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Low storage — downloads need at least 80 MB free.",
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Warning,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Downloads and imports are stored in Muify's private app storage and stay on this phone. Partial downloads resume on retry.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = "Add music", onClick = onAddMusic)
            MuifyTextButton(text = "Find music", onClick = onFindMusic)
        }
    }
}

@Composable
private fun DownloadsTorrentsCard(
    active: Int,
    paused: Int,
    completed: Int,
    total: Int,
    onOpen: () -> Unit,
) {
    SettingsCard {
        Text(
            text = "TORRENTS",
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                total == 0 -> "No torrent downloads yet"
                active > 0 -> "$active downloading" + if (paused > 0) " · $paused paused" else ""
                paused > 0 -> "$paused paused · $completed completed"
                else -> "$completed completed"
            },
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Torrent search results, magnet links and .torrent downloads. Audio files are imported into Local Files when complete.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        MuifyPillButton(text = "Open torrent downloads", onClick = onOpen)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun SectionHeaderRow(
    label: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
                .semantics { heading() },
        )
        MuifyTextButton(text = actionLabel, onClick = onAction)
    }
}

@Composable
private fun DownloadArtTile(seed: String) {
    val colors = rememberSeedGradient(seed)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MuifyColors.TextPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun ActiveDownloadRow(
    task: DownloadTask,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtTile(seed = task.trackId)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MuifyType.RowTitle.copy(fontSize = 15.sp, lineHeight = 20.sp),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.artist,
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            val progress = task.progress
            if (progress != null) {
                val clamped = progress.coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { clamped },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MuifyColors.Green,
                    trackColor = MuifyColors.WhiteOverlay12,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "${(clamped * 100f).roundToInt()}% • ${task.sourceLabel}",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MuifyColors.Green,
                    trackColor = MuifyColors.WhiteOverlay12,
                    gapSize = 0.dp,
                )
                Spacer(Modifier.height(5.dp))
                val statusLabel = if (task.status == DownloadStatus.QUEUED) "Queued" else "Downloading…"
                Text(
                    text = "$statusLabel • ${task.sourceLabel}",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        IconButton48(
            icon = Icons.Rounded.Close,
            contentDescription = "Cancel download",
            onClick = onCancel,
        )
    }
}

@Composable
private fun PausedDownloadRow(
    task: DownloadTask,
    onResume: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadArtTile(seed = task.trackId)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MuifyType.RowTitle.copy(fontSize = 15.sp, lineHeight = 20.sp),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.artist,
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val progressText = task.progress?.let { "${(it.coerceIn(0f, 1f) * 100f).roundToInt()}% • " }.orEmpty()
            Text(
                text = "Paused • $progressText${task.sourceLabel}",
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton48(
            icon = Icons.Rounded.PlayArrow,
            contentDescription = "Resume download",
            onClick = onResume,
            tint = MuifyColors.Green,
        )
        IconButton48(
            icon = Icons.Rounded.Close,
            contentDescription = "Remove paused download",
            onClick = onRemove,
        )
    }
}

@Composable
private fun FailedDownloadRow(
    task: DownloadTask,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isCancelled = task.status == DownloadStatus.CANCELLED
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.artist,
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val errorText = when {
                isCancelled -> "Cancelled"
                !task.error.isNullOrBlank() -> task.error.orEmpty()
                else -> "Download failed"
            }
            Text(
                text = errorText,
                style = MuifyType.Caption,
                color = if (isCancelled) MuifyColors.TextSecondary else MuifyColors.Warning,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton48(
                icon = Icons.Rounded.Refresh,
                contentDescription = "Retry",
                onClick = onRetry,
            )
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = "Dismiss",
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun CompletedDownloadRow(
    task: DownloadTask,
    onClick: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(clickModifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MuifyColors.Green,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.artist,
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = task.sourceLabel,
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton48(
            icon = Icons.Rounded.Close,
            contentDescription = "Remove from list",
            onClick = onRemove,
        )
    }
}
