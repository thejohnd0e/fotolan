package io.github.thejohnd0e.fotolan.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Graphite and silver, as on the launcher icon: the photos are the only colour on the screen. */
object Brand {
    val Ink = Color(0xFF101114)
    val Surface = Color(0xFF1B1D21)
    val SurfaceHigh = Color(0xFF282B31)
    val Silver = Color(0xFFE2E4E9)
    val Muted = Color(0xFFA3A9B5)
    val Star = Color(0xFFFFC65C)
    val Error = Color(0xFFFF9D8F)
}

val BrandDarkColors: ColorScheme = darkColorScheme(
    primary = Brand.Silver,
    onPrimary = Brand.Ink,
    primaryContainer = Brand.SurfaceHigh,
    onPrimaryContainer = Brand.Silver,
    secondary = Brand.Muted,
    onSecondary = Brand.Ink,
    secondaryContainer = Brand.SurfaceHigh,
    onSecondaryContainer = Brand.Silver,
    tertiary = Brand.Star,
    onTertiary = Brand.Ink,
    background = Brand.Ink,
    onBackground = Brand.Silver,
    surface = Brand.Ink,
    onSurface = Brand.Silver,
    surfaceVariant = Brand.SurfaceHigh,
    onSurfaceVariant = Brand.Muted,
    surfaceTint = Brand.Silver,
    surfaceContainerLowest = Brand.Ink,
    surfaceContainerLow = Brand.Surface,
    surfaceContainer = Brand.Surface,
    surfaceContainerHigh = Brand.SurfaceHigh,
    surfaceContainerHighest = Brand.SurfaceHigh,
    outline = Color(0xFF7C828E),
    outlineVariant = Color(0xFF3B3F47),
    error = Brand.Error,
    onError = Brand.Ink,
)

val BrandLightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF2B2E34),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE0E6),
    onPrimaryContainer = Brand.Surface,
    secondary = Color(0xFF555B66),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE0E6),
    onSecondaryContainer = Brand.Surface,
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color.White,
    background = Color(0xFFF7F8FA),
    onBackground = Brand.Surface,
    surface = Color(0xFFF7F8FA),
    onSurface = Brand.Surface,
    surfaceVariant = Color(0xFFE3E6EB),
    onSurfaceVariant = Color(0xFF555B66),
    surfaceTint = Color(0xFF2B2E34),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEFF1F4),
    surfaceContainer = Color(0xFFEAECF0),
    surfaceContainerHigh = Color(0xFFE3E6EB),
    surfaceContainerHighest = Color(0xFFDDE0E6),
    outline = Color(0xFF747A86),
    outlineVariant = Color(0xFFC5C9D1),
    error = Color(0xFFB3261E),
    onError = Color.White,
)
