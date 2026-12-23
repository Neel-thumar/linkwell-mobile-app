package com.linkwell.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

internal val LocalLwColors = staticCompositionLocalOf { LightColors }

/** Material components read these, so a plain Switch or TextField already looks right. */
private fun scheme(c: LwColors): ColorScheme {
  val base = if (c.isDark) darkColorScheme() else lightColorScheme()
  return base.copy(
    primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.onAccentSoft,
    secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.sunken, onSecondaryContainer = c.ink,
    tertiary = c.accent, onTertiary = c.onAccent, tertiaryContainer = c.accentSoft, onTertiaryContainer = c.onAccentSoft,
    background = c.paper, onBackground = c.ink, surface = c.paper, onSurface = c.ink,
    surfaceVariant = c.sunken, onSurfaceVariant = c.inkSoft, surfaceTint = Color.Transparent,
    surfaceBright = c.raised, surfaceDim = c.sunken, surfaceContainerLowest = c.paper, surfaceContainerLow = c.raised,
    surfaceContainer = c.raised, surfaceContainerHigh = c.raised, surfaceContainerHighest = c.sunken,
    outline = c.lineStrong, outlineVariant = c.line,
    error = c.danger, onError = if (c.isDark) Brand.Ink else Color.White, errorContainer = c.dangerSoft, onErrorContainer = c.onDangerSoft,
    inverseSurface = c.inverse, inverseOnSurface = c.onInverse, inversePrimary = c.inverseAccent,
  )
}

/**
 * Colours, type, shapes and motion of the app. No Material dynamic colour on purpose:
 * marigold must mean "yours" on every phone.
 */
@Composable
fun LinkWellTheme(darkTheme: Boolean = isSystemInDarkTheme(), reducedMotion: Boolean = systemReducedMotion(), content: @Composable () -> Unit) {
  val colors = if (darkTheme) DarkColors else LightColors
  SystemBarIcons(dark = !darkTheme)
  CompositionLocalProvider(
    LocalLwColors provides colors,
    LocalReducedMotion provides reducedMotion,
    LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.3f)),
  ) {
    MaterialTheme(colorScheme = scheme(colors), typography = LinkWellTypography, shapes = LinkWellShapes, content = content)
  }
}

/**
 * Status and navigation bar icons: [dark] icons on light screens. The theme sets them for the app's own
 * light/dark choice; a screen with a fixed background (call, photo viewer) calls this with false and the
 * previous state returns when it leaves.
 */
@Composable
fun SystemBarIcons(dark: Boolean) {
  val window = (LocalView.current.context as? Activity)?.window ?: return
  DisposableEffect(window, dark) {
    val bars = WindowCompat.getInsetsController(window, window.decorView)
    val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
    bars.isAppearanceLightStatusBars = dark
    bars.isAppearanceLightNavigationBars = dark
    onDispose { bars.isAppearanceLightStatusBars = before.first; bars.isAppearanceLightNavigationBars = before.second }
  }
}
