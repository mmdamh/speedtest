package com.mmdamh.speedtest.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.mmdamh.speedtest.data.AccentColor
import com.mmdamh.speedtest.data.BackgroundTheme

/** Colour tokens. Everything on screen reads from here; nothing hard-codes a colour. */
data class Palette(
    val accent: Color,
    val accent2: Color,
    val background: Color,
    val ink: Color = Color(0xFFF4F6FB),
    val inkSecondary: Color = Color.White.copy(alpha = 0.64f),
    val inkTertiary: Color = Color.White.copy(alpha = 0.40f),
    val good: Color = Color(0xFF30D158),
    val warn: Color = Color(0xFFFFD60A),
    val bad: Color = Color(0xFFFF453A)
)

fun paletteFor(accent: AccentColor, background: BackgroundTheme): Palette {
    val (a, b) = when (accent) {
        AccentColor.BLUE -> Color(0xFF0A84FF) to Color(0xFF64D2FF)
        AccentColor.PURPLE -> Color(0xFFBF5AF2) to Color(0xFFFF6482)
        AccentColor.GREEN -> Color(0xFF30D158) to Color(0xFF64D2FF)
        AccentColor.CYAN -> Color(0xFF64D2FF) to Color(0xFFBF5AF2)
        AccentColor.AMBER -> Color(0xFFFF9F0A) to Color(0xFFFF6482)
    }
    val bg = when (background) {
        BackgroundTheme.MIDNIGHT -> Color(0xFF070B18)
        BackgroundTheme.AMOLED -> Color(0xFF000000)
        BackgroundTheme.GRAPHITE -> Color(0xFF131418)
    }
    return Palette(a, b, bg)
}

val LocalPalette = staticCompositionLocalOf { paletteFor(AccentColor.BLUE, BackgroundTheme.MIDNIGHT) }

/** The app is dark on purpose: glass reads best over a dark aurora. */
@Composable
fun SpeedTestTheme(accent: AccentColor, background: BackgroundTheme, content: @Composable () -> Unit) {
    val palette = paletteFor(accent, background)
    val scheme = darkColorScheme(
        primary = palette.accent,
        secondary = palette.accent2,
        background = palette.background,
        surface = Color(0xFF1C1D24),
        onPrimary = Color.White,
        onBackground = palette.ink,
        onSurface = palette.ink,
        error = palette.bad
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
