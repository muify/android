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
import com.muify.app.cloud.AccountPlan
import com.muify.app.cloud.AccountState
import com.muify.app.cloud.CloudArchiveProgress
import com.muify.app.enrich.EnrichmentProgress
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.CloudArchiveState
import com.muify.app.model.CloudStatsSnapshot
import com.muify.app.provider.ProviderCapability
import com.muify.app.provider.ProviderDescriptor
import com.muify.app.provider.ProviderKind
import com.muify.app.provider.ProviderReadiness
import com.muify.app.provider.localized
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
    onOpenAccount: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val accountState by vm.accountState.collectAsStateWithLifecycle()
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
    val s = LocalStrings.current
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
        ScreenTopBar(title = s["sources.title"], onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = s["sources.intro"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }
            item(key = "cloud") {
                CloudArchiveCard(
                    state = library.cloud,
                    account = accountState,
                    progress = cloudProgress,
                    connecting = cloudConnecting,
                    tokenAccepted = cloudTokenAccepted,
                    onSave = { url, token, enabled -> vm.saveCloudConfig(url, token, enabled) },
                    onToggleEnabled = { enabled -> vm.setCloudEnabled(enabled) },
                    onSyncNow = { vm.syncCloudArchive() },
                    onDisconnect = { vm.disconnectCloud() },
                    onOpenAccount = onOpenAccount,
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
                                title = s["sources.torrents.confirm_title"],
                                message = s["sources.torrents.confirm_message"],
                                confirmLabel = s["sources.torrents.toggle_title"],
                                destructive = false,
                                onConfirm = {
                                    vm.updateSettings { it.copy(torrentsEnabled = true) }
                                    vm.showMessage(s["sources.torrents.toast_enabled"])
                                },
                            )
                        } else {
                            vm.updateSettings { it.copy(torrentsEnabled = false) }
                            vm.showMessage(s["sources.torrents.toast_disabled"])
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
                RegistrySectionLabel(text = s["sources.registry_label"])
            }
            items(
                items = providers,
                key = { descriptor -> "provider-${descriptor.id}" },
            ) { descriptor ->
                ProviderDescriptorCard(descriptor)
            }
            item(key = "footer") {
                Text(
                    text = s["sources.footer"],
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
    val s = LocalStrings.current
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
                    text = s["sources.enrich.title"],
                    style = MuifyType.Greeting,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    text = when {
                        running -> s["sources.enrich.status_running"]
                        summary != null -> s["sources.enrich.status_last_run"]
                        else -> s["sources.enrich.status_idle"]
                    },
                    color = if (running) MuifyColors.Green else MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (running) {
                Text(
                    text = progress.phase.ifBlank { s["sources.enrich.default_phase"] },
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
                            s.format("sources.enrich.processed", progress.processed)
                        },
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    MuifyTextButton(text = s["common.cancel"], onClick = onCancel)
                }
            } else if (summary != null) {
                Text(
                    text = enrichmentSummaryLine(summary, s),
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
                    text = s["sources.enrich.description"],
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                )
            }
            Spacer(Modifier.height(10.dp))
            MuifyPillButton(
                text = s["sources.enrich.action"],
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
private val CapabilityLabelKeys: List<Pair<ProviderCapability, String>> = listOf(
    ProviderCapability.METADATA_ONLY to "sources.capability.metadata_only",
    ProviderCapability.ARTIST_PROFILE to "sources.capability.artist_profile",
    ProviderCapability.DISCOGRAPHY to "sources.capability.discography",
    ProviderCapability.COVER_ART to "sources.capability.cover_art",
    ProviderCapability.GENRES to "sources.capability.genres",
    ProviderCapability.BIO to "sources.capability.bio",
    ProviderCapability.ARTIST_IMAGE to "sources.capability.artist_image",
    ProviderCapability.ALBUM_PROFILE to "sources.capability.album_profile",
    ProviderCapability.TRACK_METADATA to "sources.capability.track_metadata",
    ProviderCapability.AUDIO_SEARCH to "sources.capability.audio_search",
    ProviderCapability.FULL_LENGTH_AUDIO to "sources.capability.full_length_audio",
    ProviderCapability.TORRENT_DOWNLOAD to "sources.capability.torrent_download",
    ProviderCapability.LYRICS to "sources.capability.lyrics",
)

private fun capabilitySummary(capabilities: Set<ProviderCapability>, s: AppStrings): String =
    CapabilityLabelKeys.filter { (capability, _) -> capability in capabilities }
        .take(4)
        .joinToString(" · ") { (_, key) -> s[key] }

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

private fun readinessLabel(readiness: ProviderReadiness, s: AppStrings): String = when (readiness) {
    ProviderReadiness.READY -> s["sources.readiness.ready"]
    ProviderReadiness.NEEDS_KEY -> s["sources.readiness.needs_key"]
    ProviderReadiness.PLANNED -> s["sources.readiness.planned"]
    ProviderReadiness.REJECTED -> s["sources.readiness.rejected"]
    ProviderReadiness.UNAVAILABLE -> s["sources.readiness.unavailable"]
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
    val s = LocalStrings.current
    Text(
        text = text.uppercase(),
        style = MuifyType.Overline.copy(letterSpacing = if (s.isRtl) 0.sp else MuifyType.Overline.letterSpacing),
        color = MuifyColors.TextSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun ProviderDescriptorCard(descriptor: ProviderDescriptor) {
    val s = LocalStrings.current
    val display = remember(descriptor, s.language) { descriptor.localized(s) }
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
                    text = display.name,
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
                    text = readinessLabel(descriptor.readiness, s),
                    color = readinessColor(descriptor.readiness),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = display.description,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val capabilities = capabilitySummary(descriptor.capabilities, s)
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
                    text = s["sources.provider.key_required"],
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
                    text = s["sources.provider.experimental"],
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
                    text = display.legalNote,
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
    val s = LocalStrings.current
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
                letterSpacing = if (s.isRtl) 0.sp else 0.7.sp,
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
    val s = LocalStrings.current
    val interactionSource = remember { MutableInteractionSource() }
    SourcesCard(
        title = "Internet Archive",
        status = s["sources.status.available"],
        statusColor = MuifyColors.Green,
        description = s["sources.archive.description"],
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
                    text = s.plural(
                        activeDownloads,
                        "sources.archive.downloads_in_progress.one",
                        "sources.archive.downloads_in_progress.many",
                    ),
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
                    text = s["sources.archive.permissive_title"],
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s["sources.archive.permissive_description"],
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
            MuifyPillButton(text = s["common.search"], onClick = onSearch)
            MuifyTextButton(text = s["sources.downloads"], onClick = onOpenDownloads)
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
    val s = LocalStrings.current
    SourcesCard(
        title = s["sources.torrents.title"],
        status = if (enabled) s["sources.status.enabled"] else s["sources.status.off_by_default"],
        statusColor = if (enabled) MuifyColors.Green else MuifyColors.TextSecondary,
        description = if (enabled) {
            s["sources.torrents.description_on"]
        } else {
            s["sources.torrents.description_off"]
        },
    ) {
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s["sources.torrents.toggle_title"],
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (enabled) {
                        s["sources.torrents.toggle_on_desc"]
                    } else {
                        s["sources.torrents.toggle_off_desc"]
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
                    text = s.plural(
                        activeTorrents,
                        "sources.torrents.downloads_in_progress.one",
                        "sources.torrents.downloads_in_progress.many",
                    ),
                    style = MuifyType.Caption,
                    color = MuifyColors.Green,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (completedTorrents > 0) {
                s.format("sources.torrents.completed_summary", completedTorrents)
            } else {
                s["sources.torrents.sources_line"]
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = s["sources.torrents.search_add"], onClick = onAddTorrent, enabled = enabled)
            MuifyTextButton(text = s["sources.downloads"], onClick = onOpenDownloads)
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
    val s = LocalStrings.current
    SourcesCard(
        title = s["sources.folders.title"],
        status = when {
            progress.running && progress.verifying -> s["sources.status.verifying"]
            progress.running -> s["sources.status.syncing"]
            folderCount > 0 -> s["sources.status.ready"]
            else -> s["sources.status.not_set"]
        },
        statusColor = if (progress.running) MuifyColors.Info else if (folderCount > 0) MuifyColors.Green else MuifyColors.TextSecondary,
        description = s["sources.folders.description"],
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = when {
                progress.running && progress.scanning ->
                    s.format("sources.folders.scanning", progress.folderName)
                progress.running && progress.verifying ->
                    s.format("sources.folders.verifying_progress", progress.folderName, progress.processed, progress.total)
                progress.running ->
                    s.format("sources.folders.syncing_progress", progress.folderName, progress.processed, progress.total)
                folderCount == 0 -> s["sources.folders.empty"]
                else -> s.format(
                    "sources.folders.summary",
                    s.plural(folderCount, "sources.folders.folder.one", "sources.folders.folder.many"),
                    s.plural(fileCount, "sources.folders.audio_tracked.one", "sources.folders.audio_tracked.many"),
                )
            },
            style = MuifyType.Caption,
            color = if (progress.running) MuifyColors.Green else MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuifyPillButton(text = s["sources.folders.manage"], onClick = onManageFolders)
            if (folderCount > 0) {
                MuifyTextButton(
                    text = when {
                        progress.verifying -> s["sources.folders.verifying"]
                        progress.running -> s["sources.folders.syncing"]
                        else -> s["sources.folders.sync_all"]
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
    val s = LocalStrings.current
    SourcesCard(
        title = s["sources.local.title"],
        status = if (syncing) s["sources.status.syncing"] else s["sources.status.ready"],
        statusColor = if (syncing) MuifyColors.Info else MuifyColors.Green,
        description = s["sources.local.description"],
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (folderCount == 0) {
                s.format("sources.local.formats_no_folders", s["sources.local.formats"])
            } else {
                s.format(
                    "sources.local.formats_with_folders",
                    s["sources.local.formats"],
                    s.plural(folderCount, "sources.local.synced_folder.one", "sources.local.synced_folder.many"),
                )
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
                text = if (importing) s["sources.importing"] else s["sources.local.import_button"],
                onClick = onImport,
                enabled = !importing,
            )
            MuifyTextButton(
                text = if (syncing) s["sources.syncing"] else s["sources.sync_now"],
                onClick = onSyncNow,
                enabled = !syncing,
            )
        }
    }
}

@Composable
private fun DirectLinkCard(onAddLink: () -> Unit) {
    val s = LocalStrings.current
    SourcesCard(
        title = s["sources.direct.title"],
        status = s["sources.status.ready"],
        statusColor = MuifyColors.Green,
        description = s["sources.direct.description"],
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = s["sources.direct.note"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        MuifyPillButton(text = s["sources.direct.add_button"], onClick = onAddLink)
    }
}

@Composable
private fun SpotifyImportCard(
    importing: Boolean,
    onImport: () -> Unit,
) {
    val s = LocalStrings.current
    SourcesCard(
        title = s["sources.spotify.title"],
        status = s["sources.status.metadata_only"],
        statusColor = MuifyColors.Warning,
        description = s["sources.spotify.description"],
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = s["sources.spotify.note"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(14.dp))
        MuifyPillButton(
            text = if (importing) s["sources.importing"] else s["sources.spotify.import_button"],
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
    val s = LocalStrings.current
    var tokenInput by remember { mutableStateOf("") }
    var serverInput by remember(apiBaseUrl) { mutableStateOf(apiBaseUrl) }
    // Clear the typed token once the manager has validated and saved it; never read the saved one.
    LaunchedEffect(tokenAccepted) {
        if (tokenAccepted > 0) tokenInput = ""
    }
    val status = when {
        connecting -> s["sources.status.connecting"]
        progress.running -> s["sources.status.syncing"]
        connected -> s["sources.status.connected"]
        else -> s["sources.status.not_connected"]
    }
    val statusColor = when {
        connecting || progress.running -> MuifyColors.Info
        connected -> MuifyColors.Green
        else -> MuifyColors.TextSecondary
    }
    SourcesCard(
        title = s["sources.telegram.title"],
        status = status,
        statusColor = statusColor,
        description = s["sources.telegram.description"],
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = s["sources.telegram.instructions"],
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(12.dp))
        if (connected) {
            val username = botUsername.trim().removePrefix("@")
            Text(
                text = buildString {
                    if (username.isNotEmpty()) {
                        append(s.format("sources.telegram.connected_as", "@$username"))
                    } else {
                        append(s["sources.telegram.connected"])
                    }
                    if (activeChats > 0) {
                        append(" · ")
                        append(
                            s.plural(
                                activeChats,
                                "sources.telegram.active_chat.one",
                                "sources.telegram.active_chat.many",
                            ),
                        )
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
                s["sources.telegram.token_placeholder_saved"]
            } else {
                s["sources.telegram.token_placeholder"]
            },
            enabled = !connecting,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onConnect(tokenInput) }),
        )
        if (connecting) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = s["sources.telegram.checking_token"],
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
                    connecting -> s["common.connecting"]
                    connected -> s["sources.telegram.save_token"]
                    else -> s["sources.connect"]
                },
                onClick = { onConnect(tokenInput) },
                enabled = !connecting && !progress.running,
            )
            MuifyTextButton(
                text = if (progress.running) s["sources.syncing"] else s["sources.sync_now"],
                onClick = onSyncNow,
                enabled = connected && !progress.running && !connecting,
            )
        }
        if (connected) {
            Spacer(Modifier.height(2.dp))
            MuifyTextButton(
                text = s["sources.disconnect"],
                onClick = onDisconnect,
                enabled = !connecting,
                color = MuifyColors.Error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = s["sources.telegram.large_title"],
            style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (apiBaseUrl.isBlank()) {
                s["sources.telegram.large_cloud_desc"]
            } else {
                s.format("sources.telegram.large_local_desc", apiBaseUrl)
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        if (pendingLargeCount > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (apiBaseUrl.isBlank()) {
                    s.plural(
                        pendingLargeCount,
                        "sources.telegram.pending_cloud.one",
                        "sources.telegram.pending_cloud.many",
                    )
                } else {
                    s.plural(
                        pendingLargeCount,
                        "sources.telegram.pending_local.one",
                        "sources.telegram.pending_local.many",
                    )
                },
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.Warning,
            )
        }
        Spacer(Modifier.height(8.dp))
        MuifyTextField(
            value = serverInput,
            onValueChange = { serverInput = it },
            placeholder = s["sources.telegram.server_placeholder"],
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
                text = s["sources.telegram.save_server"],
                onClick = { onSaveServer(serverInput) },
                enabled = !connecting && !progress.running,
            )
            if (apiBaseUrl.isNotBlank()) {
                MuifyTextButton(
                    text = s["sources.telegram.use_cloud"],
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
            text = s["sources.telegram.privacy_note"],
            style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
            color = MuifyColors.TextSecondary.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun TelegramSyncProgressBlock(progress: TelegramSyncProgress) {
    val s = LocalStrings.current
    val handled = progress.imported + progress.pendingLarge + progress.failed
    val fraction = if (progress.found > 0) {
        (handled.toFloat() / progress.found.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    Text(
        text = progress.message.ifBlank { progress.phase.ifBlank { s["sources.telegram.syncing_fallback"] } },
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
        text = s.format(
            "sources.telegram.progress.summary",
            s.plural(progress.chats, "sources.telegram.progress.chats.one", "sources.telegram.progress.chats.many"),
            progress.found,
            progress.imported,
            progress.pendingLarge,
            progress.failed,
        ),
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
    val s = LocalStrings.current
    val summary = lastSummary.trim().ifBlank { progress.message.trim() }
    val relative = relativeTime(lastSyncAt, strings = s).replaceFirstChar { it.lowercaseChar() }
    val statusLine = when {
        summary.isNotEmpty() && relative.isNotBlank() -> s.format("sources.last_sync", relative, summary)
        summary.isNotEmpty() -> summary
        connected -> s["sources.telegram.not_synced_hint"]
        else -> s["sources.telegram.no_bot_hint"]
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
    val s = LocalStrings.current
    var sizeBytes by remember { mutableStateOf<Long?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        sizeBytes = runCatching { loadSize() }.getOrDefault(0L)
    }
    SourcesCard(
        title = s["sources.stream.title"],
        status = if (clearing) s["sources.status.clearing"] else s["sources.status.streamed_audio"],
        statusColor = if (clearing) MuifyColors.Info else MuifyColors.TextSecondary,
        description = s["sources.stream.description"],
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
                text = s["common.clear"],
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
    account: AccountState,
    progress: CloudArchiveProgress,
    connecting: Boolean,
    tokenAccepted: Int,
    onSave: (url: String, token: String, enabled: Boolean) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val s = LocalStrings.current
    var urlInput by remember(state.baseUrl) { mutableStateOf(state.baseUrl) }
    var tokenInput by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    // Clear the typed token once the manager has validated and saved it; never read the saved one.
    LaunchedEffect(tokenAccepted) {
        if (tokenAccepted > 0) tokenInput = ""
    }
    val connected = state.token.isNotBlank()
    val signedIn = account as? AccountState.SignedIn
    val busy = connecting || progress.running
    val status = when {
        connecting -> s["sources.status.connecting"]
        progress.running -> s["sources.status.syncing"]
        connected -> s["sources.status.connected"]
        else -> s["sources.status.not_connected"]
    }
    val statusColor = when {
        connecting || progress.running -> MuifyColors.Info
        connected -> MuifyColors.Green
        else -> MuifyColors.TextSecondary
    }
    SourcesCard(
        title = s["sources.cloud.title"],
        status = status,
        statusColor = statusColor,
        description = s["sources.cloud.description"],
    ) {
        Spacer(Modifier.height(8.dp))
        if (signedIn != null) {
            val email = signedIn.email.ifBlank { signedIn.user.email }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = signedIn.user.effectiveDisplayName.ifBlank {
                            email.ifBlank { s["sources.cloud.account_fallback"] }
                        },
                        style = MuifyType.RowTitle,
                        color = MuifyColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (signedIn.user.effectiveDisplayName.isNotBlank() && email.isNotBlank()) {
                        Text(
                            text = email,
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    text = s[
                        if (signedIn.plan == AccountPlan.MEMBER) "account.plan.member" else "account.plan.free",
                    ],
                    color = if (signedIn.plan == AccountPlan.MEMBER) MuifyColors.Green else MuifyColors.TextSecondary,
                )
                Spacer(Modifier.width(4.dp))
                MuifyTextButton(
                    text = s["sources.cloud.manage"],
                    onClick = onOpenAccount,
                    enabled = !connecting,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = cloudUsageSummary(signedIn, s),
                style = MuifyType.Caption.copy(fontWeight = FontWeight.Medium),
                color = MuifyColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
        } else {
            Text(
                text = s["sources.cloud.signed_out"],
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MuifyColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            MuifyPillButton(
                text = s["sources.cloud.sign_in"],
                onClick = onOpenAccount,
                enabled = !busy,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (connected) {
            val host = state.baseUrl.substringAfter("://").ifBlank { state.baseUrl }
            Text(
                text = buildString {
                    append(s.format("sources.cloud.connected_to", host))
                    if (state.cloudTracksImported > 0) {
                        append(" · ")
                        val countKey = if (state.cloudTracksImported == 1) {
                            "sources.cloud.linked_tracks.one"
                        } else {
                            "sources.cloud.linked_tracks.many"
                        }
                        append(s.format(countKey, formatCount(state.cloudTracksImported.toLong())))
                    }
                },
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.Green,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
        }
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
                    text = s["sources.cloud.toggle_title"],
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s["sources.cloud.toggle_desc"],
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
            MuifyTextButton(
                text = if (progress.running) s["sources.syncing"] else s["sources.sync_now"],
                onClick = onSyncNow,
                enabled = connected && !busy,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(MuifyColors.Divider))
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuifyTextButton(
                text = if (showAdvanced) s["sources.cloud.hide_advanced"] else s["sources.cloud.advanced"],
                onClick = { showAdvanced = !showAdvanced },
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = s["sources.cloud.manual_key"],
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
            )
        }
        if (showAdvanced) {
            Spacer(Modifier.height(6.dp))
            MuifyTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = s["sources.cloud.server_placeholder"],
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(8.dp))
            MuifyTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                placeholder = if (connected) {
                    s["sources.cloud.key_placeholder_saved"]
                } else {
                    s["sources.cloud.key_placeholder"]
                },
                enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(urlInput, tokenInput, state.enabled) }),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MuifyPillButton(
                    text = when {
                        connecting -> s["common.connecting"]
                        connected -> s["common.save"]
                        else -> s["sources.connect"]
                    },
                    onClick = { onSave(urlInput, tokenInput, state.enabled) },
                    enabled = !busy,
                )
                if (connected) {
                    MuifyTextButton(
                        text = s["sources.disconnect"],
                        onClick = onDisconnect,
                        enabled = !connecting,
                        color = MuifyColors.Error,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = s["sources.cloud.key_storage_note"],
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MuifyColors.TextSecondary.copy(alpha = 0.8f),
            )
        } else {
            Spacer(Modifier.height(4.dp))
            Text(
                text = s["sources.cloud.existing_keys_note"],
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MuifyColors.TextSecondary.copy(alpha = 0.8f),
            )
        }
    }
}

private fun cloudUsageSummary(state: AccountState.SignedIn, s: AppStrings): String {
    val usage = state.usage
    return buildString {
        append(s.format("sources.cloud.usage.today", usage.streamsUsed.toString(), usage.downloadsUsed.toString()))
        if (state.plan == AccountPlan.MEMBER || usage.downloadQuotaBytes != null) {
            append(" · ")
            append(s.format("sources.cloud.usage.downloads_data", formatBytes(usage.downloadBytes)))
        }
    }
}

@Composable
private fun CloudProgressBlock(progress: CloudArchiveProgress) {
    val s = LocalStrings.current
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
        text = progress.message.ifBlank { progress.phase.ifBlank { s["sources.cloud.syncing_fallback"] } },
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
    val details = buildList {
        add(
            s.format(
                "sources.cloud.progress.counts",
                s.plural(progress.artistsFetched, "common.count.artist.one", "common.count.artist.many"),
                s.plural(progress.albumsFetched, "common.count.album.one", "common.count.album.many"),
                s.plural(progress.tracksFetched, "common.count.track.one", "common.count.track.many"),
            ),
        )
        if (progress.tracksAdded > 0 || progress.tracksUpdated > 0) {
            add(s.format("sources.cloud.progress.added_updated", progress.tracksAdded, progress.tracksUpdated))
        }
        if (progress.audioTotal > 0) {
            add(s.format("sources.cloud.progress.audio", progress.audioDownloaded, progress.audioTotal))
            if (progress.audioFailed > 0) {
                add(s.plural(progress.audioFailed, "common.count.failure.one", "common.count.failure.many"))
            }
        }
        if (progress.audioBytesTotal > 0L) {
            add(
                s.format(
                    "sources.cloud.progress.bytes",
                    formatBytes(progress.audioBytesDownloaded),
                    formatBytes(progress.audioBytesTotal),
                ),
            )
        }
    }
    Text(
        text = details.joinToString(" · "),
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
    val s = LocalStrings.current
    val summary = lastSummary.trim().ifBlank { progress.message.trim() }
    val relative = relativeTime(lastSyncAt, strings = s).replaceFirstChar { it.lowercaseChar() }
    val statusLine = when {
        summary.isNotEmpty() && relative.isNotBlank() -> s.format("sources.last_sync", relative, summary)
        summary.isNotEmpty() -> summary
        connected -> s["sources.cloud.last_connected_hint"]
        else -> s["sources.cloud.last_not_connected_hint"]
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
    val s = LocalStrings.current
    if (stats.isEmpty) {
        Text(
            text = if (connected) {
                s["sources.cloud.stats.empty_connected"]
            } else {
                s["sources.cloud.stats.empty_disconnected"]
            },
            style = MuifyType.Caption,
            color = MuifyColors.TextSecondary,
        )
        return
    }
    val metadataPercent = stats.metadataPercent.coerceIn(0.0, 100.0)
    val audioPercent = stats.audioPercent
    Text(
        text = (
            if (connected) {
                s["sources.cloud.stats.title"]
            } else {
                s["sources.cloud.stats.title_last_known"]
            }
            ).uppercase(),
        style = MuifyType.Overline.copy(letterSpacing = if (s.isRtl) 0.sp else MuifyType.Overline.letterSpacing),
        color = MuifyColors.TextSecondary,
    )
    Spacer(Modifier.height(10.dp))
    CloudProgressSection(
        label = s["sources.cloud.stats.metadata_progress"],
        percent = metadataPercent,
        detail = s.format(
            "sources.cloud.stats.metadata_detail",
            formatCount(stats.artistsMetadataDone.toLong()),
            formatCount(stats.artistsTotal.toLong()),
        ),
        color = MuifyColors.Info,
    )
    Spacer(Modifier.height(10.dp))
    CloudProgressSection(
        label = s["sources.cloud.stats.audio_progress"],
        percent = audioPercent,
        detail = s.format(
            "sources.cloud.stats.audio_detail",
            formatCount(stats.tracksWithAudio.toLong()),
            formatCount(stats.tracksTotal.toLong()),
        ),
        color = MuifyColors.Green,
    )
    Spacer(Modifier.height(12.dp))
    CloudStatRow(
        label = s["sources.cloud.stats.artists"],
        value = s.format(
            "sources.cloud.stats.artists_value",
            formatCount(stats.artistsTotal.toLong()),
            formatCount(stats.artistsMetadataDone.toLong()),
        ),
    )
    CloudStatRow(label = s["sources.cloud.stats.albums"], value = formatCount(stats.albumsTotal.toLong()))
    CloudStatRow(
        label = s["sources.cloud.stats.tracks"],
        value = s.format(
            "sources.cloud.stats.tracks_value",
            formatCount(stats.tracksTotal.toLong()),
            formatCount(stats.tracksWithAudio.toLong()),
        ),
    )
    CloudStatRow(
        label = s["sources.cloud.stats.audio_queue"],
        value = s.format(
            "sources.cloud.stats.audio_queue_value",
            stats.tracksQueued,
            stats.tracksDownloading,
            stats.tracksNeedsSource,
            stats.tracksFailed,
        ),
    )
    CloudStatRow(
        label = s["sources.cloud.stats.cloud_storage"],
        value = s.format(
            "sources.cloud.stats.cloud_storage_value",
            formatBytes(stats.audioBytes),
            stats.jobsQueued,
            stats.jobsRunning,
            stats.jobsFailed,
        ),
    )
}

@Composable
private fun CloudProgressSection(
    label: String,
    percent: Double,
    detail: String,
    color: Color,
) {
    val s = LocalStrings.current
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
            text = s.format("sources.percent", cloudPercent(percent)),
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
    val s = LocalStrings.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MuifyType.Overline.copy(letterSpacing = if (s.isRtl) 0.sp else 0.8.sp),
            color = color,
            maxLines = 1,
        )
    }
}
