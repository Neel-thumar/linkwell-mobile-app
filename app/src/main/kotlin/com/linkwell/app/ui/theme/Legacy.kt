package com.linkwell.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor

// Old names, kept only until every screen is rebuilt (redesign, 2026-12). Delete this file when nothing uses it.

@Deprecated("Use LinkWellTheme.colors roles")
object Iris {
  val I500 = LightColors.accent
  val I600 = LightColors.accent
  val I700 = LightColors.accent
}

@Deprecated("Use LinkWellTheme.colors.mine, or LwButton") val BrandGradient: Brush = SolidColor(LightColors.mine)
@Deprecated("Use Brand.Leaf") val HeroGradient: Brush = SolidColor(Brand.Leaf)
@Deprecated("Use LinkWellTheme.colors.person(key).name") val SenderColors: List<Color> = LightColors.people.map { it.name }
