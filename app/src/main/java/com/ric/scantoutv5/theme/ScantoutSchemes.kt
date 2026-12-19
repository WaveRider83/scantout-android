package com.ric.scantoutv5.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Schémas Material complets de Scantout (sombre / clair), dérivés de [NeonPalette].
 *
 * Chaque emplacement que l'app lit (onSurfaceVariant, primaryContainer, tertiary,
 * outlineVariant, surfaceContainerHigh…) est défini explicitement : laisser Material combler
 * les trous rend ses teintes violettes par défaut, hors palette (et illisibles sur le fond
 * sombre en mode clair). Contrastes AA vérifiés : texte >= 4.5:1, outline 3:1.
 * Le HUD caméra reste sombre par construction ([HudTheme.isDark]).
 */
fun scantoutScheme(dark: Boolean): ColorScheme = if (dark) ScantoutDark else ScantoutLight

private val ScantoutDark: ColorScheme = darkColorScheme(
    primary = NeonPalette.Cyan,
    onPrimary = NeonPalette.Background,
    primaryContainer = Color(0xFF00363D),
    onPrimaryContainer = Color(0xFFA5F3FF),
    secondary = NeonPalette.Magenta,
    onSecondary = NeonPalette.Background,
    secondaryContainer = Color(0xFF4A003D),
    onSecondaryContainer = Color(0xFFFFD6FA),
    tertiary = NeonPalette.Amber,
    onTertiary = NeonPalette.Background,
    tertiaryContainer = Color(0xFF4A3200),
    onTertiaryContainer = Color(0xFFFFDF9E),
    background = NeonPalette.Background,
    onBackground = NeonPalette.TextPrimary,
    surface = NeonPalette.Surface,
    onSurface = NeonPalette.TextPrimary,
    surfaceVariant = NeonPalette.SurfaceHigh,
    onSurfaceVariant = NeonPalette.TextSecondary,
    surfaceContainerLowest = Color(0xFF05070F),
    surfaceContainerLow = Color(0xFF0B1020),
    surfaceContainer = Color(0xFF101728),
    surfaceContainerHigh = Color(0xFF131A30),
    surfaceContainerHighest = Color(0xFF1A2338),
    surfaceDim = Color(0xFF05070F),
    surfaceBright = Color(0xFF1A2338),
    inverseSurface = Color(0xFFE6F7FF),
    inverseOnSurface = Color(0xFF0B1020),
    outline = Color(0xFF2A3550),
    outlineVariant = Color(0xFF1F2A42),
    error = NeonPalette.Red,
    onError = NeonPalette.Background,
    errorContainer = Color(0xFF5C0011),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val ScantoutLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF006A75),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFF4F8),
    onPrimaryContainer = Color(0xFF00333A),
    secondary = Color(0xFFA800B8),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFAD8FA),
    onSecondaryContainer = Color(0xFF3D003F),
    tertiary = Color(0xFF8A5300),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE2B8),
    onTertiaryContainer = Color(0xFF2C1A00),
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF1A2430),
    surface = Color.White,
    onSurface = Color(0xFF1A2430),
    surfaceVariant = Color(0xFFE8EDF4),
    onSurfaceVariant = Color(0xFF46566A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFF0F3F8),
    surfaceContainerHigh = Color(0xFFEDF1F7),
    surfaceContainerHighest = Color(0xFFE8EDF4),
    surfaceDim = Color(0xFFDDE3EC),
    surfaceBright = Color.White,
    inverseSurface = Color(0xFF1A2430),
    inverseOnSurface = Color(0xFFF5F7FA),
    outline = Color(0xFF8796AB),
    outlineVariant = Color(0xFFD3DCE8),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)
