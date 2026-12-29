package com.muify.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muify.app.i18n.LocalStrings
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType

/**
 * Non-interactive "Cloud Request" indicator: an empty cloud shown beside a download control
 * while the connected cloud archive does not hold the song or album yet. It disappears as soon
 * as the archive has the audio.
 */
@Composable
internal fun CloudRequestBadge(
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val label = LocalStrings.current["cloud.request"]
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = label }
            .clip(shape)
            .border(1.dp, MuifyColors.WhiteOverlay20, shape)
            .padding(
                horizontal = if (showLabel) 10.dp else 5.dp,
                vertical = if (showLabel) 5.dp else 3.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.CloudQueue,
            contentDescription = null,
            tint = MuifyColors.TextSecondary,
            modifier = Modifier.size(if (showLabel) 16.dp else 15.dp),
        )
        if (showLabel) {
            Text(
                text = label,
                style = MuifyType.Caption.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                ),
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
