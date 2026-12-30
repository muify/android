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
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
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
import com.muify.app.cloud.AccountPlan
import com.muify.app.cloud.AccountState
import com.muify.app.debug.Diagnostics
import com.muify.app.enrich.EnrichmentProgress
import com.muify.app.i18n.AppLanguage
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.model.DownloadStatus
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.StorageSummary
import com.muify.app.ui.components.MuifyBrandMark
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

private val QualityValues = listOf("normal", "high", "very_high")

/** Localized label for a persisted quality value; unknown values fall back to "high". */
private fun qualityLabel(value: String, strings: AppStrings): String = when (value) {
    "normal" -> strings["settings.quality.option_normal"]
    "very_high" -> strings["settings.quality.option_very_high"]
    else -> strings["settings.quality.option_high"]
}

private fun qualityOptions(strings: AppStrings): List<Pair<String, String>> =
    QualityValues.map { it to qualityLabel(it, strings) }

private fun sampleLicencesBody(strings: AppStrings): List<String> = listOf(
    strings["settings.sample_licences.line_1"],
    strings["settings.sample_licences.line_2"],
    strings["settings.sample_licences.line_3"],
    strings["settings.sample_licences.line_4"],
    strings["settings.sample_licences.line_5"],
)

private fun ossLicencesBody(strings: AppStrings): List<String> = listOf(
    strings["settings.oss_licences.line_1"],
    strings["settings.oss_licences.line_1b"],
    strings["settings.oss_licences.line_2"],
    strings["settings.oss_licences.line_3"],
    strings["settings.oss_licences.line_4"],
    strings["settings.oss_licences.line_5"],
    strings["settings.oss_licences.line_6"],
    strings["settings.oss_licences.line_7"],
)

@Composable
fun SettingsScreen(
    vm: MuifyViewModel,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSources: () -> Unit,
    section: String? = null,
    onOpenAccount: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val accountState by vm.accountState.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val enrichment by vm.enrichmentProgress.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val s = LocalStrings.current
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
    var showLanguageDialog by remember { mutableStateOf(false) }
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
        ScreenTopBar(title = s["common.settings"], onBack = onBack)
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

            // ----- Account ----------------------------------------------------------------
            item(key = "label-account") { SettingsSectionLabel(s["settings.section.account"]) }
            item(key = "group-account") {
                SettingsGroupCard {
                    val title = s["settings.account.title"]
                    val subtitle = when (val state = accountState) {
                        is AccountState.SignedIn -> {
                            val username = state.username.ifBlank { state.user.username }.trim()
                            val email = state.email.ifBlank { state.user.email }.trim()
                            val identity = if (username.isNotBlank()) "@$username" else email
                            val planLabel = s[
                                if (state.plan == AccountPlan.MEMBER) "account.plan.member" else "account.plan.free",
                            ]
                            s.format(
                                "settings.account.signed_in_subtitle",
                                identity.ifBlank { s["settings.account.signed_in"] },
                                planLabel,
                            )
                        }
                        AccountState.Loading -> s["settings.account.checking_session"]
                        AccountState.SessionExpired -> s["settings.account.session_expired"]
                        is AccountState.Error -> s["settings.account.sign_in_cloud"]
                        AccountState.SignedOut -> s["settings.account.sign_in_or_create"]
                        else -> s["settings.account.sign_in_or_create"]
                    }
                    SettingsRow(
                        icon = Icons.Rounded.Person,
                        title = title,
                        subtitle = subtitle,
                        onClick = onOpenAccount,
                    )
                }
            }

            // ----- Preferences ------------------------------------------------------------
            item(key = "label-preferences") { SettingsSectionLabel(s["settings.section.preferences"]) }
            item(key = "group-preferences") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.Language,
                        title = s["settings.language_title"],
                        subtitle = AppLanguage.displayName(settings.language),
                        onClick = { showLanguageDialog = true },
                    )
                }
            }

            // ----- Library ----------------------------------------------------------------
            item(key = "label-library") { SettingsSectionLabel(s["settings.section.library"]) }
            item(key = "group-library") {
                SettingsGroupCard {
                    val storageSummary = summary
                    val storageSubtitle = if (storageSummary == null) {
                        s["settings.storage.calculating"]
                    } else {
                        s.plural(
                            storageSummary.downloadedTracks,
                            "settings.storage.subtitle.one",
                            "settings.storage.subtitle.many",
                            formatBytes(storageSummary.totalBytes),
                        )
                    }
                    SettingsRow(
                        icon = Icons.Rounded.Folder,
                        title = s["settings.storage.title"],
                        subtitle = storageSubtitle,
                    )
                    SettingsGroupDivider()
                    val activeCount = downloads.count { it.isActive }
                    val failedCount = downloads.count {
                        it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                    }
                    val downloadSubtitle = when {
                        activeCount > 0 && failedCount > 0 ->
                            s.format("settings.downloads_summary.active_and_failed", activeCount, failedCount)
                        activeCount > 0 -> s.format("settings.downloads_summary.active", activeCount)
                        failedCount > 0 ->
                            s.format("settings.downloads_summary.none_active_failed", failedCount)
                        completedDownloads > 0 ->
                            s.format("settings.downloads_summary.none_active_completed", completedDownloads)
                        else -> s["settings.downloads_summary.none_active"]
                    }
                    SettingsRow(
                        icon = Icons.Rounded.Download,
                        title = s["downloads.title"],
                        subtitle = downloadSubtitle,
                        onClick = onOpenDownloads,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.TravelExplore,
                        title = s["settings.music_sources.title"],
                        subtitle = s["settings.music_sources.subtitle"],
                        onClick = onOpenSources,
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.AddCircle,
                        title = s["settings.add_music.title"],
                        subtitle = s["settings.add_music.subtitle"],
                        onClick = { overlays.addMusicOpen = true },
                    )
                }
            }

            // ----- Playback & downloads ---------------------------------------------------
            item(key = "label-playback") { SettingsSectionLabel(s["settings.section.playback"]) }
            item(key = "group-playback") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.DownloadDone,
                        title = s["settings.wifi_only.title"],
                        subtitle = s["settings.wifi_only.subtitle"],
                        trailing = {
                            SettingsSwitch(
                                checked = settings.downloadOverWifiOnly,
                                onCheckedChange = { value ->
                                    vm.updateSettings { it.copy(downloadOverWifiOnly = value) }
                                },
                            )
                        },
                        onClick = {
                            vm.updateSettings { current -> current.copy(downloadOverWifiOnly = !current.downloadOverWifiOnly) }
                        },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = s["settings.quality.title"],
                        subtitle = s["settings.quality.row_subtitle"],
                        trailing = {
                            Text(
                                text = qualityLabel(settings.downloadQuality, s),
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
                        title = s["settings.lossless.title"],
                        subtitle = if (settings.losslessAudio) {
                            s["settings.lossless.on"]
                        } else {
                            s["settings.lossless.off"]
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
                            vm.updateSettings { current -> current.copy(losslessAudio = !current.losslessAudio) }
                        },
                    )
                }
            }

            // ----- Library enrichment -----------------------------------------------------
            item(key = "label-enrichment") { SettingsSectionLabel(s["settings.section.enrichment"]) }
            item(key = "group-enrichment") {
                SettingsGroupCard {
                    EnrichmentStatusBlock(
                        progress = enrichment,
                        onCancel = { vm.cancelEnrichment() },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Refresh,
                        title = s["settings.enrich_missing.title"],
                        subtitle = s["settings.enrich_missing.subtitle"],
                        onClick = { vm.enrichLibraryMissing() },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.TravelExplore,
                        title = s["settings.metadata_providers.title"],
                        subtitle = s["settings.metadata_providers.subtitle"],
                        onClick = onOpenSources,
                    )
                }
            }

            // ----- Software updates -------------------------------------------------------
            item(key = "label-updates") { SettingsSectionLabel(s["settings.section.updates"]) }
            item(key = "group-updates") {
                SettingsGroupCard {
                    val busy = update.checking || update.downloading
                    val updateSubtitle = when {
                        update.checking -> s["settings.update.checking"]
                        update.downloading -> s.format(
                            "settings.update.downloading",
                            update.available?.version.orEmpty(),
                            update.progress ?: 0,
                        )
                        update.available != null && update.downloaded ->
                            s.format("settings.update.ready", update.available!!.version)
                        update.available != null ->
                            s.format("settings.update.available", update.available!!.version)
                        update.installNeedsPermission ->
                            s["settings.update.needs_permission_summary"]
                        update.error != null -> update.error
                        update.upToDate -> s["settings.update.up_to_date"]
                        else -> s.format("settings.update.current_version", BuildConfig.VERSION_NAME)
                    }
                    SettingsRow(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        title = s["settings.update.check_title"],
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
            item(key = "label-about") { SettingsSectionLabel(s["settings.section.about"]) }
            item(key = "group-about") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.Info,
                        title = s["settings.about.app_version"],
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
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        title = s["settings.about.source_code"],
                        subtitle = "github.com/muify/android",
                        onClick = {
                            runCatching { uriHandler.openUri(BuildConfig.SOURCE_URL) }
                        },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.Rounded.Album,
                        title = s["settings.about.sample_licences"],
                        onClick = { showLicencesDialog = true },
                    )
                    SettingsGroupDivider()
                    SettingsRow(
                        icon = Icons.AutoMirrored.Rounded.Article,
                        title = s["settings.about.oss_licences"],
                        onClick = { showOssDialog = true },
                    )
                }
            }

            // ----- Diagnostics ------------------------------------------------------------
            item(key = "label-diagnostics") { SettingsSectionLabel(s["settings.section.diagnostics"]) }
            item(key = "group-diagnostics") {
                SettingsGroupCard {
                    SettingsRow(
                        icon = Icons.Rounded.BugReport,
                        title = s["settings.debug_logging.title"],
                        subtitle = if (settings.debugLoggingEnabled) {
                            s["settings.debug_logging.on"]
                        } else {
                            s["settings.debug_logging.off"]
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
                            title = s["settings.share_debug_log.title"],
                            subtitle = s["settings.share_debug_log.subtitle"],
                            onClick = {
                                if (!Diagnostics.shareLog(context)) {
                                    Toast.makeText(
                                        context,
                                        s["settings.share_debug_log.failed"],
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                }
            }

            item(key = "footer") {
                Text(
                    text = s["settings.footer"],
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
    if (showLanguageDialog) {
        LanguageDialog(
            selected = settings.language,
            onSelect = { value ->
                vm.updateSettings { it.copy(language = AppLanguage.normalize(value)) }
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }
    if (showLicencesDialog) {
        InfoDialog(
            title = s["settings.about.sample_licences"],
            bodyLines = sampleLicencesBody(s),
            onDismiss = { showLicencesDialog = false },
        )
    }
    if (showOssDialog) {
        InfoDialog(
            title = s["settings.about.oss_licences"],
            bodyLines = ossLicencesBody(s),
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
    val s = LocalStrings.current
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
                    MuifyBrandMark(size = 30.dp)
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
                        text = s["settings.hero.tagline"],
                        style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                        color = MuifyColors.TextSecondary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                HeroBadge(
                    text = if (updateAvailable) s["settings.hero.update_badge"] else "v${BuildConfig.VERSION_NAME}",
                    highlighted = updateAvailable,
                )
            }
            Spacer(Modifier.height(14.dp))
            val summaryText = when {
                summary != null -> {
                    val count = s.plural(trackCount, "common.count.track.one", "common.count.track.many")
                    s.format("settings.hero.summary_with_storage", count, formatBytes(summary.totalBytes))
                }
                trackCount > 0 -> s.plural(
                    trackCount,
                    "settings.hero.tracks_on_device.one",
                    "settings.hero.tracks_on_device.many",
                )
                else -> s["settings.hero.empty"]
            }
            Text(
                text = summaryText,
                style = MuifyType.Caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                color = MuifyColors.TextSecondary,
            )
            if (updateAvailable) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s["settings.hero.update_available"],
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
    val s = LocalStrings.current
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
                text = s["settings.enrichment.title"],
                style = MuifyType.RowTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            if (running) {
                val phase = progress.phase.ifBlank { s["settings.enrichment.phase_fallback"] }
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
                            s.format("settings.enrichment.processed", progress.processed)
                        },
                        style = MuifyType.Caption,
                        color = MuifyColors.TextSecondary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    MuifyTextButton(text = s["common.cancel"], onClick = onCancel)
                }
            } else {
                Text(
                    text = s["settings.enrichment.description"],
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                )
                val summary = progress.summary
                if (summary != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = enrichmentSummaryLine(summary, s),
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
    val s = LocalStrings.current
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
                    append(s.format("settings.update.version_label", info.version))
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
                    contentDescription = s["common.downloaded"],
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
                text = s.format("settings.update.downloading_update", percent),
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
                text = s["settings.update.install_permission_help"],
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
                    state.downloading -> s["common.downloading"]
                    state.downloaded -> s["settings.update.install_button"]
                    else -> s["settings.update.download_button"]
                },
                onClick = { if (state.downloaded) onInstall() else onDownload() },
                enabled = !state.downloading,
            )
            if (onOpenRelease != null) {
                MuifyTextButton(
                    text = s["settings.update.release_notes"],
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
    val s = LocalStrings.current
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
                    text = s["settings.quality.title"],
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s["settings.quality.dialog_subtitle"],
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
                    qualityOptions(s).forEach { (value, label) ->
                        val isSelected = value == selected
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
                                    onClick = { onSelect(value) },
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
                                text = label,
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
                        text = s["common.close"],
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

/**
 * Language picker mirroring [QualityDialog]. Options show each language's native name so a
 * Persian-only reader can still find English and vice versa; selecting applies immediately.
 */
@Composable
private fun LanguageDialog(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val current = AppLanguage.normalize(selected)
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
                    text = s["settings.language_title"],
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s["settings.language_subtitle"],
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
                    AppLanguage.supported.forEach { code ->
                        val isSelected = code == current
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
                                    onClick = { onSelect(code) },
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
                                text = AppLanguage.displayName(code),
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
                        text = s["common.close"],
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
