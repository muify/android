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
import com.muify.app.i18n.LocalStrings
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
    val s = LocalStrings.current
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
            SheetHeader(title = s["torrent.title"], onClose = close)
            Text(
                text = s["torrent.intro"],
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(12.dp))
            MuifyTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = s["torrent.search.placeholder"],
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
                        text = s["common.clear"],
                        onClick = {
                            searchQuery = ""
                            vm.clearTorrentSearch()
                        },
                        color = MuifyColors.TextSecondary,
                    )
                }
                MuifyPillButton(
                    text = if (searchState.searching) s["torrent.search.searching"] else s["torrent.search.action"],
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
                text = s["torrent.add_directly"],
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
                    text = s["torrent.choose_file"],
                    onClick = {
                        vm.clearTorrentPreview()
                        onPickTorrentFile()
                    },
                    leadingIcon = Icons.Rounded.FolderOpen,
                )
                MuifyTextButton(
                    text = if (showLinkInput) s["torrent.hide_link"] else s["torrent.magnet_url"],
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
                    placeholder = s["torrent.link.placeholder"],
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
                        text = if (previewState.loading) s["torrent.link.reading"] else s["torrent.link.check"],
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
                        text = s["torrent.reading_details"],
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
                    text = s["torrent.your_torrents"],
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (tasks.any { !it.isActive && it.status != TorrentTaskStatus.PAUSED }) {
                    MuifyTextButton(text = s["torrent.clear_finished"], onClick = { vm.clearFinishedTorrentTasks() })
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
                        text = buildList {
                            add(s.format("torrent.active_count", activeTorrents))
                            if (pausedTorrents > 0) add(s.format("torrent.paused_count", pausedTorrents))
                        }.joinToString(" • "),
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MuifyTextButton(
                            text = s["torrent.pause_all"],
                            onClick = { vm.pauseAllTorrents() },
                            enabled = activeTorrents > 0,
                        )
                        if (pausedTorrents > 0) {
                            MuifyTextButton(
                                text = s["torrent.resume_all"],
                                onClick = { vm.resumeAllTorrents() },
                                enabled = true,
                            )
                        }
                        MuifyTextButton(
                            text = s["torrent.stop_all"],
                            onClick = { vm.stopAllTorrents() },
                            enabled = activeTorrents > 0 || pausedTorrents > 0,
                            color = MuifyColors.Error,
                        )
                    }
                }
            }
            if (tasks.isEmpty()) {
                Text(
                    text = s["torrent.empty"],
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
                text = s["torrent.disclaimer"],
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
    val s = LocalStrings.current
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
            MuifyTextButton(text = s["common.clear"], onClick = onClear)
        }
        Spacer(Modifier.height(2.dp))
        val meta = buildList {
            if (preview.metadataAvailable) {
                val countKey = if (audioFiles.size == 1) "torrent.preview.selected_audio.one" else "torrent.preview.selected_audio.many"
                add(s.format(countKey, selectedCount, audioFiles.size))
                add(formatBytes(selectedBytes))
                val ignoredCount = preview.files.size - audioFiles.size
                if (ignoredCount > 0) {
                    val ignoredKey = if (ignoredCount == 1) "torrent.preview.non_audio_ignored.one" else "torrent.preview.non_audio_ignored.many"
                    add(s.format(ignoredKey, ignoredCount))
                }
            } else {
                add(s["torrent.preview.magnet_link"])
                add(s["torrent.preview.files_later"])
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
                text = s.format("torrent.preview.licence", preview.licenseLabel) + (preview.attribution?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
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
                    text = s["torrent.preview.no_audio"],
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.Warning,
                )
            } else {
                Text(
                    text = s["torrent.preview.select_audio"],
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
                        text = s.format("torrent.preview.more_audio", audioFiles.size - MAX_PREVIEW_FILES),
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                text = s["torrent.preview.fetch_first"],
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
            if (selectedCount == 0) {
                s["torrent.action.select_audio"]
            } else {
                val key = if (selectedCount == 1) "torrent.action.download_audio.one" else "torrent.action.download_audio.many"
                s.format(key, selectedCount, formatBytes(selectedBytes))
            }
        } else {
            s["torrent.action.fetch_download"]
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
    val s = LocalStrings.current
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
                text = s["torrent.search.scanning"],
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
                text = if (state.hits.isEmpty()) s["torrent.search.results"] else s.format("torrent.search.results_count", state.hits.size),
                style = MuifyType.Overline,
                color = MuifyColors.TextSecondary,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Text(
                text = if (state.hits.isEmpty()) s["torrent.search.no_matches"] else s["torrent.search.quality_ranked"],
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = MuifyColors.TextSecondary,
            )
        }
        if (state.hits.isEmpty()) {
            Text(
                text = s.format("torrent.search.no_results", state.query) +
                    if (state.errors.isNotEmpty()) s["torrent.search.some_unavailable"] else "",
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
            )
        } else {
            state.hits.take(MAX_SEARCH_RESULTS).forEach { hit ->
                TorrentSearchHitCard(hit = hit, onDownload = { onDownload(hit) })
            }
            if (state.hits.size > MAX_SEARCH_RESULTS) {
                Text(
                    text = s.format("torrent.search.more_results", state.hits.size - MAX_SEARCH_RESULTS),
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
        }
        if (state.errors.isNotEmpty() && state.hits.isNotEmpty()) {
            Text(
                text = s.format("torrent.search.errors_prefix", state.errors.joinToString("; ")),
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
    val s = LocalStrings.current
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
                    text = if (seeders > 0) s.format("torrent.hit.seeding", seeders) else s["torrent.hit.no_seeders"],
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
            hit.leechers?.takeIf { it > 0 }?.let { add(s.format("torrent.hit.leeching", it)) }
            if (hit.providerId == "torrents_csv") add(s["torrent.hit.seeder_count"])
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
                text = s["common.download"],
                onClick = onDownload,
                filled = false,
                leadingIcon = Icons.Rounded.Download,
            )
        }
    }
}

@Composable
private fun QualityPill(quality: TorrentQuality) {
    val s = LocalStrings.current
    val tint = when (quality) {
        TorrentQuality.HI_RES -> MuifyColors.Green
        TorrentQuality.LOSSLESS -> MuifyColors.Green
        TorrentQuality.HIGH -> MuifyColors.Info
        TorrentQuality.MP3 -> MuifyColors.TextSecondary
        TorrentQuality.OTHER, TorrentQuality.UNKNOWN -> MuifyColors.TextSecondary
    }
    val label = when (quality) {
        TorrentQuality.HI_RES -> s["torrent.quality.hi_res"]
        TorrentQuality.LOSSLESS -> s["torrent.quality.lossless"]
        TorrentQuality.HIGH -> s["torrent.quality.high"]
        TorrentQuality.MP3 -> s["torrent.quality.mp3"]
        TorrentQuality.OTHER -> s["torrent.quality.other"]
        TorrentQuality.UNKNOWN -> s["torrent.quality.unknown"]
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            text = label.uppercase(),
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
    val s = LocalStrings.current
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
        val percentLabel = s.format("torrent.status.percent", percent)
        val statusLine = when (task.status) {
            TorrentTaskStatus.FETCHING_METADATA -> s["torrent.status.fetching"]
            TorrentTaskStatus.CHECKING -> s.format("torrent.status.checking", percent)
            TorrentTaskStatus.DOWNLOADING -> buildList {
                add(percentLabel)
                if (task.totalBytes > 0L) {
                    add(
                        s.format(
                            "torrent.status.downloaded_of",
                            formatBytes(task.downloadedBytes.coerceAtMost(task.totalBytes)),
                            formatBytes(task.totalBytes),
                        ),
                    )
                }
                if (task.downloadRate > 0L) add(s.format("torrent.status.rate", formatBytes(task.downloadRate)))
                if (task.numPeers > 0) {
                    add(s.plural(task.numPeers.toLong(), "torrent.status.peers.one", "torrent.status.peers.many"))
                }
            }.joinToString(" · ")
            TorrentTaskStatus.PAUSED -> listOf(
                s["common.paused"],
                percentLabel,
                s.plural(task.selectedAudioFiles.size.toLong(), "torrent.audio_count.one", "torrent.audio_count.many"),
            ).joinToString(" · ")
            TorrentTaskStatus.IMPORTING -> s["torrent.status.importing"]
            TorrentTaskStatus.COMPLETED -> when {
                task.importedCount > 0 && task.failedFiles.isNotEmpty() ->
                    s.format(
                        "torrent.status.imported_partial",
                        task.importedCount,
                        task.selectedAudioFiles.size,
                        task.failedFiles.size,
                    )
                task.importedCount > 0 ->
                    s.plural(task.importedCount.toLong(), "torrent.status.added.one", "torrent.status.added.many")
                task.failedFiles.isNotEmpty() -> s["torrent.status.unreadable"]
                else -> s["torrent.status.complete_in_library"]
            }
            TorrentTaskStatus.FAILED -> task.error?.takeIf { it.isNotBlank() } ?: s["torrent.status.failed"]
            TorrentTaskStatus.CANCELLED -> s["torrent.status.cancelled"]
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
            add(task.originLabel.ifBlank { s["torrent.origin.default"] })
            task.licenseLabel.takeIf { it.isNotBlank() }?.let(::add)
            if (task.metadataReady && task.audioFiles.isNotEmpty()) {
                add(s.format("torrent.task.audio_selected", task.selectedAudioFiles.size, task.audioFiles.size))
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
                text = if (expanded) {
                    s["torrent.task.hide_files"]
                } else {
                    s.format("torrent.task.files_summary", task.selectedAudioFiles.size, task.audioFiles.size)
                },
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
                        text = s.format("torrent.task.more_audio", task.audioFiles.size - MAX_TASK_FILES),
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                val ignored = task.files.size - task.audioFiles.size
                if (ignored > 0) {
                    Text(
                        text = s.plural(ignored.toLong(), "torrent.task.ignored.one", "torrent.task.ignored.many"),
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (task.failedFiles.isNotEmpty()) {
                    Text(
                        text = s.format("torrent.task.unreadable", task.failedFiles.joinToString(", ")),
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
                    MuifyTextButton(text = s["common.pause"], onClick = onPause)
                    MuifyTextButton(text = s["common.cancel"], onClick = onCancel)
                }
                TorrentTaskStatus.PAUSED -> {
                    MuifyTextButton(text = s["common.remove"], onClick = onRemove, color = MuifyColors.TextSecondary)
                    MuifyPillButton(text = s["torrent.action.resume"], onClick = onResume, filled = false)
                }
                TorrentTaskStatus.FAILED, TorrentTaskStatus.CANCELLED -> {
                    MuifyTextButton(text = s["common.remove"], onClick = onRemove, color = MuifyColors.TextSecondary)
                    MuifyTextButton(text = s["common.retry"], onClick = onRetry)
                }
                TorrentTaskStatus.COMPLETED -> {
                    MuifyTextButton(text = s["torrent.action.remove_from_list"], onClick = onRemove, color = MuifyColors.TextSecondary)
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
