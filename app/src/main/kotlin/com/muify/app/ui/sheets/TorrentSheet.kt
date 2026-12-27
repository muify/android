package com.muify.app.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.torrent.TorrentFileEntry
import com.muify.app.torrent.TorrentPreview
import com.muify.app.torrent.TorrentQuality
import com.muify.app.torrent.TorrentSearchHit
import com.muify.app.torrent.TorrentSearchState
import com.muify.app.torrent.TorrentSourceKind
import com.muify.app.torrent.TorrentTask
import com.muify.app.torrent.TorrentTaskStatus
import com.muify.app.torrent.TorrentUtils
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes
import kotlin.math.roundToInt

/**
 * Licensed torrent acquisition sheet: choose a .torrent, paste an Internet Archive .torrent URL
 * or a magnet link, confirm rights, pick audio files, and follow downloads through import.
 * There is deliberately no torrent search index.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentSheet(
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onPickTorrentFile: () -> Unit,
    initialQuery: String? = null,
) {
    val previewState by vm.torrentPreview.collectAsStateWithLifecycle()
    val searchState by vm.torrentSearch.collectAsStateWithLifecycle()
    val tasks by vm.torrents.collectAsStateWithLifecycle()
    val activeTorrents = tasks.count { it.isActive }
    val pausedTorrents = tasks.count { it.status == TorrentTaskStatus.PAUSED }
    var searchQuery by remember(initialQuery) { mutableStateOf(initialQuery.orEmpty()) }
    var showLinkInput by remember { mutableStateOf(false) }
    var linkValue by remember { mutableStateOf("") }

    val close: () -> Unit = {
        vm.clearTorrentPreview()
        vm.clearTorrentSearch()
        onDismiss()
    }

    LaunchedEffect(initialQuery) {
        if (!initialQuery.isNullOrBlank()) vm.searchTorrents(initialQuery)
    }

    MuifySheet(onDismissRequest = close) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = "Torrent search & downloads", onClose = close)
            Text(
                text = "Search Torrents-CSV, BT4G, Knaben and The Pirate Bay for music, ranked with Hi-Res and lossless releases first. You can also add any .torrent file, .torrent URL or magnet link. Muify selects audio files only and imports them into Local Files.",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(12.dp))
            MuifyTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Artist, album or track — e.g. Kai Engel FLAC",
                modifier = Modifier.padding(horizontal = 16.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = {
                    if (searchQuery.isNotBlank()) vm.searchTorrents(searchQuery)
                }),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                if (searchState.hasSearched || searchQuery.isNotBlank()) {
                    MuifyTextButton(
                        text = "Clear",
                        onClick = {
                            searchQuery = ""
                            vm.clearTorrentSearch()
                        },
                        color = MuifyColors.TextSecondary,
                    )
                }
                MuifyPillButton(
                    text = if (searchState.searching) "Searching…" else "Search torrents",
                    onClick = { vm.searchTorrents(searchQuery) },
                    enabled = searchQuery.isNotBlank() && !searchState.searching,
                    leadingIcon = Icons.Rounded.Search,
                )
            }
            TorrentSearchResultsBlock(
                state = searchState,
                onDownload = { hit -> vm.downloadTorrentSearchHit(hit) },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "OR ADD A TORRENT DIRECTLY",
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MuifyPillButton(
                    text = "Choose .torrent",
                    onClick = {
                        vm.clearTorrentPreview()
                        onPickTorrentFile()
                    },
                    leadingIcon = Icons.Rounded.FolderOpen,
                )
                MuifyTextButton(
                    text = if (showLinkInput) "Hide link field" else "Magnet / URL",
                    onClick = {
                        showLinkInput = !showLinkInput
                        if (!showLinkInput) vm.clearTorrentPreview()
                    },
                )
            }
            if (showLinkInput) {
                Spacer(Modifier.height(10.dp))
                MuifyTextField(
                    value = linkValue,
                    onValueChange = { linkValue = it },
                    placeholder = "magnet:?xt=urn:btih:… or https://archive.org/…_archive.torrent",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = {
                        if (linkValue.isNotBlank()) vm.previewTorrentInput(linkValue)
                    }),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    MuifyPillButton(
                        text = if (previewState.loading) "Reading…" else "Check link",
                        onClick = { vm.previewTorrentInput(linkValue) },
                        enabled = linkValue.isNotBlank() && !previewState.loading,
                        filled = false,
                    )
                }
            }

            if (previewState.loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = MuifyColors.Green,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Reading torrent details…",
                        style = MuifyType.BodySmall,
                        color = MuifyColors.TextSecondary,
                    )
                }
            }

            previewState.preview?.let { preview ->
                TorrentPreviewCard(
                    preview = preview,
                    fileName = previewState.fileName,
                    error = previewState.error,
                    onConfirm = { selected -> vm.confirmPendingTorrent(selected) },
                    onClear = {
                        vm.clearTorrentPreview()
                        if (!showLinkInput) linkValue = ""
                    },
                )
            } ?: previewState.error?.let { error ->
                Text(
                    text = error,
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            // --- Task list ----------------------------------------------------------------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "YOUR TORRENTS",
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (tasks.any { !it.isActive && it.status != TorrentTaskStatus.PAUSED }) {
                    MuifyTextButton(text = "Clear finished", onClick = { vm.clearFinishedTorrentTasks() })
                }
            }
            if (tasks.isNotEmpty() && (activeTorrents > 0 || pausedTorrents > 0)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = buildString {
                            append("$activeTorrents active")
                            if (pausedTorrents > 0) append(" • $pausedTorrents paused")
                        },
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MuifyTextButton(
                            text = "Pause all",
                            onClick = { vm.pauseAllTorrents() },
                            enabled = activeTorrents > 0,
                        )
                        if (pausedTorrents > 0) {
                            MuifyTextButton(
                                text = "Resume all",
                                onClick = { vm.resumeAllTorrents() },
                                enabled = true,
                            )
                        }
                        MuifyTextButton(
                            text = "Stop all",
                            onClick = { vm.stopAllTorrents() },
                            enabled = activeTorrents > 0 || pausedTorrents > 0,
                            color = MuifyColors.Error,
                        )
                    }
                }
            }
            if (tasks.isEmpty()) {
                Text(
                    text = "No torrent downloads yet. Add a .torrent file, an Internet Archive torrent URL, or a magnet link above. Completed audio appears in Local Files and in your Library.",
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else {
                val ordered = remember(tasks) {
                    tasks.sortedWith(
                        compareBy<TorrentTask> { taskSortRank(it.status) }
                            .thenByDescending { it.addedAt },
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ordered.forEach { task ->
                        TorrentTaskCard(
                            task = task,
                            onPause = { vm.pauseTorrentTask(task.id) },
                            onResume = { vm.resumeTorrentTask(task.id) },
                            onRetry = { vm.retryTorrentTask(task.id) },
                            onCancel = { vm.cancelTorrentTask(task.id) },
                            onRemove = { vm.removeTorrentTask(task.id) },
                            onSelectionChange = { selected -> vm.setTorrentFiles(task.id, selected) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "BitTorrent shares pieces with other peers while downloading. Muify limits selection to audio files, pauses when you cancel, and never starts at boot. Search results come from third-party public indexes (Torrents-CSV, BT4G, Knaben and The Pirate Bay); Muify doesn't host or bundle any catalogue.",
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun taskSortRank(status: TorrentTaskStatus): Int = when (status) {
    TorrentTaskStatus.DOWNLOADING, TorrentTaskStatus.CHECKING, TorrentTaskStatus.FETCHING_METADATA, TorrentTaskStatus.IMPORTING -> 0
    TorrentTaskStatus.PAUSED -> 1
    TorrentTaskStatus.FAILED -> 2
    TorrentTaskStatus.CANCELLED -> 3
    TorrentTaskStatus.COMPLETED -> 4
}

@Composable
private fun TorrentPreviewCard(
    preview: TorrentPreview,
    fileName: String?,
    error: String?,
    onConfirm: (Set<Int>) -> Unit,
    onClear: () -> Unit,
) {
    var selected by remember(preview) { mutableStateOf(TorrentUtils.defaultSelection(preview.files)) }
    val audioFiles = preview.audioFiles
    val selectedFiles = preview.files.filter { it.index in selected }
    val selectedBytes = selectedFiles.sumOf { it.sizeBytes }
    val selectedCount = selectedFiles.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = preview.name,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp),
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            MuifyTextButton(text = "Clear", onClick = onClear)
        }
        Spacer(Modifier.height(2.dp))
        val meta = buildList {
            if (preview.metadataAvailable) {
                add("$selectedCount of ${audioFiles.size} audio ${if (audioFiles.size == 1) "file" else "files"}")
                add(formatBytes(selectedBytes))
                if (preview.files.size > audioFiles.size) add("${preview.files.size - audioFiles.size} non-audio ignored")
            } else {
                add("Magnet link")
                add("Files appear after torrent details load")
            }
            if (preview.sourceKind == TorrentSourceKind.TORRENT_URL) add(preview.suggestedOrigin)
            else if (fileName != null) add(fileName)
        }.joinToString(" • ")
        Text(
            text = meta,
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.TextSecondary,
        )
        if (preview.licenseLabel.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Licence: ${preview.licenseLabel}" + (preview.attribution?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (preview.metadataAvailable) {
            Spacer(Modifier.height(10.dp))
            if (audioFiles.isEmpty()) {
                Text(
                    text = "This torrent doesn't contain any supported audio files (MP3, M4A, FLAC, OGG/Opus, WAV, WebM).",
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Warning,
                )
            } else {
                Text(
                    text = "SELECT AUDIO FILES",
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                )
                Spacer(Modifier.height(4.dp))
                audioFiles.take(MAX_PREVIEW_FILES).forEach { entry ->
                    TorrentFileToggleRow(
                        entry = entry,
                        checked = entry.index in selected,
                        enabled = true,
                        onToggle = { checked ->
                            selected = if (checked) selected + entry.index else selected - entry.index
                        },
                    )
                }
                if (audioFiles.size > MAX_PREVIEW_FILES) {
                    Text(
                        text = "+${audioFiles.size - MAX_PREVIEW_FILES} more audio files (all are selectable by default)",
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Muify will fetch the file list first, select every audio file automatically, and ignore non-audio files. You can adjust the selection below while it downloads.",
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
        }

        Spacer(Modifier.height(8.dp))
        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = error,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.Error,
            )
        }
        Spacer(Modifier.height(6.dp))
        val canStart = if (preview.metadataAvailable) selectedCount > 0 && audioFiles.isNotEmpty() else true
        val buttonText = if (preview.metadataAvailable) {
            if (selectedCount == 0) "Select audio files" else "Download $selectedCount audio ${if (selectedCount == 1) "file" else "files"} · ${formatBytes(selectedBytes)}"
        } else {
            "Fetch details and download audio"
        }
        MuifyPillButton(
            text = buttonText,
            onClick = { onConfirm(selected) },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = Icons.Rounded.Download,
        )
    }
}

@Composable
private fun TorrentSearchResultsBlock(
    state: TorrentSearchState,
    onDownload: (TorrentSearchHit) -> Unit,
) {
    if (state.searching) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                color = MuifyColors.Green,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Searching 4 music indexes — ranking lossless first…",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
            )
        }
        return
    }
    if (!state.hasSearched) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (state.hits.isEmpty()) "SEARCH RESULTS" else "SEARCH RESULTS · ${state.hits.size}",
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = if (state.hits.isEmpty()) "No matches" else "Quality-ranked",
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = MuifyColors.TextSecondary,
            )
        }
        if (state.hits.isEmpty()) {
            Text(
                text = "No torrents found for “${state.query}”. Try a simpler artist/album name, or add a .torrent or magnet below.${if (state.errors.isNotEmpty()) " Some sources were unavailable." else ""}",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
            )
        } else {
            state.hits.take(MAX_SEARCH_RESULTS).forEach { hit ->
                TorrentSearchHitCard(hit = hit, onDownload = { onDownload(hit) })
            }
            if (state.hits.size > MAX_SEARCH_RESULTS) {
                Text(
                    text = "+${state.hits.size - MAX_SEARCH_RESULTS} more results — add FLAC, 24bit or the album name to narrow it down.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
        }
        if (state.errors.isNotEmpty() && state.hits.isNotEmpty()) {
            Text(
                text = "Some sources were unavailable: ${state.errors.joinToString("; ")}",
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MuifyColors.TextSecondary,
            )
        } else if (state.errors.isNotEmpty() && state.hits.isEmpty()) {
            Text(
                text = state.errors.joinToString(" · "),
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = MuifyColors.Warning,
            )
        }
    }
}

@Composable
private fun TorrentSearchHitCard(
    hit: TorrentSearchHit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QualityPill(hit.quality)
            Spacer(Modifier.width(8.dp))
            Text(
                text = hit.providerName,
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val seeders = hit.seeders
            if (seeders != null) {
                Text(
                    text = if (seeders > 0) "$seeders seeding" else "no seeders",
                    style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = if (seeders > 0) MuifyColors.Green else MuifyColors.Warning,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = hit.title,
            style = MuifyType.BodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        val meta = buildList {
            if (hit.sizeBytes > 0L) add(formatBytes(hit.sizeBytes))
            hit.leechers?.takeIf { it > 0 }?.let { add("$it leeching") }
            if (hit.providerId == "torrents_csv") add("seeder count")
        }.joinToString(" • ")
        if (meta.isNotEmpty()) {
            Text(
                text = meta,
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            MuifyPillButton(
                text = "Download",
                onClick = onDownload,
                filled = false,
                leadingIcon = Icons.Rounded.Download,
            )
        }
    }
}

@Composable
private fun QualityPill(quality: TorrentQuality) {
    val tint = when (quality) {
        TorrentQuality.HI_RES -> MuifyColors.Green
        TorrentQuality.LOSSLESS -> MuifyColors.Green
        TorrentQuality.HIGH -> MuifyColors.Info
        TorrentQuality.MP3 -> MuifyColors.TextSecondary
        TorrentQuality.OTHER, TorrentQuality.UNKNOWN -> MuifyColors.TextSecondary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            text = quality.label.uppercase(),
            style = MuifyType.Overline.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.6.sp),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun TorrentTaskCard(
    task: TorrentTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onSelectionChange: (Set<Int>) -> Unit,
) {
    var expanded by remember(task.id) { mutableStateOf(false) }
    val percent = (task.progress * 100f).roundToInt().coerceIn(0, 100)
    val activeProgress = task.status == TorrentTaskStatus.DOWNLOADING ||
        task.status == TorrentTaskStatus.CHECKING ||
        task.status == TorrentTaskStatus.PAUSED ||
        task.status == TorrentTaskStatus.IMPORTING
    val canEditFiles = task.metadataReady && task.audioFiles.isNotEmpty() && !task.isSmartTarget &&
        task.status != TorrentTaskStatus.IMPORTING && task.status != TorrentTaskStatus.COMPLETED

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(14.dp),
    ) {
        Text(
            text = task.name,
            style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        val statusLine = when (task.status) {
            TorrentTaskStatus.FETCHING_METADATA -> "Fetching torrent details…"
            TorrentTaskStatus.CHECKING -> "Checking files… $percent%"
            TorrentTaskStatus.DOWNLOADING -> buildString {
                append(percent).append('%')
                if (task.totalBytes > 0L) append(" · ").append(formatBytes(task.downloadedBytes.coerceAtMost(task.totalBytes))).append(" of ").append(formatBytes(task.totalBytes))
                if (task.downloadRate > 0L) append(" · ").append(formatBytes(task.downloadRate)).append("/s")
                if (task.numPeers > 0) append(" · ").append(task.numPeers).append(if (task.numPeers == 1) " peer" else " peers")
            }
            TorrentTaskStatus.PAUSED -> "Paused · $percent% · ${task.selectedAudioFiles.size} audio ${if (task.selectedAudioFiles.size == 1) "file" else "files"}"
            TorrentTaskStatus.IMPORTING -> "Adding audio to your library…"
            TorrentTaskStatus.COMPLETED -> when {
                task.importedCount > 0 && task.failedFiles.isNotEmpty() ->
                    "Imported ${task.importedCount} of ${task.selectedAudioFiles.size} files · ${task.failedFiles.size} couldn't be read"
                task.importedCount > 0 ->
                    "Added ${task.importedCount} ${if (task.importedCount == 1) "track" else "tracks"} to your library"
                task.failedFiles.isNotEmpty() -> "The downloaded files couldn't be read as audio"
                else -> "Complete — already in your library"
            }
            TorrentTaskStatus.FAILED -> task.error?.takeIf { it.isNotBlank() } ?: "Torrent download failed"
            TorrentTaskStatus.CANCELLED -> "Cancelled"
        }
        Text(
            text = statusLine,
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = when (task.status) {
                TorrentTaskStatus.FAILED -> MuifyColors.Error
                TorrentTaskStatus.COMPLETED -> MuifyColors.Green
                TorrentTaskStatus.CANCELLED, TorrentTaskStatus.PAUSED -> MuifyColors.TextSecondary
                else -> MuifyColors.TextSecondary
            },
        )
        val sourceLine = buildList {
            add(task.originLabel.ifBlank { "Torrent" })
            task.licenseLabel.takeIf { it.isNotBlank() }?.let(::add)
            if (task.metadataReady && task.audioFiles.isNotEmpty()) {
                add("${task.selectedAudioFiles.size}/${task.audioFiles.size} audio selected")
            }
        }.joinToString(" • ")
        if (sourceLine.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = sourceLine,
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (task.status == TorrentTaskStatus.FETCHING_METADATA) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MuifyColors.Green,
                trackColor = MuifyColors.WhiteOverlay12,
                gapSize = 0.dp,
            )
        } else if (activeProgress) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { if (task.status == TorrentTaskStatus.IMPORTING) 1f else task.progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MuifyColors.Green,
                trackColor = MuifyColors.WhiteOverlay12,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }

        if (task.metadataReady && task.audioFiles.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            MuifyTextButton(
                text = if (expanded) "Hide files" else "Files (${task.selectedAudioFiles.size} of ${task.audioFiles.size} audio)",
                onClick = { expanded = !expanded },
            )
            if (expanded) {
                task.audioFiles.take(MAX_TASK_FILES).forEach { entry ->
                    TorrentFileToggleRow(
                        entry = entry,
                        checked = entry.index in task.selectedFileIndices,
                        enabled = canEditFiles,
                        onToggle = { checked ->
                            onSelectionChange(
                                if (checked) task.selectedFileIndices + entry.index
                                else task.selectedFileIndices - entry.index,
                            )
                        },
                    )
                }
                if (task.audioFiles.size > MAX_TASK_FILES) {
                    Text(
                        text = "+${task.audioFiles.size - MAX_TASK_FILES} more audio files",
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                val ignored = task.files.size - task.audioFiles.size
                if (ignored > 0) {
                    Text(
                        text = "$ignored non-audio ${if (ignored == 1) "file is" else "files are"} ignored and never downloaded.",
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (task.failedFiles.isNotEmpty()) {
                    Text(
                        text = "Unreadable: ${task.failedFiles.joinToString(", ")}",
                        style = MuifyType.Caption,
                        color = MuifyColors.Warning,
                        modifier = Modifier.padding(top = 4.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            when (task.status) {
                TorrentTaskStatus.FETCHING_METADATA,
                TorrentTaskStatus.CHECKING,
                TorrentTaskStatus.DOWNLOADING,
                -> {
                    MuifyTextButton(text = "Pause", onClick = onPause)
                    MuifyTextButton(text = "Cancel", onClick = onCancel)
                }
                TorrentTaskStatus.PAUSED -> {
                    MuifyTextButton(text = "Remove", onClick = onRemove, color = MuifyColors.TextSecondary)
                    MuifyPillButton(text = "Resume", onClick = onResume, filled = false)
                }
                TorrentTaskStatus.FAILED, TorrentTaskStatus.CANCELLED -> {
                    MuifyTextButton(text = "Remove", onClick = onRemove, color = MuifyColors.TextSecondary)
                    MuifyTextButton(text = "Retry", onClick = onRetry)
                }
                TorrentTaskStatus.COMPLETED -> {
                    MuifyTextButton(text = "Remove from list", onClick = onRemove, color = MuifyColors.TextSecondary)
                }
                TorrentTaskStatus.IMPORTING -> Unit
            }
        }
    }
}

@Composable
private fun TorrentFileToggleRow(
    entry: TorrentFileEntry,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = ripple(color = Color.White),
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onToggle,
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckBoxMark(checked = checked, enabled = enabled, small = true)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.displayName,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = if (enabled) MuifyColors.TextPrimary else MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.path.contains('/')) {
                Text(
                    text = entry.path.substringBeforeLast('/'),
                    style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = formatBytes(entry.sizeBytes),
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun CheckBoxMark(checked: Boolean, enabled: Boolean = true, small: Boolean = false) {
    val size = if (small) 20.dp else 24.dp
    val alpha = if (enabled) 1f else 0.45f
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(4.dp))
            .background(if (checked) MuifyColors.Green.copy(alpha = alpha) else Color.Transparent)
            .border(
                width = 2.dp,
                color = if (checked) MuifyColors.Green.copy(alpha = alpha) else Color.White.copy(alpha = 0.5f * alpha),
                shape = RoundedCornerShape(4.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MuifyColors.Black.copy(alpha = alpha),
                modifier = Modifier.size(if (small) 14.dp else 16.dp),
            )
        }
    }
}

private const val MAX_PREVIEW_FILES = 40
private const val MAX_TASK_FILES = 40
private const val MAX_SEARCH_RESULTS = 25
