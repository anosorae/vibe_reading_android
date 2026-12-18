package com.vibereading.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private fun lightPaletteScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    background: Color,
    onBackground: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    surfaceContainerLow: Color,
    surfaceContainerHigh: Color,
    outline: Color,
    outlineVariant: Color,
    error: Color,
    errorContainer: Color,
    onErrorContainer: Color
): ColorScheme = lightColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = primary,
    secondary = secondary,
    onSecondary = Color.White,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = Color.White,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    error = error,
    onError = Color.White,
    errorContainer = errorContainer,
    onErrorContainer = onErrorContainer,
    background = background,
    onBackground = onBackground,
    surface = background,
    onSurface = onBackground,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceTint = primary,
    surfaceDim = surfaceContainerHigh,
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceVariant,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHigh,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = Color.Black,
    inverseSurface = onBackground,
    inverseOnSurface = background
)

private fun darkPaletteScheme(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    onSecondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    onTertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    background: Color,
    onBackground: Color,
    surface: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    containerLow: Color,
    containerHigh: Color,
    outline: Color,
    outlineVariant: Color,
    error: Color,
    onError: Color,
    errorContainer: Color,
    onErrorContainer: Color
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = primary,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    error = error,
    onError = onError,
    errorContainer = errorContainer,
    onErrorContainer = onErrorContainer,
    background = background,
    onBackground = onBackground,
    surface = surface,
    onSurface = onBackground,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceTint = primary,
    surfaceDim = background,
    surfaceBright = containerHigh,
    surfaceContainerLowest = background,
    surfaceContainerLow = containerLow,
    surfaceContainer = surfaceVariant,
    surfaceContainerHigh = containerHigh,
    surfaceContainerHighest = containerHigh,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = Color.Black,
    inverseSurface = onBackground,
    inverseOnSurface = background
)

fun indigoColorScheme() = lightPaletteScheme(
    primary = IndigoColors.Accent,
    onPrimary = IndigoColors.White,
    primaryContainer = IndigoColors.AccentContainer,
    onPrimaryContainer = IndigoColors.OnAccentContainer,
    secondary = IndigoColors.Secondary,
    secondaryContainer = IndigoColors.SecondaryContainer,
    onSecondaryContainer = IndigoColors.OnSecondaryContainer,
    tertiary = IndigoColors.Tertiary,
    tertiaryContainer = IndigoColors.TertiaryContainer,
    onTertiaryContainer = IndigoColors.OnTertiaryContainer,
    background = IndigoColors.Cream,
    onBackground = IndigoColors.Charcoal,
    surfaceVariant = IndigoColors.SurfaceVariant,
    onSurfaceVariant = IndigoColors.WarmGray,
    surfaceContainerLow = IndigoColors.ContainerLow,
    surfaceContainerHigh = IndigoColors.ContainerHigh,
    outline = IndigoColors.Outline,
    outlineVariant = IndigoColors.Sand,
    error = IndigoColors.RedMuted,
    errorContainer = IndigoColors.RedContainer,
    onErrorContainer = IndigoColors.OnRedContainer
)

fun indigoDarkColorScheme() = darkPaletteScheme(
    primary = Color(0xFF80C9E8), onPrimary = Color(0xFF003548),
    primaryContainer = Color(0xFF07506A), onPrimaryContainer = Color(0xFFBDEAFF),
    secondary = Color(0xFFA8CDDF), onSecondary = Color(0xFF123746),
    secondaryContainer = Color(0xFF315564), onSecondaryContainer = Color(0xFFC5E9F8),
    tertiary = Color(0xFFA9C8D8), onTertiary = Color(0xFF163541),
    tertiaryContainer = Color(0xFF3A5968), onTertiaryContainer = Color(0xFFD0ECF7),
    background = Color(0xFF101A20), onBackground = Color(0xFFE0F1F8),
    surface = Color(0xFF151F25), surfaceVariant = Color(0xFF3E4A50),
    onSurfaceVariant = Color(0xFFC0CCD1), containerLow = Color(0xFF1B272E),
    containerHigh = Color(0xFF29373E), outline = Color(0xFF8D9BA1),
    outlineVariant = Color(0xFF4E5A60), error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005), errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

fun mossColorScheme() = lightPaletteScheme(
    primary = MossColors.Accent, onPrimary = MossColors.White,
    primaryContainer = MossColors.AccentContainer, onPrimaryContainer = MossColors.OnAccentContainer,
    secondary = MossColors.Secondary, secondaryContainer = MossColors.SecondaryContainer,
    onSecondaryContainer = MossColors.OnSecondaryContainer, tertiary = MossColors.Tertiary,
    tertiaryContainer = MossColors.TertiaryContainer, onTertiaryContainer = MossColors.OnTertiaryContainer,
    background = MossColors.Cream, onBackground = MossColors.Charcoal,
    surfaceVariant = MossColors.SurfaceVariant, onSurfaceVariant = MossColors.WarmGray,
    surfaceContainerLow = MossColors.ContainerLow, surfaceContainerHigh = MossColors.ContainerHigh,
    outline = MossColors.Outline, outlineVariant = MossColors.Sand, error = MossColors.RedMuted,
    errorContainer = MossColors.RedContainer, onErrorContainer = MossColors.OnRedContainer
)

// 苔绿深色：暗绿底 + 柔和薄荷绿主色，色相贴近浅色档 Accent #247963 / AccentLight #7CC8AC。
fun mossDarkColorScheme() = darkPaletteScheme(
    primary = Color(0xFF8AD3B0), onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF0B523D), onPrimaryContainer = Color(0xFFB6EFD5),
    secondary = Color(0xFFA6D4BE), onSecondary = Color(0xFF0D3728),
    secondaryContainer = Color(0xFF2E5644), onSecondaryContainer = Color(0xFFC2ECD8),
    tertiary = Color(0xFFD9C58E), onTertiary = Color(0xFF3B2F0B),
    tertiaryContainer = Color(0xFF55471E), onTertiaryContainer = Color(0xFFF5E3B8),
    background = Color(0xFF0F1B15), onBackground = Color(0xFFDCEFE4),
    surface = Color(0xFF14221B), surfaceVariant = Color(0xFF3A4A42),
    onSurfaceVariant = Color(0xFFBCCBC2), containerLow = Color(0xFF1A2821),
    containerHigh = Color(0xFF26362D), outline = Color(0xFF8A9C92),
    outlineVariant = Color(0xFF4A5B52), error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005), errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

fun lotusColorScheme() = lightPaletteScheme(
    primary = LotusColors.Accent, onPrimary = LotusColors.White,
    primaryContainer = LotusColors.AccentContainer, onPrimaryContainer = LotusColors.OnAccentContainer,
    secondary = LotusColors.Secondary, secondaryContainer = LotusColors.SecondaryContainer,
    onSecondaryContainer = LotusColors.OnSecondaryContainer, tertiary = LotusColors.Tertiary,
    tertiaryContainer = LotusColors.TertiaryContainer, onTertiaryContainer = LotusColors.OnTertiaryContainer,
    background = LotusColors.Cream, onBackground = LotusColors.Charcoal,
    surfaceVariant = LotusColors.SurfaceVariant, onSurfaceVariant = LotusColors.WarmGray,
    surfaceContainerLow = LotusColors.ContainerLow, surfaceContainerHigh = LotusColors.ContainerHigh,
    outline = LotusColors.Outline, outlineVariant = LotusColors.Sand, error = LotusColors.RedMuted,
    errorContainer = LotusColors.RedContainer, onErrorContainer = LotusColors.OnRedContainer
)

// 藕荷深色：暗紫底 + 柔和紫粉主色，色相贴近浅色档 Accent #98518A / AccentLight #D68CC5。
fun lotusDarkColorScheme() = darkPaletteScheme(
    primary = Color(0xFFE3B5DA), onPrimary = Color(0xFF4A1741),
    primaryContainer = Color(0xFF6B3260), onPrimaryContainer = Color(0xFFFFD7F5),
    secondary = Color(0xFFE0BDD8), onSecondary = Color(0xFF422D3F),
    secondaryContainer = Color(0xFF594253), onSecondaryContainer = Color(0xFFF6D9EF),
    tertiary = Color(0xFFF0C39A), onTertiary = Color(0xFF4A2812),
    tertiaryContainer = Color(0xFF5E3E27), onTertiaryContainer = Color(0xFFFFDCC2),
    background = Color(0xFF1C151B), onBackground = Color(0xFFF2DEEB),
    surface = Color(0xFF231A22), surfaceVariant = Color(0xFF4B3D48),
    onSurfaceVariant = Color(0xFFD3C0CE), containerLow = Color(0xFF281E27),
    containerHigh = Color(0xFF342730), outline = Color(0xFFA08C9C),
    outlineVariant = Color(0xFF5B4A58), error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005), errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

fun inkColorScheme() = lightPaletteScheme(
    primary = InkColors.Accent, onPrimary = InkColors.White,
    primaryContainer = InkColors.AccentContainer, onPrimaryContainer = InkColors.OnAccentContainer,
    secondary = InkColors.Secondary, secondaryContainer = InkColors.SecondaryContainer,
    onSecondaryContainer = InkColors.OnSecondaryContainer, tertiary = InkColors.Tertiary,
    tertiaryContainer = InkColors.TertiaryContainer, onTertiaryContainer = InkColors.OnTertiaryContainer,
    background = InkColors.Cream, onBackground = InkColors.Charcoal,
    surfaceVariant = InkColors.SurfaceVariant, onSurfaceVariant = InkColors.WarmGray,
    surfaceContainerLow = InkColors.ContainerLow, surfaceContainerHigh = InkColors.ContainerHigh,
    outline = InkColors.Outline, outlineVariant = InkColors.Sand, error = InkColors.RedMuted,
    errorContainer = InkColors.RedContainer, onErrorContainer = InkColors.OnRedContainer
)

// 墨白深色：暗青灰底 + 柔和青灰蓝主色，色相贴近浅色档 Accent #3F6878 / AccentLight #89B4C2。
fun inkDarkColorScheme() = darkPaletteScheme(
    primary = Color(0xFFA8C9D1), onPrimary = Color(0xFF12353F),
    primaryContainer = Color(0xFF2A4E5A), onPrimaryContainer = Color(0xFFC6E7F1),
    secondary = Color(0xFFBECAD0), onSecondary = Color(0xFF22343A),
    secondaryContainer = Color(0xFF3A4B52), onSecondaryContainer = Color(0xFFD8E6EC),
    tertiary = Color(0xFFE2C6A0), onTertiary = Color(0xFF40300F),
    tertiaryContainer = Color(0xFF584626), onTertiaryContainer = Color(0xFFF8E2BE),
    background = Color(0xFF131A1C), onBackground = Color(0xFFDCE8EC),
    surface = Color(0xFF182124), surfaceVariant = Color(0xFF3D4B50),
    onSurfaceVariant = Color(0xFFBDCACE), containerLow = Color(0xFF1C272A),
    containerHigh = Color(0xFF29363B), outline = Color(0xFF8A9A9F),
    outlineVariant = Color(0xFF4A595E), error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005), errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)
