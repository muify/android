package com.muify.app.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.BuildConfig
import com.muify.app.debug.Diagnostics
import com.muify.app.enrich.EnrichmentProgress
import com.muify.app.model.DownloadStatus
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.StorageSummary
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.ScreenTopBar
import com.muify.app.ui.navigation.SETTINGS_SECTION_UPDATES
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.formatBytes
import com.muify.app.update.UpdateInfo
import com.muify.app.update.UpdateState

/** Item index of the "Software updates" header in the LazyColumn below (hero + 3 sections precede it). */
private const val UpdatesHeaderItemIndex = 7

private const val QualitySubtitle =
    "Applies when a source offers multiple qualities; Internet Archive items use their uploaded MP3."

private data class QualityOption(val value: String, val label: String)

private val QualityOptions = listOf(
    QualityOption("normal", "Normal (128 kbps)"),
    QualityOption("high", "High (160 kbps)"),
    QualityOption("very_high", "Very high (320 kbps)"),
)

private fun qualityLabel(value: String): String =
    QualityOptions.firstOrNull { it.value == value }?.label ?: QualityOptions[1].label

private val SampleLicencesBody = listOf(
    "Bundled starter library",
    "“The Run” by Kai Engel — Creative Commons Attribution 3.0 Unported (CC BY 3.0). Source: archive.org/details/KaiEngelTheRun",
    "“Audionautix: Acoustic” by Jason Shaw (Audionautix) — Creative Commons Attribution 3.0 United States (CC BY 3.0 US). Source: archive.org/details/Audionautix_Acoustic-9870",
    "Both releases were re-encoded to 128 kbps MP3 for the offline starter library. Attribution is stored with each track in the app and in assets/licenses/SAMPLE_MUSIC_LICENSES.md.",
    "Tracks downloaded from the Internet Archive keep their own licence metadata, which is supplied by uploaders. Open Track info on any track to see its licence and attribution.",
)

private val OssLicencesBody = listOf(
    "Figtree font — SIL Open Font License 1.1 (Erik Kennedy)",
    "Jetpack Compose, Media3 / ExoPlayer, AndroidX — Apache License 2.0",
    "OkHttp — Apache License 2.0",
    "Coil — Apache License 2.0",
    "kotlinx.coroutines & kotlinx.serialization — Apache License 2.0",
    "libtorrent4j — MIT License (optional torrent support)",
    "Lyrics are provided via lrclib.net; see lrclib.net for its terms.",
)

@Composable
fun SettingsScreen(
    vm: MuifyViewModel,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSources: () -> Unit,
    section: String? = null,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val enrichment by vm.enrichmentProgress.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val settings = library.settings
    val listState = rememberLazyListState()

    // Opened from the bottom update prompt: land directly on the Software updates section.
    LaunchedEffect(section) {
        if (section == SETTINGS_SECTION_UPDATES) {
            listState.scrollToItem(UpdatesHeaderItemIndex)
        }
    }

    var summary by remember { mutableStateOf<StorageSummary?>(null) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showLicencesDialog by remember { mutableStateOf(false) }
    var showOssDialog by remember { mutableStateOf(false) }

    val completedDownloads = downloads.count { it.status == DownloadStatus.COMPLETED }
    // Keyed on track/completion changes rather than every progress tick so storage is not rescanned constantly.
    LaunchedEffect(library.tracks, completedDownloads, importing) {
        summary = vm.storageSummary()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuifyColors.Base),
    ) {
        ScreenTopBar(title = "Settings", onBack = onBack)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "hero") {
                SettingsHeroCard(
                    trackCount = library.tracks.size,
                    summary = summary,
                    updateAvailable = update.available != null,
                )
            }

            // ----- Library ----------------------------------------------------------------
            item(key = "label-library") { SettingsSectionLabel("Library") }
            item(key = "group-library") {
                SettingsGroupCard {
                    val storageSummary = summary
                    val storageSubtitle = if (storageSummary == null) {
                        "Calculating storage…"
                    } else {
                        val tracksLabel = if (storageSummary.downloadedTracks == 1) "track" else "tracks"
                        "${storageSummary.downloadedTracks} $tracksLabel • ${formatBytes(storageSummary.totalBytes)} stored privately on this device"
                    }
                    SettingsRow(
                        icon = Icons.Rounded.Folder,
                        title = "Storage",
                        subtitle = storageSubtitle,
                    )
                    SettingsGroupDivider()
                    val activeCount = downloads.count { it.isActive }
                    val failedCount = downloads.count {
                        it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                    }
                    val downloadSubtitle = when {
                        activeCount > 0 && failedCount > 0 -> "$activeCount active • $failedCount failed"
                        activeCount > 0 -> "$activeCount active"
                        failedCount > 0 -> "No active downloads • $failedCount failed"
                        completedDownloads > 0 -> "No active downloads • $completedDownloads completed"
                        else -> "No active downloads"
                    }
                    SettingsRow(
                        icon = Icons.Rounded.Download,
                        title = "Downloads",
                        subtitle = downloadSubtitle,
                        onClick = onOpenDownloads,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.TravelExplore,
                        title = "Music sources",
                        subtitle = "Internet Archive, local files, direct links",
                        onClick = onOpenSources,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.AddCircle,
                        title = "Add or import music",
                        subtitle = "Files, Spotify export, or a direct link",
                        onClick = { overlays.addMusicOpen = true },
                    )
                }
            }

            // ----- Playback & downloads ---------------------------------------------------
            item(key = "label-playback") { SettingsSectionLabel("Playback & downloads") }
            item(key = "group-playback") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.DownloadDone,
                        title = "Download using Wi-Fi only",
                        subtitle = "Pause downloads on mobile data; tap retry after connecting to Wi-Fi",
                        trailing = {
                            SettingsSwitch(
                                checked = settings.downloadOverWifiOnly,
                                onCheckedChange = { value ->
                                    vm.updateSettings { it.copy(downloadOverWifiOnly = value) }
                                },
                            )
                        },
                        onClick = {
                            vm.updateSettings { s -> s.copy(downloadOverWifiOnly = !s.downloadOverWifiOnly) }
                        },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Download quality",
                        subtitle = QualitySubtitle,
                        trailing = {
                            Text(
                                text = qualityLabel(settings.downloadQuality),
                                style = MuifyType.BodySmall.copy(fontSize = 14.sp),
                                color = MuifyColors.TextSecondary,
                                maxLines = 1,
                            )
                        },
                        onClick = { showQualityDialog = true },
                        trailingBesideTitle = true,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.HighQuality,
                        title = "Lossless audio quality",
                        subtitle = if (settings.losslessAudio) {
                            "On — same-format queues keep native sample rate and bit depth; mixed-format queues automatically use the seamless 48 kHz medley chain."
                        } else {
                            "Off — every queue uses the normalized 48 kHz / 16-bit stereo seamless medley chain."
                        },
                        trailing = {
                            SettingsSwitch(
                                checked = settings.losslessAudio,
                                onCheckedChange = { value ->
                                    vm.updateSettings { it.copy(losslessAudio = value) }
                                },
                            )
                        },
                        onClick = {
                            vm.updateSettings { s -> s.copy(losslessAudio = !s.losslessAudio) }
                        },
                    )
                }
            }

            // ----- Library enrichment -----------------------------------------------------
            item(key = "label-enrichment") { SettingsSectionLabel("Library enrichment") }
            item(key = "group-enrichment") {
                SettingsGroupCard {
                    EnrichmentStatusBlock(
                        progress = enrichment,
                        onCancel = { vm.cancelEnrichment() },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Refresh,
                        title = "Enrich missing metadata",
                        subtitle = "Fill missing artwork, durations and tags across your library",
                        onClick = { vm.enrichLibraryMissing() },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.TravelExplore,
                        title = "Metadata providers",
                        subtitle = "MusicBrainz, Wikipedia, Deezer, iTunes, LRCLIB and more",
                        onClick = onOpenSources,
                    )
                }
            }

            // ----- Software updates -------------------------------------------------------
            item(key = "label-updates") { SettingsSectionLabel("Software updates") }
            item(key = "group-updates") {
                SettingsGroupCard {
                    val busy = update.checking || update.downloading
                    val updateSubtitle = when {
                        update.checking -> "Checking GitHub Releases…"
                        update.downloading -> "Downloading Muify ${update.available?.version.orEmpty()}… ${update.progress ?: 0}%"
                        update.available != null && update.downloaded ->
                            "Muify ${update.available!!.version} is ready to install"
                        update.available != null -> "Muify ${update.available!!.version} is available"
                        update.installNeedsPermission ->
                            "Allow installs from Muify, then tap Install update"
                        update.error != null -> update.error
                        update.upToDate -> "You're on the latest version"
                        else -> "Version ${BuildConfig.VERSION_NAME} • get the latest APK from GitHub Releases"
                    }
                    SettingsRow(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        title = "Check for updates",
                        subtitle = updateSubtitle,
                        trailing = if (busy) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MuifyColors.Green,
                                )
                            }
                        } else {
                            null
                        },
                        onClick = { if (!busy) vm.checkForUpdates() },
                    )
                    val info = update.available
                    if (info != null) {
                        SettingsGroupDivider()
                        UpdateAvailableBlock(
                            info = info,
                            state = update,
                            onDownload = { vm.downloadUpdate() },
                            onInstall = { vm.installUpdate() },
                            onOpenRelease = info.releaseUrl.takeIf { it.isNotBlank() }?.let { url ->
                                {
                                    runCatching { uriHandler.openUri(url) }
                                    Unit
                                }
                            },
                        )
                    }
                }
            }

            // ----- About ------------------------------------------------------------------
            item(key = "label-about") { SettingsSectionLabel("About") }
            item(key = "group-about") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.Info,
                        title = "App version",
                        trailing = {
                            Text(
                                text = BuildConfig.VERSION_NAME,
                                style = MuifyType.BodySmall.copy(fontSize = 14.sp),
                                color = MuifyColors.TextSecondary,
                            )
                        },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.OpenInNew,
                        title = "Source code",
                        subtitle = "github.com/muify/android",
                        onClick = {
                            runCatching { uriHandler.openUri(BuildConfig.SOURCE_URL) }
                        },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Album,
                        title = "Sample music licences",
                        onClick = { showLicencesDialog = true },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Article,
                        title = "Open-source licences",
                        onClick = { showOssDialog = true },
                    )
                }
            }

            // ----- Diagnostics ------------------------------------------------------------
            item(key = "label-diagnostics") { SettingsSectionLabel("Diagnostics") }
            item(key = "group-diagnostics") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.BugReport,
                        title = "Debug logging",
                        subtitle = if (settings.debugLoggingEnabled) {
                            "On — records crash, playback and cloud sync events on this device. No background polling; share the log when needed."
                        } else {
                            "Off — turn on to save local crash, playback and cloud sync logs for troubleshooting. Low battery impact."
                        },
                        trailing = {
                            SettingsSwitch(
                                checked = settings.debugLoggingEnabled,
                                onCheckedChange = { value ->
                                    vm.updateSettings { it.copy(debugLoggingEnabled = value) }
                                },
                            )
                        },
                        onClick = {
                            vm.updateSettings { it.copy(debugLoggingEnabled = !it.debugLoggingEnabled) }
                        },
                    )
                    if (settings.debugLoggingEnabled) {
                        SettingsGroupDivider()
                        SettingsRow(
                            icon = Icons.Rounded.Share,
                            title = "Share debug log",
                            subtitle = "Exports muify-debug.log and the last crash report. Also at Android/data/com.muify.app/files/debug-logs/",
                            onClick = {
                                if (!Diagnostics.shareLog(context)) {
                                    Toast.makeText(context, "Couldn't share the debug log", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }

            item(key = "footer") {
                Text(
                    text = "Muify is a local-first, offline music player. No account, no streaming, no ads, no telemetry. Your library stays on this device. Muify is not affiliated with Spotify.",
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                )
            }
        }
    }

    if (showQualityDialog) {
        QualityDialog(
            selected = settings.downloadQuality,
            onSelect = { value ->
                vm.updateSettings { it.copy(downloadQuality = value) }
                showQualityDialog = false
            },
            onDismiss = { showQualityDialog = false },
        )
    }
    if (showLicencesDialog) {
        InfoDialog(
            title = "Sample music licences",
            bodyLines = SampleLicencesBody,
            onDismiss = { showLicencesDialog = false },
        )
    }
    if (showOssDialog) {
        InfoDialog(
            title = "Open-source licences",
            bodyLines = OssLicencesBody,
            onDismiss = { showOssDialog = false },
        )
    }
}

@Composable
private fun SettingsHeroCard(
    trackCount: Int,
    summary: StorageSummary?,
    updateAvailable: Boolean,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        shape = RoundedCornerShape(16.dp),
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
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(MuifyColors.GreenBright, MuifyColors.GreenPressed),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MuifyColors.Black,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Muify",
                        style = MuifyType.Greeting,
                        color = MuifyColors.TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Private, local-first music",
                        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = MuifyColors.TextSecondary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                HeroBadge(
                    text = if (updateAvailable) "Update" else "v${BuildConfig.VERSION_NAME}",
                    highlighted = updateAvailable,
                )
            }
            Spacer(Modifier.height(14.dp))
            val summaryText = when {
                summary != null -> {
                    val count = if (trackCount == 1) "1 track" else "$trackCount tracks"
                    "$count • ${formatBytes(summary.totalBytes)} on this device"
                }
                trackCount > 0 -> if (trackCount == 1) "1 track on this device" else "$trackCount tracks on this device"
                else -> "Your library is empty — add music to get started"
            }
            Text(
                text = summaryText,
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                color = MuifyColors.TextSecondary,
            )
            if (updateAvailable) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "A new version is available — see Software updates below.",
                    style = MuifyType.Caption,
                    color = MuifyColors.Green,
                )
            }
        }
    }
}

@Composable
private fun HeroBadge(text: String, highlighted: Boolean) {
    val color = if (highlighted) MuifyColors.Green else MuifyColors.TextSecondary
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            style = MuifyType.Overline.copy(letterSpacing = 0.6.sp),
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = MuifyColors.Elevated,
        contentColor = MuifyColors.TextPrimary,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun SettingsGroupDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 16.dp)
            .height(1.dp)
            .background(MuifyColors.WhiteOverlay12),
    )
}

@Composable
private fun EnrichmentStatusBlock(
    progress: EnrichmentProgress,
    onCancel: () -> Unit,
) {
    val running = progress.running
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = if (running) MuifyColors.Green else MuifyColors.TextSecondary,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Library enrichment",
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            if (running) {
                val phase = progress.phase.ifBlank { "Enriching library" }
                Text(
                    text = phase,
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (progress.currentLabel.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = progress.currentLabel,
                        style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = MuifyColors.TextPrimary,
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
                        modifier = Modifier.weight(1f),
                    )
                    MuifyTextButton(text = "Cancel", onClick = onCancel)
                }
            } else {
                Text(
                    text = "Covers, durations, genres, bios and discographies from public sources",
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                )
                val summary = progress.summary
                if (summary != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = enrichmentSummaryLine(summary),
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                    )
                    if (summary.note.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = summary.note,
                            style = MuifyType.Caption,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableBlock(
    info: UpdateInfo,
    state: UpdateState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenRelease: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MuifyColors.GreenTint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = MuifyColors.Green,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info.title,
                    style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val meta = buildString {
                    append("Version ${info.version}")
                    if (info.apkSizeBytes > 0L) append(" • ${formatBytes(info.apkSizeBytes)}")
                    append(" • GitHub Releases")
                }
                Text(
                    text = meta,
                    style = MuifyType.Caption,
                    color = MuifyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.downloaded) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Downloaded",
                    tint = MuifyColors.Green,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = info.notes,
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = MuifyColors.TextSecondary,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.downloading) {
            Spacer(Modifier.height(10.dp))
            val percent = state.progress ?: 0
            LinearProgressIndicator(
                progress = { (percent.coerceIn(0, 100)) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MuifyColors.Green,
                trackColor = MuifyColors.WhiteOverlay12,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Downloading update… $percent%",
                style = MuifyType.Caption,
                color = MuifyColors.TextSecondary,
            )
        }
        val errorText = state.error
        if (!errorText.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorText,
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.Error,
            )
        }
        if (state.installNeedsPermission) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Android asks you to allow installs from Muify once. Enable it in the system screen, come back and tap Install update.",
                style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.Warning,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MuifyPillButton(
                text = when {
                    state.downloading -> "Downloading…"
                    state.downloaded -> "Install update"
                    else -> "Download update"
                },
                onClick = { if (state.downloaded) onInstall() else onDownload() },
                enabled = !state.downloading,
            )
            if (onOpenRelease != null) {
                MuifyTextButton(
                    text = "Release notes",
                    onClick = onOpenRelease,
                )
            }
        }
    }
}

@Composable
private fun QualityDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MuifyColors.Surface,
            contentColor = MuifyColors.TextPrimary,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 20.dp),
            ) {
                Text(
                    text = "Download quality",
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Applies when a source offers multiple qualities. Internet Archive items use their uploaded MP3.",
                    style = MuifyType.BodySmall,
                    color = MuifyColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .selectableGroup(),
                ) {
                    QualityOptions.forEach { option ->
                        val isSelected = option.value == selected
                        val interactionSource = remember { MutableInteractionSource() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(
                                    selected = isSelected,
                                    interactionSource = interactionSource,
                                    indication = ripple(color = Color.White),
                                    role = Role.RadioButton,
                                    onClick = { onSelect(option.value) },
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Rounded.RadioButtonChecked
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = null,
                                tint = if (isSelected) MuifyColors.Green else MuifyColors.TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = option.label,
                                style = MuifyType.RowTitle,
                                color = MuifyColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    MuifyPillButton(
                        text = "Close",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
