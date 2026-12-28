package com.muify.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.muify.app.cloud.CloudArchiveProgress
import com.muify.app.enrich.EnrichmentProgress
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.CloudStatsSnapshot
import com.muify.app.provider.ProviderCapability
import com.muify.app.provider.ProviderDescriptor
import com.muify.app.provider.ProviderKind
import com.muify.app.provider.ProviderReadiness
import com.muify.app.sync.FolderSyncProgress
import com.muify.app.telegram.TelegramSyncProgress
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.ScreenTopBar
import com.muify.app.ui.sheets.MuifyTextField
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes
import com.muify.app.ui.util.formatCount
import com.muify.app.ui.util.relativeTime
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SourcesScreen(
    vm: MuifyViewModel,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val torrents by vm.torrents.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val enrichment by vm.enrichmentProgress.collectAsStateWithLifecycle()
    val folderSyncProgress by vm.folderSyncProgress.collectAsStateWithLifecycle()
    val telegramProgress by vm.telegramProgress.collectAsStateWithLifecycle()
    val telegramConnecting by vm.telegramConnecting.collectAsStateWithLifecycle()
    val telegramTokenAccepted by vm.telegramTokenAccepted.collectAsStateWithLifecycle()
    val cloudProgress by vm.cloudProgress.collectAsStateWithLifecycle()
    val cloudConnecting by vm.cloudConnecting.collectAsStateWithLifecycle()
    val cloudTokenAccepted by vm.cloudTokenAccepted.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val settings = library.settings
    val activeDownloads = downloads.count { it.isActive }
    val activeTorrents = torrents.count { it.isActive }
    val completedTorrents = torrents.count { it.status == com.muify.app.torrent.TorrentTaskStatus.COMPLETED }
    val rawProviders = vm.providerDescriptors
    val providers = remember(rawProviders) { sortedProviderDescriptors(rawProviders) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        ScreenTopBar(title = "Music sources", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = "Muify plays only audio stored on this device. These are the legal sources you can use to bring music in.",
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }
            item(key = "cloud") {
                CloudArchiveCard(
                    state = library.cloud,
                    progress = cloudProgress,
                    connecting = cloudConnecting,
                    tokenAccepted = cloudTokenAccepted,
                    onSave = { url, token, enabled -> vm.saveCloudConfig(url, token, enabled) },
                    onToggleEnabled = { enabled -> vm.setCloudEnabled(enabled) },
                    onSyncNow = { vm.syncCloudArchive() },
                    onDisconnect = { vm.disconnectCloud() },
                )
            }
            item(key = "stream-cache") {
                StreamCacheCard(
                    loadSize = { vm.streamCacheSizeBytes() },
                    onClear = { vm.clearStreamCache() },
                )
            }
            item(key = "enrichment") {
                MetadataEnrichmentCard(
                    progress = enrichment,
                    onEnrichMissing = { vm.enrichLibraryMissing() },
                    onCancel = { vm.cancelEnrichment() },
                )
            }
            item(key = "archive") {
                InternetArchiveCard(
                    permissiveOnly = !settings.includeRestrictedLicenses,
                    activeDownloads = activeDownloads,
                    onPermissiveChange = { permissive ->
                        vm.updateSettings { it.copy(includeRestrictedLicenses = !permissive) }
                    },
                    onToggleRow = {
                        vm.updateSettings { it.copy(includeRestrictedLicenses = !it.includeRestrictedLicenses) }
                    },
                    onSearch = onOpenSearch,
                    onOpenDownloads = onOpenDownloads,
                )
            }
            item(key = "torrent") {
                TorrentCard(
                    enabled = settings.torrentsEnabled,
                    activeTorrents = activeTorrents,
                    completedTorrents = completedTorrents,
                    onAddTorrent = { overlays.openTorrents() },
                    onOpenDownloads = onOpenDownloads,
                    onToggleEnabled = { enabled ->
                        if (enabled) {
                            overlays.confirmDialog = com.muify.app.ui.ConfirmDialogState(
                                title = "Enable torrents?",
                                message = "Torrent search uses public indexes and peer-to-peer traffic. Only download material you have the right to use. You can switch torrents off again at any time.",
                                confirmLabel = "Enable torrents",
                                destructive = false,
                                onConfirm = {
                                    vm.updateSettings { it.copy(torrentsEnabled = true) }
                                    vm.showMessage("Torrents enabled")
                                },
                            )
                        } else {
                            vm.updateSettings { it.copy(torrentsEnabled = false) }
                            vm.showMessage("Torrents disabled")
                        }
                    },
                )
            }
            item(key = "phone-folders") {
                PhoneFoldersCard(
                    folderCount = library.syncedFolders.size,
                    fileCount = library.syncedFolders.sumOf { it.files.size },
                    progress = folderSyncProgress,
                    onManageFolders = { overlays.openFolderSync() },
                    onSyncAll = { vm.syncAllFolders() },
                )
            }
            item(key = "local") {
                LocalFilesCard(
                    importing = importing,
                    onImport = { overlays.addMusicOpen = true },
                    folderCount = library.syncedFolders.size,
                    syncing = folderSyncProgress.running,
                    onSyncNow = { vm.syncAllFolders() },
                )
            }
            item(key = "direct") {
                DirectLinkCard(
                    onAddLink = { overlays.openDirectUrl() },
                )
            }
            item(key = "spotify") {
                SpotifyImportCard(
                    importing = importing,
                    onImport = { overlays.addMusicOpen = true },
                )
            }
            item(key = "telegram") {
                TelegramCard(
                    connected = library.telegram.token.isNotBlank(),
                    botUsername = library.telegram.botUsername,
                    activeChats = library.telegram.chats.values.count { it.active },
                    apiBaseUrl = library.telegram.apiBaseUrl,
                    pendingLargeCount = library.telegram.pendingLargeFiles.size,
                    progress = telegramProgress,
                    connecting = telegramConnecting,
                    tokenAccepted = telegramTokenAccepted,
                    lastSyncAt = library.telegram.lastSyncAt,
                    lastSummary = library.telegram.lastSummary,
                    lastError = library.telegram.lastError,
                    onConnect = { token -> vm.connectTelegram(token) },
                    onSyncNow = { vm.syncTelegram() },
                    onSaveServer = { url -> vm.setTelegramServer(url) },
                    onDisconnect = { vm.disconnectTelegram() },
                )
            }
            item(key = "registry-label") {
                RegistrySectionLabel(text = "Provider registry")
            }
            items(
                items = providers,
                key = { descriptor -> "provider-${descriptor.id}" },
            ) { descriptor ->
                ProviderDescriptorCard(descriptor)
            }
            item(key = "footer") {
                Text(
                    text = "Internet Archive licence metadata is supplied by uploaders; verify the source page before relying on a work. Muify does not bypass DRM. Sample music: Kai Engel (CC BY 3.0) and Jason Shaw / Audionautix (CC BY 3.0 US); see Settings → Sample music licences.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Metadata enrichment
// ---------------------------------------------------------------------------------------------

@Composable
private fun MetadataEnrichmentCard(
    progress: EnrichmentProgress,
    onEnrichMissing: () -> Unit,
    onCancel: () -> Unit,
) {
    val running = progress.running
    val summary = progress.summary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MuifyColors.Elevated,
        contentColor = MuifyColors.TextPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Metadata enrichment",
                    style = MuifyType.Greeting,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    text = when {
                        running -> "RUNNING"
                        summary != null -> "LAST RUN"
                        else -> "IDLE"
                    },
                    color = if (running) MuifyColors.Green else MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (running) {
                Text(
                    text = progress.phase.ifBlank { "Enriching library" },
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress.currentLabel.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = progress.currentLabel,
                        style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (progress.total > 0) {
                    val fraction = (progress.processed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MuifyColors.Green,
                        trackColor = MuifyColors.WhiteOverlay12,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MuifyColors.Green,
                        trackColor = MuifyColors.WhiteOverlay12,
                        gapSize = 0.dp,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (progress.total > 0) {
                            "${progress.processed} / ${progress.total}"
                        } else {
                            "${progress.processed} processed"
                        },
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    MuifyTextButton(text = "Cancel", onClick = onCancel)
                }
            } else if (summary != null) {
                Text(
                    text = enrichmentSummaryLine(summary),
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = MuifyColors.TextSecondary,
                )
                if (summary.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = summary.note,
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                }
            } else {
                Text(
                    text = "Fills missing covers, durations, genres, biographies and discographies from public databases. No audio is downloaded.",
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(10.dp))
            MuifyPillButton(
                text = "Enrich missing metadata",
                onClick = onEnrichMissing,
                enabled = !running,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Provider registry
// ---------------------------------------------------------------------------------------------

// Ordered by how useful each capability is at a glance; kept to a compact set per card.
private val CapabilityLabels: List<Pair<ProviderCapability, String>> = listOf(
    ProviderCapability.METADATA_ONLY to "Metadata only",
    ProviderCapability.ARTIST_PROFILE to "Artist profiles",
    ProviderCapability.DISCOGRAPHY to "Discography",
    ProviderCapability.COVER_ART to "Cover art",
    ProviderCapability.GENRES to "Genres",
    ProviderCapability.BIO to "Biographies",
    ProviderCapability.ARTIST_IMAGE to "Artist images",
    ProviderCapability.ALBUM_PROFILE to "Album profiles",
    ProviderCapability.TRACK_METADATA to "Track metadata",
    ProviderCapability.AUDIO_SEARCH to "Audio search",
    ProviderCapability.FULL_LENGTH_AUDIO to "Full-length audio",
    ProviderCapability.TORRENT_DOWNLOAD to "Torrent downloads",
    ProviderCapability.LYRICS to "Lyrics",
)

private fun capabilitySummary(capabilities: Set<ProviderCapability>): String =
    CapabilityLabels.filter { (capability, _) -> capability in capabilities }
        .take(4)
        .joinToString(" · ") { (_, label) -> label }

private fun readinessSortRank(readiness: ProviderReadiness): Int = when (readiness) {
    ProviderReadiness.READY -> 0
    ProviderReadiness.NEEDS_KEY -> 1
    ProviderReadiness.PLANNED -> 2
    ProviderReadiness.REJECTED -> 3
    ProviderReadiness.UNAVAILABLE -> 4
}

private fun kindSortRank(kind: ProviderKind): Int = when (kind) {
    ProviderKind.METADATA -> 0
    ProviderKind.DISCOVERY -> 1
    ProviderKind.LYRICS -> 2
}

/** READY active providers first, then NEEDS_KEY, PLANNED and rejected/unavailable entries. */
private fun sortedProviderDescriptors(all: List<ProviderDescriptor>): List<ProviderDescriptor> =
    all.asSequence()
        // The Internet Archive and torrents have their own full cards above the registry.
        .filterNot { it.id == "internet_archive" || it.id == "torrent" }
        .sortedWith(
            compareBy<ProviderDescriptor>(
                { readinessSortRank(it.readiness) },
                { kindSortRank(it.kind) },
                { it.priority },
                { it.name.lowercase() },
            ),
        )
        .toList()

private fun readinessLabel(readiness: ProviderReadiness): String = when (readiness) {
    ProviderReadiness.READY -> "READY"
    ProviderReadiness.NEEDS_KEY -> "NEEDS KEY"
    ProviderReadiness.PLANNED -> "PLANNED"
    ProviderReadiness.REJECTED -> "REJECTED"
    ProviderReadiness.UNAVAILABLE -> "UNAVAILABLE"
}

private fun readinessColor(readiness: ProviderReadiness): Color = when (readiness) {
    ProviderReadiness.READY -> MuifyColors.Green
    ProviderReadiness.NEEDS_KEY -> MuifyColors.Warning
    ProviderReadiness.PLANNED -> MuifyColors.Info
    ProviderReadiness.REJECTED -> MuifyColors.Error
    ProviderReadiness.UNAVAILABLE -> MuifyColors.TextSecondary
}

@Composable
private fun RegistrySectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun ProviderDescriptorCard(descriptor: ProviderDescriptor) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MuifyColors.Elevated,
        contentColor = MuifyColors.TextPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = descriptor.name,
                    style = MuifyType.RowTitle.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                    ),
                    color = MuifyColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                ProviderBadge(
                    text = readinessLabel(descriptor.readiness),
                    color = readinessColor(descriptor.readiness),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = descriptor.description,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val capabilities = capabilitySummary(descriptor.capabilities)
            if (capabilities.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = capabilities,
                    style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (descriptor.requiresKey) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Key required",
                    style = MuifyType.Caption.copy(
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MuifyColors.Warning,
                    maxLines = 1,
                )
            }
            if (descriptor.experimental) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Experimental",
                    style = MuifyType.Caption.copy(
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MuifyColors.Warning,
                    maxLines = 1,
                )
            }
            if (descriptor.legalNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = descriptor.legalNote,
                    style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                    color = MuifyColors.TextSecondary.copy(alpha = 0.75f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProviderBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text.uppercase(),
            style = MuifyType.Overline.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 0.7.sp,
            ),
            color = color,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Existing source cards
// ---------------------------------------------------------------------------------------------

@Composable
private fun InternetArchiveCard(
    permissiveOnly: Boolean,
    activeDownloads: Int,
    onPermissiveChange: (Boolean) -> Unit,
    onToggleRow: () -> Unit,
    onSearch: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    SourcesCard(
        title = "Internet Archive",
        status = "AVAILABLE",
        statusColor = MuifyColors.Green,
        description = "Search Creative Commons and public-domain releases from the Internet Archive's netlabels collection and download full-length MP3 tracks to your device. The catalogue is built from community uploads, not major-label releases.",
    ) {
        if (activeDownloads > 0) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MuifyColors.Green),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "$activeDownloads ${if (activeDownloads == 1) "download" else "downloads"} in progress",
                    style = MuifyType.Caption,
                    color = MuifyColors.Green,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = Color.White),
                    role = Role.Button,
                    onClick = onToggleRow,
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Permissive licences only",
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "CC BY, BY-SA, CC0 and public-domain items are shown. Turn off to include NC and ND items for personal use.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            SettingsSwitch(
                checked = permissiveOnly,
                onCheckedChange = onPermissiveChange,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = "Search", onClick = onSearch)
            MuifyTextButton(text = "Downloads", onClick = onOpenDownloads)
        }
    }
}

@Composable
private fun TorrentCard(
    enabled: Boolean,
    activeTorrents: Int,
    completedTorrents: Int,
    onAddTorrent: () -> Unit,
    onOpenDownloads: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    SourcesCard(
        title = "Torrents & music search",
        status = if (enabled) "ENABLED" else "OFF BY DEFAULT",
        statusColor = if (enabled) MuifyColors.Green else MuifyColors.TextSecondary,
        description = if (enabled) {
            "Search Torrents-CSV, BT4G, Knaben and The Pirate Bay for Hi-Res and lossless releases, or add a .torrent file, URL or magnet link. Muify selects audio files only and imports them into Local Files."
        } else {
            "Torrent search and downloads are off unless you enable them. When enabled, Muify searches public indexes for Hi-Res and lossless releases or adds a .torrent, URL or magnet link, keeping audio files only."
        },
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enable torrents",
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (enabled) {
                        "Torrents are on for this device. Turn them off at any time."
                    } else {
                        "Turn this on to search public indexes and download torrents on this phone. You confirm before torrents are enabled."
                    },
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            SettingsSwitch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
            )
        }
        if (activeTorrents > 0) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MuifyColors.Green),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "$activeTorrents torrent ${if (activeTorrents == 1) "download" else "downloads"} in progress",
                    style = MuifyType.Caption,
                    color = MuifyColors.Green,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (completedTorrents > 0) {
                "$completedTorrents completed · 4 public indexes · BitTorrent v1 · audio-only selection"
            } else {
                "Sources: Torrents-CSV · BT4G · Knaben · The Pirate Bay · .torrent files · magnet links"
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = "Search / add torrents", onClick = onAddTorrent, enabled = enabled)
            MuifyTextButton(text = "Downloads", onClick = onOpenDownloads)
        }
    }
}

@Composable
private fun PhoneFoldersCard(
    folderCount: Int,
    fileCount: Int,
    progress: FolderSyncProgress,
    onManageFolders: () -> Unit,
    onSyncAll: () -> Unit,
) {
    SourcesCard(
        title = "Phone folders",
        status = when {
            progress.running && progress.verifying -> "VERIFYING"
            progress.running -> "SYNCING"
            folderCount > 0 -> "READY"
            else -> "NOT SET"
        },
        statusColor = if (progress.running) MuifyColors.Info else if (folderCount > 0) MuifyColors.Green else MuifyColors.TextSecondary,
        description = "Mirror music folders on this phone into Muify. Sync runs automatically when folder contents change, when the app opens or returns to the foreground, and periodically while open. New and changed files are imported; files removed from synced folders are removed from the library.",
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = when {
                progress.running && progress.scanning -> "Scanning “${progress.folderName}”…"
                progress.running && progress.verifying -> "Verifying “${progress.folderName}” · ${progress.processed}/${progress.total}"
                progress.running -> "Syncing “${progress.folderName}” · ${progress.processed}/${progress.total}"
                folderCount == 0 -> "No folders are synced yet"
                else -> "$folderCount ${if (folderCount == 1) "folder" else "folders"} · $fileCount audio ${if (fileCount == 1) "file" else "files"} tracked"
            },
            style = MuifyType.Caption,
            color = if (progress.running) MuifyColors.Green else MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = "Manage folders", onClick = onManageFolders)
            if (folderCount > 0) {
                MuifyTextButton(
                    text = when {
                        progress.verifying -> "Verifying…"
                        progress.running -> "Syncing…"
                        else -> "Sync all"
                    },
                    onClick = onSyncAll,
                    enabled = !progress.running,
                )
            }
        }
    }
}

@Composable
private fun LocalFilesCard(
    importing: Boolean,
    onImport: () -> Unit,
    folderCount: Int,
    syncing: Boolean,
    onSyncNow: () -> Unit,
) {
    SourcesCard(
        title = "Local files",
        status = if (syncing) "SYNCING" else "READY",
        statusColor = if (syncing) MuifyColors.Info else MuifyColors.Green,
        description = "Audio stored on this device: files you import through the system picker and synced phone folders. Synced folders are checked automatically when their content changes, on startup/foreground and periodically; tap Sync now to check immediately.",
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (folderCount == 0) {
                "MP3, M4A/AAC, FLAC, OGG/Opus, WAV and WebM • no synced folders yet"
            } else {
                "MP3, M4A/AAC, FLAC, OGG/Opus, WAV and WebM • $folderCount synced ${if (folderCount == 1) "folder" else "folders"}"
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = if (importing) "Importing…" else "Import audio files",
                onClick = onImport,
                enabled = !importing,
            )
            MuifyTextButton(
                text = if (syncing) "Syncing…" else "Sync now",
                onClick = onSyncNow,
                enabled = !syncing,
            )
        }
    }
}

@Composable
private fun DirectLinkCard(onAddLink: () -> Unit) {
    SourcesCard(
        title = "Direct link",
        status = "READY",
        statusColor = MuifyColors.Green,
        description = "Attach a direct HTTPS audio URL that you have the rights to use. Muify rejects local and private network addresses, and you confirm permission before the link is accepted.",
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Links must point straight to an audio file; streaming pages and DRM-protected services aren't supported.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        MuifyPillButton(text = "Add from link", onClick = onAddLink)
    }
}

@Composable
private fun SpotifyImportCard(
    importing: Boolean,
    onImport: () -> Unit,
) {
    SourcesCard(
        title = "Spotify library import",
        status = "METADATA ONLY",
        statusColor = MuifyColors.Warning,
        description = "Import playlists, liked songs and track metadata from a Spotify export or a converted Muify bundle. No audio is included: Spotify offers no download API, so imported tracks stay metadata-only until you attach local files or links.",
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Accepts Playlist1.json, YourLibrary.json or a muify-import-v1 bundle.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        MuifyPillButton(
            text = if (importing) "Importing…" else "Import data",
            onClick = onImport,
            enabled = !importing,
        )
    }
}

@Composable
private fun TelegramCard(
    connected: Boolean,
    botUsername: String,
    activeChats: Int,
    apiBaseUrl: String,
    pendingLargeCount: Int,
    progress: TelegramSyncProgress,
    connecting: Boolean,
    tokenAccepted: Int,
    lastSyncAt: Long,
    lastSummary: String,
    lastError: String,
    onConnect: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSaveServer: (String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var tokenInput by remember { mutableStateOf("") }
    var serverInput by remember(apiBaseUrl) { mutableStateOf(apiBaseUrl) }
    // Clear the typed token once the manager has validated and saved it; never read the saved one.
    LaunchedEffect(tokenAccepted) {
        if (tokenAccepted > 0) tokenInput = ""
    }
    val status = when {
        connecting -> "CONNECTING"
        progress.running -> "SYNCING"
        connected -> "CONNECTED"
        else -> "NOT CONNECTED"
    }
    val statusColor = when {
        connecting || progress.running -> MuifyColors.Info
        connected -> MuifyColors.Green
        else -> MuifyColors.TextSecondary
    }
    SourcesCard(
        title = "Telegram bot inbox",
        status = status,
        statusColor = statusColor,
        description = "Use your own official @BotFather bot as a private inbox. Add the bot to a channel or group; audio and music files posted after it joined are downloaded into Telegram Files. Syncs automatically like folder sync, and Sync now checks immediately.",
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Create a bot with @BotFather, copy its token and paste it below. Add it to a channel or group as admin (or disable group privacy in @BotFather) so it can see music posts. Only files posted after it joined are synced; other media is ignored.",
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        if (connected) {
            val username = botUsername.trim().removePrefix("@")
            Text(
                text = buildString {
                    append("Connected")
                    if (username.isNotEmpty()) append(" as @$username")
                    if (activeChats > 0) {
                        append(" · $activeChats active ${if (activeChats == 1) "chat" else "chats"}")
                    }
                },
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.Green,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
        }
        MuifyTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            placeholder = if (connected) {
                "Token saved — paste a new token to replace it"
            } else {
                "Bot token from @BotFather (123456789:AA…)"
            },
            enabled = !connecting,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onConnect(tokenInput) }),
        )
        if (connecting) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Checking the token with Telegram…",
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (progress.running) {
            TelegramSyncProgressBlock(progress)
        } else {
            TelegramLastRunBlock(
                connected = connected,
                progress = progress,
                lastSyncAt = lastSyncAt,
                lastSummary = lastSummary,
                lastError = lastError,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = when {
                    connecting -> "Connecting…"
                    connected -> "Save token"
                    else -> "Connect"
                },
                onClick = { onConnect(tokenInput) },
                enabled = !connecting && !progress.running,
            )
            MuifyTextButton(
                text = if (progress.running) "Syncing…" else "Sync now",
                onClick = onSyncNow,
                enabled = connected && !progress.running && !connecting,
            )
        }
        if (connected) {
            Spacer(Modifier.height(2.dp))
            MuifyTextButton(
                text = "Disconnect",
                onClick = onDisconnect,
                enabled = !connecting,
                color = MuifyColors.Error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Large files & local Bot API server",
            style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (apiBaseUrl.isBlank()) {
                "Using the official Telegram cloud API, which caps downloads at 20 MB. Larger files are kept pending, not skipped. Point Muify at your own local Bot API server (telegram-bot-api) to download files up to 2 GB."
            } else {
                "Using local Bot API server $apiBaseUrl (up to 2 GB per file). Files above that limit stay pending."
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        if (pendingLargeCount > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (apiBaseUrl.isBlank()) {
                    "$pendingLargeCount ${if (pendingLargeCount == 1) "file is" else "files are"} over 20 MB waiting — add a local Bot API server below to download ${if (pendingLargeCount == 1) "it" else "them"}."
                } else {
                    "$pendingLargeCount ${if (pendingLargeCount == 1) "file is" else "files are"} still pending (above the 2 GB Bot API limit or failed to download)."
                },
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.Warning,
            )
        }
        Spacer(Modifier.height(8.dp))
        MuifyTextField(
            value = serverInput,
            onValueChange = { serverInput = it },
            placeholder = "Local Bot API server URL (optional, e.g. http://192.168.1.10:8081)",
            enabled = !connecting && !progress.running,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSaveServer(serverInput) }),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = "Save server",
                onClick = { onSaveServer(serverInput) },
                enabled = !connecting && !progress.running,
            )
            if (apiBaseUrl.isNotBlank()) {
                MuifyTextButton(
                    text = "Use cloud API",
                    onClick = {
                        serverInput = ""
                        onSaveServer("")
                    },
                    enabled = !connecting && !progress.running,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Third-party downloader bots aren't used. Your token is stored only in Muify's private app data and sent only to the configured Bot API server.",
            style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = MuifyColors.TextSecondary.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun TelegramSyncProgressBlock(progress: TelegramSyncProgress) {
    val handled = progress.imported + progress.pendingLarge + progress.failed
    val fraction = if (progress.found > 0) {
        (handled.toFloat() / progress.found.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    Text(
        text = progress.message.ifBlank { progress.phase.ifBlank { "Syncing Telegram…" } },
        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        color = MuifyColors.TextPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (progress.currentFile.isNotBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = progress.currentFile,
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(8.dp))
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MuifyColors.Green,
            trackColor = MuifyColors.WhiteOverlay12,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MuifyColors.Green,
            trackColor = MuifyColors.WhiteOverlay12,
            gapSize = 0.dp,
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = "${progress.chats} ${if (progress.chats == 1) "chat" else "chats"} · ${progress.found} found · ${progress.imported} imported · ${progress.pendingLarge} pending · ${progress.failed} failed",
        style = MuifyType.Caption,
        color = MuifyColors.TextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TelegramLastRunBlock(
    connected: Boolean,
    progress: TelegramSyncProgress,
    lastSyncAt: Long,
    lastSummary: String,
    lastError: String,
) {
    val summary = lastSummary.trim().ifBlank { progress.message.trim() }
    val relative = relativeTime(lastSyncAt).replaceFirstChar { it.lowercaseChar() }
    val statusLine = when {
        summary.isNotEmpty() && relative.isNotBlank() -> "Last sync $relative — $summary"
        summary.isNotEmpty() -> summary
        connected -> "Not synced yet — syncs automatically, or tap Sync now to check for new files."
        else -> "No bot connected yet. Paste a token from @BotFather to start."
    }
    Text(
        text = statusLine,
        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        color = MuifyColors.TextSecondary,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    val errorText = progress.error?.takeIf { it.isNotBlank() } ?: lastError.takeIf { it.isNotBlank() }
    if (errorText != null) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = errorText,
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.Error,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StreamCacheCard(
    loadSize: suspend () -> Long,
    onClear: suspend () -> Unit,
) {
    var sizeBytes by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        sizeBytes = runCatching { loadSize() }.getOrDefault(0L)
    }
    SourcesCard(
        title = "Stream cache",
        status = if (clearing) "CLEARING" else "STREAMED AUDIO",
        statusColor = if (clearing) MuifyColors.Info else MuifyColors.TextSecondary,
        description = "Cloud tracks you play online are cached here temporarily so replaying them is instant. The cache holds up to 512 MB and evicts the least recently used audio automatically. Offline downloads are stored separately and are never cleared here.",
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = sizeBytes?.let { formatBytes(it) } ?: "…",
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            MuifyTextButton(
                text = "Clear",
                onClick = {
                    if (!clearing) {
                        clearing = true
                        scope.launch {
                            runCatching { onClear() }
                            sizeBytes = runCatching { loadSize() }.getOrDefault(0L)
                            clearing = false
                        }
                    }
                },
                enabled = !clearing && (sizeBytes ?: 0L) > 0L,
            )
        }
    }
}

@Composable
private fun CloudArchiveCard(
    state: CloudArchiveState,
    progress: CloudArchiveProgress,
    connecting: Boolean,
    tokenAccepted: Int,
    onSave: (url: String, token: String, enabled: Boolean) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var urlInput by remember(state.baseUrl) { mutableStateOf(state.baseUrl) }
    var tokenInput by remember { mutableStateOf("") }
    // Clear the typed token once the manager has validated and saved it; never read the saved one.
    LaunchedEffect(tokenAccepted) {
        if (tokenAccepted > 0) tokenInput = ""
    }
    val connected = state.token.isNotBlank()
    val busy = connecting || progress.running
    val status = when {
        connecting -> "CONNECTING"
        progress.running -> "SYNCING"
        connected -> "CONNECTED"
        else -> "NOT CONNECTED"
    }
    val statusColor = when {
        connecting || progress.running -> MuifyColors.Info
        connected -> MuifyColors.Green
        else -> MuifyColors.TextSecondary
    }
    SourcesCard(
        title = "Cloud archive",
        status = status,
        statusColor = statusColor,
        description = "Merge your self-hosted Muify Cloud archive into this phone. Cloud artists, albums and tracks are added to your library; when a cloud entry matches a local one, the cloud metadata wins. Your own files, playlists, likes and history are never removed.",
    ) {
        Spacer(Modifier.height(8.dp))
        if (connected) {
            val host = state.baseUrl.substringAfter("://").ifBlank { state.baseUrl }
            Text(
                text = buildString {
                    append("Connected to $host")
                    if (state.cloudTracksImported > 0) {
                        append(" · ${formatCount(state.cloudTracksImported.toLong())} cloud ")
                        append(if (state.cloudTracksImported == 1) "track" else "tracks")
                        append(" linked")
                    }
                },
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.Green,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
        }
        MuifyTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            placeholder = "Cloud server URL",
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(8.dp))
        MuifyTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it },
            placeholder = if (connected) {
                "Token saved — paste a new token to replace it"
            } else {
                "Cloud archive API token"
            },
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave(urlInput, tokenInput, state.enabled) }),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = Color.White),
                    enabled = connected && !busy,
                    role = Role.Button,
                    onClick = { onToggleEnabled(!state.enabled) },
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Use cloud for missing downloads",
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Download buttons request cloud audio with top priority; only the songs, albums and artists you ask for are downloaded to this phone. Missing tracks try Muify Cloud first, then fall back to the legal sources.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.width(12.dp))
            SettingsSwitch(
                checked = state.enabled,
                onCheckedChange = onToggleEnabled,
                enabled = connected && !busy,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (progress.running) {
            CloudProgressBlock(progress)
        } else {
            CloudLastRunBlock(
                connected = connected,
                progress = progress,
                lastSyncAt = state.lastSyncAt,
                lastSummary = state.lastSummary,
                lastError = state.lastError,
            )
        }
        Spacer(Modifier.height(12.dp))
        CloudStatsBlock(stats = state.lastStats, connected = connected)
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(
                text = when {
                    connecting -> "Connecting…"
                    connected -> "Save"
                    else -> "Connect"
                },
                onClick = { onSave(urlInput, tokenInput, state.enabled) },
                enabled = !busy,
            )
            MuifyTextButton(
                text = if (progress.running) "Syncing…" else "Sync now",
                onClick = onSyncNow,
                enabled = connected && !busy,
            )
        }
        if (connected) {
            Spacer(Modifier.height(2.dp))
            MuifyTextButton(
                text = "Disconnect",
                onClick = onDisconnect,
                enabled = !connecting,
                color = MuifyColors.Error,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The token is stored only in Muify's private app data (library.json) and sent only to the cloud URL above. Sync merges metadata and never deletes local-only files or playlists.",
            style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = MuifyColors.TextSecondary.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun CloudProgressBlock(progress: CloudArchiveProgress) {
    val handled = progress.audioDownloaded + progress.audioFailed
    // While a cloud audio file is streaming, prefer its byte progress over the per-track count.
    val byteFraction = if (progress.audioBytesTotal > 0L) {
        (progress.audioBytesDownloaded.toFloat() / progress.audioBytesTotal.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    val fraction = byteFraction ?: if (progress.audioTotal > 0) {
        (handled.toFloat() / progress.audioTotal.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    Text(
        text = progress.message.ifBlank { progress.phase.ifBlank { "Syncing cloud archive…" } },
        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        color = MuifyColors.TextPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (progress.currentTrack.isNotBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = progress.currentTrack,
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(8.dp))
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MuifyColors.Green,
            trackColor = MuifyColors.WhiteOverlay12,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MuifyColors.Green,
            trackColor = MuifyColors.WhiteOverlay12,
            gapSize = 0.dp,
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = buildString {
            append("${progress.artistsFetched} artists · ${progress.albumsFetched} albums · ${progress.tracksFetched} tracks")
            if (progress.tracksAdded > 0 || progress.tracksUpdated > 0) {
                append(" · +${progress.tracksAdded} new, ${progress.tracksUpdated} updated")
            }
            if (progress.audioTotal > 0) {
                append(" · audio ${progress.audioDownloaded}/${progress.audioTotal}")
                if (progress.audioFailed > 0) append(" · ${progress.audioFailed} failed")
            }
            if (progress.audioBytesTotal > 0L) {
                append(" · ${formatBytes(progress.audioBytesDownloaded)} / ${formatBytes(progress.audioBytesTotal)}")
            }
        },
        style = MuifyType.Caption,
        color = MuifyColors.TextSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CloudLastRunBlock(
    connected: Boolean,
    progress: CloudArchiveProgress,
    lastSyncAt: Long,
    lastSummary: String,
    lastError: String,
) {
    val summary = lastSummary.trim().ifBlank { progress.message.trim() }
    val relative = relativeTime(lastSyncAt).replaceFirstChar { it.lowercaseChar() }
    val statusLine = when {
        summary.isNotEmpty() && relative.isNotBlank() -> "Last sync $relative — $summary"
        summary.isNotEmpty() -> summary
        connected -> "Connected — syncs automatically while cloud downloads are enabled, or tap Sync now."
        else -> "Not connected yet. Enter the cloud server URL and token, then tap Connect."
    }
    Text(
        text = statusLine,
        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
        color = MuifyColors.TextSecondary,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
    )
    val errorText = progress.error?.takeIf { it.isNotBlank() } ?: lastError.takeIf { it.isNotBlank() }
    if (errorText != null) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = errorText,
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = MuifyColors.Error,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CloudStatsBlock(stats: CloudStatsSnapshot, connected: Boolean) {
    if (stats.isEmpty) {
        Text(
            text = if (connected) {
                "No archive statistics yet — tap Sync now to load completion and audio statistics."
            } else {
                "No archive statistics yet. Connect to see cloud archive completion and audio progress."
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        return
    }
    val metadataPercent = stats.metadataPercent.coerceIn(0.0, 100.0)
    val audioPercent = stats.audioPercent
    Text(
        text = ("Archive statistics" + if (!connected) " · last known" else "").uppercase(),
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
    )
    Spacer(Modifier.height(10.dp))
    CloudProgressSection(
        label = "Metadata progress",
        percent = metadataPercent,
        detail = "${formatCount(stats.artistsMetadataDone.toLong())} of ${formatCount(stats.artistsTotal.toLong())} artists crawled",
        color = MuifyColors.Info,
    )
    Spacer(Modifier.height(10.dp))
    CloudProgressSection(
        label = "Audio progress",
        percent = audioPercent,
        detail = "${formatCount(stats.tracksWithAudio.toLong())} of ${formatCount(stats.tracksTotal.toLong())} tracks with audio",
        color = MuifyColors.Green,
    )
    Spacer(Modifier.height(12.dp))
    CloudStatRow(
        label = "Artists",
        value = "${formatCount(stats.artistsTotal.toLong())} · ${formatCount(stats.artistsMetadataDone.toLong())} metadata done",
    )
    CloudStatRow(label = "Albums", value = formatCount(stats.albumsTotal.toLong()))
    CloudStatRow(
        label = "Tracks",
        value = "${formatCount(stats.tracksTotal.toLong())} · ${formatCount(stats.tracksWithAudio.toLong())} with audio",
    )
    CloudStatRow(
        label = "Audio queue",
        value = "${stats.tracksQueued} queued · ${stats.tracksDownloading} downloading · ${stats.tracksNeedsSource} needs source · ${stats.tracksFailed} failed",
    )
    CloudStatRow(
        label = "Cloud storage",
        value = "${formatBytes(stats.audioBytes)} audio · ${stats.jobsQueued} jobs queued · ${stats.jobsRunning} running · ${stats.jobsFailed} failed",
    )
}

@Composable
private fun CloudProgressSection(
    label: String,
    percent: Double,
    detail: String,
    color: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${cloudPercent(percent)}%",
            style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = color,
        )
    }
    Spacer(Modifier.height(4.dp))
    LinearProgressIndicator(
        progress = { (percent.coerceIn(0.0, 100.0) / 100.0).toFloat() },
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        color = color,
        trackColor = MuifyColors.WhiteOverlay12,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
    Spacer(Modifier.height(3.dp))
    Text(
        text = detail,
        style = MuifyType.Caption,
        color = MuifyColors.TextSecondary,
    )
}

@Composable
private fun CloudStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
            modifier = Modifier.width(92.dp),
        )
        Text(
            text = value,
            style = MuifyType.Caption,
            color = MuifyColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun cloudPercent(value: Double): String = value.roundToInt().coerceIn(0, 100).toString()

@Composable
private fun SourcesCard(
    title: String,
    status: String,
    statusColor: Color,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MuifyColors.Elevated,
        contentColor = MuifyColors.TextPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MuifyType.Greeting,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(text = status, color = statusColor)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = description,
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
            )
            content()
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MuifyType.Overline.copy(letterSpacing = 0.8.sp),
            color = color,
            maxLines = 1,
        )
    }
}
