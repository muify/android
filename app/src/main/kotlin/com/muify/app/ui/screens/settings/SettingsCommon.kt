package com.muify.app.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.muify.app.enrich.EnrichmentSummary
import com.muify.app.i18n.AppStrings
import com.muify.app.i18n.LocalStrings
import com.muify.app.ui.components.MuifyPillButton
import com.muify.app.ui.components.rtlMirror
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import java.util.Locale

/** Uppercase Spotify-style group label above a cluster of settings rows. */
@Composable
fun SettingsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        style = MuifyType.Overline,
        color = MuifyColors.TextSecondary,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/**
 * Flat settings row: optional leading icon, title + optional subtitle, and either
 * a trailing slot or an automatic chevron when the row is clickable.
 * When both [onClick] and [trailing] are supplied (switches), the trailing control
 * stays interactive and tapping the rest of the row invokes [onClick] as well.
 * Set [trailingBesideTitle] for summary rows whose trailing value should share the
 * title line and leave the full column width for a longer subtitle.
 */
@Composable
fun SettingsRow(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailingBesideTitle: Boolean = false,
) {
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
            .heightIn(min = 56.dp)
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MuifyColors.TextSecondary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            if (trailingBesideTitle) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MuifyType.RowTitle,
                        color = MuifyColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    } else if (onClick != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MuifyColors.TextSecondary,
                            modifier = Modifier
                                .size(20.dp)
                                .rtlMirror(),
                        )
                    }
                }
            } else {
                Text(
                    text = title,
                    style = MuifyType.RowTitle,
                    color = MuifyColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = MuifyColors.TextSecondary,
                    maxLines = if (trailingBesideTitle) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingBesideTitle) {
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            } else if (onClick != null) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MuifyColors.TextSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .rtlMirror(),
                )
            }
        }
    }
}

/** Spotify-green switch matching the Muify dark palette, with a 48dp touch target. */
@Composable
fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 52.dp),
        contentAlignment = Alignment.Center,
    ) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MuifyColors.Black,
                checkedTrackColor = MuifyColors.Green,
                checkedBorderColor = MuifyColors.Green,
                checkedIconColor = MuifyColors.Green,
                uncheckedThumbColor = MuifyColors.TextSecondary,
                uncheckedTrackColor = MuifyColors.SurfaceHigh,
                uncheckedBorderColor = MuifyColors.TextSecondary,
                uncheckedIconColor = MuifyColors.Base,
                disabledCheckedThumbColor = MuifyColors.Black.copy(alpha = 0.5f),
                disabledCheckedTrackColor = MuifyColors.Green.copy(alpha = 0.4f),
                disabledCheckedBorderColor = MuifyColors.Green.copy(alpha = 0.4f),
                disabledCheckedIconColor = MuifyColors.Green.copy(alpha = 0.5f),
                disabledUncheckedThumbColor = MuifyColors.TextDisabled,
                disabledUncheckedTrackColor = MuifyColors.SurfaceHigh,
                disabledUncheckedBorderColor = MuifyColors.TextDisabled,
                disabledUncheckedIconColor = MuifyColors.Base.copy(alpha = 0.5f),
            ),
        )
    }
}

/** Seconds with one decimal for enrichment "Last run" summaries, e.g. "2.4". */
internal fun formatEnrichmentSeconds(ms: Long): String =
    String.format(Locale.US, "%.1f", ms.coerceAtLeast(0L) / 1000.0)

/**
 * Inline summary shared by Settings and Music sources, e.g.
 * "Last run: 8 tracks · 3 albums · 2 artists · 5 images · 2.4s · 1 failure".
 */
internal fun enrichmentSummaryLine(summary: EnrichmentSummary, strings: AppStrings): String = buildList {
    add(strings["settings.enrichment.last_run_prefix"])
    add(strings.plural(summary.tracksEnriched, "common.count.track.one", "common.count.track.many"))
    add(strings.plural(summary.albumsEnriched, "common.count.album.one", "common.count.album.many"))
    add(strings.plural(summary.artistsEnriched, "common.count.artist.one", "common.count.artist.many"))
    add(strings.plural(summary.imagesCached, "settings.enrichment.images.one", "settings.enrichment.images.many"))
    add(strings.format("settings.enrichment.elapsed", formatEnrichmentSeconds(summary.elapsedMs)))
    if (summary.failures.isNotEmpty()) {
        add(strings.plural(summary.failures.size, "common.count.failure.one", "common.count.failure.many"))
    }
}.joinToString(" · ")

/** Subtle raised container used for summary and profile cards on pushed pages. */
@Composable
fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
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
            content = content,
        )
    }
}

/** Pure-text information dialog for licence and attribution details. */
@Composable
fun InfoDialog(
    title: String,
    bodyLines: List<String>,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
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
                    .padding(24.dp),
            ) {
                Text(
                    text = title,
                    style = MuifyType.SheetTitle,
                    color = MuifyColors.TextPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    bodyLines.forEach { line ->
                        Text(
                            text = line,
                            style = MuifyType.BodySmall,
                            color = MuifyColors.TextSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    MuifyPillButton(
                        text = strings["common.close"],
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
