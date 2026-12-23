package com.linkwell.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.linkwell.app.R

// Atkinson Hyperlegible Next (Braille Institute, OFL, licence in res/raw/atkinson_ofl.txt): made so that
// similar letters (I l 1, O 0) cannot be confused. Variable fonts: one file serves every weight.
@OptIn(ExperimentalTextApi::class)
private fun font(res: Int, weight: FontWeight) =
  Font(res, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

val Atkinson = FontFamily(weights.map { font(R.font.atkinson_next, it) })
/** Codes, chat keys, computer output. */
val AtkinsonMono = FontFamily(weights.map { font(R.font.atkinson_mono, it) })

private fun style(size: Int, weight: FontWeight, line: Int, tracking: Double = 0.0) =
  TextStyle(fontFamily = Atkinson, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em)

/**
 * The scale. Use a slot by its job, never a size of your own. Nothing is smaller than 12 sp.
 * displaySmall welcome line · headlineLarge "Chats" · headlineMedium page question · headlineSmall name in info, empty title ·
 * titleLarge bar, sheet and dialog title · titleMedium row title · titleSmall section heading, sender name ·
 * bodyLarge messages and explanations · bodyMedium previews and subtitles · bodySmall notes ·
 * labelLarge buttons · labelMedium times and chips · labelSmall counts, message times.
 */
val LinkWellTypography = Typography(
  displayLarge = style(40, FontWeight.Bold, 46, -0.015),
  displayMedium = style(36, FontWeight.Bold, 42, -0.015),
  displaySmall = style(32, FontWeight.Bold, 38, -0.01),
  headlineLarge = style(30, FontWeight.Bold, 36, -0.01),
  headlineMedium = style(26, FontWeight.Bold, 32, -0.005),
  headlineSmall = style(22, FontWeight.Bold, 28),
  titleLarge = style(20, FontWeight.SemiBold, 26),
  titleMedium = style(17, FontWeight.SemiBold, 23),
  titleSmall = style(15, FontWeight.SemiBold, 20),
  bodyLarge = style(17, FontWeight.Normal, 24),
  bodyMedium = style(15, FontWeight.Normal, 21),
  bodySmall = style(14, FontWeight.Normal, 19),
  labelLarge = style(17, FontWeight.SemiBold, 22),
  labelMedium = style(13, FontWeight.Medium, 17),
  labelSmall = style(12, FontWeight.Medium, 16),
)

/** Monospaced text: chat keys, one-time codes, computer output. */
val MonoStyle = TextStyle(fontFamily = AtkinsonMono, fontSize = 14.sp, lineHeight = 20.sp)

/** True from 150% text size: put side-by-side things under each other. */
val isLargeText: Boolean @Composable @ReadOnlyComposable get() = LocalDensity.current.fontScale >= 1.5f

@Deprecated("Replaced by Atkinson", ReplaceWith("Atkinson")) val Inter = Atkinson
