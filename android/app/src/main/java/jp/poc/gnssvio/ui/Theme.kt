package jp.poc.gnssvio.ui

import android.location.GnssStatus
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

object Palette {
    val Bg = Color(0xFF05070D)
    val Glass = Color(0xC70B111C)
    val GlassHi = Color(0x1FFFFFFF)
    val Stroke = Color(0x29FFFFFF)
    val Text = Color(0xFFEAF2FF)
    val TextDim = Color(0xFF8D9AB3)
    val TextFaint = Color(0xFF55617A)
    val Cyan = Color(0xFF4FF0FF)
    val Violet = Color(0xFF8B7CFF)
    val Mint = Color(0xFF3DF5A6)
    val Amber = Color(0xFFFFC857)
    val Rose = Color(0xFFFF5C7A)
    val Mono = FontFamily.Monospace

    fun constellationColor(type: Int): Color = when (type) {
        GnssStatus.CONSTELLATION_GPS -> Color(0xFF4FA8FF)
        GnssStatus.CONSTELLATION_QZSS -> Color(0xFFFF5C7A)
        GnssStatus.CONSTELLATION_GALILEO -> Color(0xFFFFC857)
        GnssStatus.CONSTELLATION_BEIDOU -> Color(0xFF3DF5A6)
        GnssStatus.CONSTELLATION_GLONASS -> Color(0xFFB18CFF)
        GnssStatus.CONSTELLATION_IRNSS -> Color(0xFFFF9F5A)
        else -> Color(0xFF9AA4B2)
    }

    fun constellationName(type: Int): String = when (type) {
        GnssStatus.CONSTELLATION_GPS -> "GPS"
        GnssStatus.CONSTELLATION_QZSS -> "QZSS"
        GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
        GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
        GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
        GnssStatus.CONSTELLATION_IRNSS -> "NavIC"
        GnssStatus.CONSTELLATION_SBAS -> "SBAS"
        else -> "Other"
    }

    fun constellationPrefix(type: Int): String = when (type) {
        GnssStatus.CONSTELLATION_GPS -> "G"
        GnssStatus.CONSTELLATION_QZSS -> "J"
        GnssStatus.CONSTELLATION_GALILEO -> "E"
        GnssStatus.CONSTELLATION_BEIDOU -> "C"
        GnssStatus.CONSTELLATION_GLONASS -> "R"
        GnssStatus.CONSTELLATION_IRNSS -> "I"
        GnssStatus.CONSTELLATION_SBAS -> "S"
        else -> "?"
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Cyan,
            secondary = Palette.Violet,
            background = Palette.Bg,
            surface = Palette.Bg,
            onBackground = Palette.Text,
            onSurface = Palette.Text,
        ),
        content = content,
    )
}
