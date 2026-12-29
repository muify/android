package com.muify.app.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.SyncedFolder
import com.muify.app.sync.FolderSyncProgress
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.relativeTime

/**
 * Manage synced phone folders: choose SAF directories, mirror audio into Local Files, inspect
 * per-folder status, sync manually, or stop syncing a folder.
 */
@Composable
fun FolderSyncSheet(
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
    onPickFolder: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val progress by vm.folderSyncProgress.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val folders = library.syncedFolders
    val s = LocalStrings.current

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = s["folder.title"], onClose = onDismiss)
            Text(
                text = s["folder.intro"],
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MuifyPillButton(
                    text = s["folder.choose"],
                    onClick = onPickFolder,
                    leadingIcon = Icons.Rounded.FolderOpen,
                    enabled = !progress.running,
                )
                if (folders.isNotEmpty()) {
                    MuifyTextButton(
                        text = when {
                            progress.verifying -> s["folder.verifying"]
                            progress.running -> s["folder.syncing"]
                            else -> s["folder.sync_all"]
                        },
                        onClick = { vm.syncAllFolders() },
                        enabled = !progress.running,
                    )
                }
            }
            if (folders.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = s["folder.verify_help"],
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    MuifyTextButton(
                        text = if (progress.verifying) s["folder.verifying"] else s["folder.verify_contents"],
                        onClick = { vm.verifyFolderContents() },
                        enabled = !progress.running,
                        color = MuifyColors.Green,
                    )
                }
            }

            if (progress.running) {
                Spacer(Modifier.height(12.dp))
                FolderSyncProgressCard(progress)
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (folders.isNotEmpty()) {
                        s.format("folder.synced_heading_count", folders.size)
                    } else {
                        s["folder.synced_heading"]
                    },
                    style = MuifyType.Overline,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            }
            Spacer(Modifier.height(6.dp))
            if (folders.isEmpty()) {
                Text(
                    text = s["folder.empty"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    folders.forEach { folder ->
                        FolderCard(
                            folder = folder,
                            syncActive = progress.running && progress.folderId == folder.id,
                            verifying = progress.running && progress.verifying && progress.folderId == folder.id,
                            syncBusy = progress.running,
                            onSync = { vm.syncFolder(folder.id) },
                            onVerify = { vm.verifyFolderContents(folder.id) },
                            onRemove = {
                                overlays.confirm(
                                    com.muify.app.ui.ConfirmDialogState(
                                        title = s["folder.remove.title"],
                                        message = s.format("folder.remove.message", folder.name),
                                        confirmLabel = s["common.remove"],
                                        destructive = true,
                                    ) { vm.removeSyncedFolder(folder.id) },
                                )
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = s["folder.footer"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun FolderSyncProgressCard(progress: FolderSyncProgress) {
    val s = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                color = MuifyColors.Green,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = when {
                    progress.scanning -> s.format("folder.progress.scanning", progress.folderName)
                    progress.verifying -> s.format("folder.progress.verifying", progress.folderName)
                    else -> s.format("folder.progress.syncing", progress.folderName)
                },
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!progress.scanning && progress.total > 0) {
                Text(
                    text = "${progress.processed}/${progress.total}",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (progress.scanning || progress.total <= 0) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MuifyColors.Green,
                trackColor = MuifyColors.WhiteOverlay12,
                gapSize = 0.dp,
            )
        } else {
            LinearProgressIndicator(
                progress = { (progress.processed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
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
        if (progress.currentFile.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = progress.currentFile,
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FolderCard(
    folder: SyncedFolder,
    syncActive: Boolean,
    verifying: Boolean,
    syncBusy: Boolean,
    onSync: () -> Unit,
    onVerify: () -> Unit,
    onRemove: () -> Unit,
) {
    val s = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MuifyColors.WhiteOverlay12),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = MuifyColors.Green,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s.plural(folder.files.size.toLong(), "folder.file_count.one", "folder.file_count.many"),
                    style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                )
            }
            if (syncActive) {
                CircularProgressIndicator(
                    color = MuifyColors.Green,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val syncedLabel = if (folder.lastSyncedAt > 0L) {
            relativeTime(folder.lastSyncedAt, strings = s)
        } else {
            s["folder.never_synced"]
        }
        Text(
            text = buildList {
                add(s.format("folder.last_synced", syncedLabel))
                if (folder.lastResult.isNotBlank()) add(folder.lastResult)
            }.joinToString(" · "),
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.TextSecondary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = folder.uri,
            style = MuifyType.Caption.copy(fontSize = 10.sp, lineHeight = 13.sp),
            color = MuifyColors.TextSecondary.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            MuifyTextButton(text = s["common.remove"], onClick = onRemove, color = MuifyColors.TextSecondary)
            MuifyTextButton(
                text = s["folder.verify"],
                onClick = onVerify,
                enabled = !syncBusy,
                color = MuifyColors.TextSecondary,
            )
            MuifyPillButton(
                text = when {
                    !syncActive -> s["folder.sync_now"]
                    verifying -> s["folder.verifying"]
                    else -> s["folder.syncing"]
                },
                onClick = onSync,
                enabled = !syncBusy,
                filled = false,
                leadingIcon = Icons.Rounded.Sync,
            )
        }
    }
}
