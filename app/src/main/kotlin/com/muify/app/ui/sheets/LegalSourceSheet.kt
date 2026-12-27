package com.muify.app.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.muify.app.download.LegalSourceMatch
import com.muify.app.download.SourceSearchState
import com.muify.app.model.Track
import com.muify.app.model.UNKNOWN_ALBUM
import com.muify.app.search.MatchVerdict
import com.muify.app.search.TrackMatchResult
import com.muify.app.ui.LocalOverlays
import com.muify.app.ui.MuifyViewModel
import com.muify.app.ui.components.CoverArt
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.MuifySheet
import com.muify.app.ui.components.MuifyTextButton
import com.muify.app.ui.components.SheetHeader
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlin.math.roundToInt

/**
 * Finds a downloadable copy of [trackId] in Muify's licensed sources (Internet Archive CC/PD
 * netlabels) and pins it only when title, primary artist, album, duration, year and version
 * identity agree — or an ISRC/MBID proves the exact recording. Candidates that are not exact
 * enough are shown for transparency but can never be downloaded or auto-pinned.
 */
@Composable
fun LegalSourceSheet(
    trackId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
) {
    val library by vm.library.collectAsStateWithLifecycle()
    val search by vm.sourceSearch.collectAsStateWithLifecycle()
    val track = library.track(trackId)
    if (track == null) {
        LaunchedEffect(trackId) { onDismiss() }
        return
    }
    LaunchedEffect(trackId) { vm.findLegalSources(trackId) }

    val state = if (search.trackId == trackId) {
        search
    } else {
        SourceSearchState(trackId = trackId, searching = true)
    }
    val searching = state.searching ||
        (state.error == null && state.searchedAt == 0L && state.matches.isEmpty())

    MuifySheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            SheetHeader(title = "Find exact licensed source", onClose = onDismiss)
            TrackSummaryCard(track)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Muify matches title, primary artist, album, duration, year and version tags against licensed sources only. Remixes, live, acoustic, demo, covers and remaster mismatches are rejected. Nothing from unofficial bots or streaming rippers is searched.",
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(10.dp))

            when {
                searching -> SearchingBlock(track)
                !state.error.isNullOrBlank() -> SearchErrorBlock(
                    message = state.error.orEmpty(),
                    onRetry = { vm.findLegalSources(trackId) },
                )
                state.matches.isEmpty() -> NoMatchBlock(onDismiss = onDismiss)
                else -> MatchesBlock(
                    matches = state.matches,
                    trackId = trackId,
                    vm = vm,
                    onDismiss = onDismiss,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "Only downloads from licensed sources. Commercial recordings may have no legal match; Muify never fills that gap from unofficial sources.",
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun TrackSummaryCard(track: Track) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(
            coverUrl = track.coverUrl,
            localPath = track.localCoverPath,
            contentDescription = track.albumTitle.ifBlank { track.title },
            modifier = Modifier.size(48.dp),
            cornerRadius = 6.dp,
            seed = track.albumId ?: track.id,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MuifyType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = track.artistLine,
                style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${track.albumTitle.ifBlank { UNKNOWN_ALBUM }} • ${track.durationLabel}",
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchingBlock(track: Track) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(
            color = MuifyColors.Green,
            strokeWidth = 3.dp,
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Comparing metadata on licensed sources…",
            style = MuifyType.BodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            color = MuifyColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "“${track.title}” by ${track.artistLine}",
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
            color = MuifyColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchErrorBlock(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = "Couldn't search licensed sources",
            style = MuifyType.SheetTitle.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
            color = MuifyColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = MuifyColors.Error,
        )
        Spacer(Modifier.height(12.dp))
        MuifyTextButton(text = "Try again", onClick = onRetry)
    }
}

@Composable
private fun NoMatchBlock(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = "No licensed exact match found",
            style = MuifyType.SheetTitle.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
            color = MuifyColors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "The Creative Commons / public-domain catalogues Muify can legally download from don't contain a version that matches this recording closely enough. All songs stay visible in your playlists; you can still attach audio from a file or link you own.",
            style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
            color = MuifyColors.TextSecondary,
        )
        Spacer(Modifier.height(16.dp))
        MuifyPillButton(text = "Close", onClick = onDismiss)
    }
}

@Composable
private fun MatchesBlock(
    matches: List<LegalSourceMatch>,
    trackId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
) {
    val pinned = matches.filter { it.pinAllowed }
    val possible = matches.filterNot { it.pinAllowed }
    val mixed = pinned.isNotEmpty() && possible.isNotEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (mixed) {
            SectionLabel("Exact matches")
            pinned.forEach { match -> LegalMatchCard(match, trackId, vm, onDismiss) }
            SectionLabel("Possible matches — not pinned")
            possible.forEach { match -> LegalMatchCard(match, trackId, vm, onDismiss) }
        } else {
            val ordered = if (pinned.isNotEmpty()) pinned + possible else matches
            ordered.forEach { match -> LegalMatchCard(match, trackId, vm, onDismiss) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MuifyType.Overline.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.8.sp),
        color = MuifyColors.TextSecondary,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun LegalMatchCard(
    match: LegalSourceMatch,
    trackId: String,
    vm: MuifyViewModel,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val overlays = LocalOverlays.current
    var torrentStarting by remember(match.itemIdentifier, archiveTrackKey(match)) { mutableStateOf(false) }
    val result = match.match
    val archiveTrack = match.archiveTrack
    val percent = matchPercent(result)
    val pageUrl = match.itemPageUrl.takeIf {
        it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MuifyColors.Elevated)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MatchStatusPill(result)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$percent% match",
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            CoverArt(
                coverUrl = archiveTrack.coverUrl,
                localPath = null,
                contentDescription = archiveTrack.title,
                modifier = Modifier.size(48.dp),
                cornerRadius = 6.dp,
                seed = archiveTrack.albumId ?: archiveTrack.id,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = archiveTrack.title,
                    style = MuifyType.BodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val artistAlbum = listOf(
                    archiveTrack.artistLine,
                    archiveTrack.albumTitle.ifBlank { match.itemTitle },
                ).filter { it.isNotBlank() }.joinToString(" • ")
                Text(
                    text = artistAlbum,
                    style = MuifyType.BodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                val meta = buildList {
                    add(archiveTrack.durationLabel)
                    add("Internet Archive")
                    match.itemLicenseLabel.takeIf { it.isNotBlank() }?.let(::add)
                }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (result.reasons.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = result.reasons.joinToString(" · "),
                style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = MuifyColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (pageUrl != null) {
            Spacer(Modifier.height(2.dp))
            MuifyTextButton(
                text = "View source page",
                onClick = { runCatching { uriHandler.openUri(pageUrl) } },
            )
        }
        Spacer(Modifier.height(4.dp))
        if (match.pinAllowed) {
            MuifyPillButton(
                text = "Download exact match",
                onClick = {
                    vm.downloadLegalMatch(trackId, match)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = Icons.Rounded.Download,
            )
            Spacer(Modifier.height(4.dp))
            MuifyPillButton(
                text = if (torrentStarting) "Fetching item torrent…" else "Download via Internet Archive torrent",
                onClick = {
                    if (!torrentStarting) {
                        torrentStarting = true
                        vm.downloadLegalMatchAsTorrent(
                            trackId = trackId,
                            match = match,
                            onStarted = {
                                torrentStarting = false
                                onDismiss()
                                overlays.openTorrents()
                            },
                            onFailed = { torrentStarting = false },
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                filled = false,
                enabled = !torrentStarting,
                leadingIcon = Icons.Rounded.Download,
            )
            Text(
                text = "Downloads the exact matched file from the archive item's published .torrent instead of direct HTTP. Only that audio file is selected.",
                style = MuifyType.Caption.copy(fontSize = 11.sp, lineHeight = 15.sp),
                color = MuifyColors.TextSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            NotPinnedNotice()
        }
    }
}

@Composable
private fun MatchStatusPill(result: TrackMatchResult) {
    val (label, tint) = when {
        !result.pinAllowed -> "POSSIBLE — NOT PINNED" to MuifyColors.Warning
        result.verdict == MatchVerdict.EXACT -> "EXACT MATCH" to MuifyColors.Green
        result.verdict == MatchVerdict.STRONG -> "STRONG MATCH" to MuifyColors.Green
        else -> "STRONG MATCH" to MuifyColors.Green
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MuifyType.Overline.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.5.sp),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun NotPinnedNotice() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(MuifyColors.Warning.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Not pinned — metadata isn't exact enough.",
            style = MuifyType.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = MuifyColors.Warning,
            textAlign = TextAlign.Center,
        )
    }
}

private fun archiveTrackKey(match: LegalSourceMatch): String =
    match.archiveTrack.downloadUrl ?: match.archiveTrack.id

private fun matchPercent(result: TrackMatchResult): Int {
    val confidence = result.confidence.coerceIn(0f, 1f)
    if (confidence > 0f) return (confidence * 100f).roundToInt().coerceIn(0, 100)
    return result.score.coerceIn(0, 100)
}
