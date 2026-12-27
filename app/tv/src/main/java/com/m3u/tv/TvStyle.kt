package com.m3u.tv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

object TvColors {
    val Background = Color(0xFF090E1A)
    val BackgroundSoft = Color(0xFF0E1526)
    val Surface = Color(0xFF172136)
    val SurfaceRaised = Color(0xFF223050)
    val Focus = Color(0xFFFFC247)
    val Accent = Color(0xFF9FD0FF)
    val Danger = Color(0xFFFF8A80)
    val OnFocus = Color(0xFF1A1302)
    val TextPrimary = Color(0xFFF3F6FC)
    val TextSecondary = Color(0xFFC0CBE0)
    val TextMuted = Color(0xFF8E9BB5)
}

object TvFonts {
    val Body = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semi_bold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold)
    )
    val Accent = FontFamily(
        Font(R.font.lexend_exa_medium, FontWeight.Medium)
    )
}

enum class TvDestination(
    val icon: ImageVector
) {
    Home(Icons.Rounded.Home),
    Live(Icons.Rounded.LiveTv),
    Movies(Icons.Rounded.Movie),
    Series(Icons.Rounded.VideoLibrary),
    Favorites(Icons.Rounded.Favorite),
    Adults(Icons.Rounded.Block),
    Search(Icons.Rounded.Search),
    Settings(Icons.Rounded.Settings)
}
