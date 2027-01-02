package com.muify.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.muify.app.model.MuifyIds
import com.muify.app.model.Playlist
import com.muify.app.model.SourceKind
import com.muify.app.model.Track
import com.muify.app.ui.theme.MuifyColors
import com.muify.app.ui.theme.MuifyType
import com.muify.app.ui.util.initialsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** Stable FNV-1a style hash with a final avalanche so seeds spread evenly. */
internal fun stableHash(input: String, salt: Int = 0): Int {
    var h = -2128831035 xor salt // 0x811C9DC5
    for (ch in input) {
        h = h xor ch.code
        h *= 16777619 // 0x01000193
    }
    h = h xor (h ushr 16)
    h *= 0x7FEB352D
    h = h xor (h ushr 15)
    h *= 0x846CA68B.toInt()
    h = h xor (h ushr 16)
    return h
}

private fun hashUnit(hash: Int, shift: Int): Float = ((hash ushr shift) and 0xFF) / 255f

/**
 * Deterministic dark, saturated gradient derived from [seed]. Used anywhere a
 * cover is missing so the UI never shows an empty grey box.
 */
fun seedGradientColors(seed: String): List<Color> {
    val key = seed.ifBlank { "muify" }
    val hHue = stableHash(key, 0x1B)
    val hSat = stableHash(key, 0x4D)
    val hLite = stableHash(key, 0x7F)

    val hue0 = ((hHue ushr 8) and 0xFFFF) / 65535f * 360f
    val sat0 = 0.52f + hashUnit(hSat, 0) * 0.28f
    val lite0 = 0.30f + hashUnit(hLite, 8) * 0.11f

    val hue1 = hue0 + 22f + hashUnit(hHue, 0) * 38f
    val sat1 = 0.48f + hashUnit(hSat, 8) * 0.28f
    val lite1 = 0.19f + hashUnit(hLite, 16) * 0.09f

    val hue2 = hue0 + 48f + hashUnit(hHue, 16) * 60f
    val sat2 = 0.42f + hashUnit(hSat, 16) * 0.26f
    val lite2 = 0.11f + hashUnit(hLite, 0) * 0.07f

    return listOf(
        Color.hsl(hue = hue0 % 360f, saturation = sat0, lightness = lite0),
        Color.hsl(hue = hue1 % 360f, saturation = sat1, lightness = lite1),
        Color.hsl(hue = hue2 % 360f, saturation = sat2, lightness = lite2),
    )
}

/** Synchronous, deterministic dark gradient for detail-hero backgrounds. */
@Composable
fun rememberSeedGradient(seed: String): List<Color> = remember(seed) { seedGradientColors(seed) }

private fun diagonalGradient(colors: List<Color>): Brush =
    Brush.linearGradient(colors = colors, start = Offset.Zero, end = Offset.Infinite)

@Composable
fun CoverArt(
    coverUrl: String?,
    localPath: String? = null,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
    seed: String = "",
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    iconSize: Dp = 24.dp,
) {
    val context = LocalContext.current
    // Avoid synchronous File.isFile() on the main thread during composition; pruneMissingFiles
    // clears stale localCoverPath values at startup, and Coil handles missing files gracefully
    // by keeping the fallback gradient layer visible.
    val localFile = remember(localPath, context) {
        localPath
            ?.takeIf { it.isNotBlank() }
            ?.let { File(context.filesDir, it) }
    }
    val remoteUrl = coverUrl?.takeIf { it.isNotBlank() }
    val model: Any? = localFile ?: remoteUrl
    val request = remember(model, context) {
        model?.let {
            ImageRequest.Builder(context)
                .data(it)
                .crossfade(true)
                .build()
        }
    }
    val gradient = remember(seed) { seedGradientColors(seed) }
    val gradientBrush = remember(gradient) { diagonalGradient(gradient) }
    val description = contentDescription

    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (model == null && description != null) {
                    Modifier.semantics { this.contentDescription = description }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Fallback layer is always drawn underneath so loading / errors never blank out.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(gradientBrush),
        )
        Icon(
            imageVector = fallbackIcon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.47f),
            modifier = Modifier.size(iconSize),
        )
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
fun LikedSongsCover(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(MuifyColors.LikedStart, MuifyColors.LikedEnd),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        val heartSize = minOf(maxWidth, maxHeight) * 0.44f
        Icon(
            imageVector = Icons.Rounded.Favorite,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(heartSize),
        )
    }
}

@Composable
fun PlaylistCover(
    playlist: Playlist,
    tracks: List<Track>,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    shape: Shape = RoundedCornerShape(cornerRadius),
) {
    if (playlist.isLiked || playlist.id == MuifyIds.LIKED_PLAYLIST) {
        LikedSongsCover(modifier = modifier, cornerRadius = cornerRadius, shape = shape)
        return
    }
    // Generated source playlists keep their own branded art regardless of tracks or cover data.
    if (playlist.id == MuifyIds.LOCAL_FILES_PLAYLIST) {
        LocalFilesPlaylistCover(
            contentDescription = playlist.name,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
        )
        return
    }
    if (playlist.id == MuifyIds.TELEGRAM_PLAYLIST ||
        playlist.source.equals(SourceKind.TELEGRAM, ignoreCase = true)
    ) {
        TelegramPlaylistCover(
            contentDescription = playlist.name,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
        )
        return
    }
    if (playlist.id == MuifyIds.RECENT_PLAYS_PLAYLIST) {
        RecentPlaysPlaylistCover(
            contentDescription = playlist.name,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
        )
        return
    }
    if (playlist.id == MuifyIds.CLOUD_PLAYLIST) {
        CloudArchivePlaylistCover(
            contentDescription = playlist.name,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
        )
        return
    }
    val remoteCover = playlist.coverUrl?.takeIf { it.isNotBlank() }
    if (remoteCover != null) {
        CoverArt(
            coverUrl = remoteCover,
            localPath = null,
            contentDescription = playlist.name,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
            seed = playlist.id,
        )
        return
    }
    val artTracks = remember(tracks) {
        tracks
            .filter { !it.localCoverPath.isNullOrBlank() || !it.coverUrl.isNullOrBlank() }
            .take(8)
    }
    // Tracks from one album share art; show it full-bleed instead of repeating it four times.
    val uniqueArt = remember(artTracks) {
        artTracks.distinctBy {
            it.localCoverPath?.takeIf { path -> path.isNotBlank() }
                ?: it.coverUrl?.takeIf { url -> url.isNotBlank() }
                ?: it.albumId
                ?: it.id
        }.take(4)
    }
    when (uniqueArt.size) {
        0 -> PlaylistInitialsCover(
            playlist = playlist,
            modifier = modifier,
            cornerRadius = cornerRadius,
            shape = shape,
        )

        1 -> {
            val only = uniqueArt[0]
            CoverArt(
                coverUrl = only.coverUrl,
                localPath = only.localCoverPath,
                contentDescription = playlist.name,
                modifier = modifier,
                cornerRadius = cornerRadius,
                shape = shape,
                seed = only.albumId ?: only.id,
            )
        }

        else -> {
            val cells = List(4) { index -> uniqueArt[index % uniqueArt.size] }
            Column(modifier = modifier.clip(shape)) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    PlaylistCollageCell(cells[0], playlist.id, 0, Modifier.weight(1f).fillMaxHeight())
                    PlaylistCollageCell(cells[1], playlist.id, 1, Modifier.weight(1f).fillMaxHeight())
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    PlaylistCollageCell(cells[2], playlist.id, 2, Modifier.weight(1f).fillMaxHeight())
                    PlaylistCollageCell(cells[3], playlist.id, 3, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun PlaylistCollageCell(
    track: Track?,
    playlistId: String,
    cellIndex: Int,
    modifier: Modifier,
) {
    if (track != null) {
        CoverArt(
            coverUrl = track.coverUrl,
            localPath = track.localCoverPath,
            contentDescription = null,
            modifier = modifier,
            shape = RectangleShape,
            seed = track.albumId ?: track.id,
            fallbackIcon = Icons.Rounded.MusicNote,
            iconSize = 18.dp,
        )
    } else {
        CoverArt(
            coverUrl = null,
            localPath = null,
            contentDescription = null,
            modifier = modifier,
            shape = RectangleShape,
            seed = "$playlistId:collage:$cellIndex",
            fallbackIcon = Icons.Rounded.MusicNote,
            iconSize = 18.dp,
        )
    }
}

@Composable
private fun PlaylistInitialsCover(
    playlist: Playlist,
    modifier: Modifier,
    cornerRadius: Dp,
    shape: Shape,
) {
    val colors = remember(playlist.id, playlist.name) {
        seedGradientColors(playlist.id.ifBlank { playlist.name })
    }
    val initials = remember(playlist.name) { initialsOf(playlist.name) }
    val description = playlist.name
    BoxWithConstraints(
        modifier = modifier
            .clip(shape)
            .background(diagonalGradient(colors))
            .semantics { this.contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val minDim = minOf(maxWidth, maxHeight)
        if (initials.isNotEmpty()) {
            val fontSize = with(LocalDensity.current) {
                (minDim * 0.36f).coerceIn(13.dp, 44.dp).toSp()
            }
            Text(
                text = initials,
                color = Color.White,
                style = MuifyType.HeroTitle.copy(
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.1f,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.sp,
                ),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(minDim * 0.42f),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Artwork palette extraction (Now Playing hero background)
// ---------------------------------------------------------------------------

private object PaletteCache {
    private val cache = LruCache<String, List<Color>>(64)
    operator fun get(key: String): List<Color>? = cache.get(key)
    fun put(key: String, value: List<Color>) {
        cache.put(key, value)
    }
}

@Composable
fun rememberArtworkPalette(coverUrl: String?, localPath: String?, seed: String): List<Color> {
    val context = LocalContext.current.applicationContext
    val localFile = remember(localPath, context) {
        localPath
            ?.takeIf { it.isNotBlank() }
            ?.let { File(context.filesDir, it) }
    }
    val remoteUrl = coverUrl?.takeIf { it.isNotBlank() }
    val cacheKey: String? = when {
        localFile != null -> "file:${localFile.absolutePath}"
        remoteUrl != null -> "url:$remoteUrl"
        else -> null
    }
    val fallback = remember(seed) { seedGradientColors(seed) }
    val initial = remember(cacheKey, seed) {
        cacheKey?.let { PaletteCache[it] } ?: fallback
    }
    val state = produceState<List<Color>>(
        initialValue = initial,
        key1 = cacheKey,
        key2 = remoteUrl,
        key3 = seed,
    ) {
        val key = cacheKey
        if (key == null) {
            value = fallback
            return@produceState
        }
        val cached = PaletteCache[key]
        if (cached != null) {
            value = cached
            return@produceState
        }
        val extracted = withContext(Dispatchers.IO) {
            // Check localFile.isFile on IO instead of the main thread during composition.
            val target: Any? = localFile?.takeIf { it.isFile } ?: remoteUrl
            if (target == null) return@withContext null
            runCatching { extractPalette(context, target) }.getOrNull()
        }
        if (extracted != null) {
            PaletteCache.put(key, extracted)
            value = extracted
        } else {
            value = fallback
        }
    }
    return state.value
}

private suspend fun extractPalette(context: Context, model: Any): List<Color>? {
    val request = ImageRequest.Builder(context)
        .data(model)
        .size(32)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(request)
    val bitmap = (result as? SuccessResult)
        ?.drawable
        ?.let { it as? BitmapDrawable }
        ?.bitmap
        ?: return null
    return paletteFromBitmap(bitmap)
}

private fun paletteFromBitmap(source: Bitmap): List<Color>? {
    if (source.config == Bitmap.Config.HARDWARE) {
        val copy = source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        return try {
            paletteFromSoftwareBitmap(copy)
        } finally {
            copy.recycle()
        }
    }
    return paletteFromSoftwareBitmap(source)
}

private fun paletteFromSoftwareBitmap(bitmap: Bitmap): List<Color>? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null
    val step = max(1, minOf(width, height) / 24)
    val hsv = FloatArray(3)
    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    var sumWeight = 0.0
    var samples = 0

    var y = step / 2
    while (y < height) {
        var x = step / 2
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(pixel) >= 128) {
                val r = android.graphics.Color.red(pixel)
                val g = android.graphics.Color.green(pixel)
                val b = android.graphics.Color.blue(pixel)
                android.graphics.Color.RGBToHSV(r, g, b, hsv)
                val s = hsv[1]
                val v = hsv[2]
                val weight = when {
                    v < 0.05f -> 0f
                    s < 0.05f && v > 0.94f -> 0f
                    else -> {
                        val vivid = 0.30f + s * 0.70f
                        val mid = (1f - abs(v - 0.55f) * 0.9f).coerceAtLeast(0.2f)
                        vivid * mid
                    }
                }
                if (weight > 0f) {
                    sumR += r * weight
                    sumG += g * weight
                    sumB += b * weight
                    sumWeight += weight
                    samples++
                }
            }
            x += step
        }
        y += step
    }
    if (samples == 0 || sumWeight <= 0.0) return null

    val r = (sumR / sumWeight).toInt().coerceIn(0, 255)
    val g = (sumG / sumWeight).toInt().coerceIn(0, 255)
    val b = (sumB / sumWeight).toInt().coerceIn(0, 255)
    android.graphics.Color.RGBToHSV(r, g, b, hsv)
    val hue = hsv[0]
    val sat = hsv[1]
    val value = hsv[2]
    val hslLightness = value * (1f - sat / 2f)

    if (sat < 0.08f) {
        // Grayscale artwork: keep the hero neutral charcoal rather than inventing a hue.
        val l = hslLightness.coerceIn(0.18f, 0.32f)
        val neutral = Color.hsl(hue = 0f, saturation = 0.04f, lightness = l)
        val neutralDeep = Color.hsl(
            hue = 0f,
            saturation = 0.04f,
            lightness = (l * 0.66f).coerceIn(0.10f, 0.22f),
        )
        return listOf(neutral, neutralDeep, MuifyColors.Base)
    }

    val boostedSat = (sat * 1.22f).coerceIn(0.42f, 0.86f)
    val clampedLight = hslLightness.coerceIn(0.20f, 0.34f)
    val dominant = Color.hsl(hue = hue % 360f, saturation = boostedSat, lightness = clampedLight)
    val secondary = Color.hsl(
        hue = (hue + 24f) % 360f,
        saturation = (boostedSat * 0.86f).coerceIn(0.30f, 0.80f),
        lightness = (clampedLight * 0.68f).coerceIn(0.12f, 0.24f),
    )
    return listOf(dominant, secondary, MuifyColors.Base)
}
