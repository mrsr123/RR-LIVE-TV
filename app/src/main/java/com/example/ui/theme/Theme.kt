package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val RrDarkColorScheme =
  darkColorScheme(
    primary = RrCrimson,
    onPrimary = RrTextPrimary,
    primaryContainer = RrCrimsonDeep,
    onPrimaryContainer = RrTextPrimary,
    secondary = RrGold,
    onSecondary = RrObsidian,
    tertiary = RrViolet,
    onTertiary = RrTextPrimary,
    background = RrObsidian,
    onBackground = RrTextPrimary,
    surface = RrObsidianCard,
    onSurface = RrTextPrimary,
    surfaceVariant = RrObsidianSurface,
    onSurfaceVariant = RrTextMuted,
    outline = RrGlassBorder,
    error = RrCrimson,
    onError = RrTextPrimary,
  )

@Composable
fun RrLiveTvTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = RrDarkColorScheme,
    typography = Typography,
    content = content,
  )
}
