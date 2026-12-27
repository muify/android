package com.muify.app.ui.sheets

import android.text.format.DateUtils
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

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = "Phone folders", onClose = onDismiss)
            Text(
                text = "Choose music folders on this phone. Muify mirrors them automatically: it rescans when a folder changes, when the app opens or returns to the foreground, and every so often while open — importing new audio, updating changed files, and removing songs deleted from the folder. Synced songs appear in Local Files and in your Library.",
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
                    text = "Choose folder",
                    onClick = onPickFolder,
                    leadingIcon = Icons.Rounded.FolderOpen,
                    enabled = !progress.running,
                )
                if (folders.isNotEmpty()) {
                    MuifyTextButton(
                        text = when {
                            progress.verifying -> "Verifying…"
                            progress.running -> "Syncing…"
                            else -> "Sync all"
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
                        text = "Sync checks names, sizes and dates automatically. Verify contents reads every file to catch silent edits.",
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    MuifyTextButton(
                        text = if (progress.verifying) "Verifying…" else "Verify contents",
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
                    text = "SYNCED FOLDERS" + if (folders.isNotEmpty()) " · ${folders.size}" else "",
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
                    text = "No folders are synced yet. Tap Choose folder to pick a folder on this phone that contains music (for example Download or Music).",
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
                                        title = "Remove folder sync?",
                                        message = "“${folder.name}” will stop syncing. Songs already imported into Muify stay in your library.",
                                        confirmLabel = "Remove",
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
                text = "Folders are read through Android's system picker; Muify copies audio into its private storage while syncing and keeps the folder permission on this device. Removing a synced folder never deletes files from your phone.",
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
                    progress.scanning -> "Scanning “${progress.folderName}”…"
                    progress.verifying -> "Verifying “${progress.folderName}”…"
                    else -> "Syncing “${progress.folderName}”"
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
                    text = "${folder.files.size} ${if (folder.files.size == 1) "audio file" else "audio files"}",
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
            DateUtils.getRelativeTimeSpanString(
                folder.lastSyncedAt,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            ).toString()
        } else {
            "Never synced"
        }
        Text(
            text = buildString {
                append("Last synced: ").append(syncedLabel)
                if (folder.lastResult.isNotBlank()) append(" · ").append(folder.lastResult)
            },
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
            MuifyTextButton(text = "Remove", onClick = onRemove, color = MuifyColors.TextSecondary)
            MuifyTextButton(
                text = "Verify",
                onClick = onVerify,
                enabled = !syncBusy,
                color = MuifyColors.TextSecondary,
            )
            MuifyPillButton(
                text = when {
                    !syncActive -> "Sync now"
                    verifying -> "Verifying…"
                    else -> "Syncing…"
                },
                onClick = onSync,
                enabled = !syncBusy,
                filled = false,
                leadingIcon = Icons.Rounded.Sync,
            )
        }
    }
}
