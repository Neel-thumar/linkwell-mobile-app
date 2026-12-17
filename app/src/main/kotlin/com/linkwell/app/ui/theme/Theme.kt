package com.linkwell.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightScheme = lightColorScheme(
  primary = Iris.I600, onPrimary = Color.White,
  primaryContainer = Iris.I100, onPrimaryContainer = Iris.I900,
  secondary = Iris.I500, onSecondary = Color.White,
  secondaryContainer = Iris.I50, onSecondaryContainer = Iris.I800,
  background = Neutral.L50, onBackground = Neutral.L900,
  surface = Neutral.L0, onSurface = Neutral.L900,
  surfaceVariant = Neutral.L100, onSurfaceVariant = Neutral.L600,
  surfaceContainerLowest = Neutral.L0, surfaceContainerLow = Neutral.L50,
  surfaceContainer = Neutral.L100, surfaceContainerHigh = Neutral.L200, surfaceContainerHighest = Neutral.L200,
  outline = Neutral.L400, outlineVariant = Neutral.L200,
  error = Danger, onError = Color.White,
)

private val DarkScheme = darkColorScheme(
  primary = Iris.I400, onPrimary = Color.White,
  primaryContainer = Iris.I800, onPrimaryContainer = Iris.I100,
  secondary = Iris.I300, onSecondary = Iris.I900,
  secondaryContainer = Color(0xFF221D4D), onSecondaryContainer = Iris.I100,
  background = Neutral.D0, onBackground = Neutral.D900,
  surface = Neutral.D50, onSurface = Neutral.D900,
  surfaceVariant = Neutral.D100, onSurfaceVariant = Neutral.D600,
  surfaceContainerLowest = Neutral.D0, surfaceContainerLow = Neutral.D50,
  surfaceContainer = Neutral.D100, surfaceContainerHigh = Neutral.D200, surfaceContainerHighest = Neutral.D200,
  outline = Neutral.D400, outlineVariant = Neutral.D200,
  error = DangerDark, onError = Color.White,
)

/** Colours Material 3 has no slot for. Read with [LinkWellTheme.colors]. */
@Immutable
data class LwColors(
  val chatBackground: Color,
  /** Top colour of the chat backdrop gradient (fades into [chatBackground]). */
  val chatGlow: Color,
  val bubbleTheirs: Color,
  val onBubbleTheirs: Color,
  val onBubbleMine: Color,
  val metaMine: Color,
  val readTick: Color,
  val divider: Color,
  val danger: Color,
  val isDark: Boolean,
)

private val LightLw = LwColors(
  chatBackground = Color(0xFFF1F0F8), chatGlow = Color(0xFFE6E2FB), bubbleTheirs = Color.White, onBubbleTheirs = Neutral.L900,
  onBubbleMine = Color.White, metaMine = Color.White.copy(alpha = 0.72f), readTick = Iris.Cyan,
  divider = Neutral.L200, danger = Danger, isDark = false,
)

private val DarkLw = LwColors(
  chatBackground = Neutral.D0, chatGlow = Color(0xFF17142E), bubbleTheirs = Neutral.D200, onBubbleTheirs = Neutral.D900,
  onBubbleMine = Color.White, metaMine = Color.White.copy(alpha = 0.72f), readTick = Iris.Cyan,
  divider = Neutral.D200, danger = DangerDark, isDark = true,
)

private val LocalLwColors = staticCompositionLocalOf { LightLw }

val LinkWellShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun LinkWellTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalLwColors provides if (darkTheme) DarkLw else LightLw) {
    MaterialTheme(
      colorScheme = if (darkTheme) DarkScheme else LightScheme,
      typography = LinkWellTypography,
      shapes = LinkWellShapes,
      content = content,
    )
  }
}

object LinkWellTheme {
  val colors: LwColors @Composable @ReadOnlyComposable get() = LocalLwColors.current
}
