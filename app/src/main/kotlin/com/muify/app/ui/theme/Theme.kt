package com.muify.app.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muify.app.R
import com.muify.app.i18n.AppLanguage

/** Spotify-matched palette. Keep every UI color here so screens stay coherent. */
object MuifyColors {
    val Black = Color(0xFF000000)
    val Base = Color(0xFF121212)
    val Elevated = Color(0xFF1A1A1A)
    val Card = Color(0xFF181818)
    val Tile = Color(0xFF242424)
    val Surface = Color(0xFF2A2A2A)
    val SurfaceHigh = Color(0xFF333333)
    val Divider = Color(0xFF2A2A2A)
    val WhiteOverlay12 = Color(0x1FFFFFFF)
    val WhiteOverlay16 = Color(0x29FFFFFF)
    val WhiteOverlay20 = Color(0x33FFFFFF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB3B3B3)
    val TextTertiary = Color(0xFF7A7A7A)
    val TextDisabled = Color(0xFF5A5A5A)
    val TextInverse = Color(0xFF121212)
    val Green = Color(0xFF1ED760)
    val GreenBright = Color(0xFF3BE477)
    val GreenPressed = Color(0xFF169C46)
    val GreenTint = Color(0x1F1ED760)
    val Error = Color(0xFFF15E6C)
    val Warning = Color(0xFFFFA42B)
    val Info = Color(0xFF539DF5)
    val Scrim = Color(0xB3000000)
    val OverlayPill = Color(0xA6000000)
    val ArtScrim = Color(0x66000000)
    val ProgressTrack = Color(0x3DFFFFFF)
    val ProgressBuffered = Color(0x66FFFFFF)
    val LikedStart = Color(0xFF4B2EA8)
    val LikedEnd = Color(0xFF2B5CD9)
    // Generated cover sleeves for the Local Files and Telegram source playlists.
    val LocalFilesCoverStart = Color(0xFF12402C)
    val LocalFilesCoverEnd = Color(0xFF071712)
    val TelegramCoverStart = Color(0xFF11384B)
    val TelegramCoverEnd = Color(0xFF07161F)
    // Generated cover sleeves for the Recent plays and Cloud Archive system playlists.
    val RecentPlaysCoverStart = Color(0xFF47263F)
    val RecentPlaysCoverEnd = Color(0xFF190D17)
    val CloudArchiveCoverStart = Color(0xFF173A5C)
    val CloudArchiveCoverEnd = Color(0xFF081426)
    val FallbackArtStart = Color(0xFF535353)
    val FallbackArtEnd = Color(0xFF232323)
    val NowPlayingFallback = Color(0xFF191414)
    val Heart = Green
}

object MuifySpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val gutter = 16.dp
    val screenTopBar = 56.dp
    val bottomBar = 56.dp
    val miniPlayer = 56.dp
    val chipHeight = 32.dp
    val row = 56.dp
    val libraryRow = 64.dp
}

object MuifyRadii {
    val xs = 2.dp
    val sm = 4.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
    val pill = 500.dp
}

val Figtree = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
    Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
)

/** Vazirmatn (v33.003) carries Persian/Arabic glyphs and is used for the Persian (fa) UI. */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_extrabold, FontWeight.ExtraBold),
)

/** Picks the UI font family for [language]: Vazirmatn for Persian (default), Figtree for English. */
fun muifyFontFamily(language: String?): FontFamily =
    if (AppLanguage.isRtl(language)) Vazirmatn else Figtree

/** Spotify-like type ramp. Sizes are in sp and match the mobile hierarchy. */
object MuifyType {
    val Display = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.6).sp)
    val HeroTitle = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp)
    val ScreenTitle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp)
    val Greeting = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp)
    val SectionTitle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
    val SheetTitle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp)
    val FeedLabel = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
    val RowTitle = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-0.1).sp)
    val RowSubtitle = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp)
    val CardTitle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
    val CardSubtitle = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp)
    val TileTitle = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp)
    val Body = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp)
    val BodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val BodyMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
    val Caption = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.1.sp)
    val Overline = TextStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.sp)
    val Button = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.6.sp)
    val Chip = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 16.sp)
    val NavLabel = TextStyle(fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.1.sp)
    val Time = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp)
    val LyricActive = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp)
    val LyricInactive = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp)
}

private val MuifyColorScheme = darkColorScheme(
    primary = MuifyColors.Green,
    onPrimary = MuifyColors.Black,
    primaryContainer = MuifyColors.Green,
    onPrimaryContainer = MuifyColors.Black,
    secondary = MuifyColors.TextSecondary,
    onSecondary = MuifyColors.Black,
    background = MuifyColors.Base,
    onBackground = MuifyColors.TextPrimary,
    surface = MuifyColors.Base,
    onSurface = MuifyColors.TextPrimary,
    surfaceVariant = MuifyColors.Tile,
    onSurfaceVariant = MuifyColors.TextSecondary,
    outline = MuifyColors.Divider,
    error = MuifyColors.Error,
    onError = MuifyColors.Black,
)

@Composable
fun MuifyTheme(
    language: String = AppLanguage.DEFAULT,
    content: @Composable () -> Unit,
) {
    val family = muifyFontFamily(language)
    MaterialTheme(
        colorScheme = MuifyColorScheme,
        typography = Typography(
            bodyLarge = MuifyType.Body.copy(fontFamily = family),
            bodyMedium = MuifyType.BodySmall.copy(fontFamily = family),
            titleLarge = MuifyType.SectionTitle.copy(fontFamily = family),
            labelLarge = MuifyType.Button.copy(fontFamily = family),
        ),
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides TextStyle(fontFamily = family),
            content = content,
        )
    }
}
