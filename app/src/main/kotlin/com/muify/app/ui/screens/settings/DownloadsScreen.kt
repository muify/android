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
import com.muify.app.i18n.LocalStrings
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
    val s = LocalStrings.current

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
    val playableTracks = remember(library.tracks) { library.tracks.filter { vm.hasLocalAudio(it) } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        ScreenTopBar(title = s["downloads.title"], onBack = onBack)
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
                        title = s["downloads.empty.title"],
                        subtitle = s["downloads.empty.subtitle"],
                        primaryLabel = s["downloads.find_music"],
                        onPrimary = onOpenSearch,
                        secondaryLabel = s["downloads.add_music"],
                        onSecondary = { overlays.addMusicOpen = true },
                    )
                }
            }

            if (activeTasks.isNotEmpty()) {
                item(key = "active-label") { SectionLabel(s["downloads.section.downloading"]) }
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
                        label = s["common.paused"],
                        actionLabel = s["downloads.resume_all"],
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
                        label = s["common.failed"],
                        actionLabel = s["downloads.retry_all"],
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
                        label = s["downloads.section.recently_downloaded"],
                        actionLabel = s["common.clear"],
                        onAction = { vm.clearFinishedDownloads() },
                    )
                }
                items(items = completedTasks, key = { "completed-${it.trackId}" }) { task ->
                    val track = library.track(task.trackId)
                    val playOnDevice: (() -> Unit)? = if (track != null) {
                        {
                            vm.activateTrack(
                                track = track,
                                contextTracks = playableTracks,
                                contextName = s["downloads.title"],
                                contextId = "downloaded",
                            )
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
                    text = s["downloads.footer"],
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
    val s = LocalStrings.current
    SettingsCard {
        Text(
            text = s["downloads.queue.title"].uppercase(),
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        val summary = when {
            controls.activeCount > 0 && controls.pausedCount > 0 ->
                s.format("downloads.queue.summary_active_paused", controls.activeCount, controls.pausedCount)
            controls.activeCount > 0 ->
                s.format("downloads.queue.summary_active", controls.activeCount)
            controls.pausedCount > 0 ->
                s.format("downloads.queue.summary_paused", controls.pausedCount)
            else -> s["downloads.queue.nothing"]
        }
        Text(
            text = summary,
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = s["downloads.queue.description"],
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
                text = s["downloads.pause_all"],
                onClick = onPauseAll,
                enabled = controls.canPauseAll,
                filled = false,
            )
            if (controls.canResumeAll) {
                MuifyPillButton(
                    text = s["downloads.resume_all"],
                    onClick = onResumeAll,
                    enabled = true,
                )
            }
            MuifyTextButton(
                text = s["downloads.stop_all"],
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
    val s = LocalStrings.current
    SettingsCard {
        Text(
            text = s["downloads.storage.title"].uppercase(),
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        if (summary == null) {
            Text(
                text = s["downloads.storage.reading"],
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
                    text = s["downloads.storage.used"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .alignByBaseline()
                        .padding(start = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = s.format(
                    "downloads.storage.summary",
                    summary.downloadedTracks,
                    summary.totalTracks,
                    formatBytes(summary.audioBytes),
                    formatBytes(summary.coverBytes),
                ),
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
        }
        val storage = deviceStorage
        if (storage != null && storage.isAvailable) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = s.format(
                    "downloads.storage.free_space",
                    formatBytes(storage.freeBytes),
                    formatBytes(storage.totalBytes),
                ),
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
            if (storage.freeBytes < LOW_STORAGE_WARN_BYTES) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s["downloads.storage.low_warning"],
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Warning,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = s["downloads.storage.privacy_note"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = s["downloads.add_music"], onClick = onAddMusic)
            MuifyTextButton(text = s["downloads.find_music"], onClick = onFindMusic)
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
    val s = LocalStrings.current
    SettingsCard {
        Text(
            text = s["downloads.torrents.title"].uppercase(),
            style = MuifyType.Overline,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                total == 0 -> s["downloads.torrents.empty"]
                active > 0 -> s.format("downloads.torrents.active", active) +
                    if (paused > 0) " · " + s.format("downloads.torrents.paused", paused) else ""
                paused > 0 -> s.format("downloads.torrents.paused_completed", paused, completed)
                else -> s.format("downloads.torrents.completed", completed)
            },
            style = MuifyType.RowTitle,
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = s["downloads.torrents.description"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        MuifyPillButton(text = s["downloads.torrents.open"], onClick = onOpen)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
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
            text = label.uppercase(),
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
    val s = LocalStrings.current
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
                val statusLabel = if (task.status == DownloadStatus.QUEUED) {
                    s["common.queued"]
                } else {
                    s["common.downloading"]
                }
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
            contentDescription = s["downloads.action.cancel"],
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
    val s = LocalStrings.current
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
                text = "${s["common.paused"]} • $progressText${task.sourceLabel}",
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton48(
            icon = Icons.Rounded.PlayArrow,
            contentDescription = s["downloads.action.resume"],
            onClick = onResume,
            tint = MuifyColors.Green,
        )
        IconButton48(
            icon = Icons.Rounded.Close,
            contentDescription = s["downloads.action.remove_paused"],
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
    val s = LocalStrings.current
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
                isCancelled -> s["downloads.cancelled"]
                !task.error.isNullOrBlank() -> task.error.orEmpty()
                else -> s["downloads.failed"]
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
                contentDescription = s["common.retry"],
                onClick = onRetry,
            )
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = s["common.dismiss"],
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
    val s = LocalStrings.current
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
            contentDescription = s["downloads.action.remove_from_list"],
            onClick = onRemove,
        )
    }
}
