package com.muify.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muify.app.ui.theme.MuifyColors

// Both marks are drawn on a shared 100-unit grid centred in the tile and sized from the smaller
// tile side, so 48dp list rows, 140dp cards and the ~220dp hero keep the same composition.
private const val GLYPH_SCALE = 0.58f
private const val STROKE_UNITS = 7.5f
private const val GLOW_ALPHA = 0.27f
private const val GLOW_RADIUS = 0.62f
private const val GLOW_RISE = 0.06f

private enum class SourceMotif { LOCAL_FILES, TELEGRAM, RECENT_PLAYS, CLOUD_ARCHIVE }

/**
 * Cover for the auto-generated "Local Files" playlist. A deep emerald sleeve with a soft green
 * spotlight and a bespoke "pocket player" mark: a rounded device outline framing a three-bar
 * waveform whose centre bar is Muify green (audio stored on this device).
 */
@Composable
fun LocalFilesPlaylistCover(
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    SourcePlaylistCover(
        motif = SourceMotif.LOCAL_FILES,
        description = contentDescription,
        start = MuifyColors.LocalFilesCoverStart,
        end = MuifyColors.LocalFilesCoverEnd,
        modifier = modifier,
        shape = shape,
    )
}

/**
 * Cover for the Telegram synced-files playlist. A deep petrol-blue sleeve with the same green
 * spotlight and a bespoke paper-plane mark: an outlined dart, green crease and a shrinking
 * three-dot sync trail flying in from the channel.
 */
@Composable
fun TelegramPlaylistCover(
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    SourcePlaylistCover(
        motif = SourceMotif.TELEGRAM,
        description = contentDescription,
        start = MuifyColors.TelegramCoverStart,
        end = MuifyColors.TelegramCoverEnd,
        modifier = modifier,
        shape = shape,
    )
}

/**
 * Cover for the auto-generated "Recent plays" playlist. A deep plum sleeve with the shared green
 * spotlight and a history clock mark: an outlined dial, green centre pin and a green arc tracing
 * the most recent quarter turn.
 */
@Composable
fun RecentPlaysPlaylistCover(
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    SourcePlaylistCover(
        motif = SourceMotif.RECENT_PLAYS,
        description = contentDescription,
        start = MuifyColors.RecentPlaysCoverStart,
        end = MuifyColors.RecentPlaysCoverEnd,
        modifier = modifier,
        shape = shape,
    )
}

/**
 * Cover for the auto-generated "Cloud Archive" playlist. A deep azure sleeve with the shared green
 * spotlight and a cloud mark holding a green download arrow (audio pulled from the cloud archive).
 */
@Composable
fun CloudArchivePlaylistCover(
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    SourcePlaylistCover(
        motif = SourceMotif.CLOUD_ARCHIVE,
        description = contentDescription,
        start = MuifyColors.CloudArchiveCoverStart,
        end = MuifyColors.CloudArchiveCoverEnd,
        modifier = modifier,
        shape = shape,
    )
}

@Composable
private fun SourcePlaylistCover(
    motif: SourceMotif,
    description: String,
    start: Color,
    end: Color,
    modifier: Modifier,
    shape: Shape,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .semantics { this.contentDescription = description },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val minDim = minOf(size.width, size.height)
            if (minDim <= 0f) return@Canvas

            // Diagonal sleeve gradient, then a soft brand-green spotlight behind the mark so the
            // cover reads as a lit record sleeve rather than a flat tile.
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(start, end),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
            )
            val center = Offset(size.width / 2f, size.height / 2f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        MuifyColors.Green.copy(alpha = GLOW_ALPHA),
                        MuifyColors.Green.copy(alpha = 0f),
                    ),
                    center = Offset(center.x, center.y - minDim * GLOW_RISE),
                    radius = minDim * GLOW_RADIUS,
                ),
            )

            val glyphExtent = minDim * GLYPH_SCALE
            val origin = Offset(
                x = center.x - glyphExtent / 2f,
                y = center.y - glyphExtent / 2f,
            )
            val unit = glyphExtent / 100f
            when (motif) {
                SourceMotif.LOCAL_FILES -> drawLocalFilesGlyph(origin, unit)
                SourceMotif.TELEGRAM -> drawTelegramGlyph(origin, unit)
                SourceMotif.RECENT_PLAYS -> drawRecentPlaysGlyph(origin, unit)
                SourceMotif.CLOUD_ARCHIVE -> drawCloudArchiveGlyph(origin, unit)
            }
        }
    }
}

/**
 * Pocket player: device body from (24, 9) to (76, 91) with 16-unit corners, plus a waveform
 * (short / tall green / medium bars) centred inside. Coordinates are in 100-unit grid space.
 */
private fun DrawScope.drawLocalFilesGlyph(origin: Offset, unit: Float) {
    fun at(x: Float, y: Float): Offset = Offset(origin.x + x * unit, origin.y + y * unit)
    val strokeWidth = STROKE_UNITS * unit

    drawRoundRect(
        color = Color.White,
        topLeft = at(24f, 9f),
        size = Size(52f * unit, 82f * unit),
        cornerRadius = CornerRadius(16f * unit, 16f * unit),
        style = glyphStroke(strokeWidth),
    )

    drawLine(
        color = Color.White,
        start = at(37f, 41f),
        end = at(37f, 59f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = MuifyColors.Green,
        start = at(50f, 33f),
        end = at(50f, 67f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = Color.White,
        start = at(63f, 38f),
        end = at(63f, 62f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

/**
 * Paper plane: outlined dart with nose (87, 17), upper wing (20, 41), keel (52, 57) and lower
 * wing (42, 86). The green keel crease mirrors the accent bar on the Local Files tile, and three
 * shrinking dots trail behind as a sync wake.
 */
private fun DrawScope.drawTelegramGlyph(origin: Offset, unit: Float) {
    fun at(x: Float, y: Float): Offset = Offset(origin.x + x * unit, origin.y + y * unit)
    val strokeWidth = STROKE_UNITS * unit

    val nose = at(87f, 17f)
    val upperWing = at(20f, 41f)
    val keel = at(52f, 57f)
    val lowerWing = at(42f, 86f)

    val dart = Path().apply {
        moveTo(nose.x, nose.y)
        lineTo(upperWing.x, upperWing.y)
        lineTo(keel.x, keel.y)
        lineTo(lowerWing.x, lowerWing.y)
        close()
    }
    drawPath(path = dart, color = Color.White, style = glyphStroke(strokeWidth))
    drawLine(
        color = MuifyColors.Green,
        start = nose,
        end = keel,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )

    drawCircle(color = MuifyColors.Green, radius = 5.4f * unit, center = at(34.5f, 71.5f))
    drawCircle(color = MuifyColors.Green, radius = 4.4f * unit, center = at(23f, 80.5f))
    drawCircle(color = MuifyColors.Green, radius = 3.3f * unit, center = at(12f, 88.5f))
}

/**
 * History clock: outlined dial around (50, 52) with radius 33, white hands at twelve and four,
 * a green arc over the most recent quarter turn and a green centre pin.
 */
private fun DrawScope.drawRecentPlaysGlyph(origin: Offset, unit: Float) {
    fun at(x: Float, y: Float): Offset = Offset(origin.x + x * unit, origin.y + y * unit)
    val strokeWidth = STROKE_UNITS * unit
    val center = at(50f, 52f)
    val radius = 33f * unit

    drawCircle(
        color = Color.White,
        radius = radius,
        center = center,
        style = glyphStroke(strokeWidth),
    )
    drawLine(
        color = Color.White,
        start = center,
        end = at(50f, 30f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = Color.White,
        start = center,
        end = at(66f, 60f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    drawArc(
        color = MuifyColors.Green,
        startAngle = 285f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2f, radius * 2f),
        style = glyphStroke(strokeWidth),
    )
    drawCircle(color = MuifyColors.Green, radius = 5.2f * unit, center = center)
}

/**
 * Cloud archive: outlined cloud spanning roughly x 8..90, y 21..78, with a green centre arrow
 * pointing down into the archive.
 */
private fun DrawScope.drawCloudArchiveGlyph(origin: Offset, unit: Float) {
    fun at(x: Float, y: Float): Offset = Offset(origin.x + x * unit, origin.y + y * unit)
    val strokeWidth = STROKE_UNITS * unit

    val cloud = Path().apply {
        val start = at(28f, 78f)
        moveTo(start.x, start.y)
        lineTo(at(72f, 78f).x, at(72f, 78f).y)
        val rightBottom = at(83f, 78f)
        val rightMid = at(90f, 71f)
        val rightEdge = at(90f, 61f)
        cubicTo(rightBottom.x, rightBottom.y, rightMid.x, rightMid.y, rightEdge.x, rightEdge.y)
        val rightShoulderA = at(90f, 52f)
        val rightShoulderB = at(84f, 45f)
        val rightShoulder = at(75f, 44f)
        cubicTo(rightShoulderA.x, rightShoulderA.y, rightShoulderB.x, rightShoulderB.y, rightShoulder.x, rightShoulder.y)
        val crownA = at(72f, 30f)
        val crownB = at(61f, 21f)
        val crown = at(47f, 21f)
        cubicTo(crownA.x, crownA.y, crownB.x, crownB.y, crown.x, crown.y)
        val leftTopA = at(33f, 21f)
        val leftTopB = at(22f, 30f)
        val leftShoulder = at(20f, 43f)
        cubicTo(leftTopA.x, leftTopA.y, leftTopB.x, leftTopB.y, leftShoulder.x, leftShoulder.y)
        val leftBaseA = at(12f, 45f)
        val leftBaseB = at(8f, 51f)
        val leftBase = at(8f, 59f)
        cubicTo(leftBaseA.x, leftBaseA.y, leftBaseB.x, leftBaseB.y, leftBase.x, leftBase.y)
        val leftBottomA = at(8f, 69f)
        val leftBottomB = at(16f, 78f)
        val leftBottom = at(28f, 78f)
        cubicTo(leftBottomA.x, leftBottomA.y, leftBottomB.x, leftBottomB.y, leftBottom.x, leftBottom.y)
        close()
    }
    drawPath(path = cloud, color = Color.White, style = glyphStroke(strokeWidth))

    drawLine(
        color = MuifyColors.Green,
        start = at(50f, 44f),
        end = at(50f, 62f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
    val chevron = Path().apply {
        moveTo(at(41f, 54f).x, at(41f, 54f).y)
        lineTo(at(50f, 63f).x, at(50f, 63f).y)
        lineTo(at(59f, 54f).x, at(59f, 54f).y)
    }
    drawPath(path = chevron, color = MuifyColors.Green, style = glyphStroke(strokeWidth))
}

private fun glyphStroke(width: Float): Stroke = Stroke(
    width = width,
    cap = StrokeCap.Round,
    join = StrokeJoin.Round,
)
