package com.linkwell.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.linkwell.app.R

// Inter (variable font, OFL) bundled in res/font/inter.ttf; one file serves every weight.
@OptIn(ExperimentalTextApi::class)
private fun inter(weight: FontWeight) =
  Font(R.font.inter, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Inter = FontFamily(
  inter(FontWeight.Normal), inter(FontWeight.Medium), inter(FontWeight.SemiBold), inter(FontWeight.Bold), inter(FontWeight.ExtraBold),
)

private fun style(size: Int, weight: FontWeight, line: Int, tracking: Double = 0.0) =
  TextStyle(fontFamily = Inter, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em)

val LinkWellTypography = Typography(
  displaySmall = style(34, FontWeight.ExtraBold, 40, -0.02),
  headlineLarge = style(30, FontWeight.Bold, 36, -0.02),
  headlineMedium = style(26, FontWeight.Bold, 32, -0.015),
  headlineSmall = style(22, FontWeight.Bold, 28, -0.01),
  titleLarge = style(20, FontWeight.SemiBold, 26, -0.01),
  titleMedium = style(16, FontWeight.SemiBold, 22),
  titleSmall = style(14, FontWeight.SemiBold, 20),
  bodyLarge = style(16, FontWeight.Normal, 22),
  bodyMedium = style(14, FontWeight.Normal, 20),
  bodySmall = style(12, FontWeight.Normal, 16),
  labelLarge = style(15, FontWeight.SemiBold, 20),
  labelMedium = style(12, FontWeight.Medium, 16),
  labelSmall = style(11, FontWeight.Medium, 14, 0.01),
)
