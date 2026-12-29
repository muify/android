package com.muify.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muify.app.i18n.LocalStrings
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickAccessTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    artwork: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interactionSource, pressedScale = 0.98f, label = "quickAccessPress")
    val shape = RoundedCornerShape(4.dp)
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onLongClick = onLongClick,
            onClick = onClick,
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onClick = onClick,
        )
    }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(MuifyColors.Tile)
            .then(clickModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            artwork()
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MuifyType.TileTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    size: Dp = 152.dp,
    circularArt: Boolean = false,
    artwork: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interactionSource, pressedScale = 0.97f, label = "coverCardPress")
    val artShape: Shape = if (circularArt) CircleShape else RoundedCornerShape(8.dp)
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onLongClick = onLongClick,
            onClick = onClick,
        )
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(color = Color.White),
            role = Role.Button,
            onClick = onClick,
        )
    }
    Column(
        modifier = modifier
            .width(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(8.dp))
            .then(clickModifier)
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(artShape),
            contentAlignment = Alignment.Center,
        ) {
            artwork()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MuifyType.CardTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MuifyType.CardSubtitle,
                color = MuifyColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun FeedCard(
    artwork: @Composable () -> Unit,
    title: String,
    subtitle: String,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    onMore: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val cardInteraction = remember { MutableInteractionSource() }
    val cardPressed by cardInteraction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (cardPressed) 0.985f else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "feedCardPress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.08f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(MuifyColors.Surface)
            .clickable(
                interactionSource = cardInteraction,
                indication = ripple(color = Color.White),
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier.matchParentSize(),
            contentAlignment = Alignment.Center,
        ) {
            artwork()
        }
        // Top scrim keeps the small label legible over bright artwork.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.42f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.66f),
                        0.55f to Color.Black.copy(alpha = 0.24f),
                        1f to Color.Transparent,
                    )
                ),
        )
        // Bottom scrim carries the big editorial title.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.55f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Black.copy(alpha = 0.42f),
                        1f to Color.Black.copy(alpha = 0.88f),
                    )
                ),
        )
        Text(
            text = title,
            style = MuifyType.FeedLabel,
            color = MuifyColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = 16.dp, end = 112.dp),
        )
        Text(
            text = subtitle,
            style = MuifyType.SheetTitle,
            color = MuifyColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
        // Translucent pill with play/pause + overflow. These consume their own
        // taps, so tapping them never triggers the card's onClick.
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 10.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MuifyColors.OverlayPill),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val strings = LocalStrings.current
            FeedPillButton(
                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = strings[if (isPlaying) "common.pause" else "common.play"],
                onClick = onPlayPause,
                iconOffsetX = if (isPlaying) 0.dp else 1.dp,
            )
            if (onMore != null) {
                FeedPillButton(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = strings["common.more_options"],
                    onClick = onMore,
                )
            }
        }
    }
}

@Composable
private fun FeedPillButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    iconSize: Dp = 22.dp,
    iconOffsetX: Dp = 0.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 36.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MuifyColors.TextPrimary,
            modifier = Modifier
                .offset(x = if (rtl) -iconOffsetX else iconOffsetX)
                .size(iconSize),
        )
    }
}

@Composable
fun BrowseTile(
    title: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interactionSource, pressedScale = 0.97f, label = "browseTilePress")
    BoxWithConstraints(
        modifier = modifier
            .height(96.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(color)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        val deco = minOf(maxWidth * 0.48f, maxHeight * 0.72f)
        val tileOffset = deco * 0.22f
        // Small floating accent dot tucked beside the tilted note tile.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = -(deco * 0.62f), y = -(deco * 0.16f))
                .size(deco * 0.28f)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f)),
        )
        // Tilted music-note tile bleeding off the bottom-right corner.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = tileOffset, y = tileOffset)
                .size(deco)
                .graphicsLayer { rotationZ = -25f }
                .clip(RoundedCornerShape(deco * 0.20f))
                .background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.32f),
                modifier = Modifier.size(deco * 0.56f),
            )
        }
        Text(
            text = title,
            style = MuifyType.RowTitle.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(start = 16.dp, top = 16.dp, end = maxWidth * 0.38f),
        )
    }
}
