package com.muify.app.ui.screens.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.muify.app.ui.components.IconButton48
import com.muify.app.ui.theme.MuifyColors

/**
 * Opaque backdrop brushes shared by the full-screen Queue and Lyrics overlays.
 *
 * Both overlays sit above Now Playing, so every stop is composited over [MuifyColors.Base]
 * up front (opaque `lerp`) instead of relying on translucent colors that would let the
 * screen underneath bleed through. Compositing over Base gives the same look as a
 * palette color at 90% alpha on a #121212 canvas.
 */
internal object PlayerOverlayBackdrop {

    /** Top-tinted, mostly dark vertical backdrop for the Queue overlay. */
    fun queue(palette: List<Color>): Brush {
        val base = MuifyColors.Base
        val top = palette.getOrNull(0)?.let { lerp(base, it, 0.86f) } ?: base
        val mid = palette.getOrNull(1)?.let { lerp(base, it, 0.50f) } ?: top
        return Brush.verticalGradient(
            0.0f to top,
            0.26f to mid,
            0.62f to lerp(base, top, 0.10f),
            1.0f to base,
        )
    }

    /** Darkened palette backdrop for the Lyrics overlay. */
    fun lyrics(palette: List<Color>): Brush {
        val base = MuifyColors.Base
        val top = palette.getOrNull(0)?.let { lerp(base, it, 0.90f) } ?: base
        val mid = palette.getOrNull(1)?.let { lerp(base, it, 0.62f) } ?: lerp(base, top, 0.60f)
        return Brush.verticalGradient(
            0.0f to top,
            0.36f to mid,
            0.72f to lerp(base, top, 0.18f),
            1.0f to base,
        )
    }
}

/**
 * 56dp overlay header: 48dp collapse button whose glyph sits on the 16dp gutter (matching the
 * Now Playing header directly underneath), centered content, and a matching 48dp spacer on the
 * end so the center stays optically centered.
 */
@Composable
internal fun PlayerOverlayTopBar(
    onClose: () -> Unit,
    closeDescription: String,
    modifier: Modifier = Modifier,
    center: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton48(
            icon = Icons.Rounded.KeyboardArrowDown,
            contentDescription = closeDescription,
            onClick = onClose,
        )
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            content = center,
        )
        Spacer(Modifier.size(48.dp))
    }
}
