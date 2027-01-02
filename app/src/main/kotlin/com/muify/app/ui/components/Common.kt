package com.muify.app.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.muify.app.i18n.LocalStrings
import com.muify.app.ui.LocalOpenSearch
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.sin

/** Mirrors a directional glyph (chevrons, skip controls) horizontally when the UI is RTL. */
@Composable
fun Modifier.rtlMirror(): Modifier {
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return if (rtl) graphicsLayer { scaleX = -1f } else this
}

@Composable
fun ScreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val strings = LocalStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton48(
            icon = Icons.AutoMirrored.Rounded.ArrowBackIos,
            contentDescription = strings["common.back"],
            onClick = onBack,
            iconSize = 20.dp,
        )
        Text(
            text = title,
            style = MuifyType.RowTitle.copy(fontWeight = FontWeight.Bold),
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 8.dp)
                .semantics { heading() },
        )
        val openSearch = LocalOpenSearch.current
        if (openSearch != null) {
            IconButton48(
                icon = Icons.Rounded.Search,
                contentDescription = strings["common.search"],
                onClick = { openSearch(null) },
                iconSize = 22.dp,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    leadingIcon: ImageVector? = null,
) {
    val hasAction = actionLabel != null && onAction != null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = if (hasAction) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MuifyColors.TextPrimary,
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(18.dp),
            )
        }
        Text(
            text = title,
            style = MuifyType.SectionTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
                .semantics { heading() },
        )
        val actionText = actionLabel
        val actionClick = onAction
        if (actionText != null && actionClick != null) {
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = actionClick,
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionText,
                    style = MuifyType.Button.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                    ),
                    color = if (pressed) MuifyColors.TextPrimary else MuifyColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.60f),
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MuifyType.SheetTitle,
            color = MuifyColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MuifyType.BodySmall,
                color = MuifyColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (primaryLabel != null && onPrimary != null) {
            Spacer(Modifier.height(24.dp))
            MuifyPillButton(
                text = primaryLabel,
                onClick = onPrimary,
                filled = true,
            )
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(8.dp))
            MuifyTextButton(
                text = secondaryLabel,
                onClick = onSecondary,
            )
        }
    }
}

@Composable
fun ExplicitBadge(modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    Box(
        modifier = modifier
            .size(14.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MuifyColors.TextSecondary)
            .clearAndSetSemantics { this.contentDescription = strings["common.explicit"] },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "E",
            color = MuifyColors.Black,
            style = MuifyType.Overline.copy(
                fontSize = 9.sp,
                lineHeight = 10.sp,
                letterSpacing = 0.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
    }
}

/**
 * True when decorative looping animations (such as [EqualizerBars]) are visible and allowed to run.
 * Provided as `false` for content completely covered by a full-screen overlay.
 */
val LocalAnimationsEnabled = compositionLocalOf { true }

private val EqualizerStaticHeights = floatArrayOf(0.45f, 0.88f, 0.60f, 0.78f, 0.52f, 0.92f, 0.66f, 0.82f)

/** 4 fps aligns with the 250ms playback ticker and avoids driving extra display frames while browsing. */
private const val EQUALIZER_FRAME_MS = 250L

@Composable
fun EqualizerBars(
    playing: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = MuifyColors.Green,
    barCount: Int = 3,
) {
    val count = barCount.coerceIn(1, 8)
    val phase = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val animationsEnabled = LocalAnimationsEnabled.current
    val active = playing && animationsEnabled
    // The equalizer is tiny; an infinite Compose transition would keep the whole window producing
    // 60fps frames even when nothing else animates, and would keep running while backgrounded.
    // Update a plain phase state at 4fps only while started and uncovered, read inside the draw lambda.
    LaunchedEffect(active, lifecycleOwner) {
        if (!active) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val startedAt = SystemClock.elapsedRealtime()
            while (isActive) {
                phase.floatValue = ((SystemClock.elapsedRealtime() - startedAt) % 1000L) / 1000f
                delay(EQUALIZER_FRAME_MS)
            }
        }
    }
    val minWidth = 3.dp * count.toFloat() + 2.dp * (count - 1).toFloat()
    Canvas(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = 12.dp)
            // Own render layer so ticks only re-record this tiny glyph, not the row/list layer.
            .graphicsLayer {},
    ) {
        val barWidth = 3.dp.toPx()
        val gap = 2.dp.toPx()
        val totalWidth = barWidth * count + gap * (count - 1)
        val startX = (size.width - totalWidth) / 2f
        val maxHeight = size.height.coerceAtLeast(barWidth)
        val currentPhase = if (active) phase.floatValue else null
        for (i in 0 until count) {
            val fraction = if (currentPhase != null) {
                val p = (currentPhase + i * 0.29f) % 1f
                val wave = (sin(p * 2f * PI).toFloat() + 1f) * 0.5f
                0.26f + 0.74f * wave
            } else {
                EqualizerStaticHeights[i % EqualizerStaticHeights.size]
            }
            val barHeight = (maxHeight * fraction).coerceAtLeast(barWidth)
            val left = startX + i * (barWidth + gap)
            drawRoundRect(
                color = tint,
                topLeft = Offset(left, size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MuifySheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = MuifyColors.Surface,
        contentColor = MuifyColors.TextPrimary,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.70f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 32.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.30f)),
                )
            }
        },
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            content()
        }
    }
}

@Composable
fun SheetHeader(
    title: String?,
    onClose: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 24.dp,
                top = 24.dp,
                end = if (onClose != null) 8.dp else 24.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MuifyType.SheetTitle,
                color = MuifyColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (onClose != null) {
            IconButton48(
                icon = Icons.Rounded.Close,
                contentDescription = LocalStrings.current["common.close"],
                onClick = onClose,
                iconSize = 22.dp,
            )
        }
    }
}

@Composable
fun SheetRow(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val contentColor = if (destructive) MuifyColors.Error else MuifyColors.TextPrimary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MuifyType.RowTitle,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MuifyType.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = if (destructive) MuifyColors.Error.copy(alpha = 0.85f) else MuifyColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun MuifyDivider(modifier: Modifier = Modifier) {
    // White 12% reads correctly on both Base (#121212) and sheet Surface (#2A2A2A).
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MuifyColors.WhiteOverlay12),
    )
}

@Composable
fun MuifySnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp),
    ) { data ->
        MuifySnackbar(data)
    }
}

@Composable
private fun MuifySnackbar(data: SnackbarData) {
    val visuals = data.visuals
    val actionLabel = visuals.actionLabel
    val shape = RoundedCornerShape(8.dp)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .background(MuifyColors.Surface)
            .border(width = 1.dp, color = MuifyColors.WhiteOverlay12, shape = shape)
            .padding(
                start = 16.dp,
                end = if (actionLabel != null) 8.dp else 16.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = visuals.message,
                style = MuifyType.BodySmall,
                color = MuifyColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
            )
            if (actionLabel != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .widthIn(min = 48.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(color = MuifyColors.Green),
                            role = Role.Button,
                            onClick = { data.performAction() },
                        )
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = actionLabel,
                        style = MuifyType.Button,
                        color = MuifyColors.Green,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
